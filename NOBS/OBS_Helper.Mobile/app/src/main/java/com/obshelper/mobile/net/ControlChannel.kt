package com.obshelper.mobile.net

import com.obshelper.mobile.core.AppJson
import com.obshelper.mobile.core.ReconnectBackoff
import com.obshelper.mobile.model.ErrorCodes
import com.obshelper.mobile.model.LiveSnapshot
import com.obshelper.mobile.model.SnapshotCodec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 控制通道状态。 */
sealed interface LinkState {
    data object Idle : LinkState

    data class Connecting(val attempt: Int) : LinkState

    data class Waiting(val delayMs: Long, val attempt: Int) : LinkState

    data class Online(val rttMs: Long?) : LinkState

    data class Offline(val code: String, val closeCode: Int) : LinkState

    data object Stopped : LinkState
}

/** 控制通道事件。 */
sealed interface LinkEvent {
    data class ServerHello(
        val proto: Int,
        val serverVersion: String,
        val capabilities: Set<String>,
        val deviceId: String,
        val snapshot: LiveSnapshot?,
    ) : LinkEvent

    data class Snapshot(val snapshot: LiveSnapshot) : LinkEvent

    data class Patch(val snapshot: LiveSnapshot) : LinkEvent

    data class CommandResult(
        val requestId: String,
        val ok: Boolean,
        val code: String,
        val message: String,
        val data: JsonElement?,
    ) : LinkEvent

    data class Event(val name: String, val data: JsonElement?) : LinkEvent

    data class ServerError(val code: String, val message: String, val requestId: String?) : LinkEvent

    data class Closed(val code: Int, val reason: String) : LinkEvent

    data class Rtt(val millis: Long) : LinkEvent
}

/**
 * 协议 v1 的 WSS 控制通道。
 *
 * - 首帧 hello 认证；服务端 hello 返回能力位与全量状态
 * - state / state.patch 合并为最新快照
 * - command / result 用 requestId 关联，超时返回 APP_TIMEOUT
 * - 断线按 0.5/1/2 秒退避，连续 3 次失败停止自动重试（由界面手动重连）
 * - 关闭码 4001 未认证、4002 协议过旧、4029 并发超限分别处理
 */
class ControlChannel(
    private val api: GatewayApi,
    private val scope: CoroutineScope,
    private val appVersion: String,
    val capabilities: List<String>,
    private val tokenProvider: suspend () -> String?,
    private val refreshToken: suspend () -> Boolean,
    private val onHello: (LinkEvent.ServerHello) -> Unit = {},
) {
    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    val state: StateFlow<LinkState> = _state

    private val _events = MutableSharedFlow<LinkEvent>(
        replay = 0,
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<LinkEvent> = _events

    private val pending = ConcurrentHashMap<String, CompletableDeferred<LinkEvent.CommandResult>>()
    private val writeLock = Mutex()
    private val backoff = ReconnectBackoff()

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var closing = false

    @Volatile
    private var lastPingSentMs = 0L

    private val router = WsFrameRouter(
        emit = { event -> _events.tryEmit(event) },
        complete = { result -> pending.remove(result.requestId)?.complete(result) },
        sendPong = { scope.launch { sendText(WsFrames.pong()) } },
        onPong = { markPong() },
    )

    private var loop: Job? = null

    /** 最近一次服务端能力位。 */
    @Volatile
    var serverCapabilities: Set<String> = emptySet()
        private set

    fun start() {
        if (loop?.isActive == true) return
        closing = false
        backoff.reset()
        loop = scope.launch { runLoop() }
    }

    fun stop() {
        closing = true
        socket?.close(1000, "client stop")
        socket = null
        loop?.cancel()
        loop = null
        _state.value = LinkState.Stopped
        failAllPending(ErrorCodes.LocalNetwork)
    }

    /** 手动重连：清空退避计数后重新开始。 */
    fun restart() {
        stop()
        start()
    }

    /** 发送一条命令并等待 result。 */
    suspend fun command(
        name: String,
        params: Map<String, JsonElement> = emptyMap(),
        timeoutMs: Long = 10_000,
    ): LinkEvent.CommandResult {
        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<LinkEvent.CommandResult>()
        pending[requestId] = deferred
        val sent = sendText(WsFrames.command(requestId, name, params))
        if (!sent) {
            pending.remove(requestId)
            return LinkEvent.CommandResult(requestId, false, ErrorCodes.LocalNetwork, "", null)
        }
        val result = withTimeoutOrNull(timeoutMs) { deferred.await() }
            ?: LinkEvent.CommandResult(requestId, false, ErrorCodes.LocalTimeout, "", null)
        pending.remove(requestId)
        return result
    }

    // ------------------------------------------------------------------ 内部

    private suspend fun runLoop() {
        while (!closing && scope.isActive) {
            val token = tokenProvider()
            if (token.isNullOrBlank()) {
                _state.value = LinkState.Offline(ErrorCodes.LocalNotPaired, 0)
                return
            }
            _state.value = LinkState.Connecting(backoff.attempts + 1)
            val outcome = runSession(token)
            if (closing) {
                _state.value = LinkState.Stopped
                return
            }
            when (outcome) {
                is Outcome.Revoked -> {
                    if (runCatching { refreshToken() }.getOrDefault(false)) {
                        continue
                    }
                    _state.value = LinkState.Offline(ErrorCodes.MobTokenInvalid, 4001)
                    _events.emit(LinkEvent.Closed(4001, "revoked"))
                    return
                }

                is Outcome.ProtocolTooOld -> {
                    _state.value = LinkState.Offline(ErrorCodes.MobProtocolTooOld, 4002)
                    _events.emit(LinkEvent.Closed(4002, "protocol too old"))
                    return
                }

                is Outcome.TooManySessions -> {
                    _state.value = LinkState.Offline(ErrorCodes.MobRateLimited, 4029)
                    _events.emit(LinkEvent.Closed(4029, "too many sessions"))
                    return
                }

                is Outcome.Closed -> {
                    _state.value = LinkState.Offline(outcome.code, outcome.closeCode)
                    _events.emit(LinkEvent.Closed(outcome.closeCode, outcome.reason))
                }

                is Outcome.Failed -> {
                    _state.value = LinkState.Offline(outcome.code, 0)
                }
            }
            val delayMs = backoff.nextDelayMs()
            if (delayMs == null) {
                _events.emit(LinkEvent.ServerError(ErrorCodes.LocalNetwork, "retry exhausted", null))
                return
            }
            _state.value = LinkState.Waiting(delayMs, backoff.attempts)
            delay(delayMs)
        }
        _state.value = LinkState.Stopped
    }

    private sealed interface Outcome {
        data object Revoked : Outcome
        data object ProtocolTooOld : Outcome
        data object TooManySessions : Outcome
        data class Closed(val code: String, val closeCode: Int, val reason: String) : Outcome
        data class Failed(val code: String, val closeCode: Int = 0) : Outcome
    }

    private suspend fun runSession(token: String): Outcome {
        val inbox = Channel<Incoming>(Channel.UNLIMITED)
        val ws = api.newWebSocket(api.webSocketRequest(), listener(inbox))
        socket = ws
        var pingJob: Job? = null
        try {
            val opened = withTimeoutOrNull(OpenTimeoutMs) { inbox.receive() }
            if (opened !is Incoming.Opened) return Outcome.Failed(ErrorCodes.LocalNetwork)
            if (!sendText(WsFrames.hello(token, appVersion, capabilities))) {
                return Outcome.Failed(ErrorCodes.LocalNetwork)
            }
            while (!closing) {
                val frame = withTimeoutOrNull(HandshakeTimeoutMs) { inbox.receive() }
                    ?: return Outcome.Failed(ErrorCodes.LocalTimeout)
                when (frame) {
                    is Incoming.Text -> {
                        val json = parseObject(frame.text) ?: continue
                        when (json.str("type")) {
                            "hello" -> {
                                val hello = buildHello(json)
                                onHello(hello)
                                router.reset(hello.snapshot)
                                _state.value = LinkState.Online(null)
                                backoff.reset()
                                pingJob = scope.launch { pingLoop() }
                                return readLoop(inbox)
                            }

                            "error" -> {
                                val code = json.str("code").orEmpty()
                                _events.emit(
                                    LinkEvent.ServerError(
                                        code,
                                        json.str("message").orEmpty(),
                                        json.str("requestId"),
                                    )
                                )
                                if (code == ErrorCodes.MobTokenInvalid) return Outcome.Revoked
                                if (code == ErrorCodes.MobProtocolTooOld) return Outcome.ProtocolTooOld
                            }

                            else -> Unit
                        }
                    }

                    is Incoming.Closed -> return classify(frame.code, frame.reason)
                    is Incoming.Failure -> return Outcome.Failed(ErrorCodes.LocalNetwork)
                    Incoming.Opened -> Unit
                }
            }
            return Outcome.Closed(ErrorCodes.LocalNetwork, 1000, "client stop")
        } finally {
            pingJob?.cancel()
            socket = null
            runCatching { ws.cancel() }
            inbox.close()
            failAllPending(ErrorCodes.LocalNetwork)
        }
    }

    private suspend fun readLoop(inbox: Channel<Incoming>): Outcome {
        while (!closing) {
            val frame = inbox.receive()
            when (frame) {
                is Incoming.Text -> handleFrame(frame.text)
                is Incoming.Closed -> return classify(frame.code, frame.reason)
                is Incoming.Failure -> return Outcome.Failed(ErrorCodes.LocalNetwork)
                Incoming.Opened -> Unit
            }
        }
        return Outcome.Closed(ErrorCodes.LocalNetwork, 1000, "client stop")
    }

    private fun handleFrame(text: String) {
        // 坏 JSON / 未知类型不返回 error 帧也不断开（协议 §5：坏 JSON 保持连接）。
        router.handle(text)
    }

    private fun markPong() {
        val sent = lastPingSentMs
        if (sent <= 0) return
        val rtt = (System.currentTimeMillis() - sent).coerceAtLeast(0)
        _state.value = LinkState.Online(rtt)
        _events.tryEmit(LinkEvent.Rtt(rtt))
    }

    private fun buildHello(json: JsonObject): LinkEvent.ServerHello {
        val capabilities = (json["capabilities"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { it.asString() }
            .orEmpty()
        serverCapabilities = com.obshelper.mobile.model.Capabilities.normalize(capabilities)
        val snapshot = json.obj("state")?.let { SnapshotCodec.parse(it) }
        return LinkEvent.ServerHello(
            proto = json.int("proto", WsFrames.ProtoVersion),
            serverVersion = json.str("serverVersion").orEmpty(),
            capabilities = serverCapabilities,
            deviceId = json.str("deviceId").orEmpty(),
            snapshot = snapshot,
        )
    }

    private suspend fun pingLoop() {
        while (!closing && scope.isActive) {
            delay(PingIntervalMs)
            if (closing) break
            lastPingSentMs = System.currentTimeMillis()
            if (!sendText(WsFrames.command(UUID.randomUUID().toString(), "ping", emptyMap()))) break
        }
    }

    private suspend fun sendText(text: String): Boolean {
        val ws = socket ?: return false
        return writeLock.withLock { runCatching { ws.send(text) }.getOrDefault(false) }
    }

    private fun classify(closeCode: Int, reason: String): Outcome = when (closeCode) {
        4001 -> Outcome.Revoked
        4002 -> Outcome.ProtocolTooOld
        4029 -> Outcome.TooManySessions
        else -> Outcome.Closed(ErrorCodes.LocalNetwork, closeCode, reason)
    }

    private fun failAllPending(code: String) {
        pending.forEach { (id, deferred) ->
            deferred.complete(LinkEvent.CommandResult(id, false, code, "", null))
        }
        pending.clear()
    }

    private fun parseObject(text: String): JsonObject? =
        runCatching { AppJson.parseToJsonElement(text) as? JsonObject }.getOrNull()

    private fun listener(inbox: Channel<Incoming>) = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            inbox.trySend(Incoming.Opened)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            inbox.trySend(Incoming.Text(text))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            inbox.trySend(Incoming.Closed(code, reason))
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            inbox.trySend(Incoming.Closed(code, reason))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            inbox.trySend(Incoming.Failure)
        }
    }

    private sealed interface Incoming {
        data object Opened : Incoming
        data class Text(val text: String) : Incoming
        data class Closed(val code: Int, val reason: String) : Incoming
        data object Failure : Incoming
    }

    private companion object {
        const val OpenTimeoutMs = 8_000L
        const val HandshakeTimeoutMs = 8_000L
        const val PingIntervalMs = 20_000L
    }
}

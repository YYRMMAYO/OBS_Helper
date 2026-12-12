package com.obshelper.mobile.session

import android.content.Context
import android.util.Log
import com.obshelper.mobile.BuildConfig
import com.obshelper.mobile.data.SecureStore
import com.obshelper.mobile.data.SettingsStore
import com.obshelper.mobile.model.Capabilities
import com.obshelper.mobile.model.ErrorCodes
import com.obshelper.mobile.model.LiveSnapshot
import com.obshelper.mobile.model.Roles
import com.obshelper.mobile.net.ApiException
import com.obshelper.mobile.net.CameraPatchRequest
import com.obshelper.mobile.net.CameraRequest
import com.obshelper.mobile.net.CameraSessionResponse
import com.obshelper.mobile.net.CameraStatusResponse
import com.obshelper.mobile.net.CapabilitiesResponse
import com.obshelper.mobile.net.ClaimRequest
import com.obshelper.mobile.net.ControlChannel
import com.obshelper.mobile.net.DeviceItem
import com.obshelper.mobile.net.DevicePatchRequest
import com.obshelper.mobile.net.GatewayApi
import com.obshelper.mobile.net.HealthResponse
import com.obshelper.mobile.net.LinkEvent
import com.obshelper.mobile.net.LinkState
import com.obshelper.mobile.net.PairRequest
import com.obshelper.mobile.net.PairResponse
import com.obshelper.mobile.net.RefreshRequest
import com.obshelper.mobile.paired.PairLink
import com.obshelper.mobile.paired.PairParseResult
import com.obshelper.mobile.paired.PairTarget
import com.obshelper.mobile.paired.RecentDevicesStore
import com.obshelper.mobile.stream.Layouts
import com.obshelper.mobile.stream.Qualities
import com.obshelper.mobile.stream.StreamConfig
import com.obshelper.mobile.stream.StreamRuntime
import com.obshelper.mobile.stream.StreamState
import com.obshelper.mobile.stream.StreamingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 诊断日志一行。 */
data class LogEntry(val atMs: Long, val text: String) {
    fun clock(): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(atMs))
}

/** 配对向导的状态。 */
data class PairStatus(
    val phase: Phase = Phase.Idle,
    val pin: String = "",
    val host: String = "",
    val port: Int = PairLink.DefaultGatewayPort,
    val serverVersion: String = "",
    val errorCode: String = "",
    val deviceId: String = "",
    /** 手动 IP 探测：需要用户再输入 6 位短码才能完成配对。 */
    val needsCode: Boolean = false,
) {
    enum class Phase { Idle, Checking, Fingerprint, Pairing, Done, Failed }
}

data class UiState(
    val paired: Boolean = false,
    val host: String = "",
    val port: Int = PairLink.DefaultGatewayPort,
    val pcName: String = "",
    val pin: String = "",
    val link: LinkState = LinkState.Idle,
    val snapshot: LiveSnapshot? = null,
    val serverVersion: String = "",
    val role: String = Roles.Viewer,
    val capabilities: Set<String> = emptySet(),
    val commands: List<String> = emptyList(),
    val health: HealthResponse? = null,
    val devices: List<DeviceItem> = emptyList(),
    val cameras: List<com.obshelper.mobile.net.CameraSessionBrief> = emptyList(),
    val cameraStatus: CameraStatusResponse? = null,
    val rttMs: Long = 0L,
    val lastError: String = "",
    val busy: Boolean = false,
    val log: List<LogEntry> = emptyList(),
    val pair: PairStatus = PairStatus(),
) {
    val online: Boolean get() = link is LinkState.Online
    val operable: Boolean get() = Roles.allows(role, Roles.Operator)
    val admin: Boolean get() = Roles.allows(role, Roles.Admin)
    fun supports(capability: String): Boolean = capabilities.contains(capability)
}

/**
 * 应用会话仓库：串联配对、控制通道、摄像头会话与诊断。
 *
 * 所有网络错误都会被翻译成协议错误码，界面只按码显示本地化文案。
 */
class AppRepository(
    private val context: Context,
    private val secure: SecureStore,
    private val settings: SettingsStore,
    private val recent: RecentDevicesStore,
    private val runtime: StreamRuntime,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state
    val stream: StateFlow<StreamState> = runtime.state

    private val refreshLock = Mutex()
    private var api: GatewayApi? = null
    private var channel: ControlChannel? = null
    private var channelJobs = mutableListOf<Job>()
    private var currentSession: CameraSessionResponse? = null
    private var statusJob: Job? = null
    private var pending: Pending? = null
    private var streamWatchStarted = false
    private var congestionHits = 0
    // 改画质会先停服务再起新会话，这段时间属于「计划内停止」，不能当成意外断流去清理会话。
    private var plannedStop = false
    // 上一次看到的推流阶段：只有「运行中 → 停止」才是意外断流，Idle→Idle 不能触发清理。
    private var lastPhase = StreamState.Phase.Idle

    private sealed interface Pending {
        data class Pair(val target: PairTarget, val api: GatewayApi) : Pending
        data class Claim(val host: String, val port: Int, val code: String, val api: GatewayApi) : Pending
    }

    val appVersion: String = BuildConfig.VERSION_NAME

    // ------------------------------------------------------------- 生命周期

    fun bootstrap() {
        _state.update {
            it.copy(
                paired = secure.hasPairing,
                host = secure.host,
                port = secure.port.takeIf { p -> p > 0 } ?: PairLink.DefaultGatewayPort,
                pcName = secure.pcName,
                pin = secure.pin,
                role = secure.role,
            )
        }
        watchRuntime()
        if (secure.hasPairing) connect()
        log("App ${BuildConfig.VERSION_NAME} 启动")
    }

    fun connect() {
        val host = secure.host
        if (host.isBlank() || secure.token.isBlank()) return
        channel?.stop()
        channelJobs.forEach { it.cancel() }
        channelJobs.clear()
        val gateway = GatewayApi(host, secure.port.takeIf { it > 0 } ?: PairLink.DefaultGatewayPort, secure.pin)
        api = gateway
        val created = ControlChannel(
            api = gateway,
            scope = scope,
            appVersion = appVersion,
            capabilities = Capabilities.supported,
            tokenProvider = { currentToken() },
            refreshToken = { refreshToken() },
            onHello = { hello ->
                _state.update { it.copy(serverVersion = hello.serverVersion, capabilities = hello.capabilities) }
                log("已连接：${hello.serverVersion}，能力 ${hello.capabilities.size} 项")
            },
        )
        channel = created
        channelJobs += scope.launch { created.events.collect { handleEvent(it) } }
        channelJobs += scope.launch {
            created.state.collect { link ->
                _state.update { it.copy(link = link) }
                if (link is LinkState.Online) {
                    onOnline()
                }
            }
        }
        channelJobs += scope.launch { healthLoop() }
        created.start()
    }

    fun disconnect() {
        channel?.stop()
        channel = null
        channelJobs.forEach { it.cancel() }
        channelJobs.clear()
        api = null
        _state.update { it.copy(link = LinkState.Idle) }
    }

    private suspend fun onOnline() {
        refreshCapabilities()
        refreshHealth()
        loadDevices()
    }

    private fun handleEvent(event: LinkEvent) {
        when (event) {
            is LinkEvent.Snapshot -> _state.update { it.copy(snapshot = event.snapshot) }
            is LinkEvent.Patch -> _state.update { it.copy(snapshot = event.snapshot) }
            is LinkEvent.CommandResult -> if (!event.ok) {
                setError(event.code)
                log("命令失败：${event.code}")
            }
            is LinkEvent.ServerError -> {
                setError(event.code)
                log("服务端错误：${event.code}")
            }
            is LinkEvent.Event -> {
                log("事件：${event.name}")
                if (event.name == "device.revoked") {
                    log("本机已被电脑撤销，需要重新配对")
                    logout(revoke = false)
                }
                if (event.name == "camera.sessions.changed") {
                    scope.launch { refreshCameraSessions() }
                }
            }
            is LinkEvent.Closed -> log("连接关闭：${event.code} ${event.reason}")
            is LinkEvent.Rtt -> _state.update { it.copy(rttMs = event.millis) }
            is LinkEvent.ServerHello -> Unit
        }
    }

    // ------------------------------------------------------------- 令牌

    private suspend fun currentToken(): String? {
        val token = secure.token
        if (token.isBlank()) return null
        if (secure.tokenExpiresAtMs - System.currentTimeMillis() > 60_000) return token
        return if (refreshToken()) secure.token else token
    }

    private suspend fun refreshToken(): Boolean = refreshLock.withLock {
        val gateway = api ?: return@withLock false
        val refresh = secure.refreshToken
        if (refresh.isBlank()) return@withLock false
        runCatching {
            gateway.refresh(RefreshRequest(refresh, secure.deviceId()))
        }.map { response ->
            if (!response.ok || response.token.isBlank()) {
                false
            } else {
                secure.token = response.token
                secure.refreshToken = response.refreshToken
                secure.tokenExpiresAtMs = System.currentTimeMillis() + response.expiresIn * 1000L
                secure.role = response.role
                _state.update { it.copy(role = response.role) }
                true
            }
        }.getOrElse {
            log("令牌续期失败：${(it as? ApiException)?.code ?: "unknown"}")
            false
        }
    }

    private suspend fun <T> withAuth(block: suspend (GatewayApi, String) -> T): T {
        val gateway = api ?: throw ApiException(ErrorCodes.LocalNotPaired)
        val token = currentToken() ?: throw ApiException(ErrorCodes.LocalNotPaired)
        return try {
            block(gateway, token)
        } catch (error: ApiException) {
            if (error.authFailure && refreshToken()) block(gateway, secure.token) else throw error
        }
    }

    // ------------------------------------------------------------- 配对

    fun pairFromText(raw: String) {
        when (val parsed = PairLink.parse(raw)) {
            is PairParseResult.Ok -> beginPair(parsed.target)
            is PairParseResult.Invalid -> {
                _state.update {
                    it.copy(pair = PairStatus(phase = PairStatus.Phase.Failed, errorCode = ErrorCodes.LocalProtocol))
                }
                log("配对载荷无效：${parsed.reason.name}")
            }
        }
    }

    fun beginPair(target: PairTarget) {
        scope.launch {
            pending = null
            _state.update {
                it.copy(pair = PairStatus(phase = PairStatus.Phase.Checking, host = target.host, port = target.port))
            }
            val gateway = GatewayApi(target.host, target.port, target.pin)
            try {
                val info = gateway.info()
                if (!protocolCompatible(info.protocolVersion, info.minProtocolVersion, info.maxProtocolVersion)) {
                    failPair(ErrorCodes.MobProtocolTooOld)
                    return@launch
                }
                if (target.pin == null) {
                    val observed = gateway.observedPin
                    if (observed.isNullOrBlank()) {
                        failPair(ErrorCodes.LocalTls)
                        return@launch
                    }
                    pending = Pending.Pair(target, gateway)
                    _state.update {
                        it.copy(
                            pair = PairStatus(
                                phase = PairStatus.Phase.Fingerprint,
                                pin = observed,
                                host = target.host,
                                port = target.port,
                                serverVersion = info.serverVersion,
                            )
                        )
                    }
                    return@launch
                }
                completePair(gateway, target, target.pin, info.serverVersion)
            } catch (error: ApiException) {
                failPair(error.code)
            }
        }
    }

    /** 手动输入 IP：先验证能不能连通并拿到证书指纹。 */
    fun beginManualProbe(host: String, port: Int) {
        scope.launch {
            pending = null
            _state.update { it.copy(pair = PairStatus(phase = PairStatus.Phase.Checking, host = host, port = port)) }
            val gateway = GatewayApi(host, port, null)
            try {
                val info = gateway.info()
                if (!protocolCompatible(info.protocolVersion, info.minProtocolVersion, info.maxProtocolVersion)) {
                    failPair(ErrorCodes.MobProtocolTooOld)
                    return@launch
                }
                val observed = gateway.observedPin
                if (observed.isNullOrBlank()) {
                    failPair(ErrorCodes.LocalTls)
                    return@launch
                }
                _state.update {
                    it.copy(
                        pair = PairStatus(
                            phase = PairStatus.Phase.Fingerprint,
                            pin = observed,
                            host = host,
                            port = port,
                            serverVersion = info.serverVersion,
                            needsCode = true,
                        )
                    )
                }
                pendingProbe = gateway to (host to port)
            } catch (error: ApiException) {
                failPair(error.code)
            }
        }
    }

    private var pendingProbe: Pair<GatewayApi, Pair<String, Int>>? = null

    /**
     * 手动 IP 探测到指纹后，用 6 位短码领取配对（需要 PC 支持 pair.shortcode）。
     *
     * 指纹已在上一步展示给用户核对，这里直接带着这次会话的 pin 完成 claim。
     */
    fun claimShortCode(host: String, port: Int, code: String) {
        if (code.trim().length != 6) {
            _state.update { it.copy(pair = it.pair.copy(phase = PairStatus.Phase.Failed, errorCode = ErrorCodes.LocalProtocol)) }
            return
        }
        scope.launch {
            val probe = pendingProbe?.takeIf { it.second.first == host && it.second.second == port }
            val gateway = probe?.first ?: GatewayApi(host, port, null)
            try {
                if (gateway.observedPin.isNullOrBlank()) gateway.info()
                val observed = gateway.observedPin
                if (observed.isNullOrBlank()) {
                    failPair(ErrorCodes.LocalNetwork)
                    return@launch
                }
                gateway.updatePin(observed)
                completeClaim(gateway, host, port, code.trim(), observed)
            } catch (error: ApiException) {
                failPair(error.code)
            }
        }
    }

    fun confirmFingerprint() {
        val action = pending ?: return
        scope.launch {
            when (action) {
                is Pending.Pair -> {
                    action.api.updatePin(action.api.observedPin)
                    completePair(action.api, action.target, action.api.observedPin.orEmpty(), _state.value.pair.serverVersion)
                }
                is Pending.Claim -> {
                    action.api.updatePin(action.api.observedPin)
                    completeClaim(action.api, action.host, action.port, action.code, action.api.observedPin.orEmpty())
                }
            }
            pending = null
        }
    }

    fun cancelPairing() {
        pending = null
        pendingProbe = null
        _state.update { it.copy(pair = PairStatus()) }
    }

    private suspend fun completePair(gateway: GatewayApi, target: PairTarget, pin: String, serverVersion: String) {
        _state.update { it.copy(pair = it.pair.copy(phase = PairStatus.Phase.Pairing, pin = pin)) }
        try {
            val response = gateway.pair(
                PairRequest(
                    pairId = target.pairId,
                    secret = target.secret,
                    deviceId = secure.deviceId(),
                    deviceName = deviceName(),
                    appVersion = appVersion,
                    proto = 1,
                    capabilities = Capabilities.supported,
                )
            )
            finishPairing(gateway, target.host, target.port, pin, serverVersion, response)
        } catch (error: ApiException) {
            failPair(error.code)
        }
    }

    private suspend fun completeClaim(
        gateway: GatewayApi,
        host: String,
        port: Int,
        code: String,
        pin: String,
    ) {
        _state.update { it.copy(pair = it.pair.copy(phase = PairStatus.Phase.Pairing, pin = pin)) }
        try {
            val response = gateway.claim(
                ClaimRequest(
                    code = code.trim(),
                    deviceId = secure.deviceId(),
                    deviceName = deviceName(),
                    appVersion = appVersion,
                    proto = 1,
                    platform = "android",
                )
            )
            finishPairing(gateway, host, port, pin, "", response)
        } catch (error: ApiException) {
            failPair(error.code)
        }
    }

    private fun finishPairing(
        gateway: GatewayApi,
        host: String,
        port: Int,
        pin: String,
        serverVersion: String,
        response: PairResponse,
    ) {
        if (!response.ok || response.token.isBlank()) {
            failPair(ErrorCodes.MobTokenInvalid)
            return
        }
        secure.token = response.token
        secure.refreshToken = response.refreshToken
        secure.tokenExpiresAtMs = System.currentTimeMillis() + response.expiresIn * 1000L
        secure.role = response.role
        secure.host = host
        secure.port = port
        secure.pin = pin
        secure.pcName = serverVersion
        secure.deviceName = response.deviceName.ifBlank { deviceName() }
        recent.remember(host, port, pin, serverVersion.ifBlank { "OBS_Helper" })
        settings.lastName = serverVersion
        _state.update {
            it.copy(
                paired = true,
                host = host,
                port = port,
                pin = pin,
                pcName = serverVersion,
                role = response.role,
                pair = PairStatus(phase = PairStatus.Phase.Done, deviceId = response.deviceId, pin = pin),
            )
        }
        log("配对成功：${response.deviceId}")
        connect()
    }

    private fun failPair(code: String) {
        _state.update { it.copy(pair = it.pair.copy(phase = PairStatus.Phase.Failed, errorCode = code)) }
        log("配对失败：$code")
    }

    private fun protocolCompatible(current: Int, min: Int, max: Int): Boolean {
        val version = if (current > 0) current else 1
        val low = if (min > 0) min else 1
        val high = if (max > 0) max else low
        return version in low..high
    }

    private fun hasPermission(permission: String): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(context, permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun deviceName(): String =
        settings.deviceName.ifBlank { secure.deviceName.ifBlank { android.os.Build.MODEL ?: "Android" } }

    fun setDeviceName(name: String) {
        settings.deviceName = name.trim()
        scope.launch {
            val id = secure.deviceId()
            runCatching { withAuth { gateway, token -> gateway.patchDevice(token, id, DevicePatchRequest(name = name.trim())) } }
            loadDevices()
        }
    }

    // ------------------------------------------------------------- 状态与诊断

    fun refreshHealth() {
        scope.launch {
            runCatching { withAuth { gateway, token -> gateway.health(token) } }
                .onSuccess { _state.update { state -> state.copy(health = it) } }
                .onFailure { error ->
                    val code = (error as? ApiException)?.code ?: ErrorCodes.LocalNetwork
                    if (code != ErrorCodes.LocalTimeout) setError(code)
                }
        }
    }

    fun refreshCapabilities() {
        scope.launch {
            runCatching { withAuth { gateway, token -> gateway.capabilities(token) } }
                .onSuccess { response -> applyCapabilities(response) }
        }
    }

    private fun applyCapabilities(response: CapabilitiesResponse) {
        _state.update {
            it.copy(
                capabilities = Capabilities.normalize(response.capabilities),
                commands = response.commands,
            )
        }
    }

    fun refreshCameraSessions() {
        scope.launch {
            runCatching { withAuth { gateway, token -> gateway.cameraSessions(token) } }
                .onSuccess { response -> _state.update { it.copy(cameras = response.sessions) } }
        }
    }

    fun refreshSnapshot() {
        sendCommand("state.get")
    }

    fun clearError() = _state.update { it.copy(lastError = "") }

    private fun setError(code: String) = _state.update { it.copy(lastError = code) }

    private fun log(text: String) {
        Log.i(Tag, text)
        _state.update { state ->
            val entry = LogEntry(System.currentTimeMillis(), text)
            state.copy(log = (listOf(entry) + state.log).take(MaxLog))
        }
    }

    fun logClient(text: String) = log(text)

    private suspend fun healthLoop() {
        while (true) {
            delay(10_000)
            if (_state.value.online) {
                runCatching { withAuth { gateway, token -> gateway.health(token) } }
                    .onSuccess { health -> _state.update { it.copy(health = health) } }
            }
        }
    }

    // ------------------------------------------------------------- 命令

    fun sendCommand(command: String, params: Map<String, JsonElement> = emptyMap()) {
        scope.launch {
            val active = channel
            if (active == null || _state.value.link !is LinkState.Online) {
                setError(ErrorCodes.LocalNetwork)
                return@launch
            }
            val result = active.command(command, params)
            if (!result.ok) {
                setError(result.code)
                log("命令 $command 失败：${result.code}")
            }
        }
    }

    fun setScene(scene: String) = sendCommand(
        "scene.set",
        buildJsonObject { put("scene", scene) },
    )

    fun toggleSource(scene: String, sceneItemId: Int, enabled: Boolean) = sendCommand(
        "source.toggle",
        buildJsonObject {
            put("scene", scene)
            put("sceneItemId", sceneItemId)
            put("enabled", enabled)
        },
    )

    fun setAudioMuted(input: String, muted: Boolean) = sendCommand(
        "audio.mute",
        buildJsonObject {
            put("input", input)
            put("muted", muted)
        },
    )

    fun setAudioVolume(input: String, volumeDb: Double) = sendCommand(
        "audio.volume",
        buildJsonObject {
            put("input", input)
            put("volumeDb", volumeDb)
        },
    )

    fun toggleRecord() = sendCommand("record.toggle")

    // PC 端把开始/停止推流标成破坏性动作，必须带 confirm（用户的点击本身就是确认）。
    fun startStreamOutput() = sendCommand("stream.start", buildJsonObject { put("confirm", true) })

    fun stopStreamOutput() = sendCommand("stream.stop", buildJsonObject { put("confirm", true) })

    fun toggleVirtualCam() = sendCommand("virtualcam.toggle")

    fun toggleStudio() = sendCommand("studio.toggle")

    fun saveReplay() = sendCommand("replay.save")

    fun teleprompterPlay() = sendCommand("teleprompter.play")

    fun teleprompterPause() = sendCommand("teleprompter.pause")

    fun teleprompterRestart() = sendCommand("teleprompter.restart")

    fun teleprompterOffset(offset: Double) = sendCommand(
        "teleprompter.offset",
        buildJsonObject { put("offset", offset) },
    )

    fun teleprompterSpeed(speed: Int) = sendCommand(
        "teleprompter.speed",
        buildJsonObject { put("speed", speed) },
    )

    fun teleprompterFont(size: Int) = sendCommand(
        "teleprompter.font",
        buildJsonObject { put("fontSize", size) },
    )

    fun teleprompterMirror(mirror: Boolean) = sendCommand(
        "teleprompter.mirror",
        buildJsonObject { put("mirror", mirror) },
    )

    // ------------------------------------------------------------- 摄像头会话

    private var busyAtMs = 0L

    fun startCamera() {
        log("开始推流：busy=${_state.value.busy} online=${_state.value.online}")
        if (_state.value.busy) {
            // busy 只在一次请求内有效；超过 30 秒视为残留（例如上一次协程被系统杀掉），
            // 否则按钮会永久点不动且没有任何日志。
            if (System.currentTimeMillis() - busyAtMs < 30_000) {
                log("开始推流被忽略：上一次操作还没结束")
                return
            }
            log("busy 状态超时，已自动复位")
            _state.update { it.copy(busy = false) }
        }
        if (!hasPermission(android.Manifest.permission.CAMERA)) {
            setError(ErrorCodes.LocalPermission)
            return
        }
        if (settings.withAudio && !hasPermission(android.Manifest.permission.RECORD_AUDIO)) {
            setError(ErrorCodes.LocalPermission)
            return
        }
        busyAtMs = System.currentTimeMillis()
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val qualityId = settings.qualityId
                suspend fun create() = withAuth { gateway, token ->
                    gateway.createCameraSession(
                        token,
                        CameraRequest(
                            cameraId = "cam1",
                            qualityId = qualityId,
                            layout = Layouts.normalize(settings.layout),
                            withAudio = settings.withAudio,
                            protocol = settings.protocol,
                        ),
                    )
                }
                // 先幂等清掉同名旧会话再开：否则「先建后删」会让 OBS 源先指向旧 key、
                // 新会话的 key 又没写回去，OBS 就一直打开一个已经没人的路径。
                runCatching { withAuth { gateway, token -> gateway.deleteCameraSession(token, "cam1") } }
                // 重装 App / 上次进程被杀时，电脑端可能还留着同名的旧会话，再开就会 409 MULTI_LIMIT。
                // DELETE 是幂等的：先清掉 cam1 再重试一次，用户不需要去电脑上手动停。
                val session = try {
                    create()
                } catch (error: ApiException) {
                    // 退出 App 时没来得及 DELETE，电脑端会留下 cam1：
                    // 可能是 409 MULTI_LIMIT，也可能是清理过程中拿到空响应（APP_PROTOCOL）。
                    // 两种情况都做一次「删干净 → 等一下 → 再建」的自愈。
                    log("开摄像头失败（${error.code}），清理旧会话后重试一次")
                    runCatching { withAuth { gateway, token -> gateway.deleteCameraSession(token, "cam1") } }
                    delay(1_200)
                    create()
                }
                if (!session.ok || session.publish.url.isBlank()) {
                    setError(ErrorCodes.CamStreamTimeout)
                    return@launch
                }
                currentSession = session
                _state.update { it.copy(cameraStatus = null) }
                StreamingService.start(
                    context,
                    StreamConfig(
                        url = session.publish.url,
                        passphrase = session.publish.passphrase,
                        quality = Qualities.parse(session.qualityId),
                        withAudio = session.withAudio,
                        protocol = session.protocol,
                    ),
                )
                startStatusPolling(session.cameraId)
            } catch (error: ApiException) {
                setError(error.code)
                log("开摄像头失败：${error.code}")
            } catch (error: Throwable) {
                // 非 HTTP 异常（例如前台服务被系统拒绝启动）以前会静默逃逸：界面只留下一个
                // 上一条的「未知错误」，用户点了像没反应。这里必须把类名与消息记下来。
                Log.e(Tag, "startCamera failed", error)
                setError(ErrorCodes.LocalUnknown)
                log("开摄像头失败（${error.javaClass.simpleName}）：${error.message}")
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun stopCamera() {
        val session = currentSession
        currentSession = null
        statusJob?.cancel()
        statusJob = null
        stopStreamingService()
        if (session != null) {
            scope.launch {
                runCatching { withAuth { gateway, token -> gateway.deleteCameraSession(token, session.cameraId) } }
                    .onSuccess { log("已停止摄像头会话") }
                    .onFailure { log("停止会话失败：${(it as? ApiException)?.code}") }
                _state.update { it.copy(cameraStatus = null) }
            }
        }
    }

    /** 改布局：只改 PC 侧画面布局，不中断推流。 */
    fun updateLayout(layout: String) {
        settings.layout = layout
        val session = currentSession ?: return
        scope.launch {
            runCatching {
                withAuth { gateway, token ->
                    gateway.patchCameraSession(token, session.cameraId, CameraPatchRequest(layout = layout))
                }
            }.onFailure { log("改布局失败：${(it as? ApiException)?.code}") }
        }
    }

    /** 改画质/音频：需要重开会话并重连推流。 */
    fun updateQuality(qualityId: String, withAudio: Boolean) {
        settings.qualityId = qualityId
        settings.withAudio = withAudio
        val session = currentSession ?: return
        if (!runtime.active) return
        scope.launch {
            _state.update { it.copy(busy = true) }
            plannedStop = true
            try {
                stopStreamingService()
                delay(400)
                val patched = withAuth { gateway, token ->
                    gateway.patchCameraSession(
                        token,
                        session.cameraId,
                        CameraPatchRequest(qualityId = qualityId, withAudio = withAudio),
                    )
                }
                currentSession = patched
                StreamingService.start(
                    context,
                    StreamConfig(
                        url = patched.publish.url,
                        passphrase = patched.publish.passphrase,
                        quality = Qualities.parse(patched.qualityId),
                        withAudio = patched.withAudio,
                        protocol = patched.protocol,
                    ),
                )
                // 重开会话后状态轮询要重新挂上（旧循环在服务停止时就退出了）。
                startStatusPolling(patched.cameraId)
            } catch (error: ApiException) {
                setError(error.code)
            } finally {
                plannedStop = false
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /**
     * 停前台服务：只有服务确实在跑时才发 Intent。
     * Android 8+ 在后台对未运行的 Service 调 startService 会抛 IllegalStateException。
     */
    private fun stopStreamingService() {
        if (!runtime.active) return
        runCatching { StreamingService.stop(context) }
            .onFailure { log("停止前台服务失败：${it.javaClass.simpleName}") }
    }

    private fun startStatusPolling(cameraId: String) {
        statusJob?.cancel()
        statusJob = scope.launch {
            while (true) {
                delay(2_000)
                if (!runtime.active) break
                runCatching { withAuth { gateway, token -> gateway.cameraStatus(token, cameraId) } }
                    .onSuccess { status -> _state.update { it.copy(cameraStatus = status) } }
            }
        }
    }

    private fun watchRuntime() {
        if (streamWatchStarted) return
        streamWatchStarted = true
        scope.launch {
            runtime.state.collect { state ->
                maybeDowngrade(state)
                val wasRunning = lastPhase == StreamState.Phase.Live || lastPhase == StreamState.Phase.Connecting
                lastPhase = state.phase
                val unexpectedStop = !state.running &&
                    wasRunning &&
                    state.phase == StreamState.Phase.Idle &&
                    currentSession != null &&
                    !plannedStop
                if (unexpectedStop) {
                    // 前台服务被系统或用户从通知栏停掉：同步清理电脑端会话，避免 OBS 里留下黑屏源。
                    val session = currentSession
                    currentSession = null
                    statusJob?.cancel()
                    log("推流意外停止，已清理电脑端会话")
                    if (session != null) {
                        runCatching { withAuth { gateway, token -> gateway.deleteCameraSession(token, session.cameraId) } }
                    }
                }
                if (state.phase == StreamState.Phase.Failed && currentSession != null) {
                    setError(state.errorCode.ifBlank { ErrorCodes.LocalStream })
                    log("推流失败：${state.errorCode} ${state.errorDetail}")
                    val session = currentSession
                    currentSession = null
                    statusJob?.cancel()
                    if (session != null) {
                        runCatching { withAuth { gateway, token -> gateway.deleteCameraSession(token, session.cameraId) } }
                    }
                }
            }
        }
    }

    /**
     * 拥塞 3 次（≈3 秒）连续命中且还没到最低档时，自动降一档并重开会话（规划 §7.3）。
     * 只在用户开启「拥塞时自动降档」时生效，降档会写日志，不做静默行为。
     */
    private fun maybeDowngrade(state: StreamState) {
        if (!settings.autoDowngrade || state.phase != StreamState.Phase.Live || currentSession == null) {
            congestionHits = 0
            return
        }
        if (!state.congestion) {
            congestionHits = 0
            return
        }
        congestionHits++
        if (congestionHits < 3) return
        congestionHits = 0
        val next = Qualities.downgrade(state.quality) ?: return
        log("网络拥塞，自动降档到 ${next.label}")
        updateQuality(next.id, state.withAudio)
    }

    // ------------------------------------------------------------- 设备

    fun loadDevices() {
        scope.launch {
            runCatching { withAuth { gateway, token -> gateway.devices(token) } }
                .onSuccess { response -> _state.update { it.copy(devices = response.devices) } }
        }
    }

    fun renameDevice(deviceId: String, name: String) {
        scope.launch {
            runCatching {
                withAuth { gateway, token -> gateway.patchDevice(token, deviceId, DevicePatchRequest(name = name)) }
            }.onSuccess { loadDevices() }
                .onFailure { setError((it as? ApiException)?.code ?: ErrorCodes.LocalNetwork) }
        }
    }

    fun deleteDevice(deviceId: String) {
        scope.launch {
            runCatching { withAuth { gateway, token -> gateway.deleteDevice(token, deviceId) } }
                .onSuccess { loadDevices() }
                .onFailure { setError((it as? ApiException)?.code ?: ErrorCodes.LocalNetwork) }
        }
    }

    fun revokeSelf() {
        scope.launch {
            runCatching { withAuth { gateway, token -> gateway.revokeSelf(token) } }
            logout(revoke = false)
        }
    }

    fun logout(revoke: Boolean) {
        stopCamera()
        channel?.stop()
        channel = null
        channelJobs.forEach { it.cancel() }
        channelJobs.clear()
        if (revoke) {
            scope.launch { runCatching { withAuth { gateway, token -> gateway.revokeSelf(token) } } }
        }
        secure.clearPairing()
        api = null
        _state.update {
            UiState(
                paired = false,
                host = "",
                port = PairLink.DefaultGatewayPort,
                pair = PairStatus(),
                log = it.log,
            )
        }
        log("已解除配对")
    }

    /** 监看用 JPEG 帧；服务端未实现 / 未开启能力位时抛 ApiException。 */
    suspend fun fetchPreviewFrame(fps: Int): ByteArray =
        withAuth { gateway, token -> gateway.previewJpeg(token, fps) }

    fun runtime(): StreamRuntime = runtime

    fun settingsStore(): SettingsStore = settings

    fun secureStore(): SecureStore = secure

    fun recentDevices() = recent.list()

    fun forgetRecent(host: String, port: Int) = recent.forget(host, port)

    private companion object {
        const val Tag = "AppRepository"
        const val MaxLog = 120
    }
}

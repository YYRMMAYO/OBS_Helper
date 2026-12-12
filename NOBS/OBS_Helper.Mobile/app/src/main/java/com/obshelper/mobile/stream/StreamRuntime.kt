package com.obshelper.mobile.stream

import android.content.Context
import android.util.Log
import android.view.SurfaceView
import com.obshelper.mobile.model.ErrorCodes
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.extrasources.CameraXSource
import com.pedro.library.base.StreamBase
import com.pedro.library.rtmp.RtmpStream
import com.pedro.library.srt.SrtStream
import com.pedro.library.util.streamclient.SrtStreamClient
import com.pedro.library.util.streamclient.WhipStreamClient
import com.pedro.library.whip.WhipStream
import com.pedro.srt.srt.packets.control.handshake.EncryptionType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** 一次推流的参数（来自 PC 的 camera session）。 */
data class StreamConfig(
    val url: String,
    val passphrase: String? = null,
    val quality: VideoQuality = Qualities.Hd720,
    val withAudio: Boolean = true,
    val protocol: String = "srt",
    val whipToken: String? = null,
)

/** 推流运行状态（服务与界面共用同一份）。 */
data class StreamState(
    val phase: Phase = Phase.Idle,
    val quality: VideoQuality = Qualities.Hd720,
    val protocol: String = "srt",
    val withAudio: Boolean = true,
    val muted: Boolean = false,
    val frontCamera: Boolean = false,
    val torch: Boolean = false,
    val zoom: Float = 1f,
    val bitrateKbps: Int = 0,
    val fps: Int = 0,
    val droppedFrames: Long = 0,
    val congestion: Boolean = false,
    val startedAtMs: Long = 0L,
    val errorCode: String = "",
    val errorDetail: String = "",
) {
    enum class Phase {
        /** 什么都没开。 */
        Idle,

        /** 相机已打开、只在本地预览，没有推流。 */
        Preview,

        /** 已发起推流，等待握手。 */
        Connecting,

        /** 正在推流。 */
        Live,

        /** 上一次尝试失败（错误码在 errorCode）。 */
        Failed,
    }

    val running: Boolean get() = phase == Phase.Connecting || phase == Phase.Live
    val previewing: Boolean get() = phase == Phase.Preview || running
}

/**
 * CameraX + RootEncoder 的统一封装。
 *
 * 关键设计：**预览与推流是两件事**。
 * - 进入摄像头页先 [prepare]：开相机、配置编码器、把画面渲染到 SurfaceView，本地可见；
 * - 点「开始推流」才 [start]：复用同一条编码管线，只是多连一个 SRT 端；
 * - 停止推流回到 [stopPublishing]，预览继续，用户随时能看到画面；
 * - 离开页面 [release] 才真正释放相机与编码器。
 */
class StreamRuntime(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(StreamState())
    val state: StateFlow<StreamState> = _state

    private var stream: StreamBase? = null

    // 上一次 stopStream() 之后 RootEncoder 内部状态未必立刻回到 Idle，
    // 直接 startStream 会抛 "Stream already started..."。停过一次就重建管线。
    private var needsRebuild = false
    private var cameraSource: CameraXSource? = null
    private var micSource: MicrophoneSource? = null
    private var statsJob: Job? = null
    private var previewView: SurfaceView? = null
    private var preparedQuality: VideoQuality? = null
    private var preparedAudio: Boolean = false
    private var preparedProtocol: String = ""

    private var lastConfig: StreamConfig? = null
    private var autoRetried = false
    private val busy = AtomicBoolean(false)

    val active: Boolean get() = _state.value.running

    /** 打开相机并本地预览；重复调用只会切换画质/音频并保持预览。 */
    fun prepare(
        surfaceView: SurfaceView?,
        quality: VideoQuality = Qualities.Hd720,
        withAudio: Boolean = true,
        protocol: String = "srt",
    ) {
        if (surfaceView != null) previewView = surfaceView
        if (_state.value.previewing &&
            preparedQuality?.id == quality.id &&
            preparedAudio == withAudio &&
            preparedProtocol == protocol
        ) {
            // 参数没变：只补挂预览（例如从后台回来 surface 重新创建）。
            attachPreviewInternal()
            return
        }
        if (!busy.compareAndSet(false, true)) return
        try {
            releaseInternal(resetState = false)
            val checker = connectChecker()
            val camera = CameraXSource(context)
            val mic = MicrophoneSource()
            val created: StreamBase = when (protocol.lowercase()) {
                "rtmp" -> RtmpStream(context, checker, camera, mic)
                "whip" -> WhipStream(context, checker, camera, mic)
                else -> SrtStream(context, checker, camera, mic)
            }
            camera.setRequiredResolution(android.util.Size(quality.width, quality.height))
            // 推流画面固定 16:9 横屏（与电脑画布一致）：不允许跟着手机重力方向自动旋转，
            // 否则竖着拿手机时 RootEncoder 会把编码尺寸翻成 9:16，OBS 里就「比例不对」。
            runCatching { created.setOrientation(0) }
            val videoOk = created.prepareVideo(quality.width, quality.height, quality.fps, quality.bitrateKbps * 1000, 0)
            val audioOk = if (withAudio) created.prepareAudio(128_000, true, 48_000) else true
            if (!videoOk || !audioOk) {
                runCatching { created.release() }
                fail(ErrorCodes.LocalCamera, "encoder not supported", keepPreview = false)
                return
            }
            stream = created
            cameraSource = camera
            micSource = mic
            preparedQuality = quality
            preparedAudio = withAudio
            preparedProtocol = protocol
            _state.value = _state.value.copy(
                phase = StreamState.Phase.Preview,
                quality = quality,
                protocol = protocol,
                withAudio = withAudio,
                bitrateKbps = 0,
                fps = 0,
                droppedFrames = 0,
                congestion = false,
                startedAtMs = 0L,
                errorCode = "",
                errorDetail = "",
            )
            attachPreviewInternal()
        } catch (error: SecurityException) {
            fail(ErrorCodes.LocalPermission, error.message.orEmpty(), keepPreview = false)
        } catch (error: Throwable) {
            Log.w(Tag, "prepare failed", error)
            fail(ErrorCodes.LocalCamera, error.message.orEmpty(), keepPreview = false)
        } finally {
            busy.set(false)
        }
    }

    /** 开始推流：复用已准备的管线；没准备过就按 config 准备。 */
    fun start(config: StreamConfig) {
        if (_state.value.running) return
        lastConfig = config
        autoRetried = false
        if (preparedQuality?.id != config.quality.id ||
            preparedAudio != config.withAudio ||
            preparedProtocol != config.protocol.lowercase() ||
            stream == null
        ) {
            prepare(previewView, config.quality, config.withAudio, config.protocol)
        }
        // RootEncoder 的 startStream 在上一次 stopStream 还没落地时会抛
        // "Stream already started, stopStream before startStream again"。
        // 所以只要检测到还处在 streaming 状态，就整条管线重建，不复用。
        if (stream != null && needsRebuild) {
            releaseInternal(resetState = false)
            prepare(previewView, config.quality, config.withAudio, config.protocol)
            needsRebuild = false
        }
        val active = stream
        if (active == null) {
            fail(ErrorCodes.LocalStream, "stream not prepared", keepPreview = false)
            return
        }
        try {
            when (val client = active.getStreamClient()) {
                is SrtStreamClient -> {
                    config.passphrase?.takeIf { it.isNotBlank() }?.let {
                        client.setPassphrase(it, encryptionFor(it))
                    }
                    client.setLatency(300)
                }
                is WhipStreamClient -> {
                    config.whipToken?.takeIf { it.isNotBlank() }?.let { client.setAuthorization("Bearer $it") }
                }
                else -> Unit
            }
            _state.value = _state.value.copy(
                phase = StreamState.Phase.Connecting,
                quality = config.quality,
                protocol = config.protocol,
                withAudio = config.withAudio,
                errorCode = "",
                errorDetail = "",
                startedAtMs = 0L,
            )
            active.startStream(config.url)
            startStats()
        } catch (error: Throwable) {
            Log.w(Tag, "start failed", error)
            // 典型的 "Stream already started"：重建管线再试一次。
            runCatching {
                releaseInternal(resetState = false)
                prepare(previewView, config.quality, config.withAudio, config.protocol)
                stream?.startStream(config.url)
                startStats()
            }.onFailure {
                Log.w(Tag, "retry failed", it)
                fail(ErrorCodes.LocalStream, it.message.orEmpty(), keepPreview = true)
            }
        }
    }

    /** 停止推流但保留预览。 */
    fun stopPublishing() {
        statsJob?.cancel()
        statsJob = null
        val current = stream
        if (current != null) {
            runCatching { current.stopStream() }
            // 停过一次就重建管线：RootEncoder 内部状态未必立刻回到 Idle。
            needsRebuild = true
        }
        _state.value = _state.value.copy(
            phase = if (stream != null) StreamState.Phase.Preview else StreamState.Phase.Idle,
            bitrateKbps = 0,
            fps = 0,
            congestion = false,
            startedAtMs = 0L,
            errorCode = "",
            errorDetail = "",
        )
    }

    /** 释放相机与编码器（离开摄像头页时调用）。 */
    fun release() {
        releaseInternal(resetState = true)
    }

    fun attachPreview(view: SurfaceView) {
        previewView = view
        attachPreviewInternal()
    }

    /** 页面离开：只解绑渲染，不销毁管线（推流中切后台要继续）。 */
    fun detachPreview() {
        previewView = null
        if (!_state.value.running) return
        stream?.let { runCatching { it.stopPreview(false) } }
    }

    fun switchCamera() {
        val camera = cameraSource ?: return
        runCatching {
            camera.switchCamera()
            val front = camera.getCameraFacing() == android.hardware.camera2.CameraMetadata.LENS_FACING_FRONT
            _state.value = _state.value.copy(frontCamera = front)
        }
    }

    fun toggleTorch() {
        val camera = cameraSource ?: return
        val enable = !_state.value.torch
        runCatching {
            if (enable) camera.enableLantern() else camera.disableLantern()
            _state.value = _state.value.copy(torch = enable)
        }.onFailure { _state.value = _state.value.copy(torch = false) }
    }

    fun setZoom(ratio: Float) {
        val camera = cameraSource ?: return
        val range = runCatching { camera.getZoomRange() }.getOrNull()
        val target = if (range != null) ratio.coerceIn(range.lower, range.upper) else ratio
        runCatching { camera.setZoom(target) }
        _state.value = _state.value.copy(zoom = target)
    }

    fun setMuted(muted: Boolean) {
        val mic = micSource ?: return
        runCatching { if (muted) mic.mute() else mic.unMute() }
        _state.value = _state.value.copy(muted = muted)
    }

    /** 清掉上一次失败的提示（用户关掉错误条时调用），不改变当前预览/推流状态。 */
    fun clearError() {
        if (_state.value.phase == StreamState.Phase.Failed) return
        if (_state.value.errorCode.isBlank()) return
        _state.value = _state.value.copy(errorCode = "", errorDetail = "")
    }

    fun setBitrateOnFly(kbps: Int) {
        stream?.let { runCatching { it.setVideoBitrateOnFly(kbps * 1000) } }
    }

    // ------------------------------------------------------------------ 内部

    private fun attachPreviewInternal() {
        val view = previewView ?: return
        val current = stream ?: return
        runCatching { current.startPreview(view) }
            .onFailure { Log.w(Tag, "startPreview failed", it) }
    }

    private fun startStats() {
        statsJob?.cancel()
        statsJob = scope.launch {
            var previousBytes = 0L
            while (true) {
                delay(1_000)
                val current = stream ?: break
                val client = current.getStreamClient()
                val bytes = runCatching { client.getBytesSend() }.getOrDefault(0L)
                val delta = (bytes - previousBytes).coerceAtLeast(0L)
                previousBytes = bytes
                val kbps = ((delta * 8) / 1000).toInt()
                val dropped = runCatching { client.getDroppedVideoFrames() }.getOrDefault(0L)
                val congested = runCatching { client.hasCongestion(0.2f) }.getOrDefault(false)
                _state.value = _state.value.copy(
                    bitrateKbps = kbps,
                    droppedFrames = dropped,
                    congestion = congested,
                    fps = if (kbps > 0) _state.value.quality.fps else 0,
                )
            }
        }
    }

    private fun connectChecker() = object : ConnectChecker {
        override fun onConnectionStarted(url: String) {
            _state.value = _state.value.copy(phase = StreamState.Phase.Connecting)
        }

        override fun onConnectionSuccess() {
            _state.value = _state.value.copy(
                phase = StreamState.Phase.Live,
                startedAtMs = System.currentTimeMillis(),
                errorCode = "",
                errorDetail = "",
            )
        }

        override fun onConnectionFailed(reason: String) {
            // 刚重建会话时，电脑端鉴权服务可能还没来得及登记新的 stream key，
            // mediamtx 会回 SRT_REJ_PEER（对端拒绝）。稍等再自动重试一次，
            // 用户不需要自己点第二次。
            val transient = reason.contains("SRT_REJ", ignoreCase = true) ||
                reason.contains("Connection refused", ignoreCase = true)
            if (transient && !autoRetried) {
                autoRetried = true
                _state.value = _state.value.copy(phase = StreamState.Phase.Connecting)
                scope.launch {
                    delay(1_800)
                    val cfg = lastConfig
                    if (cfg != null && _state.value.phase == StreamState.Phase.Connecting) {
                        runCatching {
                            releaseInternal(resetState = false)
                            prepare(previewView, cfg.quality, cfg.withAudio, cfg.protocol)
                            stream?.startStream(cfg.url)
                        }.onFailure {
                            autoRetried = false
                            fail(ErrorCodes.LocalStream, it.message.orEmpty(), keepPreview = true)
                        }
                    } else {
                        autoRetried = false
                    }
                }
                return
            }
            autoRetried = false
            fail(ErrorCodes.LocalStream, reason, keepPreview = true)
        }

        override fun onDisconnect() {
            if (_state.value.phase == StreamState.Phase.Live ||
                _state.value.phase == StreamState.Phase.Connecting
            ) {
                _state.value = _state.value.copy(
                    phase = if (stream != null) StreamState.Phase.Preview else StreamState.Phase.Idle,
                    bitrateKbps = 0,
                    fps = 0,
                )
            }
        }

        override fun onAuthError() = fail(ErrorCodes.LocalAuth, "auth error", keepPreview = true)

        override fun onAuthSuccess() = Unit
    }

    private fun fail(code: String, detail: String, keepPreview: Boolean) {
        _state.value = _state.value.copy(
            phase = if (keepPreview && stream != null) StreamState.Phase.Preview else StreamState.Phase.Failed,
            errorCode = code,
            errorDetail = detail.take(200),
            bitrateKbps = 0,
            fps = 0,
        )
        statsJob?.cancel()
        statsJob = null
    }

    private fun releaseInternal(resetState: Boolean) {
        statsJob?.cancel()
        statsJob = null
        val current = stream
        stream = null
        cameraSource = null
        micSource = null
        preparedQuality = null
        preparedAudio = false
        preparedProtocol = ""
        if (current != null) {
            runCatching { current.stopStream() }
            runCatching { current.stopPreview(true) }
            runCatching { current.release() }
        }
        if (resetState) {
            _state.value = StreamState(
                quality = _state.value.quality,
                protocol = _state.value.protocol,
                withAudio = _state.value.withAudio,
            )
        }
    }

    private fun encryptionFor(passphrase: String): EncryptionType = when {
        passphrase.length <= 22 -> EncryptionType.AES128
        passphrase.length <= 38 -> EncryptionType.AES192
        else -> EncryptionType.AES256
    }

    private companion object {
        const val Tag = "StreamRuntime"
    }
}

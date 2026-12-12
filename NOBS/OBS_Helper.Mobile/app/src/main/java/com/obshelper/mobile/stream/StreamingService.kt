package com.obshelper.mobile.stream

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.obshelper.mobile.MainActivity
import com.obshelper.mobile.MobileApp
import com.obshelper.mobile.R
import com.obshelper.mobile.core.Formats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 推流前台服务（camera + microphone）。
 *
 * Android 14+ 要求 camera/microphone 类型的前台服务只能在 App 可见时启动，
 * 因此「开始推流」一定来自用户点击，不做后台自启。
 */
class StreamingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val runtime: StreamRuntime
        get() = (application as MobileApp).graph.runtime

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.ensure(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ActionStop -> {
                stopStreaming()
                return START_NOT_STICKY
            }
        }
        val config = intent?.let { parseConfig(it) }
        if (config == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat(buildNotification(runtime.state.value), config.withAudio)
        acquireLocks()
        runtime.start(config)
        observeJob?.cancel()
        observeJob = scope.launch {
            runtime.state.collectLatest { state ->
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NotificationId, buildNotification(state))
                if (state.phase == StreamState.Phase.Failed) {
                    stopStreaming()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observeJob?.cancel()
        releaseLocks()
        scope.cancel()
        runtime.stopPublishing()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    private fun stopStreaming() {
        // 只停推流，保留相机预览（界面层决定何时释放相机）。
        runtime.stopPublishing()
        releaseLocks()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundCompat(notification: Notification, withAudio: Boolean) {
        // Android 14+ 要求声明的前台服务类型与已授予权限一致；
        // 不带音频时只用 camera 类型，避免因缺少 RECORD_AUDIO 抛 SecurityException。
        val types = if (withAudio) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(this, NotificationId, notification, types)
            } else {
                startForeground(NotificationId, notification)
            }
        } catch (error: SecurityException) {
            Log.w("StreamingService", "startForeground rejected", error)
            stopStreaming()
        }
    }

    private fun buildNotification(state: StreamState): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    NotificationChannels.Streaming,
                    getString(R.string.notif_channel_streaming),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    setShowBadge(false)
                    description = getString(R.string.notif_channel_streaming_desc)
                }
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, StreamingService::class.java).setAction(ActionStop),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = when (state.phase) {
            StreamState.Phase.Live -> getString(R.string.notif_streaming_live, state.quality.label)
            StreamState.Phase.Connecting -> getString(R.string.notif_streaming_connecting)
            StreamState.Phase.Failed -> getString(R.string.notif_streaming_failed)
            StreamState.Phase.Preview -> getString(R.string.notif_streaming_idle)
            StreamState.Phase.Idle -> getString(R.string.notif_streaming_idle)
        }
        val detail = when (state.phase) {
            StreamState.Phase.Live -> getString(
                R.string.notif_streaming_detail,
                Formats.bitrate(state.bitrateKbps),
                Formats.duration(state.startedAtMs.takeIf { it > 0 }?.let { (System.currentTimeMillis() - it) / 1000 } ?: 0),
            )
            else -> getString(R.string.notif_streaming_hint)
        }
        return NotificationCompat.Builder(this, NotificationChannels.Streaming)
            .setSmallIcon(R.drawable.ic_stat_stream)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .addAction(R.drawable.ic_stat_stream, getString(R.string.notif_stop), stop)
            .build()
    }

    private fun acquireLocks() {
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OBSHelper:stream").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
        val wifi = applicationContext.getSystemService(WifiManager::class.java)
        wifiLock = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "OBSHelper:wifi")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
    }

    companion object {
        private const val ActionStart = "com.obshelper.mobile.stream.START"
        private const val ActionStop = "com.obshelper.mobile.stream.STOP"
        private const val ExtraUrl = "url"
        private const val ExtraPassphrase = "passphrase"
        private const val ExtraQuality = "quality"
        private const val ExtraAudio = "withAudio"
        private const val ExtraProtocol = "protocol"
        private const val ExtraWhipToken = "whipToken"
        private const val NotificationId = 0x0B5

        fun start(context: Context, config: StreamConfig) {
            val intent = Intent(context, StreamingService::class.java).apply {
                action = ActionStart
                putExtra(ExtraUrl, config.url)
                putExtra(ExtraPassphrase, config.passphrase)
                putExtra(ExtraQuality, config.quality.id)
                putExtra(ExtraAudio, config.withAudio)
                putExtra(ExtraProtocol, config.protocol)
                putExtra(ExtraWhipToken, config.whipToken)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, StreamingService::class.java).setAction(ActionStop))
        }

        private fun parseConfig(intent: Intent): StreamConfig? {
            val url = intent.getStringExtra(ExtraUrl)?.takeIf { it.isNotBlank() } ?: return null
            return StreamConfig(
                url = url,
                passphrase = intent.getStringExtra(ExtraPassphrase),
                quality = Qualities.parse(intent.getStringExtra(ExtraQuality)),
                withAudio = intent.getBooleanExtra(ExtraAudio, true),
                protocol = intent.getStringExtra(ExtraProtocol) ?: "srt",
                whipToken = intent.getStringExtra(ExtraWhipToken),
            )
        }
    }
}

/** 通知渠道常量。 */
object NotificationChannels {
    const val Streaming = "obshelper.streaming"

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            Streaming,
            context.getString(R.string.notif_channel_streaming),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            description = context.getString(R.string.notif_channel_streaming_desc)
        }
        manager.createNotificationChannel(channel)
    }
}

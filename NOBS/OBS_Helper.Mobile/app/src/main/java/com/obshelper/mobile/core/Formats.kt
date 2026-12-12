package com.obshelper.mobile.core

/** 时间、码率、容量的展示格式，纯函数，便于单测。 */
object Formats {
    /** 秒 -> HH:MM:SS。 */
    fun duration(totalSeconds: Long): String {
        val safe = if (totalSeconds < 0) 0 else totalSeconds
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return "%02d:%02d:%02d".format(hours, minutes, seconds)
    }

    /** 毫秒 -> 1 位小数的毫秒或秒，用于 RTT。 */
    fun latency(ms: Long): String = when {
        ms < 0 -> "-"
        ms < 1000 -> "${ms}ms"
        else -> "%.1fs".format(ms / 1000.0)
    }

    /** kbps -> "2.5Mbps" / "800kbps"。 */
    fun bitrate(kbps: Int): String = when {
        kbps <= 0 -> "-"
        kbps >= 1000 -> "%.1fMbps".format(kbps / 1000.0)
        else -> "${kbps}kbps"
    }

    /** MB -> 人类可读。 */
    fun megabytes(mb: Double): String = when {
        mb < 0 -> "-"
        mb >= 1024 -> "%.1fGB".format(mb / 1024.0)
        else -> "%.0fMB".format(mb)
    }

    /** 0.37 -> "37%"。 */
    fun percent(ratio: Double): String = "${(ratio.coerceIn(0.0, 1.0) * 100).toInt()}%"
}

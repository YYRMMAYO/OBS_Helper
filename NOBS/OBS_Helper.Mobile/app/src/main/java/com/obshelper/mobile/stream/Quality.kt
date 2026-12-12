package com.obshelper.mobile.stream

/** 画质档位，与 PC 端 PhoneCameraQuality 的 id 一一对应（3.9.0 只提供 3 档横屏）。 */
data class VideoQuality(
    val id: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrateKbps: Int,
) {
    /** 界面展示：720p30 · 2.5Mbps */
    val label: String get() = "${height}p${fps}"
}

object Qualities {
    val Low540 = VideoQuality("540p30", 960, 540, 30, 1_200)
    val Hd720 = VideoQuality("720p30", 1280, 720, 30, 2_500)
    val Hd1080 = VideoQuality("1080p30", 1920, 1080, 30, 5_000)

    val all: List<VideoQuality> = listOf(Low540, Hd720, Hd1080)

    fun parse(id: String?): VideoQuality =
        all.firstOrNull { it.id.equals(id?.trim().orEmpty(), ignoreCase = true) } ?: Hd720

    /** 自动降档：1080p → 720p → 540p → 已是最低（返回 null）。 */
    fun downgrade(current: VideoQuality): VideoQuality? = when (current.id) {
        Hd1080.id -> Hd720
        Hd720.id -> Low540
        else -> null
    }

    fun index(id: String?): Int = all.indexOfFirst { it.id.equals(id?.trim().orEmpty(), true) }
}

/** 布局枚举（协议 §4.6），与 PC 端一致。 */
object Layouts {
    const val Fullscreen = "fullscreen"
    const val PipBottomRight = "pip-bottom-right"
    const val SideLeftThird = "side-left-third"
    const val PortraitCrop = "portrait-crop"

    val all: List<String> = listOf(Fullscreen, PipBottomRight, SideLeftThird, PortraitCrop)

    fun normalize(value: String?): String =
        all.firstOrNull { it.equals(value?.trim().orEmpty(), ignoreCase = true) } ?: Fullscreen
}

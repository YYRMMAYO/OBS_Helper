package com.obshelper.mobile.model

/**
 * 协议 v1 能力位（见 docs/V3.9.0_PROTOCOL_V1.md §1）。
 *
 * 未知能力位一律忽略；界面只渲染双方都声明、且服务端支持的能力。
 */
object Capabilities {
    const val CameraSrt = "camera.srt"
    const val CameraRtmp = "camera.rtmp"
    const val CameraWhip = "camera.whip"
    const val CameraAudio = "camera.audio"
    const val CameraLayout = "camera.layout"
    const val CameraQuality = "camera.quality"
    const val PreviewJpeg = "preview.jpeg"
    const val Teleprompter = "teleprompter"
    const val Multicam = "multicam"
    const val Devices = "devices"
    const val UploadResume = "upload.resume"
    const val Mdns = "mdns"
    const val PairShortcode = "pair.shortcode"

    /** 本 App 声明的能力位（配对时上报给 PC）。 */
    val supported: List<String> = listOf(
        CameraSrt,
        CameraRtmp,
        CameraAudio,
        CameraLayout,
        CameraQuality,
        PreviewJpeg,
        Teleprompter,
        Multicam,
        Devices,
    )

    /** 规范化：去空白、转小写、丢弃空项。 */
    fun normalize(raw: List<String>?): Set<String> =
        raw.orEmpty().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    /** 双方能力的交集，界面上只允许使用交集内的功能。 */
    fun intersect(server: Set<String>, client: Set<String> = normalize(supported)): Set<String> =
        server.intersect(client)
}

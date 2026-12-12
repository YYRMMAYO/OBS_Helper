package com.obshelper.mobile.session

/** 开播前检查的单项结果。 */
enum class CheckStatus { Pass, Warn, Fail }

data class CheckItem(val id: String, val status: CheckStatus)

/**
 * 开播前检查（纯逻辑，便于单测）。
 *
 * id 对应 strings.xml 里的 check_* 文案；Fail 项目会阻止开播，Warn 只提示。
 */
object ChecklistEvaluator {
    const val Pair = "check_pair"
    const val Network = "check_network"
    const val Obs = "check_obs"
    const val Media = "check_media"
    const val Camera = "check_camera"
    const val Microphone = "check_microphone"
    const val Notification = "check_notification"
    const val Battery = "check_battery"
    const val Quality = "check_quality"

    data class Input(
        val paired: Boolean = false,
        val online: Boolean = false,
        val obsConnected: Boolean = false,
        val sidecarRunning: Boolean = false,
        val cameraPermission: Boolean = false,
        val microphonePermission: Boolean = false,
        val notificationPermission: Boolean = false,
        val wifi: Boolean = false,
        val batteryPercent: Int = 100,
        val withAudio: Boolean = true,
    )

    fun evaluate(input: Input): List<CheckItem> = buildList {
        add(CheckItem(Pair, if (input.paired) CheckStatus.Pass else CheckStatus.Fail))
        add(CheckItem(Network, if (input.online && input.wifi) CheckStatus.Pass else if (input.online) CheckStatus.Warn else CheckStatus.Fail))
        add(CheckItem(Obs, if (input.obsConnected) CheckStatus.Pass else CheckStatus.Fail))
        add(CheckItem(Media, if (input.sidecarRunning) CheckStatus.Pass else CheckStatus.Fail))
        add(CheckItem(Camera, if (input.cameraPermission) CheckStatus.Pass else CheckStatus.Fail))
        if (input.withAudio) {
            add(CheckItem(Microphone, if (input.microphonePermission) CheckStatus.Pass else CheckStatus.Fail))
        }
        add(CheckItem(Notification, if (input.notificationPermission) CheckStatus.Pass else CheckStatus.Warn))
        add(
            CheckItem(
                Battery,
                when {
                    input.batteryPercent <= 10 -> CheckStatus.Fail
                    input.batteryPercent <= 25 -> CheckStatus.Warn
                    else -> CheckStatus.Pass
                }
            )
        )
        add(CheckItem(Quality, CheckStatus.Pass))
    }

    /** 是否允许开播：任何 Fail 都拦截。 */
    fun canStart(items: List<CheckItem>): Boolean = items.none { it.status == CheckStatus.Fail }
}

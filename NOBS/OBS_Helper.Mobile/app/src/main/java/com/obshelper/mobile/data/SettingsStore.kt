package com.obshelper.mobile.data

import android.content.Context

/** 界面偏好（明文，非敏感）。 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("obshelper.settings", Context.MODE_PRIVATE)

    var deviceName: String
        get() = prefs.getString("deviceName", "").orEmpty()
        set(value) = prefs.edit().putString("deviceName", value).apply()

    var qualityId: String
        get() = prefs.getString("qualityId", "720p30").orEmpty()
        set(value) = prefs.edit().putString("qualityId", value).apply()

    var layout: String
        get() = prefs.getString("layout", "fullscreen").orEmpty()
        set(value) = prefs.edit().putString("layout", value).apply()

    /** 主推流协议：srt（默认）或 rtmp。 */
    var protocol: String
        get() = prefs.getString("protocol", "srt").orEmpty()
        set(value) = prefs.edit().putString("protocol", value).apply()

    var withAudio: Boolean
        get() = prefs.getBoolean("withAudio", true)
        set(value) = prefs.edit().putBoolean("withAudio", value).apply()

    /** 丢包/拥塞时自动降档。 */
    var autoDowngrade: Boolean
        get() = prefs.getBoolean("autoDowngrade", true)
        set(value) = prefs.edit().putBoolean("autoDowngrade", value).apply()

    /** 推流时保持屏幕常亮。 */
    var keepScreenOn: Boolean
        get() = prefs.getBoolean("keepScreenOn", true)
        set(value) = prefs.edit().putBoolean("keepScreenOn", value).apply()

    /** 最近一次使用的电脑名（展示用）。 */
    var lastName: String
        get() = prefs.getString("lastName", "").orEmpty()
        set(value) = prefs.edit().putString("lastName", value).apply()

    /** 关闭「开播前检查」提示。 */
    var checklistSeen: Boolean
        get() = prefs.getBoolean("checklistSeen", false)
        set(value) = prefs.edit().putBoolean("checklistSeen", value).apply()
}

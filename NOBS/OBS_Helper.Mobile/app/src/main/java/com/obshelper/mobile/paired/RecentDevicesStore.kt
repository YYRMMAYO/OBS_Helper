package com.obshelper.mobile.paired

import android.content.Context

/** 最近配对的电脑（主机 + 端口 + pin），只保存非敏感信息。 */
data class RecentDevice(
    val host: String,
    val port: Int,
    val pin: String?,
    val name: String,
    val lastUsedMs: Long,
)

/**
 * 最近设备列表，存 SharedPreferences（最多 5 条，按最近使用排序）。
 * 证书 pin 不是秘密，真正的令牌保存在 [com.obshelper.mobile.data.SecureStore]。
 */
class RecentDevicesStore(context: Context) {
    private val prefs = context.getSharedPreferences("obshelper.recent", Context.MODE_PRIVATE)

    fun list(): List<RecentDevice> = buildList {
        for (index in 0 until Max) {
            val host = prefs.getString(key(index, "host"), null) ?: break
            val port = prefs.getInt(key(index, "port"), PairLink.DefaultGatewayPort)
            val pin = prefs.getString(key(index, "pin"), null)
            val name = prefs.getString(key(index, "name"), "") ?: ""
            val used = prefs.getLong(key(index, "used"), 0L)
            add(RecentDevice(host, port, pin, name, used))
        }
    }

    fun remember(host: String, port: Int, pin: String?, name: String, nowMs: Long = System.currentTimeMillis()) {
        val existing = list().filterNot { it.host == host && it.port == port }
        val merged = (listOf(RecentDevice(host, port, pin, name, nowMs)) + existing).take(Max)
        val editor = prefs.edit().clear()
        merged.forEachIndexed { index, device ->
            editor.putString(key(index, "host"), device.host)
            editor.putInt(key(index, "port"), device.port)
            editor.putString(key(index, "pin"), device.pin)
            editor.putString(key(index, "name"), device.name)
            editor.putLong(key(index, "used"), device.lastUsedMs)
        }
        editor.apply()
    }

    fun forget(host: String, port: Int) {
        val remaining = list().filterNot { it.host == host && it.port == port }
        val editor = prefs.edit().clear()
        remaining.forEachIndexed { index, device ->
            editor.putString(key(index, "host"), device.host)
            editor.putInt(key(index, "port"), device.port)
            editor.putString(key(index, "pin"), device.pin)
            editor.putString(key(index, "name"), device.name)
            editor.putLong(key(index, "used"), device.lastUsedMs)
        }
        editor.apply()
    }

    private fun key(index: Int, field: String) = "d$index.$field"

    private companion object {
        const val Max = 5
    }
}

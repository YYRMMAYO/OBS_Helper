package com.obshelper.mobile.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

/**
 * 令牌与配对信息存储。
 *
 * 优先用 EncryptedSharedPreferences（Keystore 主密钥）；设备不支持时退回私有 SharedPreferences，
 * 并且只保存令牌，不保存明文密码。任何内容都不写日志、不进剪贴板。
 */
class SecureStore(context: Context) {
    private val prefs: SharedPreferences = runCatching {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "obshelper.secure",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse {
        context.getSharedPreferences("obshelper.secure.fallback", Context.MODE_PRIVATE)
    }

    /** 加密存储是否可用（用于诊断页展示，不区分具体原因）。 */
    val encrypted: Boolean = runCatching {
        prefs.edit().putString("probe", "1").commit() && prefs.getString("probe", null) == "1"
    }.getOrDefault(false)

    fun deviceId(): String {
        val existing = prefs.getString("deviceId", null)
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString("deviceId", generated).apply()
        return generated
    }

    var token: String
        get() = prefs.getString("token", "").orEmpty()
        set(value) = prefs.edit().putString("token", value).apply()

    var refreshToken: String
        get() = prefs.getString("refreshToken", "").orEmpty()
        set(value) = prefs.edit().putString("refreshToken", value).apply()

    /** access token 到期时刻（epoch ms）。 */
    var tokenExpiresAtMs: Long
        get() = prefs.getLong("tokenExpiresAt", 0L)
        set(value) = prefs.edit().putLong("tokenExpiresAt", value).apply()

    var role: String
        get() = prefs.getString("role", "viewer").orEmpty()
        set(value) = prefs.edit().putString("role", value).apply()

    var deviceName: String
        get() = prefs.getString("deviceName", "").orEmpty()
        set(value) = prefs.edit().putString("deviceName", value).apply()

    // ---- 当前电脑 ----

    var host: String
        get() = prefs.getString("host", "").orEmpty()
        set(value) = prefs.edit().putString("host", value).apply()

    var port: Int
        get() = prefs.getInt("port", 17654)
        set(value) = prefs.edit().putInt("port", value).apply()

    var pin: String
        get() = prefs.getString("pin", "").orEmpty()
        set(value) = prefs.edit().putString("pin", value).apply()

    var pcName: String
        get() = prefs.getString("pcName", "").orEmpty()
        set(value) = prefs.edit().putString("pcName", value).apply()

    val hasPairing: Boolean get() = token.isNotBlank() && host.isNotBlank()

    fun clearPairing() {
        prefs.edit()
            .remove("token")
            .remove("refreshToken")
            .remove("tokenExpiresAt")
            .remove("role")
            .remove("pin")
            .remove("host")
            .remove("pcName")
            .apply()
    }
}

package com.obshelper.mobile.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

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

    var deviceName: String
        get() = prefs.getString("deviceName", "").orEmpty()
        set(value) = prefs.edit().putString("deviceName", value).apply()
}

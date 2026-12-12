package com.obshelper.mobile.net

import android.util.Base64
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

/**
 * 证书固定（协议 v1 §2）。
 *
 * pin = 证书 SPKI（SubjectPublicKeyInfo）SHA-256 的前 8 字节，Base64Url 无填充。
 * 与 PC 端 MobileCertificateStore.SpkiFingerprint 完全一致。
 */
object Spki {
    fun fingerprint(certificate: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded)
        val head = digest.copyOf(8)
        return Base64.encodeToString(head, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    /** 常量时间比较，避免侧信道；两边都做去空白处理。 */
    fun matches(expected: String?, actual: String?): Boolean {
        if (expected.isNullOrBlank() || actual.isNullOrBlank()) return false
        return MessageDigest.isEqual(
            expected.trim().toByteArray(Charsets.UTF_8),
            actual.trim().toByteArray(Charsets.UTF_8),
        )
    }

    /** 展示用分组：ABCD-EFGH。 */
    fun display(fingerprint: String?): String {
        val value = fingerprint.orEmpty()
        if (value.length < 8) return value
        return "${value.substring(0, 4)}-${value.substring(4, 8)}"
    }
}

/**
 * 只信任指定 SPKI 的 TrustManager。
 *
 * expected 为 null 时表示「首次连接待确认」（TOFU）：先接受握手把证书指纹记录下来，
 * 由界面让用户与电脑屏幕核对后再落盘为固定 pin。
 */
class SpkiTrustManager(expected: String?) : X509TrustManager {
    @Volatile
    var expected: String? = expected?.takeIf { it.isNotBlank() }

    @Volatile
    var observed: String? = null
        private set

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val certificate = chain?.firstOrNull() ?: throw CertificateException("no peer certificate")
        val actual = Spki.fingerprint(certificate)
        observed = actual
        val pinned = expected
        if (pinned != null && !Spki.matches(pinned, actual)) {
            throw CertificateException("SPKI pin mismatch")
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

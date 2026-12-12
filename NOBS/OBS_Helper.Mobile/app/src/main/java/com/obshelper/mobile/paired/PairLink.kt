package com.obshelper.mobile.paired

import java.net.URLDecoder

/**
 * 配对目标的解析结果。
 *
 * 两种载荷都支持（协议 v1 §3）：
 * 1. `obshelper://pair?h=IP&p=PORT&id=PAIRID&s=SECRET&fp=SPKI_FP&v=1`（首选，带证书 pin）
 * 2. 旧网页链接 `http://IP:PORT/m/PAIRID#SECRET`（无 pin，首次连接需要人工核对指纹）
 *
 * 本文件刻意不依赖 android.net.Uri，纯 Kotlin 实现，便于 JVM 单测。
 */
data class PairTarget(
    val host: String,
    val port: Int,
    val pairId: String,
    val secret: String,
    val pin: String?,
    val legacy: Boolean,
) {
    /** 用于展示与日志（不含 secret）。 */
    val authority: String
        get() = if (host.contains(':')) "[$host]:$port" else "$host:$port"
}

sealed interface PairParseResult {
    data class Ok(val target: PairTarget) : PairParseResult

    data class Invalid(val reason: Reason) : PairParseResult

    enum class Reason { Empty, Scheme, Host, Port, PairId, Secret, Malformed }
}

object PairLink {
    const val DefaultGatewayPort = 17654
    private const val Scheme = "obshelper://"

    fun parse(raw: String?): PairParseResult {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return PairParseResult.Invalid(PairParseResult.Reason.Empty)
        return when {
            text.startsWith(Scheme, ignoreCase = true) -> parseAppPayload(text)
            text.startsWith("http://", ignoreCase = true) ||
                text.startsWith("https://", ignoreCase = true) -> parseLegacy(text)
            else -> PairParseResult.Invalid(PairParseResult.Reason.Scheme)
        }
    }

    private fun parseAppPayload(text: String): PairParseResult {
        val rest = text.substring(Scheme.length)
        val queryStart = rest.indexOf('?')
        if (queryStart < 0) return PairParseResult.Invalid(PairParseResult.Reason.Malformed)
        val hostPart = rest.substring(0, queryStart).trim('/')
        if (!hostPart.equals("pair", ignoreCase = true)) {
            return PairParseResult.Invalid(PairParseResult.Reason.Scheme)
        }
        val query = parseQuery(rest.substring(queryStart + 1))
        val host = query["h"]?.trim().orEmpty()
        if (!isValidHost(host)) return PairParseResult.Invalid(PairParseResult.Reason.Host)
        val port = query["p"]?.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: return PairParseResult.Invalid(PairParseResult.Reason.Port)
        val pairId = query["id"]?.trim().orEmpty()
        if (pairId.isEmpty()) return PairParseResult.Invalid(PairParseResult.Reason.PairId)
        val secret = query["s"]?.trim().orEmpty()
        if (secret.isEmpty()) return PairParseResult.Invalid(PairParseResult.Reason.Secret)
        val pin = query["fp"]?.trim()?.takeIf { it.isNotEmpty() }
        return PairParseResult.Ok(
            PairTarget(
                host = stripBrackets(host),
                port = port,
                pairId = pairId,
                secret = secret,
                pin = pin,
                legacy = false,
            )
        )
    }

    private fun parseLegacy(text: String): PairParseResult {
        val withoutScheme = text.substringAfter("://")
        val authorityEnd = withoutScheme.indexOfFirst { it == '/' || it == '#' || it == '?' }
            .let { if (it < 0) withoutScheme.length else it }
        val authority = withoutScheme.substring(0, authorityEnd)
        val remainder = withoutScheme.substring(authorityEnd)
        val hostPort = splitHostPort(authority)
            ?: return PairParseResult.Invalid(PairParseResult.Reason.Host)
        val path = remainder.substringBefore('#').substringBefore('?')
        val marker = path.indexOf("/m/", ignoreCase = true)
        if (marker < 0) return PairParseResult.Invalid(PairParseResult.Reason.Malformed)
        val pairId = path.substring(marker + 3).trim('/')
        if (pairId.isEmpty()) return PairParseResult.Invalid(PairParseResult.Reason.PairId)
        val fragment = remainder.substringAfter('#', "")
        val querySecret = if (remainder.contains('?')) {
            parseQuery(remainder.substringAfter('?').substringBefore('#'))["s"].orEmpty()
        } else {
            ""
        }
        val secret = decode(fragment).ifBlank { decode(querySecret) }.trim()
        if (secret.isEmpty()) return PairParseResult.Invalid(PairParseResult.Reason.Secret)
        // 旧链接里的端口是「网页服务器」的随机端口，不是 App Gateway 的固定端口。
        // pairId/secret 在网关侧是同一批一次性会话，所以这里必须换成 17654，否则会连到 HTTP 端口上超时。
        return PairParseResult.Ok(
            PairTarget(
                host = hostPort.first,
                port = DefaultGatewayPort,
                pairId = decode(pairId),
                secret = secret,
                pin = null,
                legacy = true,
            )
        )
    }

    /** 手动输入 `IP` / `IP:端口` / `[IPv6]:端口`。 */
    fun parseManualHost(raw: String?): Pair<String, Int>? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val hostPort = splitHostPort(text) ?: return null
        if (!isValidHost(hostPort.first)) return null
        return hostPort.first to (hostPort.second ?: DefaultGatewayPort)
    }

    fun isValidHost(host: String): Boolean {
        val value = stripBrackets(host.trim())
        if (value.isEmpty() || value.length > 253) return false
        if (value.any { it.isWhitespace() || it == '/' || it == '\\' }) return false
        return value.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == ':' }
    }

    /** `host:port` / `[v6]:port` / `host`；IPv6 必须带方括号，裸 IPv6 视为无端口。 */
    private fun splitHostPort(authority: String): Pair<String, Int?>? {
        if (authority.isEmpty()) return null
        if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close <= 1) return null
            val host = authority.substring(1, close)
            val tail = authority.substring(close + 1)
            val port = when {
                tail.isEmpty() -> null
                tail.startsWith(":") -> tail.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
                else -> return null
            }
            return stripBrackets(host) to port
        }
        val colonCount = authority.count { it == ':' }
        if (colonCount == 0) return stripBrackets(authority) to null
        if (colonCount > 1) return stripBrackets(authority) to null
        val host = authority.substringBefore(':')
        val port = authority.substringAfter(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        return stripBrackets(host) to port
    }

    private fun stripBrackets(host: String): String =
        if (host.startsWith("[") && host.endsWith("]")) host.substring(1, host.length - 1) else host

    private fun parseQuery(query: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val key = decode(pair.substringBefore('=')).trim().lowercase()
            val value = decode(pair.substringAfter('=', ""))
            if (key.isNotEmpty()) result[key] = value
        }
        return result
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}

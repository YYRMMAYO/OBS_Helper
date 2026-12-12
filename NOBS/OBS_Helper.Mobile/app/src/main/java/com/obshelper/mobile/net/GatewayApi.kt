package com.obshelper.mobile.net

import com.obshelper.mobile.core.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager

/**
 * App Gateway 的 HTTPS 客户端（协议 v1）。
 *
 * 所有请求都走固定的 SPKI pin；pin 为空表示首次连接（TOFU），
 * 握手成功后由界面核对 [observedPin] 再落盘。
 */
class GatewayApi(
    val host: String,
    val port: Int,
    pin: String?,
) {
    private val trust = SpkiTrustManager(pin)
    private val client: OkHttpClient

    val baseUrl: String = "https://" + if (host.contains(':')) "[$host]:$port" else "$host:$port"

    /** 最近一次握手看到的证书指纹。 */
    val observedPin: String? get() = trust.observed

    /** pin 是否匹配预期（TOFU 模式下恒为 true）。 */
    val pinMatches: Boolean get() = trust.expected == null || trust.expected == trust.observed

    init {
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf<TrustManager>(trust), SecureRandom())
        client = OkHttpClient.Builder()
            .sslSocketFactory(context.socketFactory, trust)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket =
        client.newWebSocket(request, listener)

    fun webSocketRequest(): Request = Request.Builder().url(baseUrl + "/api/v1/ws").build()

    fun updatePin(value: String?) {
        trust.expected = value?.takeIf { it.isNotBlank() }
    }

    suspend fun info(): InfoResponse = decode(get("/api/v1/info", null, authenticated = false))

    suspend fun pair(request: PairRequest): PairResponse =
        decode(post("/api/v1/pair", AppJson.encodeToString(PairRequest.serializer(), request), null, authenticated = false))

    suspend fun refresh(request: RefreshRequest): RefreshResponse =
        decode(post("/api/v1/token/refresh", AppJson.encodeToString(RefreshRequest.serializer(), request), null, authenticated = false))

    /** 短码领取配对：首次连接即 TOFU，随后由界面核对指纹。 */
    suspend fun claim(request: ClaimRequest): PairResponse =
        decode(post("/api/v1/pair/claim", AppJson.encodeToString(ClaimRequest.serializer(), request), null, authenticated = false))

    suspend fun capabilities(token: String): CapabilitiesResponse = decode(get("/api/v1/capabilities", token))

    suspend fun health(token: String): HealthResponse = decode(get("/api/v1/health", token))

    suspend fun createCameraSession(token: String, request: CameraRequest): CameraSessionResponse =
        decode(post("/api/v1/camera/sessions", AppJson.encodeToString(CameraRequest.serializer(), request), token))

    suspend fun cameraSessions(token: String): CameraSessionsResponse = decode(get("/api/v1/camera/sessions", token))

    suspend fun patchCameraSession(token: String, cameraId: String, request: CameraPatchRequest): CameraSessionResponse =
        decode(
            send(
                "PATCH",
                "/api/v1/camera/sessions/" + encodePath(cameraId),
                AppJson.encodeToString(CameraPatchRequest.serializer(), request),
                token,
            )
        )

    suspend fun deleteCameraSession(token: String, cameraId: String): OkResponse =
        decode(send("DELETE", "/api/v1/camera/sessions/" + encodePath(cameraId), null, token))

    suspend fun cameraStatus(token: String, cameraId: String): CameraStatusResponse =
        decode(get("/api/v1/camera/sessions/" + encodePath(cameraId) + "/status", token))

    suspend fun devices(token: String): DevicesResponse = decode(get("/api/v1/devices", token))

    suspend fun patchDevice(token: String, deviceId: String, request: DevicePatchRequest): OkResponse =
        decode(
            send(
                "PATCH",
                "/api/v1/devices/" + encodePath(deviceId),
                AppJson.encodeToString(DevicePatchRequest.serializer(), request),
                token,
            )
        )

    suspend fun deleteDevice(token: String, deviceId: String): OkResponse =
        decode(send("DELETE", "/api/v1/devices/" + encodePath(deviceId), null, token))

    suspend fun revokeSelf(token: String): OkResponse =
        decode(post("/api/v1/devices/self/revoke", "", token))

    /** 监看用 JPEG 帧；服务端未实现时抛 [ApiException]（code = MOB_PREVIEW_FAILED / 404）。 */
    suspend fun previewJpeg(token: String, fps: Int): ByteArray = withContext(Dispatchers.IO) {
        val url = baseUrl + "/api/v1/preview.jpg?fps=" + fps.coerceIn(1, 10)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "image/jpeg")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw errorFor(response)
                val bytes = response.body?.bytes() ?: ByteArray(0)
                if (bytes.isEmpty()) throw ApiException(com.obshelper.mobile.model.ErrorCodes.MobPreviewFailed)
                bytes
            }
        } catch (error: ApiException) {
            throw error
        } catch (error: Throwable) {
            throw ApiException.fromThrowable(error)
        }
    }

    // ------------------------------------------------------------- 基础请求

    private suspend fun get(path: String, token: String?, authenticated: Boolean = true): String =
        send("GET", path, null, token, authenticated)

    private suspend fun post(path: String, body: String, token: String?, authenticated: Boolean = true): String =
        send("POST", path, body, token, authenticated)

    private suspend fun send(
        method: String,
        path: String,
        body: String?,
        token: String?,
        authenticated: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(baseUrl + path)
        if (authenticated && !token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        builder.header("Accept", "application/json")
        val requestBody: RequestBody? = body?.toRequestBody(JSON)
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            "PATCH" -> builder.patch(requestBody ?: EMPTY)
            else -> builder.post(requestBody ?: EMPTY)
        }
        try {
            client.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw errorFor(response, text)
                text
            }
        } catch (error: ApiException) {
            throw error
        } catch (error: Throwable) {
            throw ApiException.fromThrowable(error)
        }
    }

    private fun errorFor(response: Response, text: String? = null): ApiException {
        val body = runCatching { text ?: response.body?.string().orEmpty() }.getOrDefault("")
        val parsed = runCatching { AppJson.decodeFromString(ErrorBody.serializer(), body) }.getOrNull()
        return ApiException.forStatus(response.code, parsed)
    }

    private inline fun <reified T> decode(text: String): T {
        val parsed = runCatching { AppJson.decodeFromString<T>(text) }.getOrNull()
            ?: runCatching { AppJson.decodeFromString(ErrorBody.serializer(), text) }.getOrNull()
                ?.let { throw ApiException(it.code.ifBlank { com.obshelper.mobile.model.ErrorCodes.LocalProtocol }, 200, it.message) }
            ?: throw ApiException(com.obshelper.mobile.model.ErrorCodes.LocalProtocol, 200, "invalid json")
        return parsed
    }

    private fun encodePath(segment: String): String =
        java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val EMPTY: RequestBody = ByteArray(0).toRequestBody(JSON)
    }
}

/** 方便构建带参数的 JSON 对象。 */
object JsonParams {
    fun of(vararg pairs: Pair<String, JsonElement>): Map<String, JsonElement> = pairs.toMap()
}

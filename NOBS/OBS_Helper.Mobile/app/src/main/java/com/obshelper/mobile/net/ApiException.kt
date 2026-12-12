package com.obshelper.mobile.net

import com.obshelper.mobile.model.ErrorCodes
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** 统一的接口错误：既可能是服务端错误码，也可能是 App 本地网络错误。 */
class ApiException(
    val code: String,
    val httpStatus: Int = 0,
    val serverMessage: String = "",
    cause: Throwable? = null,
) : IOException(serverMessage.ifBlank { code }, cause) {

    val authFailure: Boolean get() = ErrorCodes.isAuthFailure(code)
    val retryable: Boolean get() = ErrorCodes.isRetryable(code)

    companion object {
        fun fromThrowable(error: Throwable): ApiException = when (error) {
            is ApiException -> error
            is SocketTimeoutException -> ApiException(ErrorCodes.LocalTimeout, cause = error)
            is UnknownHostException -> ApiException(ErrorCodes.LocalNetwork, cause = error)
            is SSLException -> ApiException(ErrorCodes.LocalTls, cause = error)
            is IOException -> ApiException(ErrorCodes.LocalNetwork, cause = error)
            else -> ApiException(ErrorCodes.LocalUnknown, cause = error)
        }

        fun forStatus(status: Int, body: ErrorBody?): ApiException {
            val code = body?.code?.takeIf { it.isNotBlank() } ?: when (status) {
                401 -> ErrorCodes.MobTokenInvalid
                403 -> ErrorCodes.MobRoleDenied
                409 -> ErrorCodes.MobCommandFailed
                426 -> ErrorCodes.MobProtocolTooOld
                429 -> ErrorCodes.MobRateLimited
                502 -> ErrorCodes.MobObsRequestFailed
                else -> ErrorCodes.LocalProtocol
            }
            return ApiException(code, status, body?.message.orEmpty())
        }
    }
}

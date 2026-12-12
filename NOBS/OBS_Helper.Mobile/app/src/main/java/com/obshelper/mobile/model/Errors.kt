package com.obshelper.mobile.model

/**
 * 与服务端一致错误码（PC 端 FeatureErrors）。App 只按码做本地化，不回显服务端原文。
 */
object ErrorCodes {
    const val MobDisabled = "MOB_DISABLED"
    const val MobNoLan = "MOB_NO_LAN"
    const val MobPairExpired = "MOB_PAIR_EXPIRED"
    const val MobPairBadSecret = "MOB_PAIR_BAD_SECRET"
    const val MobTokenInvalid = "MOB_TOKEN_INVALID"
    const val MobRateLimited = "MOB_RATE_LIMITED"
    const val MobRoleDenied = "MOB_ROLE_DENIED"
    const val MobObsOffline = "MOB_OBS_OFFLINE"
    const val MobObsRequestFailed = "MOB_OBS_REQUEST_FAILED"
    const val MobCommandFailed = "MOB_COMMAND_FAILED"
    const val MobCommandUnknown = "MOB_COMMAND_UNKNOWN"
    const val MobCommandInvalid = "MOB_COMMAND_INVALID"
    const val MobPreviewFailed = "MOB_PREVIEW_FAILED"
    const val MobUploadTooLarge = "MOB_UPLOAD_TOO_LARGE"
    const val MobUploadBadType = "MOB_UPLOAD_BAD_TYPE"
    const val MobDeviceLimit = "MOB_DEVICE_LIMIT"
    const val MobGatewayPortInUse = "MOB_GATEWAY_PORT_IN_USE"
    const val MobTlsFailed = "MOB_TLS_FAILED"
    const val MobProtocolTooOld = "MOB_PROTOCOL_TOO_OLD"
    const val CamSidecarMissing = "CAM_SIDECAR_MISSING"
    const val CamSidecarStartFailed = "CAM_SIDECAR_START_FAILED"
    const val CamPortInUse = "CAM_PORT_IN_USE"
    const val CamNoPrivateIp = "CAM_NO_PRIVATE_IP"
    const val CamStreamTimeout = "CAM_STREAM_TIMEOUT"
    const val CamUnsupportedWin7 = "CAM_UNSUPPORTED_WIN7"
    /** 同一 cameraId 已有会话（电脑端拒绝重复开同一路）。 */
    const val MultiLimit = "MULTI_LIMIT"

    // App 本地错误码（不会出现在服务端响应里）
    const val LocalNetwork = "APP_NETWORK"
    const val LocalTls = "APP_TLS"
    const val LocalTimeout = "APP_TIMEOUT"
    const val LocalAuth = "APP_AUTH"
    const val LocalProtocol = "APP_PROTOCOL"
    const val LocalPermission = "APP_PERMISSION"
    const val LocalCamera = "APP_CAMERA"
    const val LocalStream = "APP_STREAM"
    const val LocalNotPaired = "APP_NOT_PAIRED"
    const val LocalUnknown = "APP_UNKNOWN"

    val all: List<String> = listOf(
        MobDisabled, MobNoLan, MobPairExpired, MobPairBadSecret, MobTokenInvalid,
        MobRateLimited, MobRoleDenied, MobObsOffline, MobObsRequestFailed, MobCommandFailed,
        MobCommandUnknown, MobCommandInvalid, MobPreviewFailed, MobUploadTooLarge, MobUploadBadType,
        MobDeviceLimit, MobGatewayPortInUse, MobTlsFailed, MobProtocolTooOld,
        CamSidecarMissing, CamSidecarStartFailed, CamPortInUse, CamNoPrivateIp, CamStreamTimeout,
        CamUnsupportedWin7, MultiLimit,
        LocalNetwork, LocalTls, LocalTimeout, LocalAuth, LocalProtocol, LocalPermission,
        LocalCamera, LocalStream, LocalNotPaired, LocalUnknown,
    )

    /** 是否属于「令牌失效，需要重新配对」一类。 */
    fun isAuthFailure(code: String): Boolean =
        code == MobTokenInvalid || code == MobPairBadSecret || code == MobPairExpired || code == LocalNotPaired

    /** 是否值得自动重试（网络/限流）。 */
    fun isRetryable(code: String): Boolean =
        code == LocalNetwork || code == LocalTimeout || code == MobRateLimited
}

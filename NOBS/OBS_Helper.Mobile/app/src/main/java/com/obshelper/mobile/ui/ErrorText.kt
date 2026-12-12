package com.obshelper.mobile.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.obshelper.mobile.R
import com.obshelper.mobile.model.ErrorCodes

/**
 * 错误码 → 本地化文案。
 *
 * 服务端文案只用于诊断日志，界面一律用这里的映射（中英成对）。
 * [covered] 与 [ErrorCodes.all] 的一致性由单测保证。
 */
object ErrorText {
    val covered: Set<String> = setOf(
        ErrorCodes.MobDisabled,
        ErrorCodes.MobNoLan,
        ErrorCodes.MobPairExpired,
        ErrorCodes.MobPairBadSecret,
        ErrorCodes.MobTokenInvalid,
        ErrorCodes.MobRateLimited,
        ErrorCodes.MobRoleDenied,
        ErrorCodes.MobObsOffline,
        ErrorCodes.MobObsRequestFailed,
        ErrorCodes.MobCommandFailed,
        ErrorCodes.MobCommandUnknown,
        ErrorCodes.MobCommandInvalid,
        ErrorCodes.MobPreviewFailed,
        ErrorCodes.MobUploadTooLarge,
        ErrorCodes.MobUploadBadType,
        ErrorCodes.MobDeviceLimit,
        ErrorCodes.MobGatewayPortInUse,
        ErrorCodes.MobTlsFailed,
        ErrorCodes.MobProtocolTooOld,
        ErrorCodes.CamSidecarMissing,
        ErrorCodes.CamSidecarStartFailed,
        ErrorCodes.CamPortInUse,
        ErrorCodes.CamNoPrivateIp,
        ErrorCodes.CamStreamTimeout,
        ErrorCodes.CamUnsupportedWin7,
        ErrorCodes.MultiLimit,
        ErrorCodes.LocalNetwork,
        ErrorCodes.LocalTls,
        ErrorCodes.LocalTimeout,
        ErrorCodes.LocalAuth,
        ErrorCodes.LocalProtocol,
        ErrorCodes.LocalPermission,
        ErrorCodes.LocalCamera,
        ErrorCodes.LocalStream,
        ErrorCodes.LocalNotPaired,
        ErrorCodes.LocalUnknown,
    )

    @StringRes
    fun resourceOf(code: String): Int = when (code) {
        ErrorCodes.MobDisabled -> R.string.err_mob_disabled
        ErrorCodes.MobNoLan -> R.string.err_mob_no_lan
        ErrorCodes.MobPairExpired -> R.string.err_mob_pair_expired
        ErrorCodes.MobPairBadSecret -> R.string.err_mob_pair_bad_secret
        ErrorCodes.MobTokenInvalid -> R.string.err_mob_token_invalid
        ErrorCodes.MobRateLimited -> R.string.err_mob_rate_limited
        ErrorCodes.MobRoleDenied -> R.string.err_mob_role_denied
        ErrorCodes.MobObsOffline -> R.string.err_mob_obs_offline
        ErrorCodes.MobObsRequestFailed -> R.string.err_mob_obs_request_failed
        ErrorCodes.MobCommandFailed -> R.string.err_mob_command_failed
        ErrorCodes.MobCommandUnknown -> R.string.err_mob_command_unknown
        ErrorCodes.MobCommandInvalid -> R.string.err_mob_command_invalid
        ErrorCodes.MobPreviewFailed -> R.string.err_mob_preview_failed
        ErrorCodes.MobUploadTooLarge -> R.string.err_mob_upload_too_large
        ErrorCodes.MobUploadBadType -> R.string.err_mob_upload_bad_type
        ErrorCodes.MobDeviceLimit -> R.string.err_mob_device_limit
        ErrorCodes.MobGatewayPortInUse -> R.string.err_mob_gateway_port_in_use
        ErrorCodes.MobTlsFailed -> R.string.err_mob_tls_failed
        ErrorCodes.MobProtocolTooOld -> R.string.err_mob_protocol_too_old
        ErrorCodes.CamSidecarMissing -> R.string.err_cam_sidecar_missing
        ErrorCodes.CamSidecarStartFailed -> R.string.err_cam_sidecar_start_failed
        ErrorCodes.CamPortInUse -> R.string.err_cam_port_in_use
        ErrorCodes.CamNoPrivateIp -> R.string.err_cam_no_private_ip
        ErrorCodes.CamStreamTimeout -> R.string.err_cam_stream_timeout
        ErrorCodes.CamUnsupportedWin7 -> R.string.err_cam_unsupported_win7
        ErrorCodes.MultiLimit -> R.string.err_multi_limit
        ErrorCodes.LocalNetwork -> R.string.err_local_network
        ErrorCodes.LocalTls -> R.string.err_local_tls
        ErrorCodes.LocalTimeout -> R.string.err_local_timeout
        ErrorCodes.LocalAuth -> R.string.err_local_auth
        ErrorCodes.LocalProtocol -> R.string.err_local_protocol
        ErrorCodes.LocalPermission -> R.string.err_local_permission
        ErrorCodes.LocalCamera -> R.string.err_local_camera
        ErrorCodes.LocalStream -> R.string.err_local_stream
        ErrorCodes.LocalNotPaired -> R.string.err_local_not_paired
        else -> R.string.err_local_unknown
    }

    @Composable
    fun textOf(code: String): String = if (code.isBlank()) "" else stringResource(resourceOf(code))
}

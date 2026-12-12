package com.obshelper.mobile.net

import com.obshelper.mobile.model.LiveSnapshot
import kotlinx.serialization.Serializable

@Serializable
data class InfoResponse(
    val ok: Boolean = false,
    val protocolVersion: Int = 0,
    val minProtocolVersion: Int = 0,
    val maxProtocolVersion: Int = 0,
    val serverVersion: String = "",
    val pairingRequired: Boolean = true,
    val capabilities: List<String> = emptyList(),
)

@Serializable
data class PairRequest(
    val pairId: String,
    val secret: String,
    val deviceId: String,
    val deviceName: String,
    val appVersion: String,
    val proto: Int,
    val capabilities: List<String>,
    val platform: String = "android",
)

@Serializable
data class PairResponse(
    val ok: Boolean = false,
    val token: String = "",
    val refreshToken: String = "",
    val expiresIn: Int = 0,
    val role: String = "viewer",
    val deviceId: String = "",
    val deviceName: String = "",
    val snapshot: LiveSnapshot? = null,
)

/** 6 位短码领取配对（P2，需要 PC 支持 pair.shortcode 能力位）。 */
@Serializable
data class ClaimRequest(
    val code: String,
    val deviceId: String,
    val deviceName: String,
    val appVersion: String,
    val proto: Int,
    val platform: String = "android",
)

@Serializable
data class RefreshRequest(val refreshToken: String, val deviceId: String)

@Serializable
data class RefreshResponse(
    val ok: Boolean = false,
    val token: String = "",
    val refreshToken: String = "",
    val expiresIn: Int = 0,
    val role: String = "viewer",
    val deviceId: String = "",
)

@Serializable
data class MediaFlags(val srt: Boolean = false, val rtmp: Boolean = false, val whip: Boolean = false)

@Serializable
data class PreviewFlags(val jpeg: Boolean = false)

@Serializable
data class CapabilitiesResponse(
    val ok: Boolean = false,
    val capabilities: List<String> = emptyList(),
    val commands: List<String> = emptyList(),
    val media: MediaFlags = MediaFlags(),
    val preview: PreviewFlags = PreviewFlags(),
    val maxCameras: Int = 1,
    val maxSessions: Int = 1,
)

@Serializable
data class HealthResponse(
    val ok: Boolean = false,
    val obsConnected: Boolean = false,
    val sidecarRunning: Boolean = false,
    val cameraSessions: Int = 0,
    val uptimeSeconds: Int = 0,
    val lastError: String = "",
)

@Serializable
data class CameraRequest(
    val cameraId: String = "cam1",
    val qualityId: String = "720p30",
    val layout: String = "fullscreen",
    val withAudio: Boolean = true,
    val protocol: String = "srt",
)

@Serializable
data class CameraPatchRequest(
    val qualityId: String? = null,
    val layout: String? = null,
    val withAudio: Boolean? = null,
)

@Serializable
data class PublishInfo(
    val url: String = "",
    val streamId: String = "",
    val key: String = "",
    val passphrase: String? = null,
)

@Serializable
data class ObsTarget(val sceneName: String = "", val sourceName: String = "")

@Serializable
data class CameraSessionResponse(
    val ok: Boolean = false,
    val cameraId: String = "",
    val protocol: String = "srt",
    val publish: PublishInfo = PublishInfo(),
    val expiresAt: String = "",
    val obs: ObsTarget = ObsTarget(),
    val layout: String = "fullscreen",
    val qualityId: String = "720p30",
    val withAudio: Boolean = true,
)

@Serializable
data class CameraSessionBrief(
    val cameraId: String = "",
    val protocol: String = "srt",
    val layout: String = "fullscreen",
    val qualityId: String = "720p30",
    val withAudio: Boolean = true,
    val obs: ObsTarget = ObsTarget(),
)

@Serializable
data class CameraSessionsResponse(
    val ok: Boolean = false,
    val sessions: List<CameraSessionBrief> = emptyList(),
)

@Serializable
data class CameraStatusResponse(
    val ok: Boolean = false,
    val code: String = "",
    val publishing: Boolean = false,
    val protocol: String = "srt",
    val bitrateKbps: Int = 0,
    val fps: Int = 0,
    val resolution: String = "",
    val audio: Boolean = false,
    val lastPacketUtc: String? = null,
)

@Serializable
data class DeviceItem(
    val deviceId: String = "",
    val name: String = "",
    val role: String = "viewer",
    val lastSeenUtc: String = "",
    val current: Boolean = false,
)

@Serializable
data class DevicesResponse(val ok: Boolean = false, val devices: List<DeviceItem> = emptyList())

@Serializable
data class DevicePatchRequest(val name: String? = null, val role: String? = null)

@Serializable
data class OkResponse(val ok: Boolean = false, val code: String = "", val message: String = "")

@Serializable
data class ErrorBody(val ok: Boolean = false, val code: String = "", val message: String = "", val requestId: String = "")

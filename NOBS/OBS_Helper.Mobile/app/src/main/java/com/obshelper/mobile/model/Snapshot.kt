package com.obshelper.mobile.model

import com.obshelper.mobile.core.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class AudioState(
    val name: String = "",
    val muted: Boolean = false,
    val volumeDb: Double = 0.0,
)

@Serializable
data class TeleprompterState(
    val playing: Boolean = false,
    val speed: Int = 40,
    val fontSize: Int = 42,
    val mirror: Boolean = false,
    val offset: Double = 0.0,
    val script: String = "",
)

@Serializable
data class TimerState(
    val state: String = "idle",
    val mode: String = "countdown",
    val display: String = "00:00",
    val secondary: String = "",
    val plannedSeconds: Int = 0,
    val elapsedSeconds: Int = 0,
    val overtimeSeconds: Int = 0,
    val visible: Boolean = false,
)

@Serializable
data class SystemState(
    val cpu: Double = 0.0,
    val memoryMb: Double = 0.0,
    val diskFreeMb: Double = 0.0,
)

/**
 * OBS 状态快照（PC 端 MobileSnapshot 的同构映射）。
 *
 * 所有字段都有默认值，服务端新增字段会被忽略，旧字段缺失也不会导致解析失败。
 */
@Serializable
data class LiveSnapshot(
    val type: String = "state",
    val currentScene: String = "",
    val scenes: List<String> = emptyList(),
    val audio: List<AudioState> = emptyList(),
    val recording: Boolean = false,
    val recordPaused: Boolean = false,
    val recordTime: String = "00:00:00",
    val streaming: Boolean = false,
    val streamTime: String = "00:00:00",
    val virtualCam: Boolean = false,
    val replayBuffer: Boolean = false,
    val studioMode: Boolean = false,
    val tally: String = "off",
    val role: String = "viewer",
    val deviceName: String = "",
    val obsTimestamp: Long = 0L,
    val teleprompter: TeleprompterState = TeleprompterState(),
    val timer: TimerState = TimerState(),
    val system: SystemState = SystemState(),
) {
    val tallyOn: Boolean get() = tally.equals("live", true) || tally.equals("on", true)
    val operable: Boolean get() = Roles.allows(role, Roles.Operator)
    val canAdmin: Boolean get() = Roles.allows(role, Roles.Admin)
}

@Serializable
private data class SnapshotPatch(
    val recordTime: String? = null,
    val streamTime: String? = null,
    val timer: TimerState? = null,
    val system: SystemState? = null,
)

/** 状态帧与补丁帧的解析 / 合并，纯逻辑。 */
object SnapshotCodec {
    fun parse(text: String): LiveSnapshot? =
        runCatching { AppJson.decodeFromString(LiveSnapshot.serializer(), text) }.getOrNull()

    fun parse(json: JsonObject): LiveSnapshot? =
        runCatching { AppJson.decodeFromJsonElement(LiveSnapshot.serializer(), json) }.getOrNull()

    /** 把 `state.patch` 合并到现有快照；无法解析的补丁原样返回旧值。 */
    fun applyPatch(current: LiveSnapshot?, patch: JsonObject): LiveSnapshot? {
        val previous = current ?: LiveSnapshot()
        val dto = runCatching { AppJson.decodeFromJsonElement(SnapshotPatch.serializer(), patch) }.getOrNull()
            ?: return previous
        return previous.copy(
            recordTime = dto.recordTime ?: previous.recordTime,
            streamTime = dto.streamTime ?: previous.streamTime,
            timer = dto.timer ?: previous.timer,
            system = dto.system ?: previous.system,
        )
    }
}

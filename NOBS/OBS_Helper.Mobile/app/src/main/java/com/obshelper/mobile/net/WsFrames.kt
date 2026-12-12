package com.obshelper.mobile.net

import com.obshelper.mobile.model.LiveSnapshot
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** WebSocket v1 帧的构造与字段读取（协议 v1 §5）。 */
object WsFrames {
    const val ProtoVersion = 1

    fun hello(token: String, appVersion: String, capabilities: List<String>): String = buildJsonObject {
        put("type", "hello")
        put("proto", ProtoVersion)
        put("appVersion", appVersion)
        put("capabilities", JsonArray(capabilities.map { JsonPrimitive(it) }))
        put("token", token)
        put("resumeFrom", JsonNull)
    }.toString()

    fun command(requestId: String, command: String, params: Map<String, JsonElement>): String = buildJsonObject {
        put("type", "command")
        put("requestId", requestId)
        put("command", command)
        put("params", JsonObject(params))
    }.toString()

    fun ping(): String = buildJsonObject { put("type", "ping") }.toString()

    fun pong(): String = buildJsonObject { put("type", "pong") }.toString()

    fun typeOf(frame: JsonObject): String? = frame["type"]?.asString()

    /** 状态帧。 */
    fun stateOf(frame: JsonObject): JsonObject? = frame

    /** state.patch 里的 patch 对象。 */
    fun patchOf(frame: JsonObject): JsonObject? = frame["patch"] as? JsonObject

    fun snapshotOrNull(frame: JsonObject): LiveSnapshot? {
        val type = typeOf(frame)
        return if (type == null || type == "state") com.obshelper.mobile.model.SnapshotCodec.parse(frame) else null
    }
}

fun JsonElement?.asString(): String? = when (this) {
    null, JsonNull -> null
    is JsonPrimitive -> if (isString) content else content
    else -> null
}

fun JsonObject.str(key: String): String? = this[key].asString()

fun JsonObject.bool(key: String, fallback: Boolean = false): Boolean =
    (this[key] as? JsonPrimitive)?.let { if (it.isString) it.content.toBooleanStrictOrNull() ?: fallback else it.content == "true" }
        ?: fallback

fun JsonObject.int(key: String, fallback: Int = 0): Int =
    (this[key] as? JsonPrimitive)?.content?.toIntOrNull() ?: fallback

fun JsonObject.long(key: String, fallback: Long = 0L): Long =
    (this[key] as? JsonPrimitive)?.content?.toLongOrNull() ?: fallback

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

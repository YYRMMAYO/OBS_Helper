package com.obshelper.mobile.net

import com.obshelper.mobile.core.AppJson
import com.obshelper.mobile.model.LiveSnapshot
import com.obshelper.mobile.model.SnapshotCodec
import kotlinx.serialization.json.JsonObject

/**
 * 服务端帧的纯逻辑分发（不依赖 OkHttp / Android），便于 JVM 单测。
 *
 * 负责：state / state.patch 合并、result 关联、event、error、ping→pong、pong 回调。
 * 未知类型与坏 JSON 一律吞掉并返回 false，由调用方决定是否记录；**不断开连接**（协议 §5）。
 */
class WsFrameRouter(
    private val emit: (LinkEvent) -> Unit,
    private val complete: (LinkEvent.CommandResult) -> Unit,
    private val sendPong: () -> Unit,
    private val onPong: () -> Unit,
) {
    var lastSnapshot: LiveSnapshot? = null
        private set

    /** 重连/握手时重置基线快照。 */
    fun reset(snapshot: LiveSnapshot? = null) {
        lastSnapshot = snapshot
    }

    /** 处理一帧文本；返回 true 表示是一帧可识别的 JSON 帧。 */
    fun handle(text: String): Boolean {
        val json = runCatching { AppJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return false
        when (json.str("type")) {
            "state" -> {
                val snapshot = SnapshotCodec.parse(json) ?: return true
                lastSnapshot = snapshot
                emit(LinkEvent.Snapshot(snapshot))
            }

            "state.patch" -> {
                val patch = WsFrames.patchOf(json) ?: return true
                val merged = SnapshotCodec.applyPatch(lastSnapshot, patch) ?: return true
                lastSnapshot = merged
                emit(LinkEvent.Patch(merged))
            }

            "result" -> {
                val result = LinkEvent.CommandResult(
                    requestId = json.str("requestId").orEmpty(),
                    ok = json.bool("ok"),
                    code = json.str("code").orEmpty(),
                    message = json.str("message").orEmpty(),
                    data = json["data"],
                )
                complete(result)
                emit(result)
            }

            "event" -> emit(LinkEvent.Event(json.str("name").orEmpty(), json["data"]))

            "error" -> emit(
                LinkEvent.ServerError(
                    json.str("code").orEmpty(),
                    json.str("message").orEmpty(),
                    json.str("requestId"),
                )
            )

            "ping" -> sendPong()

            "pong" -> onPong()

            else -> Unit
        }
        return true
    }
}

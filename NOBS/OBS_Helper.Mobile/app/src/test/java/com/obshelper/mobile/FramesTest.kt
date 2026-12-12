package com.obshelper.mobile

import com.obshelper.mobile.core.AppJson
import com.obshelper.mobile.net.WsFrames
import com.obshelper.mobile.net.bool
import com.obshelper.mobile.net.int
import com.obshelper.mobile.net.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FramesTest {

    private fun parse(text: String): JsonObject = AppJson.parseToJsonElement(text) as JsonObject

    @Test
    fun helloFrameCarriesProtocolAndCapabilities() {
        val frame = parse(WsFrames.hello("tok", "3.9.0", listOf("camera.srt", "preview.jpeg")))
        assertEquals("hello", frame.str("type"))
        assertEquals(1, frame.int("proto"))
        assertEquals("3.9.0", frame.str("appVersion"))
        assertEquals("tok", frame.str("token"))
        assertTrue(frame.toString().contains("camera.srt"))
    }

    @Test
    fun commandFrameMatchesProtocol() {
        val frame = parse(
            WsFrames.command(
                "req-1",
                "scene.set",
                mapOf("scene" to kotlinx.serialization.json.JsonPrimitive("开场")),
            )
        )
        assertEquals("command", frame.str("type"))
        assertEquals("req-1", frame.str("requestId"))
        assertEquals("scene.set", frame.str("command"))
        val params = frame["params"] as JsonObject
        assertEquals("开场", params.str("scene"))
    }

    @Test
    fun readsTypedValues() {
        val objectValue = buildJsonObject {
            put("ok", true)
            put("count", 7)
            put("name", "x")
            put("missing", kotlinx.serialization.json.JsonNull)
        }
        assertTrue(objectValue.bool("ok"))
        assertFalse(objectValue.bool("nope"))
        assertEquals(7, objectValue.int("count"))
        assertEquals("x", objectValue.str("name"))
        assertEquals(null, objectValue.str("missing"))
    }

    @Test
    fun patchExtraction() {
        val frame = parse("""{"type":"state.patch","patch":{"recordTime":"00:00:09"}}""")
        val patch = WsFrames.patchOf(frame)
        assertEquals("00:00:09", patch?.str("recordTime"))
        assertEquals("state.patch", WsFrames.typeOf(frame))
    }
}

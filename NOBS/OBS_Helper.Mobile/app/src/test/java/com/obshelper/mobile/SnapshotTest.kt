package com.obshelper.mobile

import com.obshelper.mobile.model.Roles
import com.obshelper.mobile.model.SnapshotCodec
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotTest {

    private val fullState = """
        {
          "type": "state",
          "currentScene": "开场",
          "scenes": ["开场", "正题"],
          "audio": [{"name": "麦克风", "muted": true, "volumeDb": -6.5}],
          "recording": true,
          "recordTime": "00:01:02",
          "streaming": false,
          "streamTime": "00:00:00",
          "tally": "live",
          "role": "operator",
          "teleprompter": {"playing": true, "speed": 45, "fontSize": 48, "mirror": true, "offset": 12.5, "script": "你好"},
          "timer": {"state": "running", "display": "01:00"},
          "system": {"cpu": 12.5, "memoryMb": 512, "diskFreeMb": 4096},
          "unknownField": {"a": 1}
        }
    """.trimIndent()

    @Test
    fun parsesFullState() {
        val snapshot = SnapshotCodec.parse(fullState)
        assertNotNull(snapshot)
        assertEquals("开场", snapshot!!.currentScene)
        assertEquals(2, snapshot.scenes.size)
        assertEquals(1, snapshot.audio.size)
        assertEquals(-6.5, snapshot.audio[0].volumeDb, 0.001)
        assertTrue(snapshot.recording)
        assertTrue(snapshot.tallyOn)
        assertEquals(45, snapshot.teleprompter.speed)
        assertEquals(12.5, snapshot.teleprompter.offset, 0.001)
        assertEquals(12.5, snapshot.system.cpu, 0.001)
        assertTrue(snapshot.operable)
        assertFalse(snapshot.canAdmin)
    }

    @Test
    fun appliesPatchOnlyToProvidedFields() {
        val base = SnapshotCodec.parse(fullState)!!
        val patch = buildJsonObject {
            put("recordTime", "00:02:00")
            put("streamTime", "00:00:05")
        }
        val merged = SnapshotCodec.applyPatch(base, patch)!!
        assertEquals("00:02:00", merged.recordTime)
        assertEquals("00:00:05", merged.streamTime)
        assertEquals("开场", merged.currentScene)
        assertEquals(45, merged.teleprompter.speed)
    }

    @Test
    fun patchWithNestedTimer() {
        val base = SnapshotCodec.parse(fullState)!!
        val patch: JsonObject = buildJsonObject {
            put("timer", buildJsonObject {
                put("state", "paused")
                put("display", "00:30")
            })
        }
        val merged = SnapshotCodec.applyPatch(base, patch)!!
        assertEquals("paused", merged.timer.state)
        assertEquals("00:30", merged.timer.display)
        assertEquals("开场", merged.currentScene)
    }

    @Test
    fun invalidJsonReturnsNull() {
        assertNull(SnapshotCodec.parse("{ not json"))
        assertNull(SnapshotCodec.parse("[]"))
    }

    @Test
    fun emptyObjectYieldsDefaults() {
        val snapshot = SnapshotCodec.parse(buildJsonObject {})!!
        assertEquals("", snapshot.currentScene)
        assertEquals("viewer", snapshot.role)
        assertEquals("00:00:00", snapshot.recordTime)
    }

    @Test
    fun rolesUseOrdinalLevels() {
        assertTrue(Roles.allows("admin", Roles.Operator))
        assertTrue(Roles.allows("operator", Roles.Viewer))
        assertFalse(Roles.allows("viewer", Roles.Operator))
        // 空角色按 viewer 处理：只读能力放行，操作类拒绝。
        assertTrue(Roles.allows("", Roles.Viewer))
        assertFalse(Roles.allows("", Roles.Operator))
        assertEquals(2, Roles.level("ADMIN"))
    }
}

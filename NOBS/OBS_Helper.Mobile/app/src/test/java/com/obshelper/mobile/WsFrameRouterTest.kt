package com.obshelper.mobile

import com.obshelper.mobile.net.LinkEvent
import com.obshelper.mobile.net.WsFrameRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 控制通道的帧分发是纯逻辑，脱离网络单测（协议 v1 §5）。 */
class WsFrameRouterTest {

    private val events = mutableListOf<LinkEvent>()
    private val completed = mutableListOf<LinkEvent.CommandResult>()
    private var pongsSent = 0
    private var pongsSeen = 0

    private val router = WsFrameRouter(
        emit = { events += it },
        complete = { completed += it },
        sendPong = { pongsSent++ },
        onPong = { pongsSeen++ },
    )

    @Test
    fun stateFrameBecomesSnapshot() {
        val handled = router.handle(
            """{"type":"state","currentScene":"开场","recording":true,"scenes":["开场","正题"],"tally":"live"}"""
        )
        assertTrue(handled)
        assertEquals(1, events.size)
        val snapshot = (events[0] as LinkEvent.Snapshot).snapshot
        assertEquals("开场", snapshot.currentScene)
        assertTrue(snapshot.recording)
        assertTrue(snapshot.tallyOn)
        assertEquals(snapshot, router.lastSnapshot)
    }

    @Test
    fun patchMergesIntoLastSnapshot() {
        router.handle("""{"type":"state","currentScene":"A","recordTime":"00:00:01"}""")
        router.handle("""{"type":"state.patch","patch":{"recordTime":"00:00:09","streamTime":"00:00:03"}}""")
        val merged = router.lastSnapshot!!
        assertEquals("00:00:09", merged.recordTime)
        assertEquals("00:00:03", merged.streamTime)
        assertEquals("A", merged.currentScene)
        assertTrue(events.last() is LinkEvent.Patch)
    }

    @Test
    fun patchWithoutStateUsesDefaults() {
        router.handle("""{"type":"state.patch","patch":{"recordTime":"00:01:00"}}""")
        assertNotNull(router.lastSnapshot)
        assertEquals("00:01:00", router.lastSnapshot!!.recordTime)
        assertEquals("", router.lastSnapshot!!.currentScene)
    }

    @Test
    fun resultFrameCompletesRequest() {
        router.handle("""{"type":"result","requestId":"req-1","ok":true,"data":{"x":1}}""")
        assertEquals(1, completed.size)
        assertEquals("req-1", completed[0].requestId)
        assertTrue(completed[0].ok)
        assertEquals(1, events.size) // result 同时作为事件广播一次
    }

    @Test
    fun pingPongAndErrors() {
        router.handle("""{"type":"ping"}""")
        assertEquals(1, pongsSent)
        router.handle("""{"type":"pong"}""")
        assertEquals(1, pongsSeen)
        router.handle("""{"type":"error","code":"MOB_ROLE_DENIED","message":"x"}""")
        val error = events.last() as LinkEvent.ServerError
        assertEquals("MOB_ROLE_DENIED", error.code)
    }

    @Test
    fun badAndUnknownFramesKeepConnection() {
        assertFalse(router.handle("not json"))
        assertTrue(router.handle("""{"type":"something.new"}"""))
        assertTrue(events.isEmpty())
        // 坏 JSON 不影响后续帧
        router.handle("""{"type":"state","currentScene":"B"}""")
        assertEquals("B", router.lastSnapshot!!.currentScene)
    }

    @Test
    fun resetClearsBaseline() {
        router.handle("""{"type":"state","currentScene":"A"}""")
        router.reset()
        assertNull(router.lastSnapshot)
        router.handle("""{"type":"state.patch","patch":{"recordTime":"00:00:05"}}""")
        assertEquals("", router.lastSnapshot!!.currentScene)
    }
}

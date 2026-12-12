package com.obshelper.mobile

import com.obshelper.mobile.core.ReconnectBackoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackoffTest {

    @Test
    fun followsHalfSecondSteps() {
        val backoff = ReconnectBackoff()
        assertEquals(500L, backoff.nextDelayMs())
        assertEquals(1_000L, backoff.nextDelayMs())
        assertEquals(2_000L, backoff.nextDelayMs())
        assertNull(backoff.nextDelayMs())
        assertTrue(backoff.exhausted)
        assertEquals(3, backoff.attempts)
    }

    @Test
    fun resetRestartsSequence() {
        val backoff = ReconnectBackoff()
        backoff.nextDelayMs()
        backoff.nextDelayMs()
        backoff.reset()
        assertFalse(backoff.exhausted)
        assertEquals(0, backoff.attempts)
        assertEquals(500L, backoff.nextDelayMs())
    }

    @Test
    fun customSchedule() {
        val backoff = ReconnectBackoff(longArrayOf(100L, 200L, 400L, 800L, 1_600L), maxAttempts = 5)
        assertEquals(100L, backoff.nextDelayMs())
        assertEquals(200L, backoff.nextDelayMs())
        assertEquals(400L, backoff.nextDelayMs())
        assertEquals(800L, backoff.nextDelayMs())
        assertEquals(1_600L, backoff.nextDelayMs())
        assertNull(backoff.nextDelayMs())
    }
}

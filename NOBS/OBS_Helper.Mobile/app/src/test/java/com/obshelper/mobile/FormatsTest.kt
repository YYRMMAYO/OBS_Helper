package com.obshelper.mobile

import com.obshelper.mobile.core.Formats
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatsTest {

    @Test
    fun durationPadsComponents() {
        assertEquals("00:00:00", Formats.duration(0))
        assertEquals("00:00:09", Formats.duration(9))
        assertEquals("00:01:02", Formats.duration(62))
        assertEquals("01:00:00", Formats.duration(3600))
        assertEquals("26:31:05", Formats.duration(95465))
        assertEquals("00:00:00", Formats.duration(-5))
    }

    @Test
    fun latencySwitchesToSeconds() {
        assertEquals("0ms", Formats.latency(0))
        assertEquals("250ms", Formats.latency(250))
        assertEquals("1.5s", Formats.latency(1500))
        assertEquals("-", Formats.latency(-1))
    }

    @Test
    fun bitrateUsesMegabitsAboveThousand() {
        assertEquals("2.5Mbps", Formats.bitrate(2500))
        assertEquals("800kbps", Formats.bitrate(800))
        assertEquals("-", Formats.bitrate(0))
    }

    @Test
    fun megabytesSwitchToGigabytes() {
        assertEquals("512MB", Formats.megabytes(512.0))
        assertEquals("1.5GB", Formats.megabytes(1536.0))
    }

    @Test
    fun percentClamps() {
        assertEquals("37%", Formats.percent(0.37))
        assertEquals("100%", Formats.percent(1.4))
        assertEquals("0%", Formats.percent(-0.2))
    }
}

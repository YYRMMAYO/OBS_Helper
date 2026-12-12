package com.obshelper.mobile

import com.obshelper.mobile.stream.Layouts
import com.obshelper.mobile.stream.Qualities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QualityTest {

    @Test
    fun parseFallsBackTo720p() {
        assertEquals("720p30", Qualities.parse(null).id)
        assertEquals("720p30", Qualities.parse("nonsense").id)
        assertEquals("1080p30", Qualities.parse("1080P30").id)
        assertEquals("540p30", Qualities.parse(" 540p30 ").id)
    }

    @Test
    fun downgradeChainStopsAt540p() {
        val from1080 = Qualities.downgrade(Qualities.Hd1080)!!
        assertEquals("720p30", from1080.id)
        val from720 = Qualities.downgrade(from1080)!!
        assertEquals("540p30", from720.id)
        assertNull(Qualities.downgrade(from720))
    }

    @Test
    fun labelsAreCompact() {
        assertEquals("1080p30", Qualities.Hd1080.label)
        assertEquals("540p30", Qualities.Low540.label)
    }

    @Test
    fun bitratesMatchProtocol() {
        assertEquals(2_500, Qualities.Hd720.bitrateKbps)
        assertEquals(5_000, Qualities.Hd1080.bitrateKbps)
        assertEquals(1_200, Qualities.Low540.bitrateKbps)
    }

    @Test
    fun layoutsNormalize() {
        assertEquals(Layouts.Fullscreen, Layouts.normalize("FULLSCREEN"))
        assertEquals(Layouts.PipBottomRight, Layouts.normalize("pip-bottom-right"))
        assertEquals(Layouts.SideLeftThird, Layouts.normalize(" side-left-third "))
        assertEquals(Layouts.PortraitCrop, Layouts.normalize("portrait-crop"))
        assertEquals(Layouts.Fullscreen, Layouts.normalize("unknown"))
        assertEquals(4, Layouts.all.size)
    }
}

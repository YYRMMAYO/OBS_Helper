package com.obshelper.mobile

import com.obshelper.mobile.paired.PairLink
import com.obshelper.mobile.paired.PairParseResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairLinkTest {

    @Test
    fun parsesAppPayload() {
        val raw = "obshelper://pair?h=192.168.1.9&p=17654&id=abc123&s=secret-value&fp=AbCdEfGh&v=1"
        val result = PairLink.parse(raw)
        assertTrue(result is PairParseResult.Ok)
        val target = (result as PairParseResult.Ok).target
        assertEquals("192.168.1.9", target.host)
        assertEquals(17654, target.port)
        assertEquals("abc123", target.pairId)
        assertEquals("secret-value", target.secret)
        assertEquals("AbCdEfGh", target.pin)
        assertEquals(false, target.legacy)
    }

    @Test
    fun parsesAppPayloadWithoutPin() {
        val result = PairLink.parse("obshelper://pair?h=10.0.0.2&p=17654&id=x&s=y")
        assertTrue(result is PairParseResult.Ok)
        assertNull((result as PairParseResult.Ok).target.pin)
    }

    @Test
    fun decodesPercentEncodedValues() {
        val result = PairLink.parse("obshelper://pair?h=10.0.0.2&p=17654&id=a%20b&s=s%2F1")
        assertTrue(result is PairParseResult.Ok)
        val target = (result as PairParseResult.Ok).target
        assertEquals("a b", target.pairId)
        assertEquals("s/1", target.secret)
    }

    @Test
    fun rejectsMissingHost() {
        val result = PairLink.parse("obshelper://pair?p=17654&id=x&s=y")
        assertTrue(result is PairParseResult.Invalid)
        assertEquals(PairParseResult.Reason.Host, (result as PairParseResult.Invalid).reason)
    }

    @Test
    fun rejectsBadPort() {
        val result = PairLink.parse("obshelper://pair?h=1.2.3.4&p=70000&id=x&s=y")
        assertEquals(PairParseResult.Reason.Port, (result as PairParseResult.Invalid).reason)
    }

    @Test
    fun rejectsForeignScheme() {
        assertEquals(PairParseResult.Reason.Scheme, (PairLink.parse("ftp://x") as PairParseResult.Invalid).reason)
    }

    @Test
    fun rejectsEmpty() {
        assertEquals(PairParseResult.Reason.Empty, (PairLink.parse("   ") as PairParseResult.Invalid).reason)
    }

    @Test
    fun parsesLegacyUrl() {
        val result = PairLink.parse("http://192.168.1.9:35400/m/PAIRID#SECRET")
        assertTrue(result is PairParseResult.Ok)
        val target = (result as PairParseResult.Ok).target
        assertEquals("192.168.1.9", target.host)
        // 旧链接里的端口属于网页服务器；App 必须连固定网关端口，否则会 TLS 握手超时。
        assertEquals(PairLink.DefaultGatewayPort, target.port)
        assertEquals("PAIRID", target.pairId)
        assertEquals("SECRET", target.secret)
        assertNull(target.pin)
        assertTrue(target.legacy)
    }

    @Test
    fun legacyWithoutPortUsesGatewayDefault() {
        val result = PairLink.parse("http://192.168.1.9/m/PAIRID#SECRET")
        assertEquals(PairLink.DefaultGatewayPort, (result as PairParseResult.Ok).target.port)
    }

    @Test
    fun legacySupportsQuerySecret() {
        val result = PairLink.parse("https://10.1.1.5:17654/m/ID?s=Q")
        assertEquals("Q", (result as PairParseResult.Ok).target.secret)
    }

    @Test
    fun manualHostWithPort() {
        val parsed = PairLink.parseManualHost("192.168.1.9:17654")
        assertEquals("192.168.1.9" to 17654, parsed)
    }

    @Test
    fun manualHostWithoutPort() {
        assertEquals("192.168.1.9" to PairLink.DefaultGatewayPort, PairLink.parseManualHost("192.168.1.9"))
    }

    @Test
    fun manualIpv6Host() {
        assertEquals("[fe80::1]" .removeSurrounding("[", "]") to 17654, PairLink.parseManualHost("[fe80::1]:17654"))
    }

    @Test
    fun manualHostRejectsGarbage() {
        assertNull(PairLink.parseManualHost("not a host"))
        assertNull(PairLink.parseManualHost(""))
        assertNull(PairLink.parseManualHost("1.2.3.4:99999"))
    }
}

package com.stalkerott.firetv.data

import com.stalkerott.firetv.model.StbIdentityGenerator
import com.stalkerott.firetv.ui.components.stripChannelPrefix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverhaulFeaturesTest {

    @Test
    fun `generateMac matches Infomir MAG OUI format and varies`() {
        val macRegex = Regex("^00:1A:79:[0-9A-F]{2}:[0-9A-F]{2}:[0-9A-F]{2}$")
        val samples = (1..12).map { StbIdentityGenerator.generateMac() }
        samples.forEach { mac ->
            assertTrue("Expected MAG MAC format, got: $mac", macRegex.matches(mac))
        }
        assertTrue("Expected multiple unique MACs", samples.toSet().size > 1)
    }

    @Test
    fun `generateSerialNumber matches 13-char uppercase hex MAG SN format`() {
        val snRegex = Regex("^[0-9A-F]{13}$")
        val samples = (1..12).map { StbIdentityGenerator.generateSerialNumber() }
        samples.forEach { sn ->
            assertTrue("Expected 13-char uppercase hex SN, got: $sn", snRegex.matches(sn))
        }
        assertTrue("Expected multiple unique SNs", samples.toSet().size > 1)
    }

    @Test
    fun `plainLanguageHint returns actionable guidance for known portal and ExoPlayer codes`() {
        val (cfTitle, cfHint) = DiagnosticsLog.plainLanguageHint("STK-CF-403")
        assertTrue(cfTitle.contains("Cloudflare", ignoreCase = true) || cfTitle.contains("Firewall", ignoreCase = true))
        assertTrue(cfHint.isNotBlank())

        val (snTitle, snHint) = DiagnosticsLog.plainLanguageHint("STK-SN-LOCK")
        assertTrue(snTitle.contains("Serial", ignoreCase = true))
        assertTrue(snHint.isNotBlank())

        val (authTitle, authHint) = DiagnosticsLog.plainLanguageHint("STK-AUTH-401")
        assertTrue(authTitle.isNotBlank() && authHint.isNotBlank())

        val (netTitle, netHint) = DiagnosticsLog.plainLanguageHint("EXO-NET-IO")
        assertTrue(netTitle.isNotBlank() && netHint.isNotBlank())

        val (unknownTitle, unknownHint) = DiagnosticsLog.plainLanguageHint("CUSTOM-XYZ")
        assertTrue(unknownTitle.isNotBlank() && unknownHint.isNotBlank())
    }

    @Test
    fun `stripChannelPrefix cleans provider region prefixes while preserving normal names`() {
        assertEquals("Star Maa HD", stripChannelPrefix("IN| Star Maa HD"))
        assertEquals("Gemini TV HD", stripChannelPrefix("|IN| Gemini TV HD"))
        assertEquals("HBO Max", stripChannelPrefix("[US] HBO Max"))
        assertEquals("ESPN 1", stripChannelPrefix("US - ESPN 1"))
        assertEquals("Sony Sab", stripChannelPrefix("IND: Sony Sab"))
        assertEquals("BBC World News", stripChannelPrefix("BBC World News"))
        assertEquals("A", stripChannelPrefix("A"))
        assertNotEquals("", stripChannelPrefix("IN| "))
    }
}

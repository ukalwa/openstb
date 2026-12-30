package com.stalkerott.firetv.data

import com.stalkerott.firetv.model.PortalConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StalkerParsersTest {

    @Test
    fun normalizePortalEndpoints_handlesBareDomainAndMissingScheme() {
        val expected = listOf(
            "http://portal.example/stalker_portal/server/load.php",
            "http://portal.example/server/load.php",
            "http://portal.example/portal.php"
        )
        assertEquals(expected, StalkerParsers.normalizePortalEndpoints("http://portal.example"))
        assertEquals(expected, StalkerParsers.normalizePortalEndpoints("portal.example"))
        assertEquals(expected, StalkerParsers.normalizePortalEndpoints("http://portal.example///"))
    }

    @Test
    fun normalizePortalEndpoints_handlesClassicPortalPathsAndTrailingSlashes() {
        val expectedRoot = listOf(
            "http://portal.example/stalker_portal/server/load.php",
            "http://portal.example/server/load.php",
            "http://portal.example/portal.php"
        )
        assertEquals(expectedRoot, StalkerParsers.normalizePortalEndpoints("http://portal.example/c/"))
        assertEquals(expectedRoot, StalkerParsers.normalizePortalEndpoints("http://portal.example/c/index.html"))

        val expectedStalker = listOf(
            "http://portal.example/stalker_portal/server/load.php",
            "http://portal.example/server/load.php",
            "http://portal.example/portal.php",
            "http://portal.example/stalker_portal/portal.php"
        )
        assertEquals(expectedStalker, StalkerParsers.normalizePortalEndpoints("http://portal.example/stalker_portal"))
        assertEquals(expectedStalker, StalkerParsers.normalizePortalEndpoints("http://portal.example/stalker_portal/c/"))
        assertEquals(
            expectedStalker,
            StalkerParsers.normalizePortalEndpoints("http://portal.example/stalker_portal/c///")
        )
    }

    @Test
    fun normalizePortalEndpoints_handlesMockSubpathAndDeduplicates() {
        val endpoints = StalkerParsers.normalizePortalEndpoints(
            "http://portal.example:8090/mock/stalker_portal/"
        )
        assertEquals(
            "http://portal.example:8090/mock/stalker_portal/server/load.php",
            endpoints.first()
        )
        assertTrue(endpoints.contains("http://portal.example:8090/mock/server/load.php"))
        assertTrue(endpoints.contains("http://portal.example:8090/stalker_portal/server/load.php"))
        assertEquals(endpoints.size, endpoints.distinct().size)

        val direct = StalkerParsers.normalizePortalEndpoints(
            "http://portal.example/stalker_portal/server/load.php"
        )
        assertEquals("http://portal.example/stalker_portal/server/load.php", direct.first())
        assertEquals(direct.size, direct.distinct().size)

        assertTrue(StalkerParsers.normalizePortalEndpoints("   ").isEmpty())
    }

    @Test
    fun cleanStreamCmd_stripsAllKnownStreamPrefixesAndWhitespace() {
        assertEquals(
            "http://stream.portal.example/live/101.m3u8",
            StalkerParsers.cleanStreamCmd("ffmpeg http://stream.portal.example/live/101.m3u8")
        )
        assertEquals(
            "http://stream.portal.example/live/102.ts",
            StalkerParsers.cleanStreamCmd("ffrt http://stream.portal.example/live/102.ts")
        )
        assertEquals(
            "http://stream.portal.example/live/103.ts",
            StalkerParsers.cleanStreamCmd("ffrt2 http://stream.portal.example/live/103.ts")
        )
        assertEquals(
            "http://stream.portal.example/vod/movie.mp4",
            StalkerParsers.cleanStreamCmd("auto http://stream.portal.example/vod/movie.mp4")
        )
        assertEquals(
            "http://stream.portal.example/vod/movie4k.mkv",
            StalkerParsers.cleanStreamCmd("  'FFMPEG ffrt3 http://stream.portal.example/vod/movie4k.mkv'  ")
        )
        assertEquals(
            "https://cdn.portal.example/hls/master.m3u8",
            StalkerParsers.cleanStreamCmd("https://cdn.portal.example/hls/master.m3u8")
        )
        assertEquals("", StalkerParsers.cleanStreamCmd("   \t  "))
    }

    @Test
    fun resolvePortalAssetUrl_resolvesRelativePreservesAbsoluteAndDataHandlesBlank() {
        assertEquals(
            "http://portal.example:8090/mock/artwork/poster/mov_1.svg",
            StalkerParsers.resolvePortalAssetUrl(
                "http://portal.example:8090/mock/stalker_portal",
                "/mock/artwork/poster/mov_1.svg"
            )
        )
        assertEquals(
            "https://portal.example/posters/mov_2.jpg",
            StalkerParsers.resolvePortalAssetUrl(
                "https://portal.example/stalker_portal/c/",
                "posters/mov_2.jpg"
            )
        )
        assertEquals(
            "https://cdn.portal.example/art/banner.jpg",
            StalkerParsers.resolvePortalAssetUrl(
                "https://portal.example/c/",
                "//cdn.portal.example/art/banner.jpg"
            )
        )
        assertEquals(
            "https://images.portal.example/p/123.jpg",
            StalkerParsers.resolvePortalAssetUrl(
                "http://portal.example:8090/mock/stalker_portal",
                "https://images.portal.example/p/123.jpg"
            )
        )
        val dataUri = "data:image/svg+xml;base64,PHN2Zz48L3N2Zz4="
        assertEquals(
            dataUri,
            StalkerParsers.resolvePortalAssetUrl("http://portal.example", dataUri)
        )
        assertEquals("", StalkerParsers.resolvePortalAssetUrl("http://portal.example", ""))
        assertEquals("", StalkerParsers.resolvePortalAssetUrl("http://portal.example", "   "))
    }

    @Test
    fun parseProfileBlockError_detectsSn1001StripsHtmlAndAllowsValidProfile() {
        val blockedWithHtml = JSONObject(
            mapOf(
                "status" to 1,
                "msg" to "Access denied",
                "block_msg" to "<b>Serial number mismatch</b><br/>Please contact your provider (SN1001)"
            )
        )
        val (code, message) = StalkerParsers.parseProfileBlockError(blockedWithHtml)
        assertEquals("SN1001", code)
        assertEquals(
            "Access denied: Serial number mismatch Please contact your provider (SN1001)",
            message
        )
        assertFalse(message!!.contains("<b>"))
        assertFalse(message.contains("<br/>"))

        val blockedBareSn = JSONObject(
            mapOf(
                "status" to 1,
                "block_msg" to "Device blocked with code SN1001"
            )
        )
        val (bareCode, bareMsg) = StalkerParsers.parseProfileBlockError(blockedBareSn)
        assertEquals("SN1001", bareCode)
        assertEquals("Device blocked with code SN1001", bareMsg)

        val validProfile = JSONObject(
            mapOf(
                "id" to "1",
                "status" to 0,
                "mac" to "00:1A:79:00:00:01",
                "block_msg" to "",
                "msg" to ""
            )
        )
        val (okCode, okMsg) = StalkerParsers.parseProfileBlockError(validProfile)
        assertNull(okCode)
        assertNull(okMsg)
    }

    @Test
    fun derivePortalRefererAndDirectPlayableUrlCheck() {
        assertEquals(
            "http://portal.example:8090/mock/stalker_portal/c/",
            StalkerParsers.derivePortalReferer("http://portal.example:8090/mock/stalker_portal/server/load.php")
        )
        assertTrue(StalkerParsers.isDirectPlayableUrl("http://stream.portal.example/live/1.m3u8"))
        assertFalse(StalkerParsers.isDirectPlayableUrl("http://localhost/ch/101"))
        assertFalse(StalkerParsers.isDirectPlayableUrl("http://127.0.0.1/ch/5"))
        assertFalse(StalkerParsers.isDirectPlayableUrl("http://0.0.0.0/ch/5"))
        assertFalse(StalkerParsers.isDirectPlayableUrl("http://[::1]/ch/5"))
        assertFalse(StalkerParsers.isDirectPlayableUrl("/media/101.mpg"))
    }

    @Test
    fun isAdultContent_detectsCensoredFieldAndAdultKeywords() {
        assertTrue(StalkerParsers.isAdultContent(censoredField = "1", title = "Movies"))
        assertTrue(StalkerParsers.isAdultContent(censoredField = 1, title = "Movies"))
        assertTrue(StalkerParsers.isAdultContent(censoredField = true, title = "Movies"))
        assertTrue(StalkerParsers.isAdultContent(censoredField = null, title = "XXX VIP", isCategory = true))
        assertTrue(StalkerParsers.isAdultContent(censoredField = 0, title = "Adult 18+ Channels", isCategory = true))
        assertFalse(StalkerParsers.isAdultContent(censoredField = "0", title = "Sports HD", isCategory = true))
        assertFalse(StalkerParsers.isAdultContent(censoredField = null, title = "Sci-Fi & Action", isCategory = false))
    }

    @Test
    fun parseEpisodeNumberFromTitle_prefersSxxExxOverFirstNumber() {
        assertEquals(7, StalkerParsers.parseEpisodeNumberFromTitle("Series S02E07 - Title"))
        assertEquals(12, StalkerParsers.parseEpisodeNumberFromTitle("2024 Special S1E12"))
        assertEquals(4, StalkerParsers.parseEpisodeNumberFromTitle("Season 3 Episode 04"))
        assertEquals(9, StalkerParsers.parseEpisodeNumberFromTitle("Episode 09"))
        assertNull(StalkerParsers.parseEpisodeNumberFromTitle("Pilot Without Numbers"))
    }

    @Test
    fun isHtmlOrCloudflareChallenge_distinguishesWaf403FromPlainAuthError() {
        assertTrue(
            StalkerParsers.isHtmlOrCloudflareChallenge(
                httpCode = 403,
                contentType = "text/html; charset=UTF-8",
                body = "<!DOCTYPE html><html><title>Just a moment...</title></html>"
            )
        )
        assertTrue(
            StalkerParsers.isHtmlOrCloudflareChallenge(
                httpCode = 403,
                contentType = "text/plain",
                body = "Attention Required! | Cloudflare"
            )
        )
        assertFalse(
            StalkerParsers.isHtmlOrCloudflareChallenge(
                httpCode = 403,
                contentType = "application/json",
                body = """{"error":"Authorization failed"}"""
            )
        )
    }

    @Test
    fun portalId_normalizesUrlAndMacDeterministically() {
        val a = PortalConfig(portalUrl = "http://Portal.Example:8080/stalker_portal/c/", mac = "00:1a:79:aa:bb:cc")
        val b = PortalConfig(portalUrl = "http://portal.example:8080/c/", mac = "00:1A:79:AA:BB:CC")
        val c = PortalConfig(portalUrl = "http://other.example:8080/c/", mac = "00:1A:79:AA:BB:CC")
        assertEquals(a.portalId(), b.portalId())
        assertTrue(a.portalId().length == 16)
        assertNotEquals(a.portalId(), c.portalId())
    }

    @Test
    fun resolvePortalChannelLogoUrl_handlesBareFilenamesAndAbsolutePaths() {
        assertEquals(
            "http://portal.example/stalker_portal/misc/logos/320/29277.jpeg",
            StalkerParsers.resolvePortalChannelLogoUrl(
                "http://portal.example/stalker_portal/server/load.php",
                "29277.jpeg"
            )
        )
        assertEquals(
            "http://portal.example/stalker_portal/misc/logos/320/100.png",
            StalkerParsers.resolvePortalChannelLogoUrl(
                "http://portal.example/stalker_portal/c/",
                "100.png"
            )
        )
        assertEquals(
            "http://portal.example/custom/logos/100.png",
            StalkerParsers.resolvePortalChannelLogoUrl(
                "http://portal.example/stalker_portal/server/load.php",
                "/custom/logos/100.png"
            )
        )
        assertEquals(
            "https://cdn.example/ch.png",
            StalkerParsers.resolvePortalChannelLogoUrl(
                "http://portal.example/stalker_portal/server/load.php",
                "https://cdn.example/ch.png"
            )
        )
    }

    @Test
    fun seriesCategoryClassification_splitsVodHostedShowsAndMixedCategories() {
        assertTrue(StalkerParsers.isSeriesCategoryTitle("TELUGU TV SHOWS"))
        assertTrue(StalkerParsers.isSeriesCategoryTitle("TELUGU WEB SERIES"))
        assertTrue(StalkerParsers.isSeriesCategoryTitle("AHA TELUGU SERIES"))
        assertTrue(StalkerParsers.isSeriesCategoryTitle("NETFLIX ENGLISH SHOWS"))
        assertTrue(StalkerParsers.isSeriesCategoryTitle("BANGLA NATOK"))
        assertFalse(StalkerParsers.isMixedMovieSeriesCategoryTitle("TELUGU WEB SERIES"))

        assertFalse(StalkerParsers.isSeriesCategoryTitle("TELUGU LATEST MOVIES"))
        assertFalse(StalkerParsers.isSeriesCategoryTitle("TELUGU DUBBED MOVIES"))
        assertFalse(StalkerParsers.isSeriesCategoryTitle("AHA TELUGU MOVIES"))
        assertFalse(StalkerParsers.isSeriesCategoryTitle("FOR ADULTS"))

        assertTrue(StalkerParsers.isSeriesCategoryTitle("ANIME MOVIES/SERIES (PG)"))
        assertTrue(StalkerParsers.isMixedMovieSeriesCategoryTitle("ANIME MOVIES/SERIES (PG)"))
    }
}

package com.stalkerott.firetv.data

import com.stalkerott.firetv.ui.components.StalkerImageLoader
import com.stalkerott.firetv.ui.util.QrCodeMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder

class DiagnosticsLogTest {

    @Before
    fun setUp() {
        DiagnosticsLog.clear()
    }

    // -------------------------------------------------------------------------
    // 1. Secret Redaction
    // -------------------------------------------------------------------------

    @Test
    fun redact_stripsUrlsMacsSerialsIpsTokensAndPins() {
        val raw = "Failed handshake https://secret-iptv.example.com:8080/stalker_portal/server/load.php " +
            "from 192.168.1.42:8000 mac=00:1A:79:AB:CD:EF sn=SN9988776655 device_id=DEVID12345 " +
            "token=deadbeef0123456789abcdef01234567 api_key=MYSECRETKEY99 pin=4321"

        val redacted = DiagnosticsLog.redact(raw)

        assertFalse("URL leaked: $redacted", redacted.contains("secret-iptv.example.com"))
        assertFalse("IP leaked: $redacted", redacted.contains("192.168.1.42"))
        assertFalse("MAC leaked: $redacted", redacted.contains("00:1A:79:AB:CD:EF", ignoreCase = true))
        assertFalse("SN leaked: $redacted", redacted.contains("SN9988776655"))
        assertFalse("Device ID leaked: $redacted", redacted.contains("DEVID12345"))
        assertFalse("Token leaked: $redacted", redacted.contains("deadbeef0123456789abcdef01234567"))
        assertFalse("API key leaked: $redacted", redacted.contains("MYSECRETKEY99"))
        assertFalse("PIN leaked: $redacted", redacted.contains("4321"))

        assertTrue(redacted.contains("<portal-url>"))
        assertTrue(redacted.contains("<ip>"))
        assertTrue(redacted.contains("mac=<redacted>") || redacted.contains("<mac>"))
        assertTrue(redacted.contains("sn=<redacted>"))
        assertTrue(redacted.contains("device_id=<redacted>"))
        assertTrue(redacted.contains("token=<redacted>"))
        assertTrue(redacted.contains("api_key=<redacted>"))
        assertTrue(redacted.contains("pin=<redacted>"))
    }

    @Test
    fun redact_handlesDashFormattedMacAndStandaloneHexToken() {
        val raw = "Auth rejected for 00-1a-79-11-22-33 bearer 0123456789abcdef0123456789abcdef at 10.0.0.9"
        val redacted = DiagnosticsLog.redact(raw)

        assertFalse(redacted.contains("00-1a-79-11-22-33", ignoreCase = true))
        assertFalse(redacted.contains("0123456789abcdef0123456789abcdef"))
        assertFalse(redacted.contains("10.0.0.9"))
        assertTrue(redacted.contains("<mac>"))
        assertTrue(redacted.contains("<token>"))
        assertTrue(redacted.contains("<ip>"))
    }

    // -------------------------------------------------------------------------
    // 2. Canonical Error Code Mapping & Ring Buffer
    // -------------------------------------------------------------------------

    @Test
    fun mapStalkerCode_mapsAllCanonicalCategories() {
        assertEquals("STK-CF-403", DiagnosticsLog.mapStalkerCode("CLOUDFLARE_BLOCKED", null))
        assertEquals("STK-CF-403", DiagnosticsLog.mapStalkerCode("HTTP_403", "Cloudflare challenge"))
        assertEquals("STK-SN-LOCK", DiagnosticsLog.mapStalkerCode("HTTP_200", "Serial number mismatch SN1001"))
        assertEquals("STK-AUTH-401", DiagnosticsLog.mapStalkerCode("AUTH_FAILED", "Handshake rejected"))
        assertEquals("STK-LIMIT", DiagnosticsLog.mapStalkerCode("STREAM_LIMIT", "Connection limit reached"))
        assertEquals("STK-NO-LINK", DiagnosticsLog.mapStalkerCode("NOTHING_TO_PLAY", "nothing_to_play"))
        assertEquals("STK-LOCALHOST", DiagnosticsLog.mapStalkerCode("LOCALHOST_URL", "127.0.0.1"))
        assertEquals("STK-MEM-CAP", DiagnosticsLog.mapStalkerCode("PAYLOAD_TOO_LARGE", "cap exceeded"))
        assertEquals("STK-NO-ALLCH", DiagnosticsLog.mapStalkerCode("ALL_CHANNELS_UNSUPPORTED", null))
        assertEquals("STK-HTTP-5XX", DiagnosticsLog.mapStalkerCode("HTTP_502", "Bad Gateway"))
        assertEquals("STK-HTTP-4XX", DiagnosticsLog.mapStalkerCode("HTTP_404", "Not Found"))
        assertEquals("STK-TIMEOUT", DiagnosticsLog.mapStalkerCode("ERR", "Read timed out"))
        assertEquals("STK-NET-ERR", DiagnosticsLog.mapStalkerCode("NETWORK_ERROR", "Unable to resolve host"))
        assertEquals("STK-BAD-JSON", DiagnosticsLog.mapStalkerCode("INVALID_JSON", "unexpected token"))
        assertEquals("STK-ERR", DiagnosticsLog.mapStalkerCode("UNKNOWN", "other"))
    }

    @Test
    fun mapExoErrorCode_mapsAllCanonicalCategories() {
        assertEquals("EXO-LIVE-LAG", DiagnosticsLog.mapExoErrorCode("ERROR_CODE_BEHIND_LIVE_WINDOW"))
        assertEquals("EXO-DECODER", DiagnosticsLog.mapExoErrorCode("ERROR_CODE_DECODER_INIT_FAILED"))
        assertEquals("EXO-AUDIO", DiagnosticsLog.mapExoErrorCode("ERROR_CODE_AUDIO_TRACK_WRITE_FAILED"))
        assertEquals("EXO-TIMEOUT", DiagnosticsLog.mapExoErrorCode("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT"))
        assertEquals("EXO-NET-IO", DiagnosticsLog.mapExoErrorCode("ERROR_CODE_IO_BAD_HTTP_STATUS"))
        assertEquals("EXO-PARSE", DiagnosticsLog.mapExoErrorCode("ERROR_CODE_PARSING_MANIFEST_MALFORMED"))
        assertEquals("EXO-DRM", DiagnosticsLog.mapExoErrorCode("ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED"))
        assertEquals("EXO-ERR", DiagnosticsLog.mapExoErrorCode("ERROR_CODE_UNSPECIFIED"))
        assertEquals("EXO-UNKNOWN", DiagnosticsLog.mapExoErrorCode(null))
    }

    @Test
    fun recordAndBuildGitHubIssueUrl_neverLeaksSecretsAndReturnsLatestErrorCode() {
        assertEquals("OK", DiagnosticsLog.latestErrorCode())

        DiagnosticsLog.record("INFO", "sync", "Catalog sync started")
        assertEquals("OK", DiagnosticsLog.latestErrorCode())

        DiagnosticsLog.record(
            code = "STK-AUTH-401",
            category = "portal",
            rawMessage = "Handshake failed at http://my-private-portal.net:88/c/ for mac=00:1A:79:99:88:77 sn=XYZ987654321"
        )
        DiagnosticsLog.record(
            code = "EXO-NET-IO",
            category = "player",
            rawMessage = "Stream error at http://192.168.55.12:8080/live/play?token=abcdef1234567890abcdef1234567890"
        )

        assertEquals("EXO-NET-IO", DiagnosticsLog.latestErrorCode())
        val recent = DiagnosticsLog.recent(10)
        assertEquals(3, recent.size)
        assertEquals("EXO-NET-IO", recent[0].code)
        assertEquals("STK-AUTH-401", recent[1].code)

        val issueUrl = DiagnosticsLog.buildGitHubIssueUrl(
            repoSlug = "openstb/openstb",
            appVersion = "2.0.0",
            androidApi = 28,
            deviceModel = "Amazon AFTMM",
            abi = "armeabi-v7a",
            heapLimitMb = 384,
            cacheStats = "ch=5400 mov=2100 ser=480 ep=120 epg=340"
        )

        assertTrue(issueUrl.startsWith("https://github.com/openstb/openstb/issues/new?title="))
        val decoded = URLDecoder.decode(issueUrl, "UTF-8")
        assertTrue(decoded.contains("[EXO-NET-IO]"))
        assertTrue(decoded.contains("Amazon AFTMM"))
        assertTrue(decoded.contains("384MB heap"))
        assertFalse("Portal host leaked in issue URL", decoded.contains("my-private-portal.net"))
        assertFalse("MAC leaked in issue URL", decoded.contains("00:1A:79:99:88:77", ignoreCase = true))
        assertFalse("SN leaked in issue URL", decoded.contains("XYZ987654321"))
        assertFalse("IP leaked in issue URL", decoded.contains("192.168.55.12"))
        assertFalse("Token leaked in issue URL", decoded.contains("abcdef1234567890abcdef1234567890"))
    }

    // -------------------------------------------------------------------------
    // 3. Coil Portal-Host Header Scoping
    // -------------------------------------------------------------------------

    @Test
    fun stalkerImageLoader_scopesPortalHeadersStrictlyToPortalHost() {
        val portal = "http://portal.example.org:8080/stalker_portal/c/"
        assertTrue(StalkerImageLoader.shouldAttachPortalHeaders("http://portal.example.org:8080/misc/logos/1.png", portal))
        assertTrue(StalkerImageLoader.shouldAttachPortalHeaders("https://PORTAL.EXAMPLE.ORG/posters/42.jpg", portal))
        assertFalse(StalkerImageLoader.shouldAttachPortalHeaders("https://image.tmdb.org/t/p/w342/abc.jpg", portal))
        assertFalse(StalkerImageLoader.shouldAttachPortalHeaders("https://evil-portal.example.org/x.jpg", portal))
        assertFalse(StalkerImageLoader.shouldAttachPortalHeaders("http://portal.example.org/a.png", ""))
    }

    // -------------------------------------------------------------------------
    // 4. QrCodeMatrix ISO/IEC 18004 Spec Validation & Full Decode Round-Trip
    // -------------------------------------------------------------------------

    @Test
    fun qrCodeMatrix_shortPayload_validStructureAndExactRoundTripDecode() {
        val text = "Hello, OpenSTB!"
        val qr = QrCodeMatrix.encode(text)

        assertEquals(1, qr.version)
        assertEquals(21, qr.size)
        assertQrStructuralInvariants(qr)
        assertEquals(text, decodeAndVerifyByteModeQr(qr))
    }

    @Test
    fun qrCodeMatrix_typical600PlusCharGitHubIssueUrl_validStructureZeroRsSyndromeAndExactDecode() {
        DiagnosticsLog.record("STK-AUTH-401", "portal", "Handshake timeout after 15s on retry 2")
        DiagnosticsLog.record("EXO-NET-IO", "player", "HTTP 503 while switching live channel")
        DiagnosticsLog.record("SYNC-PARTIAL", "sync", "VOD genre page cap reached at 1200 items")

        val issueUrl = DiagnosticsLog.buildGitHubIssueUrl(
            repoSlug = "openstb/openstb",
            appVersion = "2.0.0",
            androidApi = 28,
            deviceModel = "Amazon AFTMM Fire TV Stick 4K",
            abi = "armeabi-v7a",
            heapLimitMb = 384,
            cacheStats = "ch=15200 mov=4800 ser=920 ep=410 epg=1200"
        )

        // Ensure payload exercises multi-block Version >= 10 encoding (~600-950 bytes)
        assertTrue("Expected realistic >= 500 char issue URL, got ${issueUrl.length}", issueUrl.length >= 500)
        assertTrue("Expected issue URL to fit within QR max capacity", issueUrl.length <= 1250)

        val qr = QrCodeMatrix.encode(issueUrl)
        assertTrue("Expected version >= 10 for ${issueUrl.length}-char URL, got v${qr.version}", qr.version >= 10)
        assertEquals(qr.version * 4 + 17, qr.size)

        assertQrStructuralInvariants(qr)
        val decoded = decodeAndVerifyByteModeQr(qr)
        assertEquals(issueUrl, decoded)
    }

    @Test
    fun qrCodeMatrix_utf8AndBoundaryVersionSizes_roundTripCleanly() {
        val payloads = listOf(
            "A",
            "OpenSTB ★ Fire TV — 4K",
            "https://github.com/openstb/openstb/issues/new?" + "x".repeat(200),
            "https://github.com/openstb/openstb/issues/new?" + "y".repeat(600),
            "https://github.com/openstb/openstb/issues/new?" + "z".repeat(950)
        )

        for (payload in payloads) {
            val qr = QrCodeMatrix.encode(payload)
            assertQrStructuralInvariants(qr)
            val decoded = decodeAndVerifyByteModeQr(qr)
            assertEquals("Round-trip mismatch for len=${payload.length} (v${qr.version})", payload, decoded)
        }
    }

    @Test
    fun qrCodeMatrix_rejectsEmptyAndOversizedPayloads() {
        try {
            QrCodeMatrix.encode("")
            fail("Expected IllegalArgumentException for empty payload")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        try {
            QrCodeMatrix.encode("a".repeat(1400))
            fail("Expected IllegalArgumentException for oversized payload")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // =========================================================================
    // Independent ISO/IEC 18004 QR Structural + RS Syndrome + Byte-Mode Verifier
    // =========================================================================

    private fun assertQrStructuralInvariants(qr: QrCodeMatrix) {
        val n = qr.size
        assertEquals(qr.version * 4 + 17, n)

        // 1. Verify all three 7x7 finder patterns + white separators
        val finderOrigins = listOf(0 to 0, (n - 7) to 0, 0 to (n - 7))
        for ((ox, oy) in finderOrigins) {
            for (dy in -1..7) {
                for (dx in -1..7) {
                    val x = ox + dx
                    val y = oy + dy
                    if (x !in 0 until n || y !in 0 until n) continue
                    val expectedDark = if (dx in 0..6 && dy in 0..6) {
                        dx == 0 || dx == 6 || dy == 0 || dy == 6 || (dx in 2..4 && dy in 2..4)
                    } else {
                        false // white separator
                    }
                    assertEquals("Finder mismatch at (row=$y,col=$x) for v${qr.version}", expectedDark, qr.get(y, x))
                }
            }
        }

        // 2. Verify dark module at (row = size - 8, col = 8)
        assertTrue("Dark module at (row=${n - 8}, col=8) must be true", qr.get(n - 8, 8))

        // 3. Verify timing patterns on row 6 and col 6 between finders
        for (i in 8 until (n - 8)) {
            assertEquals("Horizontal timing mismatch at (row=6,col=$i)", i % 2 == 0, qr.get(6, i))
            assertEquals("Vertical timing mismatch at (row=$i,col=6)", i % 2 == 0, qr.get(i, 6))
        }

        // 4. Verify both copies of the 15-bit format information match and have valid BCH(15,5)
        val fmt1 = readFormatInfoCopy1(qr)
        val fmt2 = readFormatInfoCopy2(qr)
        assertEquals("Format info copies must match", fmt1, fmt2)
        val unmaskedFmt = fmt1 xor 0x5412
        val data5 = unmaskedFmt ushr 10
        assertEquals("Format ECC level must be L (01)", 0b01, data5 ushr 3)
        val expectedFmt = computeFormatBitsBch(data5)
        assertEquals("Format BCH(15,5) check failed", expectedFmt, fmt1)

        // 5. For version >= 7, verify both 18-bit version info blocks match valid BCH(18,6)
        if (qr.version >= 7) {
            val expectedVerBits = computeVersionBitsBch(qr.version)
            var topRightBits = 0
            var bottomLeftBits = 0
            for (i in 0 until 18) {
                val a = n - 11 + (i % 3)
                val b = i / 3
                if (qr.get(b, a)) topRightBits = topRightBits or (1 shl i)
                if (qr.get(a, b)) bottomLeftBits = bottomLeftBits or (1 shl i)
            }
            assertEquals("Top-right version info invalid for v${qr.version}", expectedVerBits, topRightBits)
            assertEquals("Bottom-left version info invalid for v${qr.version}", expectedVerBits, bottomLeftBits)
        }
    }

    private fun readFormatInfoCopy1(qr: QrCodeMatrix): Int {
        var bits = 0
        for (i in 0..5) if (qr.get(i, 8)) bits = bits or (1 shl i)
        if (qr.get(7, 8)) bits = bits or (1 shl 6)
        if (qr.get(8, 8)) bits = bits or (1 shl 7)
        if (qr.get(8, 7)) bits = bits or (1 shl 8)
        for (i in 9..14) if (qr.get(8, 14 - i)) bits = bits or (1 shl i)
        return bits
    }

    private fun readFormatInfoCopy2(qr: QrCodeMatrix): Int {
        val n = qr.size
        var bits = 0
        for (i in 0..7) if (qr.get(8, n - 1 - i)) bits = bits or (1 shl i)
        for (i in 8..14) if (qr.get(n - 15 + i, 8)) bits = bits or (1 shl i)
        return bits
    }

    private fun computeFormatBitsBch(data5: Int): Int {
        var rem = data5
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        return ((data5 shl 10) or rem) xor 0x5412
    }

    private fun computeVersionBitsBch(version: Int): Int {
        var rem = version
        repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
        return (version shl 12) or rem
    }

    private fun decodeAndVerifyByteModeQr(qr: QrCodeMatrix): String {
        val v = qr.version
        val n = qr.size
        val fmt = readFormatInfoCopy1(qr) xor 0x5412
        val mask = (fmt ushr 10) and 0x07

        // Rebuild function-module mask independently from ISO/IEC 18004 rules
        val isFunc = Array(n) { BooleanArray(n) }
        fun markRect(x0: Int, y0: Int, w: Int, h: Int) {
            for (y in y0 until (y0 + h)) {
                for (x in x0 until (x0 + w)) {
                    if (x in 0 until n && y in 0 until n) isFunc[y][x] = true
                }
            }
        }
        // Finders + separators + format strips
        markRect(0, 0, 9, 9)
        markRect(n - 8, 0, 8, 9)
        markRect(0, n - 8, 9, 8)
        // Timing
        for (i in 0 until n) {
            isFunc[6][i] = true
            isFunc[i][6] = true
        }
        // Alignment patterns
        val alignCoords = alignmentCenters(v)
        for (cy in alignCoords) {
            for (cx in alignCoords) {
                val overlapsFinder =
                    (cx == 6 && cy == 6) ||
                        (cx == 6 && cy == n - 7) ||
                        (cx == n - 7 && cy == 6)
                if (!overlapsFinder) markRect(cx - 2, cy - 2, 5, 5)
            }
        }
        // Version info
        if (v >= 7) {
            markRect(n - 11, 0, 3, 6)
            markRect(0, n - 11, 6, 3)
        }

        // Read unmasked bitstream in standard bottom-right upward-downward 2-col zigzag
        val rawBits = ArrayList<Int>(n * n)
        var x = n - 1
        var upward = true
        while (x >= 1) {
            if (x == 6) x--
            for (step in 0 until n) {
                val y = if (upward) (n - 1 - step) else step
                for (dx in 0..1) {
                    val col = x - dx
                    if (!isFunc[y][col]) {
                        val dark = qr.get(y, col) xor maskBit(mask, col, y)
                        rawBits.add(if (dark) 1 else 0)
                    }
                }
            }
            upward = !upward
            x -= 2
        }

        val spec = eccLSpec(v)
        val totalCodewords = spec.totalCodewords
        val rawCodewords = IntArray(totalCodewords)
        for (cwIdx in 0 until totalCodewords) {
            var b = 0
            for (bit in 0 until 8) {
                b = (b shl 1) or rawBits[cwIdx * 8 + bit]
            }
            rawCodewords[cwIdx] = b
        }

        // De-interleave into blocks and verify EVERY block has zero Reed-Solomon error syndrome!
        val numBlocks = spec.numBlocks
        val eccPerBlock = spec.eccPerBlock
        val totalData = totalCodewords - numBlocks * eccPerBlock
        val shortDataLen = totalData / numBlocks
        val numLongBlocks = totalData % numBlocks
        val numShortBlocks = numBlocks - numLongBlocks

        val dataBlocks = Array(numBlocks) { idx ->
            IntArray(shortDataLen + if (idx >= numShortBlocks) 1 else 0)
        }
        val eccBlocks = Array(numBlocks) { IntArray(eccPerBlock) }

        var ptr = 0
        for (col in 0 until (shortDataLen + 1)) {
            for (blk in 0 until numBlocks) {
                if (col < dataBlocks[blk].size) {
                    dataBlocks[blk][col] = rawCodewords[ptr++]
                }
            }
        }
        for (col in 0 until eccPerBlock) {
            for (blk in 0 until numBlocks) {
                eccBlocks[blk][col] = rawCodewords[ptr++]
            }
        }
        assertEquals(totalCodewords, ptr)

        // Verify RS syndrome S_i = P(alpha^i) == 0 for i in 0 until eccPerBlock in GF(256)
        for (blk in 0 until numBlocks) {
            val fullBlock = IntArray(dataBlocks[blk].size + eccPerBlock)
            System.arraycopy(dataBlocks[blk], 0, fullBlock, 0, dataBlocks[blk].size)
            System.arraycopy(eccBlocks[blk], 0, fullBlock, dataBlocks[blk].size, eccPerBlock)
            for (i in 0 until eccPerBlock) {
                val root = gfPow(2, i)
                var eval = 0
                for (coeff in fullBlock) {
                    eval = gfMul(eval, root) xor coeff
                }
                assertEquals("RS syndrome != 0 for v$v block $blk root $i", 0, eval)
            }
        }

        // Reassemble sequential data bits and decode Byte mode (0100)
        val dataBits = ArrayList<Int>(totalData * 8)
        for (blk in dataBlocks) {
            for (byteVal in blk) {
                for (shift in 7 downTo 0) {
                    dataBits.add((byteVal ushr shift) and 1)
                }
            }
        }

        var bitPos = 0
        fun readBits(count: Int): Int {
            var value = 0
            repeat(count) { value = (value shl 1) or dataBits[bitPos++] }
            return value
        }

        val mode = readBits(4)
        assertEquals("Expected Byte mode (0100)", 0b0100, mode)
        val charCountBits = if (v <= 9) 8 else 16
        val byteLen = readBits(charCountBits)
        val outBytes = ByteArray(byteLen) { readBits(8).toByte() }
        return String(outBytes, Charsets.UTF_8)
    }

    private fun maskBit(mask: Int, x: Int, y: Int): Boolean = when (mask) {
        0 -> (x + y) % 2 == 0
        1 -> y % 2 == 0
        2 -> x % 3 == 0
        3 -> (x + y) % 3 == 0
        4 -> (x / 3 + y / 2) % 2 == 0
        5 -> (x * y) % 2 + (x * y) % 3 == 0
        6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
        7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
        else -> error("Invalid mask $mask")
    }

    private fun alignmentCenters(v: Int): List<Int> {
        if (v == 1) return emptyList()
        val numAlign = v / 7 + 2
        val step = if (v == 32) 26 else ((v * 4 + numAlign * 2 + 1) / (numAlign * 2 - 2)) * 2
        val res = mutableListOf(6)
        var pos = v * 4 + 10
        while (res.size < numAlign) {
            res.add(1, pos)
            pos -= step
        }
        return res
    }

    private data class EccLSpec(val totalCodewords: Int, val eccPerBlock: Int, val numBlocks: Int)

    private fun eccLSpec(version: Int): EccLSpec {
        // Independent ISO/IEC 18004 ECC-L table for versions 1..25
        val eccPerBlock = intArrayOf(
            0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26
        )[version]
        val numBlocks = intArrayOf(
            0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12
        )[version]
        val total = totalCodewordsForVersion(version)
        return EccLSpec(total, eccPerBlock, numBlocks)
    }

    private fun totalCodewordsForVersion(v: Int): Int {
        var result = (16 * v + 128) * v + 64
        if (v >= 2) {
            val numAlign = v / 7 + 2
            result -= (25 * numAlign - 10) * numAlign - 55
            if (v >= 7) result -= 36
        }
        return result / 8
    }

    private fun gfMul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var res = 0
        repeat(8) {
            if ((y and 1) != 0) res = res xor x
            val hi = x and 0x80
            x = (x shl 1) and 0xFF
            if (hi != 0) x = x xor 0x1D
            y = y ushr 1
        }
        return res
    }

    private fun gfPow(base: Int, exp: Int): Int {
        var res = 1
        repeat(exp) { res = gfMul(res, base) }
        return res
    }
}

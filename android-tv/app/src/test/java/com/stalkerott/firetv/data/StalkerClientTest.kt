package com.stalkerott.firetv.data

import com.stalkerott.firetv.model.PortalConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class StalkerClientTest {

    private lateinit var server: MockWebServer
    private lateinit var testHttpClient: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        testHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testConfig(portalPath: String = "/mock/stalker_portal"): PortalConfig =
        PortalConfig(
            portalUrl = server.url(portalPath).toString().trimEnd('/'),
            mac = TEST_MAC,
            sn = TEST_SN,
            stbModel = "MAG250"
        )

    private fun jsonResponse(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    @Test
    fun fullProtocolFlow_handshakeProfileGenresChannelsVodAndCreateLink() = runTest {
        val seenRequests = CopyOnWriteArrayList<RecordedRequest>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seenRequests.add(request)
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                if (url.encodedPath != "/mock/stalker_portal/server/load.php") {
                    return MockResponse().setResponseCode(404)
                }
                val type = url.queryParameter("type")
                val action = url.queryParameter("action")

                return when ("$type:$action") {
                    "stb:handshake" -> {
                        val cookie = request.getHeader("Cookie").orEmpty()
                        assertTrue("Expected encoded MAC cookie", cookie.contains("00%3A1A%3A79%3A00%3A00%3A01"))
                        assertTrue(
                            "Expected MAG User-Agent",
                            request.getHeader("User-Agent").orEmpty().contains("MAG200")
                        )
                        jsonResponse("""{"js":{"token":"tok_valid_001","random":"rnd_999"}}""")
                    }

                    "stb:get_profile" -> {
                        assertEquals("Bearer tok_valid_001", request.getHeader("Authorization"))
                        assertEquals(TEST_SN, url.queryParameter("sn"))
                        assertEquals("MAG250", url.queryParameter("stb_type"))
                        jsonResponse(
                            """{"js":{"id":"1","status":0,"mac":"$TEST_MAC","block_msg":"","msg":""}}"""
                        )
                    }

                    "itv:get_genres" -> {
                        assertEquals("Bearer tok_valid_001", request.getHeader("Authorization"))
                        jsonResponse(
                            """
                            {"js":[
                              {"id":"*","title":"All","alias":"all"},
                              {"id":"1","title":"News","alias":"news"},
                              {"id":"2","title":"Sports","alias":"sports"}
                            ]}
                            """.trimIndent()
                        )
                    }

                    "itv:get_all_channels" -> {
                        assertEquals("Bearer tok_valid_001", request.getHeader("Authorization"))
                        jsonResponse(
                            """
                            {"js":{"data":[
                              {
                                "id":"101",
                                "number":"1",
                                "name":"Global News HD",
                                "tv_genre_id":"1",
                                "cmd":"ffrt http://localhost/ch/101",
                                "logo":"/mock/artwork/channel/ch_101.svg",
                                "hd":1
                              },
                              {
                                "id":"102",
                                "number":"2",
                                "name":"Arena Sports 4K",
                                "tv_genre_id":"2",
                                "cmd":"ffmpeg http://localhost/ch/102",
                                "logo":"https://cdn.portal.example/logos/ch_102.png",
                                "hd":1
                              }
                            ]}}
                            """.trimIndent()
                        )
                    }

                    "vod:get_ordered_list" -> {
                        assertEquals("Bearer tok_valid_001", request.getHeader("Authorization"))
                        val page = url.queryParameter("p")
                        if (page == "1") {
                            jsonResponse(
                                """
                                {"js":{
                                  "total_items":3,
                                  "max_page_items":2,
                                  "data":[
                                    {
                                      "id":"mov_1",
                                      "name":"EN | Inception (2010) [4K]",
                                      "category_id":"10",
                                      "cmd":"/media/mov_1.mpg",
                                      "screenshot_uri":"/mock/artwork/poster/mov_1.svg",
                                      "description":"A thief enters dreams.",
                                      "rating_imdb":"8.8",
                                      "time":"148 min",
                                      "genres_str":"Sci-Fi, Thriller"
                                    },
                                    {
                                      "id":"mov_2",
                                      "name":"MULTI - Blade Runner 2049 (2017)",
                                      "category_id":"10",
                                      "cmd":"/media/mov_2.mpg",
                                      "screenshot_uri":"/mock/artwork/poster/mov_2.svg",
                                      "year":"2017"
                                    }
                                  ]
                                }}
                                """.trimIndent()
                            )
                        } else {
                            jsonResponse(
                                """
                                {"js":{
                                  "total_items":3,
                                  "max_page_items":2,
                                  "data":[
                                    {
                                      "id":"mov_3",
                                      "name":"2001: A Space Odyssey (1968)",
                                      "category_id":"10",
                                      "cmd":"/media/mov_3.mpg",
                                      "screenshot_uri":"https://cdn.portal.example/posters/mov_3.jpg"
                                    }
                                  ]
                                }}
                                """.trimIndent()
                            )
                        }
                    }

                    "itv:create_link" -> {
                        assertEquals("Bearer tok_valid_001", request.getHeader("Authorization"))
                        jsonResponse(
                            """{"js":{"cmd":"ffmpeg http://stream.portal.example/live/101.m3u8"}}"""
                        )
                    }

                    "vod:create_link" -> {
                        assertEquals("Bearer tok_valid_001", request.getHeader("Authorization"))
                        jsonResponse(
                            """{"js":{"cmd":"ffrt2 http://stream.portal.example/vod/mov_1.mp4"}}"""
                        )
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val origin = server.url("/").toString().trimEnd('/')
        val client = StalkerClient(testConfig(), testHttpClient)

        val testResult = client.testConnection()
        assertTrue(testResult.ok)
        assertTrue(testResult.handshakeOk)
        assertTrue(testResult.profileOk)
        assertNull(testResult.errorCode)
        assertEquals("$origin/mock/stalker_portal/server/load.php", testResult.endpoint)

        val genres = client.getItvGenres()
        assertEquals(2, genres.size)
        assertEquals("News", genres[0].title)
        assertEquals("Sports", genres[1].title)

        val channels = client.getAllChannels()
        assertEquals(2, channels.size)
        assertEquals("$origin/mock/artwork/channel/ch_101.svg", channels[0].logo)
        assertEquals("https://cdn.portal.example/logos/ch_102.png", channels[1].logo)
        assertEquals("Global News HD", channels[0].name)
        assertTrue(channels[0].hd)

        val movies = client.getVodItems()
        assertEquals(3, movies.size)
        assertEquals("Inception", movies[0].cleanTitle)
        assertEquals(2010, movies[0].year)
        assertEquals("$origin/mock/artwork/poster/mov_1.svg", movies[0].poster)
        assertEquals("Blade Runner 2049", movies[1].cleanTitle)
        assertEquals(2017, movies[1].year)
        assertEquals("2001: A Space Odyssey", movies[2].cleanTitle)
        assertEquals(1968, movies[2].year)

        val liveStream = client.createLink("live", channels[0].cmd)
        assertEquals("http://stream.portal.example/live/101.m3u8", liveStream)

        val vodStream = client.createLink("movie", movies[0].cmd)
        assertEquals("http://stream.portal.example/vod/mov_1.mp4", vodStream)

        val headers = client.playbackHeaders()
        assertEquals("$origin/mock/stalker_portal/c/", headers["Referer"])
        assertTrue(headers["Cookie"].orEmpty().contains("00%3A1A%3A79%3A00%3A00%3A01"))
        assertTrue(headers["User-Agent"].orEmpty().contains("MAG200"))
        assertTrue(seenRequests.size >= 7)
    }

    @Test
    fun sn1001BlockDetection_surfacesErrorCodeInTestConnectionAndAuthenticate() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_blocked","random":"rnd_1"}}""")
                    "stb:get_profile" -> jsonResponse(
                        """
                        {"js":{
                          "status":1,
                          "msg":"Device blocked",
                          "block_msg":"<b>Serial number mismatch</b><br/>Contact provider (SN1001)"
                        }}
                        """.trimIndent()
                    )

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)

        val result = client.testConnection()
        assertFalse(result.ok)
        assertTrue(result.handshakeOk)
        assertFalse(result.profileOk)
        assertEquals("SN1001", result.errorCode)
        assertNotNull(result.errorMsg)
        assertTrue(result.errorMsg!!.contains("Serial number mismatch"))
        assertFalse(result.errorMsg!!.contains("<b>"))

        try {
            client.authenticate()
            fail("Expected StalkerException with SN1001")
        } catch (e: StalkerException) {
            assertEquals("SN1001", e.code)
            assertTrue(e.message.orEmpty().contains("Serial number mismatch"))
            assertTrue(e.blockMsg.orEmpty().contains("SN1001"))
        }
    }

    @Test
    fun automaticReauthentication_recoversWhenPortalReturnsAuthorizationFailed() = runTest {
        val handshakeCalls = AtomicInteger(0)
        val genreAuthHeaders = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> {
                        val n = handshakeCalls.incrementAndGet()
                        val token = if (n == 1) "expired_tok_1" else "fresh_tok_2"
                        jsonResponse("""{"js":{"token":"$token","random":"rnd_$n"}}""")
                    }

                    "stb:get_profile" -> jsonResponse(
                        """{"js":{"id":"1","status":0,"mac":"$TEST_MAC","block_msg":""}}"""
                    )

                    "itv:get_genres" -> {
                        val auth = request.getHeader("Authorization").orEmpty()
                        genreAuthHeaders.add(auth)
                        if (auth == "Bearer expired_tok_1") {
                            MockResponse()
                                .setResponseCode(200)
                                .setHeader("Content-Type", "text/plain")
                                .setBody("Authorization failed.")
                        } else {
                            jsonResponse("""{"js":[{"id":"1","title":"Movies","alias":"movies"}]}""")
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)
        client.authenticate()

        val genres = client.getItvGenres()
        assertEquals(1, genres.size)
        assertEquals("Movies", genres[0].title)
        assertEquals(2, handshakeCalls.get())
        assertEquals(
            listOf("Bearer expired_tok_1", "Bearer fresh_tok_2"),
            genreAuthHeaders
        )
    }

    @Test
    fun endpointAutoDiscovery_fallsBackToPortalPhpWhenLoadPhpReturns404() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                if (url.encodedPath != "/portal.php") {
                    return MockResponse().setResponseCode(404)
                }
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_fallback","random":"rnd_fb"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val origin = server.url("/").toString().trimEnd('/')
        val client = StalkerClient(testConfig(portalPath = "/"), testHttpClient)
        val result = client.testConnection()

        assertTrue(result.ok)
        assertEquals("$origin/portal.php", result.endpoint)
    }

    @Test
    fun vodPageChunk_multiPageChunkingAndHasMoreCalculation() = runTest {
        val requestedPages = CopyOnWriteArrayList<String>()
        val requestedCategories = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_chunk","random":"rnd_c"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "vod:get_ordered_list" -> {
                        val page = url.queryParameter("p")?.toIntOrNull() ?: 1
                        requestedPages.add(page.toString())
                        requestedCategories.add(url.queryParameter("category").orEmpty())
                        val totalItems = 50
                        val pageSize = 14
                        val startIdx = (page - 1) * pageSize
                        val endIdx = minOf(startIdx + pageSize, totalItems)
                        val rows = (startIdx until endIdx).joinToString(",") { idx ->
                            val id = idx + 1
                            """{"id":"mov_$id","name":"Action Film #$id (2024)","category_id":"10","cmd":"/media/$id.mpg"}"""
                        }
                        jsonResponse(
                            """{"js":{"total_items":$totalItems,"max_page_items":$pageSize,"data":[$rows]}}"""
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)

        val firstChunk = client.getVodPageChunk(
            kind = "movie",
            categoryId = "10",
            startPage = 1,
            pagesToFetch = 3
        )
        assertEquals(42, firstChunk.items.size)
        assertEquals(4, firstChunk.nextPage)
        assertEquals(50, firstChunk.totalItems)
        assertTrue(firstChunk.hasMore)
        assertEquals("mov_1", firstChunk.items.first().externalId)
        assertEquals("mov_42", firstChunk.items.last().externalId)

        val finalChunk = client.getVodPageChunk(
            kind = "movie",
            categoryId = "10",
            startPage = firstChunk.nextPage,
            pagesToFetch = 3
        )
        assertEquals(8, finalChunk.items.size)
        assertEquals(5, finalChunk.nextPage)
        assertEquals(50, finalChunk.totalItems)
        assertFalse(finalChunk.hasMore)
        assertEquals("mov_43", finalChunk.items.first().externalId)
        assertEquals("mov_50", finalChunk.items.last().externalId)

        assertEquals(listOf("1", "2", "3", "4"), requestedPages)
        assertTrue(requestedCategories.all { it == "10" })
    }

    @Test
    fun channelsStreamed_deliversExactChunksWithoutDroppingItems() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_stream","random":"rnd_s"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "itv:get_all_channels" -> {
                        val rows = (1..53).joinToString(",") { i ->
                            // Include escaped quotes and braces inside string values to test streaming scanner
                            val label = if (i == 7) """News {HD} \"Live\" #$i""" else "Channel #$i"
                            """{"id":"ch_$i","number":"$i","name":"$label","tv_genre_id":"1","cmd":"ffrt http://stream.example/$i","logo":"","hd":1}"""
                        }
                        jsonResponse("""{"js":{"total_items":53,"data":[$rows]}}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)
        val chunkSizes = ArrayList<Int>()
        val collectedIds = ArrayList<String>()
        var ch7Name = ""

        val streamResult = client.getChannelsStreamed(chunkSize = 20) { chunk ->
            chunkSizes.add(chunk.size)
            chunk.forEach { ch ->
                collectedIds.add(ch.externalId)
                if (ch.externalId == "ch_7") ch7Name = ch.name
            }
        }

        assertTrue(streamResult.completed)
        assertEquals(53, streamResult.emitted)
        assertEquals(0, streamResult.skipped)
        assertEquals(listOf(20, 20, 13), chunkSizes)
        assertEquals(53, collectedIds.size)
        assertEquals("ch_1", collectedIds.first())
        assertEquals("ch_53", collectedIds.last())
        assertEquals("""News {HD} "Live" #7""", ch7Name)
    }

    @Test
    fun channelsStreamed_recoversAfterAuthorizationFailedResponse() = runTest {
        val handshakeCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> {
                        val n = handshakeCalls.incrementAndGet()
                        val tok = if (n == 1) "stale_tok" else "fresh_tok"
                        jsonResponse("""{"js":{"token":"$tok","random":"rnd_$n"}}""")
                    }
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "itv:get_all_channels" -> {
                        if (request.getHeader("Authorization") == "Bearer stale_tok") {
                            MockResponse()
                                .setResponseCode(200)
                                .setHeader("Content-Type", "text/plain")
                                .setBody("Authorization failed.")
                        } else {
                            jsonResponse(
                                """{"js":{"data":[{"id":"ch_1","number":"1","name":"Recovered TV","tv_genre_id":"1","cmd":"ffrt http://stream.example/1","hd":1}]}}"""
                            )
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)
        client.authenticate()

        val received = ArrayList<String>()
        val result = client.getChannelsStreamed(chunkSize = 10) { chunk ->
            received.addAll(chunk.map { it.name })
        }

        assertTrue(result.completed)
        assertEquals(1, result.emitted)
        assertEquals(listOf("Recovered TV"), received)
        assertEquals(2, handshakeCalls.get())
    }

    @Test
    fun rawRequest_rejectsResponsesOver4MbWithPayloadTooLarge() = runTest {
        val oversizedPayloadBytes = StalkerClient.MAX_DOM_BYTES + 1024
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_4mb","random":"rnd_1"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "itv:get_genres" -> {
                        // Case 1: Declared Content-Length > 4 MB (setBody before setHeader or send full fixed-length buffer)
                        val fixedBuf = Buffer()
                        fixedBuf.writeUtf8("""{"js":[""")
                        val pad = ByteArray(64 * 1024) { ' '.code.toByte() }
                        while (fixedBuf.size < oversizedPayloadBytes.toLong()) {
                            fixedBuf.write(pad)
                        }
                        fixedBuf.writeUtf8("]}")
                        MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody(fixedBuf)
                    }
                    "vod:get_categories" -> {
                        // Case 2: Chunked streaming body > 4 MB without Content-Length
                        val buf = Buffer()
                        buf.writeUtf8("""{"js":[""")
                        val chunk = ByteArray(64 * 1024) { ' '.code.toByte() }
                        var written = 0
                        while (written <= oversizedPayloadBytes) {
                            buf.write(chunk)
                            written += chunk.size
                        }
                        buf.writeUtf8("]}")
                        MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setChunkedBody(buf, 32 * 1024)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)
        client.authenticate()

        try {
            client.getItvGenres()
            fail("Expected PAYLOAD_TOO_LARGE for oversized Content-Length")
        } catch (e: StalkerException) {
            assertEquals("PAYLOAD_TOO_LARGE", e.code)
        }

        try {
            client.getVodCategories()
            fail("Expected PAYLOAD_TOO_LARGE for oversized chunked body")
        } catch (e: StalkerException) {
            assertEquals("PAYLOAD_TOO_LARGE", e.code)
        }
    }

    @Test
    fun http302Redirect_pinsResolvedEndpointAndPreservesAuthorizationHeader() = runTest {
        val targetServer = MockWebServer()
        targetServer.start()
        try {
            val serverAHits = AtomicInteger(0)
            val targetAuthHeaders = CopyOnWriteArrayList<String>()

            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    serverAHits.incrementAndGet()
                    val reqUrl = request.requestUrl ?: return MockResponse().setResponseCode(400)
                    val redirected = targetServer.url("/stalker_portal/server/load.php")
                        .newBuilder()
                        .encodedQuery(reqUrl.encodedQuery)
                        .build()
                    return MockResponse()
                        .setResponseCode(302)
                        .setHeader("Location", redirected.toString())
                }
            }

            targetServer.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                    return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                        "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_redirected","random":"rnd_r"}}""")
                        "stb:get_profile" -> {
                            targetAuthHeaders.add(request.getHeader("Authorization").orEmpty())
                            jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                        }
                        "itv:get_genres" -> {
                            targetAuthHeaders.add(request.getHeader("Authorization").orEmpty())
                            jsonResponse("""{"js":[{"id":"1","title":"Redirected News"}]}""")
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }

            val client = StalkerClient(testConfig(), testHttpClient)
            client.authenticate()
            val genres = client.getItvGenres()

            val expectedPinned = targetServer.url("/stalker_portal/server/load.php").toString()
            assertEquals(expectedPinned, client.resolvedEndpoint)
            assertEquals(1, serverAHits.get())
            assertEquals(listOf("Bearer tok_redirected", "Bearer tok_redirected"), targetAuthHeaders)
            assertEquals(1, genres.size)
            assertEquals("Redirected News", genres[0].title)
        } finally {
            targetServer.shutdown()
        }
    }

    @Test
    fun createLink_handlesLimitErrorLocalhostRejectionAndSeriesToVodFallback() = runTest {
        val createLinkCalls = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_cl","random":"rnd_1"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "itv:create_link" -> {
                        when (url.queryParameter("cmd")) {
                            "cmd_limit" -> jsonResponse("""{"js":{"error":"limit","cmd":""}}""")
                            "cmd_nothing" -> jsonResponse("""{"js":{"error":"nothing_to_play","cmd":""}}""")
                            "cmd_localhost" -> jsonResponse("""{"js":{"cmd":"ffmpeg http://localhost/ch/101"}}""")
                            "cmd_loopback" -> jsonResponse("""{"js":{"cmd":"http://127.0.0.1:8080/ch/102"}}""")
                            else -> jsonResponse("""{"js":{"cmd":"http://cdn.portal.example/live/ok.m3u8"}}""")
                        }
                    }
                    "series:create_link" -> {
                        createLinkCalls.add("series:${url.queryParameter("cmd")}:${url.queryParameter("series")}")
                        jsonResponse("""{"js":{"cmd":""}}""")
                    }
                    "vod:create_link" -> {
                        val cmd = url.queryParameter("cmd").orEmpty()
                        val ep = url.queryParameter("series").orEmpty()
                        createLinkCalls.add("vod:$cmd:$ep")
                        if (cmd == "/media/file_99.mpg" && ep == "3") {
                            jsonResponse("""{"js":{"cmd":"ffmpeg http://cdn.portal.example/vod/ep3.mp4"}}""")
                        } else {
                            jsonResponse("""{"js":{"cmd":""}}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)

        try {
            client.createLink("live", "cmd_limit")
            fail("Expected STREAM_LIMIT")
        } catch (e: StalkerException) {
            assertEquals("STREAM_LIMIT", e.code)
            assertTrue(e.message.orEmpty().contains("Concurrent stream limit", ignoreCase = true))
        }

        try {
            client.createLink("live", "cmd_nothing")
            fail("Expected NOTHING_TO_PLAY")
        } catch (e: StalkerException) {
            assertEquals("NOTHING_TO_PLAY", e.code)
        }

        try {
            client.createLink("live", "cmd_localhost")
            fail("Expected INVALID_STREAM_URL for localhost")
        } catch (e: StalkerException) {
            assertEquals("INVALID_STREAM_URL", e.code)
        }

        try {
            client.createLink("live", "cmd_loopback")
            fail("Expected INVALID_STREAM_URL for 127.0.0.1")
        } catch (e: StalkerException) {
            assertEquals("INVALID_STREAM_URL", e.code)
        }

        // Episode fallback: series fails -> falls back to vod + /media/file_<id>.mpg with series=3
        val resolvedEpUrl = client.createLink(
            stalkerType = "episode",
            cmd = "/series/raw_cmd.mpg",
            episodeNum = 3,
            externalId = "99"
        )
        assertEquals("http://cdn.portal.example/vod/ep3.mp4", resolvedEpUrl)
        assertTrue(createLinkCalls.any { it.startsWith("series:") })
        assertTrue(createLinkCalls.contains("vod:/media/file_99.mpg:3"))
    }

    @Test
    fun vodEmbeddedSeries_parsesIsSeriesArraySynthesizesEpisodesAndPlaysViaVodType() = runTest {
        val vodCreateLinkRequests = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_vod_ser","random":"rnd_1"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "vod:get_ordered_list" -> jsonResponse(
                        """
                        {"js":{
                          "total_items":2,
                          "max_page_items":14,
                          "data":[
                            {
                              "id":"vod_ser_55",
                              "name":"EN | Chernobyl (2019)",
                              "category_id":"12",
                              "cmd":"/media/file_55.mpg",
                              "is_series":1,
                              "series":[1,2,3],
                              "description":"Miniseries inside VOD"
                            },
                            {
                              "id":"vod_mov_77",
                              "name":"Normal Movie (2022)",
                              "category_id":"12",
                              "cmd":"/media/file_77.mpg",
                              "is_series":0
                            }
                          ]
                        }}
                        """.trimIndent()
                    )
                    "vod:create_link" -> {
                        vodCreateLinkRequests.add("${url.queryParameter("cmd")}|series=${url.queryParameter("series")}")
                        jsonResponse("""{"js":{"cmd":"ffmpeg http://cdn.portal.example/vod/chernobyl_ep2.mp4"}}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)
        val chunk = client.getVodPageChunk(kind = "movie", categoryId = "12", startPage = 1, pagesToFetch = 1)
        assertEquals(2, chunk.items.size)

        val embeddedSeries = chunk.items.first { it.externalId == "vod_ser_55" }
        assertEquals("series", embeddedSeries.kind)
        assertEquals("vod", embeddedSeries.sourceType)
        assertEquals(listOf(1, 2, 3), embeddedSeries.embeddedEpisodes)

        val normalMovie = chunk.items.first { it.externalId == "vod_mov_77" }
        assertEquals("movie", normalMovie.kind)
        assertEquals("vod", normalMovie.sourceType)
        assertTrue(normalMovie.embeddedEpisodes.isEmpty())

        val episodes = client.fetchSeriesEpisodes(
            seriesId = embeddedSeries.externalId,
            fallbackCmd = embeddedSeries.cmd,
            sourceType = embeddedSeries.sourceType,
            embeddedEpisodes = embeddedSeries.embeddedEpisodes
        )
        assertEquals(3, episodes.size)
        assertEquals(listOf(1, 2, 3), episodes.map { it.episodeNum })
        assertTrue(episodes.all { it.seasonNum == 1 && it.sourceType == "vod" })

        val streamUrl = client.createLink(
            stalkerType = "episode",
            cmd = episodes[1].cmd,
            episodeNum = episodes[1].episodeNum,
            externalId = episodes[1].externalId,
            sourceType = episodes[1].sourceType
        )
        assertEquals("http://cdn.portal.example/vod/chernobyl_ep2.mp4", streamUrl)
        assertEquals(listOf("/media/file_55.mpg|series=2"), vodCreateLinkRequests)
    }

    @Test
    fun channelsStreamed_skipsMalformedObjectsAndFlagsTruncatedStreams() = runTest {
        val streamMode = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_res","random":"rnd_1"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "itv:get_all_channels" -> when (streamMode.get()) {
                        0 -> jsonResponse(
                            """{"js":{"data":[""" +
                                """{"id":"ch_1","number":"1","name":"Valid One","tv_genre_id":"1","cmd":"http://cdn.example/1"},""" +
                                """{"id":"bad_2" BROKEN_SYNTAX},""" +
                                """{"id":"ch_3","number":"3","name":"Valid Three","tv_genre_id":"1","cmd":"http://cdn.example/3"}""" +
                                """]}}"""
                        )
                        1 -> MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody(
                                """{"js":{"data":[{"id":"ch_1","number":"1","name":"First OK","tv_genre_id":"1","cmd":"http://cdn.example/1"},{"id":"ch_2","name":"Cut Off Mid"""
                            )
                        else -> jsonResponse("""{"js":false}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)

        // Mode 0: Malformed row skipped, valid neighbors emitted, stream completed
        val received0 = ArrayList<String>()
        val res0 = client.getChannelsStreamed(chunkSize = 10) { chunk ->
            received0.addAll(chunk.map { it.externalId })
        }
        assertTrue(res0.completed)
        assertEquals(2, res0.emitted)
        assertEquals(1, res0.skipped)
        assertEquals(listOf("ch_1", "ch_3"), received0)

        // Mode 1: Truncated stream -> completed=false so stale rows are NEVER pruned
        streamMode.set(1)
        val received1 = ArrayList<String>()
        val res1 = client.getChannelsStreamed(chunkSize = 10) { chunk ->
            received1.addAll(chunk.map { it.externalId })
        }
        assertFalse(res1.completed)
        assertEquals(1, res1.emitted)
        assertEquals("TRUNCATED_STREAM", res1.errorCode)
        assertEquals(listOf("ch_1"), received1)

        // Mode 2: js:false -> ALL_CHANNELS_UNSUPPORTED
        streamMode.set(2)
        val res2 = client.getChannelsStreamed(chunkSize = 10) { }
        assertFalse(res2.completed)
        assertEquals(0, res2.emitted)
        assertEquals("ALL_CHANNELS_UNSUPPORTED", res2.errorCode)
    }

    @Test
    fun cloudflare403_episodeSxxExx_singleFlightAuth_watchdog_andOriginScopedHeaders() = runTest {
        val handshakeCalls = AtomicInteger(0)
        val watchdogCalled = AtomicInteger(0)
        val seenTimezoneCookie = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                request.getHeader("Cookie")?.let { seenTimezoneCookie.add(it) }
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> {
                        val n = handshakeCalls.incrementAndGet()
                        val tok = if (n == 1) "tok_expired" else "tok_fresh"
                        jsonResponse("""{"js":{"token":"$tok","random":"rnd_$n"}}""")
                    }
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "itv:get_genres" -> {
                        if (request.getHeader("Authorization") == "Bearer tok_expired") {
                            MockResponse().setResponseCode(200).setBody("Authorization failed.")
                        } else {
                            jsonResponse("""{"js":[{"id":"1","title":"News"}]}""")
                        }
                    }
                    "series:get_ordered_list" -> jsonResponse(
                        """
                        {"js":{"data":[
                          {"id":"ep_a","name":"Drama S02E07 - Turning Point","cmd":"/series/a.mpg"},
                          {"id":"ep_b","name":"Drama S02E08 - Finale","cmd":"/series/b.mpg"}
                        ]}}
                        """.trimIndent()
                    )
                    "watchdog:get_events" -> {
                        assertEquals("1", url.queryParameter("cur_play_type"))
                        assertEquals("0", url.queryParameter("event_active_id"))
                        assertEquals("0", url.queryParameter("init"))
                        watchdogCalled.incrementAndGet()
                        jsonResponse("""{"js":{"data":[]}}""")
                    }
                    "vod:get_categories" -> MockResponse()
                        .setResponseCode(403)
                        .setHeader("Content-Type", "text/html; charset=UTF-8")
                        .setBody("<!DOCTYPE html><html><title>Just a moment...</title><body>Cloudflare</body></html>")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient, timezoneId = "America/New_York")
        client.authenticate()

        // Verify real timezone cookie (not hardcoded GMT)
        assertTrue(seenTimezoneCookie.any { it.contains("America%2FNew_York") })

        // Single-flight token refresh under concurrent auth failure
        val results = (1..4).map { async { client.getItvGenres() } }.awaitAll()
        assertTrue(results.all { it.size == 1 })
        assertEquals(2, handshakeCalls.get())

        // Episode S02E07 parser fix
        val episodes = client.getSeasonEpisodes(
            seriesId = "ser_1",
            seasonId = "s2",
            seasonNum = 2,
            fallbackCmd = "/series/default.mpg"
        )
        assertEquals(listOf(7, 8), episodes.map { it.episodeNum })
        assertEquals(listOf("ep_a", "ep_b"), episodes.map { it.externalId })

        // Watchdog heartbeat
        assertTrue(client.sendWatchdogHeartbeat())
        assertEquals(1, watchdogCalled.get())

        // Origin-scoped playback headers (scheme + host + port must all match)
        val sameOriginUrl = server.url("/live/stream.m3u8").toString()
        val sameOriginHeaders = client.playbackHeadersForUrl(sameOriginUrl)
        assertTrue(sameOriginHeaders.containsKey("Cookie"))
        assertEquals("Bearer tok_fresh", sameOriginHeaders["Authorization"])
        assertTrue(sameOriginHeaders["User-Agent"].orEmpty().contains("MAG200"))

        val diffPortUrl = "http://${server.hostName}:${server.port + 1}/live/stream.m3u8"
        val diffPortHeaders = client.playbackHeadersForUrl(diffPortUrl)
        assertFalse(diffPortHeaders.containsKey("Cookie"))
        assertFalse(diffPortHeaders.containsKey("Authorization"))

        val diffSchemeUrl = "https://${server.hostName}:${server.port}/live/stream.m3u8"
        val diffSchemeHeaders = client.playbackHeadersForUrl(diffSchemeUrl)
        assertFalse(diffSchemeHeaders.containsKey("Cookie"))
        assertFalse(diffSchemeHeaders.containsKey("Authorization"))

        val thirdPartyHeaders = client.playbackHeadersForUrl("https://cdn.other-domain.net/hls/stream.m3u8")
        assertFalse(thirdPartyHeaders.containsKey("Cookie"))
        assertFalse(thirdPartyHeaders.containsKey("Authorization"))
        assertTrue(thirdPartyHeaders["User-Agent"].orEmpty().contains("MAG200"))
        assertTrue(thirdPartyHeaders.containsKey("X-User-Agent"))

        // Strict RFC 6454 origin checks prevent HTTPS -> HTTP credential downgrades
        assertTrue(StalkerParsers.isSameOrigin("https://portal.example.com:443/c/", "https://portal.example.com/live/1.m3u8"))
        assertFalse(StalkerParsers.isSameOrigin("https://portal.example.com/c/", "http://portal.example.com/live/1.m3u8"))
        assertFalse(StalkerParsers.isSameOrigin("http://portal.example.com:8080/c/", "http://portal.example.com:9090/live/1.m3u8"))

        // Cloudflare HTML 403 -> CLOUDFLARE_BLOCKED (not AUTH_FAILED), no HTML leak
        try {
            client.getVodCategories()
            fail("Expected CLOUDFLARE_BLOCKED")
        } catch (e: StalkerException) {
            assertEquals("CLOUDFLARE_BLOCKED", e.code)
            assertFalse(e.message.orEmpty().contains("<html"))
            assertFalse(e.message.orEmpty().contains("127.0.0.1"))
        }
    }

    @Test
    fun searchRemoteCatalog_encodesSearchQueryAndCapsAtMaxPages() = runTest {
        val seenQueries = CopyOnWriteArrayList<String>()
        val seenPages = CopyOnWriteArrayList<String>()
        val seenTypes = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_search","random":"rnd_q"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "series:get_ordered_list" -> {
                        seenTypes.add(url.queryParameter("type").orEmpty())
                        seenQueries.add(url.queryParameter("search").orEmpty())
                        val page = url.queryParameter("p")?.toIntOrNull() ?: 1
                        seenPages.add(page.toString())
                        val startIdx = (page - 1) * 14
                        val rows = (startIdx until startIdx + 14).joinToString(",") { idx ->
                            val id = idx + 1
                            """{"id":"ser_$id","name":"Sci-Fi & Action Show #$id (2023)","category_id":"20","cmd":"/series/$id"}"""
                        }
                        // Portal reports 1,000 total matches; client must strictly cap at maxPages = 2
                        jsonResponse(
                            """{"js":{"total_items":1000,"max_page_items":14,"data":[$rows]}}"""
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)
        val matches = client.searchRemoteCatalog(
            kind = "series",
            query = "Sci-Fi & Action",
            maxPages = 2
        )

        assertEquals(28, matches.size)
        assertEquals(listOf("1", "2"), seenPages)
        assertEquals(listOf("series", "series"), seenTypes)
        assertEquals(listOf("Sci-Fi & Action", "Sci-Fi & Action"), seenQueries)
        assertTrue(matches.all { it.kind == "series" })
    }

    @Test
    fun ministraV5VodFileResolution_resolvesMovieAndEpisodeFilesAndChannelLogos() = runTest {
        val seenCreateLinkCmds = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_m5","random":"rnd_m5"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "itv:get_all_channels" -> jsonResponse(
                        """{"js":{"data":[{"id":"29277","number":"1","name":"Gemini HD","tv_genre_id":"26","cmd":"ffrt http://localhost/ch/29277","logo":"29277.jpeg"}]}}"""
                    )
                    "vod:get_ordered_list" -> {
                        val movieId = url.queryParameter("movie_id").orEmpty()
                        val seasonId = url.queryParameter("season_id").orEmpty()
                        val episodeId = url.queryParameter("episode_id").orEmpty()
                        when {
                            movieId == "347122" -> jsonResponse(
                                """{"js":{"data":[{"id":"2941016","video_id":"347122","file_type":"video","protocol":"custom"}]}}"""
                            )
                            movieId == "347123" -> jsonResponse(
                                """{"js":{"data":[{"id":"2941017","video_id":"347123","file_type":"video","protocol":"custom"}]}}"""
                            )
                            movieId == "345525" && episodeId == "2679608" && seasonId == "134853" -> jsonResponse(
                                """{"js":{"data":[{"id":"2919717","video_id":"345525","series_id":"2679608","file_type":"video","protocol":"custom"}]}}"""
                            )
                            movieId == "345525" && seasonId == "134853" -> jsonResponse(
                                """{"js":{"total_items":1,"max_page_items":14,"data":[{"id":"2679608","name":"Episode 16","series_number":"16","is_episode":true}]}}"""
                            )
                            movieId == "345525" -> jsonResponse(
                                """{"js":{"total_items":1,"max_page_items":14,"data":[{"id":"134853","name":"Season 1","season_number":"1","is_season":true}]}}"""
                            )
                            else -> jsonResponse(
                                """{"js":{"total_items":1,"max_page_items":14,"data":[{"id":"345525","name":"Signal","category_id":"44","cmd":"/media/345525.mpg","is_series":"1","series":[]}]}}"""
                            )
                        }
                    }
                    "vod:create_link" -> {
                        val cmd = url.queryParameter("cmd").orEmpty()
                        seenCreateLinkCmds.add(cmd)
                        when (cmd) {
                            "/media/file_2941016.mpg" -> jsonResponse("""{"js":{"cmd":"http://cdn.portal.example/vod/movie_ok.mp4"}}""")
                            "/media/file_2941017.mpg" -> jsonResponse("""{"js":{"cmd":"http://cdn.portal.example/vod/movie2_ok.mp4"}}""")
                            "/media/file_2919717.mpg" -> jsonResponse("""{"js":{"cmd":"http://cdn.portal.example/vod/signal_ep16.mp4"}}""")
                            else -> jsonResponse("""{"js":{"cmd":""}}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)

        // 1. Bare channel logo filename resolves to <portalBase>/misc/logos/320/<filename>
        val channels = ArrayList<com.stalkerott.firetv.model.ChannelItem>()
        client.getChannelsStreamed(chunkSize = 10) { channels.addAll(it) }
        assertEquals(1, channels.size)
        assertTrue(channels[0].logo.endsWith("/stalker_portal/misc/logos/320/29277.jpeg"))

        // 2. Ministra v5 Movie playback: raw /media/347122.mpg empty -> resolves movie_id -> /media/file_2941016.mpg
        val movieUrl = client.createLink(
            stalkerType = "movie",
            cmd = "/media/347122.mpg",
            externalId = "347122",
            sourceType = "vod"
        )
        assertEquals("http://cdn.portal.example/vod/movie_ok.mp4", movieUrl)

        // 2b. Second movie on same portal skips raw /media/347123.mpg round-trip and resolves Ministra file directly
        val movie2Url = client.createLink(
            stalkerType = "movie",
            cmd = "/media/347123.mpg",
            externalId = "347123",
            sourceType = "vod"
        )
        assertEquals("http://cdn.portal.example/vod/movie2_ok.mp4", movie2Url)
        assertFalse(seenCreateLinkCmds.contains("/media/347123.mpg"))
        assertTrue(seenCreateLinkCmds.contains("/media/file_2941017.mpg"))

        // 3. VOD-hosted Series via stalkerTypeOverride="vod": fetches seasons + episodes retaining seasonId
        val seriesChunk = client.getVodPageChunk(
            kind = "series",
            categoryId = "44",
            startPage = 1,
            pagesToFetch = 1,
            stalkerTypeOverride = "vod"
        )
        assertEquals(1, seriesChunk.items.size)
        assertEquals("series", seriesChunk.items[0].kind)
        assertEquals("vod", seriesChunk.items[0].sourceType)

        val episodes = client.fetchSeriesEpisodes(
            seriesId = "345525",
            fallbackCmd = "/media/345525.mpg",
            sourceType = "vod"
        )
        assertEquals(1, episodes.size)
        assertEquals("134853", episodes[0].seasonId)
        assertEquals("2679608", episodes[0].externalId)

        // 4. Episode playback resolves movie_id + season_id + episode_id -> true file_id 2919717 (never guesses 2679608)
        val epUrl = client.createLink(
            stalkerType = "episode",
            cmd = episodes[0].cmd,
            episodeNum = episodes[0].episodeNum,
            externalId = episodes[0].externalId,
            sourceType = episodes[0].sourceType,
            seriesExternalId = episodes[0].seriesExternalId,
            seasonId = episodes[0].seasonId
        )
        assertEquals("http://cdn.portal.example/vod/signal_ep16.mp4", epUrl)
        assertFalse(seenCreateLinkCmds.contains("/media/file_2679608.mpg"))
        assertTrue(seenCreateLinkCmds.contains("/media/file_2919717.mpg"))
    }

    @Test
    fun vodRatingParsing_skipsZeroAndExtractsPositiveFallbackRatings() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl ?: return MockResponse().setResponseCode(400)
                return when ("${url.queryParameter("type")}:${url.queryParameter("action")}") {
                    "stb:handshake" -> jsonResponse("""{"js":{"token":"tok_rate","random":"rnd_r"}}""")
                    "stb:get_profile" -> jsonResponse("""{"js":{"id":"1","status":0,"mac":"$TEST_MAC"}}""")
                    "vod:get_ordered_list" -> jsonResponse(
                        """
                        {"js":{"total_items":4,"max_page_items":14,"data":[
                          {"id":"r1","name":"Zero Imdb Fallback","category_id":"1","cmd":"/m/1","rating_imdb":"0","rating_kinopoisk":"7.6"},
                          {"id":"r2","name":"Slash Format","category_id":"1","cmd":"/m/2","rating_imdb":"8.4/10"},
                          {"id":"r3","name":"Comma Format","category_id":"1","cmd":"/m/3","rating_imdb":"","rating":"6,9"},
                          {"id":"r4","name":"No Rating","category_id":"1","cmd":"/m/4","rating_imdb":"0","rating_kinopoisk":"0.0","rating":""}
                        ]}}
                        """.trimIndent()
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = StalkerClient(testConfig(), testHttpClient)
        val chunk = client.getVodPageChunk(kind = "movie", categoryId = "1", startPage = 1, pagesToFetch = 1)
        assertEquals(4, chunk.items.size)
        assertEquals(7.6, chunk.items[0].rating, 0.001)
        assertEquals(8.4, chunk.items[1].rating, 0.001)
        assertEquals(6.9, chunk.items[2].rating, 0.001)
        assertEquals(0.0, chunk.items[3].rating, 0.001)
    }

    companion object {
        private const val TEST_MAC = "00:1A:79:00:00:01"
        private const val TEST_SN = "TEST000000001"
    }
}

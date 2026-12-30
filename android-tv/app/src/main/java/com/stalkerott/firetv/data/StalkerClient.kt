package com.stalkerott.firetv.data

import com.stalkerott.firetv.model.Category
import com.stalkerott.firetv.model.ChannelItem
import com.stalkerott.firetv.model.ChannelsPageChunkResult
import com.stalkerott.firetv.model.ConnectionTestResult
import com.stalkerott.firetv.model.EpgProgram
import com.stalkerott.firetv.model.EpisodeItem
import com.stalkerott.firetv.model.PortalConfig
import com.stalkerott.firetv.model.StreamedChannelsResult
import com.stalkerott.firetv.model.VodItem
import com.stalkerott.firetv.model.VodPageChunkResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.Reader
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class StalkerException(
    message: String,
    val code: String? = null,
    val blockMsg: String? = null,
    cause: Throwable? = null
) : Exception(message, cause)

data class StalkerSeason(
    val id: String,
    val seasonNum: Int,
    val name: String,
    val cmd: String = "",
    val overview: String = "",
    val inlineEpisodeNums: List<Int> = emptyList()
)

class StalkerClient(
    val config: PortalConfig,
    httpClient: OkHttpClient = defaultHttpClient(),
    initialResolvedEndpoint: String = "",
    timezoneId: String = TimeZone.getDefault().id
) {
    private val authMutex = Mutex()
    private val cookieJar = InMemoryCookieJar(
        normalizedMac = config.normalizedMac,
        timezoneId = timezoneId,
        isAllowedOrigin = { url -> isCookieAllowedForUrl(url) }
    )
    private val httpClient: OkHttpClient = httpClient.newBuilder()
        .cookieJar(cookieJar)
        .build()
    private val discoveryClient: OkHttpClient = this.httpClient.newBuilder()
        .connectTimeout(DISCOVERY_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(DISCOVERY_TIMEOUT_SEC, TimeUnit.SECONDS)
        .writeTimeout(DISCOVERY_TIMEOUT_SEC, TimeUnit.SECONDS)
        .build()

    @Volatile
    var resolvedEndpoint: String = initialResolvedEndpoint.trim()
        private set

    @Volatile
    private var token: String = ""

    // Learned per-portal hint: skip the failing raw /media/<movie_id>.mpg create_link round-trip on Ministra v5
    @Volatile
    private var preferMinistraVodFileLookup: Boolean = false

    @Volatile
    private var random: String = ""

    private val tokenGeneration = AtomicLong(0L)

    private data class RawJsonResult(
        val json: JSONObject,
        val finalUrl: HttpUrl
    )

    private data class StreamScanSummary(
        val skipped: Int
    )

    suspend fun testConnection(): ConnectionTestResult = withContext(Dispatchers.IO) {
        try {
            handshake()
        } catch (e: CancellationException) {
            throw e
        } catch (e: StalkerException) {
            return@withContext ConnectionTestResult(
                ok = false,
                portalUrl = config.portalUrl,
                endpoint = resolvedEndpoint,
                handshakeOk = false,
                profileOk = false,
                errorCode = e.code ?: "HANDSHAKE_FAILED",
                errorMsg = e.message ?: "Handshake failed"
            )
        } catch (e: Exception) {
            return@withContext ConnectionTestResult(
                ok = false,
                portalUrl = config.portalUrl,
                endpoint = resolvedEndpoint,
                handshakeOk = false,
                profileOk = false,
                errorCode = "HANDSHAKE_FAILED",
                errorMsg = e.message ?: e.javaClass.simpleName
            )
        }

        try {
            getProfile()
            ConnectionTestResult(
                ok = true,
                portalUrl = config.portalUrl,
                endpoint = resolvedEndpoint,
                handshakeOk = true,
                profileOk = true
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: StalkerException) {
            ConnectionTestResult(
                ok = false,
                portalUrl = config.portalUrl,
                endpoint = resolvedEndpoint,
                handshakeOk = true,
                profileOk = false,
                errorCode = e.code ?: "PROFILE_FAILED",
                errorMsg = e.message ?: "Profile validation failed"
            )
        } catch (e: Exception) {
            ConnectionTestResult(
                ok = false,
                portalUrl = config.portalUrl,
                endpoint = resolvedEndpoint,
                handshakeOk = true,
                profileOk = false,
                errorCode = "PROFILE_FAILED",
                errorMsg = e.message ?: e.javaClass.simpleName
            )
        }
    }

    suspend fun authenticate(): JSONObject = withContext(Dispatchers.IO) {
        authMutex.withLock {
            handshakeLocked()
            getProfileLocked()
        }
    }

    suspend fun handshake(): String = withContext(Dispatchers.IO) {
        authMutex.withLock {
            handshakeLocked()
        }
    }

    suspend fun getProfile(): JSONObject = withContext(Dispatchers.IO) {
        authMutex.withLock {
            if (token.isBlank() || resolvedEndpoint.isBlank()) {
                handshakeLocked()
            }
            getProfileLocked()
        }
    }

    private suspend fun ensureAuthenticated(failedGeneration: Long? = null) {
        if (failedGeneration == null && token.isNotBlank() && resolvedEndpoint.isNotBlank()) {
            return
        }
        authMutex.withLock {
            if (failedGeneration != null) {
                if (tokenGeneration.get() > failedGeneration &&
                    token.isNotBlank() &&
                    resolvedEndpoint.isNotBlank()
                ) {
                    return
                }
                token = ""
            } else if (token.isNotBlank() && resolvedEndpoint.isNotBlank()) {
                return
            }
            handshakeLocked()
            getProfileLocked()
        }
    }

    private suspend fun handshakeLocked(): String {
        if (config.portalUrl.isBlank()) {
            throw StalkerException("Portal URL is empty", code = "INVALID_URL")
        }
        if (config.normalizedMac.isBlank()) {
            throw StalkerException("Portal MAC address is empty", code = "INVALID_MAC")
        }

        val rawCandidates = StalkerParsers.normalizePortalEndpoints(config.portalUrl)
        if (rawCandidates.isEmpty()) {
            throw StalkerException("Invalid portal URL", code = "INVALID_URL")
        }
        val persisted = resolvedEndpoint
        val candidates = if (persisted.isNotBlank()) {
            listOf(persisted) + rawCandidates.filter { it != persisted }
        } else {
            rawCandidates
        }

        val params = linkedMapOf(
            "type" to "stb",
            "action" to "handshake",
            "token" to "",
            "JsHttpRequest" to "1-xml"
        )

        var lastError: Throwable? = null
        var lastErrorCode: String? = null
        var lastMessage = "No candidate endpoints succeeded"

        for (endpoint in candidates) {
            try {
                val result = rawRequest(
                    endpoint = endpoint,
                    params = params,
                    includeAuth = false,
                    client = discoveryClient
                )
                val js = result.json.optJSONObject("js")
                val receivedToken = js?.optString("token", "").orEmpty().trim()
                if (receivedToken.isNotEmpty()) {
                    // Pin resolvedEndpoint to the final post-redirect URL (scheme+host+port+path)
                    // so HTTP->HTTPS or host redirects never strip Authorization on later calls.
                    resolvedEndpoint = result.finalUrl.newBuilder()
                        .query(null)
                        .fragment(null)
                        .build()
                        .toString()
                    token = receivedToken
                    random = js?.optString("random", "").orEmpty().trim()
                    tokenGeneration.incrementAndGet()
                    return receivedToken
                }
                lastMessage = "Portal handshake returned no token"
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                lastError = e
                if (e.code == "CLOUDFLARE_BLOCKED" || e.code == "PAYLOAD_TOO_LARGE") {
                    lastErrorCode = e.code
                }
                lastMessage = e.message ?: e.code ?: "Handshake failed"
            } catch (e: Exception) {
                lastError = e
                lastMessage = e.message ?: e.javaClass.simpleName
            }
        }

        throw StalkerException(
            message = "Stalker handshake failed: $lastMessage",
            code = lastErrorCode ?: "HANDSHAKE_FAILED",
            cause = lastError
        )
    }

    private suspend fun getProfileLocked(): JSONObject {
        val mac = config.normalizedMac
        val sn = config.sn.trim()
        val stbModel = config.stbModel.trim().ifBlank { "MAG250" }
        val devId = config.deviceId.trim()
        val devId2 = config.deviceId2.trim()
        val sig = config.signature.trim()
        val hwVersion2 = sha1Hex(mac)
        val timestamp = (System.currentTimeMillis() / 1000L).toString()

        val metricsJson = JSONObject().apply {
            put("mac", mac)
            put("sn", sn)
            put("model", stbModel)
            put("type", "STB")
            put("uid", "")
            put("random", random)
        }.toString()

        val hasSecondStep = sn.isNotEmpty() || devId.isNotEmpty() || sig.isNotEmpty()
        val params = linkedMapOf(
            "type" to "stb",
            "action" to "get_profile",
            "hd" to "1",
            "ver" to MAG_IMAGE_VER,
            "num_banks" to "2",
            "sn" to sn,
            "stb_type" to stbModel,
            "image_version" to "218",
            "video_out" to "hdmi",
            "device_id" to devId,
            "device_id2" to devId2,
            "signature" to sig,
            "auth_second_step" to if (hasSecondStep) "1" else "0",
            "hw_version" to "1.7-BD-00",
            "not_valid_token" to "0",
            "client_type" to "STB",
            "hw_version_2" to hwVersion2,
            "timestamp" to timestamp,
            "api_signature" to "263",
            "metrics" to metricsJson,
            "JsHttpRequest" to "1-xml"
        )

        val response = rawRequest(resolvedEndpoint, params, includeAuth = true).json
        val js = response.optJSONObject("js")
        if (js == null || js.length() == 0) {
            throw StalkerException(
                message = "Portal rejected device or returned empty profile",
                code = "PROFILE_EMPTY"
            )
        }

        val (errCode, errMsg) = StalkerParsers.parseProfileBlockError(js)
        if (errCode != null || errMsg != null) {
            val rawBlock = js.optString("block_msg", "").trim().takeIf { it.isNotEmpty() }
            throw StalkerException(
                message = errMsg ?: "Device blocked by Stalker portal",
                code = errCode ?: "PORTAL_BLOCKED",
                blockMsg = rawBlock
            )
        }

        return js
    }

    suspend fun sendWatchdogHeartbeat(): Boolean = withContext(Dispatchers.IO) {
        try {
            authenticatedRequest(
                linkedMapOf(
                    "type" to "watchdog",
                    "action" to "get_events",
                    "cur_play_type" to "1",
                    "event_active_id" to "0",
                    "init" to "0"
                )
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun getItvGenres(): List<Category> = withContext(Dispatchers.IO) {
        val resp = authenticatedRequest(
            linkedMapOf("type" to "itv", "action" to "get_genres")
        )
        parseCategories(resp.opt("js"), kind = "live")
    }

    suspend fun getAllChannels(): List<ChannelItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<ChannelItem>()
        getChannelsStreamed(chunkSize = 200) { chunk ->
            out.addAll(chunk)
        }
        out
    }

    suspend fun getChannelsStreamed(
        chunkSize: Int = 200,
        onChunk: (List<ChannelItem>) -> Unit
    ): StreamedChannelsResult = withContext(Dispatchers.IO) {
        val safeChunkSize = chunkSize.coerceAtLeast(1)
        val buffer = ArrayList<ChannelItem>(safeChunkSize)
        var totalEmitted = 0
        var totalSkipped = 0

        fun flushBuffer() {
            if (buffer.isNotEmpty()) {
                val batch = ArrayList(buffer)
                buffer.clear()
                totalEmitted += batch.size
                onChunk(batch)
            }
        }

        try {
            streamAllChannelsFromPortal(
                onSkipped = { totalSkipped++ }
            ) { ch ->
                buffer.add(ch)
                if (buffer.size >= safeChunkSize) {
                    flushBuffer()
                }
            }
            flushBuffer()
            StreamedChannelsResult(
                emitted = totalEmitted,
                skipped = totalSkipped,
                completed = true,
                error = null,
                errorCode = null
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: StalkerException) {
            flushBuffer()
            if (e.code == "AUTH_FAILED" || e.code == "CLOUDFLARE_BLOCKED") {
                throw e
            }
            StreamedChannelsResult(
                emitted = totalEmitted,
                skipped = totalSkipped,
                completed = false,
                error = e.message ?: e.code ?: "Channel stream interrupted",
                errorCode = e.code
            )
        } catch (e: Exception) {
            flushBuffer()
            StreamedChannelsResult(
                emitted = totalEmitted,
                skipped = totalSkipped,
                completed = false,
                error = e.message ?: e.javaClass.simpleName,
                errorCode = "STREAM_ERROR"
            )
        }
    }

    suspend fun getChannelsPageChunk(
        categoryId: String = "*",
        startPage: Int = 1,
        pagesToFetch: Int = 3
    ): ChannelsPageChunkResult = withContext(Dispatchers.IO) {
        val effectiveCategory = categoryId.trim().ifEmpty { "*" }
        val safeStartPage = startPage.coerceAtLeast(1)
        val safePagesToFetch = pagesToFetch.coerceAtLeast(1)

        val collected = ArrayList<ChannelItem>()
        val seenIds = HashSet<String>()
        var knownTotalItems = 0
        var lastMaxPageItems = 14
        var lastFetchedPage = safeStartPage - 1
        var reachedEnd = false

        for (offset in 0 until safePagesToFetch) {
            val page = safeStartPage + offset
            val params = linkedMapOf(
                "type" to "itv",
                "action" to "get_ordered_list",
                "genre" to effectiveCategory,
                "fav" to "0",
                "sortby" to "number",
                "p" to page.toString()
            )
            val resp = authenticatedRequest(params)
            val js = resp.opt("js")
            if (js !is JSONObject) {
                if (js is JSONArray) {
                    for (i in 0 until js.length()) {
                        val parsed = js.optJSONObject(i)?.let(::parseChannelObject) ?: continue
                        if (seenIds.add(parsed.externalId)) collected.add(parsed)
                    }
                }
                lastFetchedPage = page
                reachedEnd = true
                break
            }

            val pageArr = extractDataArray(js)
            val pageTotal = js.optString("total_items", "").trim().toIntOrNull()
                ?: js.optInt("total_items", 0)
            if (pageTotal > 0) knownTotalItems = pageTotal

            val maxPageItems = (
                js.optString("max_page_items", "").trim().toIntOrNull()
                    ?: js.optInt("max_page_items", pageArr.length())
                ).coerceAtLeast(1)
            lastMaxPageItems = maxPageItems

            if (pageArr.length() == 0) {
                reachedEnd = true
                if (lastFetchedPage < safeStartPage) {
                    lastFetchedPage = page - 1
                }
                break
            }

            var addedThisPage = 0
            for (i in 0 until pageArr.length()) {
                val parsed = pageArr.optJSONObject(i)?.let(::parseChannelObject) ?: continue
                if (seenIds.add(parsed.externalId)) {
                    collected.add(parsed)
                    addedThisPage++
                }
            }
            lastFetchedPage = page

            if ((pageTotal > 0 && page * maxPageItems >= pageTotal) ||
                pageArr.length() < maxPageItems ||
                addedThisPage == 0
            ) {
                reachedEnd = true
                break
            }
        }

        val nextPage = if (lastFetchedPage >= safeStartPage) lastFetchedPage + 1 else safeStartPage
        val hasMore = if (reachedEnd) {
            false
        } else if (knownTotalItems > 0) {
            lastFetchedPage * lastMaxPageItems < knownTotalItems
        } else {
            collected.isNotEmpty()
        }
        val resolvedTotal = when {
            knownTotalItems > 0 -> knownTotalItems
            !hasMore && safeStartPage == 1 -> collected.size
            else -> 0
        }

        ChannelsPageChunkResult(
            items = collected,
            nextPage = nextPage,
            totalItems = resolvedTotal,
            hasMore = hasMore
        )
    }

    suspend fun getShortEpgBatch(
        channelIds: List<String>,
        size: Int = 10
    ): List<EpgProgram> = withContext(Dispatchers.IO) {
        val uniqueIds = channelIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (uniqueIds.isEmpty()) return@withContext emptyList()
        val semaphore = Semaphore(EPG_BATCH_CONCURRENCY)
        coroutineScope {
            uniqueIds.map { chId ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        try {
                            getShortEpg(chId, size = size)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                }
            }.awaitAll().flatten()
        }
    }

    suspend fun getShortEpg(channelId: String, size: Int = 10): List<EpgProgram> =
        withContext(Dispatchers.IO) {
            val resp = authenticatedRequest(
                linkedMapOf(
                    "type" to "itv",
                    "action" to "get_short_epg",
                    "ch_id" to channelId,
                    "size" to size.coerceAtLeast(1).toString()
                )
            )
            val arr = extractDataArray(resp.opt("js"))
            val out = ArrayList<EpgProgram>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseEpgObject(obj, channelId)?.let(out::add)
            }
            out
        }

    suspend fun getEpgInfo(
        periodHours: Int = 6,
        channelIds: List<String>? = null
    ): List<EpgProgram> = withContext(Dispatchers.IO) {
        val targetIds = channelIds?.take(50) ?: return@withContext emptyList()
        if (targetIds.isEmpty()) return@withContext emptyList()
        getShortEpgBatch(targetIds, size = periodHours.coerceIn(4, 20))
    }

    suspend fun getVodCategories(): List<Category> = withContext(Dispatchers.IO) {
        val resp = authenticatedRequest(
            linkedMapOf("type" to "vod", "action" to "get_categories")
        )
        parseCategories(resp.opt("js"), kind = "movie")
    }

    suspend fun getVodPageChunk(
        kind: String,
        categoryId: String = "*",
        startPage: Int = 1,
        pagesToFetch: Int = 3,
        searchQuery: String = "",
        sortBy: String = "added",
        stalkerTypeOverride: String? = null
    ): VodPageChunkResult = withContext(Dispatchers.IO) {
        val normalizedKind = kind.trim().lowercase(Locale.US)
        val stalkerType = stalkerTypeOverride?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
            ?: if (normalizedKind == "series") "series" else "vod"
        val itemKind = if (normalizedKind == "series") "series" else "movie"
        val effectiveCategory = categoryId.trim().ifEmpty { "*" }
        val preserveRequestedSeriesKind =
            itemKind == "series" && stalkerType == "vod" && effectiveCategory != "*"
        val safeStartPage = startPage.coerceAtLeast(1)
        val safePagesToFetch = pagesToFetch.coerceAtLeast(1)
        val cleanSearch = searchQuery.trim()
        val stalkerSort = when (sortBy.trim().lowercase(Locale.US)) {
            "rating" -> "rating"
            "title", "name" -> "name"
            else -> "added"
        }

        val collected = ArrayList<VodItem>()
        val seenIds = HashSet<String>()
        var knownTotalItems = 0
        var lastMaxPageItems = 14
        var lastFetchedPage = safeStartPage - 1
        var reachedEnd = false

        for (offset in 0 until safePagesToFetch) {
            val page = safeStartPage + offset
            val params = linkedMapOf(
                "type" to stalkerType,
                "action" to "get_ordered_list",
                "category" to effectiveCategory,
                "sortby" to stalkerSort,
                "p" to page.toString()
            )
            if (cleanSearch.isNotEmpty()) {
                params["search"] = cleanSearch
            }

            val resp = authenticatedRequest(params)
            val js = resp.opt("js")
            if (js !is JSONObject) {
                if (js is JSONArray) {
                    for (i in 0 until js.length()) {
                        val parsed = js.optJSONObject(i)?.let {
                            parseVodItem(
                                obj = it,
                                kind = itemKind,
                                stalkerSourceType = stalkerType,
                                preserveRequestedSeriesKind = preserveRequestedSeriesKind
                            )
                        } ?: continue
                        if (seenIds.add("${parsed.kind}:${parsed.externalId}")) collected.add(parsed)
                    }
                }
                lastFetchedPage = page
                reachedEnd = true
                break
            }

            val pageArr = extractDataArray(js)
            val pageTotal = js.optString("total_items", "").trim().toIntOrNull()
                ?: js.optInt("total_items", 0)
            if (pageTotal > 0) knownTotalItems = pageTotal

            val maxPageItems = (
                js.optString("max_page_items", "").trim().toIntOrNull()
                    ?: js.optInt("max_page_items", pageArr.length())
                ).coerceAtLeast(1)
            lastMaxPageItems = maxPageItems

            if (pageArr.length() == 0) {
                reachedEnd = true
                if (lastFetchedPage < safeStartPage) {
                    lastFetchedPage = page - 1
                }
                break
            }

            var addedThisPage = 0
            for (i in 0 until pageArr.length()) {
                val parsed = pageArr.optJSONObject(i)?.let {
                    parseVodItem(
                        obj = it,
                        kind = itemKind,
                        stalkerSourceType = stalkerType,
                        preserveRequestedSeriesKind = preserveRequestedSeriesKind
                    )
                } ?: continue
                if (seenIds.add("${parsed.kind}:${parsed.externalId}")) {
                    collected.add(parsed)
                    addedThisPage++
                }
            }
            lastFetchedPage = page

            if ((pageTotal > 0 && page * maxPageItems >= pageTotal) ||
                pageArr.length() < maxPageItems ||
                addedThisPage == 0
            ) {
                reachedEnd = true
                break
            }
        }

        val nextPage = if (lastFetchedPage >= safeStartPage) lastFetchedPage + 1 else safeStartPage
        val hasMore = if (reachedEnd) {
            false
        } else if (knownTotalItems > 0) {
            lastFetchedPage * lastMaxPageItems < knownTotalItems
        } else {
            collected.isNotEmpty()
        }
        val resolvedTotal = when {
            knownTotalItems > 0 -> knownTotalItems
            !hasMore && safeStartPage == 1 -> collected.size
            else -> 0
        }

        VodPageChunkResult(
            items = collected,
            nextPage = nextPage,
            totalItems = resolvedTotal,
            hasMore = hasMore
        )
    }

    suspend fun searchRemoteCatalog(
        kind: String,
        query: String,
        categoryId: String = "*",
        maxPages: Int = 2,
        stalkerTypeOverride: String? = null
    ): List<VodItem> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()
        val safePages = maxPages.coerceIn(1, 5)
        val safeCategory = categoryId.trim().ifEmpty { "*" }
        getVodPageChunk(
            kind = kind,
            categoryId = safeCategory,
            startPage = 1,
            pagesToFetch = safePages,
            searchQuery = cleanQuery,
            stalkerTypeOverride = stalkerTypeOverride
        ).items
    }

    suspend fun getVodItems(
        categoryId: String = "*",
        maxPages: Int = 8
    ): List<VodItem> = withContext(Dispatchers.IO) {
        val rawItems = paginateOrderedList(
            stalkerType = "vod",
            extraParams = linkedMapOf(
                "category" to categoryId,
                "sortby" to "added"
            ),
            maxPages = maxPages
        )
        rawItems.mapNotNull { parseVodItem(it, kind = "movie") }
    }

    suspend fun getSeriesCategories(): List<Category> = withContext(Dispatchers.IO) {
        try {
            val resp = authenticatedRequest(
                linkedMapOf("type" to "series", "action" to "get_categories")
            )
            parseCategories(resp.opt("js"), kind = "series")
        } catch (e: CancellationException) {
            throw e
        } catch (_: StalkerException) {
            emptyList()
        }
    }

    suspend fun getSeriesItems(
        categoryId: String = "*",
        maxPages: Int = 8
    ): List<VodItem> = withContext(Dispatchers.IO) {
        try {
            val rawItems = paginateOrderedList(
                stalkerType = "series",
                extraParams = linkedMapOf(
                    "category" to categoryId,
                    "sortby" to "added"
                ),
                maxPages = maxPages
            )
            rawItems.mapNotNull { parseVodItem(it, kind = "series") }
        } catch (e: CancellationException) {
            throw e
        } catch (_: StalkerException) {
            emptyList()
        }
    }

    suspend fun getSeriesSeasons(
        seriesId: String,
        stalkerType: String = "series"
    ): List<StalkerSeason> =
        withContext(Dispatchers.IO) {
            val rawSeasons = paginateOrderedList(
                stalkerType = stalkerType,
                extraParams = linkedMapOf(
                    "movie_id" to seriesId,
                    "season_id" to "0",
                    "episode_id" to "0",
                    "sortby" to "added"
                ),
                maxPages = 5
            )
            rawSeasons
                .filter { obj ->
                    val isVideoFile = obj.optString("file_type", "").equals("video", ignoreCase = true)
                    !(isVideoFile && !StalkerParsers.isTruthyFlag(obj.opt("is_season")))
                }
                .mapIndexed { idx, obj ->
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                val parsedNum = obj.optInt("season_number", 0).takeIf { it > 0 }
                    ?: Regex("\\d+").find(name)?.value?.toIntOrNull()
                    ?: (idx + 1)
                val inlineEps = parseEmbeddedEpisodeNums(obj)
                StalkerSeason(
                    id = id,
                    seasonNum = parsedNum,
                    name = name.ifBlank { "Season $parsedNum" },
                    cmd = obj.optString("cmd", "").trim(),
                    overview = obj.optString("description", "").trim(),
                    inlineEpisodeNums = inlineEps
                )
            }
        }

    suspend fun getSeasonEpisodes(
        seriesId: String,
        seasonId: String,
        seasonNum: Int = 1,
        fallbackCmd: String = "",
        stalkerType: String = "series"
    ): List<EpisodeItem> = withContext(Dispatchers.IO) {
        val rawEpisodes = paginateOrderedList(
            stalkerType = stalkerType,
            extraParams = linkedMapOf(
                "movie_id" to seriesId,
                "season_id" to seasonId,
                "sortby" to "added"
            ),
            maxPages = 15
        )
        val assetBase = resolvedEndpoint.ifBlank { config.portalUrl }
        val usedExternalIds = HashSet<String>(rawEpisodes.size)
        rawEpisodes.mapIndexed { idx, epObj ->
            val epTitle = epObj.optString("name", "").trim().ifBlank { "Episode ${idx + 1}" }
            val parsedTitleSe = StalkerParsers.parseSeasonEpisodeFromTitle(epTitle)
            val epNum = epObj.optString("episode_number", "").trim().toIntOrNull()?.takeIf { it > 0 }
                ?: epObj.optInt("episode_number", 0).takeIf { it > 0 }
                ?: epObj.optString("series_number", "").trim().toIntOrNull()?.takeIf { it > 0 }
                ?: epObj.optInt("series_number", 0).takeIf { it > 0 }
                ?: StalkerParsers.parseEpisodeNumberFromTitle(epTitle)
                ?: (idx + 1)
            val resolvedSeasonNum = epObj.optString("season_number", "").trim().toIntOrNull()?.takeIf { it > 0 }
                ?: epObj.optInt("season_number", 0).takeIf { it > 0 }
                ?: parsedTitleSe?.first
                ?: seasonNum
            val baseExtId = epObj.optString("id", "").trim()
                .ifBlank { "${seriesId}_s${resolvedSeasonNum}_e$epNum" }
            val extId = if (usedExternalIds.add(baseExtId)) {
                baseExtId
            } else {
                val uniqueCandidate = "${baseExtId}_s${resolvedSeasonNum}_e${epNum}_${idx + 1}"
                usedExternalIds.add(uniqueCandidate)
                uniqueCandidate
            }
            val epCmd = epObj.optString("cmd", "").trim().ifBlank { fallbackCmd }
            val durationMin = epObj.optInt("duration", 0).takeIf { it > 0 }
                ?: epObj.optString("time", "").filter { it.isDigit() }.toIntOrNull()
                ?: 0
            val stillUrl = StalkerParsers.resolvePortalAssetUrl(
                assetBase,
                epObj.optString("still_url", "").ifBlank {
                    epObj.optString("screenshot_uri", "")
                }
            )
            EpisodeItem(
                seriesExternalId = seriesId,
                seasonNum = resolvedSeasonNum,
                episodeNum = epNum,
                externalId = extId,
                title = epTitle,
                overview = epObj.optString("description", "").trim(),
                cmd = epCmd,
                durationMin = durationMin,
                stillUrl = stillUrl,
                sourceType = stalkerType,
                seasonId = seasonId
            )
        }
    }

    suspend fun fetchSeriesEpisodes(
        seriesId: String,
        fallbackCmd: String = "",
        sourceType: String = "series",
        embeddedEpisodes: List<Int> = emptyList(),
        fallbackOverview: String = "",
        fallbackStillUrl: String = "",
        fallbackDurationMin: Int = 0
    ): List<EpisodeItem> = withContext(Dispatchers.IO) {
        if (embeddedEpisodes.isNotEmpty() && sourceType.equals("vod", ignoreCase = true)) {
            return@withContext embeddedEpisodes.distinct().sorted().map { epNum ->
                EpisodeItem(
                    seriesExternalId = seriesId,
                    seasonNum = 1,
                    episodeNum = epNum,
                    externalId = "${seriesId}_s1_e$epNum",
                    title = "Episode $epNum",
                    overview = fallbackOverview,
                    cmd = fallbackCmd,
                    durationMin = fallbackDurationMin,
                    stillUrl = fallbackStillUrl,
                    sourceType = "vod"
                )
            }
        }

        val primaryType = if (sourceType.equals("vod", ignoreCase = true)) "vod" else "series"
        val seasons = try {
            getSeriesSeasons(seriesId, stalkerType = primaryType)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }.ifEmpty {
            if (primaryType == "vod") {
                try {
                    getSeriesSeasons(seriesId, stalkerType = "series")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }
        }

        val collected = ArrayList<EpisodeItem>()
        for (season in seasons) {
            val seasonCmd = season.cmd.ifBlank { fallbackCmd }
            val fetched = if (season.id.isNotBlank()) {
                try {
                    getSeasonEpisodes(
                        seriesId = seriesId,
                        seasonId = season.id,
                        seasonNum = season.seasonNum,
                        fallbackCmd = seasonCmd,
                        stalkerType = primaryType
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }

            if (fetched.isNotEmpty()) {
                collected.addAll(fetched)
            } else if (season.inlineEpisodeNums.isNotEmpty()) {
                for (epNum in season.inlineEpisodeNums) {
                    collected.add(
                        EpisodeItem(
                            seriesExternalId = seriesId,
                            seasonNum = season.seasonNum,
                            episodeNum = epNum,
                            externalId = "${seriesId}_s${season.seasonNum}_e$epNum",
                            title = "Episode $epNum",
                            overview = season.overview.ifBlank { fallbackOverview },
                            cmd = seasonCmd,
                            durationMin = fallbackDurationMin,
                            stillUrl = fallbackStillUrl,
                            sourceType = primaryType
                        )
                    )
                }
            }
        }

        if (collected.isEmpty() && primaryType == "vod") {
            val directFile = runCatching { resolveMinistraVodFile(movieId = seriesId) }.getOrNull()
            if (directFile != null) {
                val resolvedFileCmd = directFile.cmd.ifBlank {
                    directFile.fileId.takeIf { it.isNotEmpty() }?.let { "/media/file_$it.mpg" }
                        ?: directFile.directUrl.ifBlank { fallbackCmd }
                }
                if (resolvedFileCmd.isNotBlank()) {
                    collected.add(
                        EpisodeItem(
                            seriesExternalId = seriesId,
                            seasonNum = 1,
                            episodeNum = 1,
                            externalId = directFile.fileId.ifBlank { "${seriesId}_s1_e1" },
                            title = "Episode 1",
                            overview = fallbackOverview,
                            cmd = resolvedFileCmd,
                            durationMin = fallbackDurationMin,
                            stillUrl = fallbackStillUrl,
                            sourceType = "vod"
                        )
                    )
                }
            }
        }

        if (collected.isEmpty() && embeddedEpisodes.isNotEmpty()) {
            return@withContext embeddedEpisodes.distinct().sorted().map { epNum ->
                EpisodeItem(
                    seriesExternalId = seriesId,
                    seasonNum = 1,
                    episodeNum = epNum,
                    externalId = "${seriesId}_s1_e$epNum",
                    title = "Episode $epNum",
                    overview = fallbackOverview,
                    cmd = fallbackCmd,
                    durationMin = fallbackDurationMin,
                    stillUrl = fallbackStillUrl,
                    sourceType = primaryType
                )
            }
        }

        collected
    }

    private data class MinistraVodFile(
        val fileId: String,
        val cmd: String,
        val directUrl: String
    )

    /**
     * Ministra v5 portals require resolving a VOD movie or VOD-hosted episode to its underlying
     * file record via `type=vod&action=get_ordered_list&movie_id=<id>[&season_id=<sid>&episode_id=<eid>]`
     * before calling `create_link` with `/media/file_<file_id>.mpg`.
     */
    private suspend fun resolveMinistraVodFile(
        movieId: String,
        seasonId: String = "",
        episodeId: String = ""
    ): MinistraVodFile? {
        val cleanMovieId = movieId.trim()
        if (cleanMovieId.isEmpty()) return null
        val params = linkedMapOf(
            "type" to "vod",
            "action" to "get_ordered_list",
            "movie_id" to cleanMovieId,
            "p" to "1"
        )
        val cleanSeasonId = seasonId.trim()
        if (cleanSeasonId.isNotEmpty()) params["season_id"] = cleanSeasonId
        val cleanEpisodeId = episodeId.trim()
        if (cleanEpisodeId.isNotEmpty()) params["episode_id"] = cleanEpisodeId

        val resp = authenticatedRequest(params)
        val arr = extractDataArray(resp.opt("js"))
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (StalkerParsers.isTruthyFlag(obj.opt("is_season")) ||
                StalkerParsers.isTruthyFlag(obj.opt("is_episode"))
            ) {
                continue
            }
            val fileId = obj.optString("id", "").trim()
            val fileCmd = obj.optString("cmd", "").trim()
            val directUrl = obj.optString("url", "").trim()
            if (fileId.isNotEmpty() || fileCmd.isNotEmpty() || directUrl.isNotEmpty()) {
                return MinistraVodFile(fileId = fileId, cmd = fileCmd, directUrl = directUrl)
            }
        }
        return null
    }

    private suspend fun tryCreateLinkFromMinistraFile(
        file: MinistraVodFile,
        skipCmd: String = ""
    ): String {
        val candidates = LinkedHashSet<String>()
        if (file.cmd.isNotBlank() && file.cmd != skipCmd) {
            candidates.add(file.cmd)
        }
        if (file.fileId.isNotBlank()) {
            val fileCmd = "/media/file_${file.fileId}.mpg"
            if (fileCmd != skipCmd) candidates.add(fileCmd)
        }
        for (candidate in candidates) {
            val url = try {
                requestCreateLink("vod", candidate, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                if (isFatalCreateLinkError(e)) throw e
                ""
            }
            if (url.isNotBlank()) return url
        }
        val direct = StalkerParsers.cleanStreamCmd(file.directUrl)
        if (StalkerParsers.isDirectPlayableUrl(direct)) {
            return direct
        }
        return ""
    }

    suspend fun createLink(
        stalkerType: String,
        cmd: String,
        episodeNum: Int? = null,
        externalId: String = "",
        sourceType: String = "",
        seriesExternalId: String = "",
        seasonId: String = ""
    ): String = withContext(Dispatchers.IO) {
        val normalizedType = when (stalkerType.lowercase(Locale.US)) {
            "live", "itv" -> "itv"
            "movie", "vod" -> "vod"
            "episode", "series" -> "series"
            else -> "itv"
        }

        if (normalizedType == "series") {
            return@withContext createEpisodeLinkWithFallback(
                cmd = cmd,
                episodeNum = episodeNum,
                externalId = externalId,
                preferVodFirst = sourceType.equals("vod", ignoreCase = true),
                seriesExternalId = seriesExternalId,
                seasonId = seasonId
            )
        }

        var firstError: StalkerException? = null
        var resolvedUrl = ""
        val cleanCmd = cmd.trim()
        val canUseMinistraMovieLookup = normalizedType == "vod" &&
            externalId.isNotBlank() &&
            !cleanCmd.startsWith("/media/file_")

        if (canUseMinistraMovieLookup && preferMinistraVodFileLookup) {
            val file = try {
                resolveMinistraVodFile(movieId = externalId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                if (isFatalCreateLinkError(e)) throw e
                firstError = e
                null
            }
            if (file != null) {
                resolvedUrl = tryCreateLinkFromMinistraFile(file)
            }
        }

        if (resolvedUrl.isBlank()) {
            resolvedUrl = try {
                requestCreateLink(normalizedType, cmd, episodeNum)
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                if (isFatalCreateLinkError(e)) {
                    throw e
                }
                if (normalizedType != "vod" && isExplicitPortalStreamError(e)) {
                    throw e
                }
                firstError = firstError ?: e
                ""
            }
        }

        // Ministra v5 VOD movie fallback: resolve movie_id -> file_id -> /media/file_<id>.mpg
        if (resolvedUrl.isBlank() && canUseMinistraMovieLookup && !preferMinistraVodFileLookup) {
            val file = try {
                resolveMinistraVodFile(movieId = externalId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                if (isFatalCreateLinkError(e)) throw e
                null
            }
            if (file != null) {
                resolvedUrl = tryCreateLinkFromMinistraFile(file, skipCmd = cleanCmd)
                if (resolvedUrl.isNotBlank()) {
                    preferMinistraVodFileLookup = true
                }
            }
        }

        if (resolvedUrl.isBlank()) {
            val direct = StalkerParsers.cleanStreamCmd(cmd)
            if (StalkerParsers.isDirectPlayableUrl(direct)) {
                resolvedUrl = direct
            }
        }

        if (resolvedUrl.isBlank()) {
            throw firstError ?: StalkerException(
                message = "Portal create_link returned empty stream URL",
                code = "EMPTY_STREAM_URL"
            )
        }

        resolvedUrl
    }

    private suspend fun createEpisodeLinkWithFallback(
        cmd: String,
        episodeNum: Int?,
        externalId: String,
        preferVodFirst: Boolean,
        seriesExternalId: String = "",
        seasonId: String = ""
    ): String {
        var firstError: StalkerException? = null

        // Ministra v5 VOD-hosted episode resolution:
        // movie_id + season_id + episode_id -> true file_id -> /media/file_<file_id>.mpg.
        // Never substitute episode externalId into /media/file_<id>.mpg when seasonId is present,
        // as episode IDs live in a different ID space from file IDs and can collide with wrong files.
        val cleanSeriesId = seriesExternalId.trim()
        val cleanSeasonId = seasonId.trim()
        val cleanEpId = externalId.trim()
        if (preferVodFirst &&
            cleanSeriesId.isNotEmpty() &&
            cleanSeasonId.isNotEmpty() &&
            cleanEpId.isNotEmpty() &&
            !cmd.trim().startsWith("/media/file_")
        ) {
            val file = try {
                resolveMinistraVodFile(
                    movieId = cleanSeriesId,
                    seasonId = cleanSeasonId,
                    episodeId = cleanEpId
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                if (isFatalCreateLinkError(e)) throw e
                if (firstError == null) firstError = e
                null
            }
            if (file != null) {
                val url = tryCreateLinkFromMinistraFile(file, skipCmd = cmd.trim())
                if (url.isNotBlank()) return url
            }
        }

        val fileCmd = cleanEpId
            .takeIf { it.isNotEmpty() && cleanSeasonId.isEmpty() }
            ?.let { "/media/file_$it.mpg" }
            ?.takeIf { it != cmd.trim() }

        val attempts = ArrayList<Triple<String, String, Int?>>(4).apply {
            if (preferVodFirst) {
                if (cmd.isNotBlank()) add(Triple("vod", cmd, episodeNum))
                if (fileCmd != null) add(Triple("vod", fileCmd, episodeNum))
                if (cmd.isNotBlank()) add(Triple("series", cmd, episodeNum))
            } else {
                if (cmd.isNotBlank()) add(Triple("series", cmd, episodeNum))
                if (cmd.isNotBlank()) add(Triple("vod", cmd, episodeNum))
                if (fileCmd != null) add(Triple("vod", fileCmd, episodeNum))
            }
        }

        for ((type, attemptCmd, epNum) in attempts) {
            val url = try {
                requestCreateLink(type, attemptCmd, epNum)
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                if (isFatalCreateLinkError(e)) {
                    throw e
                }
                if (firstError == null) firstError = e
                ""
            }
            if (url.isNotBlank()) return url
        }

        val direct = StalkerParsers.cleanStreamCmd(cmd)
        if (StalkerParsers.isDirectPlayableUrl(direct)) {
            return direct
        }

        throw firstError ?: StalkerException(
            message = "Portal create_link returned empty stream URL",
            code = "EMPTY_STREAM_URL"
        )
    }

    fun playbackHeaders(): Map<String, String> {
        val target = resolvedEndpoint.ifBlank { config.portalUrl }
        return linkedMapOf<String, String>().apply {
            put("User-Agent", DEFAULT_MAG_USER_AGENT)
            put("X-User-Agent", "Model: ${config.stbModel.trim().ifBlank { "MAG250" }}; Link: WiFi")
            val referer = StalkerParsers.derivePortalReferer(target)
            if (referer.isNotEmpty()) put("Referer", referer)
            put("Cookie", cookieJar.cookieHeaderFor(target))
            val currentToken = token
            if (currentToken.isNotBlank()) {
                put("Authorization", "Bearer $currentToken")
            }
        }
    }

    fun playbackHeadersForUrl(url: String): Map<String, String> {
        val headers = linkedMapOf(
            "User-Agent" to DEFAULT_MAG_USER_AGENT,
            "X-User-Agent" to "Model: ${config.stbModel.trim().ifBlank { "MAG250" }}; Link: WiFi"
        )
        val portalRefTarget = resolvedEndpoint.ifBlank { config.portalUrl }
        if (StalkerParsers.isSameOrigin(portalRefTarget, url)) {
            val referer = StalkerParsers.derivePortalReferer(portalRefTarget)
            if (referer.isNotEmpty()) headers["Referer"] = referer
            val cookieHeader = cookieJar.cookieHeaderFor(url)
            if (cookieHeader.isNotEmpty()) headers["Cookie"] = cookieHeader
            val currentToken = token
            if (currentToken.isNotBlank()) {
                headers["Authorization"] = "Bearer $currentToken"
            }
        }
        return headers
    }

    private fun isCookieAllowedForUrl(url: HttpUrl): Boolean {
        val target = url.toString()
        val configuredPortal = config.portalUrl.trim()
        val pinned = resolvedEndpoint.trim()
        // Never leak cookies on an HTTPS -> HTTP downgrade
        if (configuredPortal.startsWith("https://", ignoreCase = true) && !url.isHttps) {
            return false
        }
        if (pinned.startsWith("https://", ignoreCase = true) && !url.isHttps) {
            return false
        }
        if (pinned.isNotEmpty()) {
            return StalkerParsers.isSameOrigin(pinned, target) ||
                StalkerParsers.isSameOrigin(configuredPortal, target)
        }
        if (configuredPortal.isEmpty()) return false
        if (StalkerParsers.isSameOrigin(configuredPortal, target)) return true
        // Before endpoint pinning (initial 302 balancer redirect on same host), allow same-host non-downgrade
        val configuredHost = StalkerParsers.extractHost(configuredPortal)
        return configuredHost != null && configuredHost.equals(url.host, ignoreCase = true)
    }

    private suspend fun requestCreateLink(
        type: String,
        cmd: String,
        episodeNum: Int?
    ): String {
        val params = linkedMapOf(
            "type" to type,
            "action" to "create_link",
            "cmd" to cmd,
            "series" to (episodeNum?.takeIf { it > 0 }?.toString() ?: ""),
            "forced_storage" to "undefined",
            "disable_ad" to "0",
            "download" to "0",
            "force_ch_link_check" to "0"
        )
        val resp = authenticatedRequest(params)
        val rawCmd = when (val js = resp.opt("js")) {
            is JSONObject -> {
                val rawError = js.optString("error", "").trim()
                if (rawError.isNotEmpty() &&
                    !rawError.equals("0", ignoreCase = true) &&
                    !rawError.equals("false", ignoreCase = true) &&
                    !rawError.equals("null", ignoreCase = true)
                ) {
                    throw mapCreateLinkError(rawError)
                }
                js.optString("cmd", "")
            }
            is String -> js
            else -> ""
        }
        val cleaned = StalkerParsers.cleanStreamCmd(rawCmd)
        if (cleaned.isEmpty()) return ""
        if (!StalkerParsers.isDirectPlayableUrl(cleaned)) {
            throw StalkerException(
                message = "Portal returned an invalid or local stream URL",
                code = "INVALID_STREAM_URL"
            )
        }
        return cleaned
    }

    private fun mapCreateLinkError(rawError: String): StalkerException {
        return when (rawError.trim().lowercase(Locale.US)) {
            "limit" -> StalkerException(
                message = "Concurrent stream limit reached",
                code = "STREAM_LIMIT"
            )
            "nothing_to_play" -> StalkerException(
                message = "Stream unavailable on portal",
                code = "NOTHING_TO_PLAY"
            )
            "link_fault" -> StalkerException(
                message = "Portal failed to generate stream link",
                code = "LINK_FAULT"
            )
            "not_available" -> StalkerException(
                message = "Stream not available on portal",
                code = "NOT_AVAILABLE"
            )
            else -> StalkerException(
                message = "Portal stream error: $rawError",
                code = "CREATE_LINK_ERROR"
            )
        }
    }

    private fun isFatalCreateLinkError(e: StalkerException): Boolean =
        e.code in FATAL_CREATE_LINK_CODES

    private fun isExplicitPortalStreamError(e: StalkerException): Boolean =
        e.code in EXPLICIT_STREAM_ERROR_CODES

    private suspend fun paginateOrderedList(
        stalkerType: String,
        extraParams: Map<String, String>,
        maxPages: Int
    ): List<JSONObject> {
        val collected = ArrayList<JSONObject>()
        val seenIds = HashSet<String>()
        val safeMaxPages = maxPages.coerceAtLeast(1)

        for (page in 1..safeMaxPages) {
            val params = LinkedHashMap<String, String>(extraParams.size + 4)
            params["type"] = stalkerType
            params["action"] = "get_ordered_list"
            params["p"] = page.toString()
            params.putAll(extraParams)

            val resp = authenticatedRequest(params)
            val js = resp.opt("js")
            if (js !is JSONObject) {
                if (js is JSONArray) {
                    for (i in 0 until js.length()) {
                        js.optJSONObject(i)?.let(collected::add)
                    }
                }
                break
            }

            val pageArr = extractDataArray(js)
            if (pageArr.length() == 0) break

            var addedThisPage = 0
            for (i in 0 until pageArr.length()) {
                val obj = pageArr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isNotEmpty() && !seenIds.add(id)) continue
                collected.add(obj)
                addedThisPage++
            }

            val totalItems = js.optString("total_items", "").toIntOrNull()
                ?: js.optInt("total_items", 0)
            val maxPageItems = (
                js.optString("max_page_items", "").toIntOrNull()
                    ?: js.optInt("max_page_items", pageArr.length())
                ).coerceAtLeast(1)

            if (totalItems > 0 && (collected.size >= totalItems || page * maxPageItems >= totalItems)) {
                break
            }
            if (addedThisPage == 0 || pageArr.length() < maxPageItems) {
                break
            }
        }
        return collected
    }

    private suspend fun authenticatedRequest(
        params: Map<String, String>,
        allowReauth: Boolean = true
    ): JSONObject {
        ensureAuthenticated()
        val usedGeneration = tokenGeneration.get()
        val fullParams = LinkedHashMap<String, String>(params.size + 1)
        fullParams.putAll(params)
        fullParams.putIfAbsent("JsHttpRequest", "1-xml")

        return try {
            rawRequest(resolvedEndpoint, fullParams, includeAuth = true).json
        } catch (e: CancellationException) {
            throw e
        } catch (e: StalkerException) {
            if (e.code == "AUTH_FAILED" && allowReauth) {
                ensureAuthenticated(failedGeneration = usedGeneration)
                authenticatedRequest(params, allowReauth = false)
            } else {
                throw e
            }
        }
    }

    private suspend fun rawRequest(
        endpoint: String,
        params: Map<String, String>,
        includeAuth: Boolean,
        client: OkHttpClient = this.httpClient
    ): RawJsonResult {
        val baseUrl = endpoint.toHttpUrlOrNull()
            ?: throw StalkerException("Invalid Stalker endpoint URL", code = "INVALID_URL")
        val urlBuilder = baseUrl.newBuilder()
        for ((k, v) in params) {
            urlBuilder.addQueryParameter(k, v)
        }

        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .get()
            .header("User-Agent", DEFAULT_MAG_USER_AGENT)
            .header("X-User-Agent", "Model: ${config.stbModel.trim().ifBlank { "MAG250" }}; Link: WiFi")
            .header("Referer", StalkerParsers.derivePortalReferer(endpoint))
            .header("Accept", "*/*")

        val currentToken = token
        if (includeAuth && currentToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $currentToken")
        }

        try {
            executeCancellable(client, reqBuilder.build()).use { response ->
                val contentType = response.header("Content-Type")
                val body = readBoundedResponseBody(response, MAX_DOM_BYTES).trim()

                if (StalkerParsers.isHtmlOrCloudflareChallenge(response.code, contentType, body)) {
                    throw StalkerException(
                        message = "Portal blocked by Cloudflare or WAF (HTTP ${response.code})",
                        code = "CLOUDFLARE_BLOCKED"
                    )
                }
                if (response.code == 401 || response.code == 403) {
                    throw StalkerException("HTTP ${response.code} from Stalker portal", code = "AUTH_FAILED")
                }
                if (response.code == 429) {
                    throw StalkerException("Portal rate limit exceeded (HTTP 429)", code = "RATE_LIMITED")
                }
                if (!response.isSuccessful) {
                    throw StalkerException(
                        message = "HTTP ${response.code} from Stalker portal",
                        code = "HTTP_${response.code}"
                    )
                }
                if (body.isEmpty()) {
                    throw StalkerException("Empty response from Stalker portal", code = "EMPTY_RESPONSE")
                }
                if (body.contains("Authorization failed", ignoreCase = true)) {
                    throw StalkerException("Authorization failed.", code = "AUTH_FAILED")
                }
                val cleanBody = body.removePrefix("\uFEFF")
                if (!cleanBody.startsWith("{")) {
                    throw StalkerException(
                        message = "Non-JSON response from Stalker portal",
                        code = "INVALID_JSON"
                    )
                }
                return try {
                    RawJsonResult(JSONObject(cleanBody), response.request.url)
                } catch (e: JSONException) {
                    throw StalkerException(
                        message = "Malformed JSON response from Stalker portal",
                        code = "INVALID_JSON",
                        cause = e
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: StalkerException) {
            throw e
        } catch (e: IOException) {
            throw StalkerException(
                message = "Network error contacting portal: ${e.message ?: e.javaClass.simpleName}",
                code = "NETWORK_ERROR",
                cause = e
            )
        }
    }

    private fun readBoundedResponseBody(response: Response, maxBytes: Int): String {
        val headerLength = response.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
        val body = response.body ?: return ""
        val declaredLength = maxOf(headerLength, body.contentLength())
        if (declaredLength > maxBytes.toLong()) {
            throw StalkerException(
                message = "Portal response exceeded ${maxBytes / (1024 * 1024)} MB safety limit",
                code = "PAYLOAD_TOO_LARGE"
            )
        }
        val source = body.source()
        val initialCapacity = if (declaredLength in 1..65_536L) declaredLength.toInt() else 8192
        val out = ByteArrayOutputStream(initialCapacity)
        val buffer = ByteArray(8192)
        var totalRead = 0L
        while (true) {
            val bytesRead = source.read(buffer)
            if (bytesRead == -1) break
            totalRead += bytesRead
            if (totalRead > maxBytes.toLong()) {
                throw StalkerException(
                    message = "Portal response exceeded ${maxBytes / (1024 * 1024)} MB safety limit",
                    code = "PAYLOAD_TOO_LARGE"
                )
            }
            out.write(buffer, 0, bytesRead)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private suspend fun executeCancellable(client: OkHttpClient, request: Request): Response =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response)
                    } else {
                        response.close()
                    }
                }
            })
        }

    private suspend fun streamAllChannelsFromPortal(
        allowReauth: Boolean = true,
        onSkipped: () -> Unit = {},
        onChannel: (ChannelItem) -> Unit
    ): StreamScanSummary {
        ensureAuthenticated()
        val usedGeneration = tokenGeneration.get()
        val endpoint = resolvedEndpoint
        val params = linkedMapOf(
            "type" to "itv",
            "action" to "get_all_channels",
            "force_ch_link_check" to "",
            "JsHttpRequest" to "1-xml"
        )
        val baseUrl = endpoint.toHttpUrlOrNull()
            ?: throw StalkerException("Invalid Stalker endpoint URL", code = "INVALID_URL")
        val urlBuilder = baseUrl.newBuilder()
        for ((k, v) in params) {
            urlBuilder.addQueryParameter(k, v)
        }

        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .get()
            .header("User-Agent", DEFAULT_MAG_USER_AGENT)
            .header("X-User-Agent", "Model: ${config.stbModel.trim().ifBlank { "MAG250" }}; Link: WiFi")
            .header("Referer", StalkerParsers.derivePortalReferer(endpoint))
            .header("Accept", "*/*")

        val currentToken = token
        if (currentToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $currentToken")
        }

        try {
            executeCancellable(httpClient, reqBuilder.build()).use { response ->
                val contentType = response.header("Content-Type")
                if (response.code == 403 || response.code == 503 || response.code == 429) {
                    val snippet = runCatching { readBoundedResponseBody(response, 8192) }.getOrDefault("")
                    if (StalkerParsers.isHtmlOrCloudflareChallenge(response.code, contentType, snippet)) {
                        throw StalkerException(
                            message = "Portal blocked by Cloudflare or WAF (HTTP ${response.code})",
                            code = "CLOUDFLARE_BLOCKED"
                        )
                    }
                    if (response.code == 429) {
                        throw StalkerException("Portal rate limit exceeded (HTTP 429)", code = "RATE_LIMITED")
                    }
                    if (response.code == 403) {
                        throw StalkerException("HTTP 403 from Stalker portal", code = "AUTH_FAILED")
                    }
                    throw StalkerException("HTTP ${response.code} from Stalker portal", code = "HTTP_${response.code}")
                }
                if (response.code == 401) {
                    throw StalkerException("HTTP 401 from Stalker portal", code = "AUTH_FAILED")
                }
                if (!response.isSuccessful) {
                    throw StalkerException(
                        message = "HTTP ${response.code} from Stalker portal",
                        code = "HTTP_${response.code}"
                    )
                }
                val body = response.body
                    ?: throw StalkerException("Empty response from Stalker portal", code = "EMPTY_RESPONSE")
                return body.charStream().use { reader ->
                    streamChannelObjectsFromReader(reader, onSkipped = onSkipped) { obj ->
                        parseChannelObject(obj)?.let(onChannel)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: StalkerException) {
            if (e.code == "AUTH_FAILED" && allowReauth) {
                ensureAuthenticated(failedGeneration = usedGeneration)
                return streamAllChannelsFromPortal(
                    allowReauth = false,
                    onSkipped = onSkipped,
                    onChannel = onChannel
                )
            }
            throw e
        } catch (e: IOException) {
            throw StalkerException(
                message = "Network error contacting portal: ${e.message ?: e.javaClass.simpleName}",
                code = "NETWORK_ERROR",
                cause = e
            )
        }
    }

    private fun streamChannelObjectsFromReader(
        reader: Reader,
        onSkipped: () -> Unit = {},
        onObject: (JSONObject) -> Unit
    ): StreamScanSummary {
        val buffered = BufferedReader(reader, 16 * 1024)
        var pushed = -2
        var skippedObjects = 0

        fun nextChar(): Int {
            if (pushed != -2) {
                val c = pushed
                pushed = -2
                return c
            }
            return buffered.read()
        }

        fun unread(ch: Int) {
            pushed = ch
        }

        fun nextNonWs(): Int {
            while (true) {
                val c = nextChar()
                if (c == -1) return -1
                if (c == 0xFEFF || c == ' '.code || c == '\t'.code || c == '\r'.code || c == '\n'.code) {
                    continue
                }
                return c
            }
        }

        fun readJsonString(): String {
            val sb = StringBuilder(32)
            while (true) {
                val c = nextChar()
                if (c == -1) throw StalkerException("Unterminated JSON string", code = "TRUNCATED_STREAM")
                if (c == '"'.code) return sb.toString()
                if (c == '\\'.code) {
                    val esc = nextChar()
                    if (esc == -1) throw StalkerException("Truncated JSON escape", code = "TRUNCATED_STREAM")
                    when (esc.toChar()) {
                        '"', '\\', '/' -> sb.append(esc.toChar())
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            val hex = CharArray(4)
                            for (i in 0 until 4) {
                                val h = nextChar()
                                if (h == -1) {
                                    throw StalkerException("Truncated unicode escape", code = "TRUNCATED_STREAM")
                                }
                                hex[i] = h.toChar()
                            }
                            sb.append(String(hex).toInt(16).toChar())
                        }
                        else -> sb.append(esc.toChar())
                    }
                } else {
                    sb.append(c.toChar())
                }
            }
        }

        fun readPrimitiveLiteral(firstChar: Int): String {
            val sb = StringBuilder(16).append(firstChar.toChar())
            while (true) {
                val c = nextChar()
                if (c == -1) break
                if (c == ','.code || c == '}'.code || c == ']'.code) {
                    unread(c)
                    break
                }
                if (c == ' '.code || c == '\t'.code || c == '\r'.code || c == '\n'.code) {
                    break
                }
                sb.append(c.toChar())
            }
            return sb.toString()
        }

        fun skipJsonValue() {
            val start = nextNonWs()
            if (start == -1) return
            when (start) {
                '"'.code -> readJsonString()
                '{'.code, '['.code -> {
                    var depth = 1
                    var inStr = false
                    var esc = false
                    while (depth > 0) {
                        val c = nextChar()
                        if (c == -1) {
                            throw StalkerException("Truncated JSON value in stream", code = "TRUNCATED_STREAM")
                        }
                        if (inStr) {
                            if (esc) {
                                esc = false
                            } else if (c == '\\'.code) {
                                esc = true
                            } else if (c == '"'.code) {
                                inStr = false
                            }
                        } else {
                            when (c) {
                                '"'.code -> inStr = true
                                '{'.code, '['.code -> depth++
                                '}'.code, ']'.code -> depth--
                            }
                        }
                    }
                }
                else -> readPrimitiveLiteral(start)
            }
        }

        fun streamObjectArray() {
            val objBuf = StringBuilder(512)
            while (true) {
                val c = nextNonWs()
                if (c == -1) {
                    throw StalkerException(
                        message = "Channel stream truncated before closing array bracket",
                        code = "TRUNCATED_STREAM"
                    )
                }
                if (c == ']'.code) return
                if (c == ','.code) continue
                if (c != '{'.code) {
                    unread(c)
                    skipJsonValue()
                    skippedObjects++
                    onSkipped()
                    continue
                }
                objBuf.setLength(0)
                objBuf.append('{')
                var depth = 1
                var inStr = false
                var esc = false
                var oversized = false
                while (depth > 0) {
                    val ch = nextChar()
                    if (ch == -1) {
                        throw StalkerException(
                            message = "Truncated JSON object in channel stream",
                            code = "TRUNCATED_STREAM"
                        )
                    }
                    if (!oversized) {
                        if (objBuf.length < MAX_SINGLE_OBJECT_CHARS) {
                            objBuf.append(ch.toChar())
                        } else {
                            oversized = true
                        }
                    }
                    if (inStr) {
                        if (esc) {
                            esc = false
                        } else if (ch == '\\'.code) {
                            esc = true
                        } else if (ch == '"'.code) {
                            inStr = false
                        }
                    } else {
                        when (ch) {
                            '"'.code -> inStr = true
                            '{'.code -> depth++
                            '}'.code -> depth--
                        }
                    }
                }
                if (oversized) {
                    skippedObjects++
                    onSkipped()
                    continue
                }
                try {
                    val parsed = JSONObject(objBuf.toString())
                    onObject(parsed)
                } catch (_: JSONException) {
                    skippedObjects++
                    onSkipped()
                }
            }
        }

        val first = nextNonWs()
        if (first == -1) {
            throw StalkerException("Empty response from Stalker portal", code = "EMPTY_RESPONSE")
        }
        if (first != '{'.code && first != '['.code) {
            val snippet = StringBuilder(256).apply { append(first.toChar()) }
            while (snippet.length < 256) {
                val ch = nextChar()
                if (ch == -1) break
                snippet.append(ch.toChar())
            }
            val text = snippet.toString()
            if (text.contains("Authorization failed", ignoreCase = true)) {
                throw StalkerException("Authorization failed.", code = "AUTH_FAILED")
            }
            if (StalkerParsers.isHtmlOrCloudflareChallenge(200, null, text)) {
                throw StalkerException("Portal blocked by Cloudflare or WAF", code = "CLOUDFLARE_BLOCKED")
            }
            throw StalkerException(
                message = "Non-JSON response from Stalker portal",
                code = "INVALID_JSON"
            )
        }

        if (first == '['.code) {
            streamObjectArray()
            return StreamScanSummary(skipped = skippedObjects)
        }

        // Top-level object: scan for "js"
        var sawJsField = false
        while (true) {
            val c = nextNonWs()
            if (c == -1) {
                throw StalkerException("Truncated JSON response in channel stream", code = "TRUNCATED_STREAM")
            }
            if (c == '}'.code) {
                if (!sawJsField) {
                    throw StalkerException("Missing 'js' field in channel stream", code = "INVALID_JSON")
                }
                return StreamScanSummary(skipped = skippedObjects)
            }
            if (c == ','.code) continue
            if (c != '"'.code) throw StalkerException("Malformed JSON object", code = "INVALID_JSON")
            val key = readJsonString()
            if (nextNonWs() != ':'.code) throw StalkerException("Expected ':' in JSON object", code = "INVALID_JSON")
            if (key == "js") {
                sawJsField = true
                val jsStart = nextNonWs()
                when (jsStart) {
                    '['.code -> {
                        streamObjectArray()
                        return StreamScanSummary(skipped = skippedObjects)
                    }
                    '{'.code -> {
                        var sawDataArray = false
                        while (true) {
                            val c2 = nextNonWs()
                            if (c2 == -1) {
                                throw StalkerException(
                                    message = "Truncated 'js' object in channel stream",
                                    code = "TRUNCATED_STREAM"
                                )
                            }
                            if (c2 == '}'.code) {
                                if (!sawDataArray) {
                                    throw StalkerException(
                                        message = "Portal returned no channel data array",
                                        code = "ALL_CHANNELS_UNSUPPORTED"
                                    )
                                }
                                return StreamScanSummary(skipped = skippedObjects)
                            }
                            if (c2 == ','.code) continue
                            if (c2 != '"'.code) {
                                throw StalkerException("Malformed 'js' JSON object", code = "INVALID_JSON")
                            }
                            val key2 = readJsonString()
                            if (nextNonWs() != ':'.code) {
                                throw StalkerException("Expected ':' in 'js' object", code = "INVALID_JSON")
                            }
                            if (key2 == "data") {
                                val dataStart = nextNonWs()
                                if (dataStart == '['.code) {
                                    sawDataArray = true
                                    streamObjectArray()
                                    return StreamScanSummary(skipped = skippedObjects)
                                } else if (dataStart == -1) {
                                    throw StalkerException("Truncated channel data field", code = "TRUNCATED_STREAM")
                                } else {
                                    unread(dataStart)
                                    skipJsonValue()
                                    throw StalkerException(
                                        message = "Portal disabled get_all_channels",
                                        code = "ALL_CHANNELS_UNSUPPORTED"
                                    )
                                }
                            } else {
                                skipJsonValue()
                            }
                        }
                    }
                    -1 -> throw StalkerException("Truncated 'js' value", code = "TRUNCATED_STREAM")
                    '"'.code -> {
                        val strVal = readJsonString()
                        if (strVal.contains("Authorization failed", ignoreCase = true)) {
                            throw StalkerException("Authorization failed.", code = "AUTH_FAILED")
                        }
                        throw StalkerException(
                            message = "Portal disabled get_all_channels",
                            code = "ALL_CHANNELS_UNSUPPORTED"
                        )
                    }
                    else -> {
                        val literal = readPrimitiveLiteral(jsStart)
                        if (literal.equals("false", ignoreCase = true) || literal.equals("null", ignoreCase = true)) {
                            throw StalkerException(
                                message = "Portal disabled get_all_channels (js:$literal)",
                                code = "ALL_CHANNELS_UNSUPPORTED"
                            )
                        }
                        throw StalkerException(
                            message = "Unsupported 'js' payload for get_all_channels",
                            code = "ALL_CHANNELS_UNSUPPORTED"
                        )
                    }
                }
            } else {
                skipJsonValue()
            }
        }
    }

    private fun parseChannelObject(item: JSONObject): ChannelItem? {
        val extId = item.optString("id", "").trim()
        if (extId.isEmpty()) return null
        val name = item.optString("name", "").trim().ifBlank { "Channel $extId" }
        val number = item.optString("number", "").trim().toIntOrNull()
            ?: item.optInt("number", 0)
        val catId = item.optString("tv_genre_id", "").ifBlank {
            item.optString("category_id", "")
        }.trim()
        val cmd = extractChannelCmd(item)
        val assetBase = resolvedEndpoint.ifBlank { config.portalUrl }
        val logo = StalkerParsers.resolvePortalChannelLogoUrl(
            assetBase,
            item.optString("logo", "")
        )
        val hd = item.optInt("hd", 0) == 1 ||
            name.contains("HD", ignoreCase = true) ||
            name.contains("4K", ignoreCase = true)
        val censored = StalkerParsers.isAdultContent(
            censoredField = item.opt("censored"),
            title = name,
            isCategory = false
        )

        return ChannelItem(
            externalId = extId,
            number = number,
            name = name,
            categoryExternalId = catId,
            categoryTitle = "",
            cmd = cmd,
            logo = logo,
            hd = hd,
            censored = censored
        )
    }

    private fun parseCategories(jsNode: Any?, kind: String): List<Category> {
        val arr = extractDataArray(jsNode)
        val out = ArrayList<Category>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val extId = obj.optString("id", "").trim()
            if (extId.isEmpty() || extId == "*") continue
            val title = obj.optString("title", "").trim().ifBlank { "Category $extId" }
            val alias = obj.optString("alias", "").trim()
            val censored = StalkerParsers.isAdultContent(
                censoredField = obj.opt("censored"),
                title = title,
                alias = alias,
                isCategory = true
            )
            out.add(
                Category(
                    kind = kind,
                    externalId = extId,
                    title = title,
                    alias = alias,
                    censored = censored,
                    sortOrder = i
                )
            )
        }
        return out
    }

    private fun parseVodItem(
        obj: JSONObject,
        kind: String,
        stalkerSourceType: String = if (kind == "series") "series" else "vod",
        preserveRequestedSeriesKind: Boolean = false
    ): VodItem? {
        val extId = obj.optString("id", "").trim()
        if (extId.isEmpty()) return null
        val rawTitle = obj.optString("name", "").ifBlank {
            obj.optString("o_name", "")
        }.trim().ifBlank { "Untitled $extId" }

        val (cleanedTitle, titleYear) = TitleCleaner.cleanMediaTitle(rawTitle)
        val yearFromField = obj.optString("year", "").trim()
            .take(4)
            .toIntOrNull()
            ?.takeIf { TitleCleaner.isValidReleaseYear(it) }
        val resolvedYear = yearFromField ?: titleYear

        val embeddedEpisodes = parseEmbeddedEpisodeNums(obj)
        val isSeriesFlag = StalkerParsers.isTruthyFlag(obj.opt("is_series")) || embeddedEpisodes.isNotEmpty()
        val resolvedKind = when {
            stalkerSourceType == "vod" && isSeriesFlag -> "series"
            stalkerSourceType == "vod" && kind == "series" && !preserveRequestedSeriesKind -> "movie"
            else -> kind
        }
        val sourceType = if (stalkerSourceType == "vod") "vod" else "series"

        val categoryId = obj.optString("category_id", "").trim()
        val cmd = obj.optString("cmd", "").trim()
        val assetBase = resolvedEndpoint.ifBlank { config.portalUrl }
        val poster = StalkerParsers.resolvePortalAssetUrl(
            assetBase,
            obj.optString("screenshot_uri", "").ifBlank {
                obj.optString("poster", "").ifBlank { obj.optString("pic", "") }
            }
        )
        val backdrop = StalkerParsers.resolvePortalAssetUrl(
            assetBase,
            obj.optString("backdrop", "")
        )
        val overview = obj.optString("description", "").trim()
        val rating = parsePositiveRating(obj)
        val runtimeMin = obj.optString("time", "").filter { it.isDigit() }.toIntOrNull()
            ?: obj.optInt("duration", 0)
        val genres = parseGenres(obj)
        val director = obj.optString("director", "").trim()
        val actors = obj.optString("actors", "").trim()
        val addedAt = obj.optLong("added_ts", 0L).takeIf { it > 0L }
            ?: parseTimestamp(obj.optString("added", ""))
        val censored = StalkerParsers.isAdultContent(
            censoredField = obj.opt("censored"),
            title = rawTitle,
            isCategory = false
        )

        return VodItem(
            externalId = extId,
            kind = resolvedKind,
            title = rawTitle,
            cleanTitle = cleanedTitle.ifBlank { rawTitle },
            year = resolvedYear,
            categoryExternalId = categoryId,
            categoryTitle = "",
            cmd = cmd,
            poster = poster,
            backdrop = backdrop,
            overview = overview,
            rating = rating,
            runtimeMin = runtimeMin,
            genres = genres,
            director = director,
            actors = actors,
            trailerKey = "",
            tmdbId = null,
            tmdbEnriched = false,
            isFavorite = false,
            addedAt = addedAt,
            censored = censored,
            sourceType = sourceType,
            embeddedEpisodes = embeddedEpisodes
        )
    }

    private fun parsePositiveRating(obj: JSONObject): Double {
        val candidates = listOf("rating_imdb", "rating_kinopoisk", "imdb_rating", "rating")
        for (key in candidates) {
            val raw = obj.opt(key) ?: continue
            if (raw === JSONObject.NULL) continue
            val parsed = when (raw) {
                is Number -> raw.toDouble()
                else -> {
                    val cleaned = raw.toString()
                        .trim()
                        .substringBefore('/')
                        .replace(',', '.')
                    cleaned.toDoubleOrNull()
                }
            }
            if (parsed != null && !parsed.isNaN() && parsed > 0.0 && parsed <= 10.0) {
                return parsed
            }
        }
        return 0.0
    }

    private fun parseEmbeddedEpisodeNums(obj: JSONObject): List<Int> {
        val out = ArrayList<Int>()
        val arr = obj.optJSONArray("series")
        if (arr != null && arr.length() > 0) {
            for (i in 0 until arr.length()) {
                val raw = arr.opt(i)
                val n = when (raw) {
                    is Number -> raw.toInt()
                    is String -> raw.trim().toIntOrNull() ?: -1
                    else -> -1
                }
                if (n > 0) out.add(n)
            }
            return out.distinct().sorted()
        }
        val rawStr = obj.optString("series", "").trim()
        if (rawStr.startsWith("[") && rawStr.endsWith("]")) {
            runCatching {
                val parsedArr = JSONArray(rawStr)
                for (i in 0 until parsedArr.length()) {
                    val n = parsedArr.optString(i, "").trim().toIntOrNull() ?: parsedArr.optInt(i, -1)
                    if (n > 0) out.add(n)
                }
            }
        }
        return out.distinct().sorted()
    }

    private fun parseGenres(obj: JSONObject): List<String> {
        val genresArr = obj.optJSONArray("genres")
        if (genresArr != null && genresArr.length() > 0) {
            val out = ArrayList<String>(genresArr.length())
            for (i in 0 until genresArr.length()) {
                val g = genresArr.optString(i, "").trim()
                if (g.isNotEmpty()) out.add(g)
            }
            if (out.isNotEmpty()) return out
        }
        val raw = obj.optString("genres_str", "").ifBlank { obj.optString("genre", "") }
        return raw.split(",", "/", "|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun extractDataArray(node: Any?): JSONArray = when (node) {
        is JSONArray -> node
        is JSONObject -> node.optJSONArray("data") ?: JSONArray()
        else -> JSONArray()
    }

    private fun extractChannelCmd(item: JSONObject): String {
        val directCmd = item.optString("cmd", "").trim()
        if (directCmd.isNotEmpty()) return directCmd
        val cmds = item.optJSONArray("cmds")
        if (cmds != null && cmds.length() > 0) {
            return cmds.optJSONObject(0)?.optString("url", "")?.trim().orEmpty()
        }
        return ""
    }

    private fun parseEpgObject(obj: JSONObject, fallbackChId: String): EpgProgram? {
        val chId = obj.optString("ch_id", "").ifBlank { fallbackChId }.trim()
        if (chId.isEmpty()) return null
        val startTs = obj.optLong("start_timestamp", 0L).takeIf { it > 0L }
            ?: parseTimestamp(obj.optString("time", ""))
        val endTs = obj.optLong("stop_timestamp", 0L).takeIf { it > 0L }
            ?: parseTimestamp(obj.optString("time_to", ""))
        if (startTs <= 0L || endTs <= 0L) return null
        val title = obj.optString("name", "").trim()
        if (title.isEmpty()) return null
        return EpgProgram(
            channelExternalId = chId,
            startTs = startTs,
            endTs = endTs,
            title = title,
            description = obj.optString("descr", "").trim(),
            category = obj.optString("category", "").trim()
        )
    }

    private fun parseTimestamp(raw: String): Long {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return 0L
        trimmed.toLongOrNull()?.let { return it }
        val formats = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd")
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(trimmed)
                if (parsed != null) return parsed.time / 1000L
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    internal class InMemoryCookieJar(
        normalizedMac: String,
        timezoneId: String,
        private val isAllowedOrigin: (HttpUrl) -> Boolean = { true }
    ) : CookieJar {
        private val encodedMac: String = URLEncoder.encode(normalizedMac, "UTF-8")
        private val encodedTimezone: String = URLEncoder.encode(
            timezoneId.trim().ifEmpty { TimeZone.getDefault().id },
            "UTF-8"
        )
        private val store = ConcurrentHashMap<String, ConcurrentHashMap<String, Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty() || !isAllowedOrigin(url)) return
            val hostKey = url.host.lowercase(Locale.US)
            val hostJar = store.getOrPut(hostKey) { ConcurrentHashMap() }
            val nowMs = System.currentTimeMillis()
            for (cookie in cookies) {
                if (cookie.expiresAt < nowMs) {
                    hostJar.remove(cookie.name)
                } else {
                    hostJar[cookie.name] = cookie
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            if (!isAllowedOrigin(url)) return emptyList()
            val hostKey = url.host.lowercase(Locale.US)
            val nowMs = System.currentTimeMillis()
            val merged = LinkedHashMap<String, Cookie>()

            val domain = url.host
            merged["mac"] = Cookie.Builder().name("mac").value(encodedMac).domain(domain).path("/").build()
            merged["stb_lang"] = Cookie.Builder().name("stb_lang").value("en").domain(domain).path("/").build()
            merged["timezone"] = Cookie.Builder().name("timezone").value(encodedTimezone).domain(domain).path("/").build()

            val hostJar = store[hostKey]
            if (hostJar != null) {
                for ((name, cookie) in hostJar) {
                    if (cookie.expiresAt < nowMs) {
                        hostJar.remove(name)
                    } else if (cookie.matches(url)) {
                        merged[name] = cookie
                    }
                }
            }
            return merged.values.toList()
        }

        fun cookieHeaderFor(urlString: String): String {
            val httpUrl = urlString.toHttpUrlOrNull() ?: return ""
            val cookies = loadForRequest(httpUrl)
            if (cookies.isEmpty()) return ""
            return cookies.joinToString("; ") { "${it.name}=${it.value}" }
        }
    }

    companion object {
        const val MAX_DOM_BYTES = 4 * 1024 * 1024
        private const val MAX_SINGLE_OBJECT_CHARS = 256 * 1024
        private const val DISCOVERY_TIMEOUT_SEC = 5L
        private const val EPG_BATCH_CONCURRENCY = 4

        private val FATAL_CREATE_LINK_CODES = setOf(
            "AUTH_FAILED",
            "CLOUDFLARE_BLOCKED",
            "STREAM_LIMIT",
            "RATE_LIMITED",
            "HTTP_429"
        )

        private val EXPLICIT_STREAM_ERROR_CODES = setOf(
            "NOTHING_TO_PLAY",
            "LINK_FAULT",
            "NOT_AVAILABLE",
            "INVALID_STREAM_URL",
            "CREATE_LINK_ERROR"
        )

        const val DEFAULT_MAG_USER_AGENT =
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"

        private const val MAG_IMAGE_VER =
            "ImageDescription: 0.2.18-r14-pub-250; ImageDate: Fri Jan 15 15:20:44 EET 2016; " +
                "PORTAL version: 5.5.0; API Version: JS API version: 328; STB API version: 134; " +
                "Player Engine version: 0x566"

        private fun sha1Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-1")
                .digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()
    }
}

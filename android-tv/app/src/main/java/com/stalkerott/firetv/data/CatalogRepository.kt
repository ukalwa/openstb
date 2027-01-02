package com.stalkerott.firetv.data

import android.content.Context
import com.stalkerott.firetv.model.CatalogCounts
import com.stalkerott.firetv.model.Category
import com.stalkerott.firetv.model.ChannelItem
import com.stalkerott.firetv.model.ConnectionTestResult
import com.stalkerott.firetv.model.EpgGridData
import com.stalkerott.firetv.model.FavoriteItem
import com.stalkerott.firetv.model.HomePayload
import com.stalkerott.firetv.model.MyListPayload
import com.stalkerott.firetv.model.PagedChannelsResult
import com.stalkerott.firetv.model.PagedVodResult
import com.stalkerott.firetv.model.PortalConfig
import com.stalkerott.firetv.model.PortalProfile
import com.stalkerott.firetv.model.Profile
import com.stalkerott.firetv.model.ResolvedStream
import com.stalkerott.firetv.model.SearchResults
import com.stalkerott.firetv.model.SyncState
import com.stalkerott.firetv.model.VodDetail
import com.stalkerott.firetv.model.VodItem
import com.stalkerott.firetv.model.WatchProgressItem
import com.stalkerott.firetv.ui.theme.StalkerImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class CatalogRepository private constructor(
    private val appContext: Context,
    private val prefs: AppPrefs,
    private val db: LocalDatabase
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val vodChunkMutex = Mutex()
    private val channelChunkMutex = Mutex()
    private val epgHydrationMutex = Mutex()
    private val clientLock = Any()
    private val activeSyncLock = Any()
    private val categoryRefreshes = ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    // Monotonic fence incremented whenever portal config changes to discard stale in-flight sync data
    private val configGeneration = AtomicLong(0L)
    private val syncGenerationCounter = AtomicLong(0L)

    private data class ConfigSnapshot(
        val config: PortalConfig,
        val portalId: String,
        val generation: Long
    )

    @Volatile
    private var configSnapshot: ConfigSnapshot = prefs.getPortalConfig().let { cfg ->
        ConfigSnapshot(config = cfg, portalId = cfg.portalId(), generation = 0L)
    }

    @Volatile
    private var activeSyncDeferred: Deferred<SyncState>? = null

    @Volatile
    private var activeSyncGeneration: Long = -1L

    // In-memory TTL trackers ("portalId:id" -> epoch seconds)
    private val epgFetchedAt = ConcurrentHashMap<String, Long>()
    private val seriesEpisodesFetchedAt = ConcurrentHashMap<String, Long>()

    private data class PrefetchedStreamEntry(
        val stream: ResolvedStream,
        val createdAtMs: Long,
        val generation: Long
    )

    private val prefetchedStreams = ConcurrentHashMap<String, PrefetchedStreamEntry>()
    private val inFlightPrefetches = ConcurrentHashMap<String, Deferred<ResolvedStream?>>()

    @Volatile
    private var cachedClient: StalkerClient? = null

    private val _portalConfig = MutableStateFlow(configSnapshot.config)
    val portalConfig: StateFlow<PortalConfig> = _portalConfig.asStateFlow()

    private val _portalProfiles = MutableStateFlow(prefs.getPortalProfiles())
    val portalProfiles: StateFlow<List<PortalProfile>> = _portalProfiles.asStateFlow()

    private val _activePortalProfile = MutableStateFlow(prefs.getActivePortalProfile())
    val activePortalProfile: StateFlow<PortalProfile> = _activePortalProfile.asStateFlow()

    private val _activeProfileId = MutableStateFlow(prefs.getActiveProfileId())
    val activeProfileId: StateFlow<Long> = _activeProfileId.asStateFlow()

    private val _catalogVersion = MutableStateFlow(0)
    val catalogVersion: StateFlow<Int> = _catalogVersion.asStateFlow()

    private val _favoritesVersion = MutableStateFlow(0)
    val favoritesVersion: StateFlow<Int> = _favoritesVersion.asStateFlow()

    private val _progressVersion = MutableStateFlow(0)
    val progressVersion: StateFlow<Int> = _progressVersion.asStateFlow()

    // Kept for backwards compatibility with existing screens: increments on catalog/favorites/category changes,
    // NOT on 10-second playback watch-progress ticks.
    private val _dataVersion = MutableStateFlow(0)
    val dataVersion: StateFlow<Int> = _dataVersion.asStateFlow()

    private val _epgVersion = MutableStateFlow(0)
    val epgVersion: StateFlow<Int> = _epgVersion.asStateFlow()

    // Session-scoped only: always starts locked on app launch so parental PIN never persists unlocked across restarts
    private val _adultUnlocked = MutableStateFlow(false)
    val adultUnlocked: StateFlow<Boolean> = _adultUnlocked.asStateFlow()

    private val _epgOffsetHours = MutableStateFlow(prefs.epgOffsetHours)
    val epgOffsetHours: StateFlow<Int> = _epgOffsetHours.asStateFlow()

    private val _lastLiveCategoryId = MutableStateFlow(
        prefs.getLastLiveCategoryId(_portalConfig.value.portalId())
    )
    val lastLiveCategoryId: StateFlow<String?> = _lastLiveCategoryId.asStateFlow()

    private val _syncState = MutableStateFlow(
        SyncState(
            inProgress = false,
            phase = "",
            progress = 0f,
            lastSyncAt = prefs.getLastSyncAt(),
            lastStatus = prefs.getLastSyncStatus(),
            lastError = prefs.getLastSyncError(),
            lastErrorCode = prefs.getLastSyncErrorCode(),
            counts = CatalogCounts()
        )
    )
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    init {
        ioScope.launch {
            val portalId = currentPortalId()
            if (portalId.isNotEmpty()) {
                db.migrateLegacyEmptyPortalData(portalId)
            }
            val counts = db.getCounts(portalId)
            _syncState.update { it.copy(counts = counts) }
        }
    }

    fun isConfigured(): Boolean = prefs.isConfigured()

    fun currentPortalId(): String = configSnapshot.portalId

    private fun currentEpgOffsetSec(): Long = _epgOffsetHours.value * 3600L

    fun updatePortalConfig(config: PortalConfig) {
        prefs.savePortalConfig(config)
        applyActivePortalState()
    }

    fun savePortalProfile(profile: PortalProfile, makeActive: Boolean = false): PortalProfile {
        val saved = prefs.savePortalProfile(profile, makeActive = makeActive)
        _portalProfiles.value = prefs.getPortalProfiles()
        if (makeActive || saved.id == prefs.getActivePortalProfileId()) {
            applyActivePortalState()
        } else {
            _activePortalProfile.value = prefs.getActivePortalProfile()
        }
        return saved
    }

    fun createPortalProfile(
        name: String,
        portalUrl: String = "",
        avatarColor: String = "#3B82F6",
        stbModel: String = "MAG250",
        makeActive: Boolean = true
    ): PortalProfile {
        val created = prefs.createPortalProfile(
            name = name,
            portalUrl = portalUrl,
            avatarColor = avatarColor,
            stbModel = stbModel,
            makeActive = makeActive
        )
        _portalProfiles.value = prefs.getPortalProfiles()
        if (makeActive) {
            applyActivePortalState()
        }
        return created
    }

    fun switchPortalProfile(profileId: String): Boolean {
        val switched = prefs.setActivePortalProfile(profileId) ?: return false
        _portalProfiles.value = prefs.getPortalProfiles()
        _activePortalProfile.value = switched
        applyActivePortalState()
        return true
    }

    fun deletePortalProfile(profileId: String): Boolean {
        val wasActive = prefs.getActivePortalProfileId() == profileId
        val deleted = prefs.deletePortalProfile(profileId)
        if (deleted) {
            _portalProfiles.value = prefs.getPortalProfiles()
            if (wasActive) {
                applyActivePortalState()
            } else {
                _activePortalProfile.value = prefs.getActivePortalProfile()
            }
        }
        return deleted
    }

    private fun applyActivePortalState() {
        val activeProfile = prefs.getActivePortalProfile()
        val saved = activeProfile.config
        val portalId = saved.portalId()
        val newGen = configGeneration.incrementAndGet()
        configSnapshot = ConfigSnapshot(config = saved, portalId = portalId, generation = newGen)
        if (portalId.isNotEmpty()) {
            // Re-enable get_all_channels capability check whenever portal settings change
            prefs.setAllChannelsSupported(portalId, true)
        }
        synchronized(clientLock) {
            cachedClient = null
        }
        epgFetchedAt.clear()
        seriesEpisodesFetchedAt.clear()
        clearPlaybackPrefetchCache()
        _portalProfiles.value = prefs.getPortalProfiles()
        _activePortalProfile.value = activeProfile
        _portalConfig.value = saved
        _lastLiveCategoryId.value = prefs.getLastLiveCategoryId(portalId)
        ioScope.launch {
            if (portalId.isNotEmpty()) {
                db.migrateLegacyEmptyPortalData(portalId)
            }
            val counts = db.getCounts(portalId)
            _syncState.update {
                it.copy(
                    inProgress = false,
                    phase = "",
                    progress = 0f,
                    lastStatus = if (counts.channels > 0 || counts.movies > 0 || counts.series > 0) "completed" else "idle",
                    lastError = null,
                    lastErrorCode = null,
                    counts = counts
                )
            }
            bumpCatalogVersion()
            bumpFavoritesVersion()
            bumpProgressVersion()
            bumpEpgVersion()
        }
    }

    private fun getOrCreateClient(config: PortalConfig = _portalConfig.value): StalkerClient {
        synchronized(clientLock) {
            val current = cachedClient
            if (current != null && current.config == config) {
                return current
            }
            val portalId = config.portalId()
            val persistedEndpoint = prefs.getResolvedEndpoint(portalId).orEmpty()
            val created = StalkerClient(
                config = config,
                initialResolvedEndpoint = persistedEndpoint
            )
            if (config == _portalConfig.value) {
                cachedClient = created
            }
            return created
        }
    }

    suspend fun testConnection(config: PortalConfig = _portalConfig.value): ConnectionTestResult =
        withContext(Dispatchers.IO) {
            val portalId = config.portalId()
            val client = StalkerClient(
                config = config,
                initialResolvedEndpoint = prefs.getResolvedEndpoint(portalId).orEmpty()
            )
            val result = client.testConnection()
            if (result.ok && result.endpoint.isNotBlank() && portalId.isNotEmpty()) {
                prefs.setResolvedEndpoint(portalId, result.endpoint)
            }
            result
        }

    /**
     * Starts (or joins) the shared catalog sync running in the repository's own ioScope so
     * navigating away from a screen never cancels an in-flight sync.
     */
    fun triggerSync(): Deferred<SyncState> {
        val currentGen = configSnapshot.generation
        synchronized(activeSyncLock) {
            val existing = activeSyncDeferred
            if (existing != null && existing.isActive) {
                if (activeSyncGeneration == currentGen) {
                    return existing
                }
                // Portal config changed while an obsolete sync was running; supersede it
                existing.cancel()
            }
            activeSyncGeneration = currentGen
            val created = ioScope.async {
                try {
                    runSyncCatalogInternal()
                } finally {
                    synchronized(activeSyncLock) {
                        if (activeSyncDeferred?.isCompleted == true) {
                            activeSyncDeferred = null
                        }
                    }
                }
            }
            activeSyncDeferred = created
            return created
        }
    }

    /**
     * Memory-safe, non-wiping chunked catalog sync engineered for 192 MB Fire TV Stick heaps:
     * 1. Authenticate (handshake + get_profile) and persist redirect-pinned endpoint.
     * 2. Fetch & upsert lightweight category headers with monotonic sync_gen; prune stale rows
     *    only for sections that succeeded cleanly.
     * 3. Stream Live TV channels in 200-row chunks (with sync_gen); prune stale channels ONLY if
     *    get_all_channels completed cleanly. If a portal rejects get_all_channels, mark
     *    allChannelsSupported=false and fall back to lazy per-genre channel loading.
     * 4. Hydrate EPG strictly lazily via getShortEpgBatch (concurrency=4) — NO bulk get_epg_info.
     * 5. Fetch initial safe chunk (3 pages ~= 42 items) of Movies and Series.
     * 6. Fence all writes and final publication against configGeneration so mid-sync portal switches
     *    discard stale responses safely.
     */
    suspend fun syncCatalog(): SyncState =
        triggerSync().await()

    fun refreshCategoryInBackground(kind: String, categoryExternalId: String?) {
        val snapshot = configSnapshot
        if (!snapshot.config.isConfigured) return
        val categoryId = categoryExternalId?.takeIf { it.isNotBlank() } ?: "*"
        val key = "${snapshot.generation}:$kind:$categoryId"
        synchronized(categoryRefreshes) {
            if (categoryRefreshes[key]?.isActive == true) return
            categoryRefreshes[key] = ioScope.launch {
                try {
                    val mutex = if (kind == "live") channelChunkMutex else vodChunkMutex
                    mutex.withLock {
                        val remoteId = if (kind == "series" && categoryId == "*" &&
                            prefs.isSeriesUsesVod(snapshot.portalId)
                        ) resolveInitialSeriesCategoryId(snapshot.portalId) else categoryId
                        val previous = db.getCategorySyncState(kind, remoteId, snapshot.portalId)
                        val client = getOrCreateClient(snapshot.config)
                        val nextPage: Int
                        val total: Int
                        val hasMore: Boolean
                        if (kind == "live") {
                            val chunk = client.getChannelsPageChunk(remoteId, 1, SAFE_CHUNK_PAGES)
                            if (configSnapshot.generation != snapshot.generation) return@withLock
                            db.upsertChannelsChunk(chunk.items, portalId = snapshot.portalId)
                            nextPage = chunk.nextPage
                            total = chunk.totalItems
                            hasMore = chunk.hasMore
                        } else {
                            val chunk = client.getVodPageChunk(
                                kind = kind,
                                categoryId = remoteId,
                                startPage = 1,
                                pagesToFetch = SAFE_CHUNK_PAGES,
                                stalkerTypeOverride = if (kind == "series" && prefs.isSeriesUsesVod(snapshot.portalId)) "vod" else null
                            )
                            if (configSnapshot.generation != snapshot.generation) return@withLock
                            db.upsertVodChunk(chunk.items, portalId = snapshot.portalId)
                            nextPage = chunk.nextPage
                            total = chunk.totalItems
                            hasMore = chunk.hasMore
                        }
                        db.saveCategorySyncState(
                            kind = kind,
                            categoryExternalId = remoteId,
                            nextPage = maxOf(nextPage, previous?.nextPage ?: 1),
                            totalItems = total,
                            hasMore = hasMore && (previous == null || previous.hasMore || total > previous.totalItems),
                            lastSyncedAt = nowSec(),
                            portalId = snapshot.portalId
                        )
                        _syncState.update { it.copy(counts = db.getCounts(snapshot.portalId)) }
                        bumpCatalogVersion()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DiagnosticsLog.record("SYNC-CATEGORY", "sync", e.message ?: e.javaClass.simpleName)
                } finally {
                    synchronized(categoryRefreshes) { categoryRefreshes.remove(key) }
                }
            }
        }
    }

    private suspend fun runSyncCatalogInternal(): SyncState =
        syncMutex.withLock {
            val snapshot = configSnapshot
            val capturedGen = snapshot.generation
            val config = snapshot.config
            val portalId = snapshot.portalId

            fun isStaleConfig(): Boolean = configSnapshot.generation != capturedGen

            if (!config.isConfigured) {
                val errMsg = "Add your portal details in Settings to get started."
                if (!isStaleConfig()) {
                    prefs.saveSyncResult(null, "error", errMsg, "STK-CONFIG")
                    val failed = _syncState.value.copy(
                        inProgress = false,
                        phase = "",
                        progress = 0f,
                        lastStatus = "error",
                        lastError = errMsg,
                        lastErrorCode = "STK-CONFIG"
                    )
                    _syncState.value = failed
                    return@withLock failed
                }
                return@withLock _syncState.value
            }

            val syncGen = nextSyncGeneration()
            val sectionErrors = ArrayList<String>()

            updateSyncProgressIfCurrent(capturedGen, "Connecting to portal…", 0.06f)
            try {
                val client = getOrCreateClient(config)
                client.authenticate()
                if (isStaleConfig()) return@withLock _syncState.value
                if (client.resolvedEndpoint.isNotBlank() && portalId.isNotEmpty()) {
                    prefs.setResolvedEndpoint(portalId, client.resolvedEndpoint)
                }

                // 1. Categories (non-wiping sync_gen per kind)
                updateSyncProgressIfCurrent(capturedGen, "Loading categories…", 0.16f)
                val liveCategories = runSection("Live categories", sectionErrors) {
                    client.getItvGenres()
                }
                if (isStaleConfig()) return@withLock _syncState.value
                if (liveCategories != null) {
                    if (liveCategories.isNotEmpty()) {
                        db.upsertCategories(liveCategories, portalId = portalId, syncGen = syncGen)
                        db.pruneStaleCategories(portalId = portalId, kind = "live", minSyncGen = syncGen)
                    }
                }

                val movieCategories = runSection("Movie categories", sectionErrors) {
                    client.getVodCategories()
                }
                if (isStaleConfig()) return@withLock _syncState.value

                val seriesCategories = runSection("Series categories", sectionErrors) {
                    client.getSeriesCategories()
                }
                if (isStaleConfig()) return@withLock _syncState.value

                val seriesUsesVod = seriesCategories != null &&
                    seriesCategories.isEmpty() &&
                    !movieCategories.isNullOrEmpty()
                if (seriesCategories != null) {
                    prefs.setSeriesUsesVod(portalId, seriesUsesVod)
                }

                val effectiveMovieCategories: List<Category>?
                val effectiveSeriesCategories: List<Category>?
                if (seriesUsesVod && movieCategories != null) {
                    effectiveMovieCategories = movieCategories.filter { cat ->
                        !StalkerParsers.isSeriesCategoryTitle(cat.title, cat.alias) ||
                            StalkerParsers.isMixedMovieSeriesCategoryTitle(cat.title, cat.alias)
                    }
                    effectiveSeriesCategories = movieCategories
                        .filter { cat -> StalkerParsers.isSeriesCategoryTitle(cat.title, cat.alias) }
                        .map { cat -> cat.copy(kind = "series") }
                } else {
                    effectiveMovieCategories = movieCategories
                    effectiveSeriesCategories = seriesCategories
                }

                if (effectiveMovieCategories != null && effectiveMovieCategories.isNotEmpty()) {
                    db.upsertCategories(effectiveMovieCategories, portalId = portalId, syncGen = syncGen)
                    db.pruneStaleCategories(portalId = portalId, kind = "movie", minSyncGen = syncGen)
                }
                if (effectiveSeriesCategories != null && effectiveSeriesCategories.isNotEmpty()) {
                    db.upsertCategories(effectiveSeriesCategories, portalId = portalId, syncGen = syncGen)
                    db.pruneStaleCategories(portalId = portalId, kind = "series", minSyncGen = syncGen)
                }

                // 2. Live TV channels (streaming with non-wiping sync_gen + per-portal capability flag)
                updateSyncProgressIfCurrent(capturedGen, "Loading Live TV channels…", 0.34f)
                var allChannelsSupported = prefs.isAllChannelsSupported(portalId)
                var usedPerGenreFallback = false

                if (allChannelsSupported) {
                    val streamResult = try {
                        client.getChannelsStreamed(chunkSize = CHANNEL_STREAM_CHUNK) { chunk ->
                            if (!isStaleConfig()) {
                                db.upsertChannelsChunk(chunk, portalId = portalId, syncGen = syncGen)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: StalkerException) {
                        if (e.code == "AUTH_FAILED" || e.code == "CLOUDFLARE_BLOCKED") {
                            throw e
                        }
                        sectionErrors.add("Live channels: ${e.message ?: e.code ?: "failed"}")
                        null
                    } catch (e: Exception) {
                        sectionErrors.add("Live channels: ${e.message ?: e.javaClass.simpleName}")
                        null
                    }

                    if (isStaleConfig()) return@withLock _syncState.value

                    if (streamResult != null) {
                        if (streamResult.completed && streamResult.emitted > 0) {
                            // Stream completed cleanly -> safe to prune removed channels
                            db.pruneStaleChannels(portalId = portalId, minSyncGen = syncGen)
                        } else if (streamResult.emitted == 0 && (
                            (streamResult.completed && streamResult.skipped == 0) ||
                                (!streamResult.completed && isAllChannelsUnsupportedError(streamResult.errorCode))
                            )
                        ) {
                            // Portal definitively does not support get_all_channels -> remember capability & use lazy per-genre
                            prefs.setAllChannelsSupported(portalId, false)
                            allChannelsSupported = false
                            usedPerGenreFallback = true
                        } else if (!streamResult.completed) {
                            // Mid-stream disconnect/transient error -> keep partial rows, NEVER prune existing valid rows!
                            sectionErrors.add(
                                "Live channels incomplete (${streamResult.emitted} received): " +
                                    (streamResult.error ?: streamResult.errorCode ?: "stream interrupted")
                            )
                        }
                    }
                } else {
                    usedPerGenreFallback = true
                }

                if (usedPerGenreFallback && !isStaleConfig()) {
                    val fallbackGenreId = resolveInitialLiveGenreId(portalId, liveCategories.orEmpty())
                    val chunk = runSection("Live channels ($fallbackGenreId)", sectionErrors) {
                        client.getChannelsPageChunk(
                            categoryId = fallbackGenreId,
                            startPage = 1,
                            pagesToFetch = SAFE_CHUNK_PAGES
                        )
                    }
                    if (isStaleConfig()) return@withLock _syncState.value
                    if (chunk != null) {
                        if (chunk.items.isNotEmpty()) {
                            db.upsertChannelsChunk(chunk.items, portalId = portalId, syncGen = syncGen)
                        }
                        db.saveCategorySyncState(
                            kind = "live",
                            categoryExternalId = fallbackGenreId,
                            nextPage = chunk.nextPage,
                            totalItems = maxOf(chunk.totalItems, chunk.items.size),
                            hasMore = chunk.hasMore,
                            lastSyncedAt = nowSec(),
                            portalId = portalId
                        )
                    }
                }

                if (isStaleConfig()) return@withLock _syncState.value

                // 3. Strictly lazy EPG via getShortEpgBatch (concurrency = 4); NO bulk get_epg_info!
                updateSyncProgressIfCurrent(capturedGen, "Loading TV guide…", 0.52f)
                val epgTargetIds = db.getEpgTargetChannelIds(
                    profileId = _activeProfileId.value,
                    categoryExternalId = null,
                    limit = EPG_CHANNEL_BATCH,
                    portalId = portalId,
                    includeAdult = _adultUnlocked.value
                )
                val now = nowSec()
                if (epgTargetIds.isNotEmpty()) {
                    val epgPrograms = safeCall {
                        client.getShortEpgBatch(channelIds = epgTargetIds, size = 10)
                    }.orEmpty()
                    if (isStaleConfig()) return@withLock _syncState.value
                    db.upsertEpgChunk(epgPrograms, pruneBeforeTs = now - 3600L, portalId = portalId)
                    epgTargetIds.forEach { epgFetchedAt[epgKey(portalId, it)] = now }
                } else {
                    db.upsertEpgChunk(emptyList(), pruneBeforeTs = now - 3600L, portalId = portalId)
                }

                // 4. Initial Movies chunk
                updateSyncProgressIfCurrent(capturedGen, "Loading Movies…", 0.68f)
                val movieChunk = runSection("Movies", sectionErrors) {
                    client.getVodPageChunk(
                        kind = "movie",
                        categoryId = "*",
                        startPage = 1,
                        pagesToFetch = SAFE_CHUNK_PAGES
                    )
                }
                if (isStaleConfig()) return@withLock _syncState.value
                if (movieChunk != null) {
                    if (movieChunk.items.isNotEmpty()) {
                        db.upsertVodChunk(movieChunk.items, portalId = portalId, syncGen = syncGen)
                    }
                    val existingMovieState = db.getCategorySyncState("movie", "*", portalId)
                    db.saveCategorySyncState(
                        kind = "movie",
                        categoryExternalId = "*",
                        nextPage = maxOf(existingMovieState?.nextPage ?: 1, movieChunk.nextPage),
                        totalItems = maxOf(movieChunk.totalItems, existingMovieState?.totalItems ?: 0),
                        hasMore = (existingMovieState?.hasMore == true) || movieChunk.hasMore,
                        lastSyncedAt = nowSec(),
                        portalId = portalId
                    )
                }

                // 5. Initial Series chunk
                updateSyncProgressIfCurrent(capturedGen, "Loading Series…", 0.82f)
                val initialSeriesCatId = if (seriesUsesVod) {
                    resolveInitialSeriesCategoryId(portalId, effectiveSeriesCategories.orEmpty())
                } else {
                    "*"
                }
                val seriesChunk = runSection("Series", sectionErrors) {
                    client.getVodPageChunk(
                        kind = "series",
                        categoryId = initialSeriesCatId,
                        startPage = 1,
                        pagesToFetch = SAFE_CHUNK_PAGES,
                        stalkerTypeOverride = if (seriesUsesVod) "vod" else null
                    )
                }
                if (isStaleConfig()) return@withLock _syncState.value
                if (seriesChunk != null) {
                    if (seriesChunk.items.isNotEmpty()) {
                        db.upsertVodChunk(seriesChunk.items, portalId = portalId, syncGen = syncGen)
                    }
                    val existingSeriesState = db.getCategorySyncState("series", initialSeriesCatId, portalId)
                    db.saveCategorySyncState(
                        kind = "series",
                        categoryExternalId = initialSeriesCatId,
                        nextPage = maxOf(existingSeriesState?.nextPage ?: 1, seriesChunk.nextPage),
                        totalItems = maxOf(seriesChunk.totalItems, existingSeriesState?.totalItems ?: 0),
                        hasMore = (existingSeriesState?.hasMore == true) || seriesChunk.hasMore,
                        lastSyncedAt = nowSec(),
                        portalId = portalId
                    )
                }

                if (isStaleConfig()) return@withLock _syncState.value

                val evicted = db.enforceFifoCacheLimits(portalId = portalId)
                if (evicted > 0) {
                    DiagnosticsLog.record("CACHE-FIFO", "cache", "Pruned $evicted expired/oldest cache rows")
                }

                val finishedAt = nowSec()
                val counts = db.getCounts(portalId)
                val status = if (sectionErrors.isEmpty()) "completed" else "partial"
                val summaryError = sectionErrors.takeIf { it.isNotEmpty() }?.joinToString("; ")
                val partialCode = if (status == "partial") "SYNC-PARTIAL" else null
                prefs.saveSyncResult(finishedAt, status, summaryError, partialCode)
                if (status == "partial") {
                    DiagnosticsLog.record("SYNC-PARTIAL", "sync", summaryError.orEmpty())
                } else {
                    DiagnosticsLog.record(
                        "SYNC-OK",
                        "sync",
                        "Synced ${counts.channels}ch / ${counts.movies}m / ${counts.series}s"
                    )
                }

                val resultState = SyncState(
                    inProgress = false,
                    phase = if (status == "completed") "Sync complete" else "Sync completed with partial errors",
                    progress = 1f,
                    lastSyncAt = finishedAt,
                    lastStatus = status,
                    lastError = summaryError,
                    lastErrorCode = partialCode,
                    counts = counts
                )
                _syncState.value = resultState
                bumpCatalogVersion()
                bumpEpgVersion()
                resultState
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isStaleConfig()) return@withLock _syncState.value
                val errMsg = e.message ?: e.javaClass.simpleName
                val diagCode = if (e is StalkerException) {
                    DiagnosticsLog.mapStalkerCode(e.code, errMsg)
                } else {
                    DiagnosticsLog.mapStalkerCode(null, errMsg)
                }
                DiagnosticsLog.record(diagCode, "sync", errMsg)
                val counts = db.getCounts(portalId)
                prefs.saveSyncResult(null, "error", errMsg, diagCode)
                val failed = _syncState.value.copy(
                    inProgress = false,
                    phase = "",
                    progress = 0f,
                    lastStatus = "error",
                    lastError = errMsg,
                    lastErrorCode = diagCode,
                    counts = counts
                )
                _syncState.value = failed
                failed
            }
        }

    /**
     * Fast Page-1 + Last-Page freshness sync for a VOD/Series category:
     * Fetches page 1 (newest items) and uses Stalker's `total_items` to jump directly to `lastPage`
     * in 1 request (oldest FIFO tail) without iterating intermediate pages, then runs FIFO cap cleanup.
     */
    suspend fun syncCategoryHeadAndTail(
        kind: String,
        categoryExternalId: String = "*"
    ): Int = withContext(Dispatchers.IO) {
        val capturedGen = configGeneration.get()
        val portalId = currentPortalId()
        if (!_portalConfig.value.isConfigured) return@withContext 0
        val catKey = categoryExternalId.trim().ifEmpty { "*" }
        val seriesUsesVod = kind == "series" && prefs.isSeriesUsesVod(portalId)
        val effectiveCatKey = if (seriesUsesVod && catKey == "*") {
            resolveInitialSeriesCategoryId(portalId)
        } else {
            catKey
        }
        val stalkerTypeOverride = if (seriesUsesVod) "vod" else null
        val client = getOrCreateClient()
        var syncedCount = 0

        val page1 = client.getVodPageChunk(
            kind = kind,
            categoryId = effectiveCatKey,
            startPage = 1,
            pagesToFetch = 1,
            stalkerTypeOverride = stalkerTypeOverride
        )
        if (configGeneration.get() != capturedGen) return@withContext 0
        if (page1.items.isNotEmpty()) {
            db.upsertVodChunk(page1.items, portalId = portalId)
            syncedCount += page1.items.size
        }

        val perPage = page1.items.size.coerceIn(10, 50)
        val totalItems = page1.totalItems
        val lastPage = if (totalItems > perPage) {
            ((totalItems + perPage - 1) / perPage).coerceAtLeast(2)
        } else {
            1
        }
        if (lastPage > 1 && configGeneration.get() == capturedGen) {
            val tail = safeCall {
                client.getVodPageChunk(
                    kind = kind,
                    categoryId = effectiveCatKey,
                    startPage = lastPage,
                    pagesToFetch = 1,
                    stalkerTypeOverride = stalkerTypeOverride
                )
            }
            if (tail != null && tail.items.isNotEmpty() && configGeneration.get() == capturedGen) {
                db.upsertVodChunk(tail.items, portalId = portalId)
                syncedCount += tail.items.size
            }
        }

        if (configGeneration.get() == capturedGen) {
            val evicted = db.enforceFifoCacheLimits(portalId = portalId)
            DiagnosticsLog.record(
                "CACHE-FIFO",
                "sync",
                "Head+Tail ($kind/$catKey): p1 & p$lastPage ($syncedCount items, pruned $evicted)"
            )
            _syncState.update { it.copy(counts = db.getCounts(portalId)) }
            bumpCatalogVersion()
        }
        syncedCount
    }

    private fun resolveInitialLiveGenreId(portalId: String, liveCategories: List<Category>): String {
        val last = prefs.getLastLiveCategoryId(portalId)?.trim()?.takeIf { it.isNotEmpty() && it != "*" }
        if (last != null) return last
        val visible = db.getLiveCategories(portalId = portalId, includeAdult = _adultUnlocked.value)
        visible.firstOrNull()?.externalId?.takeIf { it.isNotBlank() }?.let { return it }
        liveCategories.firstOrNull { !it.censored || _adultUnlocked.value }?.externalId
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return "*"
    }

    private fun resolveInitialSeriesCategoryId(
        portalId: String,
        seriesCategories: List<Category> = emptyList()
    ): String {
        val last = prefs.getLastVodCategoryId(portalId, "series")?.trim()
            ?.takeIf { it.isNotEmpty() && it != "*" }
        if (last != null) return last
        val visible = db.getVodCategories(
            kind = "series",
            portalId = portalId,
            includeAdult = _adultUnlocked.value
        )
        visible.firstOrNull()?.externalId?.takeIf { it.isNotBlank() }?.let { return it }
        seriesCategories.firstOrNull { !it.censored || _adultUnlocked.value }?.externalId
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return "*"
    }

    private fun isAllChannelsUnsupportedError(errorCode: String?): Boolean =
        errorCode in ALL_CHANNELS_UNSUPPORTED_CODES

    private inline fun <T> runSection(
        sectionName: String,
        errors: MutableList<String>,
        block: () -> T
    ): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: StalkerException) {
        if (e.code == "AUTH_FAILED" || e.code == "CLOUDFLARE_BLOCKED") {
            throw e
        }
        errors.add("$sectionName: ${e.message ?: e.code ?: "failed"}")
        null
    } catch (e: Exception) {
        errors.add("$sectionName: ${e.message ?: e.javaClass.simpleName}")
        null
    }

    /**
     * Lazy, chunk-oriented VOD/Series page loader.
     * Reads SQLite first; if local items < offset + limit and the portal has more pages for this
     * category, fetches the next safe chunk (3 pages ~= 42 items), persists it incrementally, and
     * returns the requested slice.
     */
    suspend fun loadVodPage(
        kind: String,
        categoryExternalId: String? = null,
        sort: String = "popular",
        offset: Int = 0,
        limit: Int = UI_PAGE_SIZE,
        profileId: Long = _activeProfileId.value
    ): PagedVodResult = withContext(Dispatchers.IO) {
        val snapshot = configSnapshot
        val capturedGen = snapshot.generation
        val portalId = snapshot.portalId
        val includeAdult = _adultUnlocked.value
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, 1000)
        val catKey = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() } ?: "*"
        val filterCat = catKey.takeIf { it != "*" }
        val seriesUsesVod = kind == "series" && prefs.isSeriesUsesVod(portalId)
        val remoteCatKey = if (seriesUsesVod && catKey == "*") {
            resolveInitialSeriesCategoryId(portalId)
        } else {
            catKey
        }
        val stalkerTypeOverride = if (seriesUsesVod) "vod" else null
        val neededCount = safeOffset + safeLimit
        var remoteFetchFailed = false

        if (snapshot.config.isConfigured) {
            vodChunkMutex.withLock {
                var attempts = 0
                while (attempts < 2 && configSnapshot.generation == capturedGen) {
                    val localCount = db.countVodItems(kind, filterCat, portalId, includeAdult)
                    val syncState = db.getCategorySyncState(kind, remoteCatKey, portalId)
                    val now = nowSec()
                    val isStaleEmpty = safeOffset == 0 &&
                        localCount == 0 &&
                        syncState != null &&
                        (now - syncState.lastSyncedAt) >= CATEGORY_TTL_SEC

                    val shouldFetch = when {
                        syncState == null -> localCount < neededCount
                        syncState.hasMore -> localCount < neededCount
                        isStaleEmpty -> true
                        else -> false
                    }
                    if (!shouldFetch) break

                    val startPage = when {
                        syncState == null || isStaleEmpty -> 1
                        else -> syncState.nextPage.coerceAtLeast(1)
                    }

                    val chunk = try {
                        getOrCreateClient(snapshot.config).getVodPageChunk(
                            kind = kind,
                            categoryId = remoteCatKey,
                            startPage = startPage,
                            pagesToFetch = SAFE_CHUNK_PAGES,
                            sortBy = sort,
                            stalkerTypeOverride = stalkerTypeOverride
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        remoteFetchFailed = true
                        break
                    }

                    if (configSnapshot.generation != capturedGen) break

                    if (chunk.items.isNotEmpty()) {
                        db.upsertVodChunk(chunk.items, portalId = portalId)
                        _syncState.update { it.copy(counts = db.getCounts(portalId)) }
                    }
                    val updatedLocalCount = db.countVodItems(kind, filterCat, portalId, includeAdult)
                    db.saveCategorySyncState(
                        kind = kind,
                        categoryExternalId = remoteCatKey,
                        nextPage = chunk.nextPage,
                        totalItems = maxOf(chunk.totalItems, updatedLocalCount),
                        hasMore = chunk.hasMore,
                        lastSyncedAt = nowSec(),
                        portalId = portalId
                    )
                    attempts++

                    if (updatedLocalCount >= neededCount || !chunk.hasMore || chunk.items.isEmpty()) {
                        break
                    }
                }
            }
        }

        val items = db.getVodItemsPaged(
            kind = kind,
            categoryExternalId = filterCat,
            sort = sort,
            limit = safeLimit,
            offset = safeOffset,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult
        )
        val localTotal = db.countVodItems(kind, filterCat, portalId, includeAdult)
        val finalSyncState = db.getCategorySyncState(kind, remoteCatKey, portalId)
        val localHasMore = (safeOffset + items.size) < localTotal
        val remoteHasMore = !remoteFetchFailed &&
            _portalConfig.value.isConfigured &&
            (finalSyncState?.hasMore ?: (localTotal == 0))
        val totalKnown = maxOf(localTotal, finalSyncState?.totalItems ?: 0)

        PagedVodResult(
            items = items,
            hasMore = localHasMore || remoteHasMore,
            totalKnown = totalKnown
        )
    }

    /**
     * Paginated Live TV loader with automatic lazy per-genre channel fetching for portals where
     * get_all_channels is unsupported, plus throttled background EPG hydration for visible items.
     */
    suspend fun loadChannelsPage(
        categoryExternalId: String? = null,
        offset: Int = 0,
        limit: Int = CHANNEL_PAGE_SIZE,
        profileId: Long = _activeProfileId.value
    ): PagedChannelsResult = withContext(Dispatchers.IO) {
        val snapshot = configSnapshot
        val capturedGen = snapshot.generation
        val portalId = snapshot.portalId
        val includeAdult = _adultUnlocked.value
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, 500)
        val catKey = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() } ?: "*"
        val filterCat = catKey.takeIf { it != "*" }
        val neededCount = safeOffset + safeLimit
        var remoteFetchFailed = false

        if (snapshot.config.isConfigured && !prefs.isAllChannelsSupported(portalId)) {
            channelChunkMutex.withLock {
                var attempts = 0
                while (attempts < 2 && configSnapshot.generation == capturedGen) {
                    val localCount = db.countChannels(filterCat, portalId, includeAdult)
                    val syncState = db.getCategorySyncState("live", catKey, portalId)
                    val now = nowSec()
                    val isStaleEmpty = safeOffset == 0 &&
                        localCount == 0 &&
                        syncState != null &&
                        (now - syncState.lastSyncedAt) >= CATEGORY_TTL_SEC

                    val shouldFetch = when {
                        syncState == null -> localCount < neededCount
                        syncState.hasMore -> localCount < neededCount
                        isStaleEmpty -> true
                        else -> false
                    }
                    if (!shouldFetch) break

                    val startPage = when {
                        syncState == null || isStaleEmpty -> 1
                        else -> syncState.nextPage.coerceAtLeast(1)
                    }

                    val chunk = try {
                        getOrCreateClient(snapshot.config).getChannelsPageChunk(
                            categoryId = catKey,
                            startPage = startPage,
                            pagesToFetch = SAFE_CHUNK_PAGES
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        remoteFetchFailed = true
                        break
                    }

                    if (configSnapshot.generation != capturedGen) break

                    if (chunk.items.isNotEmpty()) {
                        db.upsertChannelsChunk(chunk.items, portalId = portalId)
                        _syncState.update { it.copy(counts = db.getCounts(portalId)) }
                    }
                    val updatedLocalCount = db.countChannels(filterCat, portalId, includeAdult)
                    db.saveCategorySyncState(
                        kind = "live",
                        categoryExternalId = catKey,
                        nextPage = chunk.nextPage,
                        totalItems = maxOf(chunk.totalItems, updatedLocalCount),
                        hasMore = chunk.hasMore,
                        lastSyncedAt = nowSec(),
                        portalId = portalId
                    )
                    attempts++

                    if (updatedLocalCount >= neededCount || !chunk.hasMore || chunk.items.isEmpty()) {
                        break
                    }
                }
            }
        }

        val items = db.getChannelsPaged(
            categoryExternalId = filterCat,
            limit = safeLimit,
            offset = safeOffset,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult,
            epgOffsetSec = currentEpgOffsetSec()
        )
        val localTotal = db.countChannels(filterCat, portalId, includeAdult)
        val finalSyncState = if (!prefs.isAllChannelsSupported(portalId)) {
            db.getCategorySyncState("live", catKey, portalId)
        } else {
            null
        }
        val localHasMore = (safeOffset + items.size) < localTotal
        val remoteHasMore = !remoteFetchFailed &&
            _portalConfig.value.isConfigured &&
            !prefs.isAllChannelsSupported(portalId) &&
            (finalSyncState?.hasMore ?: (localTotal == 0))
        val totalKnown = maxOf(localTotal, finalSyncState?.totalItems ?: 0)

        if (_portalConfig.value.isConfigured && items.isNotEmpty()) {
            val sliceIds = items.take(EPG_CHANNEL_BATCH).map { it.externalId }
            ioScope.launch { ensureEpgForChannels(sliceIds) }
        }

        PagedChannelsResult(
            items = items,
            hasMore = localHasMore || remoteHasMore,
            totalKnown = totalKnown
        )
    }

    /**
     * Lazily hydrates EPG for the active Live TV category (favorites & recent channels prioritized)
     * with a 30-minute per-channel TTL so scrolling never hammers the portal.
     */
    suspend fun ensureEpgForCategory(
        categoryExternalId: String? = null,
        limit: Int = EPG_CHANNEL_BATCH
    ): Int = withContext(Dispatchers.IO) {
        if (!_portalConfig.value.isConfigured) return@withContext 0
        val targetIds = db.getEpgTargetChannelIds(
            profileId = _activeProfileId.value,
            categoryExternalId = categoryExternalId,
            limit = limit.coerceIn(1, EPG_CHANNEL_BATCH),
            portalId = currentPortalId(),
            includeAdult = _adultUnlocked.value
        )
        ensureEpgForChannels(targetIds)
    }

    suspend fun ensureEpgForChannels(channelIds: List<String>): Int = withContext(Dispatchers.IO) {
        if (!_portalConfig.value.isConfigured || channelIds.isEmpty()) return@withContext 0
        val capturedGen = configGeneration.get()
        val portalId = currentPortalId()
        val now = nowSec()
        val initialStale = channelIds.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(EPG_CHANNEL_BATCH)
            .filter { id -> (now - (epgFetchedAt[epgKey(portalId, id)] ?: 0L)) >= EPG_TTL_SEC }
            .toList()
        if (initialStale.isEmpty()) return@withContext 0

        epgHydrationMutex.withLock {
            if (configGeneration.get() != capturedGen) return@withLock 0
            val lockedNow = nowSec()
            val staleIds = initialStale.filter { id ->
                (lockedNow - (epgFetchedAt[epgKey(portalId, id)] ?: 0L)) >= EPG_TTL_SEC
            }
            if (staleIds.isEmpty()) return@withLock 0

            val programs = try {
                getOrCreateClient().getShortEpgBatch(channelIds = staleIds, size = 10)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val retryAt = lockedNow - EPG_TTL_SEC + 60L
                staleIds.forEach { epgFetchedAt[epgKey(portalId, it)] = retryAt }
                return@withLock 0
            }

            if (configGeneration.get() != capturedGen) return@withLock 0
            staleIds.forEach { epgFetchedAt[epgKey(portalId, it)] = lockedNow }
            db.upsertEpgChunk(programs, pruneBeforeTs = lockedNow - 3600L, portalId = portalId)
            if (programs.isNotEmpty()) {
                // Intentionally bump epgVersion ONLY (skip db.getCounts() / _syncState churn)
                // so scrolling Live TV never triggers root navigation recompositions.
                bumpEpgVersion()
            }
            programs.size
        }
    }

    /**
     * Sends a periodic Stalker watchdog heartbeat during playback so strict Ministra portals
     * keep the active session alive.
     */
    suspend fun sendWatchdogHeartbeat(): Boolean = withContext(Dispatchers.IO) {
        if (!_portalConfig.value.isConfigured) return@withContext false
        try {
            getOrCreateClient().sendWatchdogHeartbeat()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    // ---- 150+ Group Manager + Adult PIN + EPG Shift + Last Category ----

    suspend fun getAllCategoriesForManagement(kind: String): List<Category> =
        withContext(Dispatchers.IO) {
            db.getAllCategoriesForManagement(
                kind = kind,
                portalId = currentPortalId(),
                includeAdult = _adultUnlocked.value
            )
        }

    suspend fun setCategoryHidden(kind: String, externalId: String, hidden: Boolean) =
        withContext(Dispatchers.IO) {
            db.setCategoryHidden(currentPortalId(), kind, externalId, hidden)
            bumpCatalogVersion()
        }

    suspend fun setCategoryPinned(kind: String, externalId: String, pinned: Boolean) =
        withContext(Dispatchers.IO) {
            db.setCategoryPinned(currentPortalId(), kind, externalId, pinned)
            bumpCatalogVersion()
        }

    suspend fun hideAllCategories(kind: String) = withContext(Dispatchers.IO) {
        db.hideAllCategories(currentPortalId(), kind)
        bumpCatalogVersion()
    }

    suspend fun showAllCategories(kind: String) = withContext(Dispatchers.IO) {
        db.showAllCategories(currentPortalId(), kind)
        bumpCatalogVersion()
    }

    suspend fun setVisibleCategories(kind: String, visibleIds: Set<String>) =
        withContext(Dispatchers.IO) {
            db.setVisibleCategories(currentPortalId(), kind, visibleIds)
            bumpCatalogVersion()
        }

    fun hasAdultPin(): Boolean = prefs.adultPin.isNotEmpty()

    fun setAdultPin(pin: String) {
        prefs.adultPin = pin.trim()
        if (prefs.adultPin.isEmpty()) {
            prefs.adultUnlocked = false
            _adultUnlocked.value = false
            bumpCatalogVersion()
        }
    }

    fun verifyAdultPin(pin: String): Boolean {
        val stored = prefs.adultPin
        if (stored.isEmpty()) return false
        val matched = stored == pin.trim()
        if (matched) {
            // Session-only unlock: intentionally kept in-memory so app restarts re-lock adult content
            _adultUnlocked.value = true
            bumpCatalogVersion()
        }
        return matched
    }

    fun lockAdultContent() {
        prefs.adultUnlocked = false
        _adultUnlocked.value = false
        bumpCatalogVersion()
    }

    fun getEpgOffsetHours(): Int = _epgOffsetHours.value

    fun setEpgOffsetHours(hours: Int) {
        val clamped = hours.coerceIn(-12, 12)
        prefs.epgOffsetHours = clamped
        _epgOffsetHours.value = clamped
        bumpEpgVersion()
    }

    fun getLastLiveCategoryId(): String? = _lastLiveCategoryId.value

    fun setLastLiveCategoryId(categoryId: String?) {
        val portalId = currentPortalId()
        val clean = categoryId?.trim()?.takeIf { it.isNotEmpty() }
        prefs.setLastLiveCategoryId(portalId, clean)
        _lastLiveCategoryId.value = clean
    }

    fun getLastNavDestination(): String? = prefs.lastNavDestination

    fun setLastNavDestination(destination: String?) {
        prefs.lastNavDestination = destination
    }

    fun getLastVodCategoryId(kind: String): String? =
        prefs.getLastVodCategoryId(currentPortalId(), kind)

    fun setLastVodCategoryId(kind: String, categoryId: String?) {
        prefs.setLastVodCategoryId(currentPortalId(), kind, categoryId)
    }

    fun recordPlayedChannel(channelExternalId: String) {
        prefs.recordPlayedChannel(currentPortalId(), channelExternalId)
    }

    fun getPreviousPlayedChannelId(): String? =
        prefs.getPreviousPlayedChannelId(currentPortalId())

    fun getRecentSearches(): List<String> = prefs.getRecentSearches()

    fun addRecentSearch(query: String) = prefs.addRecentSearch(query)

    fun clearRecentSearches() = prefs.clearRecentSearches()

    /**
     * Instant local per-kind FTS4 search (optionally scoped to a single Video Club / Live category),
     * followed by bounded Stalker remote catalog search (max 2 pages ~= 28 items per requested VOD kind)
     * for queries >= 3 chars.
     */
    suspend fun searchWithRemoteFallback(
        query: String,
        includeRemote: Boolean = true,
        profileId: Long = _activeProfileId.value,
        kinds: Set<String> = setOf("live", "movie", "series"),
        categoryExternalId: String? = null
    ): SearchResults = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext SearchResults(
                query = "",
                elapsedMs = 0L,
                live = emptyList(),
                movies = emptyList(),
                series = emptyList()
            )
        }

        val capturedGen = configGeneration.get()
        val portalId = currentPortalId()
        val includeAdult = _adultUnlocked.value
        val epgOffsetSec = currentEpgOffsetSec()
        val safeCategory = categoryExternalId?.trim()?.takeIf { it.isNotEmpty() && it != "*" }

        val local = db.search(
            query = trimmed,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult,
            epgOffsetSec = epgOffsetSec,
            kinds = kinds,
            categoryExternalId = safeCategory
        )
        if (!includeRemote || trimmed.length < 3 || !_portalConfig.value.isConfigured) {
            return@withContext local
        }

        val searchMovie = "movie" in kinds
        val searchSeries = "series" in kinds
        if (!searchMovie && !searchSeries) {
            return@withContext local
        }

        val client = getOrCreateClient()
        val remoteCategory = safeCategory ?: "*"
        val seriesUsesVod = prefs.isSeriesUsesVod(portalId)
        val (remoteMovies, remoteSeries) = if (seriesUsesVod) {
            val queryKind = if (searchSeries && !searchMovie) "series" else "movie"
            val combined = safeCall("search-vod") {
                client.searchRemoteCatalog(
                    kind = queryKind,
                    query = trimmed,
                    categoryId = remoteCategory,
                    maxPages = 2,
                    stalkerTypeOverride = "vod"
                )
            }.orEmpty()
            combined to emptyList()
        } else {
            coroutineScope {
                val moviesDeferred = if (searchMovie) {
                    async(Dispatchers.IO) {
                        safeCall("search-movie") {
                            client.searchRemoteCatalog("movie", trimmed, categoryId = remoteCategory, maxPages = 2)
                        }.orEmpty()
                    }
                } else {
                    null
                }
                val seriesDeferred = if (searchSeries) {
                    async(Dispatchers.IO) {
                        safeCall("search-series") {
                            client.searchRemoteCatalog("series", trimmed, categoryId = remoteCategory, maxPages = 2)
                        }.orEmpty()
                    }
                } else {
                    null
                }
                (moviesDeferred?.await().orEmpty()) to (seriesDeferred?.await().orEmpty())
            }
        }

        if (configGeneration.get() != capturedGen) return@withContext local

        val remoteAll = remoteMovies + remoteSeries
        if (remoteAll.isEmpty()) return@withContext local

        db.upsertVodChunk(remoteAll, portalId = portalId)

        // Return strictly from db.search so hidden categories, category-level censorship,
        // category scoping, and embedded VOD series filters are always enforced uniformly.
        db.search(
            query = trimmed,
            profileId = profileId,
            portalId = portalId,
            includeAdult = includeAdult,
            epgOffsetSec = epgOffsetSec,
            kinds = kinds,
            categoryExternalId = safeCategory
        )
    }

    /**
     * Clears cached SQLite catalog metadata and Coil disk+memory image caches while preserving
     * portal config, profiles, favorites, watch progress, and category_prefs.
     */
    suspend fun clearMetadataCache() = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val portalId = currentPortalId()
            db.clearMetadataCache(portalId.takeIf { it.isNotEmpty() })
            if (portalId.isNotEmpty()) {
                prefs.setAllChannelsSupported(portalId, true)
                prefs.setSeriesUsesVod(portalId, false)
            }
            epgFetchedAt.clear()
            seriesEpisodesFetchedAt.clear()
            clearPlaybackPrefetchCache()
            StalkerImageLoader.clearImageCache(appContext)
            val counts = db.getCounts(portalId)
            _syncState.update {
                it.copy(
                    counts = counts,
                    phase = "Cache cleared",
                    lastError = null,
                    lastErrorCode = null
                )
            }
            bumpCatalogVersion()
            bumpEpgVersion()
        }
    }

    private fun prefetchKey(
        portalId: String,
        profileId: Long,
        itemType: String,
        externalId: String,
        cmdOverride: String?,
        episodeNum: Int?
    ): String = "$portalId:$profileId:${itemType.lowercase(Locale.US)}:${externalId.trim()}:${episodeNum ?: -1}:${cmdOverride.orEmpty().trim()}"

    private fun clearPlaybackPrefetchCache() {
        prefetchedStreams.clear()
        val entries = inFlightPrefetches.entries.toList()
        inFlightPrefetches.clear()
        for ((_, deferred) in entries) {
            deferred.cancel()
        }
    }

    private fun trimPrefetchCache() {
        val now = System.currentTimeMillis()
        for ((k, v) in prefetchedStreams.entries) {
            if (now - v.createdAtMs > PLAYBACK_PREFETCH_TTL_MS) {
                prefetchedStreams.remove(k, v)
            }
        }
        while (prefetchedStreams.size > MAX_PREFETCHED_STREAMS) {
            val oldest = prefetchedStreams.entries.minByOrNull { it.value.createdAtMs } ?: break
            prefetchedStreams.remove(oldest.key, oldest.value)
        }
    }

    /**
     * Speculatively resolves a movie/episode playback link while the user reads details on
     * DetailScreen so pressing Play starts immediately. `create_link` only mints a tokenized URL
     * without opening a media socket, keeping 1-connection portal limits safe.
     */
    fun prefetchPlayback(
        itemType: String,
        externalId: String,
        cmdOverride: String? = null,
        episodeNum: Int? = null
    ) {
        val snapshot = configSnapshot
        if (!snapshot.config.isConfigured) return
        val normalizedType = itemType.lowercase(Locale.US)
        if (normalizedType != "movie" && normalizedType != "episode") return
        if (externalId.isBlank() && cmdOverride.isNullOrBlank()) return

        val profileId = _activeProfileId.value
        val key = prefetchKey(
            portalId = snapshot.portalId,
            profileId = profileId,
            itemType = normalizedType,
            externalId = externalId,
            cmdOverride = cmdOverride,
            episodeNum = episodeNum
        )

        val now = System.currentTimeMillis()
        val cached = prefetchedStreams[key]
        if (cached != null &&
            cached.generation == snapshot.generation &&
            (now - cached.createdAtMs) <= PLAYBACK_PREFETCH_TTL_MS
        ) {
            return
        }
        if (inFlightPrefetches[key]?.isActive == true) {
            return
        }

        val deferred = ioScope.async(start = CoroutineStart.LAZY) {
            try {
                val resolved = resolvePlaybackUncached(
                    itemType = normalizedType,
                    externalId = externalId,
                    cmdOverride = cmdOverride,
                    episodeNum = episodeNum,
                    profileId = profileId
                )
                if (configGeneration.get() == snapshot.generation) {
                    prefetchedStreams[key] = PrefetchedStreamEntry(
                        stream = resolved,
                        createdAtMs = System.currentTimeMillis(),
                        generation = snapshot.generation
                    )
                    trimPrefetchCache()
                    resolved
                } else {
                    null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
        deferred.invokeOnCompletion {
            inFlightPrefetches.remove(key, deferred)
        }
        val existing = inFlightPrefetches.putIfAbsent(key, deferred)
        if (existing != null) {
            deferred.cancel()
            return
        }
        deferred.start()
    }

    suspend fun resolvePlayback(
        itemType: String,
        externalId: String,
        cmdOverride: String? = null,
        episodeNum: Int? = null,
        bypassPrefetch: Boolean = false
    ): ResolvedStream = withContext(Dispatchers.IO) {
        val snapshot = configSnapshot
        val profileId = _activeProfileId.value
        val normalizedType = itemType.lowercase(Locale.US)
        val key = prefetchKey(
            portalId = snapshot.portalId,
            profileId = profileId,
            itemType = normalizedType,
            externalId = externalId,
            cmdOverride = cmdOverride,
            episodeNum = episodeNum
        )

        if (bypassPrefetch) {
            prefetchedStreams.remove(key)
        } else {
            val cached = prefetchedStreams.remove(key)
            if (cached != null &&
                cached.generation == snapshot.generation &&
                (System.currentTimeMillis() - cached.createdAtMs) <= PLAYBACK_PREFETCH_TTL_MS
            ) {
                return@withContext cached.stream
            }
            val inFlight = inFlightPrefetches[key]
            if (inFlight != null) {
                val awaited = try {
                    inFlight.await()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                prefetchedStreams.remove(key)
                if (awaited != null && configGeneration.get() == snapshot.generation) {
                    return@withContext awaited
                }
            }
        }

        resolvePlaybackUncached(
            itemType = normalizedType,
            externalId = externalId,
            cmdOverride = cmdOverride,
            episodeNum = episodeNum,
            profileId = profileId
        )
    }

    private suspend fun resolvePlaybackUncached(
        itemType: String,
        externalId: String,
        cmdOverride: String? = null,
        episodeNum: Int? = null,
        profileId: Long = _activeProfileId.value
    ): ResolvedStream {
        val portalId = currentPortalId()
        val normalizedType = itemType.lowercase(Locale.US)
        val client = getOrCreateClient()

        var title = ""
        var subtitle = ""
        var poster = ""
        var seriesExternalId = ""
        var categoryExternalId = ""
        var resolvedSeasonNum: Int? = null
        var resolvedSeasonId = ""
        var resolvedEpNum: Int? = episodeNum
        var resolvedSourceType = ""
        var resolvedContentKey = ""
        var fallbackTitleContentKey = ""
        var resolvedTmdbId: Int? = null
        var rawCmd = cmdOverride?.trim().orEmpty()

        when (normalizedType) {
            "live" -> {
                val ch = db.getChannelById(
                    externalId = externalId,
                    profileId = profileId,
                    portalId = portalId,
                    epgOffsetSec = currentEpgOffsetSec()
                )
                if (ch != null) {
                    title = ch.name
                    subtitle = ch.nowPlaying?.title?.ifBlank { ch.categoryTitle } ?: ch.categoryTitle
                    poster = ch.logo
                    categoryExternalId = ch.categoryExternalId
                    if (rawCmd.isBlank()) rawCmd = ch.cmd
                }
            }
            "movie" -> {
                val movie = db.getVodItemById("movie", externalId, profileId, portalId)
                if (movie != null) {
                    title = movie.cleanTitle.ifBlank { movie.title }
                    subtitle = listOfNotNull(
                        movie.year?.toString(),
                        movie.genres.take(2).joinToString(" • ").takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                    poster = movie.poster
                    categoryExternalId = movie.categoryExternalId
                    resolvedSourceType = movie.sourceType
                    resolvedTmdbId = movie.tmdbId
                    resolvedContentKey = TitleCleaner.buildContentKey(
                        itemType = "movie",
                        cleanTitle = title,
                        year = movie.year,
                        tmdbId = movie.tmdbId
                    )
                    fallbackTitleContentKey = TitleCleaner.buildTitleContentKey(
                        itemType = "movie",
                        cleanTitle = title,
                        year = movie.year
                    )
                    if (rawCmd.isBlank()) rawCmd = movie.cmd
                }
            }
            "episode" -> {
                val ep = db.getEpisodeById(externalId, profileId, portalId)
                if (ep != null) {
                    seriesExternalId = ep.seriesExternalId
                    resolvedSeasonNum = ep.seasonNum
                    resolvedSeasonId = ep.seasonId
                    resolvedEpNum = resolvedEpNum ?: ep.episodeNum
                    val series = db.getVodItemById("series", ep.seriesExternalId, profileId, portalId)
                    val seriesName = series?.cleanTitle?.ifBlank { series.title }.orEmpty()
                    title = if (seriesName.isNotBlank()) {
                        "$seriesName • S${ep.seasonNum}E${ep.episodeNum}"
                    } else {
                        ep.title
                    }
                    subtitle = ep.title
                    poster = ep.stillUrl.ifBlank { series?.poster.orEmpty() }
                    categoryExternalId = series?.categoryExternalId.orEmpty()
                    resolvedSourceType = ep.sourceType.ifBlank { series?.sourceType.orEmpty() }
                    resolvedContentKey = TitleCleaner.buildContentKey(
                        itemType = "episode",
                        cleanTitle = ep.title,
                        seriesTitle = seriesName,
                        seasonNum = ep.seasonNum,
                        episodeNum = ep.episodeNum
                    )
                    if (rawCmd.isBlank()) rawCmd = ep.cmd.ifBlank { series?.cmd.orEmpty() }
                }
            }
        }

        val savedProgress = if (normalizedType != "live") {
            db.getProgressForItem(
                profileId = profileId,
                itemType = normalizedType,
                externalId = externalId,
                portalId = portalId,
                contentKey = resolvedContentKey,
                tmdbId = resolvedTmdbId,
                fallbackContentKey = fallbackTitleContentKey
            )
        } else {
            null
        }
        val resumeSec = if (savedProgress != null && !savedProgress.completed) {
            savedProgress.positionSec
        } else {
            0L
        }

        val streamUrl = client.createLink(
            stalkerType = normalizedType,
            cmd = rawCmd,
            episodeNum = resolvedEpNum,
            externalId = externalId,
            sourceType = resolvedSourceType,
            seriesExternalId = seriesExternalId,
            seasonId = resolvedSeasonId
        )
        if (client.resolvedEndpoint.isNotBlank() && portalId.isNotEmpty()) {
            prefs.setResolvedEndpoint(portalId, client.resolvedEndpoint)
        }

        return ResolvedStream(
            streamUrl = streamUrl,
            headers = client.playbackHeadersForUrl(streamUrl),
            title = title.ifBlank { externalId },
            subtitle = subtitle,
            itemType = normalizedType,
            externalId = externalId,
            seriesExternalId = seriesExternalId,
            seasonNum = resolvedSeasonNum,
            episodeNum = resolvedEpNum,
            poster = poster,
            resumePositionSec = resumeSec,
            categoryExternalId = categoryExternalId
        )
    }

    suspend fun getHomePayload(profileId: Long = _activeProfileId.value): HomePayload =
        withContext(Dispatchers.IO) {
            db.getHomePayload(
                profileId = profileId,
                portalId = currentPortalId(),
                includeAdult = _adultUnlocked.value,
                epgOffsetSec = currentEpgOffsetSec()
            )
        }

    suspend fun getLiveCategories(): List<Category> =
        withContext(Dispatchers.IO) {
            db.getLiveCategories(
                portalId = currentPortalId(),
                includeAdult = _adultUnlocked.value
            )
        }

    suspend fun getChannels(
        categoryExternalId: String? = null,
        profileId: Long = _activeProfileId.value
    ): List<ChannelItem> = withContext(Dispatchers.IO) {
        db.getChannels(
            categoryExternalId = categoryExternalId,
            profileId = profileId,
            portalId = currentPortalId(),
            includeAdult = _adultUnlocked.value,
            epgOffsetSec = currentEpgOffsetSec()
        )
    }

    suspend fun getChannelById(
        externalId: String,
        profileId: Long = _activeProfileId.value
    ): ChannelItem? = withContext(Dispatchers.IO) {
        db.getChannelById(
            externalId = externalId,
            profileId = profileId,
            portalId = currentPortalId(),
            epgOffsetSec = currentEpgOffsetSec()
        )
    }

    suspend fun getAdjacentChannel(
        currentExternalId: String,
        delta: Int,
        profileId: Long = _activeProfileId.value,
        categoryExternalId: String? = null
    ): ChannelItem? = withContext(Dispatchers.IO) {
        db.getAdjacentChannel(
            currentExternalId = currentExternalId,
            delta = delta,
            profileId = profileId,
            portalId = currentPortalId(),
            categoryExternalId = categoryExternalId,
            includeAdult = _adultUnlocked.value,
            epgOffsetSec = currentEpgOffsetSec()
        )
    }

    suspend fun getEpgGrid(
        hours: Int = 6,
        categoryExternalId: String? = null,
        profileId: Long = _activeProfileId.value,
        limit: Int = CHANNEL_PAGE_SIZE,
        offset: Int = 0
    ): EpgGridData = withContext(Dispatchers.IO) {
        db.getEpgGrid(
            hours = hours,
            categoryExternalId = categoryExternalId,
            profileId = profileId,
            limit = limit,
            offset = offset,
            portalId = currentPortalId(),
            includeAdult = _adultUnlocked.value,
            epgOffsetSec = currentEpgOffsetSec()
        )
    }

    suspend fun getVodCategories(kind: String): List<Category> =
        withContext(Dispatchers.IO) {
            db.getVodCategories(
                kind = kind,
                portalId = currentPortalId(),
                includeAdult = _adultUnlocked.value
            )
        }

    suspend fun getVodItems(
        kind: String,
        categoryExternalId: String? = null,
        sort: String = "popular",
        limit: Int = 200,
        profileId: Long = _activeProfileId.value
    ): List<VodItem> = withContext(Dispatchers.IO) {
        db.getVodItems(
            kind = kind,
            categoryExternalId = categoryExternalId,
            sort = sort,
            limit = limit,
            profileId = profileId,
            portalId = currentPortalId(),
            includeAdult = _adultUnlocked.value
        )
    }

    /**
     * Purely local, non-truncating in-place refresh for already-loaded Live TV channel lists
     * (safe past 100+ scrolled items; never triggers network fetches or alters list size).
     */
    suspend fun refreshChannelsInPlace(
        orderedIds: List<String>,
        profileId: Long = _activeProfileId.value
    ): List<ChannelItem> = withContext(Dispatchers.IO) {
        if (orderedIds.isEmpty()) return@withContext emptyList()
        db.getChannelsByIds(
            orderedIds = orderedIds,
            profileId = profileId,
            portalId = currentPortalId(),
            epgOffsetSec = currentEpgOffsetSec()
        )
    }

    /**
     * Purely local, non-truncating in-place refresh for already-loaded Movie/Series grids
     * (safe past 100+ scrolled items; never triggers network fetches or resets scroll).
     */
    suspend fun refreshVodItemsInPlace(
        kind: String,
        orderedIds: List<String>,
        profileId: Long = _activeProfileId.value
    ): List<VodItem> = withContext(Dispatchers.IO) {
        if (orderedIds.isEmpty()) return@withContext emptyList()
        db.getVodItemsByIds(
            kind = kind,
            orderedIds = orderedIds,
            profileId = profileId,
            portalId = currentPortalId()
        )
    }

    suspend fun getVodDetail(
        kind: String,
        externalId: String,
        fetchEpisodesIfMissing: Boolean = true,
        profileId: Long = _activeProfileId.value
    ): VodDetail? = withContext(Dispatchers.IO) {
        val snapshot = configSnapshot
        val portalId = snapshot.portalId
        val initial = db.getVodDetail(
            kind = kind,
            externalId = externalId,
            profileId = profileId,
            portalId = portalId
        ) ?: return@withContext null

        val epKey = epgKey(portalId, externalId)
        val now = nowSec()
        val lastEpFetch = seriesEpisodesFetchedAt[epKey] ?: 0L
        val episodesStale = (now - lastEpFetch) >= SERIES_EPISODES_TTL_SEC

        if (kind == "series" &&
            (initial.seasons.isEmpty() || episodesStale) &&
            fetchEpisodesIfMissing &&
            snapshot.config.isConfigured
        ) {
            var fetchErrCode: String? = null
            var fetchErrMsg: String? = null
            val fetched = try {
                getOrCreateClient(snapshot.config).fetchSeriesEpisodes(
                    seriesId = externalId,
                    fallbackCmd = initial.item.cmd,
                    sourceType = initial.item.sourceType.ifBlank { "series" },
                    embeddedEpisodes = initial.item.embeddedEpisodes,
                    fallbackOverview = initial.item.overview,
                    fallbackStillUrl = initial.item.poster,
                    fallbackDurationMin = initial.item.runtimeMin
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: StalkerException) {
                val msg = e.message ?: e.code ?: "Portal error"
                fetchErrCode = DiagnosticsLog.mapStalkerCode(e.code, msg)
                fetchErrMsg = msg
                DiagnosticsLog.record(fetchErrCode, "series", msg)
                emptyList()
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                fetchErrCode = DiagnosticsLog.mapStalkerCode(null, msg)
                fetchErrMsg = msg
                DiagnosticsLog.record(fetchErrCode, "series", msg)
                emptyList()
            }
            if (fetched.isNotEmpty()) {
                seriesEpisodesFetchedAt[epKey] = now
                db.upsertSeriesEpisodes(externalId, fetched, portalId = portalId)
                return@withContext db.getVodDetail(
                    kind = kind,
                    externalId = externalId,
                    profileId = profileId,
                    portalId = portalId
                )
            }
            if (initial.seasons.isEmpty() && fetchErrCode != null) {
                return@withContext initial.copy(
                    detailErrorCode = fetchErrCode,
                    detailErrorMsg = fetchErrMsg
                )
            }
        }
        initial
    }

    suspend fun getMyListPayload(profileId: Long = _activeProfileId.value): MyListPayload =
        withContext(Dispatchers.IO) {
            db.getMyListPayload(
                profileId = profileId,
                portalId = currentPortalId(),
                includeAdult = _adultUnlocked.value
            )
        }

    suspend fun removeWatchProgress(
        itemType: String,
        externalId: String,
        profileId: Long = _activeProfileId.value
    ): Boolean = withContext(Dispatchers.IO) {
        val removed = db.deleteProgress(
            profileId = profileId,
            itemType = itemType.lowercase(Locale.US),
            externalId = externalId,
            portalId = currentPortalId()
        )
        if (removed) {
            bumpProgressVersion()
        }
        removed
    }

    suspend fun search(
        query: String,
        profileId: Long = _activeProfileId.value
    ): SearchResults = withContext(Dispatchers.IO) {
        db.search(
            query = query,
            profileId = profileId,
            portalId = currentPortalId(),
            includeAdult = _adultUnlocked.value,
            epgOffsetSec = currentEpgOffsetSec()
        )
    }

    suspend fun getFavorites(profileId: Long = _activeProfileId.value): List<FavoriteItem> =
        withContext(Dispatchers.IO) {
            db.getFavorites(
                profileId = profileId,
                portalId = currentPortalId(),
                includeAdult = _adultUnlocked.value
            )
        }

    suspend fun getProfiles(): List<Profile> =
        withContext(Dispatchers.IO) { db.getProfiles() }

    suspend fun getCounts(): CatalogCounts =
        withContext(Dispatchers.IO) { db.getCounts(currentPortalId()) }

    suspend fun saveWatchProgress(
        itemType: String,
        externalId: String,
        positionSec: Long,
        durationSec: Long,
        seriesExternalId: String = "",
        seasonNum: Int? = null,
        episodeNum: Int? = null,
        title: String = "",
        poster: String = "",
        completedOverride: Boolean? = null,
        profileId: Long = _activeProfileId.value
    ): WatchProgressItem = withContext(Dispatchers.IO) {
        val portalId = currentPortalId()
        val normalizedType = itemType.lowercase(Locale.US)
        var resolvedSeriesId = seriesExternalId
        var resolvedSeason = seasonNum
        var resolvedEpisode = episodeNum
        var resolvedTmdbId: Int? = null
        var contentKey = ""

        when (normalizedType) {
            "movie" -> {
                val movie = db.getVodItemById("movie", externalId, profileId, portalId)
                if (movie != null) {
                    resolvedTmdbId = movie.tmdbId
                    contentKey = TitleCleaner.buildContentKey(
                        itemType = "movie",
                        cleanTitle = movie.cleanTitle.ifBlank { movie.title },
                        year = movie.year,
                        tmdbId = movie.tmdbId
                    )
                } else {
                    val (clean, yr) = TitleCleaner.cleanMediaTitle(title)
                    contentKey = TitleCleaner.buildContentKey(
                        itemType = "movie",
                        cleanTitle = clean,
                        year = yr
                    )
                }
            }
            "episode" -> {
                val ep = db.getEpisodeById(externalId, profileId, portalId)
                if (ep != null) {
                    if (resolvedSeriesId.isBlank()) resolvedSeriesId = ep.seriesExternalId
                    if (resolvedSeason == null) resolvedSeason = ep.seasonNum
                    if (resolvedEpisode == null) resolvedEpisode = ep.episodeNum
                }
                val series = resolvedSeriesId.takeIf { it.isNotBlank() }?.let {
                    db.getVodItemById("series", it, profileId, portalId)
                }
                val seriesName = series?.cleanTitle?.ifBlank { series.title }
                    ?: title.substringBefore("•").trim()
                contentKey = TitleCleaner.buildContentKey(
                    itemType = "episode",
                    cleanTitle = ep?.title ?: title,
                    seriesTitle = seriesName,
                    seasonNum = resolvedSeason,
                    episodeNum = resolvedEpisode
                )
            }
        }

        val saved = db.upsertProgress(
            profileId = profileId,
            itemType = normalizedType,
            externalId = externalId,
            seriesExternalId = resolvedSeriesId,
            seasonNum = resolvedSeason,
            episodeNum = resolvedEpisode,
            title = title,
            poster = poster,
            positionSec = positionSec,
            durationSec = durationSec,
            completedOverride = completedOverride,
            portalId = portalId,
            contentKey = contentKey,
            tmdbId = resolvedTmdbId
        )
        // Intentionally bump progressVersion ONLY (not dataVersion/catalogVersion) so 10s
        // playback ticks never trigger full Live TV or Movies catalog reloads!
        bumpProgressVersion()
        saved
    }

    suspend fun toggleFavorite(
        itemType: String,
        externalId: String,
        profileId: Long = _activeProfileId.value
    ): Boolean = withContext(Dispatchers.IO) {
        val nowFavorite = db.toggleFavorite(profileId, itemType, externalId, currentPortalId())
        bumpFavoritesVersion()
        nowFavorite
    }

    suspend fun switchProfile(profileId: Long) = withContext(Dispatchers.IO) {
        val valid = profileId.coerceAtLeast(1L)
        prefs.setActiveProfileId(valid)
        _activeProfileId.value = valid
        bumpCatalogVersion()
        bumpFavoritesVersion()
        bumpProgressVersion()
    }

    suspend fun createProfile(name: String, avatarColor: String = "#E50914"): Profile =
        withContext(Dispatchers.IO) {
            val profile = db.createProfile(name, avatarColor)
            bumpCatalogVersion()
            profile
        }

    suspend fun deleteProfile(profileId: Long): Boolean = withContext(Dispatchers.IO) {
        val deleted = db.deleteProfile(profileId)
        if (deleted) {
            if (_activeProfileId.value == profileId) {
                prefs.setActiveProfileId(1L)
                _activeProfileId.value = 1L
            }
            bumpCatalogVersion()
            bumpFavoritesVersion()
            bumpProgressVersion()
        }
        deleted
    }

    private fun updateSyncProgressIfCurrent(capturedGen: Long, phase: String, progress: Float) {
        if (configGeneration.get() != capturedGen) return
        _syncState.update {
            it.copy(
                inProgress = true,
                phase = phase,
                progress = progress.coerceIn(0f, 1f),
                lastStatus = "syncing",
                lastError = null
            )
        }
    }

    private fun nextSyncGeneration(): Long {
        while (true) {
            val prev = syncGenerationCounter.get()
            val candidate = maxOf(prev + 1L, nowSec())
            if (syncGenerationCounter.compareAndSet(prev, candidate)) {
                return candidate
            }
        }
    }

    private fun epgKey(portalId: String, channelId: String): String = "$portalId:$channelId"

    private fun bumpCatalogVersion() {
        _catalogVersion.update { it + 1 }
        _dataVersion.update { it + 1 }
    }

    private fun bumpFavoritesVersion() {
        _favoritesVersion.update { it + 1 }
        _dataVersion.update { it + 1 }
    }

    private fun bumpProgressVersion() {
        _progressVersion.update { it + 1 }
    }

    private fun bumpEpgVersion() {
        _epgVersion.update { it + 1 }
    }

    private fun nowSec(): Long = System.currentTimeMillis() / 1000L

    private inline fun <T> safeCall(tag: String = "repo", block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: StalkerException) {
        val msg = e.message ?: e.code ?: "Portal error"
        DiagnosticsLog.record(DiagnosticsLog.mapStalkerCode(e.code, msg), tag, msg)
        null
    } catch (e: Exception) {
        val msg = e.message ?: e.javaClass.simpleName
        DiagnosticsLog.record(DiagnosticsLog.mapStalkerCode(null, msg), tag, msg)
        null
    }

    companion object {
        const val SAFE_CHUNK_PAGES = 3
        const val UI_PAGE_SIZE = 42
        const val CHANNEL_PAGE_SIZE = 48
        const val CHANNEL_STREAM_CHUNK = 200
        const val EPG_CHANNEL_BATCH = 24
        const val EPG_TTL_SEC = 1800L
        const val CATEGORY_TTL_SEC = 1800L
        const val SERIES_EPISODES_TTL_SEC = 6 * 3600L
        const val PLAYBACK_PREFETCH_TTL_MS = 90_000L
        private const val MAX_PREFETCHED_STREAMS = 8

        // Only definitive protocol/endpoint rejections disable get_all_channels; transient network/5xx errors do NOT.
        private val ALL_CHANNELS_UNSUPPORTED_CODES = setOf(
            "ALL_CHANNELS_UNSUPPORTED",
            "HTTP_404",
            "HTTP_405"
        )

        @Volatile
        private var instance: CatalogRepository? = null

        fun getInstance(context: Context): CatalogRepository =
            instance ?: synchronized(this) {
                val appCtx = context.applicationContext
                instance ?: CatalogRepository(
                    appContext = appCtx,
                    prefs = AppPrefs(appCtx),
                    db = LocalDatabase(appCtx)
                ).also { instance = it }
            }
    }
}

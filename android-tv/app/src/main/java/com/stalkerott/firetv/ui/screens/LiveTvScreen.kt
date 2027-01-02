package com.stalkerott.firetv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.model.Category
import com.stalkerott.firetv.model.ChannelItem
import com.stalkerott.firetv.model.EpgChannelRow
import com.stalkerott.firetv.model.EpgGridData
import com.stalkerott.firetv.model.EpgProgram
import com.stalkerott.firetv.model.PlayTarget
import com.stalkerott.firetv.model.ScopedSearchTarget
import com.stalkerott.firetv.model.SyncState
import com.stalkerott.firetv.ui.components.ActionButton
import com.stalkerott.firetv.ui.components.CategoryChip
import com.stalkerott.firetv.ui.components.GroupFilterDialog
import com.stalkerott.firetv.ui.components.GroupFilterTrigger
import com.stalkerott.firetv.ui.components.LiveChannelCard
import com.stalkerott.firetv.ui.components.PortalStatusCard
import com.stalkerott.firetv.ui.components.filterCategoriesByQuery
import com.stalkerott.firetv.ui.components.StalkerAsyncImage
import com.stalkerott.firetv.ui.components.ToastTone
import com.stalkerott.firetv.ui.components.TvProgressBar
import com.stalkerott.firetv.ui.components.formatClockTime
import com.stalkerott.firetv.ui.components.stripChannelPrefix
import com.stalkerott.firetv.ui.components.tvCardBorder
import com.stalkerott.firetv.ui.components.tvCardGlow
import com.stalkerott.firetv.ui.components.tvCardScale
import com.stalkerott.firetv.ui.theme.AccentRed
import com.stalkerott.firetv.ui.theme.AccentRedBright
import com.stalkerott.firetv.ui.theme.BgDeep
import com.stalkerott.firetv.ui.theme.BgElevated
import com.stalkerott.firetv.ui.theme.BgSurface
import com.stalkerott.firetv.ui.theme.FocusBorderWhite
import com.stalkerott.firetv.ui.theme.TextMuted
import com.stalkerott.firetv.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private enum class LiveViewMode {
    LIST,
    CARDS,
    GUIDE
}

@Composable
fun LiveTvScreen(
    navigationEnabled: Boolean = true,
    repository: CatalogRepository,
    catalogVersion: Int,
    favoritesVersion: Int,
    epgVersion: Int,
    adultUnlocked: Boolean,
    epgOffsetHours: Int,
    lastLiveCategoryId: String?,
    activeProfileId: Long,
    syncState: SyncState,
    onPlayRequest: (PlayTarget) -> Unit,
    onOpenSearch: (ScopedSearchTarget) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onShowToast: (String, ToastTone) -> Unit
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val activePortalId = repository.activePortalProfile.collectAsState().value.id

    var viewMode by rememberSaveable { mutableStateOf(LiveViewMode.LIST) }
    var categories by remember { mutableStateOf<List<Category>>(emptyList()) }
    var selectedCategoryId by rememberSaveable { mutableStateOf<String?>(lastLiveCategoryId) }
    var channels by remember { mutableStateOf<List<ChannelItem>>(emptyList()) }
    var initialLoadingChannels by remember { mutableStateOf(true) }
    var hasMoreChannels by remember { mutableStateOf(false) }
    var totalChannels by remember { mutableIntStateOf(0) }
    var loadingMoreChannels by remember { mutableStateOf(false) }
    var epgGrid by remember { mutableStateOf<EpgGridData?>(null) }
    var guideWindowOffsetHours by remember { mutableIntStateOf(0) }
    var focusedChannel by remember { mutableStateOf<ChannelItem?>(null) }
    var previewChannel by remember { mutableStateOf<ChannelItem?>(null) }
    var focusedProgram by remember { mutableStateOf<EpgProgram?>(null) }
    val firstChannelFocusRequester = remember { FocusRequester() }
    var lastFocusedChannelId by rememberSaveable(activePortalId) { mutableStateOf<String?>(null) }
    val entryFocusChannelId = channels.firstOrNull { it.externalId == lastFocusedChannelId }?.externalId
        ?: channels.firstOrNull()?.externalId
    var initialChannelFocusApplied by remember { mutableStateOf(false) }
    val selectedGroupFocusRequester = remember { FocusRequester() }
    var contentFocused by remember { mutableStateOf(false) }
    var groupsFocused by remember { mutableStateOf(false) }
    var groupFocusRequest by remember { mutableIntStateOf(0) }
    var loadedChannelFilter by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = navigationEnabled && contentFocused && !groupsFocused) {
        groupFocusRequest++
    }
    LaunchedEffect(groupFocusRequest, viewMode) {
        if (groupFocusRequest > 0 && viewMode != LiveViewMode.LIST) {
            runCatching { selectedGroupFocusRequester.requestFocus() }
        }
    }
    LaunchedEffect(activePortalId, selectedCategoryId) {
        repository.refreshCategoryInBackground("live", selectedCategoryId)
    }

    // Restore the last channel on tab re-entry; cold entry starts at the first channel.
    LaunchedEffect(initialLoadingChannels, channels.isNotEmpty(), viewMode) {
        if (!initialChannelFocusApplied && !initialLoadingChannels && channels.isNotEmpty() && viewMode != LiveViewMode.GUIDE) {
            val index = channels.indexOfFirst { it.externalId == entryFocusChannelId }.coerceAtLeast(0)
            if (viewMode == LiveViewMode.LIST) listState.scrollToItem(index) else gridState.scrollToItem(index)
            delay(100L)
            runCatching { firstChannelFocusRequester.requestFocus() }
        }
    }

    // Debounce right-pane preview updates during fast D-pad scroll across 15,000 channels
    LaunchedEffect(focusedChannel) {
        val target = focusedChannel
        if (previewChannel == null || target == null) {
            previewChannel = target
        } else {
            delay(120L)
            previewChannel = target
        }
    }

    val selectedCategoryTitle = remember(categories, selectedCategoryId) {
        categories.firstOrNull { it.externalId == selectedCategoryId }?.title ?: "Live TV"
    }

    fun selectCategory(categoryId: String?) {
        if (selectedCategoryId != categoryId) {
            selectedCategoryId = categoryId
            repository.setLastLiveCategoryId(categoryId)
        }
    }

    fun launchLiveChannel(ch: ChannelItem) {
        onPlayRequest(
            PlayTarget(
                itemType = "live",
                externalId = ch.externalId,
                cmd = ch.cmd,
                title = ch.name,
                poster = ch.logo,
                categoryExternalId = selectedCategoryId
            )
        )
    }

    fun toggleChannelFavorite(ch: ChannelItem) {
        scope.launch {
            val added = repository.toggleFavorite("live", ch.externalId, activeProfileId)
            onShowToast(
                if (added) "Added ${ch.name} to My List" else "Removed ${ch.name} from My List",
                ToastTone.SUCCESS
            )
        }
    }

    // Load visible Live TV categories (pinned first, hidden & locked adult excluded by repository)
    LaunchedEffect(catalogVersion, adultUnlocked) {
        val loaded = repository.getLiveCategories()
        categories = loaded
        if (loaded.isNotEmpty() && selectedCategoryId != null && loaded.none { it.externalId == selectedCategoryId }) {
            selectedCategoryId = null
            repository.setLastLiveCategoryId(null)
        }
    }

    LaunchedEffect(lastLiveCategoryId) {
        if (lastLiveCategoryId != selectedCategoryId) {
            selectedCategoryId = lastLiveCategoryId
        }
    }

    // Initial page load when category, catalog, adult visibility, offset, or view mode changes
    LaunchedEffect(catalogVersion, adultUnlocked, epgOffsetHours, activeProfileId, selectedCategoryId, viewMode) {
        if (viewMode == LiveViewMode.GUIDE) {
            val grid = repository.getEpgGrid(
                hours = 6,
                categoryExternalId = selectedCategoryId,
                profileId = activeProfileId,
                limit = CatalogRepository.CHANNEL_PAGE_SIZE
            )
            epgGrid = grid
            val firstRow = grid.rows.firstOrNull()
            val match = grid.rows.firstOrNull { it.channel.externalId == focusedChannel?.externalId }
            val chosen = match ?: firstRow
            focusedChannel = chosen?.channel
            focusedProgram = chosen?.programs?.firstOrNull {
                it.startTs <= grid.nowTs && grid.nowTs < it.endTs
            } ?: chosen?.programs?.firstOrNull()
        } else {
            val filter = "$selectedCategoryId|$viewMode|$activeProfileId|$adultUnlocked"
            val filterChanged = loadedChannelFilter != filter
            loadedChannelFilter = filter
            loadingMoreChannels = false
            if (filterChanged) channels = emptyList()
            if (channels.isEmpty()) initialLoadingChannels = true
            val page = repository.loadChannelsPage(
                categoryExternalId = selectedCategoryId,
                offset = 0,
                limit = if (filterChanged) CatalogRepository.CHANNEL_PAGE_SIZE else maxOf(channels.size, CatalogRepository.CHANNEL_PAGE_SIZE),
                profileId = activeProfileId
            )
            channels = page.items
            hasMoreChannels = page.hasMore
            totalChannels = page.totalKnown
            initialLoadingChannels = false
            focusedChannel = page.items.firstOrNull { it.externalId == focusedChannel?.externalId }
                ?: page.items.firstOrNull()
            if (filterChanged && page.items.isNotEmpty()) {
                runCatching {
                    if (viewMode == LiveViewMode.LIST) {
                        if (listState.firstVisibleItemIndex > 0 && listState.layoutInfo.totalItemsCount > 0) {
                            listState.scrollToItem(0)
                        }
                    } else if (gridState.firstVisibleItemIndex > 0 && gridState.layoutInfo.totalItemsCount > 0) {
                        gridState.scrollToItem(0)
                    }
                }
            }
        }
    }

    // Refresh loaded slice in-place on EPG or Favorites updates (never resets scroll or focus!)
    LaunchedEffect(epgVersion, favoritesVersion) {
        if (epgVersion == 0 && favoritesVersion == 0) return@LaunchedEffect
        if (viewMode == LiveViewMode.GUIDE) {
            val grid = repository.getEpgGrid(
                hours = 6,
                categoryExternalId = selectedCategoryId,
                profileId = activeProfileId,
                limit = CatalogRepository.CHANNEL_PAGE_SIZE
            )
            epgGrid = grid
            val updated = grid.rows.firstOrNull { it.channel.externalId == focusedChannel?.externalId }
            if (updated != null) {
                focusedChannel = updated.channel
                focusedProgram = updated.programs.firstOrNull {
                    it.startTs <= grid.nowTs && grid.nowTs < it.endTs
                } ?: updated.programs.firstOrNull()
            }
        } else if (channels.isNotEmpty()) {
            val loadedIds = channels.map { it.externalId }
            val refreshed = repository.refreshChannelsInPlace(
                orderedIds = loadedIds,
                profileId = activeProfileId
            )
            if (refreshed.isNotEmpty()) {
                channels = refreshed
                val focusedId = focusedChannel?.externalId
                if (focusedId != null) {
                    refreshed.firstOrNull { it.externalId == focusedId }?.let { focusedChannel = it }
                }
            }
        }
    }

    // Hydrate EPG lazily for Guide category
    LaunchedEffect(selectedCategoryId, viewMode) {
        if (viewMode == LiveViewMode.GUIDE) {
            repository.ensureEpgForCategory(selectedCategoryId, limit = 16)
        }
    }

    // Throttled visible-channel EPG hydration for List & Cards so 15,000 channels scroll effortlessly
    LaunchedEffect(viewMode, selectedCategoryId, channels.size) {
        if (viewMode == LiveViewMode.GUIDE || channels.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            val indices = if (viewMode == LiveViewMode.LIST) {
                listState.layoutInfo.visibleItemsInfo.map { it.index }
            } else {
                gridState.layoutInfo.visibleItemsInfo.map { it.index }
            }
            indices.mapNotNull { idx ->
                channels.getOrNull(idx)?.takeIf { it.nowPlaying == null }?.externalId
            }.take(12)
        }
            .distinctUntilChanged()
            .collectLatest { missingIds ->
                if (missingIds.isNotEmpty()) {
                    delay(350L)
                    repository.ensureEpgForChannels(missingIds)
                }
            }
    }

    fun requestNextChannelPage() {
        if (loadingMoreChannels || !hasMoreChannels) return
        val catSnapshot = selectedCategoryId
        val offsetSnapshot = channels.size
        loadingMoreChannels = true
        scope.launch {
            val nextPage = repository.loadChannelsPage(
                categoryExternalId = catSnapshot,
                offset = offsetSnapshot,
                limit = CatalogRepository.CHANNEL_PAGE_SIZE,
                profileId = activeProfileId
            )
            if (catSnapshot == selectedCategoryId) {
                val seen = channels.mapTo(HashSet(channels.size)) { it.externalId }
                val fresh = nextPage.items.filter { it.externalId !in seen }
                channels = if (fresh.isEmpty()) channels else channels + fresh
                hasMoreChannels = nextPage.hasMore && fresh.isNotEmpty()
                totalChannels = maxOf(totalChannels, nextPage.totalKnown, channels.size)
                loadingMoreChannels = false
            }
        }
    }

    val nearEndOfList by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = listState.layoutInfo.totalItemsCount
            totalItems > 0 && lastVisible >= totalItems - 10
        }
    }

    val nearEndOfGrid by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = gridState.layoutInfo.totalItemsCount
            totalItems > 0 && lastVisible >= totalItems - 6
        }
    }

    LaunchedEffect(nearEndOfList, nearEndOfGrid, hasMoreChannels, loadingMoreChannels, channels.size, viewMode) {
        val shouldLoadMore = when (viewMode) {
            LiveViewMode.LIST -> nearEndOfList
            LiveViewMode.CARDS -> nearEndOfGrid
            LiveViewMode.GUIDE -> false
        }
        if (shouldLoadMore && hasMoreChannels && !loadingMoreChannels && channels.isNotEmpty()) {
            requestNextChannelPage()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onFocusChanged { contentFocused = it.hasFocus }
            .focusProperties {
                onEnter = {
                    val target = if (viewMode == LiveViewMode.GUIDE || entryFocusChannelId == null) selectedGroupFocusRequester else firstChannelFocusRequester
                    if (runCatching { target.requestFocus() }.getOrDefault(false)) {
                        cancelFocusChange()
                    }
                }
            }
            .focusGroup()
            .background(BgDeep)
            .padding(top = 18.dp)
    ) {
        // Header + 3-View Switcher (List / Cards / Guide)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Live TV",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                val countLabel = if (viewMode == LiveViewMode.GUIDE) {
                    "${epgGrid?.rows?.size ?: 0} channels"
                } else if (totalChannels > channels.size) {
                    "${channels.size} of $totalChannels"
                } else {
                    "${channels.size} channels"
                }
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(BgSurface)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
                if (epgOffsetHours != 0) {
                    val sign = if (epgOffsetHours > 0) "+" else ""
                    Text(
                        text = "TV Guide ${sign}${epgOffsetHours}h",
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentRedBright,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AccentRed.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeToggleChip(
                    label = if (selectedCategoryId != null) "Search Group" else "Search",
                    icon = Icons.Rounded.Search,
                    selected = false,
                    onClick = {
                        onOpenSearch(
                            ScopedSearchTarget(
                                kind = "live",
                                categoryExternalId = selectedCategoryId,
                                categoryTitle = selectedCategoryTitle
                            )
                        )
                    }
                )
                ModeToggleChip(
                    label = "List",
                    icon = Icons.AutoMirrored.Rounded.ViewList,
                    selected = viewMode == LiveViewMode.LIST,
                    onClick = { viewMode = LiveViewMode.LIST }
                )
                ModeToggleChip(
                    label = "Cards",
                    icon = Icons.Rounded.GridView,
                    selected = viewMode == LiveViewMode.CARDS,
                    onClick = { viewMode = LiveViewMode.CARDS }
                )
                ModeToggleChip(
                    label = "Guide",
                    icon = Icons.Rounded.Schedule,
                    selected = viewMode == LiveViewMode.GUIDE,
                    onClick = { viewMode = LiveViewMode.GUIDE }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        when (viewMode) {
            LiveViewMode.LIST -> {
                ClassicStalkerChannelView(
                    selectedGroupFocusRequester = selectedGroupFocusRequester,
                    groupFocusRequest = groupFocusRequest,
                    onGroupsFocusChanged = { groupsFocused = it },
                    categories = categories,
                    selectedCategoryId = selectedCategoryId,
                    channels = channels,
                    initialLoading = initialLoadingChannels,
                    totalChannels = totalChannels,
                    hasMoreChannels = hasMoreChannels,
                    loadingMoreChannels = loadingMoreChannels,
                    previewChannel = previewChannel ?: channels.firstOrNull(),
                    syncState = syncState,
                    listState = listState,
                    firstChannelFocusRequester = firstChannelFocusRequester,
                    entryFocusChannelId = entryFocusChannelId,
                    onSelectCategory = ::selectCategory,
                    onFocusChannel = {
                        focusedChannel = it
                        lastFocusedChannelId = it.externalId
                        initialChannelFocusApplied = true
                    },
                    onPlayChannel = ::launchLiveChannel,
                    onToggleFavorite = ::toggleChannelFavorite,
                    onLoadMore = ::requestNextChannelPage,
                    onOpenDiagnostics = onOpenDiagnostics,
                    onPageJump = { delta ->
                        if (channels.isNotEmpty()) {
                            val currentIdx = listState.firstVisibleItemIndex
                            val targetIdx = (currentIdx + delta).coerceIn(0, channels.lastIndex)
                            scope.launch { listState.scrollToItem(targetIdx) }
                        }
                    }
                )
            }

            LiveViewMode.CARDS -> {
                CategoryFilterStrip(
                    selectedGroupFocusRequester = selectedGroupFocusRequester,
                    onGroupsFocusChanged = { groupsFocused = it },
                    categories = categories,
                    selectedCategoryId = selectedCategoryId,
                    onSelectCategory = ::selectCategory
                )
                if (initialLoadingChannels && channels.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = AccentRed)
                    }
                } else if (channels.isEmpty()) {
                    if (syncState.lastStatus == "error" || !syncState.lastError.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            PortalStatusCard(
                                errorCode = syncState.lastErrorCode,
                                errorMessage = syncState.lastError,
                                onOpenDiagnostics = onOpenDiagnostics
                            )
                        }
                    } else {
                        EmptyLiveState()
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxSize()
                            .onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown || channels.isEmpty()) return@onPreviewKeyEvent false
                                val delta = when (ev.key) {
                                    Key.MediaFastForward, Key.ChannelUp, Key.PageDown -> 9
                                    Key.MediaRewind, Key.ChannelDown, Key.PageUp -> -9
                                    else -> 0
                                }
                                if (delta != 0) {
                                    val target = (gridState.firstVisibleItemIndex + delta).coerceIn(0, channels.lastIndex)
                                    scope.launch { gridState.scrollToItem(target) }
                                    true
                                } else false
                            },
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(items = channels, key = { _, ch -> ch.externalId }) { _, ch ->
                            LiveChannelCard(
                                channel = ch,
                                modifier = if (ch.externalId == entryFocusChannelId) {
                                    Modifier.focusRequester(firstChannelFocusRequester)
                                } else {
                                    Modifier
                                },
                                width = null,
                                onClick = { launchLiveChannel(ch) },
                                onLongClick = { toggleChannelFavorite(ch) },
                                onFocused = {
                                    focusedChannel = ch
                                    lastFocusedChannelId = ch.externalId
                                    initialChannelFocusApplied = true
                                }
                            )
                        }

                        if (hasMoreChannels || loadingMoreChannels) {
                            item(
                                key = "load-more-channels-grid",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                LoadMoreChannelsButton(
                                    loadedCount = channels.size,
                                    totalCount = totalChannels,
                                    loading = loadingMoreChannels,
                                    onClick = ::requestNextChannelPage
                                )
                            }
                        }
                    }
                }
            }

            LiveViewMode.GUIDE -> {
                CategoryFilterStrip(
                    selectedGroupFocusRequester = selectedGroupFocusRequester,
                    onGroupsFocusChanged = { groupsFocused = it },
                    categories = categories,
                    selectedCategoryId = selectedCategoryId,
                    onSelectCategory = ::selectCategory
                )
                val grid = epgGrid
                if (grid == null || grid.rows.isEmpty()) {
                    EmptyLiveState()
                } else {
                    EpgTimeGridSection(
                        grid = grid,
                        windowOffsetHours = guideWindowOffsetHours,
                        onSelectWindowOffset = { guideWindowOffsetHours = it },
                        focusedChannel = focusedChannel ?: grid.rows.first().channel,
                        focusedProgram = focusedProgram,
                        onFocusProgram = { ch, prog ->
                            focusedChannel = ch
                            focusedProgram = prog
                        },
                        onWatchChannel = ::launchLiveChannel,
                        onToggleFavorite = ::toggleChannelFavorite
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterStrip(
    selectedGroupFocusRequester: FocusRequester,
    onGroupsFocusChanged: (Boolean) -> Unit,
    categories: List<Category>,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit
) {
    LazyRow(
        modifier = Modifier.onFocusChanged { onGroupsFocusChanged(it.hasFocus) }.focusGroup(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "cat-all") {
            CategoryChip(
                modifier = if (selectedCategoryId == null || categories.none { it.externalId == selectedCategoryId }) Modifier.focusRequester(selectedGroupFocusRequester) else Modifier,
                label = "All Channels",
                selected = selectedCategoryId == null,
                onClick = { onSelectCategory(null) }
            )
        }
        items(items = categories, key = { it.externalId }) { cat ->
            CategoryChip(
                modifier = if (selectedCategoryId == cat.externalId) Modifier.focusRequester(selectedGroupFocusRequester) else Modifier,
                label = if (cat.pinned) "★ ${cat.title}" else cat.title,
                count = cat.count,
                selected = selectedCategoryId == cat.externalId,
                onClick = { onSelectCategory(cat.externalId) }
            )
        }
    }
}

@Composable
private fun ClassicStalkerChannelView(
    selectedGroupFocusRequester: FocusRequester,
    groupFocusRequest: Int,
    onGroupsFocusChanged: (Boolean) -> Unit,
    categories: List<Category>,
    selectedCategoryId: String?,
    channels: List<ChannelItem>,
    initialLoading: Boolean,
    totalChannels: Int,
    hasMoreChannels: Boolean,
    loadingMoreChannels: Boolean,
    previewChannel: ChannelItem?,
    syncState: SyncState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    firstChannelFocusRequester: FocusRequester,
    entryFocusChannelId: String?,
    onSelectCategory: (String?) -> Unit,
    onFocusChannel: (ChannelItem) -> Unit,
    onPlayChannel: (ChannelItem) -> Unit,
    onToggleFavorite: (ChannelItem) -> Unit,
    onLoadMore: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onPageJump: (Int) -> Unit
) {
    val groupsListState = rememberLazyListState()
    var groupFilterQuery by rememberSaveable { mutableStateOf("") }
    var showGroupFilterDialog by remember { mutableStateOf(false) }
    val filteredCategories = remember(categories, groupFilterQuery) {
        filterCategoriesByQuery(categories, groupFilterQuery)
    }
    LaunchedEffect(groupFocusRequest) {
        if (groupFocusRequest > 0) {
            groupsListState.scrollToItem(filteredGroupIndex(categories, selectedCategoryId, groupFilterQuery))
            delay(60L)
            runCatching { selectedGroupFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(filteredCategories, selectedCategoryId, groupFilterQuery) {
        val targetId = selectedCategoryId ?: return@LaunchedEffect
        val idx = filteredCategories.indexOfFirst { it.externalId == targetId }
        if (idx >= 0) {
            val offset = if (groupFilterQuery.isBlank()) 1 else 0
            val scrollTarget = (idx + offset - 2).coerceAtLeast(0)
            runCatching { groupsListState.scrollToItem(scrollTarget) }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Left Pane: Groups (All Channels + pinned/visible categories)
        Column(
            modifier = Modifier
                .width(214.dp)
                .onFocusChanged { onGroupsFocusChanged(it.hasFocus) }
                .focusGroup()
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(BgSurface)
                .padding(vertical = 10.dp, horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "GROUPS",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    fontWeight = FontWeight.Bold
                )
                if (categories.isNotEmpty()) {
                    Text(
                        text = if (groupFilterQuery.isBlank()) {
                            "${categories.size}"
                        } else {
                            "${filteredCategories.size}/${categories.size}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
            GroupFilterTrigger(
                query = groupFilterQuery,
                matchCount = filteredCategories.size,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (filteredCategories.isEmpty() && groupFilterQuery.isNotBlank()) Modifier.focusRequester(selectedGroupFocusRequester) else Modifier)
                    .padding(horizontal = 2.dp),
                onOpenDialog = { showGroupFilterDialog = true },
                onClear = { groupFilterQuery = "" }
            )
            LazyColumn(
                state = groupsListState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                if (groupFilterQuery.isBlank()) {
                    item(key = "group-all") {
                        StalkerGroupRow(
                            modifier = if (selectedCategoryId == null || categories.none { it.externalId == selectedCategoryId }) Modifier.focusRequester(selectedGroupFocusRequester) else Modifier,
                            title = "All Channels",
                            count = null,
                            pinned = false,
                            selected = selectedCategoryId == null,
                            onClick = { onSelectCategory(null) }
                        )
                    }
                }
                items(items = filteredCategories, key = { it.externalId }) { cat ->
                    StalkerGroupRow(
                        modifier = if (selectedCategoryId == cat.externalId || (groupFilterQuery.isNotBlank() && cat == filteredCategories.firstOrNull() && filteredCategories.none { it.externalId == selectedCategoryId })) Modifier.focusRequester(selectedGroupFocusRequester) else Modifier,
                        title = cat.title,
                        count = cat.count.takeIf { it > 0 },
                        pinned = cat.pinned,
                        selected = selectedCategoryId == cat.externalId,
                        onClick = { onSelectCategory(cat.externalId) }
                    )
                }
                if (groupFilterQuery.isNotBlank() && filteredCategories.isEmpty()) {
                    item(key = "group-empty") {
                        Text(
                            text = "No matching groups",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        if (showGroupFilterDialog) {
            GroupFilterDialog(
                title = "Filter Channel Groups",
                initialQuery = groupFilterQuery,
                placeholder = "e.g., Telugu, Sports, News",
                onApply = { groupFilterQuery = it },
                onDismiss = { showGroupFilterDialog = false }
            )
        }

        // Middle Pane: Numbered Channel Rows with Now / Next + Live Progress
        if (initialLoading && channels.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(BgSurface.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = AccentRed)
            }
        } else if (channels.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(BgSurface.copy(alpha = 0.5f))
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                if (syncState.lastStatus == "error" || !syncState.lastError.isNullOrBlank()) {
                    PortalStatusCard(
                        errorCode = syncState.lastErrorCode,
                        errorMessage = syncState.lastError,
                        onOpenDiagnostics = onOpenDiagnostics
                    )
                } else {
                    EmptyLiveState()
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (ev.key) {
                            Key.MediaFastForward, Key.ChannelUp, Key.PageDown -> {
                                onPageJump(10)
                                true
                            }
                            Key.MediaRewind, Key.ChannelDown, Key.PageUp -> {
                                onPageJump(-10)
                                true
                            }
                            else -> false
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                itemsIndexed(items = channels, key = { _, ch -> ch.externalId }) { _, ch ->
                    StalkerChannelRow(
                        channel = ch,
                        modifier = if (ch.externalId == entryFocusChannelId) {
                            Modifier.focusRequester(firstChannelFocusRequester)
                        } else {
                            Modifier
                        },
                        onFocus = { onFocusChannel(ch) },
                        onClick = { onPlayChannel(ch) },
                        onLongClick = { onToggleFavorite(ch) }
                    )
                }

                if (hasMoreChannels || loadingMoreChannels) {
                    item(key = "load-more-list") {
                        LoadMoreChannelsButton(
                            loadedCount = channels.size,
                            totalCount = totalChannels,
                            loading = loadingMoreChannels,
                            onClick = onLoadMore
                        )
                    }
                }
            }
        }

        // Right Pane: Debounced Focused Channel Now/Next Preview Card
        FocusedChannelPreviewPane(
            channel = previewChannel,
            onWatch = { previewChannel?.let(onPlayChannel) },
            onToggleFavorite = { previewChannel?.let(onToggleFavorite) },
            modifier = Modifier
                .width(234.dp)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun StalkerGroupRow(
    modifier: Modifier = Modifier,
    title: String,
    count: Int?,
    pinned: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0xFF28181F) else Color.Transparent,
            contentColor = if (selected) TextPrimary else TextMuted,
            focusedContainerColor = if (selected) AccentRed else BgElevated,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.02f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        ),
        glow = tvCardGlow(elevation = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(AccentRed)
                )
            }
            if (pinned) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = "Pinned",
                    tint = AccentRedBright,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (count != null) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
private fun StalkerChannelRow(
    channel: ChannelItem,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    val nowProg = channel.nowPlaying
    val nextProg = channel.nextPlaying
    val progressFrac = ((nowProg?.progressPct ?: 0f) / 100f).coerceIn(0f, 1f)
    val displayName = remember(channel.name) { stripChannelPrefix(channel.name) }

    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) onFocus() },
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = BgSurface,
            contentColor = TextPrimary,
            focusedContainerColor = BgElevated,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.015f),
        border = tvCardBorder(shape = shape, focusedWidth = 2.dp),
        glow = tvCardGlow()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Channel Number column
            Text(
                text = if (channel.number > 0) channel.number.toString() else "—",
                style = MaterialTheme.typography.labelLarge,
                color = AccentRedBright,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.width(38.dp)
            )

            // Channel Logo tile
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(BgDeep.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.LiveTv,
                    contentDescription = null,
                    tint = TextMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(19.dp)
                )
                StalkerAsyncImage(
                    url = channel.logo,
                    contentDescription = displayName,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp),
                    contentScale = ContentScale.Fit
                )
            }

            // Channel Name + Now Playing + Progress + Next
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (channel.hd) {
                        Text(
                            text = "HD",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF2B3447))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    if (channel.isFavorite) {
                        Icon(
                            imageVector = Icons.Rounded.Bookmark,
                            contentDescription = "Favorite",
                            tint = AccentRed,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }

                Text(
                    text = nowProg?.title?.ifBlank { channel.categoryTitle }
                        ?: channel.categoryTitle.ifBlank { "Live Broadcast" },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (nowProg != null) {
                        TvProgressBar(
                            progress = progressFrac,
                            modifier = Modifier.width(68.dp),
                            height = 3.dp
                        )
                    }
                    val nextLabel = nextProg?.title?.takeIf { it.isNotBlank() }?.let { "Next: $it" }
                        ?: nowProg?.let {
                            if (it.startTs > 0 && it.endTs > it.startTs) {
                                "${formatClockTime(it.startTs)} – ${formatClockTime(it.endTs)}"
                            } else {
                                null
                            }
                        }
                    if (!nextLabel.isNullOrBlank()) {
                        Text(
                            text = nextLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusedChannelPreviewPane(
    channel: ChannelItem?,
    onWatch: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(BgSurface)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        if (channel == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Select a channel to view program details",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        } else {
            val nowProg = channel.nowPlaying
            val nextProg = channel.nextPlaying
            val progressFrac = ((nowProg?.progressPct ?: 0f) / 100f).coerceIn(0f, 1f)

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgDeep),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LiveTv,
                            contentDescription = null,
                            tint = TextMuted.copy(alpha = 0.4f),
                            modifier = Modifier.size(24.dp)
                        )
                        StalkerAsyncImage(
                            url = channel.logo,
                            contentDescription = channel.name,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(5.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (channel.number > 0) {
                                Text(
                                    text = "CH ${channel.number}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentRedBright,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (channel.hd) {
                                Text(
                                    text = "HD",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(BgElevated)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            text = stripChannelPrefix(channel.name),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (channel.categoryTitle.isNotBlank()) {
                            Text(
                                text = channel.categoryTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // NOW PLAYING block
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(BgElevated.copy(alpha = 0.72f))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(AccentRed)
                            )
                            Text(
                                text = "ON NOW",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentRedBright,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (nowProg != null && nowProg.startTs > 0 && nowProg.endTs > nowProg.startTs) {
                            Text(
                                text = "${formatClockTime(nowProg.startTs)} – ${formatClockTime(nowProg.endTs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }

                    Text(
                        text = nowProg?.title?.ifBlank { "Live Broadcast" } ?: "Live Broadcast",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    TvProgressBar(
                        progress = if (nowProg != null) progressFrac else 0.12f,
                        modifier = Modifier.fillMaxWidth(),
                        height = 3.5.dp
                    )

                    val desc = nowProg?.description.orEmpty()
                    if (desc.isNotBlank()) {
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // UP NEXT block
                if (nextProg != null && nextProg.title.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(BgDeep.copy(alpha = 0.6f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "UP NEXT",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontWeight = FontWeight.Bold
                            )
                            if (nextProg.startTs > 0) {
                                Text(
                                    text = formatClockTime(nextProg.startTs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                        Text(
                            text = nextProg.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary.copy(alpha = 0.9f),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Watch Live",
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    onClick = onWatch,
                    modifier = Modifier.fillMaxWidth()
                )
                ActionButton(
                    text = if (channel.isFavorite) "Saved" else "Save Channel",
                    icon = if (channel.isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    primary = false,
                    onClick = onToggleFavorite,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun LoadMoreChannelsButton(
    loadedCount: Int,
    totalCount: Int,
    loading: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = BgSurface,
                contentColor = TextPrimary,
                focusedContainerColor = AccentRed,
                focusedContentColor = TextPrimary
            ),
            scale = tvCardScale(1.03f),
            border = ClickableSurfaceDefaults.border(
                border = Border.None,
                focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
            ),
            glow = tvCardGlow(elevation = 10.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        color = TextPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Loading next channels…",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Load More Channels ($loadedCount of $totalCount)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun EpgTimeGridSection(
    grid: EpgGridData,
    windowOffsetHours: Int,
    onSelectWindowOffset: (Int) -> Unit,
    focusedChannel: ChannelItem,
    focusedProgram: EpgProgram?,
    onFocusProgram: (ChannelItem, EpgProgram?) -> Unit,
    onWatchChannel: (ChannelItem) -> Unit,
    onToggleFavorite: (ChannelItem) -> Unit
) {
    val windowHours = 3
    val clampedOffset = windowOffsetHours.coerceIn(0, 3)
    val windowStartTs = grid.startTs + clampedOffset * 3600L
    val windowDurationSec = windowHours * 3600L
    val windowEndTs = windowStartTs + windowDurationSec
    val channelColWidth = 184.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Focused program detail strip (borderless elevated surface)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(BgSurface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgDeep),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.LiveTv,
                    contentDescription = null,
                    tint = TextMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(24.dp)
                )
                StalkerAsyncImage(
                    url = focusedChannel.logo,
                    contentDescription = focusedChannel.name,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(5.dp),
                    contentScale = ContentScale.Fit
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (focusedChannel.number > 0) {
                        Text(
                            text = "CH ${focusedChannel.number}",
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentRedBright,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = focusedChannel.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (focusedChannel.hd) {
                        Text(
                            text = "HD",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(BgElevated)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    val startTs = focusedProgram?.startTs ?: focusedChannel.nowPlaying?.startTs ?: 0L
                    val endTs = focusedProgram?.endTs ?: focusedChannel.nowPlaying?.endTs ?: 0L
                    if (startTs > 0L && endTs > startTs) {
                        val isAiringNow = startTs <= grid.nowTs && grid.nowTs < endTs
                        if (isAiringNow) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(AccentRed.copy(alpha = 0.22f))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(AccentRed)
                                )
                                Text(
                                    text = "ON NOW",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary
                                )
                            }
                        }
                        Text(
                            text = "${formatClockTime(startTs)} – ${formatClockTime(endTs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    }
                }

                val progTitle = focusedProgram?.title
                    ?: focusedChannel.nowPlaying?.title
                    ?: "Live Broadcast"
                val progDesc = focusedProgram?.description?.ifBlank {
                    focusedChannel.nowPlaying?.description.orEmpty()
                } ?: focusedChannel.nowPlaying?.description.orEmpty()

                Text(
                    text = progTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (progDesc.isNotBlank()) {
                    Text(
                        text = progDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ActionButton(
                    text = "Watch Live",
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    onClick = { onWatchChannel(focusedChannel) }
                )
                ActionButton(
                    text = if (focusedChannel.isFavorite) "Saved" else "Save",
                    icon = if (focusedChannel.isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    primary = false,
                    onClick = { onToggleFavorite(focusedChannel) }
                )
            }
        }

        // Time header bar with Now / +1h / +2h / +3h quick jump
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(BgSurface)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.width(channelColWidth)) {
                Text(
                    text = "CHANNELS",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
            }

            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (slot in 0 until windowHours) {
                    val slotTs = windowStartTs + slot * 3600L
                    val relHours = clampedOffset + slot
                    val relLabel = if (relHours == 0) "Now" else "+${relHours}h"
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = relLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (relHours == 0) AccentRedBright else TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = formatClockTime(slotTs),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TimeWindowPill("Now", clampedOffset == 0) { onSelectWindowOffset(0) }
                TimeWindowPill("+1h", clampedOffset == 1) { onSelectWindowOffset(1) }
                TimeWindowPill("+2h", clampedOffset == 2) { onSelectWindowOffset(2) }
                TimeWindowPill("+3h", clampedOffset == 3) { onSelectWindowOffset(3) }
            }
        }

        // Scrollable channel timeline rows
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items = grid.rows, key = { it.channel.externalId }) { row ->
                EpgChannelTimelineRow(
                    row = row,
                    channelColWidth = channelColWidth,
                    windowStartTs = windowStartTs,
                    windowEndTs = windowEndTs,
                    nowTs = grid.nowTs,
                    onFocusProgram = { prog -> onFocusProgram(row.channel, prog) },
                    onWatchChannel = { onWatchChannel(row.channel) }
                )
            }
        }
    }
}

@Composable
private fun EpgChannelTimelineRow(
    row: EpgChannelRow,
    channelColWidth: androidx.compose.ui.unit.Dp,
    windowStartTs: Long,
    windowEndTs: Long,
    nowTs: Long,
    onFocusProgram: (EpgProgram?) -> Unit,
    onWatchChannel: () -> Unit
) {
    val ch = row.channel
    val rowHeight = 58.dp
    val windowSpan = (windowEndTs - windowStartTs).coerceAtLeast(1L).toFloat()
    val visiblePrograms = remember(row.programs, windowStartTs, windowEndTs) {
        row.programs.filter { it.endTs > windowStartTs && it.startTs < windowEndTs }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val chShape = RoundedCornerShape(8.dp)
        Surface(
            onClick = onWatchChannel,
            modifier = Modifier
                .width(channelColWidth)
                .fillMaxHeight()
                .onFocusChanged { if (it.isFocused) onFocusProgram(visiblePrograms.firstOrNull()) },
            shape = ClickableSurfaceDefaults.shape(shape = chShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = BgSurface,
                contentColor = TextPrimary,
                focusedContainerColor = BgElevated,
                focusedContentColor = TextPrimary
            ),
            scale = tvCardScale(1.03f),
            border = tvCardBorder(shape = chShape, focusedWidth = 2.dp),
            glow = tvCardGlow(elevation = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(BgDeep),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LiveTv,
                        contentDescription = null,
                        tint = TextMuted.copy(alpha = 0.4f),
                        modifier = Modifier.size(18.dp)
                    )
                    StalkerAsyncImage(
                        url = ch.logo,
                        contentDescription = ch.name,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(3.dp),
                        contentScale = ContentScale.Fit
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (ch.number > 0) "${ch.number} • ${ch.name}" else ch.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = ch.categoryTitle.ifBlank { "Live TV" },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(8.dp))
                .background(BgSurface.copy(alpha = 0.65f))
        ) {
            val totalWidth = maxWidth

            if (visiblePrograms.isEmpty()) {
                val blockShape = RoundedCornerShape(8.dp)
                Surface(
                    onClick = onWatchChannel,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(2.dp)
                        .onFocusChanged { if (it.isFocused) onFocusProgram(null) },
                    shape = ClickableSurfaceDefaults.shape(shape = blockShape),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = BgElevated.copy(alpha = 0.6f),
                        contentColor = TextPrimary,
                        focusedContainerColor = Color(0xFF283044),
                        focusedContentColor = TextPrimary
                    ),
                    scale = tvCardScale(1.01f),
                    border = tvCardBorder(shape = blockShape, focusedWidth = 2.dp),
                    glow = tvCardGlow(elevation = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = ch.nowPlaying?.title?.ifBlank { "Live Broadcast — Press OK to Watch" }
                                ?: "Live Broadcast — Press OK to Watch",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentRedBright,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                for (prog in visiblePrograms) {
                    val clippedStart = prog.startTs.coerceAtLeast(windowStartTs)
                    val clippedEnd = prog.endTs.coerceAtMost(windowEndTs)
                    if (clippedEnd <= clippedStart) continue
                    val startFrac = ((clippedStart - windowStartTs).toFloat() / windowSpan).coerceIn(0f, 0.98f)
                    val maxWidthFrac = (1f - startFrac).coerceAtLeast(0.02f)
                    val widthFrac = ((clippedEnd - clippedStart).toFloat() / windowSpan)
                        .coerceIn(0.02f, maxWidthFrac)
                    val startOffset = totalWidth * startFrac
                    val remainingWidth = (totalWidth - startOffset).coerceAtLeast(1.dp)
                    val blockWidth = (totalWidth * widthFrac)
                        .coerceAtLeast(42.dp)
                        .coerceAtMost(remainingWidth)
                    val isLiveNow = prog.startTs <= nowTs && nowTs < prog.endTs
                    val blockShape = RoundedCornerShape(7.dp)

                    Surface(
                        onClick = onWatchChannel,
                        modifier = Modifier
                            .offset(x = startOffset)
                            .width(blockWidth)
                            .fillMaxHeight()
                            .padding(horizontal = 2.dp, vertical = 2.dp)
                            .onFocusChanged { if (it.isFocused) onFocusProgram(prog) },
                        shape = ClickableSurfaceDefaults.shape(shape = blockShape),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isLiveNow) Color(0xFF281822) else BgElevated,
                            contentColor = TextPrimary,
                            focusedContainerColor = if (isLiveNow) Color(0xFF3E1B24) else Color(0xFF2B3449),
                            focusedContentColor = TextPrimary
                        ),
                        scale = tvCardScale(1.02f),
                        border = ClickableSurfaceDefaults.border(
                            border = Border.None,
                            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = blockShape)
                        ),
                        glow = tvCardGlow(elevation = 10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = prog.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${formatClockTime(prog.startTs)} – ${formatClockTime(prog.endTs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLiveNow) AccentRedBright else TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (nowTs in windowStartTs..windowEndTs) {
                val nowFrac = ((nowTs - windowStartTs).toFloat() / windowSpan).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .offset(x = totalWidth * nowFrac)
                        .width(2.5.dp)
                        .fillMaxHeight()
                        .background(AccentRed)
                )
            }
        }
    }
}

@Composable
private fun ModeToggleChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AccentRed else BgSurface,
            contentColor = TextPrimary,
            focusedContainerColor = if (selected) AccentRedBright else BgElevated,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.05f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        ),
        glow = tvCardGlow(elevation = 10.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TextPrimary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun TimeWindowPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(6.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) AccentRed else BgElevated,
            contentColor = TextPrimary,
            focusedContainerColor = if (selected) AccentRedBright else Color(0xFF2F384E),
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.06f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun EmptyLiveState() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.LiveTv,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = "No live channels available",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            Text(
                text = "Update your library in Settings or choose another group.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted
            )
        }
    }
}

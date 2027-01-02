package com.stalkerott.firetv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.model.Category
import com.stalkerott.firetv.model.ScopedSearchTarget
import com.stalkerott.firetv.model.SyncState
import com.stalkerott.firetv.model.VodItem
import com.stalkerott.firetv.ui.components.ActionButton
import com.stalkerott.firetv.ui.components.CategoryChip
import com.stalkerott.firetv.ui.components.GroupFilterDialog
import com.stalkerott.firetv.ui.components.GroupFilterTrigger
import com.stalkerott.firetv.ui.components.PortalStatusCard
import com.stalkerott.firetv.ui.components.PosterCard
import com.stalkerott.firetv.ui.components.ToastTone
import com.stalkerott.firetv.ui.components.filterCategoriesByQuery
import com.stalkerott.firetv.ui.components.tvCardGlow
import com.stalkerott.firetv.ui.components.tvCardScale
import com.stalkerott.firetv.ui.theme.AccentRed
import com.stalkerott.firetv.ui.theme.AccentRedBright
import com.stalkerott.firetv.ui.theme.BgDeep
import com.stalkerott.firetv.ui.theme.BgElevated
import com.stalkerott.firetv.ui.theme.BgSurface
import com.stalkerott.firetv.ui.theme.BorderSubtle
import com.stalkerott.firetv.ui.theme.FocusBorderWhite
import com.stalkerott.firetv.ui.theme.TextMuted
import com.stalkerott.firetv.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class SortOption(
    val key: String,
    val label: String
)

private val VodSortOptions = listOf(
    SortOption("recent", "Newest"),
    SortOption("rating", "Rating"),
    SortOption("title", "A–Z")
)

@Composable
fun VodBrowseScreen(
    navigationEnabled: Boolean = true,
    kind: String,
    repository: CatalogRepository,
    catalogVersion: Int,
    favoritesVersion: Int,
    adultUnlocked: Boolean,
    activeProfileId: Long,
    syncState: SyncState,
    onOpenDetail: (kind: String, externalId: String) -> Unit,
    onOpenSearch: (ScopedSearchTarget) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onShowToast: (String, ToastTone) -> Unit
) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val groupsListState = rememberLazyListState()
    val activePortalProfile by repository.activePortalProfile.collectAsState()
    val activePortalId = activePortalProfile.id

    var categories by remember(kind) { mutableStateOf<List<Category>>(emptyList()) }
    var selectedCategoryId by rememberSaveable(kind, activePortalId) {
        mutableStateOf<String?>(repository.getLastVodCategoryId(kind))
    }
    var groupFilterQuery by rememberSaveable(kind, activePortalId) { mutableStateOf("") }
    var showGroupFilterDialog by remember(kind) { mutableStateOf(false) }
    var selectedSort by rememberSaveable(kind) { mutableStateOf("recent") }
    var lastLoadedFilterKey by rememberSaveable(kind) { mutableStateOf("") }
    var items by remember(kind) { mutableStateOf<List<VodItem>>(emptyList()) }
    var hasMore by remember(kind) { mutableStateOf(false) }
    var totalKnown by remember(kind) { mutableIntStateOf(0) }
    var initialLoading by remember(kind) { mutableStateOf(true) }
    var loadingMore by remember(kind) { mutableStateOf(false) }
    var managingGroup by remember(kind) { mutableStateOf<Category?>(null) }
    val firstItemFocusRequester = remember(kind) { FocusRequester() }
    var lastFocusedItemId by rememberSaveable(kind, activePortalId) { mutableStateOf<String?>(null) }
    val entryFocusItemId = items.firstOrNull { it.externalId == lastFocusedItemId }?.externalId
        ?: items.firstOrNull()?.externalId
    var initialItemFocusApplied by remember(kind) { mutableStateOf(false) }
    val selectedGroupFocusRequester = remember(kind) { FocusRequester() }
    var contentFocused by remember { mutableStateOf(false) }
    var groupsFocused by remember { mutableStateOf(false) }

    BackHandler(enabled = navigationEnabled && contentFocused && !groupsFocused) {
        scope.launch {
            val index = filteredGroupIndex(categories, selectedCategoryId, groupFilterQuery)
            groupsListState.scrollToItem(index)
            delay(60L)
            runCatching { selectedGroupFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(kind, activePortalId, selectedCategoryId) {
        repository.refreshCategoryInBackground(kind, selectedCategoryId)
    }

    // Restore the last poster on tab re-entry; cold entry starts at the first poster.
    LaunchedEffect(kind, initialLoading, items.isNotEmpty()) {
        if (!initialItemFocusApplied && !initialLoading && items.isNotEmpty()) {
            val index = items.indexOfFirst { it.externalId == entryFocusItemId }.coerceAtLeast(0)
            gridState.scrollToItem(index)
            delay(100L)
            runCatching { firstItemFocusRequester.requestFocus() }
        }
    }

    fun selectCategory(categoryId: String?) {
        if (selectedCategoryId != categoryId) {
            selectedCategoryId = categoryId
            repository.setLastVodCategoryId(kind, categoryId)
        }
    }

    LaunchedEffect(kind, activePortalId, catalogVersion, adultUnlocked) {
        val loaded = repository.getVodCategories(kind)
        categories = loaded
        if (loaded.isNotEmpty() && selectedCategoryId != null && loaded.none { it.externalId == selectedCategoryId }) {
            selectedCategoryId = null
            repository.setLastVodCategoryId(kind, null)
        }
    }

    val filteredCategories = remember(categories, groupFilterQuery) {
        filterCategoriesByQuery(categories, groupFilterQuery)
    }

    // Keep the left sidebar scrolled to the active/restored category (e.g., Telugu Movies on relaunch)
    LaunchedEffect(filteredCategories, selectedCategoryId, groupFilterQuery) {
        val targetId = selectedCategoryId ?: return@LaunchedEffect
        val idx = filteredCategories.indexOfFirst { it.externalId == targetId }
        if (idx >= 0) {
            val offset = if (groupFilterQuery.isBlank()) 1 else 0
            val scrollTarget = (idx + offset - 2).coerceAtLeast(0)
            runCatching { groupsListState.scrollToItem(scrollTarget) }
        }
    }

    LaunchedEffect(kind, catalogVersion, adultUnlocked, activeProfileId, selectedCategoryId, selectedSort) {
        val currentFilterKey = "${selectedCategoryId.orEmpty()}|$selectedSort"
        val filterChanged = lastLoadedFilterKey.isNotEmpty() && lastLoadedFilterKey != currentFilterKey
        lastLoadedFilterKey = currentFilterKey

        initialLoading = true
        loadingMore = false
        if (filterChanged) {
            items = emptyList()
            hasMore = false
            totalKnown = 0
        }

        val restoreLimit = if (!filterChanged) {
            maxOf(items.size, gridState.firstVisibleItemIndex + CatalogRepository.UI_PAGE_SIZE).coerceIn(
                CatalogRepository.UI_PAGE_SIZE,
                1000
            )
        } else {
            CatalogRepository.UI_PAGE_SIZE
        }
        val firstPage = repository.loadVodPage(
            kind = kind,
            categoryExternalId = selectedCategoryId,
            sort = selectedSort,
            offset = 0,
            limit = restoreLimit,
            profileId = activeProfileId
        )
        items = firstPage.items
        hasMore = firstPage.hasMore
        totalKnown = firstPage.totalKnown
        initialLoading = false
        categories = repository.getVodCategories(kind)
        if (filterChanged &&
            firstPage.items.isNotEmpty() &&
            gridState.firstVisibleItemIndex > 0 &&
            gridState.layoutInfo.totalItemsCount > 0
        ) {
            runCatching { gridState.scrollToItem(0) }
        }
    }

    // Refresh favorite indicators in-place without jumping scroll position
    LaunchedEffect(favoritesVersion) {
        if (favoritesVersion == 0 || items.isEmpty()) return@LaunchedEffect
        val loadedIds = items.map { it.externalId }
        val refreshed = repository.refreshVodItemsInPlace(
            kind = kind,
            orderedIds = loadedIds,
            profileId = activeProfileId
        )
        if (refreshed.isNotEmpty()) {
            items = refreshed
        }
    }

    fun requestNextChunk() {
        if (loadingMore || initialLoading || !hasMore) return
        val categorySnapshot = selectedCategoryId
        val sortSnapshot = selectedSort
        val offsetSnapshot = items.size
        loadingMore = true
        scope.launch {
            val nextPage = repository.loadVodPage(
                kind = kind,
                categoryExternalId = categorySnapshot,
                sort = sortSnapshot,
                offset = offsetSnapshot,
                limit = CatalogRepository.UI_PAGE_SIZE,
                profileId = activeProfileId
            )
            if (categorySnapshot == selectedCategoryId && sortSnapshot == selectedSort) {
                val existingIds = items.mapTo(HashSet(items.size)) { it.externalId }
                val fresh = nextPage.items.filter { it.externalId !in existingIds }
                items = if (fresh.isEmpty()) items else items + fresh
                hasMore = nextPage.hasMore && (fresh.isNotEmpty() || nextPage.items.isNotEmpty())
                totalKnown = maxOf(totalKnown, nextPage.totalKnown, items.size)
                loadingMore = false
            }
        }
    }

    val nearEndOfGrid by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = gridState.layoutInfo.totalItemsCount
            totalItems > 0 && lastVisible >= totalItems - 8
        }
    }

    LaunchedEffect(nearEndOfGrid, hasMore, loadingMore, initialLoading, items.size) {
        if (nearEndOfGrid && hasMore && !loadingMore && !initialLoading && items.isNotEmpty()) {
            requestNextChunk()
        }
    }

    val screenTitle = if (kind == "series") "Series" else "Movies"
    val selectedCategory = remember(categories, selectedCategoryId) {
        categories.firstOrNull { it.externalId == selectedCategoryId }
    }
    val hasRatings = remember(items) { items.any { it.rating > 0.0 } }
    val availableSortOptions = remember(hasRatings) {
        if (hasRatings) VodSortOptions else VodSortOptions.filter { it.key != "rating" }
    }
    LaunchedEffect(hasRatings, initialLoading) {
        if (!initialLoading && !hasRatings && selectedSort == "rating") {
            selectedSort = "recent"
        }
    }
    val activeHeading = selectedCategory?.title ?: "All $screenTitle"
    val countBadge = when {
        initialLoading -> "Loading…"
        totalKnown > items.size -> "${items.size} of $totalKnown"
        else -> "${items.size} titles"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onFocusChanged { contentFocused = it.hasFocus }
            .focusProperties {
                onEnter = {
                    val target = if (entryFocusItemId != null) firstItemFocusRequester else selectedGroupFocusRequester
                    if (runCatching { target.requestFocus() }.getOrDefault(false)) {
                        cancelFocusChange()
                    }
                }
            }
            .focusGroup()
            .background(BgDeep)
            .padding(top = 18.dp)
    ) {
        // Header + Scoped Search + Sort Pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = activeHeading,
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = countBadge,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(BgSurface)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
                if (initialLoading || loadingMore) {
                    CircularProgressIndicator(
                        color = AccentRed,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VodToolbarPill(
                    label = if (selectedCategory != null) "Search Group" else "Search",
                    icon = Icons.Rounded.Search,
                    loading = false,
                    onClick = {
                        onOpenSearch(
                            ScopedSearchTarget(
                                kind = kind,
                                categoryExternalId = selectedCategoryId,
                                categoryTitle = activeHeading
                            )
                        )
                    }
                )

                availableSortOptions.forEach { option ->
                    CategoryChip(
                        label = option.label,
                        selected = selectedSort == option.key,
                        onClick = { selectedSort = option.key }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 2-Pane Video Club Layout: Persistent Vertical Groups Pane + 4-Column Poster Grid
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Left Vertical Video Club Groups Pane (Pinned first, Long-press OK to Pin/Hide/Search)
            Column(
                modifier = Modifier
                    .width(220.dp)
                    .onFocusChanged { groupsFocused = it.hasFocus }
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
                        item(key = "vod-group-all-$kind") {
                            VodGroupRow(
                                modifier = if (selectedCategoryId == null || categories.none { it.externalId == selectedCategoryId }) Modifier.focusRequester(selectedGroupFocusRequester) else Modifier,
                                title = "All $screenTitle",
                                count = null,
                                pinned = false,
                                selected = selectedCategoryId == null,
                                onClick = { selectCategory(null) },
                                onLongClick = null
                            )
                        }
                    }
                    items(items = filteredCategories, key = { "vg-${it.externalId}" }) { cat ->
                        VodGroupRow(
                            modifier = if (selectedCategoryId == cat.externalId || (groupFilterQuery.isNotBlank() && cat == filteredCategories.firstOrNull() && filteredCategories.none { it.externalId == selectedCategoryId })) Modifier.focusRequester(selectedGroupFocusRequester) else Modifier,
                            title = cat.title,
                            count = cat.count.takeIf { it > 0 },
                            pinned = cat.pinned,
                            selected = selectedCategoryId == cat.externalId,
                            onClick = { selectCategory(cat.externalId) },
                            onLongClick = { managingGroup = cat }
                        )
                    }
                    if (groupFilterQuery.isNotBlank() && filteredCategories.isEmpty()) {
                        item(key = "vod-group-empty-$kind") {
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

            // Right Pane: Poster Grid / Loading / Blocked-Portal Empty State
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                if (initialLoading && items.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = AccentRed)
                            Text(
                                text = "Loading $activeHeading…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMuted
                            )
                        }
                    }
                } else if (items.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (syncState.lastStatus == "error" || !syncState.lastError.isNullOrBlank()) {
                            PortalStatusCard(
                                errorCode = syncState.lastErrorCode,
                                errorMessage = syncState.lastError,
                                onOpenDiagnostics = onOpenDiagnostics
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (kind == "series") Icons.Rounded.Tv else Icons.Rounded.Movie,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = "No $screenTitle in $activeHeading",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Update your library to see titles here.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxSize()
                            .onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown || items.isEmpty()) return@onPreviewKeyEvent false
                                val delta = when (ev.key) {
                                    Key.MediaFastForward, Key.ChannelUp, Key.PageDown -> 8
                                    Key.MediaRewind, Key.ChannelDown, Key.PageUp -> -8
                                    else -> 0
                                }
                                if (delta != 0) {
                                    val target = (gridState.firstVisibleItemIndex + delta).coerceIn(0, items.lastIndex)
                                    scope.launch { gridState.scrollToItem(target) }
                                    true
                                } else false
                            },
                        contentPadding = PaddingValues(top = 4.dp, bottom = 18.dp, start = 2.dp, end = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        itemsIndexed(items = items, key = { _, vod -> "${vod.kind}-${vod.externalId}" }) { _, vod ->
                            PosterCard(
                                item = vod,
                                modifier = if (vod.externalId == entryFocusItemId) {
                                    Modifier.focusRequester(firstItemFocusRequester)
                                } else {
                                    Modifier
                                },
                                width = null,
                                onClick = { onOpenDetail(vod.kind, vod.externalId) },
                                onFocused = {
                                    lastFocusedItemId = vod.externalId
                                    initialItemFocusApplied = true
                                }
                            )
                        }

                        if (hasMore || loadingMore) {
                            item(
                                key = "load-more-$kind",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                LoadMoreChunkCard(
                                    loading = loadingMore,
                                    loadedCount = items.size,
                                    totalKnown = totalKnown,
                                    unitLabel = "titles",
                                    onClick = { requestNextChunk() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGroupFilterDialog) {
        GroupFilterDialog(
            title = "Filter $screenTitle Groups",
            initialQuery = groupFilterQuery,
            placeholder = "e.g., Telugu, Action, 4K",
            onApply = { groupFilterQuery = it },
            onDismiss = { showGroupFilterDialog = false }
        )
    }

    // Long-press OK Group Action Dialog (Pin / Hide / Search inside group)
    managingGroup?.let { group ->
        Dialog(onDismissRequest = { managingGroup = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BgSurface)
                    .border(1.5.dp, BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Pin, hide, or search this group.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ActionButton(
                        text = if (group.pinned) "Unpin" else "Pin to Top",
                        icon = Icons.Rounded.PushPin,
                        primary = true,
                        onClick = {
                            scope.launch {
                                repository.setCategoryPinned(kind, group.externalId, !group.pinned)
                                categories = repository.getVodCategories(kind)
                                onShowToast(
                                    if (!group.pinned) "Pinned ${group.title}" else "Unpinned ${group.title}",
                                    ToastTone.SUCCESS
                                )
                            }
                            managingGroup = null
                        }
                    )
                    ActionButton(
                        text = "Search Group",
                        icon = Icons.Rounded.Search,
                        primary = false,
                        onClick = {
                            managingGroup = null
                            onOpenSearch(
                                ScopedSearchTarget(
                                    kind = kind,
                                    categoryExternalId = group.externalId,
                                    categoryTitle = group.title
                                )
                            )
                        }
                    )
                    ActionButton(
                        text = "Hide",
                        icon = Icons.Rounded.VisibilityOff,
                        primary = false,
                        onClick = {
                            scope.launch {
                                repository.setCategoryHidden(kind, group.externalId, true)
                                if (selectedCategoryId == group.externalId) {
                                    selectCategory(null)
                                }
                                categories = repository.getVodCategories(kind)
                                onShowToast("Group hidden", ToastTone.INFO)
                            }
                            managingGroup = null
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun VodGroupRow(
    modifier: Modifier = Modifier,
    title: String,
    count: Int?,
    pinned: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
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
        glow = tvCardGlow()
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
private fun VodToolbarPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    loading: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(999.dp)
    Surface(
        onClick = onClick,
        enabled = !loading,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = BgSurface,
            contentColor = TextPrimary,
            focusedContainerColor = AccentRed,
            focusedContentColor = TextPrimary,
            disabledContainerColor = BgSurface.copy(alpha = 0.6f),
            disabledContentColor = TextMuted
        ),
        scale = tvCardScale(1.05f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        ),
        glow = tvCardGlow()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = AccentRedBright,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp)
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LoadMoreChunkCard(
    loading: Boolean,
    loadedCount: Int,
    totalKnown: Int,
    unitLabel: String,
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
            onClick = { if (!loading) onClick() },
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
            glow = tvCardGlow()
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
                        text = "Loading more…",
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
                        text = "Show More $unitLabel",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

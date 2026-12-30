package com.stalkerott.firetv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.model.PlayTarget
import com.stalkerott.firetv.model.ScopedSearchTarget
import com.stalkerott.firetv.model.SearchResults
import com.stalkerott.firetv.ui.components.ActionButton
import com.stalkerott.firetv.ui.components.CategoryChip
import com.stalkerott.firetv.ui.components.LiveChannelCard
import com.stalkerott.firetv.ui.components.PosterCard
import com.stalkerott.firetv.ui.components.SectionHeader
import com.stalkerott.firetv.ui.components.rememberVoiceInputLauncher
import com.stalkerott.firetv.ui.components.tvCardGlow
import com.stalkerott.firetv.ui.components.tvCardScale
import com.stalkerott.firetv.ui.theme.AccentRed
import com.stalkerott.firetv.ui.theme.AccentRedBright
import com.stalkerott.firetv.ui.theme.BgDeep
import com.stalkerott.firetv.ui.theme.BgElevated
import com.stalkerott.firetv.ui.theme.BgSurface
import com.stalkerott.firetv.ui.theme.BorderSubtle
import com.stalkerott.firetv.ui.theme.FocusBorderWhite
import com.stalkerott.firetv.ui.theme.SuccessGreen
import com.stalkerott.firetv.ui.theme.TextMuted
import com.stalkerott.firetv.ui.theme.TextPrimary
import kotlinx.coroutines.delay

private val KeyboardGridRows = listOf(
    listOf("A", "B", "C", "D", "E", "F"),
    listOf("G", "H", "I", "J", "K", "L"),
    listOf("M", "N", "O", "P", "Q", "R"),
    listOf("S", "T", "U", "V", "W", "X"),
    listOf("Y", "Z", "0", "1", "2", "3"),
    listOf("4", "5", "6", "7", "8", "9")
)

private enum class SearchKindFilter(val label: String, val kinds: Set<String>) {
    ALL("All", setOf("live", "movie", "series")),
    LIVE("Live TV", setOf("live")),
    MOVIES("Movies", setOf("movie")),
    SERIES("Series", setOf("series"))
}

@Composable
fun SearchScreen(
    repository: CatalogRepository,
    catalogVersion: Int,
    favoritesVersion: Int,
    adultUnlocked: Boolean,
    activeProfileId: Long,
    initialScope: ScopedSearchTarget? = null,
    onClearInitialScope: () -> Unit = {},
    onPlayRequest: (PlayTarget) -> Unit,
    onOpenDetail: (kind: String, externalId: String) -> Unit
) {
    val portalConfig by repository.portalConfig.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var activeFilter by rememberSaveable { mutableStateOf(SearchKindFilter.ALL) }
    var activeScope by remember(initialScope) { mutableStateOf(initialScope) }
    var results by remember { mutableStateOf<SearchResults?>(null) }
    var searchingRemote by remember { mutableStateOf(false) }
    var recentSearches by remember { mutableStateOf(repository.getRecentSearches()) }
    var showSystemKeyboardDialog by remember { mutableStateOf(false) }
    var voiceFallbackHint by remember { mutableStateOf(false) }
    val launchVoiceSearch = rememberVoiceInputLauncher(
        prompt = "Speak channel, movie, or series title",
        onResult = { spoken ->
            voiceFallbackHint = false
            query = spoken
        },
        onFallbackToKeyboard = {
            voiceFallbackHint = true
            showSystemKeyboardDialog = true
        }
    )

    val effectiveKinds = remember(activeScope, activeFilter) {
        val scoped = activeScope
        if (scoped != null) {
            setOf(scoped.kind)
        } else {
            activeFilter.kinds
        }
    }

    LaunchedEffect(
        query,
        effectiveKinds,
        activeScope?.categoryExternalId,
        catalogVersion,
        favoritesVersion,
        adultUnlocked,
        activeProfileId,
        portalConfig.isConfigured
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            results = null
            searchingRemote = false
            return@LaunchedEffect
        }
        searchingRemote = false
        delay(100L)
        results = repository.searchWithRemoteFallback(
            query = trimmed,
            includeRemote = false,
            profileId = activeProfileId,
            kinds = effectiveKinds,
            categoryExternalId = activeScope?.categoryExternalId
        )

        val wantsVodRemote = ("movie" in effectiveKinds || "series" in effectiveKinds)
        if (trimmed.length >= 3 && portalConfig.isConfigured && wantsVodRemote) {
            searchingRemote = true
            try {
                delay(180L)
                results = repository.searchWithRemoteFallback(
                    query = trimmed,
                    includeRemote = true,
                    profileId = activeProfileId,
                    kinds = effectiveKinds,
                    categoryExternalId = activeScope?.categoryExternalId
                )
            } finally {
                searchingRemote = false
            }
        }
    }

    fun recordCurrentQuery() {
        val clean = query.trim()
        if (clean.length >= 2) {
            repository.addRecentSearch(clean)
            recentSearches = repository.getRecentSearches()
        }
    }

    val currentResults = results
    val totalMatches = if (currentResults != null) {
        currentResults.live.size + currentResults.movies.size + currentResults.series.size
    } else {
        0
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .padding(top = 18.dp, bottom = 18.dp, start = 24.dp, end = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // LEFT COLUMN: TV-Native Compact 6x6 D-pad Keyboard + System Keyboard Trigger + Recents
        Column(
            modifier = Modifier
                .width(276.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Click-to-edit display bar (never traps D-pad with automatic Fire OS soft keyboard!)
            val barShape = RoundedCornerShape(10.dp)
            Surface(
                onClick = { showSystemKeyboardDialog = true },
                modifier = Modifier.fillMaxWidth(),
                shape = ClickableSurfaceDefaults.shape(shape = barShape),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = BgSurface,
                    contentColor = TextPrimary,
                    focusedContainerColor = BgElevated,
                    focusedContentColor = TextPrimary
                ),
                scale = tvCardScale(1.02f),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(1.dp, BorderSubtle), shape = barShape),
                    focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = barShape)
                ),
                glow = tvCardGlow()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = AccentRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (query.isEmpty()) "Search channels, movies, and series…" else query,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (query.isEmpty()) TextMuted else TextPrimary,
                        fontWeight = if (query.isEmpty()) FontWeight.Normal else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Rounded.Keyboard,
                        contentDescription = "System keyboard",
                        tint = TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Action strip: Voice, Space, Backspace, Clear
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QuickKeyIconTile(
                    icon = Icons.Rounded.Mic,
                    contentDescription = "Voice search",
                    modifier = Modifier.weight(0.85f),
                    onClick = launchVoiceSearch
                )
                QuickKeyTile(
                    label = "Space",
                    modifier = Modifier.weight(1.1f),
                    accent = true,
                    onClick = {
                        if (query.isNotEmpty() && !query.endsWith(" ")) query += " "
                    }
                )
                QuickKeyIconTile(
                    icon = Icons.AutoMirrored.Rounded.Backspace,
                    contentDescription = "Backspace",
                    modifier = Modifier.weight(0.85f),
                    onClick = {
                        if (query.isNotEmpty()) query = query.dropLast(1)
                    }
                )
                QuickKeyTile(
                    label = "Clear",
                    modifier = Modifier.weight(0.85f),
                    danger = true,
                    onClick = { query = "" }
                )
            }

            // Compact 6x6 D-pad letter+number grid (max 3-4 clicks to any key!)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                KeyboardGridRows.forEach { rowChars ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        rowChars.forEach { ch ->
                            QuickKeyTile(
                                label = ch,
                                modifier = Modifier.weight(1f),
                                onClick = { query += ch.lowercase() }
                            )
                        }
                    }
                }
            }

            // Recent Searches quick recall
            if (recentSearches.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Recent",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    }
                    QuickKeyTile(
                        label = "Clear",
                        modifier = Modifier.width(56.dp),
                        onClick = {
                            repository.clearRecentSearches()
                            recentSearches = emptyList()
                        }
                    )
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(recentSearches, key = { "rec-$it" }) { recent ->
                        CategoryChip(
                            label = recent,
                            selected = query.equals(recent, ignoreCase = true),
                            onClick = { query = recent }
                        )
                    }
                }
            }
        }

        // RIGHT COLUMN: Scoped / Global Filter Chips + Speed Pill + Live/Movie/Series Results
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top filter bar + latency badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val scoped = activeScope
                    if (scoped != null) {
                        CategoryChip(
                            label = "In: ${scoped.categoryTitle}  ×",
                            selected = true,
                            onClick = {
                                activeScope = null
                                onClearInitialScope()
                            }
                        )
                    } else {
                        SearchKindFilter.entries.forEach { filter ->
                            CategoryChip(
                                label = filter.label,
                                selected = activeFilter == filter,
                                onClick = { activeFilter = filter }
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (searchingRemote) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(BgSurface)
                                .border(1.dp, AccentRed.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CircularProgressIndicator(
                                color = AccentRed,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Searching…",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }

                    if (currentResults != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(BgSurface)
                                .border(1.dp, SuccessGreen.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "$totalMatches ${if (totalMatches == 1) "result" else "results"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = SuccessGreen,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Results area
            if (query.isBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = if (activeScope != null) {
                                "Searching in ${activeScope?.categoryTitle}"
                            } else {
                                "Search Channels, Movies & Series"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary
                        )
                    }
                }
            } else if (currentResults != null && totalMatches == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (searchingRemote) {
                            CircularProgressIndicator(
                                color = AccentRed,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "Searching for \"${query.trim()}\"…",
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = "No results for \"${query.trim()}\"",
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary
                            )
                            if (activeScope != null) {
                                ActionButton(
                                    text = "Search All",
                                    primary = true,
                                    onClick = {
                                        activeScope = null
                                        onClearInitialScope()
                                    }
                                )
                            } else {
                                Text(
                                    text = "Try another title, person, or channel.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }
            } else if (currentResults != null) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (currentResults.live.isNotEmpty()) {
                        item(key = "search-live") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SectionHeader(
                                    title = "Live TV",
                                    badge = "${currentResults.live.size}"
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(items = currentResults.live, key = { "slive-${it.externalId}" }) { ch ->
                                        LiveChannelCard(
                                            channel = ch,
                                            onClick = {
                                                recordCurrentQuery()
                                                onPlayRequest(
                                                    PlayTarget(
                                                        itemType = "live",
                                                        externalId = ch.externalId,
                                                        cmd = ch.cmd,
                                                        title = ch.name,
                                                        poster = ch.logo,
                                                        categoryExternalId = ch.categoryExternalId.ifBlank { null }
                                                    )
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (currentResults.movies.isNotEmpty()) {
                        item(key = "search-movies") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SectionHeader(
                                    title = "Movies",
                                    badge = "${currentResults.movies.size}"
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(items = currentResults.movies, key = { "smovie-${it.externalId}" }) { movie ->
                                        PosterCard(
                                            item = movie,
                                            onClick = {
                                                recordCurrentQuery()
                                                onOpenDetail("movie", movie.externalId)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (currentResults.series.isNotEmpty()) {
                        item(key = "search-series") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SectionHeader(
                                    title = "Series",
                                    badge = "${currentResults.series.size}"
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(items = currentResults.series, key = { "sseries-${it.externalId}" }) { show ->
                                        PosterCard(
                                            item = show,
                                            onClick = {
                                                recordCurrentQuery()
                                                onOpenDetail("series", show.externalId)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSystemKeyboardDialog) {
        SearchInputDialog(
            initialValue = query,
            showVoiceFallbackHint = voiceFallbackHint,
            onVoiceClick = launchVoiceSearch,
            onDismiss = {
                showSystemKeyboardDialog = false
                voiceFallbackHint = false
            },
            onApply = { typed ->
                query = typed
                showSystemKeyboardDialog = false
                voiceFallbackHint = false
            }
        )
    }
}

@Composable
private fun SearchInputDialog(
    initialValue: String,
    showVoiceFallbackHint: Boolean,
    onVoiceClick: () -> Unit,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    var draft by remember(initialValue) { mutableStateOf(initialValue) }
    val fieldFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { fieldFocusRequester.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(BgSurface)
                .border(1.5.dp, BorderSubtle, RoundedCornerShape(14.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Search",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(fieldFocusRequester),
                singleLine = true,
                textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp),
                placeholder = { Text("Channel, movie, series, or genre…", color = TextMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onApply(draft) }),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedContainerColor = BgElevated,
                    unfocusedContainerColor = BgDeep,
                    cursorColor = AccentRed,
                    focusedBorderColor = FocusBorderWhite,
                    unfocusedBorderColor = BorderSubtle
                )
            )
            if (showVoiceFallbackHint) {
                Text(
                    text = "Tip: Hold your remote's Mic button while typing to dictate.",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                ActionButton(
                    text = "Voice",
                    icon = Icons.Rounded.Mic,
                    primary = false,
                    onClick = onVoiceClick
                )
                ActionButton(text = "Cancel", primary = false, onClick = onDismiss)
                ActionButton(text = "Search", primary = true, onClick = { onApply(draft) })
            }
        }
    }
}

@Composable
private fun QuickKeyTile(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    accent: Boolean = false,
    danger: Boolean = false
) {
    val shape = RoundedCornerShape(7.dp)
    val bg = when {
        danger -> AccentRed.copy(alpha = 0.28f)
        accent -> BgElevated
        else -> BgSurface
    }
    Surface(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = bg,
            contentColor = TextPrimary,
            focusedContainerColor = if (danger) AccentRed else AccentRedBright,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.06f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        ),
        glow = tvCardGlow()
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickKeyIconTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(7.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = BgElevated,
            contentColor = TextPrimary,
            focusedContainerColor = AccentRedBright,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.06f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        ),
        glow = tvCardGlow()
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = TextPrimary,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

package com.stalkerott.firetv.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.model.PlayTarget
import com.stalkerott.firetv.model.PortalProfile
import com.stalkerott.firetv.model.ScopedSearchTarget
import com.stalkerott.firetv.model.SyncState
import com.stalkerott.firetv.ui.components.StalkerImageLoader
import com.stalkerott.firetv.ui.components.SyncProgressBanner
import com.stalkerott.firetv.ui.components.ToastData
import com.stalkerott.firetv.ui.components.ToastOverlay
import com.stalkerott.firetv.ui.components.ToastTone
import com.stalkerott.firetv.ui.screens.DetailScreen
import com.stalkerott.firetv.ui.screens.HomeScreen
import com.stalkerott.firetv.ui.screens.LiveTvScreen
import com.stalkerott.firetv.ui.screens.MyListScreen
import com.stalkerott.firetv.ui.screens.SearchScreen
import com.stalkerott.firetv.ui.screens.SettingsScreen
import com.stalkerott.firetv.ui.screens.VodBrowseScreen
import com.stalkerott.firetv.ui.theme.AccentRed
import com.stalkerott.firetv.ui.theme.BgDeep
import com.stalkerott.firetv.ui.theme.BgElevated
import com.stalkerott.firetv.ui.theme.FocusBorderWhite
import com.stalkerott.firetv.ui.theme.StalkerOttTheme
import com.stalkerott.firetv.ui.theme.TextMuted
import com.stalkerott.firetv.ui.theme.TextPrimary
import com.stalkerott.firetv.ui.theme.TvBringIntoViewSpec
import com.stalkerott.firetv.ui.theme.WarningAmber
import com.stalkerott.firetv.ui.theme.parseHexColor
import kotlinx.coroutines.delay
import java.util.Locale

private val RAIL_COLLAPSED_WIDTH = 72.dp
private val RAIL_EXPANDED_WIDTH = 232.dp

/**
 * TV lookahead BringIntoViewSpec: pivots focused items ~24% from the leading edge so upcoming
 * rows/cards are pre-scrolled on screen before D-pad focus ever reaches the viewport edge.
 * Tall items (>72% of container size) fall back to the default spec to avoid jumpy scrolling.
 */
private val TvPivotBringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float
    ): Float {
        if (size <= 0f || containerSize <= 0f) return 0f
        if (size > containerSize * 0.72f) {
            val trailingEdge = offset + size
            return when {
                offset >= 0f && trailingEdge <= containerSize -> 0f
                offset < 0f && trailingEdge > containerSize -> 0f
                kotlin.math.abs(offset) < kotlin.math.abs(trailingEdge - containerSize) -> offset
                else -> trailingEdge - containerSize
            }
        }
        val initialTargetForLeadingEdge = containerSize * 0.24f
        val targetForLeadingEdge = if (size <= containerSize &&
            (containerSize - initialTargetForLeadingEdge) < size
        ) {
            containerSize - size
        } else {
            initialTargetForLeadingEdge
        }
        return offset - targetForLeadingEdge
    }
}

private enum class NavDestination(
    val label: String,
    val icon: ImageVector
) {
    SEARCH("Search", Icons.Rounded.Search),
    HOME("Home", Icons.Rounded.Home),
    LIVE("Live TV", Icons.Rounded.LiveTv),
    MOVIES("Movies", Icons.Rounded.Movie),
    SERIES("Series", Icons.Rounded.Tv),
    MY_LIST("My List", Icons.Rounded.Bookmark),
    SETTINGS("Settings", Icons.Rounded.Settings);

    companion object {
        private val RESTORABLE = setOf(HOME, LIVE, MOVIES, SERIES, MY_LIST)

        fun fromPersisted(name: String?): NavDestination? =
            entries.firstOrNull { it.name == name && it in RESTORABLE }

        fun isRestorable(dest: NavDestination): Boolean = dest in RESTORABLE
    }
}

private data class DetailRoute(
    val kind: String,
    val externalId: String
)

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun StalkerOttApp(
    repository: CatalogRepository,
    onPlayRequest: (PlayTarget) -> Unit,
) {
    StalkerOttTheme {
        val context = LocalContext.current
        val catalogVersion by repository.catalogVersion.collectAsState()
        val favoritesVersion by repository.favoritesVersion.collectAsState()
        val progressVersion by repository.progressVersion.collectAsState()
        val epgVersion by repository.epgVersion.collectAsState()
        val adultUnlocked by repository.adultUnlocked.collectAsState()
        val epgOffsetHours by repository.epgOffsetHours.collectAsState()
        val lastLiveCategoryId by repository.lastLiveCategoryId.collectAsState()
        val activeProfileId by repository.activeProfileId.collectAsState()
        val activePortalProfile by repository.activePortalProfile.collectAsState()
        val syncState by repository.syncState.collectAsState()
        val portalConfig by repository.portalConfig.collectAsState()

        var selectedDestination by rememberSaveable {
            val restored = if (portalConfig.isConfigured) {
                NavDestination.fromPersisted(repository.getLastNavDestination())
            } else {
                null
            }
            mutableStateOf(restored ?: NavDestination.HOME)
        }
        LaunchedEffect(selectedDestination) {
            if (NavDestination.isRestorable(selectedDestination)) {
                repository.setLastNavDestination(selectedDestination.name)
            }
        }
        var activeDetail by remember { mutableStateOf<DetailRoute?>(null) }
        var settingsInitialTab by remember { mutableStateOf("portal") }
        var scopedSearchTarget by remember { mutableStateOf<ScopedSearchTarget?>(null) }
        // Held in a MutableState read only inside BackHandler (not during root composition)
        // so moving focus along the sidebar never recomposes the underlying screen.
        val railFocusedState = remember { mutableStateOf(false) }
        var railFocusUnlocked by remember { mutableStateOf(false) }
        var toast by remember { mutableStateOf<ToastData?>(null) }
        var wasSyncing by remember { mutableStateOf(false) }
        var lastBackPressMs by remember { mutableLongStateOf(0L) }
        var pendingContentFocusNonce by remember { mutableStateOf(0) }
        var searchOrigin by remember { mutableStateOf<NavDestination?>(null) }

        val contentFocusRequester = remember { FocusRequester() }
        val railFocusRequesters = remember {
            NavDestination.entries.associateWith { FocusRequester() }
        }

        fun showToast(message: String, tone: ToastTone = ToastTone.INFO) {
            toast = ToastData(message = message, tone = tone)
        }

        fun navigateToSettings(tab: String) {
            activeDetail = null
            settingsInitialTab = tab
            railFocusUnlocked = true
            selectedDestination = NavDestination.SETTINGS
            pendingContentFocusNonce += 1
        }

        fun navigateToScopedSearch(target: ScopedSearchTarget) {
            searchOrigin = selectedDestination
            activeDetail = null
            scopedSearchTarget = target
            railFocusUnlocked = true
            selectedDestination = NavDestination.SEARCH
            pendingContentFocusNonce += 1
        }

        // Keep Coil image loader's portal-host header scope synchronized with portalConfig
        LaunchedEffect(portalConfig) {
            StalkerImageLoader.updatePortalConfig(portalConfig)
        }

        // Safety unlock so nav rail is always reachable via D-pad Left even if Home finishes slowly
        LaunchedEffect(Unit) {
            delay(750L)
            railFocusUnlocked = true
        }

        // Transfer focus cleanly into content whenever user selects a tab or jumps via deep action
        LaunchedEffect(pendingContentFocusNonce) {
            if (pendingContentFocusNonce > 0) {
                delay(60L)
                runCatching { contentFocusRequester.requestFocus() }
            }
        }

        // Notify user when a non-cancelling background sync finishes across screen transitions
        LaunchedEffect(syncState.inProgress, syncState.lastStatus, syncState.lastError) {
            if (syncState.inProgress) {
                wasSyncing = true
            } else if (wasSyncing) {
                wasSyncing = false
                if (syncState.lastStatus == "completed") {
                    showToast("Library updated", ToastTone.SUCCESS)
                } else if (syncState.lastStatus == "error") {
                    val (headline, _) = com.stalkerott.firetv.data.DiagnosticsLog.plainLanguageHint(
                        syncState.lastErrorCode,
                        syncState.lastError
                    )
                    showToast(headline, ToastTone.ERROR)
                }
            }
        }

        // Auto-dismiss toast after 3.2 seconds
        LaunchedEffect(toast?.id) {
            if (toast != null) {
                delay(3200L)
                toast = null
            }
        }

        LaunchedEffect(portalConfig, activePortalProfile.id) {
            if (portalConfig.isConfigured) {
                repository.triggerSync()
            }
        }

        // TV-native Back navigation:
        // 1. Inside content -> move focus to the active nav rail item
        // 2. On rail (non-Home) -> return to Home
        // 3. On rail (Home) -> double-Back within 2.5s to exit cleanly
        BackHandler(enabled = activeDetail == null) {
            if (selectedDestination == NavDestination.SEARCH && searchOrigin != null) {
                selectedDestination = searchOrigin!!
                searchOrigin = null
                pendingContentFocusNonce += 1
            } else if (!railFocusedState.value) {
                railFocusUnlocked = true
                runCatching {
                    (railFocusRequesters[selectedDestination] ?: FocusRequester.Default).requestFocus()
                }
            } else if (selectedDestination != NavDestination.HOME) {
                selectedDestination = NavDestination.HOME
                pendingContentFocusNonce += 1
            } else {
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs <= 2500L) {
                    (context as? Activity)?.finish()
                } else {
                    lastBackPressMs = now
                    showToast("Press Back again to exit OpenSTB", ToastTone.INFO)
                }
            }
        }

        val saveableStateHolder = rememberSaveableStateHolder()
        val detailRoute = activeDetail

        CompositionLocalProvider(
            LocalBringIntoViewSpec provides if (activeDetail != null) TvBringIntoViewSpec else TvPivotBringIntoViewSpec
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep)
        ) {
            // Main content stays mounted behind DetailScreen so returning from Detail preserves
            // exact scroll position and loaded catalog with zero flash/reload.
            // Only attach focusProperties when DetailScreen is open — setting `canFocus = true`
            // on an ancestor Box overrides Compose's built-in `canFocus = false` on child
            // LazyColumn / LazyRow / LazyVerticalGrid focusGroups and traps D-pad focus!
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = RAIL_COLLAPSED_WIDTH)
                    .background(BgDeep)
                    .focusRequester(contentFocusRequester)
                    .then(
                        if (detailRoute != null) {
                            Modifier.focusProperties {
                                canFocus = false
                                enter = { FocusRequester.Cancel }
                            }
                        } else {
                            Modifier
                        }
                    )
            ) {
                saveableStateHolder.SaveableStateProvider(selectedDestination) {
                    when (selectedDestination) {
                        NavDestination.HOME -> HomeScreen(
                            repository = repository,
                            catalogVersion = catalogVersion,
                            favoritesVersion = favoritesVersion,
                            progressVersion = progressVersion,
                            epgVersion = epgVersion,
                            adultUnlocked = adultUnlocked,
                            activeProfileId = activeProfileId,
                            portalConfigured = portalConfig.isConfigured,
                            syncState = syncState,
                            onInitialFocusAssigned = { railFocusUnlocked = true },
                            onPlayRequest = onPlayRequest,
                            onOpenDetail = { k, id -> activeDetail = DetailRoute(k, id) },
                            onOpenSettings = { navigateToSettings("portal") },
                            onOpenDiagnostics = { navigateToSettings("diagnostics") },
                            onSyncNow = {
                                repository.triggerSync()
                                showToast("Updating your library…", ToastTone.INFO)
                            },
                            onShowToast = ::showToast
                        )

                        NavDestination.LIVE -> LiveTvScreen(
                            navigationEnabled = detailRoute == null,
                            repository = repository,
                            catalogVersion = catalogVersion,
                            favoritesVersion = favoritesVersion,
                            epgVersion = epgVersion,
                            adultUnlocked = adultUnlocked,
                            epgOffsetHours = epgOffsetHours,
                            lastLiveCategoryId = lastLiveCategoryId,
                            activeProfileId = activeProfileId,
                            syncState = syncState,
                            onPlayRequest = onPlayRequest,
                            onOpenSearch = ::navigateToScopedSearch,
                            onOpenDiagnostics = { navigateToSettings("diagnostics") },
                            onShowToast = ::showToast
                        )

                        NavDestination.MOVIES -> VodBrowseScreen(
                            navigationEnabled = detailRoute == null,
                            kind = "movie",
                            repository = repository,
                            catalogVersion = catalogVersion,
                            favoritesVersion = favoritesVersion,
                            adultUnlocked = adultUnlocked,
                            activeProfileId = activeProfileId,
                            syncState = syncState,
                            onOpenDetail = { k, id -> activeDetail = DetailRoute(k, id) },
                            onOpenSearch = ::navigateToScopedSearch,
                            onOpenDiagnostics = { navigateToSettings("diagnostics") },
                            onShowToast = ::showToast
                        )

                        NavDestination.SERIES -> VodBrowseScreen(
                            navigationEnabled = detailRoute == null,
                            kind = "series",
                            repository = repository,
                            catalogVersion = catalogVersion,
                            favoritesVersion = favoritesVersion,
                            adultUnlocked = adultUnlocked,
                            activeProfileId = activeProfileId,
                            syncState = syncState,
                            onOpenDetail = { k, id -> activeDetail = DetailRoute(k, id) },
                            onOpenSearch = ::navigateToScopedSearch,
                            onOpenDiagnostics = { navigateToSettings("diagnostics") },
                            onShowToast = ::showToast
                        )

                        NavDestination.SEARCH -> SearchScreen(
                            repository = repository,
                            catalogVersion = catalogVersion,
                            favoritesVersion = favoritesVersion,
                            adultUnlocked = adultUnlocked,
                            activeProfileId = activeProfileId,
                            initialScope = scopedSearchTarget,
                            onClearInitialScope = { scopedSearchTarget = null },
                            onPlayRequest = onPlayRequest,
                            onOpenDetail = { k, id -> activeDetail = DetailRoute(k, id) }
                        )

                        NavDestination.MY_LIST -> MyListScreen(
                            repository = repository,
                            catalogVersion = catalogVersion,
                            favoritesVersion = favoritesVersion,
                            progressVersion = progressVersion,
                            adultUnlocked = adultUnlocked,
                            activeProfileId = activeProfileId,
                            onPlayRequest = onPlayRequest,
                            onOpenDetail = { k, id -> activeDetail = DetailRoute(k, id) },
                            onBrowseLive = {
                                selectedDestination = NavDestination.LIVE
                                pendingContentFocusNonce += 1
                            },
                            onBrowseMovies = {
                                selectedDestination = NavDestination.MOVIES
                                pendingContentFocusNonce += 1
                            },
                            onShowToast = ::showToast
                        )

                        NavDestination.SETTINGS -> SettingsScreen(
                            repository = repository,
                            portalConfig = portalConfig,
                            syncState = syncState,
                            catalogVersion = catalogVersion,
                            adultUnlocked = adultUnlocked,
                            epgOffsetHours = epgOffsetHours,
                            initialTab = settingsInitialTab,
                            onConsumeInitialTab = { settingsInitialTab = "portal" },
                            onShowToast = ::showToast
                        )
                    }
                }

                // Subtle non-blocking sync progress banner at top of content area
                SyncProgressBanner(
                    syncState = syncState,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 28.dp, vertical = 12.dp)
                )
            }

            if (detailRoute == null) {
                FloatingNavRailOverlay(
                    selected = selectedDestination,
                    canFocus = railFocusUnlocked,
                    activePortalProfile = activePortalProfile,
                    syncState = syncState,
                    portalConfigured = portalConfig.isConfigured,
                    railFocusRequesters = railFocusRequesters,
                    contentFocusRequester = contentFocusRequester,
                    onRailFocusChanged = { railFocusedState.value = it },
                    onSelect = { dest ->
                        railFocusUnlocked = true
                        searchOrigin = null
                        if (dest == NavDestination.SEARCH) {
                            scopedSearchTarget = null
                        }
                        selectedDestination = dest
                        pendingContentFocusNonce += 1
                    },
                    onOpenStatusAction = {
                        when {
                            !portalConfig.isConfigured -> navigateToSettings("portal")
                            syncState.lastStatus == "error" || syncState.lastStatus == "partial" ->
                                navigateToSettings("diagnostics")
                            else -> navigateToSettings("portal")
                        }
                    },
                    onOpenPortalProfiles = { navigateToSettings("profiles") },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Full-screen Detail overlay on top of preserved tab state
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgDeep)
                ) {
                    DetailScreen(
                        kind = detailRoute.kind,
                        externalId = detailRoute.externalId,
                        repository = repository,
                        catalogVersion = catalogVersion,
                        favoritesVersion = favoritesVersion,
                        progressVersion = progressVersion,
                        activeProfileId = activeProfileId,
                        onPlayRequest = onPlayRequest,
                        onOpenDiagnostics = { navigateToSettings("diagnostics") },
                        onBack = { activeDetail = null },
                        onShowToast = ::showToast
                    )
                }
            }

            // Global floating toast overlay
            ToastOverlay(
                toast = toast,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 28.dp, vertical = 22.dp)
            )
        }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FloatingNavRailOverlay(
    selected: NavDestination,
    canFocus: Boolean,
    activePortalProfile: PortalProfile,
    syncState: SyncState,
    portalConfigured: Boolean,
    railFocusRequesters: Map<NavDestination, FocusRequester>,
    contentFocusRequester: FocusRequester,
    onRailFocusChanged: (Boolean) -> Unit,
    onSelect: (NavDestination) -> Unit,
    onOpenStatusAction: () -> Unit,
    onOpenPortalProfiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    var rawRailHasFocus by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }

    // Instant open on focus; short collapse debounce so sibling focus transfers inside the rail
    // never briefly collapse the sidebar or flicker the backdrop scrim.
    LaunchedEffect(rawRailHasFocus) {
        if (rawRailHasFocus) {
            expanded = true
            onRailFocusChanged(true)
        } else {
            delay(45L)
            expanded = false
            onRailFocusChanged(false)
        }
    }

    Box(modifier = modifier) {
        if (expanded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.56f))
            )
        }

        TvNavigationRail(
            selected = selected,
            expanded = expanded,
            canFocus = canFocus,
            activePortalProfile = activePortalProfile,
            syncState = syncState,
            portalConfigured = portalConfigured,
            railFocusRequesters = railFocusRequesters,
            contentFocusRequester = contentFocusRequester,
            onFocusChanged = { rawRailHasFocus = it },
            onSelect = onSelect,
            onOpenStatusAction = onOpenStatusAction,
            onOpenPortalProfiles = onOpenPortalProfiles,
            modifier = Modifier.align(Alignment.CenterStart)
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvNavigationRail(
    selected: NavDestination,
    expanded: Boolean,
    canFocus: Boolean,
    activePortalProfile: PortalProfile,
    syncState: SyncState,
    portalConfigured: Boolean,
    railFocusRequesters: Map<NavDestination, FocusRequester>,
    contentFocusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onSelect: (NavDestination) -> Unit,
    onOpenStatusAction: () -> Unit,
    onOpenPortalProfiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusChipRequester = remember { FocusRequester() }
    val profileChipRequester = remember { FocusRequester() }
    val destinations = NavDestination.entries

    // Only show a status pill when action or progress is actually happening (no misleading "Library ready")
    val statusBanner: Pair<Color, String>? = when {
        syncState.inProgress -> AccentRed to "Updating ${(syncState.progress * 100).toInt()}%"
        syncState.lastStatus == "error" -> AccentRed to "Connection issue"
        syncState.lastStatus == "partial" -> WarningAmber to "Needs update"
        !portalConfigured -> WarningAmber to "Set up portal"
        else -> null
    }
    val hasStatusBanner = statusBanner != null

    Column(
        modifier = modifier
            .width(if (expanded) RAIL_EXPANDED_WIDTH else RAIL_COLLAPSED_WIDTH)
            .fillMaxHeight()
            .background(if (expanded) Color(0xFF10131C) else Color(0xFF0D1018))
            .focusProperties {
                enter = { railFocusRequesters[selected] ?: FocusRequester.Default }
            }
            .focusGroup()
            .onFocusChanged { onFocusChanged(it.hasFocus) }
            .padding(horizontal = 12.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Brand Header: OPEN [crimson STB]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.spacedBy(7.dp) else Arrangement.Center
        ) {
            if (expanded) {
                Text(
                    text = "OPEN",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp,
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(AccentRed)
                    .padding(horizontal = if (expanded) 8.dp else 7.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "STB",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp,
                    maxLines = 1
                )
            }
        }

        // Main destinations with zero-lag 1-frame focus feedback and explicit vertical chain so
        // Up/Down never escapes into underlying screen content behind the expanded rail.
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            destinations.forEachIndexed { index, dest ->
                val isSelected = dest == selected
                val requester = railFocusRequesters[dest] ?: remember { FocusRequester() }
                val prevRequester = if (index > 0) railFocusRequesters[destinations[index - 1]] else null
                val nextRequester = when {
                    index < destinations.lastIndex -> railFocusRequesters[destinations[index + 1]]
                    hasStatusBanner -> statusChipRequester
                    else -> profileChipRequester
                }
                RailDestinationItem(
                    destination = dest,
                    isSelected = isSelected,
                    expanded = expanded,
                    canFocus = canFocus,
                    requester = requester,
                    upRequester = prevRequester ?: FocusRequester.Cancel,
                    downRequester = nextRequester ?: FocusRequester.Cancel,
                    rightRequester = contentFocusRequester,
                    onClick = { onSelect(dest) }
                )
            }
        }

        // Bottom: optional actionable status chip + clickable StbEmu Portal Profile switcher
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (statusBanner != null) {
                val (statusColor, statusLabel) = statusBanner
                var statusFocused by remember { mutableStateOf(false) }
                val chipShape = RoundedCornerShape(8.dp)
                val statusInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(chipShape)
                        .background(if (statusFocused) Color(0xFF2B3246) else BgElevated)
                        .then(
                            if (statusFocused) Modifier.border(2.dp, FocusBorderWhite, chipShape)
                            else Modifier
                        )
                        .focusRequester(statusChipRequester)
                        .focusProperties {
                            this.canFocus = canFocus
                            up = railFocusRequesters[destinations.last()] ?: FocusRequester.Cancel
                            down = profileChipRequester
                            left = FocusRequester.Cancel
                            right = contentFocusRequester
                        }
                        .onFocusChanged { statusFocused = it.isFocused }
                        .clickable(
                            interactionSource = statusInteraction,
                            indication = null,
                            onClick = onOpenStatusAction
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (expanded) Arrangement.spacedBy(8.dp) else Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    if (expanded) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            val avatarColor = parseHexColor(activePortalProfile.avatarColor)
            val profileShape = RoundedCornerShape(10.dp)
            var profileFocused by remember { mutableStateOf(false) }
            val profileInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(profileShape)
                    .background(if (profileFocused) BgElevated else Color.Transparent)
                    .then(
                        if (profileFocused) Modifier.border(2.dp, FocusBorderWhite, profileShape)
                        else Modifier
                    )
                    .focusRequester(profileChipRequester)
                    .focusProperties {
                        this.canFocus = canFocus
                        up = if (hasStatusBanner) {
                            statusChipRequester
                        } else {
                            railFocusRequesters[destinations.last()] ?: FocusRequester.Cancel
                        }
                        down = FocusRequester.Cancel
                        left = FocusRequester.Cancel
                        right = contentFocusRequester
                    }
                    .onFocusChanged { profileFocused = it.isFocused }
                    .clickable(
                        interactionSource = profileInteraction,
                        indication = null,
                        onClick = onOpenPortalProfiles
                    )
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (expanded) Arrangement.spacedBy(10.dp) else Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(avatarColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = activePortalProfile.name.take(1).uppercase(Locale.US),
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (expanded) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activePortalProfile.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Switch Portal",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RailDestinationItem(
    destination: NavDestination,
    isSelected: Boolean,
    expanded: Boolean,
    canFocus: Boolean,
    requester: FocusRequester,
    upRequester: FocusRequester,
    downRequester: FocusRequester,
    rightRequester: FocusRequester,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val containerColor = when {
        isFocused -> AccentRed
        isSelected -> Color(0xFF28181F)
        else -> Color.Transparent
    }
    val contentColor = if (isFocused || isSelected) TextPrimary else TextMuted

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(shape)
            .background(containerColor)
            .then(
                if (isFocused) Modifier.border(2.dp, FocusBorderWhite, shape)
                else Modifier
            )
            .focusRequester(requester)
            .focusProperties {
                this.canFocus = canFocus
                up = upRequester
                down = downRequester
                left = FocusRequester.Cancel
                right = rightRequester
            }
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        if (isSelected && !isFocused) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 3.dp)
                    .width(3.dp)
                    .height(20.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(AccentRed)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = destination.icon,
                contentDescription = destination.label,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
            if (expanded) {
                Text(
                    text = destination.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                    fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

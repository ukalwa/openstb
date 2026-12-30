package com.stalkerott.firetv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.model.HomePayload
import com.stalkerott.firetv.model.PlayTarget
import com.stalkerott.firetv.model.SyncState
import com.stalkerott.firetv.model.VodItem
import com.stalkerott.firetv.model.WatchProgressItem
import com.stalkerott.firetv.ui.components.ActionButton
import com.stalkerott.firetv.ui.components.ContinueWatchingCard
import com.stalkerott.firetv.ui.components.FavoriteCard
import com.stalkerott.firetv.ui.components.LiveChannelCard
import com.stalkerott.firetv.ui.components.PortalStatusCard
import com.stalkerott.firetv.ui.components.PosterCard
import com.stalkerott.firetv.ui.components.SectionHeader
import com.stalkerott.firetv.ui.components.StalkerAsyncImage
import com.stalkerott.firetv.ui.components.ToastTone
import com.stalkerott.firetv.ui.components.fallbackGradientFor
import com.stalkerott.firetv.ui.components.formatRuntime
import com.stalkerott.firetv.ui.theme.AccentRed
import com.stalkerott.firetv.ui.theme.BgDeep
import com.stalkerott.firetv.ui.theme.BgElevated
import com.stalkerott.firetv.ui.theme.BgSurface
import com.stalkerott.firetv.ui.theme.BorderSubtle
import com.stalkerott.firetv.ui.theme.TextMuted
import com.stalkerott.firetv.ui.theme.TextPrimary
import com.stalkerott.firetv.ui.theme.WarningAmber
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun HomeScreen(
    repository: CatalogRepository,
    catalogVersion: Int,
    favoritesVersion: Int,
    progressVersion: Int,
    epgVersion: Int,
    adultUnlocked: Boolean,
    activeProfileId: Long,
    portalConfigured: Boolean,
    syncState: SyncState,
    onInitialFocusAssigned: () -> Unit,
    onPlayRequest: (PlayTarget) -> Unit,
    onOpenDetail: (kind: String, externalId: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSyncNow: () -> Unit,
    onShowToast: (String, ToastTone) -> Unit
) {
    val scope = rememberCoroutineScope()
    var home by remember { mutableStateOf<HomePayload?>(null) }
    val primaryCtaFocusRequester = remember { FocusRequester() }
    var initialFocusGranted by remember { mutableStateOf(false) }

    LaunchedEffect(
        catalogVersion,
        favoritesVersion,
        progressVersion,
        epgVersion,
        adultUnlocked,
        activeProfileId
    ) {
        home = repository.getHomePayload(activeProfileId)
    }

    val payload = home
    if (payload == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = AccentRed)
        }
        return
    }

    val isFirstRunEmpty = payload.hero == null && payload.rows.isEmpty()

    // Guarantee initial focus lands directly on primary Home CTA (Hero Play/Resume or Configure Portal), NEVER Search
    LaunchedEffect(isFirstRunEmpty, payload.hero?.externalId) {
        if (!initialFocusGranted) {
            runCatching { primaryCtaFocusRequester.requestFocus() }
            initialFocusGranted = true
            onInitialFocusAssigned()
        }
    }

    if (isFirstRunEmpty) {
        FirstRunWelcomeCard(
            portalConfigured = portalConfigured,
            syncState = syncState,
            primaryFocusRequester = primaryCtaFocusRequester,
            onOpenSettings = onOpenSettings,
            onOpenDiagnostics = onOpenDiagnostics,
            onSyncNow = onSyncNow
        )
        return
    }

    val heroResumeItem = remember(payload.hero, payload.continueWatching) {
        val h = payload.hero ?: return@remember null
        payload.continueWatching.firstOrNull { cw ->
            cw.externalId == h.externalId ||
                (cw.seriesExternalId.isNotBlank() && cw.seriesExternalId == h.externalId)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep),
        contentPadding = PaddingValues(bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        payload.hero?.let { hero ->
            item(key = "hero-${hero.kind}-${hero.externalId}") {
                HeroBillboard(
                    hero = hero,
                    resumeItem = heroResumeItem,
                    primaryFocusRequester = primaryCtaFocusRequester,
                    onPlay = {
                        val displayTitle = hero.cleanTitle.ifBlank { hero.title }
                        if (heroResumeItem != null) {
                            onPlayRequest(
                                PlayTarget(
                                    itemType = heroResumeItem.itemType,
                                    externalId = heroResumeItem.externalId,
                                    episodeNum = heroResumeItem.episodeNum,
                                    title = heroResumeItem.title.ifBlank { displayTitle },
                                    poster = heroResumeItem.poster.ifBlank { hero.poster }
                                )
                            )
                        } else if (hero.kind == "series") {
                            scope.launch {
                                val detail = repository.getVodDetail(
                                    kind = "series",
                                    externalId = hero.externalId,
                                    fetchEpisodesIfMissing = true,
                                    profileId = activeProfileId
                                )
                                val ep = detail?.nextEpisode
                                if (ep != null) {
                                    onPlayRequest(
                                        PlayTarget(
                                            itemType = "episode",
                                            externalId = ep.externalId,
                                            cmd = ep.cmd.ifBlank { hero.cmd },
                                            episodeNum = ep.episodeNum,
                                            title = "$displayTitle • S${ep.seasonNum}E${ep.episodeNum}",
                                            poster = ep.stillUrl.ifBlank { hero.poster }
                                        )
                                    )
                                } else {
                                    onOpenDetail(hero.kind, hero.externalId)
                                }
                            }
                        } else {
                            onPlayRequest(
                                PlayTarget(
                                    itemType = "movie",
                                    externalId = hero.externalId,
                                    cmd = hero.cmd,
                                    title = displayTitle,
                                    poster = hero.poster
                                )
                            )
                        }
                    },
                    onDetails = { onOpenDetail(hero.kind, hero.externalId) },
                    onToggleFavorite = {
                        scope.launch {
                            val added = repository.toggleFavorite(hero.kind, hero.externalId, activeProfileId)
                            onShowToast(
                                if (added) "Added to My List" else "Removed from My List",
                                ToastTone.SUCCESS
                            )
                        }
                    }
                )
            }
        }

        if (payload.continueWatching.isNotEmpty()) {
            item(key = "continue-watching") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionHeader(
                        title = "Continue Watching",
                        badge = "${payload.continueWatching.size}",
                        modifier = Modifier.padding(start = 28.dp, top = 6.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(
                            items = payload.continueWatching,
                            key = { "cw-${it.itemType}-${it.externalId}" }
                        ) { wp ->
                            ContinueWatchingCard(
                                item = wp,
                                onClick = {
                                    onPlayRequest(
                                        PlayTarget(
                                            itemType = wp.itemType,
                                            externalId = wp.externalId,
                                            episodeNum = wp.episodeNum,
                                            title = wp.title,
                                            poster = wp.poster
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        if (payload.favorites.isNotEmpty()) {
            item(key = "my-list-row") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionHeader(
                        title = "My List",
                        badge = "${payload.favorites.size}",
                        modifier = Modifier.padding(start = 28.dp, top = 4.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(
                            items = payload.favorites,
                            key = { "fav-${it.itemType}-${it.externalId}" }
                        ) { fav ->
                            FavoriteCard(
                                item = fav,
                                onClick = {
                                    if (fav.itemType == "live") {
                                        onPlayRequest(
                                            PlayTarget(
                                                itemType = "live",
                                                externalId = fav.externalId,
                                                title = fav.title,
                                                poster = fav.poster
                                            )
                                        )
                                    } else {
                                        onOpenDetail(fav.itemType, fav.externalId)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        items(items = payload.rows, key = { it.id }) { row ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val count = if (row.kind == "live") row.liveItems.size else row.vodItems.size
                SectionHeader(
                    title = row.title,
                    badge = if (count > 0) "$count" else null,
                    modifier = Modifier.padding(start = 28.dp, top = 4.dp)
                )
                if (row.kind == "live") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(items = row.liveItems, key = { "live-${row.id}-${it.externalId}" }) { ch ->
                            LiveChannelCard(
                                channel = ch,
                                onClick = {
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
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(items = row.vodItems, key = { "vod-${row.id}-${it.externalId}" }) { vod ->
                            PosterCard(
                                item = vod,
                                onClick = { onOpenDetail(vod.kind, vod.externalId) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBillboard(
    hero: VodItem,
    resumeItem: WatchProgressItem?,
    primaryFocusRequester: FocusRequester,
    onPlay: () -> Unit,
    onDetails: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val displayTitle = hero.cleanTitle.ifBlank { hero.title }
    val hasTrueBackdrop = hero.backdrop.isNotBlank() && hero.backdrop != hero.poster
    val primaryLabel = remember(resumeItem) {
        when {
            resumeItem == null -> "Play"
            resumeItem.seasonNum != null && resumeItem.episodeNum != null ->
                "Resume S${resumeItem.seasonNum}E${resumeItem.episodeNum}"
            else -> "Resume"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(334.dp)
            .background(fallbackGradientFor(displayTitle))
    ) {
        if (hasTrueBackdrop) {
            StalkerAsyncImage(
                url = hero.backdrop,
                contentDescription = displayTitle,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                crossfade = true
            )
        } else {
            // Subtle dark ambient vignette + crisp framed 2:3 poster on the right so baked-in
            // poster text never stretches or ghosts behind the left-aligned synopsis.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(Color(0xFF1E2436), BgDeep)
                        )
                    )
            )
            if (hero.poster.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 36.dp, top = 16.dp, bottom = 16.dp)
                        .width(184.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(BgSurface)
                        .border(1.5.dp, BorderSubtle, RoundedCornerShape(12.dp))
                ) {
                    StalkerAsyncImage(
                        url = hero.poster,
                        contentDescription = displayTitle,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        crossfade = true
                    )
                }
            }
        }

        // Left-to-right ambient cinematic vignette
        if (hasTrueBackdrop) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to BgDeep.copy(alpha = 0.96f),
                            0.45f to BgDeep.copy(alpha = 0.78f),
                            0.78f to BgDeep.copy(alpha = 0.25f),
                            1.0f to Color.Transparent
                        )
                    )
            )
        }

        // Bottom-to-top vignette blending seamlessly into BgDeep
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to BgDeep.copy(alpha = 0.2f),
                        0.55f to Color.Transparent,
                        0.85f to BgDeep.copy(alpha = 0.88f),
                        1.0f to BgDeep
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(if (hasTrueBackdrop) 0.68f else 0.66f)
                .padding(start = 28.dp, end = 24.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (hero.kind == "series") "FEATURED SERIES" else "FEATURED MOVIE",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(AccentRed)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
                if (hero.categoryTitle.isNotBlank()) {
                    Text(
                        text = hero.categoryTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(BgElevated.copy(alpha = 0.85f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = displayTitle,
                style = MaterialTheme.typography.displaySmall,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hero.year != null && hero.year > 1900) {
                    Text(
                        text = hero.year.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                }
                if (hero.rating > 0.0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = WarningAmber,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f", hero.rating),
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                    }
                }
                val runtimeText = formatRuntime(hero.runtimeMin)
                if (runtimeText.isNotBlank()) {
                    Text(
                        text = runtimeText,
                        style = MaterialTheme.typography.labelLarge,
                        color = TextMuted
                    )
                }
                if (hero.genres.isNotEmpty()) {
                    Text(
                        text = hero.genres.take(3).joinToString(" • "),
                        style = MaterialTheme.typography.labelLarge,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (hero.overview.isNotBlank()) {
                Text(
                    text = hero.overview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary.copy(alpha = 0.88f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ActionButton(
                    text = primaryLabel,
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    onClick = onPlay,
                    modifier = Modifier.focusRequester(primaryFocusRequester)
                )
                ActionButton(
                    text = "More Info",
                    icon = Icons.Rounded.Info,
                    primary = false,
                    onClick = onDetails
                )
                ActionButton(
                    text = if (hero.isFavorite) "In My List" else "My List",
                    icon = if (hero.isFavorite) Icons.Rounded.Check else Icons.Rounded.Add,
                    primary = false,
                    onClick = onToggleFavorite
                )
            }
        }
    }
}

@Composable
private fun FirstRunWelcomeCard(
    portalConfigured: Boolean,
    syncState: SyncState,
    primaryFocusRequester: FocusRequester,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSyncNow: () -> Unit
) {
    val hasSyncError = portalConfigured && !syncState.inProgress &&
        (syncState.lastStatus == "error" || !syncState.lastError.isNullOrBlank())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF1A1E2D), BgDeep)
                )
            )
            .padding(36.dp),
        contentAlignment = Alignment.Center
    ) {
        if (hasSyncError) {
            PortalStatusCard(
                errorCode = syncState.lastErrorCode,
                errorMessage = syncState.lastError,
                modifier = Modifier.widthIn(max = 640.dp),
                onRetry = onSyncNow,
                retryLabel = "Retry Sync",
                onOpenDiagnostics = onOpenDiagnostics,
                onOpenSettings = onOpenSettings
            )
            return
        }

        Column(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(BgSurface)
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentRed),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LiveTv,
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column {
                    Text(
                        text = "Connect Your Portal",
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "OpenSTB",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextMuted
                    )
                }
            }

            Text(
                text = if (portalConfigured) {
                    "Your portal is connected. Sync now to load Live TV, Movies, and Series."
                } else {
                    "Add your portal details in Settings to get started."
                },
                style = MaterialTheme.typography.bodyLarge,
                color = TextPrimary.copy(alpha = 0.88f)
            )

            Spacer(Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (portalConfigured) {
                    ActionButton(
                        text = if (syncState.inProgress) "Updating Library…" else "Sync Now",
                        icon = Icons.Rounded.Sync,
                        primary = true,
                        loading = syncState.inProgress,
                        onClick = onSyncNow,
                        modifier = Modifier.focusRequester(primaryFocusRequester)
                    )
                    ActionButton(
                        text = "Portal Settings",
                        icon = Icons.Rounded.Settings,
                        primary = false,
                        onClick = onOpenSettings
                    )
                } else {
                    ActionButton(
                        text = "Configure Portal",
                        icon = Icons.Rounded.Settings,
                        primary = true,
                        onClick = onOpenSettings,
                        modifier = Modifier.focusRequester(primaryFocusRequester)
                    )
                }
            }
        }
    }
}

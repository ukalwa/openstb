package com.stalkerott.firetv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.model.EpisodeItem
import com.stalkerott.firetv.model.PlayTarget
import com.stalkerott.firetv.model.VodDetail
import com.stalkerott.firetv.ui.components.ActionButton
import com.stalkerott.firetv.ui.components.CategoryChip
import com.stalkerott.firetv.ui.components.PortalStatusCard
import com.stalkerott.firetv.ui.components.SectionHeader
import com.stalkerott.firetv.ui.components.StalkerAsyncImage
import com.stalkerott.firetv.ui.components.ToastTone
import com.stalkerott.firetv.ui.components.TvProgressBar
import com.stalkerott.firetv.ui.components.fallbackGradientFor
import com.stalkerott.firetv.ui.components.formatRuntime
import com.stalkerott.firetv.ui.components.formatTimeMMSS
import com.stalkerott.firetv.ui.components.tvCardBorder
import com.stalkerott.firetv.ui.components.tvCardGlow
import com.stalkerott.firetv.ui.components.tvCardScale
import com.stalkerott.firetv.ui.theme.AccentRed
import com.stalkerott.firetv.ui.theme.BgDeep
import com.stalkerott.firetv.ui.theme.BgElevated
import com.stalkerott.firetv.ui.theme.BgSurface
import com.stalkerott.firetv.ui.theme.SuccessGreen
import com.stalkerott.firetv.ui.theme.TextMuted
import com.stalkerott.firetv.ui.theme.TextPrimary
import com.stalkerott.firetv.ui.theme.WarningAmber
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun DetailScreen(
    kind: String,
    externalId: String,
    repository: CatalogRepository,
    catalogVersion: Int,
    favoritesVersion: Int,
    progressVersion: Int,
    activeProfileId: Long,
    onPlayRequest: (PlayTarget) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onBack: () -> Unit,
    onShowToast: (String, ToastTone) -> Unit
) {
    BackHandler { onBack() }

    val scope = rememberCoroutineScope()
    val portalConfig by repository.portalConfig.collectAsState()
    var loading by remember(kind, externalId) { mutableStateOf(true) }
    var loadingEpisodes by remember(kind, externalId) { mutableStateOf(false) }
    var detail by remember(kind, externalId) { mutableStateOf<VodDetail?>(null) }
    var selectedSeasonNum by remember(kind, externalId) { mutableStateOf<Int?>(null) }
    val playFocusRequester = remember { FocusRequester() }

    fun retryEpisodeFetch() {
        if (loadingEpisodes) return
        loadingEpisodes = true
        scope.launch {
            try {
                val hydrated = repository.getVodDetail(
                    kind = kind,
                    externalId = externalId,
                    fetchEpisodesIfMissing = true,
                    profileId = activeProfileId
                )
                if (hydrated != null) {
                    detail = hydrated
                    if (selectedSeasonNum == null || hydrated.seasons.none { it.seasonNum == selectedSeasonNum }) {
                        selectedSeasonNum = hydrated.nextEpisode?.seasonNum
                            ?: hydrated.seasons.firstOrNull()?.seasonNum
                    }
                    if (hydrated.seasons.isEmpty() && hydrated.detailErrorCode == null) {
                        onShowToast("No episodes are available right now", ToastTone.INFO)
                    }
                }
            } finally {
                loadingEpisodes = false
            }
        }
    }

    LaunchedEffect(kind, externalId, catalogVersion, favoritesVersion, progressVersion, activeProfileId) {
        if (detail == null) loading = true
        // Open instantly from SQLite first, then hydrate series seasons/episodes JIT across all 3 Stalker shapes
        val localLoaded = repository.getVodDetail(
            kind = kind,
            externalId = externalId,
            fetchEpisodesIfMissing = false,
            profileId = activeProfileId
        )
        detail = localLoaded
        if (localLoaded != null &&
            (selectedSeasonNum == null || localLoaded.seasons.none { it.seasonNum == selectedSeasonNum })
        ) {
            selectedSeasonNum = localLoaded.nextEpisode?.seasonNum ?: localLoaded.seasons.firstOrNull()?.seasonNum
        }
        loading = false

        if (kind == "series" &&
            localLoaded != null &&
            localLoaded.seasons.isEmpty() &&
            portalConfig.isConfigured
        ) {
            loadingEpisodes = true
            try {
                val hydrated = repository.getVodDetail(
                    kind = kind,
                    externalId = externalId,
                    fetchEpisodesIfMissing = true,
                    profileId = activeProfileId
                )
                if (hydrated != null) {
                    detail = hydrated
                    if (selectedSeasonNum == null || hydrated.seasons.none { it.seasonNum == selectedSeasonNum }) {
                        selectedSeasonNum = hydrated.nextEpisode?.seasonNum
                            ?: hydrated.seasons.firstOrNull()?.seasonNum
                    }
                }
            } finally {
                loadingEpisodes = false
            }
        }
    }

    LaunchedEffect(detail != null) {
        if (detail != null) {
            runCatching { playFocusRequester.requestFocus() }
        }
    }

    // Speculatively resolve the playable stream URL while the user views title details
    // so pressing Play starts buffering immediately.
    LaunchedEffect(
        detail?.item?.externalId,
        detail?.item?.cmd,
        detail?.nextEpisode?.externalId,
        detail?.nextEpisode?.cmd,
        portalConfig.isConfigured
    ) {
        val loaded = detail ?: return@LaunchedEffect
        if (!portalConfig.isConfigured) return@LaunchedEffect
        val vod = loaded.item
        if (vod.kind == "movie") {
            repository.prefetchPlayback(
                itemType = "movie",
                externalId = vod.externalId,
                cmdOverride = vod.cmd
            )
        } else if (vod.kind == "series") {
            val ep = loaded.nextEpisode
            if (ep != null) {
                repository.prefetchPlayback(
                    itemType = "episode",
                    externalId = ep.externalId,
                    cmdOverride = ep.cmd.ifBlank { vod.cmd },
                    episodeNum = ep.episodeNum
                )
            }
        }
    }

    if (loading) {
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

    val currentDetail = detail
    if (currentDetail == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeep),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Title Not Found",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                ActionButton(
                    text = "Back",
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    primary = false,
                    onClick = onBack
                )
            }
        }
        return
    }

    val item = currentDetail.item
    val displayTitle = item.cleanTitle.ifBlank { item.title }
    val hasTrueBackdrop = item.backdrop.isNotBlank() && item.backdrop != item.poster
    val activeSeason = currentDetail.seasons.firstOrNull { it.seasonNum == selectedSeasonNum }
        ?: currentDetail.seasons.firstOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
    ) {
        // Full-bleed backdrop image only when a true horizontal backdrop exists;
        // otherwise keep a sleek dark ambient gradient since the crisp 2:3 poster is already framed below.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .background(fallbackGradientFor(displayTitle))
        ) {
            if (hasTrueBackdrop) {
                StalkerAsyncImage(
                    url = item.backdrop,
                    contentDescription = displayTitle,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    crossfade = true
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to BgDeep.copy(alpha = 0.96f),
                                0.55f to BgDeep.copy(alpha = 0.80f),
                                1.0f to BgDeep.copy(alpha = 0.35f)
                            )
                        )
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to BgDeep.copy(alpha = 0.25f),
                            0.65f to BgDeep.copy(alpha = 0.85f),
                            1.0f to BgDeep
                        )
                    )
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 36.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Hero details section
            item(key = "detail-hero") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    // Poster art (clean borderless elevated surface)
                    Box(
                        modifier = Modifier
                            .width(152.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(fallbackGradientFor(displayTitle))
                    ) {
                        StalkerAsyncImage(
                            url = item.poster,
                            contentDescription = displayTitle,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }

                    // Metadata & action buttons
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (item.kind == "series") "SERIES" else "MOVIE",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(AccentRed)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                            if (item.categoryTitle.isNotBlank()) {
                                Text(
                                    text = item.categoryTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(BgElevated)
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
                            if (item.year != null && item.year > 1900) {
                                Text(
                                    text = item.year.toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary
                                )
                            }
                            if (item.rating > 0.0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = WarningAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f", item.rating),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary
                                    )
                                }
                            }
                            val runtime = formatRuntime(item.runtimeMin)
                            if (runtime.isNotBlank()) {
                                Text(
                                    text = runtime,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextMuted
                                )
                            }
                            if (item.genres.isNotEmpty()) {
                                Text(
                                    text = item.genres.joinToString(" • "),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (item.overview.isNotBlank()) {
                            Text(
                                text = item.overview,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextPrimary.copy(alpha = 0.9f),
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (item.director.isNotBlank() || item.actors.isNotBlank()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (item.director.isNotBlank()) {
                                    Text(
                                        text = "Director: ${item.director}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (item.actors.isNotBlank()) {
                                    Text(
                                        text = "Cast: ${item.actors}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (item.kind == "movie" && currentDetail.resumePositionSec > 10L && currentDetail.resumeDurationSec > 0L) {
                            val moviePct = (currentDetail.resumePositionSec.toFloat() / currentDetail.resumeDurationSec.toFloat())
                                .coerceIn(0f, 1f)
                            Column(
                                modifier = Modifier.fillMaxWidth(0.55f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                TvProgressBar(progress = moviePct, modifier = Modifier.fillMaxWidth(), height = 4.dp)
                                Text(
                                    text = "${formatTimeMMSS(currentDetail.resumePositionSec)} of ${formatTimeMMSS(currentDetail.resumeDurationSec)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }

                        Spacer(Modifier.height(4.dp))

                        // Action buttons
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val playLabel = when {
                                item.kind == "series" && currentDetail.nextEpisode != null -> {
                                    val ep = currentDetail.nextEpisode
                                    if (currentDetail.resumePositionSec > 10L) {
                                        "Resume S${ep.seasonNum}E${ep.episodeNum}"
                                    } else {
                                        "Play S${ep.seasonNum}E${ep.episodeNum}"
                                    }
                                }
                                currentDetail.resumePositionSec > 10L -> {
                                    "Resume (${formatTimeMMSS(currentDetail.resumePositionSec)})"
                                }
                                else -> "Play"
                            }

                            ActionButton(
                                text = playLabel,
                                icon = Icons.Rounded.PlayArrow,
                                primary = true,
                                modifier = Modifier.focusRequester(playFocusRequester),
                                enabled = item.kind != "series" || currentDetail.nextEpisode != null || item.cmd.isNotBlank(),
                                onClick = {
                                    if (item.kind == "series") {
                                        val ep = currentDetail.nextEpisode
                                        if (ep != null) {
                                            onPlayRequest(
                                                PlayTarget(
                                                    itemType = "episode",
                                                    externalId = ep.externalId,
                                                    cmd = ep.cmd.ifBlank { item.cmd },
                                                    episodeNum = ep.episodeNum,
                                                    title = "$displayTitle • S${ep.seasonNum}E${ep.episodeNum} ${ep.title}",
                                                    poster = ep.stillUrl.ifBlank { item.poster }
                                                )
                                            )
                                        } else if (item.cmd.isNotBlank()) {
                                            onPlayRequest(
                                                PlayTarget(
                                                    itemType = "episode",
                                                    externalId = item.externalId,
                                                    cmd = item.cmd,
                                                    episodeNum = 1,
                                                    title = "$displayTitle • S1E1",
                                                    poster = item.poster
                                                )
                                            )
                                        }
                                    } else {
                                        onPlayRequest(
                                            PlayTarget(
                                                itemType = "movie",
                                                externalId = item.externalId,
                                                cmd = item.cmd,
                                                title = displayTitle,
                                                poster = item.poster
                                            )
                                        )
                                    }
                                }
                            )

                            if (currentDetail.resumePositionSec > 30L) {
                                ActionButton(
                                    text = "Start Over",
                                    icon = Icons.Rounded.Replay,
                                    primary = false,
                                    onClick = {
                                        scope.launch {
                                            if (item.kind == "series") {
                                                val ep = currentDetail.nextEpisode
                                                if (ep != null) {
                                                    repository.removeWatchProgress("episode", ep.externalId, activeProfileId)
                                                    onPlayRequest(
                                                        PlayTarget(
                                                            itemType = "episode",
                                                            externalId = ep.externalId,
                                                            cmd = ep.cmd.ifBlank { item.cmd },
                                                            episodeNum = ep.episodeNum,
                                                            title = "$displayTitle • S${ep.seasonNum}E${ep.episodeNum} ${ep.title}",
                                                            poster = ep.stillUrl.ifBlank { item.poster }
                                                        )
                                                    )
                                                }
                                            } else {
                                                repository.removeWatchProgress("movie", item.externalId, activeProfileId)
                                                onPlayRequest(
                                                    PlayTarget(
                                                        itemType = "movie",
                                                        externalId = item.externalId,
                                                        cmd = item.cmd,
                                                        title = displayTitle,
                                                        poster = item.poster
                                                    )
                                                )
                                            }
                                        }
                                    }
                                )
                            }

                            ActionButton(
                                text = if (item.isFavorite) "In My List" else "My List",
                                icon = if (item.isFavorite) Icons.Rounded.Check else Icons.Rounded.Add,
                                primary = false,
                                onClick = {
                                    scope.launch {
                                        val added = repository.toggleFavorite(item.kind, item.externalId, activeProfileId)
                                        onShowToast(
                                            if (added) "Added to My List" else "Removed from My List",
                                            ToastTone.SUCCESS
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // Series Seasons & Episodes section
            if (item.kind == "series") {
                item(key = "season-selector") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader(
                            title = "Episodes",
                            badge = if (currentDetail.seasons.isNotEmpty()) {
                                "${currentDetail.seasons.size} season${if (currentDetail.seasons.size == 1) "" else "s"}"
                            } else {
                                null
                            }
                        )
                        if (loadingEpisodes && currentDetail.seasons.isEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(vertical = 8.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = AccentRed,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Loading episodes…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextMuted
                                )
                            }
                        } else if (currentDetail.seasons.isEmpty() && currentDetail.detailErrorCode != null) {
                            PortalStatusCard(
                                errorCode = currentDetail.detailErrorCode,
                                errorMessage = currentDetail.detailErrorMsg,
                                modifier = Modifier.fillMaxWidth(),
                                onRetry = ::retryEpisodeFetch,
                                retryLabel = "Retry Episodes",
                                onOpenDiagnostics = onOpenDiagnostics
                            )
                        } else if (currentDetail.seasons.isEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(vertical = 6.dp)
                            ) {
                                Text(
                                    text = "No episodes available yet.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextMuted
                                )
                                ActionButton(
                                    text = "Try Again",
                                    icon = Icons.Rounded.Refresh,
                                    primary = false,
                                    loading = loadingEpisodes,
                                    onClick = ::retryEpisodeFetch
                                )
                            }
                        } else {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(items = currentDetail.seasons, key = { it.seasonNum }) { season ->
                                    CategoryChip(
                                        label = "Season ${season.seasonNum}",
                                        count = season.episodes.size,
                                        selected = activeSeason?.seasonNum == season.seasonNum,
                                        onClick = { selectedSeasonNum = season.seasonNum }
                                    )
                                }
                            }
                        }
                    }
                }

                if (activeSeason != null) {
                    items(
                        items = activeSeason.episodes,
                        key = { "ep-${it.seasonNum}-${it.episodeNum}-${it.externalId}" }
                    ) { ep ->
                        EpisodeRowCard(
                            episode = ep,
                            fallbackPoster = item.backdrop.ifBlank { item.poster },
                            onClick = {
                                onPlayRequest(
                                    PlayTarget(
                                        itemType = "episode",
                                        externalId = ep.externalId,
                                        cmd = ep.cmd.ifBlank { item.cmd },
                                        episodeNum = ep.episodeNum,
                                        title = "$displayTitle • S${ep.seasonNum}E${ep.episodeNum} ${ep.title}",
                                        poster = ep.stillUrl.ifBlank { item.poster }
                                    )
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: EpisodeItem,
    fallbackPoster: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val progress = (episode.progressPct / 100f).coerceIn(0f, 1f)

    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = BgSurface,
            contentColor = TextPrimary,
            focusedContainerColor = BgElevated,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.02f),
        border = tvCardBorder(shape = shape, focusedWidth = 2.dp),
        glow = tvCardGlow(elevation = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 16:9 episode still + E# badge + watch progress bar
            Box(
                modifier = Modifier
                    .width(164.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(fallbackGradientFor(episode.title))
            ) {
                StalkerAsyncImage(
                    url = episode.stillUrl.ifBlank { fallbackPoster },
                    contentDescription = episode.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, BgDeep.copy(alpha = 0.78f))
                            )
                        )
                )
                Text(
                    text = "E${episode.episodeNum}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(BgDeep.copy(alpha = 0.85f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                if (episode.completed) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Watched",
                        tint = SuccessGreen,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(18.dp)
                    )
                }
                if (progress > 0f) {
                    TvProgressBar(
                        progress = progress,
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        height = 3.5.dp
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val heading = remember(episode.episodeNum, episode.title) {
                        val t = episode.title.trim()
                        val alreadyNumbered = t.startsWith("Episode ${episode.episodeNum}", ignoreCase = true) ||
                            t.startsWith("Ep ${episode.episodeNum}", ignoreCase = true) ||
                            t.startsWith("E${episode.episodeNum}", ignoreCase = true) ||
                            t.startsWith("${episode.episodeNum}.")
                        if (t.isBlank()) "Episode ${episode.episodeNum}"
                        else if (alreadyNumbered) t
                        else "${episode.episodeNum}. $t"
                    }
                    Text(
                        text = heading,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (episode.durationMin > 0) {
                        Text(
                            text = "${episode.durationMin}m",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted
                        )
                    }
                    if (!episode.completed && episode.positionSec > 10L) {
                        Text(
                            text = "Resume ${formatTimeMMSS(episode.positionSec)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentRed,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (episode.overview.isNotBlank()) {
                    Text(
                        text = episode.overview,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play Episode",
                tint = TextPrimary,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

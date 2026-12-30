package com.stalkerott.firetv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.stalkerott.firetv.data.CatalogRepository
import com.stalkerott.firetv.model.FavoriteItem
import com.stalkerott.firetv.model.PlayTarget
import com.stalkerott.firetv.model.WatchProgressItem
import com.stalkerott.firetv.ui.components.ActionButton
import com.stalkerott.firetv.ui.components.ContinueWatchingCard
import com.stalkerott.firetv.ui.components.FavoriteCard
import com.stalkerott.firetv.ui.components.SectionHeader
import com.stalkerott.firetv.ui.components.ToastTone
import com.stalkerott.firetv.ui.theme.BgDeep
import com.stalkerott.firetv.ui.theme.BgElevated
import com.stalkerott.firetv.ui.theme.TextMuted
import com.stalkerott.firetv.ui.theme.TextPrimary
import com.stalkerott.firetv.ui.theme.parseHexColor
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun MyListScreen(
    repository: CatalogRepository,
    catalogVersion: Int,
    favoritesVersion: Int,
    progressVersion: Int,
    adultUnlocked: Boolean,
    activeProfileId: Long,
    onPlayRequest: (PlayTarget) -> Unit,
    onOpenDetail: (kind: String, externalId: String) -> Unit,
    onBrowseLive: () -> Unit,
    onBrowseMovies: () -> Unit,
    onShowToast: (String, ToastTone) -> Unit
) {
    val scope = rememberCoroutineScope()
    val activePortalProfile by repository.activePortalProfile.collectAsState()
    var continueWatching by remember { mutableStateOf<List<WatchProgressItem>>(emptyList()) }
    var favorites by remember { mutableStateOf<List<FavoriteItem>>(emptyList()) }

    LaunchedEffect(catalogVersion, favoritesVersion, progressVersion, adultUnlocked, activeProfileId) {
        val payload = repository.getMyListPayload(activeProfileId)
        continueWatching = payload.continueWatching
        favorites = payload.favorites
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .padding(top = 18.dp)
    ) {
        // Header with active Portal Profile pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "My List",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                Text(
                    text = "${favorites.size} saved",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(BgElevated)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            val avatarColor = parseHexColor(activePortalProfile.avatarColor)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(BgElevated)
                    .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(avatarColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = activePortalProfile.name.take(1).uppercase(Locale.US),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = activePortalProfile.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (continueWatching.isEmpty() && favorites.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkBorder,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = "Your List is Empty",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Text(
                        text = "Add channels, movies, or series to see them here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ActionButton(
                            text = "Browse Live TV",
                            icon = Icons.Rounded.LiveTv,
                            primary = true,
                            onClick = onBrowseLive
                        )
                        ActionButton(
                            text = "Browse Movies",
                            icon = Icons.Rounded.Movie,
                            primary = false,
                            onClick = onBrowseMovies
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (continueWatching.isNotEmpty()) {
                    item(key = "cw-section", span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SectionHeader(
                                    title = "Continue Watching",
                                    badge = "${continueWatching.size}"
                                )
                            }
                            LazyRow(
                                contentPadding = PaddingValues(vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(
                                    items = continueWatching,
                                    key = { "ml-cw-${it.itemType}-${it.externalId}" }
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
                                        },
                                        onLongClick = {
                                            scope.launch {
                                                repository.removeWatchProgress(wp.itemType, wp.externalId, activeProfileId)
                                                onShowToast("Removed ${wp.title} from Continue Watching", ToastTone.INFO)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (favorites.isNotEmpty()) {
                    item(key = "fav-header", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionHeader(
                                title = "Saved Favorites",
                                badge = "${favorites.size}"
                            )
                        }
                    }

                    items(
                        items = favorites,
                        key = { "ml-fav-${it.itemType}-${it.externalId}" }
                    ) { fav ->
                        FavoriteCard(
                            item = fav,
                            width = null,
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
                            },
                            onLongClick = {
                                scope.launch {
                                    repository.toggleFavorite(fav.itemType, fav.externalId, activeProfileId)
                                    onShowToast("Removed ${fav.title} from My List", ToastTone.INFO)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

package com.stalkerott.firetv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.stalkerott.firetv.data.DiagnosticsLog
import com.stalkerott.firetv.model.Category
import com.stalkerott.firetv.model.ChannelItem
import com.stalkerott.firetv.model.FavoriteItem
import com.stalkerott.firetv.model.SyncState
import com.stalkerott.firetv.model.VodItem
import com.stalkerott.firetv.model.WatchProgressItem
import com.stalkerott.firetv.ui.theme.AccentRed
import com.stalkerott.firetv.ui.theme.AccentRedBright
import com.stalkerott.firetv.ui.theme.BgDeep
import com.stalkerott.firetv.ui.theme.BgElevated
import com.stalkerott.firetv.ui.theme.BgSurface
import com.stalkerott.firetv.ui.theme.BorderSubtle
import com.stalkerott.firetv.ui.theme.FocusBorderWhite
import com.stalkerott.firetv.ui.theme.GlassSurface
import com.stalkerott.firetv.ui.theme.LocalStalkerImageLoader
import com.stalkerott.firetv.ui.theme.SuccessGreen
import com.stalkerott.firetv.ui.theme.TextMuted
import com.stalkerott.firetv.ui.theme.TextPrimary
import com.stalkerott.firetv.ui.theme.WarningAmber
import com.stalkerott.firetv.ui.util.QrCodeMatrix
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class ToastTone {
    INFO,
    SUCCESS,
    ERROR
}

data class ToastData(
    val message: String,
    val tone: ToastTone = ToastTone.INFO,
    val id: Long = System.currentTimeMillis()
)

@Composable
fun tvCardBorder(
    shape: Shape,
    focusedWidth: Dp = 2.dp
) = ClickableSurfaceDefaults.border(
    border = Border.None,
    focusedBorder = Border(BorderStroke(focusedWidth, FocusBorderWhite), shape = shape),
    pressedBorder = Border(BorderStroke(focusedWidth, AccentRedBright), shape = shape)
)

@Composable
fun tvCardGlow(
    glowColor: Color = AccentRed.copy(alpha = 0.42f),
    elevation: Dp = 14.dp
) = ClickableSurfaceDefaults.glow(
    glow = Glow.None,
    focusedGlow = Glow.None,
    pressedGlow = Glow.None
)

@Composable
fun tvCardScale(focusedScale: Float = 1.04f) = ClickableSurfaceDefaults.scale(
    scale = 1f,
    focusedScale = focusedScale,
    pressedScale = 0.98f
)

@Composable
fun StalkerAsyncImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    crossfade: Boolean = false
) {
    if (url.isBlank()) return
    val context = LocalContext.current
    val imageLoader = LocalStalkerImageLoader.current
    val request = remember(url, context, crossfade) {
        ImageRequest.Builder(context)
            .data(url)
            .crossfade(crossfade)
            .build()
    }
    AsyncImage(
        model = request,
        imageLoader = imageLoader,
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier
    )
}

private val FallbackPalette = listOf(
    Color(0xFF1F2A44) to Color(0xFF0E131F),
    Color(0xFF3A1A28) to Color(0xFF140B12),
    Color(0xFF16323B) to Color(0xFF0B141A),
    Color(0xFF2E2346) to Color(0xFF110D1C),
    Color(0xFF382817) to Color(0xFF140F0A)
)

fun fallbackGradientFor(seed: String): Brush {
    val pair = FallbackPalette[abs(seed.hashCode()) % FallbackPalette.size]
    return Brush.linearGradient(colors = listOf(pair.first, pair.second))
}

@Composable
fun PosterCard(
    item: VodItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 148.dp,
    onFocused: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(10.dp)
    val displayTitle = item.cleanTitle.ifBlank { item.title }
    val sizedModifier = if (width != null) modifier.width(width) else modifier.fillMaxWidth()
    var focused by remember { mutableStateOf(false) }

    val subtitleParts = buildList {
        if (item.year != null && item.year > 1900) add(item.year.toString())
        if (item.rating > 0.0) add("★ ${String.format(Locale.US, "%.1f", item.rating)}")
        if (item.kind == "series") add("Series")
    }
    val subtitleText = subtitleParts.joinToString(" • ")

    Column(
        modifier = sizedModifier,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { state ->
                    focused = state.isFocused
                    if (state.isFocused) onFocused?.invoke()
                },
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = BgSurface,
                contentColor = TextPrimary,
                focusedContainerColor = BgElevated,
                focusedContentColor = TextPrimary
            ),
            scale = tvCardScale(1.05f),
            border = tvCardBorder(shape = shape),
            glow = tvCardGlow()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(fallbackGradientFor(displayTitle))
            ) {
                if (item.poster.isBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = displayTitle.take(1).uppercase(Locale.US),
                            style = MaterialTheme.typography.displaySmall,
                            color = TextPrimary.copy(alpha = 0.25f)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextMuted.copy(alpha = 0.8f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                StalkerAsyncImage(
                    url = item.poster,
                    contentDescription = displayTitle,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                // Compact top badges only (zero opaque bottom title overlay over poster artwork)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(7.dp)
                        .align(Alignment.TopCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.isFavorite) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(AccentRed.copy(alpha = 0.92f))
                                .padding(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bookmark,
                                contentDescription = "In My List",
                                tint = TextPrimary,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    } else {
                        Spacer(Modifier.size(1.dp))
                    }

                    if (item.rating > 0.0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(BgDeep.copy(alpha = 0.80f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = WarningAmber,
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f", item.rating),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleSmall,
                color = if (focused) TextPrimary else TextPrimary.copy(alpha = 0.88f),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitleText.isNotBlank()) {
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) TextPrimary.copy(alpha = 0.75f) else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun LiveChannelCard(
    channel: ChannelItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 248.dp,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(10.dp)
    val sizedModifier = if (width != null) modifier.width(width) else modifier.fillMaxWidth()
    val progressFraction = ((channel.nowPlaying?.progressPct ?: 0f) / 100f).coerceIn(0f, 1f)

    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = sizedModifier.onFocusChanged { state ->
            if (state.isFocused) onFocused?.invoke()
        },
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = BgSurface,
            contentColor = TextPrimary,
            focusedContainerColor = BgElevated,
            focusedContentColor = TextPrimary
        ),
        scale = tvCardScale(1.05f),
        border = tvCardBorder(shape = shape),
        glow = tvCardGlow()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(BgElevated.copy(alpha = 0.7f), BgSurface)
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (channel.number > 0) {
                            Text(
                                text = "CH ${channel.number}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(BgDeep.copy(alpha = 0.75f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (channel.hd) {
                            Text(
                                text = "HD",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF2B3447))
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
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

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(AccentRed.copy(alpha = 0.22f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(AccentRed)
                        )
                        Text(
                            text = "LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(BgDeep.copy(alpha = 0.8f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LiveTv,
                            contentDescription = null,
                            tint = TextMuted.copy(alpha = 0.45f),
                            modifier = Modifier.size(22.dp)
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
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = channel.nowPlaying?.title?.ifBlank { channel.categoryTitle }
                                ?: channel.categoryTitle.ifBlank { "Live Broadcast" },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val nextTitle = channel.nextPlaying?.title.orEmpty()
                        if (nextTitle.isNotBlank()) {
                            Text(
                                text = "Next: $nextTitle",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                TvProgressBar(
                    progress = if (channel.nowPlaying != null) progressFraction else 0.12f,
                    modifier = Modifier.fillMaxWidth(),
                    height = 3.dp
                )
            }
        }
    }
}

@Composable
fun ContinueWatchingCard(
    item: WatchProgressItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 236.dp,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(10.dp)
    val sizedModifier = if (width != null) modifier.width(width) else modifier.fillMaxWidth()
    val progress = (item.progressPct / 100f).coerceIn(0f, 1f)
    val subtitle = buildString {
        if (item.seasonNum != null && item.episodeNum != null) {
            append("S${item.seasonNum} E${item.episodeNum}")
        }
        val remainingSec = (item.durationSec - item.positionSec).coerceAtLeast(0L)
        if (remainingSec > 60L) {
            if (isNotEmpty()) append(" • ")
            append("${remainingSec / 60L}m left")
        } else if (item.positionSec > 0L) {
            if (isNotEmpty()) append(" • ")
            append(formatTimeMMSS(item.positionSec))
        }
    }

    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = sizedModifier,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { state ->
                    focused = state.isFocused
                    if (state.isFocused) onFocused?.invoke()
                },
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = BgSurface,
                contentColor = TextPrimary,
                focusedContainerColor = BgElevated,
                focusedContentColor = TextPrimary
            ),
            scale = tvCardScale(1.05f),
            border = tvCardBorder(shape = shape),
            glow = tvCardGlow()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(fallbackGradientFor(item.title))
            ) {
                StalkerAsyncImage(
                    url = item.poster,
                    contentDescription = item.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                // Subtle bottom scrim solely for the thin progress bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, BgDeep.copy(alpha = 0.85f))
                            )
                        )
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (focused) AccentRed else BgDeep.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Resume",
                        tint = TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                TvProgressBar(
                    progress = progress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    height = 3.5.dp
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = if (focused) TextPrimary else TextPrimary.copy(alpha = 0.90f),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) TextPrimary.copy(alpha = 0.75f) else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun FavoriteCard(
    item: FavoriteItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 148.dp,
    onLongClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(10.dp)
    val sizedModifier = if (width != null) modifier.width(width) else modifier.fillMaxWidth()
    val isLive = item.itemType == "live"
    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = sizedModifier,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Surface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused },
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = BgSurface,
                contentColor = TextPrimary,
                focusedContainerColor = BgElevated,
                focusedContentColor = TextPrimary
            ),
            scale = tvCardScale(1.05f),
            border = tvCardBorder(shape = shape),
            glow = tvCardGlow()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(fallbackGradientFor(item.title))
            ) {
                if (isLive) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LiveTv,
                            contentDescription = null,
                            tint = TextMuted.copy(alpha = 0.4f),
                            modifier = Modifier.size(36.dp)
                        )
                        StalkerAsyncImage(
                            url = item.poster,
                            contentDescription = item.title,
                            modifier = Modifier.size(72.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                } else {
                    StalkerAsyncImage(
                        url = item.poster.ifBlank { item.backdrop },
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                // Compact top-right type pill
                Text(
                    text = when (item.itemType) {
                        "live" -> "LIVE"
                        "series" -> "SERIES"
                        else -> "MOVIE"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (isLive) AccentRed else BgDeep.copy(alpha = 0.80f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = if (focused) TextPrimary else TextPrimary.copy(alpha = 0.90f),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) TextPrimary.copy(alpha = 0.75f) else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null
) {
    val shape = RoundedCornerShape(999.dp)
    Surface(
        onClick = onClick,
        modifier = modifier,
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
        glow = tvCardGlow(
            glowColor = if (selected) AccentRed.copy(alpha = 0.55f) else FocusBorderWhite.copy(alpha = 0.22f),
            elevation = 10.dp
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                maxLines = 1
            )
            if (count != null && count > 0) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) TextPrimary.copy(alpha = 0.9f) else TextMuted
                )
            }
        }
    }
}

@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = true,
    enabled: Boolean = true,
    loading: Boolean = false
) {
    val shape = RoundedCornerShape(8.dp)
    val container = if (primary) AccentRed else GlassSurface
    val focusedContainer = if (primary) AccentRedBright else BgElevated

    Surface(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = container,
            contentColor = TextPrimary,
            focusedContainerColor = focusedContainer,
            focusedContentColor = TextPrimary,
            disabledContainerColor = BgSurface.copy(alpha = 0.5f),
            disabledContentColor = TextMuted
        ),
        scale = tvCardScale(1.05f),
        border = ClickableSurfaceDefaults.border(
            border = Border.None,
            focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
        ),
        glow = tvCardGlow(
            glowColor = if (primary) AccentRed.copy(alpha = 0.6f) else FocusBorderWhite.copy(alpha = 0.25f),
            elevation = 14.dp
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = TextPrimary,
                    strokeWidth = 2.dp
                )
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) TextPrimary else TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) TextPrimary else TextMuted,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun QrCodeCard(
    matrix: QrCodeMatrix,
    modifier: Modifier = Modifier,
    qrSize: Dp = 204.dp,
    quietZoneModules: Int = 4
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(qrSize)) {
            val totalModules = matrix.size + quietZoneModules * 2
            val cellPx = size.minDimension / totalModules.toFloat()
            val boardPx = cellPx * totalModules
            val offsetX = (size.width - boardPx) / 2f
            val offsetY = (size.height - boardPx) / 2f

            drawRect(color = Color.White, size = size)

            // Draw slightly overlapped rects (+0.35px) to prevent sub-pixel hairline gaps on 1080p TVs
            val drawCell = cellPx + 0.35f
            for (r in 0 until matrix.size) {
                val top = offsetY + (r + quietZoneModules) * cellPx
                for (c in 0 until matrix.size) {
                    if (matrix.get(r, c)) {
                        val left = offsetX + (c + quietZoneModules) * cellPx
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(left, top),
                            size = Size(drawCell, drawCell)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TvProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
    fillColor: Color = AccentRed,
    trackColor: Color = Color(0x55FFFFFF)
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(trackColor)
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clamped)
                    .clip(RoundedCornerShape(999.dp))
                    .background(fillColor)
            )
        }
    }
}

@Composable
fun SyncProgressBanner(
    syncState: SyncState,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = syncState.inProgress,
        enter = fadeIn() + slideInVertically(initialOffsetY = { -it }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
        modifier = modifier
    ) {
        val pct = (syncState.progress.coerceIn(0f, 1f) * 100).toInt()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(BgSurface.copy(alpha = 0.96f))
                .border(1.dp, AccentRed.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Sync,
                contentDescription = null,
                tint = AccentRed,
                modifier = Modifier.size(18.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = syncState.phase.ifBlank { "Updating your library…" },
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelMedium,
                        color = AccentRedBright,
                        fontWeight = FontWeight.Bold
                    )
                }
                TvProgressBar(
                    progress = syncState.progress,
                    modifier = Modifier.fillMaxWidth(),
                    height = 4.dp
                )
            }
        }
    }
}

@Composable
fun ToastOverlay(
    toast: ToastData?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = toast != null,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
        modifier = modifier
    ) {
        if (toast != null) {
            val accent = when (toast.tone) {
                ToastTone.SUCCESS -> SuccessGreen
                ToastTone.ERROR -> AccentRed
                ToastTone.INFO -> FocusBorderWhite
            }
            val icon = when (toast.tone) {
                ToastTone.SUCCESS -> Icons.Rounded.CheckCircle
                ToastTone.ERROR -> Icons.Rounded.Error
                ToastTone.INFO -> Icons.Rounded.Info
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgElevated.copy(alpha = 0.96f))
                    .border(1.5.dp, accent.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = toast.message,
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    badge: String? = null
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary
        )
        if (!badge.isNullOrBlank()) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(BgElevated)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

fun formatTimeMMSS(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val mins = (safe % 3600L) / 60L
    val secs = safe % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}

fun formatRuntime(minutes: Int): String {
    if (minutes <= 0) return ""
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

@Composable
fun PortalStatusCard(
    errorCode: String?,
    errorMessage: String?,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "Try Again",
    onOpenDiagnostics: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
) {
    val (headline, hint) = remember(errorCode, errorMessage) {
        DiagnosticsLog.plainLanguageHint(errorCode, errorMessage)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(BgSurface)
            .border(1.5.dp, WarningAmber.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = WarningAmber,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = headline,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            text = hint,
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onRetry != null) {
                ActionButton(
                    text = retryLabel,
                    icon = Icons.Rounded.Sync,
                    primary = true,
                    onClick = onRetry
                )
            }
            if (onOpenDiagnostics != null) {
                ActionButton(
                    text = "Get Help",
                    icon = Icons.Rounded.Info,
                    primary = onRetry == null,
                    onClick = onOpenDiagnostics
                )
            }
            if (onOpenSettings != null) {
                ActionButton(
                    text = "Portal Settings",
                    icon = Icons.Rounded.Settings,
                    primary = false,
                    onClick = onOpenSettings
                )
            }
        }
    }
}

private val CHANNEL_PREFIX_REGEX = Regex(
    """^(?:(?:\|[A-Z]{2,4}\||\[[A-Z0-9]{2,5}\]|[A-Z]{2,4}\s*[|:\-])\s*)+""",
    RegexOption.IGNORE_CASE
)

fun stripChannelPrefix(rawName: String): String {
    val trimmed = rawName.trim()
    val stripped = CHANNEL_PREFIX_REGEX.replace(trimmed, "").trim()
    return stripped.ifEmpty { trimmed }
}

private val clockFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("h:mm a", Locale.US)
}

fun formatClockTime(epochSec: Long): String {
    if (epochSec <= 0L) return ""
    val fmt = clockFormatThreadLocal.get() ?: SimpleDateFormat("h:mm a", Locale.US)
    return fmt.format(Date(epochSec * 1000L))
}

fun formatRelativeSyncTime(epochSec: Long?): String {
    if (epochSec == null || epochSec <= 0L) return "Never synced"
    val diffSec = (System.currentTimeMillis() / 1000L - epochSec).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "Just now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        diffSec < 86400L -> "${diffSec / 3600L}h ago"
        else -> "${diffSec / 86400L}d ago"
    }
}

fun filterCategoriesByQuery(categories: List<Category>, rawQuery: String): List<Category> {
    val tokens = rawQuery.trim().lowercase(Locale.US)
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return categories
    return categories.filter { cat ->
        val haystack = cat.title.lowercase(Locale.US)
        tokens.all { token -> haystack.contains(token) }
    }
}

@Composable
fun GroupFilterTrigger(
    query: String,
    matchCount: Int? = null,
    placeholder: String = "Filter groups…",
    modifier: Modifier = Modifier,
    onOpenDialog: () -> Unit,
    onClear: () -> Unit
) {
    val hasQuery = query.isNotBlank()
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onOpenDialog,
            modifier = Modifier.weight(1f),
            shape = ClickableSurfaceDefaults.shape(shape = shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (hasQuery) AccentRed.copy(alpha = 0.22f) else BgDeep.copy(alpha = 0.72f),
                contentColor = if (hasQuery) TextPrimary else TextMuted,
                focusedContainerColor = if (hasQuery) AccentRed else BgElevated,
                focusedContentColor = TextPrimary
            ),
            scale = tvCardScale(1.02f),
            border = ClickableSurfaceDefaults.border(
                border = Border(
                    BorderStroke(1.dp, if (hasQuery) AccentRedBright.copy(alpha = 0.7f) else BorderSubtle),
                    shape = shape
                ),
                focusedBorder = Border(BorderStroke(2.dp, FocusBorderWhite), shape = shape)
            ),
            glow = tvCardGlow(elevation = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Filter groups",
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (hasQuery) query.trim() else placeholder,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (hasQuery) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (hasQuery && matchCount != null) {
                    Text(
                        text = "$matchCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary.copy(alpha = 0.85f),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (hasQuery) {
            Surface(
                onClick = onClear,
                modifier = Modifier.size(30.dp),
                shape = ClickableSurfaceDefaults.shape(shape = shape),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = BgElevated,
                    contentColor = TextMuted,
                    focusedContainerColor = AccentRed,
                    focusedContentColor = TextPrimary
                ),
                scale = tvCardScale(1.06f),
                border = tvCardBorder(shape = shape, focusedWidth = 2.dp),
                glow = tvCardGlow(elevation = 6.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear group filter",
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun GroupFilterDialog(
    title: String = "Filter Groups",
    initialQuery: String,
    placeholder: String = "e.g., Telugu, Sports, News",
    onApply: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(initialQuery) { mutableStateOf(initialQuery) }
    var voiceFallbackHint by remember { mutableStateOf(false) }
    val fieldFocusRequester = remember { FocusRequester() }
    val launchVoiceFilter = rememberVoiceInputLauncher(
        prompt = "Speak group name to filter",
        onResult = { spoken ->
            voiceFallbackHint = false
            draft = spoken
            onApply(spoken)
            onDismiss()
        },
        onFallbackToKeyboard = {
            voiceFallbackHint = true
            runCatching { fieldFocusRequester.requestFocus() }
        }
    )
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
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
                textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                placeholder = { Text(placeholder, color = TextMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        onApply(draft.trim())
                        onDismiss()
                    }
                ),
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
            if (voiceFallbackHint) {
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
                    onClick = launchVoiceFilter
                )
                if (draft.isNotBlank() || initialQuery.isNotBlank()) {
                    ActionButton(
                        text = "Clear",
                        primary = false,
                        onClick = {
                            onApply("")
                            onDismiss()
                        }
                    )
                }
                ActionButton(text = "Cancel", primary = false, onClick = onDismiss)
                ActionButton(
                    text = "Filter",
                    icon = Icons.Rounded.Search,
                    primary = true,
                    onClick = {
                        onApply(draft.trim())
                        onDismiss()
                    }
                )
            }
        }
    }
}

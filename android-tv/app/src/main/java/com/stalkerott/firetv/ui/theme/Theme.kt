package com.stalkerott.firetv.ui.theme

import android.content.Context
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.material3.darkColorScheme as m3DarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import coil.ImageLoader
import com.stalkerott.firetv.model.PortalConfig
import com.stalkerott.firetv.ui.components.StalkerImageLoader as ComponentsStalkerImageLoader

val BgDeep = Color(0xFF0A0C12)
val BgSurface = Color(0xFF161922)
val BgElevated = Color(0xFF1F2433)
val AccentRed = Color(0xFFE50914)
val AccentRedBright = Color(0xFFFF2430)
val AccentRedDark = Color(0xFFB20710)
val TextPrimary = Color(0xFFF5F7FA)
val TextMuted = Color(0xFF9AA3B2)
val SuccessGreen = Color(0xFF22C55E)
val WarningAmber = Color(0xFFF59E0B)
val BorderSubtle = Color(0xFF282E3F)
val FocusBorderWhite = Color(0xFFF5F7FA)
val GlassSurface = Color(0xCC1C2130)

val TvOverscanHorizontal = 28.dp
val TvOverscanVertical = 22.dp

val LocalStalkerImageLoader = staticCompositionLocalOf<ImageLoader> {
    error("LocalStalkerImageLoader must be provided by StalkerOttTheme")
}

@OptIn(ExperimentalFoundationApi::class)
internal val TvBringIntoViewSpec = object : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> =
        tween(durationMillis = 140, easing = FastOutSlowInEasing)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val leadingEdge = offset
        val trailingEdge = offset + size
        return when {
            leadingEdge >= 0f && trailingEdge <= containerSize -> 0f
            leadingEdge < 0f && trailingEdge > containerSize -> 0f
            kotlin.math.abs(leadingEdge) < kotlin.math.abs(trailingEdge - containerSize) -> leadingEdge
            else -> trailingEdge - containerSize
        }
    }
}

private val TvColorScheme = darkColorScheme(
    primary = AccentRed,
    onPrimary = TextPrimary,
    primaryContainer = AccentRedDark,
    onPrimaryContainer = TextPrimary,
    secondary = BgElevated,
    onSecondary = TextPrimary,
    secondaryContainer = BgSurface,
    onSecondaryContainer = TextPrimary,
    tertiary = WarningAmber,
    onTertiary = BgDeep,
    background = BgDeep,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgElevated,
    onSurfaceVariant = TextMuted,
    error = AccentRed,
    onError = TextPrimary,
    border = BorderSubtle,
    borderVariant = FocusBorderWhite,
    scrim = Color(0xCC000000)
)

private val Material3ColorScheme = m3DarkColorScheme(
    primary = AccentRed,
    onPrimary = TextPrimary,
    primaryContainer = AccentRedDark,
    onPrimaryContainer = TextPrimary,
    secondary = BgElevated,
    onSecondary = TextPrimary,
    tertiary = WarningAmber,
    onTertiary = BgDeep,
    background = BgDeep,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgElevated,
    onSurfaceVariant = TextMuted,
    outline = BorderSubtle,
    error = AccentRed,
    onError = TextPrimary
)

private val TvTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 25.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 15.sp
    )
)

object StalkerImageLoader {
    const val MEMORY_CACHE_PERCENT = ComponentsStalkerImageLoader.MEMORY_CACHE_PERCENT
    const val DISK_CACHE_MAX_BYTES = ComponentsStalkerImageLoader.DISK_CACHE_MAX_BYTES

    fun get(context: Context): ImageLoader = ComponentsStalkerImageLoader.get(context)

    fun updatePortalConfig(config: PortalConfig) = ComponentsStalkerImageLoader.updatePortalConfig(config)

    fun trimMemory(context: Context) = ComponentsStalkerImageLoader.trimMemory(context)

    fun clearImageCache(context: Context) = ComponentsStalkerImageLoader.clearImageCache(context)
}

fun clearImageCache(context: Context) = ComponentsStalkerImageLoader.clearImageCache(context)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StalkerOttTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val imageLoader = remember(context) {
        ComponentsStalkerImageLoader.get(context)
    }

    CompositionLocalProvider(
        LocalStalkerImageLoader provides imageLoader,
        LocalBringIntoViewSpec provides TvBringIntoViewSpec
    ) {
        androidx.compose.material3.MaterialTheme(
            colorScheme = Material3ColorScheme
        ) {
            MaterialTheme(
                colorScheme = TvColorScheme,
                typography = TvTypography,
                content = content
            )
        }
    }
}

fun parseHexColor(hex: String, fallback: Color = AccentRed): Color {
    val cleaned = hex.trim().removePrefix("#")
    val parsed = cleaned.toLongOrNull(16) ?: return fallback
    return when (cleaned.length) {
        6 -> Color(0xFF000000L or parsed)
        8 -> Color(parsed)
        else -> fallback
    }
}

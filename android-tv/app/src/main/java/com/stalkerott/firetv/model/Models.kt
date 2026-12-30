package com.stalkerott.firetv.model

import com.stalkerott.firetv.data.StalkerParsers
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/**
 * Generates StbEmu / Infomir MAG-compatible default hardware identity values.
 * - MAC uses Infomir's IEEE OUI prefix 00:1A:79 followed by 3 non-zero random hex pairs.
 * - Serial Number uses 13 uppercase hex characters (matching MAG / StbEmu MD5-slice SN format).
 */
object StbIdentityGenerator {
    const val MAG_OUI_PREFIX = "00:1A:79"
    const val SERIAL_LENGTH = 13
    private val HEX_CHARS = "0123456789ABCDEF".toCharArray()
    private val random = SecureRandom()

    fun generateMac(): String {
        val bytes = ByteArray(3)
        do {
            random.nextBytes(bytes)
        } while (bytes[0].toInt() == 0 && bytes[1].toInt() == 0 && bytes[2].toInt() == 0)
        return "%s:%02X:%02X:%02X".format(
            Locale.US,
            MAG_OUI_PREFIX,
            bytes[0].toInt() and 0xFF,
            bytes[1].toInt() and 0xFF,
            bytes[2].toInt() and 0xFF
        )
    }

    fun generateSerialNumber(): String {
        val chars = CharArray(SERIAL_LENGTH) { HEX_CHARS[random.nextInt(HEX_CHARS.size)] }
        return String(chars)
    }
}

data class PortalConfig(
    val portalUrl: String = "",
    val mac: String = "",
    val sn: String = "",
    val stbModel: String = "MAG250",
    val deviceId: String = "",
    val deviceId2: String = "",
    val signature: String = ""
) {
    val normalizedMac: String
        get() = mac.trim().uppercase(Locale.US)

    val isConfigured: Boolean
        get() = portalUrl.isNotBlank() && mac.isNotBlank()

    fun portalId(): String {
        val origin = StalkerParsers.normalizeOrigin(portalUrl)
            .ifBlank { portalUrl.trim().lowercase(Locale.US) }
        val normMac = normalizedMac
        if (origin.isEmpty() && normMac.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$origin|$normMac".toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}

/**
 * StbEmu-style Portal Profile storing a complete STB configuration (URL, MAC, SN, Model, Device IDs).
 */
data class PortalProfile(
    val id: String,
    val name: String,
    val avatarColor: String = "#E50914",
    val config: PortalConfig = PortalConfig(),
    val createdAt: Long = System.currentTimeMillis() / 1000L
)

data class ScopedSearchTarget(
    val kind: String,
    val categoryExternalId: String?,
    val categoryTitle: String
)

data class MyListPayload(
    val continueWatching: List<WatchProgressItem>,
    val favorites: List<FavoriteItem>
)

data class Profile(
    val id: Long,
    val name: String,
    val avatarColor: String,
    val createdAt: Long
)

data class Category(
    val kind: String,
    val externalId: String,
    val title: String,
    val alias: String = "",
    val count: Int = 0,
    val censored: Boolean = false,
    val hidden: Boolean = false,
    val pinned: Boolean = false,
    val sortOrder: Int = 0
)

data class CategoryPref(
    val portalId: String = "",
    val kind: String,
    val externalId: String,
    val hidden: Boolean = false,
    val pinned: Boolean = false,
    val sortOrder: Int = 0
)

data class NowNextProgram(
    val title: String,
    val startTs: Long,
    val endTs: Long,
    val progressPct: Float = 0f,
    val description: String = ""
)

data class ChannelItem(
    val externalId: String,
    val number: Int,
    val name: String,
    val categoryExternalId: String,
    val categoryTitle: String,
    val cmd: String,
    val logo: String,
    val hd: Boolean,
    val nowPlaying: NowNextProgram? = null,
    val nextPlaying: NowNextProgram? = null,
    val isFavorite: Boolean = false,
    val censored: Boolean = false
)

data class StreamedChannelsResult(
    val emitted: Int,
    val skipped: Int = 0,
    val completed: Boolean = true,
    val error: String? = null,
    val errorCode: String? = null
)

data class EpgProgram(
    val channelExternalId: String,
    val startTs: Long,
    val endTs: Long,
    val title: String,
    val description: String,
    val category: String
)

data class EpgChannelRow(
    val channel: ChannelItem,
    val programs: List<EpgProgram>
)

data class EpgGridData(
    val startTs: Long,
    val endTs: Long,
    val nowTs: Long,
    val rows: List<EpgChannelRow>
)

data class VodItem(
    val externalId: String,
    val kind: String,
    val title: String,
    val cleanTitle: String,
    val year: Int?,
    val categoryExternalId: String,
    val categoryTitle: String,
    val cmd: String,
    val poster: String,
    val backdrop: String,
    val overview: String,
    val rating: Double,
    val runtimeMin: Int,
    val genres: List<String>,
    val director: String,
    val actors: String,
    val trailerKey: String,
    val tmdbId: Int?,
    val tmdbEnriched: Boolean,
    val isFavorite: Boolean = false,
    val addedAt: Long = 0L,
    val censored: Boolean = false,
    val sourceType: String = "",
    val embeddedEpisodes: List<Int> = emptyList()
)

data class EpisodeItem(
    val seriesExternalId: String,
    val seasonNum: Int,
    val episodeNum: Int,
    val externalId: String,
    val title: String,
    val overview: String,
    val cmd: String,
    val durationMin: Int,
    val stillUrl: String,
    val positionSec: Long = 0L,
    val durationSec: Long = 0L,
    val completed: Boolean = false,
    val sourceType: String = "",
    val seasonId: String = ""
) {
    val progressPct: Float
        get() = when {
            completed -> 100f
            durationSec <= 0L -> 0f
            else -> ((positionSec.toFloat() / durationSec.toFloat()) * 100f).coerceIn(0f, 100f)
        }
}

data class SeasonGroup(
    val seasonNum: Int,
    val episodes: List<EpisodeItem>
)

data class VodDetail(
    val item: VodItem,
    val seasons: List<SeasonGroup>,
    val resumePositionSec: Long = 0L,
    val resumeDurationSec: Long = 0L,
    val nextEpisode: EpisodeItem? = null,
    val detailErrorCode: String? = null,
    val detailErrorMsg: String? = null
)

data class WatchProgressItem(
    val profileId: Long,
    val itemType: String,
    val externalId: String,
    val seriesExternalId: String,
    val seasonNum: Int?,
    val episodeNum: Int?,
    val title: String,
    val poster: String,
    val positionSec: Long,
    val durationSec: Long,
    val completed: Boolean,
    val updatedAt: Long,
    val contentKey: String = "",
    val tmdbId: Int? = null
) {
    val progressPct: Float
        get() = when {
            completed -> 100f
            durationSec <= 0L -> 0f
            else -> ((positionSec.toFloat() / durationSec.toFloat()) * 100f).coerceIn(0f, 100f)
        }
}

data class FavoriteItem(
    val itemType: String,
    val externalId: String,
    val title: String,
    val subtitle: String,
    val poster: String,
    val backdrop: String,
    val rating: Double,
    val year: Int?,
    val number: Int?
)

data class HomeRow(
    val id: String,
    val title: String,
    val kind: String,
    val vodItems: List<VodItem> = emptyList(),
    val liveItems: List<ChannelItem> = emptyList()
)

data class HomePayload(
    val hero: VodItem?,
    val continueWatching: List<WatchProgressItem>,
    val favorites: List<FavoriteItem>,
    val rows: List<HomeRow>
)

data class SearchResults(
    val query: String,
    val elapsedMs: Long,
    val live: List<ChannelItem>,
    val movies: List<VodItem>,
    val series: List<VodItem>
)

data class ConnectionTestResult(
    val ok: Boolean,
    val portalUrl: String,
    val endpoint: String,
    val handshakeOk: Boolean,
    val profileOk: Boolean,
    val errorCode: String? = null,
    val errorMsg: String? = null
)

data class CatalogCounts(
    val channels: Int = 0,
    val movies: Int = 0,
    val series: Int = 0,
    val episodes: Int = 0,
    val epg: Int = 0
)

data class SyncState(
    val inProgress: Boolean = false,
    val phase: String = "",
    val progress: Float = 0f,
    val lastSyncAt: Long? = null,
    val lastStatus: String = "idle",
    val lastError: String? = null,
    val lastErrorCode: String? = null,
    val counts: CatalogCounts = CatalogCounts()
)

data class ResolvedStream(
    val streamUrl: String,
    val headers: Map<String, String>,
    val title: String,
    val subtitle: String,
    val itemType: String,
    val externalId: String,
    val seriesExternalId: String = "",
    val seasonNum: Int? = null,
    val episodeNum: Int? = null,
    val poster: String = "",
    val resumePositionSec: Long = 0L,
    val categoryExternalId: String = ""
)

data class VodPageChunkResult(
    val items: List<VodItem>,
    val nextPage: Int,
    val totalItems: Int,
    val hasMore: Boolean
)

data class ChannelsPageChunkResult(
    val items: List<ChannelItem>,
    val nextPage: Int,
    val totalItems: Int,
    val hasMore: Boolean
)

data class CategorySyncState(
    val kind: String,
    val categoryExternalId: String,
    val nextPage: Int = 1,
    val totalItems: Int = 0,
    val hasMore: Boolean = true,
    val lastSyncedAt: Long = 0L
)

data class PagedVodResult(
    val items: List<VodItem>,
    val hasMore: Boolean,
    val totalKnown: Int
)

data class PagedChannelsResult(
    val items: List<ChannelItem>,
    val hasMore: Boolean,
    val totalKnown: Int
)

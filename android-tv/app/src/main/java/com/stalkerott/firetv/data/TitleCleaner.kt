package com.stalkerott.firetv.data

import java.text.Normalizer
import java.util.Locale

object TitleCleaner {

    private const val MIN_YEAR = 1900
    private const val MAX_YEAR = 2035
    private const val MAX_FTS_TOKENS = 12

    private val FTS_RESERVED_KEYWORDS = setOf("AND", "OR", "NOT", "NEAR")

    private const val PREFIX_CODES =
        "EN|ENG|US|USA|UK|GB|CA|AU|NZ|FR|FRE|DE|GER|ES|SPA|IT|ITA|NL|BE|CH|AT|TR|IN|IND|HI|HIN|" +
            "AR|ARA|RU|RUS|PT|BR|PL|SE|NO|DK|FI|JP|JPN|KR|KOR|CN|ZH|LAT|MX|EU|INT|GR|RO|CZ|HU|UA|" +
            "4K|UHD|FHD|HD|SD|MULTI|VIP|NEW|TOP|VOD|PPV|MOV|SER|HDR|HEVC|RAW|3D|DOLBY"

    private val LEADING_PREFIX_REGEX = Regex(
        "^(?:\\s*(?:(?:$PREFIX_CODES)(?:/(?:$PREFIX_CODES))?)\\s*(?:\\||:(?!\\s*\\d)|-\\s+|/\\s+)" +
            "|\\s*[A-Z]{2,3}\\s*\\|)+",
        RegexOption.IGNORE_CASE
    )

    private val ENCLOSED_YEAR_REGEX = Regex("[(\\[]\\s*((?:19|20)\\d{2})\\s*[)\\]]")

    private const val ENCLOSED_TAG_PATTERN =
        "[(\\[]\\s*(?:(?:4K|UHD|FHD|HD|SD|2160P|1080P|720P|480P|HDR10\\+?|HDR|DV|HEVC|H\\.?265|H\\.?264|X265|X264|" +
            "BLURAY|BLU-RAY|BDRIP|BRRIP|WEBRIP|WEB-DL|WEBDL|HDRIP|DVDRIP|CAM|MULTI|DUAL(?:\\s+AUDIO)?|VOSTFR|" +
            "SUBBED|DUBBED|SUB|DUB|ATMOS|AAC|DTS|60FPS|50FPS|RAW|NEW|3D|UNRATED|EXTENDED|REMASTERED|" +
            "EN|US|UK|CA|FR|DE|ES|IT|NL|TR|IN|HI|AR|RU|PT|BR|PL|SE|NO|DK|JP|KR|CN|LAT|ENG|FRE|SPA|GER)" +
            "(?:\\s*[/\\-|+, ]\\s*)?)+[)\\]]"

    private val ENCLOSED_TAG_REGEX = Regex(ENCLOSED_TAG_PATTERN, RegexOption.IGNORE_CASE)
    private val LEADING_ENCLOSED_TAG_REGEX =
        Regex("^\\s*($ENCLOSED_TAG_PATTERN)\\s*", RegexOption.IGNORE_CASE)

    private val STANDALONE_TAG_REGEX = Regex(
        "(?:^|(?<=[\\s\\-|/]))(?:4K|UHD|FHD|HD|SD|2160p|1080p|720p|480p|HDR10\\+?|HDR|HEVC|H\\.?265|H\\.?264|" +
            "x265|x264|BLURAY|BLU-RAY|BDRIP|BRRIP|WEBRIP|WEB-DL|WEBDL|HDRIP|DVDRIP|MULTI|VOSTFR|" +
            "DUAL\\s+AUDIO|SUBBED|DUBBED|ATMOS|60FPS|50FPS|DTS-HD)(?=$|[\\s\\-|/,])",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_YEAR_REGEX = Regex("(?:[\\s\\-|/]+)((?:19|20)\\d{2})\\s*$")
    private val EDGE_SEP_REGEX = Regex("^[\\s\\-|:/•·]+|[\\s\\-|:/•·]+$")
    private val MULTI_SPACE_REGEX = Regex("\\s{2,}")
    private val FTS_TOKEN_REGEX = Regex("[\\p{L}\\p{N}]+")
    private val DIACRITICS_REGEX = Regex("\\p{Mn}+")
    private val APOSTROPHE_REGEX = Regex("['’`]")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val SEASON_EPISODE_REGEX = Regex("(?i)\\bS(\\d{1,2})[\\s._-]*E(\\d{1,4})\\b")
    private val ALT_SEASON_EPISODE_REGEX = Regex("(?i)\\b(\\d{1,2})x(\\d{1,4})\\b")
    private val VERBOSE_SEASON_EPISODE_REGEX =
        Regex("(?i)\\bSeason\\s*(\\d{1,2})(?:[\\s,:/-]+)(?:Episode|Ep\\.?)\\s*(\\d{1,4})\\b")

    fun isValidReleaseYear(year: Int): Boolean = year in MIN_YEAR..MAX_YEAR

    fun cleanMediaTitle(rawTitle: String): Pair<String, Int?> {
        if (rawTitle.isBlank()) return "" to null

        var text = rawTitle.trim().replace('_', ' ')
        if (!text.contains(' ') && text.count { it == '.' } >= 2) {
            text = text.replace('.', ' ')
        }

        var year: Int? = null

        var prev: String? = null
        while (prev != text) {
            prev = text
            text = LEADING_PREFIX_REGEX.replace(text, "").trim()
            val leadingTag = LEADING_ENCLOSED_TAG_REGEX.find(text)
            if (leadingTag != null) {
                text = text.substring(leadingTag.range.last + 1).trim()
            }
        }

        val enclosedYears = ENCLOSED_YEAR_REGEX.findAll(text).toList()
        for (match in enclosedYears.asReversed()) {
            val candidate = match.groupValues[1].toIntOrNull() ?: continue
            if (isValidReleaseYear(candidate)) {
                year = candidate
                val withoutYear = (
                    text.substring(0, match.range.first) + " " +
                        text.substring(match.range.last + 1)
                    ).trim()
                if (withoutYear.isNotEmpty()) {
                    text = withoutYear
                }
                break
            }
        }

        text = ENCLOSED_TAG_REGEX.replace(text, " ")
        text = STANDALONE_TAG_REGEX.replace(text, " ")
        text = LEADING_PREFIX_REGEX.replace(text, "")
        text = EDGE_SEP_REGEX.replace(text, "")

        if (year == null) {
            val trailingMatch = TRAILING_YEAR_REGEX.find(text)
            if (trailingMatch != null) {
                val candidate = trailingMatch.groupValues[1].toIntOrNull()
                val prefix = EDGE_SEP_REGEX.replace(
                    text.substring(0, trailingMatch.range.first),
                    ""
                ).trim()
                if (candidate != null && isValidReleaseYear(candidate) && prefix.length >= 2) {
                    year = candidate
                    text = prefix
                }
            }
        }

        text = EDGE_SEP_REGEX.replace(text, "")
        text = MULTI_SPACE_REGEX.replace(text, " ").trim()

        return if (text.isEmpty()) rawTitle.trim() to year else text to year
    }

    fun parseSeasonEpisode(text: String): Pair<Int, Int>? {
        if (text.isBlank()) return null
        SEASON_EPISODE_REGEX.find(text)?.let { m ->
            val s = m.groupValues[1].toIntOrNull()
            val e = m.groupValues[2].toIntOrNull()
            if (s != null && e != null && s > 0 && e > 0) return s to e
        }
        ALT_SEASON_EPISODE_REGEX.find(text)?.let { m ->
            val s = m.groupValues[1].toIntOrNull()
            val e = m.groupValues[2].toIntOrNull()
            if (s != null && e != null && s > 0 && e > 0) return s to e
        }
        VERBOSE_SEASON_EPISODE_REGEX.find(text)?.let { m ->
            val s = m.groupValues[1].toIntOrNull()
            val e = m.groupValues[2].toIntOrNull()
            if (s != null && e != null && s > 0 && e > 0) return s to e
        }
        return null
    }

    fun slugify(raw: String): String {
        if (raw.isBlank()) return ""
        val normalized = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKD)
        val ascii = DIACRITICS_REGEX.replace(normalized, "").lowercase(Locale.US)
        val withoutApostrophes = APOSTROPHE_REGEX.replace(ascii, "")
        return NON_ALNUM_REGEX.replace(withoutApostrophes, "-").trim('-')
    }

    fun buildContentKey(
        itemType: String,
        cleanTitle: String = "",
        year: Int? = null,
        seriesTitle: String = "",
        seasonNum: Int? = null,
        episodeNum: Int? = null,
        tmdbId: Int? = null
    ): String {
        val normalizedType = itemType.trim().lowercase(Locale.US)
        return when (normalizedType) {
            "movie" -> {
                if (tmdbId != null && tmdbId > 0) {
                    return "tmdb:movie|$tmdbId"
                }
                buildTitleContentKey(
                    itemType = "movie",
                    cleanTitle = cleanTitle,
                    year = year
                )
            }
            "episode" -> {
                val titleKey = buildTitleContentKey(
                    itemType = "episode",
                    cleanTitle = cleanTitle,
                    year = year,
                    seriesTitle = seriesTitle,
                    seasonNum = seasonNum,
                    episodeNum = episodeNum
                )
                if (titleKey.isNotEmpty()) return titleKey
                val parsed = parseSeasonEpisode(cleanTitle)
                val s = seasonNum?.takeIf { it > 0 } ?: parsed?.first
                val e = episodeNum?.takeIf { it > 0 } ?: parsed?.second
                if (tmdbId != null && tmdbId > 0 && s != null && e != null) {
                    "tmdb:episode|$tmdbId|s${s}e$e"
                } else {
                    ""
                }
            }
            else -> ""
        }
    }

    fun buildTitleContentKey(
        itemType: String,
        cleanTitle: String = "",
        year: Int? = null,
        seriesTitle: String = "",
        seasonNum: Int? = null,
        episodeNum: Int? = null
    ): String {
        val normalizedType = itemType.trim().lowercase(Locale.US)
        return when (normalizedType) {
            "movie" -> {
                val (cleaned, parsedYear) = cleanMediaTitle(cleanTitle)
                val slug = slugify(cleaned)
                if (slug.isEmpty()) return ""
                val resolvedYear = year?.takeIf { isValidReleaseYear(it) } ?: parsedYear ?: 0
                "movie|$slug|$resolvedYear"
            }
            "episode" -> {
                val parsed = parseSeasonEpisode(cleanTitle)
                val s = seasonNum?.takeIf { it > 0 } ?: parsed?.first ?: return ""
                val e = episodeNum?.takeIf { it > 0 } ?: parsed?.second ?: return ""
                val rawSeries = if (seriesTitle.isNotBlank()) {
                    seriesTitle
                } else {
                    extractSeriesBaseFromEpisodeTitle(cleanTitle)
                }
                val (cleanedSeries, _) = cleanMediaTitle(rawSeries)
                val slug = slugify(cleanedSeries)
                if (slug.isEmpty()) return ""
                "episode|$slug|s${s}e$e"
            }
            else -> ""
        }
    }

    private fun extractSeriesBaseFromEpisodeTitle(raw: String): String {
        if (raw.isBlank()) return ""
        val bulletIdx = raw.indexOf('•')
        val candidate = if (bulletIdx > 0) raw.substring(0, bulletIdx).trim() else raw
        val seMatch = SEASON_EPISODE_REGEX.find(candidate) ?: ALT_SEASON_EPISODE_REGEX.find(candidate)
        return if (seMatch != null && seMatch.range.first > 0) {
            candidate.substring(0, seMatch.range.first).trim()
        } else {
            candidate.trim()
        }
    }

    fun sanitizeFtsQuery(rawQuery: String): String {
        if (rawQuery.isBlank()) return ""
        val tokens = FTS_TOKEN_REGEX.findAll(rawQuery)
            .map { it.value }
            .filter { it.uppercase(Locale.US) !in FTS_RESERVED_KEYWORDS }
            .take(MAX_FTS_TOKENS)
            .toList()
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(" ") { "$it*" }
    }
}

fun cleanMediaTitle(rawTitle: String): Pair<String, Int?> = TitleCleaner.cleanMediaTitle(rawTitle)

fun sanitizeFtsQuery(rawQuery: String): String = TitleCleaner.sanitizeFtsQuery(rawQuery)

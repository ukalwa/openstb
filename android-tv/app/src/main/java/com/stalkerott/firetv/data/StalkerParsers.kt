package com.stalkerott.firetv.data

import org.json.JSONObject
import java.net.URI
import java.util.Locale

object StalkerParsers {

    private val SCHEME_REGEX = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val CMD_PREFIX_REGEX =
        Regex("^(?:(?:ffmpeg|ffrt\\d*|auto|solution)\\s+)+", RegexOption.IGNORE_CASE)
    private val PAREN_CODE_REGEX = Regex("\\(([A-Z]{2,6}\\d{3,6})\\)")
    private val SN_CODE_REGEX = Regex("\\b(SN\\d{3,6})\\b", RegexOption.IGNORE_CASE)
    private val BR_TAG_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val EPISODE_LABEL_REGEX = Regex("(?i)\\b(?:ep(?:isode)?\\.?\\s*|e)(\\d{1,4})\\b")

    private val CATEGORY_ADULT_REGEX = Regex(
        "(?i)(?:\\bxxx\\b|(?<!\\d)18\\+(?!\\d)|\\+18\\b|\\bporn\\w*|\\berotic\\w*|\\bnsfw\\b|" +
            "\\badults?(?:\\s+only)?\\b|\\bfor\\s+adults\\b|\\bsex\\s*tv\\b|\\bplayboy\\b|" +
            "\\bhustler\\b|\\bbrazzers\\b|\\bpenthouse\\b|\\bredlight\\b)"
    )

    private val ITEM_ADULT_REGEX = Regex(
        "(?i)(?:\\bxxx\\b|(?<!\\d)18\\+(?!\\d)|\\+18\\b|\\bporn\\w*|\\bnsfw\\b|" +
            "\\badults?\\s+only\\b|\\bfor\\s+adults\\b|\\badult\\s+(?:movies?|channels?|tv|vod|xxx|18\\+|content)\\b|" +
            "\\bsex\\s*tv\\b|\\bplayboy\\b|\\bhustler\\b|\\bbrazzers\\b|\\bpenthouse\\b|\\bredlight\\b)"
    )

    private val SERIES_CATEGORY_REGEX = Regex(
        "(?i)\\b(?:series|tv\\s*shows?|shows?|web\\s*series|dramas?|serials?|sitcoms?|docuseries|mini[\\s-]*series|natok|telenovelas?)\\b"
    )

    private val MOVIE_CATEGORY_REGEX = Regex(
        "(?i)\\b(?:movies?|films?|cinema)\\b"
    )

    private val LOCAL_BLOCKED_HOSTS = setOf("localhost", "127.0.0.1", "0.0.0.0", "::1", "[::1]")

    fun normalizePortalEndpoints(portalUrl: String): List<String> {
        var raw = portalUrl.trim()
        if (raw.isEmpty()) return emptyList()
        if (!SCHEME_REGEX.containsMatchIn(raw)) {
            raw = "http://$raw"
        }

        val uri = try {
            URI(raw)
        } catch (_: Exception) {
            return emptyList()
        }

        val scheme = uri.scheme?.lowercase(Locale.US) ?: return emptyList()
        val host = uri.host ?: return emptyList()
        val origin = if (uri.port != -1) "$scheme://$host:${uri.port}" else "$scheme://$host"

        val candidates = LinkedHashSet<String>()
        val rawPath = (uri.rawPath ?: "").trimEnd('/')
        val lowerPath = rawPath.lowercase(Locale.US)

        var basePath = when {
            lowerPath.endsWith("/server/load.php") -> {
                candidates.add("$origin$rawPath")
                rawPath.dropLast("/server/load.php".length)
            }
            lowerPath.endsWith("/load.php") -> {
                candidates.add("$origin$rawPath")
                rawPath.substringBeforeLast('/', "")
            }
            lowerPath.endsWith("/portal.php") -> {
                candidates.add("$origin$rawPath")
                rawPath.dropLast("/portal.php".length)
            }
            else -> rawPath
        }

        val lowerBase = basePath.lowercase(Locale.US)
        basePath = when {
            lowerBase.endsWith("/c/index.html") -> basePath.dropLast("/c/index.html".length)
            lowerBase.endsWith("/c") -> basePath.dropLast("/c".length)
            else -> basePath
        }.trimEnd('/')

        val baseUrl = "$origin$basePath"

        if (basePath.lowercase(Locale.US).endsWith("/stalker_portal")) {
            val parentPath = basePath.dropLast("/stalker_portal".length).trimEnd('/')
            val parentUrl = "$origin$parentPath"
            candidates.add("$baseUrl/server/load.php")
            candidates.add("$parentUrl/server/load.php")
            candidates.add("$parentUrl/portal.php")
            candidates.add("$baseUrl/portal.php")
        } else {
            candidates.add("$baseUrl/stalker_portal/server/load.php")
            candidates.add("$baseUrl/server/load.php")
            candidates.add("$baseUrl/portal.php")
        }

        if (basePath.isNotEmpty()) {
            candidates.add("$origin/stalker_portal/server/load.php")
            candidates.add("$origin/server/load.php")
            candidates.add("$origin/portal.php")
        }

        return candidates.toList()
    }

    fun cleanStreamCmd(cmd: String): String {
        if (cmd.isBlank()) return ""
        val unquoted = cmd.trim().trim('"', '\'').trim()
        return CMD_PREFIX_REGEX.replaceFirst(unquoted, "").trim()
    }

    fun isDirectPlayableUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        val host = extractHost(trimmed) ?: return false
        if (host.isEmpty() || host in LOCAL_BLOCKED_HOSTS) {
            return false
        }
        return true
    }

    fun resolvePortalAssetUrl(portalUrl: String, rawPath: String): String {
        val cleaned = rawPath.trim()
        if (cleaned.isEmpty()) return ""
        if (cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true) ||
            cleaned.startsWith("data:", ignoreCase = true)
        ) {
            return cleaned
        }

        val origin = extractOrigin(portalUrl)
        if (cleaned.startsWith("//")) {
            val scheme = origin.substringBefore("://", "http")
            return "$scheme:$cleaned"
        }
        if (origin.isEmpty()) return cleaned
        return if (cleaned.startsWith("/")) {
            "$origin$cleaned"
        } else {
            "$origin/$cleaned"
        }
    }

    /**
     * Resolves Live TV channel logos. Standard Stalker/Ministra portals often return bare image
     * filenames (e.g. "29277.jpeg") hosted under "<portalBase>/misc/logos/320/<filename>".
     */
    fun resolvePortalChannelLogoUrl(portalUrl: String, rawPath: String): String {
        val cleaned = rawPath.trim()
        if (cleaned.isEmpty()) return ""
        if (cleaned.startsWith("http://", ignoreCase = true) ||
            cleaned.startsWith("https://", ignoreCase = true) ||
            cleaned.startsWith("data:", ignoreCase = true) ||
            cleaned.startsWith("//") ||
            cleaned.startsWith("/") ||
            '/' in cleaned
        ) {
            return resolvePortalAssetUrl(portalUrl, cleaned)
        }
        val portalBase = derivePortalBaseUrl(portalUrl)
        if (portalBase.isEmpty()) return resolvePortalAssetUrl(portalUrl, cleaned)
        return "$portalBase/misc/logos/320/$cleaned"
    }

    fun isSeriesCategoryTitle(title: String, alias: String = ""): Boolean {
        val combined = "$title $alias".trim()
        if (combined.isEmpty()) return false
        return SERIES_CATEGORY_REGEX.containsMatchIn(combined)
    }

    fun isMixedMovieSeriesCategoryTitle(title: String, alias: String = ""): Boolean {
        val combined = "$title $alias".trim()
        if (combined.isEmpty()) return false
        return SERIES_CATEGORY_REGEX.containsMatchIn(combined) &&
            MOVIE_CATEGORY_REGEX.containsMatchIn(combined)
    }

    fun parseProfileBlockError(js: JSONObject): Pair<String?, String?> {
        val rawStatus = js.opt("status")
        val statusStr = rawStatus?.toString()?.trim().orEmpty()
        val isBlockedStatus = statusStr == "1" || statusStr == "2"

        val rawBlockMsg = js.optString("block_msg", "").trim()
        val rawMsg = js.optString("msg", "").trim()
        val combined = "$rawMsg $rawBlockMsg".trim()

        val extractedCode = extractErrorCode(combined)
        val hasBlockSignal = isBlockedStatus ||
            rawBlockMsg.isNotEmpty() ||
            extractedCode != null ||
            rawMsg.contains("blocked", ignoreCase = true)

        if (!hasBlockSignal) return null to null

        val cleanBlock = stripHtml(rawBlockMsg)
        val cleanMsg = stripHtml(rawMsg)
        val message = when {
            cleanMsg.isNotEmpty() && cleanBlock.isNotEmpty() &&
                !cleanBlock.contains(cleanMsg, ignoreCase = true) -> "$cleanMsg: $cleanBlock"
            cleanBlock.isNotEmpty() -> cleanBlock
            cleanMsg.isNotEmpty() -> cleanMsg
            else -> "Device blocked by Stalker portal"
        }

        val code = extractedCode ?: if (isBlockedStatus) "PORTAL_BLOCKED" else "PROFILE_BLOCKED"
        return code to message
    }

    fun derivePortalBaseUrl(endpointOrUrl: String): String {
        val raw = endpointOrUrl.trim()
        if (raw.isEmpty()) return ""
        val withScheme = if (SCHEME_REGEX.containsMatchIn(raw)) raw else "http://$raw"
        return try {
            val uri = URI(withScheme)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return ""
            val host = uri.host ?: return ""
            val origin = if (uri.port != -1) "$scheme://$host:${uri.port}" else "$scheme://$host"
            var path = (uri.rawPath ?: "").trimEnd('/')
            val lower = path.lowercase(Locale.US)
            val suffixes = listOf("/server/load.php", "/load.php", "/portal.php", "/c/index.html", "/c")
            for (suffix in suffixes) {
                if (lower.endsWith(suffix)) {
                    path = path.dropLast(suffix.length)
                    break
                }
            }
            path = path.trimEnd('/')
            "$origin$path"
        } catch (_: Exception) {
            ""
        }
    }

    fun derivePortalReferer(endpointOrUrl: String): String {
        val base = derivePortalBaseUrl(endpointOrUrl)
        return if (base.isEmpty()) "" else "$base/c/"
    }

    fun extractOrigin(portalUrl: String): String {
        val raw = portalUrl.trim()
        if (raw.isEmpty()) return ""
        val withScheme = if (SCHEME_REGEX.containsMatchIn(raw)) raw else "http://$raw"
        return try {
            val uri = URI(withScheme)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return ""
            val host = uri.host ?: return ""
            if (uri.port != -1) "$scheme://$host:${uri.port}" else "$scheme://$host"
        } catch (_: Exception) {
            ""
        }
    }

    fun normalizeOrigin(portalUrl: String): String {
        val raw = portalUrl.trim()
        if (raw.isEmpty()) return ""
        val withScheme = if (SCHEME_REGEX.containsMatchIn(raw)) raw else "http://$raw"
        return try {
            val uri = URI(withScheme)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return ""
            val host = uri.host?.lowercase(Locale.US) ?: return ""
            val port = uri.port
            val isDefaultPort = port == -1 ||
                (scheme == "http" && port == 80) ||
                (scheme == "https" && port == 443)
            if (isDefaultPort) "$scheme://$host" else "$scheme://$host:$port"
        } catch (_: Exception) {
            ""
        }
    }

    fun extractHost(url: String): String? {
        val raw = url.trim()
        if (raw.isEmpty()) return null
        val withScheme = if (SCHEME_REGEX.containsMatchIn(raw)) raw else "http://$raw"
        return try {
            URI(withScheme).host?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Strict RFC 6454 origin comparison: scheme, canonical host, and effective port must all match.
     * Prevents credential leakage across ports or HTTPS-to-HTTP protocol downgrades.
     */
    fun isSameOrigin(referenceUrl: String, candidateUrl: String): Boolean {
        val ref = parseOriginTuple(referenceUrl) ?: return false
        val cand = parseOriginTuple(candidateUrl) ?: return false
        return ref == cand
    }

    private fun parseOriginTuple(url: String): Triple<String, String, Int>? {
        val raw = url.trim()
        if (raw.isEmpty()) return null
        val withScheme = if (SCHEME_REGEX.containsMatchIn(raw)) raw else "http://$raw"
        return try {
            val uri = URI(withScheme)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
            val host = uri.host?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
            val effectivePort = when {
                uri.port > 0 -> uri.port
                scheme == "https" -> 443
                scheme == "http" -> 80
                else -> -1
            }
            Triple(scheme, host, effectivePort)
        } catch (_: Exception) {
            null
        }
    }

    fun isTruthyFlag(value: Any?): Boolean = when (value) {
        null, JSONObject.NULL -> false
        is Boolean -> value
        is Number -> value.toInt() != 0
        else -> {
            val s = value.toString().trim().lowercase(Locale.US)
            s == "1" || s == "true" || s == "yes"
        }
    }

    fun isAdultContent(
        censoredField: Any?,
        title: String,
        alias: String = "",
        isCategory: Boolean = false
    ): Boolean {
        if (isTruthyFlag(censoredField)) return true
        val fieldPresent = censoredField != null &&
            censoredField !== JSONObject.NULL &&
            censoredField.toString().trim().isNotEmpty()
        if (!fieldPresent || isCategory) {
            val combined = "$title $alias".trim()
            if (combined.isNotEmpty()) {
                val regex = if (isCategory) CATEGORY_ADULT_REGEX else ITEM_ADULT_REGEX
                if (regex.containsMatchIn(combined)) return true
            }
        }
        return false
    }

    fun parseSeasonEpisodeFromTitle(title: String): Pair<Int, Int>? =
        TitleCleaner.parseSeasonEpisode(title)

    fun parseEpisodeNumberFromTitle(title: String): Int? {
        if (title.isBlank()) return null
        TitleCleaner.parseSeasonEpisode(title)?.let { return it.second }
        EPISODE_LABEL_REGEX.find(title)?.let { m ->
            val n = m.groupValues[1].toIntOrNull()
            if (n != null && n > 0) return n
        }
        return null
    }

    fun isHtmlOrCloudflareChallenge(
        httpCode: Int,
        contentType: String?,
        body: String
    ): Boolean {
        val lowerType = contentType?.lowercase(Locale.US).orEmpty()
        val trimmedBody = body.trimStart()
        val lowerBody = trimmedBody.take(2048).lowercase(Locale.US)
        val hasCloudflareMarker = lowerBody.contains("cloudflare") ||
            lowerBody.contains("cf-browser-verification") ||
            lowerBody.contains("cf_chl_") ||
            lowerBody.contains("just a moment") ||
            lowerBody.contains("attention required") ||
            lowerBody.contains("checking your browser")
        val looksLikeHtml = lowerType.contains("text/html") ||
            lowerBody.startsWith("<!doctype") ||
            lowerBody.startsWith("<html") ||
            lowerBody.startsWith("<head") ||
            lowerBody.startsWith("<body")
        return when (httpCode) {
            403 -> looksLikeHtml || hasCloudflareMarker
            503, 429 -> hasCloudflareMarker
            else -> hasCloudflareMarker && looksLikeHtml
        }
    }

    fun stripHtml(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutBr = BR_TAG_REGEX.replace(raw, " ")
        val withoutTags = HTML_TAG_REGEX.replace(withoutBr, "")
        return WHITESPACE_REGEX.replace(withoutTags, " ").trim()
    }

    private fun extractErrorCode(text: String): String? {
        if (text.isBlank()) return null
        PAREN_CODE_REGEX.find(text)?.let { return it.groupValues[1].uppercase(Locale.US) }
        SN_CODE_REGEX.find(text)?.let { return it.groupValues[1].uppercase(Locale.US) }
        return null
    }
}

fun normalizePortalEndpoints(portalUrl: String): List<String> =
    StalkerParsers.normalizePortalEndpoints(portalUrl)

fun cleanStreamCmd(cmd: String): String =
    StalkerParsers.cleanStreamCmd(cmd)

fun resolvePortalAssetUrl(portalUrl: String, rawPath: String): String =
    StalkerParsers.resolvePortalAssetUrl(portalUrl, rawPath)

fun parseProfileBlockError(js: JSONObject): Pair<String?, String?> =
    StalkerParsers.parseProfileBlockError(js)

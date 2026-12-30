package com.stalkerott.firetv.data

import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * In-memory, strictly redacted diagnostics ring buffer for zero-server TV troubleshooting.
 * Never retains portal URLs, hostnames, IP addresses, MACs, serial numbers, device IDs, or tokens.
 */
data class DiagnosticEvent(
    val timestampSec: Long,
    val code: String,
    val category: String,
    val message: String
)

object DiagnosticsLog {
    private const val MAX_EVENTS = 80
    private val lock = Any()
    private val events = ArrayDeque<DiagnosticEvent>(MAX_EVENTS)

    private val urlRegex = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val ipv4Regex = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?\b""")
    private val macRegex = Regex("""\b(?:[0-9A-Fa-f]{2}[:\-]){5}[0-9A-Fa-f]{2}\b""")
    private val secretParamRegex = Regex(
        """(?i)\b(mac|sn|serial|device_id2?|signature|token|authorization|bearer|api_key|password|pin)\s*[=:]\s*[^\s,&;"]+"""
    )
    private val longHexRegex = Regex("""\b[0-9A-Fa-f]{24,}\b""")

    fun record(code: String, category: String, rawMessage: String) {
        val cleanCode = code.trim().ifEmpty { "INFO" }.take(24)
        val cleanCategory = category.trim().ifEmpty { "app" }.take(16)
        val cleanMsg = redact(rawMessage).take(160)
        val entry = DiagnosticEvent(
            timestampSec = System.currentTimeMillis() / 1000L,
            code = cleanCode,
            category = cleanCategory,
            message = cleanMsg
        )
        synchronized(lock) {
            if (events.size >= MAX_EVENTS) {
                events.removeFirst()
            }
            events.addLast(entry)
        }
    }

    fun recent(limit: Int = 25): List<DiagnosticEvent> = synchronized(lock) {
        val safe = limit.coerceIn(1, MAX_EVENTS)
        events.toList().takeLast(safe).reversed()
    }

    fun latestErrorCode(): String = synchronized(lock) {
        events.lastOrNull { it.code.startsWith("STK-") || it.code.startsWith("EXO-") || it.code == "SYNC-PARTIAL" }
            ?.code
            ?: "OK"
    }

    fun clear() = synchronized(lock) {
        events.clear()
    }

    fun redact(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(urlRegex, "<portal-url>")
            .replace(macRegex, "<mac>")
            .replace(secretParamRegex) { m -> "${m.groupValues[1]}=<redacted>" }
            .replace(ipv4Regex, "<ip>")
            .replace(longHexRegex, "<token>")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun mapStalkerCode(rawCode: String?, rawMessage: String?): String {
        val code = rawCode.orEmpty().uppercase(Locale.US)
        val msg = rawMessage.orEmpty().lowercase(Locale.US)
        return when {
            code == "CLOUDFLARE_BLOCKED" || "cloudflare" in msg -> "STK-CF-403"
            "serial" in msg || "sn " in msg || "device_id" in msg -> "STK-SN-LOCK"
            code == "AUTH_FAILED" || "handshake" in msg || "unauthorized" in msg || "401" in code -> "STK-AUTH-401"
            code == "STREAM_LIMIT" || "limit" in msg -> "STK-LIMIT"
            code == "NOTHING_TO_PLAY" || "nothing_to_play" in msg -> "STK-NO-LINK"
            code == "LOCALHOST_URL" -> "STK-LOCALHOST"
            code == "PAYLOAD_TOO_LARGE" -> "STK-MEM-CAP"
            code == "ALL_CHANNELS_UNSUPPORTED" -> "STK-NO-ALLCH"
            code.startsWith("HTTP_5") -> "STK-HTTP-5XX"
            code.startsWith("HTTP_4") -> "STK-HTTP-4XX"
            "timeout" in msg || "timed out" in msg -> "STK-TIMEOUT"
            code == "NETWORK_ERROR" || "unable to resolve" in msg || "connect" in msg -> "STK-NET-ERR"
            code == "INVALID_JSON" -> "STK-BAD-JSON"
            else -> "STK-ERR"
        }
    }

    fun mapExoErrorCode(errorCodeName: String?): String {
        val upper = errorCodeName.orEmpty().uppercase(Locale.US)
        return when {
            "BEHIND_LIVE_WINDOW" in upper -> "EXO-LIVE-LAG"
            "DECODER" in upper -> "EXO-DECODER"
            "AUDIO" in upper -> "EXO-AUDIO"
            "TIMEOUT" in upper -> "EXO-TIMEOUT"
            "HTTP" in upper || "IO_" in upper || "NETWORK" in upper -> "EXO-NET-IO"
            "PARSING" in upper -> "EXO-PARSE"
            "DRM" in upper -> "EXO-DRM"
            upper.isNotBlank() -> "EXO-ERR"
            else -> "EXO-UNKNOWN"
        }
    }

    /**
     * Maps internal diagnostic codes to a plain-language headline + actionable living-room hint.
     */
    fun plainLanguageHint(code: String?, rawMessage: String? = null): Pair<String, String> {
        val normalized = (code?.trim()?.uppercase(Locale.US)).orEmpty()
            .ifEmpty { if (!rawMessage.isNullOrBlank()) mapStalkerCode(null, rawMessage) else "" }
        return when (normalized) {
            "STK-CF-403" ->
                "Portal Blocked by Firewall" to
                    "Your provider is temporarily blocking requests. Wait a few minutes, disable any VPN, or switch Portal Profiles."
            "STK-SN-LOCK" ->
                "Serial Number Not Accepted" to
                    "Your provider requires a matching Serial Number for this MAC address. Update it in Settings."
            "STK-AUTH-401" ->
                "MAC Address Not Authorized" to
                    "Check that your provider has this MAC address active on your subscription."
            "STK-LIMIT" ->
                "Connection Limit Reached" to
                    "Another device may be watching on this account. Stop playback elsewhere and try again."
            "STK-NO-LINK" ->
                "Stream Unavailable" to
                    "This channel or title isn't available right now. Try another one or retry shortly."
            "STK-TIMEOUT" ->
                "Portal Timed Out" to
                    "Your portal took too long to respond. Try again in a moment."
            "STK-NET-ERR" ->
                "Cannot Reach Portal" to
                    "Check your Wi-Fi connection and verify the Portal URL in Settings."
            "STK-HTTP-5XX" ->
                "Portal Server Unavailable" to
                    "Your provider's server appears to be down. Try again shortly."
            "STK-HTTP-4XX" ->
                "Portal Rejected Request" to
                    "Double-check your Portal URL and MAC address in Settings."
            "STK-LOCALHOST" ->
                "Local Address Unavailable on TV" to
                    "Use your network IP address (such as 192.168.x.x) instead of localhost."
            "EXO-NET-IO", "EXO-TIMEOUT" ->
                "Stream Interrupted" to
                    "The stream stopped responding. Press Retry or switch to another channel."
            "EXO-DECODER", "EXO-PARSE" ->
                "Video Format Not Supported" to
                    "This stream couldn't be played on this device. Try another feed (HD/SD)."
            else ->
                "Unable to Connect" to
                    "Couldn't load content from your portal right now. Check Diagnostics or try again."
        }
    }

    private val timeFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getDefault()
            }
    }

    fun formatTimestamp(sec: Long): String {
        val sdf = timeFormatThreadLocal.get() ?: SimpleDateFormat("HH:mm:ss", Locale.US)
        return sdf.format(Date(sec * 1000L))
    }

    /**
     * Builds a compact, strictly redacted GitHub issue URL (< 900 chars) suitable for a crisp TV QR code.
     */
    fun buildGitHubIssueUrl(
        repoSlug: String = "openstb/openstb",
        appVersion: String,
        androidApi: Int,
        deviceModel: String,
        abi: String,
        heapLimitMb: Int,
        cacheStats: String
    ): String {
        val topCode = latestErrorCode()
        val recentLines = recent(5).joinToString("\n") { ev ->
            "- [${formatTimestamp(ev.timestampSec)}] ${ev.code} (${ev.category}): ${ev.message.take(70)}"
        }.ifBlank { "- None" }

        val title = "[$topCode] OpenSTB $appVersion TV Report"
        val body = buildString {
            appendLine("**App:** OpenSTB $appVersion")
            appendLine("**Device:** ${redact(deviceModel)} (API $androidApi, $abi, ${heapLimitMb}MB heap)")
            appendLine("**Cache:** ${redact(cacheStats)}")
            appendLine("**Recent redacted events:**")
            appendLine(recentLines)
            appendLine("\n**Steps to reproduce:**\n")
        }.take(650)

        val encTitle = URLEncoder.encode(title, "UTF-8")
        val encBody = URLEncoder.encode(body, "UTF-8")
        return "https://github.com/$repoSlug/issues/new?title=$encTitle&body=$encBody"
    }
}

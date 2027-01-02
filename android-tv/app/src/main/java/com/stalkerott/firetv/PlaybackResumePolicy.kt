package com.stalkerott.firetv

internal object PlaybackResumePolicy {
    fun needsFreshLink(pausedAtMs: Long?, nowMs: Long, isLive: Boolean): Boolean =
        !isLive && pausedAtMs != null && nowMs - pausedAtMs >= 60_000L

    fun isExpiredLinkStatus(status: Int): Boolean = status == 401 || status == 403 || status == 410
}

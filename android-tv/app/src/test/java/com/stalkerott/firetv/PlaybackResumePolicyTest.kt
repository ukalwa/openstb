package com.stalkerott.firetv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackResumePolicyTest {
    @Test
    fun `short VOD pause keeps existing buffer but long pause refreshes link`() {
        assertFalse(PlaybackResumePolicy.needsFreshLink(null, 100_000L, false))
        assertFalse(PlaybackResumePolicy.needsFreshLink(1000L, 60_999L, false))
        assertTrue(PlaybackResumePolicy.needsFreshLink(1000L, 61_000L, false))
    }

    @Test
    fun `live pause uses live edge instead of resolving a VOD link`() {
        assertFalse(PlaybackResumePolicy.needsFreshLink(1000L, 100_000L, true))
    }

    @Test
    fun `expired stream responses refresh link but unrelated failures do not`() {
        listOf(401, 403, 410).forEach { assertTrue(PlaybackResumePolicy.isExpiredLinkStatus(it)) }
        listOf(404, 429, 500).forEach { assertFalse(PlaybackResumePolicy.isExpiredLinkStatus(it)) }
    }
}

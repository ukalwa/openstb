package com.stalkerott.firetv.ui.screens

import com.stalkerott.firetv.model.Category
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseNavigationTest {
    private val categories = listOf(
        Category(kind = "live", externalId = "news", title = "News", count = 5),
        Category(kind = "live", externalId = "sports", title = "Sports", count = 8)
    )

    @Test
    fun `Back targets selected category including All row offset`() {
        assertEquals(0, filteredGroupIndex(categories, null, ""))
        assertEquals(2, filteredGroupIndex(categories, "sports", ""))
    }

    @Test
    fun `filtered groups omit All and fall back if selection is filtered out`() {
        assertEquals(0, filteredGroupIndex(categories, "sports", "sport"))
        assertEquals(0, filteredGroupIndex(categories, "news", "sport"))
        assertEquals(0, filteredGroupIndex(emptyList(), "news", "missing"))
    }
}

package com.stalkerott.firetv.ui.screens

import com.stalkerott.firetv.model.Category
import com.stalkerott.firetv.ui.components.filterCategoriesByQuery

internal fun filteredGroupIndex(categories: List<Category>, selectedId: String?, query: String): Int {
    val filtered = filterCategoriesByQuery(categories, query)
    val index = filtered.indexOfFirst { it.externalId == selectedId }
    return if (query.isBlank()) (index + 1).coerceAtLeast(0) else index.coerceAtLeast(0)
}

package com.polynasia.shotpin.ui.filter

import com.polynasia.shotpin.data.db.CategoryEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Category filter shared by list and map, kept for the app session. Keys are category ids,
 * plus [UNCATEGORIZED] for spots without a category. An empty selection shows everything.
 */
class CategoryFilter {
    private val _selected = MutableStateFlow<Set<Long>>(emptySet())
    val selected: StateFlow<Set<Long>> = _selected.asStateFlow()

    fun toggle(key: Long) = _selected.update { if (key in it) it - key else it + key }

    fun clear() {
        _selected.value = emptySet()
    }

    companion object {
        const val UNCATEGORIZED = -1L

        /** Marker and dot color for spots without a category. */
        const val UNCATEGORIZED_COLOR = 0xFFD32F2F.toInt()

        fun keyOf(categoryId: Long?): Long = categoryId ?: UNCATEGORIZED

        /**
         * Drops keys of categories that no longer exist, so deleting a selected category
         * cannot leave a filter that hides every spot.
         */
        fun effective(selected: Set<Long>, categories: List<CategoryEntity>): Set<Long> {
            val known = categories.mapTo(mutableSetOf(UNCATEGORIZED)) { it.id }
            return selected intersect known
        }

        fun matches(categoryId: Long?, effectiveSelection: Set<Long>): Boolean =
            effectiveSelection.isEmpty() || keyOf(categoryId) in effectiveSelection
    }
}

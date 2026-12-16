package com.polynasia.shotpin.ui.filter

import com.polynasia.shotpin.data.db.CategoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryFilterTest {
    private val landscape = CategoryEntity(id = 1, name = "Landscape", colorArgb = 0, sortOrder = 0)
    private val macro = CategoryEntity(id = 2, name = "Macro", colorArgb = 0, sortOrder = 1)

    @Test
    fun emptySelectionMatchesEverything() {
        assertTrue(CategoryFilter.matches(1, emptySet()))
        assertTrue(CategoryFilter.matches(null, emptySet()))
    }

    @Test
    fun selectionMatchesCategoriesAndUncategorized() {
        val selection = setOf(2L, CategoryFilter.UNCATEGORIZED)
        assertTrue(CategoryFilter.matches(2, selection))
        assertTrue(CategoryFilter.matches(null, selection))
        assertFalse(CategoryFilter.matches(1, selection))
    }

    @Test
    fun deletedCategoryDropsOutOfSelection() {
        // Only the deleted category was selected: the filter falls back to "all".
        assertEquals(emptySet<Long>(), CategoryFilter.effective(setOf(3L), listOf(landscape, macro)))
        assertEquals(
            setOf(1L, CategoryFilter.UNCATEGORIZED),
            CategoryFilter.effective(setOf(1L, 3L, CategoryFilter.UNCATEGORIZED), listOf(landscape, macro)),
        )
    }

    @Test
    fun toggleAddsAndRemoves() {
        val filter = CategoryFilter()
        filter.toggle(1)
        filter.toggle(CategoryFilter.UNCATEGORIZED)
        filter.toggle(1)
        assertEquals(setOf(CategoryFilter.UNCATEGORIZED), filter.selected.value)
        filter.clear()
        assertTrue(filter.selected.value.isEmpty())
    }
}

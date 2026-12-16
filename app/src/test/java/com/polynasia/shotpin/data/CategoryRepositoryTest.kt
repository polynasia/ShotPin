package com.polynasia.shotpin.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.db.ShotPinDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CategoryRepositoryTest {
    private lateinit var db: ShotPinDatabase
    private lateinit var repository: SpotRepository

    @Before
    fun setUp() {
        db = ShotPinDatabase.build(ApplicationProvider.getApplicationContext(), inMemory = true)
        repository = SpotRepository(db, PhotoStore(ApplicationProvider.getApplicationContext()))
    }

    @After
    fun tearDown() = db.close()

    private suspend fun names() = repository.categories.first().map { it.name }

    private val defaults = ShotPinDatabase.DEFAULT_CATEGORIES.map { it.first }

    @Test
    fun newCategoryIsAppendedAtTheEndWithTrimmedName() = runTest {
        repository.addCategory("  Night  ", 0xFF000000.toInt())
        assertEquals(defaults + "Night", names())
    }

    @Test
    fun moveSwapsNeighboursAndIgnoresEdges() = runTest {
        val categories = repository.categories.first()
        repository.moveCategory(categories[1].id, -1)
        assertEquals(listOf(defaults[1], defaults[0]) + defaults.drop(2), names())

        repository.moveCategory(categories[1].id, -1) // already first
        repository.moveCategory(categories.last().id, 1) // already last
        assertEquals(listOf(defaults[1], defaults[0]) + defaults.drop(2), names())
    }

    @Test
    fun moveKeepsOrderAfterDeleteAndAdd() = runTest {
        val categories = repository.categories.first()
        repository.deleteCategory(categories[0])
        val added = repository.addCategory("New", 0)
        repository.moveCategory(added, -1)
        val expected = defaults.drop(1).toMutableList().apply { add(size - 1, "New") }
        assertEquals(expected, names())
    }

    @Test
    fun updateChangesNameAndColor() = runTest {
        val macro = repository.categories.first().first { it.name == "Macro" }
        repository.updateCategory(macro, " Close-up ", 0xFF123456.toInt())
        val updated = repository.categories.first().first { it.id == macro.id }
        assertEquals("Close-up", updated.name)
        assertEquals(0xFF123456.toInt(), updated.colorArgb)
    }
}

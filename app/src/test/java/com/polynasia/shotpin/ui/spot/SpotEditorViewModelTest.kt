package com.polynasia.shotpin.ui.spot

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.data.db.SpotEntity
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SpotEditorViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var db: ShotPinDatabase
    private lateinit var repository: SpotRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        db = ShotPinDatabase.build(ApplicationProvider.getApplicationContext(), inMemory = true)
        repository = SpotRepository(db, PhotoStore(ApplicationProvider.getApplicationContext()))
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun TestScope.editorFor(spotId: Long) =
        SpotEditorViewModel(spotId, repository, saveScope = backgroundScope, saveDelayMillis = 500)

    /**
     * Polls the database in real time. Room writes on its own threads, and polling (unlike
     * suspending) never lets the test scheduler advance virtual time, so a debounced save
     * can only run where a test advances time explicitly.
     */
    private fun awaitSpot(id: Long, predicate: (SpotEntity?) -> Boolean): SpotEntity? {
        repeat(500) {
            val spot = runBlocking { db.spotDao().getById(id) }
            if (predicate(spot)) return spot
            Thread.sleep(10)
        }
        throw AssertionError("Stored spot never matched")
    }

    private fun TestScope.loaded(editor: SpotEditorViewModel) {
        repeat(500) {
            runCurrent()
            if (editor.state.value.loaded) return
            Thread.sleep(10)
        }
        throw AssertionError("Editor did not load")
    }

    @Test
    fun loadsStoredSpot() = runTest(dispatcher) {
        val id = repository.createSpot(GeoPoint(47.5, 11.1), description = "Lake", now = 1_000)
        val editor = editorFor(id)
        loaded(editor)

        val state = editor.state.value
        assertEquals("Lake", state.description)
        assertEquals(GeoPoint(47.5, 11.1), state.position)
        assertEquals(1_000L, state.createdAt)
    }

    @Test
    fun typedDescriptionIsSavedAfterPause() = runTest(dispatcher) {
        val id = repository.createSpot(GeoPoint(1.0, 2.0))
        val editor = editorFor(id)
        loaded(editor)

        editor.onDescriptionChange("Wa")
        editor.onDescriptionChange("Waterfall ")
        advanceTimeBy(600)
        runCurrent()

        assertEquals("Waterfall", awaitSpot(id) { it?.description == "Waterfall" }?.description)
    }

    @Test
    fun flushSavesPendingTextImmediately() = runTest(dispatcher) {
        val id = repository.createSpot(GeoPoint(1.0, 2.0))
        val editor = editorFor(id)
        loaded(editor)

        editor.onDescriptionChange("Quick note")
        editor.flush()
        runCurrent()

        assertEquals("Quick note", awaitSpot(id) { it?.description == "Quick note" }?.description)
    }

    @Test
    fun dictationAndCategoryAreSaved() = runTest(dispatcher) {
        val id = repository.createSpot(GeoPoint(1.0, 2.0), description = "Bridge")
        val category = repository.categories.first().first()
        val editor = editorFor(id)
        loaded(editor)

        editor.onDescriptionCommitted("Bridge at dusk")
        editor.onCategorySelected(category.id)
        runCurrent()

        val stored = awaitSpot(id) { it?.categoryId == category.id && it.description == "Bridge at dusk" }
        assertEquals("Bridge at dusk", stored?.description)
        assertEquals(category.id, stored?.categoryId)
    }

    @Test
    fun deleteRemovesSpotAndReportsIt() = runTest(dispatcher) {
        val id = repository.createSpot(GeoPoint(1.0, 2.0))
        val editor = editorFor(id)
        loaded(editor)

        editor.onDescriptionChange("never stored")
        editor.delete()
        advanceUntilIdle()

        assertNull(awaitSpot(id) { it == null })
        assertEquals(SpotEditorViewModel.Event.Deleted, editor.eventFlow.first())
    }

    @Test
    fun missingSpotIsReported() = runTest(dispatcher) {
        val editor = editorFor(9_999)
        loaded(editor)

        assertTrue(editor.state.value.missing)
    }
}

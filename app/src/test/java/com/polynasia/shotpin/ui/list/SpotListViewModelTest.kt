package com.polynasia.shotpin.ui.list

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.backup.BackupManager
import com.polynasia.shotpin.data.backup.BackupProgress
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.export.DocumentIo
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.BackgroundResult
import com.polynasia.shotpin.ui.filter.CategoryFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SpotListViewModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dispatcher = StandardTestDispatcher()
    private lateinit var db: ShotPinDatabase
    private lateinit var store: PhotoStore
    private lateinit var repository: SpotRepository
    private val filter = CategoryFilter()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        db = ShotPinDatabase.build(context, inMemory = true)
        store = PhotoStore(context)
        repository = SpotRepository(db, store)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun TestScope.newViewModel() = SpotListViewModel(
        repository,
        filter,
        DocumentIo(context),
        BackupManager(db, store),
        saveScope = backgroundScope,
        backupProgress = MutableStateFlow<BackupProgress?>(null),
        results = Channel<BackgroundResult>(Channel.UNLIMITED),
        keepAlive = {},
    ).also { vm ->
        // The screen collects these; without a subscriber the WhileSubscribed flows stay empty.
        backgroundScope.launch { vm.marked.collect {} }
    }

    private fun spotIds() = runBlocking { db.spotDao().getAll().map { it.id }.toSet() }

    /** Runs the test dispatcher until [condition] holds; Room answers on its own threads. */
    private fun TestScope.waitFor(condition: () -> Boolean) {
        repeat(500) {
            runCurrent()
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("condition not reached")
    }

    @Test
    fun markedSpotsAreDeletedTogether() = runTest(dispatcher) {
        val a = repository.createSpot(GeoPoint(1.0, 1.0), "A")
        val b = repository.createSpot(GeoPoint(2.0, 2.0), "B")
        val c = repository.createSpot(GeoPoint(3.0, 3.0), "C")
        val vm = newViewModel()
        waitFor { vm.items.value.size == 3 }

        vm.toggleMarked(a)
        vm.toggleMarked(c)
        waitFor { vm.marked.value == setOf(a, c) }
        vm.deleteMarked()

        waitFor { spotIds() == setOf(b) }
        waitFor { vm.marked.value.isEmpty() }
    }

    @Test
    fun toggleUnmarksAndSelectAllMarksEverythingShown() = runTest(dispatcher) {
        val a = repository.createSpot(GeoPoint(1.0, 1.0), "A")
        val b = repository.createSpot(GeoPoint(2.0, 2.0), "B")
        val vm = newViewModel()
        waitFor { vm.items.value.size == 2 }

        vm.toggleMarked(a)
        waitFor { vm.marked.value == setOf(a) }
        vm.toggleMarked(a)
        waitFor { vm.marked.value.isEmpty() }

        vm.markAll()
        waitFor { vm.marked.value == setOf(a, b) }
        vm.clearMarked()
        waitFor { vm.marked.value.isEmpty() }
    }

    @Test
    fun spotsHiddenByTheFilterAreNeverDeleted() = runTest(dispatcher) {
        val landscape = repository.addCategory("Hills", 0xFF00FF00.toInt())
        val hidden = repository.createSpot(GeoPoint(1.0, 1.0), "Uncategorized")
        val shown = repository.createSpot(GeoPoint(2.0, 2.0), "Hill top", landscape)
        val vm = newViewModel()
        waitFor { vm.items.value.size == 2 }
        vm.markAll()
        waitFor { vm.marked.value == setOf(hidden, shown) }

        filter.toggle(landscape)
        waitFor { vm.marked.value == setOf(shown) }
        vm.deleteMarked()

        waitFor { spotIds() == setOf(hidden) }
        assertEquals(setOf(hidden), spotIds())
        assertTrue(vm.marked.value.isEmpty())
    }

    @Test
    fun aSelectionHiddenByTheFilterDoesNotComeBack() = runTest(dispatcher) {
        val hills = repository.addCategory("Hills", 0xFF00FF00.toInt())
        val a = repository.createSpot(GeoPoint(1.0, 1.0), "Uncategorized")
        repository.createSpot(GeoPoint(2.0, 2.0), "Hill top", hills)
        val vm = newViewModel()
        waitFor { vm.items.value.size == 2 }
        vm.toggleMarked(a)
        waitFor { vm.marked.value == setOf(a) }

        filter.toggle(hills)
        waitFor { vm.items.value.size == 1 && vm.marked.value.isEmpty() }
        filter.toggle(hills)
        waitFor { vm.items.value.size == 2 }

        assertTrue(vm.marked.value.isEmpty())
    }
}

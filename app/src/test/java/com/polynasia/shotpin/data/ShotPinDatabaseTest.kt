package com.polynasia.shotpin.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.db.PhotoEntity
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShotPinDatabaseTest {
    private lateinit var db: ShotPinDatabase
    private lateinit var repository: SpotRepository

    @Before
    fun setUp() {
        db = ShotPinDatabase.build(ApplicationProvider.getApplicationContext(), inMemory = true)
        repository = SpotRepository(db, PhotoStore(ApplicationProvider.getApplicationContext()))
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun freshDatabaseHasDefaultCategoriesInOrder() = runTest {
        val names = repository.categories.first().map { it.name }
        assertEquals(ShotPinDatabase.DEFAULT_CATEGORIES.map { it.first }, names)
    }

    @Test
    fun spotsAreNewestFirstAndDescriptionIsTrimmed() = runTest {
        repository.createSpot(GeoPoint(1.0, 2.0), description = "  first  ", now = 1_000)
        repository.createSpot(GeoPoint(3.0, 4.0), description = "second", now = 2_000)

        val spots = repository.spots.first()
        assertEquals(listOf("second", "first"), spots.map { it.description })
    }

    @Test
    fun deletingCategoryKeepsSpotUncategorized() = runTest {
        val category = repository.categories.first().first()
        val spotId = repository.createSpot(GeoPoint(1.0, 2.0), categoryId = category.id)

        db.categoryDao().delete(category)

        assertNull(db.spotDao().getById(spotId)!!.categoryId)
    }

    @Test
    fun deletingSpotRemovesItsPhotoReferences() = runTest {
        val spotId = repository.createSpot(GeoPoint(1.0, 2.0))
        db.photoDao().insert(PhotoEntity(spotId = spotId, fileName = "a.jpg", createdAt = 1))
        db.photoDao().insert(PhotoEntity(spotId = spotId, fileName = "b.jpg", createdAt = 2))

        db.spotDao().delete(db.spotDao().getById(spotId)!!)

        assertEquals(0, db.photoDao().countForSpot(spotId))
    }
}

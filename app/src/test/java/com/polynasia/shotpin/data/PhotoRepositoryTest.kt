package com.polynasia.shotpin.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PhotoRepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ShotPinDatabase
    private lateinit var store: PhotoStore
    private lateinit var repository: SpotRepository

    @Before
    fun setUp() {
        db = ShotPinDatabase.build(context, inMemory = true)
        store = PhotoStore(context)
        store.directory.listFiles()?.forEach { it.delete() }
        repository = SpotRepository(db, store)
    }

    @After
    fun tearDown() = db.close()

    private fun sourceImage(bytes: ByteArray): Uri {
        val file = File.createTempFile("source", ".jpg", context.cacheDir)
        file.writeBytes(bytes)
        return Uri.fromFile(file)
    }

    private fun storedFiles(): List<String> = store.directory.list()?.toList().orEmpty()

    @Test
    fun importCopiesFilesAndAttachesThem() = runTest {
        val spotId = repository.createSpot(GeoPoint(1.0, 2.0))
        val bytes = byteArrayOf(1, 2, 3, 4)

        val failed = repository.importPhotos(spotId, listOf(sourceImage(bytes), sourceImage(bytes)))

        assertEquals(0, failed)
        val photos = repository.observePhotos(spotId).first()
        assertEquals(2, photos.size)
        photos.forEach { assertArrayEquals(bytes, store.file(it.fileName).readBytes()) }
    }

    @Test
    fun unreadableOrEmptySourceFailsWithoutLeftovers() = runTest {
        val spotId = repository.createSpot(GeoPoint(1.0, 2.0))
        val missing = Uri.fromFile(File(context.cacheDir, "does-not-exist.jpg"))

        val failed = repository.importPhotos(spotId, listOf(missing, sourceImage(ByteArray(0))))

        assertEquals(2, failed)
        assertTrue(repository.observePhotos(spotId).first().isEmpty())
        assertTrue(storedFiles().isEmpty())
    }

    @Test
    fun deletingSpotDeletesItsPhotoFiles() = runTest {
        val spotId = repository.createSpot(GeoPoint(1.0, 2.0))
        val otherId = repository.createSpot(GeoPoint(3.0, 4.0))
        repository.importPhotos(spotId, listOf(sourceImage(byteArrayOf(1))))
        repository.importPhotos(otherId, listOf(sourceImage(byteArrayOf(2))))
        val kept = repository.observePhotos(otherId).first().single().fileName

        repository.deleteSpot(spotId)

        assertEquals(listOf(kept), storedFiles())
    }

    @Test
    fun deletingPhotoRemovesRecordAndFile() = runTest {
        val spotId = repository.createSpot(GeoPoint(1.0, 2.0))
        repository.importPhotos(spotId, listOf(sourceImage(byteArrayOf(9))))
        val photo = repository.observePhotos(spotId).first().single()

        repository.deletePhoto(photo)

        assertTrue(repository.observePhotos(spotId).first().isEmpty())
        assertFalse(store.file(photo.fileName).exists())
    }

    @Test
    fun photoForDeletedSpotIsDiscarded() = runTest {
        val spotId = repository.createSpot(GeoPoint(1.0, 2.0))
        repository.deleteSpot(spotId)
        val name = "orphan.jpg"
        store.file(name).writeBytes(byteArrayOf(5))

        assertFalse(repository.addPhoto(spotId, name))
        assertFalse(store.file(name).exists())
    }
}

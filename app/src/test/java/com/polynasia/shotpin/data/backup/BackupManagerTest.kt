package com.polynasia.shotpin.data.backup

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.SpotRepository
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class BackupManagerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var store: PhotoStore
    private val databases = mutableListOf<ShotPinDatabase>()

    @Before
    fun setUp() {
        store = PhotoStore(context)
        clearPhotos()
    }

    @After
    fun tearDown() = databases.forEach { it.close() }

    private fun clearPhotos() = store.directory.listFiles()?.forEach { it.delete() }

    private fun newDatabase() = ShotPinDatabase.build(context, inMemory = true).also { databases += it }

    private fun image(bytes: ByteArray): Uri =
        Uri.fromFile(File.createTempFile("img", ".jpg", context.cacheDir).apply { writeBytes(bytes) })

    private suspend fun backupOf(db: ShotPinDatabase): ByteArray =
        ByteArrayOutputStream().also { BackupManager(db, store).writeBackup(it) }.toByteArray()

    /** Source: a custom category, a categorized spot with two photos, an uncategorized spot. */
    private suspend fun sourceBackup(): ByteArray {
        val db = newDatabase()
        val repo = SpotRepository(db, store)
        val night = repo.addCategory("Night", 0xFF000080.toInt())
        val bridge = repo.createSpot(GeoPoint(48.137154, 11.576124), "Bridge", night, now = 1_000)
        repo.importPhotos(bridge, listOf(image(byteArrayOf(1, 2, 3)), image(byteArrayOf(4, 5))))
        repo.createSpot(GeoPoint(-33.8568, 151.2153), "Opera", null, now = 2_000)
        return backupOf(db)
    }

    @Test
    fun backupAndRestoreReportPhotoProgress() = runTest {
        val db = newDatabase()
        val repo = SpotRepository(db, store)
        val spot = repo.createSpot(GeoPoint(1.0, 2.0), "Two photos", null, now = 1_000)
        repo.importPhotos(spot, listOf(image(byteArrayOf(1, 2, 3)), image(byteArrayOf(4, 5))))
        val written = mutableListOf<Pair<Int, Int>>()
        val backup = ByteArrayOutputStream()
            .also { out -> BackupManager(db, store).writeBackup(out) { done, total -> written += done to total } }
            .toByteArray()
        clearPhotos()
        val read = mutableListOf<Pair<Int, Int>>()

        BackupManager(newDatabase(), store).restore(ByteArrayInputStream(backup)) { done, total -> read += done to total }

        assertEquals(listOf(0 to 2, 1 to 2, 2 to 2), written)
        assertEquals(listOf(0 to 2, 1 to 2, 2 to 2), read)
    }

    @Test
    fun roundTripRestoresSpotsCategoriesAndPhotos() = runTest {
        val backup = sourceBackup()
        clearPhotos() // a fresh install: no photos, default categories only
        val target = newDatabase()
        val repo = SpotRepository(target, store)

        val result = BackupManager(target, store).restore(ByteArrayInputStream(backup))

        assertEquals(RestoreResult(spotsAdded = 2, spotsSkipped = 0, photosAdded = 2), result)
        val spots = repo.spots.first().associateBy { it.description }
        val night = repo.categories.first().single { it.name == "Night" }
        assertEquals(night.id, spots.getValue("Bridge").categoryId)
        assertNull(spots.getValue("Opera").categoryId)
        assertEquals(1_000L, spots.getValue("Bridge").createdAt)
        val photos = repo.observePhotos(spots.getValue("Bridge").id).first()
        assertEquals(
            setOf(listOf<Byte>(1, 2, 3), listOf<Byte>(4, 5)),
            photos.map { store.file(it.fileName).readBytes().toList() }.toSet(),
        )
    }

    @Test
    fun restoringTwiceAddsNothing() = runTest {
        val backup = sourceBackup()
        clearPhotos()
        val target = newDatabase()
        val manager = BackupManager(target, store)
        manager.restore(ByteArrayInputStream(backup))

        val second = manager.restore(ByteArrayInputStream(backup))

        assertEquals(RestoreResult(spotsAdded = 0, spotsSkipped = 2, photosAdded = 0), second)
        assertEquals(2, target.spotDao().getAll().size)
        assertEquals(2, target.photoDao().getAll().size)
        assertEquals(1, target.categoryDao().getAll().count { it.name == "Night" })
    }

    @Test
    fun missingPhotosOfAnExistingSpotAreAdded() = runTest {
        val backup = sourceBackup()
        clearPhotos()
        val target = newDatabase()
        val manager = BackupManager(target, store)
        manager.restore(ByteArrayInputStream(backup))
        // Simulate an interrupted earlier restore: one photo record and file are gone.
        val lost = target.photoDao().getAll().first()
        target.photoDao().deleteById(lost.id)
        store.file(lost.fileName).delete()

        val again = manager.restore(ByteArrayInputStream(backup))

        assertEquals(1, again.photosAdded)
        assertEquals(2, target.photoDao().getAll().size)
    }

    @Test
    fun photoFilesAreRestoredWhenOnlyTheDatabaseCameBack() = runTest {
        val backup = sourceBackup()
        clearPhotos()
        val target = newDatabase()
        val manager = BackupManager(target, store)
        manager.restore(ByteArrayInputStream(backup))
        // State after Android's cloud Auto Backup restore: records present, files gone.
        clearPhotos()

        val again = manager.restore(ByteArrayInputStream(backup))

        assertEquals(2, again.photosAdded)
        val photos = target.photoDao().getAll()
        assertEquals(2, photos.size) // no duplicate records
        photos.forEach { assertTrue(store.file(it.fileName).length() > 0) }
    }

    @Test
    fun notesRoundTripAndBackupsWithoutNotesStillRestore() = runTest {
        val source = newDatabase()
        val repo = SpotRepository(source, store)
        val id = repo.createSpot(GeoPoint(1.0, 2.0), "Mill", null, now = 1_000)
        repo.updateDetails(id, "Mill", "Park behind the barn", null, now = 2_000)
        val target = newDatabase()
        BackupManager(target, store).restore(ByteArrayInputStream(backupOf(source)))
        assertEquals("Park behind the barn", target.spotDao().getAll().single().notes)

        // A backup written before notes existed (format version 1 without "notes").
        val old = JSONObject()
            .put("format", BackupManager.FORMAT).put("version", 1).put("categories", JSONArray())
            .put(
                "spots",
                JSONArray().put(
                    JSONObject().put("latitude", 3.0).put("longitude", 4.0).put("description", "Old")
                        .put("categoryId", JSONObject.NULL).put("createdAt", 5).put("updatedAt", 5)
                        .put("photos", JSONArray()),
                ),
            )
        val oldTarget = newDatabase()
        BackupManager(oldTarget, store).restore(ByteArrayInputStream(zip(BackupManager.MANIFEST to old.toString().toByteArray())))
        val restored = oldTarget.spotDao().getAll().single()
        assertEquals("Old", restored.description)
        assertEquals("", restored.notes)
        assertEquals(null, restored.address)
    }

    @Test
    fun addressRoundTripsAndAnUnknownOneStaysUnknown() = runTest {
        val source = newDatabase()
        val repo = SpotRepository(source, store)
        val known = repo.createSpot(GeoPoint(1.0, 2.0), "Known", null, now = 1_000)
        repo.setAddress(known, "Isartorplatz 1, 80331 München")
        repo.createSpot(GeoPoint(3.0, 4.0), "Offline", null, now = 2_000)
        val target = newDatabase()

        BackupManager(target, store).restore(ByteArrayInputStream(backupOf(source)))

        val byDescription = target.spotDao().getAll().associateBy { it.description }
        assertEquals("Isartorplatz 1, 80331 München", byDescription.getValue("Known").address)
        assertEquals(null, byDescription.getValue("Offline").address)
    }

    @Test
    fun accuracyAndDirectionRoundTrip() = runTest {
        val source = newDatabase()
        val repo = SpotRepository(source, store)
        repo.createSpot(GeoPoint(1.0, 2.0), "Pinned", null, now = 1_000, accuracyMeters = 7.5f, headingDegrees = 47.25f)
        repo.createSpot(GeoPoint(3.0, 4.0), "Picked", null, now = 2_000)
        val target = newDatabase()

        BackupManager(target, store).restore(ByteArrayInputStream(backupOf(source)))

        val byDescription = target.spotDao().getAll().associateBy { it.description }
        assertEquals(7.5f, byDescription.getValue("Pinned").accuracyMeters)
        assertEquals(47.25f, byDescription.getValue("Pinned").headingDegrees)
        assertEquals(null, byDescription.getValue("Picked").accuracyMeters)
        assertEquals(null, byDescription.getValue("Picked").headingDegrees)
    }

    @Test
    fun damagedPhotoEntryIsReportedAsIoErrorAfterMerge() = runTest {
        val manifest = JSONObject()
            .put("format", BackupManager.FORMAT).put("version", 1).put("categories", JSONArray())
            .put(
                "spots",
                JSONArray().put(
                    JSONObject().put("latitude", 1.0).put("longitude", 2.0).put("description", "x")
                        .put("categoryId", JSONObject.NULL).put("createdAt", 5).put("updatedAt", 5)
                        .put("photos", JSONArray().put(JSONObject().put("fileName", "a.jpg").put("createdAt", 5))),
                ),
            )
        val bytes = zip(
            BackupManager.MANIFEST to manifest.toString().toByteArray(),
            "photos/a.jpg" to ByteArray(4096) { it.toByte() },
        )
        // Corrupt the compressed photo data near the end of the archive.
        val corrupt = bytes.copyOf().also { it[it.size - 200] = (it[it.size - 200] + 1).toByte() }
        val target = newDatabase()

        try {
            BackupManager(target, store).restore(ByteArrayInputStream(corrupt))
            fail("expected IOException")
        } catch (e: java.io.IOException) {
            assertFalse(e is java.util.zip.ZipException)
        }
        assertEquals(1, target.spotDao().getAll().size)
        assertFalse(store.directory.list().orEmpty().any { it.endsWith(".part") })
    }

    @Test
    fun leftoverPartFilesAreRemovedOnRestore() = runTest {
        val backup = sourceBackup()
        val leftover = File(store.directory, "dead.jpg.part").apply { writeBytes(byteArrayOf(1)) }

        BackupManager(newDatabase(), store).restore(ByteArrayInputStream(backup))

        assertFalse(leftover.exists())
    }

    @Test
    fun fileWithoutManifestIsRejected() = runTest {
        val target = newDatabase()
        listOf("not a zip at all".toByteArray(), zip("photos/a.jpg" to byteArrayOf(1))).forEach { bytes ->
            try {
                BackupManager(target, store).restore(ByteArrayInputStream(bytes))
                fail("expected BackupFormatException")
            } catch (_: BackupFormatException) {
            }
        }
        assertEquals(0, target.spotDao().getAll().size)
    }

    @Test
    fun unsafePhotoNamesAreNotWritten() = runTest {
        val manifest = JSONObject()
            .put("format", BackupManager.FORMAT)
            .put("version", 1)
            .put("categories", JSONArray())
            .put(
                "spots",
                JSONArray().put(
                    JSONObject().put("latitude", 1.0).put("longitude", 2.0).put("description", "x")
                        .put("categoryId", JSONObject.NULL).put("createdAt", 5).put("updatedAt", 5)
                        .put("photos", JSONArray().put(JSONObject().put("fileName", "../escape.jpg").put("createdAt", 5))),
                ),
            )
        val bytes = zip(
            BackupManager.MANIFEST to manifest.toString().toByteArray(),
            "photos/../escape.jpg" to byteArrayOf(9),
        )
        val target = newDatabase()

        val result = BackupManager(target, store).restore(ByteArrayInputStream(bytes))

        assertEquals(0, result.photosAdded)
        assertFalse(File(context.filesDir, "escape.jpg").exists())
        assertEquals(1, result.spotsAdded)
    }

    @Test
    fun newerBackupVersionIsRejected() = runTest {
        val manifest = JSONObject().put("format", BackupManager.FORMAT).put("version", 99)
            .put("categories", JSONArray()).put("spots", JSONArray())
        try {
            BackupManager(newDatabase(), store).restore(
                ByteArrayInputStream(zip(BackupManager.MANIFEST to manifest.toString().toByteArray())),
            )
            fail("expected BackupFormatException")
        } catch (_: BackupFormatException) {
        }
    }

    @Test
    fun backupStartsWithManifestAndContainsPhotoBytes() = runTest {
        val backup = sourceBackup()
        val entries = mutableListOf<Pair<String, ByteArray>>()
        java.util.zip.ZipInputStream(ByteArrayInputStream(backup)).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entries += it.name to zip.readBytes() }
        }
        assertEquals(BackupManager.MANIFEST, entries.first().first)
        assertEquals(3, entries.size)
        assertArrayEquals(
            byteArrayOf(4, 5),
            entries.drop(1).map { it.second }.single { it.size == 2 },
        )
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray =
        ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                entries.forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }.toByteArray()
}

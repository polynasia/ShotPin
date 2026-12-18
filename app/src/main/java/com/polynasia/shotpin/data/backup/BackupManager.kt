package com.polynasia.shotpin.data.backup

import androidx.room.withTransaction
import com.polynasia.shotpin.data.PhotoStore
import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.data.db.PhotoEntity
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.data.db.SpotEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupFormatException(message: String) : Exception(message)

data class RestoreResult(val spotsAdded: Int, val spotsSkipped: Int, val photosAdded: Int)

/**
 * The app's own backup: a ZIP with `backup.json` (categories, spots, photo references) as
 * the first entry, followed by `photos/<file name>`. Restore merges into the existing data:
 * categories match by name, spots with the same creation time and position are treated as
 * already present, photos already registered under the same file name are skipped. That
 * makes restoring the same backup twice harmless and lets an interrupted restore resume.
 */
class BackupManager(private val database: ShotPinDatabase, private val photoStore: PhotoStore) {

    /** [onProgress] gets (photos written, photos total) for the progress notification. */
    suspend fun writeBackup(
        output: OutputStream,
        now: Long = System.currentTimeMillis(),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ) {
        val (categories, spots, photos) = database.withTransaction {
            Triple(database.categoryDao().getAll(), database.spotDao().getAll(), database.photoDao().getAll())
        }
        withContext(Dispatchers.IO) {
            ZipOutputStream(output.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest(categories, spots, photos, now).toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                // JPEGs are compressed already; storing them saves time without growing the file.
                zip.setLevel(Deflater.NO_COMPRESSION)
                onProgress(0, photos.size)
                photos.forEachIndexed { index, photo ->
                    val file = photoStore.file(photo.fileName)
                    if (!file.isFile) return@forEachIndexed // deleted meanwhile
                    zip.putNextEntry(ZipEntry(PHOTO_PREFIX + photo.fileName))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    onProgress(index + 1, photos.size)
                }
            }
        }
    }

    /** [onProgress] gets (photo entries read, photos in the backup) for the notification. */
    suspend fun restore(
        input: InputStream,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): RestoreResult = withContext(Dispatchers.IO) {
        // Leftovers of a restore killed mid-photo; only one restore runs at a time.
        photoStore.directory.listFiles { file -> file.name.endsWith(".part") }?.forEach { it.delete() }
        ZipInputStream(input.buffered()).use { zip ->
            val first = zip.nextEntry
            if (first == null || first.name != MANIFEST) throw BackupFormatException("Not a ShotPin backup")
            val manifest = parseManifest(zip.readBytes().toString(Charsets.UTF_8))

            val merge = database.withTransaction { mergeRecords(manifest) }

            var photosAdded = 0
            var photosRead = 0
            val photosTotal = merge.photoTargets.size
            onProgress(0, photosTotal)
            try {
                generateSequence { zip.nextEntry }.forEach { entry ->
                    if (entry.name.startsWith(PHOTO_PREFIX) && !entry.isDirectory && photosRead < photosTotal) {
                        onProgress(++photosRead, photosTotal)
                    }
                    val name = entry.name.removePrefix(PHOTO_PREFIX)
                    val target = merge.photoTargets[name]
                    if (entry.isDirectory || !entry.name.startsWith(PHOTO_PREFIX) || target == null) return@forEach
                    if (!SAFE_NAME.matches(name)) return@forEach
                    // A record without its file is the normal state after Android's cloud
                    // Auto Backup restored the database only: write the file, keep the record.
                    val registered = database.photoDao().countByFileName(name) > 0
                    if (registered && photoStore.file(name).length() > 0) return@forEach
                    if (restorePhoto(zip, name, target, insertRecord = !registered)) photosAdded++
                }
            } catch (e: ZipException) {
                // Records are already merged at this point, so this is a damaged backup, not a
                // foreign file; a re-run completes what is readable.
                throw IOException("Damaged photo entry in backup", e)
            }
            RestoreResult(merge.spotsAdded, merge.spotsSkipped, photosAdded)
        }
    }

    private class PhotoTarget(val spotId: Long, val createdAt: Long)

    private class MergeResult(val spotsAdded: Int, val spotsSkipped: Int, val photoTargets: Map<String, PhotoTarget>)

    private suspend fun mergeRecords(manifest: Manifest): MergeResult {
        val categoryDao = database.categoryDao()
        val spotDao = database.spotDao()

        val existing = categoryDao.getAll()
        var nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val byName = existing.associateBy { it.name.lowercase() }.toMutableMap()
        val categoryIds = manifest.categories.associate { category ->
            val match = byName[category.name.lowercase()]
            val id = match?.id ?: categoryDao.insert(
                CategoryEntity(name = category.name, colorArgb = category.colorArgb, sortOrder = nextOrder++),
            ).also { newId -> byName[category.name.lowercase()] = CategoryEntity(newId, category.name, 0, 0) }
            category.id to id
        }

        var added = 0
        var skipped = 0
        val targets = mutableMapOf<String, PhotoTarget>()
        manifest.spots.forEach { spot ->
            val present = spotDao.findIdentical(spot.createdAt, spot.latitude, spot.longitude)
            val spotId = if (present != null) {
                skipped++
                present.id
            } else {
                added++
                spotDao.insert(
                    SpotEntity(
                        latitude = spot.latitude,
                        longitude = spot.longitude,
                        description = spot.description,
                        notes = spot.notes,
                        address = spot.address,
                        accuracyMeters = spot.accuracyMeters,
                        headingDegrees = spot.headingDegrees,
                        categoryId = spot.categoryId?.let(categoryIds::get),
                        createdAt = spot.createdAt,
                        updatedAt = spot.updatedAt,
                    ),
                )
            }
            spot.photos.forEach { targets[it.fileName] = PhotoTarget(spotId, it.createdAt) }
        }
        return MergeResult(added, skipped, targets)
    }

    /** Writes to a temporary file first so an interrupted restore never leaves half a photo. */
    private suspend fun restorePhoto(
        zip: ZipInputStream,
        name: String,
        target: PhotoTarget,
        insertRecord: Boolean,
    ): Boolean {
        val partial = File(photoStore.directory, "$name.part")
        try {
            partial.outputStream().use { zip.copyTo(it) }
        } catch (e: IOException) {
            partial.delete()
            throw e
        }
        val file = photoStore.file(name)
        if (partial.length() == 0L || !partial.renameTo(file)) {
            partial.delete()
            return false
        }
        if (!insertRecord) return true
        val registered = try {
            database.photoDao().insert(PhotoEntity(spotId = target.spotId, fileName = name, createdAt = target.createdAt))
            true
        } catch (_: android.database.sqlite.SQLiteConstraintException) {
            false // the spot was deleted while restoring
        }
        if (!registered) file.delete()
        return registered
    }

    // --- JSON -------------------------------------------------------------------------

    private data class Manifest(val categories: List<BackupCategory>, val spots: List<BackupSpot>)
    private data class BackupCategory(val id: Long, val name: String, val colorArgb: Int)
    private data class BackupPhoto(val fileName: String, val createdAt: Long)
    private data class BackupSpot(
        val latitude: Double,
        val longitude: Double,
        val description: String,
        val notes: String,
        val address: String?,
        val accuracyMeters: Float?,
        val headingDegrees: Float?,
        val categoryId: Long?,
        val createdAt: Long,
        val updatedAt: Long,
        val photos: List<BackupPhoto>,
    )

    private fun manifest(
        categories: List<CategoryEntity>,
        spots: List<SpotEntity>,
        photos: List<PhotoEntity>,
        now: Long,
    ): JSONObject {
        val photosBySpot = photos.groupBy { it.spotId }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("createdAt", now)
            .put(
                "categories",
                JSONArray(
                    categories.map {
                        JSONObject().put("id", it.id).put("name", it.name).put("color", it.colorArgb)
                    },
                ),
            )
            .put(
                "spots",
                JSONArray(
                    spots.map { spot ->
                        JSONObject()
                            .put("latitude", spot.latitude)
                            .put("longitude", spot.longitude)
                            .put("description", spot.description)
                            .put("notes", spot.notes)
                            .put("address", spot.address ?: JSONObject.NULL)
                            .put("accuracyMeters", spot.accuracyMeters?.toDouble() ?: JSONObject.NULL)
                            .put("headingDegrees", spot.headingDegrees?.toDouble() ?: JSONObject.NULL)
                            .put("categoryId", spot.categoryId ?: JSONObject.NULL)
                            .put("createdAt", spot.createdAt)
                            .put("updatedAt", spot.updatedAt)
                            .put(
                                "photos",
                                JSONArray(
                                    photosBySpot[spot.id].orEmpty().map {
                                        JSONObject().put("fileName", it.fileName).put("createdAt", it.createdAt)
                                    },
                                ),
                            )
                    },
                ),
            )
    }

    private fun parseManifest(text: String): Manifest = try {
        val root = JSONObject(text)
        if (root.optString("format") != FORMAT) throw BackupFormatException("Not a ShotPin backup")
        if (root.getInt("version") > VERSION) throw BackupFormatException("Backup from a newer app version")
        val categories = root.getJSONArray("categories").objects().map {
            BackupCategory(it.getLong("id"), it.getString("name"), it.getInt("color"))
        }
        val spots = root.getJSONArray("spots").objects().map { spot ->
            BackupSpot(
                latitude = spot.getDouble("latitude"),
                longitude = spot.getDouble("longitude"),
                description = spot.getString("description"),
                // Optional: backups from before notes existed have none. The format version
                // stays 1 so older app versions still restore new backups (without notes).
                notes = spot.optString("notes", ""),
                // Optional too (schema 3); missing means "look it up", like a new spot.
                address = if (spot.isNull("address")) null else spot.getString("address"),
                // Optional (schema 4); missing or null in older backups.
                accuracyMeters = spot.optFloatOrNull("accuracyMeters"),
                headingDegrees = spot.optFloatOrNull("headingDegrees"),
                categoryId = if (spot.isNull("categoryId")) null else spot.getLong("categoryId"),
                createdAt = spot.getLong("createdAt"),
                updatedAt = spot.getLong("updatedAt"),
                photos = spot.getJSONArray("photos").objects().map {
                    BackupPhoto(it.getString("fileName"), it.getLong("createdAt"))
                },
            )
        }
        Manifest(categories, spots)
    } catch (e: JSONException) {
        throw BackupFormatException("Damaged backup: ${e.message}")
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    companion object {
        const val MANIFEST = "backup.json"
        const val PHOTO_PREFIX = "photos/"
        const val FORMAT = "shotpin-backup"
        const val VERSION = 1

        /**
         * Photo names are generated UUIDs; anything else in a ZIP is not trusted as a path
         * (no separators, no leading dot, so no "..").
         */
        private val SAFE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
    }
}

private fun JSONObject.optFloatOrNull(name: String): Float? =
    if (!has(name) || isNull(name)) null else getDouble(name).toFloat()

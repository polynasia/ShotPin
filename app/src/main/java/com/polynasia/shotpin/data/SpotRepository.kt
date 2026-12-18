package com.polynasia.shotpin.data

import android.database.sqlite.SQLiteConstraintException
import android.net.Uri
import androidx.room.withTransaction
import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.data.db.PhotoEntity
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.data.db.SpotEntity
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.flow.Flow

class SpotRepository(private val database: ShotPinDatabase, val photoStore: PhotoStore) {
    private val spotDao = database.spotDao()
    private val categoryDao = database.categoryDao()
    private val photoDao = database.photoDao()

    val spots: Flow<List<SpotEntity>> = spotDao.observeAll()
    val categories: Flow<List<CategoryEntity>> = categoryDao.observeAll()

    suspend fun createSpot(
        position: GeoPoint,
        description: String = "",
        categoryId: Long? = null,
        now: Long = System.currentTimeMillis(),
        accuracyMeters: Float? = null,
        headingDegrees: Float? = null,
    ): Long = spotDao.insert(
        SpotEntity(
            latitude = position.latitude,
            longitude = position.longitude,
            accuracyMeters = accuracyMeters,
            headingDegrees = headingDegrees,
            description = description.trim(),
            categoryId = categoryId,
            createdAt = now,
            updatedAt = now,
        ),
    )

    fun observeSpot(id: Long): Flow<SpotEntity?> = spotDao.observeById(id)

    suspend fun addCategory(name: String, colorArgb: Int): Long = database.withTransaction {
        val next = (categoryDao.getAll().maxOfOrNull { it.sortOrder } ?: -1) + 1
        categoryDao.insert(CategoryEntity(name = name.trim(), colorArgb = colorArgb, sortOrder = next))
    }

    suspend fun updateCategory(category: CategoryEntity, name: String, colorArgb: Int) =
        categoryDao.update(category.copy(name = name.trim(), colorArgb = colorArgb))

    /** Spots of a deleted category stay, uncategorized (foreign key SET NULL). */
    suspend fun deleteCategory(category: CategoryEntity) = categoryDao.delete(category)

    /** Moves a category one place up (-1) or down (+1); renumbers so orders stay unique. */
    suspend fun moveCategory(categoryId: Long, direction: Int) = database.withTransaction {
        val ordered = categoryDao.getAll().toMutableList()
        val from = ordered.indexOfFirst { it.id == categoryId }
        val to = from + direction
        if (from < 0 || to !in ordered.indices) return@withTransaction
        ordered.add(to, ordered.removeAt(from))
        categoryDao.updateAll(ordered.mapIndexed { index, category -> category.copy(sortOrder = index) })
    }

    suspend fun updateDetails(
        id: Long,
        description: String,
        notes: String,
        categoryId: Long?,
        now: Long = System.currentTimeMillis(),
    ) = spotDao.updateDetails(id, description.trim(), notes.trim(), categoryId, now)

    suspend fun setHeading(id: Long, headingDegrees: Float?, now: Long = System.currentTimeMillis()) =
        spotDao.setHeading(id, headingDegrees, now)

    suspend fun spotsWithoutAddress(): List<SpotEntity> = spotDao.withoutAddress()

    suspend fun setAddress(id: Long, address: String) = spotDao.setAddress(id, address)

    /**
     * Deletes the spot, its photo records (cascade) and then its photo files. List and delete
     * share one transaction so a photo added concurrently is either listed here or rejected
     * by the foreign key (and its file removed by [addPhoto]); none is left orphaned.
     */
    suspend fun deleteSpot(id: Long) {
        val photos = database.withTransaction {
            photoDao.listForSpot(id).also { spotDao.deleteById(id) }
        }
        photos.forEach { photoStore.delete(it.fileName) }
    }

    fun observePhotos(spotId: Long): Flow<List<PhotoEntity>> = photoDao.observeForSpot(spotId)

    /**
     * Registers a file already in the photo store. If the spot was deleted meanwhile the
     * file is removed again and false is returned.
     */
    suspend fun addPhoto(spotId: Long, fileName: String, now: Long = System.currentTimeMillis()): Boolean =
        try {
            photoDao.insert(PhotoEntity(spotId = spotId, fileName = fileName, createdAt = now))
            true
        } catch (_: SQLiteConstraintException) {
            photoStore.delete(fileName)
            false
        }

    /** Copies picked images into the store and attaches them; returns how many failed. */
    suspend fun importPhotos(spotId: Long, sources: List<Uri>): Int {
        var failed = 0
        sources.forEach { uri ->
            val name = photoStore.importFrom(uri)
            if (name == null || !addPhoto(spotId, name)) failed++
        }
        return failed
    }

    suspend fun deletePhoto(photo: PhotoEntity) {
        photoDao.deleteById(photo.id)
        photoStore.delete(photo.fileName)
    }
}

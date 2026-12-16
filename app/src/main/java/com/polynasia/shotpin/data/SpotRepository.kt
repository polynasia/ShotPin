package com.polynasia.shotpin.data

import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.data.db.ShotPinDatabase
import com.polynasia.shotpin.data.db.SpotEntity
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.flow.Flow

class SpotRepository(database: ShotPinDatabase) {
    private val spotDao = database.spotDao()
    private val categoryDao = database.categoryDao()

    val spots: Flow<List<SpotEntity>> = spotDao.observeAll()
    val categories: Flow<List<CategoryEntity>> = categoryDao.observeAll()

    suspend fun createSpot(
        position: GeoPoint,
        description: String = "",
        categoryId: Long? = null,
        now: Long = System.currentTimeMillis(),
    ): Long = spotDao.insert(
        SpotEntity(
            latitude = position.latitude,
            longitude = position.longitude,
            description = description.trim(),
            categoryId = categoryId,
            createdAt = now,
            updatedAt = now,
        ),
    )

    fun observeSpot(id: Long): Flow<SpotEntity?> = spotDao.observeById(id)

    suspend fun updateDetails(
        id: Long,
        description: String,
        categoryId: Long?,
        now: Long = System.currentTimeMillis(),
    ) = spotDao.updateDetails(id, description.trim(), categoryId, now)

    suspend fun deleteSpot(id: Long) = spotDao.deleteById(id)
}

package com.polynasia.shotpin.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SpotDao {
    @Query("SELECT * FROM spots ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<SpotEntity>>

    @Query("SELECT * FROM spots WHERE id = :id")
    suspend fun getById(id: Long): SpotEntity?

    @Query("SELECT * FROM spots ORDER BY id")
    suspend fun getAll(): List<SpotEntity>

    /** Backup restore treats a spot with the same creation time and position as identical. */
    @Query("SELECT * FROM spots WHERE createdAt = :createdAt AND latitude = :latitude AND longitude = :longitude LIMIT 1")
    suspend fun findIdentical(createdAt: Long, latitude: Double, longitude: Double): SpotEntity?

    @Query("SELECT * FROM spots WHERE id = :id")
    fun observeById(id: Long): Flow<SpotEntity?>

    @Query(
        "UPDATE spots SET description = :description, notes = :notes, categoryId = :categoryId, " +
            "updatedAt = :updatedAt WHERE id = :id",
    )
    suspend fun updateDetails(id: Long, description: String, notes: String, categoryId: Long?, updatedAt: Long)

    @Query("UPDATE spots SET headingDegrees = :headingDegrees, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setHeading(id: Long, headingDegrees: Float?, updatedAt: Long)

    @Query("SELECT * FROM spots WHERE address IS NULL ORDER BY id")
    suspend fun withoutAddress(): List<SpotEntity>

    @Query("UPDATE spots SET address = :address WHERE id = :id")
    suspend fun setAddress(id: Long, address: String)

    @Query("DELETE FROM spots WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Insert
    suspend fun insert(spot: SpotEntity): Long

    @Update
    suspend fun update(spot: SpotEntity)

    @Delete
    suspend fun delete(spot: SpotEntity)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder, name")
    suspend fun getAll(): List<CategoryEntity>

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(category: CategoryEntity)

    @Update
    suspend fun updateAll(categories: List<CategoryEntity>)

    @Delete
    suspend fun delete(category: CategoryEntity)
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos WHERE spotId = :spotId ORDER BY createdAt, id")
    fun observeForSpot(spotId: Long): Flow<List<PhotoEntity>>

    @Query("SELECT COUNT(*) FROM photos WHERE spotId = :spotId")
    suspend fun countForSpot(spotId: Long): Int

    @Query("SELECT * FROM photos WHERE spotId = :spotId")
    suspend fun listForSpot(spotId: Long): List<PhotoEntity>

    @Query("SELECT * FROM photos ORDER BY id")
    suspend fun getAll(): List<PhotoEntity>

    @Query("SELECT COUNT(*) FROM photos WHERE fileName = :fileName")
    suspend fun countByFileName(fileName: String): Int

    @Insert
    suspend fun insert(photo: PhotoEntity): Long

    @Query("DELETE FROM photos WHERE id = :id")
    suspend fun deleteById(id: Long)
}

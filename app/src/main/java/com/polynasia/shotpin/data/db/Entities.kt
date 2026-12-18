package com.polynasia.shotpin.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorArgb: Int,
    val sortOrder: Int,
)

@Entity(
    tableName = "spots",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("categoryId")],
)
data class SpotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val latitude: Double,
    val longitude: Double,
    val description: String = "",
    /** Free text beside the description; not used as the map label. Added in schema 2. */
    @ColumnInfo(defaultValue = "") val notes: String = "",
    /**
     * Postal address looked up from the position (schema 3). Null: not looked up yet (e.g.
     * offline); empty: looked up, nothing found.
     */
    val address: String? = null,
    /** GPS accuracy (meters, 68 %) of a spot pinned at a fix (schema 4); null otherwise. */
    val accuracyMeters: Float? = null,
    /**
     * Viewing direction, degrees clockwise from true north (schema 4): measured by the compass
     * when pinning at a fix or in the editor, or picked there; null: none.
     */
    val headingDegrees: Float? = null,
    val categoryId: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * Reference to a photo file in app-specific storage. Only the file name is stored;
 * the bytes stay out of the database so Auto Backup of the database remains small.
 */
@Entity(
    tableName = "photos",
    foreignKeys = [
        ForeignKey(
            entity = SpotEntity::class,
            parentColumns = ["id"],
            childColumns = ["spotId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("spotId")],
)
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val spotId: Long,
    val fileName: String,
    val createdAt: Long,
)

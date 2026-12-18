package com.polynasia.shotpin.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Schema changes need a migration: the database on the phone holds the user's spots. Plain
 * column additions use AutoMigration (checked against the exported schemas in
 * app/schemas, which must be committed); never fall back to destructive migration.
 */
@Database(
    entities = [SpotEntity::class, CategoryEntity::class, PhotoEntity::class],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        // 1 -> 2: spots.notes
        AutoMigration(from = 1, to = 2),
        // 2 -> 3: spots.address
        AutoMigration(from = 2, to = 3),
        // 3 -> 4: spots.accuracyMeters, spots.headingDegrees
        AutoMigration(from = 3, to = 4),
    ],
)
abstract class ShotPinDatabase : RoomDatabase() {
    abstract fun spotDao(): SpotDao
    abstract fun categoryDao(): CategoryDao
    abstract fun photoDao(): PhotoDao

    companion object {
        const val FILE_NAME = "shotpin.db"

        /** Categories created with a fresh database; the user can change them later. */
        val DEFAULT_CATEGORIES: List<Pair<String, Int>> = listOf(
            "Landscape" to 0xFF2E7D32.toInt(),
            "Macro" to 0xFFF9A825.toInt(),
            "Urban" to 0xFF1565C0.toInt(),
            "Wildlife" to 0xFF6D4C41.toInt(),
            "Other" to 0xFF757575.toInt(),
        )

        fun build(context: Context, inMemory: Boolean = false): ShotPinDatabase {
            val builder = if (inMemory) {
                Room.inMemoryDatabaseBuilder(context, ShotPinDatabase::class.java)
            } else {
                Room.databaseBuilder(context, ShotPinDatabase::class.java, FILE_NAME)
            }
            return builder.addCallback(SeedCallback).build()
        }
    }

    private object SeedCallback : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            DEFAULT_CATEGORIES.forEachIndexed { index, (name, color) ->
                db.execSQL(
                    "INSERT INTO categories (name, colorArgb, sortOrder) VALUES (?, ?, ?)",
                    arrayOf<Any>(name, color, index),
                )
            }
        }
    }
}

package com.polynasia.shotpin.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Opens a database created exactly like schema 1 (from the exported app/schemas JSON) with
 * the current Room setup: the user's spots must survive every migration.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        context.deleteDatabase(ShotPinDatabase.FILE_NAME)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(ShotPinDatabase.FILE_NAME)
    }

    /** Creates the tables and Room's identity entry of an exported schema version. */
    private fun createSchema(version: Int): SQLiteDatabase {
        val schema = JSONObject(schemaFile(version).readText()).getJSONObject("database")
        val file = context.getDatabasePath(ShotPinDatabase.FILE_NAME).apply { parentFile?.mkdirs() }
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        db.version = version
        return db
    }

    /** Gradle runs unit tests in the module directory, the IDE may use the project root. */
    private fun schemaFile(version: Int): File {
        val path = "schemas/${ShotPinDatabase::class.java.name}/$version.json"
        return listOf(File(path), File("app/$path")).first { it.isFile }
    }

    @Test
    fun spotsFromSchema3GetNoAccuracyAndNoDirection() = runTest {
        createSchema(3).use { old ->
            old.execSQL(
                "INSERT INTO spots (id, latitude, longitude, description, notes, address, categoryId, createdAt, updatedAt) " +
                    "VALUES (1, 1.0, 2.0, 'Mill', '', 'Main St 1', NULL, 1000, 2000)",
            )
        }

        val db = ShotPinDatabase.build(context)
        try {
            val spot = db.spotDao().getAll().single()
            assertEquals("Main St 1", spot.address)
            assertEquals(null, spot.accuracyMeters)
            assertEquals(null, spot.headingDegrees)
        } finally {
            db.close()
        }
    }

    @Test
    fun notesSurviveTheMigrationFromSchema2AndTheAddressIsLeftToLookUp() = runTest {
        createSchema(2).use { old ->
            old.execSQL(
                "INSERT INTO spots (id, latitude, longitude, description, notes, categoryId, createdAt, updatedAt) " +
                    "VALUES (1, 1.0, 2.0, 'Mill', 'Park behind the barn', NULL, 1000, 2000)",
            )
        }

        val db = ShotPinDatabase.build(context)
        try {
            val spot = db.spotDao().getAll().single()
            assertEquals("Park behind the barn", spot.notes)
            assertEquals(null, spot.address)
            assertEquals(listOf(spot.id), db.spotDao().withoutAddress().map { it.id })
        } finally {
            db.close()
        }
    }

    @Test
    fun spotsSurviveTheMigrationFromSchema1AndGetEmptyNotes() = runTest {
        createSchema(1).use { old ->
            old.execSQL("INSERT INTO categories (id, name, colorArgb, sortOrder) VALUES (7, 'Night', -16777088, 0)")
            old.execSQL(
                "INSERT INTO spots (id, latitude, longitude, description, categoryId, createdAt, updatedAt) " +
                    "VALUES (1, 48.137154, 11.576124, 'Bridge', 7, 1000, 2000)",
            )
            old.execSQL("INSERT INTO photos (id, spotId, fileName, createdAt) VALUES (3, 1, 'a.jpg', 1500)")
        }

        val db = ShotPinDatabase.build(context)
        try {
            val spot = db.spotDao().getAll().single()
            assertEquals("Bridge", spot.description)
            assertEquals("", spot.notes)
            assertEquals(null, spot.address)
            assertEquals(7L, spot.categoryId)
            assertEquals(48.137154, spot.latitude, 0.0)
            assertEquals(listOf("a.jpg"), db.photoDao().getAll().map { it.fileName })
            // Seeding runs only for a new database, not after a migration.
            assertEquals(listOf("Night"), db.categoryDao().getAll().map { it.name })
        } finally {
            db.close()
        }
    }
}

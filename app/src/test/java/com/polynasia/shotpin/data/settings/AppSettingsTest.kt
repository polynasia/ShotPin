package com.polynasia.shotpin.data.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polynasia.shotpin.map.CameraView
import com.polynasia.shotpin.map.MapViewType
import com.polynasia.shotpin.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        context.getSharedPreferences(AppSettings.FILE_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun defaultsToTropicalTeal() {
        assertEquals("tropicalteal", AppSettings(context).accentKey.value)
    }

    @Test
    fun choiceIsAppliedAtOnceAndPersisted() {
        val settings = AppSettings(context)
        settings.setAccentKey("coral")
        assertEquals("coral", settings.accentKey.value)
        assertEquals("coral", AppSettings(context).accentKey.value)
    }

    @Test
    fun storedUnderUiAccentKey() {
        AppSettings(context).setAccentKey("petrol")
        val stored = context.getSharedPreferences(AppSettings.FILE_NAME, Context.MODE_PRIVATE)
            .getString(AppSettings.KEY_ACCENT, null)
        assertEquals("petrol", stored)
    }

    @Test
    fun cameraViewKeepsFullPrecision() {
        assertEquals(null, AppSettings(context).lastCameraView())
        val view = CameraView(GeoPoint(47.123456789012, -122.987654321098), 15.25f)
        AppSettings(context).saveCameraView(view)
        assertEquals(view, AppSettings(context).lastCameraView())
    }

    @Test
    fun unknownMapTypeFallsBackToRoad() {
        context.getSharedPreferences(AppSettings.FILE_NAME, Context.MODE_PRIVATE).edit()
            .putString(AppSettings.KEY_MAP_TYPE, "terrain").commit()
        assertEquals(MapViewType.ROAD, AppSettings(context).mapViewType.value)
    }
}

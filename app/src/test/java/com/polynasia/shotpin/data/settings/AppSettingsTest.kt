package com.polynasia.shotpin.data.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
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
}

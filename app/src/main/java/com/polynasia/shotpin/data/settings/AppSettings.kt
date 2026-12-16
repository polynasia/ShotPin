package com.polynasia.shotpin.data.settings

import android.content.Context
import androidx.core.content.edit
import com.polynasia.shotpin.map.CameraView
import com.polynasia.shotpin.map.MapViewType
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.ui.theme.AccentPalette
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Small app settings in SharedPreferences. Read synchronously at start so the first frame
 * already has the right colors; included in Auto Backup (see res/xml backup rules).
 */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    private val _accentKey = MutableStateFlow(prefs.getString(KEY_ACCENT, null) ?: AccentPalette.DEFAULT_KEY)

    /** Raw stored key; resolving (and falling back for unknown keys) is AccentPalette's job. */
    val accentKey: StateFlow<String> = _accentKey.asStateFlow()

    fun setAccentKey(key: String) {
        prefs.edit { putString(KEY_ACCENT, key) }
        _accentKey.value = key
    }

    private val _mapViewType = MutableStateFlow(MapViewType.fromKey(prefs.getString(KEY_MAP_TYPE, null)))
    val mapViewType: StateFlow<MapViewType> = _mapViewType.asStateFlow()

    fun setMapViewType(type: MapViewType) {
        prefs.edit { putString(KEY_MAP_TYPE, type.key) }
        _mapViewType.value = type
    }

    /** Last camera view of the map, or null before the map was ever shown. */
    fun lastCameraView(): CameraView? {
        if (!prefs.contains(KEY_CAMERA_LAT)) return null
        // Doubles as raw bits: a Float would cost about a meter of precision.
        return CameraView(
            GeoPoint(
                Double.fromBits(prefs.getLong(KEY_CAMERA_LAT, 0)),
                Double.fromBits(prefs.getLong(KEY_CAMERA_LNG, 0)),
            ),
            prefs.getFloat(KEY_CAMERA_ZOOM, 0f),
        )
    }

    fun saveCameraView(view: CameraView) {
        prefs.edit {
            putLong(KEY_CAMERA_LAT, view.target.latitude.toRawBits())
            putLong(KEY_CAMERA_LNG, view.target.longitude.toRawBits())
            putFloat(KEY_CAMERA_ZOOM, view.zoom)
        }
    }

    companion object {
        /** Must match the file name in the backup rules. */
        const val FILE_NAME = "settings"
        const val KEY_ACCENT = "ui.accent"
        const val KEY_MAP_TYPE = "map.type"
        private const val KEY_CAMERA_LAT = "map.camera.lat"
        private const val KEY_CAMERA_LNG = "map.camera.lng"
        private const val KEY_CAMERA_ZOOM = "map.camera.zoom"
    }
}

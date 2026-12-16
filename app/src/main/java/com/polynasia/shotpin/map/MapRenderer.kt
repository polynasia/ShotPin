package com.polynasia.shotpin.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.polynasia.shotpin.model.GeoPoint

data class MapMarker(
    val id: Long,
    val position: GeoPoint,
    val title: String,
    val colorArgb: Int,
)

/**
 * A request to move the camera. [requestId] changes on every request so that
 * re-centering on the same point still triggers a move.
 */
data class MapCamera(val target: GeoPoint, val zoom: Float, val requestId: Long)

/** Provider-neutral map; the rest of the app never touches a map SDK directly. */
interface MapRenderer {
    @Composable
    fun Map(
        markers: List<MapMarker>,
        camera: MapCamera?,
        showMyLocation: Boolean,
        /** Dark map style; the provider picks its light style when false. */
        darkStyle: Boolean,
        onMarkerClick: (Long) -> Unit,
        modifier: Modifier,
    )
}

package com.polynasia.shotpin.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.polynasia.shotpin.model.GeoPoint

data class MapMarker(
    val id: Long,
    val position: GeoPoint,
    val title: String,
    /** Second line of the marker's label, e.g. a hint that tapping the label edits. */
    val snippet: String,
    val colorArgb: Int,
)

/** Where the camera looks; persisted so the map starts where the user left it. */
data class CameraView(val target: GeoPoint, val zoom: Float)

enum class MapViewType(val key: String) {
    ROAD("road"),
    SATELLITE("satellite"),
    HYBRID("hybrid"),
    ;

    /** The type the layer button switches to. */
    fun next(): MapViewType = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromKey(key: String?): MapViewType = entries.firstOrNull { it.key == key } ?: ROAD
    }
}

/**
 * A camera request. [id] changes on every request, so repeating the same request (e.g.
 * "my location" twice at the same place) still triggers it, while returning to the map does
 * not replay an old one.
 */
sealed interface CameraRequest {
    val id: Long

    data class MoveTo(val target: GeoPoint, val zoom: Float, val animate: Boolean, override val id: Long) : CameraRequest
    data class ZoomBy(val delta: Float, override val id: Long) : CameraRequest

    companion object {
        /** Zoom for [MoveTo]: as close as the map provider allows; renderers clamp it. */
        const val MAX_ZOOM = Float.MAX_VALUE
    }
}

/** One-shot request to show a marker's label, e.g. after jumping to a spot from the list. */
data class LabelRequest(val markerId: Long, val id: Long)

/** Provider-neutral map; the rest of the app never touches a map SDK directly. */
interface MapRenderer {
    @Composable
    fun Map(
        markers: List<MapMarker>,
        camera: CameraRequest?,
        /** Start position the first time the map is shown (later the provider keeps its own). */
        initialView: CameraView?,
        viewType: MapViewType,
        showMyLocation: Boolean,
        /** Dark style for the road map; satellite images look the same either way. */
        darkStyle: Boolean,
        /** A point picked by long press; drawn distinct from spots and draggable. */
        draftPoint: GeoPoint?,
        draftColorArgb: Int,
        label: LabelRequest?,
        onMapLongClick: (GeoPoint) -> Unit,
        onDraftMoved: (GeoPoint) -> Unit,
        /** The marker's label was tapped (first tap on a marker only shows the label). */
        onMarkerLabelClick: (Long) -> Unit,
        /** The camera stopped moving. */
        onCameraIdle: (CameraView) -> Unit,
        modifier: Modifier,
    )
}

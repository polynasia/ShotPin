package com.polynasia.shotpin.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.polynasia.shotpin.model.GeoPoint

data class MapMarker(
    val id: Long,
    val position: GeoPoint,
    /** First line of the marker's label; never empty. */
    val title: String,
    /** Second line of the marker's label (address or save time); empty: none. */
    val snippet: String,
    val colorArgb: Int,
    /** Text of the title pill under the pin from [TITLES_MIN_ZOOM] on; never empty. */
    val pillTitle: String = title,
    /** Viewing direction (degrees from true north), drawn as a cone from the pin; null: none. */
    val headingDegrees: Float? = null,
)

/** Where the camera looks; persisted so the map starts where the user left it. */
data class CameraView(val target: GeoPoint, val zoom: Float)

/** What moved the camera before it stopped. */
enum class CameraGesture {
    /** Code (a camera request) or nothing at all. */
    NONE,

    /** The user's gesture, zoom unchanged. */
    PAN,

    /** The user's gesture changed the zoom (pinch, double tap, possibly with a pan). */
    ZOOM,
}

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

    /**
     * Keeps the user under the center while following: animated, at the zoom the camera has
     * or is heading to, so it neither undoes a running zoom nor a fly-in.
     */
    data class Follow(val target: GeoPoint, override val id: Long) : CameraRequest

    /** Turns the map back to north up, keeping the center and zoom (or where they are heading). */
    data class NorthUp(override val id: Long) : CameraRequest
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
        label: LabelRequest?,
        onMapLongClick: (GeoPoint) -> Unit,
        /** A marker (or its title pill) was tapped; this shows its label. */
        onMarkerClick: () -> Unit,
        /** The marker's label was tapped (first tap on a marker only shows the label). */
        onMarkerLabelClick: (Long) -> Unit,
        /** The user's own gesture started moving the camera. */
        onCameraGestureStart: () -> Unit,
        /** The camera stopped moving. */
        onCameraIdle: (view: CameraView, gesture: CameraGesture) -> Unit,
        /** Map rotation, degrees clockwise from north up; also while it changes. */
        onBearingChanged: (Float) -> Unit,
        modifier: Modifier,
    )
}

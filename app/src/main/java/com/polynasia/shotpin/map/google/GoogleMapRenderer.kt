package com.polynasia.shotpin.map.google

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerComposable
import com.google.maps.android.compose.MarkerInfoWindow
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import com.polynasia.shotpin.R
import com.polynasia.shotpin.map.CameraGesture
import com.polynasia.shotpin.map.CameraRequest
import com.polynasia.shotpin.map.CameraView
import com.polynasia.shotpin.map.DIRECTIONS_MIN_ZOOM
import com.polynasia.shotpin.map.LabelRequest
import com.polynasia.shotpin.map.MapMarker
import com.polynasia.shotpin.map.MapRenderer
import com.polynasia.shotpin.map.MapViewType
import com.polynasia.shotpin.map.TITLES_MIN_ZOOM
import com.polynasia.shotpin.map.mapTitle
import com.polynasia.shotpin.map.markerHue
import com.polynasia.shotpin.model.GeoPoint
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive

object GoogleMapRenderer : MapRenderer {
    @Composable
    override fun Map(
        markers: List<MapMarker>,
        camera: CameraRequest?,
        initialView: CameraView?,
        viewType: MapViewType,
        showMyLocation: Boolean,
        darkStyle: Boolean,
        label: LabelRequest?,
        onMapLongClick: (GeoPoint) -> Unit,
        onMarkerClick: () -> Unit,
        onMarkerLabelClick: (Long) -> Unit,
        onCameraGestureStart: () -> Unit,
        onCameraIdle: (view: CameraView, gesture: CameraGesture) -> Unit,
        onBearingChanged: (Float) -> Unit,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        val density = LocalDensity.current.density
        val style = remember(darkStyle) {
            if (darkStyle) MapStyleOptions.loadRawResourceStyle(context, R.raw.map_style_dark) else null
        }
        // Saveable: after the first composition the provider keeps its own position.
        val cameraState = rememberCameraPositionState {
            initialView?.let { position = CameraPosition.fromLatLngZoom(it.target.toLatLng(), it.zoom) }
        }

        // Saved with the camera position: returning to the map must not replay an old move
        // over where the user had panned to.
        var appliedRequest by rememberSaveable { mutableStateOf<Long?>(null) }
        // Where a running animation is heading. A new request cancels the running one (and
        // stops the camera), so zoom steps and following build on this target, not on the
        // half-way state.
        val pending = remember { PendingMove() }
        LaunchedEffect(camera) {
            camera ?: return@LaunchedEffect
            if (camera.id == appliedRequest) return@LaunchedEffect
            appliedRequest = camera.id
            val current = cameraState.position
            val (target, zoom) = when (camera) {
                // Clamped here so a following zoom step builds on a real level (see pending).
                is CameraRequest.MoveTo -> camera.target.toLatLng() to camera.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
                is CameraRequest.ZoomBy -> {
                    val baseZoom = pending.zoom ?: current.zoom
                    (pending.target ?: current.target) to (baseZoom + camera.delta).coerceIn(MIN_ZOOM, MAX_ZOOM)
                }
                is CameraRequest.Follow -> camera.target.toLatLng() to (pending.zoom ?: current.zoom)
                is CameraRequest.NorthUp -> (pending.target ?: current.target) to (pending.zoom ?: current.zoom)
            }
            // newLatLngZoom keeps the map's rotation; only "north up" sets it, and a request
            // cutting into that turn must finish it rather than keep the half-way rotation.
            val bearing = if (camera is CameraRequest.NorthUp) 0f else pending.bearing
            val update = if (bearing != null) {
                CameraUpdateFactory.newCameraPosition(CameraPosition(target, zoom, 0f, bearing))
            } else {
                CameraUpdateFactory.newLatLngZoom(target, zoom)
            }
            if (camera is CameraRequest.MoveTo && !camera.animate) {
                pending.clear()
                cameraState.move(update)
                return@LaunchedEffect
            }
            pending.start(camera.id, target, zoom, bearing)
            try {
                // Following glides slowly, so steps of a few meters read as gliding, not jumps.
                cameraState.animate(update, if (camera is CameraRequest.Follow) FOLLOW_ANIMATION_MS else Int.MAX_VALUE)
            } finally {
                // Not when a newer request cancelled this effect: that one runs right after
                // and must still find where this animation was heading. A gesture stopping
                // the animation leaves the effect active, so the target is cleared then.
                if (currentCoroutineContext().isActive) pending.finish(camera.id)
            }
        }

        // Saved like the camera request: a label request must not pop up again each time the
        // map is shown again (back from another screen, rotation).
        var appliedLabel by rememberSaveable { mutableStateOf<Long?>(null) }

        val currentOnCameraIdle by rememberUpdatedState(onCameraIdle)
        val currentOnGestureStart by rememberUpdatedState(onCameraGestureStart)
        val currentOnBearingChanged by rememberUpdatedState(onBearingChanged)
        LaunchedEffect(cameraState) {
            snapshotFlow { cameraState.position.bearing }
                .distinctUntilChanged()
                .collect { currentOnBearingChanged(it) }
        }
        LaunchedEffect(cameraState) {
            // Zoom when the user's gesture started. Taken when the reason turns to GESTURE, not
            // when movement starts: a gesture stopping an animation may never let isMoving drop,
            // and the animation's start zoom would make a plain pan look like a zoom.
            var gestureStartZoom: Float? = null
            var wasMoving: Boolean? = null
            snapshotFlow { cameraState.isMoving to cameraState.cameraMoveStartedReason }
                .distinctUntilChanged()
                .collect { (moving, reason) ->
                    if (moving && reason == CameraMoveStartedReason.GESTURE && gestureStartZoom == null) {
                        gestureStartZoom = cameraState.position.zoom
                        currentOnGestureStart()
                    }
                    if (!moving && wasMoving != false) {
                        val position = cameraState.position
                        val gesture = when (gestureStartZoom) {
                            null -> CameraGesture.NONE
                            position.zoom -> CameraGesture.PAN
                            else -> CameraGesture.ZOOM
                        }
                        gestureStartZoom = null
                        currentOnCameraIdle(CameraView(position.target.toGeoPoint(), position.zoom), gesture)
                    }
                    wasMoving = moving
                }
        }

        // Titles only when zoomed in far enough to keep the map readable.
        val showTitles by remember { derivedStateOf { cameraState.position.zoom >= TITLES_MIN_ZOOM } }
        val showDirections by remember { derivedStateOf { cameraState.position.zoom >= DIRECTIONS_MIN_ZOOM } }
        val titleColors = TitleColors(
            background = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
            text = MaterialTheme.colorScheme.onSurface,
        )
        GoogleMap(
            modifier = modifier,
            cameraPositionState = cameraState,
            properties = MapProperties(
                isMyLocationEnabled = showMyLocation,
                mapType = when (viewType) {
                    MapViewType.ROAD -> MapType.NORMAL
                    MapViewType.SATELLITE -> MapType.SATELLITE
                    MapViewType.HYBRID -> MapType.HYBRID
                },
                mapStyleOptions = style.takeIf { viewType == MapViewType.ROAD },
            ),
            // The app draws its own "my location" and zoom buttons in its theme.
            uiSettings = MapUiSettings(
                myLocationButtonEnabled = false,
                zoomControlsEnabled = false,
                mapToolbarEnabled = false,
                // Its place (top left) is under the filter chips; the app shows its own north button.
                compassEnabled = false,
                // Always straight from above: a tilt gesture would end following without moving
                // the center, and viewing cones read best flat.
                tiltGesturesEnabled = false,
            ),
            onMapLongClick = { onMapLongClick(it.toGeoPoint()) },
        ) {
            // One cone bitmap per pin color, shared by all spots of that color; markers rotate it.
            val coneIcons = remember(density) { mutableMapOf<Float, BitmapDescriptor>() }
            markers.forEach { marker ->
                key(marker.id) {
                    val state = rememberUpdatedMarkerState(position = marker.position.toLatLng())
                    MarkerInfoWindow(
                        state = state,
                        title = marker.title,
                        snippet = marker.snippet,
                        icon = BitmapDescriptorFactory.defaultMarker(markerHue(marker.colorArgb)),
                        // Default click (false) shows the label (info window) and centers the
                        // marker; the label's tap opens the spot.
                        onClick = {
                            onMarkerClick()
                            false
                        },
                        onInfoWindowClick = { onMarkerLabelClick(marker.id) },
                    ) {
                        LabelCard(marker)
                    }
                    val title = mapTitle(marker.pillTitle)
                    if (title != null) {
                        // A second marker (one MarkerState per marker): the title pill hangs
                        // below the pin's point. Tapping it acts like tapping the pin. Kept and
                        // only hidden below the zoom threshold, so zooming across it does not
                        // redraw every pill bitmap.
                        MarkerComposable(
                            title,
                            titleColors,
                            state = rememberUpdatedMarkerState(position = marker.position.toLatLng()),
                            anchor = Offset(0.5f, 0f),
                            zIndex = -1f,
                            visible = showTitles,
                            onClick = {
                                onMarkerClick()
                                state.showInfoWindow()
                                true
                            },
                        ) {
                            TitlePill(title, titleColors)
                        }
                    }
                    marker.headingDegrees?.let { heading ->
                        // Flat: turns with the map, so it keeps pointing the real direction.
                        // Its apex sits on the spot; drawn behind the pin.
                        Marker(
                            state = rememberUpdatedMarkerState(position = marker.position.toLatLng()),
                            icon = coneIcons.getOrPut(markerHue(marker.colorArgb)) {
                                BitmapDescriptorFactory.fromBitmap(coneBitmap(density, markerHue(marker.colorArgb)))
                            },
                            visible = showDirections,
                            anchor = Offset(0.5f, 1f),
                            flat = true,
                            rotation = heading,
                            zIndex = -2f,
                            onClick = {
                                onMarkerClick()
                                state.showInfoWindow()
                                true
                            },
                        )
                    }
                    if (label?.markerId == marker.id) {
                        LaunchedEffect(label.id) {
                            if (label.id != appliedLabel) {
                                appliedLabel = label.id
                                state.showInfoWindow()
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * The label over a tapped pin, in the app's look: category dot, title, address or save
     * time, and a chevron because tapping it opens the spot. Google draws it as a picture, so
     * it is one tap target as a whole.
     */
    @Composable
    private fun LabelCard(marker: MapMarker) {
        val surface = MaterialTheme.colorScheme.surfaceContainerHigh
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier
                    .background(surface, RoundedCornerShape(12.dp))
                    .padding(start = 12.dp, top = 8.dp, end = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(Color(marker.colorArgb), CircleShape))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.widthIn(max = 200.dp)) {
                    Text(
                        marker.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (marker.snippet.isNotBlank()) {
                        Text(
                            marker.snippet,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Pointer to the pin, in the card's color.
            Canvas(Modifier.size(width = 14.dp, height = 7.dp)) {
                drawPath(
                    androidx.compose.ui.graphics.Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width / 2, size.height)
                        close()
                    },
                    surface,
                )
            }
        }
    }

    @Composable
    private fun TitlePill(title: String, colors: TitleColors) {
        Text(
            title,
            color = colors.text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier
                .padding(top = 2.dp)
                .background(colors.background, RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }

}

private const val MIN_ZOOM = 2f

/** Half the opening angle of the viewing cone. */
private const val CONE_HALF_ANGLE = 25f

/**
 * Viewing cone pointing up (north before rotation), its apex at the bottom center: a
 * translucent wedge without an edge, in the pin's color, so it reads as that spot's view.
 */
private fun coneBitmap(density: Float, hue: Float): Bitmap {
    val radius = 44f * density
    val halfWidth = radius * sin(Math.toRadians(CONE_HALF_ANGLE.toDouble())).toFloat()
    val bitmap = createBitmap((2 * halfWidth).roundToInt().coerceAtLeast(1), radius.roundToInt())
    val apexX = bitmap.width / 2f
    val apexY = bitmap.height.toFloat()
    val wedge = android.graphics.Path().apply {
        moveTo(apexX, apexY)
        arcTo(
            RectF(apexX - radius, apexY - radius, apexX + radius, apexY + radius),
            -90f - CONE_HALF_ANGLE,
            2 * CONE_HALF_ANGLE,
        )
        close()
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // Close to the default marker of the same hue, at about a third opacity.
        color = android.graphics.Color.HSVToColor(CONE_ALPHA, floatArrayOf(hue, 0.85f, 0.9f))
        style = Paint.Style.FILL
    }
    android.graphics.Canvas(bitmap).drawPath(wedge, paint)
    return bitmap
}

private const val CONE_ALPHA = 0x5A // about 35 %

/** Long enough to look like gliding, well below the ~3 s between location updates. */
private const val FOLLOW_ANIMATION_MS = 1_000
/** Google Maps' highest level for most places. */
private const val MAX_ZOOM = 21f

/** Target of the camera animation in flight, owned by the request that started it. */
private class PendingMove {
    private var owner: Long? = null
    var target: LatLng? = null
        private set
    var zoom: Float? = null
        private set

    /** Set only while turning to a fixed rotation ("north up"); null keeps the current one. */
    var bearing: Float? = null
        private set

    fun start(id: Long, target: LatLng, zoom: Float, bearing: Float?) {
        owner = id
        this.target = target
        this.zoom = zoom
        this.bearing = bearing
    }

    fun finish(id: Long) {
        if (owner == id) clear()
    }

    fun clear() {
        owner = null
        target = null
        zoom = null
        bearing = null
    }
}

private fun GeoPoint.toLatLng() = LatLng(latitude, longitude)

private fun LatLng.toGeoPoint() = GeoPoint(latitude, longitude)

/** Keys of the pill bitmaps: a theme change re-renders them. */
private data class TitleColors(val background: Color, val text: Color)

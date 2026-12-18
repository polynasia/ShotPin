package com.polynasia.shotpin.map.google

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.derivedStateOf
import com.polynasia.shotpin.map.TITLES_MIN_ZOOM
import com.polynasia.shotpin.map.mapTitle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.maps.CameraUpdateFactory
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
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import com.polynasia.shotpin.R
import com.polynasia.shotpin.map.CameraGesture
import com.polynasia.shotpin.map.CameraRequest
import com.polynasia.shotpin.map.CameraView
import com.polynasia.shotpin.map.LabelRequest
import com.polynasia.shotpin.map.MapMarker
import com.polynasia.shotpin.map.MapRenderer
import com.polynasia.shotpin.map.MapViewType
import com.polynasia.shotpin.map.markerHue
import com.polynasia.shotpin.model.GeoPoint
import kotlinx.coroutines.flow.distinctUntilChanged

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
        modifier: Modifier,
    ) {
        val context = LocalContext.current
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
        // stops the camera), so zoom steps build on this target, not on the half-way state.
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
            }
            val update = CameraUpdateFactory.newLatLngZoom(target, zoom)
            if (camera is CameraRequest.MoveTo && !camera.animate) {
                cameraState.move(update)
                return@LaunchedEffect
            }
            pending.start(camera.id, target, zoom)
            try {
                // Following glides slowly, so steps of a few meters read as gliding, not jumps.
                cameraState.animate(update, if (camera is CameraRequest.Follow) FOLLOW_ANIMATION_MS else Int.MAX_VALUE)
            } finally {
                // Also on a gesture interrupting the animation; a newer request re-sets it.
                pending.finish(camera.id)
            }
        }

        // Saved like the camera request: a label request must not pop up again each time the
        // map is shown again (back from another screen, rotation).
        var appliedLabel by rememberSaveable { mutableStateOf<Long?>(null) }

        val currentOnCameraIdle by rememberUpdatedState(onCameraIdle)
        val currentOnGestureStart by rememberUpdatedState(onCameraGestureStart)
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
            ),
            onMapLongClick = { onMapLongClick(it.toGeoPoint()) },
        ) {
            markers.forEach { marker ->
                key(marker.id) {
                    val state = rememberUpdatedMarkerState(position = marker.position.toLatLng())
                    Marker(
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
                    )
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
                        // Its foot sits on the spot; drawn behind the pin.
                        MarkerComposable(
                            heading,
                            state = rememberUpdatedMarkerState(position = marker.position.toLatLng()),
                            anchor = Offset(0.5f, 1f),
                            flat = true,
                            rotation = heading,
                            zIndex = -2f,
                            onClick = {
                                onMarkerClick()
                                state.showInfoWindow()
                                true
                            },
                        ) {
                            DirectionArrow()
                        }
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

    /** Points up (north before rotation); dark with a white edge for maps and satellite alike. */
    @Composable
    private fun DirectionArrow() {
        Canvas(Modifier.size(width = 20.dp, height = 44.dp)) {
            val cx = size.width / 2
            val head = Path().apply {
                moveTo(cx, 0f)
                lineTo(size.width - 2.dp.toPx(), 12.dp.toPx())
                lineTo(2.dp.toPx(), 12.dp.toPx())
                close()
            }
            val shaft = { color: Color, width: Float ->
                drawLine(color, Offset(cx, 10.dp.toPx()), Offset(cx, size.height), strokeWidth = width, cap = StrokeCap.Round)
            }
            shaft(Color.White, 6.dp.toPx())
            drawPath(head, Color.White, style = Stroke(width = 3.dp.toPx(), join = StrokeJoin.Round))
            shaft(ARROW, 3.dp.toPx())
            drawPath(head, ARROW)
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

private val ARROW = Color(0xFF263238)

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

    fun start(id: Long, target: LatLng, zoom: Float) {
        owner = id
        this.target = target
        this.zoom = zoom
    }

    fun finish(id: Long) {
        if (owner != id) return
        owner = null
        target = null
        zoom = null
    }
}

private fun GeoPoint.toLatLng() = LatLng(latitude, longitude)

private fun LatLng.toGeoPoint() = GeoPoint(latitude, longitude)

/** Keys of the pill bitmaps: a theme change re-renders them. */
private data class TitleColors(val background: Color, val text: Color)

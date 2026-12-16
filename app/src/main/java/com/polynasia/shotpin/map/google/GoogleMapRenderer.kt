package com.polynasia.shotpin.map.google

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.polynasia.shotpin.R
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import com.polynasia.shotpin.map.MapCamera
import com.polynasia.shotpin.map.MapMarker
import com.polynasia.shotpin.map.MapRenderer
import com.polynasia.shotpin.map.markerHue

object GoogleMapRenderer : MapRenderer {
    @Composable
    override fun Map(
        markers: List<MapMarker>,
        camera: MapCamera?,
        showMyLocation: Boolean,
        darkStyle: Boolean,
        onMarkerClick: (Long) -> Unit,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        val style = remember(darkStyle) {
            if (darkStyle) MapStyleOptions.loadRawResourceStyle(context, R.raw.map_style_dark) else null
        }
        val cameraState = rememberCameraPositionState()
        // Saved with the camera position: returning to the map must not replay an old move
        // over where the user had panned to.
        var appliedRequest by rememberSaveable { mutableStateOf<Long?>(null) }
        LaunchedEffect(camera) {
            camera ?: return@LaunchedEffect
            if (camera.requestId == appliedRequest) return@LaunchedEffect
            appliedRequest = camera.requestId
            cameraState.animate(
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(camera.target.latitude, camera.target.longitude),
                    camera.zoom,
                ),
            )
        }
        GoogleMap(
            modifier = modifier,
            cameraPositionState = cameraState,
            properties = MapProperties(
                isMyLocationEnabled = showMyLocation,
                mapStyleOptions = style,
            ),
            // The app has its own "my location" button that also re-centers the camera.
            uiSettings = MapUiSettings(myLocationButtonEnabled = false, zoomControlsEnabled = false),
        ) {
            markers.forEach { marker ->
                key(marker.id) {
                    Marker(
                        state = rememberUpdatedMarkerState(
                            position = LatLng(marker.position.latitude, marker.position.longitude),
                        ),
                        title = marker.title,
                        icon = BitmapDescriptorFactory.defaultMarker(markerHue(marker.colorArgb)),
                        onClick = {
                            onMarkerClick(marker.id)
                            // Consumed: the app opens the spot instead of the info window.
                            true
                        },
                    )
                }
            }
        }
    }
}

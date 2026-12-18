package com.polynasia.shotpin.ui.map

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.polynasia.shotpin.BuildConfig
import com.polynasia.shotpin.R
import com.polynasia.shotpin.map.MapRenderer
import com.polynasia.shotpin.map.MapViewType
import com.polynasia.shotpin.ui.common.CollectWhenResumed
import com.polynasia.shotpin.ui.common.ShowResultsIn
import com.polynasia.shotpin.ui.common.isPermanentlyDenied
import com.polynasia.shotpin.ui.common.openAppSettings
import com.polynasia.shotpin.ui.common.openLocationSettings
import kotlinx.coroutines.launch
import com.polynasia.shotpin.ui.filter.CategoryFilter
import com.polynasia.shotpin.ui.filter.CategoryFilterRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    mapRenderer: MapRenderer,
    onShowList: () -> Unit,
    onShowSettings: () -> Unit,
    onOpenSpot: (Long) -> Unit,
    /** After "Pin": the new spot, with the GPS accuracy if it was too vague to trust. */
    onOpenPinnedSpot: (Long, Int?) -> Unit,
    viewModel: MapViewModel = viewModel(factory = MapViewModel.Factory),
) {
    val markers by viewModel.markers.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val camera by viewModel.camera.collectAsStateWithLifecycle()
    val label by viewModel.label.collectAsStateWithLifecycle()
    val following by viewModel.following.collectAsStateWithLifecycle()
    val centerDistance by viewModel.centerDistance.collectAsStateWithLifecycle()
    val bearing by viewModel.bearing.collectAsStateWithLifecycle()
    val viewType by viewModel.viewType.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val noDescription = stringResource(R.string.label_no_description)
    val editHint = stringResource(R.string.hint_tap_to_edit)
    val labeledMarkers = remember(markers, noDescription, editHint) {
        markers.map { it.copy(title = it.title.ifBlank { noDescription }, snippet = editHint) }
    }
    val snackbar = remember { SnackbarHostState() }
    ShowResultsIn(snackbar)
    var hasPermission by remember { mutableStateOf(viewModel.hasLocationPermission()) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    var lastFollowing by remember { mutableStateOf(following) }
    LaunchedEffect(following) {
        if (following == lastFollowing) return@LaunchedEffect // first composition, back to the map
        lastFollowing = following
        // The first start of following after the app opens is expected; no buzz for it.
        // Kept in the ViewModel: this composition is rebuilt after each trip to the editor.
        if (following && !viewModel.followedBefore) {
            viewModel.followedBefore = true
            return@LaunchedEffect
        }
        haptics.performHapticFeedback(if (following) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(hasPermission) {
        // Location updates only while the map is visible, to spare the battery.
        if (hasPermission) lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.followLocation() }
    }

    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val deniedText = stringResource(R.string.msg_location_denied)
    val preciseDeniedText = stringResource(R.string.msg_precise_location_denied)
    val settingsText = stringResource(R.string.action_settings)
    // Shown without suspending the caller: event handlers must stay free for navigation.
    // Hints with an action time out (Long) instead of staying until dismissed, and the same
    // hint is not queued again while it shows, so repeated taps do not stack stale hints.
    val showHint: (String, String, () -> Unit) -> Unit = { text, actionLabel, onAction ->
        if (snackbar.currentSnackbarData?.visuals?.message != text) {
            scope.launch {
                val action = snackbar.showSnackbar(
                    text,
                    actionLabel,
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                )
                if (action == SnackbarResult.ActionPerformed) onAction()
            }
        }
    }
    val showSettingsHint: (String, () -> Unit) -> Unit = { text, open -> showHint(text, settingsText, open) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val wasGranted = hasPermission
        hasPermission = result.values.any { it }
        if (hasPermission) {
            // Only a new grant centers: "Allow" for precise must not move the map away from
            // where the user is picking when they keep approximate.
            if (!wasGranted) viewModel.onLocationGranted()
            if (result[Manifest.permission.ACCESS_FINE_LOCATION] == false &&
                !viewModel.hasPreciseLocationPermission() &&
                isPermanentlyDenied(activity, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
            ) {
                // Android no longer offers "precise" in the dialog; only the settings can.
                showSettingsHint(preciseDeniedText) { openAppSettings(context) }
            }
        } else if (isPermanentlyDenied(activity, LOCATION_PERMISSIONS)) {
            // Android no longer shows the dialog; without this the buttons would do nothing.
            showSettingsHint(deniedText) { openAppSettings(context) }
        }
    }
    val requestPermission = { permissionLauncher.launch(LOCATION_PERMISSIONS) }

    // Picks up a permission granted in the system settings while the app was in background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val granted = viewModel.hasLocationPermission()
        if (granted && !hasPermission) viewModel.centerOnStart()
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (hasPermission) {
            viewModel.centerOnStart()
        } else if (!askedOnce) {
            askedOnce = true
            requestPermission()
        }
    }

    val noLocationText = stringResource(R.string.msg_no_location)
    val locationOffText = stringResource(R.string.msg_location_off)
    val approximateText = stringResource(R.string.msg_approximate_location)
    val turnOnText = stringResource(R.string.action_turn_on)
    val allowText = stringResource(R.string.action_allow)
    CollectWhenResumed(viewModel.eventFlow) { event ->
        // Snackbars are launched, not awaited: awaiting one would hold back a later PinSaved.
        when (event) {
            is MapViewModel.Event.PinSaved -> onOpenPinnedSpot(event.spotId, event.weakAccuracyMeters)
            MapViewModel.Event.NoLocation -> scope.launch { snackbar.showSnackbar(noLocationText) }
            // "Pin" before a place was chosen pins at a fix, which needs the permission.
            MapViewModel.Event.NoPermission -> requestPermission()
            MapViewModel.Event.LocationOff -> showHint(locationOffText, turnOnText) { openLocationSettings(context) }
            // Android 12+ answers the request with the "upgrade to precise" dialog.
            MapViewModel.Event.ApproximateOnly -> showHint(approximateText, allowText) { requestPermission() }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onShowList) {
                        Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.action_show_list))
                    }
                    IconButton(onClick = onShowSettings) {
                        Icon(Icons.Filled.Settings, stringResource(R.string.title_settings))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // On top: the column grows upwards, so the other buttons keep their places when
                // this one comes and goes (no mis-taps right after "north up").
                if (isRotated(bearing)) {
                    SmallFloatingActionButton(onClick = viewModel::northUp) {
                        NorthNeedle(bearing, stringResource(R.string.action_north_up))
                    }
                }
                SmallFloatingActionButton(onClick = viewModel::cycleViewType) {
                    Icon(Icons.Filled.Layers, stringResource(viewTypeAction(viewType.next())))
                }
                SmallFloatingActionButton(onClick = viewModel::zoomIn) {
                    Icon(Icons.Filled.Add, stringResource(R.string.action_zoom_in))
                }
                SmallFloatingActionButton(onClick = viewModel::zoomOut) {
                    Icon(Icons.Filled.Remove, stringResource(R.string.action_zoom_out))
                }
                SmallFloatingActionButton(
                    onClick = { if (hasPermission) viewModel.centerOnMyLocation() else requestPermission() },
                    modifier = Modifier.padding(top = 16.dp),
                ) {
                    // Filled while the map follows (then "Pin" saves a fresh fix), like Google Maps.
                    Icon(
                        if (following) Icons.Filled.MyLocation else Icons.Filled.LocationSearching,
                        stringResource(R.string.action_my_location),
                    )
                }
                ExtendedFloatingActionButton(
                    onClick = viewModel::pin,
                    icon = {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.AddLocationAlt, contentDescription = null)
                        }
                    },
                    text = {
                        Text(stringResource(R.string.action_pin))
                    },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            mapRenderer.Map(
                markers = labeledMarkers,
                camera = camera,
                initialView = viewModel.initialView,
                viewType = viewType,
                showMyLocation = hasPermission,
                darkStyle = true,
                label = label,
                onMapLongClick = viewModel::onMapLongClick,
                onMarkerLabelClick = onOpenSpot,
                onCameraGestureStart = viewModel::onCameraGestureStart,
                onMarkerClick = viewModel::onMarkerClick,
                onCameraIdle = viewModel::onCameraIdle,
                onBearingChanged = viewModel::onBearingChanged,
                modifier = Modifier.fillMaxSize(),
            )
            Crosshair(Modifier.align(Alignment.Center))
            centerDistance?.let { meters ->
                Surface(
                    // Just below the crosshair (48 dp tall), clear of its arms.
                    modifier = Modifier.align(Alignment.Center).offset(y = 38.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                ) {
                    Text(
                        formatDistance(meters),
                        Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Column(Modifier.fillMaxWidth()) {
                CategoryFilterRow(
                    categories = categories,
                    selected = selection,
                    onToggle = viewModel::toggleFilter,
                    onClear = viewModel::clearFilter,
                    uncategorizedColor = CategoryFilter.UNCATEGORIZED_COLOR,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                if (!BuildConfig.HAS_MAPS_API_KEY) {
                    Banner(text = stringResource(R.string.msg_no_maps_key))
                }
                if (!hasPermission) {
                    Banner(
                        text = stringResource(R.string.msg_location_permission),
                        action = stringResource(R.string.action_grant_permission),
                        onAction = requestPermission,
                    )
                }
            }
        }
    }
}

/** Describes what the layer button switches to. */
private fun viewTypeAction(next: MapViewType): Int = when (next) {
    MapViewType.ROAD -> R.string.action_show_road_map
    MapViewType.SATELLITE -> R.string.action_show_satellite
    MapViewType.HYBRID -> R.string.action_show_hybrid
}

private val LOCATION_PERMISSIONS =
    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/**
 * Marks the map center, which "Pin" saves unless the map follows the user. A fixed red, not
 * the theme accent: an accent such as green vanishes on fields and forests. Draws only, so
 * the map keeps all gestures.
 */
@Composable
private fun Crosshair(modifier: Modifier = Modifier) {
    Canvas(modifier.size(48.dp)) {
        val c = center
        val gap = 6.dp.toPx()
        val arm = 20.dp.toPx()
        listOf(Offset(1f, 0f), Offset(-1f, 0f), Offset(0f, 1f), Offset(0f, -1f)).forEach { d ->
            drawLine(CROSSHAIR, c + d * gap, c + d * arm, strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
        }
        drawCircle(CROSSHAIR, radius = 2.dp.toPx(), center = c)
    }
}

private val CROSSHAIR = Color(0xFFFF1744)

/** Below half a degree off north the map counts as north up (no button). */
internal fun isRotated(bearing: Float): Boolean {
    val off = ((bearing % 360f) + 360f) % 360f
    return off > 0.5f && off < 359.5f
}

/**
 * Compass needle turned against the map's rotation, so its red tip points to north on the
 * map, like the system compass it replaces.
 */
@Composable
private fun NorthNeedle(bearing: Float, contentDescription: String) {
    val tail = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        Modifier
            .size(24.dp)
            .rotate(-bearing)
            .semantics { this.contentDescription = contentDescription },
    ) {
        val cx = size.width / 2
        val cy = size.height / 2
        val half = size.width * 0.22f
        val tip = Path().apply {
            moveTo(cx, 0f)
            lineTo(cx + half, cy)
            lineTo(cx - half, cy)
            close()
        }
        val back = Path().apply {
            moveTo(cx, size.height)
            lineTo(cx + half, cy)
            lineTo(cx - half, cy)
            close()
        }
        drawPath(tip, NEEDLE_NORTH)
        drawPath(back, tail)
    }
}

private val NEEDLE_NORTH = Color(0xFFE53935)

@Composable
private fun Banner(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (action != null) {
                // Default primary text would fall below 4.5:1 on the tonal fill for red accents.
                TextButton(
                    onClick = onAction,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    modifier = Modifier.align(Alignment.End),
                ) { Text(action) }
            }
        }
    }
}

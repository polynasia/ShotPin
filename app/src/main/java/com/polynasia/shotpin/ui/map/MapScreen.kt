package com.polynasia.shotpin.ui.map

import android.Manifest
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AddLocationAlt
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.polynasia.shotpin.BuildConfig
import com.polynasia.shotpin.R
import com.polynasia.shotpin.map.MapRenderer
import com.polynasia.shotpin.ui.common.CollectWhenResumed
import com.polynasia.shotpin.ui.common.isPermanentlyDenied
import com.polynasia.shotpin.ui.common.openAppSettings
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
    viewModel: MapViewModel = viewModel(factory = MapViewModel.Factory),
) {
    val markers by viewModel.markers.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val camera by viewModel.camera.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var hasPermission by remember { mutableStateOf(viewModel.hasLocationPermission()) }
    var askedOnce by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val deniedText = stringResource(R.string.msg_location_denied)
    val settingsText = stringResource(R.string.action_settings)
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        hasPermission = result.values.any { it }
        if (hasPermission) {
            viewModel.centerOnMyLocation()
        } else if (isPermanentlyDenied(activity, LOCATION_PERMISSIONS)) {
            // Android no longer shows the dialog; without this the buttons would do nothing.
            scope.launch {
                val action = snackbar.showSnackbar(deniedText, settingsText, withDismissAction = true)
                if (action == SnackbarResult.ActionPerformed) openAppSettings(context)
            }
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
    CollectWhenResumed(viewModel.eventFlow) { event ->
        when (event) {
            is MapViewModel.Event.PinSaved -> onOpenSpot(event.spotId)
            MapViewModel.Event.NoLocation -> snackbar.showSnackbar(noLocationText)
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
            Column(horizontalAlignment = Alignment.End) {
                SmallFloatingActionButton(
                    onClick = { if (hasPermission) viewModel.centerOnMyLocation() else requestPermission() },
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    Icon(Icons.Filled.MyLocation, stringResource(R.string.action_my_location))
                }
                ExtendedFloatingActionButton(
                    onClick = { if (hasPermission) viewModel.pinHere() else requestPermission() },
                    icon = {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.AddLocationAlt, contentDescription = null)
                        }
                    },
                    text = { Text(stringResource(R.string.action_pin_here)) },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            mapRenderer.Map(
                markers = markers,
                camera = camera,
                showMyLocation = hasPermission,
                darkStyle = true,
                onMarkerClick = onOpenSpot,
                modifier = Modifier.fillMaxSize(),
            )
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

private val LOCATION_PERMISSIONS =
    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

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

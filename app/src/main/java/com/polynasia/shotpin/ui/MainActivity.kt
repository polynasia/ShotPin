package com.polynasia.shotpin.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polynasia.shotpin.ui.settings.SettingsScreen
import com.polynasia.shotpin.ui.theme.AccentPalette
import android.content.res.Resources
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import com.polynasia.shotpin.R
import com.polynasia.shotpin.ui.common.CollectWhenResumed
import com.polynasia.shotpin.ui.common.LocalResultHost
import com.polynasia.shotpin.ui.common.ResultHost
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.ui.categories.CategoriesScreen
import com.polynasia.shotpin.ui.list.SpotListScreen
import com.polynasia.shotpin.ui.map.MapScreen
import com.polynasia.shotpin.ui.spot.SpotEditorScreen
import com.polynasia.shotpin.ui.spot.SpotEditorViewModel
import com.polynasia.shotpin.ui.theme.ShotPinTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark only: light system-bar icons regardless of the system's light/dark setting.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val container = (application as ShotPinApp).container
        val mapRenderer = container.mapRenderer
        setContent {
            val accentKey by container.settings.accentKey.collectAsStateWithLifecycle()
            val choice = AccentPalette.resolve(accentKey, Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            ShotPinTheme(choice) {
                val navController = rememberNavController()
                val resultSnackbar = remember { SnackbarHostState() }
                val resultHost = remember { ResultHost() }
                val resources = LocalResources.current
                val results = remember { container.backgroundResults.receiveAsFlow() }
                val resultScope = rememberCoroutineScope()
                CollectWhenResumed(results) { result ->
                    // Launched, not awaited: a screen host leaves composition with its screen,
                    // and a snackbar still showing there would never finish and block results.
                    val host = resultHost.screenHost ?: resultSnackbar
                    resultScope.launch { host.showSnackbar(resultMessage(resources, result)) }
                }
                CompositionLocalProvider(LocalResultHost provides resultHost) {
                Box(Modifier.fillMaxSize()) {
                    // On pop the leaving screen is drawn above the one returned to while it
                    // animates out, and its Scaffold swallows every tap meant for the screen
                    // below. So back switches instantly; forward keeps a short fade (the new
                    // screen is on top there and gets the taps).
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_MAP,
                        enterTransition = { fadeIn(tween(FORWARD_FADE_MS)) },
                        exitTransition = { fadeOut(tween(FORWARD_FADE_MS)) },
                        popEnterTransition = { EnterTransition.None },
                        popExitTransition = { ExitTransition.None },
                        // The system back gesture (predictive back) has its own pop animation.
                        predictivePopEnterTransition = { _ -> EnterTransition.None },
                        predictivePopExitTransition = { _ -> ExitTransition.None },
                    ) {
                        // Screens stay tappable while they animate out. Navigating only from the
                        // top entry stops double taps from popping the start destination (blank
                        // app) or stacking two editors for one spot (stale text overwrites newer).
                        // Not a RESUMED check: an entry only becomes RESUMED after its enter
                        // animation, so taps right after opening a screen were dropped.
                        fun NavBackStackEntry.isTop() = navController.currentBackStackEntry == this
                        fun NavBackStackEntry.navigate(route: String) {
                            if (isTop()) navController.navigate(route)
                        }
                        fun NavBackStackEntry.back() {
                            if (isTop()) navController.popBackStack()
                        }
                        composable(ROUTE_MAP) { entry ->
                            MapScreen(
                                mapRenderer = mapRenderer,
                                onShowList = { entry.navigate(ROUTE_LIST) },
                                onShowSettings = { entry.navigate(ROUTE_SETTINGS) },
                                onOpenSpot = { id -> entry.navigate("$ROUTE_SPOT/$id") },
                                // The hint travels with the navigation: a snackbar sent now would
                                // land on the map, which is still on screen, and go away with it.
                                onOpenPinnedSpot = { id, weakGps ->
                                    entry.navigate(
                                        "$ROUTE_SPOT/$id" + (weakGps?.let { "?${SpotEditorViewModel.ARG_WEAK_GPS}=$it" } ?: ""),
                                    )
                                },
                            )
                        }
                        composable(ROUTE_LIST) { entry ->
                            SpotListScreen(
                                onBack = { entry.back() },
                                onOpenSpot = { id -> entry.navigate("$ROUTE_SPOT/$id") },
                                onShowOnMap = { id ->
                                    // The map is below the list; it picks the request up on return.
                                    if (entry.isTop()) {
                                        container.mapFocus.show(id)
                                        entry.back()
                                    }
                                },
                                onManageCategories = { entry.navigate(ROUTE_CATEGORIES) },
                            )
                        }
                        composable(ROUTE_CATEGORIES) { entry ->
                            CategoriesScreen(onBack = { entry.back() })
                        }
                        composable(ROUTE_SETTINGS) { entry ->
                            SettingsScreen(settings = container.settings, onBack = { entry.back() })
                        }
                        composable(
                            "$ROUTE_SPOT/{${SpotEditorViewModel.ARG_SPOT_ID}}" +
                                "?${SpotEditorViewModel.ARG_WEAK_GPS}={${SpotEditorViewModel.ARG_WEAK_GPS}}",
                            arguments = listOf(
                                navArgument(SpotEditorViewModel.ARG_SPOT_ID) { type = NavType.LongType },
                                navArgument(SpotEditorViewModel.ARG_WEAK_GPS) {
                                    type = NavType.IntType
                                    defaultValue = -1
                                },
                            ),
                        ) { entry ->
                            SpotEditorScreen(onBack = { entry.back() })
                        }
                    }
                    // Only while resumed: with the camera open on top, the editor that started
                    // it must stay on top to receive the photo.
                    val openSpotRequests = remember { container.openSpotRequests.receiveAsFlow() }
                    CollectWhenResumed(openSpotRequests) { id -> navController.navigate("$ROUTE_SPOT/$id") }
                    // Fallback for results on screens without their own snackbar host.
                    SnackbarHost(
                        resultSnackbar,
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp),
                    )
                }
                }
            }
        }
    }

    private fun resultMessage(resources: Resources, result: BackgroundResult): String = when (result) {
        is BackgroundResult.Exported -> resources.getQuantityString(R.plurals.msg_exported, result.count, result.count)
        BackgroundResult.ExportFailed -> resources.getString(R.string.msg_export_failed)
        BackgroundResult.BackupWritten -> resources.getString(R.string.msg_backup_written)
        BackgroundResult.BackupFailed -> resources.getString(R.string.msg_backup_failed)
        is BackgroundResult.Restored -> resources.getString(
            R.string.msg_restored,
            result.result.spotsAdded,
            result.result.photosAdded,
            result.result.spotsSkipped,
        )
        BackgroundResult.RestoreNotABackup -> resources.getString(R.string.msg_not_a_backup)
        BackgroundResult.RestoreFailed -> resources.getString(R.string.msg_restore_failed)
        BackgroundResult.PhotosFailed -> resources.getString(R.string.msg_photos_failed)
    }

    override fun onStart() {
        super.onStart()
        (application as ShotPinApp).container.startAddressLookup()
    }

    companion object {
        /**
         * Opens the app with the editor for [spotId] on top. The app's task is brought up as
         * the launcher does it, unchanged: clearing it would close a camera opened from the
         * editor and lose its photo. The editor opens once the app is in front again.
         */
        fun openSpot(context: Context, spotId: Long) {
            (context.applicationContext as ShotPinApp).container.openSpotRequests.trySend(spotId)
            context.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClass(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }

        private const val ROUTE_MAP = "map"
        private const val ROUTE_LIST = "list"
        private const val ROUTE_SPOT = "spot"
        private const val ROUTE_CATEGORIES = "categories"
        private const val ROUTE_SETTINGS = "settings"
        private const val FORWARD_FADE_MS = 150
    }
}

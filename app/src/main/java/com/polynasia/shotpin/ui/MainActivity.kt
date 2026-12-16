package com.polynasia.shotpin.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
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
        enableEdgeToEdge()
        val mapRenderer = (application as ShotPinApp).container.mapRenderer
        setContent {
            ShotPinTheme {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = ROUTE_MAP) {
                    // Screens stay tappable while they animate out. Navigating only from the
                    // resumed entry stops double taps from popping the start destination (blank
                    // app) or stacking two editors for one spot (stale text overwrites newer).
                    fun NavBackStackEntry.navigate(route: String) {
                        if (lifecycle.currentState == Lifecycle.State.RESUMED) navController.navigate(route)
                    }
                    fun NavBackStackEntry.back() {
                        if (lifecycle.currentState == Lifecycle.State.RESUMED) navController.popBackStack()
                    }
                    composable(ROUTE_MAP) { entry ->
                        MapScreen(
                            mapRenderer = mapRenderer,
                            onShowList = { entry.navigate(ROUTE_LIST) },
                            onOpenSpot = { id -> entry.navigate("$ROUTE_SPOT/$id") },
                        )
                    }
                    composable(ROUTE_LIST) { entry ->
                        SpotListScreen(
                            onBack = { entry.back() },
                            onOpenSpot = { id -> entry.navigate("$ROUTE_SPOT/$id") },
                            onManageCategories = { entry.navigate(ROUTE_CATEGORIES) },
                        )
                    }
                    composable(ROUTE_CATEGORIES) { entry ->
                        CategoriesScreen(onBack = { entry.back() })
                    }
                    composable(
                        "$ROUTE_SPOT/{${SpotEditorViewModel.ARG_SPOT_ID}}",
                        arguments = listOf(navArgument(SpotEditorViewModel.ARG_SPOT_ID) { type = NavType.LongType }),
                    ) { entry ->
                        SpotEditorScreen(onBack = { entry.back() })
                    }
                }
            }
        }
    }

    private companion object {
        const val ROUTE_MAP = "map"
        const val ROUTE_LIST = "list"
        const val ROUTE_SPOT = "spot"
        const val ROUTE_CATEGORIES = "categories"
    }
}

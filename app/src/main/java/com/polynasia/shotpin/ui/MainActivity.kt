package com.polynasia.shotpin.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.ui.list.SpotListScreen
import com.polynasia.shotpin.ui.map.MapScreen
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
                    composable(ROUTE_MAP) {
                        MapScreen(
                            mapRenderer = mapRenderer,
                            onShowList = { navController.navigate(ROUTE_LIST) },
                        )
                    }
                    composable(ROUTE_LIST) {
                        SpotListScreen(onBack = { navController.popBackStack() })
                    }
                }
            }
        }
    }

    private companion object {
        const val ROUTE_MAP = "map"
        const val ROUTE_LIST = "list"
    }
}

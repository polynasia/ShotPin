package com.polynasia.shotpin.ui.common

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Where results of work that outlives its screen (export, backup, restore, failed photo
 * imports) are shown: in the snackbar host of the screen on display if it has one, as its
 * Scaffold places it clear of the screen's own buttons; otherwise in MainActivity's
 * fallback host. A fixed app-wide position covered e.g. the map's "My location" button.
 */
class ResultHost {
    var screenHost by mutableStateOf<SnackbarHostState?>(null)
}

val LocalResultHost = staticCompositionLocalOf<ResultHost?> { null }

/** Makes [host] the target for app-wide results while this screen is shown. */
@Composable
fun ShowResultsIn(host: SnackbarHostState) {
    val results = LocalResultHost.current ?: return
    DisposableEffect(results, host) {
        results.screenHost = host
        onDispose {
            if (results.screenHost === host) results.screenHost = null
            host.currentSnackbarData?.dismiss()
        }
    }
}

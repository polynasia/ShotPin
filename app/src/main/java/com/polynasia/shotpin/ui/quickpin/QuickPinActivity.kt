package com.polynasia.shotpin.ui.quickpin

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polynasia.shotpin.R
import com.polynasia.shotpin.ShotPinApp
import com.polynasia.shotpin.location.PinHere
import com.polynasia.shotpin.ui.MainActivity
import com.polynasia.shotpin.ui.common.isPermanentlyDenied
import com.polynasia.shotpin.ui.common.openAppSettings
import com.polynasia.shotpin.ui.common.openLocationSettings
import com.polynasia.shotpin.ui.theme.AccentPalette
import com.polynasia.shotpin.ui.theme.ShotPinTheme
import kotlinx.coroutines.delay

/**
 * Small window for "pin spot here" from the app shortcut or the Quick Settings tile: saves
 * at the current position without showing the map. Being a visible activity is what gives
 * the app location access here without "allow all the time", so it cannot be closed while
 * the fix is pending (at most about 10 s). It also shows on the lock screen; actions that
 * leave the window ask to unlock first.
 */
class QuickPinActivity : ComponentActivity() {
    private val viewModel: QuickPinViewModel by viewModels { QuickPinViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val settings = (application as ShotPinApp).container.settings
        setContent {
            val accentKey by settings.accentKey.collectAsStateWithLifecycle()
            ShotPinTheme(AccentPalette.resolve(accentKey, Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)) {
                QuickPinWindow(
                    viewModel,
                    editorPending = editorRequested,
                    onOpenEditor = ::openEditor,
                    whenUnlocked = ::whenUnlocked,
                    onClose = ::finish,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as ShotPinApp).container.startAddressLookup()
    }

    /** Compose state: while set (e.g. during unlocking), the window does not close by itself. */
    private var editorRequested by mutableStateOf(false)

    private fun openEditor(spotId: Long) {
        // A double tap would stack two editors for the same spot.
        if (editorRequested) return
        editorRequested = true
        whenUnlocked {
            MainActivity.openSpot(this, spotId)
            finish()
        }
    }

    /**
     * Runs [action] at once, or after the user unlocked: other screens (editor, settings,
     * permission dialog) would otherwise open hidden behind the lock screen.
     */
    private fun whenUnlocked(action: () -> Unit) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) {
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = action()

                    override fun onDismissCancelled() {
                        editorRequested = false
                    }

                    override fun onDismissError() {
                        editorRequested = false
                    }
                },
            )
        } else {
            action()
        }
    }

    companion object {
        const val ACTION_PIN_HERE = "com.polynasia.shotpin.action.PIN_HERE"

        fun intent(context: Context): Intent =
            Intent(context, QuickPinActivity::class.java).setAction(ACTION_PIN_HERE)
    }
}

@Composable
private fun QuickPinWindow(
    viewModel: QuickPinViewModel,
    editorPending: Boolean,
    onOpenEditor: (Long) -> Unit,
    whenUnlocked: (() -> Unit) -> Unit,
    onClose: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity

    // After a denied request Android may stop showing the dialog; then only the settings help.
    var askedPermission by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        askedPermission = true
        viewModel.retry()
    }
    // Back from the system settings (location switch, app permissions): try again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val failed = viewModel.state.value as? QuickPinViewModel.State.Failed
        if (failed != null && failed.reason != PinHere.Result.NoLocation) viewModel.retry()
    }

    val current = state
    // Location access ends with the window, so the pending fix would be lost.
    val saving = current == QuickPinViewModel.State.Saving
    BackHandler(enabled = saving) {}
    // Not while the editor is being opened (unlocking takes time); a cancelled unlock clears
    // the request, and the window closes by itself again.
    if (current is QuickPinViewModel.State.Saved && !editorPending) {
        LaunchedEffect(current) {
            delay(AUTO_CLOSE_MILLIS)
            onClose()
        }
    }

    // Tapping beside the card closes the window once the save has ended either way.
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !saving,
                onClick = onClose,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            Modifier
                .padding(24.dp)
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                // Swallows taps so they do not reach the close handler behind the card.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (current) {
                    QuickPinViewModel.State.Saving -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.quick_pin_saving), style = MaterialTheme.typography.bodyLarge)
                    }
                    is QuickPinViewModel.State.Saved -> {
                        Text(stringResource(R.string.quick_pin_saved), style = MaterialTheme.typography.titleMedium)
                        current.weakAccuracyMeters?.let {
                            Text(stringResource(R.string.msg_weak_gps, it), style = MaterialTheme.typography.bodyMedium)
                        }
                        Buttons(
                            primary = stringResource(R.string.quick_pin_add_description),
                            onPrimary = { onOpenEditor(current.spotId) },
                            secondary = stringResource(R.string.quick_pin_done),
                            onSecondary = onClose,
                        )
                    }
                    is QuickPinViewModel.State.Failed -> {
                        val needsSettings = askedPermission &&
                            isPermanentlyDenied(activity, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
                        val (message, action, onAction) = when (current.reason) {
                            PinHere.Result.NoPermission, PinHere.Result.ApproximateOnly -> Triple(
                                stringResource(
                                    if (current.reason == PinHere.Result.NoPermission) {
                                        R.string.quick_pin_no_permission
                                    } else {
                                        R.string.msg_approximate_location
                                    },
                                ),
                                stringResource(if (needsSettings) R.string.action_settings else R.string.action_allow),
                                {
                                    whenUnlocked {
                                        if (needsSettings) {
                                            openAppSettings(context)
                                        } else {
                                            permission.launch(LOCATION_PERMISSIONS)
                                        }
                                    }
                                },
                            )
                            PinHere.Result.LocationOff -> Triple(
                                stringResource(R.string.msg_location_off),
                                stringResource(R.string.action_turn_on),
                                { whenUnlocked { openLocationSettings(context) } },
                            )
                            else -> Triple(
                                stringResource(R.string.msg_no_location),
                                stringResource(R.string.quick_pin_retry),
                                { viewModel.retry() },
                            )
                        }
                        Text(message, style = MaterialTheme.typography.bodyLarge)
                        Buttons(
                            primary = action,
                            onPrimary = onAction,
                            secondary = stringResource(R.string.quick_pin_close),
                            onSecondary = onClose,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Buttons(primary: String, onPrimary: () -> Unit, secondary: String, onSecondary: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onSecondary) { Text(secondary) }
        TextButton(onClick = onPrimary) { Text(primary) }
    }
}

private const val AUTO_CLOSE_MILLIS = 5_000L

private val LOCATION_PERMISSIONS =
    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

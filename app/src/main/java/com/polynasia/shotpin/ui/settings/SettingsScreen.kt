package com.polynasia.shotpin.ui.settings

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polynasia.shotpin.BuildConfig
import com.polynasia.shotpin.R
import com.polynasia.shotpin.data.settings.AppSettings
import com.polynasia.shotpin.ui.theme.AccentChoice
import com.polynasia.shotpin.ui.theme.AccentPalette

/** Settings screen; for now only the accent color. Tapping a tile applies it at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: AppSettings, onBack: () -> Unit) {
    val storedKey by settings.accentKey.collectAsStateWithLifecycle()
    val systemAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // Highlight what is actually in effect, so an unknown stored key shows the default.
    val selectedKey = when (val choice = AccentPalette.resolve(storedKey, systemAvailable)) {
        AccentChoice.System -> AccentPalette.SYSTEM_KEY
        is AccentChoice.Fixed -> choice.def.key
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.label_accent_color), style = MaterialTheme.typography.titleSmall)
            if (systemAvailable) {
                val context = LocalContext.current
                val wallpaperAccent = remember(context) { dynamicDarkColorScheme(context).primary }
                AccentTile(
                    name = stringResource(R.string.accent_system),
                    color = wallpaperAccent,
                    checkColor = remember(context) { dynamicDarkColorScheme(context).onPrimary },
                    selected = selectedKey == AccentPalette.SYSTEM_KEY,
                    onClick = { settings.setAccentKey(AccentPalette.SYSTEM_KEY) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AccentPalette.entries.chunked(COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { def ->
                        AccentTile(
                            name = def.name,
                            color = Color(def.accent),
                            checkColor = Color(def.onAccent),
                            selected = selectedKey == def.key,
                            onClick = { settings.setAccentKey(def.key) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Spacer(Modifier.size(16.dp))
            Text(
                stringResource(R.string.label_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val COLUMNS = 3

@Composable
private fun AccentTile(
    name: String,
    color: Color,
    checkColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = if (selected) BorderStroke(2.dp, color) else null,
        modifier = modifier
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(36.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = checkColor)
            }
            Spacer(Modifier.size(8.dp))
            Text(
                name,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

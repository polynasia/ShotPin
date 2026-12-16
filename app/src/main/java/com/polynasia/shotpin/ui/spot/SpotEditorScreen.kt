package com.polynasia.shotpin.ui.spot

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.polynasia.shotpin.R
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.share.MapsLinks
import com.polynasia.shotpin.voice.rememberSpeechInput
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpotEditorScreen(
    onBack: () -> Unit,
    viewModel: SpotEditorViewModel = viewModel(factory = SpotEditorViewModel.Factory),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val noSpeechText = stringResource(R.string.msg_voice_no_match)
    val voiceErrorText = stringResource(R.string.msg_voice_error)
    val noMapAppText = stringResource(R.string.msg_no_map_app)
    val chooserTitle = stringResource(R.string.share_chooser_title)

    val speech = rememberSpeechInput(
        onResult = viewModel::onDictation,
        onError = { noMatch -> scope.launch { snackbar.showSnackbar(if (noMatch) noSpeechText else voiceErrorText) } },
    )
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) speech.start()
    }

    // Leaving the screen (back, home, process kept) must not lose the last typed characters.
    DisposableEffect(viewModel) {
        onDispose { viewModel.flush() }
    }

    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            when (event) {
                SpotEditorViewModel.Event.Deleted -> onBack()
            }
        }
    }

    LaunchedEffect(state.missing) {
        if (state.missing) onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_spot)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    val position = state.position
                    if (position != null) {
                        IconButton(onClick = {
                            if (!openInMapApp(context, position, state.description)) {
                                scope.launch { snackbar.showSnackbar(noMapAppText) }
                            }
                        }) {
                            Icon(Icons.Filled.Map, stringResource(R.string.action_open_in_maps))
                        }
                        IconButton(onClick = { shareSpot(context, position, state.description, chooserTitle) }) {
                            Icon(Icons.Filled.Share, stringResource(R.string.action_share))
                        }
                    }
                    IconButton(onClick = { confirmDelete = true }, enabled = state.loaded && !state.missing) {
                        Icon(Icons.Filled.Delete, stringResource(R.string.action_delete))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!state.loaded) {
            Box(Modifier.padding(padding).fillMaxSize())
            return@Scaffold
        }
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.position?.let { position ->
                Text(
                    String.format(LocalConfiguration.current.locales[0], "%.5f, %.5f", position.latitude, position.longitude) +
                        " · " + DateUtils.getRelativeTimeSpanString(state.createdAt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedTextField(
                value = state.description,
                onValueChange = viewModel::onDescriptionChange,
                label = { Text(stringResource(R.string.label_description)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (speech.available) {
                        IconButton(onClick = {
                            when {
                                speech.listening -> speech.stop()
                                hasMicPermission(context) -> speech.start()
                                else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }) {
                            if (speech.listening) {
                                Icon(Icons.Filled.Stop, stringResource(R.string.action_stop_dictation))
                            } else {
                                Icon(Icons.Filled.Mic, stringResource(R.string.action_dictate))
                            }
                        }
                    }
                },
                supportingText = if (speech.listening) {
                    { Text(stringResource(R.string.msg_listening)) }
                } else {
                    null
                },
            )

            Text(stringResource(R.string.label_category), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.categoryId == null,
                    onClick = { viewModel.onCategorySelected(null) },
                    label = { Text(stringResource(R.string.label_uncategorized)) },
                )
                categories.forEach { category ->
                    FilterChip(
                        selected = state.categoryId == category.id,
                        onClick = { viewModel.onCategorySelected(category.id) },
                        label = { Text(category.name) },
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.title_delete_spot)) },
            text = { Text(stringResource(R.string.msg_delete_spot)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

private fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private fun openInMapApp(context: Context, position: GeoPoint, label: String): Boolean =
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, MapsLinks.geoUri(position, label).toUri()))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

fun shareSpot(context: Context, position: GeoPoint, description: String, chooserTitle: String) {
    val text = listOf(description.trim(), MapsLinks.googleMapsUrl(position)).filter { it.isNotEmpty() }
        .joinToString("\n")
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, chooserTitle))
}

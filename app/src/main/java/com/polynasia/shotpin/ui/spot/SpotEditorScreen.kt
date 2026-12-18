package com.polynasia.shotpin.ui.spot

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.polynasia.shotpin.location.compassPoint
import com.polynasia.shotpin.location.COMPASS_POINTS
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.polynasia.shotpin.R
import com.polynasia.shotpin.data.db.PhotoEntity
import com.polynasia.shotpin.ui.theme.FixedCursorColor
import com.polynasia.shotpin.model.GeoPoint
import com.polynasia.shotpin.share.MapsLinks
import com.polynasia.shotpin.ui.common.CollectWhenResumed
import com.polynasia.shotpin.ui.common.ShowResultsIn
import com.polynasia.shotpin.ui.common.isPermanentlyDenied
import com.polynasia.shotpin.ui.common.openAppSettings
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
    ShowResultsIn(snackbar)
    val scope = rememberCoroutineScope()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val noSpeechText = stringResource(R.string.msg_voice_no_match)
    val voiceErrorText = stringResource(R.string.msg_voice_error)
    val noMapAppText = stringResource(R.string.msg_no_map_app)
    val chooserTitle = stringResource(R.string.share_chooser_title)
    val noCameraText = stringResource(R.string.msg_no_camera_app)
    val noCompassText = stringResource(R.string.msg_no_compass_reading)
    val resources = LocalResources.current
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    val address by viewModel.address.collectAsStateWithLifecycle()
    // Saved by id: rotating to see a landscape photo larger must not close the viewer.
    var viewedPhotoId by rememberSaveable { mutableStateOf<Long?>(null) }
    val viewedPhoto = viewedPhotoId?.let { id -> photos.find { it.id == id } }

    // Saveable: the camera may run long enough for the system to recreate this screen.
    var pendingCameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        pendingCameraFile?.let { viewModel.onCameraResult(it, success) }
        pendingCameraFile = null
    }
    val pickPhotos = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_PICKED_PHOTOS),
    ) { uris -> viewModel.importPhotos(uris) }

    // The fields own text and cursor; the ViewModel gets every text change for saving.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var notesField by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var fieldInitialized by rememberSaveable { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    var notesFocused by remember { mutableStateOf(false) }
    LaunchedEffect(state.loaded) {
        if (state.loaded && !fieldInitialized) {
            field = TextFieldValue(state.description, TextRange(state.description.length))
            notesField = TextFieldValue(state.notes, TextRange(state.notes.length))
            fieldInitialized = true
        }
    }
    // Each field has its own mic; the result goes to the field whose mic started it.
    var dictateIntoNotes by rememberSaveable { mutableStateOf(false) }
    val speech = rememberSpeechInput(
        onResult = { dictated ->
            val target = if (dictateIntoNotes) notesField else field
            val insertion = DescriptionText.insert(
                current = target.text,
                selectionStart = target.selection.start,
                selectionEnd = target.selection.end,
                dictated = dictated,
                atCursor = if (dictateIntoNotes) notesFocused else fieldFocused,
            )
            val updated = TextFieldValue(insertion.text, TextRange(insertion.cursor))
            if (dictateIntoNotes) {
                notesField = updated
                viewModel.onNotesCommitted(insertion.text)
            } else {
                field = updated
                viewModel.onDescriptionCommitted(insertion.text)
            }
        },
        onError = { noMatch -> scope.launch { snackbar.showSnackbar(if (noMatch) noSpeechText else voiceErrorText) } },
    )
    val activity = LocalActivity.current
    val micDeniedText = stringResource(R.string.msg_microphone_denied)
    val settingsText = stringResource(R.string.action_settings)
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            speech.start()
        } else if (isPermanentlyDenied(activity, arrayOf(Manifest.permission.RECORD_AUDIO))) {
            scope.launch {
                val action = snackbar.showSnackbar(micDeniedText, settingsText, withDismissAction = true)
                if (action == SnackbarResult.ActionPerformed) openAppSettings(context)
            }
        }
    }

    // Leaving the screen (back, home, process kept) must not lose the last typed characters.
    DisposableEffect(viewModel) {
        onDispose { viewModel.flush() }
    }

    CollectWhenResumed(viewModel.eventFlow) { event ->
        when (event) {
            SpotEditorViewModel.Event.Deleted -> onBack()
            SpotEditorViewModel.Event.NoCompassReading -> scope.launch { snackbar.showSnackbar(noCompassText) }
            is SpotEditorViewModel.Event.WeakGps ->
                scope.launch { snackbar.showSnackbar(resources.getString(R.string.msg_weak_gps, event.accuracyMeters)) }
        }
    }

    // The spot can turn out missing before the screen is RESUMED (enter animation, app in
    // the background); leave only once it is resumed.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(state.missing, lifecycleOwner) {
        if (state.missing) lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { onBack() }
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
                        IconButton(onClick = { shareSpot(context, position, state.description, state.notes, address, chooserTitle) }) {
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

            val toggleDictation = { intoNotes: Boolean ->
                when {
                    speech.listening -> speech.stop()
                    else -> {
                        dictateIntoNotes = intoNotes
                        if (hasMicPermission(context)) {
                            speech.start()
                        } else {
                            micPermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                }
            }
            DictationTextField(
                value = field,
                onValueChange = { value ->
                    val textChanged = value.text != field.text
                    field = value
                    if (textChanged) viewModel.onDescriptionChange(value.text)
                },
                label = stringResource(R.string.label_description),
                onFocusChange = { fieldFocused = it },
                dictationAvailable = speech.available,
                listening = speech.listening && !dictateIntoNotes,
                onDictate = { toggleDictation(false) },
            )
            DictationTextField(
                value = notesField,
                onValueChange = { value ->
                    val textChanged = value.text != notesField.text
                    notesField = value
                    if (textChanged) viewModel.onNotesChange(value.text)
                },
                label = stringResource(R.string.label_notes),
                onFocusChange = { notesFocused = it },
                dictationAvailable = speech.available,
                listening = speech.listening && dictateIntoNotes,
                onDictate = { toggleDictation(true) },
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

            // Filled in by the address lookup, possibly only once the device is online.
            address?.takeIf { it.isNotBlank() }?.let { text ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        Icons.Filled.Place,
                        contentDescription = stringResource(R.string.label_address),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SelectionContainer {
                        Text(text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            state.accuracyMeters?.let { accuracy ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.GpsFixed, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        stringResource(R.string.label_gps_accuracy, accuracy.roundToInt()),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            DirectionSection(
                headingDegrees = state.headingDegrees,
                hasCompass = viewModel.hasCompass,
                measuring = state.measuring,
                onPick = viewModel::onDirectionPicked,
                onMeasure = viewModel::measureDirection,
            )

            Text(stringResource(R.string.label_photos), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    // A second tap while the camera starts would replace the pending file name
                    // and orphan the first photo.
                    if (pendingCameraFile != null) return@OutlinedButton
                    val (fileName, uri) = viewModel.newCameraTarget()
                    pendingCameraFile = fileName
                    try {
                        takePicture.launch(uri)
                    } catch (_: ActivityNotFoundException) {
                        pendingCameraFile = null
                        viewModel.onCameraResult(fileName, success = false)
                        scope.launch { snackbar.showSnackbar(noCameraText) }
                    }
                }) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_take_photo))
                }
                OutlinedButton(onClick = {
                    pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_pick_photos))
                }
            }
            if (photos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(photos, key = { it.id }) { photo ->
                        AsyncImage(
                            model = viewModel.photoFile(photo),
                            contentDescription = stringResource(R.string.label_photo),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(96.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable { viewedPhotoId = photo.id },
                        )
                    }
                }
            }
        }
    }

    viewedPhoto?.let { photo ->
        PhotoViewer(
            photos = photos,
            startIndex = photos.indexOf(photo),
            model = viewModel::photoFile,
            // Remembered by id so rotating keeps the photo that is shown, not the first one.
            onPhotoShown = { viewedPhotoId = it.id },
            onDelete = { deleted ->
                // Stay in the viewer on a neighbor; close it with the last photo.
                val index = photos.indexOf(deleted)
                viewedPhotoId = (photos.getOrNull(index + 1) ?: photos.getOrNull(index - 1))?.id
                viewModel.deletePhoto(deleted)
            },
            onDismiss = { viewedPhotoId = null },
        )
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

/** Full-screen photos of one spot; swipe left and right to move between them. */
@Composable
private fun PhotoViewer(
    photos: List<PhotoEntity>,
    startIndex: Int,
    model: (PhotoEntity) -> Any,
    onPhotoShown: (PhotoEntity) -> Unit,
    onDelete: (PhotoEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val pager = rememberPagerState(initialPage = startIndex.coerceAtLeast(0)) { photos.size }
    val currentPhotos by rememberUpdatedState(photos)
    val currentOnPhotoShown by rememberUpdatedState(onPhotoShown)
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { page ->
            currentPhotos.getOrNull(page)?.let(currentOnPhotoShown)
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                HorizontalPager(
                    state = pager,
                    key = { page -> photos[page].id },
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    AsyncImage(
                        model = model(photos[page]),
                        contentDescription = stringResource(R.string.label_photo),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (photos.size > 1) {
                    Text(
                        "${pager.currentPage + 1} / ${photos.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 16.dp),
                    )
                }
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = { photos.getOrNull(pager.currentPage)?.let(onDelete) }) {
                        Text(stringResource(R.string.action_delete_photo), color = Color.White)
                    }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close), color = Color.White) }
                }
            }
        }
    }
}

private const val MAX_PICKED_PHOTOS = 20

private fun hasMicPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private fun openInMapApp(context: Context, position: GeoPoint, label: String): Boolean =
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, MapsLinks.geoUri(position, label).toUri()))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

fun shareSpot(
    context: Context,
    position: GeoPoint,
    description: String,
    notes: String,
    address: String?,
    chooserTitle: String,
) {
    val details = listOf(description.trim(), notes.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")
    val text = listOf(details, address?.trim().orEmpty(), MapsLinks.googleMapsUrl(position))
        .filter { it.isNotEmpty() }
        .joinToString("\n")
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, chooserTitle))
}

/**
 * Viewing direction: the eight compass points (a measured value like 47° stays until one is
 * picked) and, with a compass, measuring where the phone points now.
 */
@Composable
private fun DirectionSection(
    headingDegrees: Float?,
    hasCompass: Boolean,
    measuring: Boolean,
    onPick: (Int?) -> Unit,
    onMeasure: () -> Unit,
) {
    val current = headingDegrees?.let { compassPoint(it) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.label_direction), style = MaterialTheme.typography.titleSmall)
        if (headingDegrees != null && current != null) {
            Text(
                stringResource(R.string.label_direction_value, current, headingDegrees.roundToInt() % 360),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = headingDegrees == null,
            onClick = { onPick(null) },
            label = { Text(stringResource(R.string.label_direction_none)) },
        )
        COMPASS_POINTS.forEachIndexed { index, point ->
            FilterChip(
                selected = point == current,
                onClick = { onPick(index) },
                label = { Text(point) },
            )
        }
    }
    if (hasCompass) {
        OutlinedButton(onClick = onMeasure, enabled = !measuring) {
            Icon(Icons.Filled.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.action_measure_direction))
        }
    }
}

/** Multi-line text field with a mic button; [listening] marks the field being dictated into. */
@Composable
private fun DictationTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    onFocusChange: (Boolean) -> Unit,
    dictationAvailable: Boolean,
    listening: Boolean,
    onDictate: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        colors = OutlinedTextFieldDefaults.colors(
            cursorColor = FixedCursorColor,
            // While dictating, the field shows it even without focus.
            unfocusedBorderColor = if (listening) MaterialTheme.colorScheme.primary else Color.Unspecified,
        ),
        minLines = 3,
        modifier = Modifier.fillMaxWidth().onFocusChanged { onFocusChange(it.isFocused) },
        trailingIcon = {
            if (dictationAvailable) {
                // Tonal accent circle at rest, filled while listening.
                val accent = MaterialTheme.colorScheme.primary
                FilledIconButton(
                    onClick = onDictate,
                    modifier = Modifier.padding(end = 4.dp).size(40.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (listening) accent else accent.copy(alpha = 0.16f),
                        contentColor = if (listening) MaterialTheme.colorScheme.onPrimary else accent,
                    ),
                ) {
                    if (listening) {
                        Icon(Icons.Filled.Stop, stringResource(R.string.action_stop_dictation))
                    } else {
                        Icon(Icons.Filled.Mic, stringResource(R.string.action_dictate))
                    }
                }
            }
        },
        supportingText = if (listening) {
            { Text(stringResource(R.string.msg_listening)) }
        } else {
            null
        },
    )
}

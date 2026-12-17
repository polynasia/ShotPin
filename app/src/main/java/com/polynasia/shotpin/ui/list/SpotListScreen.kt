package com.polynasia.shotpin.ui.list

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.polynasia.shotpin.R
import com.polynasia.shotpin.export.ExportFormat
import com.polynasia.shotpin.ui.filter.CategoryFilter
import com.polynasia.shotpin.ui.filter.CategoryFilterRow
import com.polynasia.shotpin.ui.filter.ColorDot
import com.polynasia.shotpin.ui.spot.shareSpot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotListScreen(
    onBack: () -> Unit,
    onOpenSpot: (Long) -> Unit,
    onShowOnMap: (Long) -> Unit,
    onManageCategories: () -> Unit,
    viewModel: SpotListViewModel = viewModel(factory = SpotListViewModel.Factory),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val hasSpots by viewModel.hasSpots.collectAsStateWithLifecycle()
    val marked by viewModel.marked.collectAsStateWithLifecycle()
    val selecting = marked.isNotEmpty()
    var confirmDeleteMarked by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = selecting) { viewModel.clearMarked() }
    var exportMenu by remember { mutableStateOf(false) }

    val exportTitle = stringResource(R.string.app_name)
    val uncategorizedName = stringResource(R.string.label_uncategorized)
    // One launcher per format: the contract fixes the MIME type, and the callback then knows
    // the format without state that would be lost if the activity is recreated meanwhile.
    val exportLaunchers = ExportFormat.entries.associateWith { format ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mimeType)) { uri ->
            if (uri != null) viewModel.export(uri, format, exportTitle, uncategorizedName)
        }
    }

    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ZIP_MIME)) { uri ->
        if (uri != null) viewModel.backup(uri)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.restore(uri)
    }
    val openBackupPicker = { backupLauncher.launch(datedFileName("ShotPin-backup", "zip")) }
    val openRestorePicker = { restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream")) }

    // Android 13+: without this permission the progress notification of a backup or restore
    // stays hidden (the work runs either way). Asked when it is first needed; the file
    // dialog follows whatever the answer.
    val context = LocalContext.current
    var pendingPicker by rememberSaveable { mutableStateOf<String?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        when (pendingPicker) {
            PICKER_BACKUP -> openBackupPicker()
            PICKER_RESTORE -> openRestorePicker()
        }
        pendingPicker = null
    }
    val withNotificationPermission = { picker: String, open: () -> Unit ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingPicker = picker
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            open()
        }
    }

    Scaffold(
        topBar = {
            if (selecting) {
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.title_marked, marked.size, marked.size)) },
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearMarked) {
                            Icon(Icons.Filled.Close, stringResource(R.string.action_end_selection))
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::markAll) {
                            Icon(Icons.Filled.SelectAll, stringResource(R.string.action_select_all))
                        }
                        IconButton(onClick = { confirmDeleteMarked = true }) {
                            Icon(Icons.Filled.Delete, stringResource(R.string.action_delete))
                        }
                    },
                )
            } else {
            TopAppBar(
                title = { Text(stringResource(R.string.title_spots)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = onManageCategories) {
                        Icon(Icons.Filled.Category, stringResource(R.string.action_manage_categories))
                    }
                    Box {
                        IconButton(onClick = { exportMenu = true }) {
                            Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more))
                        }
                        DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                            ExportFormat.entries.forEach { format ->
                                DropdownMenuItem(
                                    enabled = items.isNotEmpty(),
                                    text = {
                                        Text(
                                            stringResource(
                                                when (format) {
                                                    ExportFormat.KML -> R.string.action_export_kml
                                                    ExportFormat.CSV -> R.string.action_export_csv
                                                },
                                            ),
                                        )
                                    },
                                    onClick = {
                                        exportMenu = false
                                        exportLaunchers.getValue(format).launch(exportFileName(format))
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                enabled = hasSpots && !busy,
                                text = { Text(stringResource(R.string.action_backup)) },
                                onClick = {
                                    exportMenu = false
                                    withNotificationPermission(PICKER_BACKUP, openBackupPicker)
                                },
                            )
                            DropdownMenuItem(
                                enabled = !busy,
                                text = { Text(stringResource(R.string.action_restore)) },
                                onClick = {
                                    exportMenu = false
                                    withNotificationPermission(PICKER_RESTORE, openRestorePicker)
                                },
                            )
                        }
                    }
                },
            )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            CategoryFilterRow(
                categories = categories,
                selected = selection,
                onToggle = viewModel::toggleFilter,
                onClear = viewModel::clearFilter,
                uncategorizedColor = CategoryFilter.UNCATEGORIZED_COLOR,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(if (hasSpots) R.string.msg_no_matching_spots else R.string.msg_no_spots),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else {
                SpotList(items, marked, onShowOnMap, onOpenSpot, viewModel::toggleMarked)
            }
        }
    }

    // Only with a selection: after process death the dialog flag survives, the selection not.
    if (confirmDeleteMarked && selecting) {
        val count = marked.size
        AlertDialog(
            onDismissRequest = { confirmDeleteMarked = false },
            title = { Text(pluralStringResource(R.plurals.title_delete_spots, count, count)) },
            text = { Text(stringResource(R.string.msg_delete_spots)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteMarked = false
                    viewModel.deleteMarked()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteMarked = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

private const val ZIP_MIME = "application/zip"

private fun exportFileName(format: ExportFormat): String = datedFileName("ShotPin", format.extension)

private fun datedFileName(prefix: String, extension: String): String =
    prefix + "-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + "." + extension

@Composable
private fun SpotList(
    items: List<SpotListItem>,
    marked: Set<Long>,
    onShowOnMap: (Long) -> Unit,
    onOpenSpot: (Long) -> Unit,
    onToggleMarked: (Long) -> Unit,
) {
    val selecting = marked.isNotEmpty()
    val editLabel = stringResource(R.string.action_edit)
    val selectLabel = stringResource(R.string.action_select)
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.share_chooser_title)
    LazyColumn(Modifier.fillMaxSize()) {
        items(items, key = { it.id }) { item ->
            ListItem(
                // Tap shows the spot on the map, the pencil edits it. A long press starts
                // selecting; while selecting, a tap ticks or unticks.
                modifier = Modifier.combinedClickable(
                    onClick = { if (selecting) onToggleMarked(item.id) else onShowOnMap(item.id) },
                    onLongClick = { onToggleMarked(item.id) },
                    onLongClickLabel = selectLabel,
                ),
                leadingContent = if (selecting) {
                    // The row handles the tap; one focus stop per row for TalkBack.
                    { Checkbox(checked = item.id in marked, onCheckedChange = null) }
                } else {
                    null
                },
                supportingContent = {
                    Column {
                        item.address?.takeIf { it.isNotBlank() }?.let { address ->
                            Text(address, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ColorDot(item.categoryColorArgb)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                (item.categoryName ?: stringResource(R.string.label_uncategorized)) +
                                    " · " +
                                    DateUtils.getRelativeTimeSpanString(item.createdAt),
                            )
                        }
                    }
                },
                trailingContent = if (selecting) {
                    null
                } else {
                    {
                    Row {
                        IconButton(onClick = { onOpenSpot(item.id) }) {
                            Icon(Icons.Filled.Edit, editLabel)
                        }
                        IconButton(onClick = { shareSpot(context, item.position, item.description, item.notes, item.address, chooserTitle) }) {
                            Icon(Icons.Filled.Share, stringResource(R.string.action_share))
                        }
                    }
                    }
                },
            ) {
                Text(
                    item.description.ifBlank { stringResource(R.string.label_no_description) },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider()
        }
    }
}

private const val PICKER_BACKUP = "backup"
private const val PICKER_RESTORE = "restore"

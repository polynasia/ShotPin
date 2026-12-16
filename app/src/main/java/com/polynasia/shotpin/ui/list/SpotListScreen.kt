package com.polynasia.shotpin.ui.list

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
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
    onManageCategories: () -> Unit,
    viewModel: SpotListViewModel = viewModel(factory = SpotListViewModel.Factory),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val hasSpots by viewModel.hasSpots.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var exportMenu by remember { mutableStateOf(false) }

    val exportTitle = stringResource(R.string.app_name)
    val uncategorizedName = stringResource(R.string.label_uncategorized)
    val exportFailedText = stringResource(R.string.msg_export_failed)
    val resources = LocalResources.current
    // One launcher per format: the contract fixes the MIME type, and the callback then knows
    // the format without state that would be lost if the activity is recreated meanwhile.
    val exportLaunchers = ExportFormat.entries.associateWith { format ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mimeType)) { uri ->
            if (uri != null) viewModel.export(uri, format, exportTitle, uncategorizedName)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.eventFlow.collect { event ->
            snackbar.showSnackbar(
                when (event) {
                    is SpotListViewModel.Event.Exported ->
                        resources.getQuantityString(R.plurals.msg_exported, event.count, event.count)
                    SpotListViewModel.Event.ExportFailed -> exportFailedText
                },
            )
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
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
                        IconButton(onClick = { exportMenu = true }, enabled = items.isNotEmpty()) {
                            Icon(Icons.Filled.FileDownload, stringResource(R.string.action_export))
                        }
                        DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                            ExportFormat.entries.forEach { format ->
                                DropdownMenuItem(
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
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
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
                SpotList(items, onOpenSpot)
            }
        }
    }
}

private fun exportFileName(format: ExportFormat): String =
    "ShotPin-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + "." + format.extension

@Composable
private fun SpotList(items: List<SpotListItem>, onOpenSpot: (Long) -> Unit) {
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.share_chooser_title)
    LazyColumn(Modifier.fillMaxSize()) {
        items(items, key = { it.id }) { item ->
            ListItem(
                modifier = Modifier.clickable { onOpenSpot(item.id) },
                supportingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ColorDot(item.categoryColorArgb)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            (item.categoryName ?: stringResource(R.string.label_uncategorized)) +
                                " · " +
                                DateUtils.getRelativeTimeSpanString(item.createdAt),
                        )
                    }
                },
                trailingContent = {
                    IconButton(onClick = { shareSpot(context, item.position, item.description, chooserTitle) }) {
                        Icon(Icons.Filled.Share, stringResource(R.string.action_share))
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

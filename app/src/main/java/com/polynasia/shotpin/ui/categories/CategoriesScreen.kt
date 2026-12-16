package com.polynasia.shotpin.ui.categories

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.polynasia.shotpin.R
import com.polynasia.shotpin.ui.theme.FixedCursorColor
import com.polynasia.shotpin.data.db.CategoryEntity
import com.polynasia.shotpin.ui.filter.ColorDot

/** Dialog target: a new category (id 0) or an existing one, kept as an id across recreation. */
private const val NEW_CATEGORY = 0L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(
    onBack: () -> Unit,
    viewModel: CategoriesViewModel = viewModel(factory = CategoriesViewModel.Factory),
) {
    val loadedCategories by viewModel.categories.collectAsStateWithLifecycle()
    val categories = loadedCategories.orEmpty()
    val loaded = loadedCategories != null
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_categories)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editingId = NEW_CATEGORY }) {
                Icon(Icons.Filled.Add, stringResource(R.string.action_add_category))
            }
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            itemsIndexed(categories, key = { _, category -> category.id }) { index, category ->
                ListItem(
                    modifier = Modifier.clickable { editingId = category.id },
                    leadingContent = { ColorDot(category.colorArgb, Modifier.size(16.dp)) },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { viewModel.move(category, -1) }, enabled = index > 0) {
                                Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.action_move_up))
                            }
                            IconButton(
                                onClick = { viewModel.move(category, 1) },
                                enabled = index < categories.lastIndex,
                            ) {
                                Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.action_move_down))
                            }
                            IconButton(onClick = { deletingId = category.id }) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.action_delete))
                            }
                        }
                    },
                ) {
                    Text(category.name)
                }
                HorizontalDivider()
            }
        }
    }

    editingId?.takeIf { loaded }?.let { id ->
        val editing = categories.firstOrNull { it.id == id }
        // An edited category deleted meanwhile closes the dialog instead of creating a new one.
        if (id != NEW_CATEGORY && editing == null) {
            LaunchedEffect(id) { editingId = null }
        } else {
            CategoryDialog(
                editing = editing,
                isNameValid = { viewModel.isNameValid(it, editing) },
                onSave = { name, color ->
                    viewModel.save(editing, name, color)
                    editingId = null
                },
                onDismiss = { editingId = null },
            )
        }
    }

    deletingId?.takeIf { loaded }?.let { id ->
        val category = categories.firstOrNull { it.id == id }
        if (category == null) {
            LaunchedEffect(id) { deletingId = null }
        } else {
            AlertDialog(
                onDismissRequest = { deletingId = null },
                title = { Text(stringResource(R.string.title_delete_category)) },
                text = { Text(stringResource(R.string.msg_delete_category, category.name)) },
                confirmButton = {
                    TextButton(onClick = {
                        deletingId = null
                        viewModel.delete(category)
                    }) { Text(stringResource(R.string.action_delete)) }
                },
                dismissButton = {
                    TextButton(onClick = { deletingId = null }) { Text(stringResource(R.string.action_cancel)) }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(
    editing: CategoryEntity?,
    isNameValid: (String) -> Boolean,
    onSave: (String, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(editing?.name.orEmpty()) }
    var color by rememberSaveable { mutableIntStateOf(editing?.colorArgb ?: CategoriesViewModel.PALETTE.first()) }
    val valid = isNameValid(name)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (editing == null) R.string.title_new_category else R.string.title_edit_category))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.label_name)) },
                    colors = OutlinedTextFieldDefaults.colors(cursorColor = FixedCursorColor),
                    singleLine = true,
                    isError = name.isNotBlank() && !valid,
                    supportingText = if (name.isNotBlank() && !valid) {
                        { Text(stringResource(R.string.msg_name_taken)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.label_color), style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Keep a custom color of an existing category selectable.
                    (CategoriesViewModel.PALETTE + listOfNotNull(editing?.colorArgb)).distinct().forEach { option ->
                        Box(
                            Modifier
                                .size(36.dp)
                                .background(Color(option), CircleShape)
                                .border(
                                    BorderStroke(
                                        if (option == color) 3.dp else 0.dp,
                                        MaterialTheme.colorScheme.onSurface,
                                    ),
                                    CircleShape,
                                )
                                .clickable { color = option },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, color) }, enabled = valid) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

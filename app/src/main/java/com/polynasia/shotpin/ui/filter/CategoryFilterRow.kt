package com.polynasia.shotpin.ui.filter

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.polynasia.shotpin.R
import com.polynasia.shotpin.data.db.CategoryEntity

/**
 * Chip row: "All" stays fixed at the start, the chips for each category and for
 * uncategorized spots scroll beside it, so "All" is always one tap away.
 */
@Composable
fun CategoryFilterRow(
    categories: List<CategoryEntity>,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    uncategorizedColor: Int,
) {
    val chipColors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        FilterChip(
            selected = selected.isEmpty(),
            onClick = onClear,
            label = { Text(stringResource(R.string.filter_all)) },
            colors = chipColors,
            modifier = Modifier.padding(start = 8.dp),
        )
        LazyRow(
            // Only as wide as its chips: on the map, empty row space must not swallow gestures.
            modifier = Modifier.weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            categoryChips(categories, selected, onToggle, uncategorizedColor, chipColors)
        }
    }
}

private fun LazyListScope.categoryChips(
    categories: List<CategoryEntity>,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    uncategorizedColor: Int,
    chipColors: SelectableChipColors,
) {
    items(categories, key = { it.id }) { category ->
        FilterChip(
            selected = category.id in selected,
            onClick = { onToggle(category.id) },
            label = { Text(category.name) },
            leadingIcon = { ColorDot(category.colorArgb) },
            colors = chipColors,
        )
    }
    item(key = "uncategorized") {
        FilterChip(
            selected = CategoryFilter.UNCATEGORIZED in selected,
            onClick = { onToggle(CategoryFilter.UNCATEGORIZED) },
            label = { Text(stringResource(R.string.label_uncategorized)) },
            leadingIcon = { ColorDot(uncategorizedColor) },
            colors = chipColors,
        )
    }
}

@Composable
fun ColorDot(colorArgb: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).background(Color(colorArgb), CircleShape))
}

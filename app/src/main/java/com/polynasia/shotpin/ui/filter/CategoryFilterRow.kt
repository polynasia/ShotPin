package com.polynasia.shotpin.ui.filter

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.polynasia.shotpin.R
import com.polynasia.shotpin.data.db.CategoryEntity

/**
 * Category filter: "All" stays fixed at the start; the chips for each category and for
 * uncategorized spots sit beside it in two rows that scroll sideways together, so more
 * of them are visible at once and "All" is always one tap away.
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
    val uncategorized = stringResource(R.string.label_uncategorized)
    val chips = categories.map { FilterItem(it.id, it.name, it.colorArgb) } +
        FilterItem(CategoryFilter.UNCATEGORIZED, uncategorized, uncategorizedColor)
    // Reading order: the first half fills the top row, the rest the bottom row.
    val rows = if (chips.size > 2) chips.chunked((chips.size + 1) / 2) else listOf(chips)
    // Compact: no 48 dp touch area around the chips (it made the two rows about 104 dp tall
    // and blocked map gestures there); the chip itself is the touch target.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = selected.isEmpty(),
                onClick = onClear,
                label = { Text(stringResource(R.string.filter_all)) },
                colors = chipColors,
                modifier = Modifier.padding(start = 8.dp).height(CHIP_HEIGHT),
            )
            Column(
                Modifier
                    // Only as wide as its chips: on the map, empty space must not swallow gestures.
                    .weight(1f, fill = false)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { item ->
                            FilterChip(
                                selected = item.id in selected,
                                onClick = { onToggle(item.id) },
                                label = { Text(item.label) },
                                leadingIcon = { ColorDot(item.colorArgb) },
                                colors = chipColors,
                                modifier = Modifier.height(CHIP_HEIGHT),
                            )
                        }
                    }
                }
            }
        }
    }
}

private val CHIP_HEIGHT = 28.dp

private data class FilterItem(val id: Long, val label: String, val colorArgb: Int)

@Composable
fun ColorDot(colorArgb: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).background(Color(colorArgb), CircleShape))
}

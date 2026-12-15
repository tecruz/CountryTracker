package com.tecruz.countrytracker.features.countrylist.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.actionOnPrimaryContainer
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.label

private val ChipMinHeight = 48.dp

@Composable
fun FilterChips(
    allRegions: List<Region>,
    selectedRegion: Region,
    showOnlyVisited: Boolean,
    onToggleVisited: () -> Unit,
    onRegionSelect: (Region) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            RegionFilterChip(
                label = stringResource(R.string.filter_visited_only),
                selected = showOnlyVisited,
                selectedContainer = colors.primary,
                selectedContent = colors.onPrimary,
                onClick = onToggleVisited,
            )
        }

        item {
            RegionFilterChip(
                label = Region.ALL.label(),
                selected = selectedRegion == Region.ALL,
                selectedContainer = colors.primaryContainer,
                selectedContent = colors.actionOnPrimaryContainer,
                onClick = { onRegionSelect(Region.ALL) },
            )
        }

        items(allRegions.filter { it != Region.ALL }.distinct()) { region ->
            RegionFilterChip(
                label = region.label(),
                selected = selectedRegion == region,
                selectedContainer = colors.primaryContainer,
                selectedContent = colors.actionOnPrimaryContainer,
                onClick = { onRegionSelect(region) },
            )
        }
    }
}

@Composable
private fun RegionFilterChip(
    label: String,
    selected: Boolean,
    selectedContainer: Color,
    selectedContent: Color,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.heightIn(min = ChipMinHeight),
        label = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        },
        leadingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            }
        } else {
            null
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = selectedContainer,
            selectedLabelColor = selectedContent,
            selectedLeadingIconColor = selectedContent,
            containerColor = colors.surface,
            labelColor = colors.onSurface,
            iconColor = colors.onSurface,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            // An opaque outline keeps the component boundary above 3:1;
            // the previous 50% alpha dropped it below that.
            borderColor = colors.outline,
            selectedBorderColor = Color.Transparent,
        ),
    )
}

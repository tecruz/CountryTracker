package com.tecruz.countrytracker.features.countrylist.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.actionOnBackground
import com.tecruz.countrytracker.core.designsystem.graphicOnBackground
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.label
import com.tecruz.countrytracker.core.presentation.localizedCountryName
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem

/**
 * Accessible, localized alternative to the map. Lists every tracked country,
 * including unvisited ones, and keeps its own bounded scroll viewport.
 */
@Composable
fun MapCountryList(
    countries: List<CountryListItem>,
    visitedCountryCodes: Set<String>,
    onCountryClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    mappedCountryCodes: Set<String>? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.map_country_list_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.onBackground,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics { heading() },
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .testTag("map_country_list"),
        ) {
            items(countries, key = { it.code }) { country ->
                val visited = country.visited || country.code in visitedCountryCodes
                val displayName = localizedCountryName(country.code, country.name)
                val regionLabel = Region.fromDatabaseValue(country.region)?.label() ?: country.region
                val visitStatus = stringResource(
                    if (visited) R.string.content_desc_visited else R.string.status_not_visited,
                )
                val unmapped = mappedCountryCodes != null && country.code !in mappedCountryCodes
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("map_country_${country.code}")
                        .clickable { onCountryClick(country.code) }
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = country.flagEmoji,
                        fontSize = 24.sp,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    // The status sits below the name instead of competing
                    // with it for horizontal space at large font scales.
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onBackground,
                        )
                        Text(
                            text = regionLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (visited) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = colors.graphicOnBackground,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Text(
                                text = visitStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (visited) colors.actionOnBackground else colors.onSurfaceVariant,
                            )
                        }
                        if (unmapped) {
                            Text(
                                text = stringResource(R.string.map_unmapped_country),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

package com.tecruz.countrytracker.features.countrylist.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.countryItemNeutralStops
import com.tecruz.countrytracker.core.designsystem.countryItemVisitedCheck
import com.tecruz.countrytracker.core.designsystem.countryItemVisitedStops
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.CountryLocalization
import com.tecruz.countrytracker.core.presentation.currentLocale
import com.tecruz.countrytracker.core.presentation.label
import com.tecruz.countrytracker.core.presentation.rememberCountryNameOverrides
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem

@Composable
fun CountryListItem(country: CountryListItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val overrides = rememberCountryNameOverrides()
    val displayName = remember(country.code, country.name, locale, overrides) {
        CountryLocalization.displayName(country.code, country.name, locale, overrides)
    }
    val regionLabel = Region.fromDatabaseValue(country.region)?.label() ?: country.region
    val visitStatus = stringResource(
        if (country.visited) R.string.content_desc_visited else R.string.status_not_visited,
    )
    val openLabel = stringResource(R.string.content_desc_open_country, displayName)
    val rowDescription = "$displayName, $regionLabel, $visitStatus"

    val colors = MaterialTheme.colorScheme
    val backgroundColor = if (country.visited) {
        Brush.linearGradient(colors = colors.countryItemVisitedStops)
    } else {
        Brush.linearGradient(colors = colors.countryItemNeutralStops)
    }
    val flagBacking = if (country.visited) colors.primaryContainer else colors.surfaceVariant
    val checkColor = colors.countryItemVisitedCheck

    Card(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("country_item_${country.code}")
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = rowDescription
                role = Role.Button
                onClick(label = openLabel) {
                    onClick()
                    true
                }
            },
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (country.visited) 4.dp else 2.dp,
            pressedElevation = 6.dp,
        ),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .background(brush = backgroundColor)
                .padding(18.dp),
        ) {
            val stackContent = maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.5f
            if (stackContent) {
                // At large font scales the flag would leave too little width
                // for long country names, so it moves above the text instead.
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = country.flagEmoji,
                            fontSize = 28.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (country.visited) {
                            VisitedIndicator(tint = checkColor)
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = displayName,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = regionLabel,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariant,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .background(
                                color = flagBacking,
                                shape = RoundedCornerShape(14.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = country.flagEmoji, fontSize = 36.sp)
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = regionLabel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurfaceVariant,
                        )
                    }

                    if (country.visited) {
                        VisitedIndicator(tint = checkColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun VisitedIndicator(tint: Color) {
    Icon(
        imageVector = Icons.Default.Check,
        contentDescription = null,
        tint = tint,
        modifier = Modifier
            .size(28.dp)
            .testTag("country_visited_indicator"),
    )
}

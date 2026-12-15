package com.tecruz.countrytracker.features.countrylist.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.StatsIconComplete
import com.tecruz.countrytracker.core.designsystem.StatsIconTotal
import com.tecruz.countrytracker.core.designsystem.StatsIconVisited
import com.tecruz.countrytracker.core.designsystem.statsDividerOnGradient
import com.tecruz.countrytracker.core.designsystem.statsGradientStops
import com.tecruz.countrytracker.core.designsystem.statsIconOnGradient
import com.tecruz.countrytracker.core.designsystem.statsTextOnGradient
import com.tecruz.countrytracker.core.presentation.CountryLocalization
import com.tecruz.countrytracker.core.presentation.currentLocale

@Composable
fun StatsCard(visitedCount: Int, totalCount: Int, percentage: Int, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val percentageText = remember(percentage, locale) {
        CountryLocalization.formatPercentage(percentage, locale)
    }
    val visitedDescription = pluralStringResource(R.plurals.visited_country_count, visitedCount, visitedCount)
    val totalDescription = pluralStringResource(R.plurals.total_country_count, totalCount, totalCount)
    val completeDescription = stringResource(R.string.stats_complete_percentage, percentageText)
    val fontScale = LocalDensity.current.fontScale

    val colors = MaterialTheme.colorScheme
    val gradientStops = colors.statsGradientStops
    val valueColor = colors.statsTextOnGradient
    val labelColor = colors.statsTextOnGradient
    val dividerColor = colors.statsDividerOnGradient

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        elevation = CardDefaults.cardElevation(
            defaultElevation = 8.dp,
            pressedElevation = 8.dp,
        ),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.linearGradient(colors = gradientStops),
                )
                .padding(28.dp),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackVertically = maxWidth < 300.dp || fontScale >= 1.5f
                if (stackVertically) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        StatItem(
                            icon = Icons.Default.Flag,
                            value = visitedCount.toString(),
                            label = stringResource(R.string.stats_visited),
                            iconTint = colors.statsIconOnGradient(StatsIconVisited),
                            description = visitedDescription,
                            valueColor = valueColor,
                            labelColor = labelColor,
                        )
                        HorizontalDivider(color = dividerColor)
                        StatItem(
                            icon = Icons.Default.Public,
                            value = totalCount.toString(),
                            label = stringResource(R.string.stats_total),
                            iconTint = colors.statsIconOnGradient(StatsIconTotal),
                            description = totalDescription,
                            valueColor = valueColor,
                            labelColor = labelColor,
                        )
                        HorizontalDivider(color = dividerColor)
                        StatItem(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            value = percentageText,
                            label = stringResource(R.string.stats_complete),
                            iconTint = colors.statsIconOnGradient(StatsIconComplete),
                            description = completeDescription,
                            valueColor = valueColor,
                            labelColor = labelColor,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatItem(
                            icon = Icons.Default.Flag,
                            value = visitedCount.toString(),
                            label = stringResource(R.string.stats_visited),
                            iconTint = colors.statsIconOnGradient(StatsIconVisited),
                            description = visitedDescription,
                            valueColor = valueColor,
                            labelColor = labelColor,
                        )
                        HorizontalDivider(
                            modifier = Modifier
                                .height(60.dp)
                                .width(2.dp),
                            color = dividerColor,
                        )
                        StatItem(
                            icon = Icons.Default.Public,
                            value = totalCount.toString(),
                            label = stringResource(R.string.stats_total),
                            iconTint = colors.statsIconOnGradient(StatsIconTotal),
                            description = totalDescription,
                            valueColor = valueColor,
                            labelColor = labelColor,
                        )
                        HorizontalDivider(
                            modifier = Modifier
                                .height(60.dp)
                                .width(2.dp),
                            color = dividerColor,
                        )
                        StatItem(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            value = percentageText,
                            label = stringResource(R.string.stats_complete),
                            iconTint = colors.statsIconOnGradient(StatsIconComplete),
                            description = completeDescription,
                            valueColor = valueColor,
                            labelColor = labelColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatItem(
    icon: ImageVector,
    value: String,
    label: String,
    iconTint: Color,
    modifier: Modifier = Modifier,
    description: String = "$label $value",
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.clearAndSetSemantics { contentDescription = description },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(28.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = value,
            fontSize = 40.sp,
            fontWeight = FontWeight.ExtraBold,
            color = valueColor,
            lineHeight = 40.sp,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = labelColor,
            letterSpacing = 0.8.sp,
            textAlign = TextAlign.Center,
        )
    }
}

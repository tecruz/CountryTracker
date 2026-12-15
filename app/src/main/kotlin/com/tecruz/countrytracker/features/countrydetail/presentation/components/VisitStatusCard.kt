package com.tecruz.countrytracker.features.countrydetail.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.visitStatusGradientStops
import com.tecruz.countrytracker.core.designsystem.visitStatusIconOnGradient
import com.tecruz.countrytracker.core.designsystem.visitStatusOnGradient
import com.tecruz.countrytracker.core.presentation.CountryLocalization
import com.tecruz.countrytracker.core.presentation.currentLocale
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi

@Composable
fun VisitStatusCard(
    country: CountryDetailUi,
    onEditDate: () -> Unit,
    onMarkAsUnvisited: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = currentLocale()
    val formattedDate = remember(country.visitedDate, locale) {
        country.visitedDate?.let { CountryLocalization.formatDate(it, locale) }
    }
    val colors = MaterialTheme.colorScheme
    val contentColor = colors.visitStatusOnGradient
    val iconColor = colors.visitStatusIconOnGradient

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.linearGradient(colors = colors.visitStatusGradientStops),
                )
                .padding(16.dp),
        ) {
            val stackActions = maxWidth < 360.dp || LocalDensity.current.fontScale >= 1.5f
            Column {
                if (stackActions) {
                    Column {
                        VisitStatusHeading(contentColor = contentColor, iconColor = iconColor)
                        MarkNotVisitedButton(onMarkAsUnvisited, contentColor)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        VisitStatusHeading(
                            modifier = Modifier.weight(1f),
                            contentColor = contentColor,
                            iconColor = iconColor,
                        )
                        MarkNotVisitedButton(onMarkAsUnvisited, contentColor)
                    }
                }

                if (formattedDate != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.CalendarToday,
                            contentDescription = null,
                            modifier = Modifier
                                .size(20.dp)
                                .clearAndSetSemantics {},
                            tint = iconColor,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formattedDate,
                            fontSize = 16.sp,
                            color = contentColor,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onEditDate) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = stringResource(R.string.content_desc_edit_date),
                                tint = iconColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VisitStatusHeading(modifier: Modifier = Modifier, contentColor: Color, iconColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.visited_status),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = contentColor,
        )
    }
}

@Composable
private fun MarkNotVisitedButton(onMarkAsUnvisited: () -> Unit, contentColor: Color) {
    TextButton(
        onClick = onMarkAsUnvisited,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(
            text = stringResource(R.string.mark_as_not_visited),
            color = contentColor,
        )
    }
}

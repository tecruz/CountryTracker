package com.tecruz.countrytracker.features.countrydetail.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.actionOnSurface
import com.tecruz.countrytracker.core.designsystem.ratingOnSurface
import com.tecruz.countrytracker.core.designsystem.ratingOutlineOnSurface
import com.tecruz.countrytracker.core.domain.model.Country

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RatingCard(rating: Int, onRatingChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val filledStar = colors.ratingOnSurface
    val outlinedStar = colors.ratingOutlineOnSurface
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.your_rating),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
            Text(
                text = if (rating == 0) {
                    stringResource(R.string.rating_not_set)
                } else {
                    stringResource(R.string.rating_current, rating, Country.MAX_RATING)
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.Center,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (i in 1..Country.MAX_RATING) {
                    val actionLabel = pluralStringResource(R.plurals.rating_action, i, i)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .selectable(
                                selected = i == rating,
                                onClick = { onRatingChange(i) },
                                role = Role.RadioButton,
                            )
                            .semantics { contentDescription = actionLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (i <= rating) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = null,
                            tint = if (i <= rating) filledStar else outlinedStar,
                            modifier = Modifier
                                .size(32.dp)
                                .background(Color.Transparent),
                        )
                    }
                }
            }
            if (rating > 0) {
                TextButton(
                    onClick = { onRatingChange(0) },
                    modifier = Modifier
                        .align(Alignment.End)
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.clear_rating),
                        color = colors.actionOnSurface,
                    )
                }
            }
        }
    }
}

package com.tecruz.countrytracker.core.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.NORMAL_TEXT_CONTRAST
import com.tecruz.countrytracker.core.designsystem.resolveContrastingColor
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.core.presentation.resolve

/**
 * Failure message with a retry action, used both inside map cards and at
 * screen level. [containerColor] must match the surrounding container so the
 * message and action are resolved against the surface they actually sit on.
 */
@Composable
fun ReadFailureNotice(
    message: UiText,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.background,
) {
    val colors = MaterialTheme.colorScheme
    val messageColor = resolveContrastingColor(
        containerColor,
        NORMAL_TEXT_CONTRAST,
        listOf(colors.onSurfaceVariant, colors.onSurface),
    )
    val actionColor = resolveContrastingColor(
        containerColor,
        NORMAL_TEXT_CONTRAST,
        listOf(colors.primary, colors.onSurface),
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message.resolve(),
            style = MaterialTheme.typography.bodyLarge,
            color = messageColor,
            textAlign = TextAlign.Center,
        )
        TextButton(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.action_retry), color = actionColor)
        }
    }
}

package com.tecruz.countrytracker.features.countrydetail.presentation.components

import android.content.ContentResolver
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tecruz.countrytracker.core.designsystem.heroGradientStops
import com.tecruz.countrytracker.core.designsystem.heroHeadingOnGradient
import com.tecruz.countrytracker.core.designsystem.heroPulse
import com.tecruz.countrytracker.core.designsystem.heroSupportingOnGradient
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.label
import com.tecruz.countrytracker.core.presentation.localizedCountryName
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi

@Composable
fun HeroCard(
    country: CountryDetailUi,
    modifier: Modifier = Modifier,
    animationsEnabled: Boolean = rememberHeroCardAnimationsEnabled(),
) {
    val pulseAlpha = rememberHeroCardPulseAlpha(animationsEnabled)

    val displayName = localizedCountryName(country.code, country.name)
    val regionLabel = Region.fromDatabaseValue(country.region)?.label() ?: country.region
    val colors = MaterialTheme.colorScheme

    Card(
        modifier = modifier.heightIn(min = 240.dp),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.linearGradient(colors = colors.heroGradientStops),
                )
                .padding(horizontal = 16.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(300.dp)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                // Light schemes lighten, dark schemes darken,
                                // so the pulse never washes out the text.
                                colors.heroPulse.copy(alpha = pulseAlpha),
                                Color.Transparent,
                            ),
                        ),
                    )
                    .clearAndSetSemantics {},
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = country.flagEmoji,
                    fontSize = 120.sp,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = displayName,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = colors.heroHeadingOnGradient,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = regionLabel,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.heroSupportingOnGradient,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Reads the global animator duration scale for [contentResolver].
 *
 * A zero scale disables the pulse animation, a nonzero scale enables it and a
 * missing setting keeps the historical enabled default.
 */
internal fun heroCardAnimationsEnabled(contentResolver: ContentResolver): Boolean = try {
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE) != 0f
} catch (_: Settings.SettingNotFoundException) {
    true
}

/** Default animation policy for [HeroCard], re-read when the content resolver changes. */
@Composable
internal fun rememberHeroCardAnimationsEnabled(): Boolean {
    val contentResolver = LocalContext.current.contentResolver
    return remember(contentResolver) { heroCardAnimationsEnabled(contentResolver) }
}

/**
 * Pulse alpha used by the decorative HeroCard gradient.
 *
 * Enabled: an infinite reversing 4,000 ms tween between 0.3 and 0.2.
 * Disabled: a static 0.25.
 */
@Composable
internal fun rememberHeroCardPulseAlpha(animationsEnabled: Boolean): Float {
    if (!animationsEnabled) {
        return 0.25f
    }
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val animatedAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )
    return animatedAlpha
}

package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.PortraitConfig
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGoldBright
import java.util.Locale
import kotlin.math.ceil

/** How strong the background blur will be. The cutout itself is made after the shot. */
@Composable
fun BlurLevelBadge(config: PortraitConfig, modifier: Modifier = Modifier) {
    val amount = ((16f - config.apertureFStop) / 15f).coerceIn(0.08f, 1f)
    val bars = ceil(amount * 5f).toInt().coerceIn(1, 5)
    val word = listOf("Very light", "Light", "Medium", "Strong", "Maximum")[bars - 1]
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("blur_level"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Blur f/${String.format(Locale.US, "%.1f", config.apertureFStop)} · $word",
            style = MaterialTheme.typography.labelMedium,
            color = IvoryWhite,
            modifier = Modifier.padding(end = 4.dp),
        )
        repeat(5) { index ->
            Box(
                Modifier
                    .width(5.dp)
                    .height((6 + index * 2).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (index < bars) LumaGoldBright else Color.White.copy(alpha = 0.25f))
            )
        }
    }
}

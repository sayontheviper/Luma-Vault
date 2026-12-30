package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.SilverText
import kotlin.math.roundToInt

private val LensShape = RoundedCornerShape(20.dp)

/**
 * A row of choices in a glass capsule, with a tinted glass lens that glides to the chosen one.
 */
@Composable
fun <T> GlassStrip(
    items: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (T, Boolean) -> Unit,
) {
    // Where each choice lies, so the lens can travel to it
    val places = remember { mutableStateMapOf<Int, Pair<Float, Int>>() }
    val at = items.indexOf(selected)
    val spot = places[at]
    val glide = spring<Float>(dampingRatio = 0.72f, stiffness = 380f)
    val x by animateFloatAsState(spot?.first ?: 0f, glide, label = "lens_x")
    val width by animateFloatAsState(spot?.second?.toFloat() ?: 0f, glide, label = "lens_width")

    Box(
        modifier
            .padding(vertical = 3.dp)
            .liquidGlass(shape = RoundedCornerShape(24.dp))
            .horizontalScroll(rememberScrollState())
            .padding(4.dp),
    ) {
        if (spot != null) {
            Box(
                Modifier
                    .offset { IntOffset(x.roundToInt(), 0) }
                    .width(with(LocalDensity.current) { width.coerceAtLeast(0f).toDp() })
                    .height(40.dp)
                    .liquidGlass(shape = LensShape, active = true, tintColor = LumaGold),
            )
        }
        Row {
            items.forEachIndexed { index, item ->
                Box(
                    modifier = Modifier
                        .onPlaced { places[index] = it.positionInParent().x to it.size.width }
                        .height(40.dp)
                        .clip(LensShape)
                        .clickable(role = Role.Tab) { onSelect(item) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { label(item, index == at) }
            }
        }
    }
}

/** The usual wording for a choice in a [GlassStrip]. */
@Composable
fun GlassLabel(text: String, chosen: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = if (chosen) IvoryWhite else SilverText,
        maxLines = 1,
    )
}

/** A single glass button; [active] gives it the tinted lens. */
@Composable
fun GlassPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
) {
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .liquidGlass(shape = LensShape, active = active, tintColor = if (active) LumaGold else null)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = IvoryWhite, maxLines = 1)
    }
}

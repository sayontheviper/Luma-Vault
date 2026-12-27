package com.example.ui.components

import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CameraFilter
import com.example.model.ColorPalette
import com.example.model.FilterCatalog
import com.example.model.FilterCategory
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.LumaGoldSoft
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SilverText
import kotlin.math.roundToInt

/**
 * Filter drawer with one category per preset pack, a "None" option in each,
 * and a real-time intensity slider.
 */
@Composable
fun FilterDrawer(
    selectedCategory: FilterCategory,
    selectedFilter: CameraFilter,
    intensity: Float,
    onSelectCategory: (FilterCategory) -> Unit,
    onSelectFilter: (CameraFilter) -> Unit,
    onIntensityChange: (Float) -> Unit,
    onClose: () -> Unit,
    palette: ColorPalette,
    onPaletteChange: (ColorPalette) -> Unit,
    modifier: Modifier = Modifier,
) {
    val categoryFilters = FilterCatalog.filtersFor(selectedCategory)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassSheet(cornerRadius = 26.dp)
            .padding(top = 10.dp, bottom = 12.dp),
    ) {
        // Header + Category Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterCategory.entries.forEach { cat ->
                    val isSelected = cat == selectedCategory
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (isSelected) LumaGoldSoft else Color.Transparent)
                            .border(
                                width = 0.9.dp,
                                color = if (isSelected) LumaGold else GlassBorderSubtle,
                                shape = RoundedCornerShape(18.dp),
                            )
                            .clickable(
                                role = Role.Tab,
                                onClick = { onSelectCategory(cat) },
                                indication = ripple(color = LumaGoldBright),
                                interactionSource = null,
                            )
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("filter_cat_${cat.name.lowercase()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = cat.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) LumaGoldBright else SilverText,
                            maxLines = 1,
                        )
                    }
                }
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .testTag("close_filters_button")
                    .semantics { contentDescription = "Close Filters" },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = SilverText,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Optical Filmstrip Swatches
        val listState = remember(selectedCategory) { LazyListState() }
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(categoryFilters, key = { it.id }) { filter ->
                val isSelected = filter.id == selectedFilter.id
                FilterSwatchCard(
                    filter = filter,
                    isSelected = isSelected,
                    onClick = { onSelectFilter(filter) },
                )
            }
        }

        // Intensity Slider (hidden only for unmodified Standard)
        if (selectedFilter.id != FilterCatalog.DEFAULT_FILTER.id) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "INTENSITY",
                    style = MaterialTheme.typography.labelSmall,
                    color = SilverText,
                )
                Slider(
                    value = intensity,
                    onValueChange = onIntensityChange,
                    valueRange = 0f..1f,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("filter_intensity_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = LumaGoldBright,
                        activeTrackColor = LumaGold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                    ),
                )
                Text(
                    text = "${(intensity * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = LumaGoldBright,
                    modifier = Modifier.width(40.dp),
                )
            }
        }

        PaletteSection(palette, onPaletteChange)
    }
}

@Composable
private fun FilterSwatchCard(
    filter: CameraFilter,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(86.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                role = Role.Button,
                onClick = onClick,
                indication = ripple(color = LumaGoldBright),
                interactionSource = null,
            )
            .padding(vertical = 4.dp)
            .testTag("filter_${filter.id}")
            .semantics { contentDescription = "Filter ${filter.name}" },
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(filter.swatchStartHex),
                            Color(filter.swatchEndHex),
                        )
                    )
                )
                .border(
                    width = if (isSelected) 2.dp else 0.9.dp,
                    color = if (isSelected) LumaGoldBright else GlassBorderSubtle,
                    shape = RoundedCornerShape(14.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            // Subtle optical inner circle echoing the Luma Vault lens
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(ObsidianBlack.copy(alpha = 0.25f))
                    .border(
                        width = 1.dp,
                        color = if (isSelected) LumaGoldBright else Color.White.copy(alpha = 0.35f),
                        shape = CircleShape,
                    )
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = filter.name,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (isSelected) LumaGoldBright else IvoryWhite,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** Exact colour controls with reference swatches that show the resulting hex values. */
@Composable
private fun PaletteSection(palette: ColorPalette, onChange: (ColorPalette) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Text(
            text = (if (open) "▾ " else "▸ ") + "COLOR PALETTE" + if (palette.isNeutral) "" else " · EDITED",
            style = MaterialTheme.typography.labelMedium,
            color = LumaGoldBright,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { open = !open }
                .padding(vertical = 10.dp)
                .testTag("palette_toggle"),
        )
        if (!open) return@Column
        Column(modifier = Modifier.heightIn(max = 230.dp).verticalScroll(rememberScrollState())) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                // Skin, red, green, blue, grey, white
                listOf(0xFFC68E6F, 0xFFC0392B, 0xFF3E8E4E, 0xFF2F6FB0, 0xFF808080, 0xFFF2F2F2).forEach {
                    val result = palette.map(it.toInt())
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Color(result)))
                        Text(
                            text = "#%06X".format(result and 0xFFFFFF),
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverText,
                        )
                    }
                }
            }
            PaletteSlider("TEMP", palette.temperature) { onChange(palette.copy(temperature = it)) }
            PaletteSlider("TINT", palette.tint) { onChange(palette.copy(tint = it)) }
            PaletteSlider("SATURATION", palette.saturation) { onChange(palette.copy(saturation = it)) }
            PaletteSlider("CONTRAST", palette.contrast) { onChange(palette.copy(contrast = it)) }
            Text(
                text = "RESET",
                style = MaterialTheme.typography.labelMedium,
                color = LumaGoldBright,
                modifier = Modifier.clickable { onChange(ColorPalette()) }.padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun PaletteSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = SilverText, modifier = Modifier.width(84.dp))
        // − and + move exactly one step
        Text("−", color = IvoryWhite, modifier = Modifier.clickable { onChange((value - 1).coerceAtLeast(-100)) }.padding(10.dp))
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = -100f..100f,
            modifier = Modifier.weight(1f).testTag("palette_${label.lowercase()}"),
        )
        Text("+", color = IvoryWhite, modifier = Modifier.clickable { onChange((value + 1).coerceAtMost(100)) }.padding(10.dp))
        Text(
            text = if (value > 0) "+$value" else "$value",
            style = MaterialTheme.typography.labelMedium,
            color = LumaGoldBright,
            modifier = Modifier.width(38.dp),
        )
    }
}

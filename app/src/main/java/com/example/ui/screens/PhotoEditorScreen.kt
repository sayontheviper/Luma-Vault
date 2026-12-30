package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.camera.EditRecipe
import com.example.camera.EditValues
import com.example.camera.PhotoEditor
import com.example.model.CapturedPhoto
import com.example.model.CropBox
import com.example.model.FilterCatalog
import com.example.model.FilterCategory
import com.example.model.WatermarkConfig
import com.example.ui.components.WatermarkOptions
import com.example.ui.theme.IvoryWhite
import com.example.ui.theme.LumaGold
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.SilverText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class EditTab(val label: String) {
    CROP("Crop"), FRAME("Frame"), FILTERS("Filters"), LIGHT("Light"), COLOR("Color"), EFFECTS("Effects"), DETAIL("Detail"), WATERMARK("Watermark")
}

/** The longest preview: enough for a phone screen, small enough to redraw as a slider moves. */
private const val PREVIEW_PIXELS = 1_600_000L

/** Crop, frames, filters, light, colour, effects, detail and watermark for a photo already taken. */
@Composable
fun PhotoEditorScreen(
    photo: CapturedPhoto,
    favorites: Set<String>,
    usage: Map<String, Int>,
    watermark: WatermarkConfig,
    saving: Boolean,
    onSave: (EditRecipe) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val editor = remember { PhotoEditor(context.applicationContext) }
    var recipe by remember { mutableStateOf(EditRecipe()) }
    // Kept apart, so switching the watermark off doesn't lose what was set
    var mark by remember { mutableStateOf(watermark) }
    var marked by remember { mutableStateOf(false) }
    val full = recipe.copy(watermark = if (marked) mark else null)
    var tab by remember { mutableStateOf(EditTab.FILTERS) }
    // The shape the crop box is held to
    var shape by remember { mutableStateOf<Float?>(null) }
    val cropping = tab == EditTab.CROP
    // While cropping, the whole picture is shown with the box over it
    val preview = if (cropping) {
        full.copy(geometry = full.geometry.copy(crop = CropBox()), polaroid = null, watermark = null)
    } else {
        full
    }

    var before by remember { mutableStateOf<ImageBitmap?>(null) }
    var after by remember { mutableStateOf<ImageBitmap?>(null) }
    var comparing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    val latest by rememberUpdatedState(preview)
    LaunchedEffect(photo.uri) {
        try {
            val source = editor.load(photo, PREVIEW_PIXELS)
            before = source.asImageBitmap()
            // Only the newest setting is drawn when changes come faster than they can be shown
            snapshotFlow { latest }.conflate().collect { wanted ->
                after = withContext(Dispatchers.Default) {
                    editor.render(source.copy(source.config!!, true), wanted, photo).asImageBitmap()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        } catch (_: OutOfMemoryError) {
            failed = true
        }
    }

    BackHandler { if (!saving) onClose() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            // Nothing behind the editor should answer to touches
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onClose, enabled = !saving) { Text("Cancel", color = IvoryWhite) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                TextButton(
                    onClick = {
                        recipe = EditRecipe()
                        marked = false
                        mark = watermark
                        shape = null
                    },
                    enabled = !saving,
                ) { Text("Reset", color = SilverText) }
            }
            TextButton(
                onClick = { onSave(full) },
                enabled = !saving && after != null && !full.changesNothing,
                modifier = Modifier.testTag("editor_save"),
            ) { Text(if (saving) "Saving…" else "Save copy", color = LumaGoldBright) }
        }

        // Press and hold to see the photo as it was
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(cropping) {
                    if (!cropping) detectTapGestures(
                        onPress = {
                            comparing = true
                            tryAwaitRelease()
                            comparing = false
                        },
                    )
                }
                .testTag("editor_preview"),
            contentAlignment = Alignment.Center,
        ) {
            val shown = if (comparing) before else after
            if (shown != null) {
                Image(shown, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else if (failed) {
                Text("This photo can't be opened for editing", color = SilverText)
            } else {
                CircularProgressIndicator(color = LumaGoldBright)
            }
            if (cropping && shown != null) {
                CropOverlay(
                    box = recipe.geometry.crop,
                    ratio = cropRatio(shape, shown.width, shown.height),
                    pictureWidth = shown.width,
                    pictureHeight = shown.height,
                ) { recipe = recipe.copy(geometry = recipe.geometry.copy(crop = it)) }
            }
            if (!cropping) Text(
                text = if (comparing) "ORIGINAL" else "Hold to compare",
                style = MaterialTheme.typography.labelSmall,
                color = IvoryWhite,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianBlack.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
            if (saving) CircularProgressIndicator(color = LumaGoldBright)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianElevated)
                .padding(bottom = 8.dp),
        ) {
            Box(Modifier.fillMaxWidth().height(if (tab == EditTab.WATERMARK || tab == EditTab.FRAME) 230.dp else 190.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    val v = recipe.values
                    fun set(values: EditValues) {
                        recipe = recipe.copy(values = values)
                    }
                    when (tab) {
                        EditTab.CROP -> CropControls(
                            geometry = recipe.geometry,
                            shape = shape,
                            onGeometry = { recipe = recipe.copy(geometry = it) },
                            onShape = { chosen ->
                                shape = chosen
                                // Fit a box of the new shape to the picture as it is turned
                                val picture = after
                                if (chosen != null && picture != null) {
                                    val ratio = cropRatio(chosen, picture.width, picture.height)!!
                                    recipe = recipe.copy(geometry = recipe.geometry.copy(crop = CropBox.centred(ratio)))
                                }
                            },
                        )
                        EditTab.FRAME -> FrameControls(recipe.polaroid) { recipe = recipe.copy(polaroid = it) }
                        EditTab.FILTERS -> Filters(recipe, favorites, usage) { recipe = it }
                        EditTab.LIGHT -> {
                            Adjust("Exposure", v.exposure) { set(v.copy(exposure = it)) }
                            Adjust("Contrast", v.contrast) { set(v.copy(contrast = it)) }
                            Adjust("Highlights", v.highlights) { set(v.copy(highlights = it)) }
                            Adjust("Shadows", v.shadows) { set(v.copy(shadows = it)) }
                            Adjust("Whites", v.whites) { set(v.copy(whites = it)) }
                            Adjust("Blacks", v.blacks) { set(v.copy(blacks = it)) }
                        }
                        EditTab.COLOR -> {
                            Adjust("Temp", v.temperature) { set(v.copy(temperature = it)) }
                            Adjust("Tint", v.tint) { set(v.copy(tint = it)) }
                            Adjust("Vibrance", v.vibrance) { set(v.copy(vibrance = it)) }
                            Adjust("Saturation", v.saturation) { set(v.copy(saturation = it)) }
                        }
                        EditTab.EFFECTS -> {
                            Adjust("Texture", v.texture) { set(v.copy(texture = it)) }
                            Adjust("Clarity", v.clarity) { set(v.copy(clarity = it)) }
                            Adjust("Dehaze", v.dehaze) { set(v.copy(dehaze = it)) }
                        }
                        EditTab.DETAIL -> {
                            Adjust("Sharpening", v.sharpening, 0) { set(v.copy(sharpening = it)) }
                            Text(
                                "Sharpening is finest at full size, so it looks fainter here than in the saved photo.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverText,
                            )
                        }
                        EditTab.WATERMARK -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Add watermark", color = IvoryWhite, modifier = Modifier.weight(1f))
                                Switch(checked = marked, onCheckedChange = { marked = it })
                            }
                            if (marked) WatermarkOptions(mark, { mark = it }, showSample = false)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            ) {
                EditTab.entries.forEach {
                    TextButton(onClick = { tab = it }) {
                        Text(it.label, color = if (it == tab) LumaGoldBright else SilverText)
                    }
                }
            }
        }
    }
}

@Composable
private fun Adjust(label: String, value: Int, lowest: Int = -100, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = IvoryWhite, modifier = Modifier.weight(0.3f))
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = lowest.toFloat()..100f,
            modifier = Modifier.weight(0.55f).height(34.dp),
            colors = SliderDefaults.colors(thumbColor = LumaGoldBright, activeTrackColor = LumaGold),
        )
        // Tap the number to put this one back
        Text(
            text = if (value > 0) "+$value" else "$value",
            style = MaterialTheme.typography.labelMedium,
            color = LumaGoldBright,
            modifier = Modifier.weight(0.15f).clickable { onChange(0) },
        )
    }
}

@Composable
private fun Filters(
    recipe: EditRecipe,
    favorites: Set<String>,
    usage: Map<String, Int>,
    onChange: (EditRecipe) -> Unit,
) {
    var category by remember { mutableStateOf(FilterCategory.CAMERA) }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        FilterCategory.entries.forEach {
            TextButton(onClick = { category = it }) {
                Text(it.label, color = if (it == category) LumaGoldBright else SilverText)
            }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterCatalog.filtersFor(category, favorites, usage).forEach { filter ->
            val chosen = filter.id == recipe.filter.id
            Text(
                text = filter.name,
                style = MaterialTheme.typography.labelMedium,
                color = if (chosen) ObsidianBlack else IvoryWhite,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (chosen) LumaGoldBright else ObsidianBlack)
                    .clickable { onChange(recipe.copy(filter = filter)) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
    if (recipe.filter.id != FilterCatalog.DEFAULT_FILTER.id) {
        Adjust("Intensity", (recipe.intensity * 100).roundToInt(), 0) { onChange(recipe.copy(intensity = it / 100f)) }
    }
}

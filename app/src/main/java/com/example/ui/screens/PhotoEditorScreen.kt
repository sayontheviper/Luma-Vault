package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlin.math.sqrt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrandingWatermark
import androidx.compose.material.icons.rounded.ChangeHistory
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.FilterFrames
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lens
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Palette
import com.example.ui.components.IosSlider
import com.example.ui.components.IosSpinner
import com.example.ui.components.IosSwitch
import com.example.ui.components.bouncyClick
import com.example.ui.components.frostedBackdrop
import com.example.ui.components.iosGlass
import com.example.ui.components.GlassLabel
import com.example.ui.components.GlassPill
import com.example.ui.components.GlassStrip
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SilverText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class EditTab(val label: String, val icon: ImageVector) {
    CROP("Crop", Icons.Rounded.Crop),
    FRAME("Frame", Icons.Rounded.FilterFrames),
    FILTERS("Filters", Icons.Rounded.FilterVintage),
    LIGHT("Light", Icons.Rounded.LightMode),
    COLOR("Color", Icons.Rounded.Palette),
    MIXER("Mixer", Icons.Rounded.Tune),
    GRADING("Grading", Icons.Rounded.Lens),
    EFFECTS("Effects", Icons.Rounded.AutoAwesome),
    DETAIL("Detail", Icons.Rounded.ChangeHistory),
    WATERMARK("Watermark", Icons.Rounded.BrandingWatermark),
}

/** The longest preview: enough for a phone screen, small enough to redraw as a slider moves. */
private const val PREVIEW_PIXELS = 1_600_000L

/** Drawn while a control is moving, a quarter of the work; the sharp one follows once it rests. */
private const val DRAFT_PIXELS = 400_000L
private const val SETTLE_MS = 140L

/** A drawn preview; a new [look] (turned, framed, filtered) fades in, the rest updates in place. */
private class Rendered(val picture: ImageBitmap, val look: String)

/** Crop, frames, filters, light, colour, effects, detail and watermark for a photo already taken. */
@Composable
fun PhotoEditorScreen(
    photo: CapturedPhoto,
    favorites: Set<String>,
    usage: Map<String, Int>,
    watermark: WatermarkConfig,
    onSave: (EditRecipe, look: Bitmap?, overwrite: Boolean) -> Unit,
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
    var rendered by remember { mutableStateOf<Rendered?>(null) }
    val after = rendered?.picture
    val backdrop = remember(before) { before?.let { frostedBackdrop(it) } }
    var comparing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    var choosingSave by remember { mutableStateOf(false) }

    val latest by rememberUpdatedState(preview)
    LaunchedEffect(photo.uri) {
        try {
            val source = editor.load(photo, PREVIEW_PIXELS)
            before = source.asImageBitmap()
            val shrink = minOf(1f, sqrt(DRAFT_PIXELS.toFloat() / (source.width.toLong() * source.height)))
            val draft = Bitmap.createScaledBitmap(
                source,
                (source.width * shrink).roundToInt().coerceAtLeast(1),
                (source.height * shrink).roundToInt().coerceAtLeast(1),
                true,
            )
            // Two cores are left alone, so that the controls stay smooth while the photo is drawn
            val threads = (Runtime.getRuntime().availableProcessors() - 2).coerceAtLeast(2)

            suspend fun draw(from: Bitmap, wanted: EditRecipe) {
                val picture = withContext(Dispatchers.Default) {
                    val copy = from.copy(Bitmap.Config.ARGB_8888, true)
                    val out = editor.render(copy, wanted, photo, threads)
                    if (out !== copy) copy.recycle()
                    out.asImageBitmap()
                }
                val look = "${wanted.geometry} ${wanted.polaroid?.style} ${wanted.filter.id}"
                rendered = Rendered(picture, look)
            }

            var opening = true
            // Only the newest setting is drawn when changes come faster than they can be shown
            snapshotFlow { latest }.conflate().collect { wanted ->
                if (!opening) draw(draft, wanted)
                val moved = if (opening) null else withTimeoutOrNull(SETTLE_MS) {
                    snapshotFlow { latest }.first { it != wanted }
                }
                opening = false
                if (moved == null) draw(source, wanted)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        } catch (_: OutOfMemoryError) {
            failed = true
        }
    }

    BackHandler { if (choosingSave) choosingSave = false else onClose() }

    fun save(overwrite: Boolean) {
        choosingSave = false
        val look = after?.let { frostedBackdrop(it).asAndroidBitmap() }
        onSave(full, look, overwrite)
    }

    // The controls ride up as the editor opens
    val arrived = remember { MutableTransitionState(false) }.apply { targetState = true }
    // Remembered: a new one on every slider step would redraw the whole screen
    val base = MaterialTheme.typography
    val typography = remember(base) { base.untracked() }

    MaterialTheme(colorScheme = MaterialTheme.colorScheme, typography = typography) {
    Box(
        Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            // Nothing behind the editor should answer to touches
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
    Crossfade(backdrop, animationSpec = tween(600), label = "backdrop") { frost ->
        if (frost != null) {
            Image(frost, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
    Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassPill("Cancel", onClose)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                GlassPill(
                    text = "Reset",
                    onClick = {
                        recipe = EditRecipe()
                        marked = false
                        mark = watermark
                        shape = null
                    },
                )
            }
            GlassPill(
                text = "Save",
                onClick = { choosingSave = true },
                modifier = Modifier.testTag("editor_save"),
                enabled = after != null && !full.changesNothing,
                active = true,
            )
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
            val frame = rendered
            if (frame != null) {
                val wanted = if (comparing) before?.let { Rendered(it, "original") } ?: frame else frame
                AnimatedContent(
                    targetState = wanted,
                    contentKey = { it.look },
                    transitionSpec = {
                        (fadeIn(tween(260)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = 300f), initialScale = 0.94f))
                            .togetherWith(fadeOut(tween(180)))
                    },
                    modifier = Modifier.fillMaxSize(),
                    label = "preview",
                ) {
                    Image(it.picture, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
            } else if (failed) {
                Text("This photo can't be opened for editing", color = SilverText)
            } else {
                IosSpinner()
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
                    .iosGlass(RoundedCornerShape(14.dp), strength = 1.6f)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        AnimatedVisibility(
            visibleState = arrived,
            enter = slideInVertically(spring(dampingRatio = 0.82f, stiffness = 260f)) { it } + fadeIn(),
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .iosGlass(RoundedCornerShape(34.dp), strength = 0.7f)
                .padding(vertical = 6.dp),
        ) {
            val panel by animateDpAsState(
                when (tab) {
                    EditTab.GRADING -> 272.dp
                    EditTab.WATERMARK, EditTab.FRAME, EditTab.MIXER -> 236.dp
                    else -> 204.dp
                },
                spring(dampingRatio = 0.85f, stiffness = 320f),
                label = "panel",
            )
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    // Slides the way the lens travels
                    val way = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 320f)) { way * it / 4 } + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(tween(180)) { -way * it / 4 } + fadeOut(tween(120)))
                },
                modifier = Modifier.fillMaxWidth().height(panel),
                label = "tools",
            ) { page ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val v = recipe.values
                    fun set(values: EditValues) {
                        recipe = recipe.copy(values = values)
                    }
                    when (page) {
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
                        EditTab.MIXER -> MixerControls(v.mixer) { set(v.copy(mixer = it)) }
                        EditTab.GRADING -> GradingControls(v.grading) { set(v.copy(grading = it)) }
                        EditTab.EFFECTS -> {
                            Adjust("Texture", v.texture) { set(v.copy(texture = it)) }
                            Adjust("Clarity", v.clarity) { set(v.copy(clarity = it)) }
                            Adjust("Dehaze", v.dehaze) { set(v.copy(dehaze = it)) }
                            Adjust("Film grain", v.grain, 0) { set(v.copy(grain = it)) }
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
                                IosSwitch(checked = marked, onCheckedChange = { marked = it })
                            }
                            if (marked) WatermarkOptions(mark, { mark = it }, showSample = false)
                        }
                    }
                }
            }
            GlassStrip(
                items = EditTab.entries,
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.padding(horizontal = 8.dp),
                itemHeight = 52.dp,
            ) { it, chosen ->
                val tint by animateColorAsState(if (chosen) LumaGoldBright else IvoryWhite, label = "tab_tint")
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(it.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    Text(it.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                }
            }
        }
        }
    }
    SaveChoices(
        visible = choosingSave,
        onCopy = { save(false) },
        onOverwrite = { save(true) },
        onCancel = { choosingSave = false },
    )

    }
    }
}

/** An iOS action sheet asking how to keep the edit. */
@Composable
private fun SaveChoices(visible: Boolean, onCopy: () -> Unit, onOverwrite: () -> Unit, onCancel: () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .pointerInput(Unit) { detectTapGestures { onCancel() } },
        )
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible,
            enter = slideInVertically(spring(dampingRatio = 0.82f, stiffness = 320f)) { it } + fadeIn(),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(160)),
        ) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.background(ObsidianBlack.copy(alpha = 0.7f), RoundedCornerShape(22.dp)).iosGlass()) {
                    SheetRow("Save as new copy", IvoryWhite, "editor_save_copy", onCopy)
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.2f)))
                    SheetRow("Overwrite original", Color(0xFFFF6961), "editor_overwrite", onOverwrite)
                }
                Box(Modifier.background(ObsidianBlack.copy(alpha = 0.7f), RoundedCornerShape(22.dp)).iosGlass()) {
                    SheetRow("Cancel", LumaGoldBright, "editor_save_cancel", onCancel)
                }
            }
        }
    }
}

@Composable
private fun SheetRow(text: String, colour: Color, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().testTag(tag).bouncyClick(onClick = onClick).height(56.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = colour)
    }
}

private fun Typography.untracked(): Typography {
    fun TextStyle.plain() = copy(letterSpacing = 0.sp)
    return copy(
        bodyLarge = bodyLarge.plain(),
        bodyMedium = bodyMedium.plain(),
        bodySmall = bodySmall.plain(),
        titleLarge = titleLarge.plain(),
        labelLarge = labelLarge.plain(),
        labelMedium = labelMedium.plain(),
        labelSmall = labelSmall.plain(),
    )
}

@Composable
internal fun Adjust(
    label: String,
    value: Int,
    lowest: Int = -100,
    highest: Int = 100,
    rest: Int = 0,
    signed: Boolean = true,
    onChange: (Int) -> Unit,
) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.labelLarge, color = IvoryWhite, modifier = Modifier.weight(1f))
            // Tap the number to put this one back
            Text(
                text = if (signed && value > 0) "+$value" else "$value",
                style = MaterialTheme.typography.labelLarge,
                color = if (value == rest) SilverText else LumaGoldBright,
                modifier = Modifier.bouncyClick { onChange(rest) }.padding(horizontal = 6.dp),
            )
        }
        IosSlider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = lowest.toFloat()..highest.toFloat(),
            origin = rest.toFloat(),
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
    GlassStrip(FilterCategory.entries, category, { category = it }) { it, chosen -> GlassLabel(it.label, chosen) }
    GlassStrip(
        items = FilterCatalog.filtersFor(category, favorites, usage),
        selected = recipe.filter,
        onSelect = { onChange(recipe.copy(filter = it)) },
    ) { filter, chosen -> GlassLabel(filter.name, chosen) }
    if (recipe.filter.id != FilterCatalog.DEFAULT_FILTER.id) {
        Adjust("Intensity", (recipe.intensity * 100).roundToInt(), 0) { onChange(recipe.copy(intensity = it / 100f)) }
    }
    if (recipe.canFade) {
        Adjust("Fade", recipe.fade, 0) { onChange(recipe.copy(fade = it)) }
    }
}

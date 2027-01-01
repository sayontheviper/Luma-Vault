package com.example.ui.screens

import com.example.model.LightingMode
import android.view.TextureView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.camera.SceneDetector
import kotlinx.coroutines.delay
import com.example.camera.Fade
import com.example.model.canFade
import com.example.ui.components.IosSlider
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.testTag
import com.example.model.GridOverlayStyle
import com.example.ui.components.turnsWithPhone
import kotlin.math.roundToInt
import com.example.ui.components.turnsWithRoom
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.spring
import com.example.ui.components.turnedPanel
import com.example.ui.components.LocalPhoneTurn
import com.example.model.AspectRatioOption
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.animateFloatAsState
import kotlin.math.abs
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import android.graphics.ColorMatrixColorFilter
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.example.ui.components.panelExit
import com.example.ui.components.panelEnter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import android.graphics.RenderEffect as AndroidRenderEffect
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.ActivePanel
import com.example.model.CameraUiState
import com.example.camera.PresetLuts
import com.example.model.FilterCatalog
import com.example.ui.components.BottomControlDock
import com.example.ui.components.FilterDrawer
import com.example.ui.components.FramingPanel
import com.example.ui.components.OpticalTelemetryRibbon
import com.example.ui.components.ProScreen
import com.example.ui.components.SettingsSheet
import com.example.ui.components.StylesPanel
import com.example.ui.components.TopControlBar
import com.example.ui.components.ViewfinderOverlays
import com.example.ui.components.liquidGlass
import com.example.ui.theme.LumaGoldBright
import com.example.ui.theme.ObsidianBlack
import com.example.viewmodel.CameraViewModel

@Composable
fun CameraScreen(
    uiState: CameraUiState,
    viewModel: CameraViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    val roll = viewModel.rollAngle.collectAsStateWithLifecycle()

    // Exposures of many seconds must not be cut short by the screen timing out
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val fading = if (uiState.selectedFilter.canFade) uiState.filterFade else 0

    // Economy mode shows the camera on its own surface, which is far lighter to draw. Colour
    // effects can only be laid over the other kind, so that is used while one is on.
    val tinted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (!uiState.palette.isNeutral ||
        (uiState.selectedFilter.id != FilterCatalog.DEFAULT_FILTER.id && uiState.filterIntensity > 0.01f) || fading > 0)
    val previewMode = if (uiState.economyMode && !tinted) {
        PreviewView.ImplementationMode.PERFORMANCE
    } else {
        PreviewView.ImplementationMode.COMPATIBLE
    }
    val previewView = remember {
        PreviewView(context).apply {
            // COMPATIBLE mode uses TextureView so live Android 12+ RenderEffect ColorMatrix filters
            // render directly onto the real-time camera preview at 60fps!
            implementationMode = previewMode
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val shutterPulse = remember { Animatable(0f) }

    LaunchedEffect(uiState.flashShutterPulse) {
        if (uiState.flashShutterPulse > 0L) {
            shutterPulse.snapTo(1f)
            shutterPulse.animateTo(0f, animationSpec = tween(220))
        }
    }

    LaunchedEffect(lifecycleOwner, previewView) {
        viewModel.bindCamera(lifecycleOwner, previewView)
    }

    // AI Scene looks at a small copy of the viewfinder now and then, only while it can apply
    val watching = uiState.aiApplies && !uiState.showGallery
    LaunchedEffect(watching, lifecycleOwner, previewView) {
        viewModel.clearScene()
        if (!watching) return@LaunchedEffect
        SceneDetector().use { detector ->
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(SCENE_EVERY_MS)
                    // Read small straight from the texture, which is far cheaper than a full frame
                    val sample = (previewView.getChildAt(0) as? TextureView)?.getBitmap(240, 320) ?: continue
                    val quarter = (viewModel.cameraEngine.controlTurn.value / 90f).roundToInt()
                    val rotation = ((-quarter % 4 + 4) % 4) * 90
                    viewModel.onSceneSample(withContext(Dispatchers.Default) { detector.detect(sample, rotation) })
                }
            }
        }
    }

    // Surface, preview size and frame rate only change when the camera is connected again
    var connectedAs by remember { mutableStateOf(previewMode to uiState.economyMode) }
    LaunchedEffect(previewMode, uiState.economyMode) {
        val wanted = previewMode to uiState.economyMode
        if (connectedAs != wanted) {
            connectedAs = wanted
            previewView.implementationMode = previewMode
            viewModel.bindCamera(lifecycleOwner, previewView)
        }
    }

    DisposableEffect(lifecycleOwner) {
        viewModel.startHorizonSensor()
        onDispose { viewModel.stopHorizonSensor() }
    }

    // Intercept system back when an overlay panel is open
    BackHandler(enabled = uiState.activePanel != ActivePanel.NONE || uiState.proMode) {
        if (uiState.proMode) viewModel.exitProMode() else viewModel.closePanels()
    }
    // Gesture handlers outlive recompositions, so they read the state through this
    val latest by rememberUpdatedState(uiState)

    val hasActiveFilter = uiState.selectedFilter.id != FilterCatalog.DEFAULT_FILTER.id &&
        uiState.filterIntensity > 0.01f

    // Real-time preview effect: full lookup table on Android 13+, approximate matrix on 12
    val lutTable by produceState<ByteArray?>(null, uiState.selectedFilter) {
        val filter = uiState.selectedFilter
        value = if (filter.id == FilterCatalog.DEFAULT_FILTER.id) null
        else withContext(Dispatchers.IO) { runCatching { PresetLuts.load(context, filter) }.getOrNull() }
    }
    val filterEffect = remember(lutTable, uiState.selectedFilter, uiState.filterIntensity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !hasActiveFilter) {
            null
        } else {
        val table = lutTable
        val exact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && table != null) {
            runCatching { PresetLuts.previewEffect(table, uiState.filterIntensity) }.getOrNull()
        } else {
            null
        }
        (exact ?: AndroidRenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(
                FilterCatalog.blendedMatrix(uiState.selectedFilter, uiState.filterIntensity)
            )
        ))
        }
    }
    val previewEffect = remember(filterEffect, uiState.palette, fading) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            null
        } else {
            val paletteEffect = if (uiState.palette.isNeutral) null else {
                AndroidRenderEffect.createColorFilterEffect(
                    ColorMatrixColorFilter(uiState.palette.matrix())
                )
            }
            var combined = if (filterEffect != null && paletteEffect != null) {
                AndroidRenderEffect.createChainEffect(filterEffect, paletteEffect)
            } else {
                filterEffect ?: paletteEffect
            }
            // The fade goes over the look, as it does on the saved photo
            if (fading > 0) {
                val wash = AndroidRenderEffect.createColorFilterEffect(ColorMatrixColorFilter(Fade(fading).matrix()))
                combined = combined?.let { AndroidRenderEffect.createChainEffect(wash, it) } ?: wash
            }
            combined?.asComposeRenderEffect()
        }
    }

    val turn by viewModel.cameraEngine.controlTurn.collectAsStateWithLifecycle()
    val angle = animateFloatAsState(
        turn, spring(dampingRatio = 0.82f, stiffness = 220f), label = "turn",
    )
    // Which side the phone lies on, following the turn as it happens: -1, 0 or 1
    val side by remember {
        derivedStateOf {
            val quarter = (((angle.value / 90f).roundToInt() % 4) + 4) % 4
            when (quarter) { 1 -> 1; 3 -> -1; else -> 0 }
        }
    }

    CompositionLocalProvider(LocalPhoneTurn provides angle) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBlack)
            // Two fingers zoom; one finger slid sideways changes the option that is open
            .pointerInput(uiState.isCameraReady) {
                val stepWidth = 56.dp.toPx()
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moved = Offset.Zero
                    var zoomed = false
                    var stepped = false
                    do {
                        val event = awaitPointerEvent()
                        // Sliders, lists and buttons above have first claim on a drag
                        if (event.changes.any { it.isConsumed }) break
                        if (event.changes.count { it.pressed } > 1) {
                            zoomed = true
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) viewModel.setZoomRatio(latest.currentZoomRatio * zoom)
                            event.changes.forEach { it.consume() }
                        } else if (!zoomed) {
                            moved += event.calculatePan()
                            if (abs(moved.x) > viewConfiguration.touchSlop && abs(moved.x) > abs(moved.y)) {
                                event.changes.forEach { it.consume() }
                                if (!stepped && abs(moved.x) > stepWidth) {
                                    stepped = true
                                    viewModel.swipeViewfinder(if (moved.x < 0) 1 else -1)
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            // A tap beside the picture closes whatever is open
            .pointerInput(Unit) { detectTapGestures { viewModel.closePanels() } },
    ) {
        // The window onto the camera has the shape of the photo that will be saved
        val screenShape = maxWidth / maxHeight
        SideEffect { viewModel.viewportRatio = screenShape }
        val option = uiState.aspectRatio
        val shape = if (option == AspectRatioOption.FULL) screenShape else option.ratioWidth / option.ratioHeight
        val viewWidth = minOf(maxWidth, maxHeight * shape)
        val viewHeight = viewWidth / shape
        // The camera's frame is 4:3 (upright here); it covers the window and the rest is cut off
        val frameWidth = maxOf(viewWidth, viewHeight * SENSOR_SHAPE)
        val frameHeight = frameWidth / SENSOR_SHAPE
        val top = (maxHeight - viewHeight) * 0.36f

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = top)
                .size(viewWidth, viewHeight)
                .clipToBounds()
                .pointerInput(option) {
                    detectTapGestures { offset ->
                        if (latest.activePanel != ActivePanel.NONE) {
                            viewModel.closePanels()
                        } else if (size.width > 0 && size.height > 0) {
                            viewModel.onTapToFocus(
                                normX = offset.x / size.width.toFloat(),
                                normY = offset.y / size.height.toFloat(),
                                absX = offset.x + (frameWidth.toPx() - size.width) / 2f,
                                absY = offset.y + (frameHeight.toPx() - size.height) / 2f,
                                previewView = previewView,
                            )
                        }
                    }
                },
        ) {
            // Colour effects apply to the preview layer
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        renderEffect = previewEffect
                        clip = true
                    },
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.requiredSize(frameWidth, frameHeight),
                )
            }

            // Subtle color-wash preview fallback for API 24-30 where RenderEffect isn't supported
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && hasActiveFilter) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Color(uiState.selectedFilter.swatchStartHex)
                                .copy(alpha = (0.14f * uiState.filterIntensity).coerceIn(0f, 0.2f))
                        )
                )
            }

            // Older phones can't recolour the preview, so the fade is a pale wash there
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && fading > 0) {
                Box(Modifier.fillMaxSize().background(Color(0xFFD0D0D0).copy(alpha = 0.3f * fading / 100f)))
            }

            // Grids, level and focus ring, drawn over the picture itself
            ViewfinderOverlays(
                aspectRatio = uiState.aspectRatio,
                gridStyle = uiState.gridStyle,
                guideOrientation = uiState.guideOrientation,
                spiral = uiState.spiral,
                phoneTurns = (((turn / 90f).roundToInt() % 4) + 4) % 4,
                showHorizonLevel = uiState.showHorizonLevel,
                rollAngle = { roll.value },
                focusX = uiState.focusPointX,
                focusY = uiState.focusPointY,
                showFocusReticle = uiState.showFocusReticle,
                shutterPulseAlpha = shutterPulse.value,
                leaks = uiState.selectedFilter.leaks,
                leakStrength = uiState.filterIntensity * (1f - fading / 400f),
            )
        }

        // 3. Floating Edge-to-Edge Liquid Glass Chrome. Pro mode has a screen of its own.
        AnimatedContent(
            targetState = uiState.proMode,
            transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) },
            label = "pro",
        ) { pro -> if (pro) {
            ProScreen(uiState = uiState, viewModel = viewModel)
        } else Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TopControlBar(
                uiState = uiState,
                onCycleFlash = viewModel::cycleFlashMode,
                onToggleFramingPanel = { viewModel.togglePanel(ActivePanel.FRAMING) },
                onCycleResolution = viewModel::cycleResolutionMode,
                onOpenFavorites = viewModel::toggleFavorites,
                onToggleMirror = viewModel::toggleMirrorFrontPhotos,
                onOpenSettings = { viewModel.togglePanel(ActivePanel.SETTINGS) },
                onSetAiScene = viewModel::setAiScene,
                onToggleHdr = viewModel::toggleHdr,
            )

            // Center flexible space (shows exposure trim chip if user tapped to focus)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                // Lens readout and messages, along whichever edge is now the top
                Column(
                    modifier = Modifier
                        .align(
                            when (side) {
                                1 -> Alignment.CenterEnd
                                -1 -> Alignment.CenterStart
                                else -> Alignment.TopCenter
                            }
                        )
                        .turnsWithRoom(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    OpticalTelemetryRibbon(uiState = uiState)

                    // Transient Liquid Glass Status Toast Pill
                    var toast by remember { mutableStateOf("") }
                    uiState.statusMessage?.let { toast = it }
                    AnimatedVisibility(
                        visible = uiState.statusMessage != null,
                        enter = fadeIn() + slideInVertically { -it / 2 },
                        exit = fadeOut() + slideOutVertically { -it / 2 },
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .liquidGlass(shape = RoundedCornerShape(18.dp), active = true)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = toast,
                                style = MaterialTheme.typography.labelMedium,
                                color = LumaGoldBright,
                            )
                        }
                    }
                }

                // Small switches for the spiral, in a corner of the picture
                androidx.compose.animation.AnimatedVisibility(
                    visible = uiState.gridStyle == GridOverlayStyle.SPIRAL,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpiralSwitch(Icons.Outlined.RotateRight, "Turn spiral", "spiral_turn", viewModel::turnSpiral)
                        SpiralSwitch(Icons.Outlined.Flip, "Switch spiral direction", "spiral_direction", viewModel::mirrorSpiral)
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = uiState.showFocusReticle && uiState.exposureRangeMax > uiState.exposureRangeMin,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(if (side == 1) Alignment.CenterStart else Alignment.CenterEnd)
                        .padding(horizontal = 14.dp)
                        .turnsWithRoom(),
                ) {
                    Row(
                        modifier = Modifier
                            .liquidGlass(shape = RoundedCornerShape(22.dp))
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                            .widthIn(max = 170.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WbSunny,
                            contentDescription = "Exposure",
                            tint = LumaGoldBright,
                            modifier = Modifier.size(16.dp),
                        )
                        IosSlider(
                            value = uiState.exposureCompensationIndex.toFloat(),
                            onValueChange = { viewModel.setExposureCompensation(it.roundToInt()) },
                            valueRange = uiState.exposureRangeMin.toFloat()..uiState.exposureRangeMax.toFloat(),
                            origin = 0f,
                        )
                    }
                }

            // Beauty strength, while that mode is chosen and no panel is in the way
                androidx.compose.animation.AnimatedVisibility(
                    visible = uiState.lighting == LightingMode.BEAUTY && uiState.activePanel == ActivePanel.NONE,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).turnsWithRoom(),
                ) {
                    Row(
                        modifier = Modifier
                            .liquidGlass(shape = RoundedCornerShape(22.dp))
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .widthIn(max = 220.dp)
                            .testTag("beauty_strength"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("${uiState.beautyStrength}", style = MaterialTheme.typography.labelMedium, color = LumaGoldBright)
                        IosSlider(
                            value = uiState.beautyStrength.toFloat(),
                            onValueChange = { viewModel.setBeautyStrength(it.roundToInt()) },
                            valueRange = 0f..100f,
                        )
                    }
                }

            // Expandable Liquid Glass Drawers (centered cleanly with max width for tablets)
            Box(
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier
                    // Turned sideways, a panel stands along the edge that is now the bottom
                    .align(
                        when (side) {
                            1 -> Alignment.CenterStart
                            -1 -> Alignment.CenterEnd
                            else -> Alignment.BottomCenter
                        }
                    )
                    .widthIn(max = 560.dp)
                    .then(if (side == 0) Modifier.fillMaxWidth() else Modifier)
                    .padding(horizontal = 12.dp),
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = uiState.activePanel == ActivePanel.FRAMING,
                    enter = panelEnter,
                    exit = panelExit,
                ) {
                    FramingPanel(
                        modifier = Modifier.turnedPanel(angle).keepTaps(),
                        aspectRatio = uiState.aspectRatio,
                        gridStyle = uiState.gridStyle,
                        guideOrientation = uiState.guideOrientation,
                        spiral = uiState.spiral,
                        showHorizonLevel = uiState.showHorizonLevel,
                        onSelectAspectRatio = viewModel::setAspectRatio,
                        onSelectGridStyle = viewModel::setGridStyle,
                        onRotateGuide = viewModel::cycleGuideOrientation,
                        onSetHorizonLevel = viewModel::setShowHorizonLevel,
                        onClose = viewModel::closePanels,
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = uiState.activePanel == ActivePanel.FILTERS,
                    enter = panelEnter,
                    exit = panelExit,
                ) {
                    FilterDrawer(
                        modifier = Modifier.turnedPanel(angle).keepTaps(),
                        selectedCategory = uiState.selectedCategory,
                        selectedFilter = uiState.selectedFilter,
                        intensity = uiState.filterIntensity,
                        fade = uiState.filterFade,
                        favorites = uiState.favoriteFilters,
                        usage = uiState.filterUsage,
                        onToggleFavorite = viewModel::toggleFavorite,
                        onSelectCategory = viewModel::selectFilterCategory,
                        onSelectFilter = viewModel::selectFilter,
                        onIntensityChange = viewModel::setFilterIntensity,
                        onFadeChange = viewModel::setFilterFade,
                        onClose = viewModel::closePanels,
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = uiState.activePanel == ActivePanel.PALETTE,
                    enter = panelEnter,
                    exit = panelExit,
                ) {
                    StylesPanel(
                        modifier = Modifier.turnedPanel(angle).keepTaps(),
                        palette = uiState.palette,
                        onChange = viewModel::setPalette,
                        onStepStyle = viewModel::stepStyle,
                        onClose = viewModel::closePanels,
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = uiState.activePanel == ActivePanel.SETTINGS,
                    enter = panelEnter,
                    exit = panelExit,
                ) {
                    SettingsSheet(
                        modifier = Modifier.turnedPanel(angle).keepTaps(),
                        uiState = uiState,
                        onToggleMirror = viewModel::toggleMirrorFrontPhotos,
                        onSelectProfile = viewModel::setProcessingProfile,
                        onSelectGrid = viewModel::setGridStyle,
                        onSetHorizon = viewModel::setShowHorizonLevel,
                        onSetWatermark = viewModel::setAddWatermark,
                        onChangeWatermark = viewModel::setWatermark,
                        onPickWatermarkImage = viewModel::importWatermarkImage,
                        onSetHeic = viewModel::setSaveHeic,
                        onSetHaptics = viewModel::setEnableShutterHaptics,
                        onSetSounds = viewModel::setSoundsEnabled,
                        onSetVolumeShutter = viewModel::setVolumeShutter,
                        onSetBurstDetail = viewModel::setBurstDetail,
                        onSetEconomy = viewModel::setEconomyMode,
                        onUpdate = viewModel::onUpdateButton,
                        onSetAccent = viewModel::setAccent,
                        onStepAccent = viewModel::stepAccent,
                        onClose = viewModel::closePanels,
                    )
                }
            }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Primary Bottom Shutter Dock
            BottomControlDock(
                uiState = uiState,
                onSelectLens = viewModel::selectLens,
                onSelectLighting = viewModel::selectLighting,
                onStepLens = viewModel::stepLens,
                onToggleFilters = { viewModel.togglePanel(ActivePanel.FILTERS) },
                onToggleStyles = { viewModel.togglePanel(ActivePanel.PALETTE) },
                onOpenPro = viewModel::enterProMode,
                onCapture = viewModel::capturePhoto,
                onSwitchCamera = viewModel::switchCameraFacing,
                onOpenGallery = viewModel::openGallery,
                modifier = Modifier.widthIn(max = 560.dp),
            )
        } }
    }
    }
}

private const val SCENE_EVERY_MS = 1_500L

private fun Modifier.keepTaps() = pointerInput(Unit) { detectTapGestures { } }

/** Width over height of the camera frame with the phone upright. */
private const val SENSOR_SHAPE = 3f / 4f

@Composable
private fun SpiralSwitch(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    Box(modifier = Modifier.liquidGlass(shape = CircleShape)) {
        IconButton(onClick = onClick, modifier = Modifier.size(42.dp).testTag(tag)) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = LumaGoldBright,
                modifier = Modifier.size(20.dp).turnsWithPhone(),
            )
        }
    }
}

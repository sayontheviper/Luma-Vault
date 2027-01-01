package com.example.viewmodel

import android.util.Log
import com.example.data.PhotoImport
import android.graphics.Bitmap
import com.example.data.PhotoVersions
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.widget.Toast
import com.example.model.FilterCatalog
import com.example.model.ColorStyle
import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.view.Display
import android.view.Surface
import android.hardware.display.DisplayManager
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.example.camera.Scene
import com.example.camera.CameraEngine
import com.example.camera.Feedback
import com.example.camera.Feedback.Cue
import com.example.camera.HardwareLensDetector
import com.example.data.AppRelease
import com.example.camera.EditRecipe
import com.example.camera.PhotoEditor
import com.example.model.FilterUsage
import com.example.model.SpiralGuide
import com.example.data.AppUpdater
import com.example.model.UpdateAction
import com.example.model.UpdateState
import com.example.camera.PhotoProcessor
import com.example.camera.ProcessingQueue
import com.example.camera.DeviceTier
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentTheme
import com.example.data.CameraPreferences
import com.example.data.GalleryRepository
import com.example.model.ActivePanel
import com.example.model.AspectRatioOption
import com.example.model.CameraFilter
import com.example.model.CameraUiState
import com.example.model.ColorPalette
import com.example.model.LightingMode
import com.example.model.ProSettings
import com.example.model.CapturedPhoto
import com.example.model.FilterCategory
import com.example.model.FlashModeOption
import com.example.model.GridOverlayStyle
import com.example.model.HardwareLens
import com.example.model.PhotoProcessingProfile
import com.example.model.ResolutionMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.atan2

private const val BURST_FRAMES = 3
private const val ECONOMY_BURST_FRAMES = 2
/** Between 28mm and 35mm on a usual main lens. */
private const val MERGE_FROM_ZOOM = 1.3f

class CameraViewModel(application: Application) : AndroidViewModel(application), SensorEventListener {

    private val appContext: Context = application.applicationContext
    private val preferences = CameraPreferences(appContext)
    private val galleryRepo = GalleryRepository(appContext)
    val cameraEngine = CameraEngine(appContext)
    private val feedback = Feedback(appContext)

    /** Width over height of the viewfinder, so photos from any trigger are cropped to match. */
    var viewportRatio = 9f / 16f

    private val _uiState = MutableStateFlow(CameraUiState(economyMode = DeviceTier.economy(application)))
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val _roll = MutableStateFlow(0f)
    /** Tilt for the level line. Kept apart from [uiState] because it changes many times a second. */
    val rollAngle: StateFlow<Float> = _roll.asStateFlow()

    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var focusHideJob: Job? = null
    private var statusClearJob: Job? = null
    private var lastLifecycleOwner: LifecycleOwner? = null
    private var lastPreviewView: PreviewView? = null

    init {
        followQueue()
        viewModelScope.launch {
            // 1. Load saved user preferences
            val prefs = preferences.prefsFlow.first()
            feedback.soundsOn = prefs.soundsEnabled
            feedback.hapticsOn = prefs.enableShutterHaptics
            Accent.current = prefs.accent

            // 2. Detect real hardware lenses
            val lensInfo = HardwareLensDetector.detectAllLenses(appContext)

            // Choose primary rear 1x lens by default
            val defaultRear = lensInfo.rearLenses.firstOrNull { it.zoomRatio in 0.9f..1.1f }
                ?: lensInfo.rearLenses.firstOrNull()

            _uiState.update { state ->
                state.copy(
                    mirrorFrontPhotos = prefs.mirrorFrontPhotos,
                    palette = prefs.palette,
                    favoriteFilters = prefs.favoriteFilters,
                    vaultColumns = prefs.vaultColumns,
                    filterUsage = prefs.filterUsage,
                    aspectRatio = prefs.aspectRatio,
                    resolutionMode = prefs.resolutionMode,
                    processingProfile = prefs.processingProfile,
                    gridStyle = prefs.gridStyle,
                    guideOrientation = prefs.guideOrientation,
                    spiral = prefs.spiral,
                    showHorizonLevel = prefs.showHorizonLevel,
                    addWatermark = prefs.addWatermark,
                    watermark = prefs.watermark,
                    saveHeic = prefs.saveHeic,
                    aiScene = prefs.aiScene,
                    hdr = prefs.hdr,
                    beautyStrength = prefs.beautyStrength,
                    enableShutterHaptics = prefs.enableShutterHaptics,
                    soundsEnabled = prefs.soundsEnabled,
                    volumeShutter = prefs.volumeShutter,
                    burstDetail = prefs.burstDetail,
                    rearLenses = lensInfo.rearLenses,
                    frontLenses = lensInfo.frontLenses,
                    activeLens = defaultRear,
                    currentZoomRatio = defaultRear?.zoomRatio ?: 1f,
                )
            }
            // The viewfinder may have bound before the lenses and settings were known
            rebindCurrentCamera()

            // 3. Load recent photos saved inside DCIM/LumaVault
            refreshGallery()
        }
    }

    fun startHorizonSensor() {
        cameraEngine.setOrientationTracking(true)
        accelerometer?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stopHorizonSensor() {
        cameraEngine.setOrientationTracking(false)
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        if (!_uiState.value.showHorizonLevel) return

        val rotation = appContext.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

        val ax = event.values[0]
        val ay = event.values[1]
        val remappedX: Float
        val remappedY: Float
        when (rotation) {
            Surface.ROTATION_90 -> { remappedX = -ay; remappedY = ax }
            Surface.ROTATION_180 -> { remappedX = -ax; remappedY = -ay }
            Surface.ROTATION_270 -> { remappedX = ay; remappedY = -ax }
            else -> { remappedX = ax; remappedY = ay }
        }

        // Ignore near-flat device tilt where roll is meaningless
        if (kotlin.math.abs(remappedX) < 0.8f && kotlin.math.abs(remappedY) < 0.8f) return
        val rawAngle = Math.toDegrees(atan2(remappedX.toDouble(), remappedY.toDouble())).toFloat()
        // Averaged the short way round, since the angle jumps from 180 to -180 upside down
        val previous = _roll.value
        val turn = (rawAngle - previous + 540f) % 360f - 180f
        val smoothed = (previous + turn * 0.2f + 540f) % 360f - 180f
        _roll.value = smoothed
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        lastLifecycleOwner = lifecycleOwner
        lastPreviewView = previewView
        rebindCurrentCamera()
    }

    private fun rebindCurrentCamera() {
        val owner = lastLifecycleOwner ?: return
        val preview = lastPreviewView ?: return
        val state = _uiState.value

        viewModelScope.launch {
            try {
                val telemetry = cameraEngine.bindCamera(
                    lifecycleOwner = owner,
                    previewView = preview,
                    lens = state.activeLens,
                    isFrontCamera = state.isFrontCamera,
                    resolutionMode = state.resolutionMode,
                    flashMode = state.flashMode,
                )
                _uiState.update {
                    it.copy(
                        isCameraReady = true,
                        minZoomRatio = telemetry.minZoomRatio,
                        maxZoomRatio = telemetry.maxZoomRatio,
                        exposureRangeMin = telemetry.exposureMin,
                        exposureRangeMax = telemetry.exposureMax,
                        captureMegapixels = telemetry.captureMegapixels,
                        proCapabilities = telemetry.pro,
                    )
                }
                // Binding starts at the lens's own zoom; bring back 28mm, 35mm or a pinched zoom
                cameraEngine.setZoomRatio(_uiState.value.currentZoomRatio)
                if (telemetry.physicalLensRefused) {
                    showStatus("This phone won't open that lens to apps · using zoom")
                }
            } catch (e: Exception) {
                showStatus("Camera unavailable: ${e.localizedMessage ?: "error"}")
            }
        }
    }

    fun selectLighting(lighting: LightingMode) {
        feedback.play(Cue.SELECT)
        _uiState.update { it.copy(lighting = lighting) }
        showStatus(if (lighting == LightingMode.OFF) "Lighting off" else "${lighting.title} · applied when you shoot")
    }

    fun setBeautyStrength(value: Int) {
        _uiState.update { it.copy(beautyStrength = value) }
        viewModelScope.launch { preferences.setBeautyStrength(value) }
    }

    fun switchCameraFacing() {
        feedback.play(Cue.LENS)
        _uiState.update { state ->
            val nextFront = !state.isFrontCamera
            val nextLenses = if (nextFront) state.frontLenses else state.rearLenses
            val nextLens = nextLenses.firstOrNull { it.zoomRatio in 0.9f..1.1f } ?: nextLenses.firstOrNull()
            state.copy(
                isFrontCamera = nextFront,
                activeLens = nextLens,
                currentZoomRatio = nextLens?.zoomRatio ?: 1f,
                exposureCompensationIndex = 0,
            )
        }
        rebindCurrentCamera()
        val label = if (_uiState.value.isFrontCamera) {
            if (_uiState.value.mirrorFrontPhotos) "Front · Mirror On" else "Front · Normal Photo"
        } else {
            "Rear Camera"
        }
        showStatus(label)
    }

    fun selectLens(lens: HardwareLens) {
        feedback.play(Cue.LENS)
        val state = _uiState.value
        val current = state.activeLens
        // Tapping the main lens again steps through 28mm and 35mm
        if (current != null && current.displayLabel == lens.displayLabel && current.isFrontFacing == lens.isFrontFacing) {
            val stops = state.mainLensStops(current)
            val next = stops.firstOrNull { it > state.currentZoomRatio + 0.02f } ?: stops.first()
            setZoomRatio(next)
            val now = _uiState.value
            showStatus(String.format(java.util.Locale.US, "%dmm · %.1f×", now.focalEquivalent, now.currentZoomRatio))
            return
        }
        _uiState.update { it.copy(activeLens = lens, currentZoomRatio = lens.zoomRatio) }
        val needsFullRebind = current == null ||
            current.id != lens.id ||
            current.isFrontFacing != lens.isFrontFacing ||
            current.physicalCameraId != lens.physicalCameraId ||
            current.opticalBase != lens.opticalBase ||
            current.supportsHighRes50Mp != lens.supportsHighRes50Mp

        if (needsFullRebind) {
            rebindCurrentCamera()
        } else {
            cameraEngine.setZoomRatio(lens.zoomRatio)
        }
        showStatus("${lens.displayLabel} · ${lens.equiv35mm}mm")
    }

    fun setZoomRatio(ratio: Float) {
        val clamped = ratio.coerceIn(_uiState.value.minZoomRatio, _uiState.value.maxZoomRatio)
        _uiState.update { it.copy(currentZoomRatio = clamped) }
        cameraEngine.setZoomRatio(clamped)
    }

    fun cycleAspectRatio() {
        val options = AspectRatioOption.entries
        val next = options[(options.indexOf(_uiState.value.aspectRatio) + 1) % options.size]
        setAspectRatio(next)
    }

    fun setAspectRatio(option: AspectRatioOption) {
        feedback.play(Cue.SELECT)
        _uiState.update { it.copy(aspectRatio = option) }
        viewModelScope.launch { preferences.setAspectRatio(option) }
        showStatus("Ratio: ${option.label} (${option.subtitle})")
    }

    fun cycleResolutionMode() {
        val modes = ResolutionMode.entries
        val next = modes[(modes.indexOf(_uiState.value.resolutionMode) + 1) % modes.size]
        setResolutionMode(next)
    }

    fun setResolutionMode(mode: ResolutionMode) {
        feedback.play(Cue.SELECT)
        _uiState.update { it.copy(resolutionMode = mode) }
        viewModelScope.launch { preferences.setResolutionMode(mode) }
        rebindCurrentCamera()
        val label = when (mode) {
            ResolutionMode.MP_12 -> "Default sensor output"
            ResolutionMode.MP_25 -> "2× Output (enlarged)"
        }
        showStatus(label)
    }

    fun cycleFlashMode() {
        val modes = FlashModeOption.entries
        val next = modes[(modes.indexOf(_uiState.value.flashMode) + 1) % modes.size]
        setFlashMode(next)
    }

    fun setFlashMode(mode: FlashModeOption) {
        feedback.play(Cue.SELECT)
        _uiState.update { it.copy(flashMode = mode) }
        cameraEngine.setFlashMode(mode, _uiState.value.isFrontCamera)
        val label = when (mode) {
            FlashModeOption.OFF -> "Flash Off"
            FlashModeOption.AUTO -> "Flash Auto"
            FlashModeOption.ON -> "Flash On"
            FlashModeOption.ALWAYS_ON -> "Flash Always On"
        }
        showStatus(label)
    }

    fun toggleMirrorFrontPhotos() {
        feedback.play(Cue.SELECT)
        val next = !_uiState.value.mirrorFrontPhotos
        _uiState.update { it.copy(mirrorFrontPhotos = next) }
        viewModelScope.launch { preferences.setMirrorFrontPhotos(next) }
        showStatus(if (next) "Front Mirror: ON" else "Front Normal Photo: ON")
    }

    fun setProcessingProfile(profile: PhotoProcessingProfile) {
        _uiState.update { it.copy(processingProfile = profile) }
        viewModelScope.launch { preferences.setProcessingProfile(profile) }
        showStatus("Processing: ${profile.label}")
    }

    fun setGridStyle(style: GridOverlayStyle) {
        feedback.play(Cue.SELECT)
        _uiState.update { it.copy(gridStyle = style) }
        viewModelScope.launch { preferences.setGridStyle(style) }
        showStatus("Guide: ${style.label} · ${style.subtitle}")
    }

    fun turnSpiral() = setSpiral(_uiState.value.spiral.turned(), "Spiral turned")

    fun mirrorSpiral() = setSpiral(_uiState.value.spiral.otherWay(), "Spiral direction switched")

    private fun setSpiral(spiral: SpiralGuide, message: String) {
        feedback.play(Cue.SELECT)
        _uiState.update { it.copy(spiral = spiral) }
        viewModelScope.launch { preferences.setSpiral(spiral) }
        showStatus(message)
    }

    fun cycleGuideOrientation() {
        // The panel's button serves whichever guide is chosen
        if (_uiState.value.gridStyle == GridOverlayStyle.SPIRAL) return turnSpiral()
        val next = (_uiState.value.guideOrientation + 1) % 4
        _uiState.update { it.copy(guideOrientation = next) }
        viewModelScope.launch { preferences.setGuideOrientation(next) }
        val labels = listOf("Top-Right", "Bottom-Right", "Bottom-Left", "Top-Left")
        showStatus("Guide Focus: ${labels[next]}")
    }

    fun setShowHorizonLevel(enabled: Boolean) {
        feedback.play(toggleCue(enabled))
        _uiState.update { it.copy(showHorizonLevel = enabled) }
        viewModelScope.launch { preferences.setShowHorizonLevel(enabled) }
    }

    fun toggleHdr() {
        val enabled = !_uiState.value.hdr
        feedback.play(Cue.SELECT)
        _uiState.update { it.copy(hdr = enabled) }
        showStatus(if (enabled) "HDR on · hold still while shooting" else "HDR off")
        viewModelScope.launch { preferences.setHdr(enabled) }
    }

    fun setAiScene(enabled: Boolean) {
        if (_uiState.value.economyMode) {
            showStatus("AI Scene is off in Economy Mode")
            return
        }
        feedback.play(Cue.SELECT)
        _uiState.update { it.copy(aiScene = enabled) }
        showStatus(if (enabled) "AI Scene on" else "AI Scene off")
        viewModelScope.launch { preferences.setAiScene(enabled) }
    }

    private var lastSample: Scene? = null

    /** A scene counts once two samples running agree on it, so the label doesn't flicker. */
    fun onSceneSample(found: Scene?) {
        if (found == lastSample) _uiState.update { it.copy(scene = found) }
        lastSample = found
    }

    fun clearScene() {
        lastSample = null
        _uiState.update { it.copy(scene = null) }
    }

    fun setSaveHeic(enabled: Boolean) {
        feedback.play(toggleCue(enabled))
        _uiState.update { it.copy(saveHeic = enabled) }
        viewModelScope.launch { preferences.setSaveHeic(enabled) }
    }

    fun setWatermark(config: com.example.model.WatermarkConfig) {
        _uiState.update { it.copy(watermark = config) }
        viewModelScope.launch { preferences.setWatermark(config) }
    }

    fun importWatermarkImage(uri: android.net.Uri) {
        viewModelScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.example.camera.Watermark.importImage(appContext, uri)
            }
            if (ok) {
                setAddWatermark(true)
                setWatermark(
                    _uiState.value.watermark.copy(
                        showLogo = true,
                        imageStamp = System.currentTimeMillis(),
                    )
                )
                showStatus("Image added beside your watermark")
            } else {
                showStatus("Couldn't use that image (PNG under 12 MB)")
            }
        }
    }

    fun setAddWatermark(enabled: Boolean) {
        feedback.play(toggleCue(enabled))
        _uiState.update { it.copy(addWatermark = enabled) }
        viewModelScope.launch { preferences.setAddWatermark(enabled) }
    }

    fun setEnableShutterHaptics(enabled: Boolean) {
        _uiState.update { it.copy(enableShutterHaptics = enabled) }
        viewModelScope.launch { preferences.setEnableShutterHaptics(enabled) }
        feedback.hapticsOn = enabled
        feedback.play(toggleCue(enabled))
    }

    fun setSoundsEnabled(enabled: Boolean) {
        _uiState.update { it.copy(soundsEnabled = enabled) }
        viewModelScope.launch { preferences.setSoundsEnabled(enabled) }
        feedback.soundsOn = enabled
        feedback.play(toggleCue(enabled))
    }

    fun setEconomyMode(enabled: Boolean) {
        DeviceTier.setEconomy(appContext, enabled)
        _uiState.update { it.copy(economyMode = enabled) }
        feedback.play(toggleCue(enabled))
    }

    fun setBurstDetail(enabled: Boolean) {
        _uiState.update { it.copy(burstDetail = enabled) }
        viewModelScope.launch { preferences.setBurstDetail(enabled) }
        feedback.play(toggleCue(enabled))
    }

    fun setVolumeShutter(enabled: Boolean) {
        _uiState.update { it.copy(volumeShutter = enabled) }
        viewModelScope.launch { preferences.setVolumeShutter(enabled) }
        feedback.play(toggleCue(enabled))
    }

    /** One step of the Pro dial. */
    fun dialTick() = feedback.play(Cue.DIAL)

    private fun toggleCue(on: Boolean) = if (on) Cue.SWITCH_ON else Cue.SWITCH_OFF

    fun setExposureCompensation(index: Int) {
        val clamped = index.coerceIn(_uiState.value.exposureRangeMin, _uiState.value.exposureRangeMax)
        _uiState.update { it.copy(exposureCompensationIndex = clamped) }
        cameraEngine.setExposureCompensation(clamped)
    }

    fun onTapToFocus(normX: Float, normY: Float, absX: Float, absY: Float, previewView: PreviewView) {
        _uiState.update {
            it.copy(
                focusPointX = normX.coerceIn(0.1f, 0.9f),
                focusPointY = normY.coerceIn(0.1f, 0.9f),
                showFocusReticle = true,
            )
        }
        cameraEngine.tapToFocus(previewView, absX, absY) { feedback.play(Cue.FOCUS) }
        focusHideJob?.cancel()
        focusHideJob = viewModelScope.launch {
            delay(2800)
            _uiState.update { it.copy(showFocusReticle = false) }
        }
    }

    /** Opens the Pro screen with the values last used there. */
    fun enterProMode() {
        feedback.play(Cue.PANEL_OPEN)
        cameraEngine.setProSettings(_uiState.value.pro)
        _uiState.update { it.copy(proMode = true, activePanel = ActivePanel.NONE) }
    }

    /** Leaving the Pro screen puts the camera back on automatic. */
    fun exitProMode() {
        feedback.play(Cue.PANEL_CLOSE)
        cameraEngine.setProSettings(ProSettings())
        _uiState.update { it.copy(proMode = false) }
    }

    fun setProSettings(settings: ProSettings) {
        _uiState.update { it.copy(pro = settings) }
        cameraEngine.setProSettings(settings)
    }

    fun togglePanel(panel: ActivePanel) {
        feedback.play(if (_uiState.value.activePanel == panel) Cue.PANEL_CLOSE else Cue.PANEL_OPEN)
        _uiState.update { state ->
            state.copy(activePanel = if (state.activePanel == panel) ActivePanel.NONE else panel)
        }
    }

    fun closePanels() {
        if (_uiState.value.activePanel != ActivePanel.NONE) feedback.play(Cue.PANEL_CLOSE)
        _uiState.update { it.copy(activePanel = ActivePanel.NONE) }
    }

    fun toggleFavorite(filter: CameraFilter) {
        if (filter.id == FilterCatalog.DEFAULT_FILTER.id) return
        val before = _uiState.value.favoriteFilters
        val adding = filter.id !in before
        val after = if (adding) before + filter.id else before - filter.id
        feedback.play(if (adding) Cue.SWITCH_ON else Cue.SWITCH_OFF)
        _uiState.update { it.copy(favoriteFilters = after) }
        viewModelScope.launch { preferences.setFavoriteFilters(after) }
        showStatus(if (adding) "Added to favourites" else "Removed from favourites")
    }

    /** The top bar's star: the filter drawer, opened on the favourites. */
    fun toggleFavorites() {
        val state = _uiState.value
        val showing = state.activePanel == ActivePanel.FILTERS && state.selectedCategory == FilterCategory.FAVORITES
        feedback.play(if (showing) Cue.PANEL_CLOSE else Cue.PANEL_OPEN)
        _uiState.update {
            it.copy(
                selectedCategory = FilterCategory.FAVORITES,
                activePanel = if (showing) ActivePanel.NONE else ActivePanel.FILTERS,
            )
        }
    }

    private fun countFilter(filter: CameraFilter) {
        if (filter.id == FilterCatalog.DEFAULT_FILTER.id) return
        val usage = FilterUsage.used(_uiState.value.filterUsage, filter.id)
        _uiState.update { it.copy(filterUsage = usage) }
        viewModelScope.launch { preferences.setFilterUsage(usage) }
    }

    fun selectFilterCategory(category: FilterCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun selectFilter(filter: CameraFilter) {
        feedback.play(Cue.SELECT)
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun setFilterIntensity(intensity: Float) {
        _uiState.update { it.copy(filterIntensity = intensity.coerceIn(0f, 1f)) }
    }

    fun setFilterFade(fade: Int) {
        _uiState.update { it.copy(filterFade = fade.coerceIn(0, 100)) }
    }

    private var paletteSave: kotlinx.coroutines.Job? = null

    fun setPalette(palette: ColorPalette) {
        _uiState.update { it.copy(palette = palette) }
        // A drag changes this many times a second; store it once it settles
        paletteSave?.cancel()
        paletteSave = viewModelScope.launch {
            delay(300)
            preferences.setPalette(palette)
        }
    }

    // Sliding sideways moves to the neighbouring option. None of these wrap around.

    fun stepStyle(step: Int) {
        val current = _uiState.value.palette.style
        val next = ColorStyle.entries.getOrNull(current.ordinal + step) ?: return
        feedback.play(Cue.DIAL)
        setPalette(ColorPalette(style = next))
    }

    fun stepLighting(step: Int) {
        val next = LightingMode.entries.getOrNull(_uiState.value.lighting.ordinal + step)
        if (next != null) selectLighting(next) else if (step > 0) enterProMode()
    }

    fun stepLens(step: Int) {
        val state = _uiState.value
        val lenses = state.activeLensesForFacing
        val at = lenses.indexOfFirst { it.displayLabel == state.activeLens?.displayLabel }
        if (at >= 0) lenses.getOrNull(at + step)?.let(::selectLens)
    }

    /** Through the filters of one category, then on into the next. */
    fun stepFilter(step: Int) {
        val state = _uiState.value
        var category = state.selectedCategory
        var list = FilterCatalog.filtersFor(category, state.favoriteFilters, state.filterUsage)
        var at = list.indexOfFirst { it.id == state.selectedFilter.id }.coerceAtLeast(0) + step
        if (at !in list.indices) {
            category = FilterCategory.entries.getOrNull(category.ordinal + step) ?: return
            list = FilterCatalog.filtersFor(category, state.favoriteFilters, state.filterUsage)
            // Going forward skips the new category's "None"
            at = if (step > 0) 1.coerceAtMost(list.lastIndex) else list.lastIndex
        }
        selectFilterCategory(category)
        selectFilter(list[at])
    }

    fun stepAccent(step: Int) {
        AccentTheme.entries.getOrNull(Accent.current.ordinal + step)?.let(::setAccent)
    }

    /** A sideways slide on the viewfinder changes whatever is open. */
    fun swipeViewfinder(step: Int) {
        val state = _uiState.value
        if (state.proMode) return
        when (state.activePanel) {
            ActivePanel.PALETTE -> stepStyle(step)
            ActivePanel.FILTERS -> stepFilter(step)
            ActivePanel.NONE -> stepLighting(step)
            else -> Unit
        }
    }

    fun setAccent(accent: AccentTheme) {
        if (accent == Accent.current) return
        feedback.play(Cue.SELECT)
        Accent.current = accent
        viewModelScope.launch { preferences.setAccent(accent) }
    }

    private val updater = AppUpdater(appContext)
    private var release: AppRelease? = null
    private var lastAutoCheck = 0L
    private var postponedBuild = 0

    /**
     * Looks for a newer build as the app comes to the front, at most once every half hour, and
     * offers it. Says nothing when offline or up to date.
     */
    fun checkForUpdateQuietly() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastAutoCheck != 0L && now - lastAutoCheck < 30 * 60_000L) return
        val current = _uiState.value.update
        if (current.busy || current.action != UpdateAction.CHECK) return
        lastAutoCheck = now
        viewModelScope.launch {
            val found = try {
                updater.check()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                lastAutoCheck = 0L // try again next time
                null
            } ?: return@launch
            // Settings may have started its own check or download meanwhile
            if (found.build == postponedBuild || _uiState.value.update != current) return@launch
            release = found
            _uiState.update { it.copy(updateNotes = found.notes) }
            val mb = found.sizeBytes / 1_000_000
            setUpdate("Version ${found.version} is available · $mb MB", UpdateAction.DOWNLOAD)
            _uiState.update { it.copy(offeredBuild = found.build, offeredVersion = found.version, offeredMegabytes = mb) }
        }
    }

    /** "Update later": the popup stays away until the app is started afresh. */
    fun postponeUpdate() {
        feedback.play(Cue.PANEL_CLOSE)
        postponedBuild = _uiState.value.offeredBuild ?: 0
        _uiState.update { it.copy(offeredBuild = null) }
    }

    /** The one update button: checks, then downloads, then installs. */
    fun onUpdateButton() {
        val current = _uiState.value.update
        if (current.busy) return
        feedback.play(Cue.CLICK)
        viewModelScope.launch {
            try {
                when (current.action) {
                    UpdateAction.CHECK -> {
                        setUpdate("Checking…", busy = true)
                        release = updater.check()
                        val found = release
                        _uiState.update { it.copy(updateNotes = found?.notes.orEmpty()) }
                        if (found == null) {
                            setUpdate("You have the latest version")
                        } else {
                            val mb = found.sizeBytes / 1_000_000
                            setUpdate("Version ${found.version} is available · $mb MB", UpdateAction.DOWNLOAD)
                        }
                    }
                    UpdateAction.DOWNLOAD -> {
                        val found = release ?: return@launch setUpdate("Check again")
                        setUpdate("Downloading…", UpdateAction.DOWNLOAD, busy = true)
                        updater.download(found) { percent ->
                            setUpdate("Downloading… $percent%", UpdateAction.DOWNLOAD, busy = true)
                        }
                        if (updater.signedLikeThisApp()) {
                            setUpdate("Downloaded", UpdateAction.INSTALL)
                            install()
                        } else {
                            setUpdate("This build is signed with a different key. Uninstall the app, then install it from GitHub.")
                        }
                    }
                    UpdateAction.INSTALL -> install()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                setUpdate("Couldn't update: ${e.localizedMessage ?: "no connection"}", current.action)
            }
        }
    }

    private fun install() {
        if (!updater.install()) {
            setUpdate("Allow installs for Luma Vault, come back and tap Install", UpdateAction.INSTALL)
        }
    }

    private fun setUpdate(message: String, action: UpdateAction = UpdateAction.CHECK, busy: Boolean = false) {
        _uiState.update { it.copy(update = UpdateState(message, action, busy)) }
    }

    fun capturePhoto() {
        val state = _uiState.value
        if (state.isCapturing || !state.isCameraReady) return

        val exposure = cameraEngine.longExposureNanos()
        feedback.play(Cue.SHUTTER)
        ProcessingQueue.begin(appContext)
        _uiState.update {
            it.copy(
                isCapturing = true,
                flashShutterPulse = System.currentTimeMillis(),
                exposingSeconds = exposure?.let { n -> n / 1e9f }?.takeIf { s -> s >= 0.5f },
            )
        }

        viewModelScope.launch {
            var handedOver = false
            try {
                val started = android.os.SystemClock.elapsedRealtime()
                // A flash or a long exposure can't be repeated quickly, so those take one frame
                val flashMayFire = !state.isFrontCamera &&
                    (state.flashMode == FlashModeOption.ON || state.flashMode == FlashModeOption.AUTO)
                val extraDetail = state.resolutionMode == ResolutionMode.MP_25 && state.burstDetail
                // HDR takes its own three frames, so it replaces the other bursts. Like them it
                // can't repeat a flash or a long exposure
                val hdr = state.hdr && !state.proMode && !flashMayFire && exposure == null
                // A cropped picture (35mm and beyond) is cleaned up from several frames
                val burst = (extraDetail || state.digitalZoom >= MERGE_FROM_ZOOM || state.activeScene == Scene.NIGHT) &&
                    !flashMayFire && exposure == null
                if (burst || hdr) showStatus("Hold still…")
                val files = if (hdr) {
                    cameraEngine.captureBracket()
                } else if (burst) {
                    cameraEngine.captureBurst(if (state.economyMode) ECONOMY_BURST_FRAMES else BURST_FRAMES)
                } else {
                    listOf(cameraEngine.captureTempPhoto())
                }
                // From here the photo is saved even if the app is closed
                ProcessingQueue.submit(appContext, request(state, files).let { if (hdr) it.copy(hdr = true, mergeToDouble = false) else it }, started)
                handedOver = true
                countFilter(state.selectedFilter)
                _uiState.update { it.copy(isCapturing = false, exposingSeconds = null) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                feedback.play(Cue.ERROR)
                _uiState.update { it.copy(isCapturing = false, exposingSeconds = null) }
                showStatus("Capture failed: ${e.localizedMessage ?: "error"}")
            } finally {
                if (!handedOver) ProcessingQueue.abandon()
            }
        }
    }

    private fun request(state: CameraUiState, files: List<java.io.File>) = PhotoProcessor.ProcessRequest(
        rawFile = files.first(),
        burstFiles = files.drop(1),
        mergeToDouble = state.resolutionMode == ResolutionMode.MP_25 && state.burstDetail,
        digitalZoom = state.digitalZoom,
        isFrontCamera = state.isFrontCamera,
        mirrorFrontPhotos = state.mirrorFrontPhotos,
        aspectRatio = state.aspectRatio,
        resolutionMode = state.resolutionMode,
        processingProfile = state.processingProfile,
        lighting = state.lighting,
        scene = state.activeScene,
        beauty = state.beautyStrength,
        manualExposure = state.proMode && state.pro.manualExposure &&
            state.proCapabilities.manualExposure,
        palette = state.palette,
        filter = state.selectedFilter,
        filterIntensity = state.filterIntensity,
        filterFade = state.filterFade,
        // The watermark and photo details should name the focal length actually framed
        activeLens = state.activeLens?.copy(equiv35mm = state.focalEquivalent),
        addWatermark = state.addWatermark,
        watermark = state.watermark,
        saveHeic = state.saveHeic,
        viewportRatio = viewportRatio,
    )

    /** Shows what the queue saves, including shots left over from before the app was closed. */
    private fun followQueue() {
        viewModelScope.launch {
            ProcessingQueue.jobs.collect { jobs -> _uiState.update { it.copy(processing = jobs) } }
        }
        viewModelScope.launch {
            ProcessingQueue.outcomes.collect { outcome ->
                if (outcome.result.isFailure && _uiState.value.openedJob == outcome.id) openProcessing(null)
                outcome.result.onSuccess { saved ->
                    _uiState.update { s ->
                        s.copy(
                            lastCapturedPhoto = saved,
                            vaultPhotos = listOf(saved) + s.vaultPhotos.filterNot { it.uri == saved.uri },
                            // Watching it process: carry on to the finished photo
                            selectedGalleryPhoto = if (s.openedJob == outcome.id) saved else s.selectedGalleryPhoto,
                            openedJob = s.openedJob.takeIf { it != outcome.id },
                        )
                    }
                    feedback.play(Cue.SAVED)
                    showStatus(
                        "Saved · ${saved.megapixelsLabel} · " + String.format(
                            java.util.Locale.US, "%.1f s (shot %.1f)", outcome.seconds, outcome.shotSeconds,
                        ) +
                            (saved.note?.let { " · $it" } ?: "")
                    )
                }.onFailure {
                    feedback.play(Cue.ERROR)
                    showStatus("Couldn't save: ${it.localizedMessage ?: "error"}")
                }
            }
        }
    }

    fun refreshGallery() {
        viewModelScope.launch {
            val items = galleryRepo.loadVaultPhotos()
            _uiState.update {
                it.copy(
                    vaultPhotos = items,
                    lastCapturedPhoto = items.firstOrNull(),
                )
            }
        }
    }

    fun openGallery() {
        feedback.play(Cue.CLICK)
        refreshGallery()
        _uiState.update { it.copy(showGallery = true, activePanel = ActivePanel.NONE) }
    }

    fun closeGallery() {
        _uiState.update { it.copy(showGallery = false, selectedGalleryPhoto = null, openedJob = null, importedPhoto = null) }
    }

    fun sharePhotos(photos: List<CapturedPhoto>) {
        if (photos.size == 1) sharePhoto(photos.first().uri)
        else if (photos.isNotEmpty()) galleryRepo.sharePhotos(photos.map { it.uri })
    }

    fun deletePhotos(photos: List<CapturedPhoto>) {
        viewModelScope.launch {
            val gone = photos.filter { galleryRepo.deletePhoto(it.uri) }.map { it.uri }.toSet()
            _uiState.update { state ->
                val left = state.vaultPhotos.filterNot { it.uri in gone }
                state.copy(vaultPhotos = left, lastCapturedPhoto = left.firstOrNull())
            }
            // The gallery has no status line of its own
            val kept = photos.size - gone.size
            val message = if (kept == 0) "${gone.size} deleted" else "${gone.size} deleted, $kept couldn't be"
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    /** Reads the lens of any photo not looked at yet, for searching. */
    fun loadFocals() {
        viewModelScope.launch {
            val known = _uiState.value.vaultFocals
            val missing = _uiState.value.vaultPhotos.map { it.uri }.filterNot { it in known }
            if (missing.isEmpty()) return@launch
            val found = galleryRepo.focalLengths(missing)
            _uiState.update { it.copy(vaultFocals = it.vaultFocals + found) }
        }
    }

    private val editor = PhotoEditor(appContext)

    /** Saves an edit in the background, so there is nothing to wait for. */
    fun saveEdit(photo: CapturedPhoto, recipe: EditRecipe, look: Bitmap?, overwrite: Boolean) {
        val heic = _uiState.value.saveHeic
        Toast.makeText(appContext, "Saving in the background…", Toast.LENGTH_SHORT).show()
        ProcessingQueue.edit(
            appContext,
            look,
            save = { editor.save(photo, recipe, heic, overwrite) },
        ) { result ->
            withContext(Dispatchers.Main) {
                val message = result.fold(
                    onSuccess = { replaced ->
                        if (replaced) PhotoVersions.changed(photo.uri)
                        countFilter(recipe.filter)
                        refreshGallery()
                        when {
                            replaced -> "Original updated"
                            overwrite -> "Couldn't overwrite this one, saved a copy"
                            else -> "Saved as a new photo"
                        }
                    },
                    onFailure = { e ->
                        if (e is OutOfMemoryError) "Not enough memory to save this edit"
                        else "Couldn't save: ${e.localizedMessage ?: "error"}"
                    },
                )
                Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Copies pictures from the phone into the vault; a single one then opens in the editor. */
    fun importPhotos(uris: List<Uri>) {
        if (uris.isEmpty() || _uiState.value.importing) return
        _uiState.update { it.copy(importing = true) }
        viewModelScope.launch {
            val added = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    try {
                        PhotoImport.copy(appContext, uri)
                    } catch (e: Exception) {
                        Log.w("CameraViewModel", "Couldn't import a photo", e)
                        null
                    } catch (e: OutOfMemoryError) {
                        Log.w("CameraViewModel", "A photo was too large to import", e)
                        null
                    }
                }
            }
            val items = galleryRepo.loadVaultPhotos()
            val open = if (uris.size == 1) items.firstOrNull { it.uri == added.firstOrNull() } else null
            _uiState.update {
                it.copy(
                    vaultPhotos = items,
                    lastCapturedPhoto = items.firstOrNull(),
                    importing = false,
                    importedPhoto = if (it.showGallery) open else null,
                )
            }
            val failed = uris.size - added.size
            val message = when {
                failed == 0 -> if (added.size == 1) "Photo imported" else "${added.size} photos imported"
                added.isEmpty() -> "Couldn't import"
                else -> "${added.size} imported, $failed couldn't be"
            }
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun importedPhotoOpened() {
        _uiState.update { it.copy(importedPhoto = null) }
    }

    fun setVaultColumns(columns: Int) {
        if (columns == _uiState.value.vaultColumns) return
        _uiState.update { it.copy(vaultColumns = columns) }
        viewModelScope.launch { preferences.setVaultColumns(columns) }
    }

    fun openProcessing(id: Long?) {
        _uiState.update { it.copy(openedJob = id) }
    }

    fun selectGalleryPhoto(photo: CapturedPhoto?) {
        _uiState.update { it.copy(selectedGalleryPhoto = photo) }
    }

    fun sharePhoto(uri: Uri) {
        galleryRepo.sharePhoto(uri)
    }

    fun shareToInstagram(uri: Uri) = shareTo(uri, "Instagram", "com.instagram.android")

    fun shareToWhatsApp(uri: Uri) = shareTo(uri, "WhatsApp", "com.whatsapp", "com.whatsapp.w4b")

    private fun shareTo(uri: Uri, name: String, vararg packages: String) {
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) { galleryRepo.shareTo(uri, *packages) }
            // The gallery has no status line of its own
            if (!opened) Toast.makeText(appContext, "$name isn't installed", Toast.LENGTH_SHORT).show()
        }
    }

    fun openPhotoExternal(uri: Uri) {
        galleryRepo.openExternal(uri)
    }

    fun deletePhoto(photo: CapturedPhoto) {
        viewModelScope.launch {
            val deleted = galleryRepo.deletePhoto(photo.uri)
            if (deleted) {
                _uiState.update { state ->
                    val updated = state.vaultPhotos.filterNot { it.uri == photo.uri }
                    state.copy(
                        vaultPhotos = updated,
                        lastCapturedPhoto = updated.firstOrNull(),
                        selectedGalleryPhoto = null,
                    )
                }
                showStatus("Photo deleted")
            }
        }
    }

    private fun showStatus(message: String) {
        statusClearJob?.cancel()
        _uiState.update { it.copy(statusMessage = message) }
        statusClearJob = viewModelScope.launch {
            delay(if (message.length > 40) 4000L else 1800L)
            _uiState.update { it.copy(statusMessage = null) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopHorizonSensor()
        cameraEngine.release()
        feedback.release()
    }
}

package com.example.viewmodel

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
import com.example.camera.AuraLightDetector
import com.example.camera.CameraEngine
import com.example.camera.HardwareLensDetector
import com.example.camera.PhotoProcessor
import com.example.data.CameraPreferences
import com.example.data.GalleryRepository
import com.example.model.ActivePanel
import com.example.model.AspectRatioOption
import com.example.model.BokehStyle
import com.example.model.CameraFilter
import com.example.model.CameraMode
import com.example.model.CameraUiState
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

class CameraViewModel(application: Application) : AndroidViewModel(application), SensorEventListener {

    private val appContext: Context = application.applicationContext
    private val preferences = CameraPreferences(appContext)
    private val galleryRepo = GalleryRepository(appContext)
    private val photoProcessor = PhotoProcessor(appContext)
    val cameraEngine = CameraEngine(appContext)

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var focusHideJob: Job? = null
    private var statusClearJob: Job? = null
    private var lastLifecycleOwner: LifecycleOwner? = null
    private var lastPreviewView: PreviewView? = null

    init {
        viewModelScope.launch {
            // 1. Load saved user preferences
            val prefs = preferences.prefsFlow.first()

            // 2. Detect real hardware lenses & Vivo Aura Light capabilities
            val lensInfo = HardwareLensDetector.detectAllLenses(appContext)
            val auraInfo = AuraLightDetector.detect(appContext)

            // Choose primary rear 1x lens by default
            val defaultRear = lensInfo.rearLenses.firstOrNull { it.zoomRatio in 0.9f..1.1f }
                ?: lensInfo.rearLenses.firstOrNull()

            _uiState.update { state ->
                state.copy(
                    mirrorFrontPhotos = prefs.mirrorFrontPhotos,
                    aspectRatio = prefs.aspectRatio,
                    resolutionMode = prefs.resolutionMode,
                    processingProfile = prefs.processingProfile,
                    gridStyle = prefs.gridStyle,
                    guideOrientation = prefs.guideOrientation,
                    showHorizonLevel = prefs.showHorizonLevel,
                    addWatermark = prefs.addWatermark,
                    enableShutterHaptics = prefs.enableShutterHaptics,
                    rearLenses = lensInfo.rearLenses,
                    frontLenses = lensInfo.frontLenses,
                    activeLens = defaultRear,
                    currentZoomRatio = defaultRear?.bindZoomRatio ?: 1f,
                    auraLight = state.auraLight.copy(
                        hardwareInfo = auraInfo,
                        kelvinTemperature = prefs.auraKelvin,
                        useScreenFillRing = !auraInfo.hasHardwareAuraLight && !auraInfo.hasVariableTorchStrength,
                    ),
                )
            }

            // The preview may have bound before lens detection finished
            rebindCurrentCamera()

            // 3. Load recent photos saved inside DCIM/LumaVault
            refreshGallery()
        }
    }

    fun startHorizonSensor() {
        accelerometer?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stopHorizonSensor() {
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
        val smoothed = _uiState.value.rollAngleDegrees * 0.8f + rawAngle * 0.2f
        _uiState.update { it.copy(rollAngleDegrees = smoothed) }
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
                    auraState = state.auraLight,
                )
                _uiState.update {
                    it.copy(
                        isCameraReady = true,
                        minZoomRatio = telemetry.minZoomRatio,
                        maxZoomRatio = telemetry.maxZoomRatio,
                        exposureRangeMin = telemetry.exposureMin,
                        exposureRangeMax = telemetry.exposureMax,
                    )
                }
            } catch (e: Exception) {
                showStatus("Camera unavailable: ${e.localizedMessage ?: "error"}")
            }
        }
    }

    fun selectMode(mode: CameraMode) {
        _uiState.update { state ->
            val nextPanel = if (mode == CameraMode.PORTRAIT && state.activePanel == ActivePanel.FILTERS) {
                ActivePanel.PORTRAIT
            } else if (mode == CameraMode.PHOTO && state.activePanel == ActivePanel.PORTRAIT) {
                ActivePanel.NONE
            } else {
                state.activePanel
            }
            state.copy(mode = mode, activePanel = nextPanel)
        }
    }

    fun switchCameraFacing() {
        _uiState.update { state ->
            val nextFront = !state.isFrontCamera
            val nextLenses = if (nextFront) state.frontLenses else state.rearLenses
            val nextLens = nextLenses.firstOrNull { it.zoomRatio in 0.9f..1.1f } ?: nextLenses.firstOrNull()
            // Keep Aura Light working seamlessly across front & rear: auto-use Screen Ring on front camera
            val nextAura = state.auraLight.copy(
                useScreenFillRing = nextFront || (!state.auraLight.hardwareInfo.hasHardwareAuraLight &&
                    !state.auraLight.hardwareInfo.hasVariableTorchStrength),
            )
            state.copy(
                isFrontCamera = nextFront,
                activeLens = nextLens,
                currentZoomRatio = nextLens?.bindZoomRatio ?: 1f,
                auraLight = nextAura,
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
        val current = _uiState.value.activeLens
        _uiState.update { it.copy(activeLens = lens, currentZoomRatio = lens.bindZoomRatio) }
        val needsFullRebind = current == null ||
            current.id != lens.id ||
            current.physicalCameraId != lens.physicalCameraId ||
            current.isFrontFacing != lens.isFrontFacing ||
            current.supportsHighRes50Mp != lens.supportsHighRes50Mp

        if (needsFullRebind) {
            rebindCurrentCamera()
        } else {
            cameraEngine.setZoomRatio(lens.bindZoomRatio)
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
        _uiState.update { it.copy(resolutionMode = mode) }
        viewModelScope.launch { preferences.setResolutionMode(mode) }
        rebindCurrentCamera()
        val label = when (mode) {
            ResolutionMode.MP_12 -> "12MP Fast Capture"
            ResolutionMode.MP_25 -> if (_uiState.value.activeLensSupports50Mp) {
                "25MP Supersampled (50MP Sensor)"
            } else {
                "25MP HD Processing"
            }
            ResolutionMode.MAX -> "Max Hardware Resolution"
        }
        showStatus(label)
    }

    fun cycleFlashMode() {
        val modes = FlashModeOption.entries
        val next = modes[(modes.indexOf(_uiState.value.flashMode) + 1) % modes.size]
        setFlashMode(next)
    }

    fun setFlashMode(mode: FlashModeOption) {
        _uiState.update { state ->
            val enableScreenFill = state.isFrontCamera && mode == FlashModeOption.ALWAYS_ON
            state.copy(
                flashMode = mode,
                auraLight = if (enableScreenFill) {
                    state.auraLight.copy(isEnabled = true, alwaysOn = true, useScreenFillRing = true)
                } else {
                    state.auraLight
                },
            )
        }
        val state = _uiState.value
        cameraEngine.setFlashMode(state.flashMode, state.auraLight, state.isFrontCamera)
        val label = when (mode) {
            FlashModeOption.OFF -> "Flash Off"
            FlashModeOption.AUTO -> "Flash Auto"
            FlashModeOption.ON -> "Flash On"
            FlashModeOption.ALWAYS_ON -> "Flash Always On"
        }
        showStatus(label)
    }

    fun toggleMirrorFrontPhotos() {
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
        _uiState.update { it.copy(gridStyle = style) }
        viewModelScope.launch { preferences.setGridStyle(style) }
        showStatus("Guide: ${style.label} · ${style.subtitle}")
    }

    fun cycleGuideOrientation() {
        val next = (_uiState.value.guideOrientation + 1) % 4
        _uiState.update { it.copy(guideOrientation = next) }
        viewModelScope.launch { preferences.setGuideOrientation(next) }
        val labels = listOf("Top-Right", "Bottom-Right", "Bottom-Left", "Top-Left")
        showStatus("Guide Focus: ${labels[next]}")
    }

    fun setShowHorizonLevel(enabled: Boolean) {
        _uiState.update { it.copy(showHorizonLevel = enabled) }
        viewModelScope.launch { preferences.setShowHorizonLevel(enabled) }
    }

    fun setAddWatermark(enabled: Boolean) {
        _uiState.update { it.copy(addWatermark = enabled) }
        viewModelScope.launch { preferences.setAddWatermark(enabled) }
    }

    fun setEnableShutterHaptics(enabled: Boolean) {
        _uiState.update { it.copy(enableShutterHaptics = enabled) }
        viewModelScope.launch { preferences.setEnableShutterHaptics(enabled) }
    }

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
        cameraEngine.tapToFocus(previewView, absX, absY)
        focusHideJob?.cancel()
        focusHideJob = viewModelScope.launch {
            delay(2800)
            _uiState.update { it.copy(showFocusReticle = false) }
        }
    }

    fun togglePanel(panel: ActivePanel) {
        _uiState.update { state ->
            state.copy(activePanel = if (state.activePanel == panel) ActivePanel.NONE else panel)
        }
    }

    fun closePanels() {
        _uiState.update { it.copy(activePanel = ActivePanel.NONE) }
    }

    fun selectFilterCategory(category: FilterCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun selectFilter(filter: CameraFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun setPalette(palette: com.example.model.ColorPalette) {
        _uiState.update { it.copy(palette = palette) }
    }

    fun setFilterIntensity(intensity: Float) {
        _uiState.update { it.copy(filterIntensity = intensity.coerceIn(0f, 1f)) }
    }

    fun setBokehStyle(style: BokehStyle) {
        _uiState.update {
            it.copy(portraitConfig = it.portraitConfig.copy(bokehStyle = style))
        }
    }

    fun updatePortraitConfig(transform: (com.example.model.PortraitConfig) -> com.example.model.PortraitConfig) {
        _uiState.update {
            it.copy(portraitConfig = transform(it.portraitConfig))
        }
    }

    fun setAuraEnabled(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(
                auraLight = state.auraLight.copy(
                    isEnabled = enabled,
                    alwaysOn = if (enabled) true else false,
                )
            )
        }
        val state = _uiState.value
        cameraEngine.applyTorchState(state.flashMode, state.auraLight, state.isFrontCamera)
    }

    fun setAuraAlwaysOn(alwaysOn: Boolean) {
        _uiState.update { state ->
            state.copy(
                auraLight = state.auraLight.copy(
                    alwaysOn = alwaysOn,
                    isEnabled = alwaysOn || state.auraLight.isEnabled,
                )
            )
        }
        val state = _uiState.value
        cameraEngine.applyTorchState(state.flashMode, state.auraLight, state.isFrontCamera)
    }

    fun setAuraBrightness(brightness: Float) {
        _uiState.update { state ->
            state.copy(auraLight = state.auraLight.copy(brightness = brightness.coerceIn(0.15f, 1f)))
        }
        val state = _uiState.value
        cameraEngine.applyTorchState(state.flashMode, state.auraLight, state.isFrontCamera)
    }

    fun setAuraKelvin(kelvin: Int) {
        val clamped = kelvin.coerceIn(2700, 7000)
        _uiState.update { state ->
            state.copy(auraLight = state.auraLight.copy(kelvinTemperature = clamped))
        }
        viewModelScope.launch { preferences.setAuraKelvin(clamped) }
    }

    fun setAuraScreenFillMode(useScreen: Boolean) {
        _uiState.update { state ->
            state.copy(auraLight = state.auraLight.copy(useScreenFillRing = useScreen))
        }
        val state = _uiState.value
        cameraEngine.applyTorchState(state.flashMode, state.auraLight, state.isFrontCamera)
    }

    fun capturePhoto(viewportRatio: Float) {
        val state = _uiState.value
        if (state.isCapturing || !state.isCameraReady) return

        _uiState.update {
            it.copy(
                isCapturing = true,
                flashShutterPulse = System.currentTimeMillis(),
            )
        }

        viewModelScope.launch {
            try {
                val rawFile = cameraEngine.captureTempPhoto()
                _uiState.update { it.copy(isCapturing = false, isProcessing = true) }

                val processed = photoProcessor.processAndSave(
                    PhotoProcessor.ProcessRequest(
                        rawFile = rawFile,
                        isFrontCamera = state.isFrontCamera,
                        mirrorFrontPhotos = state.mirrorFrontPhotos,
                        aspectRatio = state.aspectRatio,
                        resolutionMode = state.resolutionMode,
                        processingProfile = state.processingProfile,
                        mode = state.mode,
                        portraitConfig = state.portraitConfig,
                        focusPointX = state.focusPointX,
                        focusPointY = state.focusPointY,
                        filter = state.selectedFilter,
                        filterIntensity = state.filterIntensity,
                        palette = state.palette,
                        activeLens = state.activeLens,
                        addWatermark = state.addWatermark,
                        viewportRatio = viewportRatio,
                    )
                )

                _uiState.update { s ->
                    s.copy(
                        isProcessing = false,
                        lastCapturedPhoto = processed,
                        vaultPhotos = listOf(processed) + s.vaultPhotos.filterNot { it.uri == processed.uri },
                    )
                }
                showStatus("Saved · ${processed.megapixelsLabel}")
            } catch (e: Exception) {
                _uiState.update { it.copy(isCapturing = false, isProcessing = false) }
                showStatus("Capture failed: ${e.localizedMessage ?: "error"}")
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
        refreshGallery()
        _uiState.update { it.copy(showGallery = true, activePanel = ActivePanel.NONE) }
    }

    fun closeGallery() {
        _uiState.update { it.copy(showGallery = false, selectedGalleryPhoto = null) }
    }

    fun selectGalleryPhoto(photo: CapturedPhoto?) {
        _uiState.update { it.copy(selectedGalleryPhoto = photo) }
    }

    fun sharePhoto(uri: Uri) {
        galleryRepo.sharePhoto(uri)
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
            delay(1800)
            _uiState.update { it.copy(statusMessage = null) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopHorizonSensor()
        cameraEngine.release()
    }
}

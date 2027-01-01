package com.example

import kotlin.math.abs
import com.example.camera.DeviceTier
import android.content.pm.ActivityInfo
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import com.example.ui.components.UpdateDialog
import com.example.ui.screens.PhotoEditorScreen
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.screens.CameraScreen
import com.example.ui.screens.GalleryScreen
import com.example.ui.screens.PermissionScreen
import com.example.ui.theme.LumaVaultTheme
import com.example.viewmodel.CameraViewModel

class MainActivity : ComponentActivity() {
    private val cameraViewModel: CameraViewModel by viewModels()

    /** The volume buttons take a photo while the viewfinder is showing. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val state = cameraViewModel.uiState.value
        val isVolume = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (!isVolume || !state.volumeShutter || !state.isCameraReady || state.showGallery) {
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) cameraViewModel.capturePhoto()
        return true
    }

    /** Asks for the screen's fastest refresh rate at its current resolution (90/120 Hz). */
    private fun preferSmoothestRefreshRate() {
        @Suppress("DEPRECATION")
        val display = windowManager.defaultDisplay
        val current = display.mode
        val fastest = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .let { modes ->
                // In economy mode the screen holds an even 60 better than it chases 90 or 120
                if (DeviceTier.economy(this)) modes.minByOrNull { abs(it.refreshRate - 60f) }
                else modes.maxByOrNull { it.refreshRate }
            } ?: return
        window.attributes = window.attributes.apply {
            preferredDisplayModeId = fastest.modeId
            // Some phones heed only the rate
            preferredRefreshRate = fastest.refreshRate
        }
    }

    /** Some phones drop back to 60 Hz after the app has been away. */
    override fun onResume() {
        super.onResume()
        preferSmoothestRefreshRate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        setContent {
            LumaVaultTheme {
                val viewModel: CameraViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                // Economy mode also changes the screen's refresh rate
                LaunchedEffect(uiState.economyMode) { preferSmoothestRefreshRate() }

                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED
                    )
                }
                var permanentlyDenied by remember { mutableStateOf(false) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    hasCameraPermission = granted
                    if (!granted) {
                        permanentlyDenied = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                    }
                }

                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.checkForUpdateQuietly() }
                if (uiState.offeredBuild != null) {
                    UpdateDialog(
                        version = uiState.offeredVersion,
                        megabytes = uiState.offeredMegabytes,
                        notes = uiState.updateNotes,
                        state = uiState.update,
                        onUpdate = viewModel::onUpdateButton,
                        onLater = viewModel::postponeUpdate,
                    )
                }

                // The camera keeps its layout and turns its controls; the gallery turns as a whole
                LaunchedEffect(uiState.showGallery) {
                    requestedOrientation = if (uiState.showGallery) {
                        ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }
                }

                // Camera and gallery fade into each other
                val screen = when {
                    !hasCameraPermission -> 0
                    uiState.showGallery -> 2
                    else -> 1
                }
                Crossfade(targetState = screen, animationSpec = tween(240), label = "screen") { shown ->
                when (shown) {
                    0 -> {
                        PermissionScreen(
                            permanentlyDenied = permanentlyDenied,
                            onRequestPermission = {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            onOpenSettings = {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", packageName, null)
                                }
                                startActivity(intent)
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    2 -> {
                        GalleryScreen(
                            photos = uiState.vaultPhotos,
                            selectedPhoto = uiState.selectedGalleryPhoto,
                            processing = uiState.processing,
                            focals = uiState.vaultFocals,
                            onNeedFocals = viewModel::loadFocals,
                            onShareMany = viewModel::sharePhotos,
                            onDeleteMany = viewModel::deletePhotos,
                            openedJob = uiState.openedJob,
                            onOpenJob = viewModel::openProcessing,
                            onSelectPhoto = viewModel::selectGalleryPhoto,
                            onShare = { viewModel.sharePhoto(it.uri) },
                            onOpenExternal = { viewModel.openPhotoExternal(it.uri) },
                            onShareInstagram = { viewModel.shareToInstagram(it.uri) },
                            onShareWhatsApp = { viewModel.shareToWhatsApp(it.uri) },
                            onDelete = viewModel::deletePhoto,
                            onBackToCamera = viewModel::closeGallery,
                            savedColumns = uiState.vaultColumns,
                            importing = uiState.importing,
                            imported = uiState.importedPhoto,
                            onImport = viewModel::importPhotos,
                            onImportedOpened = viewModel::importedPhotoOpened,
                            onColumnsChange = viewModel::setVaultColumns,
                            editor = { photo, close ->
                                PhotoEditorScreen(
                                    photo = photo,
                                    favorites = uiState.favoriteFilters,
                                    usage = uiState.filterUsage,
                                    watermark = uiState.watermark,
                                    onSave = { recipe, look, overwrite ->
                                        viewModel.saveEdit(photo, recipe, look, overwrite)
                                        close()
                                        // Back to the grid, where the save shows first
                                        viewModel.selectGalleryPhoto(null)
                                    },
                                    onClose = close,
                                )
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    else -> {
                        CameraScreen(
                            uiState = uiState,
                            viewModel = viewModel,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                }
            }
        }
    }
}

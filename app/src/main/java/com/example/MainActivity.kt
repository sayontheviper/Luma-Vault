package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.screens.CameraScreen
import com.example.ui.screens.GalleryScreen
import com.example.ui.screens.PermissionScreen
import com.example.ui.theme.LumaVaultTheme
import com.example.viewmodel.CameraViewModel

class MainActivity : ComponentActivity() {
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

                // Automatically boost display brightness when luminous Screen Aura Fill Ring is active
                val boostBrightness = uiState.auraLight.isEnabled && uiState.auraLight.useScreenFillRing
                LaunchedEffect(boostBrightness, uiState.auraLight.brightness) {
                    val attrs = window.attributes
                    attrs.screenBrightness = if (boostBrightness) {
                        (0.65f + uiState.auraLight.brightness * 0.35f).coerceIn(0.65f, 1.0f)
                    } else {
                        WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                    window.attributes = attrs
                }

                when {
                    !hasCameraPermission -> {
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
                    uiState.showGallery -> {
                        GalleryScreen(
                            photos = uiState.vaultPhotos,
                            selectedPhoto = uiState.selectedGalleryPhoto,
                            onSelectPhoto = viewModel::selectGalleryPhoto,
                            onShare = { viewModel.sharePhoto(it.uri) },
                            onOpenExternal = { viewModel.openPhotoExternal(it.uri) },
                            onDelete = viewModel::deletePhoto,
                            onBackToCamera = viewModel::closeGallery,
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

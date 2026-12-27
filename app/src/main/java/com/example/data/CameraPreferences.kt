package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AspectRatioOption
import com.example.model.GridOverlayStyle
import com.example.model.PhotoProcessingProfile
import com.example.model.ResolutionMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.lumaDataStore: DataStore<Preferences> by preferencesDataStore(name = "luma_vault_prefs")

data class StoredCameraPrefs(
    val mirrorFrontPhotos: Boolean = true,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val resolutionMode: ResolutionMode = ResolutionMode.MP_25,
    val processingProfile: PhotoProcessingProfile = PhotoProcessingProfile.CRISP_25MP,
    val gridStyle: GridOverlayStyle = GridOverlayStyle.THIRDS,
    val guideOrientation: Int = 0,
    val showHorizonLevel: Boolean = true,
    val addWatermark: Boolean = false,
    val enableShutterHaptics: Boolean = true,
    val auraKelvin: Int = 3600,
)

class CameraPreferences(private val context: Context) {

    private object Keys {
        val MIRROR_FRONT = booleanPreferencesKey("mirror_front_photos")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
        val RESOLUTION = stringPreferencesKey("resolution_mode")
        val PROFILE = stringPreferencesKey("processing_profile")
        val GRID = stringPreferencesKey("grid_style")
        val GUIDE_ORIENTATION = intPreferencesKey("guide_orientation")
        val HORIZON = booleanPreferencesKey("show_horizon_level")
        val WATERMARK = booleanPreferencesKey("add_watermark")
        val HAPTICS = booleanPreferencesKey("enable_shutter_haptics")
        val AURA_KELVIN = intPreferencesKey("aura_kelvin")
    }

    val prefsFlow: Flow<StoredCameraPrefs> = context.lumaDataStore.data.map { prefs ->
        StoredCameraPrefs(
            mirrorFrontPhotos = prefs[Keys.MIRROR_FRONT] ?: true,
            aspectRatio = prefs[Keys.ASPECT_RATIO]?.let { name ->
                AspectRatioOption.entries.firstOrNull { it.name == name }
            } ?: AspectRatioOption.RATIO_4_3,
            resolutionMode = prefs[Keys.RESOLUTION]?.let { name ->
                ResolutionMode.entries.firstOrNull { it.name == name }
            } ?: ResolutionMode.MP_25,
            processingProfile = prefs[Keys.PROFILE]?.let { name ->
                PhotoProcessingProfile.entries.firstOrNull { it.name == name }
            } ?: PhotoProcessingProfile.CRISP_25MP,
            gridStyle = prefs[Keys.GRID]?.let { name ->
                GridOverlayStyle.entries.firstOrNull { it.name == name }
            } ?: GridOverlayStyle.THIRDS,
            guideOrientation = (prefs[Keys.GUIDE_ORIENTATION] ?: 0).coerceIn(0, 3),
            showHorizonLevel = prefs[Keys.HORIZON] ?: true,
            addWatermark = prefs[Keys.WATERMARK] ?: false,
            enableShutterHaptics = prefs[Keys.HAPTICS] ?: true,
            auraKelvin = prefs[Keys.AURA_KELVIN] ?: 3600,
        )
    }

    suspend fun setMirrorFrontPhotos(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.MIRROR_FRONT] = enabled }
    }

    suspend fun setAspectRatio(option: AspectRatioOption) {
        context.lumaDataStore.edit { it[Keys.ASPECT_RATIO] = option.name }
    }

    suspend fun setResolutionMode(mode: ResolutionMode) {
        context.lumaDataStore.edit { it[Keys.RESOLUTION] = mode.name }
    }

    suspend fun setProcessingProfile(profile: PhotoProcessingProfile) {
        context.lumaDataStore.edit { it[Keys.PROFILE] = profile.name }
    }

    suspend fun setGridStyle(style: GridOverlayStyle) {
        context.lumaDataStore.edit { it[Keys.GRID] = style.name }
    }

    suspend fun setGuideOrientation(orientation: Int) {
        context.lumaDataStore.edit { it[Keys.GUIDE_ORIENTATION] = orientation.coerceIn(0, 3) }
    }

    suspend fun setShowHorizonLevel(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.HORIZON] = enabled }
    }

    suspend fun setAddWatermark(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.WATERMARK] = enabled }
    }

    suspend fun setEnableShutterHaptics(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.HAPTICS] = enabled }
    }

    suspend fun setAuraKelvin(kelvin: Int) {
        context.lumaDataStore.edit { it[Keys.AURA_KELVIN] = kelvin.coerceIn(2700, 7000) }
    }
}

package com.example.data

import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.example.model.WatermarkStyle
import com.example.model.WatermarkPosition
import com.example.model.WatermarkConfig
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
import com.example.model.ColorPalette
import com.example.model.ColorStyle
import com.example.model.FilterUsage
import com.example.model.SpiralGuide
import com.example.model.ResolutionMode
import com.example.ui.theme.AccentTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.lumaDataStore: DataStore<Preferences> by preferencesDataStore(name = "luma_vault_prefs")

data class StoredCameraPrefs(
    val mirrorFrontPhotos: Boolean = true,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val resolutionMode: ResolutionMode = ResolutionMode.MP_25,
    val palette: ColorPalette = ColorPalette(),
    val processingProfile: PhotoProcessingProfile = PhotoProcessingProfile.CRISP_25MP,
    val gridStyle: GridOverlayStyle = GridOverlayStyle.THIRDS,
    val guideOrientation: Int = 0,
    val spiral: SpiralGuide = SpiralGuide(),
    val showHorizonLevel: Boolean = true,
    val addWatermark: Boolean = false,
    val watermark: WatermarkConfig = WatermarkConfig(),
    val saveHeic: Boolean = false,
    val aiScene: Boolean = true,
    val hdr: Boolean = false,
    val beautyStrength: Int = 50,
    val enableShutterHaptics: Boolean = true,
    val soundsEnabled: Boolean = true,
    val volumeShutter: Boolean = true,
    val burstDetail: Boolean = false,
    val accent: AccentTheme = AccentTheme.GOLD,
    val vaultColumns: Int = 5,
    val favoriteFilters: Set<String> = emptySet(),
    val filterUsage: Map<String, Int> = emptyMap(),
)

class CameraPreferences(private val context: Context) {

    private object Keys {
        val FAVORITES = stringSetPreferencesKey("favorite_filters")
        val FILTER_USAGE = stringPreferencesKey("filter_usage")
        val ACCENT = stringPreferencesKey("accent_theme")
        val MIRROR_FRONT = booleanPreferencesKey("mirror_front_photos")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
        val RESOLUTION = stringPreferencesKey("resolution_mode")
        val PALETTE = stringPreferencesKey("color_palette")
        val PROFILE = stringPreferencesKey("processing_profile")
        val GRID = stringPreferencesKey("grid_style")
        val GUIDE_ORIENTATION = intPreferencesKey("guide_orientation")
        val SPIRAL = stringPreferencesKey("spiral_guide")
        val HORIZON = booleanPreferencesKey("show_horizon_level")
        val WATERMARK = booleanPreferencesKey("add_watermark")
        val WM_STYLE = stringPreferencesKey("watermark_style")
        val WM_NAME = stringPreferencesKey("watermark_name")
        val WM_DATE = booleanPreferencesKey("watermark_date")
        val WM_TIME = booleanPreferencesKey("watermark_time")
        val WM_POSITION = stringPreferencesKey("watermark_position")
        val WM_SCALE = stringPreferencesKey("watermark_scale")
        val WM_IMAGE = stringPreferencesKey("watermark_image_stamp")
        val WM_LOGO = booleanPreferencesKey("watermark_logo")
        val HEIC = booleanPreferencesKey("save_heic")
        val AI_SCENE = booleanPreferencesKey("ai_scene")
        val HDR = booleanPreferencesKey("hdr")
        val BEAUTY = intPreferencesKey("beauty_strength")
        val HAPTICS = booleanPreferencesKey("enable_shutter_haptics")
        val SOUNDS = booleanPreferencesKey("enable_sounds")
        val BURST_DETAIL = booleanPreferencesKey("extra_detail")
        val VOLUME_SHUTTER = booleanPreferencesKey("volume_shutter")
        val VAULT_COLUMNS = intPreferencesKey("vault_columns")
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
            palette = prefs[Keys.PALETTE]?.split(',')?.takeIf { it.size == 4 }?.let { parts ->
                ColorStyle.entries.firstOrNull { it.name == parts[0] }?.let { style ->
                    ColorPalette(
                        style,
                        (parts[1].toIntOrNull() ?: 0).coerceIn(-100, 100),
                        (parts[2].toIntOrNull() ?: 0).coerceIn(-100, 100),
                        (parts[3].toIntOrNull() ?: 100).coerceIn(0, 100),
                    )
                }
            } ?: ColorPalette(),
            processingProfile = prefs[Keys.PROFILE]?.let { name ->
                PhotoProcessingProfile.entries.firstOrNull { it.name == name }
            } ?: PhotoProcessingProfile.CRISP_25MP,
            gridStyle = prefs[Keys.GRID]?.let { name ->
                GridOverlayStyle.entries.firstOrNull { it.name == name }
            } ?: GridOverlayStyle.THIRDS,
            guideOrientation = (prefs[Keys.GUIDE_ORIENTATION] ?: 0).coerceIn(0, 3),
            spiral = SpiralGuide.decode(prefs[Keys.SPIRAL])
                ?: SpiralGuide.fromOldOrientation(prefs[Keys.GUIDE_ORIENTATION] ?: 0),
            showHorizonLevel = prefs[Keys.HORIZON] ?: true,
            addWatermark = prefs[Keys.WATERMARK] ?: false,
            watermark = WatermarkConfig(
                style = WatermarkStyle.entries.firstOrNull { it.name == prefs[Keys.WM_STYLE] } ?: WatermarkStyle.FRAME,
                name = prefs[Keys.WM_NAME] ?: "",
                showDate = prefs[Keys.WM_DATE] ?: true,
                showTime = prefs[Keys.WM_TIME] ?: false,
                position = WatermarkPosition.entries.firstOrNull { it.name == prefs[Keys.WM_POSITION] }
                    ?: WatermarkPosition.RIGHT,
                scale = prefs[Keys.WM_SCALE]?.toFloatOrNull()?.coerceIn(0.6f, 1.8f) ?: 1f,
                imageStamp = prefs[Keys.WM_IMAGE]?.toLongOrNull() ?: 0L,
                showLogo = prefs[Keys.WM_LOGO] ?: true,
            ),
            saveHeic = prefs[Keys.HEIC] ?: false,
            aiScene = prefs[Keys.AI_SCENE] ?: true,
            hdr = prefs[Keys.HDR] ?: false,
            beautyStrength = prefs[Keys.BEAUTY] ?: 50,
            enableShutterHaptics = prefs[Keys.HAPTICS] ?: true,
            soundsEnabled = prefs[Keys.SOUNDS] ?: true,
            volumeShutter = prefs[Keys.VOLUME_SHUTTER] ?: true,
            burstDetail = prefs[Keys.BURST_DETAIL] ?: false,
            favoriteFilters = prefs[Keys.FAVORITES] ?: emptySet(),
            vaultColumns = (prefs[Keys.VAULT_COLUMNS] ?: 5).coerceIn(2, 7),
            filterUsage = FilterUsage.decode(prefs[Keys.FILTER_USAGE] ?: ""),
            accent = AccentTheme.entries.firstOrNull { it.name == prefs[Keys.ACCENT] } ?: AccentTheme.GOLD,
        )
    }

    suspend fun setVaultColumns(columns: Int) {
        context.lumaDataStore.edit { it[Keys.VAULT_COLUMNS] = columns }
    }

    suspend fun setFavoriteFilters(ids: Set<String>) {
        context.lumaDataStore.edit { it[Keys.FAVORITES] = ids }
    }

    suspend fun setFilterUsage(usage: Map<String, Int>) {
        context.lumaDataStore.edit { it[Keys.FILTER_USAGE] = FilterUsage.encode(usage) }
    }

    suspend fun setAccent(accent: AccentTheme) {
        context.lumaDataStore.edit { it[Keys.ACCENT] = accent.name }
    }

    suspend fun setMirrorFrontPhotos(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.MIRROR_FRONT] = enabled }
    }

    suspend fun setAspectRatio(option: AspectRatioOption) {
        context.lumaDataStore.edit { it[Keys.ASPECT_RATIO] = option.name }
    }

    suspend fun setPalette(p: ColorPalette) {
        context.lumaDataStore.edit {
            it[Keys.PALETTE] = "${p.style.name},${p.color},${p.tone},${p.strength}"
        }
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

    suspend fun setSpiral(spiral: SpiralGuide) {
        context.lumaDataStore.edit { it[Keys.SPIRAL] = spiral.encode() }
    }

    suspend fun setShowHorizonLevel(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.HORIZON] = enabled }
    }

    suspend fun setBeautyStrength(value: Int) {
        context.lumaDataStore.edit { it[Keys.BEAUTY] = value }
    }

    suspend fun setHdr(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.HDR] = enabled }
    }

    suspend fun setAiScene(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.AI_SCENE] = enabled }
    }

    suspend fun setSaveHeic(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.HEIC] = enabled }
    }

    suspend fun setAddWatermark(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.WATERMARK] = enabled }
    }

    suspend fun setWatermark(config: WatermarkConfig) {
        context.lumaDataStore.edit {
            it[Keys.WM_STYLE] = config.style.name
            it[Keys.WM_NAME] = config.name
            it[Keys.WM_DATE] = config.showDate
            it[Keys.WM_TIME] = config.showTime
            it[Keys.WM_POSITION] = config.position.name
            it[Keys.WM_SCALE] = config.scale.toString()
            it[Keys.WM_IMAGE] = config.imageStamp.toString()
            it[Keys.WM_LOGO] = config.showLogo
        }
    }

    suspend fun setSoundsEnabled(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.SOUNDS] = enabled }
    }

    suspend fun setBurstDetail(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.BURST_DETAIL] = enabled }
    }

    suspend fun setVolumeShutter(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.VOLUME_SHUTTER] = enabled }
    }

    suspend fun setEnableShutterHaptics(enabled: Boolean) {
        context.lumaDataStore.edit { it[Keys.HAPTICS] = enabled }
    }
}

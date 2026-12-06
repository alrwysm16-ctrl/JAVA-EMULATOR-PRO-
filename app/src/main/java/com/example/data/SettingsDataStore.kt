package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.j2me.engine.CompatibilityProfile
import com.example.j2me.engine.GraphicsQuality
import com.example.j2me.engine.PerGameOverride
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "java_emulator_pro_prefs")

enum class AppLanguage { AR, EN }
enum class UiThemePalette(val ar: String, val en: String, val primaryHex: Long, val secondaryHex: Long) {
    NEON_PURPLE("بنفسجي نيون", "Neon Purple", 0xFF9D4EDD, 0xFF00F5D4),
    CYBER_MAGENTA("أرجواني سيبراني", "Cyber Magenta", 0xFFE040FB, 0xFF40C4FF),
    ELECTRIC_VIOLET("بنفسجي كهربائي", "Electric Violet", 0xFF7B2CBF, 0xFFFF007F),
    RETRO_CYAN("أزرق ريترو", "Retro Cyan", 0xFF00B4D8, 0xFFC77DFF)
}

enum class ScalingMode(val ar: String, val en: String) {
    KEEP_ASPECT("النسبة الأصلية", "Original Aspect Ratio"),
    PIXEL_PERFECT("بكسل مثالي", "Pixel Perfect"),
    FIT_SCREEN("ملاءمة الشاشة", "Fit Screen"),
    STRETCH_FULL("ملء الشاشة", "Stretch")
}

data class EmulatorSettings(
    val language: AppLanguage = AppLanguage.AR,
    val isDarkTheme: Boolean = true,
    val palette: UiThemePalette = UiThemePalette.NEON_PURPLE,
    val scalingMode: ScalingMode = ScalingMode.KEEP_ASPECT,
    val smoothScaling: Boolean = false,
    val crtFilter: Boolean = false,
    val scanlines: Boolean = true,
    val soundEnabled: Boolean = true,
    val musicEnabled: Boolean = true,
    val volumePercent: Int = 85,
    val vibrationEnabled: Boolean = true,
    val defaultWidth: Int = 240,
    val defaultHeight: Int = 320,
    val midpVersion: String = "MIDP-2.0",
    val cldcVersion: String = "CLDC-1.1",
    val compatibilityBoost: Boolean = true,
    val virtualMemoryMb: Int = 32,
    val controllerMode: ControllerMode = ControllerMode.GAMEPAD,
    val virtualOpacity: Float = 0.85f,
    val virtualScale: Float = 1.0f,
    val hideVirtualOnGamepad: Boolean = true,
    val showFpsCounter: Boolean = true,
    val hasSeenTelegramWelcome: Boolean = false,
    val fastLaunch: Boolean = true,
    val textureCacheEnabled: Boolean = true,
    val graphicsQuality: GraphicsQuality = GraphicsQuality.HIGH,
    val fpsLimit: Int = 60,
    val compatibilityProfile: CompatibilityProfile = CompatibilityProfile.AUTO
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val LANG = stringPreferencesKey("lang")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val PALETTE = stringPreferencesKey("palette")
        val SCALING = stringPreferencesKey("scaling")
        val SMOOTH = booleanPreferencesKey("smooth_scaling")
        val CRT = booleanPreferencesKey("crt_filter")
        val SCANLINES = booleanPreferencesKey("scanlines")
        val SOUND = booleanPreferencesKey("sound_enabled")
        val MUSIC = booleanPreferencesKey("music_enabled")
        val VOLUME = intPreferencesKey("volume_percent")
        val VIBRATION = booleanPreferencesKey("vibration_enabled")
        val DEF_W = intPreferencesKey("default_width")
        val DEF_H = intPreferencesKey("default_height")
        val MIDP = stringPreferencesKey("midp_version")
        val CLDC = stringPreferencesKey("cldc_version")
        val COMPAT = booleanPreferencesKey("compat_boost")
        val VMEM = intPreferencesKey("virtual_mem_mb")
        val CTRL_MODE = stringPreferencesKey("controller_mode")
        val VIRT_OPACITY = floatPreferencesKey("virtual_opacity")
        val VIRT_SCALE = floatPreferencesKey("virtual_scale")
        val HIDE_VIRT_GAMEPAD = booleanPreferencesKey("hide_virt_on_gamepad")
        val SHOW_FPS = booleanPreferencesKey("show_fps")
        val SEEN_TG = booleanPreferencesKey("seen_tg_welcome")
        val FAST_LAUNCH = booleanPreferencesKey("fast_launch")
        val TEX_CACHE = booleanPreferencesKey("texture_cache_enabled")
        val GFX_QUALITY = stringPreferencesKey("graphics_quality")
        val FPS_LIMIT = intPreferencesKey("fps_limit")
        val COMPAT_PROFILE = stringPreferencesKey("compatibility_profile")
        val PER_GAME_OVERRIDES = stringPreferencesKey("per_game_overrides_json")
        val SEARCH_HISTORY = stringPreferencesKey("search_history_json")
        val CUSTOM_LAYOUTS = stringPreferencesKey("custom_layouts_json")
        val GAMEPAD_MAPPINGS = stringPreferencesKey("gamepad_mappings_json")
    }

    val settingsFlow: Flow<EmulatorSettings> = context.dataStore.data.map { prefs ->
        EmulatorSettings(
            language = runCatching { AppLanguage.valueOf(prefs[Keys.LANG] ?: "AR") }.getOrDefault(AppLanguage.AR),
            isDarkTheme = prefs[Keys.DARK_THEME] ?: true,
            palette = runCatching { UiThemePalette.valueOf(prefs[Keys.PALETTE] ?: "NEON_PURPLE") }.getOrDefault(UiThemePalette.NEON_PURPLE),
            scalingMode = runCatching { ScalingMode.valueOf(prefs[Keys.SCALING] ?: "KEEP_ASPECT") }.getOrDefault(ScalingMode.KEEP_ASPECT),
            smoothScaling = prefs[Keys.SMOOTH] ?: false,
            crtFilter = prefs[Keys.CRT] ?: false,
            scanlines = prefs[Keys.SCANLINES] ?: true,
            soundEnabled = prefs[Keys.SOUND] ?: true,
            musicEnabled = prefs[Keys.MUSIC] ?: true,
            volumePercent = prefs[Keys.VOLUME] ?: 85,
            vibrationEnabled = prefs[Keys.VIBRATION] ?: true,
            defaultWidth = prefs[Keys.DEF_W] ?: 240,
            defaultHeight = prefs[Keys.DEF_H] ?: 320,
            midpVersion = prefs[Keys.MIDP] ?: "MIDP-2.0",
            cldcVersion = prefs[Keys.CLDC] ?: "CLDC-1.1",
            compatibilityBoost = prefs[Keys.COMPAT] ?: true,
            virtualMemoryMb = prefs[Keys.VMEM] ?: 32,
            controllerMode = runCatching { ControllerMode.valueOf(prefs[Keys.CTRL_MODE] ?: "GAMEPAD") }.getOrDefault(ControllerMode.GAMEPAD),
            virtualOpacity = prefs[Keys.VIRT_OPACITY] ?: 0.85f,
            virtualScale = prefs[Keys.VIRT_SCALE] ?: 1.0f,
            hideVirtualOnGamepad = prefs[Keys.HIDE_VIRT_GAMEPAD] ?: true,
            showFpsCounter = prefs[Keys.SHOW_FPS] ?: true,
            hasSeenTelegramWelcome = prefs[Keys.SEEN_TG] ?: false,
            fastLaunch = prefs[Keys.FAST_LAUNCH] ?: true,
            textureCacheEnabled = prefs[Keys.TEX_CACHE] ?: true,
            graphicsQuality = GraphicsQuality.fromKey(prefs[Keys.GFX_QUALITY]),
            fpsLimit = (prefs[Keys.FPS_LIMIT] ?: 60).coerceIn(15, 60),
            compatibilityProfile = CompatibilityProfile.fromKey(prefs[Keys.COMPAT_PROFILE])
        )
    }

    val searchHistoryFlow: Flow<List<String>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.SEARCH_HISTORY] ?: "[]"
        runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        }.getOrDefault(emptyList())
    }

    val customLayoutsRawFlow: Flow<String> = context.dataStore.data.map { it[Keys.CUSTOM_LAYOUTS] ?: "{}" }
    val gamepadMappingsRawFlow: Flow<String> = context.dataStore.data.map { it[Keys.GAMEPAD_MAPPINGS] ?: "{}" }
    val perGameOverridesRawFlow: Flow<String> = context.dataStore.data.map { it[Keys.PER_GAME_OVERRIDES] ?: "{}" }
    val perGameOverridesFlow: Flow<Map<String, PerGameOverride>> = perGameOverridesRawFlow.map { raw ->
        PerGameOverride.parseMap(raw)
    }

    suspend fun updateSettings(transform: (EmulatorSettings) -> EmulatorSettings) {
        val current = settingsFlow.first()
        val updated = transform(current)
        context.dataStore.edit { prefs ->
            prefs[Keys.LANG] = updated.language.name
            prefs[Keys.DARK_THEME] = updated.isDarkTheme
            prefs[Keys.PALETTE] = updated.palette.name
            prefs[Keys.SCALING] = updated.scalingMode.name
            prefs[Keys.SMOOTH] = updated.smoothScaling
            prefs[Keys.CRT] = updated.crtFilter
            prefs[Keys.SCANLINES] = updated.scanlines
            prefs[Keys.SOUND] = updated.soundEnabled
            prefs[Keys.MUSIC] = updated.musicEnabled
            prefs[Keys.VOLUME] = updated.volumePercent
            prefs[Keys.VIBRATION] = updated.vibrationEnabled
            prefs[Keys.DEF_W] = updated.defaultWidth
            prefs[Keys.DEF_H] = updated.defaultHeight
            prefs[Keys.MIDP] = updated.midpVersion
            prefs[Keys.CLDC] = updated.cldcVersion
            prefs[Keys.COMPAT] = updated.compatibilityBoost
            prefs[Keys.VMEM] = updated.virtualMemoryMb
            prefs[Keys.CTRL_MODE] = updated.controllerMode.name
            prefs[Keys.VIRT_OPACITY] = updated.virtualOpacity
            prefs[Keys.VIRT_SCALE] = updated.virtualScale
            prefs[Keys.HIDE_VIRT_GAMEPAD] = updated.hideVirtualOnGamepad
            prefs[Keys.SHOW_FPS] = updated.showFpsCounter
            prefs[Keys.SEEN_TG] = updated.hasSeenTelegramWelcome
            prefs[Keys.FAST_LAUNCH] = updated.fastLaunch
            prefs[Keys.TEX_CACHE] = updated.textureCacheEnabled
            prefs[Keys.GFX_QUALITY] = updated.graphicsQuality.key
            prefs[Keys.FPS_LIMIT] = updated.fpsLimit
            prefs[Keys.COMPAT_PROFILE] = updated.compatibilityProfile.key
        }
    }

    suspend fun updatePerGameOverride(gameId: String, transform: (PerGameOverride) -> PerGameOverride) {
        context.dataStore.edit { prefs ->
            val map = PerGameOverride.parseMap(prefs[Keys.PER_GAME_OVERRIDES] ?: "{}").toMutableMap()
            val cur = map[gameId] ?: PerGameOverride(gameId = gameId)
            map[gameId] = transform(cur)
            prefs[Keys.PER_GAME_OVERRIDES] = PerGameOverride.serializeMap(map)
        }
    }

    suspend fun clearPerGameOverride(gameId: String) {
        context.dataStore.edit { prefs ->
            val map = PerGameOverride.parseMap(prefs[Keys.PER_GAME_OVERRIDES] ?: "{}").toMutableMap()
            map.remove(gameId)
            prefs[Keys.PER_GAME_OVERRIDES] = PerGameOverride.serializeMap(map)
        }
    }

    suspend fun saveAllPerGameOverridesRaw(rawJson: String) {
        context.dataStore.edit { prefs -> prefs[Keys.PER_GAME_OVERRIDES] = rawJson }
    }

    suspend fun resetDefaults() {
        val seenTg = settingsFlow.first().hasSeenTelegramWelcome
        updateSettings { EmulatorSettings(hasSeenTelegramWelcome = seenTg) }
    }

    suspend fun addSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        context.dataStore.edit { prefs ->
            val list = runCatching {
                val arr = JSONArray(prefs[Keys.SEARCH_HISTORY] ?: "[]")
                MutableList(arr.length()) { arr.getString(it) }
            }.getOrDefault(mutableListOf())
            list.remove(trimmed)
            list.add(0, trimmed)
            val arr = JSONArray(list.take(12))
            prefs[Keys.SEARCH_HISTORY] = arr.toString()
        }
    }

    suspend fun clearSearchHistory() {
        context.dataStore.edit { prefs -> prefs[Keys.SEARCH_HISTORY] = "[]" }
    }

    suspend fun saveCustomLayoutJson(key: String, layoutJson: String) {
        context.dataStore.edit { prefs ->
            val root = runCatching { JSONObject(prefs[Keys.CUSTOM_LAYOUTS] ?: "{}") }.getOrDefault(JSONObject())
            root.put(key, JSONObject(layoutJson))
            prefs[Keys.CUSTOM_LAYOUTS] = root.toString()
        }
    }

    suspend fun saveAllCustomLayoutsRaw(rawJson: String) {
        context.dataStore.edit { prefs -> prefs[Keys.CUSTOM_LAYOUTS] = rawJson }
    }

    suspend fun saveGamepadMappingsRaw(rawJson: String) {
        context.dataStore.edit { prefs -> prefs[Keys.GAMEPAD_MAPPINGS] = rawJson }
    }
}

package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppLanguage
import com.example.data.ControllerMode
import com.example.data.ScalingMode
import com.example.data.UiThemePalette
import com.example.data.VirtualButtonId
import com.example.data.VirtualButtonLayout
import com.example.gamepad.GamepadControllerManager
import com.example.j2me.engine.CompatibilityProfile
import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.engine.EmulationConfig
import com.example.j2me.engine.EmulatorSessionState
import com.example.j2me.engine.GameSessionPhase
import com.example.j2me.engine.GraphicsQuality
import com.example.j2me.engine.J2meEngine
import com.example.j2me.runtime.J2meRuntimeHost
import com.example.ui.components.GameSurfaceViewport
import com.example.ui.components.NeonCard
import com.example.ui.components.VirtualControllerOverlay
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JavaEmulatorProTheme
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.RetroGold
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Process-isolated (:game) J2ME player Activity.
 * Runs ART DEX compilation & execution, GPU-scaled SurfaceView rendering, input, and the 15s
 * watchdog safely apart from MainActivity's process so crashes never kill the main app UI.
 */
class GamePlayerActivity : ComponentActivity() {

    private lateinit var engine: J2meEngine
    private lateinit var gamepadManager: GamepadControllerManager

    private var gameId: String = ""
    private var gameTitle: String = "Java Game"
    private var jarPath: String = ""
    private var jadAttributes: Map<String, String> = emptyMap()
    private var baseConfig: EmulationConfig = EmulationConfig()
    private var overrideWidth: Int? = null
    private var overrideHeight: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        engine = J2meEngine(applicationContext)
        gamepadManager = GamepadControllerManager(applicationContext)

        gameId = intent.getStringExtra(EXTRA_GAME_ID).orEmpty().ifBlank { "game" }
        gameTitle = intent.getStringExtra(EXTRA_GAME_TITLE).orEmpty().ifBlank { "Java Game" }
        jarPath = intent.getStringExtra(EXTRA_JAR_PATH).orEmpty()
        overrideWidth = intent.getIntExtra(EXTRA_OVERRIDE_WIDTH, -1).takeIf { it > 0 }
        overrideHeight = intent.getIntExtra(EXTRA_OVERRIDE_HEIGHT, -1).takeIf { it > 0 }

        jadAttributes = parseStringMapJson(intent.getStringExtra(EXTRA_JAD_ATTRIBUTES_JSON))
        intent.getStringExtra(EXTRA_GAMEPAD_MAPPINGS_JSON)?.let { raw ->
            if (raw.isNotBlank()) gamepadManager.importMappingsJson(raw)
        }

        val soundEnabled = intent.getBooleanExtra(EXTRA_SOUND_ENABLED, true)
        val musicEnabled = intent.getBooleanExtra(EXTRA_MUSIC_ENABLED, true)
        val volumePercent = intent.getIntExtra(EXTRA_VOLUME_PERCENT, 85)
        val vibrationEnabled = intent.getBooleanExtra(EXTRA_VIBRATION_ENABLED, true)

        engine.soundEnabled = soundEnabled
        engine.musicEnabled = musicEnabled
        engine.volumePercent = volumePercent
        engine.vibrationEnabled = vibrationEnabled

        val scalingMode = runCatching {
            ScalingMode.valueOf(intent.getStringExtra(EXTRA_SCALING_MODE) ?: ScalingMode.KEEP_ASPECT.name)
        }.getOrDefault(ScalingMode.KEEP_ASPECT)

        baseConfig = EmulationConfig(
            screenWidth = overrideWidth ?: 240,
            screenHeight = overrideHeight ?: 320,
            midpVersion = intent.getStringExtra(EXTRA_MIDP_VERSION) ?: "MIDP-2.0",
            cldcVersion = intent.getStringExtra(EXTRA_CLDC_VERSION) ?: "CLDC-1.1",
            virtualMemoryMb = intent.getIntExtra(EXTRA_VIRTUAL_MEM_MB, 64),
            fpsLimit = intent.getIntExtra(EXTRA_FPS_LIMIT, 60).coerceIn(15, 60),
            fastLaunch = intent.getBooleanExtra(EXTRA_FAST_LAUNCH, true),
            textureCacheEnabled = intent.getBooleanExtra(EXTRA_TEXTURE_CACHE, true),
            graphicsQuality = GraphicsQuality.fromKey(intent.getStringExtra(EXTRA_GRAPHICS_QUALITY)),
            compatibilityProfile = CompatibilityProfile.fromKey(intent.getStringExtra(EXTRA_COMPAT_PROFILE)),
            speedMultiplier = intent.getFloatExtra(EXTRA_SPEED_MULTIPLIER, 1.0f),
            allowNetworking = intent.getBooleanExtra(EXTRA_ALLOW_NETWORKING, false),
            enable3d = intent.getBooleanExtra(EXTRA_ENABLE_3D, true),
            enableMascot3d = true,
            scalingMode = scalingMode.name
        )

        installIsolatedCrashGuard()

        val language = runCatching {
            AppLanguage.valueOf(intent.getStringExtra(EXTRA_LANGUAGE) ?: AppLanguage.AR.name)
        }.getOrDefault(AppLanguage.AR)
        val palette = runCatching {
            UiThemePalette.valueOf(intent.getStringExtra(EXTRA_PALETTE) ?: UiThemePalette.NEON_PURPLE.name)
        }.getOrDefault(UiThemePalette.NEON_PURPLE)
        val isDarkTheme = intent.getBooleanExtra(EXTRA_IS_DARK_THEME, true)

        val portraitButtons = parseButtonsJson(intent.getStringExtra(EXTRA_CUSTOM_BUTTONS_PORTRAIT_JSON))
            ?: MainViewModel.defaultButtonsForMode(
                runCatching {
                    ControllerMode.valueOf(intent.getStringExtra(EXTRA_CONTROLLER_MODE) ?: ControllerMode.GAMEPAD.name)
                }.getOrDefault(ControllerMode.GAMEPAD),
                isLandscape = false
            )
        val landscapeButtons = parseButtonsJson(intent.getStringExtra(EXTRA_CUSTOM_BUTTONS_LANDSCAPE_JSON))
            ?: MainViewModel.defaultButtonsForMode(
                runCatching {
                    ControllerMode.valueOf(intent.getStringExtra(EXTRA_CONTROLLER_MODE) ?: ControllerMode.GAMEPAD.name)
                }.getOrDefault(ControllerMode.GAMEPAD),
                isLandscape = true
            )

        // Start JAR execution immediately in isolated process
        val jarFile = File(jarPath)
        if (jarPath.isNotBlank() && jarFile.exists()) {
            engine.startJarFile(
                gameId = gameId,
                jarFile = jarFile,
                jadAttributes = jadAttributes,
                overrideWidth = overrideWidth,
                overrideHeight = overrideHeight,
                config = baseConfig
            )
        } else {
            engine.handleUncaughtBackgroundException(
                "Launch",
                IllegalStateException("JAR file not found at $jarPath")
            )
        }

        setContent {
            val strings = remember(language) { AppStrings.forLanguage(language) }
            val layoutDir = if (language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr
            JavaEmulatorProTheme(isDarkTheme = isDarkTheme, palette = palette) {
                CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                    IsolatedPlayerContent(
                        engine = engine,
                        gamepadManager = gamepadManager,
                        strings = strings,
                        gameId = gameId,
                        gameTitle = gameTitle,
                        initialScaling = scalingMode,
                        initialSmooth = intent.getBooleanExtra(EXTRA_SMOOTH_SCALING, false),
                        initialScanlines = intent.getBooleanExtra(EXTRA_SCANLINES, true),
                        initialCrt = intent.getBooleanExtra(EXTRA_CRT_FILTER, false),
                        initialFpsLimit = baseConfig.fpsLimit,
                        initialSpeed = baseConfig.speedMultiplier,
                        initialShowFps = intent.getBooleanExtra(EXTRA_SHOW_FPS, true),
                        initialControllerMode = runCatching {
                            ControllerMode.valueOf(intent.getStringExtra(EXTRA_CONTROLLER_MODE) ?: ControllerMode.GAMEPAD.name)
                        }.getOrDefault(ControllerMode.GAMEPAD),
                        virtualOpacity = intent.getFloatExtra(EXTRA_VIRTUAL_OPACITY, 0.85f),
                        virtualScale = intent.getFloatExtra(EXTRA_VIRTUAL_SCALE, 1.0f),
                        hideVirtualOnGamepad = intent.getBooleanExtra(EXTRA_HIDE_VIRTUAL_ON_GAMEPAD, true),
                        customPortraitButtons = portraitButtons,
                        customLandscapeButtons = landscapeButtons,
                        onRetryWithProfile = { prof ->
                            val newCfg = baseConfig.copy(compatibilityProfile = prof)
                            baseConfig = newCfg
                            if (jarFile.exists()) {
                                engine.startJarFile(
                                    gameId = gameId,
                                    jarFile = jarFile,
                                    jadAttributes = jadAttributes,
                                    overrideWidth = overrideWidth,
                                    overrideHeight = overrideHeight,
                                    config = newCfg
                                )
                            }
                        },
                        onOpenLogs = {
                            engine.stop()
                            setResult(
                                Activity.RESULT_OK,
                                Intent().putExtra(RESULT_EXTRA_OPEN_LOGS_GAME_ID, gameId)
                            )
                            finish()
                        },
                        onClosePlayer = {
                            engine.stop()
                            setResult(Activity.RESULT_OK)
                            finish()
                        }
                    )
                }
            }
        }
    }

    private fun installIsolatedCrashGuard() {
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val isMain = Looper.getMainLooper().thread === thread
            runCatching {
                J2meRuntimeHost.log(
                    "GAME-CRASH",
                    "Uncaught crash on ${thread.name}: ${throwable.stackTraceToString()}",
                    DiagnosticLogLevel.ERROR
                )
            }
            if (!isMain) {
                runCatching { engine.handleUncaughtBackgroundException(thread.name, throwable) }
                return@setDefaultUncaughtExceptionHandler
            }
            runCatching {
                val trace = J2meRuntimeHost.lastActiveTrace
                engine.crashReportManager.recordCrash(
                    gameId = gameId,
                    gameTitle = gameTitle,
                    stage = "GAME_PROCESS_MAIN",
                    errorType = throwable::class.java.simpleName,
                    message = throwable.message ?: "Isolated process crash",
                    missingApis = J2meRuntimeHost.snapshotMissingApis(),
                    throwable = throwable
                )
                engine.runtimeReportStore.saveReport(
                    com.example.j2me.engine.GameRuntimeCompatibilityReport(
                        gameId = gameId,
                        gameTitle = gameTitle,
                        status = com.example.j2me.engine.RuntimeCompatibilityStatus.FAILED,
                        missingApis = J2meRuntimeHost.snapshotMissingApis(),
                        lastClassMethod = trace,
                        errorMessage = throwable.message ?: throwable::class.java.simpleName,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
                engine.stop()
                setResult(
                    Activity.RESULT_CANCELED,
                    Intent()
                        .putExtra(RESULT_EXTRA_CRASH_GAME_ID, gameId)
                        .putExtra(RESULT_EXTRA_CRASH_MESSAGE, throwable.message ?: throwable::class.java.simpleName)
                        .putExtra(RESULT_EXTRA_CRASH_TRACE, trace)
                )
                finish()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = gamepadManager.handleKeyEvent(
            event = event,
            onJ2meKeyDown = { code -> engine.sendKeyDown(code) },
            onJ2meKeyUp = { code -> engine.sendKeyUp(code) },
            onJ2meKeyRepeat = { code -> engine.sendKeyRepeat(code) }
        )
        return if (handled) true else super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val handled = gamepadManager.handleMotionEvent(
            event = ev,
            onJ2meKeyDown = { code -> engine.sendKeyDown(code) },
            onJ2meKeyUp = { code -> engine.sendKeyUp(code) }
        )
        return if (handled) true else super.dispatchGenericMotionEvent(ev)
    }

    override fun onPause() {
        engine.releaseAllKeys()
        engine.pause()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) engine.releaseAllKeys()
    }

    override fun onDestroy() {
        runCatching { gamepadManager.release() }
        runCatching { engine.stop() }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_GAME_ID = "extra_game_id"
        const val EXTRA_GAME_TITLE = "extra_game_title"
        const val EXTRA_JAR_PATH = "extra_jar_path"
        const val EXTRA_JAD_ATTRIBUTES_JSON = "extra_jad_attributes_json"
        const val EXTRA_OVERRIDE_WIDTH = "extra_override_width"
        const val EXTRA_OVERRIDE_HEIGHT = "extra_override_height"
        const val EXTRA_LANGUAGE = "extra_language"
        const val EXTRA_IS_DARK_THEME = "extra_is_dark_theme"
        const val EXTRA_PALETTE = "extra_palette"
        const val EXTRA_SCALING_MODE = "extra_scaling_mode"
        const val EXTRA_SMOOTH_SCALING = "extra_smooth_scaling"
        const val EXTRA_CRT_FILTER = "extra_crt_filter"
        const val EXTRA_SCANLINES = "extra_scanlines"
        const val EXTRA_SOUND_ENABLED = "extra_sound_enabled"
        const val EXTRA_MUSIC_ENABLED = "extra_music_enabled"
        const val EXTRA_VOLUME_PERCENT = "extra_volume_percent"
        const val EXTRA_VIBRATION_ENABLED = "extra_vibration_enabled"
        const val EXTRA_FPS_LIMIT = "extra_fps_limit"
        const val EXTRA_SPEED_MULTIPLIER = "extra_speed_multiplier"
        const val EXTRA_ALLOW_NETWORKING = "extra_allow_networking"
        const val EXTRA_ENABLE_3D = "extra_enable_3d"
        const val EXTRA_COMPAT_PROFILE = "extra_compat_profile"
        const val EXTRA_GRAPHICS_QUALITY = "extra_graphics_quality"
        const val EXTRA_VIRTUAL_MEM_MB = "extra_virtual_mem_mb"
        const val EXTRA_FAST_LAUNCH = "extra_fast_launch"
        const val EXTRA_TEXTURE_CACHE = "extra_texture_cache"
        const val EXTRA_MIDP_VERSION = "extra_midp_version"
        const val EXTRA_CLDC_VERSION = "extra_cldc_version"
        const val EXTRA_SHOW_FPS = "extra_show_fps"
        const val EXTRA_CONTROLLER_MODE = "extra_controller_mode"
        const val EXTRA_VIRTUAL_OPACITY = "extra_virtual_opacity"
        const val EXTRA_VIRTUAL_SCALE = "extra_virtual_scale"
        const val EXTRA_HIDE_VIRTUAL_ON_GAMEPAD = "extra_hide_virtual_on_gamepad"
        const val EXTRA_CUSTOM_BUTTONS_PORTRAIT_JSON = "extra_custom_buttons_portrait_json"
        const val EXTRA_CUSTOM_BUTTONS_LANDSCAPE_JSON = "extra_custom_buttons_landscape_json"
        const val EXTRA_GAMEPAD_MAPPINGS_JSON = "extra_gamepad_mappings_json"

        const val RESULT_EXTRA_OPEN_LOGS_GAME_ID = "result_open_logs_game_id"
        const val RESULT_EXTRA_CRASH_GAME_ID = "result_crash_game_id"
        const val RESULT_EXTRA_CRASH_MESSAGE = "result_crash_message"
        const val RESULT_EXTRA_CRASH_TRACE = "result_crash_trace"

        fun serializeButtonsJson(buttons: List<VirtualButtonLayout>): String {
            val arr = JSONArray()
            for (b in buttons) {
                arr.put(JSONObject().apply {
                    put("id", b.buttonId.name)
                    put("x", b.xFraction.toDouble())
                    put("y", b.yFraction.toDouble())
                    put("scale", b.scale.toDouble())
                    put("alpha", b.alpha.toDouble())
                    put("color", b.colorHex)
                    put("visible", b.visible)
                })
            }
            return arr.toString()
        }

        private fun parseButtonsJson(raw: String?): List<VirtualButtonLayout>? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val arr = JSONArray(raw)
                val out = mutableListOf<VirtualButtonLayout>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = runCatching { VirtualButtonId.valueOf(o.getString("id")) }.getOrNull() ?: continue
                    out.add(
                        VirtualButtonLayout(
                            buttonId = id,
                            xFraction = o.getDouble("x").toFloat(),
                            yFraction = o.getDouble("y").toFloat(),
                            scale = o.optDouble("scale", 1.0).toFloat(),
                            alpha = o.optDouble("alpha", 0.85).toFloat(),
                            colorHex = o.optLong("color", 0xFF9D4EDD),
                            visible = o.optBoolean("visible", true)
                        )
                    )
                }
                out.takeIf { it.isNotEmpty() }
            }.getOrNull()
        }

        private fun parseStringMapJson(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val o = JSONObject(raw)
                val map = linkedMapOf<String, String>()
                val keys = o.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = o.optString(k)
                }
                map
            }.getOrDefault(emptyMap())
        }
    }
}

@Composable
private fun IsolatedPlayerContent(
    engine: J2meEngine,
    gamepadManager: GamepadControllerManager,
    strings: AppStrings,
    gameId: String,
    gameTitle: String,
    initialScaling: ScalingMode,
    initialSmooth: Boolean,
    initialScanlines: Boolean,
    initialCrt: Boolean,
    initialFpsLimit: Int,
    initialSpeed: Float,
    initialShowFps: Boolean,
    initialControllerMode: ControllerMode,
    virtualOpacity: Float,
    virtualScale: Float,
    hideVirtualOnGamepad: Boolean,
    customPortraitButtons: List<VirtualButtonLayout>,
    customLandscapeButtons: List<VirtualButtonLayout>,
    onRetryWithProfile: (CompatibilityProfile) -> Unit,
    onOpenLogs: () -> Unit,
    onClosePlayer: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val view = LocalView.current
    val config = LocalConfiguration.current
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val clipboard = LocalClipboardManager.current

    val session by engine.sessionState.collectAsStateWithLifecycle()
    val gamepadState by gamepadManager.liveState.collectAsStateWithLifecycle()
    val diagnosticsSnapshot by DiagnosticsLogger.snapshot.collectAsStateWithLifecycle()

    var isFullscreen by remember { mutableStateOf(false) }
    var showQuickMenu by remember { mutableStateOf(false) }
    var localScaling by remember { mutableStateOf(initialScaling) }
    var localSmooth by remember { mutableStateOf(initialSmooth) }
    var localScanlines by remember { mutableStateOf(initialScanlines) }
    var localCrt by remember { mutableStateOf(initialCrt) }
    var localSpeed by remember { mutableFloatStateOf(initialSpeed) }
    var activeMode by remember { mutableStateOf(initialControllerMode) }
    var isRecording by remember { mutableStateOf(false) }

    val buttons = remember(activeMode, isLandscape) {
        if (activeMode == initialControllerMode) {
            if (isLandscape) customLandscapeButtons else customPortraitButtons
        } else {
            MainViewModel.defaultButtonsForMode(activeMode, isLandscape)
        }
    }
    val hasPhysicalGamepad = gamepadState.connectedDevices.isNotEmpty()
    val showVirtualButtons = !(hideVirtualOnGamepad && hasPhysicalGamepad)

    DisposableEffect(isFullscreen) {
        if (activity != null) {
            val controller = WindowCompat.getInsetsController(activity.window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isFullscreen) controller.hide(WindowInsetsCompat.Type.systemBars())
            else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {}
    }

    BackHandler {
        if (showQuickMenu) showQuickMenu = false else onClosePlayer()
    }

    fun showToast(msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    fun buildErrorText(err: EmulatorSessionState.Error): String = buildString {
        appendLine("=== JAVA EMULATOR PRO ERROR REPORT ===")
        appendLine("Game: $gameTitle ($gameId)")
        appendLine("Stage: ${err.stage}")
        if (err.failedClassMethod.isNotBlank()) appendLine("Trace: ${err.failedClassMethod}")
        appendLine("Message: ${err.message}")
        if (err.traceback.isNotBlank()) {
            appendLine("--- Log / Stack ---")
            appendLine(err.traceback)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF04020A))
            .then(if (!isFullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier)
            .testTag("isolated_game_player")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!isFullscreen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xEE110924))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClosePlayer, modifier = Modifier.testTag("player_close_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close Game", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = (session as? EmulatorSessionState.Running)?.gameTitle ?: gameTitle,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        val running = session as? EmulatorSessionState.Running
                        if (running != null && initialShowFps) {
                            Text(
                                text = "${running.screenWidth}×${running.screenHeight} • ${running.realFps} FPS" +
                                    if (running.isPaused) " • PAUSED" else "",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = if (running.isPaused) RetroGold else CyberCyan
                            )
                        }
                    }
                    val isPaused = (session as? EmulatorSessionState.Running)?.isPaused == true
                    IconButton(
                        onClick = { if (isPaused) engine.resume() else engine.pause() },
                        modifier = Modifier.testTag("player_pause_btn")
                    ) {
                        Icon(
                            if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            contentDescription = "Pause/Resume",
                            tint = RetroGold
                        )
                    }
                    IconButton(
                        onClick = {
                            activity?.requestedOrientation = if (isLandscape) {
                                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            }
                        },
                        modifier = Modifier.testTag("player_rotate_btn")
                    ) {
                        Icon(Icons.Filled.ScreenRotation, contentDescription = "Rotate", tint = Color.White)
                    }
                    IconButton(
                        onClick = { isFullscreen = !isFullscreen },
                        modifier = Modifier.testTag("player_fullscreen_btn")
                    ) {
                        Icon(Icons.Filled.Fullscreen, contentDescription = "Fullscreen", tint = CyberCyan)
                    }
                    IconButton(
                        onClick = { showQuickMenu = true },
                        modifier = Modifier.testTag("player_menu_btn")
                    ) {
                        Icon(Icons.Filled.Tune, contentDescription = "Game Menu", tint = Color.White)
                    }
                }
            }

            if (!isLandscape) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.47f)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    IsolatedViewport(
                        session = session,
                        strings = strings,
                        scalingMode = localScaling,
                        smoothScaling = localSmooth,
                        scanlines = localScanlines,
                        crtFilter = localCrt,
                        fpsLimit = initialFpsLimit,
                        speed = localSpeed,
                        showDebugHud = initialShowFps,
                        isRecording = isRecording,
                        heapUsedMb = diagnosticsSnapshot.heapUsedMb,
                        heapMaxMb = diagnosticsSnapshot.heapMaxMb,
                        onPointerDown = engine::sendPointerDown,
                        onPointerDrag = engine::sendPointerDrag,
                        onPointerUp = engine::sendPointerUp,
                        onRetry = { engine.restart() },
                        onStopAndReset = onClosePlayer,
                        onOpenLogs = onOpenLogs,
                        onRetryWithProfile = onRetryWithProfile,
                        onCopyError = { err ->
                            clipboard.setText(AnnotatedString(buildErrorText(err)))
                            showToast(if (strings.isArabic) "تم نسخ السجل" else "Copied log")
                        },
                        onShareError = { err ->
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "JAVA EMULATOR PRO - $gameTitle")
                                putExtra(Intent.EXTRA_TEXT, buildErrorText(err))
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(share, "Share Log"))
                            }
                        }
                    )
                }
                if (showVirtualButtons) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.53f)
                    ) {
                        VirtualControllerOverlay(
                            buttons = buttons,
                            globalOpacity = virtualOpacity,
                            globalScale = virtualScale,
                            onKeyDown = engine::sendKeyDown,
                            onKeyRepeat = engine::sendKeyRepeat,
                            onKeyUp = engine::sendKeyUp,
                            onPauseRequested = { showQuickMenu = true }
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    IsolatedViewport(
                        session = session,
                        strings = strings,
                        scalingMode = localScaling,
                        smoothScaling = localSmooth,
                        scanlines = localScanlines,
                        crtFilter = localCrt,
                        fpsLimit = initialFpsLimit,
                        speed = localSpeed,
                        showDebugHud = initialShowFps,
                        isRecording = isRecording,
                        heapUsedMb = diagnosticsSnapshot.heapUsedMb,
                        heapMaxMb = diagnosticsSnapshot.heapMaxMb,
                        onPointerDown = engine::sendPointerDown,
                        onPointerDrag = engine::sendPointerDrag,
                        onPointerUp = engine::sendPointerUp,
                        onRetry = { engine.restart() },
                        onStopAndReset = onClosePlayer,
                        onOpenLogs = onOpenLogs,
                        onRetryWithProfile = onRetryWithProfile,
                        onCopyError = { err ->
                            clipboard.setText(AnnotatedString(buildErrorText(err)))
                            showToast(if (strings.isArabic) "تم نسخ السجل" else "Copied log")
                        },
                        onShareError = { err ->
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "JAVA EMULATOR PRO - $gameTitle")
                                putExtra(Intent.EXTRA_TEXT, buildErrorText(err))
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(share, "Share Log"))
                            }
                        }
                    )
                    if (showVirtualButtons) {
                        VirtualControllerOverlay(
                            buttons = buttons,
                            globalOpacity = virtualOpacity * 0.85f,
                            globalScale = virtualScale,
                            onKeyDown = engine::sendKeyDown,
                            onKeyRepeat = engine::sendKeyRepeat,
                            onKeyUp = engine::sendKeyUp,
                            onPauseRequested = { showQuickMenu = true }
                        )
                    }
                }
            }
        }

        if (isFullscreen) {
            IconButton(
                onClick = { isFullscreen = false },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .background(Color(0x88140C24), RoundedCornerShape(10.dp))
            ) {
                Icon(Icons.Filled.FullscreenExit, contentDescription = "Exit Fullscreen", tint = Color.White)
            }
        }
    }

    if (showQuickMenu) {
        AlertDialog(
            onDismissRequest = { showQuickMenu = false },
            containerColor = Color(0xFF1A0F30),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text(if (strings.isArabic) "إعدادات اللعبة السريعة" else "Quick Game Menu", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(if (strings.isArabic) "تخطيط الأزرار:" else "Controller Layout:", style = MaterialTheme.typography.labelMedium, color = CyberCyan)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ControllerMode.entries) { m ->
                            FilterChip(
                                selected = activeMode == m,
                                onClick = { activeMode = m },
                                label = { Text(if (strings.isArabic) m.ar else m.en, maxLines = 1) }
                            )
                        }
                    }

                    Text(if (strings.isArabic) "تحجيم الشاشة:" else "Screen Scaling:", style = MaterialTheme.typography.labelMedium, color = CyberCyan)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ScalingMode.entries) { sm ->
                            FilterChip(
                                selected = localScaling == sm,
                                onClick = { localScaling = sm },
                                label = { Text(if (strings.isArabic) sm.ar else sm.en, maxLines = 1) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = localSmooth, onClick = { localSmooth = !localSmooth }, label = { Text("Smooth") })
                        FilterChip(selected = localScanlines, onClick = { localScanlines = !localScanlines }, label = { Text("Scanlines") })
                        FilterChip(selected = localCrt, onClick = { localCrt = !localCrt }, label = { Text("CRT") })
                    }

                    Text(if (strings.isArabic) "سرعة المحاكاة:" else "Speed:", style = MaterialTheme.typography.labelMedium, color = CyberCyan)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.5f, 1.0f, 1.5f, 2.0f).forEach { sp ->
                            FilterChip(
                                selected = localSpeed == sp,
                                onClick = {
                                    localSpeed = sp
                                    engine.setSpeedMultiplier(sp)
                                },
                                label = { Text("${sp}x") }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val file = engine.captureSingleScreenshot()
                                showToast(
                                    if (file != null) (if (strings.isArabic) "تم حفظ لقطة الشاشة" else "Saved ${file.name}")
                                    else (if (strings.isArabic) "لا توجد شاشة متاحة" else "No frame ready")
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "لقطة شاشة" else "Screenshot", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                if (isRecording) {
                                    engine.stopFrameRecording()
                                    isRecording = false
                                } else {
                                    engine.startFrameRecording()
                                    isRecording = true
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isRecording) "Stop REC" else (if (strings.isArabic) "تسجيل إطارات" else "Record"), maxLines = 1)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val ok = engine.saveStateToFile(1)
                                showToast(if (ok) (if (strings.isArabic) "تم حفظ التقدم" else "Saved RMS") else "Save failed")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "حفظ التقدم" else "Save RMS", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val ok = engine.loadStateFromFile(1)
                                showToast(if (ok) (if (strings.isArabic) "تم استرجاع التقدم" else "Restored RMS") else "No save slot")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "استرجاع" else "Load RMS", maxLines = 1)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                showQuickMenu = false
                                engine.reloadResources()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "إعادة بناء DEX" else "Rebuild DEX", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                showQuickMenu = false
                                engine.restart()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "إعادة التشغيل" else "Restart", maxLines = 1)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQuickMenu = false }) {
                    Text(if (strings.isArabic) "حسناً" else "OK", color = CyberCyan)
                }
            }
        )
    }
}

@Composable
private fun IsolatedViewport(
    session: EmulatorSessionState,
    strings: AppStrings,
    scalingMode: ScalingMode,
    smoothScaling: Boolean,
    scanlines: Boolean,
    crtFilter: Boolean,
    fpsLimit: Int,
    speed: Float,
    showDebugHud: Boolean,
    isRecording: Boolean,
    heapUsedMb: Long,
    heapMaxMb: Long,
    onPointerDown: (Int, Int) -> Unit,
    onPointerDrag: (Int, Int) -> Unit,
    onPointerUp: (Int, Int) -> Unit,
    onRetry: () -> Unit,
    onStopAndReset: () -> Unit,
    onOpenLogs: () -> Unit,
    onRetryWithProfile: (CompatibilityProfile) -> Unit,
    onCopyError: (EmulatorSessionState.Error) -> Unit,
    onShareError: (EmulatorSessionState.Error) -> Unit
) {
    var showTraceback by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .border(1.5.dp, Color(0xFF4C1D95), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        when (session) {
            is EmulatorSessionState.Loading -> {
                val activeProgress = (session.progressOverride ?: session.phase.progress.coerceAtLeast(session.stage.progress)).coerceIn(0f, 1f)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(16.dp)
                ) {
                    CircularProgressIndicator(color = CyberCyan)
                    Spacer(Modifier.height(12.dp))
                    if (session.gameTitle.isNotBlank()) {
                        Text(session.gameTitle, color = Color.White, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        text = session.detailText.ifBlank {
                            if (strings.isArabic) session.phase.labelAr else session.phase.labelEn
                        },
                        color = CyberCyan,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { activeProgress },
                        modifier = Modifier.fillMaxWidth(0.72f).testTag("player_loading_progress"),
                        color = CyberCyan
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${(activeProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color(0xFF94A3B8)
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(onClick = onStopAndReset) {
                        Text(
                            text = if (strings.isArabic) "إيقاف وإعادة ضبط المحرك" else "Stop & Reset Engine",
                            color = CoralAlert,
                            maxLines = 1
                        )
                    }
                }
            }
            is EmulatorSessionState.Error -> {
                val ar = strings.isArabic
                NeonCard(
                    modifier = Modifier
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState()),
                    accentColor = CoralAlert
                ) {
                    Text(
                        if (ar) "تعذر تشغيل اللعبة" else "MIDlet Runtime Error",
                        color = CoralAlert,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${if (ar) "المرحلة:" else "Stage:"} ${session.stage}",
                        style = MaterialTheme.typography.labelSmall,
                        color = RetroGold
                    )
                    if (session.failedClassMethod.isNotBlank()) {
                        Text(
                            text = session.failedClassMethod,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = CyberCyan
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(session.message, style = MaterialTheme.typography.bodySmall, color = Color.White)

                    if (session.traceback.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = { showTraceback = !showTraceback },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (showTraceback) (if (ar) "إخفاء التفاصيل ▲" else "Hide Traceback ▲")
                                else (if (ar) "عرض التفاصيل ▼" else "Show Traceback ▼"),
                                color = CyberCyan,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (showTraceback) {
                            Text(
                                text = session.traceback,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = Color(0xFFCBD5E1),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0x66000000), RoundedCornerShape(8.dp))
                                    .padding(8.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(
                            listOf(
                                CompatibilityProfile.NOKIA,
                                CompatibilityProfile.NOKIA_S40,
                                CompatibilityProfile.NOKIA_S60,
                                CompatibilityProfile.SONY_ERICSSON,
                                CompatibilityProfile.SAMSUNG,
                                CompatibilityProfile.MOTOROLA
                            )
                        ) { prof ->
                            AssistChip(
                                onClick = { onRetryWithProfile(prof) },
                                label = { Text(if (ar) prof.labelAr else prof.labelEn, maxLines = 1) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { onCopyError(session) }, modifier = Modifier.weight(1f)) {
                            Text(if (ar) "نسخ التقرير" else "Copy", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenLogs,
                            modifier = Modifier.weight(1f).testTag("player_error_logs_btn")
                        ) {
                            Text(if (ar) "عرض السجل" else "View Logs", maxLines = 1)
                        }
                        OutlinedButton(onClick = { onShareError(session) }, modifier = Modifier.weight(1f)) {
                            Text(if (ar) "مشاركة" else "Share", maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.weight(1f).testTag("player_error_retry_btn")
                        ) {
                            Text(if (ar) "إعادة المحاولة" else "Retry", maxLines = 1)
                        }
                        OutlinedButton(onClick = onStopAndReset, modifier = Modifier.weight(1f)) {
                            Text(if (ar) "إغلاق" else "Close", color = CoralAlert, maxLines = 1)
                        }
                    }
                }
            }
            else -> {
                GameSurfaceViewport(
                    scalingMode = scalingMode,
                    smoothScaling = smoothScaling,
                    scanlinesEnabled = scanlines,
                    crtFilterEnabled = crtFilter,
                    fpsLimit = fpsLimit,
                    modifier = Modifier.fillMaxSize(),
                    onPointerDown = onPointerDown,
                    onPointerDrag = onPointerDrag,
                    onPointerUp = onPointerUp
                )
            }
        }

        if (showDebugHud && session is EmulatorSessionState.Running) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(Color(0xAA0C0618), RoundedCornerShape(8.dp))
                    .border(1.dp, CyberCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${session.realFps} FPS • ${heapUsedMb}/${heapMaxMb}MB • ${speed}x",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = NeonEmerald
                )
                if (isRecording) {
                    Text(
                        text = "● REC",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = CoralAlert,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

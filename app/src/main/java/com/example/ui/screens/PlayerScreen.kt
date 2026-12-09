package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ControllerMode
import com.example.data.ScalingMode
import com.example.j2me.engine.CompatibilityProfile
import com.example.j2me.engine.EmulatorSessionState
import com.example.j2me.engine.GameSessionPhase
import com.example.j2me.engine.GraphicsQuality
import com.example.j2me.engine.PerGameOverride
import com.example.j2me.engine.RuntimeDiagnosticsSnapshot
import com.example.ui.AppStrings
import com.example.ui.MainViewModel
import com.example.ui.components.AssistBadge
import com.example.ui.components.NeonCard
import com.example.ui.components.VirtualControllerOverlay
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.RetroGold
import kotlin.math.floor

@Composable
fun PlayerScreen(
    viewModel: MainViewModel,
    strings: AppStrings,
    onExitPlayer: () -> Unit,
    onOpenCustomizeControls: (gameId: String) -> Unit,
    onOpenLogs: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val view = LocalView.current
    val config = LocalConfiguration.current
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    val frameBitmap by viewModel.frameBitmap.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeGame by viewModel.activeGame.collectAsStateWithLifecycle()
    val gamepadState by viewModel.gamepadState.collectAsStateWithLifecycle()
    val layoutsMap by viewModel.customLayoutsMap.collectAsStateWithLifecycle()
    val perGameOverrides by viewModel.perGameOverrides.collectAsStateWithLifecycle()
    val diagnosticsSnapshot by viewModel.diagnosticsSnapshot.collectAsStateWithLifecycle()
    val emulationSpeed by viewModel.emulationSpeed.collectAsStateWithLifecycle()
    val isRecordingFrames by viewModel.isRecordingFrames.collectAsStateWithLifecycle()
    val autoTryStatus by viewModel.autoTryStatus.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    val currentOverride = activeGame?.id?.let { perGameOverrides[it] }

    var isFullscreen by remember { mutableStateOf(false) }
    var showQuickMenu by remember { mutableStateOf(false) }
    var showPerGameDialog by remember { mutableStateOf(false) }
    var showDebugHud by remember(settings.showFpsCounter) { mutableStateOf(settings.showFpsCounter) }
    var zoomFactor by remember { mutableFloatStateOf(1.0f) }
    var localScaling by remember(settings.scalingMode, currentOverride?.scalingMode) {
        val overrideMode = currentOverride?.scalingMode?.let { key ->
            ScalingMode.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
        }
        mutableStateOf(overrideMode ?: settings.scalingMode)
    }
    var localSmooth by remember(settings.smoothScaling) { mutableStateOf(settings.smoothScaling) }
    var localScanlines by remember(settings.scanlines) { mutableStateOf(settings.scanlines) }
    var localCrt by remember(settings.crtFilter) { mutableStateOf(settings.crtFilter) }
    var activeMode by remember(activeGame?.id, settings.controllerMode, currentOverride?.useKeypadMode) {
        mutableStateOf(
            when (currentOverride?.useKeypadMode) {
                true -> ControllerMode.NOKIA_CLASSIC
                false -> ControllerMode.GAMEPAD
                null -> settings.controllerMode
            }
        )
    }

    val formatErrorReport: (EmulatorSessionState.Error) -> String = { err ->
        buildString {
            appendLine("=== JAVA EMULATOR PRO ERROR REPORT ===")
            appendLine("Game: ${activeGame?.title ?: "Unknown"} (${activeGame?.id ?: "-"})")
            appendLine("Stage: ${err.stage}")
            if (err.failedClassMethod.isNotBlank()) {
                appendLine("Method: ${err.failedClassMethod}")
            }
            appendLine("Message: ${err.message}")
            if (err.traceback.isNotBlank()) {
                appendLine("--- VM Traceback ---")
                appendLine(err.traceback)
            }
            appendLine()
            appendLine(viewModel.buildDiagnosticsReportText())
        }
    }

    val copyErrorReport: (EmulatorSessionState.Error) -> Unit = { err ->
        clipboard.setText(AnnotatedString(formatErrorReport(err)))
        viewModel.showMessage(if (strings.isArabic) "تم نسخ تقرير الخطأ" else "Copied error report")
    }

    val shareErrorReport: (EmulatorSessionState.Error) -> Unit = { err ->
        val text = formatErrorReport(err)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "JAVA EMULATOR PRO Log - ${activeGame?.title ?: "Game"}")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, if (strings.isArabic) "مشاركة سجل الخطأ" else "Share Error Log"))
        }.onFailure {
            copyErrorReport(err)
        }
    }

    val hasPhysicalGamepad = gamepadState.connectedDevices.isNotEmpty()
    val showVirtualButtons = !(settings.hideVirtualOnGamepad && hasPhysicalGamepad)

    val buttons = remember(activeGame?.id, activeMode, isLandscape, layoutsMap) {
        viewModel.getLayoutFor(activeGame?.id ?: "global", activeMode, isLandscape)
    }

    // Immersive fullscreen handling + restore orientation & stop VM cleanly on exit
    DisposableEffect(isFullscreen) {
        if (activity != null) {
            val controller = WindowCompat.getInsetsController(activity.window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isFullscreen) controller.hide(WindowInsetsCompat.Type.systemBars())
            else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {}
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.onAppBackgrounded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.engine.releaseAllKeys()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            if (activity != null) {
                WindowCompat.getInsetsController(activity.window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler {
        if (showQuickMenu) {
            showQuickMenu = false
        } else {
            viewModel.stopAndCloseGame()
            onExitPlayer()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF04020A))
            .then(if (!isFullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier)
            .testTag("player_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Control Strip
            if (!isFullscreen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xEE110924))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        viewModel.stopAndCloseGame()
                        onExitPlayer()
                    }, modifier = Modifier.testTag("player_close_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close Game", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeGame?.title ?: (session as? EmulatorSessionState.Running)?.gameTitle ?: "J2ME",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        val running = session as? EmulatorSessionState.Running
                        if (running != null && settings.showFpsCounter) {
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
                        onClick = { if (isPaused) viewModel.engine.resume() else viewModel.engine.pause() },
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

            // Main Viewport + Virtual Controls
            if (!isLandscape) {
                // Portrait: J2ME Screen on top, Virtual Controller cleanly below
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.47f)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    J2meDisplayViewport(
                        frameBitmap = frameBitmap,
                        session = session,
                        scalingMode = localScaling,
                        smoothScaling = localSmooth,
                        scanlines = localScanlines,
                        crtFilter = localCrt,
                        zoomFactor = zoomFactor,
                        showDebugHud = showDebugHud,
                        diagnosticsSnapshot = diagnosticsSnapshot,
                        emulationSpeed = emulationSpeed,
                        isRecordingFrames = isRecordingFrames,
                        autoTryStatus = autoTryStatus,
                        strings = strings,
                        onPointerDown = { x, y -> viewModel.engine.sendPointerDown(x, y) },
                        onPointerDrag = { x, y -> viewModel.engine.sendPointerDrag(x, y) },
                        onPointerUp = { x, y -> viewModel.engine.sendPointerUp(x, y) },
                        onRetry = { viewModel.engine.restart() },
                        onRetryWithProfile = { prof -> viewModel.retryWithProfile(prof) },
                        onAutoTryProfiles = { viewModel.startAutoTryProfiles() },
                        onCopyErrorReport = copyErrorReport,
                        onShareErrorReport = shareErrorReport,
                        onOpenLogs = onOpenLogs,
                        onStopAndReset = {
                            viewModel.stopAndResetEngine()
                            onExitPlayer()
                        }
                    )
                }

                if (showVirtualButtons) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.53f)
                            .background(Color(0x880D061B))
                    ) {
                        VirtualControllerOverlay(
                            buttons = buttons,
                            globalOpacity = settings.virtualOpacity,
                            globalScale = settings.virtualScale,
                            onKeyDown = { viewModel.engine.sendKeyDown(it) },
                            onKeyRepeat = { viewModel.engine.sendKeyRepeat(it) },
                            onKeyUp = { viewModel.engine.sendKeyUp(it) },
                            onPauseRequested = { showQuickMenu = true }
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        AssistBadge(
                            text = if (strings.isArabic) "وضع يد التحكم Gamepad نشط" else "Gamepad Mode Active",
                            color = CyberCyan
                        )
                    }
                }
            } else {
                // Landscape: Full-height centered J2ME screen with translucent left/right controls
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = if (showVirtualButtons) 84.dp else 16.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        J2meDisplayViewport(
                            frameBitmap = frameBitmap,
                            session = session,
                            scalingMode = localScaling,
                            smoothScaling = localSmooth,
                            scanlines = localScanlines,
                            crtFilter = localCrt,
                            zoomFactor = zoomFactor,
                            showDebugHud = showDebugHud,
                            diagnosticsSnapshot = diagnosticsSnapshot,
                            emulationSpeed = emulationSpeed,
                            isRecordingFrames = isRecordingFrames,
                            autoTryStatus = autoTryStatus,
                            strings = strings,
                            onPointerDown = { x, y -> viewModel.engine.sendPointerDown(x, y) },
                            onPointerDrag = { x, y -> viewModel.engine.sendPointerDrag(x, y) },
                            onPointerUp = { x, y -> viewModel.engine.sendPointerUp(x, y) },
                            onRetry = { viewModel.engine.restart() },
                            onRetryWithProfile = { prof -> viewModel.retryWithProfile(prof) },
                            onAutoTryProfiles = { viewModel.startAutoTryProfiles() },
                            onCopyErrorReport = copyErrorReport,
                            onShareErrorReport = shareErrorReport,
                            onOpenLogs = onOpenLogs,
                            onStopAndReset = {
                                viewModel.stopAndResetEngine()
                                onExitPlayer()
                            }
                        )
                    }
                    if (showVirtualButtons) {
                        VirtualControllerOverlay(
                            buttons = buttons,
                            globalOpacity = settings.virtualOpacity,
                            globalScale = settings.virtualScale,
                            onKeyDown = { viewModel.engine.sendKeyDown(it) },
                            onKeyRepeat = { viewModel.engine.sendKeyRepeat(it) },
                            onKeyUp = { viewModel.engine.sendKeyUp(it) },
                            onPauseRequested = { showQuickMenu = true }
                        )
                    }
                }
            }
        }

        // Floating quick exit fullscreen / menu pill in fullscreen mode
        if (isFullscreen) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SmallFloatingActionButton(
                    onClick = { isFullscreen = false },
                    containerColor = Color(0xAA16092B),
                    contentColor = CyberCyan
                ) {
                    Icon(Icons.Filled.FullscreenExit, contentDescription = "Exit Fullscreen")
                }
                SmallFloatingActionButton(
                    onClick = { showQuickMenu = true },
                    containerColor = Color(0xAA16092B),
                    contentColor = Color.White
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = "Menu")
                }
            }
        }
    }

    // In-Game Pause / Options Modal
    if (showQuickMenu) {
        AlertDialog(
            onDismissRequest = { showQuickMenu = false },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = { Text(if (strings.isArabic) "قائمة المشغل" else "Player Menu", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { viewModel.engine.restart(); showQuickMenu = false }, modifier = Modifier.weight(1f)) {
                            Text(if (strings.isArabic) "إعادة تشغيل" else "Restart", maxLines = 1)
                        }
                        OutlinedButton(onClick = { viewModel.captureScreenshot(); showQuickMenu = false }, modifier = Modifier.weight(1f)) {
                            Text(if (strings.isArabic) "لقطة شاشة" else "Shot", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { viewModel.toggleFrameRecording(); showQuickMenu = false },
                            modifier = Modifier.weight(1f).testTag("player_record_frames_btn")
                        ) {
                            Text(
                                text = if (isRecordingFrames) (if (strings.isArabic) "إيقاف التسجيل" else "Stop Rec")
                                else (if (strings.isArabic) "تسجيل" else "Rec"),
                                color = if (isRecordingFrames) CoralAlert else CyberCyan,
                                maxLines = 1
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val ok = viewModel.engine.saveStateToFile(1)
                                viewModel.showMessage(if (ok) (if (strings.isArabic) "تم حفظ الحالة" else "State Saved") else "Save failed")
                                showQuickMenu = false
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "حفظ الحالة" else "Save State", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val ok = viewModel.engine.loadStateFromFile(1)
                                viewModel.showMessage(if (ok) (if (strings.isArabic) "تم تحميل الحالة" else "State Loaded") else (if (strings.isArabic) "لا توجد حالة محفوظة" else "No saved state"))
                                showQuickMenu = false
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "تحميل الحالة" else "Load State", maxLines = 1)
                        }
                    }
                    HorizontalDivider()
                    Text(if (strings.isArabic) "سرعة المحاكاة" else "Emulation Speed", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(0.5f to "0.5x", 1.0f to "1x", 1.5f to "1.5x", 2.0f to "2x", 3.0f to "Turbo")) { (spd, lbl) ->
                            FilterChip(
                                selected = kotlin.math.abs(emulationSpeed - spd) < 0.05f,
                                onClick = { viewModel.setEmulationSpeed(spd) },
                                label = { Text(lbl, maxLines = 1) }
                            )
                        }
                    }
                    Text(if (strings.isArabic) "وضع التحكم" else "Controller Mode", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(
                            listOf(
                                ControllerMode.NOKIA_CLASSIC,
                                ControllerMode.NOKIA_GAMING,
                                ControllerMode.GAMEPAD,
                                ControllerMode.TOUCH_CONTROLLER
                            )
                        ) { mode ->
                            FilterChip(
                                selected = activeMode == mode,
                                onClick = { activeMode = mode },
                                label = { Text(mode.label(strings.isArabic), maxLines = 1) }
                            )
                        }
                    }
                    Text(if (strings.isArabic) "حجم ونسبة الشاشة" else "Screen Aspect & Scaling", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ScalingMode.entries) { sm ->
                            FilterChip(
                                selected = localScaling == sm,
                                onClick = { localScaling = sm },
                                label = { Text(if (strings.isArabic) sm.ar else sm.en, maxLines = 1) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(if (strings.isArabic) "تدوير / تكبير (${(zoomFactor * 100).toInt()}%)" else "Zoom (${(zoomFactor * 100).toInt()}%)")
                        Row {
                            IconButton(onClick = { zoomFactor = (zoomFactor - 0.1f).coerceAtLeast(0.7f) }) {
                                Icon(Icons.Filled.ZoomOut, contentDescription = "Zoom Out")
                            }
                            IconButton(onClick = { zoomFactor = (zoomFactor + 0.1f).coerceAtMost(1.3f) }) {
                                Icon(Icons.Filled.ZoomIn, contentDescription = "Zoom In")
                            }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = showDebugHud,
                                onClick = { showDebugHud = !showDebugHud },
                                label = { Text("FPS/RAM HUD") }
                            )
                        }
                        item { FilterChip(selected = !localSmooth, onClick = { localSmooth = !localSmooth }, label = { Text("Crisp") }) }
                        item { FilterChip(selected = localScanlines, onClick = { localScanlines = !localScanlines }, label = { Text("Scanlines") }) }
                        item { FilterChip(selected = localCrt, onClick = { localCrt = !localCrt }, label = { Text("CRT") }) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = settings.soundEnabled,
                            onClick = { viewModel.updateSettings { it.copy(soundEnabled = !it.soundEnabled) } },
                            label = { Text(if (strings.isArabic) "الصوت" else "Sound") }
                        )
                        FilterChip(
                            selected = settings.musicEnabled,
                            onClick = { viewModel.updateSettings { it.copy(musicEnabled = !it.musicEnabled) } },
                            label = { Text(if (strings.isArabic) "الموسيقى" else "Music") }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                showQuickMenu = false
                                viewModel.reloadCurrentGameResources()
                            },
                            modifier = Modifier.weight(1f).testTag("player_reload_resources_btn")
                        ) {
                            Text(if (strings.isArabic) "تحديث الموارد" else "Reload Res", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                showQuickMenu = false
                                showPerGameDialog = true
                            },
                            modifier = Modifier.weight(1f).testTag("player_game_settings_btn")
                        ) {
                            Text(if (strings.isArabic) "إعدادات اللعبة" else "Game Config", maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            showQuickMenu = false
                            onOpenCustomizeControls(activeGame?.id ?: "global")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(strings.customizeControls)
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showQuickMenu = false }) {
                    Text(if (strings.isArabic) "استئناف اللعب" else "Resume")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            showQuickMenu = false
                            viewModel.stopAndResetEngine()
                            onExitPlayer()
                        },
                        modifier = Modifier.testTag("player_menu_reset_btn")
                    ) {
                        Text(if (strings.isArabic) "إعادة ضبط المحرك" else "Reset Engine", color = RetroGold)
                    }
                    TextButton(onClick = {
                        showQuickMenu = false
                        viewModel.stopAndCloseGame()
                        onExitPlayer()
                    }) {
                        Text(if (strings.isArabic) "إغلاق اللعبة" else "Exit Game", color = CoralAlert)
                    }
                }
            }
        )
    }

    val editingGame = activeGame
    if (showPerGameDialog && editingGame != null) {
        PerGameConfigDialog(
            gameId = editingGame.id,
            gameTitle = editingGame.title,
            initial = currentOverride,
            defaultWidth = editingGame.screenWidth,
            defaultHeight = editingGame.screenHeight,
            defaultFps = settings.fpsLimit,
            defaultProfile = settings.compatibilityProfile,
            defaultQuality = settings.graphicsQuality,
            strings = strings,
            onDismiss = { showPerGameDialog = false },
            onClear = {
                viewModel.clearPerGameOverride(editingGame.id)
                showPerGameDialog = false
                viewModel.launchGame(editingGame)
            },
            onApply = { updated ->
                viewModel.updatePerGameOverride(editingGame.id) { updated }
                showPerGameDialog = false
                viewModel.launchGame(editingGame, updated.width, updated.height)
            }
        )
    }
}

@Composable
private fun PerGameConfigDialog(
    gameId: String,
    gameTitle: String,
    initial: PerGameOverride?,
    defaultWidth: Int,
    defaultHeight: Int,
    defaultFps: Int,
    defaultProfile: CompatibilityProfile,
    defaultQuality: GraphicsQuality,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
    onApply: (PerGameOverride) -> Unit
) {
    val ar = strings.isArabic
    var profile by remember { mutableStateOf(CompatibilityProfile.fromKey(initial?.compatibilityProfileKey ?: defaultProfile.key)) }
    var quality by remember { mutableStateOf(GraphicsQuality.fromKey(initial?.graphicsQualityKey ?: defaultQuality.key)) }
    var fps by remember { mutableIntStateOf(initial?.fpsLimit ?: defaultFps) }
    var width by remember { mutableIntStateOf(initial?.width ?: defaultWidth) }
    var height by remember { mutableIntStateOf(initial?.height ?: defaultHeight) }
    var keypadPref by remember { mutableStateOf(initial?.useKeypadMode) }
    var speed by remember { mutableFloatStateOf(initial?.speedMultiplier ?: 1.0f) }
    var scalingKey by remember { mutableStateOf(initial?.scalingMode ?: "keep_aspect") }
    var enable3d by remember { mutableStateOf(initial?.enable3d ?: true) }
    var soundOn by remember { mutableStateOf(initial?.soundEnabled ?: true) }
    var allowNet by remember { mutableStateOf(initial?.allowNetworking ?: false) }
    var vmemMb by remember { mutableIntStateOf(initial?.virtualMemoryMb ?: 64) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (ar) "إعدادات: $gameTitle" else "Config: $gameTitle", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(if (ar) "ملف التوافق (Device Profile)" else "Compatibility Profile", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CompatibilityProfile.entries) { p ->
                        FilterChip(
                            selected = profile == p,
                            onClick = { profile = p },
                            label = { Text(if (ar) p.labelAr else p.labelEn, maxLines = 1) }
                        )
                    }
                }
                Text(if (ar) "حد الإطارات (FPS)" else "FPS Limit", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(30, 45, 60, 90, 120)) { f ->
                        FilterChip(selected = fps == f, onClick = { fps = f }, label = { Text("$f FPS") })
                    }
                }
                Text(if (ar) "السرعة (Speed)" else "Emulation Speed", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(0.5f to "0.5x", 1.0f to "1x", 1.5f to "1.5x", 2.0f to "2x", 3.0f to "3x")) { (spd, lbl) ->
                        FilterChip(selected = kotlin.math.abs(speed - spd) < 0.05f, onClick = { speed = spd }, label = { Text(lbl) })
                    }
                }
                Text(if (ar) "جودة الرسوميات" else "Graphics Quality", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(GraphicsQuality.entries) { q ->
                        FilterChip(
                            selected = quality == q,
                            onClick = { quality = q },
                            label = { Text(if (ar) q.labelAr else q.labelEn, maxLines = 1) }
                        )
                    }
                }
                Text(if (ar) "دقة الشاشة لهذه اللعبة" else "Resolution", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(128 to 160, 176 to 208, 240 to 320, 320 to 240, 360 to 640)) { (w, h) ->
                        FilterChip(
                            selected = width == w && height == h,
                            onClick = { width = w; height = h },
                            label = { Text("${w}×${h}") }
                        )
                    }
                }
                Text(if (ar) "التحجيم (Scaling)" else "Scaling Mode", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ScalingMode.entries) { sm ->
                        FilterChip(
                            selected = scalingKey.equals(sm.name, ignoreCase = true),
                            onClick = { scalingKey = sm.name.lowercase() },
                            label = { Text(if (ar) sm.ar else sm.en, maxLines = 1) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = enable3d,
                        onClick = { enable3d = !enable3d },
                        label = { Text(if (ar) "رسوميات 3D" else "3D / M3G") }
                    )
                    FilterChip(
                        selected = soundOn,
                        onClick = { soundOn = !soundOn },
                        label = { Text(if (ar) "الصوت" else "Sound") }
                    )
                    FilterChip(
                        selected = allowNet,
                        onClick = { allowNet = !allowNet },
                        label = { Text(if (ar) "الشبكة HTTP" else "Network") }
                    )
                }
                Text("${if (ar) "الذاكرة الافتراضية" else "Virtual RAM"}: $vmemMb MB", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = vmemMb.toFloat().coerceIn(16f, 128f),
                    onValueChange = { vmemMb = it.toInt() },
                    valueRange = 16f..128f
                )
                Text(if (ar) "نمط التحكم الافتراضي" else "Default Controller", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = keypadPref == null, onClick = { keypadPref = null }, label = { Text(if (ar) "تلقائي" else "Auto") })
                    FilterChip(selected = keypadPref == true, onClick = { keypadPref = true }, label = { Text("Nokia") })
                    FilterChip(selected = keypadPref == false, onClick = { keypadPref = false }, label = { Text("Gamepad") })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onApply(
                    PerGameOverride(
                        gameId = gameId,
                        width = width,
                        height = height,
                        fpsLimit = fps,
                        compatibilityProfileKey = profile.key,
                        graphicsQualityKey = quality.key,
                        virtualMemoryMb = vmemMb,
                        useKeypadMode = keypadPref,
                        speedMultiplier = speed,
                        allowNetworking = allowNet,
                        enable3d = enable3d,
                        soundEnabled = soundOn,
                        scalingMode = scalingKey
                    )
                )
            }) {
                Text(if (ar) "تطبيق وإعادة تشغيل" else "Apply & Restart")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onClear) {
                    Text(if (ar) "افتراضي" else "Reset", color = CoralAlert)
                }
                TextButton(onClick = onDismiss) {
                    Text(if (ar) "إلغاء" else "Cancel")
                }
            }
        }
    )
}

@Composable
private fun J2meDisplayViewport(
    frameBitmap: android.graphics.Bitmap?,
    session: EmulatorSessionState,
    scalingMode: ScalingMode,
    smoothScaling: Boolean,
    scanlines: Boolean,
    crtFilter: Boolean,
    zoomFactor: Float,
    showDebugHud: Boolean,
    diagnosticsSnapshot: RuntimeDiagnosticsSnapshot,
    emulationSpeed: Float,
    isRecordingFrames: Boolean,
    autoTryStatus: String?,
    strings: AppStrings,
    onPointerDown: (Int, Int) -> Unit,
    onPointerDrag: (Int, Int) -> Unit,
    onPointerUp: (Int, Int) -> Unit,
    onRetry: () -> Unit,
    onRetryWithProfile: (CompatibilityProfile) -> Unit,
    onAutoTryProfiles: () -> Unit,
    onCopyErrorReport: (EmulatorSessionState.Error) -> Unit,
    onShareErrorReport: (EmulatorSessionState.Error) -> Unit,
    onOpenLogs: () -> Unit,
    onStopAndReset: () -> Unit
) {
    val shape = RoundedCornerShape(if (crtFilter) 24.dp else 12.dp)
    val density = LocalDensity.current
    var showTraceback by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize(zoomFactor.coerceIn(0.7f, 1.0f))
            .clip(shape)
            .background(Color.Black)
            .border(1.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.85f), shape),
        contentAlignment = Alignment.Center
    ) {
        when (session) {
            is EmulatorSessionState.Loading -> {
                val activeProgress = (session.progressOverride ?: session.phase.progress.coerceAtLeast(session.stage.progress)).coerceIn(0f, 1f)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(20.dp)
                ) {
                    CircularProgressIndicator(color = CyberCyan)
                    Spacer(Modifier.height(12.dp))
                    if (session.gameTitle.isNotBlank()) {
                        Text(
                            text = session.gameTitle,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        text = autoTryStatus ?: session.detailText.ifBlank {
                            if (strings.isArabic) session.phase.labelAr else session.phase.labelEn
                        },
                        color = CyberCyan,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { activeProgress },
                        modifier = Modifier.fillMaxWidth(0.72f),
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
                    OutlinedButton(
                        onClick = onStopAndReset,
                        modifier = Modifier.testTag("player_stop_reset_btn")
                    ) {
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
                        if (ar) "تعذر تشغيل اللعبة (Smart Error)" else "MIDlet Runtime Error",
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
                                else (if (ar) "عرض سجل الاستدعاء ▼" else "Show Traceback ▼"),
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
                    Text(
                        text = if (ar) "إعادة المحاولة بملف توافق آخر:" else "Retry with Different Profile:",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFCBD5E1)
                    )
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
                        OutlinedButton(
                            onClick = { onCopyErrorReport(session) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (ar) "نسخ التقرير" else "Copy", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenLogs,
                            modifier = Modifier.weight(1f).testTag("player_error_logs_btn")
                        ) {
                            Text(if (ar) "عرض السجل" else "View Logs", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onShareErrorReport(session) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (ar) "مشاركة" else "Share", maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = onAutoTryProfiles,
                        modifier = Modifier.fillMaxWidth().testTag("player_error_autotry_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = CyberCyan, contentColor = Color.Black)
                    ) {
                        Text(if (ar) "تجربة الملفات تلقائياً (Auto-Try)" else "Auto-Try Profiles", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = onRetry, modifier = Modifier.weight(1f)) {
                            Text(if (ar) "إعادة المحاولة" else "Retry", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onStopAndReset,
                            modifier = Modifier.weight(1f).testTag("player_error_reset_btn")
                        ) {
                            Text(if (ar) "إيقاف وإعادة ضبط" else "Stop & Reset", color = CoralAlert, maxLines = 1)
                        }
                    }
                }
            }
            else -> {
                if (frameBitmap != null && !frameBitmap.isRecycled) {
                    val filterQuality = if (smoothScaling && scalingMode != ScalingMode.PIXEL_PERFECT) {
                        FilterQuality.Medium
                    } else {
                        FilterQuality.None
                    }
                    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                        val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                        val fw = frameBitmap.width.toFloat().coerceAtLeast(1f)
                        val fh = frameBitmap.height.toFloat().coerceAtLeast(1f)

                        val imageModifier = when (scalingMode) {
                            ScalingMode.STRETCH_FULL -> Modifier.fillMaxSize()
                            ScalingMode.FIT_SCREEN -> Modifier.fillMaxSize()
                            ScalingMode.KEEP_ASPECT -> {
                                val fitScale = minOf(boxW / fw, boxH / fh)
                                with(density) {
                                    Modifier.size(
                                        width = (fw * fitScale).toDp(),
                                        height = (fh * fitScale).toDp()
                                    )
                                }
                            }
                            ScalingMode.PIXEL_PERFECT -> {
                                val intScale = floor(minOf(boxW / fw, boxH / fh)).toInt().coerceAtLeast(1)
                                with(density) {
                                    Modifier.size(
                                        width = (fw * intScale).toDp().coerceAtMost(maxWidth),
                                        height = (fh * intScale).toDp().coerceAtMost(maxHeight)
                                    )
                                }
                            }
                        }

                        val contentScale = if (scalingMode == ScalingMode.STRETCH_FULL) {
                            ContentScale.FillBounds
                        } else {
                            ContentScale.Fit
                        }

                        Image(
                            bitmap = frameBitmap.asImageBitmap(),
                            contentDescription = "J2ME Game Screen",
                            contentScale = contentScale,
                            filterQuality = filterQuality,
                            modifier = imageModifier
                                .pointerInput(frameBitmap.width, frameBitmap.height) {
                                    awaitPointerEventScope {
                                        var isDown = false
                                        var lastX = 0
                                        var lastY = 0
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val ch = ev.changes.firstOrNull() ?: continue
                                            val sw = size.width.toFloat().coerceAtLeast(1f)
                                            val sh = size.height.toFloat().coerceAtLeast(1f)
                                            val jx = ((ch.position.x / sw) * frameBitmap.width).toInt().coerceIn(0, frameBitmap.width - 1)
                                            val jy = ((ch.position.y / sh) * frameBitmap.height).toInt().coerceIn(0, frameBitmap.height - 1)
                                            if (ch.pressed) {
                                                if (!isDown) {
                                                    isDown = true
                                                    onPointerDown(jx, jy)
                                                } else if (jx != lastX || jy != lastY) {
                                                    onPointerDrag(jx, jy)
                                                }
                                                lastX = jx
                                                lastY = jy
                                                ch.consume()
                                            } else if (isDown) {
                                                isDown = false
                                                onPointerUp(jx, jy)
                                            }
                                        }
                                    }
                                }
                        )
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = CyberCyan, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (strings.isArabic) "جاري تهيئة شاشة اللعبة..." else "Initializing Display...",
                            color = CyberCyan
                        )
                    }
                }
            }
        }

        // Optional Debug FPS + Heap RAM + Recording HUD overlay
        if (showDebugHud && session is EmulatorSessionState.Running) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(Color(0xAA0C0618), RoundedCornerShape(8.dp))
                    .border(1.dp, CyberCyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("player_debug_hud"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${session.realFps} FPS • ${diagnosticsSnapshot.heapUsedMb}/${diagnosticsSnapshot.heapMaxMb}MB • ${emulationSpeed}x",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = NeonEmerald
                )
                if (isRecordingFrames) {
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

        // Optional Retro Scanlines & CRT Vignette Overlay
        if (scanlines || crtFilter) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (scanlines) {
                    var y = 0f
                    while (y < size.height) {
                        drawLine(
                            color = Color.Black.copy(alpha = 0.20f),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.5f
                        )
                        y += 5f
                    }
                }
                if (crtFilter) {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)),
                            radius = size.maxDimension * 0.72f
                        )
                    )
                }
            }
        }
    }
}

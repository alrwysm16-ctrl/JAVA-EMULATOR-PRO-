package com.example.j2me.engine

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.j2me.midp.AudioTonePlayer
import com.example.j2me.midp.MidpRuntime
import com.example.j2me.midp.RecordStoreManager
import com.example.j2me.parser.ParsedJarPackage
import com.example.j2me.vm.VmInterpreter
import com.example.j2me.vm.VmStoppedException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

sealed interface EmulatorSessionState {
    data object Idle : EmulatorSessionState
    data class Loading(
        val stage: EmulatorLoadStage = EmulatorLoadStage.INSPECTING_JAR,
        val gameTitle: String = "",
        val phase: GameSessionPhase = stage.phase
    ) : EmulatorSessionState
    data class Running(
        val gameTitle: String,
        val screenWidth: Int,
        val screenHeight: Int,
        val isPaused: Boolean,
        val realFps: Int
    ) : EmulatorSessionState
    data class Error(
        val message: String,
        val stage: String = GameSessionPhase.ERROR.name,
        val failedClassMethod: String = "",
        val traceback: String = ""
    ) : EmulatorSessionState
}

class J2meEngine(private val context: Context) {

    private val sessionLock = ReentrantLock()
    private val activeSessionSeq = AtomicLong(0L)
    private val isStarting = AtomicBoolean(false)

    private var vmScope: CoroutineScope? = null
    private var interpreter: VmInterpreter? = null
    private var runtime: MidpRuntime? = null
    private var audioPlayer: AudioTonePlayer? = null

    val crashReportManager = CrashReportManager(context.filesDir)
    private val jarIndexCache = JarIndexCache(context.filesDir)
    private val j2meFsRoot = File(context.filesDir, "j2me_fs").apply { mkdirs() }

    private val _sessionState = MutableStateFlow<EmulatorSessionState>(EmulatorSessionState.Idle)
    val sessionState: StateFlow<EmulatorSessionState> = _sessionState.asStateFlow()

    private val _sessionPhase = MutableStateFlow(GameSessionPhase.IDLE)
    val sessionPhase: StateFlow<GameSessionPhase> = _sessionPhase.asStateFlow()

    private val _frameBitmap = MutableStateFlow<Bitmap?>(null)
    val frameBitmap: StateFlow<Bitmap?> = _frameBitmap.asStateFlow()

    private var currentJarBytes: ByteArray? = null
    private var currentJadAttributes: Map<String, String> = emptyMap()
    private var currentGameId: String = ""
    private var currentGameTitle: String = ""
    private var currentOverrideWidth: Int? = null
    private var currentOverrideHeight: Int? = null
    private var currentConfig: EmulationConfig = EmulationConfig()

    private var frameTimestamps = ArrayDeque<Long>()

    var soundEnabled: Boolean = true
        set(value) {
            field = value
            audioPlayer?.soundEnabled = value
        }

    var musicEnabled: Boolean = true
        set(value) {
            field = value
            audioPlayer?.musicEnabled = value
        }

    var volumePercent: Int = 80
        set(value) {
            field = value
            audioPlayer?.volumePercent = value
        }

    var vibrationEnabled: Boolean = true

    fun markExternalPhase(phase: GameSessionPhase, detail: String = phase.labelEn) {
        _sessionPhase.value = phase
        DiagnosticsLogger.updateSnapshot {
            it.copy(
                sessionStatus = phase.name,
                runtimeStatus = phase.name,
                initializationStage = detail
            )
        }
    }

    private fun updateStage(sessionId: Long, stage: EmulatorLoadStage, gameTitle: String) {
        if (activeSessionSeq.get() != sessionId) return
        _sessionPhase.value = stage.phase
        _sessionState.value = EmulatorSessionState.Loading(stage, gameTitle, stage.phase)
        DiagnosticsLogger.updateSnapshot {
            it.copy(
                sessionStatus = stage.phase.name,
                runtimeStatus = stage.phase.name,
                initializationStage = stage.labelEn
            )
        }
    }

    private var lastFrameRecordMs = 0L
    @Volatile var isRecordingFrames: Boolean = false
        private set
    private var recordingFrameIndex = 0
    private var recordingSessionDir: File? = null

    private fun transitionToError(
        sessionId: Long,
        gameId: String,
        gameTitle: String,
        stageName: String,
        errorType: String,
        message: String,
        missingApis: List<String> = emptyList(),
        throwable: Throwable? = null,
        failedClassMethod: String = "",
        traceback: String = ""
    ) {
        if (activeSessionSeq.get() != sessionId) return
        isStarting.set(false)
        _sessionPhase.value = GameSessionPhase.ERROR
        crashReportManager.recordCrash(
            gameId = gameId,
            gameTitle = gameTitle.ifBlank { gameId },
            stage = stageName,
            errorType = errorType,
            message = message,
            missingApis = missingApis,
            throwable = throwable
        )
        DiagnosticsLogger.log("ENGINE", "[$stageName] $errorType: $message", DiagnosticLogLevel.ERROR)
        DiagnosticsLogger.updateSnapshot {
            it.copy(
                runtimeStatus = GameSessionPhase.ERROR.name,
                sessionStatus = GameSessionPhase.ERROR.name,
                initializationStage = stageName,
                lastError = message,
                missingApis = missingApis
            )
        }
        _sessionState.value = EmulatorSessionState.Error(
            message = message,
            stage = stageName,
            failedClassMethod = failedClassMethod,
            traceback = traceback
        )
    }

    fun startJar(
        gameId: String,
        jarBytes: ByteArray,
        jadAttributes: Map<String, String> = emptyMap(),
        overrideWidth: Int? = null,
        overrideHeight: Int? = null,
        config: EmulationConfig = EmulationConfig()
    ) {
        val sessionId: Long
        val scope: CoroutineScope
        sessionLock.withLock {
            // Prevent duplicate concurrent launches of the exact same session while mid-start,
            // or cleanly tear down any active session before starting the new one.
            sessionId = activeSessionSeq.incrementAndGet()
            isStarting.set(true)
            stopLocked(emitIdle = false)

            currentJarBytes = jarBytes
            currentJadAttributes = jadAttributes
            currentGameId = gameId
            currentGameTitle = jadAttributes["MIDlet-Name"] ?: gameId
            currentOverrideWidth = overrideWidth
            currentOverrideHeight = overrideHeight
            currentConfig = config

            _sessionPhase.value = GameSessionPhase.VALIDATING
            _sessionState.value = EmulatorSessionState.Loading(
                stage = EmulatorLoadStage.INSPECTING_JAR,
                gameTitle = currentGameTitle,
                phase = GameSessionPhase.VALIDATING
            )
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            vmScope = scope
        }

        scope.launch {
            var currentStage = EmulatorLoadStage.INSPECTING_JAR
            try {
                if (jarBytes.isEmpty()) {
                    transitionToError(
                        sessionId, gameId, currentGameTitle,
                        GameSessionPhase.VALIDATING.name, "EmptyJar",
                        "Selected JAR file is empty or unreadable."
                    )
                    return@launch
                }

                DiagnosticsLogger.log("ENGINE", "Session #$sessionId starting gameId=$gameId (${jarBytes.size / 1024} KB)")
                currentStage = EmulatorLoadStage.EXTRACTING_JAR
                updateStage(sessionId, currentStage, currentGameTitle)

                val pkg: ParsedJarPackage = jarIndexCache.loadOrBuildPackage(
                    gameId = gameId,
                    jarBytes = jarBytes,
                    jadAttributes = jadAttributes,
                    fastLaunch = config.fastLaunch
                )
                if (activeSessionSeq.get() != sessionId) return@launch

                currentGameTitle = pkg.manifest.name
                val targetW = (overrideWidth ?: pkg.manifest.screenWidth).coerceIn(96, 1280)
                val targetH = (overrideHeight ?: pkg.manifest.screenHeight).coerceIn(96, 1280)

                val compatWarnings = (pkg.compatibility.warnings + pkg.compatibility.unsupportedApis).distinct()
                if (compatWarnings.isNotEmpty()) {
                    DiagnosticsLogger.log(
                        "ENGINE",
                        "Best-effort launch warnings for ${pkg.manifest.name}: ${compatWarnings.joinToString(", ")}",
                        DiagnosticLogLevel.WARN
                    )
                }

                currentStage = EmulatorLoadStage.INIT_RUNTIME
                updateStage(sessionId, currentStage, pkg.manifest.name)

                val mainClass = pkg.manifest.mainClass ?: pkg.classes.keys.firstOrNull()
                if (mainClass.isNullOrBlank()) {
                    transitionToError(
                        sessionId, gameId, pkg.manifest.name,
                        currentStage.name, "MissingMainClass",
                        "Archive contains no Java .class bytecode files to execute."
                    )
                    return@launch
                }

                val rmsDir = File(context.filesDir, "rms/$gameId")
                val rmsManager = RecordStoreManager(rmsDir)
                val audio = AudioTonePlayer(scope).also {
                    it.soundEnabled = soundEnabled
                    it.musicEnabled = musicEnabled
                    it.volumePercent = volumePercent
                }

                currentStage = EmulatorLoadStage.LOADING_LIBRARIES
                updateStage(sessionId, currentStage, pkg.manifest.name)

                val resolvedPlatform = config.resolvedPlatform(pkg.manifest.vendor, pkg.classes.keys)
                val effectiveConfig = config.copy(
                    screenWidth = targetW,
                    screenHeight = targetH
                )
                DiagnosticsLogger.updateSnapshot {
                    it.copy(
                        currentGameTitle = pkg.manifest.name,
                        currentGameId = gameId,
                        currentMidletClass = mainClass,
                        activeProfile = "${config.compatibilityProfile.labelEn} ($resolvedPlatform)",
                        lastError = "",
                        missingApis = compatWarnings
                    )
                }

                // Step: Graphics Surface Self-Test BEFORE handing off to MIDlet
                currentStage = EmulatorLoadStage.PROBING_DISPLAY
                updateStage(sessionId, currentStage, pkg.manifest.name)
                val probeResult = GraphicsSurfaceProbe.runProbe(targetW, targetH)
                if (!probeResult.framebufferOk) {
                    transitionToError(
                        sessionId, gameId, pkg.manifest.name,
                        GameSessionPhase.INITIALIZING_DISPLAY.name, "GraphicsSurfaceFailure",
                        "Graphics surface self-test failed: ${probeResult.detail}"
                    )
                    return@launch
                }
                if (activeSessionSeq.get() != sessionId) return@launch

                lateinit var vm: VmInterpreter
                vm = VmInterpreter(
                    classBytesMap = pkg.classes,
                    vmScope = scope,
                    fpsLimit = config.fpsLimit,
                    onFatalError = { errMsg ->
                        val (failedMethod, traceback) = vm.getLastCallInfo()
                        val diag = buildDiagnosticError(errMsg, vm.missingSymbols)
                        transitionToError(
                            sessionId = sessionId,
                            gameId = gameId,
                            gameTitle = pkg.manifest.name,
                            stageName = GameSessionPhase.RUNNING.name,
                            errorType = "RuntimeException",
                            message = diag,
                            missingApis = vm.missingSymbols.take(6).toList(),
                            failedClassMethod = failedMethod,
                            traceback = traceback
                        )
                    },
                    initialSpeedMultiplier = config.speedMultiplier
                )

                currentStage = EmulatorLoadStage.LOADING_RESOURCES
                updateStage(sessionId, currentStage, pkg.manifest.name)

                val midp = MidpRuntime(
                    interpreter = vm,
                    screenWidth = targetW,
                    screenHeight = targetH,
                    resources = pkg.resources,
                    appProperties = pkg.manifest.rawAttributes,
                    rmsManager = rmsManager,
                    audioPlayer = audio,
                    onFrameReady = { bmp ->
                        if (activeSessionSeq.get() != sessionId || bmp.isRecycled) return@MidpRuntime
                        _frameBitmap.value = bmp
                        maybeCaptureRecordingFrame(bmp)
                        val fps = recordRealFrameAndComputeFps()
                        val st = _sessionState.value
                        if (st is EmulatorSessionState.Running) {
                            _sessionState.value = st.copy(realFps = fps)
                        }
                        DiagnosticsLogger.updateSnapshot {
                            it.copy(
                                currentFps = fps,
                                renderingStatus = "Active (${bmp.width}x${bmp.height} @ $fps FPS)"
                            )
                        }
                    },
                    onVibrate = { ms -> triggerVibration(ms) },
                    onNotifyDestroyed = {
                        if (activeSessionSeq.get() == sessionId) {
                            DiagnosticsLogger.log("ENGINE", "${pkg.manifest.name} notified destroyed cleanly")
                            stop()
                        }
                    },
                    emulationConfig = effectiveConfig,
                    resolvedPlatformProp = resolvedPlatform,
                    sandboxRootDir = j2meFsRoot
                )

                vm.runtime = midp
                sessionLock.withLock {
                    if (activeSessionSeq.get() != sessionId) {
                        vm.stop()
                        midp.release()
                        return@launch
                    }
                    audioPlayer = audio
                    interpreter = vm
                    runtime = midp
                }

                currentStage = EmulatorLoadStage.STARTING_MIDLET
                updateStage(sessionId, currentStage, pkg.manifest.name)

                vm.startEventLoop()
                DiagnosticsLogger.log("VM", "Starting MIDlet $mainClass (${targetW}x$targetH @ ${config.fpsLimit}fps)")
                vm.instantiateAndStartMidlet(mainClass)

                if (activeSessionSeq.get() != sessionId) return@launch

                // Nudge display if MIDlet set a Displayable whose paint hasn't flushed a frame yet
                if (midp.currentDisplayable != null && !midp.hasDrawnContent) {
                    vm.postRepaint()
                }

                isStarting.set(false)
                _sessionPhase.value = GameSessionPhase.RUNNING
                _sessionState.value = EmulatorSessionState.Running(
                    gameTitle = pkg.manifest.name,
                    screenWidth = targetW,
                    screenHeight = targetH,
                    isPaused = false,
                    realFps = 0
                )
                DiagnosticsLogger.updateSnapshot {
                    it.copy(
                        runtimeStatus = GameSessionPhase.RUNNING.name,
                        sessionStatus = GameSessionPhase.RUNNING.name,
                        initializationStage = GameSessionPhase.RUNNING.labelEn,
                        renderingStatus = if (midp.hasDrawnContent) "First frame rendered" else "Waiting for first MIDlet frame"
                    )
                }

                // Readiness watchdog: never leave user stuck forever on black spinner if game never initializes Display/draws
                scope.launch {
                    delay(2000L)
                    if (activeSessionSeq.get() != sessionId) return@launch
                    if (!midp.hasDrawnContent && midp.currentDisplayable != null) {
                        midp.dispatchRepaint()
                    }
                    delay(3500L)
                    if (activeSessionSeq.get() != sessionId) return@launch
                    if (!midp.hasDrawnContent && midp.currentDisplayable == null && _sessionState.value is EmulatorSessionState.Running) {
                        val symHint = if (vm.missingSymbols.isNotEmpty()) {
                            " Missing/unhandled: ${vm.missingSymbols.take(4).joinToString(", ")}"
                        } else ""
                        transitionToError(
                            sessionId, gameId, pkg.manifest.name,
                            GameSessionPhase.INITIALIZING_DISPLAY.name,
                            "NoDisplayableInitialized",
                            "MIDlet started ($mainClass) without initializing a Display screen or rendering any frame.$symHint",
                            vm.missingSymbols.take(6).toList()
                        )
                    }
                }
            } catch (_: VmStoppedException) {
                // Clean stop
            } catch (oom: OutOfMemoryError) {
                System.gc()
                val msg = "OutOfMemoryError while running $currentGameTitle: ${oom.message ?: "heap exhausted"}"
                transitionToError(sessionId, gameId, currentGameTitle, currentStage.name, "OutOfMemoryError", msg, throwable = oom)
            } catch (t: Throwable) {
                val msg = t.message ?: "Failed to start J2ME MIDlet (${t::class.java.simpleName})"
                transitionToError(sessionId, gameId, currentGameTitle, currentStage.name, t::class.java.simpleName, msg, throwable = t)
            } finally {
                isStarting.set(false)
            }
        }
    }

    fun reloadResources(): Boolean {
        val bytes = currentJarBytes ?: return false
        if (currentGameId.isNotBlank()) jarIndexCache.invalidate(currentGameId)
        startJar(
            gameId = currentGameId,
            jarBytes = bytes,
            jadAttributes = currentJadAttributes,
            overrideWidth = currentOverrideWidth,
            overrideHeight = currentOverrideHeight,
            config = currentConfig
        )
        return true
    }

    private fun buildDiagnosticError(errMsg: String, missingSymbols: Set<String>): String {
        val extras = missingSymbols.filter { it != errMsg }.take(3)
        return if (extras.isEmpty()) errMsg else "$errMsg (${extras.joinToString(", ")})"
    }

    private fun recordRealFrameAndComputeFps(): Int {
        val now = System.currentTimeMillis()
        synchronized(frameTimestamps) {
            frameTimestamps.addLast(now)
            while (frameTimestamps.isNotEmpty() && now - frameTimestamps.first() > 1000L) {
                frameTimestamps.removeFirst()
            }
            return frameTimestamps.size
        }
    }

    fun pause() {
        sessionLock.withLock {
            runtime?.releaseAllKeys()
            interpreter?.isPaused = true
            val st = _sessionState.value
            if (st is EmulatorSessionState.Running) {
                _sessionPhase.value = GameSessionPhase.PAUSED
                _sessionState.value = st.copy(isPaused = true)
                DiagnosticsLogger.updateSnapshot {
                    it.copy(
                        runtimeStatus = GameSessionPhase.PAUSED.name,
                        sessionStatus = GameSessionPhase.PAUSED.name
                    )
                }
            }
        }
    }

    fun resume() {
        sessionLock.withLock {
            interpreter?.isPaused = false
            val st = _sessionState.value
            if (st is EmulatorSessionState.Running) {
                _sessionPhase.value = GameSessionPhase.RUNNING
                _sessionState.value = st.copy(isPaused = false)
                DiagnosticsLogger.updateSnapshot {
                    it.copy(
                        runtimeStatus = GameSessionPhase.RUNNING.name,
                        sessionStatus = GameSessionPhase.RUNNING.name
                    )
                }
            }
            interpreter?.postRepaint()
        }
    }

    fun restart() {
        val bytes = currentJarBytes ?: return
        startJar(
            gameId = currentGameId,
            jarBytes = bytes,
            jadAttributes = currentJadAttributes,
            overrideWidth = currentOverrideWidth,
            overrideHeight = currentOverrideHeight,
            config = currentConfig
        )
    }

    fun stop() {
        sessionLock.withLock {
            activeSessionSeq.incrementAndGet()
            isStarting.set(false)
            stopLocked(emitIdle = true)
        }
    }

    fun resetEngine() {
        sessionLock.withLock {
            activeSessionSeq.incrementAndGet()
            isStarting.set(false)
            stopLocked(emitIdle = true)
            if (currentGameId.isNotBlank()) {
                jarIndexCache.invalidate(currentGameId)
            }
            currentJarBytes = null
            currentJadAttributes = emptyMap()
            currentGameId = ""
            currentGameTitle = ""
            DiagnosticsLogger.log("ENGINE", "Engine stopped and reset cleanly to IDLE")
            DiagnosticsLogger.updateSnapshot {
                it.copy(
                    runtimeStatus = GameSessionPhase.IDLE.name,
                    sessionStatus = GameSessionPhase.IDLE.name,
                    initializationStage = GameSessionPhase.IDLE.labelEn,
                    currentGameTitle = "",
                    currentGameId = "",
                    currentMidletClass = "",
                    renderingStatus = "Standby",
                    currentFps = 0,
                    lastError = ""
                )
            }
        }
    }

    private fun stopLocked(emitIdle: Boolean) {
        _sessionPhase.value = GameSessionPhase.STOPPING
        // Clear UI frame reference FIRST so Compose never renders a releasing/stale Bitmap
        _frameBitmap.value = null

        val prevVm = interpreter
        val prevRt = runtime
        val prevScope = vmScope

        interpreter = null
        runtime = null
        audioPlayer = null
        vmScope = null

        prevRt?.releaseAllKeys()
        prevVm?.stopAndAwait(140L)
        prevRt?.release()
        prevScope?.cancel()

        synchronized(frameTimestamps) { frameTimestamps.clear() }
        if (emitIdle) {
            _sessionPhase.value = GameSessionPhase.IDLE
            _sessionState.value = EmulatorSessionState.Idle
            DiagnosticsLogger.updateSnapshot {
                it.copy(
                    runtimeStatus = GameSessionPhase.IDLE.name,
                    sessionStatus = GameSessionPhase.IDLE.name,
                    initializationStage = GameSessionPhase.IDLE.labelEn,
                    renderingStatus = "Standby",
                    currentFps = 0
                )
            }
        }
    }

    fun releaseAllKeys() {
        runtime?.releaseAllKeys()
    }

    fun sendKeyDown(j2meKeyCode: Int) {
        runtime?.handleKeyDown(j2meKeyCode)
    }

    fun sendKeyRepeat(j2meKeyCode: Int) {
        runtime?.handleKeyRepeat(j2meKeyCode)
    }

    fun sendKeyUp(j2meKeyCode: Int) {
        runtime?.handleKeyUp(j2meKeyCode)
    }

    fun sendPointerDown(x: Int, y: Int) {
        runtime?.handlePointerDown(x, y)
    }

    fun sendPointerDrag(x: Int, y: Int) {
        runtime?.handlePointerDrag(x, y)
    }

    fun sendPointerUp(x: Int, y: Int) {
        runtime?.handlePointerUp(x, y)
    }

    fun saveStateToFile(slot: Int = 1): Boolean {
        val vm = interpreter ?: return false
        if (currentGameId.isBlank()) return false
        return runCatching {
            val wasPaused = vm.isPaused
            vm.isPaused = true
            val bytes = vm.exportSaveState()
            val file = File(context.filesDir, "savestates/${currentGameId}_slot$slot.j2s")
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
            vm.isPaused = wasPaused
            DiagnosticsLogger.log("ENGINE", "Saved slot $slot for $currentGameId")
            true
        }.getOrDefault(false)
    }

    fun loadStateFromFile(slot: Int = 1): Boolean {
        val vm = interpreter ?: return false
        if (currentGameId.isBlank()) return false
        val file = File(context.filesDir, "savestates/${currentGameId}_slot$slot.j2s")
        if (!file.exists()) return false
        return runCatching {
            val wasPaused = vm.isPaused
            vm.isPaused = true
            vm.importSaveState(file.readBytes())
            vm.isPaused = wasPaused
            DiagnosticsLogger.log("ENGINE", "Loaded slot $slot for $currentGameId")
            true
        }.getOrDefault(false)
    }

    fun hasSaveState(slot: Int = 1): Boolean {
        if (currentGameId.isBlank()) return false
        return File(context.filesDir, "savestates/${currentGameId}_slot$slot.j2s").exists()
    }

    fun setSpeedMultiplier(multiplier: Float) {
        val clamped = multiplier.coerceIn(0.25f, 4.0f)
        currentConfig = currentConfig.copy(speedMultiplier = clamped)
        interpreter?.speedMultiplier = clamped
        DiagnosticsLogger.log("ENGINE", "Emulation speed set to ${clamped}x")
    }

    fun captureSingleScreenshot(): File? {
        val bmp = _frameBitmap.value ?: return null
        if (bmp.isRecycled) return null
        return runCatching {
            val dir = File(context.filesDir, "screenshots").apply { mkdirs() }
            val safeId = currentGameId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "game" }
            val file = File(dir, "${safeId}_${System.currentTimeMillis()}.png")
            file.outputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            DiagnosticsLogger.log("CAPTURE", "Saved screenshot: ${file.name}")
            file
        }.getOrNull()
    }

    fun startFrameRecording(): File {
        val safeId = currentGameId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "session" }
        val dir = File(context.filesDir, "recordings/${safeId}_${System.currentTimeMillis()}").apply { mkdirs() }
        recordingSessionDir = dir
        recordingFrameIndex = 0
        lastFrameRecordMs = 0L
        isRecordingFrames = true
        DiagnosticsLogger.log("CAPTURE", "Started frame recording -> ${dir.name}")
        return dir
    }

    fun stopFrameRecording(): File? {
        isRecordingFrames = false
        val dir = recordingSessionDir
        DiagnosticsLogger.log("CAPTURE", "Stopped frame recording (${recordingFrameIndex} frames)")
        return dir
    }

    private fun maybeCaptureRecordingFrame(bmp: Bitmap) {
        if (!isRecordingFrames || bmp.isRecycled) return
        val dir = recordingSessionDir ?: return
        val now = System.currentTimeMillis()
        if (now - lastFrameRecordMs < 100L) return // cap burst capture ~10 FPS to protect storage
        if (recordingFrameIndex >= 300) {
            isRecordingFrames = false
            return
        }
        lastFrameRecordMs = now
        val idx = ++recordingFrameIndex
        runCatching {
            val out = File(dir, "frame_${idx.toString().padStart(4, '0')}.png")
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 85, it) }
        }
    }

    private fun triggerVibration(durationMs: Int) {
        if (!vibrationEnabled || durationMs <= 0) return
        val clamped = durationMs.coerceIn(10, 500).toLong()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(clamped, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createOneShot(clamped, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(clamped)
                }
            }
        }
    }
}

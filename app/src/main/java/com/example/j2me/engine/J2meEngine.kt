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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface EmulatorSessionState {
    data object Idle : EmulatorSessionState
    data class Loading(
        val stage: EmulatorLoadStage = EmulatorLoadStage.INSPECTING_JAR,
        val gameTitle: String = ""
    ) : EmulatorSessionState
    data class Running(
        val gameTitle: String,
        val screenWidth: Int,
        val screenHeight: Int,
        val isPaused: Boolean,
        val realFps: Int
    ) : EmulatorSessionState
    data class Error(val message: String) : EmulatorSessionState
}

class J2meEngine(private val context: Context) {

    private var vmScope: CoroutineScope? = null
    private var interpreter: VmInterpreter? = null
    private var runtime: MidpRuntime? = null
    private var audioPlayer: AudioTonePlayer? = null

    val crashReportManager = CrashReportManager(context.filesDir)
    private val jarIndexCache = JarIndexCache(context.filesDir)
    private val j2meFsRoot = File(context.filesDir, "j2me_fs").apply { mkdirs() }

    private val _sessionState = MutableStateFlow<EmulatorSessionState>(EmulatorSessionState.Idle)
    val sessionState: StateFlow<EmulatorSessionState> = _sessionState.asStateFlow()

    private val _frameBitmap = MutableStateFlow<Bitmap?>(null)
    val frameBitmap: StateFlow<Bitmap?> = _frameBitmap.asStateFlow()

    private var currentJarBytes: ByteArray? = null
    private var currentJadAttributes: Map<String, String> = emptyMap()
    private var currentGameId: String = ""
    private var currentGameTitle: String = ""
    private var currentOverrideWidth: Int? = null
    private var currentOverrideHeight: Int? = null
    private var currentConfig: EmulationConfig = EmulationConfig()

    // Real FPS measurement window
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

    fun startJar(
        gameId: String,
        jarBytes: ByteArray,
        jadAttributes: Map<String, String> = emptyMap(),
        overrideWidth: Int? = null,
        overrideHeight: Int? = null,
        config: EmulationConfig = EmulationConfig()
    ) {
        stop()
        currentJarBytes = jarBytes
        currentJadAttributes = jadAttributes
        currentGameId = gameId
        currentOverrideWidth = overrideWidth
        currentOverrideHeight = overrideHeight
        currentConfig = config
        _sessionState.value = EmulatorSessionState.Loading(EmulatorLoadStage.INSPECTING_JAR)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        vmScope = scope

        scope.launch {
            var currentStage = EmulatorLoadStage.INSPECTING_JAR
            try {
                DiagnosticsLogger.log("ENGINE", "Launching gameId=$gameId (${jarBytes.size / 1024} KB)")
                val pkg: ParsedJarPackage = jarIndexCache.loadOrBuildPackage(
                    gameId = gameId,
                    jarBytes = jarBytes,
                    jadAttributes = jadAttributes,
                    fastLaunch = config.fastLaunch
                )
                currentGameTitle = pkg.manifest.name
                val targetW = (overrideWidth ?: pkg.manifest.screenWidth).coerceIn(96, 1280)
                val targetH = (overrideHeight ?: pkg.manifest.screenHeight).coerceIn(96, 1280)

                val blockingApis = pkg.compatibility.unsupportedApis.filter {
                    it.contains("Mascot", ignoreCase = true) ||
                        it.contains("Missing MIDlet", ignoreCase = true)
                }
                if (blockingApis.isNotEmpty()) {
                    val errText = "${pkg.compatibility.summaryAr}\n${pkg.compatibility.summaryEn}\n[${blockingApis.joinToString(", ")}]"
                    crashReportManager.recordCrash(
                        gameId = gameId,
                        gameTitle = pkg.manifest.name,
                        stage = currentStage.name,
                        errorType = "UnsupportedAPI",
                        message = errText,
                        missingApis = blockingApis
                    )
                    _sessionState.value = EmulatorSessionState.Error(errText)
                    return@launch
                }

                currentStage = EmulatorLoadStage.INIT_RUNTIME
                _sessionState.value = EmulatorSessionState.Loading(currentStage, pkg.manifest.name)

                val mainClass = pkg.manifest.mainClass
                    ?: error("No MIDlet main class declared in MANIFEST.MF or JAD")

                val rmsDir = File(context.filesDir, "rms/$gameId")
                val rmsManager = RecordStoreManager(rmsDir)
                val audio = AudioTonePlayer(scope).also {
                    it.soundEnabled = soundEnabled
                    it.musicEnabled = musicEnabled
                    it.volumePercent = volumePercent
                }
                audioPlayer = audio

                currentStage = EmulatorLoadStage.LOADING_LIBRARIES
                _sessionState.value = EmulatorSessionState.Loading(currentStage, pkg.manifest.name)

                val resolvedPlatform = config.resolvedPlatform(pkg.manifest.vendor, pkg.classes.keys)
                val effectiveConfig = config.copy(
                    screenWidth = targetW,
                    screenHeight = targetH
                )
                DiagnosticsLogger.updateSnapshot {
                    it.copy(
                        currentGameTitle = pkg.manifest.name,
                        currentGameId = gameId,
                        activeProfile = "${config.compatibilityProfile.labelEn} ($resolvedPlatform)",
                        lastError = "",
                        missingApis = pkg.compatibility.unsupportedApis
                    )
                }

                lateinit var vm: VmInterpreter
                vm = VmInterpreter(
                    classBytesMap = pkg.classes,
                    vmScope = scope,
                    fpsLimit = config.fpsLimit,
                    onFatalError = { errMsg ->
                        val diag = buildDiagnosticError(errMsg, vm.missingSymbols)
                        crashReportManager.recordCrash(
                            gameId = gameId,
                            gameTitle = pkg.manifest.name,
                            stage = currentStage.name,
                            errorType = "RuntimeException",
                            message = diag,
                            missingApis = vm.missingSymbols.take(6).toList()
                        )
                        if (_sessionState.value !is EmulatorSessionState.Error) {
                            _sessionState.value = EmulatorSessionState.Error(diag)
                        }
                    }
                )

                currentStage = EmulatorLoadStage.LOADING_RESOURCES
                _sessionState.value = EmulatorSessionState.Loading(currentStage, pkg.manifest.name)

                val midp = MidpRuntime(
                    interpreter = vm,
                    screenWidth = targetW,
                    screenHeight = targetH,
                    resources = pkg.resources,
                    appProperties = pkg.manifest.rawAttributes,
                    rmsManager = rmsManager,
                    audioPlayer = audio,
                    onFrameReady = { bmp ->
                        _frameBitmap.value = bmp
                        val fps = recordRealFrameAndComputeFps()
                        val st = _sessionState.value
                        if (st is EmulatorSessionState.Running) {
                            _sessionState.value = st.copy(realFps = fps)
                        }
                        DiagnosticsLogger.updateSnapshot { it.copy(currentFps = fps) }
                    },
                    onVibrate = { ms -> triggerVibration(ms) },
                    onNotifyDestroyed = {
                        DiagnosticsLogger.log("ENGINE", "${pkg.manifest.name} notified destroyed cleanly")
                        _sessionState.value = EmulatorSessionState.Idle
                    },
                    emulationConfig = effectiveConfig,
                    resolvedPlatformProp = resolvedPlatform,
                    sandboxRootDir = j2meFsRoot
                )

                vm.runtime = midp
                interpreter = vm
                runtime = midp

                currentStage = EmulatorLoadStage.STARTING_MIDLET
                _sessionState.value = EmulatorSessionState.Loading(currentStage, pkg.manifest.name)

                vm.startEventLoop()

                _sessionState.value = EmulatorSessionState.Running(
                    gameTitle = pkg.manifest.name,
                    screenWidth = targetW,
                    screenHeight = targetH,
                    isPaused = false,
                    realFps = 0
                )

                DiagnosticsLogger.log("VM", "Starting MIDlet $mainClass (${targetW}x$targetH @ ${config.fpsLimit}fps)")
                vm.instantiateAndStartMidlet(mainClass)
            } catch (_: VmStoppedException) {
                // Clean stop
            } catch (oom: OutOfMemoryError) {
                System.gc()
                val msg = "OutOfMemoryError while running $currentGameTitle: ${oom.message ?: "heap exhausted"}"
                crashReportManager.recordCrash(
                    gameId = gameId,
                    gameTitle = currentGameTitle.ifBlank { gameId },
                    stage = currentStage.name,
                    errorType = "OutOfMemoryError",
                    message = msg,
                    throwable = oom
                )
                _sessionState.value = EmulatorSessionState.Error(msg)
            } catch (t: Throwable) {
                val msg = t.message ?: "Failed to start J2ME MIDlet (${t::class.java.simpleName})"
                crashReportManager.recordCrash(
                    gameId = gameId,
                    gameTitle = currentGameTitle.ifBlank { gameId },
                    stage = currentStage.name,
                    errorType = t::class.java.simpleName,
                    message = msg,
                    throwable = t
                )
                _sessionState.value = EmulatorSessionState.Error(msg)
            }
        }
    }

    fun reloadResources(): Boolean {
        val bytes = currentJarBytes ?: return false
        jarIndexCache.invalidate(currentGameId)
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
        interpreter?.isPaused = true
        val st = _sessionState.value
        if (st is EmulatorSessionState.Running) {
            _sessionState.value = st.copy(isPaused = true)
        }
    }

    fun resume() {
        interpreter?.isPaused = false
        val st = _sessionState.value
        if (st is EmulatorSessionState.Running) {
            _sessionState.value = st.copy(isPaused = false)
        }
        interpreter?.postRepaint()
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
        interpreter?.stop()
        runtime?.release()
        vmScope?.cancel()
        interpreter = null
        runtime = null
        audioPlayer = null
        vmScope = null
        synchronized(frameTimestamps) { frameTimestamps.clear() }
        _frameBitmap.value = null
        _sessionState.value = EmulatorSessionState.Idle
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

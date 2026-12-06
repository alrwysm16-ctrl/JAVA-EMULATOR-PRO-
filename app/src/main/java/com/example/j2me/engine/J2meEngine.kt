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
import com.example.j2me.parser.JarPackageParser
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

sealed interface EmulatorSessionState {
    data object Idle : EmulatorSessionState
    data object Loading : EmulatorSessionState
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

    private val _sessionState = MutableStateFlow<EmulatorSessionState>(EmulatorSessionState.Idle)
    val sessionState: StateFlow<EmulatorSessionState> = _sessionState.asStateFlow()

    private val _frameBitmap = MutableStateFlow<Bitmap?>(null)
    val frameBitmap: StateFlow<Bitmap?> = _frameBitmap.asStateFlow()

    private var currentJarBytes: ByteArray? = null
    private var currentJadAttributes: Map<String, String> = emptyMap()
    private var currentGameId: String = ""
    private var currentOverrideWidth: Int? = null
    private var currentOverrideHeight: Int? = null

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
        overrideHeight: Int? = null
    ) {
        stop()
        currentJarBytes = jarBytes
        currentJadAttributes = jadAttributes
        currentGameId = gameId
        currentOverrideWidth = overrideWidth
        currentOverrideHeight = overrideHeight
        _sessionState.value = EmulatorSessionState.Loading

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        vmScope = scope

        scope.launch {
            try {
                val pkg: ParsedJarPackage = JarPackageParser.parseJarBytes(jarBytes, jadAttributes)
                val targetW = overrideWidth ?: pkg.manifest.screenWidth
                val targetH = overrideHeight ?: pkg.manifest.screenHeight

                val blockingApis = pkg.compatibility.unsupportedApis.filter {
                    it.contains("M3G", ignoreCase = true) ||
                        it.contains("Mascot", ignoreCase = true) ||
                        it.contains("Missing MIDlet", ignoreCase = true)
                }
                if (blockingApis.isNotEmpty()) {
                    _sessionState.value = EmulatorSessionState.Error(
                        "${pkg.compatibility.summaryAr}\n${pkg.compatibility.summaryEn}\n[${blockingApis.joinToString(", ")}]"
                    )
                    return@launch
                }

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

                lateinit var vm: VmInterpreter
                vm = VmInterpreter(
                    classBytesMap = pkg.classes,
                    vmScope = scope,
                    onFatalError = { errMsg ->
                        if (_sessionState.value !is EmulatorSessionState.Error) {
                            _sessionState.value = EmulatorSessionState.Error(
                                buildDiagnosticError(errMsg, vm.missingSymbols)
                            )
                        }
                    }
                )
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
                    },
                    onVibrate = { ms -> triggerVibration(ms) },
                    onNotifyDestroyed = {
                        _sessionState.value = EmulatorSessionState.Idle
                    }
                )

                vm.runtime = midp
                interpreter = vm
                runtime = midp

                _sessionState.value = EmulatorSessionState.Running(
                    gameTitle = pkg.manifest.name,
                    screenWidth = targetW,
                    screenHeight = targetH,
                    isPaused = false,
                    realFps = 0
                )

                vm.startEventLoop()

                // Watchdog to catch games stuck before first display frame
                scope.launch {
                    delay(4000L)
                    if (!vm.isStopped && !vm.isPaused && !midp.hasDrawnContent && _sessionState.value is EmulatorSessionState.Running) {
                        val missing = vm.missingSymbols.take(4).joinToString(", ")
                        val detail = if (missing.isNotBlank()) {
                            "تعذر رسم شاشة اللعبة لعدم اكتمال تنفيذ: $missing"
                        } else {
                            "لم تقم اللعبة برسم أي إطار على الشاشة (تحقق من توافق ملف JAR)"
                        }
                        _sessionState.value = EmulatorSessionState.Error(detail)
                    }
                }

                vm.instantiateAndStartMidlet(mainClass)
            } catch (_: VmStoppedException) {
                // Clean exit
            } catch (t: Throwable) {
                _sessionState.value = EmulatorSessionState.Error(
                    t.message ?: "Failed to start J2ME MIDlet"
                )
            }
        }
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
        startJar(currentGameId, bytes, currentJadAttributes, overrideWidth = currentOverrideWidth, overrideHeight = currentOverrideHeight)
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

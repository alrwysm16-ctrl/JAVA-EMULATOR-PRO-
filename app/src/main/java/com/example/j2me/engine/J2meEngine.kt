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
import com.example.j2me.parser.J2meManifestInfo
import com.example.j2me.parser.JarCompatibilityReport
import com.example.j2me.parser.ParsedJarPackage
import com.example.j2me.vm.VmInterpreter
import com.example.j2me.vm.VmStoppedException
import kotlinx.coroutines.CoroutineExceptionHandler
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
import java.io.InputStream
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
    private var activeArchive: JarArchiveSource? = null

    val crashReportManager = CrashReportManager(context.filesDir)
    private val jarIndexCache = JarIndexCache(context.filesDir)
    private val j2meFsRoot = File(context.filesDir, "j2me_fs").apply { mkdirs() }
    private val jarWorkCache = File(context.cacheDir, "jar_work").apply { mkdirs() }

    private val _sessionState = MutableStateFlow<EmulatorSessionState>(EmulatorSessionState.Idle)
    val sessionState: StateFlow<EmulatorSessionState> = _sessionState.asStateFlow()

    private val _sessionPhase = MutableStateFlow(GameSessionPhase.IDLE)
    val sessionPhase: StateFlow<GameSessionPhase> = _sessionPhase.asStateFlow()

    private val _frameBitmap = MutableStateFlow<Bitmap?>(null)
    val frameBitmap: StateFlow<Bitmap?> = _frameBitmap.asStateFlow()

    private var currentJarBytes: ByteArray? = null
    private var currentJarFile: File? = null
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

    fun handleUncaughtBackgroundException(threadName: String, throwable: Throwable) {
        val activeId = currentGameId.ifBlank { "background" }
        val activeTitle = currentGameTitle.ifBlank { "JAVA EMULATOR PRO" }
        val sid = activeSessionSeq.get()
        val (failedMethod, traceback) = runCatching {
            interpreter?.getLastCallInfo() ?: ("" to "")
        }.getOrDefault("" to "")
        val stackText = buildString {
            appendLine("Thread: $threadName")
            appendLine(throwable.stackTraceToString())
            if (traceback.isNotBlank()) {
                appendLine("--- VM Call Stack ---")
                appendLine(traceback)
            }
        }
        val arMsg = "تعذر متابعة التشغيل بسبب خطأ غير متوقع في الخلفية (${throwable::class.java.simpleName}): ${throwable.message ?: "خطأ في وقت التشغيل"}"
        DiagnosticsLogger.log("CRASH-SHIELD", "Caught uncaught exception on $threadName: ${throwable.message}", DiagnosticLogLevel.ERROR)
        sessionLock.withLock {
            if (_sessionState.value !is EmulatorSessionState.Idle) {
                stopLocked(emitIdle = false)
                transitionToError(
                    sessionId = sid,
                    gameId = activeId,
                    gameTitle = activeTitle,
                    stageName = _sessionPhase.value.name,
                    errorType = throwable::class.java.simpleName,
                    message = arMsg,
                    missingApis = interpreter?.missingSymbols?.take(6)?.toList().orEmpty(),
                    throwable = throwable,
                    failedClassMethod = failedMethod,
                    traceback = stackText
                )
            } else {
                crashReportManager.recordCrash(
                    gameId = activeId,
                    gameTitle = activeTitle,
                    stage = "BACKGROUND",
                    errorType = throwable::class.java.simpleName,
                    message = arMsg,
                    throwable = throwable
                )
            }
        }
    }

    fun startJar(
        gameId: String,
        jarBytes: ByteArray,
        jadAttributes: Map<String, String> = emptyMap(),
        overrideWidth: Int? = null,
        overrideHeight: Int? = null,
        config: EmulationConfig = EmulationConfig(),
        initTimeoutMs: Long = DEFAULT_INIT_TIMEOUT_MS
    ) {
        launchInternal(
            gameId = gameId,
            jarBytes = jarBytes,
            jarFile = null,
            jadAttributes = jadAttributes,
            overrideWidth = overrideWidth,
            overrideHeight = overrideHeight,
            config = config,
            initTimeoutMs = initTimeoutMs
        )
    }

    fun startJarFile(
        gameId: String,
        jarFile: File,
        jadAttributes: Map<String, String> = emptyMap(),
        overrideWidth: Int? = null,
        overrideHeight: Int? = null,
        config: EmulationConfig = EmulationConfig(),
        initTimeoutMs: Long = DEFAULT_INIT_TIMEOUT_MS
    ) {
        launchInternal(
            gameId = gameId,
            jarBytes = null,
            jarFile = jarFile,
            jadAttributes = jadAttributes,
            overrideWidth = overrideWidth,
            overrideHeight = overrideHeight,
            config = config,
            initTimeoutMs = initTimeoutMs
        )
    }

    private fun launchInternal(
        gameId: String,
        jarBytes: ByteArray?,
        jarFile: File?,
        jadAttributes: Map<String, String>,
        overrideWidth: Int?,
        overrideHeight: Int?,
        config: EmulationConfig,
        initTimeoutMs: Long
    ) {
        val sessionId: Long
        val scope: CoroutineScope
        val fallbackTitle = jadAttributes["MIDlet-Name"] ?: gameId

        sessionLock.withLock {
            sessionId = activeSessionSeq.incrementAndGet()
            isStarting.set(true)
            stopLocked(emitIdle = false)

            currentJarBytes = jarBytes
            currentJarFile = jarFile
            currentJadAttributes = jadAttributes
            currentGameId = gameId
            currentGameTitle = fallbackTitle
            currentOverrideWidth = overrideWidth
            currentOverrideHeight = overrideHeight
            currentConfig = config

            _sessionPhase.value = GameSessionPhase.VALIDATING
            _sessionState.value = EmulatorSessionState.Loading(
                stage = EmulatorLoadStage.INSPECTING_JAR,
                gameTitle = currentGameTitle,
                phase = GameSessionPhase.VALIDATING
            )
            val errHandler = CoroutineExceptionHandler { _, throwable ->
                if (activeSessionSeq.get() != sessionId) return@CoroutineExceptionHandler
                val (failedMethod, vmTrace) = runCatching {
                    interpreter?.getLastCallInfo() ?: ("" to "")
                }.getOrDefault("" to "")
                val fullTrace = buildString {
                    appendLine(throwable.stackTraceToString())
                    if (vmTrace.isNotBlank()) {
                        appendLine("--- VM Call Stack ---")
                        appendLine(vmTrace)
                    }
                }
                transitionToError(
                    sessionId = sessionId,
                    gameId = gameId,
                    gameTitle = currentGameTitle,
                    stageName = _sessionPhase.value.name,
                    errorType = throwable::class.java.simpleName,
                    message = "خطأ أثناء تشغيل المحاكي: ${throwable.message ?: throwable::class.java.simpleName}",
                    missingApis = interpreter?.missingSymbols?.take(6)?.toList().orEmpty(),
                    throwable = throwable,
                    failedClassMethod = failedMethod,
                    traceback = fullTrace
                )
            }
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + errHandler)
            vmScope = scope
        }

        val firstFrameRendered = AtomicBoolean(false)

        scope.launch {
            var currentStage = EmulatorLoadStage.INSPECTING_JAR
            var localArchive: JarArchiveSource? = null
            try {
                if (jarFile != null) {
                    if (!jarFile.exists() || jarFile.length() <= 0L) {
                        transitionToError(
                            sessionId, gameId, currentGameTitle,
                            GameSessionPhase.VALIDATING.name, "EmptyJar",
                            "ملف اللعبة غير موجود أو فارغ."
                        )
                        return@launch
                    }
                    DiagnosticsLogger.log("ENGINE", "Session #$sessionId streaming gameId=$gameId (${jarFile.length() / 1024} KB)")
                } else {
                    if (jarBytes == null || jarBytes.isEmpty()) {
                        transitionToError(
                            sessionId, gameId, currentGameTitle,
                            GameSessionPhase.VALIDATING.name, "EmptyJar",
                            "ملف JAR المحدد فارغ أو غير صالح."
                        )
                        return@launch
                    }
                    DiagnosticsLogger.log("ENGINE", "Session #$sessionId starting gameId=$gameId (${jarBytes.size / 1024} KB)")
                }

                currentStage = EmulatorLoadStage.EXTRACTING_JAR
                updateStage(sessionId, currentStage, currentGameTitle)

                val manifest: J2meManifestInfo
                val compat: JarCompatibilityReport
                val classNames: Set<String>
                val initialClasses: Map<String, ByteArray>
                val initialResources: Map<String, ByteArray>
                val classLoader: ((String) -> ByteArray?)?
                val resourceLoader: ((String) -> ByteArray?)?

                if (jarFile != null) {
                    val archive = JarArchiveSource.open(
                        jarFile = jarFile,
                        gameId = gameId,
                        jadAttributes = jadAttributes,
                        jarIndexCache = jarIndexCache,
                        workCacheDir = jarWorkCache,
                        fastLaunch = config.fastLaunch,
                        fallbackName = fallbackTitle
                    )
                    localArchive = archive
                    manifest = archive.manifest
                    compat = archive.compatibility
                    classNames = archive.classNames
                    initialClasses = emptyMap()
                    initialResources = emptyMap()
                    classLoader = archive::readClassBytes
                    resourceLoader = archive::readResourceBytes
                } else {
                    val pkg: ParsedJarPackage = jarIndexCache.loadOrBuildPackage(
                        gameId = gameId,
                        jarBytes = jarBytes!!,
                        jadAttributes = jadAttributes,
                        fastLaunch = config.fastLaunch
                    )
                    manifest = pkg.manifest
                    compat = pkg.compatibility
                    classNames = pkg.classes.keys
                    initialClasses = pkg.classes
                    initialResources = pkg.resources
                    classLoader = null
                    resourceLoader = null
                }

                if (activeSessionSeq.get() != sessionId) {
                    localArchive?.close()
                    return@launch
                }

                currentGameTitle = manifest.name
                val targetW = (overrideWidth ?: manifest.screenWidth).coerceIn(96, 1280)
                val targetH = (overrideHeight ?: manifest.screenHeight).coerceIn(96, 1280)

                val compatWarnings = (compat.warnings + compat.unsupportedApis).distinct()
                if (compatWarnings.isNotEmpty()) {
                    DiagnosticsLogger.log(
                        "ENGINE",
                        "Best-effort launch warnings for ${manifest.name}: ${compatWarnings.joinToString(", ")}",
                        DiagnosticLogLevel.WARN
                    )
                }

                currentStage = EmulatorLoadStage.INIT_RUNTIME
                updateStage(sessionId, currentStage, manifest.name)

                val mainClass = manifest.mainClass ?: classNames.firstOrNull()
                if (mainClass.isNullOrBlank()) {
                    localArchive?.close()
                    transitionToError(
                        sessionId, gameId, manifest.name,
                        currentStage.name, "MissingMainClass",
                        "ملف JAR لا يحتوي على أي فئات Java صالحة للتشغيل."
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
                updateStage(sessionId, currentStage, manifest.name)

                val resolvedPlatform = config.resolvedPlatform(manifest.vendor, classNames)
                val effectiveConfig = config.copy(
                    screenWidth = targetW,
                    screenHeight = targetH
                )
                DiagnosticsLogger.updateSnapshot {
                    it.copy(
                        currentGameTitle = manifest.name,
                        currentGameId = gameId,
                        currentMidletClass = mainClass,
                        activeProfile = "${config.compatibilityProfile.labelEn} ($resolvedPlatform)",
                        lastError = "",
                        missingApis = compatWarnings
                    )
                }

                // Step: Graphics Surface Self-Test BEFORE handing off to MIDlet
                currentStage = EmulatorLoadStage.PROBING_DISPLAY
                updateStage(sessionId, currentStage, manifest.name)
                val probeResult = GraphicsSurfaceProbe.runProbe(targetW, targetH)
                if (!probeResult.framebufferOk) {
                    localArchive?.close()
                    transitionToError(
                        sessionId, gameId, manifest.name,
                        GameSessionPhase.INITIALIZING_DISPLAY.name, "GraphicsSurfaceFailure",
                        "فشل اختبار سطح الرسوميات: ${probeResult.detail}"
                    )
                    return@launch
                }
                if (activeSessionSeq.get() != sessionId) {
                    localArchive?.close()
                    return@launch
                }

                lateinit var vm: VmInterpreter
                vm = VmInterpreter(
                    classBytesMap = initialClasses,
                    vmScope = scope,
                    fpsLimit = config.fpsLimit,
                    onFatalError = { errMsg ->
                        val (failedMethod, traceback) = vm.getLastCallInfo()
                        val diag = buildDiagnosticError(errMsg, vm.missingSymbols)
                        transitionToError(
                            sessionId = sessionId,
                            gameId = gameId,
                            gameTitle = manifest.name,
                            stageName = GameSessionPhase.RUNNING.name,
                            errorType = "RuntimeException",
                            message = diag,
                            missingApis = vm.missingSymbols.take(6).toList(),
                            failedClassMethod = failedMethod,
                            traceback = traceback
                        )
                    },
                    initialSpeedMultiplier = config.speedMultiplier,
                    classByteLoader = classLoader
                )

                currentStage = EmulatorLoadStage.LOADING_RESOURCES
                updateStage(sessionId, currentStage, manifest.name)

                val midp = MidpRuntime(
                    interpreter = vm,
                    screenWidth = targetW,
                    screenHeight = targetH,
                    resources = initialResources,
                    appProperties = manifest.rawAttributes,
                    rmsManager = rmsManager,
                    audioPlayer = audio,
                    onFrameReady = { bmp ->
                        if (activeSessionSeq.get() != sessionId || bmp.isRecycled) return@MidpRuntime
                        firstFrameRendered.set(true)
                        _frameBitmap.value = bmp
                        maybeCaptureRecordingFrame(bmp)
                        val fps = recordRealFrameAndComputeFps()
                        when (val st = _sessionState.value) {
                            is EmulatorSessionState.Running -> {
                                _sessionState.value = st.copy(realFps = fps)
                            }
                            is EmulatorSessionState.Loading -> {
                                isStarting.set(false)
                                _sessionPhase.value = GameSessionPhase.RUNNING
                                _sessionState.value = EmulatorSessionState.Running(
                                    gameTitle = manifest.name,
                                    screenWidth = targetW,
                                    screenHeight = targetH,
                                    isPaused = false,
                                    realFps = fps
                                )
                            }
                            else -> Unit
                        }
                        DiagnosticsLogger.updateSnapshot {
                            it.copy(
                                currentFps = fps,
                                runtimeStatus = GameSessionPhase.RUNNING.name,
                                sessionStatus = GameSessionPhase.RUNNING.name,
                                renderingStatus = "Active (${bmp.width}x${bmp.height} @ $fps FPS)"
                            )
                        }
                    },
                    onVibrate = { ms -> triggerVibration(ms) },
                    onNotifyDestroyed = {
                        if (activeSessionSeq.get() == sessionId) {
                            DiagnosticsLogger.log("ENGINE", "${manifest.name} notified destroyed cleanly")
                            stop()
                        }
                    },
                    emulationConfig = effectiveConfig,
                    resolvedPlatformProp = resolvedPlatform,
                    sandboxRootDir = j2meFsRoot,
                    resourceByteLoader = resourceLoader
                )

                vm.runtime = midp
                sessionLock.withLock {
                    if (activeSessionSeq.get() != sessionId) {
                        vm.stop()
                        midp.release()
                        localArchive?.close()
                        return@launch
                    }
                    audioPlayer = audio
                    interpreter = vm
                    runtime = midp
                    activeArchive = localArchive
                    localArchive = null
                }

                currentStage = EmulatorLoadStage.STARTING_MIDLET
                updateStage(sessionId, currentStage, manifest.name)

                // Smart 15-second initialization-to-first-frame timeout watchdog
                if (initTimeoutMs > 0L) {
                    scope.launch {
                        val startedAt = System.currentTimeMillis()
                        var nudgedAt2s = false
                        var nudgedAt6s = false
                        var nudgedAt10s = false
                        while (activeSessionSeq.get() == sessionId && !firstFrameRendered.get()) {
                            val elapsed = System.currentTimeMillis() - startedAt
                            if (elapsed >= initTimeoutMs) break
                            if (!nudgedAt2s && elapsed >= 1500L) {
                                nudgedAt2s = true
                                if (!midp.hasDrawnContent && midp.currentDisplayable != null) {
                                    vm.postRepaint()
                                    midp.dispatchRepaint()
                                }
                            } else if (!nudgedAt6s && elapsed >= 5000L) {
                                nudgedAt6s = true
                                if (!midp.hasDrawnContent && midp.currentDisplayable != null) {
                                    vm.postRepaint()
                                    midp.dispatchRepaint()
                                }
                            } else if (!nudgedAt10s && elapsed >= 9000L) {
                                nudgedAt10s = true
                                if (!midp.hasDrawnContent && midp.currentDisplayable != null) {
                                    midp.dispatchRepaint()
                                }
                            }
                            delay(250L)
                        }
                        if (activeSessionSeq.get() == sessionId &&
                            !firstFrameRendered.get() &&
                            !midp.hasDrawnContent &&
                            _sessionState.value !is EmulatorSessionState.Error
                        ) {
                            val (failedMethod, vmTrace) = vm.getLastCallInfo()
                            val missingHint = if (vm.missingSymbols.isNotEmpty()) {
                                "\nالواجهات المفقودة: ${vm.missingSymbols.take(5).joinToString(", ")}"
                            } else ""
                            val reason = if (midp.currentDisplayable == null) {
                                "انتهت مهلة التهيئة (${initTimeoutMs / 1000} ثوانٍ) ولم تقم اللعبة بفتح شاشة Display ($mainClass).$missingHint"
                            } else {
                                "انتهت مهلة تهيئة الشاشة الأولى (${initTimeoutMs / 1000} ثوانٍ) وبقي معدل الإطارات 0 FPS ($mainClass).$missingHint"
                            }
                            val apis = vm.missingSymbols.take(6).toList()
                            sessionLock.withLock {
                                if (activeSessionSeq.get() == sessionId) {
                                    stopLocked(emitIdle = false)
                                    transitionToError(
                                        sessionId = sessionId,
                                        gameId = gameId,
                                        gameTitle = manifest.name,
                                        stageName = GameSessionPhase.INITIALIZING_DISPLAY.name,
                                        errorType = "InitializationTimeout",
                                        message = reason,
                                        missingApis = apis,
                                        failedClassMethod = failedMethod.ifBlank { mainClass },
                                        traceback = vmTrace
                                    )
                                }
                            }
                        }
                    }
                }

                vm.startEventLoop()
                DiagnosticsLogger.log("VM", "Starting MIDlet $mainClass (${targetW}x$targetH @ ${config.fpsLimit}fps)")
                vm.instantiateAndStartMidlet(mainClass)

                if (activeSessionSeq.get() != sessionId) return@launch

                if (midp.currentDisplayable != null && !midp.hasDrawnContent) {
                    vm.postRepaint()
                }

                isStarting.set(false)
                if (_sessionState.value !is EmulatorSessionState.Error && _sessionState.value !is EmulatorSessionState.Running) {
                    _sessionPhase.value = GameSessionPhase.RUNNING
                    _sessionState.value = EmulatorSessionState.Running(
                        gameTitle = manifest.name,
                        screenWidth = targetW,
                        screenHeight = targetH,
                        isPaused = false,
                        realFps = if (firstFrameRendered.get()) recordRealFrameAndComputeFps() else 0
                    )
                    DiagnosticsLogger.updateSnapshot {
                        it.copy(
                            runtimeStatus = GameSessionPhase.RUNNING.name,
                            sessionStatus = GameSessionPhase.RUNNING.name,
                            initializationStage = GameSessionPhase.RUNNING.labelEn,
                            renderingStatus = if (midp.hasDrawnContent) "First frame rendered" else "Waiting for first MIDlet frame"
                        )
                    }
                }
            } catch (_: VmStoppedException) {
                localArchive?.close()
            } catch (oom: OutOfMemoryError) {
                localArchive?.close()
                System.gc()
                val msg = "نفدت ذاكرة التشغيل أثناء تشغيل $currentGameTitle: ${oom.message ?: "heap exhausted"}"
                transitionToError(sessionId, gameId, currentGameTitle, currentStage.name, "OutOfMemoryError", msg, throwable = oom)
            } catch (t: Throwable) {
                localArchive?.close()
                val (failedMethod, vmTrace) = runCatching {
                    interpreter?.getLastCallInfo() ?: ("" to "")
                }.getOrDefault("" to "")
                val fullTrace = buildString {
                    appendLine(t.stackTraceToString())
                    if (vmTrace.isNotBlank()) {
                        appendLine("--- VM Call Stack ---")
                        appendLine(vmTrace)
                    }
                }
                val msg = t.message ?: "تعذر تشغيل اللعبة (${t::class.java.simpleName})"
                transitionToError(
                    sessionId = sessionId,
                    gameId = gameId,
                    gameTitle = currentGameTitle,
                    stageName = currentStage.name,
                    errorType = t::class.java.simpleName,
                    message = msg,
                    throwable = t,
                    failedClassMethod = failedMethod,
                    traceback = fullTrace
                )
            } finally {
                isStarting.set(false)
            }
        }
    }

    fun reloadResources(): Boolean {
        if (currentGameId.isNotBlank()) jarIndexCache.invalidate(currentGameId)
        val file = currentJarFile
        if (file != null && file.exists()) {
            startJarFile(
                gameId = currentGameId,
                jarFile = file,
                jadAttributes = currentJadAttributes,
                overrideWidth = currentOverrideWidth,
                overrideHeight = currentOverrideHeight,
                config = currentConfig
            )
            return true
        }
        val bytes = currentJarBytes ?: return false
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

    companion object {
        const val DEFAULT_INIT_TIMEOUT_MS = 15_000L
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
            runtime?.pauseMediaPlayers()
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
            runtime?.resumeMediaPlayers()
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
        val file = currentJarFile
        if (file != null && file.exists()) {
            startJarFile(
                gameId = currentGameId,
                jarFile = file,
                jadAttributes = currentJadAttributes,
                overrideWidth = currentOverrideWidth,
                overrideHeight = currentOverrideHeight,
                config = currentConfig
            )
            return
        }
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
            currentJarFile = null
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
        val prevArchive = activeArchive

        interpreter = null
        runtime = null
        audioPlayer = null
        vmScope = null
        activeArchive = null

        prevRt?.releaseAllKeys()
        prevRt?.pauseMediaPlayers()
        prevVm?.stopAndAwait(160L)
        prevRt?.release()
        prevScope?.cancel()
        prevArchive?.close()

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

package com.example.j2me.engine

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Vibrator
import android.os.VibratorManager
import com.example.j2me.dex.JarToDexConverter
import com.example.j2me.parser.J2meManifestInfo
import com.example.j2me.parser.JarCompatibilityReport
import com.example.j2me.parser.ParsedJarPackage
import com.example.j2me.runtime.AudioTonePlayer
import com.example.j2me.runtime.J2meRuntimeHost
import com.example.j2me.runtime.MmapiAudioManager
import dalvik.system.DexClassLoader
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import javax.microedition.lcdui.Display
import javax.microedition.lcdui.Displayable
import javax.microedition.midlet.MIDlet
import kotlin.concurrent.withLock

sealed interface EmulatorSessionState {
    data object Idle : EmulatorSessionState
    data class Loading(
        val stage: EmulatorLoadStage = EmulatorLoadStage.INSPECTING_JAR,
        val gameTitle: String = "",
        val phase: GameSessionPhase = stage.phase,
        val progressOverride: Float? = null,
        val detailText: String = ""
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

/**
 * ART-backed J2ME Execution Engine.
 * Converts standard J2ME .jar archives via ASM9 + dalvik-dx into cached read-only DEX files,
 * loads classes natively with DexClassLoader, and runs MIDlets inside J2meRuntimeHost.
 */
class J2meEngine(private val context: Context) {

    private val sessionLock = ReentrantLock()
    private val activeSessionSeq = AtomicLong(0L)
    private val isStarting = AtomicBoolean(false)

    private var engineScope: CoroutineScope? = null
    private var audioTonePlayer: AudioTonePlayer? = null
    private var mmapiAudioManager: MmapiAudioManager? = null
    private var activeArchive: JarArchiveSource? = null
    private var midletThread: Thread? = null

    val crashReportManager = CrashReportManager(context.filesDir)
    val runtimeReportStore = GameRuntimeReportStore(context.filesDir)
    private val jarIndexCache = JarIndexCache(context.filesDir)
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
    @Volatile
    private var currentSessionStartedAtMs: Long = 0L
    @Volatile
    private var currentFirstFrameMs: Long = 0L
    @Volatile
    private var currentMaxFps: Int = 0
    @Volatile
    private var currentDexCached: Boolean = false
    @Volatile
    private var currentStaticWarnings: List<String> = emptyList()

    var soundEnabled: Boolean = true
        set(value) {
            field = value
            audioTonePlayer?.soundEnabled = value
            mmapiAudioManager?.refreshVolumes()
        }

    var musicEnabled: Boolean = true
        set(value) {
            field = value
            audioTonePlayer?.musicEnabled = value
            mmapiAudioManager?.refreshVolumes()
        }

    var volumePercent: Int = 80
        set(value) {
            field = value
            audioTonePlayer?.volumePercent = value
            mmapiAudioManager?.refreshVolumes()
        }

    var vibrationEnabled: Boolean = true
        set(value) {
            field = value
            J2meRuntimeHost.vibrationEnabled = value
        }

    private var lastFrameRecordMs = 0L
    @Volatile
    var isRecordingFrames: Boolean = false
        private set
    private var recordingFrameIndex = 0
    private var recordingSessionDir: File? = null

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
        val mergedMissing = (missingApis + J2meRuntimeHost.snapshotMissingApis()).distinct()
        val resolvedTrace = failedClassMethod.ifBlank { J2meRuntimeHost.lastActiveTrace }
        crashReportManager.recordCrash(
            gameId = gameId,
            gameTitle = gameTitle.ifBlank { gameId },
            stage = stageName,
            errorType = errorType,
            message = message,
            missingApis = mergedMissing,
            throwable = throwable
        )
        if (gameId.isNotBlank()) {
            runtimeReportStore.saveReport(
                GameRuntimeCompatibilityReport(
                    gameId = gameId,
                    gameTitle = gameTitle.ifBlank { gameId },
                    status = RuntimeCompatibilityStatus.FAILED,
                    missingApis = mergedMissing,
                    lastClassMethod = resolvedTrace,
                    errorMessage = message,
                    maxFps = currentMaxFps,
                    firstFrameMs = currentFirstFrameMs,
                    dexCached = currentDexCached,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            runtimeReportStore.clearActiveSessionMarker()
        }
        J2meRuntimeHost.log("ENGINE", "[$stageName] $errorType: $message", DiagnosticLogLevel.ERROR)
        DiagnosticsLogger.updateSnapshot {
            it.copy(
                runtimeStatus = GameSessionPhase.ERROR.name,
                sessionStatus = GameSessionPhase.ERROR.name,
                initializationStage = stageName,
                lastError = message,
                missingApis = mergedMissing
            )
        }
        _sessionState.value = EmulatorSessionState.Error(
            message = message,
            stage = stageName,
            failedClassMethod = resolvedTrace,
            traceback = traceback
        )
    }

    fun handleUncaughtBackgroundException(threadName: String, throwable: Throwable) {
        val activeId = currentGameId.ifBlank { "background" }
        val activeTitle = currentGameTitle.ifBlank { "JAVA EMULATOR PRO" }
        val sid = activeSessionSeq.get()
        val lastTrace = J2meRuntimeHost.lastActiveTrace
        val stackText = buildString {
            appendLine("Thread: $threadName")
            if (lastTrace.isNotBlank()) appendLine("Last Trace: $lastTrace")
            appendLine(throwable.stackTraceToString())
        }
        val arMsg =
            "تعذر متابعة التشغيل بسبب خطأ غير متوقع في الخلفية (${throwable::class.java.simpleName}): ${throwable.message ?: "خطأ في وقت التشغيل"}"
        J2meRuntimeHost.log("CRASH-SHIELD", "Uncaught exception on $threadName: ${throwable.message}", DiagnosticLogLevel.ERROR)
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
                    throwable = throwable,
                    failedClassMethod = lastTrace,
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
            currentSessionStartedAtMs = System.currentTimeMillis()
            currentFirstFrameMs = 0L
            currentMaxFps = 0
            currentDexCached = false
            currentStaticWarnings = emptyList()
            runtimeReportStore.markSessionStarted(
                gameId = gameId,
                gameTitle = fallbackTitle,
                stage = EmulatorLoadStage.INSPECTING_JAR.name,
                lastClassMethod = "Engine.launchInternal"
            )

            _sessionPhase.value = GameSessionPhase.VALIDATING
            _sessionState.value = EmulatorSessionState.Loading(
                stage = EmulatorLoadStage.INSPECTING_JAR,
                gameTitle = currentGameTitle,
                phase = GameSessionPhase.VALIDATING
            )
            val errHandler = CoroutineExceptionHandler { _, throwable ->
                if (activeSessionSeq.get() != sessionId) return@CoroutineExceptionHandler
                val trace = J2meRuntimeHost.lastActiveTrace
                transitionToError(
                    sessionId = sessionId,
                    gameId = gameId,
                    gameTitle = currentGameTitle,
                    stageName = _sessionPhase.value.name,
                    errorType = throwable::class.java.simpleName,
                    message = "خطأ أثناء تشغيل المحاكي: ${throwable.message ?: throwable::class.java.simpleName}",
                    throwable = throwable,
                    failedClassMethod = trace,
                    traceback = throwable.stackTraceToString()
                )
            }
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errHandler)
            engineScope = scope
        }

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
                    DiagnosticsLogger.log("ENGINE", "ART Session #$sessionId streaming $gameId (${jarFile.length() / 1024} KB)")
                } else {
                    if (jarBytes == null || jarBytes.isEmpty()) {
                        transitionToError(
                            sessionId, gameId, currentGameTitle,
                            GameSessionPhase.VALIDATING.name, "EmptyJar",
                            "ملف JAR المحدد فارغ أو غير صالح."
                        )
                        return@launch
                    }
                    DiagnosticsLogger.log("ENGINE", "ART Session #$sessionId starting $gameId (${jarBytes.size / 1024} KB)")
                }

                currentStage = EmulatorLoadStage.EXTRACTING_JAR
                updateStage(sessionId, currentStage, currentGameTitle)

                // Always obtain a JarArchiveSource for fast streaming resource lookup inside J2meRuntimeHost
                val backingJarFile: File = jarFile ?: File(jarWorkCache, "${safeFileId(gameId)}_mem.jar").also { out ->
                    out.writeBytes(jarBytes!!)
                }

                val archive = JarArchiveSource.open(
                    jarFile = backingJarFile,
                    gameId = gameId,
                    jadAttributes = jadAttributes,
                    jarIndexCache = jarIndexCache,
                    workCacheDir = jarWorkCache,
                    fastLaunch = config.fastLaunch,
                    fallbackName = fallbackTitle
                )
                localArchive = archive
                val manifest: J2meManifestInfo = archive.manifest
                val compat: JarCompatibilityReport = archive.compatibility
                val classNames: Set<String> = archive.classNames

                if (activeSessionSeq.get() != sessionId) {
                    localArchive.close()
                    return@launch
                }

                currentGameTitle = manifest.name
                val targetW = (overrideWidth ?: manifest.screenWidth).coerceIn(96, 1280)
                val targetH = (overrideHeight ?: manifest.screenHeight).coerceIn(96, 1280)

                val compatWarnings = (compat.warnings + compat.unsupportedApis).distinct()
                currentStaticWarnings = compatWarnings
                if (compatWarnings.isNotEmpty()) {
                    DiagnosticsLogger.log(
                        "ENGINE",
                        "Best-effort ART launch notes for ${manifest.name}: ${compatWarnings.joinToString(", ")}",
                        DiagnosticLogLevel.WARN
                    )
                }

                val mainClass = manifest.mainClass ?: classNames.firstOrNull()
                if (mainClass.isNullOrBlank()) {
                    localArchive.close()
                    transitionToError(
                        sessionId, gameId, manifest.name,
                        currentStage.name, "MissingMainClass",
                        "ملف JAR لا يحتوي على أي فئات Java صالحة للتشغيل."
                    )
                    return@launch
                }

                currentStage = EmulatorLoadStage.INIT_RUNTIME
                updateStage(sessionId, currentStage, manifest.name)
                runtimeReportStore.markSessionStarted(
                    gameId = gameId,
                    gameTitle = manifest.name,
                    stage = currentStage.name,
                    lastClassMethod = mainClass.replace('/', '.')
                )

                val resolvedPlatform = config.resolvedPlatform(manifest.vendor, classNames)
                val effectiveConfig = config.copy(screenWidth = targetW, screenHeight = targetH)
                DiagnosticsLogger.updateSnapshot {
                    it.copy(
                        runtimeVersion = "ART + ASM9 + Dalvik-DX (CLDC 1.1 / MIDP 2.1 / M3G)",
                        currentGameTitle = manifest.name,
                        currentGameId = gameId,
                        currentMidletClass = mainClass.replace('/', '.'),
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
                    localArchive.close()
                    transitionToError(
                        sessionId, gameId, manifest.name,
                        GameSessionPhase.INITIALIZING_DISPLAY.name, "GraphicsSurfaceFailure",
                        "فشل اختبار سطح الرسوميات: ${probeResult.detail}"
                    )
                    return@launch
                }
                if (activeSessionSeq.get() != sessionId) {
                    localArchive.close()
                    return@launch
                }

                // Step: Translate JAR .class files to DEX (cached read-only in filesDir/dex_cache)
                currentStage = EmulatorLoadStage.LOADING_LIBRARIES
                updateStage(sessionId, currentStage, manifest.name)
                val dexResult = JarToDexConverter.convertArchiveToDex(
                    archive = archive,
                    gameId = gameId,
                    filesDir = context.filesDir,
                    forceRebuild = false,
                    onProgress = { processed, total ->
                        if (activeSessionSeq.get() == sessionId && total > 0) {
                            val fraction = (processed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            val pct = (fraction * 100f).toInt()
                            val blended = 0.56f + fraction * 0.24f
                            _sessionPhase.value = GameSessionPhase.LOADING_RESOURCES
                            _sessionState.value = EmulatorSessionState.Loading(
                                stage = EmulatorLoadStage.LOADING_LIBRARIES,
                                gameTitle = manifest.name,
                                phase = GameSessionPhase.LOADING_RESOURCES,
                                progressOverride = blended,
                                detailText = "تحويل الشفرة إلى DEX ($processed/$total • $pct%)"
                            )
                        }
                    }
                )
                currentDexCached = dexResult.fromCache
                if (dexResult.dexFiles.isEmpty()) {
                    localArchive.close()
                    transitionToError(
                        sessionId, gameId, manifest.name,
                        currentStage.name, "DexCompilationError",
                        "تعذر تحويل فئات اللعبة إلى DEX الصالحة للتشغيل على أندرويد."
                    )
                    return@launch
                }
                if (activeSessionSeq.get() != sessionId) {
                    localArchive.close()
                    return@launch
                }

                val dexPath = dexResult.dexFiles.joinToString(File.pathSeparator) { it.absolutePath }
                val optDir = File(JarToDexConverter.getDexOptDir(context.filesDir), safeFileId(gameId)).apply { mkdirs() }
                val dexClassLoader = DexClassLoader(
                    dexPath,
                    optDir.absolutePath,
                    null,
                    context.classLoader
                )

                currentStage = EmulatorLoadStage.LOADING_RESOURCES
                updateStage(sessionId, currentStage, manifest.name)

                val rmsDir = File(context.filesDir, "rms/$gameId")
                val tonePlayer = AudioTonePlayer(scope).also {
                    it.soundEnabled = soundEnabled
                    it.musicEnabled = musicEnabled
                    it.volumePercent = volumePercent
                }
                val audioMgr = MmapiAudioManager(context.cacheDir, tonePlayer)
                val vib = getSystemVibrator()

                sessionLock.withLock {
                    if (activeSessionSeq.get() != sessionId) {
                        localArchive.close()
                        audioMgr.releaseAll()
                        return@launch
                    }
                    audioTonePlayer = tonePlayer
                    mmapiAudioManager = audioMgr
                    activeArchive = localArchive
                    localArchive = null
                }

                J2meRuntimeHost.vibrationEnabled = vibrationEnabled
                J2meRuntimeHost.beginSession(
                    gameId = gameId,
                    gameTitle = manifest.name,
                    archive = archive,
                    config = effectiveConfig,
                    filesDir = context.filesDir,
                    cacheDir = context.cacheDir,
                    rmsRootDir = rmsDir,
                    audioMgr = audioMgr,
                    deviceVibrator = vib,
                    width = targetW,
                    height = targetH
                )
                J2meRuntimeHost.activeClassLoader = dexClassLoader
                J2meRuntimeHost.log(
                    "DEX",
                    "DEX ready: ${dexResult.dexFiles.size} file(s), ${dexResult.classCount} classes (${if (dexResult.fromCache) "cached" else "${dexResult.elapsedMs}ms"})"
                )

                J2meRuntimeHost.onFrameRenderedCallback = {
                    if (activeSessionSeq.get() == sessionId) {
                        val snap = J2meRuntimeHost.copyFrontFrame(null)
                        if (snap != null && !snap.isRecycled) {
                            _frameBitmap.value = snap
                            maybeCaptureRecordingFrame(snap)
                        }
                        val fps = J2meRuntimeHost.measuredFps
                        if (fps > currentMaxFps) currentMaxFps = fps
                        if (currentFirstFrameMs == 0L) {
                            currentFirstFrameMs = (System.currentTimeMillis() - currentSessionStartedAtMs).coerceAtLeast(1L)
                            val missingNow = (currentStaticWarnings + J2meRuntimeHost.snapshotMissingApis()).distinct()
                            val status = if (missingNow.isEmpty()) RuntimeCompatibilityStatus.WORKING else RuntimeCompatibilityStatus.PARTIAL
                            runtimeReportStore.saveReport(
                                GameRuntimeCompatibilityReport(
                                    gameId = gameId,
                                    gameTitle = manifest.name,
                                    status = status,
                                    missingApis = missingNow,
                                    lastClassMethod = J2meRuntimeHost.lastActiveTrace,
                                    errorMessage = "",
                                    maxFps = currentMaxFps,
                                    firstFrameMs = currentFirstFrameMs,
                                    dexCached = currentDexCached,
                                    updatedAtMs = System.currentTimeMillis()
                                )
                            )
                        }
                        when (val st = _sessionState.value) {
                            is EmulatorSessionState.Running -> {
                                if (st.realFps != fps) {
                                    _sessionState.value = st.copy(realFps = fps)
                                }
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
                        val runtimeMissing = (currentStaticWarnings + J2meRuntimeHost.snapshotMissingApis()).distinct()
                        DiagnosticsLogger.updateSnapshot {
                            it.copy(
                                currentFps = fps,
                                runtimeStatus = GameSessionPhase.RUNNING.name,
                                sessionStatus = GameSessionPhase.RUNNING.name,
                                renderingStatus = "Active (${targetW}x${targetH} @ $fps FPS)",
                                missingApis = runtimeMissing
                            )
                        }
                    }
                }

                J2meRuntimeHost.onExitRequested = { reason ->
                    if (activeSessionSeq.get() == sessionId) {
                        DiagnosticsLogger.log("ENGINE", "${manifest.name} exited: $reason")
                        stop()
                    }
                }

                currentStage = EmulatorLoadStage.STARTING_MIDLET
                updateStage(sessionId, currentStage, manifest.name)

                // Smart 15-second initialization-to-first-frame watchdog
                if (initTimeoutMs > 0L) {
                    scope.launch {
                        val startedAt = System.currentTimeMillis()
                        var nudgedAt2s = false
                        var nudgedAt6s = false
                        var nudgedAt10s = false
                        while (activeSessionSeq.get() == sessionId && !J2meRuntimeHost.hasFirstFrame.get()) {
                            val elapsed = System.currentTimeMillis() - startedAt
                            if (elapsed >= initTimeoutMs) break
                            val disp = J2meRuntimeHost.currentDisplayable()
                            if (disp != null) {
                                if (!nudgedAt2s && elapsed >= 1500L) {
                                    nudgedAt2s = true
                                    J2meRuntimeHost.requestRepaint(disp)
                                } else if (!nudgedAt6s && elapsed >= 5000L) {
                                    nudgedAt6s = true
                                    J2meRuntimeHost.requestRepaint(disp)
                                } else if (!nudgedAt10s && elapsed >= 9000L) {
                                    nudgedAt10s = true
                                    J2meRuntimeHost.requestRepaint(disp)
                                }
                            }
                            delay(250L)
                        }
                        if (activeSessionSeq.get() == sessionId &&
                            !J2meRuntimeHost.hasFirstFrame.get() &&
                            _sessionState.value !is EmulatorSessionState.Error
                        ) {
                            val disp = J2meRuntimeHost.currentDisplayable()
                            val lastTrace = J2meRuntimeHost.lastActiveTrace
                            val reason = if (disp == null) {
                                "انتهت مهلة التهيئة (${initTimeoutMs / 1000} ثوانٍ) ولم تقم اللعبة بفتح شاشة Display ($mainClass)."
                            } else {
                                "انتهت مهلة تهيئة الشاشة الأولى (${initTimeoutMs / 1000} ثوانٍ) وبقي معدل الإطارات 0 FPS ($mainClass)."
                            }
                            val tailLog = readRecentGameLogTail(J2meRuntimeHost.gameLogFile)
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
                                        failedClassMethod = lastTrace.ifBlank { mainClass },
                                        traceback = tailLog
                                    )
                                }
                            }
                        }
                    }
                }

                // Instantiate & launch MIDlet on dedicated ART worker thread
                val dotClassName = mainClass.replace('/', '.')
                J2meRuntimeHost.lastActiveTrace = "Class.forName($dotClassName)"
                val worker = Thread({
                    val prevLoader = Thread.currentThread().contextClassLoader
                    Thread.currentThread().contextClassLoader = dexClassLoader
                    try {
                        val clazz = Class.forName(dotClassName, true, dexClassLoader)
                        J2meRuntimeHost.lastActiveTrace = "$dotClassName.<init>()"
                        val ctor = clazz.getDeclaredConstructor().apply { isAccessible = true }
                        val instance = ctor.newInstance()
                        when (instance) {
                            is MIDlet -> {
                                J2meRuntimeHost.activeMidlet = instance
                                J2meRuntimeHost.lastActiveTrace = "$dotClassName.startApp()"
                                J2meRuntimeHost.log("MIDLET", "Invoking $dotClassName.startApp()")
                                instance.requestStartFromHost()
                            }
                            is Displayable -> {
                                val wrapperMidlet = object : MIDlet() {
                                    override fun startApp() {
                                        Display.getDisplay(this).setCurrent(instance)
                                    }
                                    override fun pauseApp() {}
                                    override fun destroyApp(unconditional: Boolean) {}
                                }
                                J2meRuntimeHost.activeMidlet = wrapperMidlet
                                wrapperMidlet.requestStartFromHost()
                            }
                            else -> {
                                throw IllegalStateException("$dotClassName is not a javax.microedition.midlet.MIDlet")
                            }
                        }
                    } catch (t: Throwable) {
                        val root = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
                        if (activeSessionSeq.get() == sessionId && root !is InterruptedException) {
                            val trace = J2meRuntimeHost.lastActiveTrace
                            J2meRuntimeHost.log("MIDLET", "Failure at $trace: ${root.message}", DiagnosticLogLevel.ERROR)
                            val tailLog = readRecentGameLogTail(J2meRuntimeHost.gameLogFile)
                            val fullTrace = buildString {
                                appendLine("Last Trace: $trace")
                                appendLine(root.stackTraceToString())
                                if (tailLog.isNotBlank()) {
                                    appendLine("--- Recent Game Log ---")
                                    appendLine(tailLog)
                                }
                            }
                            sessionLock.withLock {
                                if (activeSessionSeq.get() == sessionId) {
                                    stopLocked(emitIdle = false)
                                    transitionToError(
                                        sessionId = sessionId,
                                        gameId = gameId,
                                        gameTitle = manifest.name,
                                        stageName = currentStage.name,
                                        errorType = root::class.java.simpleName,
                                        message = "تعذر تشغيل اللعبة (${root::class.java.simpleName}): ${root.message ?: dotClassName}",
                                        throwable = root,
                                        failedClassMethod = trace.ifBlank { dotClassName },
                                        traceback = fullTrace
                                    )
                                }
                            }
                        }
                    } finally {
                        Thread.currentThread().contextClassLoader = prevLoader
                    }
                }, "J2ME-ART-Main-$sessionId").apply {
                    isDaemon = true
                    uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { th, thr ->
                        handleUncaughtBackgroundException(th.name, thr)
                    }
                }
                midletThread = worker
                worker.start()

                if (activeSessionSeq.get() != sessionId) return@launch
                isStarting.set(false)
                if (_sessionState.value !is EmulatorSessionState.Error && _sessionState.value !is EmulatorSessionState.Running) {
                    _sessionPhase.value = GameSessionPhase.RUNNING
                    _sessionState.value = EmulatorSessionState.Running(
                        gameTitle = manifest.name,
                        screenWidth = targetW,
                        screenHeight = targetH,
                        isPaused = false,
                        realFps = if (J2meRuntimeHost.hasFirstFrame.get()) J2meRuntimeHost.measuredFps else 0
                    )
                    DiagnosticsLogger.updateSnapshot {
                        it.copy(
                            runtimeStatus = GameSessionPhase.RUNNING.name,
                            sessionStatus = GameSessionPhase.RUNNING.name,
                            initializationStage = GameSessionPhase.RUNNING.labelEn,
                            renderingStatus = if (J2meRuntimeHost.hasFirstFrame.get()) "Active (${targetW}x${targetH})" else "Waiting for first MIDlet frame"
                        )
                    }
                }
            } catch (oom: OutOfMemoryError) {
                localArchive?.close()
                System.gc()
                val msg = "نفدت ذاكرة التشغيل أثناء تشغيل $currentGameTitle: ${oom.message ?: "heap exhausted"}"
                transitionToError(sessionId, gameId, currentGameTitle, currentStage.name, "OutOfMemoryError", msg, throwable = oom)
            } catch (t: Throwable) {
                localArchive?.close()
                val msg = t.message ?: "تعذر تشغيل اللعبة (${t::class.java.simpleName})"
                transitionToError(
                    sessionId = sessionId,
                    gameId = gameId,
                    gameTitle = currentGameTitle,
                    stageName = currentStage.name,
                    errorType = t::class.java.simpleName,
                    message = msg,
                    throwable = t,
                    failedClassMethod = J2meRuntimeHost.lastActiveTrace,
                    traceback = t.stackTraceToString()
                )
            } finally {
                isStarting.set(false)
            }
        }
    }

    fun reloadResources(): Boolean {
        if (currentGameId.isNotBlank()) {
            jarIndexCache.invalidate(currentGameId)
            JarToDexConverter.invalidateGameDex(context.filesDir, currentGameId)
        }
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

    fun pause() {
        sessionLock.withLock {
            J2meRuntimeHost.pauseSession()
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
            J2meRuntimeHost.resumeSession()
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
        _frameBitmap.value = null

        if (currentGameId.isNotBlank() &&
            J2meRuntimeHost.hasFirstFrame.get() &&
            _sessionState.value !is EmulatorSessionState.Error
        ) {
            val missing = (currentStaticWarnings + J2meRuntimeHost.snapshotMissingApis()).distinct()
            val status = if (missing.isEmpty()) RuntimeCompatibilityStatus.WORKING else RuntimeCompatibilityStatus.PARTIAL
            runtimeReportStore.saveReport(
                GameRuntimeCompatibilityReport(
                    gameId = currentGameId,
                    gameTitle = currentGameTitle.ifBlank { currentGameId },
                    status = status,
                    missingApis = missing,
                    lastClassMethod = J2meRuntimeHost.lastActiveTrace,
                    errorMessage = "",
                    maxFps = maxOf(currentMaxFps, J2meRuntimeHost.measuredFps),
                    firstFrameMs = currentFirstFrameMs,
                    dexCached = currentDexCached,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }

        val prevMidletThread = midletThread
        val prevScope = engineScope
        val prevAudio = mmapiAudioManager
        val prevArchive = activeArchive

        midletThread = null
        engineScope = null
        audioTonePlayer = null
        mmapiAudioManager = null
        activeArchive = null

        J2meRuntimeHost.endSession()
        runCatching { prevMidletThread?.interrupt() }
        runCatching { prevAudio?.releaseAll() }
        runCatching { prevScope?.cancel() }
        runCatching { prevArchive?.close() }

        if (emitIdle) {
            runtimeReportStore.clearActiveSessionMarker()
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
        J2meRuntimeHost.releaseAllKeys()
    }

    fun sendKeyDown(j2meKeyCode: Int) {
        J2meRuntimeHost.sendKeyDown(j2meKeyCode)
    }

    fun sendKeyRepeat(j2meKeyCode: Int) {
        J2meRuntimeHost.sendKeyRepeat(j2meKeyCode)
    }

    fun sendKeyUp(j2meKeyCode: Int) {
        J2meRuntimeHost.sendKeyUp(j2meKeyCode)
    }

    fun sendPointerDown(x: Int, y: Int) {
        J2meRuntimeHost.sendPointerDown(x, y)
    }

    fun sendPointerDrag(x: Int, y: Int) {
        J2meRuntimeHost.sendPointerDrag(x, y)
    }

    fun sendPointerUp(x: Int, y: Int) {
        J2meRuntimeHost.sendPointerUp(x, y)
    }

    /**
     * Snapshots current game's RMS RecordStore data to savestates/slotN/ for reliable save backup.
     */
    fun saveStateToFile(slot: Int = 1): Boolean {
        if (currentGameId.isBlank()) return false
        val rmsDir = File(context.filesDir, "rms/$currentGameId")
        val slotDir = File(context.filesDir, "savestates/${safeFileId(currentGameId)}_slot$slot")
        return runCatching {
            slotDir.deleteRecursively()
            slotDir.mkdirs()
            if (rmsDir.exists()) {
                rmsDir.copyRecursively(slotDir, overwrite = true)
            }
            File(slotDir, ".stamp").writeText(System.currentTimeMillis().toString())
            DiagnosticsLogger.log("ENGINE", "Saved RMS snapshot slot $slot for $currentGameId")
            true
        }.getOrDefault(false)
    }

    fun loadStateFromFile(slot: Int = 1): Boolean {
        if (currentGameId.isBlank()) return false
        val slotDir = File(context.filesDir, "savestates/${safeFileId(currentGameId)}_slot$slot")
        if (!slotDir.exists()) return false
        val rmsDir = File(context.filesDir, "rms/$currentGameId")
        return runCatching {
            rmsDir.deleteRecursively()
            rmsDir.mkdirs()
            slotDir.copyRecursively(rmsDir, overwrite = true)
            File(rmsDir, ".stamp").delete()
            DiagnosticsLogger.log("ENGINE", "Restored RMS snapshot slot $slot for $currentGameId")
            restart()
            true
        }.getOrDefault(false)
    }

    fun hasSaveState(slot: Int = 1): Boolean {
        if (currentGameId.isBlank()) return false
        val slotDir = File(context.filesDir, "savestates/${safeFileId(currentGameId)}_slot$slot")
        return slotDir.exists() && File(slotDir, ".stamp").exists()
    }

    fun setSpeedMultiplier(multiplier: Float) {
        val clamped = multiplier.coerceIn(0.25f, 4.0f)
        currentConfig = currentConfig.copy(speedMultiplier = clamped)
        DiagnosticsLogger.log("ENGINE", "Emulation speed set to ${clamped}x")
    }

    fun captureSingleScreenshot(): File? {
        val bmp = _frameBitmap.value ?: J2meRuntimeHost.copyFrontFrame(null) ?: return null
        if (bmp.isRecycled) return null
        return runCatching {
            val dir = File(context.filesDir, "screenshots").apply { mkdirs() }
            val safeId = safeFileId(currentGameId)
            val file = File(dir, "${safeId}_${System.currentTimeMillis()}.png")
            file.outputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            DiagnosticsLogger.log("CAPTURE", "Saved screenshot: ${file.name}")
            file
        }.getOrNull()
    }

    fun startFrameRecording(): File {
        val safeId = safeFileId(currentGameId.ifBlank { "session" })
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
        if (now - lastFrameRecordMs < 100L) return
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

    private fun getSystemVibrator(): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private fun readRecentGameLogTail(logFile: File?): String = runCatching {
        if (logFile == null || !logFile.exists()) return@runCatching ""
        logFile.readLines().takeLast(25).joinToString("\n")
    }.getOrDefault("")

    private fun safeFileId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "game" }
}

package com.example.j2me.runtime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Vibrator
import com.example.j2me.engine.CompatibilityProfile
import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.engine.EmulationConfig
import com.example.j2me.engine.JarArchiveSource
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileWriter
import java.io.InputStream
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.microedition.lcdui.Canvas as LcduiCanvas
import javax.microedition.lcdui.Display
import javax.microedition.lcdui.Displayable
import javax.microedition.lcdui.Graphics
import javax.microedition.lcdui.game.GameCanvas
import javax.microedition.midlet.MIDlet

/**
 * Central ART runtime bridge connecting DEX-loaded J2ME MIDlet/Displayable code
 * to Android's SurfaceView renderer, MMAPI audio, RMS storage, JSR-75 sandboxed FS,
 * input event queue, per-game logging, and the 15s initialization watchdog.
 */
object J2meRuntimeHost {

    @Volatile
    var activeArchive: JarArchiveSource? = null
        private set

    @Volatile
    var activeClassLoader: ClassLoader? = null

    @Volatile
    var activeMidlet: MIDlet? = null

    @Volatile
    var activeConfig: EmulationConfig = EmulationConfig()
        private set

    @Volatile
    var currentGameId: String = ""
        private set

    @Volatile
    var currentGameTitle: String = ""
        private set

    @Volatile
    var screenWidth: Int = 240
        private set

    @Volatile
    var screenHeight: Int = 320
        private set

    @Volatile
    var rmsManager: RecordStoreManager? = null
        private set

    @Volatile
    var audioManager: MmapiAudioManager? = null
        private set

    @Volatile
    var vibrator: Vibrator? = null

    @Volatile
    var vibrationEnabled: Boolean = true

    @Volatile
    var j2meFsRoot: File = File(".")
        private set

    @Volatile
    var gameLogFile: File? = null
        private set

    private var logWriter: PrintWriter? = null
    private val logLock = Any()

    // Active framebuffer presented to GameSurfaceView
    private val fbLock = Any()
    @Volatile
    var frontBitmap: Bitmap? = null
        private set
    private var backBitmap: Bitmap? = null
    @Volatile
    var frameSequenceId: Long = 0L
        private set

    val hasFirstFrame = AtomicBoolean(false)
    val isPaused = AtomicBoolean(false)
    val isStopped = AtomicBoolean(true)

    @Volatile
    var lastActiveTrace: String = "Idle"

    @Volatile
    var onExitRequested: ((reason: String) -> Unit)? = null

    @Volatile
    var onFrameRenderedCallback: (() -> Unit)? = null

    private val frameTimesMs = ArrayDeque<Long>(64)
    @Volatile
    var measuredFps: Int = 0
        private set

    private val eventQueue = LinkedBlockingQueue<Runnable>(512)
    private var eventWorkerThread: Thread? = null
    private var watchdogThread: Thread? = null
    private val sessionSeq = AtomicLong(0L)
    private val activeDisplayInstances = CopyOnWriteArrayList<Display>()
    private val activeDisplaysByMidlet = hashMapOf<MIDlet, Display>()

    val heldKeyCodes = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private val recordedMissingApis: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    fun snapshotMissingApis(): List<String> = synchronized(recordedMissingApis) {
        recordedMissingApis.toList()
    }

    @JvmOverloads
    fun recordMissingApi(
        className: String,
        methodName: String,
        reason: String = "unsupported/stub"
    ) {
        val signature = if (methodName.isBlank()) className else "$className.$methodName"
        lastActiveTrace = "$signature ($reason)"
        val added = synchronized(recordedMissingApis) {
            if (recordedMissingApis.size < 64) recordedMissingApis.add(signature) else false
        }
        if (added) {
            log("MISSING-API", "$signature -> $reason", DiagnosticLogLevel.WARN)
        }
    }

    fun beginSession(
        gameId: String,
        gameTitle: String,
        archive: JarArchiveSource?,
        config: EmulationConfig,
        filesDir: File,
        cacheDir: File,
        rmsRootDir: File,
        audioMgr: MmapiAudioManager,
        deviceVibrator: Vibrator?,
        width: Int,
        height: Int
    ): Long {
        endSession()
        val seq = sessionSeq.incrementAndGet()
        currentGameId = gameId
        currentGameTitle = gameTitle
        activeArchive = archive
        activeConfig = config
        screenWidth = width.coerceIn(96, 1080)
        screenHeight = height.coerceIn(96, 1920)
        rmsManager = RecordStoreManager(rmsRootDir.apply { mkdirs() })
        audioManager = audioMgr
        vibrator = deviceVibrator
        j2meFsRoot = File(filesDir, "j2me_fs").apply { mkdirs() }
        hasFirstFrame.set(false)
        isPaused.set(false)
        isStopped.set(false)
        heldKeyCodes.clear()
        synchronized(recordedMissingApis) { recordedMissingApis.clear() }
        lastActiveTrace = "beginSession($gameTitle)"
        frameSequenceId = 0L
        measuredFps = 0
        synchronized(frameTimesMs) { frameTimesMs.clear() }
        synchronized(activeDisplaysByMidlet) {
            activeDisplaysByMidlet.clear()
            activeDisplayInstances.clear()
        }

        synchronized(fbLock) {
            frontBitmap = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.BLACK)
            }
            backBitmap = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.BLACK)
            }
        }

        openGameLog(filesDir, gameId, gameTitle)
        log("HOST", "Session #$seq started: $gameTitle (${screenWidth}x$screenHeight, profile=${config.compatibilityProfile.key})")
        startEventDispatchThread(seq)
        return seq
    }

    fun getCurrentSessionSeq(): Long = sessionSeq.get()

    fun endSession() {
        sessionSeq.incrementAndGet()
        isStopped.set(true)
        isPaused.set(false)
        heldKeyCodes.clear()
        onExitRequested = null
        onFrameRenderedCallback = null

        eventWorkerThread?.interrupt()
        eventWorkerThread = null
        watchdogThread?.interrupt()
        watchdogThread = null
        eventQueue.clear()

        val mid = activeMidlet
        activeMidlet = null
        if (mid != null) {
            runCatching { mid.requestDestroyFromHost() }
        }
        synchronized(activeDisplaysByMidlet) {
            activeDisplayInstances.forEach { disp ->
                val cur = runCatching { disp.getCurrent() }.getOrNull()
                if (cur is GameCanvas) {
                    runCatching { cur.disposeOffscreenBuffer() }
                }
            }
            activeDisplaysByMidlet.clear()
            activeDisplayInstances.clear()
        }

        runCatching { audioManager?.releaseAll() }
        audioManager = null
        runCatching { activeArchive?.close() }
        activeArchive = null
        activeClassLoader = null

        synchronized(fbLock) {
            val oldFront = frontBitmap
            val oldBack = backBitmap
            frontBitmap = null
            backBitmap = null
            runCatching { if (oldFront != null && !oldFront.isRecycled) oldFront.recycle() }
            runCatching { if (oldBack != null && !oldBack.isRecycled) oldBack.recycle() }
        }
        closeGameLog()
    }

    fun getOrCreateDisplay(midlet: MIDlet): Display {
        synchronized(activeDisplaysByMidlet) {
            activeDisplaysByMidlet[midlet]?.let { return it }
            val created = Display(midlet)
            activeDisplaysByMidlet[midlet] = created
            activeDisplayInstances.add(created)
            return created
        }
    }

    fun currentDisplayable(): Displayable? {
        val mid = activeMidlet
        if (mid != null) {
            synchronized(activeDisplaysByMidlet) {
                activeDisplaysByMidlet[mid]?.getCurrent()?.let { return it }
            }
        }
        return activeDisplayInstances.firstOrNull()?.getCurrent()
    }

    fun notifyDisplayableChanged(displayable: Displayable?) {
        val label = displayable?.javaClass?.name ?: "null"
        lastActiveTrace = "Display.setCurrent($label)"
        log("DISPLAY", "Active Displayable -> $label")
        if (displayable != null) {
            renderDisplayableFrame(displayable)
        }
    }

    fun requestRepaint(displayable: Displayable) {
        if (isStopped.get() || isPaused.get()) return
        if (displayable !== currentDisplayable()) return
        postEvent {
            renderDisplayableFrame(displayable)
        }
    }

    fun renderDisplayableImmediate(displayable: Displayable) {
        if (isStopped.get()) return
        renderDisplayableFrame(displayable)
    }

    private fun renderDisplayableFrame(displayable: Displayable) {
        if (isStopped.get()) return
        val back = synchronized(fbLock) { backBitmap } ?: return
        if (back.isRecycled) return

        val g = Graphics(back)
        // Clear to authentic light/dark LCD canvas defaults depending on Displayable type
        if (displayable !is LcduiCanvas) {
            val c = Canvas(back)
            c.drawColor(Color.rgb(245, 246, 250))
        }
        runCatching {
            displayable._hostRender(g, screenWidth, screenHeight)
        }.onFailure { err ->
            log("RENDER", "Exception painting ${displayable.javaClass.name}: ${err.message}", DiagnosticLogLevel.WARN)
        }

        if (g.hasDrawnAnyContent || displayable !is LcduiCanvas) {
            presentBitmap(back)
        }
    }

    fun presentBitmap(source: Bitmap) {
        if (isStopped.get() || source.isRecycled) return
        synchronized(fbLock) {
            val front = frontBitmap ?: return
            if (front.isRecycled) return
            if (source !== front) {
                val c = Canvas(front)
                c.drawBitmap(source, 0f, 0f, null)
            }
            frameSequenceId++
        }
        hasFirstFrame.set(true)
        recordFpsFrame()
        onFrameRenderedCallback?.invoke()
    }

    fun copyFrontFrame(target: Bitmap?): Bitmap? {
        synchronized(fbLock) {
            val front = frontBitmap ?: return null
            if (front.isRecycled) return null
            val out = if (target != null && !target.isRecycled && target.width == front.width && target.height == front.height) {
                target
            } else {
                Bitmap.createBitmap(front.width, front.height, Bitmap.Config.ARGB_8888)
            }
            val c = Canvas(out)
            c.drawBitmap(front, 0f, 0f, null)
            return out
        }
    }

    private fun recordFpsFrame() {
        val now = System.currentTimeMillis()
        synchronized(frameTimesMs) {
            frameTimesMs.addLast(now)
            while (frameTimesMs.isNotEmpty() && now - frameTimesMs.first() > 1000L) {
                frameTimesMs.removeFirst()
            }
            measuredFps = frameTimesMs.size
        }
    }

    fun postEvent(task: Runnable) {
        if (isStopped.get()) return
        if (!eventQueue.offer(task)) {
            // Drop oldest pending repaint/event under extreme load so queue stays bounded
            eventQueue.poll()
            eventQueue.offer(task)
        }
    }

    fun sendKeyDown(keyCode: Int) {
        if (isStopped.get() || isPaused.get()) return
        heldKeyCodes.add(keyCode)
        val disp = currentDisplayable() ?: return
        postEvent {
            lastActiveTrace = "keyPressed($keyCode) on ${disp.javaClass.simpleName}"
            runCatching { disp._hostKeyPressed(keyCode) }
        }
    }

    fun sendKeyRepeat(keyCode: Int) {
        if (isStopped.get() || isPaused.get()) return
        val disp = currentDisplayable() ?: return
        postEvent {
            runCatching { disp._hostKeyRepeated(keyCode) }
        }
    }

    fun sendKeyUp(keyCode: Int) {
        heldKeyCodes.remove(keyCode)
        if (isStopped.get() || isPaused.get()) return
        val disp = currentDisplayable() ?: return
        postEvent {
            runCatching { disp._hostKeyReleased(keyCode) }
        }
    }

    fun releaseAllKeys() {
        val keys = heldKeyCodes.toList()
        heldKeyCodes.clear()
        val disp = currentDisplayable() ?: return
        if (isStopped.get()) return
        keys.forEach { k ->
            postEvent { runCatching { disp._hostKeyReleased(k) } }
        }
    }

    fun sendPointerDown(x: Int, y: Int) {
        if (isStopped.get() || isPaused.get()) return
        val disp = currentDisplayable() ?: return
        postEvent { runCatching { disp._hostPointerPressed(x, y) } }
    }

    fun sendPointerDrag(x: Int, y: Int) {
        if (isStopped.get() || isPaused.get()) return
        val disp = currentDisplayable() ?: return
        postEvent { runCatching { disp._hostPointerDragged(x, y) } }
    }

    fun sendPointerUp(x: Int, y: Int) {
        if (isStopped.get() || isPaused.get()) return
        val disp = currentDisplayable() ?: return
        postEvent { runCatching { disp._hostPointerReleased(x, y) } }
    }

    fun getKeyStatesBitmask(): Int {
        var mask = 0
        for (code in heldKeyCodes) {
            mask = mask or when (code) {
                -1, 50 -> LcduiCanvas.UP_PRESSED
                -2, 56 -> LcduiCanvas.DOWN_PRESSED
                -3, 52 -> LcduiCanvas.LEFT_PRESSED
                -4, 54 -> LcduiCanvas.RIGHT_PRESSED
                -5, 53 -> LcduiCanvas.FIRE_PRESSED
                49 -> LcduiCanvas.GAME_A_PRESSED
                51 -> LcduiCanvas.GAME_B_PRESSED
                55 -> LcduiCanvas.GAME_C_PRESSED
                57 -> LcduiCanvas.GAME_D_PRESSED
                else -> 0
            }
        }
        return mask
    }

    fun pauseSession() {
        if (isStopped.get()) return
        isPaused.set(true)
        releaseAllKeys()
        runCatching { audioManager?.pauseAll() }
        val mid = activeMidlet
        if (mid != null) {
            postEvent { runCatching { mid.requestPauseFromHost() } }
        }
    }

    fun resumeSession() {
        if (isStopped.get()) return
        isPaused.set(false)
        val mid = activeMidlet
        if (mid != null) {
            postEvent {
                runCatching { mid.requestStartFromHost() }
                currentDisplayable()?.let { renderDisplayableFrame(it) }
            }
        }
    }

    fun readResourceBytes(rawPath: String, callerClassName: String? = null): ByteArray? {
        val archive = activeArchive ?: return null
        val normalized = rawPath.replace('\\', '/')
        if (normalized.startsWith("/")) {
            return archive.readResourceBytes(normalized.trimStart('/'))
        }
        if (!callerClassName.isNullOrBlank()) {
            val pkg = callerClassName.replace('.', '/').substringBeforeLast('/', "")
            if (pkg.isNotEmpty()) {
                archive.readResourceBytes("$pkg/$normalized")?.let { return it }
            }
        }
        return archive.readResourceBytes(normalized)
    }

    fun openResourceStream(rawPath: String, callerClassName: String? = null): InputStream? {
        val bytes = readResourceBytes(rawPath, callerClassName) ?: return null
        return ByteArrayInputStream(bytes)
    }

    fun getAppProperty(key: String): String? {
        val manifest = activeArchive?.manifest ?: return null
        manifest.rawAttributes[key]?.let { return it }
        return manifest.rawAttributes.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
    }

    fun getSystemProperty(key: String): String? {
        val cfg = activeConfig
        val vendor = activeArchive?.manifest?.vendor ?: ""
        val platform = cfg.resolvedPlatform(vendor)
        return when (key) {
            "microedition.platform" -> platform
            "microedition.profiles" -> cfg.midpVersion
            "microedition.configuration" -> cfg.cldcVersion
            "microedition.locale" -> Locale.getDefault().toString().replace('_', '-')
            "microedition.encoding" -> "UTF-8"
            "microedition.m3g.version" -> "1.1"
            "microedition.media.version" -> "1.1"
            "microedition.io.file.FileConnection.version" -> "1.0"
            "fileconn.dir.photos" -> "file:///root/photos/"
            "fileconn.dir.music" -> "file:///root/music/"
            "fileconn.dir.graphics" -> "file:///root/graphics/"
            "fileconn.dir.tones" -> "file:///root/tones/"
            "fileconn.dir.private" -> "file:///root/"
            "file.separator" -> "/"
            "com.nokia.mid.dateformat" -> "dd-MM-yyyy"
            "com.nokia.mid.timeformat" -> "HH:mm"
            "supports.mixing" -> "true"
            "supports.audio.capture" -> "false"
            "supports.video.capture" -> "false"
            "supports.recording" -> "false"
            else -> runCatching { System.getProperty(key) }.getOrNull()
        }
    }

    fun vibrate(durationMs: Int): Boolean {
        if (!vibrationEnabled || durationMs <= 0) return false
        val vib = vibrator ?: return false
        return runCatching {
            @Suppress("DEPRECATION")
            vib.vibrate(durationMs.coerceIn(10, 2000).toLong())
            true
        }.getOrDefault(false)
    }

    fun notifyMidletExited(reason: String = "MIDlet destroyed") {
        log("MIDLET", "Exit requested: $reason")
        onExitRequested?.invoke(reason)
    }

    fun getGameLogFileFor(filesDir: File, gameId: String): File {
        val dir = File(filesDir, "game_logs").apply { mkdirs() }
        val safe = gameId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "game" }
        return File(dir, "$safe.log")
    }

    fun log(tag: String, message: String, level: DiagnosticLogLevel = DiagnosticLogLevel.INFO) {
        DiagnosticsLogger.log(tag, message, level)
        synchronized(logLock) {
            val w = logWriter ?: return
            val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
            w.println("[$ts] [$level/$tag] $message")
            w.flush()
        }
    }

    private fun openGameLog(filesDir: File, gameId: String, gameTitle: String) {
        closeGameLog()
        val f = getGameLogFileFor(filesDir, gameId)
        gameLogFile = f
        synchronized(logLock) {
            runCatching {
                logWriter = PrintWriter(FileWriter(f, false), true).apply {
                    println("=== JAVA EMULATOR PRO GAME LOG ===")
                    println("Game: $gameTitle ($gameId)")
                    println("Started: ${Date()}")
                    println("==================================")
                }
            }
        }
    }

    private fun closeGameLog() {
        synchronized(logLock) {
            runCatching {
                logWriter?.flush()
                logWriter?.close()
            }
            logWriter = null
        }
    }

    private fun startEventDispatchThread(seq: Long) {
        eventWorkerThread = Thread({
            while (sessionSeq.get() == seq && !isStopped.get()) {
                try {
                    val task = eventQueue.take()
                    if (sessionSeq.get() != seq || isStopped.get()) break
                    task.run()
                } catch (_: InterruptedException) {
                    break
                } catch (t: Throwable) {
                    log("EVENT", "Event loop error: ${t.message}", DiagnosticLogLevel.WARN)
                }
            }
        }, "J2ME-ART-EventLoop-$seq").apply {
            isDaemon = true
            start()
        }
    }
}

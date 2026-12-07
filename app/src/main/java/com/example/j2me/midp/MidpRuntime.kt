package com.example.j2me.midp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.engine.EmulationConfig
import com.example.j2me.m3g.M3gNativeBridge
import com.example.j2me.m3g.MascotCapsuleBridge
import com.example.j2me.vm.VmArray
import com.example.j2me.vm.VmInterpreter
import com.example.j2me.vm.VmObject
import com.example.j2me.vm.VmStoppedException
import com.example.j2me.vm.VmThrownException
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.util.Calendar
import java.util.Date
import java.util.Random
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.*

private open class GameLayerState(
    var x: Int = 0,
    var y: Int = 0,
    var width: Int = 0,
    var height: Int = 0,
    var visible: Boolean = true
)

private class SpriteState(
    var image: MidpImage,
    val frameWidth: Int,
    val frameHeight: Int
) : GameLayerState(0, 0, frameWidth, frameHeight, true) {
    val cols = (image.width / frameWidth.coerceAtLeast(1)).coerceAtLeast(1)
    val rows = (image.height / frameHeight.coerceAtLeast(1)).coerceAtLeast(1)
    val rawFrameCount = (cols * rows).coerceAtLeast(1)
    var sequence: IntArray = IntArray(rawFrameCount) { it }
    var seqIndex: Int = 0
    var transform: Int = 0
    var refX: Int = 0
    var refY: Int = 0
    var collX: Int = 0
    var collY: Int = 0
    var collW: Int = frameWidth
    var collH: Int = frameHeight

    fun currentRawFrame(): Int = sequence.getOrElse(seqIndex) { 0 }.coerceIn(0, rawFrameCount - 1)

    fun paint(g: MidpGraphics) {
        if (!visible) return
        val raw = currentRawFrame()
        val sx = (raw % cols) * frameWidth
        val sy = (raw / cols) * frameHeight
        g.drawRegion(image, sx, sy, frameWidth, frameHeight, transform, x, y, 20)
    }
}

private class TiledLayerState(
    val columns: Int,
    val rows: Int,
    var image: MidpImage,
    val tileWidth: Int,
    val tileHeight: Int
) : GameLayerState(0, 0, columns * tileWidth, rows * tileHeight, true) {
    val cells = IntArray(columns * rows)
    val animatedTiles = mutableListOf<Int>() // index 0 maps to tile -1
    val srcCols = (image.width / tileWidth.coerceAtLeast(1)).coerceAtLeast(1)
    val srcRows = (image.height / tileHeight.coerceAtLeast(1)).coerceAtLeast(1)
    val maxStaticTile = srcCols * srcRows

    fun resolveTile(index: Int): Int {
        return when {
            index == 0 -> 0
            index > 0 -> index
            else -> animatedTiles.getOrElse(-index - 1) { 0 }
        }
    }

    fun paint(g: MidpGraphics) {
        if (!visible) return
        for (r in 0 until rows) {
            for (c in 0 until columns) {
                var tile = resolveTile(cells[r * columns + c])
                if (tile <= 0 || tile > maxStaticTile) continue
                tile -= 1
                val sx = (tile % srcCols) * tileWidth
                val sy = (tile / srcCols) * tileHeight
                g.drawRegion(image, sx, sy, tileWidth, tileHeight, 0, x + c * tileWidth, y + r * tileHeight, 20)
            }
        }
    }
}

private class LayerManagerState {
    val layers = mutableListOf<VmObject>()
    var viewX = 0
    var viewY = 0
    var viewW = Int.MAX_VALUE
    var viewH = Int.MAX_VALUE
}

class MidpRuntime(
    val interpreter: VmInterpreter,
    val screenWidth: Int,
    val screenHeight: Int,
    val resources: Map<String, ByteArray>,
    val appProperties: Map<String, String>,
    val rmsManager: RecordStoreManager,
    val audioPlayer: AudioTonePlayer,
    val onFrameReady: (Bitmap) -> Unit,
    val onVibrate: (Int) -> Unit,
    val onNotifyDestroyed: () -> Unit,
    val emulationConfig: EmulationConfig = EmulationConfig(),
    val resolvedPlatformProp: String = "NokiaN95/35.0.002",
    val sandboxRootDir: File? = null,
    private val resourceByteLoader: ((String) -> ByteArray?)? = null
) {
    @Volatile
    var currentDisplayable: VmObject? = null

    @Volatile
    var keyStatesBitmask: Int = 0

    @Volatile
    var hasDrawnContent: Boolean = false

    @Volatile
    private var isReleased: Boolean = false

    private val frontBufferA: Bitmap = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)
    private val frontBufferB: Bitmap = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)
    private val canvasA = android.graphics.Canvas(frontBufferA)
    private val canvasB = android.graphics.Canvas(frontBufferB)
    private var emitBufferA = true
    private val offscreenBitmap: Bitmap = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)
    private val frameLock = Any()
    private val activeHeldKeyCodes = linkedSetOf<Int>()
    private val activeMediaPlayers = mutableListOf<MediaPlayer>()
    private val tempAudioFiles = mutableListOf<File>()

    private val timers = mutableListOf<Boolean>()

    private val m3gBridge: M3gNativeBridge by lazy {
        M3gNativeBridge(::lookupResource, ::asJavaString)
    }

    private val mascotBridge: MascotCapsuleBridge by lazy {
        MascotCapsuleBridge(::lookupResource, ::asJavaString)
    }

    @Volatile
    var lastPlatformRequestUrl: String? = null
        private set

    internal fun asJavaString(v: Any?): String? = when (v) {
        is String -> v
        is VmObject -> (v.nativeObj as? String) ?: (v.fields["_str"] as? String)
        else -> null
    }

    private fun asInputStream(v: Any?): InputStream? = when (v) {
        is VmObject -> v.nativeObj as? InputStream
        is InputStream -> v
        else -> null
    }

    private fun lookupResource(rawPath: String, callerClassName: String? = null): ByteArray? {
        val clean = rawPath.trimStart('/')
        resources[rawPath]?.let { return it }
        resources[clean]?.let { return it }
        resources["/$clean"]?.let { return it }
        resourceByteLoader?.let { loader ->
            loader(clean)?.let { return it }
            loader(rawPath)?.let { return it }
        }
        if (!rawPath.startsWith("/") && !callerClassName.isNullOrBlank()) {
            val pkg = callerClassName.substringBeforeLast('/', "").trim('/')
            if (pkg.isNotEmpty()) {
                val rel = "$pkg/$clean"
                resources[rel]?.let { return it }
                resources["/$rel"]?.let { return it }
                resourceByteLoader?.invoke(rel)?.let { return it }
            }
        }
        return resources.entries.firstOrNull {
            it.key.equals(clean, ignoreCase = true) || it.key.equals("/$clean", ignoreCase = true)
        }?.value
    }

    private fun emitFrame(src: Bitmap) {
        if (isReleased || src.isRecycled) return
        val nextFrame: Bitmap
        synchronized(frameLock) {
            if (isReleased) return
            if (emitBufferA) {
                if (frontBufferA.isRecycled) return
                canvasA.drawBitmap(src, 0f, 0f, null)
                nextFrame = frontBufferA
            } else {
                if (frontBufferB.isRecycled) return
                canvasB.drawBitmap(src, 0f, 0f, null)
                nextFrame = frontBufferB
            }
            emitBufferA = !emitBufferA
        }
        onFrameReady(nextFrame)
    }

    fun resolveBuiltInStaticField(owner: String, fieldName: String): Any? {
        if (owner.startsWith("javax/microedition/m3g/")) {
            return m3gBridge.resolveStaticField(owner, fieldName)
        }
        if (owner.startsWith("com/mascotcapsule/micro3d/v3/")) {
            return mascotBridge.resolveStaticField(fieldName)
        }
        if (owner == "javax/microedition/media/control/ToneControl") {
            return when (fieldName) {
                "VERSION" -> (-2).toByte().toInt()
                "TEMPO" -> (-3).toByte().toInt()
                "RESOLUTION" -> (-4).toByte().toInt()
                "BLOCK_START" -> (-5).toByte().toInt()
                "BLOCK_END" -> (-6).toByte().toInt()
                "PLAY_BLOCK" -> (-7).toByte().toInt()
                "SET_VOLUME" -> (-8).toByte().toInt()
                "REPEAT" -> (-9).toByte().toInt()
                "SILENCE" -> (-1).toByte().toInt()
                else -> 0
            }
        }
        return when (owner) {
            "java/lang/System" -> when (fieldName) {
                "out", "err" -> VmObject("java/io/PrintStream")
                else -> null
            }
            "java/lang/Integer" -> when (fieldName) {
                "MIN_VALUE" -> Int.MIN_VALUE
                "MAX_VALUE" -> Int.MAX_VALUE
                "SIZE" -> 32
                else -> null
            }
            "java/lang/Long" -> when (fieldName) {
                "MIN_VALUE" -> Long.MIN_VALUE
                "MAX_VALUE" -> Long.MAX_VALUE
                "SIZE" -> 64
                else -> null
            }
            "java/lang/Short" -> when (fieldName) {
                "MIN_VALUE" -> Short.MIN_VALUE.toInt()
                "MAX_VALUE" -> Short.MAX_VALUE.toInt()
                else -> null
            }
            "java/lang/Byte" -> when (fieldName) {
                "MIN_VALUE" -> Byte.MIN_VALUE.toInt()
                "MAX_VALUE" -> Byte.MAX_VALUE.toInt()
                else -> null
            }
            "java/lang/Character" -> when (fieldName) {
                "MIN_VALUE" -> 0
                "MAX_VALUE" -> 65535
                "MIN_RADIX" -> 2
                "MAX_RADIX" -> 36
                else -> null
            }
            "java/lang/Float" -> when (fieldName) {
                "NaN" -> Float.NaN
                "POSITIVE_INFINITY" -> Float.POSITIVE_INFINITY
                "NEGATIVE_INFINITY" -> Float.NEGATIVE_INFINITY
                "MAX_VALUE" -> Float.MAX_VALUE
                "MIN_VALUE" -> Float.MIN_VALUE
                else -> null
            }
            "java/lang/Double" -> when (fieldName) {
                "NaN" -> Double.NaN
                "POSITIVE_INFINITY" -> Double.POSITIVE_INFINITY
                "NEGATIVE_INFINITY" -> Double.NEGATIVE_INFINITY
                "MAX_VALUE" -> Double.MAX_VALUE
                "MIN_VALUE" -> Double.MIN_VALUE
                else -> null
            }
            "java/lang/Boolean" -> when (fieldName) {
                "TRUE" -> VmObject("java/lang/Boolean", hashMapOf("value" to 1))
                "FALSE" -> VmObject("java/lang/Boolean", hashMapOf("value" to 0))
                else -> null
            }
            "java/util/Calendar" -> when (fieldName) {
                "YEAR" -> Calendar.YEAR; "MONTH" -> Calendar.MONTH; "DATE" -> Calendar.DATE
                "DAY_OF_MONTH" -> Calendar.DAY_OF_MONTH; "DAY_OF_WEEK" -> Calendar.DAY_OF_WEEK
                "HOUR" -> Calendar.HOUR; "HOUR_OF_DAY" -> Calendar.HOUR_OF_DAY
                "MINUTE" -> Calendar.MINUTE; "SECOND" -> Calendar.SECOND; "MILLISECOND" -> Calendar.MILLISECOND
                "AM_PM" -> Calendar.AM_PM; "AM" -> Calendar.AM; "PM" -> Calendar.PM
                "SUNDAY" -> Calendar.SUNDAY; "MONDAY" -> Calendar.MONDAY; "TUESDAY" -> Calendar.TUESDAY
                "WEDNESDAY" -> Calendar.WEDNESDAY; "THURSDAY" -> Calendar.THURSDAY
                "FRIDAY" -> Calendar.FRIDAY; "SATURDAY" -> Calendar.SATURDAY
                else -> null
            }
            "javax/microedition/lcdui/Canvas",
            "com/nokia/mid/ui/FullCanvas",
            "javax/microedition/lcdui/game/GameCanvas" -> when (fieldName) {
                "UP" -> 1; "DOWN" -> 6; "LEFT" -> 2; "RIGHT" -> 5; "FIRE" -> 8
                "GAME_A" -> 9; "GAME_B" -> 10; "GAME_C" -> 11; "GAME_D" -> 12
                "KEY_NUM0" -> 48; "KEY_NUM1" -> 49; "KEY_NUM2" -> 50; "KEY_NUM3" -> 51
                "KEY_NUM4" -> 52; "KEY_NUM5" -> 53; "KEY_NUM6" -> 54; "KEY_NUM7" -> 55
                "KEY_NUM8" -> 56; "KEY_NUM9" -> 57; "KEY_STAR" -> 42; "KEY_POUND" -> 35
                "KEY_SOFTKEY1" -> -6; "KEY_SOFTKEY2" -> -7; "KEY_SOFTKEY3" -> -5
                "KEY_UP_ARROW" -> -1; "KEY_DOWN_ARROW" -> -2
                "KEY_LEFT_ARROW" -> -3; "KEY_RIGHT_ARROW" -> -4
                "KEY_SEND" -> -10; "KEY_END" -> -11
                "UP_PRESSED" -> (1 shl 1); "DOWN_PRESSED" -> (1 shl 6)
                "LEFT_PRESSED" -> (1 shl 2); "RIGHT_PRESSED" -> (1 shl 5)
                "FIRE_PRESSED" -> (1 shl 8)
                "GAME_A_PRESSED" -> (1 shl 9); "GAME_B_PRESSED" -> (1 shl 10)
                "GAME_C_PRESSED" -> (1 shl 11); "GAME_D_PRESSED" -> (1 shl 12)
                else -> null
            }
            "javax/microedition/lcdui/Graphics",
            "com/nokia/mid/ui/DirectGraphics" -> when (fieldName) {
                "HCENTER" -> 1; "VCENTER" -> 2; "LEFT" -> 4; "RIGHT" -> 8
                "TOP" -> 16; "BOTTOM" -> 32; "BASELINE" -> 64
                "SOLID" -> 0; "DOTTED" -> 1
                "TYPE_USHORT_4444_ARGB" -> 4444
                "TYPE_USHORT_565_RGB" -> 565
                "TYPE_USHORT_1555_ARGB" -> 555
                "TYPE_INT_8888_ARGB" -> 8888
                "FLIP_HORIZONTAL" -> 8192
                "FLIP_VERTICAL" -> 16384
                "ROTATE_90" -> 90
                "ROTATE_180" -> 180
                "ROTATE_270" -> 270
                else -> null
            }
            "javax/microedition/lcdui/Font" -> when (fieldName) {
                "STYLE_PLAIN" -> 0; "STYLE_BOLD" -> 1; "STYLE_ITALIC" -> 2; "STYLE_UNDERLINED" -> 4
                "SIZE_MEDIUM" -> 0; "SIZE_SMALL" -> 8; "SIZE_LARGE" -> 16
                "FACE_SYSTEM" -> 0; "FACE_MONOSPACE" -> 32; "FACE_PROPORTIONAL" -> 64
                "FONT_STATIC_TEXT" -> 0; "FONT_INPUT_TEXT" -> 1
                else -> null
            }
            "javax/microedition/lcdui/Command" -> when (fieldName) {
                "SCREEN" -> 1; "BACK" -> 2; "CANCEL" -> 3; "OK" -> 4
                "HELP" -> 5; "STOP" -> 6; "EXIT" -> 7; "ITEM" -> 8
                else -> null
            }
            "javax/microedition/lcdui/Alert" -> when (fieldName) {
                "FOREVER" -> -2
                else -> null
            }
            "javax/microedition/lcdui/game/Sprite" -> when (fieldName) {
                "TRANS_NONE" -> 0; "TRANS_MIRROR_ROT180" -> 1; "TRANS_MIRROR" -> 2
                "TRANS_ROT180" -> 3; "TRANS_MIRROR_ROT270" -> 4; "TRANS_ROT90" -> 5
                "TRANS_ROT270" -> 6; "TRANS_MIRROR_ROT90" -> 7
                else -> null
            }
            "javax/microedition/media/Player" -> when (fieldName) {
                "CLOSED" -> 0; "UNREALIZED" -> 100; "REALIZED" -> 200
                "PREFETCHED" -> 300; "STARTED" -> 400; "TIME_UNKNOWN" -> -1L
                else -> null
            }
            "com/nokia/mid/sound/Sound" -> when (fieldName) {
                "FORMAT_TONE" -> 1; "FORMAT_WAV" -> 5
                "SOUND_PLAYING" -> 0; "SOUND_STOPPED" -> 1; "SOUND_UNINITIALIZED" -> 3
                else -> null
            }
            "javax/microedition/io/HttpConnection" -> when (fieldName) {
                "GET" -> "GET"; "POST" -> "POST"; "HEAD" -> "HEAD"
                "HTTP_OK" -> 200; "HTTP_NOT_FOUND" -> 404
                else -> null
            }
            else -> null
        }
    }

    fun dispatchRepaint() {
        val disp = currentDisplayable ?: return
        if (interpreter.isStopped || isReleased || offscreenBitmap.isRecycled) return
        val midpGraphics = MidpGraphics(offscreenBitmap)
        val gObj = VmObject("javax/microedition/lcdui/Graphics", nativeObj = midpGraphics)
        val isCanvas = interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")
        if (isCanvas) {
            interpreter.invokeVirtualIfPresent(disp, "paint", "(Ljavax/microedition/lcdui/Graphics;)V", listOf(gObj))
        } else {
            renderHighLevelDisplayable(disp, midpGraphics)
        }
        if (midpGraphics.hasDrawnAnyContent || !isCanvas) {
            hasDrawnContent = true
            emitFrame(offscreenBitmap)
        } else {
            val gameCanvasGfx = disp.nativeObj as? MidpGraphics
            if (gameCanvasGfx != null && gameCanvasGfx.hasDrawnAnyContent && !gameCanvasGfx.bitmap.isRecycled) {
                hasDrawnContent = true
                emitFrame(gameCanvasGfx.bitmap)
            }
        }
    }

    fun flushGameCanvas(canvasObj: VmObject) {
        val g = canvasObj.nativeObj as? MidpGraphics ?: return
        if (interpreter.isStopped || isReleased) return
        hasDrawnContent = true
        emitFrame(g.bitmap)
    }

    private fun renderHighLevelDisplayable(disp: VmObject, g: MidpGraphics) {
        g.setColor(0x130D24)
        g.fillRect(0, 0, screenWidth, screenHeight)
        g.setColor(0x9D4EDD)
        g.fillRect(0, 0, screenWidth, 26)
        g.setColor(0xFFFFFF)
        val title = asJavaString(disp.fields["title"]) ?: "JAVA EMULATOR PRO"
        g.drawString(title, 6, 5, 20)

        val items = (disp.nativeObj as? MutableList<*>) ?: emptyList<Any?>()
        val selected = disp.fields["selectedIndex"] as? Int ?: 0
        var y = 34
        for ((idx, item) in items.withIndex()) {
            if (y > screenHeight - 28) break
            val label = when (item) {
                is VmObject -> ((asJavaString(item.fields["label"]) ?: "") + " " + (asJavaString(item.fields["text"]) ?: "")).trim()
                else -> asJavaString(item) ?: item?.toString() ?: ""
            }.trim()
            if (idx == selected) {
                g.setColor(0x3C1E70)
                g.fillRect(4, y - 2, screenWidth - 8, 20)
                g.setColor(0xFFFFFF)
            } else {
                g.setColor(0xD1D5DB)
            }
            g.drawString(label, 8, y, 20)
            y += 22
        }

        // Draw softkey bar for high-level screens
        g.setColor(0x1D1138)
        g.fillRect(0, screenHeight - 22, screenWidth, 22)
        g.setColor(0xFFFFFF)
        g.drawString("OK", 6, screenHeight - 18, 20)
        g.drawString("BACK", screenWidth - 6, screenHeight - 18, 24)
    }

    fun handleKeyDown(keyCode: Int) {
        synchronized(activeHeldKeyCodes) {
            if (!activeHeldKeyCodes.add(keyCode)) {
                return
            }
        }
        val gameAction = mapKeyCodeToGameAction(keyCode)
        keyStatesBitmask = keyStatesBitmask or actionToBit(gameAction)
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                interpreter.invokeVirtualIfPresent(disp, "keyPressed", "(I)V", listOf(keyCode))
                if (keyCode == -6 || keyCode == -7) {
                    dispatchSoftkeyCommandIfNoCanvasHandler(disp, keyCode)
                }
            }
        } else {
            handleHighLevelKeyDown(disp, keyCode)
        }
    }

    fun handleKeyRepeat(keyCode: Int) {
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                interpreter.invokeVirtualIfPresent(disp, "keyRepeated", "(I)V", listOf(keyCode))
            }
        } else if (keyCode == -1 || keyCode == -2 || keyCode == 50 || keyCode == 56) {
            handleHighLevelKeyDown(disp, keyCode)
        }
    }

    fun handleKeyUp(keyCode: Int) {
        synchronized(activeHeldKeyCodes) {
            activeHeldKeyCodes.remove(keyCode)
        }
        val gameAction = mapKeyCodeToGameAction(keyCode)
        keyStatesBitmask = keyStatesBitmask and actionToBit(gameAction).inv()
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                interpreter.invokeVirtualIfPresent(disp, "keyReleased", "(I)V", listOf(keyCode))
            }
        }
    }

    fun releaseAllKeys() {
        val held: List<Int> = synchronized(activeHeldKeyCodes) {
            val copy = activeHeldKeyCodes.toList()
            activeHeldKeyCodes.clear()
            copy
        }
        keyStatesBitmask = 0
        if (held.isEmpty() || interpreter.isStopped || isReleased) return
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                for (code in held) {
                    interpreter.invokeVirtualIfPresent(disp, "keyReleased", "(I)V", listOf(code))
                }
            }
        }
    }

    private fun handleHighLevelKeyDown(disp: VmObject, keyCode: Int) {
        @Suppress("UNCHECKED_CAST")
        val items = (disp.nativeObj as? MutableList<Any?>) ?: mutableListOf()
        val cur = (disp.fields["selectedIndex"] as? Int) ?: 0
        when (keyCode) {
            -1, 50 -> {
                if (items.isNotEmpty()) {
                    disp.fields["selectedIndex"] = (cur - 1).coerceAtLeast(0)
                    interpreter.postRepaint()
                }
            }
            -2, 56 -> {
                if (items.isNotEmpty()) {
                    disp.fields["selectedIndex"] = (cur + 1).coerceAtMost(items.size - 1)
                    interpreter.postRepaint()
                }
            }
            -5, 53, 10, -6, -7 -> {
                interpreter.postVmTask {
                    dispatchSoftkeyCommandIfNoCanvasHandler(disp, keyCode)
                }
            }
        }
    }

    private fun dispatchSoftkeyCommandIfNoCanvasHandler(disp: VmObject, keyCode: Int) {
        val listener = disp.fields["_commandListener"] as? VmObject ?: return
        @Suppress("UNCHECKED_CAST")
        val cmds = disp.fields["_commands"] as? List<VmObject> ?: emptyList()
        val cmd = when {
            keyCode == -7 -> cmds.firstOrNull { (it.fields["type"] as? Int) in listOf(2, 3, 7) } ?: cmds.lastOrNull()
            else -> cmds.firstOrNull { (it.fields["type"] as? Int) !in listOf(2, 3, 7) } ?: cmds.firstOrNull()
        } ?: return
        interpreter.invokeVirtualIfPresent(
            listener,
            "commandAction",
            "(Ljavax/microedition/lcdui/Command;Ljavax/microedition/lcdui/Displayable;)V",
            listOf(cmd, disp)
        )
    }

    fun handlePointerDown(x: Int, y: Int) {
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                interpreter.invokeVirtualIfPresent(disp, "pointerPressed", "(II)V", listOf(x, y))
            }
        }
    }

    fun handlePointerDrag(x: Int, y: Int) {
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                interpreter.invokeVirtualIfPresent(disp, "pointerDragged", "(II)V", listOf(x, y))
            }
        }
    }

    fun handlePointerUp(x: Int, y: Int) {
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                interpreter.invokeVirtualIfPresent(disp, "pointerReleased", "(II)V", listOf(x, y))
            }
        }
    }

    fun mapKeyCodeToGameAction(keyCode: Int): Int = when (keyCode) {
        -1, 50 -> 1  // UP (or key 2)
        -2, 56 -> 6  // DOWN (or key 8)
        -3, 52 -> 2  // LEFT (or key 4)
        -4, 54 -> 5  // RIGHT (or key 6)
        -5, 53, 10, 32 -> 8 // FIRE (OK or key 5)
        49, 55 -> 9  // GAME_A
        51, 57 -> 10 // GAME_B
        42 -> 11     // GAME_C (*)
        35 -> 12     // GAME_D (#)
        else -> 0
    }

    private fun actionToBit(action: Int): Int = when (action) {
        1 -> 1 shl 1
        2 -> 1 shl 2
        5 -> 1 shl 5
        6 -> 1 shl 6
        8 -> 1 shl 8
        9 -> 1 shl 9
        10 -> 1 shl 10
        11 -> 1 shl 11
        12 -> 1 shl 12
        else -> 0
    }

    private val pausedMediaPlayers = mutableSetOf<MediaPlayer>()

    fun pauseMediaPlayers() {
        synchronized(activeMediaPlayers) {
            activeMediaPlayers.forEach { mp ->
                runCatching {
                    if (mp.isPlaying) {
                        mp.pause()
                        pausedMediaPlayers.add(mp)
                    }
                }
            }
        }
    }

    fun resumeMediaPlayers() {
        if (!audioPlayer.soundEnabled && !audioPlayer.musicEnabled) return
        synchronized(activeMediaPlayers) {
            pausedMediaPlayers.forEach { mp ->
                runCatching {
                    if (mp in activeMediaPlayers && !mp.isPlaying) {
                        mp.start()
                    }
                }
            }
            pausedMediaPlayers.clear()
        }
    }

    fun release() {
        isReleased = true
        timers.indices.forEach { timers[it] = false }
        synchronized(activeHeldKeyCodes) { activeHeldKeyCodes.clear() }
        keyStatesBitmask = 0
        synchronized(activeMediaPlayers) {
            pausedMediaPlayers.clear()
            activeMediaPlayers.forEach { mp ->
                runCatching {
                    if (mp.isPlaying) mp.stop()
                    mp.release()
                }
            }
            activeMediaPlayers.clear()
        }
        synchronized(tempAudioFiles) {
            tempAudioFiles.forEach { f -> runCatching { f.delete() } }
            tempAudioFiles.clear()
        }
        synchronized(frameLock) {
            runCatching { m3gBridge.release() }
            // Do NOT recycle frontBufferA/B or offscreenBitmap here while Compose UI may still hold a frame reference;
            // marking isReleased stops further emissions and GC collects cleanly once StateFlow drops the reference.
        }
    }

    fun invokeNative(
        owner: String,
        name: String,
        desc: String,
        receiver: Any?,
        args: List<Any?>
    ): Pair<Boolean, Any?> {
        if (owner.startsWith("javax/microedition/m3g/")) {
            if (!emulationConfig.enable3d && name == "render") {
                return true to Unit
            }
            return m3gBridge.invokeNative(owner, name, desc, receiver, args)
        }
        if (owner.startsWith("com/mascotcapsule/")) {
            if (!emulationConfig.enableMascot3d && (name == "renderFigure" || name == "drawFigure" || name == "renderPrimitives")) {
                return true to Unit
            }
            return mascotBridge.invokeNative(owner, name, desc, receiver, args)
        }
        if (owner == "javax/microedition/io/HttpConnection") {
            return VendorAndCldcExtension.handleHttpConnection(name, receiver, args, ::asJavaString)
        }
        if (owner == "javax/microedition/media/control/ToneControl" ||
            owner.startsWith("com/samsung/") ||
            owner.startsWith("com/siemens/") ||
            owner.startsWith("com/motorola/") ||
            owner.startsWith("com/sonyericsson/") ||
            owner.startsWith("javax/bluetooth/") ||
            owner.startsWith("javax/microedition/location/") ||
            owner.startsWith("javax/microedition/pim/") ||
            owner.startsWith("javax/microedition/m2g/")
        ) {
            return VendorAndCldcExtension.handleVendorOrOptionalApi(
                owner = owner,
                name = name,
                receiver = receiver,
                args = args,
                audioPlayer = audioPlayer,
                onVibrate = onVibrate,
                asJavaString = ::asJavaString
            )
        }
        // java/lang/Object
        if (owner == "java/lang/Object") {
            return when (name) {
                "<init>" -> true to Unit
                "getClass" -> {
                    val cname = (receiver as? VmObject)?.className ?: when (receiver) {
                        is String -> "java/lang/String"
                        is VmArray -> "[${receiver.elementType}"
                        else -> "java/lang/Object"
                    }
                    true to VmObject("java/lang/Class", hashMapOf("name" to cname))
                }
                "toString" -> true to (asJavaString(receiver) ?: receiver?.toString() ?: "null")
                "hashCode" -> true to (asJavaString(receiver)?.hashCode() ?: System.identityHashCode(receiver))
                "equals" -> {
                    val ls = asJavaString(receiver)
                    val rs = asJavaString(args.firstOrNull())
                    val eq = if (ls != null && rs != null) ls == rs else receiver === args.firstOrNull()
                    true to (if (eq) 1 else 0)
                }
                "notify" -> {
                    val lock = (receiver as? VmObject)?.monitorLock ?: (receiver as? VmArray)?.monitorLock
                    val cond = (receiver as? VmObject)?.monitorCondition ?: (receiver as? VmArray)?.monitorCondition
                    if (lock != null && cond != null && lock.isHeldByCurrentThread) cond.signal()
                    true to Unit
                }
                "notifyAll" -> {
                    val lock = (receiver as? VmObject)?.monitorLock ?: (receiver as? VmArray)?.monitorLock
                    val cond = (receiver as? VmObject)?.monitorCondition ?: (receiver as? VmArray)?.monitorCondition
                    if (lock != null && cond != null && lock.isHeldByCurrentThread) cond.signalAll()
                    true to Unit
                }
                "wait" -> {
                    val ms = if (args.isNotEmpty()) VmArray.toLong(args[0]).coerceAtLeast(1L) else 40L
                    val lock = (receiver as? VmObject)?.monitorLock ?: (receiver as? VmArray)?.monitorLock
                    val cond = (receiver as? VmObject)?.monitorCondition ?: (receiver as? VmArray)?.monitorCondition
                    if (lock != null && cond != null && lock.isHeldByCurrentThread) {
                        runCatching { cond.await(ms.coerceAtMost(200L), TimeUnit.MILLISECONDS) }
                    } else {
                        interpreter.cooperativeSleep(ms.coerceAtMost(200L))
                    }
                    true to Unit
                }
                else -> false to null
            }
        }

        // java/lang/Class
        if (owner == "java/lang/Class") {
            val clsObj = receiver as? VmObject
            return when (name) {
                "forName" -> {
                    val n = asJavaString(args.firstOrNull())?.replace('.', '/') ?: ""
                    val loaded = interpreter.loadClass(n)
                    val isKnownBuiltIn = n.startsWith("java/lang/") ||
                        n.startsWith("java/util/") ||
                        n.startsWith("java/io/") ||
                        n.startsWith("javax/microedition/lcdui/") ||
                        n.startsWith("javax/microedition/midlet/") ||
                        n.startsWith("javax/microedition/rms/") ||
                        n.startsWith("javax/microedition/media/") ||
                        n.startsWith("javax/microedition/m3g/") ||
                        n.startsWith("com/mascotcapsule/") ||
                        n.startsWith("javax/microedition/io/Connector") ||
                        n.startsWith("javax/microedition/io/HttpConnection") ||
                        n.startsWith("javax/microedition/io/file/") ||
                        n.startsWith("com/nokia/mid/") ||
                        n.startsWith("com/samsung/") ||
                        n.startsWith("com/siemens/") ||
                        n.startsWith("com/motorola/") ||
                        n.startsWith("com/sonyericsson/")
                    if (loaded == null && !isKnownBuiltIn) {
                        DiagnosticsLogger.log("VM", "Class.forName fallback: $n", DiagnosticLogLevel.WARN)
                    }
                    true to VmObject("java/lang/Class", hashMapOf("name" to n))
                }
                "getResourceAsStream" -> {
                    val path = asJavaString(args.firstOrNull()) ?: return true to null
                    val callerClass = clsObj?.fields?.get("name") as? String
                    val bytes = lookupResource(path, callerClass) ?: return true to null
                    true to VmObject("java/io/ByteArrayInputStream", nativeObj = ByteArrayInputStream(bytes))
                }
                "getName" -> true to ((clsObj?.fields?.get("name") as? String)?.replace('/', '.') ?: "")
                "newInstance" -> {
                    val n = (clsObj?.fields?.get("name") as? String)?.replace('.', '/') ?: "java/lang/Object"
                    true to interpreter.newObject(n)
                }
                else -> false to null
            }
        }

        // java/lang/Runtime
        if (owner == "java/lang/Runtime") {
            val budgetBytes = emulationConfig.virtualMemoryMb.coerceAtLeast(8) * 1024L * 1024L
            return when (name) {
                "getRuntime" -> true to VmObject("java/lang/Runtime")
                "freeMemory" -> true to maxOf(budgetBytes / 2L, Runtime.getRuntime().freeMemory().coerceAtMost(budgetBytes))
                "totalMemory" -> true to budgetBytes
                "maxMemory" -> true to budgetBytes
                "gc", "exit" -> true to Unit
                else -> false to null
            }
        }

        // java/lang/String
        if (owner == "java/lang/String") {
            val s = asJavaString(receiver)
            return when (name) {
                "<init>" -> {
                    val built = when {
                        args.isEmpty() -> ""
                        args[0] is String -> asJavaString(args[0]) ?: ""
                        args[0] is VmObject -> {
                            val obj = args[0] as VmObject
                            asJavaString(obj) ?: (obj.nativeObj as? StringBuilder)?.toString() ?: ""
                        }
                        args[0] is VmArray -> {
                            val arr = args[0] as VmArray
                            if (arr.byteData != null) {
                                val off = if (args.size >= 3 && args[1] is Int) VmArray.toInt(args[1]).coerceIn(0, arr.byteData.size) else 0
                                val len = if (args.size >= 3 && args[2] is Int) VmArray.toInt(args[2]).coerceIn(0, arr.byteData.size - off) else arr.byteData.size
                                val enc = asJavaString(args.lastOrNull())
                                val cs = runCatching { if (enc != null) Charset.forName(enc) else Charsets.UTF_8 }.getOrDefault(Charsets.UTF_8)
                                String(arr.byteData, off, len, cs)
                            } else if (arr.intData != null) {
                                val off = if (args.size >= 3) VmArray.toInt(args[1]).coerceIn(0, arr.size) else 0
                                val len = if (args.size >= 3) VmArray.toInt(args[2]).coerceIn(0, arr.size - off) else arr.size
                                String(CharArray(len) { arr.intData[off + it].toChar() })
                            } else ""
                        }
                        else -> ""
                    }
                    if (receiver is VmObject) {
                        receiver.nativeObj = built
                        receiver.fields["_str"] = built
                    }
                    true to Unit
                }
                "length" -> true to (s?.length ?: 0)
                "charAt" -> {
                    val idx = VmArray.toInt(args[0])
                    true to (s?.getOrNull(idx)?.code ?: 0)
                }
                "equals" -> {
                    val other = asJavaString(args.firstOrNull())
                    true to (if (s != null && s == other) 1 else 0)
                }
                "equalsIgnoreCase" -> {
                    val other = asJavaString(args.firstOrNull())
                    true to (if (s != null && other != null && s.equals(other, ignoreCase = true)) 1 else 0)
                }
                "compareTo" -> {
                    val other = asJavaString(args.firstOrNull()) ?: ""
                    true to (s?.compareTo(other) ?: -1)
                }
                "indexOf" -> {
                    val ch = args[0]
                    val from = if (args.size > 1) VmArray.toInt(args[1]) else 0
                    val other = asJavaString(ch)
                    val res = when {
                        ch is Int -> s?.indexOf(ch.toChar(), from) ?: -1
                        other != null -> s?.indexOf(other, from) ?: -1
                        else -> -1
                    }
                    true to res
                }
                "lastIndexOf" -> {
                    val ch = args.getOrNull(0)
                    val from = if (args.size > 1) VmArray.toInt(args[1]) else (s?.length ?: 0)
                    val other = asJavaString(ch)
                    val res = when {
                        ch is Int -> s?.lastIndexOf(ch.toChar(), from) ?: -1
                        other != null -> s?.lastIndexOf(other, from) ?: -1
                        else -> -1
                    }
                    true to res
                }
                "regionMatches" -> {
                    val ignoreCase = if (args.size >= 5) VmArray.toInt(args[0]) != 0 else false
                    val offset = if (args.size >= 5) 1 else 0
                    val toffset = VmArray.toInt(args.getOrNull(offset))
                    val other = asJavaString(args.getOrNull(offset + 1)) ?: ""
                    val ooffset = VmArray.toInt(args.getOrNull(offset + 2))
                    val len = VmArray.toInt(args.getOrNull(offset + 3))
                    val matched = s?.regionMatches(toffset, other, ooffset, len, ignoreCase = ignoreCase) ?: false
                    true to (if (matched) 1 else 0)
                }
                "substring" -> {
                    val str = s ?: ""
                    val start = VmArray.toInt(args[0]).coerceIn(0, str.length)
                    val res = if (args.size > 1) {
                        val end = VmArray.toInt(args[1]).coerceIn(start, str.length)
                        str.substring(start, end)
                    } else {
                        str.substring(start)
                    }
                    true to res
                }
                "concat" -> true to ((s ?: "") + (asJavaString(args.firstOrNull()) ?: ""))
                "trim" -> true to (s?.trim() ?: "")
                "toLowerCase" -> true to (s?.lowercase() ?: "")
                "toUpperCase" -> true to (s?.uppercase() ?: "")
                "startsWith" -> {
                    val prefix = asJavaString(args.getOrNull(0)) ?: ""
                    val off = if (args.size > 1) VmArray.toInt(args[1]).coerceAtLeast(0) else 0
                    true to (if (s?.startsWith(prefix, off) == true) 1 else 0)
                }
                "endsWith" -> {
                    val suffix = asJavaString(args.getOrNull(0)) ?: ""
                    true to (if (s?.endsWith(suffix) == true) 1 else 0)
                }
                "replace" -> true to (s?.replace(VmArray.toInt(args[0]).toChar(), VmArray.toInt(args[1]).toChar()) ?: "")
                "getBytes" -> {
                    val enc = asJavaString(args.firstOrNull())
                    val cs = runCatching { if (enc != null) Charset.forName(enc) else Charsets.UTF_8 }.getOrDefault(Charsets.UTF_8)
                    val b = (s ?: "").toByteArray(cs)
                    true to VmArray("B", b.size, byteData = b)
                }
                "getChars" -> {
                    val str = s ?: ""
                    val srcBegin = VmArray.toInt(args[0]).coerceIn(0, str.length)
                    val srcEnd = VmArray.toInt(args[1]).coerceIn(srcBegin, str.length)
                    val dst = args[2] as? VmArray
                    val dstBegin = VmArray.toInt(args[3])
                    if (dst != null) {
                        for (i in srcBegin until srcEnd) {
                            val di = dstBegin + (i - srcBegin)
                            if (di in 0 until dst.size) dst.setAt(di, str[i].code)
                        }
                    }
                    true to Unit
                }
                "toCharArray" -> {
                    val chars = (s ?: "").toCharArray()
                    true to VmArray("C", chars.size, intData = IntArray(chars.size) { chars[it].code })
                }
                "toString", "intern" -> true to (s ?: "")
                "valueOf" -> {
                    val v = args.firstOrNull()
                    val res = when {
                        v == null -> "null"
                        desc.startsWith("(C)") -> VmArray.toInt(v).toChar().toString()
                        desc.startsWith("(Z)") -> (VmArray.toInt(v) != 0).toString()
                        v is VmArray -> if (v.intData != null) {
                            val off = if (args.size >= 3) VmArray.toInt(args[1]).coerceIn(0, v.size) else 0
                            val len = if (args.size >= 3) VmArray.toInt(args[2]).coerceIn(0, v.size - off) else v.size
                            String(CharArray(len) { v.intData[off + it].toChar() })
                        } else v.toString()
                        else -> asJavaString(v) ?: v.toString()
                    }
                    true to res
                }
                else -> false to null
            }
        }

        // java/lang/StringBuilder & java/lang/StringBuffer
        if (owner == "java/lang/StringBuilder" || owner == "java/lang/StringBuffer") {
            val obj = receiver as VmObject
            val sb = (obj.nativeObj as? StringBuilder) ?: StringBuilder().also { obj.nativeObj = it }
            return when (name) {
                "<init>" -> {
                    val initStr = asJavaString(args.firstOrNull())
                    obj.nativeObj = if (initStr != null) StringBuilder(initStr) else StringBuilder()
                    true to Unit
                }
                "append" -> {
                    val arg = args.firstOrNull()
                    when {
                        desc.startsWith("(C)") -> sb.append(VmArray.toInt(arg).toChar())
                        desc.startsWith("(Z)") -> sb.append(VmArray.toInt(arg) != 0)
                        arg is VmArray && arg.intData != null -> {
                            val off = if (args.size >= 3) VmArray.toInt(args[1]).coerceIn(0, arg.size) else 0
                            val len = if (args.size >= 3) VmArray.toInt(args[2]).coerceIn(0, arg.size - off) else arg.size
                            sb.append(CharArray(len) { arg.intData[off + it].toChar() })
                        }
                        else -> sb.append(asJavaString(arg) ?: arg?.toString() ?: "null")
                    }
                    true to obj
                }
                "insert" -> {
                    val idx = VmArray.toInt(args[0]).coerceIn(0, sb.length)
                    val v = args.getOrNull(1)
                    sb.insert(idx, asJavaString(v) ?: v?.toString() ?: "null")
                    true to obj
                }
                "length" -> true to sb.length
                "capacity" -> true to sb.capacity()
                "ensureCapacity" -> { sb.ensureCapacity(VmArray.toInt(args[0]).coerceAtLeast(0)); true to Unit }
                "reverse" -> { sb.reverse(); true to obj }
                "substring" -> {
                    val start = VmArray.toInt(args[0]).coerceIn(0, sb.length)
                    val sOut = if (args.size > 1) {
                        sb.substring(start, VmArray.toInt(args[1]).coerceIn(start, sb.length))
                    } else sb.substring(start)
                    true to sOut
                }
                "charAt" -> true to sb[VmArray.toInt(args[0])].code
                "setCharAt" -> {
                    val idx = VmArray.toInt(args[0])
                    if (idx in 0 until sb.length) sb.setCharAt(idx, VmArray.toInt(args[1]).toChar())
                    true to Unit
                }
                "setLength" -> { sb.setLength(VmArray.toInt(args[0]).coerceAtLeast(0)); true to Unit }
                "delete" -> { sb.delete(VmArray.toInt(args[0]).coerceIn(0, sb.length), VmArray.toInt(args[1]).coerceIn(0, sb.length)); true to obj }
                "deleteCharAt" -> {
                    val idx = VmArray.toInt(args[0])
                    if (idx in 0 until sb.length) sb.deleteCharAt(idx)
                    true to obj
                }
                "toString" -> true to sb.toString()
                else -> false to null
            }
        }

        // java/lang/Character
        if (owner == "java/lang/Character") {
            return when (name) {
                "isDigit" -> true to (if (VmArray.toInt(args[0]).toChar().isDigit()) 1 else 0)
                "isLetter" -> true to (if (VmArray.toInt(args[0]).toChar().isLetter()) 1 else 0)
                "isWhitespace" -> true to (if (VmArray.toInt(args[0]).toChar().isWhitespace()) 1 else 0)
                "isUpperCase" -> true to (if (VmArray.toInt(args[0]).toChar().isUpperCase()) 1 else 0)
                "isLowerCase" -> true to (if (VmArray.toInt(args[0]).toChar().isLowerCase()) 1 else 0)
                "toLowerCase" -> true to VmArray.toInt(args[0]).toChar().lowercaseChar().code
                "toUpperCase" -> true to VmArray.toInt(args[0]).toChar().uppercaseChar().code
                "digit" -> true to Character.digit(VmArray.toInt(args[0]), VmArray.toInt(args[1]))
                else -> false to null
            }
        }

        // java/lang/System
        if (owner == "java/lang/System") {
            return when (name) {
                "currentTimeMillis" -> true to System.currentTimeMillis()
                "nanoTime" -> true to System.nanoTime()
                "identityHashCode" -> true to System.identityHashCode(args.firstOrNull())
                "arraycopy" -> {
                    val src = args[0] as? VmArray
                    val srcPos = VmArray.toInt(args[1])
                    val dest = args[2] as? VmArray
                    val destPos = VmArray.toInt(args[3])
                    val length = VmArray.toInt(args[4])
                    if (src != null && dest != null && length > 0) {
                        when {
                            src.intData != null && dest.intData != null ->
                                System.arraycopy(src.intData, srcPos, dest.intData, destPos, minOf(length, src.size - srcPos, dest.size - destPos).coerceAtLeast(0))
                            src.byteData != null && dest.byteData != null ->
                                System.arraycopy(src.byteData, srcPos, dest.byteData, destPos, minOf(length, src.size - srcPos, dest.size - destPos).coerceAtLeast(0))
                            src.floatData != null && dest.floatData != null ->
                                System.arraycopy(src.floatData, srcPos, dest.floatData, destPos, minOf(length, src.size - srcPos, dest.size - destPos).coerceAtLeast(0))
                            src === dest && destPos > srcPos -> {
                                for (i in (length - 1) downTo 0) {
                                    dest.setAt(destPos + i, src.getAt(srcPos + i))
                                }
                            }
                            else -> {
                                for (i in 0 until length) {
                                    dest.setAt(destPos + i, src.getAt(srcPos + i))
                                }
                            }
                        }
                    }
                    true to Unit
                }
                "gc" -> true to Unit
                "getProperty" -> {
                    val key = asJavaString(args.firstOrNull())
                    val prop = when (key) {
                        "microedition.platform" -> resolvedPlatformProp
                        "microedition.profiles" -> emulationConfig.midpVersion
                        "microedition.configuration" -> emulationConfig.cldcVersion
                        "microedition.locale" -> "en-US"
                        "microedition.encoding" -> "UTF-8"
                        "microedition.commports" -> ""
                        "microedition.m3g.version" -> "1.1"
                        "microedition.m3g.supportAntialiasing" -> "true"
                        "microedition.media.version" -> "1.1"
                        "microedition.amms.version" -> "1.0"
                        "microedition.io.file.FileConnection.version" -> "1.0"
                        "file.separator" -> "/"
                        else -> appProperties[key]
                    }
                    true to prop
                }
                else -> false to null
            }
        }

        // java/lang/Math
        if (owner == "java/lang/Math") {
            return when (name) {
                "abs" -> when {
                    desc.startsWith("(I)") -> true to abs(VmArray.toInt(args[0]))
                    desc.startsWith("(J)") -> true to abs(VmArray.toLong(args[0]))
                    desc.startsWith("(F)") -> true to abs(VmArray.toFloat(args[0]))
                    else -> true to abs(VmArray.toDouble(args[0]))
                }
                "min" -> when {
                    desc.startsWith("(II)") -> true to min(VmArray.toInt(args[0]), VmArray.toInt(args[1]))
                    desc.startsWith("(JJ)") -> true to min(VmArray.toLong(args[0]), VmArray.toLong(args[1]))
                    desc.startsWith("(FF)") -> true to min(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]))
                    else -> true to min(VmArray.toDouble(args[0]), VmArray.toDouble(args[1]))
                }
                "max" -> when {
                    desc.startsWith("(II)") -> true to max(VmArray.toInt(args[0]), VmArray.toInt(args[1]))
                    desc.startsWith("(JJ)") -> true to max(VmArray.toLong(args[0]), VmArray.toLong(args[1]))
                    desc.startsWith("(FF)") -> true to max(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]))
                    else -> true to max(VmArray.toDouble(args[0]), VmArray.toDouble(args[1]))
                }
                "sqrt" -> true to sqrt(VmArray.toDouble(args[0]))
                "sin" -> true to sin(VmArray.toDouble(args[0]))
                "cos" -> true to cos(VmArray.toDouble(args[0]))
                "tan" -> true to tan(VmArray.toDouble(args[0]))
                "asin" -> true to asin(VmArray.toDouble(args[0]))
                "acos" -> true to acos(VmArray.toDouble(args[0]))
                "atan" -> true to atan(VmArray.toDouble(args[0]))
                "atan2" -> true to atan2(VmArray.toDouble(args[0]), VmArray.toDouble(args[1]))
                "pow" -> true to VmArray.toDouble(args[0]).pow(VmArray.toDouble(args[1]))
                "log" -> true to ln(VmArray.toDouble(args[0]))
                "exp" -> true to exp(VmArray.toDouble(args[0]))
                "random" -> true to Math.random()
                "floor" -> true to floor(VmArray.toDouble(args[0]))
                "ceil" -> true to ceil(VmArray.toDouble(args[0]))
                "round" -> true to if (desc.startsWith("(F)")) VmArray.toFloat(args[0]).roundToInt() else VmArray.toDouble(args[0]).roundToLong()
                "toRadians" -> true to Math.toRadians(VmArray.toDouble(args[0]))
                "toDegrees" -> true to Math.toDegrees(VmArray.toDouble(args[0]))
                else -> false to null
            }
        }

        // java/lang/Integer / Long / Short / Byte / Boolean / Float / Double / Throwable
        if (owner == "java/lang/Integer") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> {
                    val a0 = args.getOrNull(0)
                    val v = if (a0 is Int) a0 else (asJavaString(a0)?.trim()?.toIntOrNull() ?: 0)
                    obj?.fields?.set("value", v)
                    true to Unit
                }
                "parseInt" -> {
                    val radix = if (args.size > 1) VmArray.toInt(args[1]) else 10
                    val s = asJavaString(args.getOrNull(0))?.trim() ?: ""
                    val parsed = s.toIntOrNull(radix) ?: throw VmThrownException(VmObject("java/lang/NumberFormatException", hashMapOf("detailMessage" to s)))
                    true to parsed
                }
                "toHexString" -> true to Integer.toHexString(VmArray.toInt(args.getOrNull(0)))
                "toOctalString" -> true to Integer.toOctalString(VmArray.toInt(args.getOrNull(0)))
                "toBinaryString" -> true to Integer.toBinaryString(VmArray.toInt(args.getOrNull(0)))
                "toString" -> {
                    val radix = if (args.size > 1) VmArray.toInt(args[1]) else 10
                    val num = if (args.isNotEmpty()) VmArray.toInt(args[0]) else VmArray.toInt(obj?.fields?.get("value"))
                    true to num.toString(radix.coerceIn(2, 36))
                }
                "intValue" -> true to VmArray.toInt(obj?.fields?.get("value"))
                "longValue" -> true to VmArray.toInt(obj?.fields?.get("value")).toLong()
                "hashCode" -> true to VmArray.toInt(obj?.fields?.get("value"))
                "equals" -> {
                    val other = (args.getOrNull(0) as? VmObject)?.fields?.get("value")
                    true to (if (other != null && VmArray.toInt(other) == VmArray.toInt(obj?.fields?.get("value"))) 1 else 0)
                }
                "valueOf" -> {
                    val a0 = args.getOrNull(0)
                    val radix = if (args.size > 1) VmArray.toInt(args[1]) else 10
                    val v = if (a0 is Int) a0 else (asJavaString(a0)?.trim()?.toIntOrNull(radix) ?: 0)
                    true to VmObject("java/lang/Integer", hashMapOf("value" to v))
                }
                else -> false to null
            }
        }

        if (owner == "java/lang/Long") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> { obj?.fields?.set("value", VmArray.toLong(args[0])); true to Unit }
                "parseLong" -> {
                    val radix = if (args.size > 1) VmArray.toInt(args[1]) else 10
                    val s = asJavaString(args[0])?.trim() ?: "0"
                    true to (s.toLongOrNull(radix) ?: 0L)
                }
                "toString" -> true to (if (args.isNotEmpty()) VmArray.toLong(args[0]).toString() else (obj?.fields?.get("value") ?: 0L).toString())
                "longValue" -> true to VmArray.toLong(obj?.fields?.get("value"))
                else -> false to null
            }
        }

        if (owner == "java/lang/Boolean") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> { obj?.fields?.set("value", if (VmArray.toInt(args[0]) != 0) 1 else 0); true to Unit }
                "booleanValue" -> true to (if (VmArray.toInt(obj?.fields?.get("value")) != 0) 1 else 0)
                else -> false to null
            }
        }

        if (owner == "java/lang/Float" || owner == "java/lang/Double") {
            return when (name) {
                "floatToIntBits" -> true to java.lang.Float.floatToIntBits(VmArray.toFloat(args[0]))
                "intBitsToFloat" -> true to java.lang.Float.intBitsToFloat(VmArray.toInt(args[0]))
                "doubleToLongBits" -> true to java.lang.Double.doubleToLongBits(VmArray.toDouble(args[0]))
                "longBitsToDouble" -> true to java.lang.Double.longBitsToDouble(VmArray.toLong(args[0]))
                "parseFloat" -> true to (asJavaString(args[0])?.trim()?.toFloatOrNull() ?: 0f)
                "parseDouble" -> true to (asJavaString(args[0])?.trim()?.toDoubleOrNull() ?: 0.0)
                else -> false to null
            }
        }

        if (owner == "java/lang/Byte" || owner == "java/lang/Short") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> { obj?.fields?.set("value", VmArray.toInt(args[0])); true to Unit }
                "parseByte" -> true to (asJavaString(args[0])?.trim()?.toIntOrNull(if (args.size > 1) VmArray.toInt(args[1]) else 10)?.toByte()?.toInt() ?: 0)
                "parseShort" -> true to (asJavaString(args[0])?.trim()?.toIntOrNull(if (args.size > 1) VmArray.toInt(args[1]) else 10)?.toShort()?.toInt() ?: 0)
                "byteValue", "shortValue", "intValue" -> true to VmArray.toInt(obj?.fields?.get("value"))
                else -> false to null
            }
        }

        if (owner == "java/lang/Thread") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> {
                    val first = args.getOrNull(0)
                    if (first is VmObject && first.className != "java/lang/String") {
                        obj?.fields?.set("target", first)
                    }
                    val threadName = args.firstNotNullOfOrNull { asJavaString(it) }
                    if (!threadName.isNullOrBlank()) {
                        obj?.fields?.set("name", threadName)
                    }
                    true to Unit
                }
                "start" -> {
                    val target = (obj?.fields?.get("target") as? VmObject) ?: obj
                    if (target != null && obj != null) {
                        obj.fields["alive"] = 1
                        interpreter.spawnVmThread(runnableObj = target, threadObj = obj)
                    }
                    true to Unit
                }
                "sleep" -> {
                    val ms = VmArray.toLong(args.getOrNull(0)).coerceAtLeast(0L)
                    interpreter.cooperativeSleep(ms)
                    true to Unit
                }
                "yield" -> {
                    Thread.yield()
                    true to Unit
                }
                "currentThread" -> true to interpreter.currentVmThread()
                "join" -> {
                    if (obj != null) {
                        val maxWait = args.firstOrNull()?.let { VmArray.toLong(it) } ?: Long.MAX_VALUE
                        val start = System.currentTimeMillis()
                        while ((obj.fields["alive"] as? Int ?: 0) == 1 && !interpreter.isStopped) {
                            if (maxWait != Long.MAX_VALUE && System.currentTimeMillis() - start >= maxWait) break
                            interpreter.cooperativeSleep(15L)
                        }
                    }
                    true to Unit
                }
                "setName" -> {
                    asJavaString(args.getOrNull(0))?.let { obj?.fields?.set("name", it) }
                    true to Unit
                }
                "getName" -> true to (obj?.fields?.get("name") as? String ?: "Thread")
                "setPriority", "interrupt" -> true to Unit
                "getPriority" -> true to 5
                "isAlive" -> true to (obj?.fields?.get("alive") as? Int ?: 0)
                else -> false to null
            }
        }

        if (owner == "java/lang/Throwable" || owner == "java/lang/Exception" || owner == "java/lang/RuntimeException" ||
            owner == "java/io/IOException" || owner == "javax/microedition/rms/RecordStoreException"
        ) {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> {
                    if (args.isNotEmpty()) obj?.fields?.set("detailMessage", asJavaString(args[0]) ?: args[0]?.toString())
                    true to Unit
                }
                "getMessage" -> true to (obj?.fields?.get("detailMessage") as? String)
                "printStackTrace" -> true to Unit
                "toString" -> true to "${obj?.className}: ${obj?.fields?.get("detailMessage") ?: ""}"
                else -> false to null
            }
        }

        // java/util/Random
        if (owner == "java/util/Random") {
            val obj = receiver as VmObject
            val rnd = (obj.nativeObj as? Random) ?: Random().also { obj.nativeObj = it }
            return when (name) {
                "<init>" -> {
                    obj.nativeObj = if (args.isNotEmpty()) Random(VmArray.toLong(args[0])) else Random()
                    true to Unit
                }
                "nextInt" -> {
                    val v = if (args.isNotEmpty()) rnd.nextInt(VmArray.toInt(args[0]).coerceAtLeast(1)) else rnd.nextInt()
                    true to v
                }
                "nextLong" -> true to rnd.nextLong()
                "nextFloat" -> true to rnd.nextFloat()
                "nextDouble" -> true to rnd.nextDouble()
                "setSeed" -> { rnd.setSeed(VmArray.toLong(args[0])); true to Unit }
                else -> false to null
            }
        }

        // java/util/Date, Calendar, TimeZone
        if (owner == "java/util/Date") {
            val obj = receiver as VmObject
            return when (name) {
                "<init>" -> { obj.fields["time"] = if (args.isNotEmpty()) VmArray.toLong(args[0]) else System.currentTimeMillis(); true to Unit }
                "getTime" -> true to (obj.fields["time"] as? Long ?: System.currentTimeMillis())
                "setTime" -> { obj.fields["time"] = VmArray.toLong(args[0]); true to Unit }
                else -> false to null
            }
        }
        if (owner == "java/util/Calendar") {
            val obj = receiver as? VmObject
            val cal = (obj?.nativeObj as? Calendar) ?: Calendar.getInstance()
            return when (name) {
                "getInstance" -> true to VmObject("java/util/Calendar", nativeObj = Calendar.getInstance())
                "get" -> true to cal.get(VmArray.toInt(args[0]))
                "set" -> { cal.set(VmArray.toInt(args[0]), VmArray.toInt(args[1])); true to Unit }
                "add" -> { cal.add(VmArray.toInt(args[0]), VmArray.toInt(args[1])); true to Unit }
                "roll" -> { cal.roll(VmArray.toInt(args[0]), VmArray.toInt(args[1]) != 0); true to Unit }
                "getActualMaximum" -> true to cal.getActualMaximum(VmArray.toInt(args[0]))
                "getTime" -> true to VmObject("java/util/Date", hashMapOf("time" to cal.timeInMillis))
                "setTime" -> {
                    val d = args[0] as? VmObject
                    cal.time = Date((d?.fields?.get("time") as? Long) ?: System.currentTimeMillis())
                    true to Unit
                }
                "getTimeInMillis" -> true to cal.timeInMillis
                "setTimeInMillis" -> { cal.timeInMillis = VmArray.toLong(args[0]); true to Unit }
                else -> false to null
            }
        }
        if (owner == "java/util/TimeZone") {
            return when (name) {
                "getDefault" -> true to VmObject("java/util/TimeZone", nativeObj = TimeZone.getDefault())
                "getID" -> true to ((receiver as? VmObject)?.nativeObj as? TimeZone ?: TimeZone.getDefault()).id
                else -> false to null
            }
        }

        // java/util/Vector & Stack
        if (owner == "java/util/Vector" || owner == "java/util/Stack") {
            val obj = receiver as VmObject
            @Suppress("UNCHECKED_CAST")
            val list = (obj.nativeObj as? MutableList<Any?>) ?: mutableListOf<Any?>().also { obj.nativeObj = it }
            return when (name) {
                "<init>" -> { obj.nativeObj = mutableListOf<Any?>(); true to Unit }
                "addElement", "push" -> { list.add(args[0]); true to args[0] }
                "pop" -> true to if (list.isNotEmpty()) list.removeAt(list.lastIndex) else null
                "peek" -> true to list.lastOrNull()
                "empty" -> true to (if (list.isEmpty()) 1 else 0)
                "insertElementAt" -> { list.add(VmArray.toInt(args[1]).coerceIn(0, list.size), args[0]); true to Unit }
                "elementAt", "firstElement", "lastElement" -> when (name) {
                    "firstElement" -> true to list.firstOrNull()
                    "lastElement" -> true to list.lastOrNull()
                    else -> true to list.getOrNull(VmArray.toInt(args[0]))
                }
                "setElementAt" -> {
                    val idx = VmArray.toInt(args[1])
                    if (idx in 0 until list.size) list[idx] = args[0]
                    true to Unit
                }
                "removeElementAt" -> {
                    val idx = VmArray.toInt(args[0])
                    if (idx in 0 until list.size) list.removeAt(idx)
                    true to Unit
                }
                "removeElement" -> true to (if (list.remove(args[0])) 1 else 0)
                "removeAllElements" -> { list.clear(); true to Unit }
                "copyInto" -> {
                    val arr = args[0] as? VmArray
                    if (arr != null) {
                        for (i in list.indices) {
                            if (i < arr.size) arr.setAt(i, list[i])
                        }
                    }
                    true to Unit
                }
                "size" -> true to list.size
                "setSize" -> {
                    val newSize = VmArray.toInt(args.getOrNull(0)).coerceAtLeast(0)
                    while (list.size < newSize) list.add(null)
                    while (list.size > newSize) list.removeAt(list.lastIndex)
                    true to Unit
                }
                "capacity" -> true to maxOf(list.size, 10)
                "ensureCapacity", "trimToSize" -> true to Unit
                "isEmpty" -> true to (if (list.isEmpty()) 1 else 0)
                "contains" -> true to (if (list.contains(args.getOrNull(0))) 1 else 0)
                "indexOf" -> {
                    val target = args.getOrNull(0)
                    val start = if (args.size > 1) VmArray.toInt(args[1]).coerceAtLeast(0) else 0
                    var found = -1
                    for (i in start until list.size) {
                        if (list[i] == target) { found = i; break }
                    }
                    true to found
                }
                "lastIndexOf" -> {
                    val target = args.getOrNull(0)
                    val start = if (args.size > 1) VmArray.toInt(args[1]).coerceAtMost(list.lastIndex) else list.lastIndex
                    var found = -1
                    for (i in start downTo 0) {
                        if (list[i] == target) { found = i; break }
                    }
                    true to found
                }
                "elements" -> true to VmObject("java/util/Enumeration", nativeObj = list.toList().iterator())
                else -> false to null
            }
        }

        if (owner == "java/util/Enumeration") {
            val iter = (receiver as? VmObject)?.nativeObj as? Iterator<*>
            return when (name) {
                "hasMoreElements" -> true to (if (iter?.hasNext() == true) 1 else 0)
                "nextElement" -> true to iter?.next()
                else -> false to null
            }
        }

        // java/util/Hashtable
        if (owner == "java/util/Hashtable") {
            val obj = receiver as VmObject
            @Suppress("UNCHECKED_CAST")
            val map = (obj.nativeObj as? HashMap<Any?, Any?>) ?: hashMapOf<Any?, Any?>().also { obj.nativeObj = it }
            return when (name) {
                "<init>" -> { obj.nativeObj = hashMapOf<Any?, Any?>(); true to Unit }
                "put" -> true to map.put(args[0], args[1])
                "get" -> true to map[args[0]]
                "remove" -> true to map.remove(args[0])
                "containsKey" -> true to (if (map.containsKey(args[0])) 1 else 0)
                "contains" -> true to (if (map.containsValue(args[0])) 1 else 0)
                "size" -> true to map.size
                "isEmpty" -> true to (if (map.isEmpty()) 1 else 0)
                "clear" -> { map.clear(); true to Unit }
                "rehash" -> true to Unit
                "keys" -> true to VmObject("java/util/Enumeration", nativeObj = map.keys.toList().iterator())
                "elements" -> true to VmObject("java/util/Enumeration", nativeObj = map.values.toList().iterator())
                else -> false to null
            }
        }

        // java/util/Timer & TimerTask
        if (owner == "java/util/TimerTask") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> true to Unit
                "cancel" -> { obj?.fields?.set("_cancelled", 1); true to 1 }
                else -> false to null
            }
        }
        if (owner == "java/util/Timer") {
            return when (name) {
                "<init>" -> true to Unit
                "schedule", "scheduleAtFixedRate" -> {
                    val task = args[0] as? VmObject
                    val delayMs = VmArray.toLong(args[1]).coerceAtLeast(0L)
                    val periodMs = if (args.size > 2) VmArray.toLong(args[2]) else 0L
                    if (task != null) {
                        val idx = timers.size
                        timers.add(true)
                        interpreter.launchBackground {
                            interpreter.cooperativeSleep(delayMs)
                            while (timers.getOrNull(idx) == true &&
                                (task.fields["_cancelled"] as? Int ?: 0) == 0 &&
                                !interpreter.isStopped
                            ) {
                                interpreter.invokeVirtualIfPresent(task, "run", "()V", emptyList())
                                if (periodMs <= 0L) break
                                interpreter.cooperativeSleep(periodMs)
                            }
                        }
                    }
                    true to Unit
                }
                "cancel" -> {
                    timers.indices.forEach { timers[it] = false }
                    true to Unit
                }
                else -> false to null
            }
        }

        // java/io Streams
        if (owner == "java/io/ByteArrayInputStream" || owner == "java/io/InputStream") {
            val obj = receiver as VmObject
            return when (name) {
                "<init>" -> {
                    val arr = args.firstOrNull() as? VmArray
                    val bytes = arr?.byteData ?: ByteArray(0)
                    val off = if (args.size >= 3) VmArray.toInt(args[1]).coerceIn(0, bytes.size) else 0
                    val len = if (args.size >= 3) VmArray.toInt(args[2]).coerceIn(0, bytes.size - off) else bytes.size
                    obj.nativeObj = ByteArrayInputStream(bytes, off, len)
                    true to Unit
                }
                "read" -> {
                    val ins = asInputStream(obj) ?: return true to -1
                    if (args.isEmpty()) true to ins.read()
                    else {
                        val arr = args[0] as? VmArray ?: return true to -1
                        val b = arr.byteData ?: return true to -1
                        val off = if (args.size > 1) VmArray.toInt(args[1]) else 0
                        val len = if (args.size > 2) VmArray.toInt(args[2]) else b.size
                        true to ins.read(b, off, len)
                    }
                }
                "skip" -> true to (asInputStream(obj)?.skip(VmArray.toLong(args[0])) ?: 0L)
                "available" -> true to (asInputStream(obj)?.available() ?: 0)
                "mark" -> { asInputStream(obj)?.mark(VmArray.toInt(args[0])); true to Unit }
                "reset" -> { asInputStream(obj)?.reset(); true to Unit }
                "markSupported" -> true to (if (asInputStream(obj)?.markSupported() == true) 1 else 0)
                "close" -> { asInputStream(obj)?.close(); true to Unit }
                else -> false to null
            }
        }

        if (owner == "java/io/DataInputStream") {
            val obj = receiver as VmObject
            val dis = obj.nativeObj as? DataInputStream
            return try {
                when (name) {
                    "<init>" -> {
                        val raw = asInputStream(args.firstOrNull()) ?: ByteArrayInputStream(ByteArray(0))
                        obj.nativeObj = DataInputStream(raw)
                        true to Unit
                    }
                    "read" -> {
                        if (dis == null) true to -1
                        else if (args.isEmpty()) true to dis.read()
                        else {
                            val arr = args[0] as? VmArray ?: return true to -1
                            val b = arr.byteData ?: return true to -1
                            val off = if (args.size > 1) VmArray.toInt(args[1]) else 0
                            val len = if (args.size > 2) VmArray.toInt(args[2]) else b.size
                            true to dis.read(b, off, len)
                        }
                    }
                    "readFully" -> {
                        val arr = args[0] as? VmArray
                        val b = arr?.byteData
                        if (dis != null && b != null) {
                            val off = if (args.size > 1) VmArray.toInt(args[1]) else 0
                            val len = if (args.size > 2) VmArray.toInt(args[2]) else b.size
                            dis.readFully(b, off, len)
                        }
                        true to Unit
                    }
                    "skipBytes" -> true to (dis?.skipBytes(VmArray.toInt(args[0])) ?: 0)
                    "skip" -> true to (dis?.skip(VmArray.toLong(args[0])) ?: 0L)
                    "available" -> true to (dis?.available() ?: 0)
                    "readByte" -> true to (dis?.readByte()?.toInt() ?: 0)
                    "readUnsignedByte" -> true to (dis?.readUnsignedByte() ?: 0)
                    "readShort" -> true to (dis?.readShort()?.toInt() ?: 0)
                    "readUnsignedShort" -> true to (dis?.readUnsignedShort() ?: 0)
                    "readChar" -> true to (dis?.readChar()?.code ?: 0)
                    "readInt" -> true to (dis?.readInt() ?: 0)
                    "readLong" -> true to (dis?.readLong() ?: 0L)
                    "readFloat" -> true to (dis?.readFloat() ?: 0f)
                    "readDouble" -> true to (dis?.readDouble() ?: 0.0)
                    "readBoolean" -> true to (if (dis?.readBoolean() == true) 1 else 0)
                    "readUTF" -> true to (dis?.readUTF() ?: "")
                    "readLine" -> {
                        @Suppress("DEPRECATION")
                        true to dis?.readLine()
                    }
                    "mark" -> { dis?.mark(VmArray.toInt(args[0])); true to Unit }
                    "reset" -> { dis?.reset(); true to Unit }
                    "markSupported" -> true to (if (dis?.markSupported() == true) 1 else 0)
                    "close" -> { dis?.close(); true to Unit }
                    else -> false to null
                }
            } catch (_: EOFException) {
                throw VmThrownException(VmObject("java/io/EOFException", hashMapOf("detailMessage" to "End of stream")))
            } catch (e: IOException) {
                throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to (e.message ?: "IO error"))))
            }
        }

        if (owner == "java/io/InputStreamReader" || owner == "java/io/BufferedReader") {
            val obj = receiver as VmObject
            return when (name) {
                "<init>" -> {
                    val arg0 = args.firstOrNull()
                    val existingReader = (arg0 as? VmObject)?.nativeObj as? BufferedReader
                    if (existingReader != null) {
                        obj.nativeObj = existingReader
                    } else {
                        val ins = asInputStream(arg0) ?: ByteArrayInputStream(ByteArray(0))
                        val enc = asJavaString(args.getOrNull(1))
                        val cs = runCatching { if (enc != null) Charset.forName(enc) else Charsets.UTF_8 }.getOrDefault(Charsets.UTF_8)
                        obj.nativeObj = BufferedReader(InputStreamReader(ins, cs))
                    }
                    true to Unit
                }
                "read" -> true to ((obj.nativeObj as? BufferedReader)?.read() ?: -1)
                "readLine" -> true to (obj.nativeObj as? BufferedReader)?.readLine()
                "ready" -> true to (if ((obj.nativeObj as? BufferedReader)?.ready() == true) 1 else 0)
                "close" -> { (obj.nativeObj as? BufferedReader)?.close(); true to Unit }
                else -> false to null
            }
        }

        if (owner == "java/io/ByteArrayOutputStream" || owner == "java/io/OutputStream") {
            val obj = receiver as VmObject
            val baos = (obj.nativeObj as? ByteArrayOutputStream) ?: ByteArrayOutputStream().also { obj.nativeObj = it }
            return when (name) {
                "<init>" -> { obj.nativeObj = ByteArrayOutputStream(); true to Unit }
                "write" -> {
                    val first = args[0]
                    if (first is VmArray && first.byteData != null) {
                        val off = if (args.size > 1) VmArray.toInt(args[1]) else 0
                        val len = if (args.size > 2) VmArray.toInt(args[2]) else first.byteData.size
                        baos.write(first.byteData, off, len)
                    } else {
                        baos.write(VmArray.toInt(first))
                    }
                    true to Unit
                }
                "toByteArray" -> {
                    val b = baos.toByteArray()
                    true to VmArray("B", b.size, byteData = b)
                }
                "size" -> true to baos.size()
                "reset" -> { baos.reset(); true to Unit }
                "flush", "close" -> true to Unit
                else -> false to null
            }
        }

        if (owner == "java/io/DataOutputStream") {
            val obj = receiver as VmObject
            val dos = obj.nativeObj as? DataOutputStream
            return when (name) {
                "<init>" -> {
                    val outObj = args[0] as? VmObject
                    val baos = outObj?.nativeObj as? ByteArrayOutputStream ?: ByteArrayOutputStream()
                    obj.nativeObj = DataOutputStream(baos)
                    true to Unit
                }
                "write" -> {
                    val first = args[0]
                    if (first is VmArray && first.byteData != null) {
                        val off = if (args.size > 1) VmArray.toInt(args[1]) else 0
                        val len = if (args.size > 2) VmArray.toInt(args[2]) else first.byteData.size
                        dos?.write(first.byteData, off, len)
                    } else {
                        dos?.write(VmArray.toInt(first))
                    }
                    true to Unit
                }
                "writeByte" -> { dos?.writeByte(VmArray.toInt(args[0])); true to Unit }
                "writeShort" -> { dos?.writeShort(VmArray.toInt(args[0])); true to Unit }
                "writeChar" -> { dos?.writeChar(VmArray.toInt(args[0])); true to Unit }
                "writeInt" -> { dos?.writeInt(VmArray.toInt(args[0])); true to Unit }
                "writeLong" -> { dos?.writeLong(VmArray.toLong(args[0])); true to Unit }
                "writeFloat" -> { dos?.writeFloat(VmArray.toFloat(args[0])); true to Unit }
                "writeDouble" -> { dos?.writeDouble(VmArray.toDouble(args[0])); true to Unit }
                "writeBoolean" -> { dos?.writeBoolean(VmArray.toInt(args[0]) != 0); true to Unit }
                "writeUTF" -> { dos?.writeUTF(asJavaString(args[0]) ?: ""); true to Unit }
                "flush" -> { dos?.flush(); true to Unit }
                "close" -> { dos?.close(); true to Unit }
                else -> false to null
            }
        }

        if (owner == "java/io/PrintStream") {
            return when (name) {
                "<init>", "print", "println", "flush", "close" -> true to Unit
                else -> false to null
            }
        }

        // javax/microedition/io/Connector & JSR-75 sandboxed FileConnection + HttpConnection
        if (owner == "javax/microedition/io/Connector") {
            val url = asJavaString(args.firstOrNull()) ?: ""
            if (url.startsWith("file://", ignoreCase = true) && sandboxRootDir != null) {
                val resolved = resolveSandboxedFile(url)
                    ?: throw VmThrownException(VmObject("java/lang/SecurityException", hashMapOf("detailMessage" to "Invalid file path")))
                return true to VmObject("javax/microedition/io/file/FileConnection", nativeObj = resolved)
            }
            return true to VendorAndCldcExtension.openGcfConnection(url, emulationConfig.allowNetworking)
        }

        if (owner == "javax/microedition/io/file/FileSystemRegistry") {
            return when (name) {
                "listRoots" -> true to VmObject("java/util/Enumeration", nativeObj = listOf("SDCard/").iterator())
                else -> false to null
            }
        }

        if (owner == "javax/microedition/io/file/FileConnection") {
            val file = (receiver as? VmObject)?.nativeObj as? File
            return when (name) {
                "exists" -> true to (if (file?.exists() == true) 1 else 0)
                "isDirectory" -> true to (if (file?.isDirectory == true) 1 else 0)
                "create" -> {
                    file?.parentFile?.mkdirs()
                    true to run { file?.createNewFile(); Unit }
                }
                "mkdir" -> { file?.mkdirs(); true to Unit }
                "delete" -> { file?.deleteRecursively(); true to Unit }
                "fileSize" -> true to (file?.length() ?: 0L)
                "openInputStream" -> {
                    if (file == null || !file.exists()) {
                        throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to "File not found")))
                    }
                    true to VmObject("java/io/ByteArrayInputStream", nativeObj = FileInputStream(file))
                }
                "openDataInputStream" -> {
                    if (file == null || !file.exists()) {
                        throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to "File not found")))
                    }
                    true to VmObject("java/io/DataInputStream", nativeObj = DataInputStream(FileInputStream(file)))
                }
                "openOutputStream" -> {
                    file?.parentFile?.mkdirs()
                    true to VmObject("java/io/ByteArrayOutputStream", nativeObj = ByteArrayOutputStream())
                }
                "openDataOutputStream" -> {
                    file?.parentFile?.mkdirs()
                    val fos = if (file != null) FileOutputStream(file) else ByteArrayOutputStream()
                    true to VmObject("java/io/DataOutputStream", nativeObj = DataOutputStream(fos))
                }
                "list" -> {
                    val names = file?.list()?.toList().orEmpty()
                    true to VmObject("java/util/Enumeration", nativeObj = names.iterator())
                }
                "getURL" -> true to "file:///SDCard/${file?.name ?: ""}"
                "getName" -> true to (file?.name ?: "")
                "close" -> true to Unit
                else -> false to null
            }
        }

        // javax/microedition/midlet/MIDlet
        if (owner == "javax/microedition/midlet/MIDlet") {
            return when (name) {
                "<init>" -> true to Unit
                "getAppProperty" -> true to appProperties[asJavaString(args.firstOrNull())]
                "notifyDestroyed" -> {
                    onNotifyDestroyed()
                    interpreter.stop()
                    throw VmStoppedException()
                }
                "notifyPaused", "resumeRequest" -> true to Unit
                "platformRequest" -> {
                    val reqUrl = asJavaString(args.firstOrNull())
                    if (!reqUrl.isNullOrBlank()) {
                        lastPlatformRequestUrl = reqUrl
                        DiagnosticsLogger.log("MIDLET", "platformRequest($reqUrl)", DiagnosticLogLevel.INFO)
                    }
                    true to 0
                }
                else -> false to null
            }
        }

        // javax/microedition/lcdui/Display
        if (owner == "javax/microedition/lcdui/Display") {
            return when (name) {
                "getDisplay" -> true to VmObject("javax/microedition/lcdui/Display")
                "setCurrent" -> {
                    val target = if (args.size == 1) args[0] as? VmObject else args[1] as? VmObject
                    currentDisplayable = target
                    if (target != null && interpreter.isInstanceOf(target.className, "javax/microedition/lcdui/Canvas")) {
                        interpreter.invokeVirtualIfPresent(target, "sizeChanged", "(II)V", listOf(screenWidth, screenHeight))
                        interpreter.invokeVirtualIfPresent(target, "showNotify", "()V", emptyList())
                        dispatchRepaint()
                    } else if (target != null) {
                        dispatchRepaint()
                    }
                    true to Unit
                }
                "getCurrent" -> true to currentDisplayable
                "isColor" -> true to 1
                "numColors" -> true to 16777216
                "numAlphaLevels" -> true to 256
                "vibrate" -> {
                    val ms = VmArray.toInt(args[0])
                    onVibrate(ms)
                    true to (if (ms > 0) 1 else 0)
                }
                "flashBacklight" -> true to 1
                "callSerially" -> {
                    val r = args[0] as? VmObject
                    if (r != null) {
                        interpreter.postVmTask {
                            interpreter.invokeVirtualIfPresent(r, "run", "()V", emptyList())
                        }
                    }
                    true to Unit
                }
                else -> false to null
            }
        }

        // Canvas / FullCanvas / GameCanvas
        if (owner == "javax/microedition/lcdui/Canvas" ||
            owner == "com/nokia/mid/ui/FullCanvas" ||
            owner == "javax/microedition/lcdui/game/GameCanvas"
        ) {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> {
                    if (owner == "javax/microedition/lcdui/game/GameCanvas" && obj != null) {
                        val bmp = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(0xFFFFFFFF.toInt())
                        obj.nativeObj = MidpGraphics(bmp)
                    }
                    true to Unit
                }
                "getWidth" -> true to screenWidth
                "getHeight" -> true to screenHeight
                "isDoubleBuffered", "hasPointerEvents", "hasPointerMotionEvents", "hasRepeatEvents" -> true to 1
                "setFullScreenMode", "sizeChanged" -> true to Unit
                "repaint" -> {
                    interpreter.postRepaint()
                    true to Unit
                }
                "serviceRepaints" -> {
                    dispatchRepaint()
                    true to Unit
                }
                "getGameAction" -> true to mapKeyCodeToGameAction(VmArray.toInt(args[0]))
                "getKeyCode" -> {
                    val kc = when (VmArray.toInt(args[0])) {
                        1 -> -1
                        6 -> -2
                        2 -> -3
                        5 -> -4
                        8 -> -5
                        9 -> 49
                        10 -> 51
                        11 -> 42
                        12 -> 35
                        else -> 0
                    }
                    true to kc
                }
                "getKeyName" -> true to "KEY${VmArray.toInt(args.firstOrNull())}"
                "getKeyStates" -> true to keyStatesBitmask
                "getGraphics" -> {
                    val g = (obj?.nativeObj as? MidpGraphics) ?: MidpGraphics(Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)).also { obj?.nativeObj = it }
                    true to VmObject("javax/microedition/lcdui/Graphics", nativeObj = g)
                }
                "flushGraphics" -> {
                    if (obj != null) flushGameCanvas(obj)
                    true to Unit
                }
                "addCommand" -> {
                    val cmd = args.firstOrNull() as? VmObject
                    if (obj != null && cmd != null) {
                        @Suppress("UNCHECKED_CAST")
                        val cmds = (obj.fields["_commands"] as? MutableList<VmObject>) ?: mutableListOf<VmObject>().also { obj.fields["_commands"] = it }
                        cmds.add(cmd)
                    }
                    true to Unit
                }
                "removeCommand" -> {
                    val cmd = args.firstOrNull() as? VmObject
                    @Suppress("UNCHECKED_CAST")
                    (obj?.fields?.get("_commands") as? MutableList<VmObject>)?.remove(cmd)
                    true to Unit
                }
                "setCommandListener" -> {
                    obj?.fields?.set("_commandListener", args.firstOrNull())
                    true to Unit
                }
                "isShown" -> true to (if (currentDisplayable === obj) 1 else 0)
                "showNotify", "hideNotify", "keyPressed", "keyReleased", "keyRepeated",
                "pointerPressed", "pointerDragged", "pointerReleased", "paint" -> true to Unit
                else -> false to null
            }
        }

        // High-level Displayable / Form / List / Alert / TextBox / Items / Command
        if (owner in listOf(
                "javax/microedition/lcdui/Displayable",
                "javax/microedition/lcdui/Screen",
                "javax/microedition/lcdui/Form",
                "javax/microedition/lcdui/List",
                "javax/microedition/lcdui/Alert",
                "javax/microedition/lcdui/TextBox"
            )
        ) {
            val obj = receiver as? VmObject
            @Suppress("UNCHECKED_CAST")
            val list = (obj?.nativeObj as? MutableList<Any?>) ?: mutableListOf<Any?>().also { obj?.nativeObj = it }
            return when (name) {
                "<init>" -> {
                    if (args.isNotEmpty()) obj?.fields?.set("title", asJavaString(args[0]) ?: "")
                    obj?.nativeObj = mutableListOf<Any?>()
                    true to Unit
                }
                "append" -> {
                    list.add(args[0])
                    true to (list.size - 1)
                }
                "insert" -> {
                    list.add(VmArray.toInt(args[0]).coerceIn(0, list.size), args[1])
                    true to Unit
                }
                "delete" -> {
                    val i = VmArray.toInt(args[0])
                    if (i in 0 until list.size) list.removeAt(i)
                    true to Unit
                }
                "deleteAll" -> { list.clear(); true to Unit }
                "size" -> true to list.size
                "getString" -> {
                    val item = list.getOrNull(VmArray.toInt(args[0]))
                    val s = (item as? VmObject)?.let { asJavaString(it.fields["label"]) ?: asJavaString(it.fields["text"]) } ?: asJavaString(item) ?: ""
                    true to s
                }
                "setTitle" -> { obj?.fields?.set("title", asJavaString(args[0]) ?: ""); true to Unit }
                "getTitle" -> true to (asJavaString(obj?.fields?.get("title")) ?: "")
                "getWidth" -> true to screenWidth
                "getHeight" -> true to screenHeight
                "getSelectedIndex" -> true to (obj?.fields?.get("selectedIndex") as? Int ?: 0)
                "setSelectedIndex" -> { obj?.fields?.set("selectedIndex", VmArray.toInt(args[0])); true to Unit }
                "isSelected" -> true to (if ((obj?.fields?.get("selectedIndex") as? Int ?: 0) == VmArray.toInt(args[0])) 1 else 0)
                "addCommand" -> {
                    val cmd = args.firstOrNull() as? VmObject
                    if (obj != null && cmd != null) {
                        @Suppress("UNCHECKED_CAST")
                        val cmds = (obj.fields["_commands"] as? MutableList<VmObject>) ?: mutableListOf<VmObject>().also { obj.fields["_commands"] = it }
                        cmds.add(cmd)
                    }
                    true to Unit
                }
                "removeCommand" -> {
                    val cmd = args.firstOrNull() as? VmObject
                    @Suppress("UNCHECKED_CAST")
                    (obj?.fields?.get("_commands") as? MutableList<VmObject>)?.remove(cmd)
                    true to Unit
                }
                "setCommandListener" -> {
                    obj?.fields?.set("_commandListener", args.firstOrNull())
                    true to Unit
                }
                "isShown" -> true to (if (currentDisplayable === obj) 1 else 0)
                "setString", "setTimeout", "setTicker", "setItemStateListener", "setSelectCommand" -> true to Unit
                else -> false to null
            }
        }

        if (owner in listOf(
                "javax/microedition/lcdui/Item",
                "javax/microedition/lcdui/StringItem",
                "javax/microedition/lcdui/TextField",
                "javax/microedition/lcdui/Gauge",
                "javax/microedition/lcdui/ChoiceGroup",
                "javax/microedition/lcdui/ImageItem",
                "javax/microedition/lcdui/Command"
            )
        ) {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> {
                    obj?.fields?.set("label", asJavaString(args.getOrNull(0)) ?: "")
                    obj?.fields?.set("text", asJavaString(args.getOrNull(1)) ?: "")
                    if (owner == "javax/microedition/lcdui/Command" && args.size >= 2) {
                        obj?.fields?.set("type", VmArray.toInt(args[1]))
                    }
                    true to Unit
                }
                "setText", "setString" -> { obj?.fields?.set("text", asJavaString(args[0]) ?: ""); true to Unit }
                "getText", "getString" -> true to (asJavaString(obj?.fields?.get("text")) ?: "")
                "setLabel" -> { obj?.fields?.set("label", asJavaString(args[0]) ?: ""); true to Unit }
                "getLabel" -> true to (asJavaString(obj?.fields?.get("label")) ?: "")
                "getCommandType" -> true to (obj?.fields?.get("type") as? Int ?: 4)
                "getPriority" -> true to 1
                "setValue", "setLayout" -> true to Unit
                else -> false to null
            }
        }

        // javax/microedition/lcdui/Font
        if (owner == "javax/microedition/lcdui/Font") {
            val font = (receiver as? VmObject)?.nativeObj as? MidpFont
            return when (name) {
                "getDefaultFont" -> true to VmObject("javax/microedition/lcdui/Font", nativeObj = MidpFont(0, 0, 0))
                "getFont" -> {
                    val face = if (args.size >= 3) VmArray.toInt(args[0]) else 0
                    val style = if (args.size >= 3) VmArray.toInt(args[1]) else 0
                    val size = if (args.size >= 3) VmArray.toInt(args[2]) else VmArray.toInt(args.getOrElse(0) { 0 })
                    true to VmObject("javax/microedition/lcdui/Font", nativeObj = MidpFont(face, style, size))
                }
                "stringWidth" -> true to (font?.stringWidth(asJavaString(args[0]) ?: "") ?: 0)
                "substringWidth" -> {
                    val s = asJavaString(args[0]) ?: ""
                    val off = VmArray.toInt(args[1]).coerceIn(0, s.length)
                    val len = VmArray.toInt(args[2]).coerceIn(0, s.length - off)
                    true to (font?.stringWidth(s.substring(off, off + len)) ?: 0)
                }
                "charWidth" -> true to (font?.charWidth(VmArray.toInt(args[0]).toChar()) ?: 8)
                "charsWidth" -> {
                    val arr = (args[0] as? VmArray)?.intData
                    val chars = arr?.let { CharArray(it.size) { idx -> it[idx].toChar() } } ?: CharArray(0)
                    true to (font?.charsWidth(chars, VmArray.toInt(args[1]), VmArray.toInt(args[2])) ?: 0)
                }
                "getHeight" -> true to (font?.height ?: 14)
                "getBaselinePosition" -> true to (font?.baselinePosition ?: 11)
                "getFace" -> true to (font?.face ?: 0)
                "getStyle" -> true to (font?.fontStyle ?: 0)
                "getSize" -> true to (font?.size ?: 0)
                "isPlain" -> true to (if ((font?.fontStyle ?: 0) == 0) 1 else 0)
                "isBold" -> true to (if (((font?.fontStyle ?: 0) and 1) != 0) 1 else 0)
                "isItalic" -> true to (if (((font?.fontStyle ?: 0) and 2) != 0) 1 else 0)
                else -> false to null
            }
        }

        // javax/microedition/lcdui/Image
        if (owner == "javax/microedition/lcdui/Image") {
            val img = (receiver as? VmObject)?.nativeObj as? MidpImage
            return when (name) {
                "createImage" -> {
                    val created: MidpImage = when {
                        args.size == 2 && args[0] is Int -> {
                            val w = VmArray.toInt(args[0]).coerceAtLeast(1)
                            val h = VmArray.toInt(args[1]).coerceAtLeast(1)
                            MidpImage(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), true)
                        }
                        args.size == 1 && asJavaString(args[0]) != null -> {
                            val path = asJavaString(args[0])!!
                            val bytes = lookupResource(path)
                                ?: throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to "Missing image: $path")))
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                            MidpImage(bmp, false)
                        }
                        args.size == 1 && asInputStream(args[0]) != null -> {
                            val ins = asInputStream(args[0])!!
                            val bytes = ins.readBytes()
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                            MidpImage(bmp, false)
                        }
                        args.size == 1 && args[0] is VmObject && (args[0] as VmObject).nativeObj is MidpImage -> {
                            val src = (args[0] as VmObject).nativeObj as MidpImage
                            MidpImage(src.bitmap.copy(Bitmap.Config.ARGB_8888, false), false)
                        }
                        args.size == 3 && args[0] is VmArray -> {
                            val b = (args[0] as VmArray).byteData ?: ByteArray(0)
                            val off = VmArray.toInt(args[1]).coerceIn(0, b.size)
                            val len = VmArray.toInt(args[2]).coerceIn(0, b.size - off)
                            val bmp = BitmapFactory.decodeByteArray(b, off, len)
                                ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                            MidpImage(bmp, false)
                        }
                        args.size == 6 && args[0] is VmObject && (args[0] as VmObject).nativeObj is MidpImage -> {
                            val src = (args[0] as VmObject).nativeObj as MidpImage
                            MidpImage.createTransformed(
                                src = src,
                                xSrc = VmArray.toInt(args[1]),
                                ySrc = VmArray.toInt(args[2]),
                                width = VmArray.toInt(args[3]),
                                height = VmArray.toInt(args[4]),
                                transform = VmArray.toInt(args[5])
                            )
                        }
                        else -> MidpImage(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888), false)
                    }
                    true to VmObject("javax/microedition/lcdui/Image", nativeObj = created)
                }
                "createRGBImage" -> {
                    val arr = (args[0] as VmArray).intData ?: IntArray(1)
                    val w = VmArray.toInt(args[1]).coerceAtLeast(1)
                    val h = VmArray.toInt(args[2]).coerceAtLeast(1)
                    val alpha = VmArray.toInt(args[3]) != 0
                    val pixels = IntArray(w * h) { idx ->
                        val c = if (idx < arr.size) arr[idx] else 0
                        if (alpha) c else (c or 0xFF000000.toInt())
                    }
                    val bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
                    true to VmObject("javax/microedition/lcdui/Image", nativeObj = MidpImage(bmp, false))
                }
                "isMutable" -> true to (if (img?.isMutable == true) 1 else 0)
                "getGraphics" -> {
                    val g = img?.getGraphics() ?: MidpGraphics(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888))
                    true to VmObject("javax/microedition/lcdui/Graphics", nativeObj = g)
                }
                "getWidth" -> true to (img?.width ?: 0)
                "getHeight" -> true to (img?.height ?: 0)
                "getRGB" -> {
                    val rgbArr = (args[0] as? VmArray)?.intData
                    val offset = VmArray.toInt(args[1])
                    val scan = VmArray.toInt(args[2])
                    val x = VmArray.toInt(args[3]).coerceIn(0, img?.width ?: 0)
                    val y = VmArray.toInt(args[4]).coerceIn(0, img?.height ?: 0)
                    val w = VmArray.toInt(args[5]).coerceAtMost((img?.width ?: 0) - x)
                    val h = VmArray.toInt(args[6]).coerceAtMost((img?.height ?: 0) - y)
                    if (img != null && rgbArr != null && w > 0 && h > 0) {
                        val tmp = IntArray(w * h)
                        img.bitmap.getPixels(tmp, 0, w, x, y, w, h)
                        for (row in 0 until h) {
                            for (col in 0 until w) {
                                val di = offset + row * scan + col
                                if (di in rgbArr.indices) rgbArr[di] = tmp[row * w + col]
                            }
                        }
                    }
                    true to Unit
                }
                else -> false to null
            }
        }

        // javax/microedition/lcdui/game/*
        if (owner == "javax/microedition/lcdui/game/Layer") {
            val st = (receiver as? VmObject)?.nativeObj as? GameLayerState
            return when (name) {
                "setPosition" -> { st?.x = VmArray.toInt(args[0]); st?.y = VmArray.toInt(args[1]); true to Unit }
                "move" -> { st?.let { it.x += VmArray.toInt(args[0]); it.y += VmArray.toInt(args[1]) }; true to Unit }
                "getX" -> true to (st?.x ?: 0)
                "getY" -> true to (st?.y ?: 0)
                "getWidth" -> true to (st?.width ?: 0)
                "getHeight" -> true to (st?.height ?: 0)
                "setVisible" -> { st?.visible = VmArray.toInt(args[0]) != 0; true to Unit }
                "isVisible" -> true to (if (st?.visible == true) 1 else 0)
                else -> false to null
            }
        }

        if (owner == "javax/microedition/lcdui/game/Sprite") {
            val obj = receiver as VmObject
            val sp = obj.nativeObj as? SpriteState
            return when (name) {
                "<init>" -> {
                    val arg0 = args.getOrNull(0) as? VmObject
                    if (arg0?.nativeObj is SpriteState) {
                        val src = arg0.nativeObj as SpriteState
                        obj.nativeObj = SpriteState(src.image, src.frameWidth, src.frameHeight)
                    } else {
                        val img = (arg0?.nativeObj as? MidpImage) ?: MidpImage(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888), false)
                        val fw = if (args.size >= 3) VmArray.toInt(args[1]) else img.width
                        val fh = if (args.size >= 3) VmArray.toInt(args[2]) else img.height
                        obj.nativeObj = SpriteState(img, fw.coerceAtLeast(1), fh.coerceAtLeast(1))
                    }
                    true to Unit
                }
                "paint" -> {
                    val g = (args[0] as? VmObject)?.nativeObj as? MidpGraphics
                    if (g != null) sp?.paint(g)
                    true to Unit
                }
                "setFrame" -> { sp?.seqIndex = VmArray.toInt(args[0]).coerceIn(0, (sp.sequence.size - 1).coerceAtLeast(0)); true to Unit }
                "nextFrame" -> { sp?.let { it.seqIndex = (it.seqIndex + 1) % it.sequence.size.coerceAtLeast(1) }; true to Unit }
                "prevFrame" -> { sp?.let { it.seqIndex = if (it.seqIndex > 0) it.seqIndex - 1 else (it.sequence.size - 1).coerceAtLeast(0) }; true to Unit }
                "getFrame" -> true to (sp?.seqIndex ?: 0)
                "getRawFrameCount" -> true to (sp?.rawFrameCount ?: 1)
                "getFrameSequenceLength" -> true to (sp?.sequence?.size ?: 1)
                "setFrameSequence" -> {
                    val arr = (args[0] as? VmArray)?.intData
                    if (sp != null) {
                        sp.sequence = arr?.copyOf() ?: IntArray(sp.rawFrameCount) { it }
                        sp.seqIndex = 0
                    }
                    true to Unit
                }
                "setTransform" -> { sp?.transform = VmArray.toInt(args[0]); true to Unit }
                "defineReferencePixel" -> { sp?.refX = VmArray.toInt(args[0]); sp?.refY = VmArray.toInt(args[1]); true to Unit }
                "setRefPixelPosition" -> { sp?.let { it.x = VmArray.toInt(args[0]) - it.refX; it.y = VmArray.toInt(args[1]) - it.refY }; true to Unit }
                "getRefPixelX" -> true to ((sp?.x ?: 0) + (sp?.refX ?: 0))
                "getRefPixelY" -> true to ((sp?.y ?: 0) + (sp?.refY ?: 0))
                "defineCollisionRectangle" -> {
                    sp?.let {
                        it.collX = VmArray.toInt(args[0]); it.collY = VmArray.toInt(args[1])
                        it.collW = VmArray.toInt(args[2]); it.collH = VmArray.toInt(args[3])
                    }
                    true to Unit
                }
                "collidesWith" -> {
                    val otherObj = args[0] as? VmObject
                    val otherSp = otherObj?.nativeObj as? GameLayerState
                    val hit = if (sp != null && otherSp != null && sp.visible && otherSp.visible) {
                        val ax1 = sp.x + sp.collX; val ay1 = sp.y + sp.collY
                        val ax2 = ax1 + sp.collW; val ay2 = ay1 + sp.collH
                        val bx1 = otherSp.x; val by1 = otherSp.y
                        val bx2 = bx1 + otherSp.width; val by2 = by1 + otherSp.height
                        ax1 < bx2 && ax2 > bx1 && ay1 < by2 && ay2 > by1
                    } else false
                    true to (if (hit) 1 else 0)
                }
                "setImage" -> {
                    val img = (args[0] as? VmObject)?.nativeObj as? MidpImage
                    if (img != null && sp != null) sp.image = img
                    true to Unit
                }
                // Delegate inherited Layer methods
                "setPosition" -> { sp?.x = VmArray.toInt(args[0]); sp?.y = VmArray.toInt(args[1]); true to Unit }
                "move" -> { sp?.let { it.x += VmArray.toInt(args[0]); it.y += VmArray.toInt(args[1]) }; true to Unit }
                "getX" -> true to (sp?.x ?: 0)
                "getY" -> true to (sp?.y ?: 0)
                "getWidth" -> true to (sp?.width ?: 0)
                "getHeight" -> true to (sp?.height ?: 0)
                "setVisible" -> { sp?.visible = VmArray.toInt(args[0]) != 0; true to Unit }
                "isVisible" -> true to (if (sp?.visible == true) 1 else 0)
                else -> false to null
            }
        }

        if (owner == "javax/microedition/lcdui/game/TiledLayer") {
            val obj = receiver as VmObject
            val tl = obj.nativeObj as? TiledLayerState
            return when (name) {
                "<init>" -> {
                    val cols = VmArray.toInt(args[0]).coerceAtLeast(1)
                    val rows = VmArray.toInt(args[1]).coerceAtLeast(1)
                    val img = ((args[2] as? VmObject)?.nativeObj as? MidpImage)
                        ?: MidpImage(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888), false)
                    val tw = VmArray.toInt(args[3]).coerceAtLeast(1)
                    val th = VmArray.toInt(args[4]).coerceAtLeast(1)
                    obj.nativeObj = TiledLayerState(cols, rows, img, tw, th)
                    true to Unit
                }
                "setCell" -> {
                    val c = VmArray.toInt(args[0]); val r = VmArray.toInt(args[1]); val idx = VmArray.toInt(args[2])
                    if (tl != null && c in 0 until tl.columns && r in 0 until tl.rows) tl.cells[r * tl.columns + c] = idx
                    true to Unit
                }
                "getCell" -> {
                    val c = VmArray.toInt(args[0]); val r = VmArray.toInt(args[1])
                    true to (if (tl != null && c in 0 until tl.columns && r in 0 until tl.rows) tl.cells[r * tl.columns + c] else 0)
                }
                "fillCells" -> {
                    if (tl != null) {
                        val c = VmArray.toInt(args[0]); val r = VmArray.toInt(args[1])
                        val numC = VmArray.toInt(args[2]); val numR = VmArray.toInt(args[3]); val idx = VmArray.toInt(args[4])
                        for (rr in r until (r + numR).coerceAtMost(tl.rows)) {
                            for (cc in c until (c + numC).coerceAtMost(tl.columns)) {
                                if (rr >= 0 && cc >= 0) tl.cells[rr * tl.columns + cc] = idx
                            }
                        }
                    }
                    true to Unit
                }
                "createAnimatedTile" -> {
                    if (tl != null) {
                        tl.animatedTiles.add(VmArray.toInt(args[0]))
                        true to (-tl.animatedTiles.size)
                    } else true to -1
                }
                "setAnimatedTile" -> {
                    val animIdx = -VmArray.toInt(args[0]) - 1
                    if (tl != null && animIdx in tl.animatedTiles.indices) tl.animatedTiles[animIdx] = VmArray.toInt(args[1])
                    true to Unit
                }
                "getAnimatedTile" -> {
                    val animIdx = -VmArray.toInt(args[0]) - 1
                    true to (tl?.animatedTiles?.getOrNull(animIdx) ?: 0)
                }
                "getColumns" -> true to (tl?.columns ?: 0)
                "getRows" -> true to (tl?.rows ?: 0)
                "getCellWidth" -> true to (tl?.tileWidth ?: 0)
                "getCellHeight" -> true to (tl?.tileHeight ?: 0)
                "paint" -> {
                    val g = (args[0] as? VmObject)?.nativeObj as? MidpGraphics
                    if (g != null) tl?.paint(g)
                    true to Unit
                }
                "setPosition" -> { tl?.x = VmArray.toInt(args[0]); tl?.y = VmArray.toInt(args[1]); true to Unit }
                "move" -> { tl?.let { it.x += VmArray.toInt(args[0]); it.y += VmArray.toInt(args[1]) }; true to Unit }
                "getX" -> true to (tl?.x ?: 0)
                "getY" -> true to (tl?.y ?: 0)
                "getWidth" -> true to (tl?.width ?: 0)
                "getHeight" -> true to (tl?.height ?: 0)
                "setVisible" -> { tl?.visible = VmArray.toInt(args[0]) != 0; true to Unit }
                "isVisible" -> true to (if (tl?.visible == true) 1 else 0)
                else -> false to null
            }
        }

        if (owner == "javax/microedition/lcdui/game/LayerManager") {
            val obj = receiver as VmObject
            val lm = (obj.nativeObj as? LayerManagerState) ?: LayerManagerState().also { obj.nativeObj = it }
            return when (name) {
                "<init>" -> { obj.nativeObj = LayerManagerState(); true to Unit }
                "append" -> { (args[0] as? VmObject)?.let { lm.layers.remove(it); lm.layers.add(it) }; true to Unit }
                "insert" -> {
                    val layer = args[0] as? VmObject
                    val idx = VmArray.toInt(args[1])
                    if (layer != null) {
                        lm.layers.remove(layer)
                        lm.layers.add(idx.coerceIn(0, lm.layers.size), layer)
                    }
                    true to Unit
                }
                "remove" -> { (args[0] as? VmObject)?.let { lm.layers.remove(it) }; true to Unit }
                "getLayerAt" -> true to lm.layers.getOrNull(VmArray.toInt(args[0]))
                "getSize" -> true to lm.layers.size
                "setViewWindow" -> {
                    lm.viewX = VmArray.toInt(args[0]); lm.viewY = VmArray.toInt(args[1])
                    lm.viewW = VmArray.toInt(args[2]); lm.viewH = VmArray.toInt(args[3])
                    true to Unit
                }
                "paint" -> {
                    val g = (args[0] as? VmObject)?.nativeObj as? MidpGraphics
                    if (g != null) {
                        val px = VmArray.toInt(args[1]); val py = VmArray.toInt(args[2])
                        val oldClipX = g.clipX; val oldClipY = g.clipY; val oldClipW = g.clipW; val oldClipH = g.clipH
                        if (lm.viewW < Int.MAX_VALUE && lm.viewH < Int.MAX_VALUE) {
                            g.clipRect(px, py, lm.viewW, lm.viewH)
                        }
                        g.translate(px - lm.viewX, py - lm.viewY)
                        for (layerObj in lm.layers.asReversed()) {
                            when (val st = layerObj.nativeObj) {
                                is SpriteState -> st.paint(g)
                                is TiledLayerState -> st.paint(g)
                            }
                        }
                        g.translate(-(px - lm.viewX), -(py - lm.viewY))
                        g.setClip(oldClipX, oldClipY, oldClipW, oldClipH)
                    }
                    true to Unit
                }
                else -> false to null
            }
        }

        // javax/microedition/lcdui/Graphics & com/nokia/mid/ui/DirectGraphics
        if (owner == "javax/microedition/lcdui/Graphics" || owner == "com/nokia/mid/ui/DirectGraphics") {
            val g = (receiver as? VmObject)?.nativeObj as? MidpGraphics ?: return true to Unit
            return when (name) {
                "setColor" -> {
                    if (args.size == 1) g.setColor(VmArray.toInt(args[0]))
                    else g.setColor(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]))
                    true to Unit
                }
                "setARGBColor" -> { g.setARGBColor(VmArray.toInt(args[0])); true to Unit }
                "getAlphaComponent" -> true to ((g.getAlphaColor() ushr 24) and 0xFF)
                "getNativePixelFormat" -> true to 4444
                "getColor" -> true to g.getColor()
                "getDisplayColor" -> true to (VmArray.toInt(args[0]) and 0x00FFFFFF)
                "setGrayScale" -> { g.setGrayScale(VmArray.toInt(args[0])); true to Unit }
                "getGrayScale" -> true to g.getGrayScale()
                "setStrokeStyle" -> { g.strokeStyle = VmArray.toInt(args[0]); true to Unit }
                "getStrokeStyle" -> true to g.strokeStyle
                "setFont" -> {
                    val f = (args[0] as? VmObject)?.nativeObj as? MidpFont
                    if (f != null) g.currentFont = f
                    true to Unit
                }
                "getFont" -> true to VmObject("javax/microedition/lcdui/Font", nativeObj = g.currentFont)
                "translate" -> { g.translate(VmArray.toInt(args[0]), VmArray.toInt(args[1])); true to Unit }
                "getTranslateX" -> true to g.translateX
                "getTranslateY" -> true to g.translateY
                "setClip" -> { g.setClip(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3])); true to Unit }
                "clipRect" -> { g.clipRect(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3])); true to Unit }
                "getClipX" -> true to g.clipX
                "getClipY" -> true to g.clipY
                "getClipWidth" -> true to g.clipW
                "getClipHeight" -> true to g.clipH
                "fillRect" -> { g.fillRect(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3])); true to Unit }
                "drawRect" -> { g.drawRect(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3])); true to Unit }
                "fillRoundRect" -> { g.fillRoundRect(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5])); true to Unit }
                "drawRoundRect" -> { g.drawRoundRect(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5])); true to Unit }
                "drawLine" -> { g.drawLine(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3])); true to Unit }
                "drawArc" -> { g.drawArc(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5])); true to Unit }
                "fillArc" -> { g.fillArc(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5])); true to Unit }
                "fillTriangle" -> {
                    if (args.size >= 7) g.setARGBColor(VmArray.toInt(args[6]))
                    g.fillTriangle(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5]))
                    true to Unit
                }
                "drawTriangle" -> {
                    if (args.size >= 7) g.setARGBColor(VmArray.toInt(args[6]))
                    val x1 = VmArray.toInt(args[0]); val y1 = VmArray.toInt(args[1])
                    val x2 = VmArray.toInt(args[2]); val y2 = VmArray.toInt(args[3])
                    val x3 = VmArray.toInt(args[4]); val y3 = VmArray.toInt(args[5])
                    g.drawLine(x1, y1, x2, y2); g.drawLine(x2, y2, x3, y3); g.drawLine(x3, y3, x1, y1)
                    true to Unit
                }
                "fillPolygon" -> {
                    val xp = (args[0] as? VmArray)?.intData
                    val yp = (args[2] as? VmArray)?.intData
                    if (xp != null && yp != null) {
                        g.fillPolygon(xp, VmArray.toInt(args[1]), yp, VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5]))
                    }
                    true to Unit
                }
                "drawPolygon" -> {
                    val xp = (args[0] as? VmArray)?.intData
                    val yp = (args[2] as? VmArray)?.intData
                    if (xp != null && yp != null) {
                        g.drawPolygon(xp, VmArray.toInt(args[1]), yp, VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5]))
                    }
                    true to Unit
                }
                "drawString" -> {
                    g.drawString(asJavaString(args[0]) ?: "", VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]))
                    true to Unit
                }
                "drawSubstring" -> {
                    val s = asJavaString(args[0]) ?: ""
                    val off = VmArray.toInt(args[1]).coerceIn(0, s.length)
                    val len = VmArray.toInt(args[2]).coerceIn(0, s.length - off)
                    g.drawString(s.substring(off, off + len), VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5]))
                    true to Unit
                }
                "drawChar" -> {
                    g.drawString(VmArray.toInt(args[0]).toChar().toString(), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]))
                    true to Unit
                }
                "drawChars" -> {
                    val arr = (args[0] as? VmArray)?.intData
                    if (arr != null) {
                        val off = VmArray.toInt(args[1]).coerceIn(0, arr.size)
                        val len = VmArray.toInt(args[2]).coerceIn(0, arr.size - off)
                        val str = String(CharArray(len) { arr[off + it].toChar() })
                        g.drawString(str, VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5]))
                    }
                    true to Unit
                }
                "drawImage" -> {
                    val img = (args[0] as? VmObject)?.nativeObj as? MidpImage
                    if (img != null) {
                        if (args.size >= 5) {
                            g.drawNokiaImage(img, VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]), VmArray.toInt(args[4]))
                        } else {
                            g.drawImage(img, VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]))
                        }
                    }
                    true to Unit
                }
                "drawRegion" -> {
                    val img = (args[0] as? VmObject)?.nativeObj as? MidpImage
                    if (img != null) {
                        g.drawRegion(
                            img,
                            VmArray.toInt(args[1]), VmArray.toInt(args[2]),
                            VmArray.toInt(args[3]), VmArray.toInt(args[4]),
                            VmArray.toInt(args[5]),
                            VmArray.toInt(args[6]), VmArray.toInt(args[7]),
                            VmArray.toInt(args[8])
                        )
                    }
                    true to Unit
                }
                "drawRGB" -> {
                    val arr = (args[0] as? VmArray)?.intData
                    if (arr != null) {
                        g.drawRGB(
                            arr,
                            VmArray.toInt(args[1]), VmArray.toInt(args[2]),
                            VmArray.toInt(args[3]), VmArray.toInt(args[4]),
                            VmArray.toInt(args[5]), VmArray.toInt(args[6]),
                            VmArray.toInt(args[7]) != 0
                        )
                    }
                    true to Unit
                }
                "drawPixels" -> {
                    val arr = args[0] as? VmArray
                    if (arr?.intData != null && arr.elementType == "S") {
                        val shorts = ShortArray(arr.intData.size) { arr.intData[it].toShort() }
                        g.drawPixelsShort(
                            pixels = shorts,
                            transparency = VmArray.toInt(args[1]) != 0,
                            offset = VmArray.toInt(args[2]),
                            scanlength = VmArray.toInt(args[3]),
                            x = VmArray.toInt(args[4]),
                            y = VmArray.toInt(args[5]),
                            width = VmArray.toInt(args[6]),
                            height = VmArray.toInt(args[7]),
                            manipulation = VmArray.toInt(args[8]),
                            format = VmArray.toInt(args[9])
                        )
                    } else if (arr?.intData != null) {
                        g.drawRGB(
                            arr.intData,
                            VmArray.toInt(args[2]), VmArray.toInt(args[3]),
                            VmArray.toInt(args[4]), VmArray.toInt(args[5]),
                            VmArray.toInt(args[6]), VmArray.toInt(args[7]),
                            VmArray.toInt(args[1]) != 0
                        )
                    }
                    true to Unit
                }
                "getPixels" -> {
                    val arr = args.getOrNull(0) as? VmArray
                    if (arr?.intData != null) {
                        if (arr.elementType == "S") {
                            g.getPixelsShort(
                                pixels = arr.intData,
                                offset = VmArray.toInt(args.getOrNull(1)),
                                scanlength = VmArray.toInt(args.getOrNull(2)),
                                x = VmArray.toInt(args.getOrNull(3)),
                                y = VmArray.toInt(args.getOrNull(4)),
                                width = VmArray.toInt(args.getOrNull(5)),
                                height = VmArray.toInt(args.getOrNull(6)),
                                format = VmArray.toInt(args.getOrNull(7))
                            )
                        } else {
                            g.getPixelsInt(
                                pixels = arr.intData,
                                offset = VmArray.toInt(args.getOrNull(1)),
                                scanlength = VmArray.toInt(args.getOrNull(2)),
                                x = VmArray.toInt(args.getOrNull(3)),
                                y = VmArray.toInt(args.getOrNull(4)),
                                width = VmArray.toInt(args.getOrNull(5)),
                                height = VmArray.toInt(args.getOrNull(6))
                            )
                        }
                    }
                    true to Unit
                }
                "copyArea" -> {
                    g.copyArea(
                        VmArray.toInt(args.getOrNull(0)), VmArray.toInt(args.getOrNull(1)),
                        VmArray.toInt(args.getOrNull(2)), VmArray.toInt(args.getOrNull(3)),
                        VmArray.toInt(args.getOrNull(4)), VmArray.toInt(args.getOrNull(5)),
                        VmArray.toInt(args.getOrNull(6))
                    )
                    true to Unit
                }
                else -> false to null
            }
        }

        if (owner == "com/nokia/mid/ui/DirectUtils") {
            return when (name) {
                "getDirectGraphics" -> {
                    val gObj = args.getOrNull(0) as? VmObject
                    true to VmObject("com/nokia/mid/ui/DirectGraphics", nativeObj = gObj?.nativeObj)
                }
                "createImage" -> {
                    val bmp = if (args.getOrNull(0) is VmArray) {
                        val b = (args[0] as VmArray).byteData ?: ByteArray(0)
                        val off = VmArray.toInt(args.getOrNull(1)).coerceIn(0, b.size)
                        val len = VmArray.toInt(args.getOrNull(2)).coerceIn(0, b.size - off)
                        BitmapFactory.decodeByteArray(b, off, len) ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                    } else {
                        val w = VmArray.toInt(args.getOrNull(0)).coerceAtLeast(1)
                        val h = VmArray.toInt(args.getOrNull(1)).coerceAtLeast(1)
                        val created = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        if (args.size >= 3) {
                            created.eraseColor(VmArray.toInt(args[2]))
                        }
                        created
                    }
                    true to VmObject("javax/microedition/lcdui/Image", nativeObj = MidpImage(bmp, true))
                }
                else -> false to null
            }
        }

        if (owner == "com/nokia/mid/ui/DeviceControl") {
            return when (name) {
                "startVibra" -> {
                    onVibrate(VmArray.toInt(args.getOrNull(1)).coerceAtLeast(50))
                    true to Unit
                }
                "setLights", "stopVibra" -> true to Unit
                else -> false to null
            }
        }

        if (owner == "com/nokia/mid/sound/Sound") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> {
                    val first = args.getOrNull(0)
                    if (first is VmArray && first.byteData != null) {
                        obj?.fields?.set("_audioBytes", first.byteData)
                    } else if (args.size >= 2) {
                        obj?.fields?.set("_freq", VmArray.toInt(first))
                        obj?.fields?.set("_dur", VmArray.toLong(args[1]))
                    }
                    true to Unit
                }
                "init" -> {
                    val first = args.getOrNull(0)
                    if (first is VmArray && first.byteData != null) {
                        obj?.fields?.set("_audioBytes", first.byteData)
                    } else if (args.size >= 2) {
                        obj?.fields?.set("_freq", VmArray.toInt(first))
                        obj?.fields?.set("_dur", VmArray.toLong(args[1]))
                    }
                    true to Unit
                }
                "stop", "resume", "release", "setSoundListener" -> {
                    obj?.fields?.set("_state", 1)
                    true to Unit
                }
                "setGain" -> {
                    obj?.fields?.set("gain", VmArray.toInt(args.getOrNull(0)))
                    true to Unit
                }
                "play" -> {
                    runCatching {
                        val dur = ((obj?.fields?.get("_dur") as? Long) ?: 90L).toInt().coerceIn(30, 500)
                        audioPlayer.playTone(69, dur, 75)
                    }
                    true to Unit
                }
                "getGain" -> true to (obj?.fields?.get("gain") as? Int ?: 200)
                "getState" -> true to (obj?.fields?.get("_state") as? Int ?: 1)
                "getConcurrentSoundCount" -> true to 4
                else -> false to null
            }
        }

        // javax/microedition/rms/RecordStore
        if (owner == "javax/microedition/rms/RecordStore") {
            val rs = (receiver as? VmObject)?.nativeObj as? RecordStoreInstance
            return when (name) {
                "openRecordStore" -> {
                    val storeName = asJavaString(args.getOrNull(0)) ?: "default"
                    val create = VmArray.toInt(args.getOrNull(1)) != 0
                    val opened = rmsManager.open(storeName, create)
                        ?: throw VmThrownException(VmObject("javax/microedition/rms/RecordStoreNotFoundException", hashMapOf("detailMessage" to storeName)))
                    true to VmObject("javax/microedition/rms/RecordStore", nativeObj = opened)
                }
                "deleteRecordStore" -> { rmsManager.delete(asJavaString(args.getOrNull(0)) ?: ""); true to Unit }
                "listRecordStores" -> {
                    val names = rmsManager.listStores()
                    if (names.isEmpty()) true to null
                    else {
                        val arr = VmArray.references("java/lang/String", names.size)
                        names.forEachIndexed { idx, s -> arr.setAt(idx, s) }
                        true to arr
                    }
                }
                "closeRecordStore" -> true to Unit
                "addRecord" -> {
                    val b = (args.getOrNull(0) as? VmArray)?.byteData
                    val id = rs?.addRecord(b, VmArray.toInt(args.getOrNull(1)), VmArray.toInt(args.getOrNull(2))) ?: 1
                    true to id
                }
                "setRecord" -> {
                    val b = (args.getOrNull(1) as? VmArray)?.byteData
                    rs?.setRecord(VmArray.toInt(args.getOrNull(0)), b, VmArray.toInt(args.getOrNull(2)), VmArray.toInt(args.getOrNull(3)))
                    true to Unit
                }
                "getRecord" -> {
                    val bytes = rs?.getRecord(VmArray.toInt(args.getOrNull(0))) ?: ByteArray(0)
                    true to VmArray("B", bytes.size, byteData = bytes)
                }
                "getRecordSize" -> {
                    val bytes = rs?.getRecord(VmArray.toInt(args.getOrNull(0)))
                    true to (bytes?.size ?: 0)
                }
                "deleteRecord" -> { rs?.deleteRecord(VmArray.toInt(args.getOrNull(0))); true to Unit }
                "getNumRecords" -> true to (rs?.getNumRecords() ?: 0)
                "getSize" -> true to (rs?.getSize() ?: 0)
                "getSizeAvailable" -> true to 1_048_576
                "enumerateRecords" -> {
                    val recs = rs?.snapshot() ?: emptyMap<Int, ByteArray>()
                    val sorted = recs.entries.sortedBy { it.key }
                    val iter = sorted.iterator()
                    true to VmObject("javax/microedition/rms/RecordEnumeration", nativeObj = Pair(iter, recs.size))
                }
                else -> false to null
            }
        }

        if (owner == "javax/microedition/rms/RecordEnumeration") {
            @Suppress("UNCHECKED_CAST")
            val pair = (receiver as? VmObject)?.nativeObj as? Pair<Iterator<Map.Entry<Int, ByteArray>>, Int>
            val iter = pair?.first
            return when (name) {
                "hasNextElement" -> true to (if (iter?.hasNext() == true) 1 else 0)
                "nextRecordId" -> true to (if (iter?.hasNext() == true) iter.next().key else 0)
                "nextRecord" -> {
                    val b = if (iter?.hasNext() == true) iter.next().value else ByteArray(0)
                    true to VmArray("B", b.size, byteData = b)
                }
                "numRecords" -> true to (pair?.second ?: 0)
                "destroy" -> true to Unit
                else -> false to null
            }
        }

        // javax/microedition/media/Manager & Player
        if (owner == "javax/microedition/media/Manager") {
            return when (name) {
                "playTone" -> {
                    runCatching {
                        audioPlayer.playTone(
                            note = VmArray.toInt(args.getOrNull(0)),
                            durationMs = VmArray.toInt(args.getOrNull(1)),
                            volume = VmArray.toInt(args.getOrNull(2))
                        )
                    }
                    true to Unit
                }
                "createPlayer" -> {
                    val pObj = VmObject("javax/microedition/media/Player")
                    val first = args.getOrNull(0)
                    val ins = asInputStream(first)
                    val rawBytes = if (ins != null) {
                        runCatching { ins.readBytes() }.getOrNull()
                    } else {
                        val loc = asJavaString(first)
                        if (loc != null && loc.startsWith("resource://", ignoreCase = true)) {
                            lookupResource(loc.removePrefix("resource://"))
                        } else null
                    }
                    val contentType = asJavaString(args.getOrNull(1)) ?: ""
                    pObj.fields["_audioBytes"] = rawBytes
                    pObj.fields["_contentType"] = contentType
                    pObj.fields["_state"] = 100
                    true to pObj
                }
                "getSupportedContentTypes" -> {
                    val arr = VmArray.references("java/lang/String", 4)
                    arr.setAt(0, "audio/midi")
                    arr.setAt(1, "audio/x-wav")
                    arr.setAt(2, "audio/amr")
                    arr.setAt(3, "audio/x-tone-seq")
                    true to arr
                }
                else -> false to null
            }
        }

        if (owner == "javax/microedition/media/Player") {
            val pObj = receiver as? VmObject
            return when (name) {
                "realize" -> { pObj?.fields?.set("_state", 200); true to Unit }
                "prefetch" -> {
                    pObj?.fields?.set("_state", 300)
                    val bytes = pObj?.fields?.get("_audioBytes") as? ByteArray
                    if (bytes != null && bytes.isNotEmpty() && pObj.nativeObj == null && sandboxRootDir != null) {
                        runCatching {
                            val ext = when {
                                (pObj.fields["_contentType"] as? String)?.contains("wav", ignoreCase = true) == true -> "wav"
                                (pObj.fields["_contentType"] as? String)?.contains("amr", ignoreCase = true) == true -> "amr"
                                else -> "mid"
                            }
                            val tmpFile = File.createTempFile("j2me_snd_", ".$ext", sandboxRootDir).apply { writeBytes(bytes) }
                            synchronized(tempAudioFiles) { tempAudioFiles.add(tmpFile) }
                            val mp = MediaPlayer().apply {
                                setDataSource(tmpFile.absolutePath)
                                prepare()
                            }
                            synchronized(activeMediaPlayers) { activeMediaPlayers.add(mp) }
                            pObj.nativeObj = mp
                        }.onFailure { err ->
                            DiagnosticsLogger.log("AUDIO", "Non-fatal media prefetch fallback: ${err.message}", DiagnosticLogLevel.WARN)
                        }
                    }
                    true to Unit
                }
                "start" -> {
                    pObj?.fields?.set("_state", 400)
                    val mp = pObj?.nativeObj as? MediaPlayer
                    val loopCount = (pObj?.fields?.get("_loopCount") as? Int) ?: 1
                    val vol = (audioPlayer.volumePercent / 100f).coerceIn(0f, 1f)
                    val allowed = audioPlayer.soundEnabled || audioPlayer.musicEnabled
                    if (mp != null && allowed) {
                        runCatching {
                            mp.setVolume(vol, vol)
                            mp.isLooping = loopCount < 0
                            mp.seekTo(0)
                            mp.start()
                        }.onFailure { err ->
                            DiagnosticsLogger.log("AUDIO", "Non-fatal media play fallback: ${err.message}", DiagnosticLogLevel.WARN)
                        }
                    }
                    val listener = pObj?.fields?.get("_listener") as? VmObject
                    if (listener != null) {
                        interpreter.launchBackground {
                            interpreter.cooperativeSleep(120L)
                            pObj.fields["_state"] = 300
                            interpreter.invokeVirtualIfPresent(
                                listener,
                                "playerUpdate",
                                "(Ljavax/microedition/media/Player;Ljava/lang/String;Ljava/lang/Object;)V",
                                listOf(pObj, "endOfMedia", null)
                            )
                        }
                    }
                    true to Unit
                }
                "stop", "deallocate" -> {
                    runCatching {
                        val mp = pObj?.nativeObj as? MediaPlayer
                        if (mp != null && mp.isPlaying) mp.pause()
                    }
                    pObj?.fields?.set("_state", 300)
                    true to Unit
                }
                "close" -> {
                    runCatching {
                        val mp = pObj?.nativeObj as? MediaPlayer
                        if (mp != null) {
                            if (mp.isPlaying) mp.stop()
                            mp.release()
                            synchronized(activeMediaPlayers) { activeMediaPlayers.remove(mp) }
                            pObj.nativeObj = null
                        }
                    }
                    pObj?.fields?.set("_state", 0)
                    true to Unit
                }
                "setLoopCount" -> {
                    pObj?.fields?.set("_loopCount", VmArray.toInt(args.getOrNull(0)))
                    true to Unit
                }
                "removePlayerListener" -> true to Unit
                "addPlayerListener" -> {
                    (args.firstOrNull() as? VmObject)?.let { pObj?.fields?.set("_listener", it) }
                    true to Unit
                }
                "setMediaTime" -> true to 0L
                "getMediaTime" -> true to ((pObj?.nativeObj as? MediaPlayer)?.let { runCatching { it.currentPosition * 1000L }.getOrDefault(0L) } ?: 0L)
                "getDuration" -> true to ((pObj?.nativeObj as? MediaPlayer)?.let { runCatching { it.duration * 1000L }.getOrDefault(1_000_000L) } ?: 1_000_000L)
                "getState" -> true to (pObj?.fields?.get("_state") as? Int ?: 300)
                "getControl" -> {
                    val ctrlType = asJavaString(args.firstOrNull()) ?: ""
                    val ctrl = if (ctrlType.contains("ToneControl", ignoreCase = true)) {
                        VmObject("javax/microedition/media/control/ToneControl")
                    } else {
                        VmObject("javax/microedition/media/control/VolumeControl").apply { nativeObj = pObj?.nativeObj }
                    }
                    true to ctrl
                }
                "getControls" -> true to VmArray.references("javax/microedition/media/Control", 2).apply {
                    setAt(0, VmObject("javax/microedition/media/control/VolumeControl").apply { nativeObj = pObj?.nativeObj })
                    setAt(1, VmObject("javax/microedition/media/control/ToneControl"))
                }
                else -> false to null
            }
        }

        if (owner == "javax/microedition/media/control/VolumeControl") {
            val ctrlObj = receiver as? VmObject
            return when (name) {
                "setLevel" -> {
                    val lvl = VmArray.toInt(args.getOrNull(0)).coerceIn(0, 100)
                    ctrlObj?.fields?.set("_level", lvl)
                    (ctrlObj?.nativeObj as? MediaPlayer)?.let { mp ->
                        val v = (lvl / 100f) * (audioPlayer.volumePercent / 100f)
                        runCatching { mp.setVolume(v, v) }
                    }
                    true to lvl
                }
                "getLevel" -> true to (ctrlObj?.fields?.get("_level") as? Int ?: audioPlayer.volumePercent)
                "setMute" -> {
                    val muted = VmArray.toInt(args.getOrNull(0)) != 0
                    ctrlObj?.fields?.set("_muted", muted)
                    (ctrlObj?.nativeObj as? MediaPlayer)?.let { mp ->
                        val v = if (muted) 0f else (audioPlayer.volumePercent / 100f)
                        runCatching { mp.setVolume(v, v) }
                    }
                    true to Unit
                }
                "isMuted" -> true to (if (ctrlObj?.fields?.get("_muted") as? Boolean == true) 1 else 0)
                else -> false to null
            }
        }

        return false to null
    }

    private fun resolveSandboxedFile(url: String): File? {
        val root = sandboxRootDir ?: return null
        val rel = url.removePrefix("file:///")
            .removePrefix("file://")
            .trimStart('/')
            .replace('\\', '/')
        if (rel.contains("..")) return null
        val target = File(root, rel.ifBlank { "root" }).canonicalFile
        val canonicalRoot = root.canonicalFile
        if (target.path != canonicalRoot.path && !target.path.startsWith(canonicalRoot.path + File.separator)) {
            return null
        }
        return target
    }
}

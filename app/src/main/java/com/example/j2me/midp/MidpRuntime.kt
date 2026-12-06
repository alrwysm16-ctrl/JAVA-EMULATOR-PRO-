package com.example.j2me.midp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.j2me.vm.VmArray
import com.example.j2me.vm.VmInterpreter
import com.example.j2me.vm.VmObject
import com.example.j2me.vm.VmStoppedException
import kotlinx.coroutines.delay
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Random
import kotlin.math.*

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
    val onNotifyDestroyed: () -> Unit
) {
    @Volatile
    var currentDisplayable: VmObject? = null

    @Volatile
    var keyStatesBitmask: Int = 0

    private val screenBitmap: Bitmap = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)
    private val offscreenBitmap: Bitmap = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)
    private val frameLock = Any()

    private val timers = mutableListOf<Boolean>()

    suspend fun dispatchRepaint() {
        val disp = currentDisplayable ?: return
        if (interpreter.isStopped) return
        val gObj = VmObject("javax/microedition/lcdui/Graphics", nativeObj = MidpGraphics(offscreenBitmap))
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.invokeVirtualIfPresent(disp, "paint", "(Ljavax/microedition/lcdui/Graphics;)V", listOf(gObj))
        } else {
            renderHighLevelDisplayable(disp, gObj.nativeObj as MidpGraphics)
        }
        synchronized(frameLock) {
            val c = android.graphics.Canvas(screenBitmap)
            c.drawBitmap(offscreenBitmap, 0f, 0f, null)
            onFrameReady(screenBitmap.copy(Bitmap.Config.ARGB_8888, false))
        }
    }

    fun flushGameCanvas(canvasObj: VmObject) {
        val g = canvasObj.nativeObj as? MidpGraphics ?: return
        synchronized(frameLock) {
            val c = android.graphics.Canvas(screenBitmap)
            c.drawBitmap(g.bitmap, 0f, 0f, null)
            onFrameReady(screenBitmap.copy(Bitmap.Config.ARGB_8888, false))
        }
    }

    private fun renderHighLevelDisplayable(disp: VmObject, g: MidpGraphics) {
        g.setColor(0x130D24)
        g.fillRect(0, 0, screenWidth, screenHeight)
        g.setColor(0x9D4EDD)
        g.fillRect(0, 0, screenWidth, 26)
        g.setColor(0xFFFFFF)
        val title = disp.fields["title"] as? String ?: "JAVA EMULATOR PRO"
        g.drawString(title, 6, 5, 20)

        val items = (disp.nativeObj as? MutableList<*>) ?: emptyList<Any?>()
        var y = 34
        for ((idx, item) in items.withIndex()) {
            if (y > screenHeight - 24) break
            val label = when (item) {
                is VmObject -> (item.fields["label"] as? String ?: "") + " " + (item.fields["text"] as? String ?: "")
                is String -> item
                else -> item?.toString() ?: ""
            }.trim()
            if (idx == (disp.fields["selectedIndex"] as? Int ?: 0)) {
                g.setColor(0x3C1E70)
                g.fillRect(4, y - 2, screenWidth - 8, 20)
                g.setColor(0xE0AAFF)
            } else {
                g.setColor(0xE2D9F3)
            }
            g.drawString(label, 8, y, 20)
            y += 22
        }
    }

    fun handleKeyDown(keyCode: Int) {
        val gameAction = mapKeyCodeToGameAction(keyCode)
        keyStatesBitmask = keyStatesBitmask or actionToBit(gameAction)
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                interpreter.invokeVirtualIfPresent(disp, "keyPressed", "(I)V", listOf(keyCode))
            }
        }
    }

    fun handleKeyUp(keyCode: Int) {
        val gameAction = mapKeyCodeToGameAction(keyCode)
        keyStatesBitmask = keyStatesBitmask and actionToBit(gameAction).inv()
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                interpreter.invokeVirtualIfPresent(disp, "keyReleased", "(I)V", listOf(keyCode))
            }
        }
    }

    fun handlePointerDown(x: Int, y: Int) {
        val disp = currentDisplayable ?: return
        if (interpreter.isInstanceOf(disp.className, "javax/microedition/lcdui/Canvas")) {
            interpreter.postVmTask {
                interpreter.invokeVirtualIfPresent(disp, "pointerPressed", "(II)V", listOf(x, y))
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
        1 -> 1 shl 1  // UP_PRESSED = 0x0002
        2 -> 1 shl 2  // LEFT_PRESSED = 0x0004
        5 -> 1 shl 5  // RIGHT_PRESSED = 0x0020
        6 -> 1 shl 6  // DOWN_PRESSED = 0x0040
        8 -> 1 shl 8  // FIRE_PRESSED = 0x0100
        9 -> 1 shl 9  // GAME_A_PRESSED = 0x0200
        10 -> 1 shl 10 // GAME_B_PRESSED = 0x0400
        11 -> 1 shl 11 // GAME_C_PRESSED = 0x0800
        12 -> 1 shl 12 // GAME_D_PRESSED = 0x1000
        else -> 0
    }

    fun release() {
        timers.indices.forEach { timers[it] = false }
        runCatching { screenBitmap.recycle() }
        runCatching { offscreenBitmap.recycle() }
    }

    /**
     * Handles native CLDC / MIDP / Nokia method calls.
     * Returns Pair(handled: Boolean, returnValue: Any?)
     */
    suspend fun invokeNative(
        owner: String,
        name: String,
        desc: String,
        receiver: Any?,
        args: List<Any?>
    ): Pair<Boolean, Any?> {
        // java/lang/Object
        if (owner == "java/lang/Object") {
            return when (name) {
                "<init>" -> true to Unit
                "getClass" -> true to VmObject("java/lang/Class", hashMapOf("name" to ((receiver as? VmObject)?.className ?: "java/lang/Object")))
                "toString" -> true to (receiver?.toString() ?: "null")
                "hashCode" -> true to System.identityHashCode(receiver)
                "equals" -> true to (if (receiver === args.firstOrNull()) 1 else 0)
                "notify", "notifyAll" -> true to Unit
                "wait" -> {
                    val ms = if (args.isNotEmpty()) VmArray.toLong(args[0]).coerceAtLeast(1L) else 50L
                    interpreter.cooperativeSleep(ms.coerceAtMost(200L))
                    true to Unit
                }
                else -> false to null
            }
        }

        // java/lang/Class
        if (owner == "java/lang/Class") {
            val clsObj = receiver as? VmObject
            return when (name) {
                "getResourceAsStream" -> {
                    val path = args.firstOrNull() as? String ?: return true to null
                    val bytes = resources[path] ?: resources[path.trimStart('/')] ?: resources["/${path.trimStart('/')}"]
                    if (bytes == null) true to null
                    else true to VmObject("java/io/ByteArrayInputStream", nativeObj = ByteArrayInputStream(bytes))
                }
                "getName" -> true to (clsObj?.fields?.get("name") as? String ?: "")
                else -> false to null
            }
        }

        // java/lang/String
        if (owner == "java/lang/String") {
            val s = receiver as? String
            return when (name) {
                "<init>" -> true to Unit // handled specially on String construction if needed
                "length" -> true to (s?.length ?: 0)
                "charAt" -> true to (s?.getOrNull(VmArray.toInt(args[0]))?.code ?: 0)
                "equals" -> true to (if (s == args[0]) 1 else 0)
                "equalsIgnoreCase" -> true to (if (s != null && s.equals(args[0] as? String, ignoreCase = true)) 1 else 0)
                "compareTo" -> true to (s?.compareTo((args[0] as? String) ?: "") ?: -1)
                "indexOf" -> {
                    val ch = args[0]
                    val from = if (args.size > 1) VmArray.toInt(args[1]) else 0
                    val res = when (ch) {
                        is Int -> s?.indexOf(ch.toChar(), from) ?: -1
                        is String -> s?.indexOf(ch, from) ?: -1
                        else -> -1
                    }
                    true to res
                }
                "lastIndexOf" -> {
                    val ch = args[0]
                    val res = when (ch) {
                        is Int -> s?.lastIndexOf(ch.toChar()) ?: -1
                        is String -> s?.lastIndexOf(ch) ?: -1
                        else -> -1
                    }
                    true to res
                }
                "substring" -> {
                    val start = VmArray.toInt(args[0])
                    val res = if (args.size > 1) s?.substring(start, VmArray.toInt(args[1])) else s?.substring(start)
                    true to (res ?: "")
                }
                "concat" -> true to ((s ?: "") + ((args[0] as? String) ?: ""))
                "trim" -> true to (s?.trim() ?: "")
                "toLowerCase" -> true to (s?.lowercase() ?: "")
                "toUpperCase" -> true to (s?.uppercase() ?: "")
                "startsWith" -> true to (if (s?.startsWith((args[0] as? String) ?: "") == true) 1 else 0)
                "endsWith" -> true to (if (s?.endsWith((args[0] as? String) ?: "") == true) 1 else 0)
                "replace" -> true to (s?.replace(VmArray.toInt(args[0]).toChar(), VmArray.toInt(args[1]).toChar()) ?: "")
                "getBytes" -> {
                    val b = (s ?: "").toByteArray(Charsets.UTF_8)
                    true to VmArray("B", b.size, byteData = b)
                }
                "toCharArray" -> {
                    val chars = (s ?: "").toCharArray()
                    true to VmArray("C", chars.size, intData = IntArray(chars.size) { chars[it].code })
                }
                "toString" -> true to (s ?: "")
                "valueOf" -> {
                    val v = args.firstOrNull()
                    val res = when (v) {
                        null -> "null"
                        is VmArray -> if (v.intData != null) String(CharArray(v.size) { v.intData[it].toChar() }) else v.toString()
                        else -> v.toString()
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
                    if (args.isNotEmpty() && args[0] is String) {
                        obj.nativeObj = StringBuilder(args[0] as String)
                    } else {
                        obj.nativeObj = StringBuilder()
                    }
                    true to Unit
                }
                "append" -> {
                    val arg = args.firstOrNull()
                    if (desc.startsWith("(C)")) sb.append(VmArray.toInt(arg).toChar())
                    else if (desc.startsWith("(Z)")) sb.append(VmArray.toInt(arg) != 0)
                    else sb.append(arg?.toString() ?: "null")
                    true to obj
                }
                "length" -> true to sb.length
                "charAt" -> true to sb[VmArray.toInt(args[0])].code
                "setLength" -> { sb.setLength(VmArray.toInt(args[0])); true to Unit }
                "delete" -> { sb.delete(VmArray.toInt(args[0]), VmArray.toInt(args[1])); true to obj }
                "toString" -> true to sb.toString()
                else -> false to null
            }
        }

        // java/lang/System
        if (owner == "java/lang/System") {
            return when (name) {
                "currentTimeMillis" -> true to System.currentTimeMillis()
                "arraycopy" -> {
                    val src = args[0] as? VmArray
                    val srcPos = VmArray.toInt(args[1])
                    val dest = args[2] as? VmArray
                    val destPos = VmArray.toInt(args[3])
                    val length = VmArray.toInt(args[4])
                    if (src != null && dest != null && length > 0) {
                        for (i in 0 until length) {
                            dest.setAt(destPos + i, src.getAt(srcPos + i))
                        }
                    }
                    true to Unit
                }
                "gc" -> true to Unit
                "getProperty" -> {
                    val key = args[0] as? String
                    val prop = when (key) {
                        "microedition.platform" -> "JavaEmulatorPro/1.0"
                        "microedition.profiles" -> "MIDP-2.0"
                        "microedition.configuration" -> "CLDC-1.1"
                        "microedition.locale" -> "en-US"
                        "microedition.encoding" -> "UTF-8"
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
                "atan2" -> true to atan2(VmArray.toDouble(args[0]), VmArray.toDouble(args[1]))
                "floor" -> true to floor(VmArray.toDouble(args[0]))
                "ceil" -> true to ceil(VmArray.toDouble(args[0]))
                "round" -> true to if (desc.startsWith("(F)")) VmArray.toFloat(args[0]).roundToInt() else VmArray.toDouble(args[0]).roundToLong()
                "toRadians" -> true to Math.toRadians(VmArray.toDouble(args[0]))
                "toDegrees" -> true to Math.toDegrees(VmArray.toDouble(args[0]))
                else -> false to null
            }
        }

        // java/lang/Integer / Long / Boolean / Throwable
        if (owner == "java/lang/Integer") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> { obj?.fields?.set("value", VmArray.toInt(args[0])); true to Unit }
                "parseInt" -> {
                    val radix = if (args.size > 1) VmArray.toInt(args[1]) else 10
                    true to ((args[0] as? String)?.trim()?.toIntOrNull(radix) ?: 0)
                }
                "toString" -> true to (if (args.isNotEmpty()) VmArray.toInt(args[0]).toString() else (obj?.fields?.get("value") ?: 0).toString())
                "intValue" -> true to (obj?.fields?.get("value") ?: 0)
                "valueOf" -> true to VmObject("java/lang/Integer", hashMapOf("value" to VmArray.toInt(args[0])))
                else -> false to null
            }
        }

        if (owner == "java/lang/Thread") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> {
                    if (args.isNotEmpty() && args[0] is VmObject) obj?.fields?.set("target", args[0])
                    true to Unit
                }
                "start" -> {
                    val target = (obj?.fields?.get("target") as? VmObject) ?: obj
                    if (target != null) {
                        interpreter.spawnVmThread(target)
                    }
                    true to Unit
                }
                "sleep" -> {
                    val ms = VmArray.toLong(args[0]).coerceAtLeast(0L)
                    interpreter.cooperativeSleep(ms)
                    true to Unit
                }
                "yield" -> {
                    delay(1L)
                    true to Unit
                }
                "currentThread" -> true to VmObject("java/lang/Thread")
                else -> false to null
            }
        }

        if (owner == "java/lang/Throwable" || owner == "java/lang/Exception" || owner == "java/lang/RuntimeException") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> {
                    if (args.isNotEmpty()) obj?.fields?.set("detailMessage", args[0]?.toString())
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

        // java/util/Vector & Stack
        if (owner == "java/util/Vector" || owner == "java/util/Stack") {
            val obj = receiver as VmObject
            @Suppress("UNCHECKED_CAST")
            val list = (obj.nativeObj as? MutableList<Any?>) ?: mutableListOf<Any?>().also { obj.nativeObj = it }
            return when (name) {
                "<init>" -> { obj.nativeObj = mutableListOf<Any?>(); true to Unit }
                "addElement", "push" -> { list.add(args[0]); true to args[0] }
                "insertElementAt" -> { list.add(VmArray.toInt(args[1]).coerceIn(0, list.size), args[0]); true to Unit }
                "elementAt" -> true to list.getOrNull(VmArray.toInt(args[0]))
                "setElementAt" -> { list[VmArray.toInt(args[1])] = args[0]; true to Unit }
                "removeElementAt" -> { list.removeAt(VmArray.toInt(args[0])); true to Unit }
                "removeElement" -> true to (if (list.remove(args[0])) 1 else 0)
                "removeAllElements" -> { list.clear(); true to Unit }
                "size" -> true to list.size
                "isEmpty" -> true to (if (list.isEmpty()) 1 else 0)
                "contains" -> true to (if (list.contains(args[0])) 1 else 0)
                "indexOf" -> true to list.indexOf(args[0])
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
                "size" -> true to map.size
                "isEmpty" -> true to (if (map.isEmpty()) 1 else 0)
                "clear" -> { map.clear(); true to Unit }
                "keys" -> true to VmObject("java/util/Enumeration", nativeObj = map.keys.toList().iterator())
                else -> false to null
            }
        }

        // java/util/Timer
        if (owner == "java/util/Timer") {
            val obj = receiver as VmObject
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
                            while (timers.getOrNull(idx) == true && !interpreter.isStopped) {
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
                    obj.nativeObj = ByteArrayInputStream(bytes)
                    true to Unit
                }
                "read" -> {
                    val ins = obj.nativeObj as? ByteArrayInputStream ?: return true to -1
                    if (args.isEmpty()) true to ins.read()
                    else {
                        val arr = args[0] as? VmArray ?: return true to -1
                        val b = arr.byteData ?: return true to -1
                        val off = if (args.size > 1) VmArray.toInt(args[1]) else 0
                        val len = if (args.size > 2) VmArray.toInt(args[2]) else b.size
                        true to ins.read(b, off, len)
                    }
                }
                "available" -> true to ((obj.nativeObj as? ByteArrayInputStream)?.available() ?: 0)
                "close" -> { (obj.nativeObj as? ByteArrayInputStream)?.close(); true to Unit }
                else -> false to null
            }
        }

        if (owner == "java/io/DataInputStream") {
            val obj = receiver as VmObject
            return when (name) {
                "<init>" -> {
                    val srcObj = args[0] as? VmObject
                    val raw = srcObj?.nativeObj as? ByteArrayInputStream ?: ByteArrayInputStream(ByteArray(0))
                    obj.nativeObj = DataInputStream(raw)
                    true to Unit
                }
                "readByte" -> true to ((obj.nativeObj as DataInputStream).readByte().toInt())
                "readUnsignedByte" -> true to (obj.nativeObj as DataInputStream).readUnsignedByte()
                "readShort" -> true to (obj.nativeObj as DataInputStream).readShort().toInt()
                "readInt" -> true to (obj.nativeObj as DataInputStream).readInt()
                "readLong" -> true to (obj.nativeObj as DataInputStream).readLong()
                "readBoolean" -> true to (if ((obj.nativeObj as DataInputStream).readBoolean()) 1 else 0)
                "readUTF" -> true to (obj.nativeObj as DataInputStream).readUTF()
                "close" -> { (obj.nativeObj as? DataInputStream)?.close(); true to Unit }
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
                "close" -> true to Unit
                else -> false to null
            }
        }

        if (owner == "java/io/DataOutputStream") {
            val obj = receiver as VmObject
            return when (name) {
                "<init>" -> {
                    val outObj = args[0] as? VmObject
                    val baos = outObj?.nativeObj as? ByteArrayOutputStream ?: ByteArrayOutputStream()
                    obj.nativeObj = DataOutputStream(baos)
                    true to Unit
                }
                "writeByte" -> { (obj.nativeObj as DataOutputStream).writeByte(VmArray.toInt(args[0])); true to Unit }
                "writeShort" -> { (obj.nativeObj as DataOutputStream).writeShort(VmArray.toInt(args[0])); true to Unit }
                "writeInt" -> { (obj.nativeObj as DataOutputStream).writeInt(VmArray.toInt(args[0])); true to Unit }
                "writeLong" -> { (obj.nativeObj as DataOutputStream).writeLong(VmArray.toLong(args[0])); true to Unit }
                "writeBoolean" -> { (obj.nativeObj as DataOutputStream).writeBoolean(VmArray.toInt(args[0]) != 0); true to Unit }
                "writeUTF" -> { (obj.nativeObj as DataOutputStream).writeUTF((args[0] as? String) ?: ""); true to Unit }
                "close" -> { (obj.nativeObj as? DataOutputStream)?.close(); true to Unit }
                else -> false to null
            }
        }

        // javax/microedition/midlet/MIDlet
        if (owner == "javax/microedition/midlet/MIDlet") {
            return when (name) {
                "<init>" -> true to Unit
                "getAppProperty" -> true to appProperties[args[0] as? String]
                "notifyDestroyed" -> {
                    onNotifyDestroyed()
                    interpreter.stop()
                    throw VmStoppedException()
                }
                "notifyPaused" -> true to Unit
                "resumeRequest" -> true to Unit
                "platformRequest" -> true to 0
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
                        interpreter.invokeVirtualIfPresent(target, "showNotify", "()V", emptyList())
                        dispatchRepaint()
                    } else if (target != null) {
                        dispatchRepaint()
                    }
                    true to Unit
                }
                "getCurrent" -> true to currentDisplayable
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
                        obj.nativeObj = MidpGraphics(bmp)
                    }
                    true to Unit
                }
                "getWidth" -> true to screenWidth
                "getHeight" -> true to screenHeight
                "setFullScreenMode" -> true to Unit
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
                        else -> 0
                    }
                    true to kc
                }
                "getKeyName" -> true to "KEY"
                "getKeyStates" -> true to keyStatesBitmask
                "getGraphics" -> {
                    val g = (obj?.nativeObj as? MidpGraphics) ?: MidpGraphics(Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)).also { obj?.nativeObj = it }
                    true to VmObject("javax/microedition/lcdui/Graphics", nativeObj = g)
                }
                "flushGraphics" -> {
                    if (obj != null) flushGameCanvas(obj)
                    true to Unit
                }
                "addCommand", "setCommandListener", "showNotify", "hideNotify", "keyPressed", "keyReleased", "keyRepeated", "pointerPressed", "pointerReleased", "paint" -> true to Unit
                else -> false to null
            }
        }

        // High-level Displayable / Form / List / Alert / StringItem / Command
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
            return when (name) {
                "<init>" -> {
                    if (args.isNotEmpty()) obj?.fields?.set("title", args[0] as? String ?: "")
                    obj?.nativeObj = mutableListOf<Any?>()
                    true to Unit
                }
                "append" -> {
                    @Suppress("UNCHECKED_CAST")
                    val list = (obj?.nativeObj as? MutableList<Any?>) ?: mutableListOf<Any?>().also { obj?.nativeObj = it }
                    list.add(args[0])
                    true to (list.size - 1)
                }
                "setTitle" -> { obj?.fields?.set("title", args[0] as? String ?: ""); true to Unit }
                "getSelectedIndex" -> true to (obj?.fields?.get("selectedIndex") as? Int ?: 0)
                "addCommand", "setCommandListener", "setString", "setTimeout" -> true to Unit
                else -> false to null
            }
        }

        if (owner == "javax/microedition/lcdui/StringItem" || owner == "javax/microedition/lcdui/Command") {
            val obj = receiver as? VmObject
            return when (name) {
                "<init>" -> {
                    obj?.fields?.set("label", args.getOrNull(0) as? String ?: "")
                    obj?.fields?.set("text", args.getOrNull(1) as? String ?: "")
                    true to Unit
                }
                "setText" -> { obj?.fields?.set("text", args[0] as? String ?: ""); true to Unit }
                "getText" -> true to (obj?.fields?.get("text") as? String ?: "")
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
                "stringWidth" -> true to (font?.stringWidth((args[0] as? String) ?: "") ?: 0)
                "substringWidth" -> {
                    val s = (args[0] as? String) ?: ""
                    val off = VmArray.toInt(args[1]).coerceIn(0, s.length)
                    val len = VmArray.toInt(args[2]).coerceIn(0, s.length - off)
                    true to (font?.stringWidth(s.substring(off, off + len)) ?: 0)
                }
                "charWidth" -> true to (font?.charWidth(VmArray.toInt(args[0]).toChar()) ?: 8)
                "getHeight" -> true to (font?.height ?: 14)
                "getBaselinePosition" -> true to (font?.baselinePosition ?: 11)
                else -> false to null
            }
        }

        // javax/microedition/lcdui/Image
        if (owner == "javax/microedition/lcdui/Image") {
            val img = (receiver as? VmObject)?.nativeObj as? MidpImage
            return when (name) {
                "createImage" -> {
                    val created: MidpImage? = when {
                        args.size == 2 && args[0] is Int -> {
                            val w = VmArray.toInt(args[0]).coerceAtLeast(1)
                            val h = VmArray.toInt(args[1]).coerceAtLeast(1)
                            MidpImage(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), true)
                        }
                        args.size == 1 && args[0] is String -> {
                            val path = args[0] as String
                            val bytes = resources[path] ?: resources[path.trimStart('/')] ?: resources["/${path.trimStart('/')}"]
                            val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                                ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                            MidpImage(bmp, false)
                        }
                        args.size == 3 && args[0] is VmArray -> {
                            val b = (args[0] as VmArray).byteData ?: ByteArray(0)
                            val off = VmArray.toInt(args[1])
                            val len = VmArray.toInt(args[2])
                            val bmp = BitmapFactory.decodeByteArray(b, off, len)
                                ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                            MidpImage(bmp, false)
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
                    val colors = if (alpha) arr else IntArray(arr.size) { arr[it] or 0xFF000000.toInt() }
                    val bmp = Bitmap.createBitmap(colors, w, h, Bitmap.Config.ARGB_8888)
                    true to VmObject("javax/microedition/lcdui/Image", nativeObj = MidpImage(bmp, false))
                }
                "getGraphics" -> {
                    val g = img?.getGraphics() ?: MidpGraphics(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888))
                    true to VmObject("javax/microedition/lcdui/Graphics", nativeObj = g)
                }
                "getWidth" -> true to (img?.width ?: 0)
                "getHeight" -> true to (img?.height ?: 0)
                "getRGB" -> {
                    val rgbArr = (args[0] as VmArray).intData
                    val offset = VmArray.toInt(args[1])
                    val scan = VmArray.toInt(args[2])
                    val x = VmArray.toInt(args[3])
                    val y = VmArray.toInt(args[4])
                    val w = VmArray.toInt(args[5])
                    val h = VmArray.toInt(args[6])
                    if (img != null && rgbArr != null) {
                        img.bitmap.getPixels(rgbArr, offset, scan, x, y, w, h)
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
                "getColor" -> true to g.getColor()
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
                    g.fillTriangle(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5]))
                    true to Unit
                }
                "drawString" -> {
                    g.drawString((args[0] as? String) ?: "", VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]))
                    true to Unit
                }
                "drawSubstring" -> {
                    val s = (args[0] as? String) ?: ""
                    val off = VmArray.toInt(args[1]).coerceIn(0, s.length)
                    val len = VmArray.toInt(args[2]).coerceIn(0, s.length - off)
                    g.drawString(s.substring(off, off + len), VmArray.toInt(args[3]), VmArray.toInt(args[4]), VmArray.toInt(args[5]))
                    true to Unit
                }
                "drawChar" -> {
                    g.drawString(VmArray.toInt(args[0]).toChar().toString(), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]))
                    true to Unit
                }
                "drawImage" -> {
                    val img = (args[0] as? VmObject)?.nativeObj as? MidpImage
                    if (img != null) g.drawImage(img, VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]))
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
                "copyArea" -> {
                    g.copyArea(
                        VmArray.toInt(args[0]), VmArray.toInt(args[1]),
                        VmArray.toInt(args[2]), VmArray.toInt(args[3]),
                        VmArray.toInt(args[4]), VmArray.toInt(args[5]),
                        VmArray.toInt(args[6])
                    )
                    true to Unit
                }
                else -> false to null
            }
        }

        if (owner == "com/nokia/mid/ui/DirectUtils") {
            return when (name) {
                "getDirectGraphics" -> {
                    val gObj = args[0] as? VmObject
                    true to VmObject("com/nokia/mid/ui/DirectGraphics", nativeObj = gObj?.nativeObj)
                }
                "createImage" -> {
                    val w = VmArray.toInt(args[0]).coerceAtLeast(1)
                    val h = VmArray.toInt(args[1]).coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    true to VmObject("javax/microedition/lcdui/Image", nativeObj = MidpImage(bmp, true))
                }
                else -> false to null
            }
        }

        // javax/microedition/rms/RecordStore
        if (owner == "javax/microedition/rms/RecordStore") {
            val rs = (receiver as? VmObject)?.nativeObj as? RecordStoreInstance
            return when (name) {
                "openRecordStore" -> {
                    val storeName = (args[0] as? String) ?: "default"
                    val create = VmArray.toInt(args[1]) != 0
                    val opened = rmsManager.open(storeName, create)
                    true to (opened?.let { VmObject("javax/microedition/rms/RecordStore", nativeObj = it) })
                }
                "deleteRecordStore" -> { rmsManager.delete((args[0] as? String) ?: ""); true to Unit }
                "listRecordStores" -> {
                    val names = rmsManager.listStores()
                    val arr = VmArray.references("java/lang/String", names.size)
                    names.forEachIndexed { idx, s -> arr.setAt(idx, s) }
                    true to arr
                }
                "closeRecordStore" -> true to Unit
                "addRecord" -> {
                    val b = (args[0] as? VmArray)?.byteData
                    val id = rs?.addRecord(b, VmArray.toInt(args[1]), VmArray.toInt(args[2])) ?: 1
                    true to id
                }
                "setRecord" -> {
                    val b = (args[1] as? VmArray)?.byteData
                    rs?.setRecord(VmArray.toInt(args[0]), b, VmArray.toInt(args[2]), VmArray.toInt(args[3]))
                    true to Unit
                }
                "getRecord" -> {
                    val bytes = rs?.getRecord(VmArray.toInt(args[0])) ?: ByteArray(0)
                    true to VmArray("B", bytes.size, byteData = bytes)
                }
                "deleteRecord" -> { rs?.deleteRecord(VmArray.toInt(args[0])); true to Unit }
                "getNumRecords" -> true to (rs?.getNumRecords() ?: 0)
                "getSize" -> true to (rs?.getSize() ?: 0)
                else -> false to null
            }
        }

        // javax/microedition/media/Manager & Player
        if (owner == "javax/microedition/media/Manager") {
            return when (name) {
                "playTone" -> {
                    audioPlayer.playTone(
                        note = VmArray.toInt(args[0]),
                        durationMs = VmArray.toInt(args[1]),
                        volume = VmArray.toInt(args[2])
                    )
                    true to Unit
                }
                "createPlayer" -> true to VmObject("javax/microedition/media/Player")
                else -> false to null
            }
        }

        if (owner == "javax/microedition/media/Player") {
            return when (name) {
                "realize", "prefetch", "start", "stop", "deallocate", "close", "setLoopCount" -> true to Unit
                "getControl" -> true to VmObject("javax/microedition/media/control/VolumeControl")
                else -> false to null
            }
        }

        if (owner == "javax/microedition/media/control/VolumeControl") {
            return when (name) {
                "setLevel" -> true to VmArray.toInt(args[0])
                "setMute" -> true to Unit
                else -> false to null
            }
        }

        return false to null
    }
}

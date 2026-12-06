package com.example.j2me.vm

import com.example.j2me.midp.MidpRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class VmInterpreter(
    private val classBytesMap: Map<String, ByteArray>,
    private val vmScope: CoroutineScope,
    private val onFatalError: (String) -> Unit = {}
) {
    val loadedClasses = ConcurrentHashMap<String, ClassFile>()
    lateinit var runtime: MidpRuntime

    @Volatile var isPaused: Boolean = false
    @Volatile var isStopped: Boolean = false

    val missingSymbols = ConcurrentHashMap.newKeySet<String>()

    private val eventChannel = Channel<suspend () -> Unit>(capacity = 256)
    private val repaintSignal = Channel<Unit>(capacity = Channel.CONFLATED)
    private val threadCount = AtomicInteger(0)
    private val maxThreads = 24

    var midletInstance: VmObject? = null

    fun startEventLoop() {
        vmScope.launch {
            try {
                for (task in eventChannel) {
                    if (isStopped) break
                    waitIfPaused()
                    try {
                        task()
                    } catch (_: VmStoppedException) {
                        break
                    } catch (t: Throwable) {
                        reportVmException(t)
                    }
                }
            } catch (_: VmStoppedException) {
            }
        }
        vmScope.launch {
            try {
                for (unit in repaintSignal) {
                    if (isStopped) break
                    waitIfPaused()
                    try {
                        runtime.dispatchRepaint()
                    } catch (_: VmStoppedException) {
                        break
                    } catch (t: Throwable) {
                        reportVmException(t)
                    }
                    delay(16L) // Cap repaint coalescing to ~60Hz max
                }
            } catch (_: VmStoppedException) {
            }
        }
    }

    private fun reportVmException(t: Throwable) {
        val msg = when (t) {
            is VmThrownException -> {
                val obj = t.vmThrowable as? VmObject
                val detail = obj?.fields?.get("detailMessage")?.toString()
                if (detail.isNullOrBlank()) obj?.className ?: "VM Exception" else "${obj.className}: $detail"
            }
            else -> t.message ?: t::class.java.simpleName
        }
        missingSymbols.add(msg)
        if (!runtime.hasDrawnContent) {
            onFatalError(msg)
        }
    }

    fun postVmTask(block: suspend () -> Unit) {
        if (!isStopped) {
            eventChannel.trySend(block)
        }
    }

    fun postRepaint() {
        if (!isStopped) {
            repaintSignal.trySend(Unit)
        }
    }

    fun launchBackground(block: suspend () -> Unit) {
        if (!isStopped) {
            vmScope.launch {
                try {
                    block()
                } catch (_: VmStoppedException) {
                } catch (t: Throwable) {
                    reportVmException(t)
                }
            }
        }
    }

    fun spawnVmThread(runnableObj: VmObject) {
        if (isStopped || threadCount.get() >= maxThreads) return
        threadCount.incrementAndGet()
        vmScope.launch {
            try {
                invokeVirtualIfPresent(runnableObj, "run", "()V", emptyList())
            } catch (_: VmStoppedException) {
            } catch (t: Throwable) {
                reportVmException(t)
            } finally {
                threadCount.decrementAndGet()
            }
        }
    }

    suspend fun cooperativeSleep(ms: Long) {
        var remaining = ms
        while (remaining > 0 && !isStopped) {
            waitIfPaused()
            val slice = remaining.coerceAtMost(25L)
            delay(slice)
            remaining -= slice
        }
        if (isStopped) throw VmStoppedException()
    }

    private suspend fun waitIfPaused() {
        while (isPaused && !isStopped && vmScope.isActive) {
            delay(30L)
        }
        if (isStopped) throw VmStoppedException()
    }

    fun stop() {
        isStopped = true
        eventChannel.close()
        repaintSignal.close()
    }

    suspend fun loadClass(internalName: String): ClassFile? {
        if (internalName.startsWith("[")) return null
        loadedClasses[internalName]?.let { cf ->
            ensureClinit(cf)
            return cf
        }
        val bytes = classBytesMap[internalName] ?: return null
        val cf = ClassFile.parse(bytes)
        val existing = loadedClasses.putIfAbsent(internalName, cf) ?: cf
        ensureClinit(existing)
        return existing
    }

    private suspend fun ensureClinit(cf: ClassFile) {
        if (cf.clinitExecuted) return
        cf.clinitExecuted = true
        for (f in cf.fields) {
            if (f.isStatic) {
                cf.staticFields[f.name] = f.constantValue ?: defaultFieldValue(f.descriptor)
            }
        }
        cf.superClass?.let { loadClass(it) }
        for (iface in cf.interfaces) {
            loadClass(iface)
        }
        val clinit = cf.findMethod("<clinit>", "()V")
        if (clinit != null) {
            executeMethod(cf, clinit, emptyList())
        }
    }

    private suspend fun findStaticFieldOwner(owner: String, fieldName: String): ClassFile? {
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(owner)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (!visited.add(cur)) continue
            val cf = loadClass(cur) ?: continue
            if (cf.staticFields.containsKey(fieldName) || cf.findField(fieldName) != null) {
                return cf
            }
            cf.superClass?.let { queue.add(it) }
            cf.interfaces.forEach { queue.add(it) }
        }
        return loadClass(owner)
    }

    fun isInstanceOf(actualClass: String, targetClass: String): Boolean {
        if (actualClass == targetClass || targetClass == "java/lang/Object") return true
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(actualClass)
        while (queue.isNotEmpty() && visited.size < 64) {
            val cur = queue.removeFirst()
            if (!visited.add(cur)) continue
            if (cur == targetClass) return true
            val cf = loadedClasses[cur]
            if (cf != null) {
                cf.interfaces.forEach { queue.add(it) }
                cf.superClass?.let { queue.add(it) }
            } else {
                builtInSuperClass(cur)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun builtInSuperClass(name: String): String? = when (name) {
        "com/nokia/mid/ui/FullCanvas" -> "javax/microedition/lcdui/Canvas"
        "javax/microedition/lcdui/game/GameCanvas" -> "javax/microedition/lcdui/Canvas"
        "javax/microedition/lcdui/game/Sprite",
        "javax/microedition/lcdui/game/TiledLayer" -> "javax/microedition/lcdui/game/Layer"
        "javax/microedition/lcdui/game/Layer" -> "java/lang/Object"
        "javax/microedition/lcdui/Canvas" -> "javax/microedition/lcdui/Displayable"
        "javax/microedition/lcdui/Form",
        "javax/microedition/lcdui/List",
        "javax/microedition/lcdui/Alert",
        "javax/microedition/lcdui/TextBox" -> "javax/microedition/lcdui/Screen"
        "javax/microedition/lcdui/Screen" -> "javax/microedition/lcdui/Displayable"
        "javax/microedition/lcdui/Displayable" -> "java/lang/Object"
        "javax/microedition/lcdui/StringItem",
        "javax/microedition/lcdui/ImageItem",
        "javax/microedition/lcdui/TextField",
        "javax/microedition/lcdui/Gauge",
        "javax/microedition/lcdui/ChoiceGroup" -> "javax/microedition/lcdui/Item"
        "javax/microedition/lcdui/Item" -> "java/lang/Object"
        "java/io/ByteArrayInputStream",
        "java/io/DataInputStream",
        "java/io/FilterInputStream" -> "java/io/InputStream"
        "java/io/BufferedReader",
        "java/io/InputStreamReader" -> "java/io/Reader"
        "java/io/ByteArrayOutputStream",
        "java/io/DataOutputStream",
        "java/io/PrintStream",
        "java/io/FilterOutputStream" -> "java/io/OutputStream"
        "java/lang/RuntimeException",
        "java/io/IOException",
        "java/io/EOFException",
        "java/lang/InterruptedException",
        "java/lang/ClassNotFoundException" -> "java/lang/Exception"
        "java/lang/NullPointerException",
        "java/lang/IllegalArgumentException",
        "java/lang/IndexOutOfBoundsException",
        "java/lang/ArrayIndexOutOfBoundsException",
        "java/lang/ArithmeticException",
        "java/lang/NumberFormatException",
        "java/lang/SecurityException" -> "java/lang/RuntimeException"
        "java/lang/Exception",
        "java/lang/Error" -> "java/lang/Throwable"
        "java/lang/Throwable" -> "java/lang/Object"
        "javax/microedition/midlet/MIDlet" -> "java/lang/Object"
        // JSR-184 M3G hierarchy
        "javax/microedition/m3g/Object3D",
        "javax/microedition/m3g/Transform",
        "javax/microedition/m3g/Graphics3D",
        "javax/microedition/m3g/Loader",
        "javax/microedition/m3g/RayIntersection" -> "java/lang/Object"
        "javax/microedition/m3g/AnimationController",
        "javax/microedition/m3g/AnimationTrack",
        "javax/microedition/m3g/KeyframeSequence",
        "javax/microedition/m3g/Background",
        "javax/microedition/m3g/Appearance",
        "javax/microedition/m3g/Material",
        "javax/microedition/m3g/PolygonMode",
        "javax/microedition/m3g/CompositingMode",
        "javax/microedition/m3g/Fog",
        "javax/microedition/m3g/Image2D",
        "javax/microedition/m3g/VertexArray",
        "javax/microedition/m3g/VertexBuffer",
        "javax/microedition/m3g/IndexBuffer",
        "javax/microedition/m3g/Transformable" -> "javax/microedition/m3g/Object3D"
        "javax/microedition/m3g/TriangleStripArray" -> "javax/microedition/m3g/IndexBuffer"
        "javax/microedition/m3g/Texture2D",
        "javax/microedition/m3g/Node" -> "javax/microedition/m3g/Transformable"
        "javax/microedition/m3g/Group",
        "javax/microedition/m3g/Camera",
        "javax/microedition/m3g/Light",
        "javax/microedition/m3g/Mesh",
        "javax/microedition/m3g/Sprite3D" -> "javax/microedition/m3g/Node"
        "javax/microedition/m3g/World" -> "javax/microedition/m3g/Group"
        "javax/microedition/m3g/SkinnedMesh" -> "javax/microedition/m3g/Mesh"
        else -> if (name != "java/lang/Object") "java/lang/Object" else null
    }

    suspend fun instantiateAndStartMidlet(mainClass: String): VmObject {
        val cf = loadClass(mainClass) ?: error("Main MIDlet class not found: $mainClass")
        val instance = newObject(mainClass)
        midletInstance = instance
        invokeSpecial(mainClass, "<init>", "()V", instance, emptyList())
        invokeVirtualIfPresent(instance, "startApp", "()V", emptyList())
        return instance
    }

    suspend fun newObject(className: String): VmObject {
        loadClass(className)
        val obj = VmObject(className)
        var cur: String? = className
        var guard = 0
        while (cur != null && guard++ < 32) {
            val cf = loadedClasses[cur]
            if (cf != null) {
                for (f in cf.fields) {
                    if (!f.isStatic && !obj.fields.containsKey(f.name)) {
                        obj.fields[f.name] = defaultFieldValue(f.descriptor)
                    }
                }
                cur = cf.superClass
            } else {
                cur = builtInSuperClass(cur)
            }
        }
        return obj
    }

    private fun defaultFieldValue(desc: String): Any? = when (desc.firstOrNull()) {
        'B', 'C', 'I', 'S', 'Z' -> 0
        'J' -> 0L
        'F' -> 0f
        'D' -> 0.0
        else -> null
    }

    suspend fun invokeVirtualIfPresent(receiver: Any?, name: String, desc: String, args: List<Any?>): Any? {
        val actualClass = when (receiver) {
            is VmObject -> receiver.className
            is String -> "java/lang/String"
            is VmArray -> receiver.elementType
            else -> return null
        }
        return dispatchMethod(actualClass, name, desc, receiver, args, allowMissing = true)
    }

    private suspend fun invokeSpecial(owner: String, name: String, desc: String, receiver: Any?, args: List<Any?>): Any? {
        return dispatchMethod(owner, name, desc, receiver, args, allowMissing = false)
    }

    private suspend fun dispatchMethod(
        startClass: String,
        name: String,
        desc: String,
        receiver: Any?,
        args: List<Any?>,
        allowMissing: Boolean
    ): Any? {
        // Array virtual methods (clone, getClass, toString, equals)
        if (startClass.startsWith("[") || receiver is VmArray) {
            val arr = receiver as? VmArray
            return when (name) {
                "clone" -> arr?.cloneArray()
                "getClass" -> VmObject("java/lang/Class", hashMapOf("name" to (arr?.elementType ?: startClass)))
                "toString" -> arr?.toString() ?: "null"
                "equals" -> if (receiver === args.firstOrNull()) 1 else 0
                "hashCode" -> System.identityHashCode(receiver)
                "notify", "notifyAll" -> Unit
                else -> null
            }
        }

        var cur: String? = startClass
        var guard = 0
        while (cur != null && guard++ < 32) {
            val cf = loadClass(cur)
            if (cf != null) {
                val method = cf.findMethod(name, desc)
                if (method != null && !method.isAbstract) {
                    return if (method.isNative) {
                        val (handled, res) = runtime.invokeNative(cur, name, desc, receiver, args)
                        if (handled) res else null
                    } else {
                        val frameArgs = if (method.isStatic) args else listOf(receiver) + args
                        executeMethod(cf, method, frameArgs)
                    }
                }
                cur = cf.superClass
            } else {
                val (handled, res) = runtime.invokeNative(cur, name, desc, receiver, args)
                if (handled) return res
                cur = builtInSuperClass(cur)
            }
        }
        if (!allowMissing) {
            val (handled, res) = runtime.invokeNative(startClass, name, desc, receiver, args)
            if (handled) return res
            // Record missing non-trivial API calls for diagnostics
            if (!startClass.startsWith("java/lang/")) {
                missingSymbols.add("$startClass.$name$desc")
            }
        }
        return null
    }

    private suspend fun executeMethod(cf: ClassFile, method: MethodInfo, args: List<Any?>): Any? {
        val code = method.code
        if (code.isEmpty()) return null
        val locals = arrayOfNulls<Any?>(maxOf(method.maxLocals, args.size * 2 + 4))
        var slot = 0
        var argIdx = 0
        if (!method.isStatic && argIdx < args.size) {
            locals[slot++] = args[argIdx++]
        }
        for (ptype in DescriptorParser.parameterSlotTypes(method.descriptor)) {
            if (argIdx < args.size) {
                locals[slot] = args[argIdx++]
                slot += if (ptype == 'J' || ptype == 'D') 2 else 1
            }
        }

        val stack = ArrayList<Any?>(method.maxStack.coerceAtLeast(16))
        fun push(v: Any?) { stack.add(v) }
        fun pop(): Any? = if (stack.isNotEmpty()) stack.removeAt(stack.size - 1) else null
        fun peek(): Any? = stack.lastOrNull()

        var pc = 0
        var instructionCounter = 0

        fun readU1(): Int = code[pc++].toInt() and 0xFF
        fun readS1(): Int = code[pc++].toInt()
        fun readU2(): Int {
            val hi = code[pc++].toInt() and 0xFF
            val lo = code[pc++].toInt() and 0xFF
            return (hi shl 8) or lo
        }
        fun readS2(): Int {
            val hi = code[pc++].toInt()
            val lo = code[pc++].toInt() and 0xFF
            return (hi shl 8) or lo
        }
        fun readS4(): Int {
            val b1 = code[pc++].toInt() and 0xFF
            val b2 = code[pc++].toInt() and 0xFF
            val b3 = code[pc++].toInt() and 0xFF
            val b4 = code[pc++].toInt() and 0xFF
            return (b1 shl 24) or (b2 shl 16) or (b3 shl 8) or b4
        }

        fun handleThrowable(opPc: Int, thrown: Any?): Boolean {
            val thrownClass = (thrown as? VmObject)?.className ?: "java/lang/Exception"
            for (ex in method.exceptionTable) {
                if (opPc in ex.startPc until ex.endPc) {
                    if (ex.catchType == null || isInstanceOf(thrownClass, ex.catchType)) {
                        stack.clear()
                        push(thrown)
                        pc = ex.handlerPc
                        return true
                    }
                }
            }
            return false
        }

        while (pc < code.size) {
            if ((++instructionCounter and 0x7FF) == 0) {
                waitIfPaused()
            }
            val opPc = pc
            val op = readU1()
            try {
                when (op) {
                    0x00 -> {} // nop
                    0x01 -> push(null)
                    0x02 -> push(-1)
                    0x03 -> push(0)
                    0x04 -> push(1)
                    0x05 -> push(2)
                    0x06 -> push(3)
                    0x07 -> push(4)
                    0x08 -> push(5)
                    0x09 -> push(0L)
                    0x0A -> push(1L)
                    0x0B -> push(0f)
                    0x0C -> push(1f)
                    0x0D -> push(2f)
                    0x0E -> push(0.0)
                    0x0F -> push(1.0)
                    0x10 -> push(readS1())
                    0x11 -> push(readS2())
                    0x12, 0x13, 0x14 -> {
                        val idx = if (op == 0x12) readU1() else readU2()
                        when (val entry = cf.constantPool[idx]) {
                            is CpEntry.IntegerVal -> push(entry.value)
                            is CpEntry.FloatVal -> push(entry.value)
                            is CpEntry.LongVal -> push(entry.value)
                            is CpEntry.DoubleVal -> push(entry.value)
                            is CpEntry.StringRef -> push(cf.getUtf8(entry.stringIndex))
                            is CpEntry.ClassRef -> push(VmObject("java/lang/Class", hashMapOf("name" to cf.getUtf8(entry.nameIndex))))
                            else -> push(null)
                        }
                    }
                    0x15, 0x16, 0x17, 0x18, 0x19 -> push(locals[readU1()])
                    0x1A, 0x1B, 0x1C, 0x1D -> push(locals[op - 0x1A])
                    0x1E, 0x1F, 0x20, 0x21 -> push(locals[op - 0x1E])
                    0x22, 0x23, 0x24, 0x25 -> push(locals[op - 0x22])
                    0x26, 0x27, 0x28, 0x29 -> push(locals[op - 0x26])
                    0x2A, 0x2B, 0x2C, 0x2D -> push(locals[op - 0x2A])
                    0x2E, 0x2F, 0x30, 0x31, 0x32 -> {
                        val idx = VmArray.toInt(pop())
                        val arr = pop() as? VmArray
                        push(if (arr != null && idx in 0 until arr.size) arr.getAt(idx) else null)
                    }
                    0x33 -> { // baload (signed byte)
                        val idx = VmArray.toInt(pop())
                        val arr = pop() as? VmArray
                        val v = if (arr != null && idx in 0 until arr.size) arr.byteData?.get(idx)?.toInt() ?: 0 else 0
                        push(v)
                    }
                    0x34 -> { // caload (unsigned 16-bit char)
                        val idx = VmArray.toInt(pop())
                        val arr = pop() as? VmArray
                        val v = if (arr != null && idx in 0 until arr.size) (arr.intData?.get(idx) ?: 0) and 0xFFFF else 0
                        push(v)
                    }
                    0x35 -> { // saload (signed 16-bit short)
                        val idx = VmArray.toInt(pop())
                        val arr = pop() as? VmArray
                        val v = if (arr != null && idx in 0 until arr.size) (arr.intData?.get(idx) ?: 0).toShort().toInt() else 0
                        push(v)
                    }
                    0x36, 0x37, 0x38, 0x39, 0x3A -> locals[readU1()] = pop()
                    0x3B, 0x3C, 0x3D, 0x3E -> locals[op - 0x3B] = pop()
                    0x3F, 0x40, 0x41, 0x42 -> locals[op - 0x3F] = pop()
                    0x43, 0x44, 0x45, 0x46 -> locals[op - 0x43] = pop()
                    0x47, 0x48, 0x49, 0x4A -> locals[op - 0x47] = pop()
                    0x4B, 0x4C, 0x4D, 0x4E -> locals[op - 0x4B] = pop()
                    0x4F, 0x50, 0x51, 0x52, 0x53 -> {
                        val v = pop()
                        val idx = VmArray.toInt(pop())
                        val arr = pop() as? VmArray
                        if (arr != null && idx in 0 until arr.size) arr.setAt(idx, v)
                    }
                    0x54 -> { // bastore
                        val v = VmArray.toInt(pop()).toByte()
                        val idx = VmArray.toInt(pop())
                        val arr = pop() as? VmArray
                        if (arr != null && idx in 0 until arr.size) arr.byteData?.set(idx, v)
                    }
                    0x55 -> { // castore
                        val v = VmArray.toInt(pop()) and 0xFFFF
                        val idx = VmArray.toInt(pop())
                        val arr = pop() as? VmArray
                        if (arr != null && idx in 0 until arr.size) arr.intData?.set(idx, v)
                    }
                    0x56 -> { // sastore
                        val v = VmArray.toInt(pop()).toShort().toInt()
                        val idx = VmArray.toInt(pop())
                        val arr = pop() as? VmArray
                        if (arr != null && idx in 0 until arr.size) arr.intData?.set(idx, v)
                    }
                    0x57 -> pop()
                    0x58 -> {
                        val top = pop()
                        if (top !is Long && top !is Double) pop()
                    }
                    0x59 -> push(peek())
                    0x5A -> {
                        val v1 = pop(); val v2 = pop()
                        push(v1); push(v2); push(v1)
                    }
                    0x5B -> {
                        val v1 = pop(); val v2 = pop()
                        if (v2 is Long || v2 is Double) {
                            push(v1); push(v2); push(v1)
                        } else {
                            val v3 = pop()
                            push(v1); push(v3); push(v2); push(v1)
                        }
                    }
                    0x5C -> {
                        val v1 = pop()
                        if (v1 is Long || v1 is Double) {
                            push(v1); push(v1)
                        } else {
                            val v2 = pop()
                            push(v2); push(v1); push(v2); push(v1)
                        }
                    }
                    0x5D -> {
                        val v1 = pop()
                        if (v1 is Long || v1 is Double) {
                            val v2 = pop()
                            push(v1); push(v2); push(v1)
                        } else {
                            val v2 = pop(); val v3 = pop()
                            push(v2); push(v1); push(v3); push(v2); push(v1)
                        }
                    }
                    0x5E -> {
                        val v1 = pop()
                        if (v1 is Long || v1 is Double) {
                            val v2 = pop()
                            if (v2 is Long || v2 is Double) {
                                push(v1); push(v2); push(v1)
                            } else {
                                val v3 = pop()
                                push(v1); push(v3); push(v2); push(v1)
                            }
                        } else {
                            val v2 = pop(); val v3 = pop()
                            if (v3 is Long || v3 is Double) {
                                push(v2); push(v1); push(v3); push(v2); push(v1)
                            } else {
                                val v4 = pop()
                                push(v2); push(v1); push(v4); push(v3); push(v2); push(v1)
                            }
                        }
                    }
                    0x5F -> {
                        val v1 = pop(); val v2 = pop()
                        push(v1); push(v2)
                    }
                    // Arithmetic
                    0x60 -> { val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); push(a + b) }
                    0x61 -> { val b = VmArray.toLong(pop()); val a = VmArray.toLong(pop()); push(a + b) }
                    0x62 -> { val b = VmArray.toFloat(pop()); val a = VmArray.toFloat(pop()); push(a + b) }
                    0x63 -> { val b = VmArray.toDouble(pop()); val a = VmArray.toDouble(pop()); push(a + b) }
                    0x64 -> { val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); push(a - b) }
                    0x65 -> { val b = VmArray.toLong(pop()); val a = VmArray.toLong(pop()); push(a - b) }
                    0x66 -> { val b = VmArray.toFloat(pop()); val a = VmArray.toFloat(pop()); push(a - b) }
                    0x67 -> { val b = VmArray.toDouble(pop()); val a = VmArray.toDouble(pop()); push(a - b) }
                    0x68 -> { val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); push(a * b) }
                    0x69 -> { val b = VmArray.toLong(pop()); val a = VmArray.toLong(pop()); push(a * b) }
                    0x6A -> { val b = VmArray.toFloat(pop()); val a = VmArray.toFloat(pop()); push(a * b) }
                    0x6B -> { val b = VmArray.toDouble(pop()); val a = VmArray.toDouble(pop()); push(a * b) }
                    0x6C -> { val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); push(if (b != 0) a / b else 0) }
                    0x6D -> { val b = VmArray.toLong(pop()); val a = VmArray.toLong(pop()); push(if (b != 0L) a / b else 0L) }
                    0x6E -> { val b = VmArray.toFloat(pop()); val a = VmArray.toFloat(pop()); push(a / b) }
                    0x6F -> { val b = VmArray.toDouble(pop()); val a = VmArray.toDouble(pop()); push(a / b) }
                    0x70 -> { val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); push(if (b != 0) a % b else 0) }
                    0x71 -> { val b = VmArray.toLong(pop()); val a = VmArray.toLong(pop()); push(if (b != 0L) a % b else 0L) }
                    0x72 -> { val b = VmArray.toFloat(pop()); val a = VmArray.toFloat(pop()); push(a % b) }
                    0x73 -> { val b = VmArray.toDouble(pop()); val a = VmArray.toDouble(pop()); push(a % b) }
                    0x74 -> push(-VmArray.toInt(pop()))
                    0x75 -> push(-VmArray.toLong(pop()))
                    0x76 -> push(-VmArray.toFloat(pop()))
                    0x77 -> push(-VmArray.toDouble(pop()))
                    0x78 -> { val s = VmArray.toInt(pop()); val v = VmArray.toInt(pop()); push(v shl (s and 0x1F)) }
                    0x79 -> { val s = VmArray.toInt(pop()); val v = VmArray.toLong(pop()); push(v shl (s and 0x3F)) }
                    0x7A -> { val s = VmArray.toInt(pop()); val v = VmArray.toInt(pop()); push(v shr (s and 0x1F)) }
                    0x7B -> { val s = VmArray.toInt(pop()); val v = VmArray.toLong(pop()); push(v shr (s and 0x3F)) }
                    0x7C -> { val s = VmArray.toInt(pop()); val v = VmArray.toInt(pop()); push(v ushr (s and 0x1F)) }
                    0x7D -> { val s = VmArray.toInt(pop()); val v = VmArray.toLong(pop()); push(v ushr (s and 0x3F)) }
                    0x7E -> { val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); push(a and b) }
                    0x7F -> { val b = VmArray.toLong(pop()); val a = VmArray.toLong(pop()); push(a and b) }
                    0x80 -> { val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); push(a or b) }
                    0x81 -> { val b = VmArray.toLong(pop()); val a = VmArray.toLong(pop()); push(a or b) }
                    0x82 -> { val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); push(a xor b) }
                    0x83 -> { val b = VmArray.toLong(pop()); val a = VmArray.toLong(pop()); push(a xor b) }
                    0x84 -> {
                        val idx = readU1()
                        val delta = readS1()
                        locals[idx] = VmArray.toInt(locals[idx]) + delta
                    }
                    // Conversions
                    0x85 -> push(VmArray.toInt(pop()).toLong())
                    0x86 -> push(VmArray.toInt(pop()).toFloat())
                    0x87 -> push(VmArray.toInt(pop()).toDouble())
                    0x88 -> push(VmArray.toLong(pop()).toInt())
                    0x89 -> push(VmArray.toLong(pop()).toFloat())
                    0x8A -> push(VmArray.toLong(pop()).toDouble())
                    0x8B -> push(VmArray.toFloat(pop()).toInt())
                    0x8C -> push(VmArray.toFloat(pop()).toLong())
                    0x8D -> push(VmArray.toFloat(pop()).toDouble())
                    0x8E -> push(VmArray.toDouble(pop()).toInt())
                    0x8F -> push(VmArray.toDouble(pop()).toLong())
                    0x90 -> push(VmArray.toDouble(pop()).toFloat())
                    0x91 -> push(VmArray.toInt(pop()).toByte().toInt())
                    0x92 -> push(VmArray.toInt(pop()).toChar().code)
                    0x93 -> push(VmArray.toInt(pop()).toShort().toInt())
                    // Comparisons
                    0x94 -> { val b = VmArray.toLong(pop()); val a = VmArray.toLong(pop()); push(a.compareTo(b)) }
                    0x95, 0x96 -> {
                        val b = VmArray.toFloat(pop()); val a = VmArray.toFloat(pop())
                        push(when { a.isNaN() || b.isNaN() -> if (op == 0x96) 1 else -1; a > b -> 1; a < b -> -1; else -> 0 })
                    }
                    0x97, 0x98 -> {
                        val b = VmArray.toDouble(pop()); val a = VmArray.toDouble(pop())
                        push(when { a.isNaN() || b.isNaN() -> if (op == 0x98) 1 else -1; a > b -> 1; a < b -> -1; else -> 0 })
                    }
                    0x99 -> { val off = readS2(); if (VmArray.toInt(pop()) == 0) pc = opPc + off }
                    0x9A -> { val off = readS2(); if (VmArray.toInt(pop()) != 0) pc = opPc + off }
                    0x9B -> { val off = readS2(); if (VmArray.toInt(pop()) < 0) pc = opPc + off }
                    0x9C -> { val off = readS2(); if (VmArray.toInt(pop()) >= 0) pc = opPc + off }
                    0x9D -> { val off = readS2(); if (VmArray.toInt(pop()) > 0) pc = opPc + off }
                    0x9E -> { val off = readS2(); if (VmArray.toInt(pop()) <= 0) pc = opPc + off }
                    0x9F -> { val off = readS2(); val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); if (a == b) pc = opPc + off }
                    0xA0 -> { val off = readS2(); val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); if (a != b) pc = opPc + off }
                    0xA1 -> { val off = readS2(); val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); if (a < b) pc = opPc + off }
                    0xA2 -> { val off = readS2(); val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); if (a >= b) pc = opPc + off }
                    0xA3 -> { val off = readS2(); val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); if (a > b) pc = opPc + off }
                    0xA4 -> { val off = readS2(); val b = VmArray.toInt(pop()); val a = VmArray.toInt(pop()); if (a <= b) pc = opPc + off }
                    0xA5 -> { val off = readS2(); val b = pop(); val a = pop(); if (sameRef(a, b)) pc = opPc + off }
                    0xA6 -> { val off = readS2(); val b = pop(); val a = pop(); if (!sameRef(a, b)) pc = opPc + off }
                    0xA7 -> { val off = readS2(); pc = opPc + off }
                    0xA8 -> { val off = readS2(); push(pc); pc = opPc + off }
                    0xA9 -> { pc = VmArray.toInt(locals[readU1()]) }
                    0xAA -> {
                        val pad = (4 - ((opPc + 1) % 4)) % 4
                        pc += pad
                        val def = readS4()
                        val low = readS4()
                        val high = readS4()
                        val key = VmArray.toInt(pop())
                        val count = high - low + 1
                        var target = opPc + def
                        for (i in 0 until count) {
                            val jumpOff = readS4()
                            if (key == low + i) target = opPc + jumpOff
                        }
                        pc = target
                    }
                    0xAB -> {
                        val pad = (4 - ((opPc + 1) % 4)) % 4
                        pc += pad
                        val def = readS4()
                        val npairs = readS4()
                        val key = VmArray.toInt(pop())
                        var target = opPc + def
                        for (i in 0 until npairs) {
                            val match = readS4()
                            val jumpOff = readS4()
                            if (match == key) target = opPc + jumpOff
                        }
                        pc = target
                    }
                    0xAC, 0xAD, 0xAE, 0xAF, 0xB0 -> return pop()
                    0xB1 -> return null
                    // Fields
                    0xB2 -> {
                        val (owner, fname, fdesc) = cf.getMemberRef(readU2())
                        val targetCf = findStaticFieldOwner(owner, fname)
                        val resolved = targetCf?.staticFields?.get(fname)
                            ?: runtime.resolveBuiltInStaticField(owner, fname)
                            ?: defaultFieldValue(fdesc)
                        push(resolved)
                    }
                    0xB3 -> {
                        val (owner, fname, _) = cf.getMemberRef(readU2())
                        val v = pop()
                        val targetCf = findStaticFieldOwner(owner, fname)
                        targetCf?.staticFields?.set(fname, v)
                    }
                    0xB4 -> {
                        val (_, fname, fdesc) = cf.getMemberRef(readU2())
                        val obj = pop() as? VmObject
                        push(obj?.fields?.get(fname) ?: defaultFieldValue(fdesc))
                    }
                    0xB5 -> {
                        val (_, fname, _) = cf.getMemberRef(readU2())
                        val v = pop()
                        val obj = pop() as? VmObject
                        obj?.fields?.set(fname, v)
                    }
                    // Invocations
                    0xB6, 0xB7, 0xB8, 0xB9 -> {
                        val (owner, mname, mdesc) = cf.getMemberRef(readU2())
                        if (op == 0xB9) {
                            readU1()
                            readU1()
                        }
                        val argCount = DescriptorParser.parameterCount(mdesc)
                        val callArgs = ArrayList<Any?>(argCount)
                        repeat(argCount) { callArgs.add(null) }
                        for (i in argCount - 1 downTo 0) {
                            callArgs[i] = pop()
                        }
                        val receiver = if (op == 0xB8) null else pop()
                        val res = when (op) {
                            0xB8 -> dispatchMethod(owner, mname, mdesc, null, callArgs, allowMissing = false)
                            0xB7 -> invokeSpecial(owner, mname, mdesc, receiver, callArgs)
                            else -> {
                                val runtimeClass = when (receiver) {
                                    is VmObject -> receiver.className
                                    is String -> "java/lang/String"
                                    is VmArray -> receiver.elementType
                                    else -> owner
                                }
                                dispatchMethod(runtimeClass, mname, mdesc, receiver, callArgs, allowMissing = false)
                            }
                        }
                        if (DescriptorParser.returnType(mdesc) != 'V') {
                            push(res)
                        }
                    }
                    0xBB -> {
                        val cname = cf.getClassName(readU2())
                        val obj = newObject(cname)
                        push(obj)
                    }
                    0xBC -> {
                        val atype = readU1()
                        val count = VmArray.toInt(pop()).coerceAtLeast(0)
                        push(VmArray.primitive(atype, count))
                    }
                    0xBD -> {
                        val type = cf.getClassName(readU2())
                        val count = VmArray.toInt(pop()).coerceAtLeast(0)
                        push(VmArray.references(type, count))
                    }
                    0xBE -> {
                        val arr = pop() as? VmArray
                        push(arr?.size ?: 0)
                    }
                    0xBF -> {
                        val thrown = pop()
                        if (!handleThrowable(opPc, thrown)) {
                            throw VmThrownException(thrown)
                        }
                    }
                    0xC0 -> {
                        readU2() // checkcast pass-through
                    }
                    0xC1 -> {
                        val target = cf.getClassName(readU2())
                        val obj = pop()
                        val result = when (obj) {
                            null -> 0
                            is VmObject -> if (isInstanceOf(obj.className, target)) 1 else 0
                            is String -> if (target == "java/lang/String" || target == "java/lang/Object" || target == "java/lang/CharSequence") 1 else 0
                            is VmArray -> if (target == "java/lang/Object" || target.startsWith("[")) 1 else 0
                            else -> 0
                        }
                        push(result)
                    }
                    0xC2, 0xC3 -> pop()
                    0xC4 -> {
                        val subOp = readU1()
                        val idx = readU2()
                        when (subOp) {
                            0x15, 0x16, 0x17, 0x18, 0x19 -> push(locals[idx])
                            0x36, 0x37, 0x38, 0x39, 0x3A -> locals[idx] = pop()
                            0x84 -> {
                                val delta = readS2()
                                locals[idx] = VmArray.toInt(locals[idx]) + delta
                            }
                            0xA9 -> pc = VmArray.toInt(locals[idx])
                        }
                    }
                    0xC5 -> {
                        val type = cf.getClassName(readU2())
                        val dims = readU1()
                        val sizes = IntArray(dims)
                        for (i in dims - 1 downTo 0) sizes[i] = VmArray.toInt(pop()).coerceAtLeast(0)
                        push(allocateMultiArray(type, sizes, 0))
                    }
                    0xC6 -> { val off = readS2(); if (pop() == null) pc = opPc + off }
                    0xC7 -> { val off = readS2(); if (pop() != null) pc = opPc + off }
                    0xC8 -> { val off = readS4(); pc = opPc + off }
                    0xC9 -> { val off = readS4(); push(pc); pc = opPc + off }
                    else -> {
                        missingSymbols.add("Opcode 0x${op.toString(16)} in ${cf.thisClass}.${method.name}")
                    }
                }
            } catch (ex: VmThrownException) {
                if (!handleThrowable(opPc, ex.vmThrowable)) throw ex
            }
        }
        return null
    }

    private fun sameRef(a: Any?, b: Any?): Boolean {
        if (a === b) return true
        if (a is String && b is VmObject && b.className == "java/lang/String") return a === b.nativeObj
        if (b is String && a is VmObject && a.className == "java/lang/String") return b === a.nativeObj
        return false
    }

    private fun allocateMultiArray(type: String, sizes: IntArray, dim: Int): VmArray {
        val len = sizes[dim]
        if (dim == sizes.lastIndex) {
            val base = type.trimStart('[')
            return when (base) {
                "I" -> VmArray("I", len, intData = IntArray(len))
                "S" -> VmArray("S", len, intData = IntArray(len))
                "C" -> VmArray("C", len, intData = IntArray(len))
                "B", "Z" -> VmArray("B", len, byteData = ByteArray(len))
                "J" -> VmArray("J", len, longData = LongArray(len))
                "F" -> VmArray("F", len, floatData = FloatArray(len))
                "D" -> VmArray("D", len, doubleData = DoubleArray(len))
                else -> VmArray.references(base, len)
            }
        }
        val arr = VmArray.references(type, len)
        for (i in 0 until len) {
            arr.setAt(i, allocateMultiArray(type, sizes, dim + 1))
        }
        return arr
    }

    fun exportSaveState(): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { dos ->
            val rmsAll = runtime.rmsManager.exportAll()
            dos.writeInt(rmsAll.size)
            for ((storeName, recs) in rmsAll) {
                dos.writeUTF(storeName)
                dos.writeInt(recs.size)
                for ((id, data) in recs) {
                    dos.writeInt(id)
                    dos.writeInt(data.size)
                    dos.write(data)
                }
            }
            val primStatics = mutableListOf<Triple<String, String, Any?>>()
            for ((cname, cf) in loadedClasses) {
                for ((fname, fval) in cf.staticFields) {
                    if (fval is Int || fval is Long || fval is Float || fval is Double || fval is String) {
                        primStatics.add(Triple(cname, fname, fval))
                    }
                }
            }
            dos.writeInt(primStatics.size)
            for ((cname, fname, fval) in primStatics) {
                dos.writeUTF(cname)
                dos.writeUTF(fname)
                writePrimitive(dos, fval)
            }
            val midletPrims = collectPrimitiveFields(midletInstance)
            dos.writeInt(midletPrims.size)
            for ((fname, fval) in midletPrims) {
                dos.writeUTF(fname)
                writePrimitive(dos, fval)
            }
            val dispPrims = collectPrimitiveFields(runtime.currentDisplayable)
            dos.writeInt(dispPrims.size)
            for ((fname, fval) in dispPrims) {
                dos.writeUTF(fname)
                writePrimitive(dos, fval)
            }
        }
        return baos.toByteArray()
    }

    fun importSaveState(bytes: ByteArray) {
        DataInputStream(ByteArrayInputStream(bytes)).use { dis ->
            val rmsCount = dis.readInt()
            val rmsMap = linkedMapOf<String, Map<Int, ByteArray>>()
            repeat(rmsCount) {
                val storeName = dis.readUTF()
                val recCount = dis.readInt()
                val recs = linkedMapOf<Int, ByteArray>()
                repeat(recCount) {
                    val id = dis.readInt()
                    val len = dis.readInt()
                    val data = ByteArray(len)
                    dis.readFully(data)
                    recs[id] = data
                }
                rmsMap[storeName] = recs
            }
            runtime.rmsManager.importAll(rmsMap)

            val staticCount = dis.readInt()
            repeat(staticCount) {
                val cname = dis.readUTF()
                val fname = dis.readUTF()
                val fval = readPrimitive(dis)
                loadedClasses[cname]?.staticFields?.set(fname, fval)
            }

            val midletCount = dis.readInt()
            repeat(midletCount) {
                val fname = dis.readUTF()
                val fval = readPrimitive(dis)
                midletInstance?.fields?.set(fname, fval)
            }

            val dispCount = dis.readInt()
            repeat(dispCount) {
                val fname = dis.readUTF()
                val fval = readPrimitive(dis)
                runtime.currentDisplayable?.fields?.set(fname, fval)
            }
        }
        postRepaint()
    }

    private fun collectPrimitiveFields(obj: VmObject?): List<Pair<String, Any?>> {
        if (obj == null) return emptyList()
        return obj.fields.entries.filter {
            val v = it.value
            v is Int || v is Long || v is Float || v is Double || v is String
        }.map { it.key to it.value }
    }

    private fun writePrimitive(dos: DataOutputStream, v: Any?) {
        when (v) {
            is Int -> { dos.writeByte(1); dos.writeInt(v) }
            is Long -> { dos.writeByte(2); dos.writeLong(v) }
            is Float -> { dos.writeByte(3); dos.writeFloat(v) }
            is Double -> { dos.writeByte(4); dos.writeDouble(v) }
            is String -> { dos.writeByte(5); dos.writeUTF(v) }
            else -> dos.writeByte(0)
        }
    }

    private fun readPrimitive(dis: DataInputStream): Any? = when (dis.readByte().toInt()) {
        1 -> dis.readInt()
        2 -> dis.readLong()
        3 -> dis.readFloat()
        4 -> dis.readDouble()
        5 -> dis.readUTF()
        else -> null
    }
}

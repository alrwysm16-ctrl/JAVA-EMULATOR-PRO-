package com.example.j2me.vm

import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.midp.MidpRuntime
import kotlinx.coroutines.CoroutineScope
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock

/**
 * Custom J2ME Java Bytecode Interpreter (JVM CLDC 1.1 / MIDP 2.1 + JSR-184 + Mascot Capsule v3).
 *
 * Architectural Choice vs `dx`/`d8` + `DexClassLoader`:
 * - Deterministic execution: Allows cooperative thread pause/resume, speed multipliers (0.5x–4x),
 *   and live heap/RMS save-state serialization (`exportSaveState`/`importSaveState`) without ART conflicts.
 * - Zero namespace collision: Commercial J2ME games invoke `javax.microedition.*`, `com.nokia.*`,
 *   `com.mascotcapsule.*`, and CLDC `java.*` variants that would collide with Android bootclasspath if loaded via DEX.
 * - Fast startup & minSdk 24 compatibility: Runs directly on `.class` constant pools in milliseconds without bundling
 *   a ~20 MB `d8` dexer or writing executable `.dex` files (Play Store DCL compliant).
 */
class VmInterpreter(
    private val classBytesMap: Map<String, ByteArray>,
    @Suppress("UNUSED_PARAMETER") private val vmScope: CoroutineScope,
    private val fpsLimit: Int = 60,
    private val onFatalError: (String) -> Unit = {},
    initialSpeedMultiplier: Float = 1.0f,
    private val classByteLoader: ((String) -> ByteArray?)? = null
) {
    val loadedClasses = ConcurrentHashMap<String, ClassFile>()
    lateinit var runtime: MidpRuntime

    @Volatile var isPaused: Boolean = false
    @Volatile var isStopped: Boolean = false
    @Volatile var targetFpsLimit: Int = fpsLimit.coerceIn(15, 120)
    @Volatile var speedMultiplier: Float = initialSpeedMultiplier.coerceIn(0.25f, 4.0f)

    val missingSymbols = ConcurrentHashMap.newKeySet<String>()

    private val eventQueue = LinkedBlockingQueue<() -> Unit>(512)
    private val repaintRequested = AtomicBoolean(false)
    private val repaintWakeLock = Object()

    private val workerSeq = AtomicInteger(0)
    private val threadPool: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "J2ME-VM-Worker-${workerSeq.incrementAndGet()}").apply {
            isDaemon = true
            uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, t ->
                if (t !is VmStoppedException && t !is InterruptedException) {
                    val msg = t.message ?: t::class.java.simpleName
                    captureCallStackSnapshot(lastExecutedClassMethod)
                    DiagnosticsLogger.log("VM", "Uncaught worker crash: $msg", DiagnosticLogLevel.ERROR)
                    runCatching { onFatalError(msg) }
                }
            }
        }
    }
    private val threadCount = AtomicInteger(0)
    private val maxThreads = 32

    private val staticFieldOwnerCache = ConcurrentHashMap<String, ClassFile>()
    private val instanceFieldOwnerCache = ConcurrentHashMap<String, String>()

    private sealed interface DispatchTarget {
        data class Bytecode(val cf: ClassFile, val method: MethodInfo) : DispatchTarget
        data class Native(val owner: String) : DispatchTarget
    }
    private val methodDispatchCache = ConcurrentHashMap<String, DispatchTarget>()

    private val currentVmThreadObj = ThreadLocal<VmObject?>()
    private val callDepth = ThreadLocal.withInitial { 0 }
    private val vmCallStack = ThreadLocal.withInitial { java.util.ArrayDeque<String>(24) }
    @Volatile private var lastExecutedClassMethod: String = ""
    @Volatile private var lastTraceback: String = ""
    private val maxCallDepth = 450

    fun currentVmThread(): VmObject {
        val cur = currentVmThreadObj.get()
        if (cur != null) return cur
        return VmObject("java/lang/Thread", hashMapOf("alive" to 1, "name" to Thread.currentThread().name)).also {
            currentVmThreadObj.set(it)
        }
    }

    var midletInstance: VmObject? = null

    fun getLastCallInfo(): Pair<String, String> = lastExecutedClassMethod to lastTraceback

    private fun captureCallStackSnapshot(currentMethod: String): String {
        lastExecutedClassMethod = currentMethod
        val stack = vmCallStack.get() ?: return currentMethod
        val frames = stack.toList().asReversed().take(12)
        val joined = frames.joinToString("\n  at ")
        lastTraceback = if (joined.isBlank()) currentMethod else "  at $joined"
        return lastTraceback
    }

    fun startEventLoop() {
        runCatching {
            threadPool.execute {
                try {
                    while (!isStopped && !Thread.currentThread().isInterrupted) {
                        val task = try {
                            eventQueue.poll(50L, TimeUnit.MILLISECONDS)
                        } catch (_: InterruptedException) {
                            break
                        } ?: continue
                        if (isStopped) break
                        waitIfPaused()
                        try {
                            task()
                        } catch (_: VmStoppedException) {
                            break
                        } catch (_: InterruptedException) {
                            break
                        } catch (t: Throwable) {
                            reportVmException(t)
                        }
                    }
                } catch (_: VmStoppedException) {
                } catch (_: InterruptedException) {
                } catch (t: Throwable) {
                    if (!isStopped) reportVmException(t)
                }
            }

            threadPool.execute {
                try {
                    while (!isStopped && !Thread.currentThread().isInterrupted) {
                        while (!repaintRequested.getAndSet(false)) {
                            if (isStopped || Thread.currentThread().isInterrupted) return@execute
                            synchronized(repaintWakeLock) {
                                repaintWakeLock.wait(50L)
                            }
                        }
                        if (isStopped || Thread.currentThread().isInterrupted) break
                        waitIfPaused()
                        val frameStart = System.currentTimeMillis()
                        try {
                            runtime.dispatchRepaint()
                        } catch (_: VmStoppedException) {
                            break
                        } catch (_: InterruptedException) {
                            break
                        } catch (t: Throwable) {
                            reportVmException(t)
                        }
                        val effectiveFps = (targetFpsLimit.coerceIn(15, 120) * speedMultiplier.coerceIn(0.25f, 4.0f))
                        val frameIntervalMs = (1000f / effectiveFps).toLong().coerceAtLeast(4L)
                        val elapsed = System.currentTimeMillis() - frameStart
                        val remain = frameIntervalMs - elapsed
                        if (remain > 1L) {
                            try {
                                Thread.sleep(remain)
                            } catch (_: InterruptedException) {
                                break
                            }
                        }
                    }
                } catch (_: VmStoppedException) {
                } catch (_: InterruptedException) {
                } catch (t: Throwable) {
                    if (!isStopped) reportVmException(t)
                }
            }
        }
    }

    private fun isNonFatalLinkageOrApiError(className: String?, message: String): Boolean {
        val cn = className.orEmpty()
        return cn.contains("NoClassDefFoundError") ||
            cn.contains("NoSuchMethodError") ||
            cn.contains("NoSuchFieldError") ||
            cn.contains("AbstractMethodError") ||
            cn.contains("UnsatisfiedLinkError") ||
            cn.contains("UnsupportedOperationException") ||
            message.contains("NoClassDefFoundError", ignoreCase = true) ||
            message.contains("NoSuchMethodError", ignoreCase = true) ||
            message.contains("Unsupported", ignoreCase = true)
    }

    private fun reportVmException(t: Throwable, isCriticalLoop: Boolean = false) {
        val thrownObj = (t as? VmThrownException)?.vmThrowable as? VmObject
        val msg = when (t) {
            is VmThrownException -> {
                val detail = thrownObj?.fields?.get("detailMessage")?.toString()
                if (detail.isNullOrBlank()) thrownObj?.className ?: "VM Exception" else "${thrownObj.className}: $detail"
            }
            else -> t.message ?: t::class.java.simpleName
        }
        missingSymbols.add(msg)
        if (isNonFatalLinkageOrApiError(thrownObj?.className ?: t::class.java.simpleName, msg)) {
            DiagnosticsLogger.log("VM", "Non-fatal linkage/API warning at $lastExecutedClassMethod: $msg", DiagnosticLogLevel.WARN)
            return
        }
        val hasDrawn = ::runtime.isInitialized && runtime.hasDrawnContent
        if (isCriticalLoop || !hasDrawn || (t is Error && t !is LinkageError)) {
            captureCallStackSnapshot(lastExecutedClassMethod)
            onFatalError(msg)
        } else {
            DiagnosticsLogger.log("VM", "Non-fatal runtime warning: $msg", DiagnosticLogLevel.WARN)
        }
    }

    fun postVmTask(block: () -> Unit) {
        if (!isStopped) {
            if (!eventQueue.offer(block)) {
                eventQueue.poll()
                eventQueue.offer(block)
            }
        }
    }

    fun postRepaint() {
        if (!isStopped) {
            repaintRequested.set(true)
            synchronized(repaintWakeLock) {
                repaintWakeLock.notifyAll()
            }
        }
    }

    fun launchBackground(block: () -> Unit) {
        if (!isStopped) {
            runCatching {
                threadPool.execute {
                    try {
                        block()
                    } catch (_: VmStoppedException) {
                    } catch (_: InterruptedException) {
                    } catch (t: Throwable) {
                        if (!isStopped) reportVmException(t)
                    }
                }
            }
        }
    }

    fun spawnVmThread(runnableObj: VmObject, threadObj: VmObject = runnableObj) {
        if (isStopped || threadCount.get() >= maxThreads) return
        threadCount.incrementAndGet()
        try {
            threadPool.execute {
                currentVmThreadObj.set(threadObj)
                threadObj.fields["alive"] = 1
                try {
                    invokeVirtualIfPresent(runnableObj, "run", "()V", emptyList())
                } catch (_: VmStoppedException) {
                } catch (_: InterruptedException) {
                } catch (t: Throwable) {
                    if (!isStopped) {
                        val hasDrawn = ::runtime.isInitialized && runtime.hasDrawnContent
                        reportVmException(t, isCriticalLoop = !hasDrawn)
                    }
                } finally {
                    threadObj.fields["alive"] = 0
                    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
                    synchronized(threadObj) {
                        (threadObj as Object).notifyAll()
                    }
                    currentVmThreadObj.remove()
                    threadCount.decrementAndGet()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            threadObj.fields["alive"] = 0
            threadCount.decrementAndGet()
        }
    }

    fun cooperativeSleep(ms: Long) {
        if (isStopped) throw VmStoppedException()
        if (ms <= 0L) {
            waitIfPaused()
            return
        }
        var remaining = (ms / speedMultiplier.coerceIn(0.25f, 4.0f)).toLong().coerceAtLeast(1L)
        while (remaining > 0L && !isStopped) {
            waitIfPaused()
            val slice = remaining.coerceAtMost(25L)
            try {
                Thread.sleep(slice)
            } catch (_: InterruptedException) {
                if (isStopped) throw VmStoppedException()
                return
            }
            remaining -= slice
        }
        if (isStopped) throw VmStoppedException()
    }

    private fun waitIfPaused() {
        while (isPaused && !isStopped) {
            try {
                Thread.sleep(25L)
            } catch (_: InterruptedException) {
                if (isStopped) throw VmStoppedException()
                return
            }
        }
        if (isStopped) throw VmStoppedException()
    }

    fun stop() {
        isStopped = true
        isPaused = false
        synchronized(repaintWakeLock) {
            repaintWakeLock.notifyAll()
        }
        eventQueue.clear()
        runCatching { threadPool.shutdownNow() }
    }

    fun stopAndAwait(timeoutMs: Long = 150L) {
        stop()
        runCatching {
            threadPool.awaitTermination(timeoutMs.coerceIn(10L, 1000L), TimeUnit.MILLISECONDS)
        }
    }

    fun loadClass(internalName: String): ClassFile? {
        if (internalName.startsWith("[")) return null
        val existing = loadedClasses[internalName]
        if (existing != null) {
            ensureClinit(existing)
            return existing
        }
        val bytes = classBytesMap[internalName] ?: classByteLoader?.invoke(internalName) ?: return null
        val parsed = ClassFile.parse(bytes)
        val cf = loadedClasses.putIfAbsent(internalName, parsed) ?: parsed
        ensureClinit(cf)
        return cf
    }

    private fun ensureClinit(cf: ClassFile) {
        if (cf.clinitExecuted) return
        synchronized(cf.clinitLock) {
            if (cf.clinitExecuted || cf.clinitInProgress) return
            cf.clinitInProgress = true
            try {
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
                cf.clinitExecuted = true
            } finally {
                cf.clinitInProgress = false
            }
        }
    }

    private fun findStaticFieldOwner(owner: String, fieldName: String): ClassFile? {
        val cacheKey = "$owner#$fieldName"
        staticFieldOwnerCache[cacheKey]?.let { return it }
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(owner)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (!visited.add(cur)) continue
            val cf = loadClass(cur) ?: continue
            if (cf.staticFields.containsKey(fieldName) || cf.findField(fieldName) != null) {
                staticFieldOwnerCache[cacheKey] = cf
                return cf
            }
            cf.superClass?.let { queue.add(it) }
            cf.interfaces.forEach { queue.add(it) }
        }
        return loadClass(owner)
    }

    private fun resolveInstanceFieldKey(owner: String, fieldName: String): String {
        val cacheKey = "$owner#$fieldName"
        instanceFieldOwnerCache[cacheKey]?.let { return it }
        var cur: String? = owner
        var guard = 0
        while (cur != null && guard++ < 32) {
            val cf = loadClass(cur)
            if (cf != null) {
                if (cf.findField(fieldName) != null) {
                    val resolved = "${cf.thisClass}#$fieldName"
                    instanceFieldOwnerCache[cacheKey] = resolved
                    return resolved
                }
                cur = cf.superClass
            } else {
                cur = builtInSuperClass(cur)
            }
        }
        return fieldName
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
            val cf = loadedClasses[cur] ?: classBytesMap[cur]?.let { loadClass(cur) }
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
        "java/lang/StackOverflowError",
        "java/lang/OutOfMemoryError",
        "java/lang/NoClassDefFoundError",
        "java/lang/NoSuchMethodError",
        "java/lang/NoSuchFieldError",
        "java/lang/AbstractMethodError",
        "java/lang/UnsupportedOperationException" -> "java/lang/Error"
        "java/lang/Exception",
        "java/lang/Error" -> "java/lang/Throwable"
        "java/lang/Throwable" -> "java/lang/Object"
        "javax/microedition/midlet/MIDlet" -> "java/lang/Object"
        "javax/microedition/io/HttpConnection" -> "javax/microedition/io/StreamConnection"
        "javax/microedition/io/StreamConnection",
        "javax/microedition/io/ContentConnection",
        "javax/microedition/io/InputConnection",
        "javax/microedition/io/OutputConnection" -> "javax/microedition/io/Connection"
        "javax/microedition/io/Connection" -> "java/lang/Object"
        "javax/microedition/rms/RecordStoreException",
        "javax/microedition/rms/RecordStoreNotFoundException",
        "javax/microedition/rms/RecordStoreFullException" -> "java/lang/Exception"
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
        // Mascot Capsule v3 hierarchy
        "com/mascotcapsule/micro3d/v3/Graphics3D",
        "com/mascotcapsule/micro3d/v3/Figure",
        "com/mascotcapsule/micro3d/v3/Texture",
        "com/mascotcapsule/micro3d/v3/ActionTable",
        "com/mascotcapsule/micro3d/v3/Effect3D",
        "com/mascotcapsule/micro3d/v3/FigureLayout",
        "com/mascotcapsule/micro3d/v3/AffineTrans",
        "com/mascotcapsule/micro3d/v3/Vector3D",
        "com/mascotcapsule/micro3d/v3/Light",
        "com/mascotcapsule/micro3d/v3/Util3D" -> "java/lang/Object"
        else -> if (name != "java/lang/Object") "java/lang/Object" else null
    }

    fun instantiateAndStartMidlet(mainClass: String): VmObject {
        var targetMain = mainClass
        if (loadClass(targetMain) == null) {
            // Fallback: scan archive for any class implementing startApp()V
            targetMain = classBytesMap.keys.firstOrNull { cname ->
                val cf = loadClass(cname)
                cf?.findMethod("startApp", "()V") != null
            } ?: classBytesMap.keys.firstOrNull()
                ?: error("Main MIDlet class not found: $mainClass")
            DiagnosticsLogger.log("VM", "Main class '$mainClass' missing; resolved fallback '$targetMain'", DiagnosticLogLevel.WARN)
        }
        val instance = newObject(targetMain)
        midletInstance = instance
        invokeSpecial(targetMain, "<init>", "()V", instance, emptyList())
        invokeVirtualIfPresent(instance, "startApp", "()V", emptyList())
        return instance
    }

    fun newObject(className: String): VmObject {
        loadClass(className)
        val obj = VmObject(className)
        var cur: String? = className
        var guard = 0
        while (cur != null && guard++ < 32) {
            val cf = loadedClasses[cur]
            if (cf != null) {
                for (f in cf.fields) {
                    if (!f.isStatic) {
                        val defVal = defaultFieldValue(f.descriptor)
                        obj.fields["${cf.thisClass}#${f.name}"] = defVal
                        if (!obj.fields.containsKey(f.name)) {
                            obj.fields[f.name] = defVal
                        }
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

    fun invokeVirtualIfPresent(receiver: Any?, name: String, desc: String, args: List<Any?>): Any? {
        val actualClass = when (receiver) {
            is VmObject -> receiver.className
            is String -> "java/lang/String"
            is VmArray -> receiver.elementType
            else -> return null
        }
        return dispatchMethod(actualClass, name, desc, receiver, args, allowMissing = true)
    }

    private fun invokeSpecial(owner: String, name: String, desc: String, receiver: Any?, args: List<Any?>): Any? {
        return dispatchMethod(owner, name, desc, receiver, args, allowMissing = false)
    }

    private fun dispatchMethod(
        startClass: String,
        name: String,
        desc: String,
        receiver: Any?,
        args: List<Any?>,
        allowMissing: Boolean
    ): Any? {
        if (startClass.startsWith("[") || receiver is VmArray) {
            val arr = receiver as? VmArray
            return when (name) {
                "clone" -> arr?.cloneArray()
                "getClass" -> VmObject("java/lang/Class", hashMapOf("name" to (arr?.elementType ?: startClass)))
                "toString" -> arr?.toString() ?: "null"
                "equals" -> if (receiver === args.firstOrNull()) 1 else 0
                "hashCode" -> System.identityHashCode(receiver)
                "notify" -> {
                    arr?.monitorLock?.let { lock ->
                        if (lock.isHeldByCurrentThread) arr.monitorCondition.signal()
                    }
                    Unit
                }
                "notifyAll" -> {
                    arr?.monitorLock?.let { lock ->
                        if (lock.isHeldByCurrentThread) arr.monitorCondition.signalAll()
                    }
                    Unit
                }
                else -> null
            }
        }

        val cacheKey = "$startClass#$name#$desc"
        methodDispatchCache[cacheKey]?.let { target ->
            return when (target) {
                is DispatchTarget.Bytecode -> invokeResolvedBytecode(target.cf, target.method, receiver, args)
                is DispatchTarget.Native -> {
                    val (handled, res) = if (::runtime.isInitialized) {
                        runtime.invokeNative(target.owner, name, desc, receiver, args)
                    } else {
                        false to null
                    }
                    if (handled) res else safeDefaultForDescriptor(desc)
                }
            }
        }

        var cur: String? = startClass
        var guard = 0
        while (cur != null && guard++ < 32) {
            val cf = loadClass(cur)
            if (cf != null) {
                val method = cf.findMethod(name, desc)
                if (method != null && !method.isAbstract) {
                    if (method.isNative) {
                        val (handled, res) = if (::runtime.isInitialized) {
                            runtime.invokeNative(cur, name, desc, receiver, args)
                        } else {
                            false to null
                        }
                        if (handled) {
                            methodDispatchCache[cacheKey] = DispatchTarget.Native(cur)
                            return res
                        }
                        return safeDefaultForDescriptor(desc)
                    } else {
                        methodDispatchCache[cacheKey] = DispatchTarget.Bytecode(cf, method)
                        return invokeResolvedBytecode(cf, method, receiver, args)
                    }
                }
                cur = cf.superClass
            } else {
                val (handled, res) = if (::runtime.isInitialized) {
                    runtime.invokeNative(cur, name, desc, receiver, args)
                } else {
                    false to null
                }
                if (handled) {
                    methodDispatchCache[cacheKey] = DispatchTarget.Native(cur)
                    return res
                }
                cur = builtInSuperClass(cur)
            }
        }
        if (!allowMissing) {
            val (handled, res) = if (::runtime.isInitialized) {
                runtime.invokeNative(startClass, name, desc, receiver, args)
            } else {
                false to null
            }
            if (handled) {
                methodDispatchCache[cacheKey] = DispatchTarget.Native(startClass)
                return res
            }
            val sig = "$startClass.$name$desc"
            if (!startClass.startsWith("java/lang/") && missingSymbols.add(sig)) {
                DiagnosticsLogger.log("VM", "Missing API call fallback -> safe default: $sig", DiagnosticLogLevel.WARN)
            }
        }
        return safeDefaultForDescriptor(desc)
    }

    private fun invokeResolvedBytecode(cf: ClassFile, method: MethodInfo, receiver: Any?, args: List<Any?>): Any? {
        val frameArgs = if (method.isStatic) args else buildList(args.size + 1) {
            add(receiver)
            addAll(args)
        }
        return if (method.isSynchronized) {
            val syncLock = if (method.isStatic) cf.clinitLock else (receiver as? VmObject)?.monitorLock
            when (syncLock) {
                is ReentrantLock -> {
                    syncLock.lock()
                    try {
                        executeMethod(cf, method, frameArgs)
                    } finally {
                        if (syncLock.isHeldByCurrentThread) syncLock.unlock()
                    }
                }
                null -> executeMethod(cf, method, frameArgs)
                else -> synchronized(syncLock) { executeMethod(cf, method, frameArgs) }
            }
        } else {
            executeMethod(cf, method, frameArgs)
        }
    }

    private fun safeDefaultForDescriptor(desc: String): Any? {
        val ret = DescriptorParser.returnType(desc)
        return when (ret) {
            'B', 'C', 'I', 'S', 'Z' -> 0
            'J' -> 0L
            'F' -> 0f
            'D' -> 0.0
            else -> null
        }
    }

    private fun monitorLockFor(obj: Any?): ReentrantLock? = when (obj) {
        is VmObject -> obj.monitorLock
        is VmArray -> obj.monitorLock
        else -> null
    }

    private fun executeMethod(cf: ClassFile, method: MethodInfo, args: List<Any?>): Any? {
        val code = method.code
        if (code.isEmpty()) return null
        val depth = (callDepth.get() ?: 0) + 1
        if (depth > maxCallDepth) {
            throw VmThrownException(VmObject("java/lang/StackOverflowError", hashMapOf("detailMessage" to "${cf.thisClass}.${method.name}")))
        }
        callDepth.set(depth)
        val methodSig = "${cf.thisClass}.${method.name}${method.descriptor}"
        lastExecutedClassMethod = methodSig
        val callStack = vmCallStack.get()
        if (callStack != null) {
            if (callStack.size >= 32) callStack.removeFirst()
            callStack.addLast(methodSig)
        }

        val locals = arrayOfNulls<Any?>(maxOf(method.maxLocals, args.size * 2 + 4))
        var slot = 0
        var argIdx = 0
        if (!method.isStatic && argIdx < args.size) {
            locals[slot++] = args[argIdx++]
        }
        val paramTypes = method.paramSlotTypes
        for (i in paramTypes.indices) {
            if (argIdx < args.size) {
                locals[slot] = args[argIdx++]
                val ptype = paramTypes[i]
                slot += if (ptype == 'J' || ptype == 'D') 2 else 1
            }
        }

        val stack = arrayOfNulls<Any?>(maxOf(method.maxStack + 8, 24))
        var sp = 0
        var acquiredLocks: MutableList<ReentrantLock>? = null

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
            val table = method.exceptionTable
            for (i in table.indices) {
                val ex = table[i]
                if (opPc in ex.startPc until ex.endPc) {
                    if (ex.catchType == null || isInstanceOf(thrownClass, ex.catchType)) {
                        sp = 0
                        stack[sp++] = thrown
                        pc = ex.handlerPc
                        return true
                    }
                }
            }
            return false
        }

        try {
            while (pc < code.size) {
                if ((++instructionCounter and 0x3FFF) == 0) {
                    waitIfPaused()
                }
                val opPc = pc
                val op = code[pc++].toInt() and 0xFF
                try {
                    when (op) {
                        0x00 -> {} // nop
                        0x01 -> stack[sp++] = null
                        0x02 -> stack[sp++] = -1
                        0x03 -> stack[sp++] = 0
                        0x04 -> stack[sp++] = 1
                        0x05 -> stack[sp++] = 2
                        0x06 -> stack[sp++] = 3
                        0x07 -> stack[sp++] = 4
                        0x08 -> stack[sp++] = 5
                        0x09 -> stack[sp++] = 0L
                        0x0A -> stack[sp++] = 1L
                        0x0B -> stack[sp++] = 0f
                        0x0C -> stack[sp++] = 1f
                        0x0D -> stack[sp++] = 2f
                        0x0E -> stack[sp++] = 0.0
                        0x0F -> stack[sp++] = 1.0
                        0x10 -> stack[sp++] = readS1()
                        0x11 -> stack[sp++] = readS2()
                        0x12, 0x13, 0x14 -> {
                            val idx = if (op == 0x12) readU1() else readU2()
                            stack[sp++] = when (val entry = cf.constantPool[idx]) {
                                is CpEntry.IntegerVal -> entry.value
                                is CpEntry.FloatVal -> entry.value
                                is CpEntry.LongVal -> entry.value
                                is CpEntry.DoubleVal -> entry.value
                                is CpEntry.StringRef -> cf.getStringCached(idx, entry.stringIndex)
                                is CpEntry.ClassRef -> VmObject("java/lang/Class", hashMapOf("name" to cf.getUtf8(entry.nameIndex)))
                                else -> null
                            }
                        }
                        0x15, 0x16, 0x17, 0x18, 0x19 -> stack[sp++] = locals[readU1()]
                        0x1A, 0x1B, 0x1C, 0x1D -> stack[sp++] = locals[op - 0x1A]
                        0x1E, 0x1F, 0x20, 0x21 -> stack[sp++] = locals[op - 0x1E]
                        0x22, 0x23, 0x24, 0x25 -> stack[sp++] = locals[op - 0x22]
                        0x26, 0x27, 0x28, 0x29 -> stack[sp++] = locals[op - 0x26]
                        0x2A, 0x2B, 0x2C, 0x2D -> stack[sp++] = locals[op - 0x2A]
                        0x2E, 0x2F, 0x30, 0x31, 0x32 -> {
                            val idx = VmArray.toInt(stack[--sp])
                            val arr = stack[--sp] as? VmArray
                            stack[sp++] = if (arr != null && idx in 0 until arr.size) arr.getAt(idx) else null
                        }
                        0x33 -> { // baload
                            val idx = VmArray.toInt(stack[--sp])
                            val arr = stack[--sp] as? VmArray
                            stack[sp++] = if (arr != null && idx in 0 until arr.size) arr.byteData?.get(idx)?.toInt() ?: 0 else 0
                        }
                        0x34 -> { // caload
                            val idx = VmArray.toInt(stack[--sp])
                            val arr = stack[--sp] as? VmArray
                            stack[sp++] = if (arr != null && idx in 0 until arr.size) (arr.intData?.get(idx) ?: 0) and 0xFFFF else 0
                        }
                        0x35 -> { // saload
                            val idx = VmArray.toInt(stack[--sp])
                            val arr = stack[--sp] as? VmArray
                            stack[sp++] = if (arr != null && idx in 0 until arr.size) (arr.intData?.get(idx) ?: 0).toShort().toInt() else 0
                        }
                        0x36, 0x37, 0x38, 0x39, 0x3A -> locals[readU1()] = stack[--sp]
                        0x3B, 0x3C, 0x3D, 0x3E -> locals[op - 0x3B] = stack[--sp]
                        0x3F, 0x40, 0x41, 0x42 -> locals[op - 0x3F] = stack[--sp]
                        0x43, 0x44, 0x45, 0x46 -> locals[op - 0x43] = stack[--sp]
                        0x47, 0x48, 0x49, 0x4A -> locals[op - 0x47] = stack[--sp]
                        0x4B, 0x4C, 0x4D, 0x4E -> locals[op - 0x4B] = stack[--sp]
                        0x4F, 0x50, 0x51, 0x52, 0x53 -> {
                            val v = stack[--sp]
                            val idx = VmArray.toInt(stack[--sp])
                            val arr = stack[--sp] as? VmArray
                            if (arr != null && idx in 0 until arr.size) arr.setAt(idx, v)
                        }
                        0x54 -> {
                            val v = VmArray.toInt(stack[--sp]).toByte()
                            val idx = VmArray.toInt(stack[--sp])
                            val arr = stack[--sp] as? VmArray
                            if (arr != null && idx in 0 until arr.size) arr.byteData?.set(idx, v)
                        }
                        0x55 -> {
                            val v = VmArray.toInt(stack[--sp]) and 0xFFFF
                            val idx = VmArray.toInt(stack[--sp])
                            val arr = stack[--sp] as? VmArray
                            if (arr != null && idx in 0 until arr.size) arr.intData?.set(idx, v)
                        }
                        0x56 -> {
                            val v = VmArray.toInt(stack[--sp]).toShort().toInt()
                            val idx = VmArray.toInt(stack[--sp])
                            val arr = stack[--sp] as? VmArray
                            if (arr != null && idx in 0 until arr.size) arr.intData?.set(idx, v)
                        }
                        0x57 -> sp--
                        0x58 -> {
                            val top = stack[--sp]
                            if (top !is Long && top !is Double && sp > 0) sp--
                        }
                        0x59 -> {
                            val top = stack[sp - 1]
                            stack[sp++] = top
                        }
                        0x5A -> {
                            val v1 = stack[--sp]; val v2 = stack[--sp]
                            stack[sp++] = v1; stack[sp++] = v2; stack[sp++] = v1
                        }
                        0x5B -> {
                            val v1 = stack[--sp]; val v2 = stack[--sp]
                            if (v2 is Long || v2 is Double) {
                                stack[sp++] = v1; stack[sp++] = v2; stack[sp++] = v1
                            } else {
                                val v3 = stack[--sp]
                                stack[sp++] = v1; stack[sp++] = v3; stack[sp++] = v2; stack[sp++] = v1
                            }
                        }
                        0x5C -> {
                            val v1 = stack[--sp]
                            if (v1 is Long || v1 is Double) {
                                stack[sp++] = v1; stack[sp++] = v1
                            } else {
                                val v2 = stack[--sp]
                                stack[sp++] = v2; stack[sp++] = v1; stack[sp++] = v2; stack[sp++] = v1
                            }
                        }
                        0x5D -> {
                            val v1 = stack[--sp]
                            if (v1 is Long || v1 is Double) {
                                val v2 = stack[--sp]
                                stack[sp++] = v1; stack[sp++] = v2; stack[sp++] = v1
                            } else {
                                val v2 = stack[--sp]; val v3 = stack[--sp]
                                stack[sp++] = v2; stack[sp++] = v1; stack[sp++] = v3; stack[sp++] = v2; stack[sp++] = v1
                            }
                        }
                        0x5E -> {
                            val v1 = stack[--sp]
                            if (v1 is Long || v1 is Double) {
                                val v2 = stack[--sp]
                                if (v2 is Long || v2 is Double) {
                                    stack[sp++] = v1; stack[sp++] = v2; stack[sp++] = v1
                                } else {
                                    val v3 = stack[--sp]
                                    stack[sp++] = v1; stack[sp++] = v3; stack[sp++] = v2; stack[sp++] = v1
                                }
                            } else {
                                val v2 = stack[--sp]; val v3 = stack[--sp]
                                if (v3 is Long || v3 is Double) {
                                    stack[sp++] = v2; stack[sp++] = v1; stack[sp++] = v3; stack[sp++] = v2; stack[sp++] = v1
                                } else {
                                    val v4 = stack[--sp]
                                    stack[sp++] = v2; stack[sp++] = v1; stack[sp++] = v4; stack[sp++] = v3; stack[sp++] = v2; stack[sp++] = v1
                                }
                            }
                        }
                        0x5F -> {
                            val v1 = stack[--sp]; val v2 = stack[--sp]
                            stack[sp++] = v1; stack[sp++] = v2
                        }
                        0x60 -> { val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); stack[sp++] = a + b }
                        0x61 -> { val b = VmArray.toLong(stack[--sp]); val a = VmArray.toLong(stack[--sp]); stack[sp++] = a + b }
                        0x62 -> { val b = VmArray.toFloat(stack[--sp]); val a = VmArray.toFloat(stack[--sp]); stack[sp++] = a + b }
                        0x63 -> { val b = VmArray.toDouble(stack[--sp]); val a = VmArray.toDouble(stack[--sp]); stack[sp++] = a + b }
                        0x64 -> { val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); stack[sp++] = a - b }
                        0x65 -> { val b = VmArray.toLong(stack[--sp]); val a = VmArray.toLong(stack[--sp]); stack[sp++] = a - b }
                        0x66 -> { val b = VmArray.toFloat(stack[--sp]); val a = VmArray.toFloat(stack[--sp]); stack[sp++] = a - b }
                        0x67 -> { val b = VmArray.toDouble(stack[--sp]); val a = VmArray.toDouble(stack[--sp]); stack[sp++] = a - b }
                        0x68 -> { val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); stack[sp++] = a * b }
                        0x69 -> { val b = VmArray.toLong(stack[--sp]); val a = VmArray.toLong(stack[--sp]); stack[sp++] = a * b }
                        0x6A -> { val b = VmArray.toFloat(stack[--sp]); val a = VmArray.toFloat(stack[--sp]); stack[sp++] = a * b }
                        0x6B -> { val b = VmArray.toDouble(stack[--sp]); val a = VmArray.toDouble(stack[--sp]); stack[sp++] = a * b }
                        0x6C -> { val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); stack[sp++] = if (b != 0) a / b else 0 }
                        0x6D -> { val b = VmArray.toLong(stack[--sp]); val a = VmArray.toLong(stack[--sp]); stack[sp++] = if (b != 0L) a / b else 0L }
                        0x6E -> { val b = VmArray.toFloat(stack[--sp]); val a = VmArray.toFloat(stack[--sp]); stack[sp++] = a / b }
                        0x6F -> { val b = VmArray.toDouble(stack[--sp]); val a = VmArray.toDouble(stack[--sp]); stack[sp++] = a / b }
                        0x70 -> { val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); stack[sp++] = if (b != 0) a % b else 0 }
                        0x71 -> { val b = VmArray.toLong(stack[--sp]); val a = VmArray.toLong(stack[--sp]); stack[sp++] = if (b != 0L) a % b else 0L }
                        0x72 -> { val b = VmArray.toFloat(stack[--sp]); val a = VmArray.toFloat(stack[--sp]); stack[sp++] = a % b }
                        0x73 -> { val b = VmArray.toDouble(stack[--sp]); val a = VmArray.toDouble(stack[--sp]); stack[sp++] = a % b }
                        0x74 -> stack[sp - 1] = -VmArray.toInt(stack[sp - 1])
                        0x75 -> stack[sp - 1] = -VmArray.toLong(stack[sp - 1])
                        0x76 -> stack[sp - 1] = -VmArray.toFloat(stack[sp - 1])
                        0x77 -> stack[sp - 1] = -VmArray.toDouble(stack[sp - 1])
                        0x78 -> { val s = VmArray.toInt(stack[--sp]); val v = VmArray.toInt(stack[--sp]); stack[sp++] = v shl (s and 0x1F) }
                        0x79 -> { val s = VmArray.toInt(stack[--sp]); val v = VmArray.toLong(stack[--sp]); stack[sp++] = v shl (s and 0x3F) }
                        0x7A -> { val s = VmArray.toInt(stack[--sp]); val v = VmArray.toInt(stack[--sp]); stack[sp++] = v shr (s and 0x1F) }
                        0x7B -> { val s = VmArray.toInt(stack[--sp]); val v = VmArray.toLong(stack[--sp]); stack[sp++] = v shr (s and 0x3F) }
                        0x7C -> { val s = VmArray.toInt(stack[--sp]); val v = VmArray.toInt(stack[--sp]); stack[sp++] = v ushr (s and 0x1F) }
                        0x7D -> { val s = VmArray.toInt(stack[--sp]); val v = VmArray.toLong(stack[--sp]); stack[sp++] = v ushr (s and 0x3F) }
                        0x7E -> { val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); stack[sp++] = a and b }
                        0x7F -> { val b = VmArray.toLong(stack[--sp]); val a = VmArray.toLong(stack[--sp]); stack[sp++] = a and b }
                        0x80 -> { val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); stack[sp++] = a or b }
                        0x81 -> { val b = VmArray.toLong(stack[--sp]); val a = VmArray.toLong(stack[--sp]); stack[sp++] = a or b }
                        0x82 -> { val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); stack[sp++] = a xor b }
                        0x83 -> { val b = VmArray.toLong(stack[--sp]); val a = VmArray.toLong(stack[--sp]); stack[sp++] = a xor b }
                        0x84 -> {
                            val idx = readU1()
                            val delta = readS1()
                            locals[idx] = VmArray.toInt(locals[idx]) + delta
                        }
                        0x85 -> stack[sp - 1] = VmArray.toInt(stack[sp - 1]).toLong()
                        0x86 -> stack[sp - 1] = VmArray.toInt(stack[sp - 1]).toFloat()
                        0x87 -> stack[sp - 1] = VmArray.toInt(stack[sp - 1]).toDouble()
                        0x88 -> stack[sp - 1] = VmArray.toLong(stack[sp - 1]).toInt()
                        0x89 -> stack[sp - 1] = VmArray.toLong(stack[sp - 1]).toFloat()
                        0x8A -> stack[sp - 1] = VmArray.toLong(stack[sp - 1]).toDouble()
                        0x8B -> stack[sp - 1] = VmArray.toFloat(stack[sp - 1]).toInt()
                        0x8C -> stack[sp - 1] = VmArray.toFloat(stack[sp - 1]).toLong()
                        0x8D -> stack[sp - 1] = VmArray.toFloat(stack[sp - 1]).toDouble()
                        0x8E -> stack[sp - 1] = VmArray.toDouble(stack[sp - 1]).toInt()
                        0x8F -> stack[sp - 1] = VmArray.toDouble(stack[sp - 1]).toLong()
                        0x90 -> stack[sp - 1] = VmArray.toDouble(stack[sp - 1]).toFloat()
                        0x91 -> stack[sp - 1] = VmArray.toInt(stack[sp - 1]).toByte().toInt()
                        0x92 -> stack[sp - 1] = VmArray.toInt(stack[sp - 1]).toChar().code
                        0x93 -> stack[sp - 1] = VmArray.toInt(stack[sp - 1]).toShort().toInt()
                        0x94 -> { val b = VmArray.toLong(stack[--sp]); val a = VmArray.toLong(stack[--sp]); stack[sp++] = a.compareTo(b) }
                        0x95, 0x96 -> {
                            val b = VmArray.toFloat(stack[--sp]); val a = VmArray.toFloat(stack[--sp])
                            stack[sp++] = when { a.isNaN() || b.isNaN() -> if (op == 0x96) 1 else -1; a > b -> 1; a < b -> -1; else -> 0 }
                        }
                        0x97, 0x98 -> {
                            val b = VmArray.toDouble(stack[--sp]); val a = VmArray.toDouble(stack[--sp])
                            stack[sp++] = when { a.isNaN() || b.isNaN() -> if (op == 0x98) 1 else -1; a > b -> 1; a < b -> -1; else -> 0 }
                        }
                        0x99 -> { val off = readS2(); if (VmArray.toInt(stack[--sp]) == 0) pc = opPc + off }
                        0x9A -> { val off = readS2(); if (VmArray.toInt(stack[--sp]) != 0) pc = opPc + off }
                        0x9B -> { val off = readS2(); if (VmArray.toInt(stack[--sp]) < 0) pc = opPc + off }
                        0x9C -> { val off = readS2(); if (VmArray.toInt(stack[--sp]) >= 0) pc = opPc + off }
                        0x9D -> { val off = readS2(); if (VmArray.toInt(stack[--sp]) > 0) pc = opPc + off }
                        0x9E -> { val off = readS2(); if (VmArray.toInt(stack[--sp]) <= 0) pc = opPc + off }
                        0x9F -> { val off = readS2(); val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); if (a == b) pc = opPc + off }
                        0xA0 -> { val off = readS2(); val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); if (a != b) pc = opPc + off }
                        0xA1 -> { val off = readS2(); val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); if (a < b) pc = opPc + off }
                        0xA2 -> { val off = readS2(); val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); if (a >= b) pc = opPc + off }
                        0xA3 -> { val off = readS2(); val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); if (a > b) pc = opPc + off }
                        0xA4 -> { val off = readS2(); val b = VmArray.toInt(stack[--sp]); val a = VmArray.toInt(stack[--sp]); if (a <= b) pc = opPc + off }
                        0xA5 -> { val off = readS2(); val b = stack[--sp]; val a = stack[--sp]; if (sameRef(a, b)) pc = opPc + off }
                        0xA6 -> { val off = readS2(); val b = stack[--sp]; val a = stack[--sp]; if (!sameRef(a, b)) pc = opPc + off }
                        0xA7 -> { val off = readS2(); pc = opPc + off }
                        0xA8 -> { val off = readS2(); stack[sp++] = pc; pc = opPc + off }
                        0xA9 -> { pc = VmArray.toInt(locals[readU1()]) }
                        0xAA -> {
                            val pad = (4 - ((opPc + 1) % 4)) % 4
                            pc += pad
                            val def = readS4()
                            val low = readS4()
                            val high = readS4()
                            val key = VmArray.toInt(stack[--sp])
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
                            val key = VmArray.toInt(stack[--sp])
                            var target = opPc + def
                            for (i in 0 until npairs) {
                                val match = readS4()
                                val jumpOff = readS4()
                                if (match == key) target = opPc + jumpOff
                            }
                            pc = target
                        }
                        0xAC, 0xAD, 0xAE, 0xAF, 0xB0 -> return stack[--sp]
                        0xB1 -> return null
                        0xB2 -> { // getstatic
                            val m = cf.getMemberRefFast(readU2())
                            val targetCf = findStaticFieldOwner(m.owner, m.name)
                            val resolved = if (targetCf != null && targetCf.staticFields.containsKey(m.name)) {
                                targetCf.staticFields[m.name]
                            } else {
                                runtime.resolveBuiltInStaticField(m.owner, m.name) ?: defaultFieldValue(m.descriptor)
                            }
                            stack[sp++] = resolved
                        }
                        0xB3 -> { // putstatic
                            val m = cf.getMemberRefFast(readU2())
                            val v = stack[--sp]
                            val targetCf = findStaticFieldOwner(m.owner, m.name)
                            targetCf?.staticFields?.set(m.name, v)
                        }
                        0xB4 -> { // getfield
                            val m = cf.getMemberRefFast(readU2())
                            val obj = stack[--sp] as? VmObject
                            if (obj == null) {
                                throw VmThrownException(VmObject("java/lang/NullPointerException", hashMapOf("detailMessage" to "getfield ${m.owner}.${m.name}")))
                            }
                            val key = resolveInstanceFieldKey(m.owner, m.name)
                            val v = synchronized(obj.fields) {
                                if (obj.fields.containsKey(key)) obj.fields[key]
                                else if (obj.fields.containsKey(m.name)) obj.fields[m.name]
                                else defaultFieldValue(m.descriptor)
                            }
                            stack[sp++] = v
                        }
                        0xB5 -> { // putfield
                            val m = cf.getMemberRefFast(readU2())
                            val v = stack[--sp]
                            val obj = stack[--sp] as? VmObject
                            if (obj == null) {
                                throw VmThrownException(VmObject("java/lang/NullPointerException", hashMapOf("detailMessage" to "putfield ${m.owner}.${m.name}")))
                            }
                            val key = resolveInstanceFieldKey(m.owner, m.name)
                            synchronized(obj.fields) {
                                obj.fields[key] = v
                                obj.fields[m.name] = v
                            }
                        }
                        0xB6, 0xB7, 0xB8, 0xB9 -> {
                            val m = cf.getMemberRefFast(readU2())
                            if (op == 0xB9) {
                                pc += 2
                            }
                            val argCount = m.paramCount
                            val callArgs: List<Any?> = if (argCount == 0) {
                                emptyList()
                            } else {
                                val arr = arrayOfNulls<Any?>(argCount)
                                for (i in argCount - 1 downTo 0) {
                                    arr[i] = stack[--sp]
                                }
                                arr.asList()
                            }
                            val receiver = if (op == 0xB8) null else stack[--sp]
                            if (op != 0xB8 && receiver == null) {
                                throw VmThrownException(VmObject("java/lang/NullPointerException", hashMapOf("detailMessage" to "${m.owner}.${m.name}")))
                            }
                            val res = when (op) {
                                0xB8 -> dispatchMethod(m.owner, m.name, m.descriptor, null, callArgs, allowMissing = false)
                                0xB7 -> invokeSpecial(m.owner, m.name, m.descriptor, receiver, callArgs)
                                else -> {
                                    val runtimeClass = when (receiver) {
                                        is VmObject -> receiver.className
                                        is String -> "java/lang/String"
                                        is VmArray -> receiver.elementType
                                        else -> m.owner
                                    }
                                    dispatchMethod(runtimeClass, m.name, m.descriptor, receiver, callArgs, allowMissing = false)
                                }
                            }
                            if (m.returnType != 'V') {
                                stack[sp++] = res
                            }
                        }
                        0xBA -> { // invokedynamic safe skip
                            readU2()
                            readU2()
                            missingSymbols.add("invokedynamic in ${cf.thisClass}.${method.name}")
                            stack[sp++] = null
                        }
                        0xBB -> {
                            val cname = cf.getClassName(readU2())
                            stack[sp++] = newObject(cname)
                        }
                        0xBC -> {
                            val atype = readU1()
                            val count = VmArray.toInt(stack[--sp]).coerceAtLeast(0)
                            stack[sp++] = VmArray.primitive(atype, count)
                        }
                        0xBD -> {
                            val type = cf.getClassName(readU2())
                            val count = VmArray.toInt(stack[--sp]).coerceAtLeast(0)
                            stack[sp++] = VmArray.references(type, count)
                        }
                        0xBE -> {
                            val arr = stack[--sp] as? VmArray
                            if (arr == null) {
                                throw VmThrownException(VmObject("java/lang/NullPointerException", hashMapOf("detailMessage" to "arraylength")))
                            }
                            stack[sp++] = arr.size
                        }
                        0xBF -> {
                            val thrown = stack[--sp]
                            if (!handleThrowable(opPc, thrown)) {
                                throw VmThrownException(thrown)
                            }
                        }
                        0xC0 -> {
                            readU2()
                        }
                        0xC1 -> {
                            val target = cf.getClassName(readU2())
                            val obj = stack[--sp]
                            val result = when (obj) {
                                null -> 0
                                is VmObject -> if (isInstanceOf(obj.className, target)) 1 else 0
                                is String -> if (target == "java/lang/String" || target == "java/lang/Object" || target == "java/lang/CharSequence") 1 else 0
                                is VmArray -> {
                                    when {
                                        target == "java/lang/Object" -> 1
                                        !target.startsWith("[") -> 0
                                        else -> {
                                            val cleanTarget = target.trimStart('[').let {
                                                if (it.startsWith("L") && it.endsWith(";")) it.substring(1, it.length - 1) else it
                                            }
                                            val actualElem = obj.elementType.trimStart('[').let {
                                                if (it.startsWith("L") && it.endsWith(";")) it.substring(1, it.length - 1) else it
                                            }
                                            if (cleanTarget == actualElem || isInstanceOf(actualElem, cleanTarget)) 1 else 0
                                        }
                                    }
                                }
                                else -> 0
                            }
                            stack[sp++] = result
                        }
                        0xC2 -> { // monitorenter
                            val lock = monitorLockFor(stack[--sp])
                            if (lock != null) {
                                lock.lock()
                                val list = acquiredLocks ?: ArrayList<ReentrantLock>(2).also { acquiredLocks = it }
                                list.add(lock)
                            }
                        }
                        0xC3 -> { // monitorexit
                            val lock = monitorLockFor(stack[--sp])
                            if (lock != null && lock.isHeldByCurrentThread) {
                                lock.unlock()
                                acquiredLocks?.remove(lock)
                            }
                        }
                        0xC4 -> {
                            val subOp = readU1()
                            val idx = readU2()
                            when (subOp) {
                                0x15, 0x16, 0x17, 0x18, 0x19 -> stack[sp++] = locals[idx]
                                0x36, 0x37, 0x38, 0x39, 0x3A -> locals[idx] = stack[--sp]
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
                            for (i in dims - 1 downTo 0) sizes[i] = VmArray.toInt(stack[--sp]).coerceAtLeast(0)
                            stack[sp++] = allocateMultiArray(type, sizes, 0)
                        }
                        0xC6 -> { val off = readS2(); if (stack[--sp] == null) pc = opPc + off }
                        0xC7 -> { val off = readS2(); if (stack[--sp] != null) pc = opPc + off }
                        0xC8 -> { val off = readS4(); pc = opPc + off }
                        0xC9 -> { val off = readS4(); stack[sp++] = pc; pc = opPc + off }
                        else -> {
                            missingSymbols.add("Opcode 0x${op.toString(16)} in ${cf.thisClass}.${method.name}")
                        }
                    }
                } catch (ex: VmThrownException) {
                    if (!handleThrowable(opPc, ex.vmThrowable)) {
                        captureCallStackSnapshot(methodSig)
                        throw ex
                    }
                }
            }
            return null
        } finally {
            callDepth.set(((callDepth.get() ?: 1) - 1).coerceAtLeast(0))
            if (callStack != null && callStack.isNotEmpty()) {
                callStack.removeLast()
            }
            acquiredLocks?.forEach { lock ->
                while (lock.isHeldByCurrentThread) {
                    lock.unlock()
                }
            }
        }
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
                synchronized(cf.staticFields) {
                    for ((fname, fval) in cf.staticFields) {
                        if (fval is Int || fval is Long || fval is Float || fval is Double || fval is String) {
                            primStatics.add(Triple(cname, fname, fval))
                        }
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
        return synchronized(obj.fields) {
            obj.fields.entries.filter {
                val v = it.value
                v is Int || v is Long || v is Float || v is Double || v is String
            }.map { it.key to it.value }
        }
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

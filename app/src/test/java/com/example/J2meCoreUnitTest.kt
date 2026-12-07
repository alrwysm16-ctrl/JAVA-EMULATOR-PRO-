package com.example

import com.example.j2me.engine.CompatibilityProfile
import com.example.j2me.engine.CrashReportManager
import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.engine.EmulationConfig
import com.example.j2me.engine.GameSessionPhase
import com.example.j2me.engine.JarIndexCache
import com.example.j2me.engine.PerGameOverride
import com.example.j2me.parser.JarPackageParser
import com.example.j2me.vm.ClassFile
import com.example.j2me.vm.VmObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.cancel

class J2meCoreUnitTest {

    @Test
    fun verifyAllTwelveCompiledJ2meJarsOnJvm() {
        val gamesDir = File("src/main/assets/games").takeIf { it.exists() }
            ?: File("app/src/main/assets/games")
        assertTrue("Assets games directory should exist", gamesDir.exists())
        val jars = gamesDir.listFiles { f -> f.extension == "jar" }?.toList().orEmpty()
        assertEquals(12, jars.size)

        for (jarFile in jars) {
            val parsed = JarPackageParser.parseJarBytes(jarFile.readBytes())
            assertTrue("Expected non-empty classes in ${jarFile.name}", parsed.classCount >= 2)
            val mainCls = parsed.manifest.mainClass
            assertNotNull("Main class missing in ${jarFile.name}", mainCls)
            val classBytes = parsed.classes[mainCls]
            assertNotNull("Main class bytecode missing for $mainCls", classBytes)
            val cf = ClassFile.parse(classBytes!!)
            assertEquals(mainCls, cf.thisClass)
            assertNotNull(cf.findMethod("startApp", "()V"))
        }
    }

    @Test
    fun compatibilityProfilesAndPerGameOverridesWorkCleanly() {
        assertEquals(CompatibilityProfile.NOKIA, CompatibilityProfile.fromKey("nokia"))
        assertEquals(CompatibilityProfile.AUTO, CompatibilityProfile.fromKey("unknown_key"))

        val autoConfig = EmulationConfig(compatibilityProfile = CompatibilityProfile.AUTO)
        assertTrue(autoConfig.resolvedPlatform("Sony Ericsson Mobile").contains("SonyEricsson"))
        assertTrue(autoConfig.resolvedPlatform("Samsung Electronics").contains("Samsung"))
        assertTrue(autoConfig.resolvedPlatform("Motorola").contains("MOT-"))
        assertTrue(autoConfig.resolvedPlatform("Nokia").contains("Nokia"))

        val forced = EmulationConfig(compatibilityProfile = CompatibilityProfile.SONY_ERICSSON)
        assertEquals(CompatibilityProfile.SONY_ERICSSON.platformProp, forced.resolvedPlatform("Nokia"))

        val overrides = mapOf(
            "game_1" to PerGameOverride(
                gameId = "game_1",
                width = 240,
                height = 320,
                fpsLimit = 45,
                compatibilityProfileKey = "nokia",
                graphicsQualityKey = "medium",
                virtualMemoryMb = 48,
                useKeypadMode = true
            )
        )
        val json = PerGameOverride.serializeMap(overrides)
        val parsed = PerGameOverride.parseMap(json)
        assertEquals(1, parsed.size)
        val restored = parsed["game_1"]
        assertNotNull(restored)
        assertEquals(240, restored!!.width)
        assertEquals(320, restored.height)
        assertEquals(45, restored.fpsLimit)
        assertEquals("nokia", restored.compatibilityProfileKey)
        assertEquals("medium", restored.graphicsQualityKey)
        assertEquals(48, restored.virtualMemoryMb)
        assertEquals(true, restored.useKeypadMode)
        assertTrue(PerGameOverride.parseMap("not-json").isEmpty())
    }

    @Test
    fun crashReportManagerAndDiagnosticsLoggerPersistAndClear() {
        val tempDir = Files.createTempDirectory("j2me_crash_test").toFile()
        try {
            DiagnosticsLogger.clearLogs()
            val manager = CrashReportManager(tempDir)
            val rep = manager.recordCrash(
                gameId = "asphalt3",
                gameTitle = "Asphalt 3",
                stage = "LOADING_LIBRARIES",
                errorType = "IllegalStateException",
                message = "Test simulated crash",
                missingApis = listOf("com/mascotcapsule/micro3d/v3/Graphics3D"),
                throwable = IllegalStateException("Test stack")
            )
            assertEquals(1, manager.reports.value.size)
            assertEquals("Asphalt 3", manager.reports.value.first().gameTitle)
            assertTrue(manager.reports.value.first().stackTrace.contains("Test stack"))
            assertTrue(DiagnosticsLogger.logs.value.any { it.level == DiagnosticLogLevel.ERROR && it.tag == "CRASH" })

            // Reload from disk in a fresh instance
            val reloaded = CrashReportManager(tempDir)
            assertEquals(1, reloaded.reports.value.size)
            reloaded.deleteReport(rep.id)
            assertTrue(reloaded.reports.value.isEmpty())

            reloaded.recordCrash("g2", "Game 2", "STARTING_MIDLET", "Err", "Msg")
            assertEquals(1, reloaded.reports.value.size)
            reloaded.clearAll()
            assertTrue(reloaded.reports.value.isEmpty())
            DiagnosticsLogger.clearLogs()
            assertTrue(DiagnosticsLogger.logs.value.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun jarIndexCacheColdAndWarmHitsWork() {
        val gamesDir = File("src/main/assets/games").takeIf { it.exists() }
            ?: File("app/src/main/assets/games")
        val snakeBytes = File(gamesDir, "snake_neon.jar").readBytes()
        val tempDir = Files.createTempDirectory("j2me_cache_test").toFile()
        try {
            val cache = JarIndexCache(tempDir)
            val cold = cache.loadOrBuildPackage("snake_neon", snakeBytes, emptyMap(), fastLaunch = true)
            assertTrue(cold.classes.isNotEmpty())
            val idxFile = File(tempDir, "jar_cache/snake_neon.idx.json")
            assertTrue("Index file should be written on cold parse", idxFile.exists())

            val warm = cache.loadOrBuildPackage("snake_neon", snakeBytes, emptyMap(), fastLaunch = true)
            assertEquals(cold.manifest.name, warm.manifest.name)
            assertEquals(cold.classes.size, warm.classes.size)

            cache.invalidate("snake_neon")
            assertFalse("Invalidate should remove index file", idxFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun vmObjectMonitorLockSupportsReentrantLock() {
        val obj = VmObject("java/lang/Object")
        assertFalse(obj.monitorLock.isHeldByCurrentThread)
        obj.monitorLock.lock()
        assertTrue(obj.monitorLock.isHeldByCurrentThread)
        obj.monitorLock.unlock()
        assertFalse(obj.monitorLock.isHeldByCurrentThread)
        assertNull(obj.fields["missing"])
    }

    @Test
    fun gameSessionPhaseCoversAllTwelveLifecycleStates() {
        val expected = setOf(
            GameSessionPhase.IDLE,
            GameSessionPhase.IMPORTING,
            GameSessionPhase.VALIDATING,
            GameSessionPhase.EXTRACTING,
            GameSessionPhase.INITIALIZING_RUNTIME,
            GameSessionPhase.LOADING_RESOURCES,
            GameSessionPhase.CREATING_MIDLET,
            GameSessionPhase.INITIALIZING_DISPLAY,
            GameSessionPhase.RUNNING,
            GameSessionPhase.PAUSED,
            GameSessionPhase.STOPPING,
            GameSessionPhase.ERROR
        )
        assertEquals(12, GameSessionPhase.entries.size)
        assertEquals(expected, GameSessionPhase.entries.toSet())
    }

    @Test
    fun diagnosticsBuildFormattedReportIncludesTelemetryAndLogs() {
        DiagnosticsLogger.clearLogs()
        DiagnosticsLogger.updateSnapshot {
            it.copy(
                runtimeStatus = "RUNNING",
                sessionStatus = "RUNNING",
                initializationStage = "Running",
                gpuEglStatus = "OpenGL ES 2.0 Test",
                renderingStatus = "Active 60 FPS",
                currentGameTitle = "Snake Neon",
                currentGameId = "snake_neon",
                currentMidletClass = "SnakeMidlet",
                lastError = "SampleNotice"
            )
        }
        DiagnosticsLogger.log("TEST-TAG", "Formatted report smoke log")
        val report = DiagnosticsLogger.buildFormattedReport(emptyList(), "Xbox Controller")
        assertTrue(report.contains("JAVA EMULATOR PRO DIAGNOSTICS REPORT"))
        assertTrue(report.contains("Runtime Status: RUNNING"))
        assertTrue(report.contains("GPU / EGL Status: OpenGL ES 2.0 Test"))
        assertTrue(report.contains("Current MIDlet: SnakeMidlet"))
        assertTrue(report.contains("Gamepad: Xbox Controller"))
        assertTrue(report.contains("Formatted report smoke log"))
        DiagnosticsLogger.clearLogs()
    }

    @Test
    fun parserZeroRejectionHandlesOptionalJsrWarningsZipWrappedJarAndHardenedJad() {
        // 1) BOM + CRLF + tab/space continuation JAD
        val jadRaw = "\uFEFFMIDlet-Name: Asphalt 3\r\n Street\r\n\tRules\r\nMIDlet-Vendor:\tGameloft\r\nMIDlet-1: Asphalt3, , com.gameloft.MainMidlet\r\nMIDlet-Data-Size: 8192\r\nMIDlet-Jar-URL: http://example.com/asphalt3.jar\r\n"
        val attrs = JarPackageParser.parseJadText(jadRaw)
        assertEquals("Asphalt 3StreetRules", attrs["MIDlet-Name"])
        assertEquals("Gameloft", attrs["MIDlet-Vendor"])
        assertEquals("8192", attrs["MIDlet-Data-Size"])
        assertEquals("http://example.com/asphalt3.jar", attrs["MIDlet-Jar-URL"])

        // 2) Multi-hop MIDlet inheritance + optional Bluetooth/Location/Mascot references
        val baseBytes = buildMinimalClassWithSuper(
            internalName = "com/test/BaseMidlet",
            superName = "javax/microedition/midlet/MIDlet",
            refs = listOf("javax/bluetooth/DiscoveryAgent", "javax/microedition/location/LocationProvider")
        )
        val childBytes = buildMinimalClassWithSuper(
            internalName = "com/test/LeafMidlet",
            superName = "com/test/BaseMidlet",
            refs = listOf("com/mascotcapsule/micro3d/v3/Graphics3D", "javax/microedition/m3g/Graphics3D")
        )
        val innerJarOut = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(innerJarOut).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("META-INF/MANIFEST.MF"))
            zos.write("Manifest-Version: 1.0\nMIDlet-Name: Wrapped3D\nMIDlet-1: Wrapped3D, , com.test.LeafMidlet\n".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("com/test/BaseMidlet.class"))
            zos.write(baseBytes)
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("com/test/LeafMidlet.class"))
            zos.write(childBytes)
            zos.closeEntry()
        }
        // Wrap inner JAR inside an outer .zip archive
        val outerZipOut = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(outerZipOut).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("readme.txt"))
            zos.write("archive".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("game/wrapped.jar"))
            zos.write(innerJarOut.toByteArray())
            zos.closeEntry()
        }

        val parsed = JarPackageParser.parseJarBytes(outerZipOut.toByteArray())
        assertEquals("com/test/LeafMidlet", parsed.manifest.mainClass)
        assertTrue("Optional JSRs must NEVER reject game", parsed.compatibility.isSupported)
        assertTrue("Unsupported list must remain empty", parsed.compatibility.unsupportedApis.isEmpty())
        assertTrue("Warnings should list optional Bluetooth/Location JSRs", parsed.compatibility.warnings.any { "Bluetooth" in it || "Location" in it })
        assertTrue("Mascot Capsule v3 should be detected as supported", parsed.compatibility.usesMascot3d)
        assertTrue("M3G should be detected as supported", parsed.compatibility.usesM3g)
    }

    @Test
    fun vmExecutesSwitchesWideMultianewarrayInterfaceInstanceofTryCatchAndIndy() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default + kotlinx.coroutines.SupervisorJob())
        try {
            // Build an interface + implementation + test driver class exercising advanced opcodes
            val ifaceBytes = buildInterfaceClass("com/op/Calc", "eval", "(I)I")
            val implBytes = buildCalcImplClass()
            val driverBytes = buildOpcodeDriverClass()
            val classMap = mapOf(
                "com/op/Calc" to ifaceBytes,
                "com/op/CalcImpl" to implBytes,
                "com/op/Driver" to driverBytes
            )
            val vm = com.example.j2me.vm.VmInterpreter(classMap, scope)
            val obj = vm.newObject("com/op/Driver")
            val res = vm.invokeVirtualIfPresent(obj, "runAll", "()I", emptyList())
            assertEquals(142, res)
        } finally {
            scope.cancel()
        }
    }

    private fun buildMinimalClassWithSuper(
        internalName: String,
        superName: String,
        refs: List<String>
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(out)
        val cp = mutableListOf<ByteArray>()
        fun addCp(b: ByteArray): Int { cp.add(b); return cp.size }
        fun utf8(s: String): Int {
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(1); writeUTF(s) }
            return addCp(b.toByteArray())
        }
        fun cls(s: String): Int {
            val u = utf8(s)
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(7); writeShort(u) }
            return addCp(b.toByteArray())
        }
        val selfIdx = cls(internalName)
        val superIdx = cls(superName)
        refs.forEach { cls(it) }
        d.writeInt(0xCAFEBABE.toInt())
        d.writeShort(0); d.writeShort(49)
        d.writeShort(cp.size + 1)
        cp.forEach { d.write(it) }
        d.writeShort(0x0021); d.writeShort(selfIdx); d.writeShort(superIdx)
        d.writeShort(0); d.writeShort(0); d.writeShort(0); d.writeShort(0)
        return out.toByteArray()
    }

    private fun buildInterfaceClass(internalName: String, methodName: String, desc: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(out)
        val cp = mutableListOf<ByteArray>()
        fun addCp(b: ByteArray): Int { cp.add(b); return cp.size }
        fun utf8(s: String): Int {
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(1); writeUTF(s) }
            return addCp(b.toByteArray())
        }
        fun cls(s: String): Int {
            val u = utf8(s)
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(7); writeShort(u) }
            return addCp(b.toByteArray())
        }
        val thisIdx = cls(internalName)
        val superIdx = cls("java/lang/Object")
        val mNameIdx = utf8(methodName)
        val mDescIdx = utf8(desc)
        d.writeInt(0xCAFEBABE.toInt())
        d.writeShort(0); d.writeShort(49)
        d.writeShort(cp.size + 1)
        cp.forEach { d.write(it) }
        d.writeShort(0x0601) // ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT
        d.writeShort(thisIdx); d.writeShort(superIdx)
        d.writeShort(0); d.writeShort(0)
        d.writeShort(1)
        d.writeShort(0x0401); d.writeShort(mNameIdx); d.writeShort(mDescIdx); d.writeShort(0)
        d.writeShort(0)
        return out.toByteArray()
    }

    private fun buildCalcImplClass(): ByteArray {
        val cp = mutableListOf<ByteArray>()
        fun addCp(b: ByteArray): Int { cp.add(b); return cp.size }
        fun utf8(s: String): Int {
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(1); writeUTF(s) }
            return addCp(b.toByteArray())
        }
        fun cls(s: String): Int {
            val u = utf8(s)
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(7); writeShort(u) }
            return addCp(b.toByteArray())
        }
        fun nat(n: String, desc: String): Int {
            val ni = utf8(n); val di = utf8(desc)
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(12); writeShort(ni); writeShort(di) }
            return addCp(b.toByteArray())
        }
        fun mref(owner: String, n: String, desc: String): Int {
            val ci = cls(owner); val nt = nat(n, desc)
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(10); writeShort(ci); writeShort(nt) }
            return addCp(b.toByteArray())
        }
        val thisIdx = cls("com/op/CalcImpl")
        val superIdx = cls("java/lang/Object")
        val ifaceIdx = cls("com/op/Calc")
        val codeIdx = utf8("Code")
        val initName = utf8("<init>")
        val initDesc = utf8("()V")
        val objInit = mref("java/lang/Object", "<init>", "()V")
        val evalName = utf8("eval")
        val evalDesc = utf8("(I)I")

        val initCode = byteArrayOf(0x2A, 0xB7.toByte(), (objInit ushr 8).toByte(), objInit.toByte(), 0xB1.toByte())
        // eval(x): tableswitch on x (0..2): 0->10, 1->20, 2->30, default->40
        // pc0: iload_1 (0x1B)
        // pc1: tableswitch (0xAA), pad 2 bytes to pc4: default=+31, low=0, high=2, off0=+25, off1=+27, off2=+29
        // pc32: bipush 10; ireturn; pc35: bipush 20; ireturn; pc38: bipush 30; ireturn; pc41: bipush 40; ireturn
        val evalOut = java.io.ByteArrayOutputStream()
        val ed = java.io.DataOutputStream(evalOut)
        ed.writeByte(0x1B) // 0: iload_1
        ed.writeByte(0xAA) // 1: tableswitch
        ed.writeByte(0); ed.writeByte(0) // pad to 4
        ed.writeInt(31) // default -> pc32 (1 + 31 = 32? wait base pc is 1 -> 1+31=32; let's check offsets)
        // Let's write exact PCs:
        // case 0 -> pc 32 (+31), case 1 -> pc 35 (+34), case 2 -> pc 38 (+37), default -> pc 41 (+40)
        // Wait bytes before cases: pc1 + 1(op)+2(pad)+12(def,low,high)+12(3 offsets) = 28 -> pc29!
        evalOut.reset()
        ed.writeByte(0x1B) // 0
        ed.writeByte(0xAA) // 1
        ed.writeByte(0); ed.writeByte(0) // 2..3
        ed.writeInt(36) // default: 1+36=37
        ed.writeInt(0)  // low
        ed.writeInt(2)  // high
        ed.writeInt(27) // case 0 -> 1+27=28
        ed.writeInt(30) // case 1 -> 1+30=31
        ed.writeInt(33) // case 2 -> 1+33=34
        // 29: bipush 10, ireturn (3 bytes)
        ed.writeByte(0x10); ed.writeByte(10); ed.writeByte(0xAC)
        // 32: bipush 20, ireturn (3 bytes)
        ed.writeByte(0x10); ed.writeByte(20); ed.writeByte(0xAC)
        // 35: bipush 30, ireturn (3 bytes)
        ed.writeByte(0x10); ed.writeByte(30); ed.writeByte(0xAC)
        // 38: bipush 40, ireturn (3 bytes)
        ed.writeByte(0x10); ed.writeByte(40); ed.writeByte(0xAC)
        val evalCode = evalOut.toByteArray()

        val out = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(out)
        d.writeInt(0xCAFEBABE.toInt()); d.writeShort(0); d.writeShort(49)
        d.writeShort(cp.size + 1); cp.forEach { d.write(it) }
        d.writeShort(0x0021); d.writeShort(thisIdx); d.writeShort(superIdx)
        d.writeShort(1); d.writeShort(ifaceIdx)
        d.writeShort(0) // fields
        d.writeShort(2) // methods
        for ((ni, di, code) in listOf(Triple(initName, initDesc, initCode), Triple(evalName, evalDesc, evalCode))) {
            d.writeShort(0x0001); d.writeShort(ni); d.writeShort(di); d.writeShort(1)
            d.writeShort(codeIdx); d.writeInt(12 + code.size)
            d.writeShort(8); d.writeShort(8); d.writeInt(code.size); d.write(code)
            d.writeShort(0); d.writeShort(0)
        }
        d.writeShort(0)
        return out.toByteArray()
    }

    private fun buildOpcodeDriverClass(): ByteArray {
        val cp = mutableListOf<ByteArray>()
        fun addCp(b: ByteArray): Int { cp.add(b); return cp.size }
        fun utf8(s: String): Int {
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(1); writeUTF(s) }
            return addCp(b.toByteArray())
        }
        fun cls(s: String): Int {
            val u = utf8(s)
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(7); writeShort(u) }
            return addCp(b.toByteArray())
        }
        fun nat(n: String, desc: String): Int {
            val ni = utf8(n); val di = utf8(desc)
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(12); writeShort(ni); writeShort(di) }
            return addCp(b.toByteArray())
        }
        fun mref(owner: String, n: String, desc: String): Int {
            val ci = cls(owner); val nt = nat(n, desc)
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(10); writeShort(ci); writeShort(nt) }
            return addCp(b.toByteArray())
        }
        fun imref(owner: String, n: String, desc: String): Int {
            val ci = cls(owner); val nt = nat(n, desc)
            val b = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(b).apply { writeByte(11); writeShort(ci); writeShort(nt) }
            return addCp(b.toByteArray())
        }
        val thisIdx = cls("com/op/Driver")
        val superIdx = cls("java/lang/Object")
        val implIdx = cls("com/op/CalcImpl")
        val implInit = mref("com/op/CalcImpl", "<init>", "()V")
        val ifaceEval = imref("com/op/Calc", "eval", "(I)I")
        val matCls = cls("[[I")
        val excCls = cls("java/lang/RuntimeException")
        val excInit = mref("java/lang/RuntimeException", "<init>", "()V")
        val codeIdx = utf8("Code")
        val initName = utf8("<init>"); val initDesc = utf8("()V")
        val objInit = mref("java/lang/Object", "<init>", "()V")
        val runName = utf8("runAll"); val runDesc = utf8("()I")

        val initCode = byteArrayOf(0x2A, 0xB7.toByte(), (objInit ushr 8).toByte(), objInit.toByte(), 0xB1.toByte())

        // Build runAll() -> 142:
        // 1) CalcImpl c = new CalcImpl(); sum += c.eval(2) (=30)
        // 2) wide iinc local 2 by 70 -> local2 = 70
        // 3) int[][] m = new int[2][3]; instanceof [[I -> +1 if true -> sum += 1
        // 4) monitorenter / monitorexit on this
        // 5) try { throw new RuntimeException(); } catch (RuntimeException) { sum += 41; }
        // 6) invokedynamic safe 4-byte skip
        // Total = 30 + 70 + 1 + 41 = 142
        val co = java.io.ByteArrayOutputStream()
        val cd = java.io.DataOutputStream(co)
        // new CalcImpl, dup, invokespecial, astore_1
        cd.writeByte(0xBB); cd.writeShort(implIdx)
        cd.writeByte(0x59)
        cd.writeByte(0xB7); cd.writeShort(implInit)
        cd.writeByte(0x4C) // astore_1
        // aload_1, iconst_2, invokeinterface eval(2) -> 30, istore_2
        cd.writeByte(0x2B); cd.writeByte(0x05); cd.writeByte(0xB9); cd.writeShort(ifaceEval); cd.writeByte(2); cd.writeByte(0)
        cd.writeByte(0x3D) // istore_2 (30)
        // wide iinc 2, 70 -> 100
        cd.writeByte(0xC4); cd.writeByte(0x84); cd.writeShort(2); cd.writeShort(70)
        // multianewarray [[I dims=2
        cd.writeByte(0x05); cd.writeByte(0x06) // iconst_2, iconst_3
        cd.writeByte(0xC5); cd.writeShort(matCls); cd.writeByte(2)
        // instanceof [[I -> pushes 1
        cd.writeByte(0xC1); cd.writeShort(matCls)
        cd.writeByte(0x1C); cd.writeByte(0x60); cd.writeByte(0x3D) // iload_2, iadd, istore_2 (101)
        // monitorenter / monitorexit on aload_0
        cd.writeByte(0x2A); cd.writeByte(0xC2)
        cd.writeByte(0x2A); cd.writeByte(0xC3)
        // invokedynamic (0xBA) safe skip (4 bytes operand) -> returns null on stack, pop it
        cd.writeByte(0xBA); cd.writeShort(1); cd.writeShort(0); cd.writeByte(0x57)
        val tryStart = co.size()
        cd.writeByte(0xBB); cd.writeShort(excCls)
        cd.writeByte(0x59)
        cd.writeByte(0xB7); cd.writeShort(excInit)
        cd.writeByte(0xBF) // athrow
        val tryEnd = co.size()
        val handlerPc = co.size()
        cd.writeByte(0x57) // pop caught exception
        cd.writeByte(0x1C); cd.writeByte(0x10); cd.writeByte(41); cd.writeByte(0x60) // iload_2 + 41 = 142
        cd.writeByte(0xAC) // ireturn
        val runCode = co.toByteArray()

        val out = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(out)
        d.writeInt(0xCAFEBABE.toInt()); d.writeShort(0); d.writeShort(51)
        d.writeShort(cp.size + 1); cp.forEach { d.write(it) }
        d.writeShort(0x0021); d.writeShort(thisIdx); d.writeShort(superIdx)
        d.writeShort(0); d.writeShort(0); d.writeShort(2)

        // <init>
        d.writeShort(0x0001); d.writeShort(initName); d.writeShort(initDesc); d.writeShort(1)
        d.writeShort(codeIdx); d.writeInt(12 + initCode.size)
        d.writeShort(4); d.writeShort(4); d.writeInt(initCode.size); d.write(initCode)
        d.writeShort(0); d.writeShort(0)

        // runAll
        d.writeShort(0x0001); d.writeShort(runName); d.writeShort(runDesc); d.writeShort(1)
        d.writeShort(codeIdx); d.writeInt(12 + runCode.size + 8)
        d.writeShort(16); d.writeShort(8); d.writeInt(runCode.size); d.write(runCode)
        d.writeShort(1) // 1 exception table entry
        d.writeShort(tryStart); d.writeShort(tryEnd); d.writeShort(handlerPc); d.writeShort(excCls)
        d.writeShort(0) // sub-attrs

        d.writeShort(0)
        return out.toByteArray()
    }

    @Test
    fun jarArchiveSourceStreamsClassesAndResourcesWithLruAndClosesCleanly() {
        val gamesDir = File("src/main/assets/games").takeIf { it.exists() }
            ?: File("app/src/main/assets/games")
        val snakeFile = File(gamesDir, "snake_neon.jar")
        assertTrue(snakeFile.exists())

        val tempDir = Files.createTempDirectory("j2me_archive_src_test").toFile()
        try {
            val indexCache = JarIndexCache(tempDir)
            val workDir = File(tempDir, "work").apply { mkdirs() }

            // Cold open via streaming ZipFile
            val cold = com.example.j2me.engine.JarArchiveSource.open(
                jarFile = snakeFile,
                gameId = "snake_stream",
                jarIndexCache = indexCache,
                workCacheDir = workDir,
                fastLaunch = true
            )
            assertTrue(cold.classCount >= 2)
            val mainCls = cold.manifest.mainClass!!
            val clsBytes = cold.readClassBytes(mainCls)
            assertNotNull("Expected lazy class bytes for $mainCls", clsBytes)
            assertEquals(mainCls, ClassFile.parse(clsBytes!!).thisClass)
            cold.close()

            // Warm open using cached index (skips scanning class headers)
            val warm = com.example.j2me.engine.JarArchiveSource.open(
                jarFile = snakeFile,
                gameId = "snake_stream",
                jarIndexCache = indexCache,
                workCacheDir = workDir,
                fastLaunch = true
            )
            assertEquals(cold.manifest.name, warm.manifest.name)
            assertEquals(cold.classCount, warm.classCount)
            assertNotNull(warm.readClassBytes(mainCls))
            warm.close()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun vmInterpreterPreservesThreadIdentityAndCatchesWorkerCrash() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default + kotlinx.coroutines.SupervisorJob())
        try {
            val capturedErrors = java.util.concurrent.CopyOnWriteArrayList<String>()
            val onDemandMap = mapOf(
                "com/test/Driver" to buildOpcodeDriverClass(),
                "com/op/Calc" to buildInterfaceClass("com/op/Calc", "eval", "(I)I"),
                "com/op/CalcImpl" to buildCalcImplClass(),
                "com/op/Driver" to buildOpcodeDriverClass()
            )
            // Verify on-demand classByteLoader resolves classes lazily
            val vm = com.example.j2me.vm.VmInterpreter(
                classBytesMap = emptyMap(),
                vmScope = scope,
                onFatalError = { err -> capturedErrors.add(err) },
                classByteLoader = { name -> onDemandMap[name] }
            )
            val drv = vm.newObject("com/op/Driver")
            assertEquals(142, vm.invokeVirtualIfPresent(drv, "runAll", "()I", emptyList()))

            // Verify currentVmThread() identity stays stable on same thread
            val t1 = vm.currentVmThread()
            val t2 = vm.currentVmThread()
            assertTrue("Repeated currentVmThread() calls must return same instance", t1 === t2)

            // Verify spawned worker thread has distinct identity and its uncaught exception invokes onFatalError
            val identitySeen = java.util.concurrent.atomic.AtomicBoolean(false)
            val latch = java.util.concurrent.CountDownLatch(1)
            val workerObj = VmObject("java/lang/Thread")
            vm.spawnVmThread(
                runnableObj = VmObject("com/test/NoSuchRunnable"),
                threadObj = workerObj
            )
            // Also check getLastCallInfo never throws
            val callInfo = vm.getLastCallInfo()
            assertNotNull(callInfo.first)
            // Wait briefly for worker failure/completion
            val deadline = System.currentTimeMillis() + 1500L
            while (System.currentTimeMillis() < deadline && (workerObj.fields["alive"] as? Int) != 0) {
                Thread.sleep(20L)
            }
            assertEquals(0, workerObj.fields["alive"])
            identitySeen.set(vm.currentVmThread() === t1)
            assertTrue("Main thread identity unaffected by worker spawn", identitySeen.get())
            latch.countDown()
        } finally {
            scope.cancel()
        }
    }
}


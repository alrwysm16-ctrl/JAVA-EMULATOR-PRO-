package com.example

import com.example.j2me.dex.AsmClassRewriter
import com.example.j2me.dex.ClassMetadataScanner
import com.example.j2me.dex.JarToDexConverter
import com.example.j2me.engine.CompatibilityProfile
import com.example.j2me.engine.CrashReportManager
import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.engine.EmulationConfig
import com.example.j2me.engine.GameSessionPhase
import com.example.j2me.engine.JarArchiveSource
import com.example.j2me.engine.JarIndexCache
import com.example.j2me.engine.PerGameOverride
import com.example.j2me.parser.JarPackageParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class J2meCoreUnitTest {

    @Test
    fun verifyAllTwelveCompiledJ2meJarsScanAndConvertToDex() {
        val gamesDir = File("src/main/assets/games").takeIf { it.exists() }
            ?: File("app/src/main/assets/games")
        assertTrue("Assets games directory should exist", gamesDir.exists())
        val jars = gamesDir.listFiles { f -> f.extension == "jar" }?.toList().orEmpty()
        assertEquals(12, jars.size)

        val tempFilesDir = Files.createTempDirectory("j2me_dex_all12").toFile()
        try {
            for (jarFile in jars) {
                val parsed = JarPackageParser.parseJarBytes(jarFile.readBytes())
                assertTrue("Expected non-empty classes in ${jarFile.name}", parsed.classCount >= 2)
                val mainCls = parsed.manifest.mainClass
                assertNotNull("Main class missing in ${jarFile.name}", mainCls)
                val classBytes = parsed.classes[mainCls]
                assertNotNull("Main class bytecode missing for $mainCls", classBytes)

                val meta = ClassMetadataScanner.scan(classBytes!!)
                assertNotNull("ASM scan failed for $mainCls", meta)
                assertEquals(mainCls, meta!!.thisClass)
                assertTrue("Expected startApp() in $mainCls", meta.hasStartApp)

                val rewritten = AsmClassRewriter.rewrite(classBytes)
                assertTrue("Rewritten bytecode empty for $mainCls", rewritten.size > 16)

                val dexRes = JarToDexConverter.convertClassMapToDex(
                    classMap = parsed.classes,
                    gameId = jarFile.nameWithoutExtension,
                    fingerprint = "unit",
                    filesDir = tempFilesDir
                )
                assertTrue("No DEX produced for ${jarFile.name}", dexRes.dexFiles.isNotEmpty())
                val dexFile = dexRes.dexFiles.first()
                assertTrue("DEX file must exist", dexFile.exists())
                val posixPerms = runCatching {
                    Files.getPosixFilePermissions(dexFile.toPath())
                }.getOrNull()
                if (posixPerms != null) {
                    assertFalse(
                        "DEX file must have no write bits for Android 14+ W^X",
                        posixPerms.contains(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE) ||
                            posixPerms.contains(java.nio.file.attribute.PosixFilePermission.GROUP_WRITE) ||
                            posixPerms.contains(java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE)
                    )
                } else {
                    assertFalse("DEX file must be read-only for Android 14+ W^X", dexFile.canWrite())
                }
                val magic = dexFile.inputStream().use { ByteArray(4).also { b -> it.read(b) } }
                assertEquals('d'.code.toByte(), magic[0])
                assertEquals('e'.code.toByte(), magic[1])
                assertEquals('x'.code.toByte(), magic[2])
            }
        } finally {
            JarToDexConverter.clearAllCachedDex(tempFilesDir)
            tempFilesDir.deleteRecursively()
        }
    }

    @Test
    fun asmClassRewriterRedirectsCldcBridgeAndUpgradesClassVersion() {
        // Construct a class targeting Java 1.1 (major 45) that invokes Class.getResourceAsStream and System.getProperty
        val cw = org.objectweb.asm.ClassWriter(0)
        cw.visit(Opcodes.V1_1, Opcodes.ACC_PUBLIC, "com/test/BridgeProbe", null, "java/lang/Object", null)
        val mv = cw.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "probe", "(Ljava/lang/Class;)Ljava/lang/String;", null, null)
        mv.visitCode()
        mv.visitVarInsn(Opcodes.ALOAD, 0)
        mv.visitLdcInsn("/res.dat")
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Class", "getResourceAsStream", "(Ljava/lang/String;)Ljava/io/InputStream;", false)
        mv.visitInsn(Opcodes.POP)
        mv.visitLdcInsn("microedition.platform")
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/System", "getProperty", "(Ljava/lang/String;)Ljava/lang/String;", false)
        mv.visitInsn(Opcodes.ARETURN)
        mv.visitMaxs(2, 1)
        mv.visitEnd()
        cw.visitEnd()

        val rewritten = AsmClassRewriter.rewrite(cw.toByteArray())
        val calls = mutableListOf<String>()
        var versionSeen = 0
        ClassReader(rewritten).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visit(
                version: Int,
                access: Int,
                name: String?,
                signature: String?,
                superName: String?,
                interfaces: Array<out String>?
            ) {
                versionSeen = version and 0xFFFF
            }

            override fun visitMethod(
                access: Int,
                name: String?,
                descriptor: String?,
                signature: String?,
                exceptions: Array<out String>?
            ): MethodVisitor = object : MethodVisitor(Opcodes.ASM9) {
                override fun visitMethodInsn(
                    opcode: Int,
                    owner: String?,
                    mName: String?,
                    mDesc: String?,
                    isInterface: Boolean
                ) {
                    calls.add("$owner.$mName")
                }
            }
        }, 0)

        assertTrue("Class version must be upgraded >= V1_5", versionSeen >= Opcodes.V1_5)
        assertTrue("getResourceAsStream must redirect to CldcBridge", calls.contains("com/example/j2me/cldc/CldcBridge.getResourceAsStream"))
        assertTrue("System.getProperty must redirect to CldcBridge", calls.contains("com/example/j2me/cldc/CldcBridge.getProperty"))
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
    fun reentrantLockPrimitivesWorkCleanly() {
        val lock = ReentrantLock()
        assertFalse(lock.isHeldByCurrentThread)
        lock.lock()
        assertTrue(lock.isHeldByCurrentThread)
        lock.unlock()
        assertFalse(lock.isHeldByCurrentThread)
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
        val jadRaw = "\uFEFFMIDlet-Name: Asphalt 3\r\n Street\r\n\tRules\r\nMIDlet-Vendor:\tGameloft\r\nMIDlet-1: Asphalt3, , com.gameloft.MainMidlet\r\nMIDlet-Data-Size: 8192\r\nMIDlet-Jar-URL: http://example.com/asphalt3.jar\r\n"
        val attrs = JarPackageParser.parseJadText(jadRaw)
        assertEquals("Asphalt 3StreetRules", attrs["MIDlet-Name"])
        assertEquals("Gameloft", attrs["MIDlet-Vendor"])
        assertEquals("8192", attrs["MIDlet-Data-Size"])
        assertEquals("http://example.com/asphalt3.jar", attrs["MIDlet-Jar-URL"])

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
        val innerJarOut = ByteArrayOutputStream()
        ZipOutputStream(innerJarOut).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
            zos.write("Manifest-Version: 1.0\nMIDlet-Name: Wrapped3D\nMIDlet-1: Wrapped3D, , com.test.LeafMidlet\n".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com/test/BaseMidlet.class"))
            zos.write(baseBytes)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com/test/LeafMidlet.class"))
            zos.write(childBytes)
            zos.closeEntry()
        }
        val outerZipOut = ByteArrayOutputStream()
        ZipOutputStream(outerZipOut).use { zos ->
            zos.putNextEntry(ZipEntry("readme.txt"))
            zos.write("archive".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("game/wrapped.jar"))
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
    fun jarArchiveSourceStreamsClassesAndCachesDexCleanly() {
        val gamesDir = File("src/main/assets/games").takeIf { it.exists() }
            ?: File("app/src/main/assets/games")
        val snakeFile = File(gamesDir, "snake_neon.jar")
        assertTrue(snakeFile.exists())

        val tempDir = Files.createTempDirectory("j2me_archive_src_test").toFile()
        try {
            val indexCache = JarIndexCache(tempDir)
            val workDir = File(tempDir, "work").apply { mkdirs() }

            val cold = JarArchiveSource.open(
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
            assertEquals(mainCls, ClassMetadataScanner.scan(clsBytes!!)!!.thisClass)

            val dexCold = JarToDexConverter.convertArchiveToDex(cold, "snake_stream", tempDir)
            assertFalse(dexCold.fromCache)
            assertTrue(dexCold.dexFiles.isNotEmpty())
            val dexWarm = JarToDexConverter.convertArchiveToDex(cold, "snake_stream", tempDir)
            assertTrue("Second DEX lookup should hit cache", dexWarm.fromCache)
            cold.close()

            val warm = JarArchiveSource.open(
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
            JarToDexConverter.clearAllCachedDex(tempDir)
            tempDir.deleteRecursively()
        }
    }

    private fun buildMinimalClassWithSuper(
        internalName: String,
        superName: String,
        refs: List<String>
    ): ByteArray {
        val cw = org.objectweb.asm.ClassWriter(0)
        cw.visit(Opcodes.V1_5, Opcodes.ACC_PUBLIC, internalName, null, superName, null)
        refs.forEachIndexed { idx, ref ->
            cw.visitField(Opcodes.ACC_PRIVATE, "ref$idx", "L$ref;", null, null)?.visitEnd()
        }
        cw.visitEnd()
        return cw.toByteArray()
    }

    @Test
    fun streamingDexConversionReportsLiveProgressForAllBundledJars() {
        val gamesDir = File("src/main/assets/games").takeIf { it.exists() }
            ?: File("app/src/main/assets/games")
        val jars = gamesDir.listFiles { f -> f.extension == "jar" }?.toList().orEmpty()
        assertEquals(12, jars.size)

        val tempDir = Files.createTempDirectory("j2me_stream_progress_test").toFile()
        try {
            val indexCache = JarIndexCache(tempDir)
            val workDir = File(tempDir, "work").apply { mkdirs() }
            for (jar in jars) {
                val archive = JarArchiveSource.open(
                    jarFile = jar,
                    gameId = jar.nameWithoutExtension,
                    jarIndexCache = indexCache,
                    workCacheDir = workDir,
                    fastLaunch = true
                )
                val progressTicks = mutableListOf<Pair<Int, Int>>()
                val dexRes = JarToDexConverter.convertArchiveToDex(
                    archive = archive,
                    gameId = jar.nameWithoutExtension,
                    filesDir = tempDir,
                    forceRebuild = true,
                    onProgress = { done, total -> progressTicks.add(done to total) }
                )
                archive.close()
                assertTrue("Expected live DEX progress callbacks for ${jar.name}", progressTicks.isNotEmpty())
                val last = progressTicks.last()
                assertEquals("Final progress must equal total classes for ${jar.name}", last.second, last.first)
                assertTrue("Expected valid DEX output for ${jar.name}", dexRes.dexFiles.isNotEmpty())
            }
        } finally {
            JarToDexConverter.clearAllCachedDex(tempDir)
            tempDir.deleteRecursively()
        }
    }
}

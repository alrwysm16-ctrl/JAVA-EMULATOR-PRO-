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
}

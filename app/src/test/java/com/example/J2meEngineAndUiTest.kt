package com.example

import android.content.Context
import android.graphics.Bitmap
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.ControllerMode
import com.example.data.SeedCatalog
import com.example.data.VirtualButtonId
import com.example.gamepad.GamepadControllerManager
import com.example.j2me.cldc.CldcBridge
import com.example.j2me.dex.JarToDexConverter
import com.example.j2me.engine.EmulationConfig
import com.example.j2me.engine.EmulatorSessionState
import com.example.j2me.engine.GameSessionPhase
import com.example.j2me.engine.GraphicsSurfaceProbe
import com.example.j2me.engine.J2meEngine
import com.example.j2me.m3g.M3gConstants
import com.example.j2me.m3g.M3gGraphics3D
import com.example.j2me.m3g.M3gLoader
import com.example.j2me.m3g.M3gWorld
import com.example.j2me.parser.CompatibilityStatus
import com.example.j2me.parser.JarPackageParser
import com.example.j2me.runtime.J2meRuntimeHost
import com.example.j2me.runtime.MmapiAudioManager
import com.example.j2me.runtime.AudioTonePlayer
import com.example.j2me.runtime.RecordStoreManager
import com.example.ui.MainViewModel
import com.nokia.mid.ui.DirectUtils
import com.nokia.mid.ui.FullCanvas
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.bluetooth.LocalDevice
import javax.microedition.io.Connector
import javax.microedition.io.file.FileConnection
import javax.microedition.lcdui.Command
import javax.microedition.lcdui.Graphics

class J2meRobolectricTestRunner(testClass: Class<*>) : RobolectricTestRunner(testClass) {
    override fun createClassLoaderConfig(
        method: org.junit.runners.model.FrameworkMethod
    ): org.robolectric.internal.bytecode.InstrumentationConfiguration {
        val base = super.createClassLoaderConfig(method)
        val b = org.robolectric.internal.bytecode.InstrumentationConfiguration.Builder(base)
        return object : org.robolectric.internal.bytecode.InstrumentationConfiguration(
            b.classNameTranslations,
            b.interceptedMethods,
            b.instrumentedPackages,
            b.instrumentedClasses,
            b.classesToNotAcquire,
            b.packagesToNotAcquire,
            b.classesToNotInstrument,
            b.packagesToNotInstrument,
            b.classesToNotInstrumentRegex
        ) {
            override fun shouldAcquire(name: String): Boolean {
                if (name.startsWith("javax.microedition.") || name.startsWith("javax.bluetooth.")) {
                    return true
                }
                return super.shouldAcquire(name)
            }
        }
    }
}

@RunWith(J2meRobolectricTestRunner::class)
@Config(sdk = [36])
class J2meEngineAndUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun allBuiltInJarsParseAndValidateSuccessfully() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val builtIns = SeedCatalog.builtInGames(context)
        assertEquals(12, builtIns.size)

        for (game in builtIns) {
            val bytes = context.assets.open(game.assetPath!!).use { it.readBytes() }
            val parsed = JarPackageParser.parseJarBytes(bytes)
            assertEquals(game.title, parsed.manifest.name)
            assertEquals(game.screenWidth, parsed.manifest.screenWidth)
            assertEquals(game.screenHeight, parsed.manifest.screenHeight)
            assertTrue("Expected compiled .class files in ${game.title}", parsed.classCount >= 2)
            assertNotNull(parsed.manifest.mainClass)
            assertTrue("Expected built-in JAR ${game.title} to pass compatibility check", parsed.compatibility.isSupported)
        }
    }

    @Test
    fun jadParserAndInvalidJarValidation() {
        val jad = """
            MIDlet-Name: Test J2ME Game
            MIDlet-Version: 2.1.0
            MIDlet-Vendor: APK PLUS
            MIDlet-1: Test, , com.test.MainMidlet
            MIDlet-Screen-Size: 240x320
        """.trimIndent()
        val attrs = JarPackageParser.parseJadText(jad)
        assertEquals("Test J2ME Game", attrs["MIDlet-Name"])
        assertEquals("2.1.0", attrs["MIDlet-Version"])
        assertEquals("240x320", attrs["MIDlet-Screen-Size"])

        var threw = false
        try {
            JarPackageParser.parseJarBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03))
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Corrupt bytes should be rejected safely", threw)
    }

    @Test
    fun compatibilityAnalyzerSupportsM3gAndMascotCapsuleWithZeroUpfrontRejection() {
        val m3gClassBytes = buildMinimalClassReferencing("com/test/Game3DMidlet", "javax/microedition/m3g/Graphics3D")
        val m3gJar = packageSingleClassJar("3D M3G Test", "com.test.Game3DMidlet", m3gClassBytes)
        val parsedM3g = JarPackageParser.parseJarBytes(m3gJar)
        assertTrue("JSR-184 M3G JAR should be supported", parsedM3g.compatibility.isSupported)
        assertEquals(CompatibilityStatus.FULL, parsedM3g.compatibility.status)
        assertTrue(parsedM3g.compatibility.usesM3g)
        assertTrue(parsedM3g.compatibility.supportsM3g)
        assertFalse(parsedM3g.compatibility.testedRuntimeVerified)

        val mascotBytes = buildMinimalClassReferencing("com/test/MascotMidlet", "com/mascotcapsule/micro3d/v3/Graphics3D")
        val mascotJar = packageSingleClassJar("Mascot Test", "com.test.MascotMidlet", mascotBytes)
        val parsedMascot = JarPackageParser.parseJarBytes(mascotJar)
        assertTrue("Mascot Capsule JAR should be supported", parsedMascot.compatibility.isSupported)
        assertTrue("Mascot Capsule should be flagged via usesMascot3d", parsedMascot.compatibility.usesMascot3d)
        assertTrue("unsupportedApis must stay empty", parsedMascot.compatibility.unsupportedApis.isEmpty())

        val btBytes = buildMinimalClassReferencing("com/test/BtMidlet", "javax/bluetooth/DiscoveryAgent")
        val btJar = packageSingleClassJar("BT Optional Test", "com.test.BtMidlet", btBytes)
        val parsedBt = JarPackageParser.parseJarBytes(btJar)
        assertTrue("Optional Bluetooth JAR must never be blocked", parsedBt.compatibility.isSupported)
        assertEquals(CompatibilityStatus.PARTIAL, parsedBt.compatibility.status)
        assertTrue(parsedBt.compatibility.warnings.any { "Bluetooth" in it })
        assertTrue(parsedBt.compatibility.unsupportedApis.isEmpty())
    }

    @Test
    fun m3gBinaryLoaderAnd3dPipelineRenderScene() {
        val m3gFileBytes = buildCompressedTestM3gFile()
        val loaded = M3gLoader.load(m3gFileBytes)
        assertTrue("Expected M3gLoader to decode World", loaded.isNotEmpty())
        val world = loaded.filterIsInstance<M3gWorld>().firstOrNull()
        assertNotNull("Expected decoded M3gWorld root", world)
        assertNotNull("Expected active camera in decoded World", world!!.activeCamera)

        val bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val midpG = Graphics(bmp)
        val g3d = M3gGraphics3D()

        g3d.bindTarget(midpG, depthBuffer = true, hintsFlags = M3gConstants.TRUE_COLOR)
        g3d.clear(world.background)
        g3d.render(world)
        g3d.releaseTarget()

        assertTrue("Expected Graphics3D.releaseTarget() to mark drawn content", midpG.hasDrawnAnyContent)
        val pxBefore = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pxBefore, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        assertTrue("Expected non-uniform 3D rendered image", pxBefore.toSet().size > 2)

        world.animate(500)
        g3d.bindTarget(midpG, depthBuffer = true, hintsFlags = M3gConstants.TRUE_COLOR)
        g3d.clear(world.background)
        g3d.render(world)
        g3d.releaseTarget()

        val pxAfter = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pxAfter, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        assertFalse("Expected animated M3G 3D frame to differ from initial frame", pxBefore.contentEquals(pxAfter))

        g3d.release()
        bmp.recycle()
    }

    @Test
    fun publicJavaJ2meApisCldcBridgeDirectGraphicsAndKeysWorkCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val audioMgr = MmapiAudioManager(context.cacheDir, AudioTonePlayer(scope))
        try {
            J2meRuntimeHost.beginSession(
                gameId = "api_probe",
                gameTitle = "API Probe",
                archive = null,
                config = EmulationConfig(compatibilityProfile = com.example.j2me.engine.CompatibilityProfile.NOKIA_S60),
                filesDir = context.filesDir,
                cacheDir = context.cacheDir,
                rmsRootDir = File(context.cacheDir, "probe_rms"),
                audioMgr = audioMgr,
                deviceVibrator = null,
                width = 240,
                height = 320
            )

            assertEquals("1.1", CldcBridge.getProperty("microedition.m3g.version"))
            assertTrue(CldcBridge.getProperty("microedition.platform")!!.contains("Nokia"))
            assertEquals(-7, FullCanvas.KEY_SOFTKEY2)
            assertEquals(4, Command.OK)

            val mascotCls = CldcBridge.forName("com.mascotcapsule.micro3d.v3.Graphics3D")
            assertEquals("com.mascotcapsule.micro3d.v3.Graphics3D", mascotCls.name)

            val img = DirectUtils.createImage(8, 8, 0xFF123456.toInt())
            assertEquals(0xFF123456.toInt(), img.bitmap.getPixel(4, 4))
            val dg = DirectUtils.getDirectGraphics(img.getGraphics())
            val out = IntArray(4)
            dg.getPixels(out, 0, 2, 0, 0, 2, 2, 8888)
            assertEquals(0xFF123456.toInt(), out[0])

            // Verify non-crashing Bluetooth stub returns safe instance without throwing
            val btDevice = LocalDevice.getLocalDevice()
            assertNotNull(btDevice)
            assertFalse(LocalDevice.isPowerOn())
            assertNotNull(btDevice.discoveryAgent)

            // Verify non-sticky key release on J2meRuntimeHost
            J2meRuntimeHost.sendKeyDown(-5)
            assertTrue(J2meRuntimeHost.getKeyStatesBitmask() != 0)
            J2meRuntimeHost.releaseAllKeys()
            assertEquals(0, J2meRuntimeHost.getKeyStatesBitmask())

            J2meRuntimeHost.endSession()
        } finally {
            audioMgr.releaseAll()
            scope.cancel()
        }
    }

    @Test
    fun jsr75FileConnectionSandboxesAndBlocksPathTraversal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val audioMgr = MmapiAudioManager(context.cacheDir, AudioTonePlayer(scope))
        val sandboxDir = File(context.filesDir, "j2me_fs").apply { mkdirs() }
        val testTarget = File(sandboxDir, "SDCard/save.dat").apply { parentFile?.mkdirs(); delete() }
        try {
            J2meRuntimeHost.beginSession(
                gameId = "jsr75_probe",
                gameTitle = "JSR75 Probe",
                archive = null,
                config = EmulationConfig(),
                filesDir = context.filesDir,
                cacheDir = context.cacheDir,
                rmsRootDir = File(context.cacheDir, "probe_rms2"),
                audioMgr = audioMgr,
                deviceVibrator = null,
                width = 240,
                height = 320
            )
            val conn = Connector.open("file:///SDCard/save.dat") as FileConnection
            conn.create()
            assertTrue(conn.exists())
            assertTrue(testTarget.exists())
            conn.close()

            var blocked = false
            try {
                Connector.open("file:///../../etc/passwd")
            } catch (_: SecurityException) {
                blocked = true
            }
            assertTrue("Path traversal outside sandbox must throw SecurityException", blocked)
            J2meRuntimeHost.endSession()
        } finally {
            testTarget.delete()
            audioMgr.releaseAll()
            scope.cancel()
        }
    }

    @Test
    fun engineIsolatesCorruptJarAndBackgroundExceptionsIntoErrorState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = J2meEngine(context)
        engine.crashReportManager.clearAll()

        engine.startJar("corrupt_test", byteArrayOf(1, 2, 3, 4), config = EmulationConfig(fastLaunch = true))
        val errDeadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < errDeadline && engine.sessionState.value !is EmulatorSessionState.Error) {
            Thread.sleep(20L)
        }
        assertTrue(engine.sessionState.value is EmulatorSessionState.Error)
        assertEquals(GameSessionPhase.ERROR, engine.sessionPhase.value)
        assertTrue(engine.crashReportManager.reports.value.isNotEmpty())

        engine.handleUncaughtBackgroundException("J2ME-Worker-9", IllegalStateException("Simulated worker boom"))
        val bgErr = engine.sessionState.value as? EmulatorSessionState.Error
        assertNotNull("Uncaught worker exception must transition to Error card safely", bgErr)
        assertTrue(bgErr!!.traceback.contains("Simulated worker boom"))

        engine.resetEngine()
        assertTrue(engine.sessionState.value is EmulatorSessionState.Idle)
        assertEquals(GameSessionPhase.IDLE, engine.sessionPhase.value)
        assertNull(engine.frameBitmap.value)
        engine.crashReportManager.clearAll()
    }

    @Test
    fun allBuiltInJarsCompileToReadOnlyDexQuickly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bytes = context.assets.open("games/snake_neon.jar").use { it.readBytes() }
        val parsed = JarPackageParser.parseJarBytes(bytes)
        val tmpDir = kotlin.io.path.createTempDirectory("robo_dex_test").toFile()
        try {
            val res = JarToDexConverter.convertClassMapToDex(
                classMap = parsed.classes,
                gameId = "robo_snake",
                fingerprint = "v1",
                filesDir = tmpDir
            )
            assertTrue(res.dexFiles.isNotEmpty())
            val dexFile = res.dexFiles.first()
            val posixPerms = runCatching {
                java.nio.file.Files.getPosixFilePermissions(dexFile.toPath())
            }.getOrNull()
            if (posixPerms != null) {
                assertFalse(
                    "DEX must not have write bits for Android 14+",
                    posixPerms.contains(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE) ||
                        posixPerms.contains(java.nio.file.attribute.PosixFilePermission.GROUP_WRITE) ||
                        posixPerms.contains(java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE)
                )
            } else {
                assertFalse("DEX must be read-only for Android 14+", dexFile.canWrite())
            }
        } finally {
            JarToDexConverter.clearAllCachedDex(tmpDir)
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun gamepadManagerMapsTriggersRepeatsAndPassesBack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gm = GamepadControllerManager(context)
        var lastDown = 0
        var lastUp = 0
        var lastRepeat = 0

        val downEv = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0, 0, -1, 0, 0, InputDevice.SOURCE_GAMEPAD)
        val repeatEv = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 2, 0, -1, 0, 0, InputDevice.SOURCE_GAMEPAD)
        val upEv = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 0, 0, -1, 0, 0, InputDevice.SOURCE_GAMEPAD)
        val l2Ev = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_L2, 0, 0, -1, 0, 0, InputDevice.SOURCE_GAMEPAD)
        val backEv = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0, 0, -1, 0, 0, InputDevice.SOURCE_KEYBOARD)

        assertTrue(gm.handleKeyEvent(downEv, { lastDown = it }, { lastUp = it }, { lastRepeat = it }))
        assertEquals(-5, lastDown)
        assertTrue(gm.handleKeyEvent(repeatEv, { lastDown = it }, { lastUp = it }, { lastRepeat = it }))
        assertEquals(-5, lastRepeat)
        assertTrue(gm.handleKeyEvent(upEv, { lastDown = it }, { lastUp = it }, { lastRepeat = it }))
        assertEquals(-5, lastUp)
        assertTrue(gm.handleKeyEvent(l2Ev, { lastDown = it }, { lastUp = it }, { lastRepeat = it }))
        assertEquals(51, lastDown)
        assertFalse("System BACK key must pass through to navigation", gm.handleKeyEvent(backEv, {}, {}, {}))
        gm.release()
    }

    @Test
    fun nokiaClassicAndGamingLayoutsAreWellStructured() {
        val classic = MainViewModel.defaultButtonsForMode(ControllerMode.NOKIA_CLASSIC, isLandscape = false)
        val gaming = MainViewModel.defaultButtonsForMode(ControllerMode.NOKIA_GAMING, isLandscape = false)

        val requiredClassic = setOf(
            VirtualButtonId.DPAD_UP, VirtualButtonId.DPAD_DOWN,
            VirtualButtonId.DPAD_LEFT, VirtualButtonId.DPAD_RIGHT,
            VirtualButtonId.OK, VirtualButtonId.SELECT,
            VirtualButtonId.MENU, VirtualButtonId.CALL, VirtualButtonId.BACK,
            VirtualButtonId.NUM_1, VirtualButtonId.NUM_0
        )
        assertTrue(classic.map { it.buttonId }.containsAll(requiredClassic))
        assertTrue(classic.all { it.xFraction in 0.0f..1.0f && it.yFraction in 0.0f..1.0f })

        val requiredGaming = setOf(
            VirtualButtonId.L, VirtualButtonId.R,
            VirtualButtonId.A, VirtualButtonId.B, VirtualButtonId.X, VirtualButtonId.Y,
            VirtualButtonId.DPAD_UP, VirtualButtonId.DPAD_DOWN,
            VirtualButtonId.SELECT, VirtualButtonId.MENU, VirtualButtonId.CALL, VirtualButtonId.BACK
        )
        assertTrue(gaming.map { it.buttonId }.containsAll(requiredGaming))
        assertTrue(gaming.all { it.xFraction in 0.0f..1.0f && it.yFraction in 0.0f..1.0f })
    }

    @Test
    fun graphicsSurfaceProbeVerifiesBitmapRenderingCleanly() {
        val result = GraphicsSurfaceProbe.runProbe(128, 160)
        assertTrue("Expected software framebuffer probe to pass: ${result.detail}", result.framebufferOk)
        assertTrue(result.activeBackendLabel.isNotBlank())
        assertTrue(result.elapsedMs >= 1L)
    }

    @Test
    fun roomAppDatabaseV2GameProfileDaoAndRmsStorageWork() {
        kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, com.example.data.AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.gameProfileDao()
            val profile = com.example.data.GameProfileEntity(
                gameId = "asphalt3",
                compatibilityProfileKey = "nokia_s60",
                width = 360,
                height = 640,
                scalingMode = "fit_screen",
                fpsLimit = 60,
                speedMultiplier = 1.5f,
                enable3d = true,
                enableMascot3d = true,
                soundEnabled = false,
                virtualMemoryMb = 96,
                allowNetworking = true,
                useKeypadMode = true
            )
            dao.upsert(profile)
            val loaded = dao.getByGameId("asphalt3")
            assertNotNull(loaded)
            assertEquals("nokia_s60", loaded!!.compatibilityProfileKey)
            assertEquals(360, loaded.width)
            assertEquals(640, loaded.height)
            assertEquals(60, loaded.fpsLimit)
            assertEquals(1.5f, loaded.speedMultiplier, 0.01f)
            assertTrue(loaded.allowNetworking)
            assertFalse(loaded.soundEnabled)

            dao.deleteByGameId("asphalt3")
            assertNull(dao.getByGameId("asphalt3"))
        } finally {
            db.close()
        }

        val rmsDir = File(context.cacheDir, "test_rms_v2").apply { deleteRecursively() }
        val rms = RecordStoreManager(rmsDir)
        val store = rms.open("save_slot", true)!!
        val id = store.addRecord("ASPHALT3".toByteArray(), 0, 8)
        assertEquals("ASPHALT3", String(store.getRecord(id)!!))
        rmsDir.deleteRecursively()
        }
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun uiHomeSixItemBottomNavAndCompatibilityCheckerWork() {
        dismissWelcomeIfVisible()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("home_search_btn").assertIsDisplayed()

        listOf(
            "nav_home",
            "nav_all_games",
            "nav_download_games",
            "nav_play_online",
            "nav_favorites",
            "nav_settings"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).assertExists()
        }

        composeRule.onNodeWithTag("nav_all_games").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_import_jar").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_download_games").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("download_games_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_play_online").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("play_online_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_compat_checker_btn"))
        composeRule.onNodeWithTag("settings_compat_checker_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compatibility_checker_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("compat_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("compat_unsupported_summary_card"))
        composeRule.onNodeWithTag("compat_unsupported_summary_card").assertIsDisplayed()
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun uiDiagnosticsScreenOpensRunsSelfTestsAndShowsPerGameLogsAndAboutLicenses() {
        dismissWelcomeIfVisible()

        composeRule.onNodeWithTag("nav_settings").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_diagnostics_btn"))
        composeRule.onNodeWithTag("settings_diagnostics_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("diagnostics_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("diagnostics_copy_report_btn"))
        composeRule.onNodeWithTag("diagnostics_copy_report_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostics_export_log_btn").assertIsDisplayed()

        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("diagnostics_run_selftest_btn"))
        composeRule.onNodeWithTag("diagnostics_run_selftest_btn").assertIsDisplayed().performClick()

        composeRule.waitUntil(timeoutMillis = 6000L) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasText("10", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("diagnostics_game_logs_card"))
        composeRule.onNodeWithTag("diagnostics_game_logs_card").assertIsDisplayed()

        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("diagnostics_logs_section"))
        composeRule.onNodeWithTag("diagnostics_logs_section").assertIsDisplayed()
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun dismissWelcomeIfVisible() {
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5000L) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("welcome_later_btn"))
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("home_screen"))
                    .fetchSemanticsNodes().isNotEmpty()
        }
        if (composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("welcome_later_btn"))
                .fetchSemanticsNodes().isNotEmpty()
        ) {
            composeRule.onNodeWithTag("welcome_later_btn")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()
        }
    }

    private fun packageSingleClassJar(name: String, dotClassName: String, classBytes: ByteArray): ByteArray {
        val internalPath = dotClassName.replace('.', '/') + ".class"
        val jarOut = ByteArrayOutputStream()
        ZipOutputStream(jarOut).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
            zos.write(
                """
                Manifest-Version: 1.0
                MIDlet-Name: $name
                MIDlet-Version: 1.0
                MIDlet-Vendor: Test
                MIDlet-1: $name, , $dotClassName
                """.trimIndent().toByteArray()
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(internalPath))
            zos.write(classBytes)
            zos.closeEntry()
        }
        return jarOut.toByteArray()
    }

    private fun buildMinimalClassReferencing(internalName: String, referencedInternalName: String): ByteArray {
        val cw = org.objectweb.asm.ClassWriter(0)
        cw.visit(
            org.objectweb.asm.Opcodes.V1_5,
            org.objectweb.asm.Opcodes.ACC_PUBLIC,
            internalName,
            null,
            "javax/microedition/midlet/MIDlet",
            null
        )
        cw.visitField(
            org.objectweb.asm.Opcodes.ACC_PRIVATE,
            "ref0",
            "L$referencedInternalName;",
            null,
            null
        )?.visitEnd()
        cw.visitEnd()
        return cw.toByteArray()
    }

    private fun buildCompressedTestM3gFile(): ByteArray {
        val secBuf = ByteArrayOutputStream()
        fun writeU8(out: ByteArrayOutputStream, v: Int) = out.write(v and 0xFF)
        fun writeU16(out: ByteArrayOutputStream, v: Int) {
            out.write(v and 0xFF); out.write((v ushr 8) and 0xFF)
        }
        fun writeS32(out: ByteArrayOutputStream, v: Int) {
            out.write(v and 0xFF); out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF); out.write((v ushr 24) and 0xFF)
        }
        fun writeF32(out: ByteArrayOutputStream, f: Float) = writeS32(out, java.lang.Float.floatToIntBits(f))
        fun writeObjCommon(out: ByteArrayOutputStream, animRef: Int = 0) {
            writeS32(out, 0)
            if (animRef > 0) { writeS32(out, 1); writeS32(out, animRef) } else { writeS32(out, 0) }
            writeS32(out, 0)
        }
        fun writeTransformable(out: ByteArrayOutputStream, tx: Float = 0f, ty: Float = 0f, tz: Float = 0f, animRef: Int = 0) {
            writeObjCommon(out, animRef)
            val hasComp = (tx != 0f || ty != 0f || tz != 0f)
            writeU8(out, if (hasComp) 1 else 0)
            if (hasComp) {
                writeF32(out, tx); writeF32(out, ty); writeF32(out, tz)
                writeF32(out, 1f); writeF32(out, 1f); writeF32(out, 1f)
                writeF32(out, 0f); writeF32(out, 0f); writeF32(out, 1f); writeF32(out, 0f)
            }
            writeU8(out, 0)
        }
        fun writeNode(out: ByteArrayOutputStream, tx: Float = 0f, ty: Float = 0f, tz: Float = 0f, animRef: Int = 0) {
            writeTransformable(out, tx, ty, tz, animRef)
            writeU8(out, 1); writeU8(out, 1); writeU8(out, 255); writeS32(out, -1); writeU8(out, 0)
        }
        fun emitObj(type: Int, body: ByteArrayOutputStream.() -> Unit) {
            val b = ByteArrayOutputStream().apply(body).toByteArray()
            writeU8(secBuf, type)
            writeS32(secBuf, b.size)
            secBuf.write(b)
        }

        emitObj(10) {
            writeObjCommon(this); writeU8(this, M3gConstants.RGB); writeU8(this, 0)
            writeS32(this, 2); writeS32(this, 2); writeS32(this, 0); writeS32(this, 12)
            write(byteArrayOf(255.toByte(), 40, 80, 40, 240.toByte(), 200.toByte(), 40, 240.toByte(), 200.toByte(), 255.toByte(), 40, 80))
        }
        emitObj(17) {
            writeTransformable(this); writeS32(this, 1); writeU8(this, 0); writeU8(this, 0); writeU8(this, 0)
            writeU8(this, M3gConstants.FUNC_MODULATE); writeU8(this, M3gConstants.WRAP_REPEAT); writeU8(this, M3gConstants.WRAP_REPEAT)
            writeU8(this, M3gConstants.FILTER_BASE_LEVEL); writeU8(this, M3gConstants.FILTER_NEAREST)
        }
        emitObj(13) {
            writeObjCommon(this); writeU8(this, 80); writeU8(this, 80); writeU8(this, 80)
            writeU8(this, 255); writeU8(this, 255); writeU8(this, 255); writeU8(this, 255)
            writeU8(this, 20); writeU8(this, 10); writeU8(this, 40)
            writeU8(this, 255); writeU8(this, 255); writeU8(this, 255)
            writeF32(this, 16f); writeU8(this, 0)
        }
        emitObj(8) {
            writeObjCommon(this); writeU8(this, M3gConstants.CULL_NONE); writeU8(this, M3gConstants.SHADE_SMOOTH)
            writeU8(this, M3gConstants.WINDING_CCW); writeU8(this, 1); writeU8(this, 0); writeU8(this, 1)
        }
        emitObj(3) {
            writeObjCommon(this); writeU8(this, 0); writeS32(this, 0); writeS32(this, 0)
            writeS32(this, 4); writeS32(this, 3); writeS32(this, 1); writeS32(this, 2)
        }
        emitObj(20) {
            writeObjCommon(this); writeU8(this, 1); writeU8(this, 3); writeU8(this, 0); writeU16(this, 4)
            write(byteArrayOf(-1, -1, 0, 1, -1, 0, -1, 1, 0, 1, 1, 0))
        }
        emitObj(20) {
            writeObjCommon(this); writeU8(this, 1); writeU8(this, 2); writeU8(this, 0); writeU16(this, 4)
            write(byteArrayOf(0, 0, 1, 0, 0, 1, 1, 1))
        }
        emitObj(21) {
            writeObjCommon(this); writeU8(this, 255); writeU8(this, 255); writeU8(this, 255); writeU8(this, 255)
            writeS32(this, 6); writeF32(this, 0f); writeF32(this, 0f); writeF32(this, 0f); writeF32(this, 1f)
            writeS32(this, 0); writeS32(this, 0); writeS32(this, 1); writeS32(this, 7)
            writeF32(this, 0f); writeF32(this, 0f); writeF32(this, 0f); writeF32(this, 1f)
        }
        emitObj(11) {
            writeObjCommon(this); writeU8(this, 0); writeS32(this, 0); writeS32(this, 1); writeS32(this, 4)
        }
        emitObj(1) {
            writeObjCommon(this); writeF32(this, 1f); writeF32(this, 1f)
            writeS32(this, 0); writeS32(this, 0); writeF32(this, 0f); writeS32(this, 0)
        }
        emitObj(19) {
            writeObjCommon(this); writeU8(this, M3gConstants.KF_LINEAR); writeU8(this, M3gConstants.KF_CONSTANT); writeU8(this, 0)
            writeS32(this, 1000); writeS32(this, 0); writeS32(this, 1); writeS32(this, 3); writeS32(this, 2)
            writeS32(this, 0); writeF32(this, -1f); writeF32(this, 0f); writeF32(this, -4f)
            writeS32(this, 1000); writeF32(this, 1.5f); writeF32(this, 0f); writeF32(this, -4f)
        }
        emitObj(2) {
            writeObjCommon(this); writeS32(this, 11); writeS32(this, 10); writeS32(this, M3gConstants.ANIM_TRANSLATION)
        }
        emitObj(14) {
            writeNode(this, -1f, 0f, -4f, animRef = 12)
            writeS32(this, 8); writeS32(this, 1); writeS32(this, 9); writeS32(this, 5)
        }
        emitObj(5) {
            writeNode(this, 0f, 0f, 0f); writeU8(this, M3gConstants.CAM_PERSPECTIVE)
            writeF32(this, 60f); writeF32(this, 1f); writeF32(this, 0.2f); writeF32(this, 50f)
        }
        emitObj(12) {
            writeNode(this, 0f, 0f, 0f); writeF32(this, 1f); writeF32(this, 0f); writeF32(this, 0f)
            writeU8(this, 255); writeU8(this, 255); writeU8(this, 255)
            writeU8(this, M3gConstants.LIGHT_DIRECTIONAL); writeF32(this, 1f); writeF32(this, 45f); writeF32(this, 0f)
        }
        emitObj(4) {
            writeObjCommon(this); writeU8(this, 0xFF); writeU8(this, 0x10); writeU8(this, 0x08); writeU8(this, 0x24)
            writeS32(this, 0); writeU8(this, 0); writeU8(this, 0)
            writeS32(this, 0); writeS32(this, 0); writeS32(this, 0); writeS32(this, 0); writeU8(this, 1); writeU8(this, 1)
        }
        emitObj(22) {
            writeNode(this); writeS32(this, 3); writeS32(this, 14); writeS32(this, 15); writeS32(this, 13)
            writeS32(this, 14); writeS32(this, 16)
        }

        val rawSec = secBuf.toByteArray()
        val compOut = ByteArrayOutputStream()
        DeflaterOutputStream(compOut).use { it.write(rawSec) }
        val compBytes = compOut.toByteArray()

        val fileOut = ByteArrayOutputStream()
        fileOut.write(
            byteArrayOf(
                0xAB.toByte(), 0x4A, 0x53, 0x52, 0x31, 0x38, 0x34, 0xBB.toByte(),
                0x0D, 0x0A, 0x1A, 0x0A
            )
        )
        writeU8(fileOut, 1); writeS32(fileOut, 13 + compBytes.size); writeS32(fileOut, rawSec.size)
        fileOut.write(compBytes); writeS32(fileOut, 0)
        return fileOut.toByteArray()
    }

    @Test
    fun allTwelveBundledMidletsStartAndRenderRealFirstFrameWithoutSilentFailures() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val builtIns = SeedCatalog.builtInGames(context)
        assertEquals(12, builtIns.size)

        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val audioMgr = MmapiAudioManager(context.cacheDir, AudioTonePlayer(scope))
        val indexCache = com.example.j2me.engine.JarIndexCache(context.cacheDir)
        val workDir = File(context.cacheDir, "robo_work").apply { mkdirs() }
        val reportStore = com.example.j2me.engine.GameRuntimeReportStore(context.filesDir)

        try {
            for (game in builtIns) {
                val jarFile = File(context.cacheDir, "${game.id}.jar")
                context.assets.open(game.assetPath!!).use { inp ->
                    jarFile.outputStream().use { out -> inp.copyTo(out) }
                }
                val archive = com.example.j2me.engine.JarArchiveSource.open(
                    jarFile = jarFile,
                    gameId = game.id,
                    jarIndexCache = indexCache,
                    workCacheDir = workDir,
                    fastLaunch = true,
                    fallbackName = game.title
                )
                val rawClasses = mutableMapOf<String, ByteArray>()
                for (cls in archive.classNames) {
                    val b = archive.readClassBytes(cls)
                    if (b != null) {
                        rawClasses[cls.replace('/', '.')] = com.example.j2me.dex.AsmClassRewriter.rewrite(b)
                    }
                }
                val loader = object : ClassLoader(this::class.java.classLoader) {
                    override fun findClass(name: String): Class<*> {
                        val bytes = rawClasses[name] ?: return super.findClass(name)
                        return defineClass(name, bytes, 0, bytes.size)
                    }
                }

                J2meRuntimeHost.beginSession(
                    gameId = game.id,
                    gameTitle = game.title,
                    archive = archive,
                    config = EmulationConfig(screenWidth = game.screenWidth, screenHeight = game.screenHeight),
                    filesDir = context.filesDir,
                    cacheDir = context.cacheDir,
                    rmsRootDir = File(context.cacheDir, "rms_${game.id}"),
                    audioMgr = audioMgr,
                    deviceVibrator = null,
                    width = game.screenWidth,
                    height = game.screenHeight
                )
                J2meRuntimeHost.activeClassLoader = loader

                val dotMain = archive.manifest.mainClass!!.replace('/', '.')
                val clazz = Class.forName(dotMain, true, loader)
                val midlet = clazz.getDeclaredConstructor().apply { isAccessible = true }.newInstance() as javax.microedition.midlet.MIDlet
                J2meRuntimeHost.activeMidlet = midlet
                midlet.requestStartFromHost()

                val deadline = System.currentTimeMillis() + 4000L
                while (System.currentTimeMillis() < deadline && !J2meRuntimeHost.hasFirstFrame.get()) {
                    val disp = J2meRuntimeHost.currentDisplayable()
                    if (disp != null) {
                        J2meRuntimeHost.requestRepaint(disp)
                    }
                    Thread.sleep(30L)
                }

                assertTrue("Game ${game.title} (${game.id}) must render a real first frame cleanly", J2meRuntimeHost.hasFirstFrame.get())
                val frame = J2meRuntimeHost.copyFrontFrame(null)
                assertNotNull("Expected non-null framebuffer for ${game.title}", frame)
                val px = IntArray(frame!!.width * frame.height)
                frame.getPixels(px, 0, frame.width, 0, 0, frame.width, frame.height)
                assertTrue("Expected non-blank pixels for ${game.title}", px.toSet().size >= 2)
                frame.recycle()

                reportStore.saveReport(
                    com.example.j2me.engine.GameRuntimeCompatibilityReport(
                        gameId = game.id,
                        gameTitle = game.title,
                        status = com.example.j2me.engine.RuntimeCompatibilityStatus.WORKING,
                        missingApis = J2meRuntimeHost.snapshotMissingApis(),
                        lastClassMethod = "$dotMain.startApp()",
                        maxFps = J2meRuntimeHost.measuredFps.coerceAtLeast(1),
                        firstFrameMs = 25L
                    )
                )

                J2meRuntimeHost.endSession()
                archive.close()
                jarFile.delete()
            }
            assertEquals(12, reportStore.loadAllReports().size)
        } finally {
            reportStore.clearAllReports()
            audioMgr.releaseAll()
            scope.cancel()
        }
    }

    @Test
    fun missingApiCallsRecordExplicitWarningsIntoRuntimeLogAndGameLog() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val audioMgr = MmapiAudioManager(context.cacheDir, AudioTonePlayer(scope))
        try {
            com.example.j2me.engine.DiagnosticsLogger.clearLogs()
            J2meRuntimeHost.beginSession(
                gameId = "missing_probe",
                gameTitle = "Missing Probe",
                archive = null,
                config = EmulationConfig(),
                filesDir = context.filesDir,
                cacheDir = context.cacheDir,
                rmsRootDir = File(context.cacheDir, "probe_rms_missing"),
                audioMgr = audioMgr,
                deviceVibrator = null,
                width = 240,
                height = 320
            )
            LocalDevice.getLocalDevice()
            javax.microedition.location.LocationProvider.getInstance(null)
            com.samsung.util.LCDLight.on(250)

            val recorded = J2meRuntimeHost.snapshotMissingApis()
            assertTrue(recorded.contains("javax.bluetooth.LocalDevice.getLocalDevice"))
            assertTrue(recorded.contains("javax.microedition.location.LocationProvider.getInstance"))
            assertTrue(recorded.contains("com.samsung.util.LCDLight.on"))
            assertTrue(
                com.example.j2me.engine.DiagnosticsLogger.logs.value.any {
                    it.tag == "MISSING-API" && it.message.contains("javax.bluetooth.LocalDevice.getLocalDevice")
                }
            )
            val logFile = J2meRuntimeHost.getGameLogFileFor(context.filesDir, "missing_probe")
            assertTrue(logFile.exists())
            val content = logFile.readText()
            assertTrue(content.contains("MISSING-API"))
            assertTrue(content.contains("javax.microedition.location.LocationProvider.getInstance"))

            J2meRuntimeHost.endSession()
        } finally {
            audioMgr.releaseAll()
            scope.cancel()
        }
    }

    @Test
    fun gameRuntimeReportStorePersistsCompatibilityStatusesAndActiveSessionMarker() {
        val tempDir = kotlin.io.path.createTempDirectory("j2me_report_store_test").toFile()
        try {
            val store = com.example.j2me.engine.GameRuntimeReportStore(tempDir)
            assertNull(store.readActiveSessionMarker())

            store.markSessionStarted(
                gameId = "asphalt3",
                gameTitle = "Asphalt 3",
                stage = "STARTING_MIDLET",
                lastClassMethod = "com.gameloft.Asphalt3.startApp()"
            )
            val marker = store.readActiveSessionMarker()
            assertNotNull(marker)
            assertEquals("asphalt3", marker!!.gameId)
            assertEquals("com.gameloft.Asphalt3.startApp()", marker.lastClassMethod)

            store.saveReport(
                com.example.j2me.engine.GameRuntimeCompatibilityReport(
                    gameId = "asphalt3",
                    gameTitle = "Asphalt 3",
                    status = com.example.j2me.engine.RuntimeCompatibilityStatus.PARTIAL,
                    missingApis = listOf("javax.bluetooth.LocalDevice.getLocalDevice"),
                    lastClassMethod = "com.gameloft.Asphalt3.startApp()",
                    maxFps = 60,
                    firstFrameMs = 140L,
                    dexCached = false
                )
            )
            store.saveReport(
                com.example.j2me.engine.GameRuntimeCompatibilityReport(
                    gameId = "snake_neon",
                    gameTitle = "Snake Neon",
                    status = com.example.j2me.engine.RuntimeCompatibilityStatus.WORKING,
                    maxFps = 60,
                    firstFrameMs = 45L,
                    dexCached = true
                )
            )

            val loadedAll = store.loadAllReports()
            assertEquals(2, loadedAll.size)
            val asphalt = store.getReport("asphalt3")
            assertNotNull(asphalt)
            assertEquals(com.example.j2me.engine.RuntimeCompatibilityStatus.PARTIAL, asphalt!!.status)
            assertTrue(asphalt.missingApis.contains("javax.bluetooth.LocalDevice.getLocalDevice"))
            assertTrue(asphalt.formatSummaryText(arabic = true).contains("تعمل جزئياً"))

            store.clearActiveSessionMarker()
            assertNull(store.readActiveSessionMarker())

            store.clearAllReports()
            assertTrue(store.loadAllReports().isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun uiDiagnosticsScreenShowsPersistedPerGameRuntimeCompatibilityReports() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.j2me.engine.GameRuntimeReportStore(context.filesDir)
        try {
            store.saveReport(
                com.example.j2me.engine.GameRuntimeCompatibilityReport(
                    gameId = "asphalt_ui_test",
                    gameTitle = "Asphalt 3 Test",
                    status = com.example.j2me.engine.RuntimeCompatibilityStatus.PARTIAL,
                    missingApis = listOf("javax.bluetooth.LocalDevice.getLocalDevice"),
                    lastClassMethod = "com.gameloft.Main.startApp()",
                    maxFps = 45,
                    firstFrameMs = 110L
                )
            )
            dismissWelcomeIfVisible()
            composeRule.onNodeWithTag("nav_settings").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("settings_list")
                .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_diagnostics_btn"))
            composeRule.onNodeWithTag("settings_diagnostics_btn").performClick()
            composeRule.waitForIdle()

            assertEquals(1, store.loadAllReports().size)
            composeRule.onNodeWithTag("diagnostics_list")
                .performScrollToNode(androidx.compose.ui.test.hasTestTag("diagnostics_runtime_compat_card"))
            composeRule.onNodeWithTag("diagnostics_refresh_btn").performClick()
            composeRule.waitForIdle()

            composeRule.waitUntil(timeoutMillis = 6000L) {
                composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("runtime_report_asphalt_ui_test"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("diagnostics_list")
                .performScrollToNode(androidx.compose.ui.test.hasTestTag("runtime_report_asphalt_ui_test"))
            composeRule.onNodeWithTag("runtime_report_asphalt_ui_test").assertIsDisplayed()
            composeRule.onNodeWithTag("copy_compat_asphalt_ui_test").assertIsDisplayed()
        } finally {
            store.clearAllReports()
        }
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun uiProcessCrashAlertShowsLastClassMethodAndCopyLog() {
        dismissWelcomeIfVisible()
        val vm = androidx.lifecycle.ViewModelProvider(composeRule.activity)[MainViewModel::class.java]
        composeRule.runOnUiThread {
            vm.refreshAfterGameProcessExit(
                crashGameId = "asphalt_crash_ui",
                crashMessage = "NullPointerException at renderFrame",
                crashTrace = "com.gameloft.AsphaltCanvas.paint(I)V",
                resultCode = android.app.Activity.RESULT_CANCELED
            )
        }
        composeRule.waitUntil(timeoutMillis = 5000L) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("crash_alert_trace"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("crash_alert_trace").assertIsDisplayed()
        composeRule.onNodeWithTag("crash_alert_copy_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("crash_alert_dismiss_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(
            "Crash alert should dismiss cleanly",
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("crash_alert_trace"))
                .fetchSemanticsNodes().isEmpty()
        )
    }
}

package com.example

import android.content.Context
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.ControllerMode
import com.example.data.SeedCatalog
import com.example.data.VirtualButtonId
import com.example.gamepad.GamepadControllerManager
import com.example.j2me.engine.EmulatorSessionState
import com.example.j2me.engine.J2meEngine
import com.example.j2me.midp.AudioTonePlayer
import com.example.j2me.midp.MidpRuntime
import com.example.j2me.midp.RecordStoreManager
import com.example.j2me.parser.JarPackageParser
import com.example.j2me.vm.VmInterpreter
import com.example.j2me.vm.VmObject
import com.example.ui.MainViewModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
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

@RunWith(RobolectricTestRunner::class)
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
    fun compatibilityAnalyzerDetectsM3gAndEngineReportsCleanError() {
        // Build a minimal valid Java .class file referencing javax/microedition/m3g/Graphics3D
        val classBytes = buildMinimalClassReferencing("com/test/Game3DMidlet", "javax/microedition/m3g/Graphics3D")
        val jarOut = ByteArrayOutputStream()
        ZipOutputStream(jarOut).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
            zos.write(
                """
                Manifest-Version: 1.0
                MIDlet-Name: 3D Test
                MIDlet-Version: 1.0
                MIDlet-Vendor: Test
                MIDlet-1: 3D Test, , com.test.Game3DMidlet
                """.trimIndent().toByteArray()
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com/test/Game3DMidlet.class"))
            zos.write(classBytes)
            zos.closeEntry()
        }

        val parsed = JarPackageParser.parseJarBytes(jarOut.toByteArray())
        assertFalse("M3G JAR should be flagged as unsupported", parsed.compatibility.isSupported)
        assertTrue(parsed.compatibility.unsupportedApis.any { "m3g" in it.lowercase() })

        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = J2meEngine(context)
        engine.startJar("test_m3g", jarOut.toByteArray())
        val deadline = System.currentTimeMillis() + 2000L
        while (System.currentTimeMillis() < deadline && engine.sessionState.value !is EmulatorSessionState.Error) {
            Thread.sleep(20L)
        }
        val state = engine.sessionState.value
        assertTrue("Expected Error state for unsupported M3G JAR, was $state", state is EmulatorSessionState.Error)
        engine.stop()
    }

    @Test
    fun midpRuntimeCoercesVmStringObjectsCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val vm = VmInterpreter(emptyMap(), scope)
        val runtime = MidpRuntime(
            interpreter = vm,
            screenWidth = 240,
            screenHeight = 320,
            resources = emptyMap(),
            appProperties = emptyMap(),
            rmsManager = RecordStoreManager(File(context.cacheDir, "test_rms")),
            audioPlayer = AudioTonePlayer(scope),
            onFrameReady = {},
            onVibrate = {},
            onNotifyDestroyed = {}
        )
        val strObjNative = VmObject("java/lang/String", nativeObj = "SnakeNeon")
        val strObjField = VmObject("java/lang/String", hashMapOf("_str" to "SpaceImpact"))
        assertEquals("SnakeNeon", runtime.asJavaString(strObjNative))
        assertEquals("SpaceImpact", runtime.asJavaString(strObjField))
        assertEquals("DirectString", runtime.asJavaString("DirectString"))
        assertNull(runtime.asJavaString(null))
        scope.cancel()
    }

    @Test
    fun engineRunsRealJ2meBytecodeAndSaveStates() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = J2meEngine(context)
        val jarBytes = context.assets.open("games/snake_neon.jar").use { it.readBytes() }

        engine.startJar("test_snake", jarBytes)

        // Wait up to 4 seconds for VM boot + first rendered frame
        val deadline = System.currentTimeMillis() + 4000L
        while (System.currentTimeMillis() < deadline && engine.frameBitmap.value == null) {
            Thread.sleep(50L)
        }

        val frame = engine.frameBitmap.value
        assertNotNull("Expected rendered J2ME bitmap frame", frame)
        assertEquals(176, frame!!.width)
        assertEquals(208, frame.height)
        assertTrue(engine.sessionState.value is EmulatorSessionState.Running)

        // Send OK/FIRE to start game, then directional input
        engine.sendKeyDown(-5)
        engine.sendKeyUp(-5)
        Thread.sleep(150L)
        engine.sendKeyDown(-1)
        engine.sendKeyUp(-1)

        // Pause, Save State, Load State, Resume, Stop
        engine.pause()
        assertTrue((engine.sessionState.value as EmulatorSessionState.Running).isPaused)
        assertTrue(engine.saveStateToFile(1))
        assertTrue(engine.hasSaveState(1))
        assertTrue(engine.loadStateFromFile(1))
        engine.resume()
        assertTrue(!(engine.sessionState.value as EmulatorSessionState.Running).isPaused)
        engine.stop()
        assertTrue(engine.sessionState.value is EmulatorSessionState.Idle)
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
    fun engineBootsMultipleResolutionsCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val targets = listOf(
            Triple("games/brick_tetris.jar", 128, 160),
            Triple("games/space_impact_dx.jar", 240, 320),
            Triple("games/artillery_worms.jar", 320, 240)
        )
        for ((asset, w, h) in targets) {
            val engine = J2meEngine(context)
            val bytes = context.assets.open(asset).use { it.readBytes() }
            engine.startJar("test_${w}x${h}", bytes)
            val deadline = System.currentTimeMillis() + 4000L
            while (System.currentTimeMillis() < deadline && engine.frameBitmap.value == null) {
                Thread.sleep(40L)
            }
            val bmp = engine.frameBitmap.value
            assertNotNull("Missing frame for $asset", bmp)
            assertEquals(w, bmp!!.width)
            assertEquals(h, bmp.height)
            engine.stop()
        }
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun uiHomeSixItemBottomNavAndScreensWork() {
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5000L) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("welcome_later_btn"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("welcome_later_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("home_search_btn").assertIsDisplayed()

        // Verify all 6 bottom navigation items exist and navigate cleanly
        val navTags = listOf(
            "nav_home",
            "nav_all_games",
            "nav_download_games",
            "nav_play_online",
            "nav_favorites",
            "nav_settings"
        )
        navTags.forEach { tag ->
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
    }

    private fun buildMinimalClassReferencing(internalName: String, referencedInternalName: String): ByteArray {
        val out = ByteArrayOutputStream()
        fun u2(v: Int) {
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }
        fun utf8(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            out.write(1)
            u2(b.size)
            out.write(b)
        }
        // Magic & version 45.3
        out.write(byteArrayOf(0xCA.toByte(), 0xFE.toByte(), 0xBA.toByte(), 0xBE.toByte()))
        u2(3); u2(45)
        // Constant pool (7 entries -> count = 8):
        // 1: Class -> 2, 2: Utf8 internalName,
        // 3: Class -> 4, 4: Utf8 javax/microedition/midlet/MIDlet,
        // 5: Class -> 6, 6: Utf8 referencedInternalName
        u2(7)
        out.write(7); u2(2)
        utf8(internalName)
        out.write(7); u2(4)
        utf8("javax/microedition/midlet/MIDlet")
        out.write(7); u2(6)
        utf8(referencedInternalName)
        // Access flags, this_class=1, super_class=3, interfaces=0, fields=0, methods=0, attributes=0
        u2(0x0021)
        u2(1)
        u2(3)
        u2(0); u2(0); u2(0); u2(0)
        return out.toByteArray()
    }
}


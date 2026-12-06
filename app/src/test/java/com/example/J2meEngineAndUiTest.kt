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
import com.example.data.SeedCatalog
import com.example.gamepad.GamepadControllerManager
import com.example.j2me.engine.EmulatorSessionState
import com.example.j2me.engine.J2meEngine
import com.example.j2me.parser.JarPackageParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    fun gamepadManagerMapsKeyEventsCorrectly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gm = GamepadControllerManager(context)
        var lastDown = 0
        var lastUp = 0

        val downEv = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A, 0, 0, -1, 0, 0, InputDevice.SOURCE_GAMEPAD)
        val upEv = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, 0, 0, -1, 0, 0, InputDevice.SOURCE_GAMEPAD)

        assertTrue(gm.handleKeyEvent(downEv, { lastDown = it }, { lastUp = it }))
        assertEquals(-5, lastDown)
        assertTrue(gm.handleKeyEvent(upEv, { lastDown = it }, { lastUp = it }))
        assertEquals(-5, lastUp)
        gm.release()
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
    fun uiHomeAndWelcomeFlowWorks() {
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
        composeRule.onNodeWithTag("nav_all_games").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_import_jar").assertIsDisplayed()
    }
}

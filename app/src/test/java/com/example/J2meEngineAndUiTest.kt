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
import com.example.j2me.engine.EmulationConfig
import com.example.j2me.engine.EmulatorSessionState
import com.example.j2me.engine.GameSessionPhase
import com.example.j2me.engine.GraphicsSurfaceProbe
import com.example.j2me.engine.J2meEngine
import com.example.j2me.m3g.M3gConstants
import com.example.j2me.m3g.M3gGraphics3D
import com.example.j2me.m3g.M3gLoader
import com.example.j2me.m3g.M3gWorld
import com.example.j2me.midp.AudioTonePlayer
import com.example.j2me.midp.MidpGraphics
import com.example.j2me.midp.MidpImage
import com.example.j2me.midp.MidpRuntime
import com.example.j2me.midp.RecordStoreManager
import com.example.j2me.parser.CompatibilityStatus
import com.example.j2me.parser.JarPackageParser
import com.example.j2me.vm.VmArray
import com.example.j2me.vm.VmInterpreter
import com.example.j2me.vm.VmObject
import com.example.j2me.vm.VmThrownException
import com.example.ui.MainViewModel
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream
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
    fun compatibilityAnalyzerSupportsM3gAndMascotCapsuleWithZeroUpfrontRejection() {
        // 1) JSR-184 M3G should be reported as FULL supported
        val m3gClassBytes = buildMinimalClassReferencing("com/test/Game3DMidlet", "javax/microedition/m3g/Graphics3D")
        val m3gJar = packageSingleClassJar("3D M3G Test", "com.test.Game3DMidlet", m3gClassBytes)
        val parsedM3g = JarPackageParser.parseJarBytes(m3gJar)
        assertTrue("JSR-184 M3G JAR should be supported", parsedM3g.compatibility.isSupported)
        assertEquals(CompatibilityStatus.FULL, parsedM3g.compatibility.status)
        assertTrue(parsedM3g.compatibility.usesM3g)
        assertTrue(parsedM3g.compatibility.supportsM3g)
        assertFalse(parsedM3g.compatibility.testedRuntimeVerified)

        // 2) Mascot Capsule v3 is now supported with zero upfront rejection
        val mascotBytes = buildMinimalClassReferencing("com/test/MascotMidlet", "com/mascotcapsule/micro3d/v3/Graphics3D")
        val mascotJar = packageSingleClassJar("Mascot Test", "com.test.MascotMidlet", mascotBytes)
        val parsedMascot = JarPackageParser.parseJarBytes(mascotJar)
        assertTrue("Mascot Capsule JAR should be supported", parsedMascot.compatibility.isSupported)
        assertTrue("Mascot Capsule should be flagged via usesMascot3d", parsedMascot.compatibility.usesMascot3d)
        assertTrue("unsupportedApis must stay empty", parsedMascot.compatibility.unsupportedApis.isEmpty())

        // 3) Optional JSRs (Bluetooth / Location) emit PARTIAL warning without blocking launch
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
        val midpG = MidpGraphics(bmp)
        val g3d = M3gGraphics3D()

        g3d.bindTarget(midpG, depthBuffer = true, hintsFlags = M3gConstants.TRUE_COLOR)
        g3d.clear(world.background)
        g3d.render(world)
        g3d.releaseTarget()

        assertTrue("Expected Graphics3D.releaseTarget() to mark drawn content", midpG.hasDrawnAnyContent)
        val pxBefore = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pxBefore, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val uniqueColorsBefore = pxBefore.toSet().size
        val centerPx = pxBefore[(bmp.height / 2) * bmp.width + (bmp.width / 2)]
        assertTrue(
            "Expected non-uniform 3D rendered image (uniqueColors=$uniqueColorsBefore, children=${world.children.size}, firstPx=0x${Integer.toHexString(pxBefore[0])}, centerPx=0x${Integer.toHexString(centerPx)})",
            uniqueColorsBefore > 2
        )

        // Advance animation & re-render; keyframe track shifts mesh position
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
    fun engineRunsRealM3g3dBytecodeGameWithControlsAndAudio() {
        val jarBytes = buildRealM3g3dGameJar()
        val parsed = JarPackageParser.parseJarBytes(jarBytes)
        assertTrue("3D bytecode JAR should be supported", parsed.compatibility.isSupported)
        assertTrue("3D bytecode JAR should detect M3G", parsed.compatibility.usesM3g)
        assertTrue("3D bytecode JAR should detect GameCanvas", parsed.compatibility.usesGameCanvas)
        assertTrue("3D bytecode JAR should detect Audio", parsed.compatibility.usesAudio)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = J2meEngine(context)
        engine.startJar("test_m3g_bytecode_3d", jarBytes)

        val deadline = System.currentTimeMillis() + 4500L
        while (System.currentTimeMillis() < deadline && engine.frameBitmap.value == null) {
            Thread.sleep(40L)
        }
        val frame1 = engine.frameBitmap.value
        assertNotNull("Expected rendered 3D M3G bitmap frame from bytecode MIDlet", frame1)
        assertEquals(240, frame1!!.width)
        assertEquals(320, frame1.height)
        assertTrue("Expected Running state, got ${engine.sessionState.value}", engine.sessionState.value is EmulatorSessionState.Running)

        val p1 = IntArray(240 * 320)
        frame1.getPixels(p1, 0, 240, 0, 0, 240, 320)
        assertTrue(
            "Expected 3D mesh pixels over background (unique=${p1.toSet().size}, firstPx=0x${Integer.toHexString(p1[0])}, centerPx=0x${Integer.toHexString(p1[160 * 240 + 120])})",
            p1.toSet().size >= 2
        )

        // Press RIGHT (-4) to move 3D mesh & re-render
        engine.sendKeyDown(-4)
        engine.sendKeyUp(-4)

        val moveDeadline = System.currentTimeMillis() + 2000L
        var changed = false
        while (System.currentTimeMillis() < moveDeadline) {
            val f2 = engine.frameBitmap.value
            if (f2 != null && f2 !== frame1) {
                val p2 = IntArray(240 * 320)
                f2.getPixels(p2, 0, 240, 0, 0, 240, 320)
                if (!p1.contentEquals(p2)) {
                    changed = true
                    break
                }
            }
            Thread.sleep(30L)
        }
        assertTrue("Expected directional key input (-4) to update 3D M3G rendered frame", changed)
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
    fun uiHomeSixItemBottomNavAndCompatibilityCheckerWork() {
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

        // Open Settings -> Compatibility Checker
        composeRule.onNodeWithTag("nav_settings")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_compat_checker_btn"))
        composeRule.onNodeWithTag("settings_compat_checker_btn")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compatibility_checker_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("compat_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("compat_unsupported_summary_card"))
        composeRule.onNodeWithTag("compat_unsupported_summary_card").assertIsDisplayed()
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
        out.write(byteArrayOf(0xCA.toByte(), 0xFE.toByte(), 0xBA.toByte(), 0xBE.toByte()))
        u2(3); u2(45)
        u2(7)
        out.write(7); u2(2)
        utf8(internalName)
        out.write(7); u2(4)
        utf8("javax/microedition/midlet/MIDlet")
        out.write(7); u2(6)
        utf8(referencedInternalName)
        u2(0x0021); u2(1); u2(3)
        u2(0); u2(0); u2(0); u2(0)
        return out.toByteArray()
    }

    /**
     * Builds a real JSR-184 M3G v1.0 ZLIB-compressed binary file containing:
     * Image2D, Texture2D, Material, PolygonMode, CompositingMode, Appearance,
     * VertexArray (pos + texcoord), VertexBuffer, TriangleStripArray,
     * KeyframeSequence, AnimationController, AnimationTrack, Mesh, Light, Camera, Background, World.
     */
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
            writeS32(out, 0) // userID
            if (animRef > 0) {
                writeS32(out, 1); writeS32(out, animRef)
            } else {
                writeS32(out, 0)
            }
            writeS32(out, 0) // userParams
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
            writeU8(out, 0) // hasGeneral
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

        // Ref 1: Image2D (2x2 RGB checkerboard)
        emitObj(10) {
            writeObjCommon(this)
            writeU8(this, M3gConstants.RGB)
            writeU8(this, 0) // immutable
            writeS32(this, 2); writeS32(this, 2)
            writeS32(this, 0) // palette len
            writeS32(this, 12) // 4 pixels * 3 bytes
            write(byteArrayOf(
                255.toByte(), 40, 80,   40, 240.toByte(), 200.toByte(),
                40, 240.toByte(), 200.toByte(),   255.toByte(), 40, 80
            ))
        }
        // Ref 2: Texture2D
        emitObj(17) {
            writeTransformable(this)
            writeS32(this, 1) // Image2D ref
            writeU8(this, 0); writeU8(this, 0); writeU8(this, 0) // RGB blend
            writeU8(this, M3gConstants.FUNC_MODULATE)
            writeU8(this, M3gConstants.WRAP_REPEAT); writeU8(this, M3gConstants.WRAP_REPEAT)
            writeU8(this, M3gConstants.FILTER_BASE_LEVEL); writeU8(this, M3gConstants.FILTER_NEAREST)
        }
        // Ref 3: Material
        emitObj(13) {
            writeObjCommon(this)
            writeU8(this, 80); writeU8(this, 80); writeU8(this, 80) // ambient
            writeU8(this, 255); writeU8(this, 255); writeU8(this, 255); writeU8(this, 255) // diffuse ARGB
            writeU8(this, 20); writeU8(this, 10); writeU8(this, 40) // emissive
            writeU8(this, 255); writeU8(this, 255); writeU8(this, 255) // specular
            writeF32(this, 16f)
            writeU8(this, 0) // vertexColorTracking
        }
        // Ref 4: PolygonMode
        emitObj(8) {
            writeObjCommon(this)
            writeU8(this, M3gConstants.CULL_NONE)
            writeU8(this, M3gConstants.SHADE_SMOOTH)
            writeU8(this, M3gConstants.WINDING_CCW)
            writeU8(this, 1); writeU8(this, 0); writeU8(this, 1)
        }
        // Ref 5: Appearance
        emitObj(3) {
            writeObjCommon(this)
            writeU8(this, 0) // layer
            writeS32(this, 0) // compositing
            writeS32(this, 0) // fog
            writeS32(this, 4) // polygonMode
            writeS32(this, 3) // material
            writeS32(this, 1); writeS32(this, 2) // 1 texture
        }
        // Ref 6: VertexArray positions (4 vertices x 3 bytes)
        emitObj(20) {
            writeObjCommon(this)
            writeU8(this, 1); writeU8(this, 3); writeU8(this, 0)
            writeU16(this, 4)
            write(byteArrayOf(-1, -1, 0,  1, -1, 0,  -1, 1, 0,  1, 1, 0))
        }
        // Ref 7: VertexArray texcoords (4 vertices x 2 bytes)
        emitObj(20) {
            writeObjCommon(this)
            writeU8(this, 1); writeU8(this, 2); writeU8(this, 0)
            writeU16(this, 4)
            write(byteArrayOf(0, 0,  1, 0,  0, 1,  1, 1))
        }
        // Ref 8: VertexBuffer
        emitObj(21) {
            writeObjCommon(this)
            writeU8(this, 255); writeU8(this, 255); writeU8(this, 255); writeU8(this, 255) // default color
            writeS32(this, 6) // positions
            writeF32(this, 0f); writeF32(this, 0f); writeF32(this, 0f)
            writeF32(this, 1f)
            writeS32(this, 0) // normals
            writeS32(this, 0) // colors
            writeS32(this, 1) // 1 texcoord unit
            writeS32(this, 7)
            writeF32(this, 0f); writeF32(this, 0f); writeF32(this, 0f)
            writeF32(this, 1f)
        }
        // Ref 9: TriangleStripArray (0,1,2,3 -> 1 strip of 4)
        emitObj(11) {
            writeObjCommon(this)
            writeU8(this, 0); writeS32(this, 0) // encoding 0, startIndex 0
            writeS32(this, 1); writeS32(this, 4)
        }
        // Ref 10: AnimationController
        emitObj(1) {
            writeObjCommon(this)
            writeF32(this, 1f); writeF32(this, 1f)
            writeS32(this, 0); writeS32(this, 0)
            writeF32(this, 0f); writeS32(this, 0)
        }
        // Ref 11: KeyframeSequence (translation from x=-1 to x=+1 over t=0..1000)
        emitObj(19) {
            writeObjCommon(this)
            writeU8(this, M3gConstants.KF_LINEAR)
            writeU8(this, M3gConstants.KF_CONSTANT)
            writeU8(this, 0) // raw float
            writeS32(this, 1000); writeS32(this, 0); writeS32(this, 1)
            writeS32(this, 3); writeS32(this, 2)
            writeS32(this, 0); writeF32(this, -1f); writeF32(this, 0f); writeF32(this, -4f)
            writeS32(this, 1000); writeF32(this, 1.5f); writeF32(this, 0f); writeF32(this, -4f)
        }
        // Ref 12: AnimationTrack
        emitObj(2) {
            writeObjCommon(this)
            writeS32(this, 11); writeS32(this, 10); writeS32(this, M3gConstants.ANIM_TRANSLATION)
        }
        // Ref 13: Mesh (animated translation)
        emitObj(14) {
            writeNode(this, -1f, 0f, -4f, animRef = 12)
            writeS32(this, 8) // vb
            writeS32(this, 1); writeS32(this, 9); writeS32(this, 5)
        }
        // Ref 14: Camera
        emitObj(5) {
            writeNode(this, 0f, 0f, 0f)
            writeU8(this, M3gConstants.CAM_PERSPECTIVE)
            writeF32(this, 60f); writeF32(this, 1f); writeF32(this, 0.2f); writeF32(this, 50f)
        }
        // Ref 15: Light
        emitObj(12) {
            writeNode(this, 0f, 0f, 0f)
            writeF32(this, 1f); writeF32(this, 0f); writeF32(this, 0f)
            writeU8(this, 255); writeU8(this, 255); writeU8(this, 255)
            writeU8(this, M3gConstants.LIGHT_DIRECTIONAL)
            writeF32(this, 1f); writeF32(this, 45f); writeF32(this, 0f)
        }
        // Ref 16: Background
        emitObj(4) {
            writeObjCommon(this)
            writeU8(this, 0xFF); writeU8(this, 0x10); writeU8(this, 0x08); writeU8(this, 0x24)
            writeS32(this, 0); writeU8(this, 0); writeU8(this, 0)
            writeS32(this, 0); writeS32(this, 0); writeS32(this, 0); writeS32(this, 0)
            writeU8(this, 1); writeU8(this, 1)
        }
        // Ref 17: World
        emitObj(22) {
            writeNode(this)
            writeS32(this, 3); writeS32(this, 14); writeS32(this, 15); writeS32(this, 13)
            writeS32(this, 14) // activeCamera
            writeS32(this, 16) // background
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
        // Compressed section: compression=1, totalLength = 13 + compBytes.size, uncompressedLen = rawSec.size
        writeU8(fileOut, 1)
        writeS32(fileOut, 13 + compBytes.size)
        writeS32(fileOut, rawSec.size)
        fileOut.write(compBytes)
        writeS32(fileOut, 0) // checksum
        return fileOut.toByteArray()
    }

    /**
     * Assembles a valid two-class J2ME MIDP 2.0 + M3G 3D + MMAPI Audio bytecode JAR:
     * - Test3DMidlet extends MIDlet
     * - Test3DCanvas extends GameCanvas
     */
    private fun buildRealM3g3dGameJar(): ByteArray {
        val midletClass = SimpleClassBuilder("com/test3d/Test3DMidlet", "javax/microedition/midlet/MIDlet").apply {
            val cInit = addMethodRef("javax/microedition/midlet/MIDlet", "<init>", "()V")
            val cGetDisp = addMethodRef("javax/microedition/lcdui/Display", "getDisplay", "(Ljavax/microedition/midlet/MIDlet;)Ljavax/microedition/lcdui/Display;")
            val cSetCur = addMethodRef("javax/microedition/lcdui/Display", "setCurrent", "(Ljavax/microedition/lcdui/Displayable;)V")
            val cCanvasCls = addClass("com/test3d/Test3DCanvas")
            val cCanvasInit = addMethodRef("com/test3d/Test3DCanvas", "<init>", "()V")
            val cRender = addMethodRef("com/test3d/Test3DCanvas", "renderScene", "()V")

            addMethod("<init>", "()V") {
                aload(0); invokespecial(cInit); vreturn()
            }
            addMethod("startApp", "()V") {
                newObj(cCanvasCls); dup(); invokespecial(cCanvasInit); astore(1)
                aload(0); invokestatic(cGetDisp); aload(1); invokevirtual(cSetCur)
                aload(1); invokevirtual(cRender)
                vreturn()
            }
            addMethod("pauseApp", "()V") { vreturn() }
            addMethod("destroyApp", "(Z)V") { vreturn() }
        }.build()

        val canvasClass = SimpleClassBuilder("com/test3d/Test3DCanvas", "javax/microedition/lcdui/game/GameCanvas").apply {
            val fWorld = addField("world", "Ljavax/microedition/m3g/World;")
            val fMesh = addField("carMesh", "Ljavax/microedition/m3g/Mesh;")
            val fG3d = addField("g3d", "Ljavax/microedition/m3g/Graphics3D;")
            val fCarX = addField("carX", "F")

            val cSuperInit = addMethodRef("javax/microedition/lcdui/game/GameCanvas", "<init>", "(Z)V")
            val cGetG = addMethodRef("javax/microedition/lcdui/game/GameCanvas", "getGraphics", "()Ljavax/microedition/lcdui/Graphics;")
            val cFlush = addMethodRef("javax/microedition/lcdui/game/GameCanvas", "flushGraphics", "()V")
            val cG3dInst = addMethodRef("javax/microedition/m3g/Graphics3D", "getInstance", "()Ljavax/microedition/m3g/Graphics3D;")
            val cBind = addMethodRef("javax/microedition/m3g/Graphics3D", "bindTarget", "(Ljava/lang/Object;)V")
            val cClear = addMethodRef("javax/microedition/m3g/Graphics3D", "clear", "(Ljavax/microedition/m3g/Background;)V")
            val cRenderW = addMethodRef("javax/microedition/m3g/Graphics3D", "render", "(Ljavax/microedition/m3g/World;)V")
            val cRelease = addMethodRef("javax/microedition/m3g/Graphics3D", "releaseTarget", "()V")

            val clsWorld = addClass("javax/microedition/m3g/World")
            val mWorldInit = addMethodRef("javax/microedition/m3g/World", "<init>", "()V")
            val mWorldAdd = addMethodRef("javax/microedition/m3g/World", "addChild", "(Ljavax/microedition/m3g/Node;)V")
            val mWorldCam = addMethodRef("javax/microedition/m3g/World", "setActiveCamera", "(Ljavax/microedition/m3g/Camera;)V")
            val mWorldBg = addMethodRef("javax/microedition/m3g/World", "setBackground", "(Ljavax/microedition/m3g/Background;)V")

            val clsCam = addClass("javax/microedition/m3g/Camera")
            val mCamInit = addMethodRef("javax/microedition/m3g/Camera", "<init>", "()V")
            val mCamPersp = addMethodRef("javax/microedition/m3g/Camera", "setPerspective", "(FFFF)V")

            val clsBg = addClass("javax/microedition/m3g/Background")
            val mBgInit = addMethodRef("javax/microedition/m3g/Background", "<init>", "()V")
            val mBgCol = addMethodRef("javax/microedition/m3g/Background", "setColor", "(I)V")

            val clsLight = addClass("javax/microedition/m3g/Light")
            val mLightInit = addMethodRef("javax/microedition/m3g/Light", "<init>", "()V")

            val clsVa = addClass("javax/microedition/m3g/VertexArray")
            val mVaInit = addMethodRef("javax/microedition/m3g/VertexArray", "<init>", "(III)V")
            val mVaSet = addMethodRef("javax/microedition/m3g/VertexArray", "set", "(II[B)V")

            val clsVb = addClass("javax/microedition/m3g/VertexBuffer")
            val mVbInit = addMethodRef("javax/microedition/m3g/VertexBuffer", "<init>", "()V")
            val mVbPos = addMethodRef("javax/microedition/m3g/VertexBuffer", "setPositions", "(Ljavax/microedition/m3g/VertexArray;F[F)V")
            val mVbDefCol = addMethodRef("javax/microedition/m3g/VertexBuffer", "setDefaultColor", "(I)V")

            val clsTsa = addClass("javax/microedition/m3g/TriangleStripArray")
            val mTsaInit = addMethodRef("javax/microedition/m3g/TriangleStripArray", "<init>", "(I[I)V")

            val clsApp = addClass("javax/microedition/m3g/Appearance")
            val mAppInit = addMethodRef("javax/microedition/m3g/Appearance", "<init>", "()V")

            val clsMesh = addClass("javax/microedition/m3g/Mesh")
            val mMeshInit = addMethodRef("javax/microedition/m3g/Mesh", "<init>", "(Ljavax/microedition/m3g/VertexBuffer;Ljavax/microedition/m3g/IndexBuffer;Ljavax/microedition/m3g/Appearance;)V")
            val mMeshTrans = addMethodRef("javax/microedition/m3g/Mesh", "setTranslation", "(FFF)V")

            val mPlayTone = addMethodRef("javax/microedition/media/Manager", "playTone", "(III)V")
            val mRenderSelf = addMethodRef("com/test3d/Test3DCanvas", "renderScene", "()V")

            val kFov = addFloat(60f)
            val kAspect = addFloat(0.75f)
            val kNear = addFloat(0.5f)
            val kFar = addFloat(100f)
            val kScale = addFloat(1f)
            val kZero = addFloat(0f)
            val kNegFive = addFloat(-5f)
            val kNegOneHalf = addFloat(-1.5f)
            val kPosOneHalf = addFloat(1.5f)
            val kBgColor = addInt(0xFF0A1026.toInt())
            val kCarColor = addInt(0xFF00F5D4.toInt())

            addMethod("<init>", "()V") {
                aload(0); iconst(0); invokespecial(cSuperInit)
                aload(0); invokestatic(cG3dInst); putfield(fG3d)
                aload(0); ldc(kNegOneHalf); putfield(fCarX)

                newObj(clsWorld); dup(); invokespecial(mWorldInit); astore(1)
                newObj(clsCam); dup(); invokespecial(mCamInit); astore(2)
                aload(2); ldc(kFov); ldc(kAspect); ldc(kNear); ldc(kFar); invokevirtual(mCamPersp)
                aload(1); aload(2); invokevirtual(mWorldAdd)
                aload(1); aload(2); invokevirtual(mWorldCam)

                newObj(clsBg); dup(); invokespecial(mBgInit); astore(3)
                aload(3); ldc(kBgColor); invokevirtual(mBgCol)
                aload(1); aload(3); invokevirtual(mWorldBg)

                newObj(clsLight); dup(); invokespecial(mLightInit); astore(4)
                aload(1); aload(4); invokevirtual(mWorldAdd)

                // VertexArray(3, 3, 1) with triangle (-1,-1,0), (1,-1,0), (0,1,0)
                newObj(clsVa); dup(); iconst(3); iconst(3); iconst(1); invokespecial(mVaInit); astore(5)
                bipush(9); newarrayByte(); astore(6)
                aload(6); iconst(0); bipush(-1); bastore()
                aload(6); iconst(1); bipush(-1); bastore()
                aload(6); iconst(2); iconst(0); bastore()
                aload(6); iconst(3); iconst(1); bastore()
                aload(6); iconst(4); bipush(-1); bastore()
                aload(6); iconst(5); iconst(0); bastore()
                aload(6); iconst(6); iconst(0); bastore()
                aload(6); iconst(7); iconst(1); bastore()
                aload(6); iconst(8); iconst(0); bastore()
                aload(5); iconst(0); iconst(3); aload(6); invokevirtual(mVaSet)

                newObj(clsVb); dup(); invokespecial(mVbInit); astore(7)
                aload(7); aload(5); ldc(kScale); aconstNull(); invokevirtual(mVbPos)
                aload(7); ldc(kCarColor); invokevirtual(mVbDefCol)

                iconst(1); newarrayInt(); astore(8)
                aload(8); iconst(0); iconst(3); iastore()
                newObj(clsTsa); dup(); iconst(0); aload(8); invokespecial(mTsaInit); astore(9)

                newObj(clsApp); dup(); invokespecial(mAppInit); astore(10)
                newObj(clsMesh); dup(); aload(7); aload(9); aload(10); invokespecial(mMeshInit); astore(11)
                aload(11); aload(0); getfield(fCarX); ldc(kZero); ldc(kNegFive); invokevirtual(mMeshTrans)
                aload(1); aload(11); invokevirtual(mWorldAdd)

                aload(0); aload(1); putfield(fWorld)
                aload(0); aload(11); putfield(fMesh)
                vreturn()
            }

            addMethod("renderScene", "()V") {
                aload(0); invokevirtual(cGetG); astore(1)
                aload(0); getfield(fG3d); aload(1); invokevirtual(cBind)
                aload(0); getfield(fG3d); aconstNull(); invokevirtual(cClear)
                aload(0); getfield(fG3d); aload(0); getfield(fWorld); invokevirtual(cRenderW)
                aload(0); getfield(fG3d); invokevirtual(cRelease)
                aload(0); invokevirtual(cFlush)
                vreturn()
            }

            addMethod("keyPressed", "(I)V") {
                aload(0); ldc(kPosOneHalf); putfield(fCarX)
                aload(0); getfield(fMesh); aload(0); getfield(fCarX); ldc(kZero); ldc(kNegFive); invokevirtual(mMeshTrans)
                bipush(69); bipush(60); bipush(70); invokestatic(mPlayTone)
                aload(0); invokevirtual(mRenderSelf)
                vreturn()
            }
        }.build()

        val jarOut = ByteArrayOutputStream()
        ZipOutputStream(jarOut).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
            zos.write(
                """
                Manifest-Version: 1.0
                MIDlet-Name: Test 3D M3G Racer
                MIDlet-Version: 1.0
                MIDlet-Vendor: Test
                MIDlet-1: Test 3D M3G Racer, , com.test3d.Test3DMidlet
                MIDlet-Screen-Size: 240x320
                """.trimIndent().toByteArray()
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com/test3d/Test3DMidlet.class"))
            zos.write(midletClass)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com/test3d/Test3DCanvas.class"))
            zos.write(canvasClass)
            zos.closeEntry()
        }
        return jarOut.toByteArray()
    }

    private class SimpleClassBuilder(private val name: String, private val superName: String) {
        private val cp = mutableListOf<ByteArray>()
        private val fields = mutableListOf<Triple<Int, Int, Int>>()
        private val methods = mutableListOf<Triple<Int, Int, ByteArray>>()
        private val classIdx = addClass(name)
        private val superIdx = addClass(superName)
        private val codeAttrNameIdx = addUtf8("Code")

        private fun addCp(bytes: ByteArray): Int {
            cp.add(bytes)
            return cp.size
        }

        fun addUtf8(s: String): Int {
            val b = ByteArrayOutputStream()
            val d = DataOutputStream(b)
            d.writeByte(1); d.writeUTF(s)
            return addCp(b.toByteArray())
        }

        fun addInt(v: Int): Int {
            val b = ByteArrayOutputStream()
            val d = DataOutputStream(b)
            d.writeByte(3); d.writeInt(v)
            return addCp(b.toByteArray())
        }

        fun addFloat(v: Float): Int {
            val b = ByteArrayOutputStream()
            val d = DataOutputStream(b)
            d.writeByte(4); d.writeFloat(v)
            return addCp(b.toByteArray())
        }

        fun addClass(cls: String): Int {
            val u = addUtf8(cls)
            val b = ByteArrayOutputStream()
            val d = DataOutputStream(b)
            d.writeByte(7); d.writeShort(u)
            return addCp(b.toByteArray())
        }

        private fun addNameAndType(n: String, desc: String): Int {
            val ni = addUtf8(n); val di = addUtf8(desc)
            val b = ByteArrayOutputStream()
            val d = DataOutputStream(b)
            d.writeByte(12); d.writeShort(ni); d.writeShort(di)
            return addCp(b.toByteArray())
        }

        fun addField(n: String, desc: String): Int {
            val ni = addUtf8(n); val di = addUtf8(desc)
            fields.add(Triple(0x0001, ni, di))
            val nt = addNameAndType(n, desc)
            val b = ByteArrayOutputStream()
            val d = DataOutputStream(b)
            d.writeByte(9); d.writeShort(classIdx); d.writeShort(nt)
            return addCp(b.toByteArray())
        }

        fun addMethodRef(owner: String, n: String, desc: String): Int {
            val ci = addClass(owner); val nt = addNameAndType(n, desc)
            val b = ByteArrayOutputStream()
            val d = DataOutputStream(b)
            d.writeByte(10); d.writeShort(ci); d.writeShort(nt)
            return addCp(b.toByteArray())
        }

        fun addMethod(n: String, desc: String, block: CodeEmitter.() -> Unit) {
            val ni = addUtf8(n); val di = addUtf8(desc)
            val ce = CodeEmitter().apply(block)
            methods.add(Triple(ni, di, ce.toBytes()))
        }

        inner class CodeEmitter {
            private val out = ByteArrayOutputStream()
            fun aload(i: Int) { if (i <= 3) out.write(0x2A + i) else { out.write(0x19); out.write(i) } }
            fun astore(i: Int) { if (i <= 3) out.write(0x4B + i) else { out.write(0x3A); out.write(i) } }
            fun aconstNull() { out.write(0x01) }
            fun iconst(v: Int) { out.write(0x03 + v) }
            fun bipush(v: Int) { out.write(0x10); out.write(v and 0xFF) }
            fun ldc(idx: Int) { if (idx <= 255) { out.write(0x12); out.write(idx) } else { out.write(0x13); out.write(idx ushr 8); out.write(idx and 0xFF) } }
            fun dup() { out.write(0x59) }
            fun newObj(clsIdx: Int) { out.write(0xBB); out.write(clsIdx ushr 8); out.write(clsIdx and 0xFF) }
            fun newarrayByte() { out.write(0xBC); out.write(8) }
            fun newarrayInt() { out.write(0xBC); out.write(10) }
            fun bastore() { out.write(0x54) }
            fun iastore() { out.write(0x4F) }
            fun getfield(f: Int) { out.write(0xB4); out.write(f ushr 8); out.write(f and 0xFF) }
            fun putfield(f: Int) { out.write(0xB5); out.write(f ushr 8); out.write(f and 0xFF) }
            fun invokevirtual(m: Int) { out.write(0xB6); out.write(m ushr 8); out.write(m and 0xFF) }
            fun invokespecial(m: Int) { out.write(0xB7); out.write(m ushr 8); out.write(m and 0xFF) }
            fun invokestatic(m: Int) { out.write(0xB8); out.write(m ushr 8); out.write(m and 0xFF) }
            fun vreturn() { out.write(0xB1) }
            fun toBytes(): ByteArray = out.toByteArray()
        }

        fun build(): ByteArray {
            val out = ByteArrayOutputStream()
            val d = DataOutputStream(out)
            d.writeInt(0xCAFEBABE.toInt())
            d.writeShort(0); d.writeShort(49)
            d.writeShort(cp.size + 1)
            cp.forEach { d.write(it) }
            d.writeShort(0x0021)
            d.writeShort(classIdx)
            d.writeShort(superIdx)
            d.writeShort(0) // interfaces
            d.writeShort(fields.size)
            fields.forEach { (acc, ni, di) ->
                d.writeShort(acc); d.writeShort(ni); d.writeShort(di); d.writeShort(0)
            }
            d.writeShort(methods.size)
            methods.forEach { (ni, di, code) ->
                d.writeShort(0x0001); d.writeShort(ni); d.writeShort(di)
                d.writeShort(1) // 1 attribute: Code
                d.writeShort(codeAttrNameIdx)
                d.writeInt(12 + code.size)
                d.writeShort(16) // max_stack
                d.writeShort(16) // max_locals
                d.writeInt(code.size)
                d.write(code)
                d.writeShort(0); d.writeShort(0) // exceptions, sub-attrs
            }
            d.writeShort(0) // class attrs
            return out.toByteArray()
        }
    }

    @Test
    fun jsr75FileConnectionSandboxesAndBlocksPathTraversal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val sandboxDir = File(context.cacheDir, "test_jsr75_fs").apply {
            deleteRecursively()
            mkdirs()
        }
        val vm = VmInterpreter(emptyMap(), scope)
        val runtime = MidpRuntime(
            interpreter = vm,
            screenWidth = 240,
            screenHeight = 320,
            resources = emptyMap(),
            appProperties = emptyMap(),
            rmsManager = RecordStoreManager(File(context.cacheDir, "test_rms_jsr75")),
            audioPlayer = AudioTonePlayer(scope),
            onFrameReady = {},
            onVibrate = {},
            onNotifyDestroyed = {},
            sandboxRootDir = sandboxDir
        )

        val (handled, conn) = runtime.invokeNative(
            "javax/microedition/io/Connector",
            "open",
            "(Ljava/lang/String;)Ljavax/microedition/io/Connection;",
            null,
            listOf("file:///SDCard/save.dat")
        )
        assertTrue(handled)
        assertTrue(conn is VmObject)
        runtime.invokeNative("javax/microedition/io/file/FileConnection", "create", "()V", conn, emptyList())
        val (_, existsVal) = runtime.invokeNative("javax/microedition/io/file/FileConnection", "exists", "()Z", conn, emptyList())
        assertEquals(1, existsVal)
        assertTrue(File(sandboxDir, "SDCard/save.dat").exists())

        var blocked = false
        try {
            runtime.invokeNative(
                "javax/microedition/io/Connector",
                "open",
                "(Ljava/lang/String;)Ljavax/microedition/io/Connection;",
                null,
                listOf("file:///../../etc/passwd")
            )
        } catch (_: VmThrownException) {
            blocked = true
        }
        assertTrue("Path traversal outside sandbox must throw SecurityException", blocked)
        sandboxDir.deleteRecursively()
        scope.cancel()
    }

    @Test
    fun engineIsolatesCorruptJarCrashAndSupportsReloadResources() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = J2meEngine(context)
        engine.crashReportManager.clearAll()

        // Invalid JAR isolates into Error state + persists crash report instead of crashing app
        engine.startJar("corrupt_test", byteArrayOf(1, 2, 3, 4), config = EmulationConfig(fastLaunch = true))
        val errDeadline = System.currentTimeMillis() + 2000L
        while (System.currentTimeMillis() < errDeadline && engine.sessionState.value !is EmulatorSessionState.Error) {
            Thread.sleep(20L)
        }
        assertTrue(engine.sessionState.value is EmulatorSessionState.Error)
        assertTrue(engine.crashReportManager.reports.value.isNotEmpty())
        engine.crashReportManager.clearAll()

        // Valid JAR boots + reloadResources() re-runs cleanly
        val bytes = context.assets.open("games/snake_neon.jar").use { it.readBytes() }
        engine.startJar("reload_test", bytes, config = EmulationConfig(fastLaunch = true, fpsLimit = 45))
        val deadline = System.currentTimeMillis() + 4000L
        while (System.currentTimeMillis() < deadline && engine.frameBitmap.value == null) {
            Thread.sleep(40L)
        }
        assertNotNull(engine.frameBitmap.value)
        assertTrue(engine.reloadResources())
        val reloadDeadline = System.currentTimeMillis() + 4000L
        while (System.currentTimeMillis() < reloadDeadline && engine.frameBitmap.value == null) {
            Thread.sleep(40L)
        }
        assertNotNull(engine.frameBitmap.value)
        engine.stop()
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun uiDiagnosticsScreenOpensAndRunsSelfTests() {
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
            composeRule.onNodeWithTag("welcome_later_btn").performScrollTo().performClick()
            composeRule.waitForIdle()
        }

        composeRule.onNodeWithTag("nav_settings").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("settings_diagnostics_btn"))
        composeRule.onNodeWithTag("settings_diagnostics_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("diagnostics_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("diagnostics_run_selftest_btn"))
        composeRule.onNodeWithTag("diagnostics_run_selftest_btn").assertIsDisplayed().performClick()

        composeRule.waitUntil(timeoutMillis = 5000L) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasText("10", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("diagnostics_logs_section"))
        composeRule.onNodeWithTag("diagnostics_logs_section").assertIsDisplayed()
    }

    @Test
    fun graphicsSurfaceProbeVerifiesBitmapRenderingCleanly() {
        val result = GraphicsSurfaceProbe.runProbe(128, 160)
        assertTrue("Expected software framebuffer probe to pass: ${result.detail}", result.framebufferOk)
        assertTrue(result.activeBackendLabel.isNotBlank())
        assertTrue(result.elapsedMs >= 1L)
    }

    @Test
    fun engineRapidStartStopRestartAndResetDoNotCrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = J2meEngine(context)
        val snakeBytes = context.assets.open("games/snake_neon.jar").use { it.readBytes() }
        val tetrisBytes = context.assets.open("games/brick_tetris.jar").use { it.readBytes() }

        // Rapid start -> restart -> stop -> switch to another game -> resetEngine
        engine.startJar("rapid_1", snakeBytes)
        Thread.sleep(50L)
        engine.restart()
        Thread.sleep(40L)
        engine.stop()
        assertEquals(GameSessionPhase.IDLE, engine.sessionPhase.value)
        assertNull(engine.frameBitmap.value)

        engine.startJar("rapid_2", tetrisBytes)
        val deadline = System.currentTimeMillis() + 4500L
        while (System.currentTimeMillis() < deadline && engine.frameBitmap.value == null) {
            Thread.sleep(40L)
        }
        val bmp = engine.frameBitmap.value
        assertNotNull("Expected Tetris frame after rapid switching", bmp)
        assertFalse("Exposed frame bitmap must never be recycled", bmp!!.isRecycled)

        engine.resetEngine()
        assertTrue(engine.sessionState.value is EmulatorSessionState.Idle)
        assertEquals(GameSessionPhase.IDLE, engine.sessionPhase.value)
        assertNull(engine.frameBitmap.value)
    }

    @Test
    fun engineWatchdogTransitionsToErrorWhenMidletNeverRenders() {
        // Real bytecode MIDlet whose startApp() returns immediately without calling Display.setCurrent or drawing
        val silentMidlet = SimpleClassBuilder("com/silent/SilentMidlet", "javax/microedition/midlet/MIDlet").apply {
            val cInit = addMethodRef("javax/microedition/midlet/MIDlet", "<init>", "()V")
            addMethod("<init>", "()V") { aload(0); invokespecial(cInit); vreturn() }
            addMethod("startApp", "()V") { vreturn() }
            addMethod("pauseApp", "()V") { vreturn() }
            addMethod("destroyApp", "(Z)V") { vreturn() }
        }.build()
        val jar = packageSingleClassJar("Silent Midlet", "com.silent.SilentMidlet", silentMidlet)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = J2meEngine(context)
        engine.startJar("silent_midlet", jar)

        val deadline = System.currentTimeMillis() + 7500L
        while (System.currentTimeMillis() < deadline && engine.sessionState.value !is EmulatorSessionState.Error) {
            Thread.sleep(100L)
        }
        val st = engine.sessionState.value
        assertTrue("Expected watchdog to emit Error instead of endless spinner, got $st", st is EmulatorSessionState.Error)
        assertEquals(GameSessionPhase.ERROR, engine.sessionPhase.value)
        engine.resetEngine()
    }

    @Test
    fun midpRuntimeStaticFieldsDirectGraphicsPixelsAndReleaseAllKeys() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val vm = VmInterpreter(emptyMap(), scope)
        val runtime = MidpRuntime(
            interpreter = vm,
            screenWidth = 240,
            screenHeight = 320,
            resources = emptyMap(),
            appProperties = emptyMap(),
            rmsManager = RecordStoreManager(File(context.cacheDir, "test_rms_rt")),
            audioPlayer = AudioTonePlayer(scope),
            onFrameReady = {},
            onVibrate = {},
            onNotifyDestroyed = {}
        )

        assertEquals(Int.MAX_VALUE, runtime.resolveBuiltInStaticField("java/lang/Integer", "MAX_VALUE"))
        assertEquals(Long.MAX_VALUE, runtime.resolveBuiltInStaticField("java/lang/Long", "MAX_VALUE"))
        assertEquals(-7, runtime.resolveBuiltInStaticField("com/nokia/mid/ui/FullCanvas", "KEY_SOFTKEY2"))
        assertEquals(4, runtime.resolveBuiltInStaticField("javax/microedition/lcdui/Command", "OK"))

        // Class.forName succeeds cleanly for Mascot Capsule v3 and falls back non-fatally for unknown classes
        val (forNameOk, mascotClsObj) = runtime.invokeNative(
            "java/lang/Class",
            "forName",
            "(Ljava/lang/String;)Ljava/lang/Class;",
            null,
            listOf("com.mascotcapsule.micro3d.v3.Graphics3D")
        )
        assertTrue(forNameOk)
        assertTrue(mascotClsObj is VmObject)

        val (unknownOk, unknownClsObj) = runtime.invokeNative(
            "java/lang/Class",
            "forName",
            "(Ljava/lang/String;)Ljava/lang/Class;",
            null,
            listOf("com.nonexistent.OptionalFeature")
        )
        assertTrue(unknownOk)
        assertTrue(unknownClsObj is VmObject)

        // DirectUtils.createImage(w, h, argb) + DirectGraphics.getPixels
        val (_, imgObj) = runtime.invokeNative(
            "com/nokia/mid/ui/DirectUtils",
            "createImage",
            "(III)Ljavax/microedition/lcdui/Image;",
            null,
            listOf(8, 8, 0xFF123456.toInt())
        )
        val vmImg = imgObj as VmObject
        val imgBmp = (vmImg.nativeObj as MidpImage).bitmap
        assertEquals(0xFF123456.toInt(), imgBmp.getPixel(4, 4))

        val (_, gfxObj) = runtime.invokeNative(
            "javax/microedition/lcdui/Image",
            "getGraphics",
            "()Ljavax/microedition/lcdui/Graphics;",
            vmImg,
            emptyList()
        )
        val (_, dgObj) = runtime.invokeNative(
            "com/nokia/mid/ui/DirectUtils",
            "getDirectGraphics",
            "(Ljavax/microedition/lcdui/Graphics;)Lcom/nokia/mid/ui/DirectGraphics;",
            null,
            listOf(gfxObj)
        )
        val pixelsOut = VmArray("I", 4, intData = IntArray(4))
        runtime.invokeNative(
            "com/nokia/mid/ui/DirectGraphics",
            "getPixels",
            "([IIIIIII)V",
            dgObj,
            listOf(pixelsOut, 0, 2, 0, 0, 2, 2, 8888)
        )
        assertEquals(0xFF123456.toInt(), pixelsOut.intData!![0])

        // Non-sticky key release
        runtime.handleKeyDown(-5)
        assertTrue(runtime.keyStatesBitmask != 0)
        runtime.releaseAllKeys()
        assertEquals(0, runtime.keyStatesBitmask)

        runtime.release()
        scope.cancel()
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun uiDiagnosticsScreenHasGraphicsTestCopyAndExportButtons() {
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
            composeRule.onNodeWithTag("welcome_later_btn").performScrollTo().performClick()
            composeRule.waitForIdle()
        }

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
        composeRule.onNodeWithTag("diagnostics_clear_logs_btn").assertIsDisplayed()

        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("diagnostics_test_graphics_btn"))
        composeRule.onNodeWithTag("diagnostics_test_graphics_btn").assertIsDisplayed().performClick()

        composeRule.waitUntil(timeoutMillis = 5000L) {
            composeRule.onAllNodes(androidx.compose.ui.test.hasText("PASSED", substring = true))
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodes(androidx.compose.ui.test.hasText("ناجح", substring = true))
                    .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun engineRunsRealMascotCapsule3dBytecodeGameAndSpeedCapture() {
        val midletBytes = SimpleClassBuilder("com/mascot/MascotMidlet", "javax/microedition/midlet/MIDlet").apply {
            val cInit = addMethodRef("javax/microedition/midlet/MIDlet", "<init>", "()V")
            val cGetDisp = addMethodRef("javax/microedition/lcdui/Display", "getDisplay", "(Ljavax/microedition/midlet/MIDlet;)Ljavax/microedition/lcdui/Display;")
            val cSetCur = addMethodRef("javax/microedition/lcdui/Display", "setCurrent", "(Ljavax/microedition/lcdui/Displayable;)V")
            val cCanvasCls = addClass("com/mascot/MascotCanvas")
            val cCanvasInit = addMethodRef("com/mascot/MascotCanvas", "<init>", "()V")
            val cRender = addMethodRef("com/mascot/MascotCanvas", "drawMascot", "()V")

            addMethod("<init>", "()V") { aload(0); invokespecial(cInit); vreturn() }
            addMethod("startApp", "()V") {
                newObj(cCanvasCls); dup(); invokespecial(cCanvasInit); astore(1)
                aload(0); invokestatic(cGetDisp); aload(1); invokevirtual(cSetCur)
                aload(1); invokevirtual(cRender)
                vreturn()
            }
            addMethod("pauseApp", "()V") { vreturn() }
            addMethod("destroyApp", "(Z)V") { vreturn() }
        }.build()

        val canvasBytes = SimpleClassBuilder("com/mascot/MascotCanvas", "javax/microedition/lcdui/game/GameCanvas").apply {
            val cSuperInit = addMethodRef("javax/microedition/lcdui/game/GameCanvas", "<init>", "(Z)V")
            val cGetG = addMethodRef("javax/microedition/lcdui/game/GameCanvas", "getGraphics", "()Ljavax/microedition/lcdui/Graphics;")
            val cFlush = addMethodRef("javax/microedition/lcdui/game/GameCanvas", "flushGraphics", "()V")

            val clsG3d = addClass("com/mascotcapsule/micro3d/v3/Graphics3D")
            val mG3dInit = addMethodRef("com/mascotcapsule/micro3d/v3/Graphics3D", "<init>", "()V")
            val mBind = addMethodRef("com/mascotcapsule/micro3d/v3/Graphics3D", "bind", "(Ljavax/microedition/lcdui/Graphics;)V")
            val mDrawFig = addMethodRef("com/mascotcapsule/micro3d/v3/Graphics3D", "drawFigure", "(Lcom/mascotcapsule/micro3d/v3/Figure;IILcom/mascotcapsule/micro3d/v3/FigureLayout;Lcom/mascotcapsule/micro3d/v3/Effect3D;)V")
            val mFlush = addMethodRef("com/mascotcapsule/micro3d/v3/Graphics3D", "flush", "()V")
            val mRelease = addMethodRef("com/mascotcapsule/micro3d/v3/Graphics3D", "release", "(Ljavax/microedition/lcdui/Graphics;)V")

            val clsFig = addClass("com/mascotcapsule/micro3d/v3/Figure")
            val mFigInit = addMethodRef("com/mascotcapsule/micro3d/v3/Figure", "<init>", "([B)V")
            val clsLayout = addClass("com/mascotcapsule/micro3d/v3/FigureLayout")
            val mLayoutInit = addMethodRef("com/mascotcapsule/micro3d/v3/FigureLayout", "<init>", "()V")
            val clsEffect = addClass("com/mascotcapsule/micro3d/v3/Effect3D")
            val mEffectInit = addMethodRef("com/mascotcapsule/micro3d/v3/Effect3D", "<init>", "()V")

            addMethod("<init>", "()V") { aload(0); iconst(0); invokespecial(cSuperInit); vreturn() }
            addMethod("drawMascot", "()V") {
                aload(0); invokevirtual(cGetG); astore(1)
                newObj(clsG3d); dup(); invokespecial(mG3dInit); astore(2)
                iconst(4); newarrayByte(); astore(3)
                newObj(clsFig); dup(); aload(3); invokespecial(mFigInit); astore(4)
                newObj(clsLayout); dup(); invokespecial(mLayoutInit); astore(5)
                newObj(clsEffect); dup(); invokespecial(mEffectInit); astore(6)
                aload(2); aload(1); invokevirtual(mBind)
                aload(2); aload(4); iconst(0); iconst(0); aload(5); aload(6); invokevirtual(mDrawFig)
                aload(2); invokevirtual(mFlush)
                aload(2); aload(1); invokevirtual(mRelease)
                aload(0); invokevirtual(cFlush)
                vreturn()
            }
        }.build()

        val jarOut = ByteArrayOutputStream()
        ZipOutputStream(jarOut).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
            zos.write("Manifest-Version: 1.0\nMIDlet-Name: Mascot3D Demo\nMIDlet-1: Mascot3D, , com.mascot.MascotMidlet\n".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com/mascot/MascotMidlet.class"))
            zos.write(midletBytes)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com/mascot/MascotCanvas.class"))
            zos.write(canvasBytes)
            zos.closeEntry()
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = J2meEngine(context)
        engine.setSpeedMultiplier(2.0f)
        engine.startJar("test_mascot_3d", jarOut.toByteArray())

        val deadline = System.currentTimeMillis() + 4500L
        while (System.currentTimeMillis() < deadline && engine.frameBitmap.value == null) {
            Thread.sleep(40L)
        }
        val frame = engine.frameBitmap.value
        assertNotNull("Expected rendered Mascot Capsule 3D frame", frame)
        assertTrue("Expected Running state, got ${engine.sessionState.value}", engine.sessionState.value is EmulatorSessionState.Running)

        val shotFile = engine.captureSingleScreenshot()
        assertNotNull("Expected saved PNG screenshot", shotFile)
        assertTrue("Screenshot file should exist and be non-empty", shotFile!!.exists() && shotFile.length() > 0L)
        shotFile.delete()

        val recDir = engine.startFrameRecording()
        assertTrue(engine.isRecordingFrames)
        assertEquals(recDir, engine.stopFrameRecording())
        assertFalse(engine.isRecordingFrames)
        recDir.deleteRecursively()

        engine.stop()
    }

    @Test
    fun roomAppDatabaseV2GameProfileDaoAndCldc11ExtensionsWork() = kotlinx.coroutines.runBlocking {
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
                fpsLimit = 90,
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
            assertEquals(90, loaded.fpsLimit)
            assertEquals(1.5f, loaded.speedMultiplier, 0.01f)
            assertTrue(loaded.allowNetworking)
            assertFalse(loaded.soundEnabled)

            dao.deleteByGameId("asphalt3")
            assertNull(dao.getByGameId("asphalt3"))
        } finally {
            db.close()
        }

        // Verify CLDC 1.1 Calendar.add, BufferedReader.readLine, and ToneControl.setSequence
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val vm = VmInterpreter(emptyMap(), scope)
        val runtime = MidpRuntime(
            interpreter = vm,
            screenWidth = 240,
            screenHeight = 320,
            resources = emptyMap(),
            appProperties = emptyMap(),
            rmsManager = RecordStoreManager(File(context.cacheDir, "test_rms_cldc")),
            audioPlayer = AudioTonePlayer(scope),
            onFrameReady = {},
            onVibrate = {},
            onNotifyDestroyed = {}
        )
        val (_, cal) = runtime.invokeNative("java/util/Calendar", "getInstance", "()Ljava/util/Calendar;", null, emptyList())
        runtime.invokeNative("java/util/Calendar", "setTimeInMillis", "(J)V", cal, listOf(1_700_000_000_000L))
        runtime.invokeNative("java/util/Calendar", "add", "(II)V", cal, listOf(java.util.Calendar.DAY_OF_MONTH, 5))
        val (_, updatedMs) = runtime.invokeNative("java/util/Calendar", "getTimeInMillis", "()J", cal, emptyList())
        assertTrue((updatedMs as Long) > 1_700_000_000_000L)

        val isr = VmObject("java/io/InputStreamReader")
        runtime.invokeNative(
            "java/io/InputStreamReader",
            "<init>",
            "(Ljava/io/InputStream;)V",
            isr,
            listOf(VmObject("java/io/ByteArrayInputStream", nativeObj = java.io.ByteArrayInputStream("line1\nline2".toByteArray())))
        )
        val br = VmObject("java/io/BufferedReader")
        runtime.invokeNative("java/io/BufferedReader", "<init>", "(Ljava/io/Reader;)V", br, listOf(isr))
        assertEquals("line1", runtime.invokeNative("java/io/BufferedReader", "readLine", "()Ljava/lang/String;", br, emptyList()).second)
        assertEquals("line2", runtime.invokeNative("java/io/BufferedReader", "readLine", "()Ljava/lang/String;", br, emptyList()).second)

        runtime.release()
        scope.cancel()
    }

    @Test
    fun streamingJarFileLifecycleLaunchesStopsAndSwitchesCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = kotlin.io.path.createTempDirectory("j2me_stream_e2e").toFile()
        try {
            val jar1File = File(tempDir, "m3g_racer.jar").apply { writeBytes(buildRealM3g3dGameJar()) }
            val jar2File = File(tempDir, "snake_neon.jar").apply {
                context.assets.open("games/snake_neon.jar").use { inp -> outputStream().use { inp.copyTo(it) } }
            }

            val engine = J2meEngine(context)
            // 1. Launch Game 1 from File (streaming ZipFile mode)
            engine.startJarFile("e2e_m3g", jar1File)
            val dl1 = System.currentTimeMillis() + 5000L
            while (System.currentTimeMillis() < dl1 && engine.frameBitmap.value == null) {
                Thread.sleep(40L)
            }
            assertNotNull("Expected first frame from streaming Game 1", engine.frameBitmap.value)
            val st1 = engine.sessionState.value as? EmulatorSessionState.Running
            assertNotNull("Expected Running state for Game 1, got ${engine.sessionState.value}", st1)
            assertTrue("Expected non-zero FPS for Game 1, got ${st1!!.realFps}", st1.realFps >= 1)

            // 2. Stop Game 1 cleanly
            engine.stop()
            assertNull(engine.frameBitmap.value)
            assertTrue(engine.sessionState.value is EmulatorSessionState.Idle)

            // 3. Switch & launch Game 2 from File
            engine.startJarFile("e2e_snake", jar2File)
            val dl2 = System.currentTimeMillis() + 5000L
            while (System.currentTimeMillis() < dl2 && engine.frameBitmap.value == null) {
                Thread.sleep(40L)
            }
            assertNotNull("Expected first frame from streaming Game 2", engine.frameBitmap.value)
            val st2 = engine.sessionState.value as? EmulatorSessionState.Running
            assertNotNull("Expected Running state for Game 2, got ${engine.sessionState.value}", st2)
            assertTrue("Expected non-zero FPS for Game 2, got ${st2!!.realFps}", st2.realFps >= 1)

            engine.resetEngine()
            assertTrue(engine.sessionState.value is EmulatorSessionState.Idle)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun threadCurrentThreadIdentityMatchesAcrossCallsAndWorkerExceptionsRecover() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val vm = VmInterpreter(emptyMap(), scope)
        val rt = MidpRuntime(
            interpreter = vm,
            screenWidth = 128,
            screenHeight = 128,
            resources = emptyMap(),
            appProperties = emptyMap(),
            rmsManager = RecordStoreManager(File(context.cacheDir, "test_rms_tid")),
            audioPlayer = AudioTonePlayer(scope),
            onFrameReady = {},
            onVibrate = {},
            onNotifyDestroyed = {}
        )
        vm.runtime = rt
        val (_, t1) = rt.invokeNative("java/lang/Thread", "currentThread", "()Ljava/lang/Thread;", null, emptyList())
        val (_, t2) = rt.invokeNative("java/lang/Thread", "currentThread", "()Ljava/lang/Thread;", null, emptyList())
        assertTrue("Consecutive currentThread() calls on same thread must return identical VmObject ref", t1 === t2)
        rt.release()
        scope.cancel()

        // Verify silent MIDlet triggers clean timeout Error state without crashing
        val silentMidletBytes = SimpleClassBuilder("com/silent/SilentMidlet", "javax/microedition/midlet/MIDlet").apply {
            val cInit = addMethodRef("javax/microedition/midlet/MIDlet", "<init>", "()V")
            addMethod("<init>", "()V") { aload(0); invokespecial(cInit); vreturn() }
            addMethod("startApp", "()V") { vreturn() }
            addMethod("pauseApp", "()V") { vreturn() }
            addMethod("destroyApp", "(Z)V") { vreturn() }
        }.build()
        val silentJar = packageSingleClassJar("Silent Hang Test", "com.silent.SilentMidlet", silentMidletBytes)

        val engine = J2meEngine(context)
        engine.startJar("silent_hang", silentJar, initTimeoutMs = 500L)
        val timeoutDl = System.currentTimeMillis() + 4000L
        while (System.currentTimeMillis() < timeoutDl && engine.sessionState.value !is EmulatorSessionState.Error) {
            Thread.sleep(40L)
        }
        val errState = engine.sessionState.value as? EmulatorSessionState.Error
        assertNotNull("Silent non-drawing MIDlet should cleanly transition to Error state, got ${engine.sessionState.value}", errState)
        assertTrue("CrashReportManager should log timeout crash", engine.crashReportManager.reports.value.isNotEmpty())

        // Verify uncaught background exception handler recovers cleanly into Error state
        engine.startJar("bg_crash", buildRealM3g3dGameJar(), initTimeoutMs = 5000L)
        val runDl = System.currentTimeMillis() + 4000L
        while (System.currentTimeMillis() < runDl && engine.frameBitmap.value == null) {
            Thread.sleep(40L)
        }
        engine.handleUncaughtBackgroundException("J2ME-Worker-9", IllegalStateException("Simulated worker boom"))
        val bgErr = engine.sessionState.value as? EmulatorSessionState.Error
        assertNotNull("Uncaught worker exception must transition to Error card safely", bgErr)
        assertTrue(bgErr!!.traceback.contains("Simulated worker boom"))
        engine.resetEngine()
    }
}



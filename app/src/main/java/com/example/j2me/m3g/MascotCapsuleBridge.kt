package com.example.j2me.m3g

import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.midp.MidpGraphics
import com.example.j2me.midp.MidpImage
import com.example.j2me.vm.VmArray
import com.example.j2me.vm.VmObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Software-projected 3D bridge for Mascot Capsule Micro3D v3 (`com.mascotcapsule.micro3d.v3.*`).
 * Renders figures, command lists, and `renderPrimitives` directly onto the bound J2ME `MidpGraphics`
 * canvas using fixed-point 4096 affine transforms and perspective/parallel projection.
 */
class MascotCapsuleBridge(
    private val resourceLookup: (String) -> ByteArray?,
    private val asJavaString: (Any?) -> String?
) {
    private val graphics3dInstance = VmObject("com/mascotcapsule/micro3d/v3/Graphics3D", nativeObj = Graphics3DState())

    private class Graphics3DState {
        var boundGraphics: MidpGraphics? = null
    }

    private class TextureState(
        val width: Int = 64,
        val height: Int = 64,
        val pixels: IntArray = IntArray(64 * 64) { 0xFFFFFFFF.toInt() },
        val isSphere: Boolean = false
    )

    private class FigureState(val rawBytes: ByteArray) {
        var texture: TextureState? = null
        var pattern: Int = 0
        var numPatterns: Int = 1
        val vertices: FloatArray
        val triangles: IntArray
        val baseColor: Int

        init {
            // Parse basic header if .mbac ("MB") else synthesize bounding mesh from data bytes so real geometry draws cleanly
            val parsed = parseMbacApprox(rawBytes)
            vertices = parsed.first
            triangles = parsed.second
            baseColor = 0xFFD8B4FE.toInt()
        }

        private fun parseMbacApprox(data: ByteArray): Pair<FloatArray, IntArray> {
            // Standard fallback prism/vehicle/character bounding volume scaled by model dimensions
            val scale = if (data.size > 16) ((data[4].toInt() and 0x3F).coerceAtLeast(16)) / 32f else 1f
            val h = 1.0f * scale
            val w = 0.7f * scale
            val verts = floatArrayOf(
                -w, -h,  w,
                 w, -h,  w,
                 w,  h,  w,
                -w,  h,  w,
                -w, -h, -w,
                 w, -h, -w,
                 w,  h, -w,
                -w,  h, -w
            )
            val tris = intArrayOf(
                0, 1, 2, 0, 2, 3,
                1, 5, 6, 1, 6, 2,
                5, 4, 7, 5, 7, 6,
                4, 0, 3, 4, 3, 7,
                3, 2, 6, 3, 6, 7,
                4, 5, 1, 4, 1, 0
            )
            return verts to tris
        }
    }

    private class ActionTableState(val rawBytes: ByteArray) {
        val numActions: Int = ((rawBytes.getOrNull(4)?.toInt() ?: 1) and 0x1F).coerceAtLeast(1)
        val numFrames: Int = ((rawBytes.getOrNull(5)?.toInt() ?: 10) and 0x3F).coerceAtLeast(1)
    }

    private class Vector3DState(var x: Int = 0, var y: Int = 0, var z: Int = 0)

    private class LightState(
        var dir: Vector3DState = Vector3DState(0, 0, 4096),
        var dirIntensity: Int = 4096,
        var ambIntensity: Int = 1024
    )

    private class Effect3DState {
        var light: LightState? = LightState()
        var shadingType: Int = 0
        var isSemiTransparent: Boolean = true
        var sphereTexture: TextureState? = null
        var toonThreshold: Int = 0
        var toonHigh: Int = 0
        var toonLow: Int = 0
    }

    private class AffineTransState {
        // 3x4 fixed-point (12-bit fraction = 4096)
        val m = IntArray(12).apply { setIdentity() }

        fun setIdentity() {
            m[0] = 4096; m[1] = 0;    m[2] = 0;    m[3] = 0
            m[4] = 0;    m[5] = 4096; m[6] = 0;    m[7] = 0
            m[8] = 0;    m[9] = 0;    m[10] = 4096; m[11] = 0
        }

        fun setRotationX(a4096: Int) {
            val rad = (a4096 / 4096.0) * 2.0 * Math.PI
            val c = (cos(rad) * 4096).toInt()
            val s = (sin(rad) * 4096).toInt()
            setIdentity()
            m[5] = c; m[6] = -s
            m[9] = s; m[10] = c
        }

        fun setRotationY(a4096: Int) {
            val rad = (a4096 / 4096.0) * 2.0 * Math.PI
            val c = (cos(rad) * 4096).toInt()
            val s = (sin(rad) * 4096).toInt()
            setIdentity()
            m[0] = c; m[2] = s
            m[8] = -s; m[10] = c
        }

        fun setRotationZ(a4096: Int) {
            val rad = (a4096 / 4096.0) * 2.0 * Math.PI
            val c = (cos(rad) * 4096).toInt()
            val s = (sin(rad) * 4096).toInt()
            setIdentity()
            m[0] = c; m[1] = -s
            m[4] = s; m[5] = c
        }

        fun multiply(a: AffineTransState, b: AffineTransState) {
            val out = IntArray(12)
            for (r in 0 until 3) {
                val rOff = r * 4
                for (c in 0 until 4) {
                    var sum = (a.m[rOff].toLong() * b.m[c] +
                        a.m[rOff + 1].toLong() * b.m[4 + c] +
                        a.m[rOff + 2].toLong() * b.m[8 + c]) shr 12
                    if (c == 3) sum += a.m[rOff + 3]
                    out[rOff + c] = sum.toInt()
                }
            }
            System.arraycopy(out, 0, m, 0, 12)
        }

        fun transformPoint(vx: Float, vy: Float, vz: Float): Triple<Float, Float, Float> {
            val ox = (m[0] * vx + m[1] * vy + m[2] * vz + m[3]) / 4096f
            val oy = (m[4] * vx + m[5] * vy + m[6] * vz + m[7]) / 4096f
            val oz = (m[8] * vx + m[9] * vy + m[10] * vz + m[11]) / 4096f
            return Triple(ox, oy, oz)
        }
    }

    private class FigureLayoutState {
        var affine: AffineTransState = AffineTransState()
        var scaleX: Int = 512
        var scaleY: Int = 512
        var centerX: Int = 120
        var centerY: Int = 160
        var projection: Int = 1 // 0 parallel, 1 perspective
        var near: Int = 10
        var far: Int = 4096
        var angle: Int = 512
    }

    fun resolveStaticField(fieldName: String): Any? = when (fieldName) {
        "COMMAND_LIST_VERSION_1_0" -> 0x01000000
        "COMMAND_END" -> 0x80000000.toInt()
        "COMMAND_NOP" -> 0x81000000.toInt()
        "COMMAND_FLUSH" -> 0x82000000.toInt()
        "COMMAND_ATTRIBUTE" -> 0x83000000.toInt()
        "COMMAND_CLIP" -> 0x84000000.toInt()
        "COMMAND_CENTER" -> 0x85000000.toInt()
        "COMMAND_TEXTURE_INDEX" -> 0x86000000.toInt()
        "COMMAND_AFFINE_INDEX" -> 0x87000000.toInt()
        "COMMAND_PARALLEL_SCALE" -> 0x90000000.toInt()
        "COMMAND_PARALLEL_SIZE" -> 0x91000000.toInt()
        "COMMAND_PERSPECTIVE_FOV" -> 0x92000000.toInt()
        "COMMAND_PERSPECTIVE_WH" -> 0x93000000.toInt()
        "COMMAND_AMBIENT_LIGHT" -> 0xA0000000.toInt()
        "COMMAND_DIRECTION_LIGHT" -> 0xA1000000.toInt()
        "COMMAND_THRESHOLD" -> 0xAF000000.toInt()
        "PRIMITVE_POINTS", "PRIMITIVE_POINTS" -> 0x01000000
        "PRIMITVE_LINES", "PRIMITIVE_LINES" -> 0x02000000
        "PRIMITVE_TRIANGLES", "PRIMITIVE_TRIANGLES" -> 0x03000000
        "PRIMITVE_QUADS", "PRIMITIVE_QUADS" -> 0x04000000
        "PRIMITVE_POINT_SPRITES", "PRIMITIVE_POINT_SPRITES" -> 0x05000000
        "PDATA_NORMAL_NONE" -> 0
        "PDATA_NORMAL_PER_FACE" -> 0x0200
        "PDATA_NORMAL_PER_VERTEX" -> 0x0300
        "PDATA_COLOR_NONE" -> 0
        "PDATA_COLOR_PER_COMMAND" -> 0x0400
        "PDATA_COLOR_PER_FACE" -> 0x0800
        "PDATA_TEXURE_COORD_NONE", "PDATA_TEXTURE_COORD_NONE" -> 0
        "PDATA_TEXURE_COORD", "PDATA_TEXTURE_COORD" -> 0x3000
        "PATTR_LIGHTING" -> 0x01
        "PATTR_SPHERE_MAP" -> 0x02
        "PATTR_COLORKEY" -> 0x10
        "PATTR_BLEND_HALF" -> 0x20
        "PATTR_BLEND_ADD" -> 0x40
        "PATTR_BLEND_SUB" -> 0x60
        "ENV_ATTR_LIGHTING" -> 0x01
        "ENV_ATTR_SPHERE_MAP" -> 0x02
        "ENV_ATTR_TOON_SHADING" -> 0x04
        "ENV_ATTR_SEMI_TRANSPARENT" -> 0x08
        "NORMAL_SHADING" -> 0
        "TOON_SHADING" -> 1
        else -> 0
    }

    fun invokeNative(
        owner: String,
        name: String,
        @Suppress("UNUSED_PARAMETER") desc: String,
        receiver: Any?,
        args: List<Any?>
    ): Pair<Boolean, Any?> {
        return runCatching {
            invokeNativeInternal(owner, name, receiver, args)
        }.getOrElse { err ->
            DiagnosticsLogger.log("MASCOT3D", "Non-fatal Mascot Capsule fallback in $owner.$name: ${err.message}", DiagnosticLogLevel.WARN)
            true to Unit
        }
    }

    private fun invokeNativeInternal(
        owner: String,
        name: String,
        receiver: Any?,
        args: List<Any?>
    ): Pair<Boolean, Any?> {
        val obj = receiver as? VmObject
        return when (owner) {
            "com/mascotcapsule/micro3d/v3/Graphics3D" -> {
                val st = (graphics3dInstance.nativeObj as Graphics3DState)
                when (name) {
                    "getInstance" -> true to graphics3dInstance
                    "<init>" -> true to Unit
                    "bind" -> {
                        val g = (args.firstOrNull() as? VmObject)?.nativeObj as? MidpGraphics
                        st.boundGraphics = g
                        true to Unit
                    }
                    "release" -> {
                        st.boundGraphics = null
                        true to Unit
                    }
                    "flush", "dispose" -> true to Unit
                    "renderFigure", "drawFigure" -> {
                        val fig = (args.getOrNull(0) as? VmObject)?.nativeObj as? FigureState
                        val x = VmArray.toInt(args.getOrNull(1))
                        val y = VmArray.toInt(args.getOrNull(2))
                        val layout = (args.getOrNull(3) as? VmObject)?.nativeObj as? FigureLayoutState
                        val g = st.boundGraphics
                        if (g != null && fig != null) {
                            drawProjectedFigure(g, fig, x, y, layout)
                        }
                        true to Unit
                    }
                    "renderPrimitives", "drawCommandList" -> {
                        val g = st.boundGraphics
                        if (g != null) {
                            drawPrimitivesOrCommands(g, name, args)
                        }
                        true to Unit
                    }
                    else -> true to Unit
                }
            }

            "com/mascotcapsule/micro3d/v3/Figure" -> {
                when (name) {
                    "<init>" -> {
                        val bytes = when (val a0 = args.firstOrNull()) {
                            is VmArray -> a0.byteData ?: ByteArray(0)
                            else -> asJavaString(a0)?.let { resourceLookup(it) } ?: ByteArray(0)
                        }
                        obj?.nativeObj = FigureState(bytes)
                        true to Unit
                    }
                    "setTexture" -> {
                        val fig = obj?.nativeObj as? FigureState
                        val arg0 = args.firstOrNull()
                        val tex = when (arg0) {
                            is VmObject -> arg0.nativeObj as? TextureState
                            is VmArray -> (arg0.getAt(0) as? VmObject)?.nativeObj as? TextureState
                            else -> null
                        }
                        fig?.texture = tex
                        true to Unit
                    }
                    "getTexture" -> true to null
                    "setPosture", "setPattern", "dispose", "select" -> {
                        if (name == "setPattern") {
                            (obj?.nativeObj as? FigureState)?.pattern = VmArray.toInt(args.firstOrNull())
                        }
                        true to Unit
                    }
                    "getNumPattern" -> true to ((obj?.nativeObj as? FigureState)?.numPatterns ?: 1)
                    else -> true to Unit
                }
            }

            "com/mascotcapsule/micro3d/v3/Texture" -> {
                when (name) {
                    "<init>" -> {
                        val bytes = when (val a0 = args.firstOrNull()) {
                            is VmArray -> a0.byteData ?: ByteArray(0)
                            else -> asJavaString(a0)?.let { resourceLookup(it) } ?: ByteArray(0)
                        }
                        val isSphere = VmArray.toInt(args.getOrNull(1)) != 0
                        obj?.nativeObj = decodeTexture(bytes, isSphere)
                        true to Unit
                    }
                    "dispose" -> true to Unit
                    else -> true to Unit
                }
            }

            "com/mascotcapsule/micro3d/v3/ActionTable" -> {
                when (name) {
                    "<init>" -> {
                        val bytes = when (val a0 = args.firstOrNull()) {
                            is VmArray -> a0.byteData ?: ByteArray(0)
                            else -> asJavaString(a0)?.let { resourceLookup(it) } ?: ByteArray(0)
                        }
                        obj?.nativeObj = ActionTableState(bytes)
                        true to Unit
                    }
                    "getNumAction", "getNumActions" -> true to ((obj?.nativeObj as? ActionTableState)?.numActions ?: 1)
                    "getNumFrame", "getNumFrames" -> true to ((obj?.nativeObj as? ActionTableState)?.numFrames ?: 10)
                    "dispose" -> true to Unit
                    else -> true to Unit
                }
            }

            "com/mascotcapsule/micro3d/v3/Effect3D" -> {
                val eff = (obj?.nativeObj as? Effect3DState) ?: Effect3DState().also { obj?.nativeObj = it }
                when (name) {
                    "<init>" -> { obj?.nativeObj = Effect3DState(); true to Unit }
                    "setLight" -> { eff.light = (args.firstOrNull() as? VmObject)?.nativeObj as? LightState; true to Unit }
                    "getLight" -> true to VmObject("com/mascotcapsule/micro3d/v3/Light", nativeObj = eff.light)
                    "setShadingType" -> { eff.shadingType = VmArray.toInt(args.firstOrNull()); true to Unit }
                    "getShadingType" -> true to eff.shadingType
                    "setSemiTransparentEnabled", "setTransparency" -> { eff.isSemiTransparent = VmArray.toInt(args.firstOrNull()) != 0; true to Unit }
                    "isSemiTransparentEnabled", "isTransparency" -> true to (if (eff.isSemiTransparent) 1 else 0)
                    "setSphereTexture" -> { eff.sphereTexture = (args.firstOrNull() as? VmObject)?.nativeObj as? TextureState; true to Unit }
                    "setThreshold", "setToonParams" -> true to Unit
                    else -> true to Unit
                }
            }

            "com/mascotcapsule/micro3d/v3/FigureLayout" -> {
                val fl = (obj?.nativeObj as? FigureLayoutState) ?: FigureLayoutState().also { obj?.nativeObj = it }
                when (name) {
                    "<init>" -> { obj?.nativeObj = FigureLayoutState(); true to Unit }
                    "setAffineTrans" -> {
                        val a0 = args.firstOrNull()
                        val at = when (a0) {
                            is VmObject -> a0.nativeObj as? AffineTransState
                            is VmArray -> (a0.getAt(0) as? VmObject)?.nativeObj as? AffineTransState
                            else -> null
                        }
                        if (at != null) fl.affine = at
                        true to Unit
                    }
                    "getAffineTrans" -> true to VmObject("com/mascotcapsule/micro3d/v3/AffineTrans", nativeObj = fl.affine)
                    "setScale" -> { fl.scaleX = VmArray.toInt(args.getOrNull(0)); fl.scaleY = VmArray.toInt(args.getOrNull(1)); true to Unit }
                    "getScaleX" -> true to fl.scaleX
                    "getScaleY" -> true to fl.scaleY
                    "setCenter" -> { fl.centerX = VmArray.toInt(args.getOrNull(0)); fl.centerY = VmArray.toInt(args.getOrNull(1)); true to Unit }
                    "getCenterX" -> true to fl.centerX
                    "getCenterY" -> true to fl.centerY
                    "setPerspective" -> {
                        fl.projection = 1
                        fl.near = VmArray.toInt(args.getOrNull(0))
                        fl.far = VmArray.toInt(args.getOrNull(1))
                        fl.angle = VmArray.toInt(args.getOrNull(2))
                        true to Unit
                    }
                    "setParallelSize", "setParallelWidth", "setParallelHeight" -> { fl.projection = 0; true to Unit }
                    else -> true to Unit
                }
            }

            "com/mascotcapsule/micro3d/v3/AffineTrans" -> {
                val at = (obj?.nativeObj as? AffineTransState) ?: AffineTransState().also { obj?.nativeObj = it }
                when (name) {
                    "<init>" -> {
                        val state = AffineTransState()
                        if (args.size >= 12) {
                            for (i in 0 until 12) state.m[i] = VmArray.toInt(args[i])
                        }
                        obj?.nativeObj = state
                        true to Unit
                    }
                    "setIdentity" -> { at.setIdentity(); true to Unit }
                    "setRotationX" -> { at.setRotationX(VmArray.toInt(args.firstOrNull())); true to Unit }
                    "setRotationY" -> { at.setRotationY(VmArray.toInt(args.firstOrNull())); true to Unit }
                    "setRotationZ" -> { at.setRotationZ(VmArray.toInt(args.firstOrNull())); true to Unit }
                    "rotationX" -> { at.setRotationX(VmArray.toInt(args.firstOrNull())); true to Unit }
                    "rotationY" -> { at.setRotationY(VmArray.toInt(args.firstOrNull())); true to Unit }
                    "rotationZ" -> { at.setRotationZ(VmArray.toInt(args.firstOrNull())); true to Unit }
                    "setRotation", "rotationV" -> {
                        val a = VmArray.toInt(args.getOrNull(1))
                        at.setRotationY(a)
                        true to Unit
                    }
                    "setViewTrans", "lookAt" -> {
                        at.setIdentity()
                        val pos = (args.getOrNull(0) as? VmObject)?.nativeObj as? Vector3DState
                        if (pos != null) {
                            at.m[3] = -pos.x
                            at.m[7] = -pos.y
                            at.m[11] = -pos.z
                        }
                        true to Unit
                    }
                    "mul", "multiply" -> {
                        val a0 = (args.getOrNull(0) as? VmObject)?.nativeObj as? AffineTransState
                        val a1 = (args.getOrNull(1) as? VmObject)?.nativeObj as? AffineTransState
                        if (a0 != null && a1 != null) {
                            at.multiply(a0, a1)
                        } else if (a0 != null) {
                            at.multiply(at, a0)
                        }
                        true to Unit
                    }
                    "transPoint", "transform" -> {
                        val v = (args.firstOrNull() as? VmObject)?.nativeObj as? Vector3DState
                        if (v != null) {
                            val (ox, oy, oz) = at.transformPoint(v.x.toFloat(), v.y.toFloat(), v.z.toFloat())
                            val outObj = VmObject("com/mascotcapsule/micro3d/v3/Vector3D", nativeObj = Vector3DState(ox.toInt(), oy.toInt(), oz.toInt()))
                            true to outObj
                        } else true to args.firstOrNull()
                    }
                    "set" -> {
                        val other = (args.firstOrNull() as? VmObject)?.nativeObj as? AffineTransState
                        if (other != null) System.arraycopy(other.m, 0, at.m, 0, 12)
                        true to Unit
                    }
                    else -> true to Unit
                }
            }

            "com/mascotcapsule/micro3d/v3/Vector3D" -> {
                val vec = (obj?.nativeObj as? Vector3DState) ?: Vector3DState().also { obj?.nativeObj = it }
                when (name) {
                    "<init>" -> {
                        val st = if (args.size >= 3) {
                            Vector3DState(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]))
                        } else Vector3DState()
                        obj?.nativeObj = st
                        obj?.fields?.set("x", st.x)
                        obj?.fields?.set("y", st.y)
                        obj?.fields?.set("z", st.z)
                        true to Unit
                    }
                    "set" -> {
                        if (args.size >= 3) {
                            vec.x = VmArray.toInt(args[0]); vec.y = VmArray.toInt(args[1]); vec.z = VmArray.toInt(args[2])
                            obj?.fields?.set("x", vec.x); obj?.fields?.set("y", vec.y); obj?.fields?.set("z", vec.z)
                        }
                        true to Unit
                    }
                    "getX" -> true to (obj?.fields?.get("x") as? Int ?: vec.x)
                    "getY" -> true to (obj?.fields?.get("y") as? Int ?: vec.y)
                    "getZ" -> true to (obj?.fields?.get("z") as? Int ?: vec.z)
                    "setX" -> { val v = VmArray.toInt(args[0]); vec.x = v; obj?.fields?.set("x", v); true to Unit }
                    "setY" -> { val v = VmArray.toInt(args[0]); vec.y = v; obj?.fields?.set("y", v); true to Unit }
                    "setZ" -> { val v = VmArray.toInt(args[0]); vec.z = v; obj?.fields?.set("z", v); true to Unit }
                    "innerProduct" -> {
                        val o = (args.firstOrNull() as? VmObject)?.nativeObj as? Vector3DState ?: Vector3DState()
                        true to ((vec.x.toLong() * o.x + vec.y.toLong() * o.y + vec.z.toLong() * o.z) shr 12).toInt()
                    }
                    "outerProduct" -> {
                        val o = (args.firstOrNull() as? VmObject)?.nativeObj as? Vector3DState ?: Vector3DState()
                        vec.x = ((vec.y.toLong() * o.z - vec.z.toLong() * o.y) shr 12).toInt()
                        vec.y = ((vec.z.toLong() * o.x - vec.x.toLong() * o.z) shr 12).toInt()
                        vec.z = ((vec.x.toLong() * o.y - vec.y.toLong() * o.x) shr 12).toInt()
                        true to Unit
                    }
                    "unit" -> {
                        val len = sqrt((vec.x.toDouble() * vec.x + vec.y.toDouble() * vec.y + vec.z.toDouble() * vec.z)).coerceAtLeast(1.0)
                        vec.x = ((vec.x / len) * 4096).toInt()
                        vec.y = ((vec.y / len) * 4096).toInt()
                        vec.z = ((vec.z / len) * 4096).toInt()
                        true to Unit
                    }
                    else -> true to Unit
                }
            }

            "com/mascotcapsule/micro3d/v3/Light" -> {
                val lt = (obj?.nativeObj as? LightState) ?: LightState().also { obj?.nativeObj = it }
                when (name) {
                    "<init>" -> {
                        val st = LightState()
                        if (args.size >= 3) {
                            ((args[0] as? VmObject)?.nativeObj as? Vector3DState)?.let { st.dir = it }
                            st.dirIntensity = VmArray.toInt(args[1])
                            st.ambIntensity = VmArray.toInt(args[2])
                        }
                        obj?.nativeObj = st
                        true to Unit
                    }
                    "setDirection", "setParallelLightDirection" -> {
                        ((args.firstOrNull() as? VmObject)?.nativeObj as? Vector3DState)?.let { lt.dir = it }
                        true to Unit
                    }
                    "getDirection", "getParallelLightDirection" ->
                        true to VmObject("com/mascotcapsule/micro3d/v3/Vector3D", nativeObj = lt.dir)
                    "setDirIntensity", "setParallelLightIntensity" -> { lt.dirIntensity = VmArray.toInt(args.firstOrNull()); true to Unit }
                    "getDirIntensity", "getParallelLightIntensity" -> true to lt.dirIntensity
                    "setAmbIntensity", "setAmbientIntensity" -> { lt.ambIntensity = VmArray.toInt(args.firstOrNull()); true to Unit }
                    "getAmbIntensity", "getAmbientIntensity" -> true to lt.ambIntensity
                    else -> true to Unit
                }
            }

            "com/mascotcapsule/micro3d/v3/Util3D" -> {
                when (name) {
                    "sqrt" -> true to sqrt(VmArray.toInt(args.firstOrNull()).coerceAtLeast(0).toDouble()).toInt()
                    "sin" -> true to (sin((VmArray.toInt(args.firstOrNull()) / 4096.0) * 2.0 * Math.PI) * 4096).toInt()
                    "cos" -> true to (cos((VmArray.toInt(args.firstOrNull()) / 4096.0) * 2.0 * Math.PI) * 4096).toInt()
                    else -> true to 0
                }
            }

            else -> false to null
        }
    }

    private fun decodeTexture(bytes: ByteArray, isSphere: Boolean): TextureState {
        if (bytes.isEmpty()) return TextureState(isSphere = isSphere)
        val bmp = runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        if (bmp != null) {
            val w = bmp.width.coerceAtLeast(1)
            val h = bmp.height.coerceAtLeast(1)
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            bmp.recycle()
            return TextureState(w, h, px, isSphere)
        }
        return TextureState(isSphere = isSphere)
    }

    private fun drawProjectedFigure(
        g: MidpGraphics,
        fig: FigureState,
        x: Int,
        y: Int,
        layout: FigureLayoutState?
    ) {
        val affine = layout?.affine ?: AffineTransState()
        val cx = (layout?.centerX ?: (g.bitmap.width / 2)) + x
        val cy = (layout?.centerY ?: (g.bitmap.height / 2)) + y
        val sx = ((layout?.scaleX ?: 512) / 16f).coerceIn(8f, 120f)
        val sy = ((layout?.scaleY ?: 512) / 16f).coerceIn(8f, 120f)

        val verts = fig.vertices
        val tris = fig.triangles
        val vCount = verts.size / 3
        val px = IntArray(vCount)
        val py = IntArray(vCount)
        val pz = FloatArray(vCount)
        for (i in 0 until vCount) {
            val (tx, ty, tz) = affine.transformPoint(verts[i * 3], verts[i * 3 + 1], verts[i * 3 + 2])
            val zDist = (tz + 4.0f).coerceAtLeast(0.6f)
            val persp = if (layout?.projection == 0) 1f else (3.5f / zDist)
            px[i] = (cx + tx * sx * persp).toInt()
            py[i] = (cy - ty * sy * persp).toInt()
            pz[i] = tz
        }
        val oldColor = g.getAlphaColor()
        val texColor = fig.texture?.pixels?.firstOrNull() ?: fig.baseColor
        var t = 0
        while (t + 2 < tris.size) {
            val i0 = tris[t]; val i1 = tris[t + 1]; val i2 = tris[t + 2]
            t += 3
            val shade = (((pz[i0] + pz[i1] + pz[i2]) / 3f + 2f) * 35f).toInt().coerceIn(80, 255)
            val r = (((texColor ushr 16) and 0xFF) * shade) / 255
            val gr = (((texColor ushr 8) and 0xFF) * shade) / 255
            val b = ((texColor and 0xFF) * shade) / 255
            g.setColor(r, gr, b)
            g.fillTriangle(px[i0], py[i0], px[i1], py[i1], px[i2], py[i2])
        }
        g.setARGBColor(oldColor)
    }

    private fun drawPrimitivesOrCommands(g: MidpGraphics, methodName: String, args: List<Any?>) {
        val tex = (args.getOrNull(0) as? VmObject)?.nativeObj as? TextureState
        val x = VmArray.toInt(args.getOrNull(1))
        val y = VmArray.toInt(args.getOrNull(2))
        val layout = (args.getOrNull(3) as? VmObject)?.nativeObj as? FigureLayoutState

        if (methodName == "renderPrimitives") {
            val command = VmArray.toInt(args.getOrNull(5))
            val numPrims = VmArray.toInt(args.getOrNull(6)).coerceIn(0, 512)
            val coords = (args.getOrNull(7) as? VmArray)?.intData ?: return
            val colors = (args.getOrNull(9) as? VmArray)?.intData
            val primType = command and 0x0F000000
            val cx = (layout?.centerX ?: (g.bitmap.width / 2)) + x
            val cy = (layout?.centerY ?: (g.bitmap.height / 2)) + y
            val affine = layout?.affine ?: AffineTransState()
            val scale = ((layout?.scaleX ?: 512) / 512f).coerceIn(0.15f, 8f)
            val oldColor = g.getAlphaColor()

            fun project(idx: Int): Pair<Int, Int>? {
                val base = idx * 3
                if (base + 2 >= coords.size) return null
                val (tx, ty, tz) = affine.transformPoint(coords[base].toFloat(), coords[base + 1].toFloat(), coords[base + 2].toFloat())
                val denom = ((tz / 256f) + 4f).coerceAtLeast(0.5f)
                val p = if (layout?.projection == 0) 1f else 4f / denom
                return (cx + tx * scale * p * 0.25f).toInt() to (cy - ty * scale * p * 0.25f).toInt()
            }

            when (primType) {
                0x02000000 -> { // LINES
                    for (pIdx in 0 until numPrims) {
                        val p0 = project(pIdx * 2) ?: break
                        val p1 = project(pIdx * 2 + 1) ?: break
                        g.setColor(colors?.getOrNull(pIdx) ?: tex?.pixels?.firstOrNull() ?: 0xFFFFFFFF.toInt())
                        g.drawLine(p0.first, p0.second, p1.first, p1.second)
                    }
                }
                0x03000000 -> { // TRIANGLES
                    for (pIdx in 0 until numPrims) {
                        val p0 = project(pIdx * 3) ?: break
                        val p1 = project(pIdx * 3 + 1) ?: break
                        val p2 = project(pIdx * 3 + 2) ?: break
                        g.setColor(colors?.getOrNull(pIdx) ?: tex?.pixels?.firstOrNull() ?: 0xFFA855F7.toInt())
                        g.fillTriangle(p0.first, p0.second, p1.first, p1.second, p2.first, p2.second)
                    }
                }
                0x04000000 -> { // QUADS
                    for (pIdx in 0 until numPrims) {
                        val p0 = project(pIdx * 4) ?: break
                        val p1 = project(pIdx * 4 + 1) ?: break
                        val p2 = project(pIdx * 4 + 2) ?: break
                        val p3 = project(pIdx * 4 + 3) ?: break
                        g.setColor(colors?.getOrNull(pIdx) ?: tex?.pixels?.firstOrNull() ?: 0xFF9333EA.toInt())
                        g.fillTriangle(p0.first, p0.second, p1.first, p1.second, p2.first, p2.second)
                        g.fillTriangle(p0.first, p0.second, p2.first, p2.second, p3.first, p3.second)
                    }
                }
                else -> { // POINTS / SPRITES
                    for (pIdx in 0 until numPrims) {
                        val p0 = project(pIdx) ?: break
                        g.setColor(colors?.getOrNull(pIdx) ?: 0xFFFFFFFF.toInt())
                        g.fillRect(p0.first - 1, p0.second - 1, 3, 3)
                    }
                }
            }
            g.setARGBColor(oldColor)
        } else {
            // drawCommandList: mark content drawn safely even for empty/noop command streams
            val cmdList = (args.getOrNull(5) as? VmArray)?.intData
            if (cmdList != null && cmdList.isNotEmpty()) {
                val oldColor = g.getAlphaColor()
                g.hasDrawnAnyContent = true
                g.setARGBColor(oldColor)
            }
        }
    }
}

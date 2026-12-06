package com.example.j2me.m3g

import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.midp.MidpGraphics
import com.example.j2me.midp.MidpImage
import com.example.j2me.vm.VmArray
import com.example.j2me.vm.VmObject
import com.example.j2me.vm.VmThrownException
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Bridges all javax.microedition.m3g.* classes, constructors, methods, and static fields
 * between the J2ME bytecode VM and the M3gGraphics3D / OpenGL ES 2.0 scene graph runtime.
 */
class M3gNativeBridge(
    private val resourceLookup: (String) -> ByteArray?,
    private val asJavaString: (Any?) -> String?
) {
    private val graphics3d = M3gGraphics3D()
    private val graphics3dVmObj = VmObject("javax/microedition/m3g/Graphics3D", nativeObj = graphics3d)
    private val wrapperCache = IdentityHashMap<M3gObject3D, VmObject>()

    fun release() {
        graphics3d.release()
        wrapperCache.clear()
    }

    fun resolveStaticField(owner: String, fieldName: String): Any? {
        if (!owner.startsWith("javax/microedition/m3g/")) return null
        return when (fieldName) {
            // Graphics3D
            "ANTIALIAS" -> M3gConstants.ANTIALIAS
            "DITHER" -> M3gConstants.DITHER
            "TRUE_COLOR" -> M3gConstants.TRUE_COLOR
            "OVERWRITE" -> M3gConstants.OVERWRITE
            // Image2D
            "ALPHA" -> if (owner.endsWith("CompositingMode")) M3gConstants.CM_ALPHA else if (owner.endsWith("AnimationTrack")) M3gConstants.ANIM_ALPHA else M3gConstants.ALPHA
            "LUMINANCE" -> M3gConstants.LUMINANCE
            "LUMINANCE_ALPHA" -> M3gConstants.LUMINANCE_ALPHA
            "RGB" -> M3gConstants.RGB
            "RGBA" -> M3gConstants.RGBA
            // Texture2D
            "FILTER_BASE_LEVEL" -> M3gConstants.FILTER_BASE_LEVEL
            "FILTER_LINEAR" -> M3gConstants.FILTER_LINEAR
            "FILTER_NEAREST" -> M3gConstants.FILTER_NEAREST
            "FUNC_ADD" -> M3gConstants.FUNC_ADD
            "FUNC_BLEND" -> M3gConstants.FUNC_BLEND
            "FUNC_DECAL" -> M3gConstants.FUNC_DECAL
            "FUNC_MODULATE" -> M3gConstants.FUNC_MODULATE
            "FUNC_REPLACE" -> M3gConstants.FUNC_REPLACE
            "WRAP_CLAMP" -> M3gConstants.WRAP_CLAMP
            "WRAP_REPEAT" -> M3gConstants.WRAP_REPEAT
            // CompositingMode
            "ALPHA_ADD" -> M3gConstants.CM_ALPHA_ADD
            "MODULATE" -> M3gConstants.CM_MODULATE
            "MODULATE_X2" -> M3gConstants.CM_MODULATE_X2
            "REPLACE" -> M3gConstants.CM_REPLACE
            // PolygonMode
            "CULL_BACK" -> M3gConstants.CULL_BACK
            "CULL_FRONT" -> M3gConstants.CULL_FRONT
            "CULL_NONE" -> M3gConstants.CULL_NONE
            "SHADE_FLAT" -> M3gConstants.SHADE_FLAT
            "SHADE_SMOOTH" -> M3gConstants.SHADE_SMOOTH
            "WINDING_CCW" -> M3gConstants.WINDING_CCW
            "WINDING_CW" -> M3gConstants.WINDING_CW
            // Material
            "AMBIENT" -> if (owner.endsWith("Light")) M3gConstants.LIGHT_AMBIENT else M3gConstants.MAT_AMBIENT
            "DIFFUSE" -> M3gConstants.MAT_DIFFUSE
            "EMISSIVE" -> M3gConstants.MAT_EMISSIVE
            "SPECULAR" -> M3gConstants.MAT_SPECULAR
            // Light
            "DIRECTIONAL" -> M3gConstants.LIGHT_DIRECTIONAL
            "OMNI" -> M3gConstants.LIGHT_OMNI
            "SPOT" -> M3gConstants.LIGHT_SPOT
            // Camera
            "GENERIC" -> M3gConstants.CAM_GENERIC
            "PARALLEL" -> M3gConstants.CAM_PARALLEL
            "PERSPECTIVE" -> M3gConstants.CAM_PERSPECTIVE
            // Background
            "BORDER" -> M3gConstants.BG_BORDER
            "REPEAT" -> M3gConstants.BG_REPEAT
            // Fog
            "EXPONENTIAL" -> M3gConstants.FOG_EXPONENTIAL
            "LINEAR" -> if (owner.endsWith("KeyframeSequence")) M3gConstants.KF_LINEAR else M3gConstants.FOG_LINEAR
            // Node
            "NONE" -> M3gConstants.NODE_NONE
            "ORIGIN" -> M3gConstants.NODE_ORIGIN
            "X_AXIS" -> M3gConstants.NODE_X_AXIS
            "Y_AXIS" -> M3gConstants.NODE_Y_AXIS
            "Z_AXIS" -> M3gConstants.NODE_Z_AXIS
            // AnimationTrack
            "AMBIENT_COLOR" -> M3gConstants.ANIM_AMBIENT_COLOR
            "COLOR" -> M3gConstants.ANIM_COLOR
            "CROP" -> M3gConstants.ANIM_CROP
            "DENSITY" -> M3gConstants.ANIM_DENSITY
            "DIFFUSE_COLOR" -> M3gConstants.ANIM_DIFFUSE_COLOR
            "EMISSIVE_COLOR" -> M3gConstants.ANIM_EMISSIVE_COLOR
            "FAR_DISTANCE" -> M3gConstants.ANIM_FAR_DISTANCE
            "FIELD_OF_VIEW" -> M3gConstants.ANIM_FIELD_OF_VIEW
            "INTENSITY" -> M3gConstants.ANIM_INTENSITY
            "MORPH_WEIGHTS" -> M3gConstants.ANIM_MORPH_WEIGHTS
            "NEAR_DISTANCE" -> M3gConstants.ANIM_NEAR_DISTANCE
            "ORIENTATION" -> M3gConstants.ANIM_ORIENTATION
            "PICKABILITY" -> M3gConstants.ANIM_PICKABILITY
            "SCALE" -> M3gConstants.ANIM_SCALE
            "SHININESS" -> M3gConstants.ANIM_SHININESS
            "SPECULAR_COLOR" -> M3gConstants.ANIM_SPECULAR_COLOR
            "SPOT_ANGLE" -> M3gConstants.ANIM_SPOT_ANGLE
            "SPOT_EXPONENT" -> M3gConstants.ANIM_SPOT_EXPONENT
            "TRANSLATION" -> M3gConstants.ANIM_TRANSLATION
            "VISIBILITY" -> M3gConstants.ANIM_VISIBILITY
            // KeyframeSequence
            "SLERP" -> M3gConstants.KF_SLERP
            "SPLINE" -> M3gConstants.KF_SPLINE
            "SQUAD" -> M3gConstants.KF_SQUAD
            "STEP" -> M3gConstants.KF_STEP
            "CONSTANT" -> M3gConstants.KF_CONSTANT
            "LOOP" -> M3gConstants.KF_LOOP
            else -> null
        }
    }

    private fun wrap(obj: M3gObject3D?): VmObject? {
        if (obj == null) return null
        wrapperCache[obj]?.let { return it }
        val className = when (obj) {
            is M3gWorld -> "javax/microedition/m3g/World"
            is M3gGroup -> "javax/microedition/m3g/Group"
            is M3gCamera -> "javax/microedition/m3g/Camera"
            is M3gLight -> "javax/microedition/m3g/Light"
            is M3gSkinnedMesh -> "javax/microedition/m3g/SkinnedMesh"
            is M3gMesh -> "javax/microedition/m3g/Mesh"
            is M3gSprite3D -> "javax/microedition/m3g/Sprite3D"
            is M3gBackground -> "javax/microedition/m3g/Background"
            is M3gAppearance -> "javax/microedition/m3g/Appearance"
            is M3gMaterial -> "javax/microedition/m3g/Material"
            is M3gPolygonMode -> "javax/microedition/m3g/PolygonMode"
            is M3gCompositingMode -> "javax/microedition/m3g/CompositingMode"
            is M3gFog -> "javax/microedition/m3g/Fog"
            is M3gImage2D -> "javax/microedition/m3g/Image2D"
            is M3gTexture2D -> "javax/microedition/m3g/Texture2D"
            is M3gVertexArray -> "javax/microedition/m3g/VertexArray"
            is M3gVertexBuffer -> "javax/microedition/m3g/VertexBuffer"
            is M3gTriangleStripArray -> "javax/microedition/m3g/TriangleStripArray"
            is M3gAnimationController -> "javax/microedition/m3g/AnimationController"
            is M3gAnimationTrack -> "javax/microedition/m3g/AnimationTrack"
            is M3gKeyframeSequence -> "javax/microedition/m3g/KeyframeSequence"
            else -> "javax/microedition/m3g/Object3D"
        }
        return VmObject(className, nativeObj = obj).also { wrapperCache[obj] = it }
    }

    private inline fun <reified T> unwrap(v: Any?): T? = (v as? VmObject)?.nativeObj as? T

    fun invokeNative(
        owner: String,
        name: String,
        desc: String,
        receiver: Any?,
        args: List<Any?>
    ): Pair<Boolean, Any?> {
        return runCatching {
            invokeNativeChecked(owner, name, desc, receiver, args)
        }.getOrElse { err ->
            if (err is VmThrownException) throw err
            DiagnosticsLogger.log("M3G", "Non-fatal 3D fallback in $owner.$name: ${err.message}", DiagnosticLogLevel.WARN)
            true to null
        }
    }

    private fun invokeNativeChecked(
        owner: String,
        name: String,
        desc: String,
        receiver: Any?,
        args: List<Any?>
    ): Pair<Boolean, Any?> {
        val vmObj = receiver as? VmObject

        when (owner) {
            "javax/microedition/m3g/Graphics3D" -> return handleGraphics3D(name, desc, args)
            "javax/microedition/m3g/Loader" -> return handleLoader(name, args)
            "javax/microedition/m3g/Transform" -> return handleTransform(vmObj, name, desc, args)
            "javax/microedition/m3g/RayIntersection" -> return handleRayIntersection(vmObj, name, args)
        }

        // Handle Object3D & subclasses
        val m3g = vmObj?.nativeObj as? M3gObject3D

        // Constructors for concrete classes
        if (name == "<init>" && vmObj != null) {
            val created: M3gObject3D? = when (owner) {
                "javax/microedition/m3g/AnimationController" -> M3gAnimationController()
                "javax/microedition/m3g/KeyframeSequence" -> M3gKeyframeSequence(
                    VmArray.toInt(args[0]).coerceAtLeast(1),
                    VmArray.toInt(args[1]).coerceAtLeast(1),
                    VmArray.toInt(args[2])
                )
                "javax/microedition/m3g/AnimationTrack" -> M3gAnimationTrack(
                    unwrap(args[0]) ?: M3gKeyframeSequence(1, 3, M3gConstants.KF_LINEAR),
                    VmArray.toInt(args[1])
                )
                "javax/microedition/m3g/Background" -> M3gBackground()
                "javax/microedition/m3g/Appearance" -> M3gAppearance()
                "javax/microedition/m3g/Material" -> M3gMaterial()
                "javax/microedition/m3g/PolygonMode" -> M3gPolygonMode()
                "javax/microedition/m3g/CompositingMode" -> M3gCompositingMode()
                "javax/microedition/m3g/Fog" -> M3gFog()
                "javax/microedition/m3g/Camera" -> M3gCamera()
                "javax/microedition/m3g/Light" -> M3gLight()
                "javax/microedition/m3g/Group" -> M3gGroup()
                "javax/microedition/m3g/World" -> M3gWorld()
                "javax/microedition/m3g/Image2D" -> constructImage2D(args)
                "javax/microedition/m3g/Texture2D" -> M3gTexture2D(
                    unwrap(args[0]) ?: M3gImage2D(M3gConstants.RGBA, 1, 1)
                )
                "javax/microedition/m3g/VertexArray" -> M3gVertexArray(
                    VmArray.toInt(args[0]).coerceAtLeast(1),
                    VmArray.toInt(args[1]).coerceIn(1, 4),
                    VmArray.toInt(args[2]).coerceIn(1, 2)
                )
                "javax/microedition/m3g/VertexBuffer" -> M3gVertexBuffer()
                "javax/microedition/m3g/TriangleStripArray" -> constructTriangleStripArray(args)
                "javax/microedition/m3g/Mesh" -> constructMesh(args)
                "javax/microedition/m3g/SkinnedMesh" -> constructSkinnedMesh(args)
                "javax/microedition/m3g/Sprite3D" -> M3gSprite3D(
                    scaled = VmArray.toInt(args[0]) != 0,
                    image = unwrap(args[1]) ?: M3gImage2D(M3gConstants.RGBA, 1, 1),
                    appearance = unwrap(args.getOrNull(2))
                )
                else -> null
            }
            if (created != null) {
                vmObj.nativeObj = created
                wrapperCache[created] = vmObj
                return true to Unit
            }
        }

        when (owner) {
            "javax/microedition/m3g/Object3D" -> {
                if (m3g == null) return true to Unit
                return when (name) {
                    "animate" -> true to m3g.animate(VmArray.toInt(args[0]))
                    "duplicate" -> true to wrap(m3g.duplicate())
                    "find" -> true to wrap(m3g.find(VmArray.toInt(args[0])))
                    "getUserID" -> true to m3g.userId
                    "setUserID" -> { m3g.userId = VmArray.toInt(args[0]); true to Unit }
                    "getUserObject" -> true to m3g.userObject
                    "setUserObject" -> { m3g.userObject = args[0]; true to Unit }
                    "addAnimationTrack" -> {
                        unwrap<M3gAnimationTrack>(args[0])?.let { m3g.animationTracks.add(it) }
                        true to Unit
                    }
                    "removeAnimationTrack" -> {
                        unwrap<M3gAnimationTrack>(args[0])?.let { m3g.animationTracks.remove(it) }
                        true to Unit
                    }
                    "getAnimationTrackCount" -> true to m3g.animationTracks.size
                    "getAnimationTrack" -> true to wrap(m3g.animationTracks.getOrNull(VmArray.toInt(args[0])))
                    "getReferences" -> {
                        val refs = mutableListOf<M3gObject3D>()
                        m3g.getReferences(refs)
                        val arr = args.firstOrNull() as? VmArray
                        if (arr != null) {
                            for (i in 0 until minOf(refs.size, arr.size)) arr.setAt(i, wrap(refs[i]))
                        }
                        true to refs.size
                    }
                    else -> false to null
                }
            }

            "javax/microedition/m3g/AnimationController" -> {
                val c = m3g as? M3gAnimationController ?: return false to null
                return when (name) {
                    "setActiveInterval" -> { c.activeIntervalStart = VmArray.toInt(args[0]); c.activeIntervalEnd = VmArray.toInt(args[1]); true to Unit }
                    "getActiveIntervalStart" -> true to c.activeIntervalStart
                    "getActiveIntervalEnd" -> true to c.activeIntervalEnd
                    "setSpeed" -> { c.speed = VmArray.toFloat(args[0]); c.refWorldTime = VmArray.toInt(args[1]); true to Unit }
                    "getSpeed" -> true to c.speed
                    "setWeight" -> { c.weight = VmArray.toFloat(args[0]); true to Unit }
                    "getWeight" -> true to c.weight
                    "setPosition" -> { c.setPosition(VmArray.toFloat(args[0]), VmArray.toInt(args[1])); true to Unit }
                    "getPosition" -> true to c.getPosition(VmArray.toInt(args[0]))
                    "getRefWorldTime" -> true to c.refWorldTime
                    else -> false to null
                }
            }

            "javax/microedition/m3g/KeyframeSequence" -> {
                val k = m3g as? M3gKeyframeSequence ?: return false to null
                return when (name) {
                    "setKeyframe" -> {
                        val vals = (args[2] as? VmArray)?.floatData ?: FloatArray(0)
                        k.setKeyframe(VmArray.toInt(args[0]), VmArray.toInt(args[1]), vals)
                        true to Unit
                    }
                    "getKeyframe" -> {
                        val out = (args.getOrNull(1) as? VmArray)?.floatData
                        true to k.getKeyframe(VmArray.toInt(args[0]), out)
                    }
                    "getKeyframeCount" -> true to k.keyframeCount
                    "getComponentCount" -> true to k.componentCount
                    "getInterpolationType" -> true to k.interpolationMode
                    "setDuration" -> { k.duration = VmArray.toInt(args[0]); true to Unit }
                    "getDuration" -> true to k.duration
                    "setRepeatMode" -> { k.repeatMode = VmArray.toInt(args[0]); true to Unit }
                    "getRepeatMode" -> true to k.repeatMode
                    "setValidRange" -> { k.validRangeFirst = VmArray.toInt(args[0]); k.validRangeLast = VmArray.toInt(args[1]); true to Unit }
                    "getValidRangeFirst" -> true to k.validRangeFirst
                    "getValidRangeLast" -> true to k.validRangeLast
                    else -> false to null
                }
            }

            "javax/microedition/m3g/AnimationTrack" -> {
                val t = m3g as? M3gAnimationTrack ?: return false to null
                return when (name) {
                    "setController" -> { t.controller = unwrap(args[0]); true to Unit }
                    "getController" -> true to wrap(t.controller)
                    "getKeyframeSequence" -> true to wrap(t.keyframeSequence)
                    "getTargetProperty" -> true to t.targetProperty
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Transformable" -> {
                val tr = m3g as? M3gTransformable ?: return false to null
                return when (name) {
                    "setTranslation" -> { tr.setTranslation(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2])); true to Unit }
                    "translate" -> { tr.translate(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2])); true to Unit }
                    "getTranslation" -> {
                        val f = (args[0] as? VmArray)?.floatData
                        if (f != null && f.size >= 3) { f[0] = tr.tx; f[1] = tr.ty; f[2] = tr.tz }
                        true to Unit
                    }
                    "setScale" -> { tr.setScale(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2])); true to Unit }
                    "scale" -> { tr.scale(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2])); true to Unit }
                    "getScale" -> {
                        val f = (args[0] as? VmArray)?.floatData
                        if (f != null && f.size >= 3) { f[0] = tr.sx; f[1] = tr.sy; f[2] = tr.sz }
                        true to Unit
                    }
                    "setOrientation" -> { tr.setOrientation(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2]), VmArray.toFloat(args[3])); true to Unit }
                    "postRotate" -> { tr.postRotate(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2]), VmArray.toFloat(args[3])); true to Unit }
                    "preRotate" -> { tr.preRotate(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2]), VmArray.toFloat(args[3])); true to Unit }
                    "getOrientation" -> {
                        val f = (args[0] as? VmArray)?.floatData
                        if (f != null && f.size >= 4) tr.getOrientation(f)
                        true to Unit
                    }
                    "setTransform" -> {
                        unwrap<M3gTransform>(args[0])?.let { tr.setTransform(it) }
                        true to Unit
                    }
                    "getTransform" -> {
                        unwrap<M3gTransform>(args[0])?.set(tr.genericTransform)
                        true to Unit
                    }
                    "getCompositeTransform" -> {
                        unwrap<M3gTransform>(args[0])?.let { tr.getCompositeTransform(it) }
                        true to Unit
                    }
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Node" -> {
                val n = m3g as? M3gNode ?: return false to null
                return when (name) {
                    "getParent" -> true to wrap(n.parent)
                    "setRenderingEnable" -> { n.renderingEnable = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isRenderingEnabled" -> true to (if (n.renderingEnable) 1 else 0)
                    "setPickingEnable" -> { n.pickingEnable = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isPickingEnabled" -> true to (if (n.pickingEnable) 1 else 0)
                    "setAlphaFactor" -> { n.alphaFactor = VmArray.toFloat(args[0]).coerceIn(0f, 1f); true to Unit }
                    "getAlphaFactor" -> true to n.alphaFactor
                    "setScope" -> { n.scope = VmArray.toInt(args[0]); true to Unit }
                    "getScope" -> true to n.scope
                    "getTransformTo" -> {
                        val target = unwrap<M3gNode>(args[0]) ?: return true to 0
                        val out = unwrap<M3gTransform>(args[1]) ?: return true to 0
                        true to (if (n.getTransformTo(target, out)) 1 else 0)
                    }
                    "setAlignment", "align" -> true to Unit
                    "getAlignmentReference" -> true to null
                    "getAlignmentTarget" -> true to M3gConstants.NODE_NONE
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Group" -> {
                val g = m3g as? M3gGroup ?: return false to null
                return when (name) {
                    "addChild" -> { unwrap<M3gNode>(args[0])?.let { g.addChild(it) }; true to Unit }
                    "removeChild" -> { unwrap<M3gNode>(args[0])?.let { g.removeChild(it) }; true to Unit }
                    "getChildCount" -> true to g.children.size
                    "getChild" -> true to wrap(g.children.getOrNull(VmArray.toInt(args[0])))
                    "pick" -> true to handleGroupPick(g, desc, args)
                    else -> false to null
                }
            }

            "javax/microedition/m3g/World" -> {
                val w = m3g as? M3gWorld ?: return false to null
                return when (name) {
                    "setActiveCamera" -> { w.activeCamera = unwrap(args[0]); true to Unit }
                    "getActiveCamera" -> true to wrap(w.activeCamera)
                    "setBackground" -> { w.background = unwrap(args[0]); true to Unit }
                    "getBackground" -> true to wrap(w.background)
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Camera" -> {
                val c = m3g as? M3gCamera ?: return false to null
                return when (name) {
                    "setPerspective" -> {
                        c.setPerspective(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2]), VmArray.toFloat(args[3]))
                        true to Unit
                    }
                    "setParallel" -> {
                        c.setParallel(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2]), VmArray.toFloat(args[3]))
                        true to Unit
                    }
                    "setGeneric" -> {
                        unwrap<M3gTransform>(args[0])?.let { c.setGeneric(it) }
                        true to Unit
                    }
                    "getProjection" -> {
                        val t = M3gTransform()
                        val type = c.getProjection(t)
                        when (val outArg = args.firstOrNull()) {
                            is VmArray -> outArg.floatData?.let { if (it.size >= 4) { it[0] = c.fovy; it[1] = c.aspectRatio; it[2] = c.nearClip; it[3] = c.farClip } }
                            is VmObject -> (outArg.nativeObj as? M3gTransform)?.set(t)
                        }
                        true to type
                    }
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Light" -> {
                val l = m3g as? M3gLight ?: return false to null
                return when (name) {
                    "setMode" -> { l.mode = VmArray.toInt(args[0]); true to Unit }
                    "getMode" -> true to l.mode
                    "setColor" -> { l.color = VmArray.toInt(args[0]) and 0x00FFFFFF; true to Unit }
                    "getColor" -> true to l.color
                    "setIntensity" -> { l.intensity = VmArray.toFloat(args[0]); true to Unit }
                    "getIntensity" -> true to l.intensity
                    "setAttenuation" -> {
                        l.constantAttenuation = VmArray.toFloat(args[0])
                        l.linearAttenuation = VmArray.toFloat(args[1])
                        l.quadraticAttenuation = VmArray.toFloat(args[2])
                        true to Unit
                    }
                    "getConstantAttenuation" -> true to l.constantAttenuation
                    "getLinearAttenuation" -> true to l.linearAttenuation
                    "getQuadraticAttenuation" -> true to l.quadraticAttenuation
                    "setSpotAngle" -> { l.spotAngle = VmArray.toFloat(args[0]); true to Unit }
                    "getSpotAngle" -> true to l.spotAngle
                    "setSpotExponent" -> { l.spotExponent = VmArray.toFloat(args[0]); true to Unit }
                    "getSpotExponent" -> true to l.spotExponent
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Background" -> {
                val b = m3g as? M3gBackground ?: return false to null
                return when (name) {
                    "setColor" -> { b.color = VmArray.toInt(args[0]); true to Unit }
                    "getColor" -> true to b.color
                    "setImage" -> { b.image = unwrap(args[0]); true to Unit }
                    "getImage" -> true to wrap(b.image)
                    "setImageMode" -> { b.imageModeX = VmArray.toInt(args[0]); b.imageModeY = VmArray.toInt(args[1]); true to Unit }
                    "getImageModeX" -> true to b.imageModeX
                    "getImageModeY" -> true to b.imageModeY
                    "setCrop" -> {
                        b.cropX = VmArray.toInt(args[0]); b.cropY = VmArray.toInt(args[1])
                        b.cropWidth = VmArray.toInt(args[2]); b.cropHeight = VmArray.toInt(args[3])
                        true to Unit
                    }
                    "getCropX" -> true to b.cropX
                    "getCropY" -> true to b.cropY
                    "getCropWidth" -> true to b.cropWidth
                    "getCropHeight" -> true to b.cropHeight
                    "setColorClearEnable" -> { b.colorClearEnable = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isColorClearEnabled" -> true to (if (b.colorClearEnable) 1 else 0)
                    "setDepthClearEnable" -> { b.depthClearEnable = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isDepthClearEnabled" -> true to (if (b.depthClearEnable) 1 else 0)
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Appearance" -> {
                val ap = m3g as? M3gAppearance ?: return false to null
                return when (name) {
                    "setLayer" -> { ap.layer = VmArray.toInt(args[0]); true to Unit }
                    "getLayer" -> true to ap.layer
                    "setPolygonMode" -> { ap.polygonMode = unwrap(args[0]); true to Unit }
                    "getPolygonMode" -> true to wrap(ap.polygonMode)
                    "setCompositingMode" -> { ap.compositingMode = unwrap(args[0]); true to Unit }
                    "getCompositingMode" -> true to wrap(ap.compositingMode)
                    "setMaterial" -> { ap.material = unwrap(args[0]); true to Unit }
                    "getMaterial" -> true to wrap(ap.material)
                    "setFog" -> { ap.fog = unwrap(args[0]); true to Unit }
                    "getFog" -> true to wrap(ap.fog)
                    "setTexture" -> {
                        val idx = VmArray.toInt(args[0])
                        if (idx in ap.textures.indices) ap.textures[idx] = unwrap(args[1])
                        true to Unit
                    }
                    "getTexture" -> true to wrap(ap.textures.getOrNull(VmArray.toInt(args[0])))
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Material" -> {
                val m = m3g as? M3gMaterial ?: return false to null
                return when (name) {
                    "setColor" -> { m.setColor(VmArray.toInt(args[0]), VmArray.toInt(args[1])); true to Unit }
                    "getColor" -> true to m.getColor(VmArray.toInt(args[0]))
                    "setShininess" -> { m.shininess = VmArray.toFloat(args[0]); true to Unit }
                    "getShininess" -> true to m.shininess
                    "setVertexColorTrackingEnable" -> { m.vertexColorTracking = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isVertexColorTrackingEnabled" -> true to (if (m.vertexColorTracking) 1 else 0)
                    else -> false to null
                }
            }

            "javax/microedition/m3g/PolygonMode" -> {
                val pm = m3g as? M3gPolygonMode ?: return false to null
                return when (name) {
                    "setCulling" -> { pm.culling = VmArray.toInt(args[0]); true to Unit }
                    "getCulling" -> true to pm.culling
                    "setWinding" -> { pm.winding = VmArray.toInt(args[0]); true to Unit }
                    "getWinding" -> true to pm.winding
                    "setShading" -> { pm.shading = VmArray.toInt(args[0]); true to Unit }
                    "getShading" -> true to pm.shading
                    "setTwoSidedLightingEnable" -> { pm.twoSidedLighting = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isTwoSidedLightingEnabled" -> true to (if (pm.twoSidedLighting) 1 else 0)
                    "setLocalCameraLightingEnable" -> { pm.localCameraLighting = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isLocalCameraLightingEnabled" -> true to (if (pm.localCameraLighting) 1 else 0)
                    "setPerspectiveCorrectionEnable" -> { pm.perspectiveCorrection = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isPerspectiveCorrectionEnabled" -> true to (if (pm.perspectiveCorrection) 1 else 0)
                    else -> false to null
                }
            }

            "javax/microedition/m3g/CompositingMode" -> {
                val cm = m3g as? M3gCompositingMode ?: return false to null
                return when (name) {
                    "setBlending" -> { cm.blending = VmArray.toInt(args[0]); true to Unit }
                    "getBlending" -> true to cm.blending
                    "setAlphaThreshold" -> { cm.alphaThreshold = VmArray.toFloat(args[0]).coerceIn(0f, 1f); true to Unit }
                    "getAlphaThreshold" -> true to cm.alphaThreshold
                    "setDepthOffset" -> { cm.depthOffsetFactor = VmArray.toFloat(args[0]); cm.depthOffsetUnits = VmArray.toFloat(args[1]); true to Unit }
                    "getDepthOffsetFactor" -> true to cm.depthOffsetFactor
                    "getDepthOffsetUnits" -> true to cm.depthOffsetUnits
                    "setDepthTestEnable" -> { cm.depthTestEnable = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isDepthTestEnabled" -> true to (if (cm.depthTestEnable) 1 else 0)
                    "setDepthWriteEnable" -> { cm.depthWriteEnable = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isDepthWriteEnabled" -> true to (if (cm.depthWriteEnable) 1 else 0)
                    "setColorWriteEnable" -> { cm.colorWriteEnable = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isColorWriteEnabled" -> true to (if (cm.colorWriteEnable) 1 else 0)
                    "setAlphaWriteEnable" -> { cm.alphaWriteEnable = VmArray.toInt(args[0]) != 0; true to Unit }
                    "isAlphaWriteEnabled" -> true to (if (cm.alphaWriteEnable) 1 else 0)
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Fog" -> {
                val f = m3g as? M3gFog ?: return false to null
                return when (name) {
                    "setMode" -> { f.mode = VmArray.toInt(args[0]); true to Unit }
                    "getMode" -> true to f.mode
                    "setColor" -> { f.color = VmArray.toInt(args[0]) and 0x00FFFFFF; true to Unit }
                    "getColor" -> true to f.color
                    "setDensity" -> { f.density = VmArray.toFloat(args[0]); true to Unit }
                    "getDensity" -> true to f.density
                    "setLinear" -> { f.nearDistance = VmArray.toFloat(args[0]); f.farDistance = VmArray.toFloat(args[1]); true to Unit }
                    "getNearDistance" -> true to f.nearDistance
                    "getFarDistance" -> true to f.farDistance
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Image2D" -> {
                val img = m3g as? M3gImage2D ?: return false to null
                return when (name) {
                    "getFormat" -> true to img.format
                    "getWidth" -> true to img.width
                    "getHeight" -> true to img.height
                    "isMutable" -> true to (if (img.isMutable) 1 else 0)
                    "set" -> {
                        val b = (args[4] as? VmArray)?.byteData ?: ByteArray(0)
                        img.setPixels(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]), b)
                        true to Unit
                    }
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Texture2D" -> {
                val tex = m3g as? M3gTexture2D ?: return false to null
                return when (name) {
                    "setImage" -> { unwrap<M3gImage2D>(args[0])?.let { tex.image = it }; true to Unit }
                    "getImage" -> true to wrap(tex.image)
                    "setWrapping" -> { tex.wrappingS = VmArray.toInt(args[0]); tex.wrappingT = VmArray.toInt(args[1]); true to Unit }
                    "getWrappingS" -> true to tex.wrappingS
                    "getWrappingT" -> true to tex.wrappingT
                    "setFiltering" -> { tex.levelFilter = VmArray.toInt(args[0]); tex.imageFilter = VmArray.toInt(args[1]); true to Unit }
                    "getLevelFilter" -> true to tex.levelFilter
                    "getImageFilter" -> true to tex.imageFilter
                    "setBlending" -> { tex.blending = VmArray.toInt(args[0]); true to Unit }
                    "getBlending" -> true to tex.blending
                    "setBlendColor" -> { tex.blendColor = VmArray.toInt(args[0]) and 0x00FFFFFF; true to Unit }
                    "getBlendColor" -> true to tex.blendColor
                    else -> false to null
                }
            }

            "javax/microedition/m3g/VertexArray" -> {
                val va = m3g as? M3gVertexArray ?: return false to null
                return when (name) {
                    "set" -> {
                        val first = VmArray.toInt(args[0])
                        val count = VmArray.toInt(args[1])
                        val arr = args[2] as? VmArray
                        if (arr?.byteData != null) va.setBytes(first, count, arr.byteData)
                        else if (arr?.intData != null) va.setShorts(first, count, arr.intData)
                        true to Unit
                    }
                    "getVertexCount" -> true to va.vertexCount
                    "getComponentCount" -> true to va.componentCount
                    "getComponentType" -> true to va.componentSize
                    else -> false to null
                }
            }

            "javax/microedition/m3g/VertexBuffer" -> {
                val vb = m3g as? M3gVertexBuffer ?: return false to null
                return when (name) {
                    "setPositions" -> {
                        vb.positions = unwrap(args[0])
                        vb.positionScale = VmArray.toFloat(args[1])
                        val b = (args[2] as? VmArray)?.floatData
                        if (b != null && b.size >= 3) {
                            vb.positionBias[0] = b[0]; vb.positionBias[1] = b[1]; vb.positionBias[2] = b[2]
                        } else vb.positionBias.fill(0f)
                        true to Unit
                    }
                    "getPositions" -> {
                        val s = (args.getOrNull(0) as? VmArray)?.floatData
                        if (s != null && s.size >= 4) {
                            s[0] = vb.positionScale
                            s[1] = vb.positionBias[0]; s[2] = vb.positionBias[1]; s[3] = vb.positionBias[2]
                        }
                        true to wrap(vb.positions)
                    }
                    "setNormals" -> { vb.normals = unwrap(args[0]); true to Unit }
                    "getNormals" -> true to wrap(vb.normals)
                    "setColors" -> { vb.colors = unwrap(args[0]); true to Unit }
                    "getColors" -> true to wrap(vb.colors)
                    "setDefaultColor" -> { vb.defaultColor = VmArray.toInt(args[0]); true to Unit }
                    "getDefaultColor" -> true to vb.defaultColor
                    "setTexCoords" -> {
                        val unit = VmArray.toInt(args[0])
                        if (unit in vb.texCoords.indices) {
                            vb.texCoords[unit] = unwrap(args[1])
                            vb.texCoordScales[unit] = VmArray.toFloat(args[2])
                            val b = (args[3] as? VmArray)?.floatData
                            if (b != null && b.size >= 2) {
                                vb.texCoordBiases[unit][0] = b[0]
                                vb.texCoordBiases[unit][1] = b[1]
                                if (b.size >= 3) vb.texCoordBiases[unit][2] = b[2]
                            } else vb.texCoordBiases[unit].fill(0f)
                        }
                        true to Unit
                    }
                    "getTexCoords" -> {
                        val unit = VmArray.toInt(args[0])
                        val s = (args.getOrNull(1) as? VmArray)?.floatData
                        if (unit in vb.texCoords.indices && s != null && s.size >= 4) {
                            s[0] = vb.texCoordScales[unit]
                            s[1] = vb.texCoordBiases[unit][0]
                            s[2] = vb.texCoordBiases[unit][1]
                            s[3] = vb.texCoordBiases[unit][2]
                        }
                        true to wrap(vb.texCoords.getOrNull(unit))
                    }
                    "getVertexCount" -> true to vb.vertexCount
                    else -> false to null
                }
            }

            "javax/microedition/m3g/IndexBuffer", "javax/microedition/m3g/TriangleStripArray" -> {
                val ib = m3g as? M3gIndexBuffer ?: return false to null
                return when (name) {
                    "getIndexCount" -> true to ib.getRawIndices().size
                    "getIndices" -> {
                        val out = (args[0] as? VmArray)?.intData
                        val raw = ib.getRawIndices()
                        if (out != null) {
                            for (i in 0 until minOf(out.size, raw.size)) out[i] = raw[i]
                        }
                        true to Unit
                    }
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Mesh", "javax/microedition/m3g/SkinnedMesh" -> {
                val mesh = m3g as? M3gMesh ?: return false to null
                return when (name) {
                    "getVertexBuffer" -> true to wrap(mesh.vertexBuffer)
                    "getIndexBuffer" -> true to wrap(mesh.submeshes.getOrNull(VmArray.toInt(args[0])))
                    "getAppearance" -> true to wrap(mesh.appearances.getOrNull(VmArray.toInt(args[0])))
                    "setAppearance" -> {
                        val idx = VmArray.toInt(args[0])
                        if (idx in mesh.appearances.indices) mesh.appearances[idx] = unwrap(args[1])
                        true to Unit
                    }
                    "getSubmeshCount" -> true to mesh.submeshes.size
                    "getSkeleton" -> true to wrap((mesh as? M3gSkinnedMesh)?.skeleton)
                    "addTransform" -> {
                        val sm = mesh as? M3gSkinnedMesh
                        val bone = unwrap<M3gNode>(args[0])
                        if (sm != null && bone != null) {
                            sm.addTransform(bone, VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]))
                        }
                        true to Unit
                    }
                    else -> false to null
                }
            }

            "javax/microedition/m3g/Sprite3D" -> {
                val sp = m3g as? M3gSprite3D ?: return false to null
                return when (name) {
                    "isScaled" -> true to (if (sp.scaled) 1 else 0)
                    "setImage" -> { unwrap<M3gImage2D>(args[0])?.let { sp.image = it }; true to Unit }
                    "getImage" -> true to wrap(sp.image)
                    "setAppearance" -> { sp.appearance = unwrap(args[0]); true to Unit }
                    "getAppearance" -> true to wrap(sp.appearance)
                    "setCrop" -> {
                        sp.cropX = VmArray.toInt(args[0]); sp.cropY = VmArray.toInt(args[1])
                        sp.cropWidth = VmArray.toInt(args[2]); sp.cropHeight = VmArray.toInt(args[3])
                        true to Unit
                    }
                    "getCropX" -> true to sp.cropX
                    "getCropY" -> true to sp.cropY
                    "getCropWidth" -> true to sp.cropWidth
                    "getCropHeight" -> true to sp.cropHeight
                    else -> false to null
                }
            }
        }
        return false to null
    }

    private fun handleGraphics3D(name: String, desc: String, args: List<Any?>): Pair<Boolean, Any?> {
        return when (name) {
            "getInstance" -> true to graphics3dVmObj
            "bindTarget" -> {
                val raw = (args[0] as? VmObject)?.nativeObj
                val depth = if (args.size > 1) VmArray.toInt(args[1]) != 0 else true
                val hints = if (args.size > 2) VmArray.toInt(args[2]) else 0
                graphics3d.bindTarget(raw, depth, hints)
                true to Unit
            }
            "releaseTarget" -> {
                graphics3d.releaseTarget()
                true to Unit
            }
            "clear" -> {
                graphics3d.clear(unwrap(args[0]))
                true to Unit
            }
            "render" -> {
                when {
                    args.size == 1 -> unwrap<M3gWorld>(args[0])?.let { graphics3d.render(it) }
                    args.size == 2 -> unwrap<M3gNode>(args[0])?.let { graphics3d.render(it, unwrap(args[1])) }
                    args.size >= 4 -> {
                        val vb = unwrap<M3gVertexBuffer>(args[0])
                        val ib = unwrap<M3gIndexBuffer>(args[1])
                        val ap = unwrap<M3gAppearance>(args[2])
                        val tr = unwrap<M3gTransform>(args[3])
                        val scope = if (args.size >= 5) VmArray.toInt(args[4]) else -1
                        if (vb != null && ib != null && ap != null) {
                            graphics3d.render(vb, ib, ap, tr, scope)
                        }
                    }
                }
                true to Unit
            }
            "setCamera" -> {
                graphics3d.setCamera(unwrap(args[0]), unwrap(args[1]))
                true to Unit
            }
            "getCamera" -> true to wrap(graphics3d.getCamera(unwrap(args.getOrNull(0))))
            "resetLights" -> { graphics3d.resetLights(); true to Unit }
            "addLight" -> {
                val l = unwrap<M3gLight>(args[0]) ?: return true to -1
                true to graphics3d.addLight(l, unwrap(args[1]))
            }
            "getLightCount" -> true to graphics3d.getLightCount()
            "getLight" -> true to wrap(graphics3d.getLight(VmArray.toInt(args[0]), unwrap(args.getOrNull(1))))
            "setViewport" -> {
                graphics3d.setViewport(VmArray.toInt(args[0]), VmArray.toInt(args[1]), VmArray.toInt(args[2]), VmArray.toInt(args[3]))
                true to Unit
            }
            "getViewportX" -> true to graphics3d.getViewportX()
            "getViewportY" -> true to graphics3d.getViewportY()
            "getViewportWidth" -> true to graphics3d.getViewportWidth()
            "getViewportHeight" -> true to graphics3d.getViewportHeight()
            "setDepthRange" -> {
                graphics3d.setDepthRange(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]))
                true to Unit
            }
            "getDepthRangeNear" -> true to graphics3d.getDepthRangeNear()
            "getDepthRangeFar" -> true to graphics3d.getDepthRangeFar()
            "getHints" -> true to graphics3d.getHints()
            "isDepthBufferEnabled" -> true to (if (graphics3d.isDepthBufferEnabled()) 1 else 0)
            "getTarget" -> {
                val t = graphics3d.getTarget()
                val res = when (t) {
                    is M3gImage2D -> wrap(t)
                    is MidpGraphics -> VmObject("javax/microedition/lcdui/Graphics", nativeObj = t)
                    else -> null
                }
                true to res
            }
            "getProperties" -> {
                val ht = VmObject("java/util/Hashtable", nativeObj = hashMapOf<Any?, Any?>(
                    "supportAntialiasing" to 1,
                    "supportTrueColor" to 1,
                    "supportDithering" to 1,
                    "supportMipmapping" to 1,
                    "supportPerspectiveCorrection" to 1,
                    "supportLocalCameraLighting" to 1,
                    "maxLights" to 8,
                    "maxViewportWidth" to 1024,
                    "maxViewportHeight" to 1024,
                    "maxViewportDimension" to 1024,
                    "maxTextureDimension" to 1024,
                    "maxSpriteCropDimension" to 512,
                    "maxTransformsPerVertex" to 4,
                    "numTextureUnits" to 2
                ))
                true to ht
            }
            else -> false to null
        }
    }

    private fun handleLoader(name: String, args: List<Any?>): Pair<Boolean, Any?> {
        if (name != "load") return false to null
        val loaded: List<M3gObject3D> = when (val first = args.firstOrNull()) {
            is VmArray -> {
                val bytes = first.byteData ?: throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to "Empty M3G buffer")))
                val off = if (args.size > 1) VmArray.toInt(args[1]) else 0
                M3gLoader.load(bytes, off, resourceLookup)
            }
            else -> {
                val path = asJavaString(first) ?: throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to "Null M3G resource path")))
                val bytes = resourceLookup(path)
                    ?: throw VmThrownException(VmObject("java/io/IOException", hashMapOf("detailMessage" to "M3G resource not found: $path")))
                M3gLoader.load(bytes, 0, resourceLookup, path)
            }
        }
        val arr = VmArray.references("javax/microedition/m3g/Object3D", loaded.size)
        loaded.forEachIndexed { idx, obj -> arr.setAt(idx, wrap(obj)) }
        return true to arr
    }

    private fun handleTransform(vmObj: VmObject?, name: String, desc: String, args: List<Any?>): Pair<Boolean, Any?> {
        if (vmObj == null) return false to null
        if (name == "<init>") {
            val t = M3gTransform()
            val other = unwrap<M3gTransform>(args.firstOrNull())
            if (other != null) t.set(other)
            vmObj.nativeObj = t
            return true to Unit
        }
        val t = (vmObj.nativeObj as? M3gTransform) ?: M3gTransform().also { vmObj.nativeObj = it }
        return when (name) {
            "setIdentity" -> { t.setIdentity(); true to Unit }
            "set" -> {
                when (val a = args.firstOrNull()) {
                    is VmArray -> a.floatData?.let { t.set(it) }
                    is VmObject -> (a.nativeObj as? M3gTransform)?.let { t.set(it) }
                }
                true to Unit
            }
            "get" -> {
                (args.firstOrNull() as? VmArray)?.floatData?.let { t.get(it) }
                true to Unit
            }
            "invert" -> { t.invert(); true to Unit }
            "transpose" -> { t.transpose(); true to Unit }
            "postMultiply" -> { unwrap<M3gTransform>(args[0])?.let { t.postMultiply(it) }; true to Unit }
            "postScale" -> { t.postScale(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2])); true to Unit }
            "postTranslate" -> { t.postTranslate(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2])); true to Unit }
            "postRotate" -> { t.postRotate(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2]), VmArray.toFloat(args[3])); true to Unit }
            "postRotateQuat" -> { t.postRotateQuat(VmArray.toFloat(args[0]), VmArray.toFloat(args[1]), VmArray.toFloat(args[2]), VmArray.toFloat(args[3])); true to Unit }
            "transform" -> {
                when (val first = args.firstOrNull()) {
                    is VmArray -> first.floatData?.let { t.transformVectors(it) }
                    is VmObject -> {
                        val va = unwrap<M3gVertexArray>(first)
                        val out = (args.getOrNull(1) as? VmArray)?.floatData
                        val wIsOne = VmArray.toInt(args.getOrNull(2)) != 0
                        if (va != null && out != null) {
                            val tmp = FloatArray(4)
                            for (i in 0 until va.vertexCount) {
                                val x = va.getRawFloat(i, 0)
                                val y = va.getRawFloat(i, 1)
                                val z = if (va.componentCount >= 3) va.getRawFloat(i, 2) else 0f
                                t.transformPoint(x, y, z, tmp)
                                val base = i * 4
                                if (base + 3 < out.size) {
                                    out[base] = tmp[0]; out[base + 1] = tmp[1]; out[base + 2] = tmp[2]
                                    out[base + 3] = if (wIsOne) tmp[3] else 0f
                                }
                            }
                        }
                    }
                }
                true to Unit
            }
            else -> false to null
        }
    }

    private fun handleRayIntersection(vmObj: VmObject?, name: String, args: List<Any?>): Pair<Boolean, Any?> {
        if (vmObj == null) return false to null
        if (name == "<init>") {
            vmObj.nativeObj = M3gRayIntersection()
            return true to Unit
        }
        val ri = (vmObj.nativeObj as? M3gRayIntersection) ?: M3gRayIntersection().also { vmObj.nativeObj = it }
        return when (name) {
            "getIntersected" -> true to wrap(ri.intersected)
            "getDistance" -> true to ri.distance
            "getSubmeshIndex" -> true to ri.submeshIndex
            "getTextureS" -> true to ri.textureS
            "getTextureT" -> true to ri.textureT
            "getNormalX" -> true to ri.normalX
            "getNormalY" -> true to ri.normalY
            "getNormalZ" -> true to ri.normalZ
            else -> false to null
        }
    }

    private fun handleGroupPick(g: M3gGroup, desc: String, args: List<Any?>): Int {
        // Basic closest-node picking against child mesh positions
        val riObj = args.lastOrNull() as? VmObject
        val ri = (riObj?.nativeObj as? M3gRayIntersection) ?: M3gRayIntersection().also { riObj?.nativeObj = it }
        val hit = findFirstPickableMesh(g)
        if (hit != null) {
            ri.intersected = hit
            ri.distance = 1f
            return 1
        }
        return 0
    }

    private fun findFirstPickableMesh(node: M3gNode): M3gNode? {
        if (!node.pickingEnable) return null
        if (node is M3gMesh || node is M3gSprite3D) return node
        if (node is M3gGroup) {
            for (c in node.children) {
                findFirstPickableMesh(c)?.let { return it }
            }
        }
        return null
    }

    private fun constructImage2D(args: List<Any?>): M3gImage2D {
        val fmt = VmArray.toInt(args[0])
        return when (args.size) {
            2 -> {
                val imgObj = args[1] as? VmObject
                val midpImg = imgObj?.nativeObj as? MidpImage
                if (midpImg != null) M3gImage2D(fmt, midpImg) else M3gImage2D(fmt, 1, 1)
            }
            3 -> M3gImage2D(fmt, VmArray.toInt(args[1]), VmArray.toInt(args[2]))
            4 -> M3gImage2D(fmt, VmArray.toInt(args[1]), VmArray.toInt(args[2]), (args[3] as? VmArray)?.byteData)
            else -> M3gImage2D(
                fmt,
                VmArray.toInt(args[1]),
                VmArray.toInt(args[2]),
                (args[3] as? VmArray)?.byteData,
                (args.getOrNull(4) as? VmArray)?.byteData
            )
        }
    }

    private fun constructTriangleStripArray(args: List<Any?>): M3gTriangleStripArray {
        val strips = (args.getOrNull(1) as? VmArray)?.intData ?: intArrayOf(3)
        return when (val first = args.firstOrNull()) {
            is VmArray -> M3gTriangleStripArray(first.intData ?: IntArray(0), strips)
            else -> M3gTriangleStripArray(VmArray.toInt(first), strips)
        }
    }

    private fun constructMesh(args: List<Any?>): M3gMesh {
        val vb = unwrap<M3gVertexBuffer>(args[0]) ?: M3gVertexBuffer()
        val ibArg = args.getOrNull(1)
        val apArg = args.getOrNull(2)
        val subs: Array<M3gIndexBuffer?> = when (ibArg) {
            is VmArray -> Array(ibArg.size) { idx -> unwrap(ibArg.getAt(idx)) }
            else -> arrayOf(unwrap(ibArg))
        }
        val apps: Array<M3gAppearance?> = when (apArg) {
            is VmArray -> Array(apArg.size) { idx -> unwrap(apArg.getAt(idx)) }
            else -> arrayOf(unwrap(apArg))
        }
        return M3gMesh(vb, subs, apps)
    }

    private fun constructSkinnedMesh(args: List<Any?>): M3gSkinnedMesh {
        val vb = unwrap<M3gVertexBuffer>(args[0]) ?: M3gVertexBuffer()
        val ibArg = args.getOrNull(1)
        val apArg = args.getOrNull(2)
        val skel = unwrap<M3gGroup>(args.getOrNull(3)) ?: M3gGroup()
        val subs: Array<M3gIndexBuffer?> = when (ibArg) {
            is VmArray -> Array(ibArg.size) { idx -> unwrap(ibArg.getAt(idx)) }
            else -> arrayOf(unwrap(ibArg))
        }
        val apps: Array<M3gAppearance?> = when (apArg) {
            is VmArray -> Array(apArg.size) { idx -> unwrap(apArg.getAt(idx)) }
            else -> arrayOf(unwrap(apArg))
        }
        return M3gSkinnedMesh(vb, subs, apps, skel)
    }
}

package com.example.j2me.m3g

import android.graphics.Bitmap
import javax.microedition.lcdui.Image
import kotlin.math.*

/**
 * Full JSR-184 (Mobile 3D Graphics API v1.1) constants, math, scene graph, buffers,
 * materials, lighting, fog, textures, and keyframe animation runtime model.
 */
object M3gConstants {
    // Graphics3D hints
    const val ANTIALIAS = 2
    const val DITHER = 4
    const val TRUE_COLOR = 8
    const val OVERWRITE = 16

    // Image2D formats
    const val ALPHA = 96
    const val LUMINANCE = 97
    const val LUMINANCE_ALPHA = 98
    const val RGB = 99
    const val RGBA = 100

    // Texture2D
    const val FILTER_BASE_LEVEL = 208
    const val FILTER_LINEAR = 209
    const val FILTER_NEAREST = 210
    const val FUNC_ADD = 224
    const val FUNC_BLEND = 225
    const val FUNC_DECAL = 226
    const val FUNC_MODULATE = 227
    const val FUNC_REPLACE = 228
    const val WRAP_CLAMP = 240
    const val WRAP_REPEAT = 241

    // CompositingMode
    const val CM_ALPHA = 64
    const val CM_ALPHA_ADD = 65
    const val CM_MODULATE = 66
    const val CM_MODULATE_X2 = 67
    const val CM_REPLACE = 68

    // PolygonMode
    const val CULL_BACK = 160
    const val CULL_FRONT = 161
    const val CULL_NONE = 162
    const val SHADE_FLAT = 164
    const val SHADE_SMOOTH = 165
    const val WINDING_CCW = 168
    const val WINDING_CW = 169

    // Material targets
    const val MAT_AMBIENT = 1024
    const val MAT_DIFFUSE = 2048
    const val MAT_EMISSIVE = 4096
    const val MAT_SPECULAR = 8192

    // Light modes
    const val LIGHT_AMBIENT = 128
    const val LIGHT_DIRECTIONAL = 129
    const val LIGHT_OMNI = 130
    const val LIGHT_SPOT = 131

    // Camera projections
    const val CAM_GENERIC = 48
    const val CAM_PARALLEL = 49
    const val CAM_PERSPECTIVE = 50

    // Background image modes
    const val BG_BORDER = 32
    const val BG_REPEAT = 33

    // Fog modes
    const val FOG_EXPONENTIAL = 80
    const val FOG_LINEAR = 81

    // Node alignment
    const val NODE_NONE = 144
    const val NODE_ORIGIN = 145
    const val NODE_X_AXIS = 146
    const val NODE_Y_AXIS = 147
    const val NODE_Z_AXIS = 148

    // AnimationTrack target properties
    const val ANIM_ALPHA = 256
    const val ANIM_AMBIENT_COLOR = 257
    const val ANIM_COLOR = 258
    const val ANIM_CROP = 259
    const val ANIM_DENSITY = 260
    const val ANIM_DIFFUSE_COLOR = 261
    const val ANIM_EMISSIVE_COLOR = 262
    const val ANIM_FAR_DISTANCE = 263
    const val ANIM_FIELD_OF_VIEW = 264
    const val ANIM_INTENSITY = 265
    const val ANIM_MORPH_WEIGHTS = 266
    const val ANIM_NEAR_DISTANCE = 267
    const val ANIM_ORIENTATION = 268
    const val ANIM_PICKABILITY = 269
    const val ANIM_SCALE = 270
    const val ANIM_SHININESS = 271
    const val ANIM_SPECULAR_COLOR = 272
    const val ANIM_SPOT_ANGLE = 273
    const val ANIM_SPOT_EXPONENT = 274
    const val ANIM_TRANSLATION = 275
    const val ANIM_VISIBILITY = 276

    // KeyframeSequence interpolation & repeat modes
    const val KF_LINEAR = 176
    const val KF_SLERP = 177
    const val KF_SPLINE = 178
    const val KF_SQUAD = 179
    const val KF_STEP = 180
    const val KF_CONSTANT = 192
    const val KF_LOOP = 193
}

/**
 * Row-major 4x4 matrix per JSR-184 javax.microedition.m3g.Transform.
 * Element (row r, col c) is m[r * 4 + c].
 */
class M3gTransform {
    val m = FloatArray(16)

    init {
        setIdentity()
    }

    fun setIdentity() {
        m.fill(0f)
        m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f
    }

    fun set(src: FloatArray) {
        if (src.size >= 16) System.arraycopy(src, 0, m, 0, 16)
    }

    fun set(other: M3gTransform) {
        System.arraycopy(other.m, 0, m, 0, 16)
    }

    fun get(dst: FloatArray) {
        if (dst.size >= 16) System.arraycopy(m, 0, dst, 0, 16)
    }

    fun postMultiply(other: M3gTransform) {
        val out = FloatArray(16)
        val a = m
        val b = other.m
        for (r in 0 until 4) {
            val r4 = r * 4
            for (c in 0 until 4) {
                out[r4 + c] = a[r4] * b[c] +
                    a[r4 + 1] * b[4 + c] +
                    a[r4 + 2] * b[8 + c] +
                    a[r4 + 3] * b[12 + c]
            }
        }
        System.arraycopy(out, 0, m, 0, 16)
    }

    fun preMultiply(other: M3gTransform) {
        val tmp = M3gTransform().apply { set(other) }
        tmp.postMultiply(this)
        set(tmp)
    }

    fun postTranslate(tx: Float, ty: Float, tz: Float) {
        val t = M3gTransform()
        t.m[3] = tx; t.m[7] = ty; t.m[11] = tz
        postMultiply(t)
    }

    fun postScale(sx: Float, sy: Float, sz: Float) {
        val s = M3gTransform()
        s.m[0] = sx; s.m[5] = sy; s.m[10] = sz
        postMultiply(s)
    }

    fun postRotate(angleDeg: Float, ax: Float, ay: Float, az: Float) {
        val len = sqrt(ax * ax + ay * ay + az * az)
        if (len < 1e-6f || angleDeg == 0f) return
        val nx = ax / len
        val ny = ay / len
        val nz = az / len
        val rad = Math.toRadians(angleDeg.toDouble()).toFloat()
        val c = cos(rad)
        val s = sin(rad)
        val omc = 1f - c

        val r = M3gTransform()
        r.m[0] = nx * nx * omc + c
        r.m[1] = nx * ny * omc - nz * s
        r.m[2] = nx * nz * omc + ny * s
        r.m[4] = ny * nx * omc + nz * s
        r.m[5] = ny * ny * omc + c
        r.m[6] = ny * nz * omc - nx * s
        r.m[8] = nz * nx * omc - ny * s
        r.m[9] = nz * ny * omc + nx * s
        r.m[10] = nz * nz * omc + c
        postMultiply(r)
    }

    fun postRotateQuat(qx: Float, qy: Float, qz: Float, qw: Float) {
        val norm = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        if (norm < 1e-6f) return
        val x = qx / norm
        val y = qy / norm
        val z = qz / norm
        val w = qw / norm
        val r = M3gTransform()
        r.m[0] = 1f - 2f * (y * y + z * z)
        r.m[1] = 2f * (x * y - z * w)
        r.m[2] = 2f * (x * z + y * w)
        r.m[4] = 2f * (x * y + z * w)
        r.m[5] = 1f - 2f * (x * x + z * z)
        r.m[6] = 2f * (y * z - x * w)
        r.m[8] = 2f * (x * z - y * w)
        r.m[9] = 2f * (y * z + x * w)
        r.m[10] = 1f - 2f * (x * x + y * y)
        postMultiply(r)
    }

    fun transpose() {
        val out = FloatArray(16)
        for (r in 0 until 4) {
            for (c in 0 until 4) {
                out[r * 4 + c] = m[c * 4 + r]
            }
        }
        System.arraycopy(out, 0, m, 0, 16)
    }

    fun invert(): Boolean {
        val inv = FloatArray(16)
        val src = m
        inv[0] = src[5] * src[10] * src[15] - src[5] * src[11] * src[14] - src[9] * src[6] * src[15] +
            src[9] * src[7] * src[14] + src[13] * src[6] * src[11] - src[13] * src[7] * src[10]
        inv[4] = -src[4] * src[10] * src[15] + src[4] * src[11] * src[14] + src[8] * src[6] * src[15] -
            src[8] * src[7] * src[14] - src[12] * src[6] * src[11] + src[12] * src[7] * src[10]
        inv[8] = src[4] * src[9] * src[15] - src[4] * src[11] * src[13] - src[8] * src[5] * src[15] +
            src[8] * src[7] * src[13] + src[12] * src[5] * src[11] - src[12] * src[7] * src[9]
        inv[12] = -src[4] * src[9] * src[14] + src[4] * src[10] * src[13] + src[8] * src[5] * src[14] -
            src[8] * src[6] * src[13] - src[12] * src[5] * src[10] + src[12] * src[6] * src[9]

        inv[1] = -src[1] * src[10] * src[15] + src[1] * src[11] * src[14] + src[9] * src[2] * src[15] -
            src[9] * src[3] * src[14] - src[13] * src[2] * src[11] + src[13] * src[3] * src[10]
        inv[5] = src[0] * src[10] * src[15] - src[0] * src[11] * src[14] - src[8] * src[2] * src[15] +
            src[8] * src[3] * src[14] + src[12] * src[2] * src[11] - src[12] * src[3] * src[10]
        inv[9] = -src[0] * src[9] * src[15] + src[0] * src[11] * src[13] + src[8] * src[1] * src[15] -
            src[8] * src[3] * src[13] - src[12] * src[1] * src[11] + src[12] * src[3] * src[9]
        inv[13] = src[0] * src[9] * src[14] - src[0] * src[10] * src[13] - src[8] * src[1] * src[14] +
            src[8] * src[2] * src[13] + src[12] * src[1] * src[10] - src[12] * src[2] * src[9]

        inv[2] = src[1] * src[6] * src[15] - src[1] * src[7] * src[14] - src[5] * src[2] * src[15] +
            src[5] * src[3] * src[14] + src[13] * src[2] * src[7] - src[13] * src[3] * src[6]
        inv[6] = -src[0] * src[6] * src[15] + src[0] * src[7] * src[14] + src[4] * src[2] * src[15] -
            src[4] * src[3] * src[14] - src[12] * src[2] * src[7] + src[12] * src[3] * src[6]
        inv[10] = src[0] * src[5] * src[15] - src[0] * src[7] * src[13] - src[4] * src[1] * src[15] +
            src[4] * src[3] * src[13] + src[12] * src[1] * src[7] - src[12] * src[3] * src[5]
        inv[14] = -src[0] * src[5] * src[14] + src[0] * src[6] * src[13] + src[4] * src[1] * src[14] -
            src[4] * src[2] * src[13] - src[12] * src[1] * src[6] + src[12] * src[2] * src[5]

        inv[3] = -src[1] * src[6] * src[11] + src[1] * src[7] * src[10] + src[5] * src[2] * src[11] -
            src[5] * src[3] * src[10] - src[9] * src[2] * src[7] + src[9] * src[3] * src[6]
        inv[7] = src[0] * src[6] * src[11] - src[0] * src[7] * src[10] - src[4] * src[2] * src[11] +
            src[4] * src[3] * src[10] + src[8] * src[2] * src[7] - src[8] * src[3] * src[6]
        inv[11] = -src[0] * src[5] * src[11] + src[0] * src[7] * src[9] + src[4] * src[1] * src[11] -
            src[4] * src[3] * src[9] - src[8] * src[1] * src[7] + src[8] * src[3] * src[5]
        inv[15] = src[0] * src[5] * src[10] - src[0] * src[6] * src[9] - src[4] * src[1] * src[10] +
            src[4] * src[2] * src[9] + src[8] * src[1] * src[6] - src[8] * src[2] * src[5]

        val det = src[0] * inv[0] + src[1] * inv[4] + src[2] * inv[8] + src[3] * inv[12]
        if (abs(det) < 1e-12f) return false
        val invDet = 1f / det
        for (i in 0 until 16) m[i] = inv[i] * invDet
        return true
    }

    fun transformVectors(vectors: FloatArray) {
        var i = 0
        while (i + 3 < vectors.size) {
            val x = vectors[i]
            val y = vectors[i + 1]
            val z = vectors[i + 2]
            val w = vectors[i + 3]
            vectors[i] = m[0] * x + m[1] * y + m[2] * z + m[3] * w
            vectors[i + 1] = m[4] * x + m[5] * y + m[6] * z + m[7] * w
            vectors[i + 2] = m[8] * x + m[9] * y + m[10] * z + m[11] * w
            vectors[i + 3] = m[12] * x + m[13] * y + m[14] * z + m[15] * w
            i += 4
        }
    }

    fun transformPoint(x: Float, y: Float, z: Float, out: FloatArray) {
        out[0] = m[0] * x + m[1] * y + m[2] * z + m[3]
        out[1] = m[4] * x + m[5] * y + m[6] * z + m[7]
        out[2] = m[8] * x + m[9] * y + m[10] * z + m[11]
        out[3] = m[12] * x + m[13] * y + m[14] * z + m[15]
    }

    fun transformPoints(vectors: FloatArray) = transformVectors(vectors)

    fun toColumnMajor(dst: FloatArray = FloatArray(16)): FloatArray {
        for (r in 0 until 4) {
            for (c in 0 until 4) {
                dst[c * 4 + r] = m[r * 4 + c]
            }
        }
        return dst
    }
}

open class M3gObject3D {
    var userId: Int = 0
    var userObject: Any? = null
    val animationTracks = mutableListOf<M3gAnimationTrack>()

    open fun animate(time: Int): Int {
        var nextValidity = Int.MAX_VALUE
        for (track in animationTracks) {
            track.applyTo(this, time)
            val ctrl = track.controller
            if (ctrl != null) {
                nextValidity = minOf(nextValidity, 16)
            }
        }
        animateChildren(time).let { childValidity ->
            if (childValidity < nextValidity) nextValidity = childValidity
        }
        return nextValidity
    }

    protected open fun animateChildren(time: Int): Int = Int.MAX_VALUE

    open fun applyAnimatedValue(property: Int, values: FloatArray) {}

    open fun getReferences(out: MutableList<M3gObject3D>) {
        out.addAll(animationTracks)
    }

    fun find(id: Int): M3gObject3D? {
        if (userId == id) return this
        val visited = HashSet<M3gObject3D>()
        val queue = ArrayDeque<M3gObject3D>()
        queue.add(this)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (!visited.add(cur)) continue
            if (cur.userId == id) return cur
            val refs = mutableListOf<M3gObject3D>()
            cur.getReferences(refs)
            for (r in refs) {
                if (r !in visited) queue.add(r)
            }
        }
        return null
    }

    open fun duplicate(): M3gObject3D = this
}

class M3gAnimationController : M3gObject3D() {
    var activeIntervalStart: Int = 0
    var activeIntervalEnd: Int = 0
    var weight: Float = 1f
    var speed: Float = 1f
    var refWorldTime: Int = 0
    var refSeqTime: Float = 0f

    fun setPosition(seqTime: Float, worldTime: Int) {
        refSeqTime = seqTime
        refWorldTime = worldTime
    }

    fun getPosition(worldTime: Int): Float = refSeqTime + speed * (worldTime - refWorldTime)

    fun isActive(worldTime: Int): Boolean {
        if (weight <= 0f) return false
        if (activeIntervalStart == activeIntervalEnd) return true
        return worldTime in activeIntervalStart until activeIntervalEnd
    }

    override fun duplicate(): M3gAnimationController = M3gAnimationController().also {
        it.userId = userId
        it.activeIntervalStart = activeIntervalStart
        it.activeIntervalEnd = activeIntervalEnd
        it.weight = weight
        it.speed = speed
        it.refWorldTime = refWorldTime
        it.refSeqTime = refSeqTime
    }
}

class M3gKeyframeSequence(
    val keyframeCount: Int,
    val componentCount: Int,
    val interpolationMode: Int
) : M3gObject3D() {
    val times = IntArray(keyframeCount)
    val values = Array(keyframeCount) { FloatArray(componentCount) }
    var duration: Int = 0
    var repeatMode: Int = M3gConstants.KF_CONSTANT
    var validRangeFirst: Int = 0
    var validRangeLast: Int = (keyframeCount - 1).coerceAtLeast(0)

    fun setKeyframe(index: Int, time: Int, value: FloatArray) {
        if (index !in 0 until keyframeCount) return
        times[index] = time
        val dst = values[index]
        for (c in 0 until minOf(componentCount, value.size)) dst[c] = value[c]
    }

    fun getKeyframe(index: Int, outValue: FloatArray?): Int {
        if (index !in 0 until keyframeCount) return 0
        if (outValue != null) {
            val src = values[index]
            for (c in 0 until minOf(componentCount, outValue.size)) outValue[c] = src[c]
        }
        return times[index]
    }

    fun evaluate(seqTime: Float, out: FloatArray) {
        if (keyframeCount <= 0) return
        val first = validRangeFirst.coerceIn(0, keyframeCount - 1)
        val last = validRangeLast.coerceIn(first, keyframeCount - 1)
        if (first == last) {
            System.arraycopy(values[first], 0, out, 0, minOf(componentCount, out.size))
            return
        }
        val tStart = times[first].toFloat()
        val span = (duration.takeIf { it > 0 } ?: (times[last] - times[first])).coerceAtLeast(1).toFloat()
        val t = if (repeatMode == M3gConstants.KF_LOOP) {
            val mod = ((seqTime - tStart) % span + span) % span
            tStart + mod
        } else {
            seqTime.coerceIn(times[first].toFloat(), times[last].toFloat())
        }

        if (t <= times[first]) {
            System.arraycopy(values[first], 0, out, 0, minOf(componentCount, out.size))
            return
        }
        if (t >= times[last]) {
            System.arraycopy(values[last], 0, out, 0, minOf(componentCount, out.size))
            return
        }

        var k0 = first
        var k1 = last
        for (i in first until last) {
            if (t >= times[i] && t <= times[i + 1]) {
                k0 = i
                k1 = i + 1
                break
            }
        }
        val dt = (times[k1] - times[k0]).coerceAtLeast(1).toFloat()
        val alpha = ((t - times[k0]) / dt).coerceIn(0f, 1f)
        val a = values[k0]
        val b = values[k1]
        when (interpolationMode) {
            M3gConstants.KF_STEP -> System.arraycopy(a, 0, out, 0, minOf(componentCount, out.size))
            M3gConstants.KF_SLERP, M3gConstants.KF_SQUAD -> {
                if (componentCount >= 4 && out.size >= 4) {
                    slerp(a, b, alpha, out)
                } else {
                    lerp(a, b, alpha, out)
                }
            }
            else -> lerp(a, b, alpha, out)
        }
    }

    private fun lerp(a: FloatArray, b: FloatArray, s: Float, out: FloatArray) {
        val count = minOf(componentCount, out.size)
        for (i in 0 until count) out[i] = a[i] + (b[i] - a[i]) * s
    }

    private fun slerp(qa: FloatArray, qb: FloatArray, s: Float, out: FloatArray) {
        var dot = qa[0] * qb[0] + qa[1] * qb[1] + qa[2] * qb[2] + qa[3] * qb[3]
        var bx = qb[0]; var by = qb[1]; var bz = qb[2]; var bw = qb[3]
        if (dot < 0f) {
            dot = -dot
            bx = -bx; by = -by; bz = -bz; bw = -bw
        }
        if (dot > 0.9995f) {
            out[0] = qa[0] + s * (bx - qa[0])
            out[1] = qa[1] + s * (by - qa[1])
            out[2] = qa[2] + s * (bz - qa[2])
            out[3] = qa[3] + s * (bw - qa[3])
        } else {
            val theta0 = acos(dot.coerceIn(-1f, 1f))
            val theta = theta0 * s
            val sinTheta = sin(theta)
            val sinTheta0 = sin(theta0).coerceAtLeast(1e-5f)
            val s0 = cos(theta) - dot * sinTheta / sinTheta0
            val s1 = sinTheta / sinTheta0
            out[0] = s0 * qa[0] + s1 * bx
            out[1] = s0 * qa[1] + s1 * by
            out[2] = s0 * qa[2] + s1 * bz
            out[3] = s0 * qa[3] + s1 * bw
        }
        val n = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2] + out[3] * out[3])
        if (n > 1e-6f) {
            out[0] /= n; out[1] /= n; out[2] /= n; out[3] /= n
        }
    }
}

class M3gAnimationTrack(
    val keyframeSequence: M3gKeyframeSequence,
    val targetProperty: Int
) : M3gObject3D() {
    var controller: M3gAnimationController? = null

    fun applyTo(target: M3gObject3D, worldTime: Int) {
        val ctrl = controller ?: return
        if (!ctrl.isActive(worldTime)) return
        val out = FloatArray(keyframeSequence.componentCount.coerceAtLeast(4))
        keyframeSequence.evaluate(ctrl.getPosition(worldTime), out)
        target.applyAnimatedValue(targetProperty, out)
    }

    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        out.add(keyframeSequence)
        controller?.let { out.add(it) }
    }
}

abstract class M3gTransformable : M3gObject3D() {
    var tx: Float = 0f
    var ty: Float = 0f
    var tz: Float = 0f
    var sx: Float = 1f
    var sy: Float = 1f
    var sz: Float = 1f
    var qx: Float = 0f
    var qy: Float = 0f
    var qz: Float = 0f
    var qw: Float = 1f
    val genericTransform = M3gTransform()

    fun setTranslation(x: Float, y: Float, z: Float) {
        tx = x; ty = y; tz = z
    }

    fun translate(dx: Float, dy: Float, dz: Float) {
        tx += dx; ty += dy; tz += dz
    }

    fun setScale(x: Float, y: Float, z: Float) {
        sx = x; sy = y; sz = z
    }

    fun scale(x: Float, y: Float, z: Float) {
        sx *= x; sy *= y; sz *= z
    }

    fun setOrientation(angleDeg: Float, ax: Float, ay: Float, az: Float) {
        val len = sqrt(ax * ax + ay * ay + az * az)
        if (len < 1e-6f || angleDeg == 0f) {
            qx = 0f; qy = 0f; qz = 0f; qw = 1f
            return
        }
        val half = Math.toRadians(angleDeg.toDouble()).toFloat() * 0.5f
        val s = sin(half) / len
        qx = ax * s
        qy = ay * s
        qz = az * s
        qw = cos(half)
    }

    fun postRotate(angleDeg: Float, ax: Float, ay: Float, az: Float) {
        val len = sqrt(ax * ax + ay * ay + az * az)
        if (len < 1e-6f || angleDeg == 0f) return
        val half = Math.toRadians(angleDeg.toDouble()).toFloat() * 0.5f
        val s = sin(half) / len
        mulQuat(qx, qy, qz, qw, ax * s, ay * s, az * s, cos(half))
    }

    fun preRotate(angleDeg: Float, ax: Float, ay: Float, az: Float) {
        val len = sqrt(ax * ax + ay * ay + az * az)
        if (len < 1e-6f || angleDeg == 0f) return
        val half = Math.toRadians(angleDeg.toDouble()).toFloat() * 0.5f
        val s = sin(half) / len
        mulQuat(ax * s, ay * s, az * s, cos(half), qx, qy, qz, qw)
    }

    private fun mulQuat(ax: Float, ay: Float, az: Float, aw: Float, bx: Float, by: Float, bz: Float, bw: Float) {
        val nx = aw * bx + ax * bw + ay * bz - az * by
        val ny = aw * by - ax * bz + ay * bw + az * bx
        val nz = aw * bz + ax * by - ay * bx + az * bw
        val nw = aw * bw - ax * bx - ay * by - az * bz
        val norm = sqrt(nx * nx + ny * ny + nz * nz + nw * nw).coerceAtLeast(1e-6f)
        qx = nx / norm; qy = ny / norm; qz = nz / norm; qw = nw / norm
    }

    fun getOrientation(outAxisAngle: FloatArray) {
        val clampedW = qw.coerceIn(-1f, 1f)
        val angleRad = 2f * acos(clampedW)
        val s = sqrt((1f - clampedW * clampedW).coerceAtLeast(0f))
        outAxisAngle[0] = Math.toDegrees(angleRad.toDouble()).toFloat()
        if (s < 1e-5f) {
            outAxisAngle[1] = 0f; outAxisAngle[2] = 0f; outAxisAngle[3] = 1f
        } else {
            outAxisAngle[1] = qx / s; outAxisAngle[2] = qy / s; outAxisAngle[3] = qz / s
        }
    }

    fun setTransform(t: M3gTransform) {
        genericTransform.set(t)
    }

    fun getCompositeTransform(out: M3gTransform) {
        out.setIdentity()
        out.postTranslate(tx, ty, tz)
        out.postRotateQuat(qx, qy, qz, qw)
        out.postScale(sx, sy, sz)
        out.postMultiply(genericTransform)
    }

    override fun applyAnimatedValue(property: Int, values: FloatArray) {
        when (property) {
            M3gConstants.ANIM_TRANSLATION -> if (values.size >= 3) setTranslation(values[0], values[1], values[2])
            M3gConstants.ANIM_SCALE -> if (values.size >= 3) setScale(values[0], values[1], values[2])
            M3gConstants.ANIM_ORIENTATION -> if (values.size >= 4) {
                val n = sqrt(values[0] * values[0] + values[1] * values[1] + values[2] * values[2] + values[3] * values[3]).coerceAtLeast(1e-6f)
                qx = values[0] / n; qy = values[1] / n; qz = values[2] / n; qw = values[3] / n
            }
        }
    }
}

abstract class M3gNode : M3gTransformable() {
    var parent: M3gNode? = null
    var renderingEnable: Boolean = true
    var pickingEnable: Boolean = true
    var alphaFactor: Float = 1f
    var scope: Int = -1

    fun getTransformTo(target: M3gNode, out: M3gTransform): Boolean {
        val chainFromThis = mutableListOf<M3gNode>()
        var cur: M3gNode? = this
        while (cur != null) {
            chainFromThis.add(cur)
            if (cur === target) break
            cur = cur.parent
        }
        if (cur === target) {
            out.setIdentity()
            val tmp = M3gTransform()
            for (i in chainFromThis.lastIndex downTo 0) {
                if (chainFromThis[i] === target) continue
                chainFromThis[i].getCompositeTransform(tmp)
                out.postMultiply(tmp)
            }
            return true
        }
        // Compute via common root
        val myWorld = M3gTransform()
        getWorldTransform(myWorld)
        val targetWorld = M3gTransform()
        target.getWorldTransform(targetWorld)
        if (!targetWorld.invert()) return false
        targetWorld.postMultiply(myWorld)
        out.set(targetWorld)
        return true
    }

    fun getWorldTransform(out: M3gTransform) {
        val ancestors = mutableListOf<M3gNode>()
        var cur: M3gNode? = this
        var guard = 0
        while (cur != null && guard++ < 64) {
            ancestors.add(cur)
            cur = cur.parent
        }
        out.setIdentity()
        val tmp = M3gTransform()
        for (i in ancestors.lastIndex downTo 0) {
            ancestors[i].getCompositeTransform(tmp)
            out.postMultiply(tmp)
        }
    }

    override fun applyAnimatedValue(property: Int, values: FloatArray) {
        when (property) {
            M3gConstants.ANIM_ALPHA -> alphaFactor = values[0].coerceIn(0f, 1f)
            M3gConstants.ANIM_VISIBILITY -> renderingEnable = values[0] >= 0.5f
            M3gConstants.ANIM_PICKABILITY -> pickingEnable = values[0] >= 0.5f
            else -> super.applyAnimatedValue(property, values)
        }
    }
}

open class M3gGroup : M3gNode() {
    val children = mutableListOf<M3gNode>()

    fun addChild(child: M3gNode) {
        if (child === this || child.parent != null) return
        child.parent = this
        children.add(child)
    }

    fun removeChild(child: M3gNode) {
        if (children.remove(child)) {
            child.parent = null
        }
    }

    fun getChildCount(): Int = children.size

    fun getChild(index: Int): M3gNode = children[index]

    override fun animateChildren(time: Int): Int {
        var minVal = Int.MAX_VALUE
        for (c in children) {
            minVal = minOf(minVal, c.animate(time))
        }
        return minVal
    }

    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        out.addAll(children)
    }
}

class M3gWorld : M3gGroup() {
    var activeCamera: M3gCamera? = null
    var background: M3gBackground? = null

    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        activeCamera?.let { out.add(it) }
        background?.let { out.add(it) }
    }

    override fun animateChildren(time: Int): Int {
        var minVal = super.animateChildren(time)
        background?.let { minVal = minOf(minVal, it.animate(time)) }
        activeCamera?.let { if (it.parent == null) minVal = minOf(minVal, it.animate(time)) }
        return minVal
    }
}

class M3gCamera : M3gNode() {
    var projectionType: Int = M3gConstants.CAM_PERSPECTIVE
    var fovy: Float = 60f
    var aspectRatio: Float = 0.75f
    var nearClip: Float = 1f
    var farClip: Float = 1000f
    val genericProjection = M3gTransform()

    fun setPerspective(fovyDeg: Float, aspect: Float, near: Float, far: Float) {
        projectionType = M3gConstants.CAM_PERSPECTIVE
        fovy = fovyDeg.coerceIn(1f, 179f)
        aspectRatio = aspect.coerceAtLeast(0.05f)
        nearClip = near.coerceAtLeast(0.01f)
        farClip = far.coerceAtLeast(nearClip + 0.1f)
    }

    fun setParallel(height: Float, aspect: Float, near: Float, far: Float) {
        projectionType = M3gConstants.CAM_PARALLEL
        fovy = height
        aspectRatio = aspect.coerceAtLeast(0.05f)
        nearClip = near
        farClip = far
    }

    fun setGeneric(t: M3gTransform) {
        projectionType = M3gConstants.CAM_GENERIC
        genericProjection.set(t)
    }

    fun getProjection(out: M3gTransform): Int {
        if (projectionType == M3gConstants.CAM_GENERIC) {
            out.set(genericProjection)
            return projectionType
        }
        val m = out.m
        m.fill(0f)
        if (projectionType == M3gConstants.CAM_PERSPECTIVE) {
            val f = 1f / tan(Math.toRadians(fovy * 0.5).toFloat())
            m[0] = f / aspectRatio
            m[5] = f
            val nf = 1f / (nearClip - farClip)
            m[10] = (farClip + nearClip) * nf
            m[11] = 2f * farClip * nearClip * nf
            m[14] = -1f
        } else {
            val h = fovy.coerceAtLeast(1e-3f)
            val w = h * aspectRatio
            m[0] = 2f / w
            m[5] = 2f / h
            val nf = 1f / (farClip - nearClip).coerceAtLeast(1e-3f)
            m[10] = -2f * nf
            m[11] = -(farClip + nearClip) * nf
            m[15] = 1f
        }
        return projectionType
    }

    fun getProjectionParams(params: FloatArray?): Int {
        if (params != null && params.size >= 4) {
            params[0] = fovy
            params[1] = aspectRatio
            params[2] = nearClip
            params[3] = farClip
        }
        return projectionType
    }

    override fun applyAnimatedValue(property: Int, values: FloatArray) {
        when (property) {
            M3gConstants.ANIM_FIELD_OF_VIEW -> fovy = values[0].coerceIn(1f, 179f)
            M3gConstants.ANIM_NEAR_DISTANCE -> nearClip = values[0].coerceAtLeast(0.01f)
            M3gConstants.ANIM_FAR_DISTANCE -> farClip = values[0].coerceAtLeast(nearClip + 0.1f)
            else -> super.applyAnimatedValue(property, values)
        }
    }
}

class M3gLight : M3gNode() {
    var mode: Int = M3gConstants.LIGHT_DIRECTIONAL
    var color: Int = 0x00FFFFFF
    var intensity: Float = 1f
    var constantAttenuation: Float = 1f
    var linearAttenuation: Float = 0f
    var quadraticAttenuation: Float = 0f
    var spotAngle: Float = 45f
    var spotExponent: Float = 0f

    override fun applyAnimatedValue(property: Int, values: FloatArray) {
        when (property) {
            M3gConstants.ANIM_COLOR -> if (values.size >= 3) {
                val r = (values[0] * 255f).roundToInt().coerceIn(0, 255)
                val g = (values[1] * 255f).roundToInt().coerceIn(0, 255)
                val b = (values[2] * 255f).roundToInt().coerceIn(0, 255)
                color = (r shl 16) or (g shl 8) or b
            }
            M3gConstants.ANIM_INTENSITY -> intensity = values[0]
            M3gConstants.ANIM_SPOT_ANGLE -> spotAngle = values[0]
            M3gConstants.ANIM_SPOT_EXPONENT -> spotExponent = values[0]
            else -> super.applyAnimatedValue(property, values)
        }
    }
}

class M3gBackground : M3gObject3D() {
    var color: Int = 0x00000000
    var image: M3gImage2D? = null
    var imageModeX: Int = M3gConstants.BG_BORDER
    var imageModeY: Int = M3gConstants.BG_BORDER
    var cropX: Int = 0
    var cropY: Int = 0
    var cropWidth: Int = 0
    var cropHeight: Int = 0
    var colorClearEnable: Boolean = true
    var depthClearEnable: Boolean = true

    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        image?.let { out.add(it) }
    }
}

class M3gImage2D : M3gObject3D {
    val format: Int
    val width: Int
    val height: Int
    val isMutable: Boolean
    val argbPixels: IntArray
    @Volatile var version: Int = 1

    constructor(format: Int, width: Int, height: Int, pixels: ByteArray? = null, palette: ByteArray? = null) {
        this.format = format
        this.width = width.coerceAtLeast(1)
        this.height = height.coerceAtLeast(1)
        this.isMutable = (pixels == null)
        this.argbPixels = IntArray(this.width * this.height) { 0xFF000000.toInt() }
        if (pixels != null) {
            if (palette != null && palette.isNotEmpty()) {
                decodePaletted(pixels, palette)
            } else {
                setPixels(0, 0, this.width, this.height, pixels)
            }
        }
    }

    constructor(format: Int, lcduiImage: Image) {
        this.format = format
        this.width = lcduiImage.width.coerceAtLeast(1)
        this.height = lcduiImage.height.coerceAtLeast(1)
        this.isMutable = false
        this.argbPixels = IntArray(this.width * this.height)
        lcduiImage.bitmap.getPixels(this.argbPixels, 0, this.width, 0, 0, this.width, this.height)
    }

    private fun decodePaletted(indices: ByteArray, palette: ByteArray) {
        val bpp = when (format) {
            M3gConstants.ALPHA, M3gConstants.LUMINANCE -> 1
            M3gConstants.LUMINANCE_ALPHA -> 2
            M3gConstants.RGB -> 3
            else -> 4
        }
        val count = minOf(indices.size, width * height)
        for (i in 0 until count) {
            val idx = (indices[i].toInt() and 0xFF) * bpp
            if (idx + bpp <= palette.size) {
                argbPixels[i] = readPixel(palette, idx, bpp)
            }
        }
        version++
    }

    fun setPixels(x: Int, y: Int, w: Int, h: Int, data: ByteArray) {
        val bpp = when (format) {
            M3gConstants.ALPHA, M3gConstants.LUMINANCE -> 1
            M3gConstants.LUMINANCE_ALPHA -> 2
            M3gConstants.RGB -> 3
            else -> 4
        }
        var srcOff = 0
        for (row in 0 until h) {
            val dy = y + row
            if (dy !in 0 until height) {
                srcOff += w * bpp
                continue
            }
            for (col in 0 until w) {
                val dx = x + col
                if (dx in 0 until width && srcOff + bpp <= data.size) {
                    argbPixels[dy * width + dx] = readPixel(data, srcOff, bpp)
                }
                srcOff += bpp
            }
        }
        version++
    }

    private fun readPixel(data: ByteArray, off: Int, bpp: Int): Int {
        return when (format) {
            M3gConstants.ALPHA -> {
                val a = data[off].toInt() and 0xFF
                (a shl 24) or 0x00FFFFFF
            }
            M3gConstants.LUMINANCE -> {
                val l = data[off].toInt() and 0xFF
                (0xFF shl 24) or (l shl 16) or (l shl 8) or l
            }
            M3gConstants.LUMINANCE_ALPHA -> {
                val l = data[off].toInt() and 0xFF
                val a = data[off + 1].toInt() and 0xFF
                (a shl 24) or (l shl 16) or (l shl 8) or l
            }
            M3gConstants.RGB -> {
                val r = data[off].toInt() and 0xFF
                val g = data[off + 1].toInt() and 0xFF
                val b = data[off + 2].toInt() and 0xFF
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            else -> {
                val r = data[off].toInt() and 0xFF
                val g = data[off + 1].toInt() and 0xFF
                val b = data[off + 2].toInt() and 0xFF
                val a = data[off + 3].toInt() and 0xFF
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    fun toBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(argbPixels, 0, width, 0, 0, width, height)
        return bmp
    }
}

class M3gTexture2D(var image: M3gImage2D) : M3gTransformable() {
    var wrappingS: Int = M3gConstants.WRAP_REPEAT
    var wrappingT: Int = M3gConstants.WRAP_REPEAT
    var levelFilter: Int = M3gConstants.FILTER_BASE_LEVEL
    var imageFilter: Int = M3gConstants.FILTER_NEAREST
    var blending: Int = M3gConstants.FUNC_MODULATE
    var blendColor: Int = 0x00000000

    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        out.add(image)
    }
}

class M3gMaterial : M3gObject3D() {
    var ambientColor: Int = 0x00333333
    var diffuseColor: Int = 0xFFCCCCCC.toInt()
    var emissiveColor: Int = 0x00000000
    var specularColor: Int = 0x00000000
    var shininess: Float = 0f
    var vertexColorTracking: Boolean = false

    fun setColor(targets: Int, argb: Int) {
        if ((targets and M3gConstants.MAT_AMBIENT) != 0) ambientColor = argb and 0x00FFFFFF
        if ((targets and M3gConstants.MAT_DIFFUSE) != 0) diffuseColor = argb
        if ((targets and M3gConstants.MAT_EMISSIVE) != 0) emissiveColor = argb and 0x00FFFFFF
        if ((targets and M3gConstants.MAT_SPECULAR) != 0) specularColor = argb and 0x00FFFFFF
    }

    fun getColor(target: Int): Int = when (target) {
        M3gConstants.MAT_AMBIENT -> ambientColor
        M3gConstants.MAT_DIFFUSE -> diffuseColor
        M3gConstants.MAT_EMISSIVE -> emissiveColor
        M3gConstants.MAT_SPECULAR -> specularColor
        else -> diffuseColor
    }
}

class M3gPolygonMode : M3gObject3D() {
    var culling: Int = M3gConstants.CULL_BACK
    var winding: Int = M3gConstants.WINDING_CCW
    var shading: Int = M3gConstants.SHADE_SMOOTH
    var twoSidedLighting: Boolean = false
    var localCameraLighting: Boolean = false
    var perspectiveCorrection: Boolean = true
}

class M3gCompositingMode : M3gObject3D() {
    var blending: Int = M3gConstants.CM_REPLACE
    var alphaThreshold: Float = 0f
    var depthOffsetFactor: Float = 0f
    var depthOffsetUnits: Float = 0f
    var depthTestEnable: Boolean = true
    var depthWriteEnable: Boolean = true
    var colorWriteEnable: Boolean = true
    var alphaWriteEnable: Boolean = true
}

class M3gFog : M3gObject3D() {
    var mode: Int = M3gConstants.FOG_LINEAR
    var color: Int = 0x00000000
    var density: Float = 1f
    var nearDistance: Float = 0f
    var farDistance: Float = 1f
}

class M3gAppearance : M3gObject3D() {
    var layer: Int = 0
    var polygonMode: M3gPolygonMode? = null
    var compositingMode: M3gCompositingMode? = null
    var material: M3gMaterial? = null
    var fog: M3gFog? = null
    val textures = arrayOfNulls<M3gTexture2D>(4)

    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        polygonMode?.let { out.add(it) }
        compositingMode?.let { out.add(it) }
        material?.let { out.add(it) }
        fog?.let { out.add(it) }
        textures.forEach { it?.let { tex -> out.add(tex) } }
    }
}

class M3gVertexArray(
    val vertexCount: Int,
    val componentCount: Int,
    val componentSize: Int // 1 = byte, 2 = short
) : M3gObject3D() {
    val byteData: ByteArray? = if (componentSize == 1) ByteArray(vertexCount * componentCount) else null
    val shortData: ShortArray? = if (componentSize == 2) ShortArray(vertexCount * componentCount) else null

    fun setBytes(firstVertex: Int, numVertices: Int, src: ByteArray) {
        val b = byteData ?: return
        val start = firstVertex * componentCount
        val count = minOf(numVertices * componentCount, src.size, b.size - start)
        if (count > 0 && start >= 0) System.arraycopy(src, 0, b, start, count)
    }

    fun setShorts(firstVertex: Int, numVertices: Int, src: IntArray) {
        val s = shortData ?: return
        val start = firstVertex * componentCount
        val count = minOf(numVertices * componentCount, src.size, s.size - start)
        for (i in 0 until count) s[start + i] = src[i].toShort()
    }

    fun getRawFloat(vertexIndex: Int, compIndex: Int): Float {
        val idx = vertexIndex * componentCount + compIndex
        return when {
            byteData != null && idx in byteData.indices -> byteData[idx].toFloat()
            shortData != null && idx in shortData.indices -> shortData[idx].toFloat()
            else -> 0f
        }
    }

    fun getUnsignedByte(vertexIndex: Int, compIndex: Int): Int {
        val idx = vertexIndex * componentCount + compIndex
        return when {
            byteData != null && idx in byteData.indices -> byteData[idx].toInt() and 0xFF
            shortData != null && idx in shortData.indices -> shortData[idx].toInt() and 0xFF
            else -> 255
        }
    }
}

class M3gVertexBuffer : M3gObject3D() {
    var positions: M3gVertexArray? = null
    var positionScale: Float = 1f
    val positionBias = floatArrayOf(0f, 0f, 0f)

    var normals: M3gVertexArray? = null
    var colors: M3gVertexArray? = null
    var defaultColor: Int = 0xFFFFFFFF.toInt()

    val texCoords = arrayOfNulls<M3gVertexArray>(4)
    val texCoordScales = FloatArray(4) { 1f }
    val texCoordBiases = Array(4) { floatArrayOf(0f, 0f, 0f) }

    val vertexCount: Int
        get() = positions?.vertexCount ?: normals?.vertexCount ?: colors?.vertexCount ?: texCoords.firstOrNull()?.vertexCount ?: 0

    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        positions?.let { out.add(it) }
        normals?.let { out.add(it) }
        colors?.let { out.add(it) }
        texCoords.forEach { it?.let { tc -> out.add(tc) } }
    }
}

abstract class M3gIndexBuffer : M3gObject3D() {
    abstract fun getTriangleIndices(): IntArray
    abstract fun getStripLengths(): IntArray
    abstract fun getRawIndices(): IntArray
}

class M3gTriangleStripArray : M3gIndexBuffer {
    private val stripLengths: IntArray
    private val explicitIndices: IntArray?
    private val firstIndex: Int
    private var cachedTriangles: IntArray? = null

    constructor(firstIndex: Int, stripLengths: IntArray) {
        this.firstIndex = firstIndex
        this.stripLengths = stripLengths.copyOf()
        this.explicitIndices = null
    }

    constructor(indices: IntArray, stripLengths: IntArray) {
        this.firstIndex = 0
        this.stripLengths = stripLengths.copyOf()
        this.explicitIndices = indices.copyOf()
    }

    override fun getStripLengths(): IntArray = stripLengths.copyOf()

    override fun getRawIndices(): IntArray {
        explicitIndices?.let { return it.copyOf() }
        val total = stripLengths.sum()
        return IntArray(total) { firstIndex + it }
    }

    override fun getTriangleIndices(): IntArray {
        cachedTriangles?.let { return it }
        val tris = ArrayList<Int>(stripLengths.sum() * 3)
        var cursor = 0
        for (stripLen in stripLengths) {
            if (stripLen < 3) {
                cursor += stripLen
                continue
            }
            for (k in 0 until stripLen - 2) {
                val i0 = idxAt(cursor + k)
                val i1 = idxAt(cursor + k + 1)
                val i2 = idxAt(cursor + k + 2)
                if (i0 != i1 && i1 != i2 && i0 != i2) {
                    if ((k and 1) == 0) {
                        tris.add(i0); tris.add(i1); tris.add(i2)
                    } else {
                        tris.add(i0); tris.add(i2); tris.add(i1)
                    }
                }
            }
            cursor += stripLen
        }
        return tris.toIntArray().also { cachedTriangles = it }
    }

    private fun idxAt(pos: Int): Int =
        if (explicitIndices != null) explicitIndices.getOrElse(pos) { 0 } else firstIndex + pos
}

open class M3gMesh(
    val vertexBuffer: M3gVertexBuffer,
    val submeshes: Array<M3gIndexBuffer?>,
    val appearances: Array<M3gAppearance?>
) : M3gNode() {
    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        out.add(vertexBuffer)
        submeshes.forEach { it?.let { sm -> out.add(sm) } }
        appearances.forEach { it?.let { ap -> out.add(ap) } }
    }

    override fun animateChildren(time: Int): Int {
        var minVal = super.animateChildren(time)
        minVal = minOf(minVal, vertexBuffer.animate(time))
        appearances.forEach { it?.let { ap -> minVal = minOf(minVal, ap.animate(time)) } }
        return minVal
    }
}

class M3gSkinnedMesh(
    vertexBuffer: M3gVertexBuffer,
    submeshes: Array<M3gIndexBuffer?>,
    appearances: Array<M3gAppearance?>,
    val skeleton: M3gGroup
) : M3gMesh(vertexBuffer, submeshes, appearances) {
    data class BoneWeight(val bone: M3gNode, val weight: Int, val firstVertex: Int, val numVertices: Int)
    val boneWeights = mutableListOf<BoneWeight>()

    init {
        skeleton.parent = this
    }

    fun addTransform(bone: M3gNode, weight: Int, firstVertex: Int, numVertices: Int) {
        if (weight > 0 && numVertices > 0) {
            boneWeights.add(BoneWeight(bone, weight, firstVertex, numVertices))
        }
    }

    override fun animateChildren(time: Int): Int {
        return minOf(super.animateChildren(time), skeleton.animate(time))
    }

    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        out.add(skeleton)
    }
}

class M3gSprite3D(
    val scaled: Boolean,
    var image: M3gImage2D,
    var appearance: M3gAppearance?
) : M3gNode() {
    var cropX: Int = 0
    var cropY: Int = 0
    var cropWidth: Int = image.width
    var cropHeight: Int = image.height

    override fun getReferences(out: MutableList<M3gObject3D>) {
        super.getReferences(out)
        out.add(image)
        appearance?.let { out.add(it) }
    }
}

data class M3gRayIntersection(
    var intersected: M3gNode? = null,
    var distance: Float = 0f,
    var submeshIndex: Int = 0,
    var textureS: Float = 0f,
    var textureT: Float = 0f,
    var normalX: Float = 0f,
    var normalY: Float = 1f,
    var normalZ: Float = 0f
)

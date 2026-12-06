package com.example.j2me.m3g

import android.graphics.BitmapFactory
import com.example.j2me.midp.MidpImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.InflaterInputStream

/**
 * Real JSR-184 M3G binary container & section parser (v1.0 specification),
 * supporting compressed/uncompressed sections, external references, and image decoding.
 */
object M3gLoader {

    private val M3G_MAGIC = byteArrayOf(
        0xAB.toByte(), 0x4A, 0x53, 0x52, 0x31, 0x38, 0x34, 0xBB.toByte(),
        0x0D, 0x0A, 0x1A, 0x0A
    )

    fun load(
        data: ByteArray,
        offset: Int = 0,
        resourceResolver: (String) -> ByteArray? = { null },
        basePath: String = ""
    ): List<M3gObject3D> {
        if (offset < 0 || offset >= data.size) return emptyList()
        val slice = if (offset == 0) data else data.copyOfRange(offset, data.size)

        if (!hasMagic(slice)) {
            // M3G spec also permits Loader.load on PNG / JPEG images
            val bmp = BitmapFactory.decodeByteArray(slice, 0, slice.size)
            if (bmp != null) {
                return listOf(M3gImage2D(M3gConstants.RGBA, MidpImage(bmp, false)))
            }
            return emptyList()
        }

        val reader = LittleEndianReader(slice, 12)
        val objectTable = ArrayList<M3gObject3D?>(64)
        // Binary M3G references are 1-based; index 0 is null
        objectTable.add(null)
        val rootObjects = mutableListOf<M3gObject3D>()
        val referenced = HashSet<M3gObject3D>()

        while (reader.remaining >= 9) {
            val compression = reader.readU8()
            val totalSectionLength = reader.readU32().toInt()
            val uncompressedLength = reader.readU32().toInt()
            val payloadLen = (totalSectionLength - 13).coerceIn(0, reader.remaining)
            val sectionRaw = reader.readBytes(payloadLen)
            if (reader.remaining >= 4) reader.readU32() // Adler-32 checksum

            val uncompressed = when (compression) {
                0 -> sectionRaw
                1 -> inflateBytes(sectionRaw, uncompressedLength)
                else -> sectionRaw
            }
            val secReader = LittleEndianReader(uncompressed, 0)
            while (secReader.remaining >= 5) {
                val objectType = secReader.readU8()
                val objLen = secReader.readU32().toInt().coerceIn(0, secReader.remaining)
                val objBytes = secReader.readBytes(objLen)
                val r = LittleEndianReader(objBytes, 0)
                val parsed = parseObject(objectType, r, objectTable, referenced, resourceResolver, basePath)
                if (objectType != 0 && parsed != null) {
                    objectTable.add(parsed)
                    if (parsed is M3gWorld || parsed is M3gGroup || parsed is M3gMesh || parsed is M3gImage2D) {
                        rootObjects.add(parsed)
                    }
                } else if (objectType != 0) {
                    objectTable.add(null)
                }
            }
        }

        val topLevel = rootObjects.filter { it !in referenced }
        return if (topLevel.isNotEmpty()) topLevel else objectTable.filterNotNull()
    }

    private fun hasMagic(bytes: ByteArray): Boolean {
        if (bytes.size < M3G_MAGIC.size) return false
        for (i in M3G_MAGIC.indices) {
            if (bytes[i] != M3G_MAGIC[i]) return false
        }
        return true
    }

    private fun inflateBytes(compressed: ByteArray, expectedLen: Int): ByteArray {
        return runCatching {
            InflaterInputStream(ByteArrayInputStream(compressed)).use { iis ->
                val out = ByteArrayOutputStream(expectedLen.coerceAtLeast(256))
                val buf = ByteArray(4096)
                while (true) {
                    val n = iis.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        }.getOrDefault(compressed)
    }

    private fun <T : M3gObject3D> ref(table: List<M3gObject3D?>, idx: Int, referenced: MutableSet<M3gObject3D>): T? {
        if (idx <= 0 || idx >= table.size) return null
        val obj = table[idx] ?: return null
        referenced.add(obj)
        @Suppress("UNCHECKED_CAST")
        return obj as? T
    }

    private fun readObject3DCommon(r: LittleEndianReader, obj: M3gObject3D, table: List<M3gObject3D?>, referenced: MutableSet<M3gObject3D>) {
        if (r.remaining < 4) return
        obj.userId = r.readU32().toInt()
        if (r.remaining < 4) return
        val animCount = r.readU32().toInt().coerceIn(0, 1024)
        repeat(animCount) {
            val idx = r.readU32().toInt()
            ref<M3gAnimationTrack>(table, idx, referenced)?.let { obj.animationTracks.add(it) }
        }
        if (r.remaining < 4) return
        val paramCount = r.readU32().toInt().coerceIn(0, 1024)
        repeat(paramCount) {
            r.readU32()
            val len = r.readU32().toInt().coerceIn(0, r.remaining)
            r.skip(len)
        }
    }

    private fun readTransformableCommon(r: LittleEndianReader, obj: M3gTransformable, table: List<M3gObject3D?>, referenced: MutableSet<M3gObject3D>) {
        readObject3DCommon(r, obj, table, referenced)
        if (r.remaining < 1) return
        val hasComponentTransform = r.readBoolean()
        if (hasComponentTransform && r.remaining >= 40) {
            obj.tx = r.readFloat(); obj.ty = r.readFloat(); obj.tz = r.readFloat()
            obj.sx = r.readFloat(); obj.sy = r.readFloat(); obj.sz = r.readFloat()
            val angleDeg = r.readFloat()
            val ax = r.readFloat(); val ay = r.readFloat(); val az = r.readFloat()
            obj.setOrientation(angleDeg, ax, ay, az)
        }
        if (r.remaining < 1) return
        val hasGeneral = r.readBoolean()
        if (hasGeneral && r.remaining >= 64) {
            val m = FloatArray(16) { r.readFloat() }
            obj.genericTransform.set(m)
        }
    }

    private fun readNodeCommon(r: LittleEndianReader, obj: M3gNode, table: List<M3gObject3D?>, referenced: MutableSet<M3gObject3D>) {
        readTransformableCommon(r, obj, table, referenced)
        if (r.remaining < 7) return
        obj.renderingEnable = r.readBoolean()
        obj.pickingEnable = r.readBoolean()
        obj.alphaFactor = (r.readU8() / 255f).coerceIn(0f, 1f)
        obj.scope = r.readS32()
        if (r.remaining >= 1) {
            val hasAlign = r.readBoolean()
            if (hasAlign && r.remaining >= 10) {
                r.readU8(); r.readU8()
                r.readU32(); r.readU32()
            }
        }
    }

    private fun parseObject(
        type: Int,
        r: LittleEndianReader,
        table: List<M3gObject3D?>,
        referenced: MutableSet<M3gObject3D>,
        resourceResolver: (String) -> ByteArray?,
        basePath: String
    ): M3gObject3D? = runCatching {
        when (type) {
            0 -> null // Header
            1 -> M3gAnimationController().also { c ->
                readObject3DCommon(r, c, table, referenced)
                c.speed = r.readFloat()
                c.weight = r.readFloat()
                c.activeIntervalStart = r.readS32()
                c.activeIntervalEnd = r.readS32()
                c.refSeqTime = r.readFloat()
                c.refWorldTime = r.readS32()
            }
            2 -> {
                val base = object : M3gObject3D() {}
                readObject3DCommon(r, base, table, referenced)
                val seq = ref<M3gKeyframeSequence>(table, r.readU32().toInt(), referenced)
                    ?: M3gKeyframeSequence(1, 3, M3gConstants.KF_LINEAR)
                val ctrl = ref<M3gAnimationController>(table, r.readU32().toInt(), referenced)
                val prop = r.readU32().toInt()
                M3gAnimationTrack(seq, prop).also { t ->
                    t.userId = base.userId
                    t.animationTracks.addAll(base.animationTracks)
                    t.controller = ctrl
                }
            }
            3 -> M3gAppearance().also { ap ->
                readObject3DCommon(r, ap, table, referenced)
                ap.layer = r.readS8()
                ap.compositingMode = ref(table, r.readU32().toInt(), referenced)
                ap.fog = ref(table, r.readU32().toInt(), referenced)
                ap.polygonMode = ref(table, r.readU32().toInt(), referenced)
                ap.material = ref(table, r.readU32().toInt(), referenced)
                val texCount = r.readU32().toInt().coerceIn(0, 4)
                for (i in 0 until texCount) {
                    ap.textures[i] = ref(table, r.readU32().toInt(), referenced)
                }
            }
            4 -> M3gBackground().also { bg ->
                readObject3DCommon(r, bg, table, referenced)
                bg.color = r.readARGB()
                bg.image = ref(table, r.readU32().toInt(), referenced)
                bg.imageModeX = r.readU8()
                bg.imageModeY = r.readU8()
                bg.cropX = r.readS32()
                bg.cropY = r.readS32()
                bg.cropWidth = r.readS32()
                bg.cropHeight = r.readS32()
                bg.depthClearEnable = r.readBoolean()
                bg.colorClearEnable = r.readBoolean()
            }
            5 -> M3gCamera().also { cam ->
                readNodeCommon(r, cam, table, referenced)
                val pType = r.readU8()
                when (pType) {
                    M3gConstants.CAM_GENERIC -> {
                        val m = FloatArray(16) { r.readFloat() }
                        cam.setGeneric(M3gTransform().apply { set(m) })
                    }
                    M3gConstants.CAM_PARALLEL -> {
                        val fovy = r.readFloat()
                        val aspect = r.readFloat()
                        val near = r.readFloat()
                        val far = r.readFloat()
                        cam.setParallel(fovy, aspect, near, far)
                    }
                    else -> {
                        val fovy = r.readFloat()
                        val aspect = r.readFloat()
                        val near = r.readFloat()
                        val far = r.readFloat()
                        cam.setPerspective(fovy, aspect, near, far)
                    }
                }
            }
            6 -> M3gCompositingMode().also { cm ->
                readObject3DCommon(r, cm, table, referenced)
                cm.depthTestEnable = r.readBoolean()
                cm.depthWriteEnable = r.readBoolean()
                cm.colorWriteEnable = r.readBoolean()
                cm.alphaWriteEnable = r.readBoolean()
                cm.blending = r.readU8()
                cm.alphaThreshold = (r.readU8() / 255f).coerceIn(0f, 1f)
                cm.depthOffsetFactor = r.readFloat()
                cm.depthOffsetUnits = r.readFloat()
            }
            7 -> M3gFog().also { f ->
                readObject3DCommon(r, f, table, referenced)
                f.color = r.readRGB()
                f.mode = r.readU8()
                if (f.mode == M3gConstants.FOG_EXPONENTIAL) {
                    f.density = r.readFloat()
                } else {
                    f.nearDistance = r.readFloat()
                    f.farDistance = r.readFloat()
                }
            }
            8 -> M3gPolygonMode().also { pm ->
                readObject3DCommon(r, pm, table, referenced)
                pm.culling = r.readU8()
                pm.shading = r.readU8()
                pm.winding = r.readU8()
                pm.twoSidedLighting = r.readBoolean()
                pm.localCameraLighting = r.readBoolean()
                pm.perspectiveCorrection = r.readBoolean()
            }
            9 -> M3gGroup().also { grp ->
                readNodeCommon(r, grp, table, referenced)
                val count = r.readU32().toInt().coerceIn(0, 4096)
                repeat(count) {
                    ref<M3gNode>(table, r.readU32().toInt(), referenced)?.let { grp.addChild(it) }
                }
            }
            10 -> {
                val base = object : M3gObject3D() {}
                readObject3DCommon(r, base, table, referenced)
                val fmt = r.readU8()
                val isMut = r.readBoolean()
                val w = r.readU32().toInt().coerceAtLeast(1)
                val h = r.readU32().toInt().coerceAtLeast(1)
                val img = if (!isMut && r.remaining >= 8) {
                    val palLen = r.readU32().toInt().coerceIn(0, r.remaining)
                    val pal = if (palLen > 0) r.readBytes(palLen) else null
                    val pixLen = r.readU32().toInt().coerceIn(0, r.remaining)
                    val pix = r.readBytes(pixLen)
                    M3gImage2D(fmt, w, h, pix, pal)
                } else {
                    M3gImage2D(fmt, w, h)
                }
                img.userId = base.userId
                img.animationTracks.addAll(base.animationTracks)
                img
            }
            11 -> {
                val base = object : M3gObject3D() {}
                readObject3DCommon(r, base, table, referenced)
                val encoding = r.readU8()
                val startIdx: Int
                val explicit: IntArray?
                when (encoding) {
                    0 -> { startIdx = r.readU32().toInt(); explicit = null }
                    1 -> { startIdx = r.readU8(); explicit = null }
                    2 -> { startIdx = r.readU16(); explicit = null }
                    128 -> {
                        startIdx = 0
                        val n = r.readU32().toInt().coerceIn(0, 65536)
                        explicit = IntArray(n) { r.readU32().toInt() }
                    }
                    129 -> {
                        startIdx = 0
                        val n = r.readU32().toInt().coerceIn(0, 65536)
                        explicit = IntArray(n) { r.readU8() }
                    }
                    else -> {
                        startIdx = 0
                        val n = r.readU32().toInt().coerceIn(0, 65536)
                        explicit = IntArray(n) { r.readU16() }
                    }
                }
                val stripCount = r.readU32().toInt().coerceIn(0, 65536)
                val strips = IntArray(stripCount) { r.readU32().toInt() }
                val tsa = if (explicit != null) M3gTriangleStripArray(explicit, strips) else M3gTriangleStripArray(startIdx, strips)
                tsa.userId = base.userId
                tsa.animationTracks.addAll(base.animationTracks)
                tsa
            }
            12 -> M3gLight().also { l ->
                readNodeCommon(r, l, table, referenced)
                l.constantAttenuation = r.readFloat()
                l.linearAttenuation = r.readFloat()
                l.quadraticAttenuation = r.readFloat()
                l.color = r.readRGB()
                l.mode = r.readU8()
                l.intensity = r.readFloat()
                l.spotAngle = r.readFloat()
                l.spotExponent = r.readFloat()
            }
            13 -> M3gMaterial().also { m ->
                readObject3DCommon(r, m, table, referenced)
                m.ambientColor = r.readRGB()
                m.diffuseColor = r.readARGB()
                m.emissiveColor = r.readRGB()
                m.specularColor = r.readRGB()
                m.shininess = r.readFloat()
                m.vertexColorTracking = r.readBoolean()
            }
            14, 15, 16 -> {
                val baseNode = object : M3gNode() {}
                readNodeCommon(r, baseNode, table, referenced)
                val vb = ref<M3gVertexBuffer>(table, r.readU32().toInt(), referenced) ?: M3gVertexBuffer()
                val subCount = r.readU32().toInt().coerceIn(0, 64)
                val subs = arrayOfNulls<M3gIndexBuffer>(subCount)
                val apps = arrayOfNulls<M3gAppearance>(subCount)
                for (i in 0 until subCount) {
                    subs[i] = ref(table, r.readU32().toInt(), referenced)
                    apps[i] = ref(table, r.readU32().toInt(), referenced)
                }
                val mesh: M3gMesh = if (type == 16 && r.remaining >= 8) {
                    val skel = ref<M3gGroup>(table, r.readU32().toInt(), referenced) ?: M3gGroup()
                    val sm = M3gSkinnedMesh(vb, subs, apps, skel)
                    val boneCount = r.readU32().toInt().coerceIn(0, 512)
                    repeat(boneCount) {
                        val bone = ref<M3gNode>(table, r.readU32().toInt(), referenced)
                        val firstV = r.readU32().toInt()
                        val numV = r.readU32().toInt()
                        val weight = r.readS32()
                        if (bone != null) sm.addTransform(bone, weight, firstV, numV)
                    }
                    sm
                } else {
                    M3gMesh(vb, subs, apps)
                }
                copyNodeState(baseNode, mesh)
                mesh
            }
            17 -> {
                val baseT = object : M3gTransformable() {}
                readTransformableCommon(r, baseT, table, referenced)
                val img = ref<M3gImage2D>(table, r.readU32().toInt(), referenced) ?: M3gImage2D(M3gConstants.RGBA, 1, 1)
                M3gTexture2D(img).also { tex ->
                    tex.userId = baseT.userId
                    tex.animationTracks.addAll(baseT.animationTracks)
                    tex.tx = baseT.tx; tex.ty = baseT.ty; tex.tz = baseT.tz
                    tex.sx = baseT.sx; tex.sy = baseT.sy; tex.sz = baseT.sz
                    tex.qx = baseT.qx; tex.qy = baseT.qy; tex.qz = baseT.qz; tex.qw = baseT.qw
                    tex.genericTransform.set(baseT.genericTransform)
                    tex.blendColor = r.readRGB()
                    tex.blending = r.readU8()
                    tex.wrappingS = r.readU8()
                    tex.wrappingT = r.readU8()
                    tex.levelFilter = r.readU8()
                    tex.imageFilter = r.readU8()
                }
            }
            18 -> {
                val baseNode = object : M3gNode() {}
                readNodeCommon(r, baseNode, table, referenced)
                val img = ref<M3gImage2D>(table, r.readU32().toInt(), referenced) ?: M3gImage2D(M3gConstants.RGBA, 1, 1)
                val ap = ref<M3gAppearance>(table, r.readU32().toInt(), referenced)
                val scaled = r.readBoolean()
                val sp = M3gSprite3D(scaled, img, ap)
                copyNodeState(baseNode, sp)
                sp.cropX = r.readS32()
                sp.cropY = r.readS32()
                sp.cropWidth = r.readS32()
                sp.cropHeight = r.readS32()
                sp
            }
            19 -> {
                val base = object : M3gObject3D() {}
                readObject3DCommon(r, base, table, referenced)
                val interp = r.readU8()
                val rep = r.readU8()
                val encoding = r.readU8()
                val duration = r.readU32().toInt()
                val vFirst = r.readU32().toInt()
                val vLast = r.readU32().toInt()
                val comps = r.readU32().toInt().coerceIn(1, 16)
                val kfCount = r.readU32().toInt().coerceIn(1, 4096)
                val seq = M3gKeyframeSequence(kfCount, comps, interp).also {
                    it.userId = base.userId
                    it.repeatMode = rep
                    it.duration = duration
                    it.validRangeFirst = vFirst
                    it.validRangeLast = vLast
                }
                val bias = FloatArray(comps)
                val scale = FloatArray(comps) { 1f }
                if (encoding != 0 && r.remaining >= comps * 8) {
                    for (c in 0 until comps) bias[c] = r.readFloat()
                    for (c in 0 until comps) scale[c] = r.readFloat()
                }
                for (i in 0 until kfCount) {
                    val t = r.readS32()
                    val v = FloatArray(comps)
                    for (c in 0 until comps) {
                        v[c] = when (encoding) {
                            1 -> bias[c] + (r.readU8() / 255f) * scale[c]
                            2 -> bias[c] + (r.readU16() / 65535f) * scale[c]
                            else -> r.readFloat()
                        }
                    }
                    seq.setKeyframe(i, t, v)
                }
                seq
            }
            20 -> {
                val base = object : M3gObject3D() {}
                readObject3DCommon(r, base, table, referenced)
                val compSize = r.readU8().coerceIn(1, 2)
                val comps = r.readU8().coerceIn(1, 4)
                val encoding = r.readU8()
                val vCount = r.readU16().coerceIn(1, 65535)
                val va = M3gVertexArray(vCount, comps, compSize).also {
                    it.userId = base.userId
                    it.animationTracks.addAll(base.animationTracks)
                }
                val rawCount = vCount * comps
                if (compSize == 1 && va.byteData != null) {
                    var acc = 0
                    for (i in 0 until rawCount) {
                        val v = r.readS8()
                        acc = if (encoding == 1) acc + v else v
                        va.byteData[i] = acc.toByte()
                    }
                } else if (va.shortData != null) {
                    var acc = 0
                    for (i in 0 until rawCount) {
                        val v = r.readS16()
                        acc = if (encoding == 1) acc + v else v
                        va.shortData[i] = acc.toShort()
                    }
                }
                va
            }
            21 -> M3gVertexBuffer().also { vb ->
                readObject3DCommon(r, vb, table, referenced)
                vb.defaultColor = r.readARGB()
                vb.positions = ref(table, r.readU32().toInt(), referenced)
                vb.positionBias[0] = r.readFloat()
                vb.positionBias[1] = r.readFloat()
                vb.positionBias[2] = r.readFloat()
                vb.positionScale = r.readFloat()
                vb.normals = ref(table, r.readU32().toInt(), referenced)
                vb.colors = ref(table, r.readU32().toInt(), referenced)
                val tcCount = r.readU32().toInt().coerceIn(0, 4)
                for (i in 0 until tcCount) {
                    vb.texCoords[i] = ref(table, r.readU32().toInt(), referenced)
                    vb.texCoordBiases[i][0] = r.readFloat()
                    vb.texCoordBiases[i][1] = r.readFloat()
                    vb.texCoordBiases[i][2] = r.readFloat()
                    vb.texCoordScales[i] = r.readFloat()
                }
            }
            22 -> M3gWorld().also { w ->
                readNodeCommon(r, w, table, referenced)
                val count = r.readU32().toInt().coerceIn(0, 4096)
                repeat(count) {
                    ref<M3gNode>(table, r.readU32().toInt(), referenced)?.let { w.addChild(it) }
                }
                w.activeCamera = ref(table, r.readU32().toInt(), referenced)
                w.background = ref(table, r.readU32().toInt(), referenced)
            }
            255 -> {
                val uri = r.readUtf8ZeroTerminated()
                val resolvedPath = resolveRelativePath(basePath, uri)
                val extBytes = resourceResolver(resolvedPath) ?: resourceResolver(uri)
                extBytes?.let { load(it, 0, resourceResolver, resolvedPath).firstOrNull() }
            }
            else -> null
        }
    }.getOrNull()

    private fun copyNodeState(src: M3gNode, dst: M3gNode) {
        dst.userId = src.userId
        dst.animationTracks.addAll(src.animationTracks)
        dst.tx = src.tx; dst.ty = src.ty; dst.tz = src.tz
        dst.sx = src.sx; dst.sy = src.sy; dst.sz = src.sz
        dst.qx = src.qx; dst.qy = src.qy; dst.qz = src.qz; dst.qw = src.qw
        dst.genericTransform.set(src.genericTransform)
        dst.renderingEnable = src.renderingEnable
        dst.pickingEnable = src.pickingEnable
        dst.alphaFactor = src.alphaFactor
        dst.scope = src.scope
    }

    private fun resolveRelativePath(basePath: String, rel: String): String {
        if (rel.startsWith("/") || basePath.isBlank()) return rel
        val dir = basePath.substringBeforeLast('/', "")
        return if (dir.isBlank()) rel else "$dir/$rel"
    }

    private class LittleEndianReader(private val buf: ByteArray, initialPos: Int) {
        private var pos = initialPos
        private val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        val remaining: Int get() = (buf.size - pos).coerceAtLeast(0)

        fun skip(n: Int) {
            pos = (pos + n).coerceAtMost(buf.size)
        }

        fun readU8(): Int {
            if (pos >= buf.size) throw EOFException()
            return buf[pos++].toInt() and 0xFF
        }

        fun readS8(): Int {
            if (pos >= buf.size) throw EOFException()
            return buf[pos++].toInt()
        }

        fun readBoolean(): Boolean = readU8() != 0

        fun readU16(): Int {
            if (pos + 2 > buf.size) throw EOFException()
            val v = bb.getShort(pos).toInt() and 0xFFFF
            pos += 2
            return v
        }

        fun readS16(): Int {
            if (pos + 2 > buf.size) throw EOFException()
            val v = bb.getShort(pos).toInt()
            pos += 2
            return v
        }

        fun readS32(): Int {
            if (pos + 4 > buf.size) throw EOFException()
            val v = bb.getInt(pos)
            pos += 4
            return v
        }

        fun readU32(): Long = readS32().toLong() and 0xFFFFFFFFL

        fun readFloat(): Float {
            if (pos + 4 > buf.size) throw EOFException()
            val v = bb.getFloat(pos)
            pos += 4
            return v
        }

        fun readRGB(): Int {
            val r = readU8()
            val g = readU8()
            val b = readU8()
            return (r shl 16) or (g shl 8) or b
        }

        fun readARGB(): Int {
            val r = readU8()
            val g = readU8()
            val b = readU8()
            val a = readU8()
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        fun readBytes(n: Int): ByteArray {
            val count = n.coerceIn(0, remaining)
            val out = buf.copyOfRange(pos, pos + count)
            pos += count
            return out
        }

        fun readUtf8ZeroTerminated(): String {
            val start = pos
            while (pos < buf.size && buf[pos].toInt() != 0) pos++
            val s = String(buf, start, pos - start, Charsets.UTF_8)
            if (pos < buf.size) pos++
            return s
        }
    }
}

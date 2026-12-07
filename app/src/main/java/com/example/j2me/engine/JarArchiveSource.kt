package com.example.j2me.engine

import com.example.j2me.parser.J2meManifestInfo
import com.example.j2me.parser.JarCompatibilityReport
import com.example.j2me.parser.JarPackageParser
import com.example.j2me.vm.ClassFile
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Lazy on-disk ZIP/JAR reader backed by [ZipFile] with bounded LRU caches for .class bytecode
 * and resource blobs. Prevents loading full 5-20MB archives and all unpacked entries into RAM at once.
 */
class JarArchiveSource private constructor(
    private val zipFile: ZipFile,
    private val tempFileToDelete: File?,
    val manifest: J2meManifestInfo,
    val compatibility: JarCompatibilityReport,
    val classEntries: Map<String, ZipEntry>,
    val resourceEntries: Map<String, ZipEntry>,
    val resourceEntriesLower: Map<String, ZipEntry>,
    val iconBytes: ByteArray?,
    val fileSizeBytes: Long
) : Closeable {

    val classCount: Int get() = classEntries.size
    val resourceCount: Int get() = resourceEntries.size
    val classNames: Set<String> get() = classEntries.keys

    private val lock = Any()
    private var classCacheBytes = 0L
    private var resourceCacheBytes = 0L
    @Volatile
    private var isClosed = false

    private val classCache = object : LinkedHashMap<String, ByteArray>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean {
            if (eldest != null && (size > MAX_CACHED_CLASSES || classCacheBytes > MAX_CLASS_CACHE_BYTES)) {
                classCacheBytes -= eldest.value.size
                return true
            }
            return false
        }
    }

    private val resourceCache = object : LinkedHashMap<String, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean {
            if (eldest != null && (size > MAX_CACHED_RESOURCES || resourceCacheBytes > MAX_RESOURCE_CACHE_BYTES)) {
                resourceCacheBytes -= eldest.value.size
                return true
            }
            return false
        }
    }

    fun readClassBytes(internalName: String): ByteArray? {
        if (isClosed) return null
        val entry = classEntries[internalName] ?: return null
        synchronized(lock) {
            if (isClosed) return null
            classCache[internalName]?.let { return it }
            val bytes = readEntrySafe(zipFile, entry) ?: return null
            if (bytes.size <= MAX_CACHEABLE_BLOB_BYTES) {
                classCache[internalName] = bytes
                classCacheBytes += bytes.size
            }
            return bytes
        }
    }

    fun readResourceBytes(rawPath: String): ByteArray? {
        if (isClosed) return null
        val clean = rawPath.replace('\\', '/').trimStart('/')
        val entry = resourceEntries[clean] ?: resourceEntriesLower[clean.lowercase()] ?: return null
        val cacheKey = entry.name
        synchronized(lock) {
            if (isClosed) return null
            resourceCache[cacheKey]?.let { return it }
            val bytes = readEntrySafe(zipFile, entry) ?: return null
            if (bytes.size <= MAX_CACHEABLE_BLOB_BYTES) {
                resourceCache[cacheKey] = bytes
                resourceCacheBytes += bytes.size
            }
            return bytes
        }
    }

    override fun close() {
        synchronized(lock) {
            if (isClosed) return
            isClosed = true
            classCache.clear()
            resourceCache.clear()
            classCacheBytes = 0L
            resourceCacheBytes = 0L
            runCatching { zipFile.close() }
            tempFileToDelete?.let { runCatching { it.delete() } }
        }
    }

    companion object {
        private const val MAX_ENTRY_BYTES = 16 * 1024 * 1024
        private const val MAX_CACHED_CLASSES = 256
        private const val MAX_CLASS_CACHE_BYTES = 6 * 1024 * 1024L
        private const val MAX_CACHED_RESOURCES = 64
        private const val MAX_RESOURCE_CACHE_BYTES = 6 * 1024 * 1024L
        private const val MAX_CACHEABLE_BLOB_BYTES = 2 * 1024 * 1024

        fun open(
            jarFile: File,
            gameId: String,
            jadAttributes: Map<String, String> = emptyMap(),
            jarIndexCache: JarIndexCache,
            workCacheDir: File,
            fastLaunch: Boolean = true,
            fallbackName: String = "Java Game"
        ): JarArchiveSource {
            require(jarFile.exists() && jarFile.length() >= 4L) { "Invalid JAR file: missing or empty" }
            val originalSize = jarFile.length()
            val (activeZip, tempFile) = openZipWithSfxAndUnwrap(jarFile, workCacheDir, depth = 0)
            return try {
                buildFromZip(
                    zipFile = activeZip,
                    tempFile = tempFile,
                    originalFileSize = originalSize,
                    gameId = gameId,
                    jadAttributes = jadAttributes,
                    jarIndexCache = jarIndexCache,
                    fastLaunch = fastLaunch,
                    fallbackName = fallbackName
                )
            } catch (t: Throwable) {
                runCatching { activeZip.close() }
                tempFile?.let { runCatching { it.delete() } }
                throw t
            }
        }

        private fun openZipWithSfxAndUnwrap(
            file: File,
            workCacheDir: File,
            depth: Int
        ): Pair<ZipFile, File?> {
            var directTemp: File? = null
            val headerOffset = findZipHeaderOffsetInFile(file)
            val targetFile = if (headerOffset == 0L) {
                file
            } else {
                require(headerOffset > 0L) { "Invalid JAR file: missing ZIP signature (PK)" }
                workCacheDir.mkdirs()
                val sliced = File.createTempFile("sfx_slice_", ".jar", workCacheDir)
                file.inputStream().use { input ->
                    skipFully(input, headerOffset)
                    FileOutputStream(sliced).use { out ->
                        input.copyTo(out, 16 * 1024)
                    }
                }
                directTemp = sliced
                sliced
            }

            val zf = ZipFile(targetFile)
            var hasClasses = false
            var innerJarEntry: ZipEntry? = null
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (!e.isDirectory) {
                    val norm = e.name.replace('\\', '/').trimStart('/')
                    if (!norm.contains("..")) {
                        if (norm.endsWith(".class", ignoreCase = true)) {
                            hasClasses = true
                            break
                        } else if (innerJarEntry == null && norm.endsWith(".jar", ignoreCase = true)) {
                            innerJarEntry = e
                        }
                    }
                }
            }

            if (!hasClasses && innerJarEntry != null && depth < 2) {
                workCacheDir.mkdirs()
                val innerFile = File.createTempFile("inner_jar_", ".jar", workCacheDir)
                zf.getInputStream(innerJarEntry).use { input ->
                    FileOutputStream(innerFile).use { out ->
                        input.copyTo(out, 16 * 1024)
                    }
                }
                runCatching { zf.close() }
                directTemp?.let { runCatching { it.delete() } }
                val (unwrappedZip, nestedTemp) = openZipWithSfxAndUnwrap(innerFile, workCacheDir, depth + 1)
                if (nestedTemp != null) {
                    runCatching { innerFile.delete() }
                    return unwrappedZip to nestedTemp
                }
                return unwrappedZip to innerFile
            }

            return zf to directTemp
        }

        private fun buildFromZip(
            zipFile: ZipFile,
            tempFile: File?,
            originalFileSize: Long,
            gameId: String,
            jadAttributes: Map<String, String>,
            jarIndexCache: JarIndexCache,
            fastLaunch: Boolean,
            fallbackName: String
        ): JarArchiveSource {
            val classEntries = linkedMapOf<String, ZipEntry>()
            val resourceEntries = linkedMapOf<String, ZipEntry>()
            val resourceEntriesLower = linkedMapOf<String, ZipEntry>()
            var manifestEntry: ZipEntry? = null
            val innerJadEntries = mutableListOf<ZipEntry>()

            val allEntries = zipFile.entries()
            while (allEntries.hasMoreElements()) {
                val entry = allEntries.nextElement()
                if (entry.isDirectory) continue
                val normalized = entry.name.replace('\\', '/').trimStart('/')
                if (normalized.isEmpty() || normalized.contains("..")) continue
                when {
                    normalized.equals("META-INF/MANIFEST.MF", ignoreCase = true) -> {
                        manifestEntry = entry
                    }
                    normalized.endsWith(".class", ignoreCase = true) -> {
                        val dotIdx = normalized.lastIndexOf('.')
                        val internalName = if (dotIdx > 0) normalized.substring(0, dotIdx) else normalized
                        classEntries[internalName] = entry
                    }
                    else -> {
                        if (normalized.endsWith(".jad", ignoreCase = true)) {
                            innerJadEntries.add(entry)
                        }
                        resourceEntries[normalized] = entry
                        resourceEntriesLower.putIfAbsent(normalized.lowercase(), entry)
                    }
                }
            }

            require(classEntries.isNotEmpty()) { "JAR does not contain any valid Java .class bytecode files" }

            // Fast index hit: skip parsing all .class headers on repeat launches
            val cached = if (fastLaunch) jarIndexCache.readCachedMetadata(gameId, originalFileSize) else null
            if (cached != null && cached.manifest.mainClass != null) {
                DiagnosticsLogger.log("CACHE", "Streaming fast index hit for $gameId (${classEntries.size} classes)")
                val mergedRaw = cached.manifest.rawAttributes + jadAttributes
                val manifest = cached.manifest.copy(rawAttributes = mergedRaw)
                val iconBytes = manifest.iconPath?.trim()?.let { iconPath ->
                    val clean = iconPath.replace('\\', '/').trimStart('/')
                    (resourceEntries[clean] ?: resourceEntriesLower[clean.lowercase()])?.let { e ->
                        readEntrySafe(zipFile, e)
                    }
                }
                return JarArchiveSource(
                    zipFile = zipFile,
                    tempFileToDelete = tempFile,
                    manifest = manifest,
                    compatibility = cached.compatibility,
                    classEntries = classEntries,
                    resourceEntries = resourceEntries,
                    resourceEntriesLower = resourceEntriesLower,
                    iconBytes = iconBytes,
                    fileSizeBytes = originalFileSize
                )
            }

            // Cold metadata + class header scan (parses each .class header once without keeping bytes in RAM)
            val mergedAttrs = linkedMapOf<String, String>()
            if (manifestEntry != null) {
                readEntrySafe(zipFile, manifestEntry)?.let { raw ->
                    mergedAttrs.putAll(JarPackageParser.parseJadText(JarPackageParser.decodeManifestBytes(raw)))
                }
            }
            for (jadEntry in innerJadEntries) {
                readEntrySafe(zipFile, jadEntry)?.let { raw ->
                    mergedAttrs.putAll(JarPackageParser.parseJadText(JarPackageParser.decodeManifestBytes(raw)))
                }
            }
            mergedAttrs.putAll(jadAttributes)

            val classHeaders = LinkedHashMap<String, ClassHeaderSummary>(classEntries.size)
            val allRefs = linkedSetOf<String>()
            val validClassEntries = linkedMapOf<String, ZipEntry>()

            for ((internalName, entry) in classEntries) {
                val bytes = readEntrySafe(zipFile, entry) ?: continue
                if (bytes.size >= 4 &&
                    bytes[0] == 0xCA.toByte() &&
                    bytes[1] == 0xFE.toByte() &&
                    bytes[2] == 0xBA.toByte() &&
                    bytes[3] == 0xBE.toByte()
                ) {
                    validClassEntries[internalName] = entry
                    val cf = runCatching { ClassFile.parse(bytes) }.getOrNull()
                    if (cf != null) {
                        classHeaders[internalName] = ClassHeaderSummary(
                            superClass = cf.superClass,
                            hasStartApp = cf.findMethod("startApp", "()V") != null
                        )
                        allRefs.addAll(cf.referencedClasses)
                    }
                }
            }

            require(validClassEntries.isNotEmpty()) { "JAR does not contain any valid Java .class bytecode files" }

            val midletCandidates = mutableListOf<Triple<String?, String?, String?>>()
            for (i in 1..8) {
                val raw = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MIDlet-$i") ?: continue
                val parts = raw.split(",").map { it.trim() }
                midletCandidates.add(
                    Triple(
                        parts.getOrNull(0)?.takeIf { it.isNotEmpty() },
                        parts.getOrNull(1)?.takeIf { it.isNotEmpty() },
                        parts.getOrNull(2)?.takeIf { it.isNotEmpty() }?.replace('.', '/')
                    )
                )
            }
            val firstMidlet = midletCandidates.firstOrNull()

            val resolvedName = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MIDlet-Name")?.takeIf { it.isNotBlank() }
                ?: firstMidlet?.first
                ?: fallbackName
            val resolvedVersion = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MIDlet-Version")?.takeIf { it.isNotBlank() } ?: "1.0"
            val resolvedVendor = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MIDlet-Vendor")?.takeIf { it.isNotBlank() } ?: "Homebrew / J2ME"
            val resolvedProfile = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MicroEdition-Profile")?.takeIf { it.isNotBlank() } ?: "MIDP-2.0"
            val resolvedConfig = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MicroEdition-Configuration")?.takeIf { it.isNotBlank() } ?: "CLDC-1.1"
            val resolvedIcon = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MIDlet-Icon")?.takeIf { it.isNotBlank() } ?: firstMidlet?.second

            val resolvedMainClass = resolveMainClassFromHeaders(
                midletClasses = midletCandidates.mapNotNull { it.third },
                manifestMain = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "Main-Class")?.replace('.', '/'),
                validClassNames = validClassEntries.keys,
                headers = classHeaders
            )

            val (screenW, screenH) = JarPackageParser.detectScreenResolution(mergedAttrs)
            val iconBytes = resolvedIcon?.trim()?.let { iconPath ->
                val clean = iconPath.replace('\\', '/').trimStart('/')
                (resourceEntries[clean] ?: resourceEntriesLower[clean.lowercase()])?.let { e ->
                    readEntrySafe(zipFile, e)
                }
            }
            val jadUrl = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MIDlet-Jar-URL")?.takeIf { it.isNotBlank() }
            val dataSizeBytes = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MIDlet-Data-Size")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L

            val manifestInfo = J2meManifestInfo(
                name = resolvedName,
                version = resolvedVersion,
                vendor = resolvedVendor,
                mainClass = resolvedMainClass,
                iconPath = resolvedIcon,
                profile = resolvedProfile,
                configuration = resolvedConfig,
                screenWidth = screenW,
                screenHeight = screenH,
                description = JarPackageParser.findAttrIgnoreCase(mergedAttrs, "MIDlet-Description") ?: "",
                rawAttributes = mergedAttrs,
                jadUrl = jadUrl,
                dataSizeBytes = dataSizeBytes
            )

            val compat = JarPackageParser.analyzeCompatibilityFromRefs(
                refs = allRefs,
                mainClassExists = resolvedMainClass != null && validClassEntries.containsKey(resolvedMainClass),
                mainClass = resolvedMainClass,
                midpProfile = resolvedProfile,
                cldcConfig = resolvedConfig
            )

            if (gameId.isNotBlank()) {
                jarIndexCache.saveCachedMetadata(
                    CachedJarMetadata(
                        gameId = gameId,
                        jarSize = originalFileSize,
                        manifest = manifestInfo,
                        compatibility = compat,
                        classCount = validClassEntries.size,
                        resourceCount = resourceEntries.size
                    )
                )
            }

            return JarArchiveSource(
                zipFile = zipFile,
                tempFileToDelete = tempFile,
                manifest = manifestInfo,
                compatibility = compat,
                classEntries = validClassEntries,
                resourceEntries = resourceEntries,
                resourceEntriesLower = resourceEntriesLower,
                iconBytes = iconBytes,
                fileSizeBytes = originalFileSize
            )
        }

        private data class ClassHeaderSummary(
            val superClass: String?,
            val hasStartApp: Boolean
        )

        private fun resolveMainClassFromHeaders(
            midletClasses: List<String>,
            manifestMain: String?,
            validClassNames: Set<String>,
            headers: Map<String, ClassHeaderSummary>
        ): String? {
            for (candidate in midletClasses) {
                if (validClassNames.contains(candidate)) return candidate
            }
            if (manifestMain != null && validClassNames.contains(manifestMain)) return manifestMain

            fun inheritsFrom(startName: String, targetSuper: String): Boolean {
                var cur: String? = startName
                var hops = 0
                while (cur != null && hops++ < 16) {
                    val sup = headers[cur]?.superClass ?: return false
                    if (sup == targetSuper) return true
                    cur = sup
                }
                return false
            }

            for (name in headers.keys) {
                if (inheritsFrom(name, "javax/microedition/midlet/MIDlet")) return name
            }
            for ((name, h) in headers) {
                if (h.hasStartApp) return name
            }
            for (name in headers.keys) {
                if (inheritsFrom(name, "javax/microedition/lcdui/Canvas") ||
                    inheritsFrom(name, "javax/microedition/lcdui/game/GameCanvas") ||
                    inheritsFrom(name, "com/nokia/mid/ui/FullCanvas")
                ) {
                    return name
                }
            }
            return midletClasses.firstOrNull() ?: manifestMain ?: validClassNames.firstOrNull()
        }

        private fun findZipHeaderOffsetInFile(file: File): Long {
            val probe = ByteArray(4096)
            val read = file.inputStream().use { it.read(probe) }
            if (read < 4) return -1L
            for (i in 0..(read - 4)) {
                if (probe[i] == 0x50.toByte() &&
                    probe[i + 1] == 0x4B.toByte() &&
                    probe[i + 2] == 0x03.toByte() &&
                    probe[i + 3] == 0x04.toByte()
                ) {
                    return i.toLong()
                }
            }
            return -1L
        }

        private fun skipFully(input: InputStream, bytesToSkip: Long) {
            var remaining = bytesToSkip
            val buf = ByteArray(4096)
            while (remaining > 0L) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n <= 0) break
                remaining -= n
            }
        }

        private fun readEntrySafe(zipFile: ZipFile, entry: ZipEntry): ByteArray? = runCatching {
            val out = ByteArrayOutputStream(entry.size.toInt().coerceIn(256, 65536))
            val buf = ByteArray(8192)
            var total = 0
            zipFile.getInputStream(entry).use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    require(total <= MAX_ENTRY_BYTES) { "JAR entry exceeds maximum size" }
                    out.write(buf, 0, read)
                }
            }
            out.toByteArray()
        }.getOrNull()
    }
}

package com.example.j2me.parser

import com.example.j2me.dex.ClassMetadataScanner
import com.example.j2me.dex.ScannedClassMetadata
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

data class J2meManifestInfo(
    val name: String,
    val version: String,
    val vendor: String,
    val mainClass: String?,
    val iconPath: String?,
    val profile: String,
    val configuration: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val description: String,
    val rawAttributes: Map<String, String>,
    val jadUrl: String? = null,
    val dataSizeBytes: Long = 0L
)

enum class CompatibilityStatus(val ar: String, val en: String) {
    FULL("متوافق بالكامل", "FULL"),
    PARTIAL("متوافق جزئياً", "PARTIAL"),
    UNSUPPORTED("غير مدعوم", "UNSUPPORTED")
}

data class JarCompatibilityReport(
    val isSupported: Boolean,
    val status: CompatibilityStatus,
    val midpVersion: String,
    val cldcVersion: String,
    val supportsM3g: Boolean,
    val usesM3g: Boolean,
    val supportsAudio: Boolean,
    val usesAudio: Boolean,
    val supportsGameCanvas: Boolean,
    val usesGameCanvas: Boolean,
    val supportsRms: Boolean,
    val usesRms: Boolean,
    val supportsNetworking: Boolean,
    val usesNetworking: Boolean,
    val unsupportedApis: List<String>,
    val detectedApis: List<String>,
    val summaryAr: String,
    val summaryEn: String,
    val testedRuntimeVerified: Boolean = false,
    val warnings: List<String> = emptyList(),
    val usesMascot3d: Boolean = false
)

data class ParsedJarPackage(
    val manifest: J2meManifestInfo,
    val classes: Map<String, ByteArray>,
    val resources: Map<String, ByteArray>,
    val iconBytes: ByteArray?,
    val fileSizeBytes: Long,
    val classCount: Int,
    val resourceCount: Int,
    val compatibility: JarCompatibilityReport
)

object JarPackageParser {

    private const val MAX_ENTRY_BYTES = 16 * 1024 * 1024 // 16 MB safety guard per entry
    private const val MAX_TOTAL_BYTES = 64 * 1024 * 1024 // 64 MB unpacked limit

    fun parseJadText(jadContent: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var currentKey: String? = null
        val currentVal = StringBuilder()

        val cleaned = jadContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        val lines = cleaned.split("\n")
        for (line in lines) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && currentKey != null) {
                currentVal.append(line.substring(1))
            } else {
                if (currentKey != null) {
                    result[currentKey] = currentVal.toString().trim()
                }
                val colon = line.indexOf(':')
                if (colon > 0) {
                    currentKey = line.substring(0, colon).trim()
                    currentVal.clear()
                    currentVal.append(line.substring(colon + 1).trim())
                } else {
                    currentKey = null
                    currentVal.clear()
                }
            }
        }
        if (currentKey != null) {
            result[currentKey] = currentVal.toString().trim()
        }
        return result
    }

    internal fun decodeManifestBytes(data: ByteArray): String {
        val cleanBytes = if (data.size >= 3 &&
            data[0] == 0xEF.toByte() &&
            data[1] == 0xBB.toByte() &&
            data[2] == 0xBF.toByte()
        ) {
            data.copyOfRange(3, data.size)
        } else {
            data
        }
        val utf8 = cleanBytes.toString(Charsets.UTF_8)
        return if ('\uFFFD' in utf8) {
            String(cleanBytes, Charsets.ISO_8859_1)
        } else {
            utf8
        }
    }

    internal fun findAttrIgnoreCase(attrs: Map<String, String>, key: String): String? {
        attrs[key]?.let { return it }
        return attrs.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
    }

    fun parseJarBytes(
        jarBytes: ByteArray,
        jadAttributes: Map<String, String> = emptyMap(),
        fallbackName: String = "Java Game"
    ): ParsedJarPackage = parseJarBytesInternal(jarBytes, jadAttributes, fallbackName, wrapDepth = 0)

    private fun parseJarBytesInternal(
        jarBytes: ByteArray,
        jadAttributes: Map<String, String>,
        fallbackName: String,
        wrapDepth: Int
    ): ParsedJarPackage {
        require(jarBytes.size >= 4) { "Invalid JAR file: empty or too small" }

        // Locate ZIP local header PK\x03\x04 (handles occasional prepended SFX bytes)
        val zipOffset = findZipHeaderOffset(jarBytes)
        require(zipOffset >= 0) { "Invalid JAR file: missing ZIP signature (PK)" }

        val effectiveStream = if (zipOffset == 0) {
            ByteArrayInputStream(jarBytes)
        } else {
            ByteArrayInputStream(jarBytes, zipOffset, jarBytes.size - zipOffset)
        }

        val classes = linkedMapOf<String, ByteArray>()
        val resources = linkedMapOf<String, ByteArray>()
        var manifestText: String? = null
        var innerJarBytes: ByteArray? = null
        var innerJadAttrs: Map<String, String> = emptyMap()
        var totalUnpacked = 0L

        ZipInputStream(effectiveStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val rawName = entry.name
                // Guard against Zip Slip path traversal
                val normalized = rawName.replace('\\', '/').trimStart('/')
                if (!entry.isDirectory && !normalized.contains("..")) {
                    val data = readEntryBounded(zis)
                    totalUnpacked += data.size
                    require(totalUnpacked <= MAX_TOTAL_BYTES) {
                        "JAR archive exceeds maximum safe unpacked size"
                    }

                    when {
                        normalized.equals("META-INF/MANIFEST.MF", ignoreCase = true) -> {
                            manifestText = decodeManifestBytes(data)
                        }
                        normalized.endsWith(".class", ignoreCase = true) -> {
                            // Verify Java class magic 0xCAFEBABE
                            if (data.size >= 4 &&
                                data[0] == 0xCA.toByte() &&
                                data[1] == 0xFE.toByte() &&
                                data[2] == 0xBA.toByte() &&
                                data[3] == 0xBE.toByte()
                            ) {
                                val dotIdx = normalized.lastIndexOf('.')
                                val internalName = if (dotIdx > 0) normalized.substring(0, dotIdx) else normalized
                                classes[internalName] = data
                            }
                        }
                        else -> {
                            if (innerJarBytes == null && normalized.endsWith(".jar", ignoreCase = true)) {
                                innerJarBytes = data
                            } else if (innerJadAttrs.isEmpty() && normalized.endsWith(".jad", ignoreCase = true)) {
                                innerJadAttrs = parseJadText(decodeManifestBytes(data))
                            }
                            resources[normalized] = data
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        // Unwrap ZIP archives that contain an inner .jar bundle
        if (classes.isEmpty() && innerJarBytes != null && wrapDepth < 2) {
            val combinedJad = linkedMapOf<String, String>()
            combinedJad.putAll(innerJadAttrs)
            combinedJad.putAll(jadAttributes)
            return parseJarBytesInternal(innerJarBytes!!, combinedJad, fallbackName, wrapDepth + 1)
        }

        require(classes.isNotEmpty()) { "JAR does not contain any valid Java .class bytecode files" }

        val mergedAttrs = linkedMapOf<String, String>()
        if (manifestText != null) {
            mergedAttrs.putAll(parseJadText(manifestText!!))
        }
        mergedAttrs.putAll(jadAttributes)

        val midletCandidates = mutableListOf<Triple<String?, String?, String?>>()
        for (i in 1..8) {
            val raw = findAttrIgnoreCase(mergedAttrs, "MIDlet-$i") ?: continue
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

        val resolvedName = findAttrIgnoreCase(mergedAttrs, "MIDlet-Name")?.takeIf { it.isNotBlank() }
            ?: firstMidlet?.first
            ?: fallbackName
        val resolvedVersion = findAttrIgnoreCase(mergedAttrs, "MIDlet-Version")?.takeIf { it.isNotBlank() } ?: "1.0"
        val resolvedVendor = findAttrIgnoreCase(mergedAttrs, "MIDlet-Vendor")?.takeIf { it.isNotBlank() } ?: "Homebrew / J2ME"
        val resolvedProfile = findAttrIgnoreCase(mergedAttrs, "MicroEdition-Profile")?.takeIf { it.isNotBlank() } ?: "MIDP-2.0"
        val resolvedConfig = findAttrIgnoreCase(mergedAttrs, "MicroEdition-Configuration")?.takeIf { it.isNotBlank() } ?: "CLDC-1.1"
        val resolvedIcon = findAttrIgnoreCase(mergedAttrs, "MIDlet-Icon")?.takeIf { it.isNotBlank() } ?: firstMidlet?.second
        val resolvedMainClass = resolveMainClass(
            midletClasses = midletCandidates.mapNotNull { it.third },
            manifestMain = findAttrIgnoreCase(mergedAttrs, "Main-Class")?.replace('.', '/'),
            classes = classes
        )

        val (screenW, screenH) = detectScreenResolution(mergedAttrs)
        val iconData = resolvedIcon?.let { path ->
            val cleaned = path.trim()
            resources[cleaned] ?: resources["/${cleaned.trimStart('/')}"] ?: resources[cleaned.trimStart('/')]
        }

        val jadUrl = findAttrIgnoreCase(mergedAttrs, "MIDlet-Jar-URL")?.takeIf { it.isNotBlank() }
        val dataSizeBytes = findAttrIgnoreCase(mergedAttrs, "MIDlet-Data-Size")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L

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
            description = findAttrIgnoreCase(mergedAttrs, "MIDlet-Description") ?: "",
            rawAttributes = mergedAttrs,
            jadUrl = jadUrl,
            dataSizeBytes = dataSizeBytes
        )

        val compat = analyzeCompatibility(
            classes = classes,
            mainClass = resolvedMainClass,
            midpProfile = resolvedProfile,
            cldcConfig = resolvedConfig
        )

        return ParsedJarPackage(
            manifest = manifestInfo,
            classes = classes,
            resources = resources,
            iconBytes = iconData,
            fileSizeBytes = jarBytes.size.toLong(),
            classCount = classes.size,
            resourceCount = resources.size,
            compatibility = compat
        )
    }

    private fun resolveMainClass(
        midletClasses: List<String>,
        manifestMain: String?,
        classes: Map<String, ByteArray>
    ): String? {
        for (candidate in midletClasses) {
            if (classes.containsKey(candidate)) return candidate
        }
        if (manifestMain != null && classes.containsKey(manifestMain)) return manifestMain

        // Parse class headers once to support multi-hop MIDlet subclass discovery
        val parsedClasses = LinkedHashMap<String, ScannedClassMetadata>(classes.size)
        for ((name, bytes) in classes) {
            ClassMetadataScanner.scan(bytes)?.let { parsedClasses[name] = it }
        }

        fun inheritsFrom(startName: String, targetSuper: String): Boolean {
            var cur: String? = startName
            var hops = 0
            while (cur != null && hops++ < 16) {
                val cf = parsedClasses[cur] ?: return false
                val sup = cf.superClass ?: return false
                if (sup == targetSuper) return true
                cur = sup
            }
            return false
        }

        for (name in parsedClasses.keys) {
            if (inheritsFrom(name, "javax/microedition/midlet/MIDlet")) return name
        }
        // Fallback: any class declaring startApp()V
        for ((name, cf) in parsedClasses) {
            if (cf.hasStartApp) return name
        }
        // Fallback: any Canvas / FullCanvas subclass
        for (name in parsedClasses.keys) {
            if (inheritsFrom(name, "javax/microedition/lcdui/Canvas") ||
                inheritsFrom(name, "javax/microedition/lcdui/game/GameCanvas") ||
                inheritsFrom(name, "com/nokia/mid/ui/FullCanvas")
            ) {
                return name
            }
        }
        return midletClasses.firstOrNull() ?: manifestMain ?: classes.keys.firstOrNull()
    }

    fun analyzeCompatibility(
        classes: Map<String, ByteArray>,
        mainClass: String?,
        midpProfile: String = "MIDP-2.0",
        cldcConfig: String = "CLDC-1.1"
    ): JarCompatibilityReport {
        val allRefs = linkedSetOf<String>()
        for ((_, bytes) in classes) {
            val cf = ClassMetadataScanner.scan(bytes) ?: continue
            allRefs.addAll(cf.referencedClasses)
        }
        return analyzeCompatibilityFromRefs(
            refs = allRefs,
            mainClassExists = mainClass != null && classes.containsKey(mainClass),
            mainClass = mainClass,
            midpProfile = midpProfile,
            cldcConfig = cldcConfig
        )
    }

    internal fun analyzeCompatibilityFromRefs(
        refs: Set<String>,
        mainClassExists: Boolean,
        mainClass: String?,
        midpProfile: String = "MIDP-2.0",
        cldcConfig: String = "CLDC-1.1"
    ): JarCompatibilityReport {
        val detected = linkedSetOf<String>()
        val warnings = linkedSetOf<String>()
        var usesM3g = false
        var usesMascot = false
        var usesAudio = false
        var usesGameCanvas = false
        var usesRms = false
        var usesNetworking = false

        if (!mainClassExists) {
            warnings.add("MIDlet main class fallback (${mainClass ?: "auto-scan"})")
        }

        for (ref in refs) {
            when {
                ref.startsWith("javax/microedition/m3g/") -> {
                    detected.add("JSR-184 Mobile 3D Graphics (M3G)")
                    usesM3g = true
                }
                ref.startsWith("com/mascotcapsule/") -> {
                    detected.add("Mascot Capsule 3D v3 (com.mascotcapsule)")
                    usesMascot = true
                }
                ref.startsWith("javax/microedition/lcdui/game/") -> {
                    detected.add("MIDP 2.0 Game API")
                    usesGameCanvas = true
                }
                ref.startsWith("javax/microedition/lcdui/") -> {
                    detected.add("MIDP LCDUI")
                }
                ref.startsWith("javax/microedition/rms/") -> {
                    detected.add("RMS Storage")
                    usesRms = true
                }
                ref.startsWith("javax/microedition/media/") -> {
                    detected.add("MMAPI Media")
                    usesAudio = true
                }
                ref.startsWith("com/nokia/mid/sound/") -> {
                    detected.add("Nokia Sound API")
                    usesAudio = true
                }
                ref.startsWith("com/nokia/mid/") -> {
                    detected.add("Nokia UI API")
                }
                ref.startsWith("com/samsung/util/") -> {
                    detected.add("Samsung Utility API")
                    usesAudio = true
                }
                ref.startsWith("com/siemens/mp/") -> {
                    detected.add("Siemens Game/UI API")
                }
                ref.startsWith("com/motorola/") -> {
                    detected.add("Motorola Extension API")
                }
                ref.startsWith("com/sonyericsson/") -> {
                    detected.add("Sony Ericsson API")
                }
                ref.startsWith("javax/microedition/io/") -> {
                    detected.add("GCF Networking (HTTP/Stub)")
                    usesNetworking = true
                }
                ref.startsWith("javax/bluetooth/") -> {
                    warnings.add("JSR-82 Bluetooth API (stub fallback)")
                }
                ref.startsWith("javax/microedition/location/") -> {
                    warnings.add("JSR-179 Location API (stub fallback)")
                }
                ref.startsWith("javax/microedition/pim/") -> {
                    warnings.add("JSR-75 PIM/Contacts API (stub fallback)")
                }
                ref.startsWith("javax/microedition/m2g/") -> {
                    warnings.add("JSR-226 SVG 2D Vector Graphics (stub fallback)")
                }
            }
        }

        // Best-effort execution policy: NEVER block any valid JAR upfront
        val status = if (warnings.isNotEmpty() || usesNetworking) {
            CompatibilityStatus.PARTIAL
        } else {
            CompatibilityStatus.FULL
        }
        val modeLabelAr = when {
            usesM3g && usesMascot -> "ثلاثي الأبعاد (M3G + Mascot Capsule 3D)"
            usesM3g -> "ثنائي وثلاثي الأبعاد (M3G + OpenGL ES 2.0)"
            usesMascot -> "ثلاثي الأبعاد (Mascot Capsule v3)"
            else -> "ثنائي الأبعاد"
        }
        val modeLabelEn = when {
            usesM3g && usesMascot -> "2D & 3D (M3G + Mascot Capsule v3)"
            usesM3g -> "2D & 3D M3G (OpenGL ES 2.0)"
            usesMascot -> "3D Mascot Capsule v3"
            else -> "2D"
        }
        val summaryAr = when (status) {
            CompatibilityStatus.FULL ->
                "متوافق بالكامل مع محرك Java ME $modeLabelAr (${detected.joinToString(", ").ifBlank { "MIDP/CLDC" }})"
            CompatibilityStatus.PARTIAL ->
                "تشغيل بأفضل توافق ($modeLabelAr) مع تحذيرات اختيارية: ${(warnings + if (usesNetworking) listOf("GCF الشبكات") else emptyList()).distinct().joinToString("، ")}"
            CompatibilityStatus.UNSUPPORTED ->
                "سيتم التشغيل بوضع المحاكاة البديلة: ${warnings.joinToString("، ")}"
        }
        val summaryEn = when (status) {
            CompatibilityStatus.FULL ->
                "Full compatibility with J2ME $modeLabelEn runtime (${detected.joinToString(", ").ifBlank { "MIDP/CLDC" }})"
            CompatibilityStatus.PARTIAL ->
                "Best-effort compatible ($modeLabelEn) with non-blocking warnings: ${(warnings + if (usesNetworking) listOf("GCF HTTP") else emptyList()).distinct().joinToString(", ")}"
            CompatibilityStatus.UNSUPPORTED ->
                "Best-effort fallback mode: ${warnings.joinToString(", ")}"
        }
        return JarCompatibilityReport(
            isSupported = true,
            status = status,
            midpVersion = midpProfile,
            cldcVersion = cldcConfig,
            supportsM3g = true,
            usesM3g = usesM3g,
            supportsAudio = true,
            usesAudio = usesAudio,
            supportsGameCanvas = true,
            usesGameCanvas = usesGameCanvas,
            supportsRms = true,
            usesRms = usesRms,
            supportsNetworking = true,
            usesNetworking = usesNetworking,
            unsupportedApis = emptyList(),
            detectedApis = detected.toList(),
            summaryAr = summaryAr,
            summaryEn = summaryEn,
            testedRuntimeVerified = false,
            warnings = warnings.toList(),
            usesMascot3d = usesMascot
        )
    }

    fun parseJarStream(
        input: InputStream,
        jadAttributes: Map<String, String> = emptyMap(),
        fallbackName: String = "Java Game"
    ): ParsedJarPackage {
        val bytes = input.readBytes()
        return parseJarBytes(bytes, jadAttributes, fallbackName)
    }

    private fun findZipHeaderOffset(bytes: ByteArray): Int {
        val limit = minOf(bytes.size - 4, 4096)
        for (i in 0..limit) {
            if (bytes[i] == 0x50.toByte() &&
                bytes[i + 1] == 0x4B.toByte() &&
                bytes[i + 2] == 0x03.toByte() &&
                bytes[i + 3] == 0x04.toByte()
            ) {
                return i
            }
        }
        return -1
    }

    private fun readEntryBounded(zis: ZipInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = zis.read(buf)
            if (read <= 0) break
            total += read
            require(total <= MAX_ENTRY_BYTES) { "JAR entry exceeds maximum size" }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    internal fun detectScreenResolution(attrs: Map<String, String>): Pair<Int, Int> {
        val candidates = listOf(
            attrs["MIDlet-Screen-Size"],
            attrs["Nokia-MIDlet-Original-Display-Size"],
            attrs["Nokia-MIDlet-Target-Display-Size"],
            attrs["Screen-Resolution"]
        )
        for (candidate in candidates) {
            if (!candidate.isNullOrBlank()) {
                val parts = candidate.lowercase().split("x", ",", "*", " ").mapNotNull { it.trim().toIntOrNull() }
                if (parts.size >= 2 && parts[0] in 64..1080 && parts[1] in 64..1920) {
                    return parts[0] to parts[1]
                }
            }
        }
        return 240 to 320
    }
}

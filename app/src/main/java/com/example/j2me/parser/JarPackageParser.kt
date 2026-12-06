package com.example.j2me.parser

import com.example.j2me.vm.ClassFile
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
    val rawAttributes: Map<String, String>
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
    val testedRuntimeVerified: Boolean = false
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

        val lines = jadContent.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        for (line in lines) {
            if (line.startsWith(" ") && currentKey != null) {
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

    fun parseJarBytes(
        jarBytes: ByteArray,
        jadAttributes: Map<String, String> = emptyMap(),
        fallbackName: String = "Java Game"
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
                            manifestText = data.toString(Charsets.UTF_8)
                        }
                        normalized.endsWith(".class") -> {
                            // Verify Java class magic 0xCAFEBABE
                            if (data.size >= 4 &&
                                data[0] == 0xCA.toByte() &&
                                data[1] == 0xFE.toByte() &&
                                data[2] == 0xBA.toByte() &&
                                data[3] == 0xBE.toByte()
                            ) {
                                val internalName = normalized.removeSuffix(".class")
                                classes[internalName] = data
                            }
                        }
                        else -> {
                            resources["/$normalized"] = data
                            resources[normalized] = data
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        require(classes.isNotEmpty()) { "JAR does not contain any valid Java .class bytecode files" }

        val mergedAttrs = linkedMapOf<String, String>()
        if (manifestText != null) {
            mergedAttrs.putAll(parseJadText(manifestText!!))
        }
        mergedAttrs.putAll(jadAttributes)

        val midlet1Raw = mergedAttrs["MIDlet-1"] ?: ""
        val midlet1Parts = midlet1Raw.split(",").map { it.trim() }
        val midlet1Name = midlet1Parts.getOrNull(0)?.takeIf { it.isNotEmpty() }
        val midlet1Icon = midlet1Parts.getOrNull(1)?.takeIf { it.isNotEmpty() }
        val midlet1Class = midlet1Parts.getOrNull(2)?.takeIf { it.isNotEmpty() }?.replace('.', '/')

        val resolvedName = mergedAttrs["MIDlet-Name"]?.takeIf { it.isNotBlank() }
            ?: midlet1Name
            ?: fallbackName
        val resolvedVersion = mergedAttrs["MIDlet-Version"]?.takeIf { it.isNotBlank() } ?: "1.0"
        val resolvedVendor = mergedAttrs["MIDlet-Vendor"]?.takeIf { it.isNotBlank() } ?: "Homebrew / J2ME"
        val resolvedProfile = mergedAttrs["MicroEdition-Profile"]?.takeIf { it.isNotBlank() } ?: "MIDP-2.0"
        val resolvedConfig = mergedAttrs["MicroEdition-Configuration"]?.takeIf { it.isNotBlank() } ?: "CLDC-1.1"
        val resolvedIcon = mergedAttrs["MIDlet-Icon"]?.takeIf { it.isNotBlank() } ?: midlet1Icon
        val resolvedMainClass = resolveMainClass(midlet1Class, mergedAttrs["Main-Class"]?.replace('.', '/'), classes)

        val (screenW, screenH) = detectScreenResolution(mergedAttrs)
        val iconData = resolvedIcon?.let { path ->
            val cleaned = path.trim()
            resources[cleaned] ?: resources["/${cleaned.trimStart('/')}"] ?: resources[cleaned.trimStart('/')]
        }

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
            description = mergedAttrs["MIDlet-Description"] ?: "",
            rawAttributes = mergedAttrs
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
            resourceCount = resources.keys.count { it.startsWith("/") },
            compatibility = compat
        )
    }

    private fun resolveMainClass(
        midlet1Class: String?,
        manifestMain: String?,
        classes: Map<String, ByteArray>
    ): String? {
        if (midlet1Class != null && classes.containsKey(midlet1Class)) return midlet1Class
        if (manifestMain != null && classes.containsKey(manifestMain)) return manifestMain
        // Fallback: search any class whose superClass is MIDlet
        for ((name, bytes) in classes) {
            val cf = runCatching { ClassFile.parse(bytes) }.getOrNull() ?: continue
            if (cf.superClass == "javax/microedition/midlet/MIDlet") return name
        }
        return midlet1Class ?: manifestMain ?: classes.keys.firstOrNull()
    }

    fun analyzeCompatibility(
        classes: Map<String, ByteArray>,
        mainClass: String?,
        midpProfile: String = "MIDP-2.0",
        cldcConfig: String = "CLDC-1.1"
    ): JarCompatibilityReport {
        val detected = linkedSetOf<String>()
        val unsupported = linkedSetOf<String>()
        var usesM3g = false
        var usesAudio = false
        var usesGameCanvas = false
        var usesRms = false
        var usesNetworking = false

        if (mainClass == null || !classes.containsKey(mainClass)) {
            unsupported.add("Missing MIDlet main class (${mainClass ?: "unspecified"})")
        }

        for ((_, bytes) in classes) {
            val cf = runCatching { ClassFile.parse(bytes) }.getOrNull() ?: continue
            for (ref in cf.referencedClasses) {
                when {
                    ref.startsWith("javax/microedition/m3g/") -> {
                        detected.add("JSR-184 Mobile 3D Graphics (M3G)")
                        usesM3g = true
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
                    ref.startsWith("javax/microedition/io/") -> {
                        detected.add("GCF Networking (Offline Stub)")
                        usesNetworking = true
                    }
                    ref.startsWith("com/mascotcapsule/") -> {
                        unsupported.add("Mascot Capsule 3D Engine (com.mascotcapsule)")
                    }
                    ref.startsWith("javax/bluetooth/") -> {
                        unsupported.add("JSR-82 Bluetooth API (javax.bluetooth)")
                    }
                    ref.startsWith("javax/microedition/location/") -> {
                        unsupported.add("JSR-179 Location API (javax.microedition.location)")
                    }
                    ref.startsWith("javax/microedition/pim/") -> {
                        unsupported.add("JSR-75 PIM/Contacts API (javax.microedition.pim)")
                    }
                    ref.startsWith("javax/microedition/m2g/") -> {
                        unsupported.add("JSR-226 Scalable 2D Vector Graphics (javax.microedition.m2g)")
                    }
                }
            }
        }

        val status = when {
            unsupported.isNotEmpty() -> CompatibilityStatus.UNSUPPORTED
            usesNetworking -> CompatibilityStatus.PARTIAL
            else -> CompatibilityStatus.FULL
        }
        val ok = unsupported.isEmpty()
        val modeLabelAr = if (usesM3g) "ثنائي وثلاثي الأبعاد (M3G + OpenGL ES 2.0)" else "ثنائي الأبعاد"
        val modeLabelEn = if (usesM3g) "2D & 3D M3G (OpenGL ES 2.0)" else "2D"
        val summaryAr = when (status) {
            CompatibilityStatus.FULL ->
                "متوافق بالكامل مع محرك Java ME $modeLabelAr (${detected.joinToString(", ").ifBlank { "MIDP/CLDC" }})"
            CompatibilityStatus.PARTIAL ->
                "متوافق جزئياً ($modeLabelAr): الشبكات تعمل بوضع أوفلاين (${detected.joinToString(", ")})"
            CompatibilityStatus.UNSUPPORTED ->
                "تتطلب هذه اللعبة واجهات غير مدعومة في المحرك الحالي: ${unsupported.joinToString("، ")}"
        }
        val summaryEn = when (status) {
            CompatibilityStatus.FULL ->
                "Full compatibility with J2ME $modeLabelEn runtime (${detected.joinToString(", ").ifBlank { "MIDP/CLDC" }})"
            CompatibilityStatus.PARTIAL ->
                "Partial compatibility ($modeLabelEn): networking uses offline IOException fallback (${detected.joinToString(", ")})"
            CompatibilityStatus.UNSUPPORTED ->
                "This JAR requires APIs not yet supported by the runtime: ${unsupported.joinToString(", ")}"
        }
        return JarCompatibilityReport(
            isSupported = ok,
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
            supportsNetworking = false,
            usesNetworking = usesNetworking,
            unsupportedApis = unsupported.toList(),
            detectedApis = detected.toList(),
            summaryAr = summaryAr,
            summaryEn = summaryEn,
            testedRuntimeVerified = false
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

    private fun detectScreenResolution(attrs: Map<String, String>): Pair<Int, Int> {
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

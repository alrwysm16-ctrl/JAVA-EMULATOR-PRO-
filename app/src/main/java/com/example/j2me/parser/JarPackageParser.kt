package com.example.j2me.parser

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

data class ParsedJarPackage(
    val manifest: J2meManifestInfo,
    val classes: Map<String, ByteArray>,
    val resources: Map<String, ByteArray>,
    val iconBytes: ByteArray?,
    val fileSizeBytes: Long,
    val classCount: Int,
    val resourceCount: Int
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
        // Verify ZIP local file header PK\x03\x04
        require(
            jarBytes[0] == 0x50.toByte() &&
                jarBytes[1] == 0x4B.toByte() &&
                jarBytes[2] == 0x03.toByte() &&
                jarBytes[3] == 0x04.toByte()
        ) { "Invalid JAR file: missing ZIP signature" }

        val classes = linkedMapOf<String, ByteArray>()
        val resources = linkedMapOf<String, ByteArray>()
        var manifestText: String? = null
        var totalUnpacked = 0L

        ZipInputStream(ByteArrayInputStream(jarBytes)).use { zis ->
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
        val resolvedMainClass = midlet1Class
            ?: mergedAttrs["Main-Class"]?.replace('.', '/')
            ?: classes.keys.firstOrNull()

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

        return ParsedJarPackage(
            manifest = manifestInfo,
            classes = classes,
            resources = resources,
            iconBytes = iconData,
            fileSizeBytes = jarBytes.size.toLong(),
            classCount = classes.size,
            resourceCount = resources.keys.count { it.startsWith("/") }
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

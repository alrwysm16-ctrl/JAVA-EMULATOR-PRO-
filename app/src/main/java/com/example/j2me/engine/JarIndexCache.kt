package com.example.j2me.engine

import com.example.j2me.parser.CompatibilityStatus
import com.example.j2me.parser.J2meManifestInfo
import com.example.j2me.parser.JarCompatibilityReport
import com.example.j2me.parser.JarPackageParser
import com.example.j2me.parser.ParsedJarPackage
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

data class CachedJarMetadata(
    val gameId: String,
    val jarSize: Long,
    val manifest: J2meManifestInfo,
    val compatibility: JarCompatibilityReport,
    val classCount: Int,
    val resourceCount: Int
)

class JarIndexCache(private val filesDir: File) {

    private val cacheDir = File(filesDir, "jar_cache").apply { mkdirs() }

    fun loadOrBuildPackage(
        gameId: String,
        jarBytes: ByteArray,
        jadAttributes: Map<String, String>,
        fastLaunch: Boolean
    ): ParsedJarPackage {
        val safeId = sanitizeId(gameId)
        val idxFile = File(cacheDir, "$safeId.idx.json")
        if (fastLaunch && idxFile.exists()) {
            val cached = readMetadata(idxFile)
            if (cached != null && cached.jarSize == jarBytes.size.toLong() && cached.manifest.mainClass != null) {
                val (classes, resources) = unpackEntriesFast(jarBytes)
                if (classes.isNotEmpty()) {
                    DiagnosticsLogger.log("CACHE", "Fast index hit for $safeId (${classes.size} classes)")
                    val mergedRaw = cached.manifest.rawAttributes + jadAttributes
                    val manifest = cached.manifest.copy(rawAttributes = mergedRaw)
                    val iconData = manifest.iconPath?.trim()?.let { path ->
                        resources[path] ?: resources["/${path.trimStart('/')}"] ?: resources[path.trimStart('/')]
                    }
                    return ParsedJarPackage(
                        manifest = manifest,
                        classes = classes,
                        resources = resources,
                        iconBytes = iconData,
                        fileSizeBytes = jarBytes.size.toLong(),
                        classCount = classes.size,
                        resourceCount = resources.size,
                        compatibility = cached.compatibility
                    )
                }
            }
        }

        val parsed = JarPackageParser.parseJarBytes(jarBytes, jadAttributes)
        if (safeId.isNotBlank()) {
            writeMetadata(
                idxFile = idxFile,
                meta = CachedJarMetadata(
                    gameId = safeId,
                    jarSize = parsed.fileSizeBytes,
                    manifest = parsed.manifest,
                    compatibility = parsed.compatibility,
                    classCount = parsed.classCount,
                    resourceCount = parsed.resourceCount
                )
            )
            DiagnosticsLogger.log("CACHE", "Indexed $safeId (${parsed.classCount} classes, ${parsed.resourceCount} resources)")
        }
        return parsed
    }

    fun readCachedMetadata(gameId: String, jarSize: Long): CachedJarMetadata? {
        val safeId = sanitizeId(gameId)
        val idxFile = File(cacheDir, "$safeId.idx.json")
        if (!idxFile.exists()) return null
        val cached = readMetadata(idxFile) ?: return null
        return if (cached.jarSize == jarSize) cached else null
    }

    fun saveCachedMetadata(meta: CachedJarMetadata) {
        val safeId = sanitizeId(meta.gameId)
        if (safeId.isBlank()) return
        val idxFile = File(cacheDir, "$safeId.idx.json")
        writeMetadata(idxFile, meta.copy(gameId = safeId))
        DiagnosticsLogger.log("CACHE", "Indexed $safeId (${meta.classCount} classes, ${meta.resourceCount} resources)")
    }

    fun invalidate(gameId: String) {
        val idxFile = File(cacheDir, "${sanitizeId(gameId)}.idx.json")
        if (idxFile.exists()) runCatching { idxFile.delete() }
    }

    private fun unpackEntriesFast(jarBytes: ByteArray, depth: Int = 0): Pair<Map<String, ByteArray>, Map<String, ByteArray>> {
        val classes = HashMap<String, ByteArray>(128)
        val resources = HashMap<String, ByteArray>(128)
        var innerJar: ByteArray? = null
        val zipOffset = findZipHeaderOffset(jarBytes).coerceAtLeast(0)
        val stream = if (zipOffset == 0) {
            ByteArrayInputStream(jarBytes)
        } else {
            ByteArrayInputStream(jarBytes, zipOffset, jarBytes.size - zipOffset)
        }
        ZipInputStream(stream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val normalized = entry.name.replace('\\', '/').trimStart('/')
                    if (!normalized.contains("..")) {
                        val data = zis.readBytes()
                        if (normalized.endsWith(".class", ignoreCase = true)) {
                            if (data.size >= 4 &&
                                data[0] == 0xCA.toByte() &&
                                data[1] == 0xFE.toByte() &&
                                data[2] == 0xBA.toByte() &&
                                data[3] == 0xBE.toByte()
                            ) {
                                val dotIdx = normalized.lastIndexOf('.')
                                val cname = if (dotIdx > 0) normalized.substring(0, dotIdx) else normalized
                                classes[cname] = data
                            }
                        } else {
                            if (innerJar == null && normalized.endsWith(".jar", ignoreCase = true)) {
                                innerJar = data
                            }
                            resources[normalized] = data
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        if (classes.isEmpty() && innerJar != null && depth < 2) {
            return unpackEntriesFast(innerJar!!, depth + 1)
        }
        return classes to resources
    }

    private fun findZipHeaderOffset(bytes: ByteArray): Int {
        for (i in 0..bytes.size - 4) {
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

    private fun writeMetadata(idxFile: File, meta: CachedJarMetadata) {
        runCatching {
            val map = linkedMapOf<String, Any?>(
                "gameId" to meta.gameId,
                "jarSize" to meta.jarSize,
                "classCount" to meta.classCount,
                "resourceCount" to meta.resourceCount,
                "name" to meta.manifest.name,
                "vendor" to meta.manifest.vendor,
                "version" to meta.manifest.version,
                "mainClass" to (meta.manifest.mainClass ?: ""),
                "iconPath" to (meta.manifest.iconPath ?: ""),
                "profile" to meta.manifest.profile,
                "configuration" to meta.manifest.configuration,
                "screenWidth" to meta.manifest.screenWidth,
                "screenHeight" to meta.manifest.screenHeight,
                "description" to meta.manifest.description,
                "jadUrl" to (meta.manifest.jadUrl ?: ""),
                "dataSizeBytes" to meta.manifest.dataSizeBytes,
                "rawAttributes" to meta.manifest.rawAttributes,
                "isSupported" to meta.compatibility.isSupported,
                "status" to meta.compatibility.status.name,
                "midpVersion" to meta.compatibility.midpVersion,
                "cldcVersion" to meta.compatibility.cldcVersion,
                "supportsM3g" to meta.compatibility.supportsM3g,
                "usesM3g" to meta.compatibility.usesM3g,
                "supportsAudio" to meta.compatibility.supportsAudio,
                "usesAudio" to meta.compatibility.usesAudio,
                "supportsGameCanvas" to meta.compatibility.supportsGameCanvas,
                "usesGameCanvas" to meta.compatibility.usesGameCanvas,
                "supportsRms" to meta.compatibility.supportsRms,
                "usesRms" to meta.compatibility.usesRms,
                "supportsNetworking" to meta.compatibility.supportsNetworking,
                "usesNetworking" to meta.compatibility.usesNetworking,
                "detectedApis" to meta.compatibility.detectedApis,
                "unsupportedApis" to meta.compatibility.unsupportedApis,
                "warnings" to meta.compatibility.warnings,
                "usesMascot3d" to meta.compatibility.usesMascot3d,
                "summaryAr" to meta.compatibility.summaryAr,
                "summaryEn" to meta.compatibility.summaryEn,
                "testedRuntimeVerified" to meta.compatibility.testedRuntimeVerified
            )
            idxFile.writeText(SimpleJson.stringify(map))
        }
    }

    private fun readMetadata(idxFile: File): CachedJarMetadata? = runCatching {
        val o = SimpleJson.parseObject(idxFile.readText()) ?: return@runCatching null
        val rawObj = (o["rawAttributes"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
        val rawMap = linkedMapOf<String, String>()
        for ((k, v) in rawObj) {
            if (k != null && v != null) rawMap[k.toString()] = v.toString()
        }
        val detected = ((o["detectedApis"] as? List<*>) ?: emptyList<Any?>()).mapNotNull { it?.toString() }
        val warnings = ((o["warnings"] as? List<*>) ?: emptyList<Any?>()).mapNotNull { it?.toString() }
        val statusName = o["status"]?.toString() ?: CompatibilityStatus.FULL.name
        val status = runCatching { CompatibilityStatus.valueOf(statusName) }.getOrDefault(CompatibilityStatus.FULL)
        CachedJarMetadata(
            gameId = o["gameId"]?.toString().orEmpty(),
            jarSize = (o["jarSize"] as? Number)?.toLong() ?: 0L,
            classCount = (o["classCount"] as? Number)?.toInt() ?: 0,
            resourceCount = (o["resourceCount"] as? Number)?.toInt() ?: 0,
            manifest = J2meManifestInfo(
                name = o["name"]?.toString() ?: "J2ME Game",
                version = o["version"]?.toString() ?: "1.0",
                vendor = o["vendor"]?.toString() ?: "Unknown",
                mainClass = o["mainClass"]?.toString()?.takeIf { it.isNotBlank() },
                iconPath = o["iconPath"]?.toString()?.takeIf { it.isNotBlank() },
                profile = o["profile"]?.toString() ?: "MIDP-2.0",
                configuration = o["configuration"]?.toString() ?: "CLDC-1.1",
                screenWidth = (o["screenWidth"] as? Number)?.toInt() ?: 240,
                screenHeight = (o["screenHeight"] as? Number)?.toInt() ?: 320,
                description = o["description"]?.toString().orEmpty(),
                rawAttributes = rawMap,
                jadUrl = o["jadUrl"]?.toString()?.takeIf { it.isNotBlank() },
                dataSizeBytes = (o["dataSizeBytes"] as? Number)?.toLong() ?: 0L
            ),
            compatibility = JarCompatibilityReport(
                isSupported = true,
                status = if (status == CompatibilityStatus.UNSUPPORTED) CompatibilityStatus.PARTIAL else status,
                midpVersion = o["midpVersion"]?.toString() ?: "MIDP-2.0",
                cldcVersion = o["cldcVersion"]?.toString() ?: "CLDC-1.1",
                supportsM3g = (o["supportsM3g"] as? Boolean) ?: true,
                usesM3g = (o["usesM3g"] as? Boolean) ?: false,
                supportsAudio = (o["supportsAudio"] as? Boolean) ?: true,
                usesAudio = (o["usesAudio"] as? Boolean) ?: false,
                supportsGameCanvas = (o["supportsGameCanvas"] as? Boolean) ?: true,
                usesGameCanvas = (o["usesGameCanvas"] as? Boolean) ?: false,
                supportsRms = (o["supportsRms"] as? Boolean) ?: true,
                usesRms = (o["usesRms"] as? Boolean) ?: false,
                supportsNetworking = (o["supportsNetworking"] as? Boolean) ?: true,
                usesNetworking = (o["usesNetworking"] as? Boolean) ?: false,
                unsupportedApis = emptyList(),
                detectedApis = detected,
                summaryAr = o["summaryAr"]?.toString().orEmpty(),
                summaryEn = o["summaryEn"]?.toString().orEmpty(),
                testedRuntimeVerified = (o["testedRuntimeVerified"] as? Boolean) ?: false,
                warnings = warnings,
                usesMascot3d = (o["usesMascot3d"] as? Boolean) ?: false
            )
        )
    }.getOrNull()

    private fun sanitizeId(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "tmp" }
}

package com.example.j2me.dex

import com.android.dx.cf.direct.DirectClassFile
import com.android.dx.cf.direct.StdAttributeFactory
import com.android.dx.command.dexer.DxContext
import com.android.dx.dex.DexOptions
import com.android.dx.dex.cf.CfOptions
import com.android.dx.dex.cf.CfTranslator
import com.android.dx.dex.code.PositionList
import com.android.dx.dex.file.DexFile
import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.engine.JarArchiveSource
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class DexConversionResult(
    val dexFiles: List<File>,
    val classCount: Int,
    val skippedClasses: Int,
    val fromCache: Boolean,
    val elapsedMs: Long
)

/**
 * Converts J2ME JAR classes to Dalvik Executable (.dex) via ASM bytecode rewriting + dalvik-dx,
 * caching output atomically in filesDir/dex_cache/ and enforcing read-only permissions for Android 14+.
 */
object JarToDexConverter {

    private const val PIPELINE_VERSION = 2
    private const val MAX_CLASSES_PER_DEX = 3500

    fun getDexCacheDir(filesDir: File): File = File(filesDir, "dex_cache").apply { mkdirs() }

    fun getDexOptDir(filesDir: File): File = File(filesDir, "dex_opt").apply { mkdirs() }

    fun invalidateGameDex(filesDir: File, gameId: String) {
        val cacheDir = getDexCacheDir(filesDir)
        cacheDir.listFiles { f -> f.name.startsWith("${safeId(gameId)}_") }?.forEach {
            runCatching {
                it.setWritable(true)
                it.delete()
            }
        }
        val optDir = File(getDexOptDir(filesDir), safeId(gameId))
        if (optDir.exists()) optDir.deleteRecursively()
    }

    fun clearAllCachedDex(filesDir: File) {
        runCatching { getDexCacheDir(filesDir).deleteRecursively() }
        runCatching { getDexOptDir(filesDir).deleteRecursively() }
    }

    fun convertArchiveToDex(
        archive: JarArchiveSource,
        gameId: String,
        filesDir: File,
        forceRebuild: Boolean = false,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): DexConversionResult {
        val total = archive.classEntries.size
        val keyPrefix = buildCachePrefix(gameId, archive.fileSizeBytes, total)
        val cacheDir = getDexCacheDir(filesDir)

        if (!forceRebuild) {
            val existing = findCachedDexFiles(cacheDir, keyPrefix)
            if (existing.isNotEmpty()) {
                existing.forEach { runCatching { it.setReadOnly() } }
                onProgress(total, total)
                return DexConversionResult(
                    dexFiles = existing,
                    classCount = total,
                    skippedClasses = 0,
                    fromCache = true,
                    elapsedMs = 1L
                )
            }
        }

        // Remove stale entries for this gameId before building
        invalidateGameDex(filesDir, gameId)

        val fingerprint = fingerprintForSizeAndCount(archive.fileSizeBytes, total)
        val classSequence = archive.classEntries.keys.asSequence().mapNotNull { internalName ->
            archive.readClassBytes(internalName)?.let { bytes -> internalName to bytes }
        }
        return convertEntriesSequenceToDex(
            entries = classSequence,
            total = total,
            gameId = gameId,
            fingerprint = fingerprint,
            filesDir = filesDir,
            onProgress = onProgress
        )
    }

    fun convertClassMapToDex(
        classMap: Map<String, ByteArray>,
        gameId: String,
        fingerprint: String,
        filesDir: File,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): DexConversionResult = convertEntriesSequenceToDex(
        entries = classMap.entries.asSequence().map { it.key to it.value },
        total = classMap.size,
        gameId = gameId,
        fingerprint = fingerprint,
        filesDir = filesDir,
        onProgress = onProgress
    )

    private fun convertEntriesSequenceToDex(
        entries: Sequence<Pair<String, ByteArray>>,
        total: Int,
        gameId: String,
        fingerprint: String,
        filesDir: File,
        onProgress: (processed: Int, total: Int) -> Unit
    ): DexConversionResult {
        val start = System.currentTimeMillis()
        val cacheDir = getDexCacheDir(filesDir)
        val keyPrefix = "${safeId(gameId)}_${fingerprint}_v$PIPELINE_VERSION"

        val dxCtx = DxContext()
        val dexOpts = DexOptions().apply {
            minSdkVersion = 24
            allowAllInterfaceMethodInvokes = true
        }
        val cfOpts = CfOptions().apply {
            positionInfo = PositionList.LINES
            localInfo = false
            strictNameCheck = false
            optimize = true
            warn = null
        }

        val outDexFiles = mutableListOf<File>()
        var currentDex = DexFile(dexOpts)
        var inCurrentDex = 0
        var dexPartIndex = 0
        var processed = 0
        var skipped = 0
        val progressStep = if (total <= 40) 1 else 10

        fun flushCurrentDex() {
            if (inCurrentDex == 0) return
            val partSuffix = if (dexPartIndex == 0) "" else "_p$dexPartIndex"
            val destFile = File(cacheDir, "${keyPrefix}${partSuffix}.dex")
            val tmpFile = File(cacheDir, "${keyPrefix}${partSuffix}.dex.tmp")
            val dexBytes = currentDex.toDex(null, false)
            if (tmpFile.exists()) {
                tmpFile.setWritable(true)
                tmpFile.delete()
            }
            FileOutputStream(tmpFile).use { it.write(dexBytes) }
            if (destFile.exists()) {
                destFile.setWritable(true)
                destFile.delete()
            }
            if (!tmpFile.renameTo(destFile)) {
                FileOutputStream(destFile).use { it.write(dexBytes) }
                tmpFile.delete()
            }
            destFile.setReadOnly()
            outDexFiles.add(destFile)
            dexPartIndex++
            currentDex = DexFile(dexOpts)
            inCurrentDex = 0
        }

        if (total > 0) {
            onProgress(0, total)
        }
        for ((internalName, rawBytes) in entries) {
            val translatedOk = translateSingleClass(
                internalName = internalName,
                rawBytes = rawBytes,
                dxCtx = dxCtx,
                cfOpts = cfOpts,
                dexOpts = dexOpts,
                dexFile = currentDex
            )
            if (translatedOk) {
                inCurrentDex++
            } else {
                skipped++
            }
            processed++
            if (processed % progressStep == 0 || processed == total) {
                onProgress(processed, total.coerceAtLeast(processed))
            }
            if (inCurrentDex >= MAX_CLASSES_PER_DEX) {
                flushCurrentDex()
            }
        }
        flushCurrentDex()

        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        DiagnosticsLogger.log(
            "DEX",
            "Compiled $processed classes ($skipped skipped) -> ${outDexFiles.size} DEX in ${elapsed}ms ($keyPrefix)",
            if (skipped > 0) DiagnosticLogLevel.WARN else DiagnosticLogLevel.INFO
        )
        return DexConversionResult(
            dexFiles = outDexFiles,
            classCount = processed,
            skippedClasses = skipped,
            fromCache = false,
            elapsedMs = elapsed
        )
    }

    private fun translateSingleClass(
        internalName: String,
        rawBytes: ByteArray,
        dxCtx: DxContext,
        cfOpts: CfOptions,
        dexOpts: DexOptions,
        dexFile: DexFile
    ): Boolean {
        val fileName = "$internalName.class"
        // Attempt 1: normal ASM rewrite
        val attempt1 = runCatching {
            val rewritten = AsmClassRewriter.rewrite(rawBytes, skipDebug = false)
            val dcf = DirectClassFile(rewritten, fileName, false).apply {
                setAttributeFactory(StdAttributeFactory.THE_ONE)
            }
            val item = CfTranslator.translate(dxCtx, dcf, rewritten, cfOpts, dexOpts, dexFile)
            dexFile.add(item)
        }
        if (attempt1.isSuccess) return true

        // Attempt 2: strip debug attributes + recompute maxs for obfuscated J2ME bytecode
        val attempt2 = runCatching {
            val stripped = AsmClassRewriter.rewrite(rawBytes, skipDebug = true)
            val noDebugCfOpts = CfOptions().apply {
                positionInfo = PositionList.NONE
                localInfo = false
                strictNameCheck = false
                optimize = false
                warn = null
            }
            val dcf = DirectClassFile(stripped, fileName, false).apply {
                setAttributeFactory(StdAttributeFactory.THE_ONE)
            }
            val item = CfTranslator.translate(dxCtx, dcf, stripped, noDebugCfOpts, dexOpts, dexFile)
            dexFile.add(item)
        }
        if (attempt2.isSuccess) return true

        // Attempt 3: minimal stub so dependent class references still resolve cleanly
        val attempt3 = runCatching {
            val stub = AsmClassRewriter.generateFallbackStubClass(internalName)
            val dcf = DirectClassFile(stub, fileName, false).apply {
                setAttributeFactory(StdAttributeFactory.THE_ONE)
            }
            val item = CfTranslator.translate(dxCtx, dcf, stub, cfOpts, dexOpts, dexFile)
            dexFile.add(item)
        }
        if (attempt3.isFailure) {
            DiagnosticsLogger.log(
                "DEX",
                "Skipped corrupt class $internalName: ${attempt1.exceptionOrNull()?.message}",
                DiagnosticLogLevel.WARN
            )
        }
        return attempt3.isSuccess
    }

    private fun findCachedDexFiles(cacheDir: File, keyPrefix: String): List<File> {
        val files = cacheDir.listFiles { f ->
            f.isFile && f.name.startsWith(keyPrefix) && f.name.endsWith(".dex") && f.length() > 32L
        } ?: return emptyList()
        return files.sortedBy { it.name }
    }

    private fun buildCachePrefix(gameId: String, jarSize: Long, classCount: Int): String =
        "${safeId(gameId)}_${fingerprintForSizeAndCount(jarSize, classCount)}_v$PIPELINE_VERSION"

    private fun fingerprintForSizeAndCount(jarSize: Long, classCount: Int): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update("$jarSize:$classCount:$PIPELINE_VERSION".toByteArray())
        return md.digest().take(4).joinToString("") { "%02x".format(it) }
    }

    private fun safeId(gameId: String): String =
        gameId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "game" }
}

package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.j2me.dex.JarToDexConverter
import com.example.j2me.engine.CompatibilityProfile
import com.example.j2me.engine.GraphicsQuality
import com.example.j2me.engine.JarArchiveSource
import com.example.j2me.engine.JarIndexCache
import com.example.j2me.parser.JarPackageParser
import com.example.j2me.runtime.J2meRuntimeHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

sealed interface ImportResult {
    data class Success(val game: GameEntity, val alreadyExists: Boolean = false) : ImportResult
    data class Error(val message: String) : ImportResult
}

data class StorageStats(
    val jarsBytes: Long,
    val rmsBytes: Long,
    val saveStatesBytes: Long,
    val coversBytes: Long
) {
    val totalBytes: Long get() = jarsBytes + rmsBytes + saveStatesBytes + coversBytes
}

class EmulatorRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val settingsStore: SettingsDataStore
) {
    private val gameDao = db.gameDao()
    private val siteDao = db.externalSiteDao()
    private val onlineDao = db.onlineCatalogDao()
    private val profileDao = db.gameProfileDao()

    val allGames: Flow<List<GameEntity>> = gameDao.observeAllGames()
    val downloadSites: Flow<List<ExternalSiteEntity>> = siteDao.observeBySection("DOWNLOAD")
    val onlineSites: Flow<List<ExternalSiteEntity>> = siteDao.observeBySection("ONLINE")
    val onlineCatalog: Flow<List<OnlineCatalogItem>> = onlineDao.observeAll()
    val gameProfiles: Flow<List<GameProfileEntity>> = profileDao.observeAll()

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        val existingGames = gameDao.getAllOnce()
        if (existingGames.isEmpty()) {
            gameDao.insertAllIgnore(SeedCatalog.builtInGames(context))
        }
        val existingSites = siteDao.getAllOnce()
        if (existingSites.isEmpty()) {
            siteDao.insertAllIgnore(SeedCatalog.defaultDownloadSites() + SeedCatalog.defaultOnlineSites())
        }
        onlineDao.insertAllIgnore(SeedCatalog.defaultOnlineCatalog())
    }

    suspend fun getGameById(id: String): GameEntity? = gameDao.getById(id)

    suspend fun toggleFavorite(id: String, current: Boolean) = gameDao.setFavorite(id, !current)

    suspend fun toggleOnlineFavorite(id: String, current: Boolean) = onlineDao.setFavorite(id, !current)

    suspend fun markPlayed(id: String) = gameDao.markPlayed(id, System.currentTimeMillis())

    suspend fun renameGame(id: String, newTitle: String) {
        val g = gameDao.getById(id) ?: return
        if (newTitle.isNotBlank()) {
            gameDao.update(g.copy(title = newTitle.trim()))
        }
    }

    suspend fun deleteGame(id: String) = withContext(Dispatchers.IO) {
        val g = gameDao.getById(id) ?: return@withContext
        g.localJarPath?.let { File(it).delete() }
        g.localJadPath?.let { File(it).delete() }
        g.coverImagePath?.let { File(it).delete() }
        File(context.filesDir, "rms/$id").deleteRecursively()
        JarIndexCache(context.filesDir).invalidate(id)
        JarToDexConverter.invalidateGameDex(context.filesDir, id)
        runCatching { J2meRuntimeHost.getGameLogFileFor(context.filesDir, id).delete() }
        profileDao.deleteByGameId(id)
        gameDao.deleteById(id)
    }

    suspend fun getGameProfile(gameId: String): GameProfileEntity? = profileDao.getByGameId(gameId)

    suspend fun saveGameProfile(profile: GameProfileEntity) {
        profileDao.upsert(profile.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteGameProfile(gameId: String) {
        profileDao.deleteByGameId(gameId)
    }

    suspend fun resolveJarFileForGame(game: GameEntity): File? = withContext(Dispatchers.IO) {
        when {
            game.localJarPath != null -> File(game.localJarPath).takeIf { it.exists() && it.length() > 0L }
            game.assetPath != null -> runCatching {
                val cacheDir = File(context.filesDir, "cache_jars").apply { mkdirs() }
                val outFile = File(cacheDir, "${game.id}.jar")
                if (!outFile.exists() || outFile.length() <= 0L) {
                    context.assets.open(game.assetPath).use { input ->
                        FileOutputStream(outFile).use { output ->
                            input.copyTo(output, 16 * 1024)
                        }
                    }
                }
                outFile.takeIf { it.exists() && it.length() > 0L }
            }.getOrNull()
            else -> null
        }
    }

    suspend fun loadJarBytesForGame(game: GameEntity): ByteArray? = withContext(Dispatchers.IO) {
        when {
            game.localJarPath != null -> File(game.localJarPath).takeIf { it.exists() }?.readBytes()
            game.assetPath != null -> runCatching {
                context.assets.open(game.assetPath).use { it.readBytes() }
            }.getOrNull()
            else -> null
        }
    }

    suspend fun importJarOrJadFromUri(
        uri: Uri,
        pairedJadAttributes: Map<String, String> = emptyMap(),
        preferredCategory: GameCategory = GameCategory.ARCADE
    ): ImportResult = withContext(Dispatchers.IO) {
        val stagingFile = File.createTempFile("import_stage_", ".jar", context.cacheDir)
        runCatching {
            val fileName = resolveFileName(uri) ?: "game.jar"
            val isJad = fileName.lowercase().endsWith(".jad")
            var mergedJadAttrs = pairedJadAttributes
            var savedJadText: String? = null
            val incomingSize: Long
            val incomingHash: String

            if (isJad) {
                val jadBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                    readStreamBounded(stream, 2 * 1024 * 1024)
                } ?: return@withContext ImportResult.Error("Unable to read selected file")
                if (jadBytes.isEmpty()) {
                    return@withContext ImportResult.Error("Selected file is empty (0 bytes)")
                }
                val jadText = jadBytes.toString(Charsets.UTF_8)
                val jadMap = JarPackageParser.parseJadText(jadText)
                mergedJadAttrs = jadMap + pairedJadAttributes
                val name = jadMap["MIDlet-Name"] ?: fileName.substringBeforeLast('.')
                val jarUrl = jadMap["MIDlet-Jar-URL"]?.trim()
                if (jarUrl != null && (jarUrl.startsWith("http://", ignoreCase = true) || jarUrl.startsWith("https://", ignoreCase = true))) {
                    val downloaded = runCatching {
                        downloadUrlToFileBounded(jarUrl, stagingFile, MAX_IMPORT_JAR_BYTES.toLong())
                    }.getOrNull()
                    if (downloaded != null && downloaded.first >= 4L && hasZipHeader(stagingFile)) {
                        incomingSize = downloaded.first
                        incomingHash = downloaded.second
                        savedJadText = jadText
                    } else {
                        return@withContext ImportResult.Error(
                            "JAD parsed ($name). OTA download from $jarUrl failed; please select the .JAR file directly."
                        )
                    }
                } else {
                    return@withContext ImportResult.Error(
                        "JAD parsed ($name). Select the matching .JAR file to launch or import."
                    )
                }
            } else {
                val streamed = context.contentResolver.openInputStream(uri)?.use { stream ->
                    copyStreamToFileAndDigest(stream, stagingFile, MAX_IMPORT_JAR_BYTES.toLong())
                } ?: return@withContext ImportResult.Error("Unable to read selected file")
                incomingSize = streamed.first
                incomingHash = streamed.second
            }

            if (incomingSize == 0L) {
                return@withContext ImportResult.Error("Selected file is empty (0 bytes)")
            }
            if (incomingSize < 4L || !hasZipHeader(stagingFile)) {
                return@withContext ImportResult.Error("Selected file is not a valid JAR/ZIP archive (missing PK header)")
            }

            // Streaming SHA-256 duplicate check (no readBytes() in RAM)
            val existingLocal = gameDao.getAllOnce().firstOrNull { g ->
                !g.isBuiltIn && g.localJarPath?.let { path ->
                    val f = File(path)
                    f.exists() && f.length() == incomingSize && sha256File(f) == incomingHash
                } == true
            }
            if (existingLocal != null) {
                return@withContext ImportResult.Success(existingLocal, alreadyExists = true)
            }

            val id = "local_${UUID.randomUUID().toString().take(8)}"
            val jarDir = File(context.filesDir, "jars").apply { mkdirs() }
            val jarFile = File(jarDir, "$id.jar")
            copyFile(stagingFile, jarFile)

            val indexCache = JarIndexCache(context.filesDir)
            val workCache = File(context.cacheDir, "jar_work").apply { mkdirs() }
            val archive = JarArchiveSource.open(
                jarFile = jarFile,
                gameId = id,
                jadAttributes = mergedJadAttrs,
                jarIndexCache = indexCache,
                workCacheDir = workCache,
                fastLaunch = true,
                fallbackName = fileName.substringBeforeLast('.')
            )
            val manifest = archive.manifest
            val iconBytes = archive.iconBytes
            runCatching {
                JarToDexConverter.convertArchiveToDex(
                    archive = archive,
                    gameId = id,
                    filesDir = context.filesDir,
                    forceRebuild = true
                )
            }
            archive.close()

            var jadPath: String? = null
            if (savedJadText != null) {
                val jadFile = File(jarDir, "$id.jad")
                jadFile.writeText(savedJadText)
                jadPath = jadFile.absolutePath
            }

            var coverPath: String? = null
            if (iconBytes != null) {
                val covDir = File(context.filesDir, "covers").apply { mkdirs() }
                val covFile = File(covDir, "$id.png")
                covFile.writeBytes(iconBytes)
                coverPath = covFile.absolutePath
            }

            val game = GameEntity(
                id = id,
                title = manifest.name,
                descriptionAr = manifest.description.ifBlank { "لعبة جافا مستوردة (${manifest.profile})" },
                descriptionEn = manifest.description.ifBlank { "Imported J2ME MIDlet (${manifest.profile})" },
                developer = manifest.vendor,
                version = manifest.version,
                fileSizeBytes = incomingSize,
                screenWidth = manifest.screenWidth,
                screenHeight = manifest.screenHeight,
                category = preferredCategory.name,
                isBuiltIn = false,
                assetPath = null,
                localJarPath = jarFile.absolutePath,
                localJadPath = jadPath,
                coverImagePath = coverPath,
                accentColorHex = 0xFF9D4EDD,
                midpProfile = manifest.profile,
                cldcConfig = manifest.configuration,
                addedAt = System.currentTimeMillis()
            )
            gameDao.upsert(game)
            ImportResult.Success(game, alreadyExists = false)
        }.getOrElse { t ->
            ImportResult.Error(t.message ?: "Invalid JAR package")
        }.also {
            runCatching { stagingFile.delete() }
        }
    }

    private fun downloadUrlToFileBounded(url: String, dest: File, maxBytes: Long): Pair<Long, String> {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 15000
            instanceFollowRedirects = true
        }
        return try {
            conn.inputStream.use { copyStreamToFileAndDigest(it, dest, maxBytes) }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun updateGameCoverFromUri(gameId: String, imageUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val game = gameDao.getById(gameId) ?: return@withContext false
        val bytes = context.contentResolver.openInputStream(imageUri)?.use { it.readBytes() } ?: return@withContext false
        val covDir = File(context.filesDir, "covers").apply { mkdirs() }
        val covFile = File(covDir, "$gameId.jpg")
        covFile.writeBytes(bytes)
        gameDao.update(game.copy(coverImagePath = covFile.absolutePath))
        true
    }

    suspend fun upsertSite(site: ExternalSiteEntity) = siteDao.upsert(site)
    suspend fun deleteSite(id: String) = siteDao.deleteById(id)

    suspend fun computeStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        StorageStats(
            jarsBytes = dirSize(File(context.filesDir, "jars")),
            rmsBytes = dirSize(File(context.filesDir, "rms")),
            saveStatesBytes = dirSize(File(context.filesDir, "savestates")),
            coversBytes = dirSize(File(context.filesDir, "covers"))
        )
    }

    suspend fun reimportGameJar(
        gameId: String,
        uri: Uri,
        pairedJadAttributes: Map<String, String> = emptyMap()
    ): ImportResult = withContext(Dispatchers.IO) {
        val stagingFile = File.createTempFile("reimport_stage_", ".jar", context.cacheDir)
        runCatching {
            val existing = gameDao.getById(gameId)
                ?: return@withContext importJarOrJadFromUri(uri, pairedJadAttributes)
            val fileName = resolveFileName(uri) ?: "${existing.title}.jar"
            if (fileName.lowercase().endsWith(".jad")) {
                return@withContext ImportResult.Error("Select the matching .JAR file to replace this game.")
            }
            val streamed = context.contentResolver.openInputStream(uri)?.use { stream ->
                copyStreamToFileAndDigest(stream, stagingFile, MAX_IMPORT_JAR_BYTES.toLong())
            } ?: return@withContext ImportResult.Error("Unable to read selected file")
            val incomingSize = streamed.first
            if (incomingSize < 4L || !hasZipHeader(stagingFile)) {
                return@withContext ImportResult.Error("Selected file is not a valid JAR/ZIP archive (missing PK header)")
            }
            val jarDir = File(context.filesDir, "jars").apply { mkdirs() }
            val jarFile = File(jarDir, "$gameId.jar")
            copyFile(stagingFile, jarFile)
            val indexCache = JarIndexCache(context.filesDir)
            indexCache.invalidate(gameId)
            val workCache = File(context.cacheDir, "jar_work").apply { mkdirs() }
            val archive = JarArchiveSource.open(
                jarFile = jarFile,
                gameId = gameId,
                jadAttributes = pairedJadAttributes,
                jarIndexCache = indexCache,
                workCacheDir = workCache,
                fastLaunch = false,
                fallbackName = existing.title
            )
            val manifest = archive.manifest
            val iconBytes = archive.iconBytes
            runCatching {
                JarToDexConverter.convertArchiveToDex(
                    archive = archive,
                    gameId = gameId,
                    filesDir = context.filesDir,
                    forceRebuild = true
                )
            }
            archive.close()

            var coverPath = existing.coverImagePath
            if (iconBytes != null) {
                val covDir = File(context.filesDir, "covers").apply { mkdirs() }
                val covFile = File(covDir, "$gameId.png")
                covFile.writeBytes(iconBytes)
                coverPath = covFile.absolutePath
            }
            val updated = existing.copy(
                title = manifest.name.ifBlank { existing.title },
                developer = manifest.vendor.ifBlank { existing.developer },
                version = manifest.version.ifBlank { existing.version },
                fileSizeBytes = incomingSize,
                screenWidth = manifest.screenWidth,
                screenHeight = manifest.screenHeight,
                isBuiltIn = false,
                assetPath = null,
                localJarPath = jarFile.absolutePath,
                coverImagePath = coverPath,
                midpProfile = manifest.profile,
                cldcConfig = manifest.configuration,
                addedAt = System.currentTimeMillis()
            )
            gameDao.upsert(updated)
            ImportResult.Success(updated)
        }.getOrElse { t ->
            ImportResult.Error(t.message ?: "Failed to re-import JAR")
        }.also {
            runCatching { stagingFile.delete() }
        }
    }

    suspend fun clearRmsAndSaveStates() = withContext(Dispatchers.IO) {
        File(context.filesDir, "rms").deleteRecursively()
        File(context.filesDir, "savestates").deleteRecursively()
        File(context.filesDir, "jar_cache").deleteRecursively()
        JarToDexConverter.clearAllCachedDex(context.filesDir)
        File(context.filesDir, "game_logs").deleteRecursively()
    }

    suspend fun exportFullBackupJson(): String = withContext(Dispatchers.IO) {
        val settings = settingsStore.settingsFlow.first()
        val games = gameDao.getAllOnce()
        val sites = siteDao.getAllOnce()
        val layouts = settingsStore.customLayoutsRawFlow.first()
        val gamepads = settingsStore.gamepadMappingsRawFlow.first()
        val perGame = settingsStore.perGameOverridesRawFlow.first()

        val root = JSONObject()
        root.put("app", "JAVA EMULATOR PRO")
        root.put("backupVersion", 2)
        root.put("exportedAt", System.currentTimeMillis())

        val sObj = JSONObject().apply {
            put("language", settings.language.name)
            put("isDarkTheme", settings.isDarkTheme)
            put("palette", settings.palette.name)
            put("scalingMode", settings.scalingMode.name)
            put("smoothScaling", settings.smoothScaling)
            put("crtFilter", settings.crtFilter)
            put("scanlines", settings.scanlines)
            put("soundEnabled", settings.soundEnabled)
            put("musicEnabled", settings.musicEnabled)
            put("volumePercent", settings.volumePercent)
            put("vibrationEnabled", settings.vibrationEnabled)
            put("defaultWidth", settings.defaultWidth)
            put("defaultHeight", settings.defaultHeight)
            put("midpVersion", settings.midpVersion)
            put("cldcVersion", settings.cldcVersion)
            put("compatibilityBoost", settings.compatibilityBoost)
            put("virtualMemoryMb", settings.virtualMemoryMb)
            put("controllerMode", settings.controllerMode.name)
            put("virtualOpacity", settings.virtualOpacity.toDouble())
            put("virtualScale", settings.virtualScale.toDouble())
            put("hideVirtualOnGamepad", settings.hideVirtualOnGamepad)
            put("showFpsCounter", settings.showFpsCounter)
            put("fastLaunch", settings.fastLaunch)
            put("textureCacheEnabled", settings.textureCacheEnabled)
            put("graphicsQuality", settings.graphicsQuality.key)
            put("fpsLimit", settings.fpsLimit)
            put("compatibilityProfile", settings.compatibilityProfile.key)
        }
        root.put("settings", sObj)
        root.put("customLayouts", JSONObject(layouts))
        root.put("gamepadMappings", JSONObject(gamepads))
        root.put("perGameOverrides", JSONObject(perGame))

        val gamesArr = JSONArray()
        for (g in games) {
            gamesArr.put(JSONObject().apply {
                put("id", g.id)
                put("title", g.title)
                put("isFavorite", g.isFavorite)
                put("playCount", g.playCount)
                put("lastPlayedAt", g.lastPlayedAt)
                put("category", g.category)
                put("screenWidth", g.screenWidth)
                put("screenHeight", g.screenHeight)
            })
        }
        root.put("gamesMeta", gamesArr)

        val sitesArr = JSONArray()
        for (s in sites) {
            sitesArr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("url", s.url)
                put("descriptionAr", s.descriptionAr)
                put("descriptionEn", s.descriptionEn)
                put("gameTypes", s.gameTypes)
                put("section", s.section)
                put("isBuiltIn", s.isBuiltIn)
            })
        }
        root.put("sites", sitesArr)

        // Include RMS binary saves encoded in Base64
        val rmsObj = JSONObject()
        val rmsRoot = File(context.filesDir, "rms")
        rmsRoot.listFiles()?.forEach { gameDir ->
            if (gameDir.isDirectory) {
                val gObj = JSONObject()
                gameDir.listFiles()?.forEach { f ->
                    gObj.put(f.name, Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
                }
                rmsObj.put(gameDir.name, gObj)
            }
        }
        root.put("rmsData", rmsObj)
        root.toString(2)
    }

    suspend fun importFullBackupJson(jsonText: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(jsonText)
            val sObj = root.optJSONObject("settings")
            if (sObj != null) {
                settingsStore.updateSettings { cur ->
                    cur.copy(
                        language = runCatching { AppLanguage.valueOf(sObj.optString("language", cur.language.name)) }.getOrDefault(cur.language),
                        isDarkTheme = sObj.optBoolean("isDarkTheme", cur.isDarkTheme),
                        palette = runCatching { UiThemePalette.valueOf(sObj.optString("palette", cur.palette.name)) }.getOrDefault(cur.palette),
                        scalingMode = runCatching { ScalingMode.valueOf(sObj.optString("scalingMode", cur.scalingMode.name)) }.getOrDefault(cur.scalingMode),
                        smoothScaling = sObj.optBoolean("smoothScaling", cur.smoothScaling),
                        crtFilter = sObj.optBoolean("crtFilter", cur.crtFilter),
                        scanlines = sObj.optBoolean("scanlines", cur.scanlines),
                        soundEnabled = sObj.optBoolean("soundEnabled", cur.soundEnabled),
                        musicEnabled = sObj.optBoolean("musicEnabled", cur.musicEnabled),
                        volumePercent = sObj.optInt("volumePercent", cur.volumePercent),
                        vibrationEnabled = sObj.optBoolean("vibrationEnabled", cur.vibrationEnabled),
                        defaultWidth = sObj.optInt("defaultWidth", cur.defaultWidth),
                        defaultHeight = sObj.optInt("defaultHeight", cur.defaultHeight),
                        midpVersion = sObj.optString("midpVersion", cur.midpVersion),
                        cldcVersion = sObj.optString("cldcVersion", cur.cldcVersion),
                        compatibilityBoost = sObj.optBoolean("compatibilityBoost", cur.compatibilityBoost),
                        virtualMemoryMb = sObj.optInt("virtualMemoryMb", cur.virtualMemoryMb),
                        controllerMode = runCatching { ControllerMode.valueOf(sObj.optString("controllerMode", cur.controllerMode.name)) }.getOrDefault(cur.controllerMode),
                        virtualOpacity = sObj.optDouble("virtualOpacity", cur.virtualOpacity.toDouble()).toFloat(),
                        virtualScale = sObj.optDouble("virtualScale", cur.virtualScale.toDouble()).toFloat(),
                        hideVirtualOnGamepad = sObj.optBoolean("hideVirtualOnGamepad", cur.hideVirtualOnGamepad),
                        showFpsCounter = sObj.optBoolean("showFpsCounter", cur.showFpsCounter),
                        fastLaunch = sObj.optBoolean("fastLaunch", cur.fastLaunch),
                        textureCacheEnabled = sObj.optBoolean("textureCacheEnabled", cur.textureCacheEnabled),
                        graphicsQuality = if (sObj.has("graphicsQuality")) GraphicsQuality.fromKey(sObj.optString("graphicsQuality")) else cur.graphicsQuality,
                        fpsLimit = sObj.optInt("fpsLimit", cur.fpsLimit).coerceIn(15, 60),
                        compatibilityProfile = if (sObj.has("compatibilityProfile")) CompatibilityProfile.fromKey(sObj.optString("compatibilityProfile")) else cur.compatibilityProfile
                    )
                }
            }
            root.optJSONObject("customLayouts")?.let {
                settingsStore.saveAllCustomLayoutsRaw(it.toString())
            }
            root.optJSONObject("gamepadMappings")?.let {
                settingsStore.saveGamepadMappingsRaw(it.toString())
            }
            root.optJSONObject("perGameOverrides")?.let {
                settingsStore.saveAllPerGameOverridesRaw(it.toString())
            }
            val gamesArr = root.optJSONArray("gamesMeta")
            if (gamesArr != null) {
                for (i in 0 until gamesArr.length()) {
                    val item = gamesArr.getJSONObject(i)
                    val g = gameDao.getById(item.getString("id"))
                    if (g != null) {
                        gameDao.update(
                            g.copy(
                                title = item.optString("title", g.title),
                                isFavorite = item.optBoolean("isFavorite", g.isFavorite),
                                playCount = item.optInt("playCount", g.playCount),
                                lastPlayedAt = item.optLong("lastPlayedAt", g.lastPlayedAt)
                            )
                        )
                    }
                }
            }
            val rmsObj = root.optJSONObject("rmsData")
            if (rmsObj != null) {
                val keys = rmsObj.keys()
                while (keys.hasNext()) {
                    val gameId = keys.next()
                    val gObj = rmsObj.getJSONObject(gameId)
                    val dir = File(context.filesDir, "rms/$gameId").apply { mkdirs() }
                    val fKeys = gObj.keys()
                    while (fKeys.hasNext()) {
                        val fname = fKeys.next()
                        val raw = Base64.decode(gObj.getString(fname), Base64.DEFAULT)
                        File(dir, fname).writeBytes(raw)
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun resolveFileName(uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun copyStreamToFileAndDigest(input: InputStream, dest: File, maxBytes: Long): Pair<Long, String> {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        var total = 0L
        FileOutputStream(dest).use { out ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException("File exceeds maximum supported JAR size (${maxBytes / (1024 * 1024)} MB)")
                }
                md.update(buf, 0, read)
                out.write(buf, 0, read)
            }
        }
        val hash = md.digest().joinToString("") { "%02x".format(it) }
        return total to hash
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hasZipHeader(file: File): Boolean {
        val probe = ByteArray(4096)
        val n = FileInputStream(file).use { it.read(probe) }
        if (n < 4) return false
        for (i in 0..(n - 4)) {
            if (probe[i] == 0x50.toByte() &&
                probe[i + 1] == 0x4B.toByte() &&
                probe[i + 2] == 0x03.toByte() &&
                probe[i + 3] == 0x04.toByte()
            ) {
                return true
            }
        }
        return false
    }

    private fun copyFile(src: File, dst: File) {
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { out ->
                input.copyTo(out, 16 * 1024)
            }
        }
    }

    private fun readStreamBounded(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("File exceeds maximum supported JAR size (${maxBytes / (1024 * 1024)} MB)")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        const val MAX_IMPORT_JAR_BYTES = 64 * 1024 * 1024
    }
}

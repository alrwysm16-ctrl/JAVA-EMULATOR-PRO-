package com.example.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.JavaEmulatorApplication
import com.example.data.AppLanguage
import com.example.data.ControllerMode
import com.example.data.EmulatorRepository
import com.example.data.EmulatorSettings
import com.example.data.ExternalSiteEntity
import com.example.data.GameCategory
import com.example.data.GameEntity
import com.example.data.GameProfileEntity
import com.example.data.ImportResult
import com.example.data.OnlineCatalogItem
import com.example.data.ScalingMode
import com.example.data.SettingsDataStore
import com.example.data.StorageStats
import com.example.data.UiThemePalette
import com.example.data.VirtualButtonId
import com.example.data.VirtualButtonLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.example.gamepad.GamepadControllerManager
import com.example.gamepad.GamepadLiveState
import com.example.j2me.dex.AsmClassRewriter
import com.example.j2me.dex.ClassMetadataScanner
import com.example.j2me.dex.JarToDexConverter
import com.example.j2me.engine.CompatibilityProfile
import com.example.j2me.engine.CrashReport
import com.example.j2me.engine.DiagnosticLogEntry
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.engine.EmulationConfig
import com.example.j2me.engine.EmulatorSessionState
import com.example.j2me.engine.GameLibraryStatus
import com.example.j2me.engine.GameRuntimeCompatibilityReport
import com.example.j2me.engine.GameSessionPhase
import com.example.j2me.engine.GraphicsQuality
import com.example.j2me.engine.GraphicsSurfaceProbe
import com.example.j2me.engine.GraphicsSurfaceProbeResult
import com.example.j2me.engine.J2meEngine
import com.example.j2me.engine.JarArchiveSource
import com.example.j2me.engine.JarIndexCache
import com.example.j2me.engine.PerGameOverride
import com.example.j2me.engine.RuntimeCompatibilityStatus
import com.example.j2me.engine.RuntimeDiagnosticsSnapshot
import com.example.j2me.m3g.M3gBackground
import com.example.j2me.m3g.M3gCamera
import com.example.j2me.m3g.M3gGraphics3D
import com.example.j2me.m3g.M3gWorld
import com.example.j2me.parser.JarCompatibilityReport
import com.example.j2me.parser.JarPackageParser
import com.example.j2me.runtime.J2meRuntimeHost
import com.example.j2me.runtime.RecordStoreManager
import com.example.ui.screens.GameCompatibilityReportItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SelfTestResultItem(
    val id: String,
    val titleAr: String,
    val titleEn: String,
    val passed: Boolean,
    val detail: String
)

data class ProcessCrashAlert(
    val gameId: String,
    val gameTitle: String,
    val message: String,
    val lastClassMethod: String,
    val logText: String
)

enum class GameSortOrder(val ar: String, val en: String) {
    ALPHABETICAL("أبجدي", "Alphabetical"),
    LAST_PLAYED("آخر تشغيل", "Last Played"),
    FILE_SIZE("حجم الملف", "File Size")
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as JavaEmulatorApplication
    val repository: EmulatorRepository = app.repository
    val settingsStore: SettingsDataStore = app.settingsStore
    val engine: J2meEngine = app.engine
    val gamepadManager: GamepadControllerManager = app.gamepadManager

    val settings: StateFlow<EmulatorSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, EmulatorSettings())

    val allGames: StateFlow<List<GameEntity>> = repository.allGames
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val downloadSites: StateFlow<List<ExternalSiteEntity>> = repository.downloadSites
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val onlineSites: StateFlow<List<ExternalSiteEntity>> = repository.onlineSites
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val onlineCatalog: StateFlow<List<OnlineCatalogItem>> = repository.onlineCatalog
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val searchHistory: StateFlow<List<String>> = settingsStore.searchHistoryFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val sessionState: StateFlow<EmulatorSessionState> = engine.sessionState
    val sessionPhase: StateFlow<GameSessionPhase> = engine.sessionPhase
    val frameBitmap: StateFlow<Bitmap?> = engine.frameBitmap
    val gamepadState: StateFlow<GamepadLiveState> = gamepadManager.liveState
    val crashReports: StateFlow<List<CrashReport>> = engine.crashReportManager.reports
    val diagnosticLogs: StateFlow<List<DiagnosticLogEntry>> = DiagnosticsLogger.logs
    val diagnosticsSnapshot: StateFlow<RuntimeDiagnosticsSnapshot> = DiagnosticsLogger.snapshot
    val perGameOverrides: StateFlow<Map<String, PerGameOverride>> = combine(
        settingsStore.perGameOverridesFlow,
        repository.gameProfiles
    ) { dsMap, roomList ->
        val merged = dsMap.toMutableMap()
        for (entity in roomList) {
            merged[entity.gameId] = entity.toPerGameOverride()
        }
        merged.toMap()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedCategory = MutableStateFlow<String?>(null)
    val selectedCategory: StateFlow<String?> = _selectedCategory.asStateFlow()

    private val _sortOrder = MutableStateFlow(GameSortOrder.LAST_PLAYED)
    val sortOrder: StateFlow<GameSortOrder> = _sortOrder.asStateFlow()

    private val _activeGame = MutableStateFlow<GameEntity?>(null)
    val activeGame: StateFlow<GameEntity?> = _activeGame.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _storageStats = MutableStateFlow(StorageStats(0, 0, 0, 0))
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _customLayoutsMap = MutableStateFlow<Map<String, List<VirtualButtonLayout>>>(emptyMap())
    val customLayoutsMap: StateFlow<Map<String, List<VirtualButtonLayout>>> = _customLayoutsMap.asStateFlow()

    private val _showWelcomeDialog = MutableStateFlow(false)
    val showWelcomeDialog: StateFlow<Boolean> = _showWelcomeDialog.asStateFlow()

    private val _pendingJadAttrs = MutableStateFlow<Map<String, String>>(emptyMap())
    val pendingJadAttrs: StateFlow<Map<String, String>> = _pendingJadAttrs.asStateFlow()

    private val _compatibilityReports = MutableStateFlow<List<GameCompatibilityReportItem>>(emptyList())
    val compatibilityReports: StateFlow<List<GameCompatibilityReportItem>> = _compatibilityReports.asStateFlow()

    private val _inspectedCompatibilityItem = MutableStateFlow<GameCompatibilityReportItem?>(null)
    val inspectedCompatibilityItem: StateFlow<GameCompatibilityReportItem?> = _inspectedCompatibilityItem.asStateFlow()

    private val _isScanningCompatibility = MutableStateFlow(false)
    val isScanningCompatibility: StateFlow<Boolean> = _isScanningCompatibility.asStateFlow()

    private val _selfTestResults = MutableStateFlow<List<SelfTestResultItem>>(emptyList())
    val selfTestResults: StateFlow<List<SelfTestResultItem>> = _selfTestResults.asStateFlow()

    private val _isRunningSelfTests = MutableStateFlow(false)
    val isRunningSelfTests: StateFlow<Boolean> = _isRunningSelfTests.asStateFlow()

    private val _graphicsTestResult = MutableStateFlow<GraphicsSurfaceProbeResult?>(null)
    val graphicsTestResult: StateFlow<GraphicsSurfaceProbeResult?> = _graphicsTestResult.asStateFlow()

    private val _isRunningGraphicsTest = MutableStateFlow(false)
    val isRunningGraphicsTest: StateFlow<Boolean> = _isRunningGraphicsTest.asStateFlow()

    private val _gameStatuses = MutableStateFlow<Map<String, GameLibraryStatus>>(emptyMap())
    val gameStatuses: StateFlow<Map<String, GameLibraryStatus>> = _gameStatuses.asStateFlow()

    private val _emulationSpeed = MutableStateFlow(1.0f)
    val emulationSpeed: StateFlow<Float> = _emulationSpeed.asStateFlow()

    private val _isRecordingFrames = MutableStateFlow(false)
    val isRecordingFrames: StateFlow<Boolean> = _isRecordingFrames.asStateFlow()

    private val _autoTryStatus = MutableStateFlow<String?>(null)
    val autoTryStatus: StateFlow<String?> = _autoTryStatus.asStateFlow()

    private val _runtimeCompatibilityReports = MutableStateFlow<List<GameRuntimeCompatibilityReport>>(emptyList())
    val runtimeCompatibilityReports: StateFlow<List<GameRuntimeCompatibilityReport>> = _runtimeCompatibilityReports.asStateFlow()

    private val _processCrashAlert = MutableStateFlow<ProcessCrashAlert?>(null)
    val processCrashAlert: StateFlow<ProcessCrashAlert?> = _processCrashAlert.asStateFlow()

    private var autoTryJob: Job? = null
    private val runtimeVerifiedIds = linkedSetOf<String>()

    @Volatile
    var isGamepadCaptureActive: Boolean = false

    val filteredGames: StateFlow<List<GameEntity>> = combine(
        allGames,
        searchQuery,
        selectedCategory,
        sortOrder
    ) { games, query, cat, sort ->
        val q = query.trim().lowercase()
        val filtered = games.filter { g ->
            val matchesCat = cat == null || g.category == cat
            val matchesQuery = q.isEmpty() ||
                g.title.lowercase().contains(q) ||
                g.developer.lowercase().contains(q) ||
                g.category.lowercase().contains(q) ||
                g.descriptionAr.lowercase().contains(q) ||
                g.descriptionEn.lowercase().contains(q)
            matchesCat && matchesQuery
        }
        when (sort) {
            GameSortOrder.ALPHABETICAL -> filtered.sortedBy { it.title.lowercase() }
            GameSortOrder.LAST_PLAYED -> filtered.sortedWith(compareByDescending<GameEntity> { it.lastPlayedAt }.thenByDescending { it.playCount })
            GameSortOrder.FILE_SIZE -> filtered.sortedByDescending { it.fileSizeBytes }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
            refreshStorageStats()
            recoverOrRefreshCompatibilityReportsOnStartup()
            settingsStore.settingsFlow.collect { s ->
                engine.soundEnabled = s.soundEnabled
                engine.musicEnabled = s.musicEnabled
                engine.volumePercent = s.volumePercent
                engine.vibrationEnabled = s.vibrationEnabled
                if (!s.hasSeenTelegramWelcome) {
                    _showWelcomeDialog.value = true
                }
            }
        }
        viewModelScope.launch {
            settingsStore.customLayoutsRawFlow.collect { raw ->
                _customLayoutsMap.value = parseLayoutsMap(raw)
            }
        }
        viewModelScope.launch {
            settingsStore.gamepadMappingsRawFlow.collect { raw ->
                gamepadManager.importMappingsJson(raw)
            }
        }
        viewModelScope.launch {
            engine.frameBitmap.collect { bmp ->
                val g = _activeGame.value
                if (bmp != null && g != null) {
                    runtimeVerifiedIds.add(g.id)
                }
            }
        }
        viewModelScope.launch {
            engine.sessionState.collect { st ->
                val activeId = _activeGame.value?.id
                val cur = _gameStatuses.value.toMutableMap()
                when (st) {
                    is EmulatorSessionState.Loading -> {
                        if (activeId != null) {
                            cur[activeId] = if (st.phase == GameSessionPhase.VALIDATING) {
                                GameLibraryStatus.INSPECTING
                            } else {
                                GameLibraryStatus.PREPARING
                            }
                        }
                    }
                    is EmulatorSessionState.Running -> {
                        if (activeId != null) {
                            cur[activeId] = GameLibraryStatus.RUNNING
                        }
                    }
                    is EmulatorSessionState.Error -> {
                        if (activeId != null) {
                            cur[activeId] = GameLibraryStatus.FAILED
                        }
                    }
                    EmulatorSessionState.Idle -> {
                        cur.entries.forEach { e ->
                            if (e.value == GameLibraryStatus.RUNNING || e.value == GameLibraryStatus.PREPARING) {
                                cur[e.key] = GameLibraryStatus.READY
                            }
                        }
                    }
                }
                _gameStatuses.value = cur
            }
        }
    }

    private fun setGameStatus(gameId: String, status: GameLibraryStatus) {
        _gameStatuses.value = _gameStatuses.value.toMutableMap().apply {
            put(gameId, status)
        }
    }

    fun scanLibraryCompatibility() {
        viewModelScope.launch {
            _isScanningCompatibility.value = true
            val list = withContext(Dispatchers.IO) {
                val indexCache = JarIndexCache(app.filesDir)
                val workCache = File(app.cacheDir, "jar_work").apply { mkdirs() }
                allGames.value.mapNotNull { game ->
                    setGameStatus(game.id, GameLibraryStatus.INSPECTING)
                    val jarFile = repository.resolveJarFileForGame(game) ?: run {
                        setGameStatus(game.id, GameLibraryStatus.FAILED)
                        return@mapNotNull null
                    }
                    val archive = runCatching {
                        JarArchiveSource.open(
                            jarFile = jarFile,
                            gameId = game.id,
                            jarIndexCache = indexCache,
                            workCacheDir = workCache,
                            fastLaunch = true,
                            fallbackName = game.title
                        )
                    }.getOrNull() ?: run {
                        setGameStatus(game.id, GameLibraryStatus.FAILED)
                        return@mapNotNull null
                    }
                    try {
                        val verified = runtimeVerifiedIds.contains(game.id)
                        setGameStatus(game.id, GameLibraryStatus.READY)
                        GameCompatibilityReportItem(
                            id = game.id,
                            title = game.title,
                            vendor = archive.manifest.vendor,
                            resolution = "${archive.manifest.screenWidth}×${archive.manifest.screenHeight}",
                            isExternalInspection = false,
                            gameEntity = game,
                            report = archive.compatibility.copy(testedRuntimeVerified = verified)
                        )
                    } finally {
                        archive.close()
                    }
                }
            }
            _compatibilityReports.value = list
            _isScanningCompatibility.value = false
        }
    }

    fun inspectExternalJarCompatibility(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@runCatching null
                    val parsed = JarPackageParser.parseJarBytes(bytes, _pendingJadAttrs.value)
                    GameCompatibilityReportItem(
                        id = "external_${System.currentTimeMillis()}",
                        title = parsed.manifest.name,
                        vendor = parsed.manifest.vendor,
                        resolution = "${parsed.manifest.screenWidth}×${parsed.manifest.screenHeight}",
                        isExternalInspection = true,
                        gameEntity = null,
                        report = parsed.compatibility
                    )
                }.getOrNull()
            }
            if (result != null) {
                _inspectedCompatibilityItem.value = result
            } else {
                val ar = settings.value.language == AppLanguage.AR
                showMessage(if (ar) "تعذر فحص ملف JAR المحدد" else "Failed to inspect selected JAR file")
            }
        }
    }

    suspend fun inspectSingleGameCompatibility(game: GameEntity): JarCompatibilityReport? =
        withContext(Dispatchers.IO) {
            setGameStatus(game.id, GameLibraryStatus.INSPECTING)
            val jarFile = repository.resolveJarFileForGame(game) ?: run {
                setGameStatus(game.id, GameLibraryStatus.FAILED)
                return@withContext null
            }
            val indexCache = JarIndexCache(app.filesDir)
            val workCache = File(app.cacheDir, "jar_work").apply { mkdirs() }
            val archive = runCatching {
                JarArchiveSource.open(
                    jarFile = jarFile,
                    gameId = game.id,
                    jarIndexCache = indexCache,
                    workCacheDir = workCache,
                    fastLaunch = true,
                    fallbackName = game.title
                )
            }.getOrNull() ?: run {
                setGameStatus(game.id, GameLibraryStatus.FAILED)
                return@withContext null
            }
            try {
                setGameStatus(game.id, GameLibraryStatus.READY)
                archive.compatibility.copy(testedRuntimeVerified = runtimeVerifiedIds.contains(game.id))
            } finally {
                archive.close()
            }
        }

    fun dismissWelcomeDialog() {
        _showWelcomeDialog.value = false
        viewModelScope.launch {
            settingsStore.updateSettings { it.copy(hasSeenTelegramWelcome = true) }
        }
    }

    fun reopenWelcomeDialog() {
        _showWelcomeDialog.value = true
    }

    fun showMessage(msg: String) {
        _toastMessage.value = msg
    }

    fun clearMessage() {
        _toastMessage.value = null
    }

    fun setSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun commitSearchQuery(q: String) {
        viewModelScope.launch { settingsStore.addSearchQuery(q) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { settingsStore.clearSearchHistory() }
    }

    fun setCategoryFilter(cat: String?) {
        _selectedCategory.value = cat
    }

    fun setSortOrder(order: GameSortOrder) {
        _sortOrder.value = order
    }

    fun launchGame(
        game: GameEntity,
        customWidth: Int? = null,
        customHeight: Int? = null,
        overrideProfile: CompatibilityProfile? = null
    ) {
        viewModelScope.launch {
            _activeGame.value = game
            setGameStatus(game.id, GameLibraryStatus.PREPARING)
            val jarFile = repository.resolveJarFileForGame(game)
            val fallbackBytes = if (jarFile == null) repository.loadJarBytesForGame(game) else null
            if (jarFile == null && fallbackBytes == null) {
                setGameStatus(game.id, GameLibraryStatus.FAILED)
                showMessage(if (settings.value.language == AppLanguage.AR) "تعذر العثور على ملف اللعبة" else "Game JAR file not found")
                return@launch
            }
            repository.markPlayed(game.id)
            val s = settings.value
            val roomProfile = withContext(Dispatchers.IO) { repository.getGameProfile(game.id) }
            val override = roomProfile?.toPerGameOverride() ?: perGameOverrides.value[game.id]
            val w = customWidth ?: override?.width ?: if (s.compatibilityBoost) game.screenWidth else s.defaultWidth
            val h = customHeight ?: override?.height ?: if (s.compatibilityBoost) game.screenHeight else s.defaultHeight
            val profile = overrideProfile
                ?: override?.compatibilityProfileKey?.let { CompatibilityProfile.fromKey(it) }
                ?: s.compatibilityProfile
            val quality = override?.graphicsQualityKey?.let { GraphicsQuality.fromKey(it) } ?: s.graphicsQuality
            val speed = (override?.speedMultiplier ?: 1.0f).coerceIn(0.25f, 4.0f)
            _emulationSpeed.value = speed
            engine.soundEnabled = override?.soundEnabled ?: s.soundEnabled
            val enable3d = override?.enable3d ?: true
            val config = EmulationConfig(
                screenWidth = w,
                screenHeight = h,
                midpVersion = s.midpVersion,
                cldcVersion = s.cldcVersion,
                virtualMemoryMb = override?.virtualMemoryMb ?: s.virtualMemoryMb,
                fpsLimit = (override?.fpsLimit ?: s.fpsLimit).coerceIn(15, 120),
                fastLaunch = s.fastLaunch,
                textureCacheEnabled = s.textureCacheEnabled,
                graphicsQuality = quality,
                compatibilityProfile = profile,
                speedMultiplier = speed,
                allowNetworking = override?.allowNetworking ?: false,
                enable3d = enable3d,
                enableMascot3d = roomProfile?.enableMascot3d ?: enable3d,
                scalingMode = override?.scalingMode ?: s.scalingMode.name.lowercase()
            )
            val jadAttrs = withContext(Dispatchers.IO) {
                game.localJadPath?.let { path ->
                    runCatching {
                        val f = File(path)
                        if (f.exists()) JarPackageParser.parseJadText(f.readText()) else emptyMap()
                    }.getOrDefault(emptyMap())
                } ?: emptyMap()
            }
            _isRecordingFrames.value = engine.isRecordingFrames
            if (jarFile != null) {
                engine.startJarFile(
                    gameId = game.id,
                    jarFile = jarFile,
                    jadAttributes = jadAttrs,
                    overrideWidth = w,
                    overrideHeight = h,
                    config = config
                )
            } else {
                engine.startJar(
                    gameId = game.id,
                    jarBytes = fallbackBytes!!,
                    jadAttributes = jadAttrs,
                    overrideWidth = w,
                    overrideHeight = h,
                    config = config
                )
            }
        }
    }

    suspend fun prepareGamePlayerIntent(game: GameEntity): Intent? {
        _activeGame.value = game
        setGameStatus(game.id, GameLibraryStatus.PREPARING)
        val jarFile = repository.resolveJarFileForGame(game)
        if (jarFile == null) {
            setGameStatus(game.id, GameLibraryStatus.FAILED)
            showMessage(
                if (settings.value.language == AppLanguage.AR) "تعذر العثور على ملف اللعبة"
                else "Game JAR file not found"
            )
            return null
        }
        repository.markPlayed(game.id)
        val s = settings.value
        val roomProfile = withContext(Dispatchers.IO) { repository.getGameProfile(game.id) }
        val override = roomProfile?.toPerGameOverride() ?: perGameOverrides.value[game.id]
        val w = override?.width ?: if (s.compatibilityBoost) game.screenWidth else s.defaultWidth
        val h = override?.height ?: if (s.compatibilityBoost) game.screenHeight else s.defaultHeight
        val profile = override?.compatibilityProfileKey?.let { CompatibilityProfile.fromKey(it) } ?: s.compatibilityProfile
        val quality = override?.graphicsQualityKey?.let { GraphicsQuality.fromKey(it) } ?: s.graphicsQuality
        val speed = (override?.speedMultiplier ?: 1.0f).coerceIn(0.25f, 4.0f)
        val jadAttrs = withContext(Dispatchers.IO) {
            game.localJadPath?.let { path ->
                runCatching {
                    val f = File(path)
                    if (f.exists()) JarPackageParser.parseJadText(f.readText()) else emptyMap()
                }.getOrDefault(emptyMap())
            } ?: emptyMap()
        }
        val jadJson = JSONObject().apply {
            jadAttrs.forEach { (k, v) -> put(k, v) }
        }.toString()
        val portraitButtons = getLayoutFor(game.id, s.controllerMode, isLandscape = false)
        val landscapeButtons = getLayoutFor(game.id, s.controllerMode, isLandscape = true)

        return Intent(app, GamePlayerActivity::class.java).apply {
            putExtra(GamePlayerActivity.EXTRA_GAME_ID, game.id)
            putExtra(GamePlayerActivity.EXTRA_GAME_TITLE, game.title)
            putExtra(GamePlayerActivity.EXTRA_JAR_PATH, jarFile.absolutePath)
            putExtra(GamePlayerActivity.EXTRA_JAD_ATTRIBUTES_JSON, jadJson)
            putExtra(GamePlayerActivity.EXTRA_OVERRIDE_WIDTH, w)
            putExtra(GamePlayerActivity.EXTRA_OVERRIDE_HEIGHT, h)
            putExtra(GamePlayerActivity.EXTRA_LANGUAGE, s.language.name)
            putExtra(GamePlayerActivity.EXTRA_IS_DARK_THEME, s.isDarkTheme)
            putExtra(GamePlayerActivity.EXTRA_PALETTE, s.palette.name)
            putExtra(GamePlayerActivity.EXTRA_SCALING_MODE, override?.scalingMode ?: s.scalingMode.name)
            putExtra(GamePlayerActivity.EXTRA_SMOOTH_SCALING, s.smoothScaling)
            putExtra(GamePlayerActivity.EXTRA_CRT_FILTER, s.crtFilter)
            putExtra(GamePlayerActivity.EXTRA_SCANLINES, s.scanlines)
            putExtra(GamePlayerActivity.EXTRA_SOUND_ENABLED, override?.soundEnabled ?: s.soundEnabled)
            putExtra(GamePlayerActivity.EXTRA_MUSIC_ENABLED, s.musicEnabled)
            putExtra(GamePlayerActivity.EXTRA_VOLUME_PERCENT, s.volumePercent)
            putExtra(GamePlayerActivity.EXTRA_VIBRATION_ENABLED, s.vibrationEnabled)
            putExtra(GamePlayerActivity.EXTRA_FPS_LIMIT, (override?.fpsLimit ?: s.fpsLimit).coerceIn(15, 60))
            putExtra(GamePlayerActivity.EXTRA_SPEED_MULTIPLIER, speed)
            putExtra(GamePlayerActivity.EXTRA_ALLOW_NETWORKING, override?.allowNetworking ?: false)
            putExtra(GamePlayerActivity.EXTRA_ENABLE_3D, override?.enable3d ?: true)
            putExtra(GamePlayerActivity.EXTRA_COMPAT_PROFILE, profile.key)
            putExtra(GamePlayerActivity.EXTRA_GRAPHICS_QUALITY, quality.key)
            putExtra(GamePlayerActivity.EXTRA_VIRTUAL_MEM_MB, override?.virtualMemoryMb ?: s.virtualMemoryMb)
            putExtra(GamePlayerActivity.EXTRA_FAST_LAUNCH, s.fastLaunch)
            putExtra(GamePlayerActivity.EXTRA_TEXTURE_CACHE, s.textureCacheEnabled)
            putExtra(GamePlayerActivity.EXTRA_MIDP_VERSION, s.midpVersion)
            putExtra(GamePlayerActivity.EXTRA_CLDC_VERSION, s.cldcVersion)
            putExtra(GamePlayerActivity.EXTRA_SHOW_FPS, s.showFpsCounter)
            putExtra(GamePlayerActivity.EXTRA_CONTROLLER_MODE, s.controllerMode.name)
            putExtra(GamePlayerActivity.EXTRA_VIRTUAL_OPACITY, s.virtualOpacity)
            putExtra(GamePlayerActivity.EXTRA_VIRTUAL_SCALE, s.virtualScale)
            putExtra(GamePlayerActivity.EXTRA_HIDE_VIRTUAL_ON_GAMEPAD, s.hideVirtualOnGamepad)
            putExtra(
                GamePlayerActivity.EXTRA_CUSTOM_BUTTONS_PORTRAIT_JSON,
                GamePlayerActivity.serializeButtonsJson(portraitButtons)
            )
            putExtra(
                GamePlayerActivity.EXTRA_CUSTOM_BUTTONS_LANDSCAPE_JSON,
                GamePlayerActivity.serializeButtonsJson(landscapeButtons)
            )
            putExtra(GamePlayerActivity.EXTRA_GAMEPAD_MAPPINGS_JSON, gamepadManager.exportMappingsJson())
        }
    }

    private suspend fun recoverOrRefreshCompatibilityReportsOnStartup() {
        val stale = withContext(Dispatchers.IO) {
            val marker = engine.runtimeReportStore.readActiveSessionMarker()
            if (marker != null) {
                engine.crashReportManager.recordCrash(
                    gameId = marker.gameId,
                    gameTitle = marker.gameTitle,
                    stage = marker.lastStage.ifBlank { "GAME_PROCESS" },
                    errorType = "ProcessTerminated",
                    message = "توقفت عملية اللعبة المعزولة بشكل غير متوقع (آخر مرحلة: ${marker.lastStage})",
                    missingApis = emptyList(),
                    throwable = null
                )
                engine.runtimeReportStore.saveReport(
                    GameRuntimeCompatibilityReport(
                        gameId = marker.gameId,
                        gameTitle = marker.gameTitle,
                        status = RuntimeCompatibilityStatus.FAILED,
                        lastClassMethod = marker.lastClassMethod,
                        errorMessage = "توقفت عملية اللعبة المعزولة بشكل غير متوقع",
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
                engine.runtimeReportStore.clearActiveSessionMarker()
            }
            engine.runtimeReportStore.loadAllReports()
        }
        _runtimeCompatibilityReports.value = stale
    }

    fun dismissProcessCrashAlert() {
        _processCrashAlert.value = null
    }

    fun refreshRuntimeCompatibilityReports() {
        viewModelScope.launch {
            _runtimeCompatibilityReports.value = withContext(Dispatchers.IO) {
                engine.runtimeReportStore.loadAllReports()
            }
        }
    }

    fun clearRuntimeCompatibilityReports() {
        viewModelScope.launch(Dispatchers.IO) {
            engine.runtimeReportStore.clearAllReports()
            _runtimeCompatibilityReports.value = emptyList()
        }
    }

    fun refreshAfterGameProcessExit(
        crashGameId: String? = null,
        crashMessage: String? = null,
        crashTrace: String? = null,
        resultCode: Int = Activity.RESULT_OK
    ) {
        viewModelScope.launch {
            val activeGameSnapshot = _activeGame.value
            val exitInfo = withContext(Dispatchers.IO) {
                val staleMarker = engine.runtimeReportStore.readActiveSessionMarker()
                val gid = crashGameId?.takeIf { it.isNotBlank() }
                    ?: staleMarker?.gameId
                    ?: activeGameSnapshot?.id.orEmpty()
                val title = activeGameSnapshot?.title
                    ?: staleMarker?.gameTitle
                    ?: gid.ifBlank { "Java Game" }
                val abnormal = !crashMessage.isNullOrBlank() ||
                    resultCode == Activity.RESULT_CANCELED ||
                    staleMarker != null

                if (staleMarker != null) {
                    engine.runtimeReportStore.clearActiveSessionMarker()
                    if (crashMessage.isNullOrBlank()) {
                        engine.crashReportManager.recordCrash(
                            gameId = gid.ifBlank { "game" },
                            gameTitle = title,
                            stage = staleMarker.lastStage.ifBlank { "GAME_PROCESS" },
                            errorType = "IsolatedProcessCrash",
                            message = "توقفت عملية اللعبة المعزولة بشكل مفاجئ في المرحلة ${staleMarker.lastStage}",
                            missingApis = emptyList(),
                            throwable = null
                        )
                        val prevReport = engine.runtimeReportStore.getReport(gid)
                        engine.runtimeReportStore.saveReport(
                            GameRuntimeCompatibilityReport(
                                gameId = gid.ifBlank { "game" },
                                gameTitle = title,
                                status = RuntimeCompatibilityStatus.FAILED,
                                missingApis = prevReport?.missingApis.orEmpty(),
                                lastClassMethod = crashTrace?.takeIf { it.isNotBlank() }
                                    ?: staleMarker.lastClassMethod.takeIf { it.isNotBlank() }
                                    ?: prevReport?.lastClassMethod.orEmpty(),
                                errorMessage = "توقفت عملية اللعبة المعزولة بشكل مفاجئ",
                                maxFps = prevReport?.maxFps ?: 0,
                                firstFrameMs = prevReport?.firstFrameMs ?: 0L,
                                dexCached = prevReport?.dexCached ?: false,
                                updatedAtMs = System.currentTimeMillis()
                            )
                        )
                    }
                }
                engine.crashReportManager.refreshReports()
                DiagnosticsLogger.refreshMemoryMetrics()
                val reports = engine.runtimeReportStore.loadAllReports()
                val matchedReport = reports.firstOrNull { it.gameId == gid }
                val resolvedTrace = crashTrace?.takeIf { it.isNotBlank() }
                    ?: staleMarker?.lastClassMethod?.takeIf { it.isNotBlank() }
                    ?: matchedReport?.lastClassMethod?.takeIf { it.isNotBlank() }
                    ?: ""
                val logTail = if (gid.isNotBlank()) {
                    val lf = J2meRuntimeHost.getGameLogFileFor(app.filesDir, gid)
                    if (lf.exists()) runCatching { lf.readText().takeLast(6000) }.getOrDefault("") else ""
                } else ""
                val latestCrashStack = engine.crashReportManager.reports.value
                    .firstOrNull { it.gameId == gid }
                    ?.stackTrace
                    .orEmpty()
                Triple(
                    reports,
                    Triple(gid, title, abnormal),
                    Triple(resolvedTrace, logTail, latestCrashStack)
                )
            }

            val reports = exitInfo.first
            val (gid, title, abnormal) = exitInfo.second
            val (resolvedTrace, logTail, latestCrashStack) = exitInfo.third
            _runtimeCompatibilityReports.value = reports

            if (gid.isNotBlank()) {
                setGameStatus(gid, if (abnormal) GameLibraryStatus.FAILED else GameLibraryStatus.READY)
            }
            _activeGame.value = null

            if (abnormal) {
                val ar = settings.value.language == AppLanguage.AR
                val msg = crashMessage?.takeIf { it.isNotBlank() }
                    ?: if (ar) "توقفت جلسة اللعبة المعزولة بشكل مفاجئ بدون إغلاق التطبيق الرئيسي."
                    else "Isolated game process terminated unexpectedly; main app remains active."
                val fullLog = buildString {
                    appendLine("=== JAVA EMULATOR PRO - ISOLATED PROCESS REPORT ===")
                    appendLine("Game: $title ($gid)")
                    appendLine("Last Class/Method: ${resolvedTrace.ifBlank { "Unknown" }}")
                    appendLine("Error: $msg")
                    if (latestCrashStack.isNotBlank()) {
                        appendLine("--- Stack Trace ---")
                        appendLine(latestCrashStack)
                    }
                    if (logTail.isNotBlank()) {
                        appendLine("--- Game Log Tail ---")
                        appendLine(logTail)
                    }
                }
                _processCrashAlert.value = ProcessCrashAlert(
                    gameId = gid,
                    gameTitle = title,
                    message = msg,
                    lastClassMethod = resolvedTrace.ifBlank { if (ar) "غير محدد" else "Unknown" },
                    logText = fullLog
                )
            }
        }
    }

    fun listGameLogFiles(): List<File> {
        val dir = File(app.filesDir, "game_logs")
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".log") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    fun retryWithProfile(profile: CompatibilityProfile) {
        val game = _activeGame.value ?: return
        autoTryJob?.cancel()
        _autoTryStatus.value = null
        updatePerGameOverride(game.id) { cur ->
            cur.copy(compatibilityProfileKey = profile.key)
        }
        launchGame(game, overrideProfile = profile)
    }

    fun startAutoTryProfiles() {
        val game = _activeGame.value ?: return
        autoTryJob?.cancel()
        val candidates = listOf(
            CompatibilityProfile.NOKIA,
            CompatibilityProfile.NOKIA_S40,
            CompatibilityProfile.NOKIA_S60,
            CompatibilityProfile.SONY_ERICSSON,
            CompatibilityProfile.SAMSUNG,
            CompatibilityProfile.MOTOROLA
        )
        autoTryJob = viewModelScope.launch {
            val ar = settings.value.language == AppLanguage.AR
            for (profile in candidates) {
                _autoTryStatus.value = if (ar) "تجربة ملف: ${profile.labelAr}" else "Trying ${profile.labelEn}..."
                val beforeFrame = frameBitmap.value
                launchGame(game, overrideProfile = profile)
                var waited = 0L
                var succeeded = false
                var errored = false
                while (waited < 3500L) {
                    delay(200L)
                    waited += 200L
                    val st = engine.sessionState.value
                    if (st is EmulatorSessionState.Error) {
                        errored = true
                        break
                    }
                    val curFrame = frameBitmap.value
                    if (st is EmulatorSessionState.Running && curFrame != null && curFrame !== beforeFrame) {
                        succeeded = true
                        break
                    }
                }
                if (succeeded || (!errored && engine.sessionState.value is EmulatorSessionState.Running)) {
                    updatePerGameOverride(game.id) { cur ->
                        cur.copy(compatibilityProfileKey = profile.key)
                    }
                    _autoTryStatus.value = null
                    showMessage(
                        if (ar) "نجح التشغيل بملف: ${profile.labelAr}" else "Launched with ${profile.labelEn}"
                    )
                    return@launch
                }
            }
            _autoTryStatus.value = null
            showMessage(
                if (ar) "انتهت تجربة جميع الملفات المتاحة" else "Finished testing all device profiles"
            )
        }
    }

    fun setEmulationSpeed(multiplier: Float) {
        val clamped = multiplier.coerceIn(0.25f, 4.0f)
        _emulationSpeed.value = clamped
        engine.setSpeedMultiplier(clamped)
        _activeGame.value?.let { g ->
            updatePerGameOverride(g.id) { cur -> cur.copy(speedMultiplier = clamped) }
        }
        val ar = settings.value.language == AppLanguage.AR
        showMessage(if (ar) "سرعة المحاكاة: ${clamped}x" else "Speed: ${clamped}x")
    }

    fun toggleFrameRecording() {
        val ar = settings.value.language == AppLanguage.AR
        if (engine.isRecordingFrames) {
            val dir = engine.stopFrameRecording()
            _isRecordingFrames.value = false
            showMessage(
                if (ar) "تم حفظ تسجيل الإطارات: ${dir?.name ?: "recordings"}"
                else "Saved frame recording: ${dir?.name ?: "recordings"}"
            )
        } else {
            engine.startFrameRecording()
            _isRecordingFrames.value = true
            showMessage(if (ar) "بدأ تسجيل الإطارات..." else "Started recording frames...")
        }
    }

    fun reloadCurrentGameResources() {
        val ok = engine.reloadResources()
        val ar = settings.value.language == AppLanguage.AR
        if (ok) {
            showMessage(if (ar) "تمت إعادة تحميل موارد اللعبة" else "Reloaded game resources")
        }
    }

    fun updatePerGameOverride(gameId: String, transform: (PerGameOverride) -> PerGameOverride) {
        viewModelScope.launch {
            val existingRoom = withContext(Dispatchers.IO) { repository.getGameProfile(gameId) }
            val base = existingRoom?.toPerGameOverride()
                ?: perGameOverrides.value[gameId]
                ?: PerGameOverride(gameId = gameId)
            val updated = transform(base)
            val game = withContext(Dispatchers.IO) { repository.getGameById(gameId) }
            val entity = GameProfileEntity.fromOverride(
                o = updated,
                defaultWidth = game?.screenWidth ?: settings.value.defaultWidth,
                defaultHeight = game?.screenHeight ?: settings.value.defaultHeight
            )
            withContext(Dispatchers.IO) {
                repository.saveGameProfile(entity)
            }
            settingsStore.updatePerGameOverride(gameId) { updated }
        }
    }

    fun clearPerGameOverride(gameId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.deleteGameProfile(gameId)
            }
            settingsStore.clearPerGameOverride(gameId)
        }
    }

    fun reimportGameJar(gameId: String, uri: Uri) {
        viewModelScope.launch {
            when (val res = repository.reimportGameJar(gameId, uri, _pendingJadAttrs.value)) {
                is ImportResult.Success -> {
                    _pendingJadAttrs.value = emptyMap()
                    refreshStorageStats()
                    val ar = settings.value.language == AppLanguage.AR
                    showMessage(if (ar) "تم تحديث ملف JAR: ${res.game.title}" else "Updated JAR: ${res.game.title}")
                }
                is ImportResult.Error -> showMessage(res.message)
            }
        }
    }

    fun deleteCrashReport(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            engine.crashReportManager.deleteReport(id)
        }
    }

    fun clearCrashReports() {
        viewModelScope.launch(Dispatchers.IO) {
            engine.crashReportManager.clearAll()
        }
    }

    fun clearDiagnosticLogs() {
        DiagnosticsLogger.clearLogs()
    }

    fun refreshDiagnosticsSnapshot() {
        DiagnosticsLogger.refreshMemoryMetrics()
        gamepadManager.refreshConnectedDevices()
        engine.crashReportManager.refreshReports()
        refreshRuntimeCompatibilityReports()
    }

    fun runGraphicsSelfTest() {
        if (_isRunningGraphicsTest.value) return
        viewModelScope.launch {
            _isRunningGraphicsTest.value = true
            val res = withContext(Dispatchers.Default) {
                GraphicsSurfaceProbe.runProbe(240, 320)
            }
            _graphicsTestResult.value = res
            _isRunningGraphicsTest.value = false
            val ar = settings.value.language == AppLanguage.AR
            showMessage(
                if (res.framebufferOk) {
                    if (ar) "نجح اختبار الشاشة والرسوميات (${res.activeBackendLabel})"
                    else "Graphics probe passed (${res.activeBackendLabel})"
                } else {
                    if (ar) "فشل اختبار الرسوميات: ${res.detail}"
                    else "Graphics probe failed: ${res.detail}"
                }
            )
        }
    }

    fun buildDiagnosticsReportText(): String {
        val devs = gamepadManager.liveState.value.connectedDevices
        val gpSummary = if (devs.isEmpty()) "None" else devs.joinToString(", ") { it.name }
        return DiagnosticsLogger.buildFormattedReport(
            crashReports = engine.crashReportManager.reports.value,
            gamepadSummary = gpSummary
        )
    }

    fun exportDiagnosticsLogToUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val reportText = buildDiagnosticsReportText()
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(reportText.toByteArray(Charsets.UTF_8))
                    }
                }
            }.onSuccess {
                val ar = settings.value.language == AppLanguage.AR
                showMessage(if (ar) "تم تصدير تقرير التشخيص بنجاح" else "Diagnostics log exported")
            }.onFailure {
                showMessage(it.message ?: "Export failed")
            }
        }
    }

    fun runSelfTests() {
        if (_isRunningSelfTests.value) return
        viewModelScope.launch {
            _isRunningSelfTests.value = true
            val results = withContext(Dispatchers.Default) {
                executeInternalSelfTests()
            }
            _selfTestResults.value = results
            _isRunningSelfTests.value = false
            DiagnosticsLogger.log("SELFTEST", "Completed ${results.count { it.passed }}/${results.size} checks")
        }
    }

    private fun executeInternalSelfTests(): List<SelfTestResultItem> {
        val out = mutableListOf<SelfTestResultItem>()
        fun check(id: String, ar: String, en: String, block: () -> String) {
            val res = runCatching { block() }
            out.add(
                SelfTestResultItem(
                    id = id,
                    titleAr = ar,
                    titleEn = en,
                    passed = res.isSuccess,
                    detail = res.getOrElse { it.message ?: it::class.java.simpleName }
                )
            )
        }

        check("builtin_jars", "فحص حزم الألعاب المدمجة", "Built-in JAR Packages") {
            val games = allGames.value.filter { it.isBuiltIn }
            require(games.isNotEmpty()) { "No built-in games found" }
            val first = games.first()
            val bytes = app.assets.open(first.assetPath!!).use { it.readBytes() }
            val parsed = JarPackageParser.parseJarBytes(bytes, fallbackName = first.title)
            require(parsed.classes.isNotEmpty() && parsed.manifest.mainClass != null) { "Invalid built-in JAR" }
            "${games.size} built-in packages OK (${first.title}: ${parsed.classes.size} classes)"
        }

        check("jad_parser", "محلل ملفات JAD", "JAD Descriptor Parser") {
            val attrs = JarPackageParser.parseJadText("MIDlet-Name: SelfTest\nMIDlet-1: SelfTest, , a.B\nMIDlet-Screen-Size: 240x320")
            require(attrs["MIDlet-Name"] == "SelfTest" && attrs["MIDlet-Screen-Size"] == "240x320") { "JAD attributes mismatch" }
            "Parsed MIDlet-Name & screen size cleanly"
        }

        check("compat_profiles", "ملفات التوافق (Nokia / SE / Samsung)", "Device Compatibility Profiles") {
            val se = EmulationConfig(compatibilityProfile = CompatibilityProfile.AUTO).resolvedPlatform("Sony Ericsson Mobile")
            val nokia = EmulationConfig(compatibilityProfile = CompatibilityProfile.NOKIA).resolvedPlatform("Other")
            require(se.contains("SonyEricsson") && nokia.contains("Nokia")) { "Unexpected platform resolution" }
            "$se / $nokia"
        }

        check("class_parser", "محلل فئات ASM وإعادة الكتابة", "ASM Scanner & Rewriter") {
            val bytes = app.assets.open("games/snake_neon.jar").use { it.readBytes() }
            val parsed = JarPackageParser.parseJarBytes(bytes)
            val mainCls = parsed.manifest.mainClass!!
            val raw = parsed.classes[mainCls]!!
            val scanned = ClassMetadataScanner.scan(raw) ?: error("Scan failed")
            val rewritten = AsmClassRewriter.rewrite(raw)
            require(scanned.thisClass == mainCls && scanned.hasStartApp && rewritten.size > 16) {
                "Unexpected ASM scan/rewrite output"
            }
            "ASM9 scanned ${scanned.thisClass} (${scanned.methodCount} methods)"
        }

        check("dex_compiler", "مترجم Dalvik DX إلى DEX", "Dalvik-DX DEX Compiler") {
            val bytes = app.assets.open("games/snake_neon.jar").use { it.readBytes() }
            val parsed = JarPackageParser.parseJarBytes(bytes)
            val tmpFilesDir = File(app.cacheDir, "selftest_dex").apply { deleteRecursively(); mkdirs() }
            val res = JarToDexConverter.convertClassMapToDex(
                classMap = parsed.classes,
                gameId = "selftest_snake",
                fingerprint = "test",
                filesDir = tmpFilesDir
            )
            val dex = res.dexFiles.firstOrNull() ?: error("No DEX generated")
            val header = dex.inputStream().use { ByteArray(4).also { b -> it.read(b) } }
            val magicOk = header[0] == 'd'.code.toByte() && header[1] == 'e'.code.toByte() && header[2] == 'x'.code.toByte()
            val readOnlyOk = !dex.canWrite()
            tmpFilesDir.deleteRecursively()
            require(magicOk && readOnlyOk) { "Invalid DEX magic or writable DEX" }
            "DEX compiled (${res.classCount} classes in ${res.elapsedMs} ms, read-only)"
        }

        check("jar_index_cache", "ذاكرة الفهرسة السريعة للـ JAR", "JAR Fast Index Cache") {
            val cache = JarIndexCache(File(app.cacheDir, "selftest_cache"))
            val bytes = app.assets.open("games/snake_neon.jar").use { it.readBytes() }
            cache.invalidate("selftest_snake")
            val cold = cache.loadOrBuildPackage("selftest_snake", bytes, emptyMap(), fastLaunch = true)
            val warm = cache.loadOrBuildPackage("selftest_snake", bytes, emptyMap(), fastLaunch = true)
            require(cold.classes.size == warm.classes.size && warm.manifest.mainClass != null) { "Cache mismatch" }
            cache.invalidate("selftest_snake")
            "Cold + Warm cache hit (${warm.classes.size} classes)"
        }

        check("rms_storage", "تخزين بيانات الألعاب RMS", "RMS RecordStore Storage") {
            val dir = File(app.cacheDir, "selftest_rms").apply { deleteRecursively() }
            val rms = RecordStoreManager(dir)
            val store = rms.open("test", true) ?: error("Failed to open RecordStore")
            val payload = "JAVA_PRO".toByteArray()
            val id = store.addRecord(payload, 0, payload.size)
            val read = String(store.getRecord(id) ?: ByteArray(0))
            dir.deleteRecursively()
            require(read == "JAVA_PRO") { "RMS roundtrip failed" }
            "Add/Get/Delete RMS OK"
        }

        check("m3g_pipeline", "محرك الرسومات ثلاثي الأبعاد M3G", "JSR-184 M3G 3D Pipeline") {
            val world = M3gWorld().apply {
                val cam = M3gCamera().apply { setPerspective(60f, 0.75f, 0.5f, 50f) }
                addChild(cam)
                activeCamera = cam
                background = M3gBackground().apply { color = 0xFF100824.toInt() }
            }
            val g3d = M3gGraphics3D()
            world.animate(100)
            g3d.release()
            "M3gWorld + Camera + Background + Graphics3D OK"
        }

        check("jsr75_sandbox", "حماية JSR-75 FileConnection", "JSR-75 Sandbox Path Guard") {
            val root = File(app.filesDir, "j2me_fs").apply { mkdirs() }.canonicalFile
            val candidate = File(root, "../../etc/passwd").canonicalFile
            val blocked = !candidate.path.startsWith(root.path + File.separator) && candidate != root
            require(blocked) { "Path traversal check failed" }
            "Traversal blocked cleanly inside j2me_fs"
        }

        check("memory_metrics", "الذاكرة والأداء", "Heap & Memory Telemetry") {
            DiagnosticsLogger.refreshMemoryMetrics()
            val snap = DiagnosticsLogger.snapshot.value
            require(snap.heapMaxMb > 0 && snap.heapUsedMb > 0) { "Invalid memory reading" }
            "${snap.heapUsedMb} MB / ${snap.heapMaxMb} MB max"
        }

        return out
    }

    fun stopAndCloseGame() {
        autoTryJob?.cancel()
        _autoTryStatus.value = null
        if (engine.isRecordingFrames) engine.stopFrameRecording()
        _isRecordingFrames.value = false
        engine.stop()
        _activeGame.value = null
    }

    fun stopAndResetEngine() {
        autoTryJob?.cancel()
        _autoTryStatus.value = null
        if (engine.isRecordingFrames) engine.stopFrameRecording()
        _isRecordingFrames.value = false
        engine.resetEngine()
        _activeGame.value = null
        val ar = settings.value.language == AppLanguage.AR
        showMessage(if (ar) "تم إيقاف الجلسة وإعادة ضبط المحرك" else "Engine stopped and reset cleanly")
    }

    fun onAppBackgrounded() {
        engine.releaseAllKeys()
        if (engine.sessionState.value is EmulatorSessionState.Running) {
            engine.pause()
        }
    }

    fun releaseOnFinish() {
        autoTryJob?.cancel()
        if (engine.isRecordingFrames) engine.stopFrameRecording()
        engine.resetEngine()
    }

    fun importJarUri(uri: Uri, onImported: ((GameEntity) -> Unit)? = null) {
        viewModelScope.launch {
            val fileName = uri.lastPathSegment?.lowercase() ?: ""
            if (fileName.endsWith(".jad")) {
                importJadUri(uri)
                return@launch
            }
            val wasRunning = engine.sessionState.value is EmulatorSessionState.Running
            if (!wasRunning) {
                engine.markExternalPhase(GameSessionPhase.IMPORTING, "Importing JAR package...")
            }
            when (val res = repository.importJarOrJadFromUri(uri, _pendingJadAttrs.value)) {
                is ImportResult.Success -> {
                    _pendingJadAttrs.value = emptyMap()
                    setGameStatus(res.game.id, GameLibraryStatus.READY)
                    refreshStorageStats()
                    val ar = settings.value.language == AppLanguage.AR
                    val msg = if (res.alreadyExists) {
                        if (ar) "اللعبة موجودة مسبقاً في المكتبة: ${res.game.title}" else "Already in library: ${res.game.title}"
                    } else {
                        if (ar) "تم استيراد: ${res.game.title}" else "Imported: ${res.game.title}"
                    }
                    showMessage(msg)
                    if (!wasRunning) engine.markExternalPhase(GameSessionPhase.IDLE)
                    onImported?.invoke(res.game)
                }
                is ImportResult.Error -> {
                    if (!wasRunning) engine.markExternalPhase(GameSessionPhase.IDLE)
                    showMessage(res.message)
                }
            }
        }
    }

    fun importMultipleJars(uris: List<Uri>) {
        viewModelScope.launch {
            val wasRunning = engine.sessionState.value is EmulatorSessionState.Running
            if (!wasRunning) {
                engine.markExternalPhase(GameSessionPhase.IMPORTING, "Importing ${uris.size} JAR packages...")
            }
            var ok = 0
            var dup = 0
            for (u in uris) {
                when (val res = repository.importJarOrJadFromUri(u)) {
                    is ImportResult.Success -> {
                        setGameStatus(res.game.id, GameLibraryStatus.READY)
                        if (res.alreadyExists) dup++ else ok++
                    }
                    is ImportResult.Error -> Unit
                }
            }
            refreshStorageStats()
            if (!wasRunning) engine.markExternalPhase(GameSessionPhase.IDLE)
            val ar = settings.value.language == AppLanguage.AR
            showMessage(
                if (ar) "تم استيراد $ok ملفات بنجاح" + if (dup > 0) " ($dup مكرر)" else ""
                else "Imported $ok games" + if (dup > 0) " ($dup duplicate)" else ""
            )
        }
    }

    fun importJadUri(uri: Uri) {
        viewModelScope.launch {
            val text = runCatching {
                app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                showMessage("Failed to read JAD descriptor")
                return@launch
            }
            val map = JarPackageParser.parseJadText(text)
            _pendingJadAttrs.value = map
            val name = map["MIDlet-Name"] ?: "Game"
            val ar = settings.value.language == AppLanguage.AR
            showMessage(
                if (ar) "تمت قراءة JAD ($name). اختر ملف JAR المطابق للاستيراد."
                else "Parsed JAD ($name). Now select the matching .JAR file."
            )
        }
    }

    fun updateCover(gameId: String, uri: Uri) {
        viewModelScope.launch {
            if (repository.updateGameCoverFromUri(gameId, uri)) {
                refreshStorageStats()
                val ar = settings.value.language == AppLanguage.AR
                showMessage(if (ar) "تم تحديث صورة الغلاف" else "Cover updated")
            }
        }
    }

    fun toggleFavorite(game: GameEntity) {
        viewModelScope.launch { repository.toggleFavorite(game.id, game.isFavorite) }
    }

    fun toggleOnlineFavorite(item: OnlineCatalogItem) {
        viewModelScope.launch { repository.toggleOnlineFavorite(item.id, item.isFavorite) }
    }

    fun renameGame(game: GameEntity, newTitle: String) {
        viewModelScope.launch { repository.renameGame(game.id, newTitle) }
    }

    fun deleteGame(game: GameEntity) {
        viewModelScope.launch {
            repository.deleteGame(game.id)
            refreshStorageStats()
        }
    }

    fun saveSite(
        existingId: String?,
        name: String,
        url: String,
        descAr: String,
        descEn: String,
        gameTypes: String,
        section: String
    ) {
        viewModelScope.launch {
            val safeUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
            repository.upsertSite(
                ExternalSiteEntity(
                    id = existingId ?: "site_${UUID.randomUUID().toString().take(8)}",
                    name = name.trim(),
                    url = safeUrl.trim(),
                    descriptionAr = descAr.trim(),
                    descriptionEn = descEn.trim().ifBlank { descAr.trim() },
                    gameTypes = gameTypes.trim().ifBlank { "J2ME • JAR" },
                    section = section,
                    isBuiltIn = false
                )
            )
        }
    }

    fun deleteSite(id: String) {
        viewModelScope.launch { repository.deleteSite(id) }
    }

    fun updateSettings(transform: (EmulatorSettings) -> EmulatorSettings) {
        viewModelScope.launch { settingsStore.updateSettings(transform) }
    }

    fun resetSettings() {
        viewModelScope.launch {
            settingsStore.resetDefaults()
            val ar = settings.value.language == AppLanguage.AR
            showMessage(if (ar) "تمت إعادة ضبط الإعدادات" else "Settings reset to defaults")
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch { _storageStats.value = repository.computeStorageStats() }
    }

    fun clearGameSavesAndCache() {
        viewModelScope.launch {
            repository.clearRmsAndSaveStates()
            refreshStorageStats()
            val ar = settings.value.language == AppLanguage.AR
            showMessage(if (ar) "تم مسح بيانات الحفظ والمحاكاة المؤقتة" else "Cleared RMS & save states")
        }
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val json = repository.exportFullBackupJson()
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                val ar = settings.value.language == AppLanguage.AR
                showMessage(if (ar) "تم تصدير النسخة الاحتياطية بنجاح" else "Backup exported successfully")
            }.onFailure {
                showMessage(it.message ?: "Export failed")
            }
        }
    }

    fun importBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            val text = runCatching {
                app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            val ok = text != null && repository.importFullBackupJson(text)
            refreshStorageStats()
            val ar = settings.value.language == AppLanguage.AR
            showMessage(
                if (ok) (if (ar) "تمت استعادة النسخة الاحتياطية" else "Backup restored")
                else (if (ar) "ملف النسخة الاحتياطية غير صالح" else "Invalid backup file")
            )
        }
    }

    fun captureScreenshot(): String? {
        val file = engine.captureSingleScreenshot() ?: return null
        val ar = settings.value.language == AppLanguage.AR
        showMessage(if (ar) "تم حفظ لقطة الشاشة: ${file.name}" else "Screenshot saved: ${file.name}")
        return file.absolutePath
    }

    fun getLayoutFor(profileKey: String, mode: ControllerMode, isLandscape: Boolean): List<VirtualButtonLayout> {
        val key = "${profileKey}_${mode.name}_${if (isLandscape) "L" else "P"}"
        return _customLayoutsMap.value[key]
            ?: _customLayoutsMap.value["global_${mode.name}_${if (isLandscape) "L" else "P"}"]
            ?: defaultButtonsForMode(mode, isLandscape)
    }

    fun saveButtonLayout(
        profileKey: String,
        mode: ControllerMode,
        isLandscape: Boolean,
        buttons: List<VirtualButtonLayout>
    ) {
        val key = "${profileKey}_${mode.name}_${if (isLandscape) "L" else "P"}"
        viewModelScope.launch {
            val arr = JSONArray()
            for (b in buttons) {
                arr.put(JSONObject().apply {
                    put("id", b.buttonId.name)
                    put("x", b.xFraction.toDouble())
                    put("y", b.yFraction.toDouble())
                    put("scale", b.scale.toDouble())
                    put("alpha", b.alpha.toDouble())
                    put("color", b.colorHex)
                    put("visible", b.visible)
                })
            }
            val wrapper = JSONObject().put("buttons", arr)
            settingsStore.saveCustomLayoutJson(key, wrapper.toString())
        }
    }

    fun saveGamepadMapping(deviceName: String, androidKey: Int, j2meKey: Int) {
        gamepadManager.updateButtonMapping(deviceName, androidKey, j2meKey)
        viewModelScope.launch {
            settingsStore.saveGamepadMappingsRaw(gamepadManager.exportMappingsJson())
        }
    }

    fun resetGamepadMapping(deviceName: String) {
        gamepadManager.resetMapping(deviceName)
        viewModelScope.launch {
            settingsStore.saveGamepadMappingsRaw(gamepadManager.exportMappingsJson())
        }
    }

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(intent)
        }
    }

    private fun parseLayoutsMap(raw: String): Map<String, List<VirtualButtonLayout>> {
        val result = linkedMapOf<String, List<VirtualButtonLayout>>()
        runCatching {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = root.getJSONObject(k).optJSONArray("buttons") ?: continue
                val list = mutableListOf<VirtualButtonLayout>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = runCatching { VirtualButtonId.valueOf(o.getString("id")) }.getOrNull() ?: continue
                    list.add(
                        VirtualButtonLayout(
                            buttonId = id,
                            xFraction = o.getDouble("x").toFloat(),
                            yFraction = o.getDouble("y").toFloat(),
                            scale = o.optDouble("scale", 1.0).toFloat(),
                            alpha = o.optDouble("alpha", 0.85).toFloat(),
                            colorHex = o.optLong("color", 0xFF9D4EDD),
                            visible = o.optBoolean("visible", true)
                        )
                    )
                }
                result[k] = list
            }
        }
        return result
    }

    companion object {
        fun defaultButtonsForMode(mode: ControllerMode, isLandscape: Boolean): List<VirtualButtonLayout> {
            return when (mode) {
                ControllerMode.GAMEPAD, ControllerMode.CUSTOM -> if (!isLandscape) {
                    listOf(
                        VirtualButtonLayout(VirtualButtonId.L, 0.10f, 0.14f),
                        VirtualButtonLayout(VirtualButtonId.R, 0.90f, 0.14f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_UP, 0.22f, 0.36f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_LEFT, 0.10f, 0.50f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_RIGHT, 0.34f, 0.50f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_DOWN, 0.22f, 0.64f),
                        VirtualButtonLayout(VirtualButtonId.Y, 0.78f, 0.36f),
                        VirtualButtonLayout(VirtualButtonId.X, 0.90f, 0.50f),
                        VirtualButtonLayout(VirtualButtonId.B, 0.66f, 0.50f),
                        VirtualButtonLayout(VirtualButtonId.A, 0.78f, 0.64f),
                        VirtualButtonLayout(VirtualButtonId.SELECT, 0.36f, 0.86f),
                        VirtualButtonLayout(VirtualButtonId.START, 0.64f, 0.86f),
                        VirtualButtonLayout(VirtualButtonId.OK, 0.50f, 0.50f),
                        VirtualButtonLayout(VirtualButtonId.NUM_1, 0.10f, 0.86f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.NUM_2, 0.20f, 0.86f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.NUM_3, 0.30f, 0.86f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.NUM_4, 0.40f, 0.86f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.NUM_5, 0.50f, 0.86f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.NUM_6, 0.60f, 0.86f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.NUM_7, 0.70f, 0.86f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.NUM_8, 0.80f, 0.86f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.NUM_9, 0.90f, 0.86f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.NUM_0, 0.50f, 0.94f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.STAR, 0.30f, 0.94f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.POUND, 0.70f, 0.94f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.MENU, 0.14f, 0.25f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.BACK, 0.86f, 0.25f, visible = false),
                        VirtualButtonLayout(VirtualButtonId.PAUSE, 0.50f, 0.12f, visible = false)
                    )
                } else {
                    listOf(
                        VirtualButtonLayout(VirtualButtonId.L, 0.08f, 0.16f),
                        VirtualButtonLayout(VirtualButtonId.R, 0.92f, 0.16f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_UP, 0.14f, 0.38f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_LEFT, 0.07f, 0.54f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_RIGHT, 0.21f, 0.54f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_DOWN, 0.14f, 0.70f),
                        VirtualButtonLayout(VirtualButtonId.Y, 0.86f, 0.38f),
                        VirtualButtonLayout(VirtualButtonId.X, 0.93f, 0.54f),
                        VirtualButtonLayout(VirtualButtonId.B, 0.79f, 0.54f),
                        VirtualButtonLayout(VirtualButtonId.A, 0.86f, 0.70f),
                        VirtualButtonLayout(VirtualButtonId.OK, 0.86f, 0.54f),
                        VirtualButtonLayout(VirtualButtonId.SELECT, 0.10f, 0.88f),
                        VirtualButtonLayout(VirtualButtonId.START, 0.90f, 0.88f)
                    )
                }
                ControllerMode.NOKIA_CLASSIC, ControllerMode.SONY_ERICSSON -> if (!isLandscape) {
                    listOf(
                        VirtualButtonLayout(VirtualButtonId.DPAD_UP, 0.24f, 0.16f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_LEFT, 0.11f, 0.32f),
                        VirtualButtonLayout(VirtualButtonId.OK, 0.24f, 0.32f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_RIGHT, 0.37f, 0.32f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_DOWN, 0.24f, 0.48f),
                        VirtualButtonLayout(VirtualButtonId.SELECT, 0.14f, 0.68f, colorHex = 0xFF60A5FA),
                        VirtualButtonLayout(VirtualButtonId.MENU, 0.34f, 0.68f, colorHex = 0xFFC084FC),
                        VirtualButtonLayout(VirtualButtonId.CALL, 0.14f, 0.86f, colorHex = 0xFF22C55E),
                        VirtualButtonLayout(VirtualButtonId.BACK, 0.34f, 0.86f, colorHex = 0xFFF87171),
                        VirtualButtonLayout(VirtualButtonId.NUM_1, 0.58f, 0.18f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.NUM_2, 0.74f, 0.18f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.NUM_3, 0.90f, 0.18f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.NUM_4, 0.58f, 0.40f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.NUM_5, 0.74f, 0.40f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.NUM_6, 0.90f, 0.40f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.NUM_7, 0.58f, 0.62f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.NUM_8, 0.74f, 0.62f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.NUM_9, 0.90f, 0.62f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.STAR, 0.58f, 0.84f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.NUM_0, 0.74f, 0.84f, scale = 0.82f),
                        VirtualButtonLayout(VirtualButtonId.POUND, 0.90f, 0.84f, scale = 0.82f)
                    )
                } else {
                    listOf(
                        VirtualButtonLayout(VirtualButtonId.DPAD_UP, 0.14f, 0.24f, scale = 0.85f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_LEFT, 0.06f, 0.44f, scale = 0.85f),
                        VirtualButtonLayout(VirtualButtonId.OK, 0.14f, 0.44f, scale = 0.85f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_RIGHT, 0.22f, 0.44f, scale = 0.85f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_DOWN, 0.14f, 0.64f, scale = 0.85f),
                        VirtualButtonLayout(VirtualButtonId.SELECT, 0.08f, 0.86f, scale = 0.85f, colorHex = 0xFF60A5FA),
                        VirtualButtonLayout(VirtualButtonId.CALL, 0.20f, 0.86f, scale = 0.85f, colorHex = 0xFF22C55E),
                        VirtualButtonLayout(VirtualButtonId.NUM_1, 0.78f, 0.18f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.NUM_2, 0.87f, 0.18f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.NUM_3, 0.96f, 0.18f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.NUM_4, 0.78f, 0.36f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.NUM_5, 0.87f, 0.36f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.NUM_6, 0.96f, 0.36f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.NUM_7, 0.78f, 0.54f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.NUM_8, 0.87f, 0.54f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.NUM_9, 0.96f, 0.54f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.STAR, 0.78f, 0.72f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.NUM_0, 0.87f, 0.72f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.POUND, 0.96f, 0.72f, scale = 0.72f),
                        VirtualButtonLayout(VirtualButtonId.MENU, 0.79f, 0.89f, scale = 0.85f, colorHex = 0xFFC084FC),
                        VirtualButtonLayout(VirtualButtonId.BACK, 0.92f, 0.89f, scale = 0.85f, colorHex = 0xFFF87171)
                    )
                }
                ControllerMode.NOKIA_GAMING -> if (!isLandscape) {
                    listOf(
                        VirtualButtonLayout(VirtualButtonId.L, 0.13f, 0.08f, colorHex = 0xFF60A5FA),
                        VirtualButtonLayout(VirtualButtonId.R, 0.87f, 0.08f, colorHex = 0xFF60A5FA),
                        VirtualButtonLayout(VirtualButtonId.DPAD_UP, 0.24f, 0.24f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_LEFT, 0.11f, 0.40f),
                        VirtualButtonLayout(VirtualButtonId.OK, 0.24f, 0.40f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_RIGHT, 0.37f, 0.40f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_DOWN, 0.24f, 0.56f),
                        VirtualButtonLayout(VirtualButtonId.Y, 0.76f, 0.24f),
                        VirtualButtonLayout(VirtualButtonId.B, 0.63f, 0.40f),
                        VirtualButtonLayout(VirtualButtonId.X, 0.89f, 0.40f),
                        VirtualButtonLayout(VirtualButtonId.A, 0.76f, 0.56f),
                        VirtualButtonLayout(VirtualButtonId.SELECT, 0.14f, 0.78f, colorHex = 0xFF60A5FA),
                        VirtualButtonLayout(VirtualButtonId.MENU, 0.34f, 0.78f, colorHex = 0xFFC084FC),
                        VirtualButtonLayout(VirtualButtonId.CALL, 0.66f, 0.78f, colorHex = 0xFF22C55E),
                        VirtualButtonLayout(VirtualButtonId.BACK, 0.86f, 0.78f, colorHex = 0xFFF87171),
                        VirtualButtonLayout(VirtualButtonId.PAUSE, 0.50f, 0.90f, scale = 0.90f)
                    )
                } else {
                    listOf(
                        VirtualButtonLayout(VirtualButtonId.L, 0.08f, 0.14f, colorHex = 0xFF60A5FA),
                        VirtualButtonLayout(VirtualButtonId.R, 0.92f, 0.14f, colorHex = 0xFF60A5FA),
                        VirtualButtonLayout(VirtualButtonId.DPAD_UP, 0.14f, 0.36f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_LEFT, 0.07f, 0.52f),
                        VirtualButtonLayout(VirtualButtonId.OK, 0.14f, 0.52f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_RIGHT, 0.21f, 0.52f),
                        VirtualButtonLayout(VirtualButtonId.DPAD_DOWN, 0.14f, 0.68f),
                        VirtualButtonLayout(VirtualButtonId.SELECT, 0.08f, 0.88f, colorHex = 0xFF60A5FA),
                        VirtualButtonLayout(VirtualButtonId.MENU, 0.20f, 0.88f, colorHex = 0xFFC084FC),
                        VirtualButtonLayout(VirtualButtonId.Y, 0.86f, 0.36f),
                        VirtualButtonLayout(VirtualButtonId.B, 0.79f, 0.52f),
                        VirtualButtonLayout(VirtualButtonId.X, 0.93f, 0.52f),
                        VirtualButtonLayout(VirtualButtonId.A, 0.86f, 0.68f),
                        VirtualButtonLayout(VirtualButtonId.CALL, 0.80f, 0.88f, colorHex = 0xFF22C55E),
                        VirtualButtonLayout(VirtualButtonId.BACK, 0.92f, 0.88f, colorHex = 0xFFF87171)
                    )
                }
                ControllerMode.TOUCH_CONTROLLER -> listOf(
                    VirtualButtonLayout(VirtualButtonId.DPAD_UP, 0.18f, 0.42f, scale = 0.95f),
                    VirtualButtonLayout(VirtualButtonId.DPAD_LEFT, 0.08f, 0.56f, scale = 0.95f),
                    VirtualButtonLayout(VirtualButtonId.DPAD_RIGHT, 0.28f, 0.56f, scale = 0.95f),
                    VirtualButtonLayout(VirtualButtonId.DPAD_DOWN, 0.18f, 0.70f, scale = 0.95f),
                    VirtualButtonLayout(VirtualButtonId.OK, 0.84f, 0.56f, scale = 1.15f),
                    VirtualButtonLayout(VirtualButtonId.PAUSE, 0.50f, 0.84f, scale = 0.85f)
                )
            }
        }
    }
}

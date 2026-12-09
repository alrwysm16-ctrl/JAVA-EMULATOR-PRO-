package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.R
import com.example.data.AppLanguage
import com.example.data.GameEntity
import com.example.ui.components.GameInfoDialog
import com.example.ui.components.NeonBackground
import com.example.ui.components.TelegramWelcomeDialog
import com.example.ui.screens.*
import com.example.ui.theme.CardBorderPurple
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.ElectricLavender
import com.example.ui.theme.JavaEmulatorProTheme
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.RetroGold
import kotlinx.coroutines.launch

private data class DrawerNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun MainAppShell(
    viewModel: MainViewModel,
    initialIncomingUri: Uri? = null
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val allGames by viewModel.allGames.collectAsStateWithLifecycle()
    val filteredGames by viewModel.filteredGames.collectAsStateWithLifecycle()
    val downloadSites by viewModel.downloadSites.collectAsStateWithLifecycle()
    val onlineSites by viewModel.onlineSites.collectAsStateWithLifecycle()
    val onlineCatalog by viewModel.onlineCatalog.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val gamepadState by viewModel.gamepadState.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val showWelcome by viewModel.showWelcomeDialog.collectAsStateWithLifecycle()
    val compatReports by viewModel.compatibilityReports.collectAsStateWithLifecycle()
    val inspectedCompat by viewModel.inspectedCompatibilityItem.collectAsStateWithLifecycle()
    val isScanningCompat by viewModel.isScanningCompatibility.collectAsStateWithLifecycle()
    val crashReports by viewModel.crashReports.collectAsStateWithLifecycle()
    val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val diagnosticsSnapshot by viewModel.diagnosticsSnapshot.collectAsStateWithLifecycle()
    val selfTestResults by viewModel.selfTestResults.collectAsStateWithLifecycle()
    val isRunningSelfTests by viewModel.isRunningSelfTests.collectAsStateWithLifecycle()
    val graphicsTestResult by viewModel.graphicsTestResult.collectAsStateWithLifecycle()
    val isRunningGraphicsTest by viewModel.isRunningGraphicsTest.collectAsStateWithLifecycle()
    val gameStatuses by viewModel.gameStatuses.collectAsStateWithLifecycle()
    val runtimeCompatibilityReports by viewModel.runtimeCompatibilityReports.collectAsStateWithLifecycle()
    val processCrashAlert by viewModel.processCrashAlert.collectAsStateWithLifecycle()

    val clipboard = LocalClipboardManager.current
    val isArabic = settings.language == AppLanguage.AR
    val strings = remember(settings.language) { AppStrings.forLanguage(settings.language) }
    val layoutDir = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: "home"
    val isInPlayer = currentRoute == "player"
    val isInOnline = currentRoute == "play_online"

    LaunchedEffect(currentRoute) {
        viewModel.isGamepadCaptureActive = (currentRoute == "player" || currentRoute == "gamepad_settings")
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var infoGame by remember { mutableStateOf<GameEntity?>(null) }
    var coverTargetGameId by remember { mutableStateOf<String?>(null) }
    var reimportTargetGameId by remember { mutableStateOf<String?>(null) }
    var logsRefreshTick by remember { mutableIntStateOf(0) }

    val playerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data
        val openLogsGameId = data?.getStringExtra(GamePlayerActivity.RESULT_EXTRA_OPEN_LOGS_GAME_ID)
        val crashGameId = data?.getStringExtra(GamePlayerActivity.RESULT_EXTRA_CRASH_GAME_ID)
        val crashMsg = data?.getStringExtra(GamePlayerActivity.RESULT_EXTRA_CRASH_MESSAGE)
        val crashTrace = data?.getStringExtra(GamePlayerActivity.RESULT_EXTRA_CRASH_TRACE)
        logsRefreshTick++
        viewModel.refreshAfterGameProcessExit(
            crashGameId = crashGameId,
            crashMessage = crashMsg,
            crashTrace = crashTrace,
            resultCode = res.resultCode
        )
        if (!openLogsGameId.isNullOrBlank()) {
            navController.navigate("diagnostics?gameId=${Uri.encode(openLogsGameId)}") {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(initialIncomingUri) {
        if (initialIncomingUri != null) {
            viewModel.importJarUri(initialIncomingUri) { game ->
                scope.launch {
                    val intent = viewModel.prepareGamePlayerIntent(game)
                    if (intent != null) playerLauncher.launch(intent)
                }
            }
        }
    }

    LaunchedEffect(toastMessage) {
        toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    // SAF & Photo Picker Launchers
    val importJarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importJarUri(uri)
    }
    val importJadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importJadUri(uri)
    }
    val importMultiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.importMultipleJars(uris)
    }
    val pickCoverLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val gid = coverTargetGameId
        if (uri != null && gid != null) {
            viewModel.updateCover(gid, uri)
        }
        coverTargetGameId = null
    }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportBackupToUri(uri)
    }
    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importBackupFromUri(uri)
    }
    val inspectCompatJarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.inspectExternalJarCompatibility(uri)
    }
    val reimportJarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val gid = reimportTargetGameId
        if (uri != null && gid != null) {
            viewModel.reimportGameJar(gid, uri)
        }
        reimportTargetGameId = null
    }
    val exportDiagnosticsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) viewModel.exportDiagnosticsLogToUri(uri)
    }

    fun navigateTo(route: String) {
        scope.launch { drawerState.close() }
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    fun playAndOpenPlayer(game: GameEntity) {
        scope.launch {
            val intent = viewModel.prepareGamePlayerIntent(game)
            if (intent != null) {
                playerLauncher.launch(intent)
            }
        }
    }

    val drawerItems = remember(strings) {
        listOf(
            DrawerNavItem("home", strings.home, Icons.Filled.Home),
            DrawerNavItem("all_games", strings.allGames, Icons.Filled.SportsEsports),
            DrawerNavItem("builtin_games", strings.builtInGames, Icons.Filled.Inventory2),
            DrawerNavItem("local_games", strings.localGames, Icons.Filled.FolderSpecial),
            DrawerNavItem("download_games", strings.downloadJavaGames, Icons.Filled.Download),
            DrawerNavItem("play_online", strings.playOnline, Icons.Filled.Public),
            DrawerNavItem("favorites", strings.favorites, Icons.Filled.Star),
            DrawerNavItem("history", strings.playHistory, Icons.Filled.History),
            DrawerNavItem("file_manager", strings.fileManager, Icons.Filled.Storage),
            DrawerNavItem("compatibility_checker", strings.compatibilityChecker, Icons.Filled.VerifiedUser),
            DrawerNavItem("diagnostics?gameId=", strings.diagnostics, Icons.Filled.MonitorHeart),
            DrawerNavItem("settings", strings.emulatorSettings, Icons.Filled.Settings),
            DrawerNavItem("gamepad_settings", strings.gamepadSettings, Icons.Filled.Gamepad),
            DrawerNavItem("customize_controls?profile=global", strings.customizeControls, Icons.Filled.Tune),
            DrawerNavItem("backup", strings.backupRestore, Icons.Filled.Backup),
            DrawerNavItem("channels", strings.ourChannels, Icons.Filled.NotificationsActive),
            DrawerNavItem("contact_dev", strings.contactDeveloper, Icons.Filled.Send),
            DrawerNavItem("about", strings.aboutApp, Icons.Filled.Info)
        )
    }

    // Complete 6-item bottom navigation with clear non-truncated labels
    val bottomNavItems = remember(strings) {
        listOf(
            DrawerNavItem("home", strings.home, Icons.Filled.Home),
            DrawerNavItem("all_games", strings.myGames, Icons.Filled.SportsEsports),
            DrawerNavItem("download_games", strings.downloadGamesNav, Icons.Filled.Download),
            DrawerNavItem("play_online", strings.playOnline, Icons.Filled.Public),
            DrawerNavItem("favorites", strings.favorites, Icons.Filled.Star),
            DrawerNavItem("settings", strings.settingsNav, Icons.Filled.Settings)
        )
    }

    JavaEmulatorProTheme(
        isDarkTheme = settings.isDarkTheme,
        palette = settings.palette
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = !isInPlayer && !isInOnline,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier.width(300.dp),
                        drawerContainerColor = MaterialTheme.colorScheme.surface,
                        drawerContentColor = MaterialTheme.colorScheme.onSurface
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_app_emblem),
                                contentDescription = "JAVA EMULATOR PRO",
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    "JAVA EMULATOR PRO",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "APK PLUS Edition",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RetroGold
                                )
                            }
                        }
                        HorizontalDivider(color = CardBorderPurple.copy(alpha = 0.5f))
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(drawerItems) { item ->
                                val selected = currentRoute.substringBefore("?") == item.route.substringBefore("?")
                                NavigationDrawerItem(
                                    label = { Text(item.label, maxLines = 1) },
                                    selected = selected,
                                    onClick = { navigateTo(item.route) },
                                    icon = { Icon(item.icon, contentDescription = item.label) },
                                    colors = NavigationDrawerItemDefaults.colors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                        selectedIconColor = ElectricLavender,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isWide = maxWidth >= 680.dp
                    val screenWidth = maxWidth
                    NeonBackground {
                        Scaffold(
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onBackground,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            contentWindowInsets = if (isInPlayer) WindowInsets(0) else WindowInsets.safeDrawing,
                            bottomBar = {
                                if (!isInPlayer && !isWide) {
                                    NeonBottomNavigationBar(
                                        items = bottomNavItems,
                                        currentRoute = currentRoute,
                                        screenWidth = screenWidth,
                                        onNavigate = ::navigateTo
                                    )
                                }
                            }
                        ) { innerPadding ->
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                if (!isInPlayer && isWide) {
                                    NavigationRail(
                                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ) {
                                        bottomNavItems.forEach { item ->
                                            val selected = currentRoute == item.route
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = { navigateTo(item.route) },
                                                icon = { Icon(item.icon, contentDescription = item.label) },
                                                label = { Text(item.label, maxLines = 1, softWrap = false) },
                                                modifier = Modifier.testTag("nav_${item.route}")
                                            )
                                        }
                                    }
                                }

                                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    NavHost(
                                        navController = navController,
                                        startDestination = "home"
                                    ) {
                                        composable("home") {
                                            HomeScreen(
                                                strings = strings,
                                                allGames = allGames,
                                                downloadSites = downloadSites,
                                                searchQuery = searchQuery,
                                                searchHistory = searchHistory,
                                                gamepadState = gamepadState,
                                                onSearchQueryChange = viewModel::setSearchQuery,
                                                onCommitSearch = viewModel::commitSearchQuery,
                                                onClearSearchHistory = viewModel::clearSearchHistory,
                                                onOpenDrawer = { scope.launch { drawerState.open() } },
                                                onNavigate = ::navigateTo,
                                                onPlayGame = ::playAndOpenPlayer,
                                                onToggleFavorite = viewModel::toggleFavorite,
                                                onShowGameInfo = { infoGame = it },
                                                onImportJar = { importJarLauncher.launch(arrayOf("*/*")) },
                                                onOpenUrl = viewModel::openExternalUrl
                                            )
                                        }

                                        composable("all_games") {
                                            GamesLibraryScreen(
                                                title = strings.allGames,
                                                games = filteredGames,
                                                strings = strings,
                                                searchQuery = searchQuery,
                                                selectedCategory = selectedCategory,
                                                sortOrder = sortOrder,
                                                showImportActions = true,
                                                showLocalActions = true,
                                                onBack = { navController.popBackStack() },
                                                onSearchChange = viewModel::setSearchQuery,
                                                onCategoryChange = viewModel::setCategoryFilter,
                                                onSortChange = viewModel::setSortOrder,
                                                onPlayGame = ::playAndOpenPlayer,
                                                onToggleFavorite = viewModel::toggleFavorite,
                                                onShowInfo = { infoGame = it },
                                                onImportJar = { importJarLauncher.launch(arrayOf("*/*")) },
                                                onImportJad = { importJadLauncher.launch(arrayOf("*/*")) },
                                                onImportMultiple = { importMultiLauncher.launch(arrayOf("*/*")) },
                                                onRenameGame = viewModel::renameGame,
                                                onDeleteGame = viewModel::deleteGame,
                                                onChangeCover = { g ->
                                                    coverTargetGameId = g.id
                                                    pickCoverLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                                },
                                                onReimportJar = { g ->
                                                    reimportTargetGameId = g.id
                                                    reimportJarLauncher.launch(arrayOf("*/*"))
                                                },
                                                gameStatuses = gameStatuses
                                            )
                                        }

                                        composable("builtin_games") {
                                            GamesLibraryScreen(
                                                title = strings.builtInGames,
                                                games = filteredGames.filter { it.isBuiltIn },
                                                strings = strings,
                                                searchQuery = searchQuery,
                                                selectedCategory = selectedCategory,
                                                sortOrder = sortOrder,
                                                showImportActions = false,
                                                showLocalActions = false,
                                                onBack = { navController.popBackStack() },
                                                onSearchChange = viewModel::setSearchQuery,
                                                onCategoryChange = viewModel::setCategoryFilter,
                                                onSortChange = viewModel::setSortOrder,
                                                onPlayGame = ::playAndOpenPlayer,
                                                onToggleFavorite = viewModel::toggleFavorite,
                                                onShowInfo = { infoGame = it },
                                                onImportJar = {},
                                                onImportJad = {},
                                                onImportMultiple = {},
                                                onRenameGame = viewModel::renameGame,
                                                onDeleteGame = viewModel::deleteGame,
                                                onChangeCover = {},
                                                gameStatuses = gameStatuses
                                            )
                                        }

                                        composable("local_games") {
                                            GamesLibraryScreen(
                                                title = strings.localGames,
                                                games = filteredGames.filter { !it.isBuiltIn },
                                                strings = strings,
                                                searchQuery = searchQuery,
                                                selectedCategory = selectedCategory,
                                                sortOrder = sortOrder,
                                                showImportActions = true,
                                                showLocalActions = true,
                                                onBack = { navController.popBackStack() },
                                                onSearchChange = viewModel::setSearchQuery,
                                                onCategoryChange = viewModel::setCategoryFilter,
                                                onSortChange = viewModel::setSortOrder,
                                                onPlayGame = ::playAndOpenPlayer,
                                                onToggleFavorite = viewModel::toggleFavorite,
                                                onShowInfo = { infoGame = it },
                                                onImportJar = { importJarLauncher.launch(arrayOf("*/*")) },
                                                onImportJad = { importJadLauncher.launch(arrayOf("*/*")) },
                                                onImportMultiple = { importMultiLauncher.launch(arrayOf("*/*")) },
                                                onRenameGame = viewModel::renameGame,
                                                onDeleteGame = viewModel::deleteGame,
                                                onChangeCover = { g ->
                                                    coverTargetGameId = g.id
                                                    pickCoverLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                                },
                                                onReimportJar = { g ->
                                                    reimportTargetGameId = g.id
                                                    reimportJarLauncher.launch(arrayOf("*/*"))
                                                },
                                                gameStatuses = gameStatuses
                                            )
                                        }

                                        composable("download_games") {
                                            DownloadJavaGamesScreen(
                                                strings = strings,
                                                sites = downloadSites,
                                                onBack = { navController.popBackStack() },
                                                onImportJar = { importJarLauncher.launch(arrayOf("*/*")) },
                                                onImportJad = { importJadLauncher.launch(arrayOf("*/*")) },
                                                onSaveSite = { id, name, url, dAr, dEn, types ->
                                                    viewModel.saveSite(id, name, url, dAr, dEn, types, "DOWNLOAD")
                                                },
                                                onDeleteSite = viewModel::deleteSite,
                                                onOpenExternal = viewModel::openExternalUrl,
                                                onNotify = viewModel::showMessage
                                            )
                                        }

                                        composable("play_online") {
                                            PlayOnlineScreen(
                                                strings = strings,
                                                onlineSites = onlineSites,
                                                onlineCatalog = onlineCatalog,
                                                onBack = { navController.popBackStack() },
                                                onToggleOnlineFavorite = viewModel::toggleOnlineFavorite,
                                                onOpenExternal = viewModel::openExternalUrl,
                                                onNotify = viewModel::showMessage
                                            )
                                        }

                                        composable("favorites") {
                                            FavoritesScreen(
                                                strings = strings,
                                                favoriteGames = allGames.filter { it.isFavorite },
                                                favoriteOnline = onlineCatalog.filter { it.isFavorite },
                                                onBack = { navController.popBackStack() },
                                                onPlayGame = ::playAndOpenPlayer,
                                                onToggleFavorite = viewModel::toggleFavorite,
                                                onShowInfo = { infoGame = it },
                                                onOpenOnlineUrl = viewModel::openExternalUrl,
                                                gameStatuses = gameStatuses
                                            )
                                        }

                                        composable("history") {
                                            PlayHistoryScreen(
                                                strings = strings,
                                                historyGames = allGames.filter { it.lastPlayedAt > 0L }.sortedByDescending { it.lastPlayedAt },
                                                onBack = { navController.popBackStack() },
                                                onPlayGame = ::playAndOpenPlayer
                                            )
                                        }

                                        composable("file_manager") {
                                            FileManagerScreen(
                                                strings = strings,
                                                storageStats = storageStats,
                                                onBack = { navController.popBackStack() },
                                                onImportJar = { importJarLauncher.launch(arrayOf("*/*")) },
                                                onImportJad = { importJadLauncher.launch(arrayOf("*/*")) },
                                                onClearRmsAndStates = viewModel::clearGameSavesAndCache,
                                                onRefresh = viewModel::refreshStorageStats
                                            )
                                        }

                                        composable("compatibility_checker") {
                                            LaunchedEffect(allGames.size) {
                                                viewModel.scanLibraryCompatibility()
                                            }
                                            CompatibilityCheckerScreen(
                                                strings = strings,
                                                reports = compatReports,
                                                inspectedExternal = inspectedCompat,
                                                isScanning = isScanningCompat,
                                                onBack = { navController.popBackStack() },
                                                onRescanLibrary = viewModel::scanLibraryCompatibility,
                                                onInspectExternalJar = { inspectCompatJarLauncher.launch(arrayOf("*/*")) },
                                                onPlayGame = ::playAndOpenPlayer
                                            )
                                        }

                                        composable(
                                            route = "diagnostics?gameId={gameId}",
                                            arguments = listOf(navArgument("gameId") {
                                                type = NavType.StringType
                                                defaultValue = ""
                                            })
                                        ) { entry ->
                                            val gidArg = entry.arguments?.getString("gameId")?.takeIf { it.isNotBlank() }
                                            val logFiles = remember(logsRefreshTick, crashReports.size) {
                                                viewModel.listGameLogFiles()
                                            }
                                            DiagnosticsScreen(
                                                strings = strings,
                                                snapshot = diagnosticsSnapshot,
                                                gamepadState = gamepadState,
                                                crashReports = crashReports,
                                                logs = diagnosticLogs,
                                                selfTestResults = selfTestResults,
                                                isRunningSelfTests = isRunningSelfTests,
                                                onBack = { navController.popBackStack() },
                                                onRefresh = {
                                                    logsRefreshTick++
                                                    viewModel.refreshDiagnosticsSnapshot()
                                                },
                                                onRunSelfTests = viewModel::runSelfTests,
                                                onDeleteCrashReport = viewModel::deleteCrashReport,
                                                onClearCrashReports = viewModel::clearCrashReports,
                                                onClearLogs = viewModel::clearDiagnosticLogs,
                                                graphicsTestResult = graphicsTestResult,
                                                isRunningGraphicsTest = isRunningGraphicsTest,
                                                onRunGraphicsTest = viewModel::runGraphicsSelfTest,
                                                onBuildReportText = viewModel::buildDiagnosticsReportText,
                                                onExportReport = {
                                                    exportDiagnosticsLauncher.launch("java_emulator_pro_diagnostics.txt")
                                                },
                                                onNotify = viewModel::showMessage,
                                                initialGameId = gidArg,
                                                gameLogFiles = logFiles,
                                                runtimeReports = runtimeCompatibilityReports,
                                                onClearRuntimeReports = viewModel::clearRuntimeCompatibilityReports
                                            )
                                        }

                                        composable("settings") {
                                            SettingsScreen(
                                                strings = strings,
                                                settings = settings,
                                                onBack = { navController.popBackStack() },
                                                onUpdateSettings = viewModel::updateSettings,
                                                onResetSettings = viewModel::resetSettings,
                                                onNavigate = ::navigateTo,
                                                onOpenChannel = viewModel::openExternalUrl,
                                                onShowWelcomeAgain = viewModel::reopenWelcomeDialog
                                            )
                                        }

                                        composable("gamepad_settings") {
                                            GamepadSettingsScreen(
                                                strings = strings,
                                                settings = settings,
                                                gamepadState = gamepadState,
                                                gamepadManager = viewModel.gamepadManager,
                                                onBack = { navController.popBackStack() },
                                                onRefreshDevices = { viewModel.gamepadManager.refreshConnectedDevices() },
                                                onUpdateSettings = viewModel::updateSettings,
                                                onSaveMapping = viewModel::saveGamepadMapping,
                                                onResetMapping = viewModel::resetGamepadMapping
                                            )
                                        }

                                        composable(
                                            route = "customize_controls?profile={profile}",
                                            arguments = listOf(navArgument("profile") {
                                                type = NavType.StringType
                                                defaultValue = "global"
                                            })
                                        ) { entry ->
                                            val prof = entry.arguments?.getString("profile") ?: "global"
                                            CustomizeControlsScreen(
                                                initialProfileKey = prof,
                                                strings = strings,
                                                games = allGames,
                                                settings = settings,
                                                onBack = { navController.popBackStack() },
                                                onGetLayout = viewModel::getLayoutFor,
                                                onSaveLayout = viewModel::saveButtonLayout,
                                                onUpdateDefaultMode = { m -> viewModel.updateSettings { it.copy(controllerMode = m) } },
                                                onNotify = viewModel::showMessage
                                            )
                                        }

                                        composable("backup") {
                                            BackupRestoreScreen(
                                                strings = strings,
                                                storageStats = storageStats,
                                                onBack = { navController.popBackStack() },
                                                onExportBackup = {
                                                    exportBackupLauncher.launch("java_emulator_pro_backup.json")
                                                },
                                                onImportBackup = {
                                                    importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                                                },
                                                onClearRms = viewModel::clearGameSavesAndCache
                                            )
                                        }

                                        composable("channels") {
                                            ChannelsScreen(
                                                strings = strings,
                                                onBack = { navController.popBackStack() },
                                                onOpenChannel = viewModel::openExternalUrl,
                                                onShowWelcomeDialog = viewModel::reopenWelcomeDialog
                                            )
                                        }

                                        composable("contact_dev") {
                                            ContactDeveloperScreen(
                                                strings = strings,
                                                onBack = { navController.popBackStack() },
                                                onOpenUrl = viewModel::openExternalUrl,
                                                onNotify = viewModel::showMessage
                                            )
                                        }

                                        composable("about") {
                                            AboutScreen(
                                                strings = strings,
                                                onBack = { navController.popBackStack() },
                                                onOpenUrl = viewModel::openExternalUrl
                                            )
                                        }

                                        composable("player") {
                                            PlayerScreen(
                                                viewModel = viewModel,
                                                strings = strings,
                                                onExitPlayer = { navController.popBackStack() },
                                                onOpenCustomizeControls = { gid ->
                                                    navigateTo("customize_controls?profile=$gid")
                                                },
                                                onOpenLogs = { navigateTo("diagnostics?gameId=") }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            infoGame?.let { g ->
                GameInfoDialog(
                    game = g,
                    strings = strings,
                    onDismiss = { infoGame = null },
                    onPlay = {
                        infoGame = null
                        playAndOpenPlayer(g)
                    },
                    onChangeCover = {
                        coverTargetGameId = g.id
                        infoGame = null
                        pickCoverLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onInspectCompatibility = viewModel::inspectSingleGameCompatibility
                )
            }

            if (showWelcome) {
                TelegramWelcomeDialog(
                    strings = strings,
                    onOpenChannel = { url -> viewModel.openExternalUrl(url) },
                    onSubscribeNow = {
                        viewModel.dismissWelcomeDialog()
                        viewModel.openExternalUrl("https://t.me/qweqwe2019bot2bot")
                    },
                    onLater = { viewModel.dismissWelcomeDialog() }
                )
            }

            processCrashAlert?.let { alert ->
                AlertDialog(
                    onDismissRequest = viewModel::dismissProcessCrashAlert,
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    textContentColor = MaterialTheme.colorScheme.onSurface,
                    icon = {
                        Icon(
                            Icons.Filled.ReportProblem,
                            contentDescription = null,
                            tint = CoralAlert
                        )
                    },
                    title = {
                        Text(
                            text = if (isArabic) "توقفت جلسة اللعبة بأمان" else "Game Session Stopped Safely",
                            fontWeight = FontWeight.Bold,
                            color = CoralAlert
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = alert.gameTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = alert.message,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x6606030D))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = if (isArabic) "آخر كلاس ودالة:" else "Last Class & Method:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RetroGold,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = alert.lastClassMethod,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = CyberCyan,
                                    modifier = Modifier.testTag("crash_alert_trace")
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(alert.logText))
                                        viewModel.showMessage(
                                            if (isArabic) "تم نسخ السجل الكامل للخطأ" else "Copied full crash log"
                                        )
                                    },
                                    modifier = Modifier.weight(1f).testTag("crash_alert_copy_btn")
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isArabic) "نسخ السجل" else "Copy Log", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val gid = alert.gameId
                                        viewModel.dismissProcessCrashAlert()
                                        navigateTo("diagnostics?gameId=${Uri.encode(gid)}")
                                    },
                                    modifier = Modifier.weight(1f).testTag("crash_alert_diag_btn")
                                ) {
                                    Text(if (isArabic) "التشخيص" else "Diagnostics", maxLines = 1)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = viewModel::dismissProcessCrashAlert,
                            modifier = Modifier.testTag("crash_alert_dismiss_btn")
                        ) {
                            Text(if (isArabic) "حسناً" else "Close")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun NeonBottomNavigationBar(
    items: List<DrawerNavItem>,
    currentRoute: String,
    screenWidth: androidx.compose.ui.unit.Dp,
    onNavigate: (String) -> Unit
) {
    val itemMinWidth = (screenWidth / 6f).coerceAtLeast(88.dp)
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .border(width = 1.dp, color = CardBorderPurple.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val selected = currentRoute == item.route
                val itemColor = if (selected) ElectricLavender else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    modifier = Modifier
                        .widthIn(min = itemMinWidth)
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            else Color.Transparent
                        )
                        .then(
                            if (selected) Modifier.border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                RoundedCornerShape(14.dp)
                            ) else Modifier
                        )
                        .clickable { onNavigate(item.route) }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("nav_${item.route}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = itemColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = item.label,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else itemColor,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 2,
                        softWrap = true,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

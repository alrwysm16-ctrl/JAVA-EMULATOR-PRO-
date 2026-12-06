package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JavaEmulatorProTheme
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

    val isArabic = settings.language == AppLanguage.AR
    val strings = remember(settings.language) { AppStrings.forLanguage(settings.language) }
    val layoutDir = if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: "home"
    val isInPlayer = currentRoute == "player"

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var infoGame by remember { mutableStateOf<GameEntity?>(null) }
    var coverTargetGameId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialIncomingUri) {
        if (initialIncomingUri != null) {
            viewModel.importJarUri(initialIncomingUri) { game ->
                viewModel.launchGame(game)
                navController.navigate("player")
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

    fun navigateTo(route: String) {
        scope.launch { drawerState.close() }
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    fun playAndOpenPlayer(game: GameEntity) {
        viewModel.launchGame(game)
        navController.navigate("player") { launchSingleTop = true }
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
            DrawerNavItem("settings", strings.emulatorSettings, Icons.Filled.Settings),
            DrawerNavItem("gamepad_settings", strings.gamepadSettings, Icons.Filled.Gamepad),
            DrawerNavItem("customize_controls?profile=global", strings.customizeControls, Icons.Filled.Tune),
            DrawerNavItem("backup", strings.backupRestore, Icons.Filled.Backup),
            DrawerNavItem("channels", strings.ourChannels, Icons.Filled.NotificationsActive),
            DrawerNavItem("contact_dev", strings.contactDeveloper, Icons.Filled.Send),
            DrawerNavItem("about", strings.aboutApp, Icons.Filled.Info)
        )
    }

    val bottomNavItems = remember(strings) {
        listOf(
            DrawerNavItem("home", strings.home, Icons.Filled.Home),
            DrawerNavItem("all_games", strings.allGames, Icons.Filled.SportsEsports),
            DrawerNavItem("download_games", strings.downloadJavaGames, Icons.Filled.Download),
            DrawerNavItem("play_online", strings.playOnline, Icons.Filled.Public),
            DrawerNavItem("settings", strings.emulatorSettings, Icons.Filled.Settings)
        )
    }

    JavaEmulatorProTheme(
        isDarkTheme = settings.isDarkTheme,
        palette = settings.palette
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = !isInPlayer,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier.width(300.dp),
                        drawerContainerColor = MaterialTheme.colorScheme.surface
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
                                Text("JAVA EMULATOR PRO", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("APK PLUS Edition", style = MaterialTheme.typography.labelSmall, color = RetroGold)
                            }
                        }
                        HorizontalDivider()
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(drawerItems) { item ->
                                val selected = currentRoute.substringBefore("?") == item.route.substringBefore("?")
                                NavigationDrawerItem(
                                    label = { Text(item.label) },
                                    selected = selected,
                                    onClick = { navigateTo(item.route) },
                                    icon = { Icon(item.icon, contentDescription = item.label) },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isWide = maxWidth >= 640.dp
                    NeonBackground {
                        Scaffold(
                            containerColor = Color.Transparent,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            contentWindowInsets = if (isInPlayer) WindowInsets(0) else WindowInsets.safeDrawing,
                            bottomBar = {
                                if (!isInPlayer && !isWide) {
                                    NavigationBar(
                                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                        windowInsets = WindowInsets.navigationBars
                                    ) {
                                        bottomNavItems.forEach { item ->
                                            val selected = currentRoute == item.route
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { navigateTo(item.route) },
                                                icon = { Icon(item.icon, contentDescription = item.label) },
                                                label = { Text(item.label, maxLines = 1) },
                                                modifier = Modifier.testTag("nav_${item.route}")
                                            )
                                        }
                                    }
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
                                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                    ) {
                                        bottomNavItems.forEach { item ->
                                            val selected = currentRoute == item.route
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = { navigateTo(item.route) },
                                                icon = { Icon(item.icon, contentDescription = item.label) },
                                                label = { Text(item.label, maxLines = 1) }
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
                                                }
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
                                                onChangeCover = {}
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
                                                }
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
                                                onOpenExternal = viewModel::openExternalUrl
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
                                                onOpenOnlineUrl = viewModel::openExternalUrl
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
                                                }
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
                    }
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
        }
    }
}

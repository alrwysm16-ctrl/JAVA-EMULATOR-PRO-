package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.GameCategory
import com.example.data.GameEntity
import com.example.data.OnlineCatalogItem
import com.example.data.StorageStats
import com.example.j2me.engine.GameLibraryStatus
import com.example.ui.AppStrings
import com.example.ui.GameSortOrder
import com.example.ui.components.DetailedGameCard
import com.example.ui.components.NeonCard
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.RetroGold
import java.io.File
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GamesLibraryScreen(
    title: String,
    games: List<GameEntity>,
    strings: AppStrings,
    searchQuery: String,
    selectedCategory: String?,
    sortOrder: GameSortOrder,
    showImportActions: Boolean,
    showLocalActions: Boolean,
    onBack: () -> Unit,
    onSearchChange: (String) -> Unit,
    onCategoryChange: (String?) -> Unit,
    onSortChange: (GameSortOrder) -> Unit,
    onPlayGame: (GameEntity) -> Unit,
    onToggleFavorite: (GameEntity) -> Unit,
    onShowInfo: (GameEntity) -> Unit,
    onImportJar: () -> Unit,
    onImportJad: () -> Unit,
    onImportMultiple: () -> Unit,
    onRenameGame: (GameEntity, String) -> Unit,
    onDeleteGame: (GameEntity) -> Unit,
    onChangeCover: (GameEntity) -> Unit,
    onReimportJar: (GameEntity) -> Unit = {},
    gameStatuses: Map<String, GameLibraryStatus> = emptyMap()
) {
    var renameTarget by remember { mutableStateOf<GameEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(title, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                if (showImportActions) {
                    IconButton(onClick = onImportJar, modifier = Modifier.testTag("lib_import_jar_btn")) {
                        Icon(Icons.Filled.AddCircle, contentDescription = strings.importJar)
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                actionIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )

        if (showImportActions) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onImportJar,
                    modifier = Modifier.weight(1f, fill = true).widthIn(min = 128.dp).testTag("btn_import_jar")
                ) {
                    Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.importJar, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onImportJad,
                    modifier = Modifier.weight(1f, fill = true).widthIn(min = 124.dp).testTag("btn_import_jad")
                ) {
                    Text(strings.importJad, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onImportMultiple,
                    modifier = Modifier.widthIn(min = 96.dp).testTag("btn_import_multi")
                ) {
                    Text(if (strings.isArabic) "استيراد متعدد" else "Multi-Import", maxLines = 1, softWrap = false)
                }
            }
        }

        // Search + Sort row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text(strings.searchPlaceholder, maxLines = 1) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
            var sortMenuExpanded by remember { mutableStateOf(false) }
            Box {
                FilledTonalIconButton(onClick = { sortMenuExpanded = true }) {
                    Icon(Icons.Filled.Sort, contentDescription = "Sort")
                }
                DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                    GameSortOrder.entries.forEach { order ->
                        DropdownMenuItem(
                            text = { Text(if (strings.isArabic) order.ar else order.en) },
                            onClick = {
                                onSortChange(order)
                                sortMenuExpanded = false
                            },
                            trailingIcon = {
                                if (order == sortOrder) Icon(Icons.Filled.Check, contentDescription = null)
                            }
                        )
                    }
                }
            }
        }

        // All 11 Category Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { onCategoryChange(null) },
                    label = { Text(strings.allCategories) }
                )
            }
            items(GameCategory.entries) { cat ->
                FilterChip(
                    selected = selectedCategory == cat.name,
                    onClick = { onCategoryChange(if (selectedCategory == cat.name) null else cat.name) },
                    label = { Text(cat.label(strings.isArabic)) }
                )
            }
        }

        if (games.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(Icons.Filled.VideogameAssetOff, contentDescription = null, modifier = Modifier.size(60.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(10.dp))
                    Text(strings.noGamesYet, style = MaterialTheme.typography.titleMedium)
                    if (showImportActions) {
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onImportJar) { Text(strings.importJar) }
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(games, key = { it.id }) { game ->
                    Column {
                        DetailedGameCard(
                            game = game,
                            strings = strings,
                            onPlay = { onPlayGame(game) },
                            onFavorite = { onToggleFavorite(game) },
                            onInfo = { onShowInfo(game) },
                            status = gameStatuses[game.id] ?: GameLibraryStatus.READY
                        )
                        if (showLocalActions && !game.isBuiltIn) {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                TextButton(onClick = { onReimportJar(game) }) {
                                    Text(strings.reimportJar, color = CyberCyan)
                                }
                                TextButton(onClick = { onChangeCover(game) }) {
                                    Text(if (strings.isArabic) "تعديل الغلاف" else "Cover")
                                }
                                TextButton(onClick = {
                                    renameTarget = game
                                    renameText = game.title
                                }) {
                                    Text(if (strings.isArabic) "إعادة تسمية" else "Rename")
                                }
                                TextButton(onClick = { onDeleteGame(game) }) {
                                    Text(if (strings.isArabic) "حذف" else "Delete", color = CoralAlert)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(if (strings.isArabic) "إعادة تسمية اللعبة" else "Rename Game") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRenameGame(target, renameText)
                    renameTarget = null
                }) {
                    Text(if (strings.isArabic) "حفظ" else "Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(if (strings.isArabic) "إلغاء" else "Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    strings: AppStrings,
    favoriteGames: List<GameEntity>,
    favoriteOnline: List<OnlineCatalogItem>,
    onBack: () -> Unit,
    onPlayGame: (GameEntity) -> Unit,
    onToggleFavorite: (GameEntity) -> Unit,
    onShowInfo: (GameEntity) -> Unit,
    onOpenOnlineUrl: (String) -> Unit,
    gameStatuses: Map<String, GameLibraryStatus> = emptyMap()
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(strings.favorites, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                actionIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (favoriteGames.isEmpty() && favoriteOnline.isEmpty()) {
                item {
                    NeonCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.StarBorder, contentDescription = null, tint = RetroGold, modifier = Modifier.size(36.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(
                                if (strings.isArabic) "لا توجد ألعاب في المفضلة بعد. اضغط على أيقونة النجمة لإضافة لعبة."
                                else "No favorites yet. Tap the star icon on any game to add it here."
                            )
                        }
                    }
                }
            }
            items(favoriteGames, key = { it.id }) { game ->
                DetailedGameCard(
                    game = game,
                    strings = strings,
                    onPlay = { onPlayGame(game) },
                    onFavorite = { onToggleFavorite(game) },
                    onInfo = { onShowInfo(game) },
                    status = gameStatuses[game.id] ?: GameLibraryStatus.READY
                )
            }
            items(favoriteOnline, key = { it.id }) { item ->
                NeonCard(accentColor = CyberCyan, onClick = { onOpenOnlineUrl(item.launchUrl) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Public, contentDescription = null, tint = CyberCyan)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, fontWeight = FontWeight.Bold)
                            Text(item.sourceSiteName, style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                        }
                        Text(if (strings.isArabic) "تشغيل" else "Open", color = CyberCyan)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayHistoryScreen(
    strings: AppStrings,
    historyGames: List<GameEntity>,
    onBack: () -> Unit,
    onPlayGame: (GameEntity) -> Unit
) {
    val formatter = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(strings.playHistory, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                actionIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (historyGames.isEmpty()) {
                item {
                    NeonCard {
                        Text(
                            if (strings.isArabic) "سجل التشغيل فارغ حالياً. شغّل أي لعبة لتظهر هنا."
                            else "Play history is empty. Launch a game to track it here."
                        )
                    }
                }
            }
            items(historyGames, key = { it.id }) { game ->
                NeonCard(accentColor = Color(game.accentColorHex), onClick = { onPlayGame(game) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.History, contentDescription = null, tint = Color(game.accentColorHex))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(game.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                text = (if (strings.isArabic) "عدد مرات اللعب: " else "Plays: ") +
                                    "${game.playCount} • ${formatter.format(Date(game.lastPlayedAt))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onPlayGame(game) }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = strings.playNow, tint = CyberCyan)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileManagerScreen(
    strings: AppStrings,
    storageStats: StorageStats,
    onBack: () -> Unit,
    onImportJar: () -> Unit,
    onImportJad: () -> Unit,
    onClearRmsAndStates: () -> Unit,
    onRefresh: () -> Unit
) {
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }
    val jarFiles = remember(refreshTick) { File(context.filesDir, "jars").listFiles()?.toList() ?: emptyList() }
    val stateFiles = remember(refreshTick) { File(context.filesDir, "savestates").listFiles()?.toList() ?: emptyList() }
    val shotFiles = remember(refreshTick) { File(context.filesDir, "screenshots").listFiles()?.toList() ?: emptyList() }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(strings.fileManager, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                IconButton(onClick = {
                    onRefresh()
                    refreshTick++
                }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
                navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                actionIconContentColor = MaterialTheme.colorScheme.onBackground
            )
        )
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                NeonCard(accentColor = CyberCyan) {
                    Text(
                        if (strings.isArabic) "مساحة التطبيق المستخدمة: ${(storageStats.totalBytes / 1024f).toInt()} KB"
                        else "App Storage Used: ${(storageStats.totalBytes / 1024f).toInt()} KB",
                        style = MaterialTheme.typography.titleMedium,
                        color = CyberCyan
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("JARs: ${(storageStats.jarsBytes / 1024f).toInt()} KB  |  RMS: ${(storageStats.rmsBytes / 1024f).toInt()} KB", style = MaterialTheme.typography.labelSmall)
                    Text("Save States: ${(storageStats.saveStatesBytes / 1024f).toInt()} KB  |  Covers: ${(storageStats.coversBytes / 1024f).toInt()} KB", style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onImportJar, modifier = Modifier.weight(1f)) { Text(strings.importJar) }
                        OutlinedButton(onClick = onImportJad, modifier = Modifier.weight(1f)) { Text(strings.importJad) }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            onClearRmsAndStates()
                            refreshTick++
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (strings.isArabic) "مسح بيانات RMS وحالات الحفظ" else "Clear RMS & Save States", color = CoralAlert)
                    }
                }
            }

            item {
                Text(if (strings.isArabic) "ملفات JAR المستوردة (${jarFiles.size})" else "Imported JARs (${jarFiles.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(jarFiles, key = { it.absolutePath }) { f ->
                NeonCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Archive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(f.name, fontWeight = FontWeight.SemiBold)
                            Text("${f.length() / 1024} KB", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            item {
                Text(if (strings.isArabic) "حالات الحفظ (${stateFiles.size}) ولقطات الشاشة (${shotFiles.size})" else "Save States (${stateFiles.size}) & Screenshots (${shotFiles.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(stateFiles + shotFiles, key = { it.absolutePath }) { f ->
                NeonCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (f.extension == "png") Icons.Filled.Image else Icons.Filled.Save, contentDescription = null, tint = CyberCyan)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(f.name)
                            Text("${f.length()} bytes", style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(onClick = {
                            f.delete()
                            onRefresh()
                            refreshTick++
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = CoralAlert)
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ExternalSiteEntity
import com.example.data.GameEntity
import com.example.gamepad.GamepadLiveState
import com.example.ui.AppStrings
import com.example.ui.components.FeaturedGamePosterCard
import com.example.ui.components.NeonCard
import com.example.ui.theme.ChakraPetchFontFamily
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.RetroGold

@Composable
fun HomeScreen(
    strings: AppStrings,
    allGames: List<GameEntity>,
    downloadSites: List<ExternalSiteEntity>,
    searchQuery: String,
    searchHistory: List<String>,
    gamepadState: GamepadLiveState,
    onSearchQueryChange: (String) -> Unit,
    onCommitSearch: (String) -> Unit,
    onClearSearchHistory: () -> Unit,
    onOpenDrawer: () -> Unit,
    onNavigate: (String) -> Unit,
    onPlayGame: (GameEntity) -> Unit,
    onToggleFavorite: (GameEntity) -> Unit,
    onShowGameInfo: (GameEntity) -> Unit,
    onImportJar: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var showSearchBar by remember { mutableStateOf(false) }

    val recentlyPlayed = remember(allGames) {
        allGames.filter { it.lastPlayedAt > 0L }.sortedByDescending { it.lastPlayedAt }.take(8)
    }
    val popularGames = remember(allGames) {
        allGames.sortedByDescending { it.playCount }.take(8)
    }
    val recentlyAdded = remember(allGames) {
        allGames.sortedByDescending { it.addedAt }.take(8)
    }
    val searchResults = remember(allGames, downloadSites, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) emptyList()
        else allGames.filter {
            it.title.lowercase().contains(q) ||
                it.category.lowercase().contains(q) ||
                it.developer.lowercase().contains(q)
        }
    }
    val matchingSites = remember(downloadSites, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) emptyList()
        else downloadSites.filter { it.name.lowercase().contains(q) || it.gameTypes.lowercase().contains(q) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen"),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Header matching the neon-purple attached reference UI without title clipping
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier.size(40.dp).testTag("menu_drawer_btn")
                ) {
                    Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = MaterialTheme.colorScheme.onBackground)
                }
                Image(
                    painter = painterResource(R.drawable.ic_app_emblem),
                    contentDescription = strings.appTitle,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.appTitle,
                        fontFamily = ChakraPetchFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2
                    )
                    Text(
                        text = strings.appSubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = CyberCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { showSearchBar = !showSearchBar },
                    modifier = Modifier.size(38.dp).testTag("home_search_btn")
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Search", tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = { onNavigate("favorites") },
                    modifier = Modifier.size(38.dp).testTag("home_fav_btn")
                ) {
                    Icon(Icons.Filled.Star, contentDescription = strings.favorites, tint = RetroGold, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = onImportJar,
                    modifier = Modifier.size(38.dp).testTag("home_import_btn")
                ) {
                    Icon(Icons.Filled.FileDownload, contentDescription = strings.importJar, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = { onNavigate("settings") },
                    modifier = Modifier.size(38.dp).testTag("home_settings_btn")
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = strings.emulatorSettings, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Expandable Search & Suggestions Panel
        item {
            AnimatedVisibility(visible = showSearchBar) {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_search_input"),
                        placeholder = { Text(strings.searchPlaceholder) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                    if (searchHistory.isNotEmpty() && searchQuery.isEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (strings.isArabic) "سجل البحث" else "Recent Searches",
                                style = MaterialTheme.typography.labelLarge
                            )
                            TextButton(onClick = onClearSearchHistory) {
                                Text(if (strings.isArabic) "مسح" else "Clear")
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(searchHistory) { item ->
                                AssistChip(
                                    onClick = { onSearchQueryChange(item) },
                                    label = { Text(item) }
                                )
                            }
                        }
                    }
                    if (searchQuery.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        NeonCard {
                            Text(
                                text = if (strings.isArabic) "نتائج البحث (${searchResults.size})" else "Results (${searchResults.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = CyberCyan
                            )
                            if (searchResults.isEmpty() && matchingSites.isEmpty()) {
                                Text(strings.noGamesYet, style = MaterialTheme.typography.bodyMedium)
                            } else {
                                searchResults.take(5).forEach { game ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onCommitSearch(searchQuery)
                                                onPlayGame(game)
                                            }
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.SportsEsports, contentDescription = null, tint = Color(game.accentColorHex))
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(game.title, fontWeight = FontWeight.SemiBold)
                                            Text("${game.developer} • ${game.resolutionText}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Text(strings.playNow, color = CyberCyan, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                                matchingSites.forEach { site ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenUrl(site.url) }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Text("${site.name} (${site.url})", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Connected Gamepad Status Banner (shown dynamically when real gamepad detected)
        if (gamepadState.connectedDevices.isNotEmpty()) {
            item {
                NeonCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    accentColor = CyberCyan,
                    onClick = { onNavigate("gamepad_settings") }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Gamepad, contentDescription = null, tint = CyberCyan)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (strings.isArabic) "يد تحكم متصلة: ${gamepadState.connectedDevices.first().name}" else "Gamepad Connected: ${gamepadState.connectedDevices.first().name}",
                                style = MaterialTheme.typography.labelLarge,
                                color = CyberCyan
                            )
                            Text(
                                text = gamepadState.connectedDevices.first().typeLabel,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Text(if (strings.isArabic) "اختبار" else "Test", color = CyberCyan, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Featured Horizontal Posters Carousel (like the center phone screen in the reference!)
        item {
            Column {
                SectionHeader(
                    title = if (strings.isArabic) "ألعاب جافا المميزة" else "Featured Java Games",
                    actionLabel = strings.allGames,
                    onAction = { onNavigate("all_games") }
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(allGames.take(8), key = { it.id }) { game ->
                        FeaturedGamePosterCard(
                            game = game,
                            onPlay = { onPlayGame(game) },
                            onFavorite = { onToggleFavorite(game) },
                            onInfo = { onShowGameInfo(game) }
                        )
                    }
                }
            }
        }

        // Quick-Access Action Tiles Row (Favorites, All Games, Download, Online, Gamepad, More)
        item {
            val tiles = listOf(
                Triple(strings.favorites, Icons.Filled.Star, "favorites"),
                Triple(strings.allGames, Icons.Filled.SportsEsports, "all_games"),
                Triple(strings.downloadJavaGames, Icons.Filled.Download, "download_games"),
                Triple(strings.playOnline, Icons.Filled.Public, "play_online"),
                Triple(if (strings.isArabic) "يد التحكم" else "Gamepad", Icons.Filled.Gamepad, "gamepad_settings"),
                Triple(if (strings.isArabic) "أزرار الشاشة" else "Controls", Icons.Filled.Tune, "customize_controls")
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tiles) { (label, icon, route) ->
                    QuickNavTile(
                        label = label,
                        icon = icon,
                        onClick = { onNavigate(route) },
                        modifier = Modifier.testTag("tile_$route")
                    )
                }
            }
        }

        // Recently Played Section (if any)
        if (recentlyPlayed.isNotEmpty()) {
            item {
                HorizontalGamesStrip(
                    title = strings.recentlyPlayed,
                    games = recentlyPlayed,
                    actionLabel = strings.playHistory,
                    onAction = { onNavigate("history") },
                    onPlay = onPlayGame
                )
            }
        }

        // Popular Games
        item {
            HorizontalGamesStrip(
                title = strings.popularGames,
                games = popularGames,
                actionLabel = strings.builtInGames,
                onAction = { onNavigate("builtin_games") },
                onPlay = onPlayGame
            )
        }

        // Recently Added / Local Library
        item {
            HorizontalGamesStrip(
                title = strings.recentlyAdded,
                games = recentlyAdded,
                actionLabel = strings.localGames,
                onAction = { onNavigate("local_games") },
                onPlay = onPlayGame
            )
        }

        // Bottom Feature Cards (matching bottom row of attached promo image: Channels + About/Dev)
        item {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NeonCard(
                    accentColor = RetroGold,
                    onClick = { onNavigate("channels") }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(RetroGold.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = RetroGold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(strings.subscribeTitle, style = MaterialTheme.typography.titleMedium, color = RetroGold)
                            Text(strings.subscribeDesc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = null)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    NeonCard(
                        modifier = Modifier.weight(1f),
                        accentColor = CyberCyan,
                        onClick = { onNavigate("contact_dev") }
                    ) {
                        Icon(Icons.Filled.Send, contentDescription = null, tint = CyberCyan)
                        Spacer(Modifier.height(6.dp))
                        Text(strings.contactDeveloper, style = MaterialTheme.typography.titleMedium)
                        Text("Hamodi • @Hamodi9005", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                    }
                    NeonCard(
                        modifier = Modifier.weight(1f),
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = { onNavigate("about") }
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        Text(strings.aboutApp, style = MaterialTheme.typography.titleMedium)
                        Text("APK PLUS", style = MaterialTheme.typography.labelSmall, color = RetroGold)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickNavTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    val border = Brush.verticalGradient(
        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
    )
    Column(
        modifier = modifier
            .widthIn(min = 108.dp, max = 148.dp)
            .heightIn(min = 92.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.94f))
            .border(1.3.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(lineHeight = 16.sp),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            softWrap = true,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        TextButton(onClick = onAction) {
            Text(actionLabel, color = CyberCyan)
        }
    }
}

@Composable
private fun HorizontalGamesStrip(
    title: String,
    games: List<GameEntity>,
    actionLabel: String,
    onAction: () -> Unit,
    onPlay: (GameEntity) -> Unit
) {
    Column {
        SectionHeader(title = title, actionLabel = actionLabel, onAction = onAction)
        Spacer(Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(games, key = { "${title}_${it.id}" }) { game ->
                NeonCard(
                    modifier = Modifier.width(156.dp),
                    accentColor = Color(game.accentColorHex),
                    onClick = { onPlay(game) }
                ) {
                    Text(game.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text("${game.resolutionText} • ${game.midpProfile}", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = Color(game.accentColorHex), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(game.developer, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

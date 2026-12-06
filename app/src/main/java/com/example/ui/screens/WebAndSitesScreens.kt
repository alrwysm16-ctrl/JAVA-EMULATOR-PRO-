package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.ExternalSiteEntity
import com.example.data.GameCategory
import com.example.data.OnlineCatalogItem
import com.example.ui.AppStrings
import com.example.ui.components.AssistBadge
import com.example.ui.components.NeonCard
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.RetroGold

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadJavaGamesScreen(
    strings: AppStrings,
    sites: List<ExternalSiteEntity>,
    onBack: () -> Unit,
    onImportJar: () -> Unit,
    onImportJad: () -> Unit,
    onSaveSite: (existingId: String?, name: String, url: String, descAr: String, descEn: String, gameTypes: String) -> Unit,
    onDeleteSite: (String) -> Unit,
    onOpenExternal: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var inAppWebUrl by remember { mutableStateOf<String?>(null) }
    var editingSite by remember { mutableStateOf<ExternalSiteEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    if (inAppWebUrl != null) {
        InAppWebBrowserView(
            url = inAppWebUrl!!,
            title = strings.downloadJavaGames,
            strings = strings,
            onClose = { inAppWebUrl = null },
            onOpenExternal = { onOpenExternal(it) }
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().testTag("download_games_screen")) {
        TopAppBar(
            title = { Text(strings.downloadJavaGames, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                IconButton(onClick = { showAddDialog = true }, modifier = Modifier.testTag("add_site_btn")) {
                    Icon(Icons.Filled.Add, contentDescription = "Add Site")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
        )

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Direct JAR / JAD Importer Card
            item {
                NeonCard(accentColor = CyberCyan) {
                    Text(
                        text = if (strings.isArabic) "مستورد ملفات JAR و JAD المباشر" else "Direct JAR & JAD Importer",
                        style = MaterialTheme.typography.titleMedium,
                        color = CyberCyan
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (strings.isArabic)
                            "بعد تنزيل لعبة يحق لك استخدامها من أحد المواقع الموثوقة أدناه، استورد ملف JAR أو JAD لتشغيله فوراً داخل المحاكي."
                        else
                            "After downloading a game you have rights to use from a site below, import the JAR or JAD file here to run it directly.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onImportJar, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.importJar)
                        }
                        OutlinedButton(onClick = onImportJad, modifier = Modifier.weight(1f)) {
                            Text(strings.importJad)
                        }
                    }
                }
            }

            items(sites, key = { it.id }) { site ->
                val accent = Color(site.accentColorHex)
                NeonCard(accentColor = accent) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.2f))
                                .border(1.2.dp, accent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = site.name.take(2).uppercase(),
                                color = accent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(site.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(site.url, style = MaterialTheme.typography.labelSmall, color = CyberCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { editingSite = site }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit")
                        }
                        IconButton(onClick = { onDeleteSite(site.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = CoralAlert)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (strings.isArabic) site.descriptionAr else site.descriptionEn,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    AssistBadge(text = site.gameTypes, color = accent)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onOpenExternal(site.url) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (strings.isArabic) "زيارة الموقع" else "Visit", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { inAppWebUrl = site.url },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "تصفح داخلي" else "In-App", maxLines = 1)
                        }
                        OutlinedIconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(site.url))
                                onNotify(if (strings.isArabic) "تم نسخ الرابط" else "Link copied")
                            }
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy Link")
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog || editingSite != null) {
        SiteEditorDialog(
            initial = editingSite,
            strings = strings,
            onDismiss = {
                showAddDialog = false
                editingSite = null
            },
            onSave = { name, url, desc, types ->
                onSaveSite(editingSite?.id, name, url, desc, desc, types)
                showAddDialog = false
                editingSite = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayOnlineScreen(
    strings: AppStrings,
    onlineSites: List<ExternalSiteEntity>,
    onlineCatalog: List<OnlineCatalogItem>,
    onBack: () -> Unit,
    onToggleOnlineFavorite: (OnlineCatalogItem) -> Unit,
    onOpenExternal: (String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedCat by remember { mutableStateOf<String?>(null) }
    var activeWebUrl by remember { mutableStateOf<String?>(null) }

    if (activeWebUrl != null) {
        InAppWebBrowserView(
            url = activeWebUrl!!,
            title = strings.playOnline,
            strings = strings,
            onClose = { activeWebUrl = null },
            onOpenExternal = onOpenExternal
        )
        return
    }

    val filteredCatalog = remember(onlineCatalog, search, selectedCat) {
        val q = search.trim().lowercase()
        onlineCatalog.filter {
            (selectedCat == null || it.category == selectedCat) &&
                (q.isEmpty() || it.title.lowercase().contains(q) || it.sourceSiteName.lowercase().contains(q))
        }
    }

    Column(modifier = Modifier.fillMaxSize().testTag("play_online_screen")) {
        TopAppBar(
            title = { Text(strings.playOnline, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
        )

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                NeonCard(accentColor = MaterialTheme.colorScheme.primary) {
                    Text(
                        text = if (strings.isArabic)
                            "تشغيل الألعاب أونلاين يتم عبر محاكي الويب الخاص بالموقع الأصلي (أو في المتصفح الخارجي إذا منع الموقع التضمين)."
                        else
                            "Online games run on their original site's web emulator (or external browser if embedding is restricted).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(strings.searchPlaceholder) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedCat == null,
                            onClick = { selectedCat = null },
                            label = { Text(strings.allCategories) }
                        )
                    }
                    items(listOf(GameCategory.ARCADE, GameCategory.RACING, GameCategory.ACTION, GameCategory.ADVENTURE, GameCategory.FOOTBALL, GameCategory.PUZZLE)) { cat ->
                        FilterChip(
                            selected = selectedCat == cat.name,
                            onClick = { selectedCat = if (selectedCat == cat.name) null else cat.name },
                            label = { Text(cat.label(strings.isArabic)) }
                        )
                    }
                }
            }

            item {
                Text(
                    text = if (strings.isArabic) "منصات اللعب أونلاين" else "Online Gaming Portals",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            items(onlineSites, key = { it.id }) { site ->
                NeonCard(accentColor = Color(site.accentColorHex)) {
                    Text(site.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (strings.isArabic) site.descriptionAr else site.descriptionEn,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { activeWebUrl = site.url }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (strings.isArabic) "تشغيل أونلاين" else "Play Online", maxLines = 1)
                        }
                        OutlinedButton(onClick = { onOpenExternal(site.url) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (strings.isArabic) "الموقع الأصلي" else "Original Site", maxLines = 1)
                        }
                    }
                }
            }

            item {
                Text(
                    text = if (strings.isArabic) "قوائم الألعاب المتاحة أونلاين" else "Available Online Categories",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            items(filteredCatalog, key = { it.id }) { item ->
                val accent = Color(item.accentColorHex)
                val catLabel = runCatching { GameCategory.valueOf(item.category).label(strings.isArabic) }.getOrDefault(item.category)
                NeonCard(accentColor = accent) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.2f))
                                .border(1.dp, accent, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Public, contentDescription = null, tint = accent)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, fontWeight = FontWeight.Bold)
                            Text("${item.sourceSiteName} • $catLabel", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                        }
                        IconButton(onClick = { onToggleOnlineFavorite(item) }) {
                            Icon(
                                if (item.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                                contentDescription = "Favorite",
                                tint = if (item.isFavorite) RetroGold else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { activeWebUrl = item.launchUrl }, modifier = Modifier.weight(1f)) {
                            Text(if (strings.isArabic) "تشغيل أونلاين" else "Play Online")
                        }
                        OutlinedButton(onClick = { onOpenExternal(item.launchUrl) }, modifier = Modifier.weight(1f)) {
                            Text(if (strings.isArabic) "فتح الموقع" else "Open Site")
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InAppWebBrowserView(
    url: String,
    title: String,
    strings: AppStrings,
    onClose: () -> Unit,
    onOpenExternal: (String) -> Unit
) {
    BackHandler { onClose() }
    var loadError by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            },
            actions = {
                IconButton(onClick = { onOpenExternal(url) }) {
                    Icon(Icons.Filled.OpenInBrowser, contentDescription = "Open in Browser")
                }
            }
        )
        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (loadError) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                NeonCard(modifier = Modifier.padding(24.dp), accentColor = CoralAlert) {
                    Text(
                        text = if (strings.isArabic)
                            "تعذر تحميل الموقع داخل التطبيق أو أن الموقع يمنع التشغيل المضمن. يمكنك فتحه مباشرة في المتصفح الخارجي."
                        else
                            "Unable to embed this site inside the app. Open it directly in your external browser.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { onOpenExternal(url) }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (strings.isArabic) "فتح في المتصفح الخارجي" else "Open in External Browser")
                    }
                }
            }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    isLoading = false
                                    loadError = true
                                }
                            }
                        }
                        loadUrl(url)
                    }
                }
            )
        }
    }
}

@Composable
private fun SiteEditorDialog(
    initial: ExternalSiteEntity?,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, desc: String, types: String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: "https://") }
    var desc by remember { mutableStateOf(initial?.descriptionAr ?: "") }
    var types by remember { mutableStateOf(initial?.gameTypes ?: "J2ME • JAR") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initial == null) (if (strings.isArabic) "إضافة موقع جديد" else "Add Site")
                else (if (strings.isArabic) "تعديل الموقع" else "Edit Site")
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(if (strings.isArabic) "اسم الموقع" else "Name") }, singleLine = true)
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("URL") }, singleLine = true)
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text(if (strings.isArabic) "الوصف" else "Description") })
                OutlinedTextField(value = types, onValueChange = { types = it }, label = { Text(if (strings.isArabic) "نوع الألعاب" else "Game Types") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank() && url.isNotBlank()) onSave(name, url, desc, types) }
            ) {
                Text(if (strings.isArabic) "حفظ" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (strings.isArabic) "إلغاء" else "Cancel")
            }
        }
    )
}

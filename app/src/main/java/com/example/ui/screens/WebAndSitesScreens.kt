package com.example.ui.screens

import android.annotation.SuppressLint
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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
import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.DiagnosticsLogger
import com.example.ui.AppStrings
import com.example.ui.components.AssistBadge
import com.example.ui.components.NeonCard
import com.example.ui.theme.CardBorderPurple
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.RetroGold

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
            onOpenExternal = onOpenExternal,
            onNotify = onNotify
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
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onOpenExternal(site.url) },
                            modifier = Modifier.weight(1f, fill = true).widthIn(min = 128.dp)
                        ) {
                            Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (strings.isArabic) "زيارة الموقع" else "Visit Site", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { inAppWebUrl = site.url },
                            modifier = Modifier.weight(1f, fill = true).widthIn(min = 120.dp)
                        ) {
                            Text(if (strings.isArabic) "تصفح داخلي" else "In-App", maxLines = 1, softWrap = false)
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
    onOpenExternal: (String) -> Unit,
    onNotify: (String) -> Unit = {}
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
            onOpenExternal = onOpenExternal,
            onNotify = onNotify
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
                NeonCard(accentColor = MaterialTheme.colorScheme.primary) {
                    Text(
                        text = if (strings.isArabic)
                            "تشغيل الألعاب أونلاين يتم عبر محاكي الويب الخاص بالموقع الأصلي مع دعم التسريع والأزرار المخصصة للمتصفح."
                        else
                            "Online games run on their source site's web emulator with hardware-accelerated scrolling and browser toolbar.",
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
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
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
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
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

private fun safeDestroyWebView(view: WebView?) {
    if (view == null || view.tag == "WEBVIEW_DESTROYED") return
    view.tag = "WEBVIEW_DESTROYED"
    runCatching {
        view.stopLoading()
        (view.parent as? ViewGroup)?.removeView(view)
        view.clearHistory()
        view.removeAllViews()
        view.destroy()
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InAppWebBrowserView(
    url: String,
    title: String,
    strings: AppStrings,
    onClose: () -> Unit,
    onOpenExternal: (String) -> Unit,
    onNotify: (String) -> Unit = {}
) {
    val clipboard = LocalClipboardManager.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember(url) { mutableStateOf(url) }
    var pageTitle by remember(title) { mutableStateOf(title) }
    var loadError by remember { mutableStateOf(false) }
    var rendererCrashed by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var loadProgress by remember { mutableIntStateOf(10) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var webReloadKey by remember(url) { mutableIntStateOf(0) }
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customFullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    val scrollPositions = remember { hashMapOf<String, Int>() }

    BackHandler {
        val wv = webViewRef
        when {
            customFullscreenView != null -> {
                runCatching { customFullscreenCallback?.onCustomViewHidden() }
                customFullscreenView = null
                customFullscreenCallback = null
            }
            wv != null && wv.canGoBack() && !loadError -> wv.goBack()
            else -> onClose()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { customFullscreenCallback?.onCustomViewHidden() }
            customFullscreenView = null
            customFullscreenCallback = null
            safeDestroyWebView(webViewRef)
            webViewRef = null
        }
    }

    Column(modifier = Modifier.fillMaxSize().testTag("in_app_browser")) {
        TopAppBar(
            title = {
                Column {
                    Text(pageTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(currentUrl, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                }
            },
            navigationIcon = {
                IconButton(onClick = onClose, modifier = Modifier.testTag("browser_close_btn")) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            },
            actions = {
                IconButton(
                    onClick = { onOpenExternal(currentUrl) },
                    modifier = Modifier.testTag("browser_external_btn")
                ) {
                    Icon(Icons.Filled.OpenInBrowser, contentDescription = "Open External")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color(0xEE120B20),
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
                actionIconContentColor = CyberCyan
            )
        )

        // Smooth browser toolbar: Back, Forward, Reload, Copy Link
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF151025))
                .border(0.8.dp, CardBorderPurple.copy(alpha = 0.5f))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { webViewRef?.goBack() },
                enabled = canGoBack && !loadError
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = if (canGoBack && !loadError) Color.White else Color.Gray
                )
            }
            IconButton(
                onClick = { webViewRef?.goForward() },
                enabled = canGoForward && !loadError
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Forward",
                    tint = if (canGoForward && !loadError) Color.White else Color.Gray
                )
            }
            IconButton(
                onClick = {
                    val active = webViewRef
                    if (loadError || rendererCrashed || active == null) {
                        loadError = false
                        rendererCrashed = false
                        isLoading = true
                        webReloadKey++
                    } else {
                        loadError = false
                        isLoading = true
                        active.reload()
                    }
                }
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Reload", tint = CyberCyan)
            }
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(currentUrl))
                    onNotify(if (strings.isArabic) "تم نسخ الرابط" else "Link copied")
                }
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy Link", tint = Color.White)
            }
        }

        if (isLoading && !loadError) {
            LinearProgressIndicator(
                progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = CyberCyan
            )
        }

        if (loadError) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                NeonCard(modifier = Modifier.padding(24.dp), accentColor = CoralAlert) {
                    Text(
                        text = when {
                            rendererCrashed && strings.isArabic ->
                                "توقف محرك عرض الويب أثناء تشغيل هذه الصفحة بسبب استهلاك الذاكرة أو الرسوميات. يمكنك إعادة تحميل الصفحة أو فتحها في المتصفح الخارجي."
                            rendererCrashed ->
                                "The web renderer stopped while loading this heavy page. Tap Retry to restart it cleanly or open the site in your external browser."
                            strings.isArabic ->
                                "تعذر تحميل الموقع داخل التطبيق أو أن الموقع يمنع التشغيل المضمن. يمكنك إعادة المحاولة أو فتحه في المتصفح الخارجي."
                            else ->
                                "Unable to embed this site inside the app. Retry or open it in your external browser."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                loadError = false
                                rendererCrashed = false
                                isLoading = true
                                webReloadKey++
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "إعادة المحاولة" else "Retry")
                        }
                        Button(
                            onClick = { onOpenExternal(currentUrl) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (strings.isArabic) "المتصفح الخارجي" else "External")
                        }
                    }
                }
            }
        } else {
            key(url, webReloadKey) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { view ->
                            if (webViewRef === view) {
                                webViewRef = null
                            }
                            safeDestroyWebView(view)
                        },
                        factory = { ctx ->
                            WebView(ctx).apply {
                                setLayerType(View.LAYER_TYPE_NONE, null)
                                isNestedScrollingEnabled = false
                                overScrollMode = View.OVER_SCROLL_ALWAYS
                                isVerticalScrollBarEnabled = true
                                isHorizontalScrollBarEnabled = true
                                isFocusable = true
                                isFocusableInTouchMode = true

                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true)
                                }

                                setOnTouchListener { v, event ->
                                    if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                                        v.parent?.requestDisallowInterceptTouchEvent(true)
                                    }
                                    false
                                }

                                setOnScrollChangeListener { _, _, scrollY, _, _ ->
                                    scrollPositions[currentUrl] = scrollY
                                }

                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    cacheMode = WebSettings.LOAD_DEFAULT
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    setSupportZoom(true)
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                    mediaPlaybackRequiresUserGesture = false
                                    setSupportMultipleWindows(true)
                                    javaScriptCanOpenWindowsAutomatically = true
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                        isLoading = newProgress < 100
                                    }

                                    override fun onReceivedTitle(view: WebView?, title: String?) {
                                        if (!title.isNullOrBlank()) pageTitle = title
                                    }

                                    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                        if (view == null) return
                                        customFullscreenView = view
                                        customFullscreenCallback = callback
                                    }

                                    override fun onHideCustomView() {
                                        customFullscreenView = null
                                        customFullscreenCallback = null
                                    }

                                    override fun onCreateWindow(
                                        view: WebView?,
                                        isDialog: Boolean,
                                        isUserGesture: Boolean,
                                        resultMsg: Message?
                                    ): Boolean {
                                        val hit = view?.hitTestResult
                                        val extraUrl = hit?.extra
                                        if (!extraUrl.isNullOrBlank() && view != null) {
                                            view.loadUrl(extraUrl)
                                            return false
                                        }
                                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                        val popup = WebView(ctx).apply {
                                            webViewClient = object : WebViewClient() {
                                                override fun shouldOverrideUrlLoading(
                                                    v: WebView?,
                                                    req: WebResourceRequest?
                                                ): Boolean {
                                                    val target = req?.url?.toString()
                                                    if (!target.isNullOrBlank()) {
                                                        this@apply.stopLoading()
                                                        webViewRef?.loadUrl(target)
                                                    }
                                                    safeDestroyWebView(v)
                                                    return true
                                                }
                                            }
                                        }
                                        transport.webView = popup
                                        resultMsg.sendToTarget()
                                        return true
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                        val uri = request?.url ?: return false
                                        val scheme = uri.scheme?.lowercase() ?: return false
                                        return if (scheme == "http" || scheme == "https" || scheme == "about") {
                                            false
                                        } else {
                                            onOpenExternal(uri.toString())
                                            true
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                        isLoading = false
                                        if (!loadedUrl.isNullOrBlank()) {
                                            currentUrl = loadedUrl
                                            DiagnosticsLogger.log("WEB", "Loaded $loadedUrl")
                                        }
                                        canGoBack = view?.canGoBack() == true
                                        canGoForward = view?.canGoForward() == true
                                        val savedY = scrollPositions[currentUrl]
                                        if (savedY != null && savedY > 0) {
                                            view?.post { view.scrollTo(0, savedY) }
                                        }
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            isLoading = false
                                            loadError = true
                                            DiagnosticsLogger.log("WEB", "Load error ${error?.description}", DiagnosticLogLevel.WARN)
                                        }
                                    }

                                    override fun onRenderProcessGone(
                                        view: WebView?,
                                        detail: RenderProcessGoneDetail?
                                    ): Boolean {
                                        if (webViewRef === view) {
                                            webViewRef = null
                                        }
                                        safeDestroyWebView(view)
                                        isLoading = false
                                        rendererCrashed = true
                                        loadError = true
                                        DiagnosticsLogger.log("WEB", "WebView renderer crashed; recovered safely", DiagnosticLogLevel.ERROR)
                                        return true
                                    }
                                }
                                webViewRef = this
                                DiagnosticsLogger.log("WEB", "Opening $currentUrl")
                                loadUrl(currentUrl)
                            }
                        }
                    )

                    customFullscreenView?.let { fsView ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                        ) {
                            AndroidView(
                                factory = {
                                    (fsView.parent as? ViewGroup)?.removeView(fsView)
                                    fsView
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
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
            TextButton(onClick = { onDismiss() }) {
                Text(if (strings.isArabic) "إلغاء" else "Cancel")
            }
        }
    )
}

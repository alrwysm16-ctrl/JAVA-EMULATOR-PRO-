package com.example.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppLanguage
import com.example.data.EmulatorSettings
import com.example.data.ScalingMode
import com.example.data.StorageStats
import com.example.data.UiThemePalette
import com.example.j2me.engine.CompatibilityProfile
import com.example.j2me.engine.GraphicsQuality
import com.example.ui.AppStrings
import com.example.ui.components.NeonCard
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.RetroGold

private data class TelegramChannelInfo(
    val name: String,
    val url: String,
    val descAr: String,
    val descEn: String
)

private val officialChannels = listOf(
    TelegramChannelInfo(
        name = "تطبيقاتي APK PLUS — القناة الأولى",
        url = "https://t.me/qweqwe2019bot2bot",
        descAr = "احصل على أحدث ألعاب الجافا والتطبيقات المعدلة والحصرية.",
        descEn = "Get latest classic Java games and exclusive releases."
    ),
    TelegramChannelInfo(
        name = "Abu2Saleh Official",
        url = "https://t.me/Abu2Saleh",
        descAr = "تحديثات المحاكي والأخبار والمشاريع البرمجية.",
        descEn = "Emulator updates, announcements, and releases."
    ),
    TelegramChannelInfo(
        name = "Pixels X Mods APK",
        url = "https://t.me/pixels_x_mods_apk",
        descAr = "ألعاب الهواتف القديمة النادرة وإصدارات Retro المميزة.",
        descEn = "Rare retro mobile games and classic editions."
    )
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    strings: AppStrings,
    settings: EmulatorSettings,
    onBack: () -> Unit,
    onUpdateSettings: ((EmulatorSettings) -> EmulatorSettings) -> Unit,
    onResetSettings: () -> Unit,
    onNavigate: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onShowWelcomeAgain: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().testTag("settings_screen")) {
        TopAppBar(
            title = { Text(strings.emulatorSettings, fontWeight = FontWeight.Bold) },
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
            modifier = Modifier.testTag("settings_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // General Settings: Language, Theme, Palette
            item {
                NeonCard {
                    Text(if (strings.isArabic) "الإعدادات العامة" else "General Settings", style = MaterialTheme.typography.titleMedium, color = CyberCyan)
                    Spacer(Modifier.height(10.dp))

                    // Language Switch
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (strings.isArabic) "اللغة" else "Language")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = settings.language == AppLanguage.AR,
                                onClick = { onUpdateSettings { it.copy(language = AppLanguage.AR) } },
                                label = { Text("العربية") },
                                modifier = Modifier.testTag("lang_ar_chip")
                            )
                            FilterChip(
                                selected = settings.language == AppLanguage.EN,
                                onClick = { onUpdateSettings { it.copy(language = AppLanguage.EN) } },
                                label = { Text("English") },
                                modifier = Modifier.testTag("lang_en_chip")
                            )
                        }
                    }

                    // Dark / Light Theme
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (strings.isArabic) "الوضع الداكن" else "Dark Mode")
                        Switch(
                            checked = settings.isDarkTheme,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(isDarkTheme = v) } }
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(if (strings.isArabic) "لون الواجهة" else "UI Theme Color", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(UiThemePalette.entries) { p ->
                            FilterChip(
                                selected = settings.palette == p,
                                onClick = { onUpdateSettings { it.copy(palette = p) } },
                                label = { Text(if (strings.isArabic) p.ar else p.en) }
                            )
                        }
                    }
                }
            }

            // Graphics & Display Settings
            item {
                NeonCard {
                    Text(if (strings.isArabic) "إعدادات الرسوم والشاشة" else "Graphics & Display", style = MaterialTheme.typography.titleMedium, color = CyberCyan)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ScalingMode.entries) { mode ->
                            FilterChip(
                                selected = settings.scalingMode == mode,
                                onClick = { onUpdateSettings { it.copy(scalingMode = mode) } },
                                label = { Text(if (strings.isArabic) mode.ar else mode.en) }
                            )
                        }
                    }
                    SettingsSwitchRow(if (strings.isArabic) "تدرج ناعم (Smooth Scaling)" else "Smooth Scaling", settings.smoothScaling) { v ->
                        onUpdateSettings { it.copy(smoothScaling = v) }
                    }
                    SettingsSwitchRow(if (strings.isArabic) "فلتر Scanlines الكلاسيكي" else "Retro Scanlines", settings.scanlines) { v ->
                        onUpdateSettings { it.copy(scanlines = v) }
                    }
                    SettingsSwitchRow(if (strings.isArabic) "تأثير شاشة CRT" else "CRT Vignette Filter", settings.crtFilter) { v ->
                        onUpdateSettings { it.copy(crtFilter = v) }
                    }
                    SettingsSwitchRow(if (strings.isArabic) "إظهار عداد FPS الحقيقي" else "Show Real FPS Counter", settings.showFpsCounter) { v ->
                        onUpdateSettings { it.copy(showFpsCounter = v) }
                    }
                }
            }

            // Audio & Vibration
            item {
                NeonCard {
                    Text(if (strings.isArabic) "الصوت والاهتزاز" else "Audio & Haptics", style = MaterialTheme.typography.titleMedium, color = CyberCyan)
                    SettingsSwitchRow(if (strings.isArabic) "تفعيل المؤثرات الصوتية" else "Sound Effects", settings.soundEnabled) { v ->
                        onUpdateSettings { it.copy(soundEnabled = v) }
                    }
                    SettingsSwitchRow(if (strings.isArabic) "تفعيل الموسيقى" else "Music", settings.musicEnabled) { v ->
                        onUpdateSettings { it.copy(musicEnabled = v) }
                    }
                    SettingsSwitchRow(if (strings.isArabic) "الاهتزاز" else "Vibration", settings.vibrationEnabled) { v ->
                        onUpdateSettings { it.copy(vibrationEnabled = v) }
                    }
                    Text("${if (strings.isArabic) "مستوى الصوت" else "Volume"}: ${settings.volumePercent}%", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = settings.volumePercent.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(volumePercent = v.toInt()) } },
                        valueRange = 0f..100f
                    )
                }
            }

            // Compatibility Mode & J2ME Performance Card
            item {
                NeonCard(accentColor = RetroGold, modifier = Modifier.testTag("settings_compatibility_card")) {
                    Text(
                        text = if (strings.isArabic) "وضع التوافق (Compatibility Mode)" else "Compatibility Mode & Performance",
                        style = MaterialTheme.typography.titleMedium,
                        color = RetroGold,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (strings.isArabic) "اضبط الدقة المنخفضة، الذاكرة، ومصدر الصوت لحل مشاكل البطء أو الشاشة السوداء"
                        else "Tune resolution presets, sound toggle, heap size, and device profile for legacy JARs",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    SettingsSwitchRow(if (strings.isArabic) "تشغيل / إيقاف الصوت (إيقافه يسرّع بعض الألعاب)" else "Audio Playback (Mute for speed)", settings.soundEnabled) { v ->
                        onUpdateSettings { it.copy(soundEnabled = v) }
                    }
                    SettingsSwitchRow(if (strings.isArabic) "التشغيل السريع (Fast Launch Index)" else "Fast Launch Cache", settings.fastLaunch) { v ->
                        onUpdateSettings { it.copy(fastLaunch = v) }
                    }
                    SettingsSwitchRow(if (strings.isArabic) "ذاكرة التخزين المؤقت للخامات (Texture Cache)" else "Texture Cache", settings.textureCacheEnabled) { v ->
                        onUpdateSettings { it.copy(textureCacheEnabled = v) }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(if (strings.isArabic) "جودة الرسوميات" else "Graphics Quality", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(GraphicsQuality.entries) { q ->
                            FilterChip(
                                selected = settings.graphicsQuality == q,
                                onClick = { onUpdateSettings { it.copy(graphicsQuality = q) } },
                                label = { Text(if (strings.isArabic) q.labelAr else q.labelEn, maxLines = 1) }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(if (strings.isArabic) "حد سرعة الإطارات (FPS Limit)" else "FPS Limit", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(30, 45, 60).forEach { fps ->
                            FilterChip(
                                selected = settings.fpsLimit == fps,
                                onClick = { onUpdateSettings { it.copy(fpsLimit = fps) } },
                                label = { Text("$fps FPS") }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(if (strings.isArabic) "ملف التوافق مع الأجهزة" else "Compatibility Profile", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CompatibilityProfile.entries) { prof ->
                            FilterChip(
                                selected = settings.compatibilityProfile == prof,
                                onClick = { onUpdateSettings { it.copy(compatibilityProfile = prof) } },
                                label = { Text(if (strings.isArabic) prof.labelAr else prof.labelEn, maxLines = 1) }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(if (strings.isArabic) "تخفيض دقة الشاشة (Resolution Presets)" else "Resolution Presets", style = MaterialTheme.typography.labelLarge)
                    val resolutions = listOf(128 to 160, 176 to 208, 240 to 320, 320 to 240)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(resolutions) { (w, h) ->
                            FilterChip(
                                selected = settings.defaultWidth == w && settings.defaultHeight == h,
                                onClick = { onUpdateSettings { it.copy(defaultWidth = w, defaultHeight = h) } },
                                label = { Text("${w}×${h}") }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("MIDP-1.0", "MIDP-2.0").forEach { m ->
                            FilterChip(
                                selected = settings.midpVersion == m,
                                onClick = { onUpdateSettings { it.copy(midpVersion = m) } },
                                label = { Text(m) }
                            )
                        }
                        listOf("CLDC-1.0", "CLDC-1.1").forEach { c ->
                            FilterChip(
                                selected = settings.cldcVersion == c,
                                onClick = { onUpdateSettings { it.copy(cldcVersion = c) } },
                                label = { Text(c) }
                            )
                        }
                    }
                    SettingsSwitchRow(if (strings.isArabic) "اكتشاف الدقة التلقائي لتحسين التوافق" else "Auto-detect Resolution (Compatibility)", settings.compatibilityBoost) { v ->
                        onUpdateSettings { it.copy(compatibilityBoost = v) }
                    }
                    Text("${if (strings.isArabic) "الذاكرة الافتراضية" else "Virtual Heap"}: ${settings.virtualMemoryMb} MB")
                    Slider(
                        value = settings.virtualMemoryMb.toFloat().coerceIn(8f, 128f),
                        onValueChange = { v -> onUpdateSettings { it.copy(virtualMemoryMb = v.toInt()) } },
                        valueRange = 8f..128f
                    )
                }
            }

            // Controls, Storage & Diagnostics Links (FlowRow prevents any label clipping!)
            item {
                NeonCard {
                    Text(if (strings.isArabic) "التحكم والتخزين والتشخيص" else "Controls, Storage & Diagnostics", style = MaterialTheme.typography.titleMedium, color = CyberCyan)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onNavigate("gamepad_settings") },
                            modifier = Modifier.weight(1f, fill = true).widthIn(min = 132.dp)
                        ) {
                            Text("Gamepad", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { onNavigate("customize_controls") },
                            modifier = Modifier.weight(1f, fill = true).widthIn(min = 132.dp)
                        ) {
                            Text(if (strings.isArabic) "أزرار التحكم" else "Controls", maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { onNavigate("backup") },
                            modifier = Modifier.weight(1f, fill = true).widthIn(min = 148.dp)
                        ) {
                            Text(strings.backupRestore, maxLines = 1, softWrap = false)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onNavigate("compatibility_checker") },
                        modifier = Modifier.fillMaxWidth().testTag("settings_compat_checker_btn")
                    ) {
                        Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.compatibilityChecker, maxLines = 1)
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onNavigate("diagnostics") },
                        modifier = Modifier.fillMaxWidth().testTag("settings_diagnostics_btn")
                    ) {
                        Icon(Icons.Filled.MonitorHeart, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.diagnostics, maxLines = 1)
                    }
                }
            }

            // Required "اشترك في قنواتنا" Section inside Settings
            item {
                NeonCard(accentColor = RetroGold) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = RetroGold)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.subscribeTitle, style = MaterialTheme.typography.titleMedium, color = RetroGold, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    officialChannels.forEach { ch ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenChannel(ch.url) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Send, contentDescription = "Telegram", tint = CyberCyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ch.name, fontWeight = FontWeight.SemiBold)
                                Text(ch.url, style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                            }
                            Text(strings.subscribeNow, color = RetroGold, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    OutlinedButton(onClick = onShowWelcomeAgain, modifier = Modifier.fillMaxWidth()) {
                        Text(if (strings.isArabic) "عرض رسالة الترحيب مجدداً" else "Show Welcome Message Again")
                    }
                }
            }

            // Reset Settings
            item {
                Button(
                    onClick = onResetSettings,
                    colors = ButtonDefaults.buttonColors(containerColor = CoralAlert),
                    modifier = Modifier.fillMaxWidth().testTag("reset_settings_btn")
                ) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (strings.isArabic) "إعادة ضبط الإعدادات" else "Reset Settings")
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreScreen(
    strings: AppStrings,
    storageStats: StorageStats,
    onBack: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onClearRms: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().testTag("backup_screen")) {
        TopAppBar(
            title = { Text(strings.backupRestore, fontWeight = FontWeight.Bold) },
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
                NeonCard(accentColor = CyberCyan) {
                    Text(
                        if (strings.isArabic) "النسخ الاحتياطي الشامل للمحاكي" else "Full Emulator Backup",
                        style = MaterialTheme.typography.titleMedium,
                        color = CyberCyan
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (strings.isArabic)
                            "يشمل التصدير: إعدادات المحاكي، بيانات المكتبة والمفضلة، تخطيطات أزرار التحكم، إعدادات Gamepad، وبيانات حفظ الألعاب (RMS)."
                        else
                            "Includes: Emulator settings, library metadata & favorites, controller layouts, gamepad mappings, and game RMS save data.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onExportBackup, modifier = Modifier.fillMaxWidth().testTag("export_backup_btn")) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (strings.isArabic) "تصدير النسخة الاحتياطية (JSON)" else "Export Full Backup (JSON)")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onImportBackup, modifier = Modifier.fillMaxWidth().testTag("import_backup_btn")) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (strings.isArabic) "استيراد واستعادة نسخة احتياطية" else "Import & Restore Backup")
                    }
                }
            }
            item {
                NeonCard {
                    Text(if (strings.isArabic) "إدارة المساحة المستخدمة" else "Storage Usage", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("Total: ${(storageStats.totalBytes / 1024f).toInt()} KB")
                    Text("JARs: ${(storageStats.jarsBytes / 1024f).toInt()} KB • RMS: ${(storageStats.rmsBytes / 1024f).toInt()} KB • States: ${(storageStats.saveStatesBytes / 1024f).toInt()} KB")
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onClearRms, modifier = Modifier.fillMaxWidth()) {
                        Text(if (strings.isArabic) "تنظيف بيانات الألعاب المؤقتة" else "Clear Game RMS & Save States", color = CoralAlert)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelsScreen(
    strings: AppStrings,
    onBack: () -> Unit,
    onOpenChannel: (String) -> Unit,
    onShowWelcomeDialog: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().testTag("channels_screen")) {
        TopAppBar(
            title = { Text(strings.ourChannels, fontWeight = FontWeight.Bold) },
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
                NeonCard(accentColor = RetroGold) {
                    Text(strings.subscribeTitle, style = MaterialTheme.typography.titleLarge, color = RetroGold)
                    Spacer(Modifier.height(4.dp))
                    Text(strings.subscribeDesc, style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(officialChannels) { ch ->
                NeonCard(accentColor = CyberCyan) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Send, contentDescription = "Telegram", tint = CyberCyan, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ch.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(ch.url, style = MaterialTheme.typography.labelSmall, color = CyberCyan)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(if (strings.isArabic) ch.descAr else ch.descEn, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { onOpenChannel(ch.url) }, modifier = Modifier.fillMaxWidth()) {
                        Text(strings.subscribeNow)
                    }
                }
            }
            item {
                OutlinedButton(onClick = onShowWelcomeDialog, modifier = Modifier.fillMaxWidth()) {
                    Text(if (strings.isArabic) "معاينة رسالة الترحيب" else "Preview Welcome Popup")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactDeveloperScreen(
    strings: AppStrings,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onNotify: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var activeSubject by remember { mutableStateOf<String?>(null) }
    var messageBody by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().testTag("contact_dev_screen")) {
        TopAppBar(
            title = { Text(strings.contactDeveloper, fontWeight = FontWeight.Bold) },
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
                NeonCard(accentColor = CyberCyan) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Person, contentDescription = null, tint = CyberCyan, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(if (strings.isArabic) "المطور: Hamodi" else "Developer: Hamodi", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Telegram: @Hamodi9005", style = MaterialTheme.typography.bodyMedium, color = CyberCyan)
                            Text("https://t.me/Hamodi9005", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onOpenUrl("https://t.me/Hamodi9005") }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (strings.isArabic) "مراسلة المطور" else "Message", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString("@Hamodi9005"))
                                onNotify(if (strings.isArabic) "تم نسخ معرف المطور @Hamodi9005" else "Copied @Hamodi9005")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (strings.isArabic) "نسخ المعرف" else "Copy ID", maxLines = 1)
                        }
                    }
                }
            }

            item {
                val actions = listOf(
                    Triple(if (strings.isArabic) "اقتراح ميزة جديدة" else "Suggest a Feature", Icons.Filled.Lightbulb, "Feature Request"),
                    Triple(if (strings.isArabic) "الإبلاغ عن مشكلة" else "Report an Issue", Icons.Filled.BugReport, "Bug Report"),
                    Triple(if (strings.isArabic) "طلب لعبة جديدة" else "Request a New Game", Icons.Filled.SportsEsports, "Game Request")
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions.forEach { (label, icon, subject) ->
                        NeonCard(onClick = { activeSubject = subject }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(icon, contentDescription = null, tint = RetroGold)
                                Spacer(Modifier.width(12.dp))
                                Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Icon(Icons.Filled.ChevronRight, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }
    }

    activeSubject?.let { subject ->
        AlertDialog(
            onDismissRequest = { activeSubject = null },
            title = { Text(subject) },
            text = {
                OutlinedTextField(
                    value = messageBody,
                    onValueChange = { messageBody = it },
                    label = { Text(if (strings.isArabic) "اكتب رسالتك للمطور..." else "Write your message...") },
                    minLines = 3
                )
            },
            confirmButton = {
                Button(onClick = {
                    val encoded = android.net.Uri.encode("[$subject] $messageBody")
                    onOpenUrl("https://t.me/Hamodi9005?text=$encoded")
                    activeSubject = null
                    messageBody = ""
                }) {
                    Text(if (strings.isArabic) "إرسال عبر تيليجرام" else "Send via Telegram")
                }
            },
            dismissButton = {
                TextButton(onClick = { activeSubject = null }) {
                    Text(if (strings.isArabic) "إلغاء" else "Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    strings: AppStrings,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var showPrivacy by remember { mutableStateOf(false) }
    var showTerms by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().testTag("about_screen")) {
        TopAppBar(
            title = { Text(strings.aboutApp, fontWeight = FontWeight.Bold) },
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(R.drawable.ic_app_emblem),
                            contentDescription = "JAVA EMULATOR PRO",
                            modifier = Modifier
                                .size(84.dp)
                                .clip(RoundedCornerShape(20.dp))
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("JAVA EMULATOR PRO", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(strings.appSubtitle, style = MaterialTheme.typography.bodyMedium, color = CyberCyan)
                        Text("v1.0.0 • MIDP 1.0/2.0 • CLDC 1.0/1.1", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            item {
                NeonCard {
                    Text(
                        text = if (strings.isArabic)
                            "يعمل المحاكي عبر محرك ART / DEX معزول في عملية مستقلة لتحويل وتشغيل حزم JAR و JAD محلياً على جهازك بسرعة أصلية دون رفع ملفاتك. جميع الألعاب المدمجة هي إصدارات Homebrew مجانية، ولا ينسب التطبيق حقوق أي لعبة تجارية لنفسه."
                        else
                            "The emulator compiles J2ME JAR/JAD packages to DEX and executes them natively inside an isolated Android Runtime (:game) process locally on your device. Built-in titles are original Homebrew editions; no commercial game rights are claimed.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showPrivacy = true }, modifier = Modifier.weight(1f)) {
                            Text(strings.privacyPolicy, maxLines = 1)
                        }
                        OutlinedButton(onClick = { showTerms = true }, modifier = Modifier.weight(1f)) {
                            Text(strings.termsOfUse, maxLines = 1)
                        }
                    }
                }
            }

            item {
                NeonCard(accentColor = CyberCyan, modifier = Modifier.testTag("about_opensource_card")) {
                    Text(
                        text = if (strings.isArabic) "التراخيص والمشاريع مفتوحة المصدر" else "Open-Source Licenses & Attribution",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = CyberCyan
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "• J2ME-Loader Architecture — Apache License 2.0",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• OW2 ASM Bytecode Framework (org.ow2.asm) — BSD 3-Clause License",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• Android Dalvik DX Compiler (dalvik-dx) — Apache License 2.0",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Required Copyright & APK PLUS Footer
            item {
                NeonCard(accentColor = RetroGold) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = strings.rightsFooter,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = RetroGold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("APK PLUS", style = MaterialTheme.typography.titleLarge, color = CyberCyan, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        officialChannels.forEach { ch ->
                            TextButton(onClick = { onOpenUrl(ch.url) }) {
                                Text(ch.url, color = CyberCyan)
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        Text(
                            text = strings.poweredBy,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }

    if (showPrivacy) {
        AlertDialog(
            onDismissRequest = { showPrivacy = false },
            title = { Text(strings.privacyPolicy) },
            text = {
                Text(
                    if (strings.isArabic)
                        "• جميع ملفات الألعاب وبيانات الحفظ (RMS) تُخزّن محلياً داخل مساحة التطبيق الخاصة فقط.\n• لا يقوم التطبيق برفع ملفات المستخدم أو جمع بيانات شخصية.\n• الروابط الخارجية تفتح بموافقة المستخدم وبالتزام تام بسياسات الخصوصية."
                    else
                        "• All imported JAR/JAD files and RMS saves stay strictly inside local app storage.\n• No user files or personal data are uploaded.\n• External directories open only upon explicit user action."
                )
            },
            confirmButton = { Button(onClick = { showPrivacy = false }) { Text("OK") } }
        )
    }
    if (showTerms) {
        AlertDialog(
            onDismissRequest = { showTerms = false },
            title = { Text(strings.termsOfUse) },
            text = {
                Text(
                    if (strings.isArabic)
                        "• يقتصر استخدام المحاكي على الألعاب المرخصة، المجانية، Homebrew، أو النسخ التي يملك المستخدم حق تشغيلها قانونياً.\n• تُشغَّل حزم JAR داخل بيئة معزولة ولا يُسمح بتنفيذ أكواد ضارة خارجها."
                    else
                        "• Use this emulator only with open, free, homebrew, or legally owned J2ME software.\n• JAR files execute inside an isolated sandboxed runtime."
                )
            },
            confirmButton = { Button(onClick = { showTerms = false }) { Text("OK") } }
        )
    }
}

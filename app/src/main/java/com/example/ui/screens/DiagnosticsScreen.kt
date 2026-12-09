package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import com.example.gamepad.GamepadLiveState
import com.example.j2me.engine.CrashReport
import com.example.j2me.engine.DiagnosticLogEntry
import com.example.j2me.engine.DiagnosticLogLevel
import com.example.j2me.engine.GameRuntimeCompatibilityReport
import com.example.j2me.engine.GraphicsSurfaceProbeResult
import com.example.j2me.engine.RuntimeCompatibilityStatus
import com.example.j2me.engine.RuntimeDiagnosticsSnapshot
import com.example.ui.AppStrings
import com.example.ui.SelfTestResultItem
import com.example.ui.components.AssistBadge
import com.example.ui.components.NeonCard
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.RetroGold
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsScreen(
    strings: AppStrings,
    snapshot: RuntimeDiagnosticsSnapshot,
    gamepadState: GamepadLiveState,
    crashReports: List<CrashReport>,
    logs: List<DiagnosticLogEntry>,
    selfTestResults: List<SelfTestResultItem>,
    isRunningSelfTests: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRunSelfTests: () -> Unit,
    onDeleteCrashReport: (String) -> Unit,
    onClearCrashReports: () -> Unit,
    onClearLogs: () -> Unit,
    graphicsTestResult: GraphicsSurfaceProbeResult? = null,
    isRunningGraphicsTest: Boolean = false,
    onRunGraphicsTest: () -> Unit = {},
    onBuildReportText: () -> String = { "" },
    onExportReport: () -> Unit = {},
    onNotify: (String) -> Unit = {},
    initialGameId: String? = null,
    gameLogFiles: List<File> = emptyList(),
    runtimeReports: List<GameRuntimeCompatibilityReport> = emptyList(),
    onClearRuntimeReports: () -> Unit = {}
) {
    val ar = strings.isArabic
    val formatter = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    var expandedCrashId by remember(crashReports.firstOrNull()?.id) {
        mutableStateOf(crashReports.firstOrNull()?.id)
    }
    var selectedLogFileName by remember(initialGameId, gameLogFiles) {
        val target = initialGameId?.takeIf { it.isNotBlank() }?.let { gid ->
            val safe = gid.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            gameLogFiles.firstOrNull { it.nameWithoutExtension == safe || it.nameWithoutExtension.contains(gid) }?.name
        }
        mutableStateOf(target ?: gameLogFiles.firstOrNull()?.name)
    }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) {
        onRefresh()
    }

    Column(modifier = Modifier.fillMaxSize().testTag("diagnostics_screen")) {
        TopAppBar(
            title = { Text(strings.diagnostics, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                IconButton(onClick = onRefresh, modifier = Modifier.testTag("diagnostics_refresh_btn")) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = CyberCyan)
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
            modifier = Modifier.testTag("diagnostics_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Runtime & Hardware Telemetry
            item {
                NeonCard(accentColor = CyberCyan) {
                    Text(
                        text = if (ar) "تشخيص بيئة الجافا والرسوميات" else "JAVA RUNTIME DIAGNOSTICS",
                        style = MaterialTheme.typography.titleMedium,
                        color = CyberCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    DiagRow(if (ar) "إصدار البيئة" else "Runtime Version", snapshot.runtimeVersion)
                    DiagRow(if (ar) "حالة البيئة" else "Runtime Status", snapshot.runtimeStatus)
                    DiagRow(if (ar) "حالة الجلسة" else "Game Session Status", snapshot.sessionStatus)
                    DiagRow(if (ar) "مرحلة التهيئة" else "Initialization Stage", snapshot.initializationStage)
                    DiagRow(if (ar) "معالج الرسوميات" else "Graphics Backend", snapshot.graphicsBackend)
                    DiagRow(if (ar) "حالة GPU / EGL" else "GPU / EGL Status", snapshot.gpuEglStatus)
                    DiagRow(if (ar) "حالة العرض" else "Rendering Status", snapshot.renderingStatus)
                    DiagRow(
                        if (ar) "الذاكرة المستخدمة" else "Memory Usage",
                        "${snapshot.heapUsedMb} MB / ${snapshot.heapMaxMb} MB"
                    )
                    DiagRow(
                        if (ar) "اللعبة الحالية" else "Current Game",
                        snapshot.currentGameTitle.ifBlank { if (ar) "لا توجد لعبة نشطة" else "Idle" }
                    )
                    if (snapshot.currentMidletClass.isNotBlank()) {
                        DiagRow(if (ar) "فئة MIDlet الحالية" else "Current MIDlet", snapshot.currentMidletClass)
                    }
                    DiagRow(if (ar) "ملف التوافق النشط" else "Active Profile", snapshot.activeProfile)
                    DiagRow(if (ar) "سرعة الإطارات" else "Current FPS", "${snapshot.currentFps} FPS")
                    DiagRow(
                        if (ar) "يد التحكم Gamepad" else "Gamepad Status",
                        if (gamepadState.connectedDevices.isEmpty()) {
                            if (ar) "غير متصلة (لمس / لوحة أزرار)" else "Not connected (Touch / Keypad)"
                        } else {
                            gamepadState.connectedDevices.joinToString(", ") { it.name }
                        }
                    )
                    if (snapshot.lastError.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${if (ar) "آخر خطأ:" else "Last Exception:"} ${snapshot.lastError}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CoralAlert
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val text = onBuildReportText()
                                if (text.isNotBlank()) {
                                    clipboard.setText(AnnotatedString(text))
                                    onNotify(if (ar) "تم نسخ تقرير الأعطال والسجل" else "Error report copied")
                                }
                            },
                            modifier = Modifier.testTag("diagnostics_copy_report_btn")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (ar) "نسخ التقرير" else "Copy Error Report", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onExportReport,
                            modifier = Modifier.testTag("diagnostics_export_log_btn")
                        ) {
                            Icon(Icons.Filled.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (ar) "تصدير السجل" else "Export Log", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onClearLogs,
                            modifier = Modifier.testTag("diagnostics_clear_logs_btn")
                        ) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp), tint = CoralAlert)
                            Spacer(Modifier.width(6.dp))
                            Text(if (ar) "مسح السجل" else "Clear Logs", color = CoralAlert, maxLines = 1)
                        }
                    }
                }
            }

            // 2. Supported APIs
            item {
                NeonCard {
                    Text(
                        text = if (ar) "الواجهات والمكتبات المتاحة" else "Available J2ME APIs",
                        style = MaterialTheme.typography.titleMedium,
                        color = NeonEmerald,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        snapshot.supportedApis.forEach { api ->
                            AssistBadge(text = api, color = CyberCyan)
                        }
                    }
                }
            }

            // 3. Interactive Graphics & Runtime Self-Test Runner
            item {
                NeonCard(accentColor = RetroGold, modifier = Modifier.testTag("diagnostics_selftest_card")) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (ar) "اختبارات المحرك والشاشة" else "Graphics & Runtime Self-Tests",
                            style = MaterialTheme.typography.titleMedium,
                            color = RetroGold,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (ar) "اختبار فعلي لتهيئة الشاشة، OpenGL/EGL، مترجم ASM/DEX، M3G، JAD، RMS والذاكرة"
                            else "Live probes for Graphics Surface, OpenGL/EGL, ASM/DEX, M3G, JAD, RMS, and memory",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onRunGraphicsTest,
                                enabled = !isRunningGraphicsTest,
                                modifier = Modifier.testTag("diagnostics_test_graphics_btn")
                            ) {
                                if (isRunningGraphicsTest) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Filled.Monitor, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (ar) "اختبار الشاشة" else "Test Graphics", maxLines = 1)
                                }
                            }
                            Button(
                                onClick = onRunSelfTests,
                                enabled = !isRunningSelfTests,
                                modifier = Modifier.testTag("diagnostics_run_selftest_btn")
                            ) {
                                if (isRunningSelfTests) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                } else {
                                    Icon(Icons.Filled.PlayCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (ar) "اختبار بيئة الجافا" else "Test Runtime", maxLines = 1)
                                }
                            }
                        }
                    }

                    graphicsTestResult?.let { probe ->
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (probe.framebufferOk) Icons.Filled.CheckCircle else Icons.Filled.Error,
                                contentDescription = null,
                                tint = if (probe.framebufferOk) NeonEmerald else CoralAlert,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (probe.framebufferOk) {
                                        if (ar) "اختبار الرسوميات والشاشة: ناجح (${probe.elapsedMs} ms)"
                                        else "Graphics Surface Probe: PASSED (${probe.elapsedMs} ms)"
                                    } else {
                                        if (ar) "اختبار الرسوميات والشاشة: فشل"
                                        else "Graphics Surface Probe: FAILED"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (probe.framebufferOk) NeonEmerald else CoralAlert
                                )
                                Text(
                                    text = "${probe.activeBackendLabel} • ${probe.detail}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (selfTestResults.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        val passedCount = selfTestResults.count { it.passed }
                        Text(
                            text = if (ar) "النتيجة: $passedCount من ${selfTestResults.size} اختبارات ناجحة"
                            else "Result: $passedCount / ${selfTestResults.size} checks passed",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (passedCount == selfTestResults.size) NeonEmerald else CoralAlert
                        )
                        Spacer(Modifier.height(6.dp))
                        selfTestResults.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (item.passed) Icons.Filled.CheckCircle else Icons.Filled.Error,
                                    contentDescription = null,
                                    tint = if (item.passed) NeonEmerald else CoralAlert,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (ar) item.titleAr else item.titleEn,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = item.detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3.5. Per-Game Runtime Compatibility Reports ("تعمل" / "تعمل جزئياً" / "فشلت")
            item {
                NeonCard(
                    accentColor = NeonEmerald,
                    modifier = Modifier.testTag("diagnostics_runtime_compat_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (ar) "تقارير التوافق بعد التشغيل (${runtimeReports.size})"
                            else "Runtime Compatibility Reports (${runtimeReports.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = NeonEmerald,
                            fontWeight = FontWeight.Bold
                        )
                        if (runtimeReports.isNotEmpty()) {
                            TextButton(
                                onClick = onClearRuntimeReports,
                                modifier = Modifier.testTag("diagnostics_clear_compat_btn")
                            ) {
                                Text(if (ar) "مسح" else "Clear", color = CoralAlert)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (runtimeReports.isEmpty()) {
                        Text(
                            text = if (ar) "لم يتم تسجيل أي تشغيل فعلي بعد. ستظهر هنا حالة كل لعبة والواجهات الناقصة فور تشغيلها."
                            else "No runtime sessions recorded yet. Game execution status and missing APIs appear here after launch.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            runtimeReports.forEach { rep ->
                                val statusColor = when (rep.status) {
                                    RuntimeCompatibilityStatus.WORKING -> NeonEmerald
                                    RuntimeCompatibilityStatus.PARTIAL -> RetroGold
                                    RuntimeCompatibilityStatus.FAILED -> CoralAlert
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0x6606030D), RoundedCornerShape(10.dp))
                                        .padding(10.dp)
                                        .testTag("runtime_report_${rep.gameId}")
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = rep.gameTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AssistBadge(
                                            text = if (ar) rep.status.labelAr else rep.status.labelEn,
                                            color = statusColor
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    val metrics = buildList {
                                        if (rep.maxFps > 0) add("${rep.maxFps} FPS")
                                        if (rep.firstFrameMs > 0L) add("${rep.firstFrameMs}ms")
                                        add(if (rep.dexCached) "DEX Cached" else "DEX Compiled")
                                    }.joinToString(" • ")
                                    Text(
                                        text = metrics,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = CyberCyan
                                    )
                                    if (rep.lastClassMethod.isNotBlank()) {
                                        Text(
                                            text = "${if (ar) "آخر استدعاء:" else "Last Trace:"} ${rep.lastClassMethod}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (rep.errorMessage.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = rep.errorMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = CoralAlert
                                        )
                                    }
                                    if (rep.missingApis.isNotEmpty()) {
                                        Spacer(Modifier.height(6.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            rep.missingApis.forEach { api ->
                                                AssistBadge(text = api, color = RetroGold)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    OutlinedButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(rep.formatSummaryText(ar)))
                                            onNotify(if (ar) "تم نسخ تقرير توافق اللعبة" else "Copied game compatibility report")
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("copy_compat_${rep.gameId}")
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (ar) "نسخ التقرير" else "Copy Report", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Crash Reports Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().testTag("diagnostics_crash_reports_section"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (ar) "تقارير الأعطال (${crashReports.size})" else "Crash Reports (${crashReports.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (crashReports.isNotEmpty()) {
                        TextButton(onClick = onClearCrashReports) {
                            Text(if (ar) "مسح الكل" else "Clear All", color = CoralAlert)
                        }
                    }
                }
            }

            if (crashReports.isEmpty()) {
                item {
                    NeonCard {
                        Text(
                            text = if (ar) "لا توجد أعطال مسجلة." else "No crash reports recorded.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NeonEmerald
                        )
                    }
                }
            } else {
                items(crashReports, key = { it.id }) { report ->
                    val expanded = expandedCrashId == report.id
                    NeonCard(accentColor = CoralAlert) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${report.gameTitle} • ${report.errorType}", fontWeight = FontWeight.Bold, color = CoralAlert)
                                Text(
                                    text = "${report.stage} • ${report.memoryUsedMb} MB • ${formatter.format(Date(report.timestampMs))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { expandedCrashId = if (expanded) null else report.id }) {
                                Icon(
                                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = "Details"
                                )
                            }
                            IconButton(onClick = { onDeleteCrashReport(report.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = CoralAlert)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(report.message, style = MaterialTheme.typography.bodySmall)
                        if (report.missingApis.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                report.missingApis.forEach { api ->
                                    AssistBadge(text = api, color = RetroGold)
                                }
                            }
                        }
                        if (expanded && report.stackTrace.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = report.stackTrace,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = {
                                    val detail = buildString {
                                        appendLine("${report.gameTitle} (${report.errorType})")
                                        appendLine("Stage: ${report.stage}")
                                        appendLine("Message: ${report.message}")
                                        appendLine(report.stackTrace)
                                    }
                                    clipboard.setText(AnnotatedString(detail))
                                    onNotify(if (ar) "تم نسخ سجل الخطأ" else "Copied stack trace")
                                }
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (ar) "نسخ السجل" else "Copy Trace", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 4.5. Per-Game ART Runtime Log Files
            item {
                NeonCard(accentColor = CyberCyan, modifier = Modifier.testTag("diagnostics_game_logs_card")) {
                    Text(
                        text = if (ar) "سجلات تشغيل الألعاب (${gameLogFiles.size})" else "Per-Game Logs (${gameLogFiles.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = CyberCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    if (gameLogFiles.isEmpty()) {
                        Text(
                            text = if (ar) "لا توجد سجلات ألعاب محفوظة بعد. شغّل أي لعبة لعرض سجلها الكامل هنا."
                            else "No per-game log files recorded yet. Launch a game to inspect its execution log here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            gameLogFiles.forEach { f ->
                                FilterChip(
                                    selected = selectedLogFileName == f.name,
                                    onClick = { selectedLogFileName = f.name },
                                    label = { Text(f.nameWithoutExtension, maxLines = 1) }
                                )
                            }
                        }
                        val activeFile = gameLogFiles.firstOrNull { it.name == selectedLogFileName } ?: gameLogFiles.first()
                        val logText = remember(activeFile.absolutePath, activeFile.lastModified()) {
                            runCatching { activeFile.readText().takeLast(8000) }.getOrDefault("")
                        }
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 90.dp, max = 220.dp)
                                .background(Color(0x8806030D), RoundedCornerShape(10.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = logText.ifBlank { if (ar) "(السجل فارغ)" else "(Empty log)" },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = Color(0xFFE2E8F0),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (logText.isNotBlank()) {
                                        clipboard.setText(AnnotatedString(logText))
                                        onNotify(if (ar) "تم نسخ سجل اللعبة" else "Copied game log")
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("diagnostics_copy_game_log_btn")
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (ar) "نسخ السجل" else "Copy Log", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    if (logText.isNotBlank()) {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "JAVA EMULATOR PRO - ${activeFile.name}")
                                            putExtra(Intent.EXTRA_TEXT, logText)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(share, "Share Log"))
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("diagnostics_share_game_log_btn")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (ar) "مشاركة" else "Share", maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 5. Live Logs Section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().testTag("diagnostics_logs_section"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (ar) "سجل الأحداث المباشر (${logs.size})" else "Runtime Logs (${logs.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (logs.isNotEmpty()) {
                        TextButton(onClick = onClearLogs) {
                            Text(if (ar) "مسح السجل" else "Clear Logs", color = CyberCyan)
                        }
                    }
                }
            }

            if (logs.isEmpty()) {
                item {
                    NeonCard {
                        Text(
                            text = if (ar) "السجل فارغ حالياً. شغّل لعبة أو اختباراً لعرض الأحداث."
                            else "No logs yet. Launch a game or run self-tests to see runtime logs.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(logs.asReversed().take(80)) { entry ->
                    val lvlColor = when (entry.level) {
                        DiagnosticLogLevel.INFO -> CyberCyan
                        DiagnosticLogLevel.WARN -> RetroGold
                        DiagnosticLogLevel.ERROR -> CoralAlert
                    }
                    NeonCard(accentColor = lvlColor.copy(alpha = 0.5f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AssistBadge(text = entry.tag, color = lvlColor)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatter.format(Date(entry.timestampMs)),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = entry.message,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFontFamily
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.gamepad.GamepadLiveState
import com.example.j2me.engine.CrashReport
import com.example.j2me.engine.DiagnosticLogEntry
import com.example.j2me.engine.DiagnosticLogLevel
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
    onClearLogs: () -> Unit
) {
    val ar = strings.isArabic
    val formatter = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    var expandedCrashId by remember { mutableStateOf<String?>(null) }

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
                        text = if (ar) "حالة المحرك والذاكرة" else "Runtime & Hardware Telemetry",
                        style = MaterialTheme.typography.titleMedium,
                        color = CyberCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    DiagRow(if (ar) "إصدار البيئة" else "Runtime Version", snapshot.runtimeVersion)
                    DiagRow(if (ar) "معالج الرسوميات" else "Graphics Backend", snapshot.graphicsBackend)
                    DiagRow(
                        if (ar) "الذاكرة المستخدمة" else "Memory Status",
                        "${snapshot.heapUsedMb} MB / ${snapshot.heapMaxMb} MB"
                    )
                    DiagRow(
                        if (ar) "يد التحكم Gamepad" else "Gamepad Status",
                        if (gamepadState.connectedDevices.isEmpty()) {
                            if (ar) "غير متصلة (لمس / لوحة أزرار)" else "Not connected (Touch / Keypad)"
                        } else {
                            gamepadState.connectedDevices.joinToString(", ") { it.name }
                        }
                    )
                    DiagRow(
                        if (ar) "اللعبة الحالية" else "Current Game",
                        snapshot.currentGameTitle.ifBlank { if (ar) "لا توجد لعبة نشطة" else "Idle" }
                    )
                    DiagRow(if (ar) "ملف التوافق النشط" else "Active Profile", snapshot.activeProfile)
                    DiagRow(if (ar) "سرعة الإطارات" else "Current FPS", "${snapshot.currentFps} FPS")
                    if (snapshot.lastError.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${if (ar) "آخر خطأ:" else "Last Error:"} ${snapshot.lastError}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CoralAlert
                        )
                    }
                }
            }

            // 2. Supported APIs
            item {
                NeonCard {
                    Text(
                        text = if (ar) "الواجهات والمكتبات المدعومة" else "Supported J2ME APIs",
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

            // 3. Interactive Self-Test Runner
            item {
                NeonCard(accentColor = RetroGold, modifier = Modifier.testTag("diagnostics_selftest_card")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (ar) "الاختبار الذاتي للمحاكي" else "Engine Self-Test Suite",
                                style = MaterialTheme.typography.titleMedium,
                                color = RetroGold,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (ar) "فحص فعلي لـ VM و M3G و JAD و RMS والذاكرة"
                                else "Live checks for VM, M3G, JAD, RMS, and memory",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = onRunSelfTests,
                            enabled = !isRunningSelfTests,
                            modifier = Modifier.testTag("diagnostics_run_selftest_btn")
                        ) {
                            if (isRunningSelfTests) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Text(if (ar) "تشغيل الفحص" else "Run Tests", maxLines = 1)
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

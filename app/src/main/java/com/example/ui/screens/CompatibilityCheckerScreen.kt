package com.example.ui.screens

import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.GameEntity
import com.example.j2me.parser.CompatibilityStatus
import com.example.j2me.parser.JarCompatibilityReport
import com.example.ui.AppStrings
import com.example.ui.components.AssistBadge
import com.example.ui.components.NeonCard
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.RetroGold

data class GameCompatibilityReportItem(
    val id: String,
    val title: String,
    val vendor: String,
    val resolution: String,
    val isExternalInspection: Boolean,
    val gameEntity: GameEntity?,
    val report: JarCompatibilityReport
)

private enum class CompatFilter(val ar: String, val en: String) {
    ALL("الكل", "All"),
    FULL("متوافق بالكامل", "Full"),
    PARTIAL("مع تحذيرات", "With Warnings"),
    M3G("ثلاثي الأبعاد 3D", "3D (M3G / Mascot)")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompatibilityCheckerScreen(
    strings: AppStrings,
    reports: List<GameCompatibilityReportItem>,
    inspectedExternal: GameCompatibilityReportItem?,
    isScanning: Boolean,
    onBack: () -> Unit,
    onRescanLibrary: () -> Unit,
    onInspectExternalJar: () -> Unit,
    onPlayGame: (GameEntity) -> Unit
) {
    val ar = strings.isArabic
    var filter by remember { mutableStateOf(CompatFilter.ALL) }

    val warningList = remember(reports) {
        reports.filter {
            it.report.status == CompatibilityStatus.PARTIAL ||
                it.report.warnings.isNotEmpty() ||
                it.report.unsupportedApis.isNotEmpty()
        }
    }
    val displayed = remember(reports, filter) {
        when (filter) {
            CompatFilter.ALL -> reports
            CompatFilter.FULL -> reports.filter { it.report.status == CompatibilityStatus.FULL && it.report.warnings.isEmpty() }
            CompatFilter.PARTIAL -> warningList
            CompatFilter.M3G -> reports.filter { it.report.usesM3g || it.report.usesMascot3d }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("compatibility_checker_screen")
    ) {
        TopAppBar(
            title = { Text(strings.compatibilityChecker, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                IconButton(onClick = onRescanLibrary, modifier = Modifier.testTag("compat_rescan_btn")) {
                    Icon(Icons.Filled.Refresh, contentDescription = if (ar) "إعادة الفحص" else "Rescan")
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
            modifier = Modifier.testTag("compat_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Runtime Engine Capabilities Overview
            item {
                NeonCard(accentColor = CyberCyan) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = CyberCyan)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (ar) "قدرات المحرك الحالية (Runtime Capabilities)" else "Current Runtime Capabilities",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = CyberCyan
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (ar)
                            "يدعم المحاكي تشغيل تطبيقات MIDP 1.0/2.1 و CLDC 1.0/1.1 مع معالج رسومات ثلاثية الأبعاد JSR-184 (M3G) و Mascot Capsule v3، بالإضافة إلى GameCanvas والصوت MMAPI/Tone وتخزين RMS. أي واجهة اختيارية يتم التعامل معها كتحذير فقط ولا تمنع تشغيل اللعبة."
                        else
                            "Supports MIDP 1.0/2.1, CLDC 1.0/1.1, JSR-184 M3G 3D, Mascot Capsule v3 3D, GameCanvas, MMAPI Audio/Tone, Vendor extensions (Nokia/SE/Samsung/Siemens/Motorola), and RMS storage. Optional APIs emit warnings without blocking playback.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistBadge("MIDP 1.0 / 2.1", NeonEmerald)
                        AssistBadge("CLDC 1.0 / 1.1", NeonEmerald)
                        AssistBadge("JSR-184 M3G 3D", CyberCyan)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistBadge("Mascot Capsule v3", CyberCyan)
                        AssistBadge("MMAPI / Tone", NeonEmerald)
                        AssistBadge("RMS / GameCanvas", NeonEmerald)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistBadge(
                            if (ar) "الشبكات: اختيارية (حسب اللعبة)" else "HTTP: Per-Game Toggle",
                            RetroGold
                        )
                        AssistBadge(
                            if (ar) "تحذيرات: BT / Location (Best-Effort)" else "Stubs: BT / Location (Safe)",
                            RetroGold
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onInspectExternalJar,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("compat_pick_jar_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (ar) "فحص ملف JAR خارجي قبل التشغيل" else "Inspect External .JAR Before Running")
                    }
                }
            }

            if (inspectedExternal != null) {
                item {
                    CompatibilityReportCard(
                        item = inspectedExternal,
                        ar = ar,
                        strings = strings,
                        onPlay = null
                    )
                }
            }

            // Dedicated Summary for Games With Compatibility Warnings (Never Blocked)
            item {
                NeonCard(
                    accentColor = if (warningList.isEmpty()) NeonEmerald else RetroGold,
                    modifier = Modifier.testTag("compat_unsupported_summary_card")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (warningList.isEmpty()) Icons.Filled.CheckCircle else Icons.Filled.Info,
                            contentDescription = null,
                            tint = if (warningList.isEmpty()) NeonEmerald else RetroGold
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (ar)
                                "الألعاب ذات التحذيرات الاختيارية (${warningList.size})"
                            else
                                "Games With Optional API Warnings (${warningList.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (warningList.isEmpty()) {
                            if (ar) "جميع الألعاب المفحوصة حالياً متوافقة وجاهزة للتشغيل الفوري بدون أي تحذيرات."
                            else "All scanned games in your library are fully compatible and ready to run with zero warnings."
                        } else {
                            if (ar) "الألعاب التالية تتضمن واجهات اختيارية (مثل Bluetooth أو Location) وتعمل بوضع Best-Effort دون منع التشغيل:"
                            else "The following games reference optional JSRs (e.g. Bluetooth, Location, M2G) and launch in best-effort mode:"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Filter chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CompatFilter.entries) { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(if (ar) f.ar else f.en) }
                        )
                    }
                }
            }

            if (isScanning) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }

            items(displayed, key = { it.id }) { item ->
                CompatibilityReportCard(
                    item = item,
                    ar = ar,
                    strings = strings,
                    onPlay = item.gameEntity?.let { g -> { onPlayGame(g) } }
                )
            }
        }
    }
}

@Composable
private fun CompatibilityReportCard(
    item: GameCompatibilityReportItem,
    ar: Boolean,
    strings: AppStrings,
    onPlay: (() -> Unit)?
) {
    val report = item.report
    val statusColor = when (report.status) {
        CompatibilityStatus.FULL -> NeonEmerald
        CompatibilityStatus.PARTIAL -> RetroGold
        CompatibilityStatus.UNSUPPORTED -> CoralAlert
    }

    NeonCard(
        accentColor = statusColor,
        modifier = Modifier.testTag("compat_card_${item.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${item.vendor} • ${item.resolution}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AssistBadge(
                text = if (ar) report.status.ar else report.status.en,
                color = statusColor
            )
        }

        Spacer(Modifier.height(8.dp))

        // MIDP / CLDC / Subsystems grid
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistBadge("MIDP: ${report.midpVersion}", CyberCyan)
            AssistBadge("CLDC: ${report.cldcVersion}", CyberCyan)
            AssistBadge(
                text = if (report.usesM3g) (if (ar) "M3G 3D: مستخدم ومدعوم" else "M3G 3D: Used & Supported")
                else (if (ar) "M3G 3D: مدعوم (2D فقط)" else "M3G 3D: Supported (2D game)"),
                color = if (report.usesM3g) NeonEmerald else MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistBadge(
                text = (if (ar) "الصوت: " else "Audio: ") + if (report.usesAudio) (if (ar) "مدعوم" else "Used/OK") else (if (ar) "غير مطلوب" else "Unused"),
                color = if (report.usesAudio) NeonEmerald else MaterialTheme.colorScheme.onSurfaceVariant
            )
            AssistBadge(
                text = "GameCanvas: " + if (report.usesGameCanvas) (if (ar) "مدعوم" else "Used/OK") else (if (ar) "LCDUI" else "Standard"),
                color = if (report.usesGameCanvas) NeonEmerald else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistBadge(
                text = "RMS: " + if (report.usesRms) (if (ar) "مدعوم" else "Used/OK") else (if (ar) "غير مطلوب" else "Unused"),
                color = if (report.usesRms) NeonEmerald else MaterialTheme.colorScheme.onSurfaceVariant
            )
            AssistBadge(
                text = (if (ar) "الشبكات: " else "Net: ") + if (report.usesNetworking) (if (ar) "وضع أوفلاين" else "Offline Stub") else (if (ar) "أوفلاين" else "None"),
                color = if (report.usesNetworking) RetroGold else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (report.detectedApis.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = (if (ar) "الواجهات المكتشفة: " else "Required APIs: ") + report.detectedApis.joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (report.warnings.isNotEmpty() || report.unsupportedApis.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            val combinedWarnings = (report.warnings + report.unsupportedApis).distinct()
            Text(
                text = (if (ar) "تحذيرات (لا تمنع التشغيل): " else "Warnings (non-blocking): ") + combinedWarnings.joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = RetroGold,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (report.usesMascot3d) {
            Spacer(Modifier.height(4.dp))
            AssistBadge(if (ar) "Mascot Capsule 3D: مدعوم" else "Mascot Capsule v3: Supported", CyberCyan)
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = if (ar) {
                if (report.testedRuntimeVerified) "حالة التحقق: تم التحقق من التشغيل الفعلي"
                else "حالة التحقق: فحص ساكن لملف البايتكود فقط (لم يُختبر تشغيل اللعبة بعد)"
            } else {
                if (report.testedRuntimeVerified) "Verification: Runtime execution verified"
                else "Verification: Static bytecode scan only (runtime untested)"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (report.testedRuntimeVerified) NeonEmerald else RetroGold
        )

        if (onPlay != null) {
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onPlay,
                modifier = Modifier.fillMaxWidth().height(38.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(strings.playNow)
            }
        }
    }
}

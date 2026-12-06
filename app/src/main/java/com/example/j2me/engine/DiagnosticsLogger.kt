package com.example.j2me.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.DateFormat
import java.util.ArrayDeque
import java.util.Date

enum class DiagnosticLogLevel { INFO, WARN, ERROR }

data class DiagnosticLogEntry(
    val timestampMs: Long,
    val tag: String,
    val level: DiagnosticLogLevel,
    val message: String
)

data class RuntimeDiagnosticsSnapshot(
    val runtimeVersion: String = "Java ME CLDC 1.1 / MIDP 2.1 + JSR-184",
    val runtimeStatus: String = "IDLE",
    val supportedApis: List<String> = listOf(
        "CLDC 1.0 / 1.1",
        "MIDP 1.0 / 2.0 / 2.1",
        "LCDUI & GameCanvas",
        "Nokia UI (FullCanvas / DirectGraphics)",
        "JSR-135 MMAPI Audio & Tone",
        "JSR-184 M3G Mobile 3D Graphics",
        "JSR-75 FileConnection (Sandboxed)",
        "RMS RecordStore"
    ),
    val graphicsBackend: String = "OpenGL ES 2.0 (EGL) + Software Z-Buffer",
    val gpuEglStatus: String = "Ready (Pending Probe)",
    val currentGameTitle: String = "",
    val currentGameId: String = "",
    val currentMidletClass: String = "",
    val sessionStatus: String = GameSessionPhase.IDLE.name,
    val initializationStage: String = GameSessionPhase.IDLE.labelEn,
    val renderingStatus: String = "Standby",
    val activeProfile: String = CompatibilityProfile.AUTO.labelEn,
    val lastError: String = "",
    val missingApis: List<String> = emptyList(),
    val currentFps: Int = 0,
    val heapUsedMb: Long = 0L,
    val heapMaxMb: Long = 0L
)

object DiagnosticsLogger {
    private const val MAX_LOGS = 400
    private val lock = Any()
    private val ringBuffer = ArrayDeque<DiagnosticLogEntry>(MAX_LOGS)

    private val _logs = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val logs: StateFlow<List<DiagnosticLogEntry>> = _logs.asStateFlow()

    private val _snapshot = MutableStateFlow(RuntimeDiagnosticsSnapshot())
    val snapshot: StateFlow<RuntimeDiagnosticsSnapshot> = _snapshot.asStateFlow()

    fun log(tag: String, message: String, level: DiagnosticLogLevel = DiagnosticLogLevel.INFO) {
        val entry = DiagnosticLogEntry(
            timestampMs = System.currentTimeMillis(),
            tag = tag,
            level = level,
            message = message
        )
        val snapshotList = synchronized(lock) {
            if (ringBuffer.size >= MAX_LOGS) {
                ringBuffer.removeFirst()
            }
            ringBuffer.addLast(entry)
            ringBuffer.toList()
        }
        _logs.value = snapshotList
    }

    fun clearLogs() {
        synchronized(lock) {
            ringBuffer.clear()
        }
        _logs.value = emptyList()
    }

    fun updateSnapshot(transform: (RuntimeDiagnosticsSnapshot) -> RuntimeDiagnosticsSnapshot) {
        val rt = Runtime.getRuntime()
        val usedMb = ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)).coerceAtLeast(1L)
        val maxMb = (rt.maxMemory() / (1024L * 1024L)).coerceAtLeast(usedMb)
        _snapshot.value = transform(_snapshot.value).copy(
            heapUsedMb = usedMb,
            heapMaxMb = maxMb
        )
    }

    fun refreshMemoryMetrics() {
        val rt = Runtime.getRuntime()
        val usedMb = ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)).coerceAtLeast(1L)
        val maxMb = (rt.maxMemory() / (1024L * 1024L)).coerceAtLeast(usedMb)
        _snapshot.value = _snapshot.value.copy(
            heapUsedMb = usedMb,
            heapMaxMb = maxMb
        )
    }

    fun buildFormattedReport(crashReports: List<CrashReport> = emptyList(), gamepadSummary: String = ""): String {
        refreshMemoryMetrics()
        val s = _snapshot.value
        val logsCopy = synchronized(lock) { ringBuffer.toList() }
        val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
        return buildString {
            appendLine("=== JAVA EMULATOR PRO DIAGNOSTICS REPORT ===")
            appendLine("Generated: ${fmt.format(Date())}")
            appendLine("Runtime Version: ${s.runtimeVersion}")
            appendLine("Runtime Status: ${s.runtimeStatus}")
            appendLine("Session Status: ${s.sessionStatus}")
            appendLine("Initialization Stage: ${s.initializationStage}")
            appendLine("Graphics Backend: ${s.graphicsBackend}")
            appendLine("GPU / EGL Status: ${s.gpuEglStatus}")
            appendLine("Rendering Status: ${s.renderingStatus}")
            appendLine("Memory Usage: ${s.heapUsedMb} MB / ${s.heapMaxMb} MB")
            appendLine("Current Game: ${s.currentGameTitle.ifBlank { "None" }} (${s.currentGameId.ifBlank { "-" }})")
            appendLine("Current MIDlet: ${s.currentMidletClass.ifBlank { "None" }}")
            appendLine("Active Profile: ${s.activeProfile}")
            appendLine("FPS: ${s.currentFps}")
            if (gamepadSummary.isNotBlank()) appendLine("Gamepad: $gamepadSummary")
            if (s.lastError.isNotBlank()) appendLine("Last Error: ${s.lastError}")
            if (s.missingApis.isNotEmpty()) appendLine("Missing APIs: ${s.missingApis.joinToString(", ")}")
            appendLine("Supported APIs: ${s.supportedApis.joinToString(", ")}")
            appendLine()
            appendLine("--- Crash Reports (${crashReports.size}) ---")
            crashReports.take(10).forEach { r ->
                appendLine("[${fmt.format(Date(r.timestampMs))}] ${r.gameTitle} (${r.stage}) ${r.errorType}: ${r.message}")
                if (r.stackTrace.isNotBlank()) {
                    appendLine(r.stackTrace.lines().take(6).joinToString("\n"))
                }
            }
            appendLine()
            appendLine("--- Runtime Logs (${logsCopy.size}) ---")
            logsCopy.takeLast(80).forEach { l ->
                appendLine("[${fmt.format(Date(l.timestampMs))}] [${l.level}] [${l.tag}] ${l.message}")
            }
        }
    }
}

package com.example.j2me.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque

enum class DiagnosticLogLevel { INFO, WARN, ERROR }

data class DiagnosticLogEntry(
    val timestampMs: Long,
    val tag: String,
    val level: DiagnosticLogLevel,
    val message: String
)

data class RuntimeDiagnosticsSnapshot(
    val runtimeVersion: String = "Java ME CLDC 1.1 / MIDP 2.1 + JSR-184",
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
    val currentGameTitle: String = "",
    val currentGameId: String = "",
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
}

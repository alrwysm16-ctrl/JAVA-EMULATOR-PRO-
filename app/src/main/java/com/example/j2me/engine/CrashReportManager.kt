package com.example.j2me.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.UUID

data class CrashReport(
    val id: String,
    val timestampMs: Long,
    val gameId: String,
    val gameTitle: String,
    val stage: String,
    val errorType: String,
    val message: String,
    val missingApis: List<String>,
    val memoryUsedMb: Long,
    val stackTrace: String
)

class CrashReportManager(private val filesDir: File) {

    private val reportsDir: File = File(filesDir, "crash_reports").apply { mkdirs() }
    private val lock = Any()

    private val _reports = MutableStateFlow<List<CrashReport>>(emptyList())
    val reports: StateFlow<List<CrashReport>> = _reports.asStateFlow()

    init {
        refreshReports()
    }

    fun refreshReports() {
        val loaded = synchronized(lock) {
            val files = reportsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                ?.sortedByDescending { it.lastModified() }
                ?: emptyList()
            files.mapNotNull { file -> parseFile(file) }
        }
        _reports.value = loaded
    }

    fun recordCrash(
        gameId: String,
        gameTitle: String,
        stage: String,
        errorType: String,
        message: String,
        missingApis: List<String> = emptyList(),
        throwable: Throwable? = null
    ): CrashReport {
        val rt = Runtime.getRuntime()
        val memMb = ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)).coerceAtLeast(1L)
        val stack = if (throwable != null) {
            StringWriter().also { sw -> throwable.printStackTrace(PrintWriter(sw)) }.toString().take(4000)
        } else {
            ""
        }
        val report = CrashReport(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            gameId = gameId,
            gameTitle = gameTitle.ifBlank { gameId.ifBlank { "Unknown MIDlet" } },
            stage = stage,
            errorType = errorType,
            message = message.ifBlank { errorType },
            missingApis = missingApis.distinct(),
            memoryUsedMb = memMb,
            stackTrace = stack
        )

        synchronized(lock) {
            runCatching {
                val map = linkedMapOf<String, Any?>(
                    "id" to report.id,
                    "timestampMs" to report.timestampMs,
                    "gameId" to report.gameId,
                    "gameTitle" to report.gameTitle,
                    "stage" to report.stage,
                    "errorType" to report.errorType,
                    "message" to report.message,
                    "missingApis" to report.missingApis,
                    "memoryUsedMb" to report.memoryUsedMb,
                    "stackTrace" to report.stackTrace
                )
                val file = File(reportsDir, "${report.timestampMs}_${report.id.take(8)}.json")
                file.writeText(SimpleJson.stringify(map, indent = 2))
                pruneOldReportsLocked()
            }
        }
        DiagnosticsLogger.log("CRASH", "${report.gameTitle} [$stage]: ${report.message}", DiagnosticLogLevel.ERROR)
        DiagnosticsLogger.updateSnapshot { it.copy(lastError = report.message, missingApis = report.missingApis) }
        refreshReports()
        return report
    }

    fun deleteReport(id: String) {
        synchronized(lock) {
            reportsDir.listFiles()?.filter { it.name.contains(id.take(8)) || parseFile(it)?.id == id }?.forEach {
                runCatching { it.delete() }
            }
        }
        refreshReports()
    }

    fun clearAll() {
        synchronized(lock) {
            reportsDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
        _reports.value = emptyList()
    }

    private fun pruneOldReportsLocked() {
        val all = reportsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        if (all.size > 30) {
            all.drop(30).forEach { runCatching { it.delete() } }
        }
    }

    private fun parseFile(file: File): CrashReport? = runCatching {
        val o = SimpleJson.parseObject(file.readText()) ?: return@runCatching null
        val apisRaw = (o["missingApis"] as? List<*>) ?: emptyList<Any?>()
        val apis = apisRaw.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }
        CrashReport(
            id = o["id"]?.toString().orEmpty(),
            timestampMs = (o["timestampMs"] as? Number)?.toLong() ?: 0L,
            gameId = o["gameId"]?.toString().orEmpty(),
            gameTitle = o["gameTitle"]?.toString().orEmpty(),
            stage = o["stage"]?.toString().orEmpty(),
            errorType = o["errorType"]?.toString().orEmpty(),
            message = o["message"]?.toString().orEmpty(),
            missingApis = apis,
            memoryUsedMb = (o["memoryUsedMb"] as? Number)?.toLong() ?: 0L,
            stackTrace = o["stackTrace"]?.toString().orEmpty()
        )
    }.getOrNull()
}

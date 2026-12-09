package com.example.j2me.engine

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class RuntimeCompatibilityStatus(val labelAr: String, val labelEn: String) {
    WORKING("تعمل", "Working"),
    PARTIAL("تعمل جزئياً", "Partial"),
    FAILED("فشلت", "Failed");

    companion object {
        fun fromName(raw: String?): RuntimeCompatibilityStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FAILED
    }
}

data class GameRuntimeCompatibilityReport(
    val gameId: String,
    val gameTitle: String,
    val status: RuntimeCompatibilityStatus,
    val missingApis: List<String> = emptyList(),
    val lastClassMethod: String = "",
    val errorMessage: String = "",
    val maxFps: Int = 0,
    val firstFrameMs: Long = 0L,
    val dexCached: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun formatSummaryText(arabic: Boolean = true): String = buildString {
        appendLine("=== ${if (arabic) "تقرير توافق اللعبة" else "Game Compatibility Report"} ===")
        appendLine("${if (arabic) "اللعبة:" else "Game:"} $gameTitle ($gameId)")
        appendLine("${if (arabic) "الحالة:" else "Status:"} ${if (arabic) status.labelAr else status.labelEn}")
        if (maxFps > 0) appendLine("FPS: $maxFps")
        if (firstFrameMs > 0L) appendLine("First Frame: ${firstFrameMs}ms")
        if (lastClassMethod.isNotBlank()) {
            appendLine("${if (arabic) "آخر كلاس ودالة:" else "Last Class/Method:"} $lastClassMethod")
        }
        if (errorMessage.isNotBlank()) {
            appendLine("${if (arabic) "الخطأ:" else "Error:"} $errorMessage")
        }
        if (missingApis.isNotEmpty()) {
            appendLine("${if (arabic) "الواجهات الناقصة/غير المدعومة:" else "Missing/Unsupported APIs:"}")
            missingApis.forEach { appendLine("  - $it") }
        }
    }
}

data class ActiveGameSessionMarker(
    val gameId: String,
    val gameTitle: String,
    val startedAtMs: Long,
    val lastStage: String,
    val lastClassMethod: String
)

/**
 * Cross-process JSON persistence for per-game runtime compatibility reports and
 * abnormal :game process termination detection.
 */
class GameRuntimeReportStore(private val filesDir: File) {

    private val reportsDir = File(filesDir, "compat_reports").apply { mkdirs() }
    private val activeMarkerFile = File(filesDir, "active_game_session.json")

    fun saveReport(report: GameRuntimeCompatibilityReport) {
        synchronized(fileLock) {
            runCatching {
                reportsDir.mkdirs()
                val dest = File(reportsDir, "${safeId(report.gameId)}.json")
                val tmp = File(reportsDir, "${safeId(report.gameId)}.json.tmp")
                val arr = JSONArray().apply { report.missingApis.forEach { put(it) } }
                val obj = JSONObject().apply {
                    put("gameId", report.gameId)
                    put("gameTitle", report.gameTitle)
                    put("status", report.status.name)
                    put("missingApis", arr)
                    put("lastClassMethod", report.lastClassMethod)
                    put("errorMessage", report.errorMessage)
                    put("maxFps", report.maxFps)
                    put("firstFrameMs", report.firstFrameMs)
                    put("dexCached", report.dexCached)
                    put("updatedAtMs", report.updatedAtMs)
                }
                tmp.writeText(obj.toString(2))
                if (!tmp.renameTo(dest)) {
                    dest.writeText(obj.toString(2))
                    tmp.delete()
                }
            }
        }
    }

    fun getReport(gameId: String): GameRuntimeCompatibilityReport? {
        synchronized(fileLock) {
            val file = File(reportsDir, "${safeId(gameId)}.json")
            if (!file.exists()) return null
            return parseReportFile(file)
        }
    }

    fun loadAllReports(): List<GameRuntimeCompatibilityReport> {
        synchronized(fileLock) {
            if (!reportsDir.exists()) return emptyList()
            return reportsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                ?.mapNotNull { parseReportFile(it) }
                ?.sortedByDescending { it.updatedAtMs }
                .orEmpty()
        }
    }

    fun clearAllReports() {
        synchronized(fileLock) {
            reportsDir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    fun markSessionStarted(
        gameId: String,
        gameTitle: String,
        stage: String,
        lastClassMethod: String = ""
    ) {
        synchronized(fileLock) {
            runCatching {
                val existing = readActiveMarkerLocked()
                val obj = JSONObject().apply {
                    put("gameId", gameId)
                    put("gameTitle", gameTitle)
                    put("startedAtMs", existing?.takeIf { it.gameId == gameId }?.startedAtMs ?: System.currentTimeMillis())
                    put("lastStage", stage)
                    put("lastClassMethod", lastClassMethod)
                }
                activeMarkerFile.writeText(obj.toString())
            }
        }
    }

    fun readActiveSessionMarker(): ActiveGameSessionMarker? {
        synchronized(fileLock) {
            return readActiveMarkerLocked()
        }
    }

    fun clearActiveSessionMarker() {
        synchronized(fileLock) {
            runCatching { if (activeMarkerFile.exists()) activeMarkerFile.delete() }
        }
    }

    private fun readActiveMarkerLocked(): ActiveGameSessionMarker? {
        if (!activeMarkerFile.exists()) return null
        return runCatching {
            val o = JSONObject(activeMarkerFile.readText())
            ActiveGameSessionMarker(
                gameId = o.optString("gameId", "game"),
                gameTitle = o.optString("gameTitle", "Java Game"),
                startedAtMs = o.optLong("startedAtMs", System.currentTimeMillis()),
                lastStage = o.optString("lastStage", ""),
                lastClassMethod = o.optString("lastClassMethod", "")
            )
        }.getOrNull()
    }

    private fun parseReportFile(file: File): GameRuntimeCompatibilityReport? = runCatching {
        val o = JSONObject(file.readText())
        val arr = o.optJSONArray("missingApis")
        val missing = mutableListOf<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i)
                if (item.isNotBlank()) missing.add(item)
            }
        }
        GameRuntimeCompatibilityReport(
            gameId = o.optString("gameId", file.nameWithoutExtension),
            gameTitle = o.optString("gameTitle", file.nameWithoutExtension),
            status = RuntimeCompatibilityStatus.fromName(o.optString("status")),
            missingApis = missing,
            lastClassMethod = o.optString("lastClassMethod", ""),
            errorMessage = o.optString("errorMessage", ""),
            maxFps = o.optInt("maxFps", 0),
            firstFrameMs = o.optLong("firstFrameMs", 0L),
            dexCached = o.optBoolean("dexCached", false),
            updatedAtMs = o.optLong("updatedAtMs", file.lastModified())
        )
    }.getOrNull()

    private fun safeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "game" }

    companion object {
        private val fileLock = Any()
    }
}

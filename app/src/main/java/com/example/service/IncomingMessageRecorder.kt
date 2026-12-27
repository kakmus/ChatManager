package com.example.service

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class IncomingDebugRecord(
    val timestamp: Long = System.currentTimeMillis(),
    val packageName: String,
    val sender: String = "",
    val conversationTitle: String = "",
    val message: String = "",
    val isGroup: Boolean = false,
    val isSummary: Boolean = false,
    val isSelfSent: Boolean = false,
    val hasReplyAction: Boolean = false,
    val filterDecision: String,
    val filterCode: String,
    val filterReason: String = ""
) {
    fun toJsonLine(): String {
        val isoFormatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return JSONObject()
            .put("timestamp", timestamp)
            .put("timeIso", isoFormatter.format(Date(timestamp)))
            .put("packageName", packageName)
            .put("sender", sender)
            .put("conversationTitle", conversationTitle)
            .put("message", message)
            .put("isGroup", isGroup)
            .put("isSummary", isSummary)
            .put("isSelfSent", isSelfSent)
            .put("hasReplyAction", hasReplyAction)
            .put("filterDecision", filterDecision)
            .put("filterCode", filterCode)
            .put("filterReason", filterReason)
            .toString()
    }
}

/**
 * Developer-mode JSONL recorder for raw WhatsApp/WA Business notifications.
 *
 * Guarantees:
 * - Stored in internal filesDir (`incoming_debug_logs/incoming_messages.jsonl`), separate from Room DB.
 * - Excluded from Android backup and device transfer.
 * - Never includes API keys or tokens; never uploads to any server.
 * - Capped at MAX_RECORDS (2000) lines, trimming oldest lines first.
 * - All disk writes happen off the main thread and swallow errors so replies are never disrupted.
 */
class IncomingMessageRecorder(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val maxRecords: Int = MAX_RECORDS
) {
    private val fileLock = Any()

    private val storageDir: File
        get() = File(context.filesDir, LOG_DIR_NAME)

    private val logFile: File
        get() = File(storageDir, LOG_FILE_NAME)

    private val _recordCount = MutableStateFlow(0)
    val recordCount: StateFlow<Int> = _recordCount.asStateFlow()

    init {
        scope.launch {
            refreshCountInternal()
        }
    }

    fun recordAsync(record: IncomingDebugRecord) {
        scope.launch {
            appendNow(record)
        }
    }

    /**
     * Thread-safe synchronous append intended for background callers and tests.
     * Never throws so recording failures cannot break message handling.
     */
    fun appendNow(record: IncomingDebugRecord): Boolean {
        return runCatching {
            val line = record.toJsonLine()
            synchronized(fileLock) {
                if (!storageDir.exists()) {
                    storageDir.mkdirs()
                }
                val existingLines = if (logFile.exists()) {
                    logFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
                } else {
                    emptyList()
                }
                val updated = ArrayList<String>(minOf(existingLines.size + 1, maxRecords))
                val keepFrom = (existingLines.size + 1 - maxRecords).coerceAtLeast(0)
                for (i in keepFrom until existingLines.size) {
                    updated.add(existingLines[i])
                }
                updated.add(line)
                val tempFile = File(storageDir, "$LOG_FILE_NAME.tmp")
                tempFile.writeText(updated.joinToString(separator = "\n", postfix = "\n"), Charsets.UTF_8)
                if (!tempFile.renameTo(logFile)) {
                    logFile.writeText(updated.joinToString(separator = "\n", postfix = "\n"), Charsets.UTF_8)
                    tempFile.delete()
                }
                _recordCount.value = updated.size
            }
            true
        }.getOrDefault(false)
    }

    fun refreshCount() {
        scope.launch {
            refreshCountInternal()
        }
    }

    private fun refreshCountInternal() {
        val count = runCatching {
            synchronized(fileLock) {
                if (!logFile.exists()) 0
                else logFile.readLines(Charsets.UTF_8).count { it.isNotBlank() }
            }
        }.getOrDefault(0)
        _recordCount.value = count
    }

    suspend fun clearAll(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            synchronized(fileLock) {
                if (logFile.exists()) logFile.delete()
                val tempFile = File(storageDir, "$LOG_FILE_NAME.tmp")
                if (tempFile.exists()) tempFile.delete()
                _recordCount.value = 0
            }
            true
        }.getOrDefault(false)
    }

    suspend fun readRawLines(): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            synchronized(fileLock) {
                if (!logFile.exists()) emptyList()
                else logFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun exportToShareFile(maskData: Boolean): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val lines = readRawLines()
            check(lines.isNotEmpty()) { "Belum ada rekaman untuk diekspor." }

            val outputLines = if (maskData) maskJsonLines(lines) else lines
            val exportDir = File(context.cacheDir, EXPORT_DIR_NAME).apply { mkdirs() }
            val fileName = if (maskData) {
                "balasai_incoming_masked.jsonl"
            } else {
                "balasai_incoming_raw.jsonl"
            }
            val exportFile = File(exportDir, fileName)
            exportFile.writeText(
                outputLines.joinToString(separator = "\n", postfix = "\n"),
                Charsets.UTF_8
            )
            exportFile
        }
    }

    companion object {
        const val LOG_DIR_NAME = "incoming_debug_logs"
        const val LOG_FILE_NAME = "incoming_messages.jsonl"
        const val EXPORT_DIR_NAME = "exports"
        const val MAX_RECORDS = 2000

        private val PHONE_IN_TEXT_REGEX = Regex(
            """(?<!\d)(?:\+?62|0062|0)[\s\-()]*8[\d\s\-()]{6,15}\d(?!\d)|(?<!\d)\+?\d[\d\s\-()]{8,16}\d(?!\d)"""
        )

        /**
         * Consistently masks senders as Kontak-1, Kontak-2, ... and masks phone numbers
         * in conversation titles and message bodies.
         */
        fun maskJsonLines(lines: List<String>): List<String> {
            val senderMap = LinkedHashMap<String, String>()
            fun aliasFor(rawSender: String): String {
                val trimmed = rawSender.trim()
                if (trimmed.isEmpty()) return ""
                val key = trimmed.lowercase()
                return senderMap.getOrPut(key) {
                    "Kontak-${senderMap.size + 1}"
                }
            }

            return lines.map { line ->
                runCatching {
                    val obj = JSONObject(line)
                    val rawSender = obj.optString("sender", "")
                    val rawTitle = obj.optString("conversationTitle", "")
                    val rawMessage = obj.optString("message", "")

                    val maskedSender = if (rawSender.isNotBlank()) aliasFor(rawSender) else ""
                    val maskedTitle = when {
                        rawTitle.isBlank() -> ""
                        rawSender.isNotBlank() && rawTitle.trim().equals(rawSender.trim(), ignoreCase = true) ->
                            maskedSender
                        else -> maskPhoneNumbers(rawTitle)
                    }
                    val maskedMessage = maskPhoneNumbers(rawMessage)

                    obj.put("sender", maskedSender)
                    obj.put("conversationTitle", maskedTitle)
                    obj.put("message", maskedMessage)
                    obj.toString()
                }.getOrDefault(line)
            }
        }

        fun maskPhoneNumbers(text: String): String {
            if (text.isEmpty()) return text
            return PHONE_IN_TEXT_REGEX.replace(text, "[NOMOR]")
        }
    }
}

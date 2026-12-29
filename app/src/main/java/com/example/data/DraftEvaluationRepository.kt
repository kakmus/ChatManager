package com.example.data

import android.content.Context
import com.example.model.DraftEvaluationSource
import com.example.model.DraftEvaluationStatus
import com.example.service.IncomingMessageRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DraftEvaluationStats(
    val total: Int = 0,
    val counts: Map<DraftEvaluationStatus, Int> = emptyMap(),
    val percentages: Map<DraftEvaluationStatus, Float> = emptyMap()
) {
    fun countOf(status: DraftEvaluationStatus): Int = counts[status] ?: 0
    fun percentageOf(status: DraftEvaluationStatus): Float = percentages[status] ?: 0f
}

/**
 * Repository lokal untuk log penilaian draf AI di Mode Manual.
 * Seluruh data hanya disimpan di perangkat dan tidak pernah dikirim ke server.
 * Saat ekspor CSV, nama kontak dihilangkan dan nomor telepon disamarkan.
 */
class DraftEvaluationRepository(
    private val dao: DraftEvaluationLogDao,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    val allLogs: Flow<List<DraftEvaluationLogEntity>> = dao.getAllLogs()

    suspend fun getById(id: Long): DraftEvaluationLogEntity? {
        if (id <= 0L) return null
        return dao.getById(id)
    }

    /**
     * Mencatat entri draf baru yang berhasil dibuat.
     * Draf kosong atau gagal tidak pernah dicatat.
     */
    suspend fun recordGeneratedDraft(
        chatId: Long,
        senderKey: String,
        senderName: String,
        customerMessage: String,
        originalDraft: String,
        modelName: String,
        providerName: String,
        source: DraftEvaluationSource,
        timestamp: Long = clock()
    ): Long {
        val cleanDraft = originalDraft.trim()
        if (cleanDraft.isEmpty()) return 0L
        return dao.insert(
            DraftEvaluationLogEntity(
                timestamp = timestamp,
                chatId = chatId,
                senderKey = senderKey,
                senderName = senderName.trim(),
                customerMessage = customerMessage.trim(),
                originalDraft = cleanDraft,
                sentText = "",
                status = DraftEvaluationStatus.BELUM_DINILAI.name,
                modelName = modelName.trim(),
                providerName = providerName.trim(),
                source = source.name
            )
        )
    }

    /**
     * Menandai draf sebagai SALAH. Status ini bersifat permanen dan tidak berubah
     * walau draf kemudian diedit, dikirim, atau dibuat ulang.
     */
    suspend fun markWrong(id: Long) {
        if (id <= 0L) return
        dao.markWrong(id)
    }

    /**
     * Menandai draf lama sebagai DIBUAT_ULANG ketika admin menekan "Buat ulang".
     * Tidak menimpa status SALAH, BENAR, atau PERBAIKAN.
     */
    suspend fun markRegenerated(id: Long) {
        if (id <= 0L) return
        dao.markRegeneratedIfAllowed(id)
    }

    /**
     * Mencatat teks balasan yang benar-benar berhasil dikirim.
     * BENAR bila sama dengan draf asli (abaikan spasi awal/akhir), PERBAIKAN bila diedit.
     * Bila status sudah SALAH, status tetap SALAH dan teks terkirim tetap dicatat.
     */
    suspend fun recordSent(id: Long, sentText: String): DraftEvaluationStatus? {
        if (id <= 0L) return null
        val existing = dao.getById(id) ?: return null
        val computedStatus = evaluateSentStatus(
            originalDraft = existing.originalDraft,
            sentText = sentText,
            currentStatus = DraftEvaluationStatus.fromName(existing.status)
        )
        dao.recordSent(
            id = id,
            sentText = sentText,
            newStatus = computedStatus.name
        )
        return computedStatus
    }

    /**
     * Saat admin hanya dialihkan ke WhatsApp untuk menempel manual,
     * simpan teks yang dibawa tanpa mengubah status penilaian.
     */
    suspend fun recordRedirectedToWhatsApp(id: Long, text: String) {
        if (id <= 0L || text.isBlank()) return
        dao.recordRedirectedTextOnly(id = id, sentText = text)
    }

    suspend fun deleteById(id: Long) {
        if (id <= 0L) return
        dao.deleteById(id)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }

    suspend fun exportToCsvFile(
        context: Context,
        logs: List<DraftEvaluationLogEntity>
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            check(logs.isNotEmpty()) { "Belum ada log draf untuk diekspor." }
            val csv = buildPrivacySafeCsv(logs)
            val exportDir = File(context.cacheDir, IncomingMessageRecorder.EXPORT_DIR_NAME).apply {
                mkdirs()
            }
            val file = File(exportDir, EXPORT_FILE_NAME)
            file.writeText(csv, Charsets.UTF_8)
            file
        }
    }

    companion object {
        const val EXPORT_FILE_NAME = "balasai_log_draf.csv"
        const val CSV_HEADER = "waktu,status,sumber,model,provider,pesan_pelanggan,draf_ai_asli,teks_terkirim"

        fun evaluateSentStatus(
            originalDraft: String,
            sentText: String,
            currentStatus: DraftEvaluationStatus
        ): DraftEvaluationStatus {
            if (currentStatus == DraftEvaluationStatus.SALAH) {
                return DraftEvaluationStatus.SALAH
            }
            return if (originalDraft.trim() == sentText.trim()) {
                DraftEvaluationStatus.BENAR
            } else {
                DraftEvaluationStatus.PERBAIKAN
            }
        }

        fun computeStats(logs: List<DraftEvaluationLogEntity>): DraftEvaluationStats {
            val total = logs.size
            val counts = mutableMapOf<DraftEvaluationStatus, Int>()
            DraftEvaluationStatus.entries.forEach { counts[it] = 0 }
            logs.forEach { entry ->
                val status = DraftEvaluationStatus.fromName(entry.status)
                counts[status] = (counts[status] ?: 0) + 1
            }
            val percentages = DraftEvaluationStatus.entries.associateWith { status ->
                if (total == 0) 0f else ((counts[status] ?: 0) * 100f) / total.toFloat()
            }
            return DraftEvaluationStats(
                total = total,
                counts = counts,
                percentages = percentages
            )
        }

        /**
         * Menyamarkan nomor telepon dan menghilangkan nama kontak pada isi teks.
         * Kolom nama kontak tidak pernah disertakan dalam CSV ekspor.
         */
        fun sanitizeTextForExport(text: String, senderNamesToStrip: Set<String> = emptySet()): String {
            if (text.isEmpty()) return ""
            var sanitized = IncomingMessageRecorder.maskPhoneNumbers(text)
            senderNamesToStrip
                .filter { it.length >= 2 }
                .sortedByDescending { it.length }
                .forEach { name ->
                    val pattern = Regex("(?<!\\p{L})${Regex.escape(name)}(?!\\p{L})", RegexOption.IGNORE_CASE)
                    sanitized = pattern.replace(sanitized, "[KONTAK]")
                }
            return sanitized
        }

        fun buildPrivacySafeCsv(logs: List<DraftEvaluationLogEntity>): String {
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            val allSenderNames = logs.mapNotNull { entry ->
                entry.senderName.trim().takeIf { it.length >= 2 && !it.all { ch -> ch.isDigit() } }
            }.toSet()

            val sb = StringBuilder()
            sb.append(CSV_HEADER).append('\n')
            logs.forEach { entry ->
                val rowNames = buildSet {
                    addAll(allSenderNames)
                    entry.senderName.trim().takeIf { it.length >= 2 }?.let { add(it) }
                }
                val fields = listOf(
                    dateFormat.format(Date(entry.timestamp)),
                    DraftEvaluationStatus.fromName(entry.status).name,
                    DraftEvaluationSource.fromName(entry.source).name,
                    entry.modelName,
                    entry.providerName,
                    sanitizeTextForExport(entry.customerMessage, rowNames),
                    sanitizeTextForExport(entry.originalDraft, rowNames),
                    sanitizeTextForExport(entry.sentText, rowNames)
                )
                sb.append(fields.joinToString(",") { escapeCsvField(it) }).append('\n')
            }
            return sb.toString()
        }

        fun escapeCsvField(value: String): String {
            val needsQuote = value.contains(',') ||
                value.contains('"') ||
                value.contains('\n') ||
                value.contains('\r')
            return if (needsQuote) {
                "\"${value.replace("\"", "\"\"")}\""
            } else {
                value
            }
        }
    }
}

package com.example.data

import com.example.model.ChatMessageOrigin
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.model.LogStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

data class ImportantChatUpsertResult(
    val id: Long,
    val mergedCategory: ImportantCategory,
    val messageCount: Int,
    val combinedMessage: String,
    val summary: String,
    val status: ImportantChatStatus,
    val wasMerged: Boolean
)

/**
 * Representasi satu baris daftar chat (dikelompokkan per pengirim = paket + nama).
 */
data class ImportantChatThread(
    val senderKey: String,
    val packageName: String,
    val senderName: String,
    val appLabel: String,
    val primaryChatId: Long,
    val highestCategory: ImportantCategory,
    val summary: String,
    val status: ImportantChatStatus,
    val lastMessagePreview: String,
    val lastMessageOrigin: ChatMessageOrigin,
    val lastTimestamp: Long,
    val unreadCount: Int,
    val totalMessageCount: Int,
    val originalMessageFallback: String,
    val isImportant: Boolean = true,
    val isGroup: Boolean = false,
    val lastMessageSenderName: String = ""
)

/**
 * Repository lokal untuk tabel Chat Penting dan riwayat pesan per ruang chat.
 * Menggabungkan permintaan yang belum selesai dari pengirim yang sama,
 * mencegah pesan ganda dari notifikasi yang dikirim ulang,
 * serta menghapus otomatis pesan lebih dari 30 hari.
 */
class ImportantChatRepository(
    private val dao: ImportantChatDao,
    private val messageDao: ImportantChatMessageDao? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val mergeMutex = Mutex()
    private val lastPruneMs = AtomicLong(0L)

    val allChats: Flow<List<ImportantChatEntity>> = dao.getAllImportantChats()
        .map { list -> sortByPriorityThenNewest(list) }

    val allMessages: Flow<List<ImportantChatMessageEntity>> =
        messageDao?.getAllMessages() ?: kotlinx.coroutines.flow.flowOf(emptyList())

    val unresolvedCount: Flow<Int> = dao.getUnresolvedCount()

    fun messagesForSender(senderKey: String): Flow<List<ImportantChatMessageEntity>> =
        messageDao?.getMessagesForSender(senderKey) ?: kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun getById(id: Long): ImportantChatEntity? = dao.getById(id)

    suspend fun getLatestUnresolvedBySenderKey(senderKey: String): ImportantChatEntity? =
        dao.getLatestUnresolvedBySenderKey(senderKey)

    suspend fun hasSenderInImportantChats(senderKey: String): Boolean =
        dao.existsBySenderKey(senderKey)

    suspend fun hasUnresolvedBySenderKey(senderKey: String): Boolean =
        dao.hasUnresolvedBySenderKey(senderKey)

    suspend fun recordOrMerge(
        senderKey: String,
        senderName: String,
        packageName: String,
        appLabel: String,
        category: ImportantCategory,
        summary: String,
        incomingMessage: String,
        botReply: String = "",
        timestamp: Long = clock()
    ): ImportantChatUpsertResult = mergeMutex.withLock {
        val cleanIncoming = incomingMessage.trim()
        val cleanSummary = summary.trim().ifBlank { buildFallbackSummary(category, cleanIncoming) }
        val cleanReply = botReply.trim()

        val existing = dao.getLatestUnresolvedBySenderKey(senderKey)
        if (existing != null) {
            val existingCategory = ImportantCategory.fromName(existing.category)
            val winningCategory = ImportantCategory.higherPriority(existingCategory, category)
            val updatedCount = existing.messageCount + 1
            val combinedMessage = appendMessage(existing.originalMessage, cleanIncoming)
            val updatedSummary = when {
                category.priority < existingCategory.priority -> cleanSummary
                cleanSummary.isNotBlank() && existing.summary.isBlank() -> cleanSummary
                category == existingCategory && cleanSummary.isNotBlank() -> cleanSummary
                else -> existing.summary
            }
            val updatedReply = if (cleanReply.isNotBlank()) cleanReply else existing.botReply

            val updated = existing.copy(
                timestamp = timestamp,
                senderName = senderName.ifBlank { existing.senderName },
                appLabel = appLabel.ifBlank { existing.appLabel },
                category = winningCategory.name,
                summary = updatedSummary.take(MAX_SUMMARY_CHARS),
                originalMessage = combinedMessage,
                botReply = updatedReply,
                messageCount = updatedCount
            )
            dao.update(updated)
            return@withLock ImportantChatUpsertResult(
                id = existing.id,
                mergedCategory = winningCategory,
                messageCount = updatedCount,
                combinedMessage = combinedMessage,
                summary = updated.summary,
                status = ImportantChatStatus.fromString(updated.status),
                wasMerged = true
            )
        }

        val entity = ImportantChatEntity(
            senderKey = senderKey,
            timestamp = timestamp,
            senderName = senderName,
            packageName = packageName,
            appLabel = appLabel,
            category = category.name,
            summary = cleanSummary.take(MAX_SUMMARY_CHARS),
            originalMessage = cleanIncoming.take(MAX_ORIGINAL_MESSAGE_CHARS),
            botReply = cleanReply,
            messageCount = 1,
            status = ImportantChatStatus.BARU.name
        )
        val newId = dao.insert(entity)
        return@withLock ImportantChatUpsertResult(
            id = newId,
            mergedCategory = category,
            messageCount = 1,
            combinedMessage = entity.originalMessage,
            summary = entity.summary,
            status = ImportantChatStatus.BARU,
            wasMerged = false
        )
    }

    /**
     * Menyimpan satu pesan ke ruang chat dengan deduplikasi unik per pengirim.
     * Mengembalikan true jika pesan baru tersimpan, false jika terdeteksi duplikat.
     */
    suspend fun recordMessage(
        senderKey: String,
        packageName: String,
        senderName: String,
        text: String,
        origin: ChatMessageOrigin,
        timestamp: Long = clock(),
        sourceTimestampMs: Long = 0L,
        isRead: Boolean = origin.isOutgoing,
        isGroup: Boolean = false,
        memberSenderName: String = ""
    ): Boolean {
        val mDao = messageDao ?: return false
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return false
        maybePruneOldMessages()

        val effectiveTs = if (sourceTimestampMs > 0L) sourceTimestampMs else timestamp
        val cleanMember = if (isGroup) memberSenderName.trim() else ""
        val dedupeKey = buildDedupeKey(
            origin = origin,
            text = cleanText,
            sourceTimestampMs = sourceTimestampMs,
            fallbackTimestampMs = effectiveTs,
            memberSenderName = cleanMember
        )
        val rowId = mDao.insertIgnore(
            ImportantChatMessageEntity(
                senderKey = senderKey,
                packageName = packageName,
                senderName = senderName,
                text = cleanText.take(MAX_SINGLE_MESSAGE_CHARS),
                origin = origin.name,
                isRead = isRead,
                timestamp = effectiveTs,
                dedupeKey = dedupeKey,
                isGroup = isGroup,
                memberSenderName = cleanMember
            )
        )
        return rowId != -1L
    }

    /**
     * Menyalin beberapa pesan sebelumnya dari reply_logs ke ruang chat pengirim
     * (dengan isRead = true agar lencana belum dibaca hanya menghitung pesan baru).
     */
    suspend fun backfillFromLogs(
        senderKey: String,
        packageName: String,
        senderName: String,
        logs: List<ReplyLogEntity>
    ) {
        val mDao = messageDao ?: return
        if (logs.isEmpty()) return
        val cutoff = clock() - RETENTION_WINDOW_MS
        val toInsert = mutableListOf<ImportantChatMessageEntity>()

        logs.sortedWith(compareBy({ it.timestamp }, { it.id })).forEach { log ->
            if (log.isSimulated || log.timestamp < cutoff) return@forEach
            val incoming = log.incomingMessage.trim()
            if (incoming.isNotEmpty()) {
                val dedupeKey = buildDedupeKey(ChatMessageOrigin.CUSTOMER, incoming, 0L, log.timestamp)
                toInsert.add(
                    ImportantChatMessageEntity(
                        senderKey = senderKey,
                        packageName = packageName,
                        senderName = senderName,
                        text = incoming.take(MAX_SINGLE_MESSAGE_CHARS),
                        origin = ChatMessageOrigin.CUSTOMER.name,
                        isRead = true,
                        timestamp = log.timestamp,
                        dedupeKey = dedupeKey
                    )
                )
            }
            val reply = log.replyMessage.trim()
            if (reply.isNotEmpty() && LogStatus.fromString(log.status) == LogStatus.SENT) {
                val origin = inferOriginFromLog(log)
                val replyTs = log.timestamp + 1L
                val dedupeKey = buildDedupeKey(origin, reply, 0L, replyTs)
                toInsert.add(
                    ImportantChatMessageEntity(
                        senderKey = senderKey,
                        packageName = packageName,
                        senderName = senderName,
                        text = reply.take(MAX_SINGLE_MESSAGE_CHARS),
                        origin = origin.name,
                        isRead = true,
                        timestamp = replyTs,
                        dedupeKey = dedupeKey
                    )
                )
            }
        }
        if (toInsert.isNotEmpty()) {
            mDao.insertAllIgnore(toInsert)
        }
    }

    /**
     * Saat pengguna lama upgrade dari v2 ke v3 dan ruang chat belum punya baris di tabel pesan,
     * isi awal ruang chat dari log & isi kartu lama tanpa kehilangan data.
     */
    suspend fun ensureSeededForThread(
        thread: ImportantChatThread,
        logs: List<ReplyLogEntity>,
        chatsForSender: List<ImportantChatEntity>
    ) {
        val mDao = messageDao ?: return
        if (mDao.countForSender(thread.senderKey) > 0) return

        backfillFromLogs(
            senderKey = thread.senderKey,
            packageName = thread.packageName,
            senderName = thread.senderName,
            logs = logs
        )

        chatsForSender.sortedBy { it.timestamp }.forEach { chat ->
            val lines = chat.originalMessage.lines().map { it.trim() }.filter { it.isNotEmpty() }
            lines.forEachIndexed { idx, line ->
                recordMessage(
                    senderKey = thread.senderKey,
                    packageName = thread.packageName,
                    senderName = thread.senderName,
                    text = line,
                    origin = ChatMessageOrigin.CUSTOMER,
                    timestamp = chat.timestamp + idx,
                    isRead = true
                )
            }
            if (chat.botReply.isNotBlank()) {
                recordMessage(
                    senderKey = thread.senderKey,
                    packageName = thread.packageName,
                    senderName = thread.senderName,
                    text = chat.botReply,
                    origin = ChatMessageOrigin.BOT,
                    timestamp = chat.timestamp + lines.size + 1L,
                    isRead = true
                )
            }
        }
    }

    suspend fun markMessagesRead(senderKey: String) {
        messageDao?.markReadForSender(senderKey)
    }

    suspend fun pruneOldMessages(nowMs: Long = clock()): Int {
        val mDao = messageDao ?: return 0
        val cutoff = nowMs - RETENTION_WINDOW_MS
        lastPruneMs.set(nowMs)
        return mDao.deleteOlderThan(cutoff)
    }

    private suspend fun maybePruneOldMessages() {
        val now = clock()
        val prev = lastPruneMs.get()
        if (now - prev >= PRUNE_INTERVAL_MS) {
            pruneOldMessages(now)
        }
    }

    suspend fun updateStatus(id: Long, status: ImportantChatStatus) {
        dao.updateStatus(id, status.name)
    }

    suspend fun updateStatusBySenderKey(senderKey: String, status: ImportantChatStatus) {
        dao.updateStatusBySenderKey(senderKey, status.name)
    }

    suspend fun deleteById(id: Long) {
        dao.deleteById(id)
    }

    suspend fun deleteThreadBySenderKey(senderKey: String) {
        messageDao?.deleteForSender(senderKey)
        dao.deleteBySenderKey(senderKey)
    }

    suspend fun saveAutoDraftIfAllowed(
        chatId: Long,
        draftText: String,
        draftMeta: String,
        provider: String = "",
        modelId: String = "",
        latencyMs: Long = 0L,
        usedBackup: Boolean = false,
        draftLogId: Long = 0L
    ): Boolean {
        if (chatId <= 0L) return false
        return dao.saveAutoDraftIfNotEdited(
            id = chatId,
            draftText = draftText.take(MAX_ORIGINAL_MESSAGE_CHARS),
            draftMeta = draftMeta.take(MAX_SUMMARY_CHARS),
            draftProvider = provider,
            draftModelId = modelId,
            draftLatencyMs = latencyMs,
            draftUsedBackup = usedBackup,
            draftLogId = draftLogId
        ) > 0
    }

    suspend fun saveManualGeneratedDraft(
        chatId: Long,
        draftText: String,
        draftMeta: String,
        provider: String = "",
        modelId: String = "",
        latencyMs: Long = 0L,
        usedBackup: Boolean = false,
        draftLogId: Long = 0L
    ) {
        if (chatId <= 0L) return
        dao.saveManualGeneratedDraft(
            id = chatId,
            draftText = draftText.take(MAX_ORIGINAL_MESSAGE_CHARS),
            draftMeta = draftMeta.take(MAX_SUMMARY_CHARS),
            draftProvider = provider,
            draftModelId = modelId,
            draftLatencyMs = latencyMs,
            draftUsedBackup = usedBackup,
            draftLogId = draftLogId
        )
    }

    suspend fun saveAdminDraft(chatId: Long, draftText: String) {
        if (chatId <= 0L) return
        val bounded = draftText.take(MAX_ORIGINAL_MESSAGE_CHARS)
        dao.saveAdminDraft(
            id = chatId,
            draftText = bounded,
            isAdminEdited = bounded.isNotBlank()
        )
    }

    suspend fun clearDraft(chatId: Long) {
        if (chatId <= 0L) return
        dao.clearDraft(chatId)
    }

    companion object {
        const val MAX_ORIGINAL_MESSAGE_CHARS = 2000
        const val MAX_SINGLE_MESSAGE_CHARS = 2000
        const val MAX_SUMMARY_CHARS = 200
        const val RETENTION_DAYS = 30L
        const val RETENTION_WINDOW_MS = RETENTION_DAYS * 24L * 60L * 60L * 1000L
        private const val PRUNE_INTERVAL_MS = 60L * 60L * 1000L

        const val GROUP_KEY_PREFIX = "grp:"

        fun buildGroupThreadKey(packageName: String, groupTitle: String): String {
            val cleanPkg = packageName.trim().lowercase()
            val cleanTitle = groupTitle.trim().lowercase().replace(Regex("\\s+"), " ")
            return "$cleanPkg|$GROUP_KEY_PREFIX$cleanTitle"
        }

        fun buildDedupeKey(
            origin: ChatMessageOrigin,
            text: String,
            sourceTimestampMs: Long,
            fallbackTimestampMs: Long,
            memberSenderName: String = ""
        ): String {
            val normalizedText = text.lowercase().replace(Regex("\\s+"), " ").trim().take(240)
            val timePart = when {
                sourceTimestampMs > 0L -> "ts$sourceTimestampMs"
                origin == ChatMessageOrigin.CUSTOMER -> "b${fallbackTimestampMs / 60_000L}"
                else -> "o${fallbackTimestampMs / 10_000L}"
            }
            val memberPart = memberSenderName.trim().lowercase()
                .replace(Regex("\\s+"), " ")
                .takeIf { it.isNotEmpty() }
                ?.let { "$it|" }
                .orEmpty()
            return "${origin.name}|$timePart|$memberPart$normalizedText"
        }

        fun inferOriginFromLog(log: ReplyLogEntity): ChatMessageOrigin {
            val provider = log.providerName.lowercase()
            val model = log.modelId.lowercase()
            val reason = log.reason.lowercase()
            return when {
                reason.contains("balasan manual") || provider == "manual" || model == "manual_reply" ->
                    ChatMessageOrigin.ME
                provider in setOf("owner", "media", "admin", "tiket") ||
                    model in setOf("handoff", "media_only", "struk_hilang", "minta_kode", "tickets.json") ||
                    reason.contains("balasan cadangan") ->
                    ChatMessageOrigin.FIXED
                else -> ChatMessageOrigin.BOT
            }
        }

        /**
         * Membangun daftar thread bergaya WhatsApp dari seluruh tabel pesan
         * (`important_chat_messages`) dan menggabungkan label opsional dari `important_chats`.
         * Diurutkan berdasarkan waktu pesan terbaru (descending).
         */
        fun buildThreads(
            chats: List<ImportantChatEntity>,
            messages: List<ImportantChatMessageEntity>
        ): List<ImportantChatThread> {
            if (chats.isEmpty() && messages.isEmpty()) return emptyList()
            val messagesBySender = messages.groupBy { it.senderKey }
            val chatsBySender = chats.groupBy { it.senderKey }
            val allKeys = (chatsBySender.keys + messagesBySender.keys)

            return allKeys.mapNotNull { senderKey ->
                val senderChats = chatsBySender[senderKey].orEmpty()
                val senderMessages = messagesBySender[senderKey].orEmpty()
                    .sortedWith(compareBy({ it.timestamp }, { it.id }))

                if (senderChats.isEmpty() && senderMessages.isEmpty()) return@mapNotNull null

                val latestMessage = senderMessages.lastOrNull()
                val unreadCount = senderMessages.count {
                    !it.isRead && ChatMessageOrigin.fromString(it.origin) == ChatMessageOrigin.CUSTOMER
                }
                val isGroup = senderMessages.any { it.isGroup } || senderKey.contains("|$GROUP_KEY_PREFIX")

                if (senderChats.isNotEmpty()) {
                    val unresolved = senderChats.filter {
                        ImportantChatStatus.fromString(it.status) != ImportantChatStatus.SELESAI
                    }
                    val activePool = unresolved.ifEmpty { senderChats }
                    val primaryChat = activePool.minWith(
                        compareBy<ImportantChatEntity> { ImportantCategory.fromName(it.category).priority }
                            .thenByDescending { it.timestamp }
                    )
                    val highestCat = activePool
                        .map { ImportantCategory.fromName(it.category) }
                        .minByOrNull { it.priority } ?: ImportantCategory.LAINNYA
                    val status = when {
                        unresolved.any { ImportantChatStatus.fromString(it.status) == ImportantChatStatus.BARU } ->
                            ImportantChatStatus.BARU
                        unresolved.isNotEmpty() -> ImportantChatStatus.DIPROSES
                        else -> ImportantChatStatus.SELESAI
                    }
                    val newestChat = senderChats.maxBy { it.timestamp }
                    val preview = when {
                        latestMessage != null -> latestMessage.text.replace(Regex("\\s+"), " ").trim()
                        primaryChat.originalMessage.isNotBlank() ->
                            primaryChat.originalMessage.lines().lastOrNull { it.isNotBlank() }.orEmpty().trim()
                        else -> primaryChat.summary
                    }
                    val lastOrigin = latestMessage?.let { ChatMessageOrigin.fromString(it.origin) }
                        ?: ChatMessageOrigin.CUSTOMER
                    val lastTs = maxOf(
                        primaryChat.timestamp,
                        senderChats.maxOf { it.timestamp },
                        latestMessage?.timestamp ?: 0L
                    )
                    val packageName = latestMessage?.packageName?.ifBlank { newestChat.packageName }
                        ?: newestChat.packageName
                    val threadName = if (isGroup) {
                        latestMessage?.senderName?.ifBlank { newestChat.senderName } ?: newestChat.senderName
                    } else {
                        newestChat.senderName.ifBlank { latestMessage?.senderName.orEmpty() }
                    }

                    ImportantChatThread(
                        senderKey = senderKey,
                        packageName = packageName,
                        senderName = threadName,
                        appLabel = newestChat.appLabel.ifBlank {
                            com.example.service.MessageFilterEngine.appLabelFor(packageName)
                        },
                        primaryChatId = primaryChat.id,
                        highestCategory = highestCat,
                        summary = primaryChat.summary,
                        status = status,
                        lastMessagePreview = preview,
                        lastMessageOrigin = lastOrigin,
                        lastTimestamp = lastTs,
                        unreadCount = unreadCount,
                        totalMessageCount = maxOf(senderMessages.size, senderChats.sumOf { it.messageCount }),
                        originalMessageFallback = newestChat.originalMessage,
                        isImportant = true,
                        isGroup = isGroup,
                        lastMessageSenderName = latestMessage?.memberSenderName.orEmpty()
                    )
                } else {
                    val lastMsg = latestMessage ?: return@mapNotNull null
                    val packageName = lastMsg.packageName
                    val threadName = lastMsg.senderName
                    val preview = lastMsg.text.replace(Regex("\\s+"), " ").trim()
                    val lastOrigin = ChatMessageOrigin.fromString(lastMsg.origin)

                    ImportantChatThread(
                        senderKey = senderKey,
                        packageName = packageName,
                        senderName = threadName,
                        appLabel = com.example.service.MessageFilterEngine.appLabelFor(packageName),
                        primaryChatId = 0L,
                        highestCategory = ImportantCategory.LAINNYA,
                        summary = "",
                        status = ImportantChatStatus.SELESAI,
                        lastMessagePreview = preview,
                        lastMessageOrigin = lastOrigin,
                        lastTimestamp = lastMsg.timestamp,
                        unreadCount = unreadCount,
                        totalMessageCount = senderMessages.size,
                        originalMessageFallback = preview,
                        isImportant = false,
                        isGroup = isGroup,
                        lastMessageSenderName = lastMsg.memberSenderName
                    )
                }
            }.sortedWith(
                compareByDescending<ImportantChatThread> { it.lastTimestamp }
                    .thenBy { it.senderName.lowercase() }
            )
        }

        fun sortByPriorityThenNewest(items: List<ImportantChatEntity>): List<ImportantChatEntity> =
            items.sortedWith(
                compareBy<ImportantChatEntity> { ImportantCategory.fromName(it.category).priority }
                    .thenByDescending { it.timestamp }
            )

        fun buildFallbackSummary(category: ImportantCategory, message: String): String {
            val singleLine = message.replace(Regex("\\s+"), " ").trim()
            if (singleLine.isEmpty()) return category.label
            return if (singleLine.length <= 120) singleLine else singleLine.take(117).trimEnd() + "…"
        }

        private fun appendMessage(existing: String, incoming: String): String {
            val cleanExisting = existing.trim()
            val cleanIncoming = incoming.trim()
            if (cleanIncoming.isEmpty()) return cleanExisting
            if (cleanExisting.isEmpty()) return cleanIncoming.take(MAX_ORIGINAL_MESSAGE_CHARS)
            val lines = cleanExisting.lines().filter { it.isNotBlank() }
            if (lines.lastOrNull()?.equals(cleanIncoming, ignoreCase = false) == true) {
                return cleanExisting
            }
            val merged = "$cleanExisting\n$cleanIncoming"
            return if (merged.length <= MAX_ORIGINAL_MESSAGE_CHARS) {
                merged
            } else {
                merged.takeLast(MAX_ORIGINAL_MESSAGE_CHARS).substringAfter('\n', missingDelimiterValue = merged.takeLast(MAX_ORIGINAL_MESSAGE_CHARS))
            }
        }
    }
}

package com.example

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import com.example.data.AiApiClient
import com.example.data.AllowedContactHelper
import com.example.data.AppDatabase
import com.example.data.AppPreferencesRepository
import com.example.data.ContactMatchResult
import com.example.data.CustomRulesManager
import com.example.data.DraftEvaluationRepository
import com.example.data.GitHubSourceRepository
import com.example.data.ImportantChatRepository
import com.example.data.PromptContextSelector
import com.example.data.ReplyLogEntity
import com.example.data.ReplyLogRepository
import com.example.data.ReplyTemplateRepository
import com.example.data.SecureKeyStore
import com.example.data.ServiceTicketDecision
import com.example.data.ServiceTicketRepository
import com.example.model.AppSettings
import com.example.model.ChatMessageOrigin
import com.example.model.ContactReplyRule
import com.example.model.CustomerStatus
import com.example.model.DraftEvaluationSource
import com.example.model.ImportantCategory
import com.example.model.LogStatus
import com.example.model.MessageKind
import com.example.model.ReplyActionType
import com.example.model.ReplyMode
import com.example.service.AiEndpointConfig
import com.example.service.AutoReplyForegroundService
import com.example.service.DiagnosticStage
import com.example.service.FailoverOutcome
import com.example.service.FallbackStatus
import com.example.service.IncomingMessageClassifier
import com.example.service.IncomingMessageRecorder
import com.example.service.ListenerDiagnosticsTracker
import com.example.service.ManualDraftOutcome
import com.example.service.ManualReplyHelper
import com.example.service.ManualReplyStyle
import com.example.service.MediaInspectionResult
import com.example.service.MediaReplyCooldownTracker
import com.example.service.MessageFilterEngine
import com.example.service.OwnerAlertNotifier
import com.example.service.OwnerHandoffManager
import com.example.service.QueuedReplyTask
import com.example.service.ReplyActionStore
import com.example.service.ReplyFailoverExecutor
import com.example.service.ReplyQueueScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val DISPATCH_WAKE_LOCK_MS = 300_000L

data class GeneratedManualDraftResult(
    val outcome: ManualDraftOutcome,
    val cleanedDraft: String = "",
    val meta: String = "",
    val providerName: String = "",
    val modelId: String = "",
    val latencyMs: Long = 0L,
    val usedBackup: Boolean = false
)

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val secureKeyStore = SecureKeyStore(appContext)
    val preferencesRepository = AppPreferencesRepository(appContext, secureKeyStore)
    private val database = AppDatabase.getInstance(appContext)
    val replyLogRepository = ReplyLogRepository(database.replyLogDao())
    val importantChatRepository = ImportantChatRepository(
        dao = database.importantChatDao(),
        messageDao = database.importantChatMessageDao()
    )
    val draftEvaluationRepository = DraftEvaluationRepository(database.draftEvaluationLogDao())
    val gitHubSourceRepository = GitHubSourceRepository(appContext)
    val replyTemplateRepository = ReplyTemplateRepository(appContext)
    val aiApiClient = AiApiClient()
    val filterEngine = MessageFilterEngine()
    val diagnosticsTracker = ListenerDiagnosticsTracker()
    val failoverExecutor = ReplyFailoverExecutor()
    val ownerHandoffManager = OwnerHandoffManager(appContext)
    val serviceTicketRepository = ServiceTicketRepository(appContext)
    val mediaReplyCooldownTracker = MediaReplyCooldownTracker()
    val replyActionStore = ReplyActionStore()
    val incomingMessageRecorder = IncomingMessageRecorder(appContext, appScope)

    init {
        appScope.launch {
            importantChatRepository.pruneOldMessages()
        }
    }

    suspend fun mirrorImportantIncomingAndBackfill(
        senderKey: String,
        packageName: String,
        senderName: String,
        incomingText: String,
        wasMerged: Boolean,
        sourceTimestampMs: Long = 0L
    ) {
        if (!wasMerged) {
            val recentLogs = replyLogRepository.getRecentForSender(
                senderName = senderName,
                packageName = packageName,
                limit = 6
            )
            importantChatRepository.backfillFromLogs(
                senderKey = senderKey,
                packageName = packageName,
                senderName = senderName,
                logs = recentLogs
            )
        }
    }

    private suspend fun mirrorReplyIfInImportantChats(
        senderKey: String,
        packageName: String,
        senderName: String,
        replyText: String,
        origin: ChatMessageOrigin
    ) {
        if (replyText.isBlank()) return
        importantChatRepository.recordMessage(
            senderKey = senderKey,
            packageName = packageName,
            senderName = senderName,
            text = replyText,
            origin = origin,
            isRead = true
        )
    }

    /**
     * Menyusun system prompt akhir menggunakan data GitHub lokal (offline) bila diaktifkan,
     * memori percakapan singkat per pengirim, dan konteks status servis terverifikasi bila ada.
     */
    fun buildComposedPrompt(
        settings: AppSettings,
        incomingMessage: String,
        recentSentLogs: List<ReplyLogEntity> = emptyList(),
        serviceTicketContext: String = "",
        mediaContext: String = ""
    ): String {
        val conversationHistory = PromptContextSelector.formatConversationHistory(recentSentLogs)
        if (!settings.githubSourceEnabled) {
            return CustomRulesManager.composeFromSettings(
                settings = settings,
                conversationHistory = conversationHistory,
                serviceTicketContext = serviceTicketContext,
                mediaContext = mediaContext
            )
        }
        val manifest = gitHubSourceRepository.loadManifest()
        val documents = gitHubSourceRepository.loadDocuments(manifest)
        val enabledPaths = if (settings.githubHasSyncedOnce) {
            settings.githubSelectedPaths
        } else {
            emptySet()
        }
        val keywordQuery = PromptContextSelector.buildKeywordMatchingText(
            currentMessage = incomingMessage,
            recentLogs = recentSentLogs
        )
        val selected = PromptContextSelector.selectContext(
            incomingMessage = keywordQuery,
            documents = documents,
            enabledPaths = enabledPaths
        )
        return CustomRulesManager.composeFromSettings(
            settings = settings,
            githubContext = if (selected.hasAnyContent) selected else null,
            conversationHistory = conversationHistory,
            serviceTicketContext = serviceTicketContext,
            mediaContext = mediaContext
        )
    }

    /**
     * Alur bersama pembuatan draf AI balasan manual (dipakai oleh MainViewModel
     * maupun auto-draft di WhatsAppNotificationListenerService tanpa duplikasi).
     * Tidak pernah mengirim balasan otomatis.
     */
    suspend fun generateManualReplyDraft(
        settings: AppSettings,
        senderName: String,
        packageName: String,
        incomingMessage: String,
        style: ManualReplyStyle = ManualReplyStyle.RAMAH,
        adminIntent: String = "",
        phoneNumber: String? = null
    ): GeneratedManualDraftResult {
        val cleanIncoming = incomingMessage.trim()
        val recentSentLogs = replyLogRepository.getRecentSentForSender(
            senderName = senderName,
            packageName = packageName
        )
        val basePrompt = buildComposedPrompt(
            settings = settings,
            incomingMessage = cleanIncoming,
            recentSentLogs = recentSentLogs
        )
        val effectivePhone = phoneNumber ?: replyActionStore.getPhoneNumber(packageName, senderName)
        val matchedCustomerStatus = (AllowedContactHelper.matchIncoming(
            senderName = senderName,
            phoneNumber = effectivePhone,
            contacts = settings.allowedContacts
        ) as? ContactMatchResult.Single)?.contact?.customerStatus
        val finalPrompt = ManualReplyHelper.composeManualDraftPrompt(
            baseComposedPrompt = basePrompt,
            style = style,
            adminIntent = adminIntent,
            customerStatus = matchedCustomerStatus
        )
        val primaryEndpoint = AiEndpointConfig(
            apiKey = settings.apiKey,
            provider = settings.detectedProvider,
            modelId = settings.selectedModel
        )
        val backupEndpoint = if (settings.hasBackupConfigured) {
            AiEndpointConfig(
                apiKey = settings.backupApiKey,
                provider = settings.backupProvider,
                modelId = settings.backupModel
            )
        } else {
            null
        }

        val outcome = failoverExecutor.executeManualDraft(
            primary = primaryEndpoint,
            backup = backupEndpoint,
            invokeAi = { endpoint ->
                aiApiClient.generateReply(
                    rawApiKey = endpoint.apiKey,
                    provider = endpoint.provider,
                    modelId = endpoint.modelId,
                    systemPrompt = finalPrompt,
                    senderName = senderName,
                    incomingMessage = cleanIncoming,
                    replyLength = settings.replyLength,
                    systemPromptAlreadyComposed = true
                )
            },
            onDiagnostic = { stage, detail ->
                diagnosticsTracker.record(
                    stage = stage,
                    detail = detail,
                    packageName = packageName,
                    sender = senderName
                )
            }
        )

        return when (outcome) {
            is ManualDraftOutcome.Success -> {
                val cleaned = ManualReplyHelper.sanitizeDraft(outcome.reply.replyText)
                val backupNote = if (outcome.usedBackup) " · via cadangan" else ""
                GeneratedManualDraftResult(
                    outcome = outcome,
                    cleanedDraft = cleaned,
                    meta = "${outcome.reply.provider.shortName} · ${outcome.reply.modelId} · ${outcome.reply.latencyMs} ms$backupNote",
                    providerName = outcome.reply.provider.shortName,
                    modelId = outcome.reply.modelId,
                    latencyMs = outcome.reply.latencyMs,
                    usedBackup = outcome.usedBackup
                )
            }

            is ManualDraftOutcome.Failed -> GeneratedManualDraftResult(outcome = outcome)
        }
    }

    /**
     * Menyimpan draf AI otomatis ke ruang chat sekaligus mencatat entri penilaian draf.
     * Jika draf admin sudah diedit, draf tidak ditimpa dan entri penilaian sementara dihapus.
     */
    suspend fun saveAutoDraftWithEvaluation(
        chatId: Long,
        senderKey: String,
        senderName: String,
        customerMessage: String,
        draftText: String,
        draftMeta: String,
        providerName: String,
        modelId: String,
        latencyMs: Long,
        usedBackup: Boolean
    ): Boolean {
        val cleanDraft = draftText.trim()
        if (chatId <= 0L || cleanDraft.isEmpty()) return false
        val evalLogId = draftEvaluationRepository.recordGeneratedDraft(
            chatId = chatId,
            senderKey = senderKey,
            senderName = senderName,
            customerMessage = customerMessage,
            originalDraft = cleanDraft,
            modelName = modelId,
            providerName = providerName,
            source = DraftEvaluationSource.AUTO
        )
        val saved = importantChatRepository.saveAutoDraftIfAllowed(
            chatId = chatId,
            draftText = cleanDraft,
            draftMeta = draftMeta,
            provider = providerName,
            modelId = modelId,
            latencyMs = latencyMs,
            usedBackup = usedBackup,
            draftLogId = evalLogId
        )
        if (!saved && evalLogId > 0L) {
            draftEvaluationRepository.deleteById(evalLogId)
        }
        return saved
    }

    private suspend fun routeTaskToImportantChatAndOptionalDraft(
        task: QueuedReplyTask<Notification.Action>,
        settings: AppSettings,
        handoffKey: String,
        category: ImportantCategory,
        summary: String,
        skipReason: String,
        diagTag: String,
        generateDraft: Boolean
    ) {
        val upsert = importantChatRepository.recordOrMerge(
            senderKey = handoffKey,
            senderName = task.senderName,
            packageName = task.packageName,
            appLabel = task.appLabel,
            category = category,
            summary = summary,
            incomingMessage = task.mergedMessage,
            botReply = ""
        )
        mirrorImportantIncomingAndBackfill(
            senderKey = handoffKey,
            packageName = task.packageName,
            senderName = task.senderName,
            incomingText = task.mergedMessage,
            wasMerged = upsert.wasMerged,
            sourceTimestampMs = task.latestTimestamp
        )
        filterEngine.recordIncomingProcessed(
            task.packageName,
            task.senderName,
            task.latestMessage,
            task.latestTimestamp
        )
        finalizeTaskLog(
            task = task,
            status = LogStatus.SKIPPED,
            providerName = settings.replyMode.label,
            modelId = settings.replyMode.name.lowercase(),
            reason = skipReason
        )
        OwnerAlertNotifier.notifyManualIncoming(
            context = appContext,
            senderKey = handoffKey,
            senderName = task.senderName,
            incomingMessage = task.mergedMessage,
            category = upsert.mergedCategory,
            chatId = upsert.id,
            messageCount = upsert.messageCount
        )
        diagnosticsTracker.record(
            DiagnosticStage.FILTER_SKIP,
            "[$diagTag] $skipReason",
            packageName = task.packageName,
            sender = task.senderName
        )

        if (generateDraft && settings.isConfigured) {
            val currentChat = importantChatRepository.getById(upsert.id)
            if (currentChat?.draftIsAdminEdited == true) return
            val effectivePhone = task.phoneNumber
                ?: replyActionStore.getPhoneNumber(task.packageName, task.senderName)
            val customerMsg = upsert.combinedMessage.ifBlank { task.mergedMessage }
            val draftResult = generateManualReplyDraft(
                settings = settings,
                senderName = task.senderName,
                packageName = task.packageName,
                incomingMessage = customerMsg,
                style = ManualReplyStyle.RAMAH,
                adminIntent = "",
                phoneNumber = effectivePhone
            )
            if (draftResult.outcome is ManualDraftOutcome.Success && draftResult.cleanedDraft.isNotBlank()) {
                saveAutoDraftWithEvaluation(
                    chatId = upsert.id,
                    senderKey = handoffKey,
                    senderName = task.senderName,
                    customerMessage = customerMsg,
                    draftText = draftResult.cleanedDraft,
                    draftMeta = draftResult.meta,
                    providerName = draftResult.providerName,
                    modelId = draftResult.modelId,
                    latencyMs = draftResult.latencyMs,
                    usedBackup = draftResult.usedBackup
                )
            }
        }
    }

    /**
     * Application-scoped scheduler so pending per-sender delay timers survive
     * NotificationListenerService rebinds and stay independent from FGS lifecycle.
     */
    val replyQueueScheduler: ReplyQueueScheduler<Notification.Action> = ReplyQueueScheduler(
        scope = appScope,
        onReadyToSend = { task -> dispatchQueuedReply(task) }
    )

    private suspend fun dispatchQueuedReply(task: QueuedReplyTask<Notification.Action>) {
        // Jaga CPU tetap hidup sampai panggilan AI dan pengiriman selesai (layar mati).
        val wakeLock = (appContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BalasAI::DispatchWakeLock")
        wakeLock.acquire(DISPATCH_WAKE_LOCK_MS)
        try {
            sendQueuedReply(task)
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private suspend fun sendQueuedReply(task: QueuedReplyTask<Notification.Action>) {
        val settings = preferencesRepository.settings.value
        val waitedSec = (task.actualWaitedMs / 1000L).toInt()
        val waitedLabel = if (task.delaySeconds > 0) " · jeda ${waitedSec} dtk" else ""

        if (!settings.isEnabled) {
            finalizeTaskLog(
                task = task,
                status = LogStatus.SKIPPED,
                reason = "Dibatalkan karena auto-responder dimatikan sebelum waktu kirim."
            )
            diagnosticsTracker.record(
                DiagnosticStage.FILTER_SKIP,
                "Dibatalkan saat kirim: auto-responder nonaktif",
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        if (settings.replyMode == ReplyMode.MANUAL) {
            finalizeTaskLog(
                task = task,
                status = LogStatus.SKIPPED,
                providerName = "Manual",
                modelId = "mode_manual",
                reason = "Dibatalkan karena Mode Manual aktif (tanpa balasan otomatis)."
            )
            diagnosticsTracker.record(
                DiagnosticStage.FILTER_SKIP,
                "Dibatalkan saat kirim: Mode Manual aktif",
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        val detectedKinds = IncomingMessageClassifier.classifyMessageKinds(
            message = task.mergedMessage,
            ownerHandoffPhrases = settings.ownerHandoffPhrases
        )
        val effectiveModeAction = IncomingMessageClassifier.resolveEffectiveAction(
            mode = settings.replyMode,
            customProfile = settings.activeCustomReplyProfile,
            kinds = detectedKinds
        )
        val handoffKey = OwnerHandoffManager.buildSenderKey(task.packageName, task.senderName)
        if (effectiveModeAction != ReplyActionType.AUTO) {
            val modeLabel = settings.activeModeDisplayLabel
            val kindsSummary = detectedKinds.joinToString(", ") { it.label }
            routeTaskToImportantChatAndOptionalDraft(
                task = task,
                settings = settings,
                handoffKey = handoffKey,
                category = when {
                    MessageKind.KOMPLAIN_GARANSI_NEGO in detectedKinds -> ImportantCategory.KOMPLAIN
                    MessageKind.STATUS_SERVIS in detectedKinds -> ImportantCategory.CEK_STATUS
                    MessageKind.HARGA in detectedKinds -> ImportantCategory.CEK_HARGA
                    else -> ImportantCategory.LAINNYA
                },
                summary = "$modeLabel ($kindsSummary) — dialihkan ke ${effectiveModeAction.label.lowercase()}",
                skipReason = "$modeLabel: pesan ($kindsSummary) diarahkan ke ${effectiveModeAction.label} tanpa kirim otomatis.",
                diagTag = if (effectiveModeAction == ReplyActionType.MANUAL) "MODE_RULE_MANUAL" else "MODE_RULE_DRAFT",
                generateDraft = effectiveModeAction == ReplyActionType.DRAFT
            )
            return
        }
        val effectivePhone = task.phoneNumber
            ?: replyActionStore.getPhoneNumber(task.packageName, task.senderName)
        val dispatchContactMatch = AllowedContactHelper.matchIncoming(
            senderName = task.senderName,
            phoneNumber = effectivePhone,
            contacts = settings.allowedContacts
        )
        when {
            dispatchContactMatch is ContactMatchResult.Ambiguous -> {
                finalizeTaskLog(
                    task = task,
                    status = LogStatus.SKIPPED,
                    reason = "Dibatalkan: nama cocok ke ${dispatchContactMatch.contacts.size} Kontak BalasAI (CONTACT_AMBIGUOUS)."
                )
                diagnosticsTracker.record(
                    DiagnosticStage.FILTER_SKIP,
                    "[CONTACT_AMBIGUOUS] Dibatalkan saat kirim: nama cocok ke lebih dari satu kontak",
                    packageName = task.packageName,
                    sender = task.senderName
                )
                return
            }

            dispatchContactMatch is ContactMatchResult.Single &&
                dispatchContactMatch.contact.replyRule == ContactReplyRule.NEVER_REPLY -> {
                finalizeTaskLog(
                    task = task,
                    status = LogStatus.SKIPPED,
                    reason = "Dibatalkan: kontak disetel Jangan balas (CONTACT_NEVER_REPLY)."
                )
                diagnosticsTracker.record(
                    DiagnosticStage.FILTER_SKIP,
                    "[CONTACT_NEVER_REPLY] Dibatalkan saat kirim: aturan kontak Jangan balas",
                    packageName = task.packageName,
                    sender = task.senderName
                )
                return
            }

            dispatchContactMatch is ContactMatchResult.Single &&
                dispatchContactMatch.contact.replyRule == ContactReplyRule.ALWAYS_DRAFT -> {
                finalizeTaskLog(
                    task = task,
                    status = LogStatus.SKIPPED,
                    reason = "Dibatalkan: kontak disetel Selalu draf (CONTACT_ALWAYS_DRAFT)."
                )
                diagnosticsTracker.record(
                    DiagnosticStage.FILTER_SKIP,
                    "[CONTACT_ALWAYS_DRAFT] Dibatalkan saat kirim: aturan kontak Selalu draf",
                    packageName = task.packageName,
                    sender = task.senderName
                )
                return
            }

            dispatchContactMatch is ContactMatchResult.Single &&
                dispatchContactMatch.contact.customerStatus == CustomerStatus.SELESAI_GARANSI &&
                IncomingMessageClassifier.isComplaintOrWarranty(task.mergedMessage) -> {
                finalizeTaskLog(
                    task = task,
                    status = LogStatus.SKIPPED,
                    reason = "Dibatalkan: status Selesai/Garansi dan pesan terkait komplain/garansi (CUSTOMER_WARRANTY_NO_AUTO)."
                )
                diagnosticsTracker.record(
                    DiagnosticStage.FILTER_SKIP,
                    "[CUSTOMER_WARRANTY_NO_AUTO] Dibatalkan saat kirim: komplain/garansi untuk Selesai/Garansi",
                    packageName = task.packageName,
                    sender = task.senderName
                )
                return
            }
        }
        if (settings.onlyAllowedEnabled &&
            !AllowedContactHelper.isAllowed(task.senderName, settings.allowedContacts, effectivePhone)
        ) {
            finalizeTaskLog(
                task = task,
                status = LogStatus.SKIPPED,
                reason = "Dibatalkan karena pengirim tidak ada di daftar yang diizinkan (NOT_ALLOWED)."
            )
            diagnosticsTracker.record(
                DiagnosticStage.FILTER_SKIP,
                "[NOT_ALLOWED] Dibatalkan saat kirim: pengirim di luar daftar",
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        if (settings.ownerHandoffEnabled && ownerHandoffManager.isPaused(handoffKey)) {
            finalizeTaskLog(
                task = task,
                status = LogStatus.SKIPPED,
                reason = "Dibatalkan karena pengirim diserahkan ke owner."
            )
            diagnosticsTracker.record(
                DiagnosticStage.FILTER_SKIP,
                "Dibatalkan saat kirim: pengirim dijeda untuk owner",
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        if (!settings.isConfigured) {
            finalizeTaskLog(
                task = task,
                status = LogStatus.FAILED,
                reason = "API Key atau model belum dikonfigurasi saat waktu kirim tiba."
            )
            diagnosticsTracker.record(
                DiagnosticStage.ERROR,
                "API Key/model belum lengkap saat kirim",
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        val replyAction = task.payload
        if (replyAction == null) {
            finalizeTaskLog(
                task = task,
                status = LogStatus.FAILED,
                reason = "Aksi balas cepat (RemoteInput) tidak tersedia."
            )
            diagnosticsTracker.record(
                DiagnosticStage.NO_ACTION,
                "RemoteInput hilang saat timer selesai",
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        // Periksa media (foto, video, pesan suara, dokumen) sebelum memanggil AI
        val mediaResult = IncomingMessageClassifier.inspectMessage(task.mergedMessage)
        if (mediaResult is MediaInspectionResult.MediaOnly) {
            val summary = "${mediaResult.count} media masuk (${mediaResult.labelText}) tanpa keterangan"
            val upsert = importantChatRepository.recordOrMerge(
                senderKey = handoffKey,
                senderName = task.senderName,
                packageName = task.packageName,
                appLabel = task.appLabel,
                category = ImportantCategory.LAINNYA,
                summary = summary,
                incomingMessage = task.mergedMessage,
                botReply = ""
            )
            val shouldReply = mediaReplyCooldownTracker.shouldSendFixedMediaReply(handoffKey)
            val safeText = IncomingMessageClassifier.MEDIA_ONLY_REPLY_TEXT
            val sent = if (shouldReply) sendRemoteInput(appContext, replyAction, safeText) else false
            if (sent) {
                mediaReplyCooldownTracker.recordFixedMediaReplySent(handoffKey)
                filterEngine.recordReplySent(task.packageName, task.senderName, safeText)
                filterEngine.recordIncomingProcessed(task.packageName, task.senderName, task.latestMessage, task.latestTimestamp)
            }
            mirrorImportantIncomingAndBackfill(
                senderKey = handoffKey,
                packageName = task.packageName,
                senderName = task.senderName,
                incomingText = task.mergedMessage,
                wasMerged = upsert.wasMerged,
                sourceTimestampMs = task.latestTimestamp
            )
            if (sent) {
                importantChatRepository.recordMessage(
                    senderKey = handoffKey,
                    packageName = task.packageName,
                    senderName = task.senderName,
                    text = safeText,
                    origin = ChatMessageOrigin.FIXED,
                    isRead = true
                )
            }
            OwnerAlertNotifier.notifyOwnerHandoff(
                context = appContext,
                senderKey = handoffKey,
                senderName = task.senderName,
                incomingMessage = task.mergedMessage,
                pauseMinutes = settings.ownerHandoffPauseMinutes,
                category = upsert.mergedCategory,
                chatId = upsert.id,
                isPaused = ownerHandoffManager.isPaused(handoffKey),
                messageCount = upsert.messageCount,
                summary = upsert.summary
            )
            if (shouldReply && !sent && safeText.isNotBlank()) {
                OwnerAlertNotifier.notifySendFailed(
                    context = appContext,
                    senderKey = handoffKey,
                    displayName = AllowedContactHelper.displayNameFor(task.senderName, settings.allowedContacts, effectivePhone),
                    rawSenderName = task.senderName,
                    packageName = task.packageName,
                    replyText = safeText,
                    reason = "Balasan media gagal dikirim melalui RemoteInput."
                )
            }
            finalizeTaskLog(
                task = task,
                status = when {
                    sent -> LogStatus.SENT
                    !shouldReply -> LogStatus.SKIPPED
                    else -> LogStatus.FAILED
                },
                replyMessage = if (shouldReply) safeText else "",
                providerName = "Media",
                modelId = "media_only",
                reason = if (!shouldReply) {
                    "Media berurutan dicatat ke Chat Penting tanpa balasan ganda."
                } else {
                    "$summary (tanpa memanggil AI)"
                }
            )
            diagnosticsTracker.record(
                stage = if (shouldReply && !sent) DiagnosticStage.ERROR else DiagnosticStage.SENT,
                detail = if (!shouldReply) {
                    "Media berurutan digabung ke Chat Penting (balasan tunggal sudah terkirim)"
                } else {
                    "$summary · balasan tetap terkirim"
                },
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        val effectiveMessage = when (mediaResult) {
            is MediaInspectionResult.MediaWithCaption -> mediaResult.caption
            else -> task.mergedMessage
        }
        val mediaPromptSection = when (mediaResult) {
            is MediaInspectionResult.MediaWithCaption ->
                IncomingMessageClassifier.buildMediaCaptionPromptSection(mediaResult)
            else -> ""
        }
        var mediaAlreadyLoggedImportant = false
        if (mediaResult is MediaInspectionResult.MediaWithCaption) {
            val mediaCat = IncomingMessageClassifier.inferMediaCategory(mediaResult.caption)
            val mediaSummary = "${mediaResult.count} media (${mediaResult.labelText}) · keterangan: ${mediaResult.caption.take(120)}"
            val upsert = importantChatRepository.recordOrMerge(
                senderKey = handoffKey,
                senderName = task.senderName,
                packageName = task.packageName,
                appLabel = task.appLabel,
                category = mediaCat,
                summary = mediaSummary,
                incomingMessage = task.mergedMessage,
                botReply = ""
            )
            mirrorImportantIncomingAndBackfill(
                senderKey = handoffKey,
                packageName = task.packageName,
                senderName = task.senderName,
                incomingText = task.mergedMessage,
                wasMerged = upsert.wasMerged,
                sourceTimestampMs = task.latestTimestamp
            )
            OwnerAlertNotifier.notifyOwnerHandoff(
                context = appContext,
                senderKey = handoffKey,
                senderName = task.senderName,
                incomingMessage = task.mergedMessage,
                pauseMinutes = settings.ownerHandoffPauseMinutes,
                category = upsert.mergedCategory,
                chatId = upsert.id,
                isPaused = ownerHandoffManager.isPaused(handoffKey),
                messageCount = upsert.messageCount,
                summary = upsert.summary
            )
            mediaAlreadyLoggedImportant = true
        }

        // Tangani pesan struk/kode hilang tanpa memanggil AI dan tanpa menyebut status
        if (IncomingMessageClassifier.isLostReceipt(effectiveMessage)) {
            val safeText = IncomingMessageClassifier.LOST_RECEIPT_REPLY_TEXT
            val sent = sendRemoteInput(appContext, replyAction, safeText)
            if (sent) {
                filterEngine.recordReplySent(task.packageName, task.senderName, safeText)
                filterEngine.recordIncomingProcessed(task.packageName, task.senderName, task.latestMessage, task.latestTimestamp)
            }
            val upsert = importantChatRepository.recordOrMerge(
                senderKey = handoffKey,
                senderName = task.senderName,
                packageName = task.packageName,
                appLabel = task.appLabel,
                category = ImportantCategory.CEK_STATUS,
                summary = if (mediaResult is MediaInspectionResult.MediaWithCaption) {
                    "Struk/kode hilang (${mediaResult.labelText}): ${effectiveMessage.take(100)}"
                } else {
                    "Pelanggan melapor struk/kode hilang (perlu info nama & tipe HP)"
                },
                incomingMessage = task.mergedMessage,
                botReply = if (sent) safeText else ""
            )
            mirrorImportantIncomingAndBackfill(
                senderKey = handoffKey,
                packageName = task.packageName,
                senderName = task.senderName,
                incomingText = task.mergedMessage,
                wasMerged = upsert.wasMerged,
                sourceTimestampMs = task.latestTimestamp
            )
            if (sent) {
                importantChatRepository.recordMessage(
                    senderKey = handoffKey,
                    packageName = task.packageName,
                    senderName = task.senderName,
                    text = safeText,
                    origin = ChatMessageOrigin.FIXED,
                    isRead = true
                )
            }
            OwnerAlertNotifier.notifyOwnerHandoff(
                context = appContext,
                senderKey = handoffKey,
                senderName = task.senderName,
                incomingMessage = task.mergedMessage,
                pauseMinutes = settings.ownerHandoffPauseMinutes,
                category = upsert.mergedCategory,
                chatId = upsert.id,
                isPaused = ownerHandoffManager.isPaused(handoffKey),
                messageCount = upsert.messageCount,
                summary = upsert.summary
            )
            if (!sent && safeText.isNotBlank()) {
                OwnerAlertNotifier.notifySendFailed(
                    context = appContext,
                    senderKey = handoffKey,
                    displayName = AllowedContactHelper.displayNameFor(task.senderName, settings.allowedContacts, effectivePhone),
                    rawSenderName = task.senderName,
                    packageName = task.packageName,
                    replyText = safeText,
                    reason = "Balasan struk/kode hilang gagal dikirim melalui RemoteInput."
                )
            }
            finalizeTaskLog(
                task = task,
                status = if (sent) LogStatus.SENT else LogStatus.FAILED,
                replyMessage = safeText,
                providerName = "Admin",
                modelId = "struk_hilang",
                reason = "Struk/kode hilang · dicatat di Chat Penting (CEK_STATUS)"
            )
            diagnosticsTracker.record(
                stage = if (sent) DiagnosticStage.SENT else DiagnosticStage.ERROR,
                detail = "Struk/kode hilang · balasan tetap terkirim & dicatat ke Chat Penting",
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        val recentSentLogs = replyLogRepository.getRecentSentForSender(
            senderName = task.senderName,
            packageName = task.packageName
        )
        val recentConversationTexts = recentSentLogs.flatMap { log ->
            listOf(log.incomingMessage, log.replyMessage)
        }.filter { it.isNotBlank() }

        // Periksa kode servis SRV-... dari tickets.json sebelum memanggil AI
        val ticketDecision = serviceTicketRepository.evaluateMessage(
            message = effectiveMessage,
            enabled = settings.serviceTicketEnabled,
            rawBaseUrl = settings.serviceTicketBaseUrl,
            senderKey = handoffKey,
            recentConversationTexts = recentConversationTexts
        )
        if (ticketDecision is ServiceTicketDecision.EscalateNoStatus) {
            val safeText = ticketDecision.replyText
            val sent = sendRemoteInput(appContext, replyAction, safeText)
            if (sent) {
                filterEngine.recordReplySent(task.packageName, task.senderName, safeText)
                filterEngine.recordIncomingProcessed(task.packageName, task.senderName, task.latestMessage, task.latestTimestamp)
            }
            val upsert = importantChatRepository.recordOrMerge(
                senderKey = handoffKey,
                senderName = task.senderName,
                packageName = task.packageName,
                appLabel = task.appLabel,
                category = ImportantCategory.CEK_STATUS,
                summary = ticketDecision.summary,
                incomingMessage = task.mergedMessage,
                botReply = if (sent) safeText else ""
            )
            mirrorImportantIncomingAndBackfill(
                senderKey = handoffKey,
                packageName = task.packageName,
                senderName = task.senderName,
                incomingText = task.mergedMessage,
                wasMerged = upsert.wasMerged,
                sourceTimestampMs = task.latestTimestamp
            )
            if (sent) {
                importantChatRepository.recordMessage(
                    senderKey = handoffKey,
                    packageName = task.packageName,
                    senderName = task.senderName,
                    text = safeText,
                    origin = ChatMessageOrigin.FIXED,
                    isRead = true
                )
            }
            OwnerAlertNotifier.notifyOwnerHandoff(
                context = appContext,
                senderKey = handoffKey,
                senderName = task.senderName,
                incomingMessage = task.mergedMessage,
                pauseMinutes = settings.ownerHandoffPauseMinutes,
                category = upsert.mergedCategory,
                chatId = upsert.id,
                isPaused = ownerHandoffManager.isPaused(handoffKey),
                messageCount = upsert.messageCount,
                summary = upsert.summary
            )
            if (!sent && safeText.isNotBlank()) {
                OwnerAlertNotifier.notifySendFailed(
                    context = appContext,
                    senderKey = handoffKey,
                    displayName = AllowedContactHelper.displayNameFor(task.senderName, settings.allowedContacts, effectivePhone),
                    rawSenderName = task.senderName,
                    packageName = task.packageName,
                    replyText = safeText,
                    reason = "Balasan tiket gagal dikirim melalui RemoteInput."
                )
            }
            finalizeTaskLog(
                task = task,
                status = if (sent) LogStatus.SENT else LogStatus.FAILED,
                replyMessage = safeText,
                providerName = "Tiket",
                modelId = "tickets.json",
                reason = ticketDecision.logReason
            )
            diagnosticsTracker.record(
                stage = if (sent) DiagnosticStage.SENT else DiagnosticStage.ERROR,
                detail = "${ticketDecision.logReason} (dicatat ke Chat Penting)",
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        // Tangani permintaan status tanpa kode -> balasan tetap minta kode TANPA memanggil AI
        if (ticketDecision is ServiceTicketDecision.AskCodeFixed) {
            val safeText = ticketDecision.replyText
            val sent = sendRemoteInput(appContext, replyAction, safeText)
            if (sent) {
                filterEngine.recordReplySent(task.packageName, task.senderName, safeText)
                filterEngine.recordIncomingProcessed(task.packageName, task.senderName, task.latestMessage, task.latestTimestamp)
                mirrorReplyIfInImportantChats(
                    senderKey = handoffKey,
                    packageName = task.packageName,
                    senderName = task.senderName,
                    replyText = safeText,
                    origin = ChatMessageOrigin.FIXED
                )
            }
            if (!sent && safeText.isNotBlank()) {
                OwnerAlertNotifier.notifySendFailed(
                    context = appContext,
                    senderKey = handoffKey,
                    displayName = AllowedContactHelper.displayNameFor(task.senderName, settings.allowedContacts, effectivePhone),
                    rawSenderName = task.senderName,
                    packageName = task.packageName,
                    replyText = safeText,
                    reason = "Balasan permintaan kode servis gagal dikirim melalui RemoteInput."
                )
            }
            finalizeTaskLog(
                task = task,
                status = if (sent) LogStatus.SENT else LogStatus.FAILED,
                replyMessage = safeText,
                providerName = "Tiket",
                modelId = "minta_kode",
                reason = ticketDecision.logReason
            )
            diagnosticsTracker.record(
                stage = if (sent) DiagnosticStage.SENT else DiagnosticStage.ERROR,
                detail = "${ticketDecision.logReason} (balasan tetap terkirim)",
                packageName = task.packageName,
                sender = task.senderName
            )
            return
        }

        val ticketPromptSection = when (ticketDecision) {
            is ServiceTicketDecision.Found -> ticketDecision.promptSection
            is ServiceTicketDecision.FoundMultiple -> ticketDecision.promptSection
            else -> ""
        }

        // Jangan sertakan riwayat chat saat menjawab status dari kode tiket agar AI tidak mencampur kode/status/tautan lama
        val historyForPrompt = if (
            ticketDecision is ServiceTicketDecision.Found ||
            ticketDecision is ServiceTicketDecision.FoundMultiple
        ) {
            emptyList()
        } else {
            recentSentLogs
        }

        val hasStoreData = CustomRulesManager.hasActiveStoreData(settings, gitHubSourceRepository.loadManifest())
        val hasVerifiedTicketData = ticketDecision is ServiceTicketDecision.Found ||
            ticketDecision is ServiceTicketDecision.FoundMultiple

        // Pengaman data toko & tiket untuk mode Full Otomatis / Semi / Custom
        if (MessageKind.HARGA in detectedKinds && !hasStoreData) {
            routeTaskToImportantChatAndOptionalDraft(
                task = task,
                settings = settings,
                handoffKey = handoffKey,
                category = ImportantCategory.CEK_HARGA,
                summary = "Pertanyaan harga tanpa data toko — dijadikan draf",
                skipReason = "${settings.activeModeDisplayLabel}: data harga toko belum tersedia, dialihkan ke draf Chat Penting.",
                diagTag = "GUARD_NO_PRICE_DATA",
                generateDraft = true
            )
            return
        }
        if (MessageKind.STATUS_SERVIS in detectedKinds &&
            !hasVerifiedTicketData &&
            ticketDecision !is ServiceTicketDecision.AskCodeFixed
        ) {
            routeTaskToImportantChatAndOptionalDraft(
                task = task,
                settings = settings,
                handoffKey = handoffKey,
                category = ImportantCategory.CEK_STATUS,
                summary = "Cek status servis tanpa data tiket cocok — dijadikan draf",
                skipReason = "${settings.activeModeDisplayLabel}: data tiket servis tidak ditemukan, dialihkan ke draf Chat Penting.",
                diagTag = "GUARD_NO_TICKET_DATA",
                generateDraft = true
            )
            return
        }

        val baseComposedPrompt = buildComposedPrompt(
            settings = settings,
            incomingMessage = effectiveMessage,
            recentSentLogs = historyForPrompt,
            serviceTicketContext = ticketPromptSection,
            mediaContext = mediaPromptSection
        )
        val guardSection = IncomingMessageClassifier.buildReplyModeGuardPromptSection(
            replyMode = settings.replyMode,
            detectedKinds = detectedKinds,
            hasStoreData = hasStoreData,
            hasVerifiedTicketData = hasVerifiedTicketData
        )
        val composedPrompt = if (guardSection.isBlank()) {
            baseComposedPrompt
        } else {
            "$baseComposedPrompt\n\n$guardSection"
        }
        val primaryEndpoint = AiEndpointConfig(
            apiKey = settings.apiKey,
            provider = settings.detectedProvider,
            modelId = settings.selectedModel
        )
        val backupEndpoint = if (settings.hasBackupConfigured) {
            AiEndpointConfig(
                apiKey = settings.backupApiKey,
                provider = settings.backupProvider,
                modelId = settings.backupModel
            )
        } else {
            null
        }
        val senderKey = "${task.packageName}|${task.senderName}"

        val outcome = failoverExecutor.execute(
            senderKey = senderKey,
            primary = primaryEndpoint,
            backup = backupEndpoint,
            isAutoReplyEnabled = {
                val latest = preferencesRepository.settings.value
                val latestMatch = AllowedContactHelper.matchIncoming(
                    senderName = task.senderName,
                    phoneNumber = effectivePhone,
                    contacts = latest.allowedContacts
                )
                val blockedByContactRule = latestMatch is ContactMatchResult.Ambiguous ||
                    (latestMatch is ContactMatchResult.Single && (
                        latestMatch.contact.replyRule != ContactReplyRule.FOLLOW_MODE ||
                            (latestMatch.contact.customerStatus == CustomerStatus.SELESAI_GARANSI &&
                                IncomingMessageClassifier.isComplaintOrWarranty(task.mergedMessage))
                        ))
                val latestKinds = IncomingMessageClassifier.classifyMessageKinds(
                    message = task.mergedMessage,
                    ownerHandoffPhrases = latest.ownerHandoffPhrases
                )
                val latestAction = IncomingMessageClassifier.resolveEffectiveAction(
                    mode = latest.replyMode,
                    customProfile = latest.activeCustomReplyProfile,
                    kinds = latestKinds
                )
                latest.isEnabled &&
                    latest.replyMode != ReplyMode.MANUAL &&
                    latestAction == ReplyActionType.AUTO &&
                    !blockedByContactRule &&
                    (!latest.onlyAllowedEnabled ||
                        AllowedContactHelper.isAllowed(task.senderName, latest.allowedContacts, effectivePhone))
            },
            invokeAi = { endpoint ->
                aiApiClient.generateReply(
                    rawApiKey = endpoint.apiKey,
                    provider = endpoint.provider,
                    modelId = endpoint.modelId,
                    systemPrompt = composedPrompt,
                    senderName = task.senderName,
                    incomingMessage = effectiveMessage,
                    replyLength = settings.replyLength,
                    systemPromptAlreadyComposed = true
                )
            },
            sendFallbackToCustomer = {
                val sentFallback = sendRemoteInput(
                    appContext,
                    replyAction,
                    ReplyFailoverExecutor.FALLBACK_REPLY_TEXT
                )
                if (sentFallback) {
                    filterEngine.recordReplySent(
                        task.packageName,
                        task.senderName,
                        ReplyFailoverExecutor.FALLBACK_REPLY_TEXT
                    )
                }
                sentFallback
            },
            onDiagnostic = { stage, detail ->
                diagnosticsTracker.record(
                    stage = stage,
                    detail = detail,
                    packageName = task.packageName,
                    sender = task.senderName
                )
            }
        )

        when (outcome) {
            is FailoverOutcome.Success -> {
                val aiReply = outcome.reply
                val parsed = OwnerHandoffManager.parseAndStripAiReply(aiReply.replyText)
                var safeReplyText = parsed.cleanReply
                    .ifBlank { settings.ownerHandoffReplyText }
                    .let(OwnerHandoffManager::stripAdminTagsOnly)
                    .ifBlank { settings.ownerHandoffReplyText }
                val requiredTrackingUrls = when (ticketDecision) {
                    is ServiceTicketDecision.Found -> listOf(ticketDecision.trackingUrl)
                    is ServiceTicketDecision.FoundMultiple -> ticketDecision.trackingUrls
                    else -> emptyList()
                }
                val missingUrls = requiredTrackingUrls.filter { url ->
                    url.isNotBlank() && !safeReplyText.contains(url, ignoreCase = true)
                }
                if (missingUrls.isNotEmpty()) {
                    val linksBlock = missingUrls.joinToString("\n")
                    safeReplyText = "$safeReplyText\n\nCek status servis:\n$linksBlock"
                }

                // Pengaman AI ragu / menandai [ADMIN|...] / komplain / garansi / nego: JANGAN kirim otomatis, simpan sebagai draf
                val aiUncertaintyDetected = parsed.detection != null ||
                    IncomingMessageClassifier.isUnsureAiReply(safeReplyText)
                if (aiUncertaintyDetected) {
                    val guardedCategory = when {
                        parsed.detection != null -> parsed.detection.category
                        MessageKind.KOMPLAIN_GARANSI_NEGO in detectedKinds -> ImportantCategory.KOMPLAIN
                        MessageKind.HARGA in detectedKinds -> ImportantCategory.CEK_HARGA
                        MessageKind.STATUS_SERVIS in detectedKinds -> ImportantCategory.CEK_STATUS
                        else -> ImportantCategory.LAINNYA
                    }
                    val guardedSummary = parsed.detection?.summary?.takeIf { it.isNotBlank() }
                        ?: "AI ragu atau data kurang — disimpan sebagai draf untuk ditinjau admin"
                    val upsert = importantChatRepository.recordOrMerge(
                        senderKey = handoffKey,
                        senderName = task.senderName,
                        packageName = task.packageName,
                        appLabel = task.appLabel,
                        category = guardedCategory,
                        summary = guardedSummary,
                        incomingMessage = task.mergedMessage,
                        botReply = ""
                    )
                    mirrorImportantIncomingAndBackfill(
                        senderKey = handoffKey,
                        packageName = task.packageName,
                        senderName = task.senderName,
                        incomingText = task.mergedMessage,
                        wasMerged = upsert.wasMerged,
                        sourceTimestampMs = task.latestTimestamp
                    )
                    if (safeReplyText.isNotBlank()) {
                        saveAutoDraftWithEvaluation(
                            chatId = upsert.id,
                            senderKey = handoffKey,
                            senderName = task.senderName,
                            customerMessage = task.mergedMessage,
                            draftText = safeReplyText,
                            draftMeta = "${aiReply.provider.shortName} · ${aiReply.modelId} · ${aiReply.latencyMs} ms",
                            providerName = aiReply.provider.shortName,
                            modelId = aiReply.modelId,
                            latencyMs = aiReply.latencyMs,
                            usedBackup = outcome.usedBackup
                        )
                    }
                    OwnerAlertNotifier.notifyManualIncoming(
                        context = appContext,
                        senderKey = handoffKey,
                        senderName = task.senderName,
                        incomingMessage = task.mergedMessage,
                        category = upsert.mergedCategory,
                        chatId = upsert.id,
                        messageCount = upsert.messageCount
                    )
                    finalizeTaskLog(
                        task = task,
                        status = LogStatus.SKIPPED,
                        replyMessage = "",
                        providerName = aiReply.provider.shortName,
                        modelId = aiReply.modelId,
                        latencyMs = aiReply.latencyMs,
                        reason = "${settings.activeModeDisplayLabel}: AI ragu/data kurang, dialihkan ke draf Chat Penting (tanpa kirim otomatis)."
                    )
                    diagnosticsTracker.record(
                        DiagnosticStage.FILTER_SKIP,
                        "[GUARD_UNSURE_DRAFT] Dialihkan ke draf Chat Penting (tidak dikirim otomatis)",
                        packageName = task.packageName,
                        sender = task.senderName
                    )
                    return
                }

                // Record both sent reply (echo shield) AND processed incoming text AFTER actual reply generation
                filterEngine.recordReplySent(task.packageName, task.senderName, safeReplyText)
                filterEngine.recordIncomingProcessed(task.packageName, task.senderName, task.latestMessage, task.latestTimestamp)
                val sent = sendRemoteInput(appContext, replyAction, safeReplyText)
                val msgPrefix = if (task.messageCount > 1) {
                    "Gabungan ${task.messageCount} pesan$waitedLabel"
                } else {
                    waitedLabel.removePrefix(" · ")
                }
                val backupNote = if (outcome.usedBackup) " · via cadangan" else ""
                val fullReason = (msgPrefix + backupNote).trim()

                // Pencatatan Chat Penting tetap berjalan walaupun sakelar jeda OFF
                val phraseMatch = OwnerHandoffManager.findMatchingPhraseWithCategory(
                    messageText = task.mergedMessage,
                    rawPhrases = settings.ownerHandoffPhrases
                )
                val aiDetection = parsed.detection
                val detectedCategory: ImportantCategory? = when {
                    aiDetection != null && phraseMatch != null ->
                        ImportantCategory.higherPriority(aiDetection.category, phraseMatch.category)
                    aiDetection != null -> aiDetection.category
                    phraseMatch != null -> phraseMatch.category
                    else -> null
                }
                if (detectedCategory != null) {
                    val summary = aiDetection?.summary?.takeIf { it.isNotBlank() }
                        ?: phraseMatch?.let { "Frasa pemicu: ${it.phrase}" }
                        ?: ""
                    val shouldPause = settings.ownerHandoffEnabled &&
                        (phraseMatch != null || detectedCategory.pausesBotWhenEnabled)
                    if (shouldPause) {
                        ownerHandoffManager.pauseSender(handoffKey, settings.ownerHandoffPauseMinutes)
                    }
                    val upsert = importantChatRepository.recordOrMerge(
                        senderKey = handoffKey,
                        senderName = task.senderName,
                        packageName = task.packageName,
                        appLabel = task.appLabel,
                        category = detectedCategory,
                        summary = summary,
                        incomingMessage = task.mergedMessage,
                        botReply = if (sent) safeReplyText else ""
                    )
                    mirrorImportantIncomingAndBackfill(
                        senderKey = handoffKey,
                        packageName = task.packageName,
                        senderName = task.senderName,
                        incomingText = task.mergedMessage,
                        wasMerged = upsert.wasMerged,
                        sourceTimestampMs = task.latestTimestamp
                    )
                    if (sent) {
                        importantChatRepository.recordMessage(
                            senderKey = handoffKey,
                            packageName = task.packageName,
                            senderName = task.senderName,
                            text = safeReplyText,
                            origin = ChatMessageOrigin.BOT,
                            isRead = true
                        )
                    }
                    OwnerAlertNotifier.notifyOwnerHandoff(
                        context = appContext,
                        senderKey = handoffKey,
                        senderName = task.senderName,
                        incomingMessage = task.mergedMessage,
                        pauseMinutes = settings.ownerHandoffPauseMinutes,
                        category = upsert.mergedCategory,
                        chatId = upsert.id,
                        isPaused = shouldPause || ownerHandoffManager.isPaused(handoffKey),
                        messageCount = upsert.messageCount,
                        summary = upsert.summary
                    )
                } else if (mediaAlreadyLoggedImportant && sent) {
                    importantChatRepository.recordOrMerge(
                        senderKey = handoffKey,
                        senderName = task.senderName,
                        packageName = task.packageName,
                        appLabel = task.appLabel,
                        category = ImportantCategory.LAINNYA,
                        summary = "",
                        incomingMessage = task.mergedMessage,
                        botReply = safeReplyText
                    )
                    importantChatRepository.recordMessage(
                        senderKey = handoffKey,
                        packageName = task.packageName,
                        senderName = task.senderName,
                        text = safeReplyText,
                        origin = ChatMessageOrigin.BOT,
                        isRead = true
                    )
                } else if (sent) {
                    mirrorReplyIfInImportantChats(
                        senderKey = handoffKey,
                        packageName = task.packageName,
                        senderName = task.senderName,
                        replyText = safeReplyText,
                        origin = ChatMessageOrigin.BOT
                    )
                }

                if (sent) {
                    diagnosticsTracker.record(
                        DiagnosticStage.SENT,
                        "Terkirim via ${aiReply.provider.shortName} (${aiReply.latencyMs} ms$waitedLabel$backupNote)",
                        packageName = task.packageName,
                        sender = task.senderName
                    )
                    finalizeTaskLog(
                        task = task,
                        status = LogStatus.SENT,
                        replyMessage = safeReplyText,
                        providerName = aiReply.provider.shortName,
                        modelId = aiReply.modelId,
                        latencyMs = aiReply.latencyMs,
                        reason = fullReason
                    )
                    if (outcome.usedBackup && backupEndpoint != null) {
                        OwnerAlertNotifier.notifyBackupUsed(
                            context = appContext,
                            senderName = task.senderName,
                            primaryProvider = primaryEndpoint.provider,
                            backupProvider = backupEndpoint.provider,
                            isKeyOrQuotaIssue = outcome.primaryKeyOrQuotaIssue
                        )
                    }
                } else {
                    diagnosticsTracker.record(
                        DiagnosticStage.ERROR,
                        "PendingIntent RemoteInput gagal terkirim",
                        packageName = task.packageName,
                        sender = task.senderName
                    )
                    OwnerAlertNotifier.notifySendFailed(
                        context = appContext,
                        senderKey = handoffKey,
                        displayName = AllowedContactHelper.displayNameFor(task.senderName, settings.allowedContacts),
                        rawSenderName = task.senderName,
                        packageName = task.packageName,
                        replyText = safeReplyText,
                        reason = "Gagal mengirim balasan melalui PendingIntent RemoteInput."
                    )
                    finalizeTaskLog(
                        task = task,
                        status = LogStatus.FAILED,
                        replyMessage = safeReplyText,
                        providerName = aiReply.provider.shortName,
                        modelId = aiReply.modelId,
                        latencyMs = aiReply.latencyMs,
                        reason = "Gagal mengirim balasan melalui PendingIntent RemoteInput."
                    )
                }
            }

            FailoverOutcome.CancelledByUser -> {
                finalizeTaskLog(
                    task = task,
                    status = LogStatus.SKIPPED,
                    reason = "Dibatalkan karena auto-responder dimatikan saat menunggu percobaan ulang."
                )
            }

            is FailoverOutcome.AllFailed -> {
                val failProvider = backupEndpoint?.provider ?: primaryEndpoint.provider
                val failModel = backupEndpoint?.modelId ?: primaryEndpoint.modelId
                val fallbackNote = when (outcome.fallbackStatus) {
                    FallbackStatus.SENT -> " (balasan cadangan terkirim)"
                    FallbackStatus.RATE_LIMITED -> " (balasan cadangan dilewati: batas 30 mnt)"
                    FallbackStatus.SEND_FAILED -> " (balasan cadangan gagal dikirim)"
                }
                val failedFallbackReply = if (outcome.fallbackStatus == FallbackStatus.SEND_FAILED) {
                    ReplyFailoverExecutor.FALLBACK_REPLY_TEXT
                } else {
                    ""
                }
                if (failedFallbackReply.isNotBlank()) {
                    OwnerAlertNotifier.notifySendFailed(
                        context = appContext,
                        senderKey = handoffKey,
                        displayName = AllowedContactHelper.displayNameFor(task.senderName, settings.allowedContacts),
                        rawSenderName = task.senderName,
                        packageName = task.packageName,
                        replyText = failedFallbackReply,
                        reason = "Balasan cadangan gagal dikirim melalui RemoteInput."
                    )
                }
                finalizeTaskLog(
                    task = task,
                    status = LogStatus.FAILED,
                    replyMessage = failedFallbackReply,
                    providerName = failProvider.shortName,
                    modelId = failModel,
                    reason = outcome.finalErrorSummary + fallbackNote
                )

                // Cadangan deteksi frasa pemicu saat AI gagal
                val phraseMatch = OwnerHandoffManager.findMatchingPhraseWithCategory(
                    messageText = task.mergedMessage,
                    rawPhrases = settings.ownerHandoffPhrases
                )
                if (phraseMatch != null) {
                    val shouldPause = settings.ownerHandoffEnabled
                    if (shouldPause) {
                        ownerHandoffManager.pauseSender(handoffKey, settings.ownerHandoffPauseMinutes)
                    }
                    val upsert = importantChatRepository.recordOrMerge(
                        senderKey = handoffKey,
                        senderName = task.senderName,
                        packageName = task.packageName,
                        appLabel = task.appLabel,
                        category = phraseMatch.category,
                        summary = "AI gagal membalas · frasa: ${phraseMatch.phrase}",
                        incomingMessage = task.mergedMessage,
                        botReply = if (outcome.fallbackStatus == FallbackStatus.SENT) {
                            ReplyFailoverExecutor.FALLBACK_REPLY_TEXT
                        } else {
                            ""
                        }
                    )
                    mirrorImportantIncomingAndBackfill(
                        senderKey = handoffKey,
                        packageName = task.packageName,
                        senderName = task.senderName,
                        incomingText = task.mergedMessage,
                        wasMerged = upsert.wasMerged,
                        sourceTimestampMs = task.latestTimestamp
                    )
                    if (outcome.fallbackStatus == FallbackStatus.SENT) {
                        importantChatRepository.recordMessage(
                            senderKey = handoffKey,
                            packageName = task.packageName,
                            senderName = task.senderName,
                            text = ReplyFailoverExecutor.FALLBACK_REPLY_TEXT,
                            origin = ChatMessageOrigin.FIXED,
                            isRead = true
                        )
                    }
                    OwnerAlertNotifier.notifyOwnerHandoff(
                        context = appContext,
                        senderKey = handoffKey,
                        senderName = task.senderName,
                        incomingMessage = task.mergedMessage,
                        pauseMinutes = settings.ownerHandoffPauseMinutes,
                        category = upsert.mergedCategory,
                        chatId = upsert.id,
                        isPaused = shouldPause || ownerHandoffManager.isPaused(handoffKey),
                        messageCount = upsert.messageCount,
                        summary = upsert.summary
                    )
                } else {
                    if (outcome.fallbackStatus == FallbackStatus.SENT) {
                        mirrorReplyIfInImportantChats(
                            senderKey = handoffKey,
                            packageName = task.packageName,
                            senderName = task.senderName,
                            replyText = ReplyFailoverExecutor.FALLBACK_REPLY_TEXT,
                            origin = ChatMessageOrigin.FIXED
                        )
                    }
                    OwnerAlertNotifier.notifyAllFailed(
                        context = appContext,
                        senderName = task.senderName,
                        errorSummary = outcome.finalErrorSummary,
                        isKeyOrQuotaIssue = outcome.isKeyOrQuotaIssue
                    )
                }
            }
        }
    }

    suspend fun cancelPendingReply(senderKey: String) {
        val removed = replyQueueScheduler.cancel(senderKey) ?: return
        diagnosticsTracker.record(
            DiagnosticStage.FILTER_SKIP,
            "Antrean dibatalkan manual oleh pengguna",
            packageName = removed.packageName,
            sender = removed.senderName
        )
        if (removed.logRowId > 0L) {
            val existing = replyLogRepository.getById(removed.logRowId)
            if (existing != null) {
                replyLogRepository.update(
                    existing.copy(
                        status = LogStatus.SKIPPED.name,
                        reason = "Dibatalkan manual oleh pengguna sebelum waktu kirim."
                    )
                )
            }
        }
    }

    suspend fun cancelAllPendingReplies(reason: String): Int {
        val removedList = replyQueueScheduler.cancelAll()
        if (removedList.isEmpty()) return 0
        diagnosticsTracker.record(
            DiagnosticStage.FILTER_SKIP,
            "${removedList.size} antrean dibatalkan: $reason"
        )
        for (removed in removedList) {
            if (removed.logRowId > 0L) {
                val existing = replyLogRepository.getById(removed.logRowId)
                if (existing != null) {
                    replyLogRepository.update(
                        existing.copy(
                            status = LogStatus.SKIPPED.name,
                            reason = reason
                        )
                    )
                }
            }
        }
        return removedList.size
    }

    private suspend fun finalizeTaskLog(
        task: QueuedReplyTask<Notification.Action>,
        status: LogStatus,
        replyMessage: String = "",
        providerName: String = "",
        modelId: String = "",
        latencyMs: Long = 0L,
        reason: String = ""
    ) {
        val existing = if (task.logRowId > 0L) replyLogRepository.getById(task.logRowId) else null
        if (existing != null) {
            replyLogRepository.update(
                existing.copy(
                    incomingMessage = task.mergedMessage,
                    replyMessage = replyMessage,
                    providerName = providerName.ifBlank { existing.providerName },
                    modelId = modelId.ifBlank { existing.modelId },
                    status = status.name,
                    reason = reason,
                    latencyMs = latencyMs,
                    timestamp = System.currentTimeMillis()
                )
            )
        } else {
            replyLogRepository.insert(
                ReplyLogEntity(
                    packageName = task.packageName,
                    appLabel = task.appLabel,
                    senderName = task.senderName,
                    incomingMessage = task.mergedMessage,
                    replyMessage = replyMessage,
                    providerName = providerName,
                    modelId = modelId,
                    status = status.name,
                    reason = reason,
                    latencyMs = latencyMs,
                    timestamp = System.currentTimeMillis()
                )
            )
        }
    }

    internal fun sendRemoteInput(
        context: Context,
        action: Notification.Action,
        replyText: String
    ): Boolean {
        val sanitized = OwnerHandoffManager.stripAdminTagsOnly(replyText)
        if (sanitized.isBlank()) return false
        val remoteInputs = action.remoteInputs ?: return false
        val pendingIntent = action.actionIntent ?: return false
        return try {
            val fillInIntent = Intent()
            val bundle = Bundle()
            for (input: RemoteInput in remoteInputs) {
                bundle.putCharSequence(input.resultKey, sanitized)
            }
            RemoteInput.addResultsToIntent(remoteInputs, fillInIntent, bundle)
            pendingIntent.send(context, 0, fillInIntent)
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun syncForegroundServiceState() {
        appScope.launch(Dispatchers.Main) {
            if (preferencesRepository.settings.value.isEnabled) {
                AutoReplyForegroundService.startSafely(appContext, diagnosticsTracker)
            } else {
                AutoReplyForegroundService.stop(appContext)
            }
        }
    }
}

class BalasAiApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // NOTE: Do NOT call startForegroundService() from Application.onCreate(),
        // because Android 12–16 throws ForegroundServiceStartNotAllowedException when
        // the OS wakes the process in the background to bind NotificationListenerService.
    }
}

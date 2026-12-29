package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.example.BalasAiApplication
import com.example.data.AllowedContactHelper
import com.example.data.ContactMatchResult
import com.example.data.ImportantChatRepository
import com.example.data.ReplyLogEntity
import com.example.data.ServiceTicketRepository
import com.example.model.ChatMessageOrigin
import com.example.model.ContactReplyRule
import com.example.model.CustomerStatus
import com.example.model.DraftEvaluationSource
import com.example.model.ImportantCategory
import com.example.model.LogStatus
import com.example.model.MessageKind
import com.example.model.ReplyActionType
import com.example.model.ReplyMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Strictly decoupled NotificationListenerService:
 * - Captures WhatsApp & WhatsApp Business notifications immediately.
 * - Never blocks on or crashes from Foreground Service startup/stop state.
 * - Logs every lifecycle and pipeline stage into ListenerDiagnosticsTracker.
 * - Routes allowed events straight into the app-scoped ReplyQueueScheduler.
 */
class WhatsAppNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        val container = (application as? BalasAiApplication)?.container
        container?.diagnosticsTracker?.record(
            DiagnosticStage.CONNECTED,
            "NotificationListenerService terhubung ke sistem"
        )
        if (container != null && container.preferencesRepository.settings.value.isEnabled) {
            AutoReplyForegroundService.startSafely(applicationContext, container.diagnosticsTracker)
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
        (application as? BalasAiApplication)?.container?.diagnosticsTracker?.record(
            DiagnosticStage.DISCONNECTED,
            "Koneksi listener terputus; mencoba rebind otomatis"
        )
        // Safely request OS rebind when transiently disconnected
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                requestRebind(ComponentName(this, WhatsAppNotificationListenerService::class.java))
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        _isConnected.value = false
        serviceScope.cancel()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        val pkg = statusBarNotification.packageName ?: return
        if (pkg != MessageFilterEngine.PKG_WHATSAPP && pkg != MessageFilterEngine.PKG_WHATSAPP_BUSINESS) {
            return
        }

        val container = (application as? BalasAiApplication)?.container ?: return
        val diag = container.diagnosticsTracker
        val notification = statusBarNotification.notification ?: return
        val settings = container.preferencesRepository.settings.value

        val isSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val replyAction = findReplyAction(notification)
        val rawTitleExtra = notification.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val rawConversationTitle = extractConversationTitle(notification)
        val rawIsGroupExtra = notification.extras?.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ?: false
        val hasMessagingStyle = hasMessagingStyle(notification)

        if (isSummary) {
            val extractedSummary = extractMessage(notification, pkg, container.filterEngine)
            if (settings.recordIncomingEnabled) {
                container.incomingMessageRecorder.recordAsync(
                    IncomingDebugRecord(
                        packageName = pkg,
                        sender = extractedSummary?.senderName ?: rawTitleExtra,
                        conversationTitle = rawConversationTitle,
                        message = extractedSummary?.messageText.orEmpty(),
                        isGroup = extractedSummary?.isGroupConversation ?: rawIsGroupExtra,
                        isSummary = true,
                        isSelfSent = extractedSummary?.isSelfSent ?: false,
                        hasReplyAction = replyAction != null,
                        filterDecision = "SKIP",
                        filterCode = "FLAG_GROUP_SUMMARY",
                        filterReason = "Ringkasan grup (FLAG_GROUP_SUMMARY) dilewati"
                    )
                )
            }
            diag.record(
                DiagnosticStage.FILTER_SKIP,
                "Ringkasan grup (FLAG_GROUP_SUMMARY) dilewati",
                packageName = pkg,
                sender = extractedSummary?.senderName.orEmpty()
            )
            return
        }

        if (isSystemNotification(notification, rawTitleExtra, hasMessagingStyle)) {
            if (settings.recordIncomingEnabled) {
                val rawFallbackText = notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                container.incomingMessageRecorder.recordAsync(
                    IncomingDebugRecord(
                        packageName = pkg,
                        sender = rawTitleExtra,
                        conversationTitle = rawConversationTitle,
                        message = rawFallbackText,
                        isGroup = rawIsGroupExtra,
                        isSummary = false,
                        isSelfSent = false,
                        hasReplyAction = replyAction != null,
                        filterDecision = "SKIP",
                        filterCode = SYSTEM_NOTIFICATION_CODE,
                        filterReason = "Pemberitahuan sistem WhatsApp dilewati"
                    )
                )
            }
            diag.record(
                DiagnosticStage.FILTER_SKIP,
                "[$SYSTEM_NOTIFICATION_CODE] Pemberitahuan sistem WhatsApp dilewati",
                packageName = pkg,
                sender = rawTitleExtra
            )
            return
        }

        val extracted = extractMessage(notification, pkg, container.filterEngine)
        if (extracted == null) {
            if (settings.recordIncomingEnabled) {
                val rawFallbackText = notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                container.incomingMessageRecorder.recordAsync(
                    IncomingDebugRecord(
                        packageName = pkg,
                        sender = rawTitleExtra,
                        conversationTitle = rawConversationTitle,
                        message = rawFallbackText,
                        isGroup = rawIsGroupExtra,
                        isSummary = false,
                        isSelfSent = false,
                        hasReplyAction = replyAction != null,
                        filterDecision = "SKIP",
                        filterCode = "EMPTY_EXTRACTION",
                        filterReason = "Ekstraksi kosong (title/text tidak terbaca)"
                    )
                )
            }
            diag.record(
                DiagnosticStage.FILTER_SKIP,
                "Ekstraksi kosong (title/text tidak terbaca)",
                packageName = pkg
            )
            return
        }

        val isGroupMsg = extracted.isGroupConversation
        val threadDisplayName = if (isGroupMsg) {
            extracted.conversationTitle.ifBlank { rawConversationTitle }.ifBlank { extracted.senderName }
        } else {
            extracted.senderName
        }
        val threadSenderKey = if (isGroupMsg) {
            ImportantChatRepository.buildGroupThreadKey(pkg, threadDisplayName)
        } else {
            OwnerHandoffManager.buildSenderKey(pkg, extracted.senderName)
        }
        val memberSenderName = if (isGroupMsg) extracted.senderName else ""

        // Simpan aksi balas terakhir dan contentIntent notifikasi asli di memori untuk
        // tombol "Balas" manual di ruang chat serta tombol "Buka & tempel" saat gagal kirim.
        val phoneHint = if (!extracted.isSelfSent && !isGroupMsg) {
            extractPhoneHintFromNotification(notification)
        } else {
            null
        }
        val candidateWithPhone = if (!phoneHint.isNullOrBlank()) {
            extracted.copy(phoneNumber = phoneHint)
        } else {
            extracted
        }
        if (!extracted.isSelfSent) {
            if (replyAction != null) {
                container.replyActionStore.put(
                    packageName = pkg,
                    senderName = threadDisplayName,
                    action = replyAction,
                    phoneNumber = phoneHint,
                    contentIntent = notification.contentIntent
                )
            } else {
                container.replyActionStore.putContentIntent(
                    packageName = pkg,
                    senderName = threadDisplayName,
                    contentIntent = notification.contentIntent,
                    phoneNumber = phoneHint
                )
            }
        }

        // Catat SEMUA pesan masuk (termasuk kontak di luar daftar, grup, saat bot mati, dan semua mode)
        // SEBELUM evaluasi filter. Lewati ringkasan sistem dan pesan sendiri.
        // Tidak mengubah keputusan filter maupun mengirim notifikasi prioritas untuk chat biasa.
        val shouldRecordMessage = !extracted.isSummaryNotification &&
            !extracted.isSelfSent &&
            extracted.messageText.isNotBlank() &&
            !container.filterEngine.isGenericSummaryText(extracted.messageText)
        val recordIncomingDeferred = if (shouldRecordMessage) {
            serviceScope.async {
                container.importantChatRepository.recordMessage(
                    senderKey = threadSenderKey,
                    packageName = pkg,
                    senderName = threadDisplayName,
                    text = extracted.messageText,
                    origin = ChatMessageOrigin.CUSTOMER,
                    sourceTimestampMs = extracted.messageTimestamp,
                    isRead = false,
                    isGroup = isGroupMsg,
                    memberSenderName = memberSenderName
                )
            }
        } else {
            null
        }

        // Always log RECEIVED before filter decisions so users know OS delivered the event
        val preview = extracted.messageText.take(40)
        diag.record(
            DiagnosticStage.RECEIVED,
            "\"$preview\" | grp=${extracted.isGroupConversation} | reply=${replyAction != null}",
            packageName = pkg,
            sender = extracted.senderName
        )

        val decision = container.filterEngine.evaluate(candidateWithPhone, settings)
        if (settings.recordIncomingEnabled) {
            val (decisionLabel, decisionCode, decisionReason) = when (decision) {
                FilterDecision.Allow -> Triple("ALLOW", "ALLOW", "Lolos filter")
                is FilterDecision.Skip -> Triple("SKIP", decision.code, decision.reason)
            }
            container.incomingMessageRecorder.recordAsync(
                IncomingDebugRecord(
                    timestamp = extracted.messageTimestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    packageName = pkg,
                    sender = extracted.senderName,
                    conversationTitle = rawConversationTitle,
                    message = extracted.messageText,
                    isGroup = extracted.isGroupConversation,
                    isSummary = extracted.isSummaryNotification,
                    isSelfSent = extracted.isSelfSent,
                    hasReplyAction = replyAction != null,
                    filterDecision = decisionLabel,
                    filterCode = decisionCode,
                    filterReason = decisionReason
                )
            )
        }
        when (decision) {
            is FilterDecision.Skip -> {
                diag.record(
                    DiagnosticStage.FILTER_SKIP,
                    "[${decision.code}] ${decision.reason}",
                    packageName = pkg,
                    sender = extracted.senderName
                )
                if (decision.shouldLog) {
                    serviceScope.launch {
                        container.replyLogRepository.insert(
                            ReplyLogEntity(
                                packageName = pkg,
                                appLabel = MessageFilterEngine.appLabelFor(pkg),
                                senderName = extracted.senderName,
                                incomingMessage = extracted.messageText,
                                status = LogStatus.SKIPPED.name,
                                reason = decision.reason,
                                providerName = settings.detectedProvider.shortName,
                                modelId = settings.selectedModel
                            )
                        )
                    }
                }
                return
            }

            FilterDecision.Allow -> Unit
        }

        if (settings.serviceTicketEnabled) {
            val cachedMatches = container.serviceTicketRepository.matchContactStatuses(settings.allowedContacts)
            if (cachedMatches.isNotEmpty()) {
                container.preferencesRepository.applyTicketStatusSync(cachedMatches)
            }
        }
        val latestSettingsForMatch = container.preferencesRepository.settings.value
        val contactMatch = AllowedContactHelper.matchIncoming(
            senderName = extracted.senderName,
            phoneNumber = phoneHint,
            contacts = latestSettingsForMatch.allowedContacts
        )
        val isAmbiguousContact = contactMatch is ContactMatchResult.Ambiguous
        val isAlwaysDraftContact = contactMatch is ContactMatchResult.Single &&
            contactMatch.contact.replyRule == ContactReplyRule.ALWAYS_DRAFT
        val phraseMatchForGuard = OwnerHandoffManager.findMatchingPhraseWithCategory(
            messageText = extracted.messageText,
            rawPhrases = latestSettingsForMatch.ownerHandoffPhrases
        )
        val isWarrantyComplaintBlocked = contactMatch is ContactMatchResult.Single &&
            contactMatch.contact.customerStatus == CustomerStatus.SELESAI_GARANSI &&
            (IncomingMessageClassifier.isComplaintOrWarranty(extracted.messageText) ||
                phraseMatchForGuard?.category == ImportantCategory.KOMPLAIN)
        val detectedKinds = IncomingMessageClassifier.classifyMessageKinds(
            message = extracted.messageText,
            ownerHandoffPhrases = latestSettingsForMatch.ownerHandoffPhrases
        )
        val effectiveModeAction = IncomingMessageClassifier.resolveEffectiveAction(
            mode = latestSettingsForMatch.replyMode,
            customProfile = latestSettingsForMatch.activeCustomReplyProfile,
            kinds = detectedKinds
        )
        val activeModeLabel = latestSettingsForMatch.activeModeDisplayLabel
        val isManualMode = latestSettingsForMatch.replyMode == ReplyMode.MANUAL
        val shouldRouteToManual = isManualMode ||
            effectiveModeAction != ReplyActionType.AUTO ||
            isAmbiguousContact ||
            isAlwaysDraftContact ||
            isWarrantyComplaintBlocked

        if (shouldRouteToManual) {
            val manualKey = OwnerHandoffManager.buildSenderKey(pkg, extracted.senderName)
            val phraseMatch = phraseMatchForGuard
            val mediaInfo = IncomingMessageClassifier.inspectMessage(extracted.messageText)
            val category = when {
                isWarrantyComplaintBlocked -> ImportantCategory.KOMPLAIN
                MessageKind.KOMPLAIN_GARANSI_NEGO in detectedKinds -> ImportantCategory.KOMPLAIN
                phraseMatch != null -> phraseMatch.category
                IncomingMessageClassifier.isLostReceipt(extracted.messageText) -> ImportantCategory.CEK_STATUS
                MessageKind.STATUS_SERVIS in detectedKinds -> ImportantCategory.CEK_STATUS
                MessageKind.HARGA in detectedKinds -> ImportantCategory.CEK_HARGA
                mediaInfo is MediaInspectionResult.MediaWithCaption ->
                    IncomingMessageClassifier.inferMediaCategory(mediaInfo.caption)
                else -> ImportantCategory.LAINNYA
            }
            val kindsLabel = detectedKinds.joinToString(", ") { it.label }
            val summary = when {
                isAmbiguousContact -> {
                    val count = (contactMatch as ContactMatchResult.Ambiguous).contacts.size
                    "Nama cocok ke $count kontak — cek manual (tanpa kirim otomatis)"
                }
                isWarrantyComplaintBlocked -> "Status Selesai/Garansi — komplain/garansi tidak dibalas otomatis"
                isAlwaysDraftContact -> "Aturan kontak: Selalu draf (tanpa kirim otomatis)"
                phraseMatch != null -> "Frasa pemicu: ${phraseMatch.phrase}"
                IncomingMessageClassifier.isLostReceipt(extracted.messageText) ->
                    "Pelanggan melapor struk/kode hilang"
                mediaInfo is MediaInspectionResult.MediaOnly ->
                    "${mediaInfo.count} media masuk (${mediaInfo.labelText}) tanpa keterangan"
                mediaInfo is MediaInspectionResult.MediaWithCaption ->
                    "${mediaInfo.count} media (${mediaInfo.labelText}) · keterangan: ${mediaInfo.caption.take(120)}"
                isManualMode -> "Pesan masuk (Mode Manual)"
                else -> "$activeModeLabel · $kindsLabel (${effectiveModeAction.label})"
            }
            val skipReasonText = when {
                isAmbiguousContact -> {
                    val count = (contactMatch as ContactMatchResult.Ambiguous).contacts.size
                    "Nama cocok ke $count Kontak BalasAI; tidak dikirim otomatis."
                }
                isWarrantyComplaintBlocked ->
                    "Status Selesai/Garansi: pesan komplain/garansi tidak boleh dibalas otomatis."
                isAlwaysDraftContact -> "Aturan kontak Selalu draf; masuk ke Chat Penting tanpa balasan otomatis."
                isManualMode -> "Mode Manual: masuk ke Chat Penting tanpa balasan otomatis."
                else -> "$activeModeLabel: pesan ($kindsLabel) diarahkan ke ${effectiveModeAction.label} tanpa kirim otomatis."
            }
            val diagCode = when {
                isAmbiguousContact -> "CONTACT_AMBIGUOUS"
                isWarrantyComplaintBlocked -> "CUSTOMER_WARRANTY_NO_AUTO"
                isAlwaysDraftContact -> "CONTACT_ALWAYS_DRAFT"
                isManualMode -> "MODE_MANUAL"
                effectiveModeAction == ReplyActionType.DRAFT -> "MODE_RULE_DRAFT"
                else -> "MODE_RULE_MANUAL"
            }
            val shouldAutoDraftForContact = when {
                isAmbiguousContact -> false
                isWarrantyComplaintBlocked -> false
                isAlwaysDraftContact -> true
                isManualMode -> latestSettingsForMatch.autoDraftInManualMode
                effectiveModeAction == ReplyActionType.DRAFT -> true
                else -> false
            }

            if (settings.isEnabled && !AutoReplyForegroundService.isRunning.value) {
                AutoReplyForegroundService.startSafely(applicationContext, diag)
            }

            serviceScope.launch {
                val isNewMessage = recordIncomingDeferred?.await() ?: false
                if (!isNewMessage) {
                    diag.record(
                        DiagnosticStage.DEDUPED,
                        "Mode Manual: notifikasi ulang dilewati (sudah tersimpan)",
                        packageName = pkg,
                        sender = extracted.senderName
                    )
                    return@launch
                }

                val upsert = container.importantChatRepository.recordOrMerge(
                    senderKey = manualKey,
                    senderName = extracted.senderName,
                    packageName = pkg,
                    appLabel = MessageFilterEngine.appLabelFor(pkg),
                    category = category,
                    summary = summary,
                    incomingMessage = extracted.messageText,
                    botReply = ""
                )
                if (!upsert.wasMerged) {
                    val recentLogs = container.replyLogRepository.getRecentForSender(
                        senderName = extracted.senderName,
                        packageName = pkg,
                        limit = 6
                    )
                    container.importantChatRepository.backfillFromLogs(
                        senderKey = manualKey,
                        packageName = pkg,
                        senderName = extracted.senderName,
                        logs = recentLogs
                    )
                }
                container.filterEngine.recordIncomingProcessed(
                    pkg,
                    extracted.senderName,
                    extracted.messageText,
                    extracted.messageTimestamp
                )
                container.replyLogRepository.insert(
                    ReplyLogEntity(
                        packageName = pkg,
                        appLabel = MessageFilterEngine.appLabelFor(pkg),
                        senderName = extracted.senderName,
                        incomingMessage = extracted.messageText,
                        status = LogStatus.SKIPPED.name,
                        reason = skipReasonText,
                        providerName = "Manual",
                        modelId = "mode_manual"
                    )
                )
                OwnerAlertNotifier.notifyManualIncoming(
                    context = applicationContext,
                    senderKey = manualKey,
                    senderName = extracted.senderName,
                    incomingMessage = extracted.messageText,
                    category = upsert.mergedCategory,
                    chatId = upsert.id,
                    messageCount = upsert.messageCount
                )
                diag.record(
                    DiagnosticStage.FILTER_SKIP,
                    "[$diagCode] Disimpan ke Chat Penting (tanpa balasan otomatis)",
                    packageName = pkg,
                    sender = extracted.senderName
                )
                if (shouldAutoDraftForContact) {
                    if (!settings.isConfigured) {
                        diag.record(
                            DiagnosticStage.ERROR,
                            "[MODE_MANUAL] Draf AI otomatis dilewati: API Key/model belum diatur",
                            packageName = pkg,
                            sender = extracted.senderName
                        )
                    } else {
                        try {
                            val currentChat = container.importantChatRepository.getById(upsert.id)
                            if (currentChat?.draftIsAdminEdited == true) {
                                diag.record(
                                    DiagnosticStage.FILTER_SKIP,
                                    "[MODE_MANUAL] Draf AI otomatis dilewati: draf sudah diedit admin",
                                    packageName = pkg,
                                    sender = extracted.senderName
                                )
                            } else {
                                val draftResult = container.generateManualReplyDraft(
                                    settings = latestSettingsForMatch,
                                    senderName = extracted.senderName,
                                    packageName = pkg,
                                    incomingMessage = upsert.combinedMessage.ifBlank { extracted.messageText },
                                    style = ManualReplyStyle.RAMAH,
                                    adminIntent = "",
                                    phoneNumber = phoneHint
                                )
                                when (val outcome = draftResult.outcome) {
                                    is ManualDraftOutcome.Success -> {
                                        if (draftResult.cleanedDraft.isNotBlank()) {
                                            val customerMsgForLog = upsert.combinedMessage.ifBlank { extracted.messageText }
                                            val saved = container.saveAutoDraftWithEvaluation(
                                                chatId = upsert.id,
                                                senderKey = manualKey,
                                                senderName = extracted.senderName,
                                                customerMessage = customerMsgForLog,
                                                draftText = draftResult.cleanedDraft,
                                                draftMeta = draftResult.meta,
                                                providerName = draftResult.providerName,
                                                modelId = draftResult.modelId,
                                                latencyMs = draftResult.latencyMs,
                                                usedBackup = draftResult.usedBackup
                                            )
                                            diag.record(
                                                DiagnosticStage.FILTER_SKIP,
                                                if (saved) {
                                                    "[MODE_MANUAL] Draf AI otomatis dibuat (${draftResult.meta})"
                                                } else {
                                                    "[MODE_MANUAL] Draf AI otomatis dilewati: draf sudah diedit admin"
                                                },
                                                packageName = pkg,
                                                sender = extracted.senderName
                                            )
                                        } else {
                                            diag.record(
                                                DiagnosticStage.ERROR,
                                                "[MODE_MANUAL] Draf AI otomatis kosong",
                                                packageName = pkg,
                                                sender = extracted.senderName
                                            )
                                        }
                                    }

                                    is ManualDraftOutcome.Failed -> {
                                        diag.record(
                                            DiagnosticStage.ERROR,
                                            "[MODE_MANUAL] Gagal buat draf AI otomatis: ${outcome.finalErrorSummary}",
                                            packageName = pkg,
                                            sender = extracted.senderName
                                        )
                                    }
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            diag.record(
                                DiagnosticStage.ERROR,
                                "[MODE_MANUAL] Error buat draf AI otomatis: ${t.message ?: t.javaClass.simpleName}",
                                packageName = pkg,
                                sender = extracted.senderName
                            )
                        }
                    }
                }
            }
            return
        }

        if (settings.ownerHandoffEnabled) {
            val handoffKey = OwnerHandoffManager.buildSenderKey(pkg, extracted.senderName)
            if (container.ownerHandoffManager.isPaused(handoffKey)) {
                val remMin = container.ownerHandoffManager.remainingMinutes(handoffKey)
                val reason = "Auto-reply dijeda (diserahkan ke owner, sisa $remMin mnt)"
                diag.record(
                    DiagnosticStage.FILTER_SKIP,
                    "[OWNER_PAUSE] $reason",
                    packageName = pkg,
                    sender = extracted.senderName
                )
                serviceScope.launch {
                    val followUpMatch = OwnerHandoffManager.findMatchingPhraseWithCategory(
                        messageText = extracted.messageText,
                        rawPhrases = settings.ownerHandoffPhrases
                    )
                    val upsert = container.importantChatRepository.recordOrMerge(
                        senderKey = handoffKey,
                        senderName = extracted.senderName,
                        packageName = pkg,
                        appLabel = MessageFilterEngine.appLabelFor(pkg),
                        category = followUpMatch?.category ?: ImportantCategory.CARI_ADMIN,
                        summary = followUpMatch?.let { "Pesan lanjutan · frasa: ${it.phrase}" } ?: "",
                        incomingMessage = extracted.messageText,
                        botReply = ""
                    )
                    container.mirrorImportantIncomingAndBackfill(
                        senderKey = handoffKey,
                        packageName = pkg,
                        senderName = extracted.senderName,
                        incomingText = extracted.messageText,
                        wasMerged = upsert.wasMerged,
                        sourceTimestampMs = extracted.messageTimestamp
                    )
                    OwnerAlertNotifier.notifyOwnerHandoff(
                        context = applicationContext,
                        senderKey = handoffKey,
                        senderName = extracted.senderName,
                        incomingMessage = extracted.messageText,
                        pauseMinutes = remMin.coerceAtLeast(1),
                        category = upsert.mergedCategory,
                        chatId = upsert.id,
                        isPaused = true,
                        messageCount = upsert.messageCount,
                        summary = upsert.summary
                    )
                    container.replyLogRepository.insert(
                        ReplyLogEntity(
                            packageName = pkg,
                            appLabel = MessageFilterEngine.appLabelFor(pkg),
                            senderName = extracted.senderName,
                            incomingMessage = extracted.messageText,
                            status = LogStatus.SKIPPED.name,
                            reason = reason,
                            providerName = settings.detectedProvider.shortName,
                            modelId = settings.selectedModel
                        )
                    )
                }
                return
            }

            val rawPhraseMatch = OwnerHandoffManager.findMatchingPhraseWithCategory(
                messageText = extracted.messageText,
                rawPhrases = settings.ownerHandoffPhrases
            )
            val hasServiceCode = settings.serviceTicketEnabled &&
                ServiceTicketRepository.extractServiceCodes(extracted.messageText).isNotEmpty()
            val phraseMatch = if (hasServiceCode && rawPhraseMatch?.category == ImportantCategory.CEK_STATUS) {
                null
            } else {
                rawPhraseMatch
            }
            if (phraseMatch != null) {
                val matchedPhrase = phraseMatch.phrase
                val matchedCategory = phraseMatch.category
                val pauseMinutes = settings.ownerHandoffPauseMinutes
                val fixedReply = settings.ownerHandoffReplyText
                container.ownerHandoffManager.pauseSender(handoffKey, pauseMinutes)

                // Batalkan balasan pengirim ini yang masih ada di antrean
                val queueKey = container.replyQueueScheduler.buildSenderKey(pkg, extracted.senderName)
                val cancelled = container.replyQueueScheduler.cancel(queueKey)
                if (cancelled != null && cancelled.logRowId > 0L) {
                    serviceScope.launch {
                        container.replyLogRepository.getById(cancelled.logRowId)?.let { existing ->
                            container.replyLogRepository.update(
                                existing.copy(
                                    status = LogStatus.SKIPPED.name,
                                    reason = "Dibatalkan karena pengirim diserahkan ke owner."
                                )
                            )
                        }
                    }
                }

                val sent = if (replyAction != null) {
                    container.sendRemoteInput(applicationContext, replyAction, fixedReply)
                } else {
                    false
                }

                if (sent) {
                    container.filterEngine.recordReplySent(pkg, extracted.senderName, fixedReply)
                    container.filterEngine.recordIncomingProcessed(
                        pkg,
                        extracted.senderName,
                        extracted.messageText,
                        extracted.messageTimestamp
                    )
                    diag.record(
                        DiagnosticStage.SENT,
                        "Serahkan ke owner [${matchedCategory.name}] (frasa: \"$matchedPhrase\", jeda $pauseMinutes mnt)",
                        packageName = pkg,
                        sender = extracted.senderName
                    )
                } else {
                    diag.record(
                        if (replyAction == null) DiagnosticStage.NO_ACTION else DiagnosticStage.ERROR,
                        "Serahkan ke owner: balasan tetap gagal dikirim (frasa: \"$matchedPhrase\")",
                        packageName = pkg,
                        sender = extracted.senderName
                    )
                }

                serviceScope.launch {
                    val upsert = container.importantChatRepository.recordOrMerge(
                        senderKey = handoffKey,
                        senderName = extracted.senderName,
                        packageName = pkg,
                        appLabel = MessageFilterEngine.appLabelFor(pkg),
                        category = matchedCategory,
                        summary = "Frasa pemicu: $matchedPhrase",
                        incomingMessage = extracted.messageText,
                        botReply = if (sent) fixedReply else ""
                    )
                    container.mirrorImportantIncomingAndBackfill(
                        senderKey = handoffKey,
                        packageName = pkg,
                        senderName = extracted.senderName,
                        incomingText = extracted.messageText,
                        wasMerged = upsert.wasMerged,
                        sourceTimestampMs = extracted.messageTimestamp
                    )
                    if (sent) {
                        container.importantChatRepository.recordMessage(
                            senderKey = handoffKey,
                            packageName = pkg,
                            senderName = extracted.senderName,
                            text = fixedReply,
                            origin = ChatMessageOrigin.FIXED,
                            isRead = true
                        )
                    }
                    OwnerAlertNotifier.notifyOwnerHandoff(
                        context = applicationContext,
                        senderKey = handoffKey,
                        senderName = extracted.senderName,
                        incomingMessage = extracted.messageText,
                        pauseMinutes = pauseMinutes,
                        category = upsert.mergedCategory,
                        chatId = upsert.id,
                        isPaused = true,
                        messageCount = upsert.messageCount,
                        summary = upsert.summary
                    )
                    if (!sent && fixedReply.isNotBlank()) {
                        val displayName = AllowedContactHelper.displayNameFor(
                            extracted.senderName,
                            settings.allowedContacts
                        )
                        OwnerAlertNotifier.notifySendFailed(
                            context = applicationContext,
                            senderKey = handoffKey,
                            displayName = displayName,
                            rawSenderName = extracted.senderName,
                            packageName = pkg,
                            replyText = fixedReply,
                            reason = if (replyAction == null) {
                                "Aksi balas cepat (RemoteInput) tidak tersedia."
                            } else {
                                "Gagal mengirim balasan melalui RemoteInput."
                            }
                        )
                    }
                    val safeLoggedReply = OwnerHandoffManager.stripAdminTagsOnly(fixedReply)
                    container.replyLogRepository.insert(
                        ReplyLogEntity(
                            packageName = pkg,
                            appLabel = MessageFilterEngine.appLabelFor(pkg),
                            senderName = extracted.senderName,
                            incomingMessage = extracted.messageText,
                            replyMessage = safeLoggedReply,
                            status = if (sent) LogStatus.SENT.name else LogStatus.FAILED.name,
                            reason = if (sent) {
                                "Serahkan ke owner (frasa: $matchedPhrase · jeda $pauseMinutes mnt)"
                            } else {
                                "Serahkan ke owner gagal kirim RemoteInput (frasa: $matchedPhrase)"
                            },
                            providerName = "Owner",
                            modelId = "handoff"
                        )
                    )
                }
                return
            }
        }

        if (replyAction == null) {
            diag.record(
                DiagnosticStage.NO_ACTION,
                "Tidak ada aksi balas RemoteInput pada notifikasi",
                packageName = pkg,
                sender = extracted.senderName
            )
            serviceScope.launch {
                container.replyLogRepository.insert(
                    ReplyLogEntity(
                        packageName = pkg,
                        appLabel = MessageFilterEngine.appLabelFor(pkg),
                        senderName = extracted.senderName,
                        incomingMessage = extracted.messageText,
                        status = LogStatus.FAILED.name,
                        reason = "Aksi balas cepat (RemoteInput) tidak tersedia pada notifikasi.",
                        providerName = settings.detectedProvider.shortName,
                        modelId = settings.selectedModel
                    )
                )
            }
            return
        }

        // Enqueue immediately FIRST — never gate notification queuing on FGS startup!
        val cooldownLeft = container.filterEngine.cooldownRemainingSeconds(
            pkg,
            extracted.senderName,
            settings.cooldownSeconds
        )
        val effectiveDelaySeconds = maxOf(settings.replyDelaySeconds, cooldownLeft)
        val enqueueResult = container.replyQueueScheduler.enqueue(
            packageName = pkg,
            senderName = extracted.senderName,
            appLabel = MessageFilterEngine.appLabelFor(pkg),
            messageText = extracted.messageText,
            delaySeconds = effectiveDelaySeconds,
            payload = replyAction,
            messageTimestamp = extracted.messageTimestamp,
            phoneNumber = phoneHint
        )

        when (enqueueResult) {
            is EnqueueResult.IgnoredDuplicate -> {
                diag.record(
                    DiagnosticStage.DEDUPED,
                    "${enqueueResult.reason} (RemoteInput disegarkan)",
                    packageName = pkg,
                    sender = extracted.senderName
                )
                return
            }

            is EnqueueResult.Scheduled -> {
                ReplyAlarmReceiver.schedule(
                    applicationContext, enqueueResult.senderKey, enqueueResult.scheduledAtMs
                )
                diag.record(
                    DiagnosticStage.QUEUED,
                    if (enqueueResult.wasReset) {
                        "Timer direset → ${enqueueResult.delaySeconds} dtk (${enqueueResult.messageCount} pesan)"
                    } else {
                        "Masuk antrean → kirim dalam ${enqueueResult.delaySeconds} dtk"
                    },
                    packageName = pkg,
                    sender = extracted.senderName
                )

                // Best-effort FGS start AFTER event is safely queued (never blocks/drops)
                if (settings.isEnabled && !AutoReplyForegroundService.isRunning.value) {
                    AutoReplyForegroundService.startSafely(applicationContext, diag)
                }

                serviceScope.launch {
                    val pendingReason = if (enqueueResult.wasReset) {
                        "Timer direset · menunggu ${enqueueResult.delaySeconds} dtk (${enqueueResult.messageCount} pesan)"
                    } else if (enqueueResult.delaySeconds > 0) {
                        "Menunggu ${enqueueResult.delaySeconds} dtk sebelum dikirim"
                    } else {
                        "Memproses balasan instan…"
                    }

                    if (enqueueResult.wasReset && enqueueResult.previousLogRowId > 0L) {
                        val existing = container.replyLogRepository.getById(enqueueResult.previousLogRowId)
                        if (existing != null) {
                            container.replyLogRepository.update(
                                existing.copy(
                                    incomingMessage = enqueueResult.mergedMessage,
                                    status = LogStatus.PENDING.name,
                                    reason = pendingReason,
                                    timestamp = System.currentTimeMillis()
                                )
                            )
                            return@launch
                        }
                    }

                    val rowId = container.replyLogRepository.insert(
                        ReplyLogEntity(
                            packageName = pkg,
                            appLabel = MessageFilterEngine.appLabelFor(pkg),
                            senderName = extracted.senderName,
                            incomingMessage = enqueueResult.mergedMessage,
                            status = LogStatus.PENDING.name,
                            reason = pendingReason,
                            providerName = settings.detectedProvider.shortName,
                            modelId = settings.selectedModel
                        )
                    )
                    container.replyQueueScheduler.attachLogRowId(enqueueResult.senderKey, rowId)
                }
            }
        }
    }

    private fun extractMessage(
        notification: Notification,
        packageName: String,
        filterEngine: MessageFilterEngine
    ): IncomingMessageCandidate? {
        val extras = notification.extras ?: return null

        val messagingStyle = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        }.getOrNull()

        if (messagingStyle != null && messagingStyle.messages.isNotEmpty()) {
            val latest = messagingStyle.messages.last()
            val rawText = latest.text?.toString()?.trim().orEmpty()
            val text = IncomingMessageClassifier.decorateMessageWithMime(
                rawText = rawText,
                mimeType = latest.dataMimeType,
                hasDataUri = latest.dataUri != null
            )
            val person = latest.person
            val selfUser = messagingStyle.user
            val selfName = selfUser.name?.toString()?.trim()
            val personName = person?.name?.toString()?.trim()
            val isSelf = person == null || (
                !personName.isNullOrBlank() &&
                !selfName.isNullOrBlank() &&
                personName.equals(selfName, ignoreCase = true)
            )

            val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val rawSender = personName?.takeIf { it.isNotBlank() } ?: rawTitle
            val sender = filterEngine.cleanSenderName(rawSender)
            val conversationTitle = messagingStyle.conversationTitle?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            val isGroupFlag = messagingStyle.isGroupConversation ||
                extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)

            if (text.isNotEmpty() && sender.isNotEmpty()) {
                return IncomingMessageCandidate(
                    packageName = packageName,
                    senderName = sender,
                    messageText = text,
                    isGroupConversation = isGroupFlag || filterEngine.looksLikeGroupTitle(rawSender, conversationTitle),
                    isSummaryNotification = false,
                    isSelfSent = isSelf,
                    messageTimestamp = latest.timestamp,
                    conversationTitle = conversationTitle.orEmpty().trim()
                )
            }
        }

        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val sender = filterEngine.cleanSenderName(rawTitle)
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        val directText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        val textLinesLast = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.lastOrNull()?.toString()?.trim()
        val text = bigText?.takeIf { it.isNotEmpty() }
            ?: directText?.takeIf { it.isNotEmpty() }
            ?: textLinesLast.orEmpty()
        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
        val isGroupExtra = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)

        if (sender.isEmpty() || text.isEmpty()) return null

        return IncomingMessageCandidate(
            packageName = packageName,
            senderName = sender,
            messageText = text,
            isGroupConversation = isGroupExtra || filterEngine.looksLikeGroupTitle(rawTitle, conversationTitle),
            isSummaryNotification = false,
            conversationTitle = conversationTitle.orEmpty().trim()
        )
    }

    private fun hasMessagingStyle(notification: Notification): Boolean {
        val style = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        }.getOrNull()
        return style != null
    }

    private fun extractConversationTitle(notification: Notification): String {
        val messagingStyle = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        }.getOrNull()
        val styleTitle = messagingStyle?.conversationTitle?.toString()?.trim().orEmpty()
        if (styleTitle.isNotEmpty()) return styleTitle
        return notification.extras
            ?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?.toString()
            ?.trim()
            .orEmpty()
    }

    private fun findReplyAction(notification: Notification): Notification.Action? {
        val actions = notification.actions
        if (!actions.isNullOrEmpty()) {
            actions.firstOrNull { action ->
                action.actionIntent != null && !action.remoteInputs.isNullOrEmpty()
            }?.let { return it }
        }

        val wearableExtender = Notification.WearableExtender(notification)
        return wearableExtender.actions.firstOrNull { action ->
            action.actionIntent != null && !action.remoteInputs.isNullOrEmpty()
        }
    }

    private fun extractPhoneHintFromNotification(notification: Notification): String? {
        val messagingStyle = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        }.getOrNull()
        val msgUri = messagingStyle?.messages?.lastOrNull()?.person?.uri
        ManualReplyHelper.extractPhoneNumberForWhatsApp(msgUri)?.let { return it }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val people = notification.extras?.getParcelableArrayList<android.app.Person>(
                Notification.EXTRA_PEOPLE_LIST
            )
            people?.forEach { person ->
                ManualReplyHelper.extractPhoneNumberForWhatsApp(person.uri)?.let { return it }
            }
        }
        return null
    }

    companion object {
        const val SYSTEM_NOTIFICATION_CODE = "SYSTEM_NOTIFICATION"

        private val SYSTEM_NOTIFICATION_CATEGORIES = setOf(
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_SYSTEM,
            Notification.CATEGORY_STATUS
        )

        fun isSystemNotification(
            notification: Notification,
            rawTitle: String,
            hasMessagingStyle: Boolean
        ): Boolean {
            val flags = notification.flags
            if ((flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
                (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
            ) {
                return true
            }
            val category = notification.category?.lowercase().orEmpty()
            if (category in SYSTEM_NOTIFICATION_CATEGORIES) {
                return true
            }
            if (!hasMessagingStyle && MessageFilterEngine.isSystemNotificationTitle(rawTitle)) {
                return true
            }
            return false
        }

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun isNotificationAccessGranted(context: Context): Boolean {
            val enabledListeners = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            val componentName = ComponentName(context, WhatsAppNotificationListenerService::class.java)
            return enabledListeners.contains(componentName.flattenToString()) ||
                enabledListeners.contains(componentName.flattenToShortString())
        }

        fun requestRebindService(
            context: Context,
            diagnostics: ListenerDiagnosticsTracker? = null
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val componentName = ComponentName(context, WhatsAppNotificationListenerService::class.java)
                val ok = runCatching {
                    if (!_isConnected.value) {
                        val pm = context.packageManager
                        pm.setComponentEnabledSetting(
                            componentName,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        )
                        pm.setComponentEnabledSetting(
                            componentName,
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                            PackageManager.DONT_KILL_APP
                        )
                    }
                    requestRebind(componentName)
                    true
                }.getOrDefault(false)
                diagnostics?.record(
                    DiagnosticStage.REBIND,
                    if (ok) "Permintaan rebind dikirim ke Android" else "Gagal mengirim permintaan rebind"
                )
            }
        }

        fun openNotificationAccessSettings(context: Context) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}

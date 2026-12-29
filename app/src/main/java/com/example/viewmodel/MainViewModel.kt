package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BalasAiApplication
import com.example.R
import com.example.data.AiProviderDetector
import com.example.data.AllowedContactHelper
import com.example.data.ContactMatchResult
import com.example.data.CustomRulesManager
import com.example.data.DraftEvaluationLogEntity
import com.example.data.DraftEvaluationStats
import com.example.data.ImportantChatEntity
import com.example.data.ImportantChatMessageEntity
import com.example.data.ImportantChatRepository
import com.example.data.ImportantChatThread
import com.example.data.ReplyLogEntity
import com.example.data.ServiceTicketConnectionTestResult
import com.example.data.ServiceTicketDecision
import com.example.data.ServiceTicketRepository
import com.example.model.AiModelOption
import com.example.model.AiProvider
import com.example.model.AllowedContact
import com.example.model.AppSettings
import com.example.model.ChatMessageOrigin
import com.example.model.CustomerStatus
import com.example.model.CustomReplyProfile
import com.example.model.DraftEvaluationSource
import com.example.model.DraftEvaluationStatus
import com.example.model.GitHubSourceCategory
import com.example.model.GitHubSourceDocument
import com.example.model.GitHubSourceManifest
import com.example.model.GitHubSyncUiState
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.model.LogStatus
import com.example.model.MessageKind
import com.example.model.ReplyActionType
import com.example.model.ReplyLength
import com.example.model.ReplyMode
import com.example.model.ReplyTemplateGroupValidationResult
import com.example.model.ReplyTemplateLocalState
import com.example.model.ReplyTemplatePushResult
import com.example.model.ReplyTemplateUiState
import com.example.model.ReplyTemplateValidationResult
import com.example.service.AutoReplyForegroundService
import com.example.service.BatteryOptimizationHelper
import com.example.service.DiagnosticCounters
import com.example.service.DiagnosticEvent
import com.example.service.DiagnosticStage
import com.example.service.AiEndpointConfig
import com.example.service.IncomingMessageClassifier
import com.example.service.ManualDraftOutcome
import com.example.service.ManualReplyHelper
import com.example.service.ManualReplyStyle
import com.example.service.MediaInspectionResult
import com.example.service.MessageFilterEngine
import com.example.service.OwnerAlertNotifier
import com.example.service.OwnerHandoffManager
import com.example.service.PendingQueueItem
import com.example.service.ReplyFailoverExecutor
import com.example.service.WhatsAppNotificationListenerService
import android.app.NotificationManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

data class TodayStats(
    val sentCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val pendingCount: Int = 0,
    val avgLatencyMs: Long = 0L
)

enum class LogFilter(val status: LogStatus?) {
    ALL(null),
    PENDING(LogStatus.PENDING),
    SENT(LogStatus.SENT),
    SKIPPED(LogStatus.SKIPPED),
    FAILED(LogStatus.FAILED)
}

enum class ChatListFilter {
    ALL,
    UNREAD,
    IMPORTANT
}

sealed interface SimulatorUiState {
    data object Idle : SimulatorUiState
    data class Loading(val providerName: String) : SimulatorUiState
    data class Success(val reply: String, val latencyMs: Long, val modelId: String) : SimulatorUiState
    data class Error(val message: String) : SimulatorUiState
}

data class ModelFetchUiState(
    val provider: AiProvider = AiProvider.UNKNOWN,
    val isLoading: Boolean = false,
    val models: List<AiModelOption> = emptyList(),
    val message: String? = null,
    val isError: Boolean = false
)

data class BackupKeyTestUiState(
    val isTesting: Boolean = false,
    val message: String? = null,
    val isSuccess: Boolean = false
)

data class ServiceTicketTestUiState(
    val isTesting: Boolean = false,
    val message: String? = null,
    val warningMessage: String? = null,
    val isSuccess: Boolean = false
)

data class ManualReplyUiState(
    val chat: ImportantChatEntity? = null,
    val recentMessages: List<ReplyLogEntity> = emptyList(),
    val isLoadingHistory: Boolean = false,
    val adminIntent: String = "",
    val selectedStyle: ManualReplyStyle = ManualReplyStyle.RAMAH,
    val draftText: String = "",
    val isGenerating: Boolean = false,
    val isSending: Boolean = false,
    val hasReplyAction: Boolean = false,
    val knownPhoneNumber: String? = null,
    val lastDraftMeta: String? = null,
    val lastDraftProvider: String = "",
    val lastDraftModelId: String = "",
    val lastDraftLatencyMs: Long = 0L,
    val usedBackup: Boolean = false,
    val errorMessage: String? = null,
    val warningMessage: String? = null,
    val selectedGreeting: com.example.model.DraftGreeting = com.example.model.PolishDraftDefaults.DEFAULT_GREETING,
    val selectedSalutation: com.example.model.DraftSalutation = com.example.model.PolishDraftDefaults.DEFAULT_SALUTATION,
    val polishSourceNote: String = "",
    val polishPreviewDraft: String? = null,
    val isPolishPanelVisible: Boolean = false,
    val polishErrorMessage: String? = null,
    val isDraftAdminEdited: Boolean = false,
    val activeDraftLogId: Long = 0L,
    val activeDraftStatus: DraftEvaluationStatus? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as BalasAiApplication).container
    private val prefsRepo = container.preferencesRepository
    private val logRepo = container.replyLogRepository
    private val importantChatRepo = container.importantChatRepository
    private val draftEvalRepo = container.draftEvaluationRepository
    private val aiClient = container.aiApiClient
    private val gitHubRepo = container.gitHubSourceRepository
    private val replyTemplateRepo = container.replyTemplateRepository

    val settings: StateFlow<AppSettings> = prefsRepo.settings
    val replyTemplateState: StateFlow<ReplyTemplateLocalState> = replyTemplateRepo.state
    val isKeystoreEncrypted: Boolean = prefsRepo.isKeystoreEncrypted

    val isServiceConnected: StateFlow<Boolean> = WhatsAppNotificationListenerService.isConnected
    val isForegroundServiceRunning: StateFlow<Boolean> = AutoReplyForegroundService.isRunning
    val activeQueue: StateFlow<List<PendingQueueItem>> = container.replyQueueScheduler.activeQueue
    val diagnosticEvents: StateFlow<List<DiagnosticEvent>> = container.diagnosticsTracker.events
    val diagnosticCounters: StateFlow<DiagnosticCounters> = container.diagnosticsTracker.counters
    val incomingRecordCount: StateFlow<Int> = container.incomingMessageRecorder.recordCount

    private val _isNotificationAccessGranted = MutableStateFlow(
        WhatsAppNotificationListenerService.isNotificationAccessGranted(application)
    )
    val isNotificationAccessGranted: StateFlow<Boolean> = _isNotificationAccessGranted.asStateFlow()

    private val _isIgnoringBatteryOptimizations = MutableStateFlow(
        BatteryOptimizationHelper.isIgnoringBatteryOptimizations(application)
    )
    val isIgnoringBatteryOptimizations: StateFlow<Boolean> = _isIgnoringBatteryOptimizations.asStateFlow()

    val allLogs: StateFlow<List<ReplyLogEntity>> = logRepo.allLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val todayStats: StateFlow<TodayStats> = combine(allLogs, activeQueue) { logs, queue ->
        computeTodayStats(logs, queue.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TodayStats())

    private val _logFilter = MutableStateFlow(LogFilter.ALL)
    val logFilter: StateFlow<LogFilter> = _logFilter.asStateFlow()

    private val _logSearchQuery = MutableStateFlow("")
    val logSearchQuery: StateFlow<String> = _logSearchQuery.asStateFlow()

    val filteredLogs: StateFlow<List<ReplyLogEntity>> = combine(
        allLogs,
        _logFilter,
        _logSearchQuery,
        settings
    ) { logs, filter, query, currentSettings ->
        val q = query.trim().lowercase()
        logs.filter { log ->
            val matchesFilter = filter.status == null || LogStatus.fromString(log.status) == filter.status
            val displayAlias = AllowedContactHelper.displayNameFor(log.senderName, currentSettings.allowedContacts)
            val matchesQuery = q.isEmpty() ||
                log.senderName.lowercase().contains(q) ||
                displayAlias.lowercase().contains(q) ||
                log.incomingMessage.lowercase().contains(q) ||
                log.replyMessage.lowercase().contains(q) ||
                log.reason.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allImportantChats: StateFlow<List<ImportantChatEntity>> = importantChatRepo.allChats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allImportantMessages: StateFlow<List<ImportantChatMessageEntity>> = importantChatRepo.allMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val importantChatThreads: StateFlow<List<ImportantChatThread>> = combine(
        allImportantChats,
        allImportantMessages
    ) { chats, messages ->
        ImportantChatRepository.buildThreads(chats, messages)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val unresolvedImportantCount: StateFlow<Int> = combine(
        allImportantChats,
        allImportantMessages
    ) { chats, messages ->
        countUnresolvedNonGroupImportant(chats, messages)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val pausedSenderKeys: StateFlow<Set<String>> = container.ownerHandoffManager.pausedKeysFlow

    private val _chatListFilter = MutableStateFlow(ChatListFilter.ALL)
    val chatListFilter: StateFlow<ChatListFilter> = _chatListFilter.asStateFlow()

    private val _chatCustomerStatusFilter = MutableStateFlow<CustomerStatus?>(null)
    val chatCustomerStatusFilter: StateFlow<CustomerStatus?> = _chatCustomerStatusFilter.asStateFlow()

    val unreadChatCount: StateFlow<Int> = importantChatThreads
        .map { threads -> countUnreadNonGroupChats(threads) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _importantStatusFilter = MutableStateFlow<ImportantChatStatus?>(null)
    val importantStatusFilter: StateFlow<ImportantChatStatus?> = _importantStatusFilter.asStateFlow()

    private val _importantCategoryFilter = MutableStateFlow<ImportantCategory?>(null)
    val importantCategoryFilter: StateFlow<ImportantCategory?> = _importantCategoryFilter.asStateFlow()

    private val _importantSearchQuery = MutableStateFlow("")
    val importantSearchQuery: StateFlow<String> = _importantSearchQuery.asStateFlow()

    val filteredImportantThreads: StateFlow<List<ImportantChatThread>> = combine(
        importantChatThreads,
        _chatListFilter,
        _chatCustomerStatusFilter,
        _importantSearchQuery,
        settings
    ) { threads, listFilter, customerStatusFilter, query, currentSettings ->
        filterThreadsForChatList(
            threads = threads,
            listFilter = listFilter,
            query = query,
            allowedContacts = currentSettings.allowedContacts,
            customerStatusFilter = customerStatusFilter
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeRoomSenderKey = MutableStateFlow<String?>(null)
    val activeRoomSenderKey: StateFlow<String?> = _activeRoomSenderKey.asStateFlow()

    val activeRoomThread: StateFlow<ImportantChatThread?> = combine(
        importantChatThreads,
        _activeRoomSenderKey
    ) { threads, senderKey ->
        senderKey?.let { key -> threads.firstOrNull { it.senderKey == key } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeRoomMessages: StateFlow<List<ImportantChatMessageEntity>> = combine(
        allImportantMessages,
        _activeRoomSenderKey
    ) { messages, senderKey ->
        if (senderKey == null) emptyList() else messages.filter { it.senderKey == senderKey }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredImportantChats: StateFlow<List<ImportantChatEntity>> = combine(
        allImportantChats,
        _importantStatusFilter,
        _importantCategoryFilter
    ) { chats, statusFilter, categoryFilter ->
        chats.filter { chat ->
            val matchesStatus = statusFilter == null ||
                ImportantChatStatus.fromString(chat.status) == statusFilter
            val matchesCategory = categoryFilter == null ||
                ImportantCategory.fromName(chat.category) == categoryFilter
            matchesStatus && matchesCategory
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _pendingOpenImportantChatId = MutableStateFlow<Long?>(null)
    val pendingOpenImportantChatId: StateFlow<Long?> = _pendingOpenImportantChatId.asStateFlow()

    private val _modelFetchState = MutableStateFlow(ModelFetchUiState())
    val modelFetchState: StateFlow<ModelFetchUiState> = _modelFetchState.asStateFlow()

    private val _backupModelFetchState = MutableStateFlow(ModelFetchUiState())
    val backupModelFetchState: StateFlow<ModelFetchUiState> = _backupModelFetchState.asStateFlow()

    private val _backupTestState = MutableStateFlow(BackupKeyTestUiState())
    val backupTestState: StateFlow<BackupKeyTestUiState> = _backupTestState.asStateFlow()

    private val _serviceTicketTestState = MutableStateFlow(ServiceTicketTestUiState())
    val serviceTicketTestState: StateFlow<ServiceTicketTestUiState> = _serviceTicketTestState.asStateFlow()

    private val _simulatorState = MutableStateFlow<SimulatorUiState>(SimulatorUiState.Idle)
    val simulatorState: StateFlow<SimulatorUiState> = _simulatorState.asStateFlow()

    private val _rulesError = MutableStateFlow<String?>(null)
    val rulesError: StateFlow<String?> = _rulesError.asStateFlow()

    private val _githubManifest = MutableStateFlow<GitHubSourceManifest?>(gitHubRepo.loadManifest())
    val githubManifest: StateFlow<GitHubSourceManifest?> = _githubManifest.asStateFlow()

    private val _githubDocuments = MutableStateFlow<List<GitHubSourceDocument>>(emptyList())
    val githubDocuments: StateFlow<List<GitHubSourceDocument>> = _githubDocuments.asStateFlow()

    private val _githubSyncState = MutableStateFlow(GitHubSyncUiState())
    val githubSyncState: StateFlow<GitHubSyncUiState> = _githubSyncState.asStateFlow()

    private val _replyTemplateUiState = MutableStateFlow(ReplyTemplateUiState())
    val replyTemplateUiState: StateFlow<ReplyTemplateUiState> = _replyTemplateUiState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    val draftEvaluationLogs: StateFlow<List<DraftEvaluationLogEntity>> = draftEvalRepo.allLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _draftEvaluationFilter = MutableStateFlow<DraftEvaluationStatus?>(null)
    val draftEvaluationFilter: StateFlow<DraftEvaluationStatus?> = _draftEvaluationFilter.asStateFlow()

    val draftEvaluationStats: StateFlow<DraftEvaluationStats> = draftEvaluationLogs
        .map { com.example.data.DraftEvaluationRepository.computeStats(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DraftEvaluationStats())

    val filteredDraftEvaluationLogs: StateFlow<List<DraftEvaluationLogEntity>> = combine(
        draftEvaluationLogs,
        _draftEvaluationFilter
    ) { logs, filter ->
        if (filter == null) logs
        else logs.filter { DraftEvaluationStatus.fromName(it.status) == filter }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _manualReplyState = MutableStateFlow(ManualReplyUiState())
    val manualReplyState: StateFlow<ManualReplyUiState> = _manualReplyState.asStateFlow()
    private var manualDraftJob: Job? = null
    private var saveDraftJob: Job? = null
    private var draftLocalRevision: Long = 0L

    private val _newChatPolishState = MutableStateFlow(ManualReplyUiState())
    val newChatPolishState: StateFlow<ManualReplyUiState> = _newChatPolishState.asStateFlow()
    private var newChatPolishJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val loadedManifest = _githubManifest.value
            if (loadedManifest != null) {
                _githubDocuments.value = gitHubRepo.loadDocuments(loadedManifest)
            }
        }
        viewModelScope.launch {
            allImportantChats.collect { chats ->
                val state = _manualReplyState.value
                val openChat = state.chat ?: return@collect
                if (openChat.id <= 0L || state.isGenerating || state.isSending || state.isDraftAdminEdited) {
                    return@collect
                }
                val updated = chats.firstOrNull { it.id == openChat.id } ?: return@collect
                if (!updated.draftIsAdminEdited &&
                    updated.draftText.isNotBlank() &&
                    (updated.draftText != state.draftText || updated.activeDraftLogId != state.activeDraftLogId)
                ) {
                    val evalStatus = if (updated.activeDraftLogId > 0L) {
                        withContext(Dispatchers.IO) {
                            draftEvalRepo.getById(updated.activeDraftLogId)?.let {
                                DraftEvaluationStatus.fromName(it.status)
                            }
                        }
                    } else {
                        null
                    }
                    _manualReplyState.update { current ->
                        if (current.chat?.id != updated.id ||
                            current.isDraftAdminEdited ||
                            current.isGenerating ||
                            current.isSending
                        ) {
                            current
                        } else {
                            current.copy(
                                chat = updated,
                                draftText = updated.draftText,
                                lastDraftMeta = updated.draftMeta.takeIf { it.isNotBlank() },
                                lastDraftProvider = updated.draftProvider,
                                lastDraftModelId = updated.draftModelId,
                                lastDraftLatencyMs = updated.draftLatencyMs,
                                usedBackup = updated.draftUsedBackup,
                                isDraftAdminEdited = false,
                                activeDraftLogId = updated.activeDraftLogId,
                                activeDraftStatus = evalStatus
                            )
                        }
                    }
                }
            }
        }
    }

    fun refreshSystemStatuses() {
        val app = getApplication<Application>()
        _isNotificationAccessGranted.value =
            WhatsAppNotificationListenerService.isNotificationAccessGranted(app)
        _isIgnoringBatteryOptimizations.value =
            BatteryOptimizationHelper.isIgnoringBatteryOptimizations(app)
    }

    fun onAppResumed() {
        refreshSystemStatuses()
        container.ownerHandoffManager.pausedSenderKeys()
        if (_isNotificationAccessGranted.value && !isServiceConnected.value) {
            WhatsAppNotificationListenerService.requestRebindService(
                getApplication(),
                container.diagnosticsTracker
            )
        }
        container.syncForegroundServiceState()
        syncContactStatusesFromTickets()
    }

    fun refreshNotificationAccessStatus() = refreshSystemStatuses()

    fun requestRebindListener() {
        WhatsAppNotificationListenerService.requestRebindService(
            getApplication(),
            container.diagnosticsTracker
        )
        refreshSystemStatuses()
        _toastMessage.value = "Permintaan rebind listener dikirim ke sistem."
    }

    fun clearDiagnosticLogs() {
        container.diagnosticsTracker.clear()
        _toastMessage.value = "Log diagnostik dibersihkan."
    }

    fun showInfoToast(message: String) {
        _toastMessage.value = message
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun clearRulesError() {
        _rulesError.value = null
    }

    fun setAutoReplyEnabled(enabled: Boolean) {
        if (enabled && !settings.value.isConfigured) {
            _toastMessage.value = "Lengkapi API Key dan model terlebih dahulu di Pengaturan."
            return
        }
        prefsRepo.setEnabled(enabled)
        if (!enabled) {
            viewModelScope.launch {
                val cancelled = container.replyQueueScheduler.cancelAll()
                cancelled.forEach { item ->
                    if (item.logRowId > 0L) {
                        logRepo.getById(item.logRowId)?.let { existing ->
                            logRepo.update(
                                existing.copy(
                                    status = LogStatus.SKIPPED.name,
                                    reason = "Dibatalkan karena auto-responder dinonaktifkan."
                                )
                            )
                        }
                    }
                }
            }
        }
        container.syncForegroundServiceState()
    }

    fun cancelPendingReply(senderKey: String) {
        viewModelScope.launch {
            container.cancelPendingReply(senderKey)
            _toastMessage.value = "Balasan tertunda dibatalkan."
        }
    }

    fun saveApiKeyAndModel(rawKey: String, modelId: String) {
        val detected = AiProviderDetector.detectProvider(rawKey)
        if (rawKey.trim().isNotEmpty() && detected == AiProvider.UNKNOWN) {
            _toastMessage.value = "Prefix API Key belum dikenali. Periksa kembali format kunci Anda."
            return
        }
        if (rawKey.trim().isEmpty()) {
            prefsRepo.clearApiKey()
            container.syncForegroundServiceState()
            _modelFetchState.value = ModelFetchUiState()
            _toastMessage.value = "API Key berhasil dihapus."
            return
        }
        val cleanModel = modelId.trim().ifBlank { detected.defaultFastModel }
        if (!AiProviderDetector.isValidModelId(cleanModel)) {
            _toastMessage.value = "Format ID model tidak valid."
            return
        }
        prefsRepo.saveApiConfig(rawKey, cleanModel)
        _toastMessage.value = "Tersimpan (${detected.displayName} · $cleanModel)"
    }

    fun clearApiKey() {
        prefsRepo.clearApiKey()
        container.syncForegroundServiceState()
        _modelFetchState.value = ModelFetchUiState()
        _toastMessage.value = "API Key berhasil dihapus."
    }

    fun fetchModels(rawKey: String) {
        val provider = AiProviderDetector.detectProvider(rawKey)
        if (provider == AiProvider.UNKNOWN) {
            _modelFetchState.value = ModelFetchUiState(
                provider = provider,
                isLoading = false,
                models = emptyList(),
                message = "Masukkan API Key dengan prefix valid (AIza…, AQ.…, sk-…, gsk_…, xai-…, sk-ant-…).",
                isError = true
            )
            return
        }

        viewModelScope.launch {
            _modelFetchState.value = ModelFetchUiState(provider = provider, isLoading = true)
            val result = aiClient.fetchAvailableModels(rawKey, provider)
            result.onSuccess { list ->
                _modelFetchState.value = ModelFetchUiState(
                    provider = provider,
                    isLoading = false,
                    models = list,
                    message = "${list.size} model tersedia dari ${provider.displayName}",
                    isError = false
                )
            }.onFailure { err ->
                _modelFetchState.value = ModelFetchUiState(
                    provider = provider,
                    isLoading = false,
                    models = AiProviderDetector.defaultModelsFor(provider),
                    message = err.message ?: "Gagal mengambil daftar model. Menampilkan default cepat.",
                    isError = true
                )
            }
        }
    }

    fun saveBackupApiKeyAndModel(rawKey: String, modelId: String) {
        val trimmedKey = rawKey.trim()
        val detected = AiProviderDetector.detectProvider(trimmedKey)
        if (trimmedKey.isEmpty()) {
            clearBackupApiKey()
            return
        }
        if (detected == AiProvider.UNKNOWN) {
            _toastMessage.value = "Prefix API key cadangan belum dikenali."
            return
        }
        val cleanModel = modelId.trim().ifBlank { detected.defaultFastModel }
        if (!AiProviderDetector.isValidModelId(cleanModel)) {
            _toastMessage.value = "Format ID model cadangan tidak valid."
            return
        }
        prefsRepo.saveBackupApiConfig(trimmedKey, cleanModel)
        _backupTestState.value = BackupKeyTestUiState()
        _toastMessage.value = "Key cadangan tersimpan (${detected.displayName} · $cleanModel)"
    }

    fun clearBackupApiKey() {
        prefsRepo.clearBackupApiKey()
        _backupModelFetchState.value = ModelFetchUiState()
        _backupTestState.value = BackupKeyTestUiState()
        _toastMessage.value = "API key cadangan berhasil dihapus."
    }

    fun fetchBackupModels(rawKey: String) {
        val provider = AiProviderDetector.detectProvider(rawKey)
        if (provider == AiProvider.UNKNOWN) {
            _backupModelFetchState.value = ModelFetchUiState(
                provider = provider,
                isLoading = false,
                models = emptyList(),
                message = "Masukkan API key cadangan dengan prefix valid (AIza…, AQ.…, sk-…, gsk_…, xai-…, sk-ant-…).",
                isError = true
            )
            return
        }

        viewModelScope.launch {
            _backupModelFetchState.value = ModelFetchUiState(provider = provider, isLoading = true)
            val result = aiClient.fetchAvailableModels(rawKey, provider)
            result.onSuccess { list ->
                _backupModelFetchState.value = ModelFetchUiState(
                    provider = provider,
                    isLoading = false,
                    models = list,
                    message = "${list.size} model tersedia dari ${provider.displayName}",
                    isError = false
                )
            }.onFailure { err ->
                val safeMsg = ReplyFailoverExecutor.sanitizeErrorSummary(err.message, listOf(rawKey))
                _backupModelFetchState.value = ModelFetchUiState(
                    provider = provider,
                    isLoading = false,
                    models = AiProviderDetector.defaultModelsFor(provider),
                    message = safeMsg,
                    isError = true
                )
            }
        }
    }

    fun testBackupApiKey(rawKey: String, modelId: String) {
        val effectiveKey = rawKey.trim()
        val provider = AiProviderDetector.detectProvider(effectiveKey)
        val cleanModel = modelId.trim().ifBlank { provider.defaultFastModel }
        if (effectiveKey.isEmpty() || provider == AiProvider.UNKNOWN) {
            _backupTestState.value = BackupKeyTestUiState(
                isTesting = false,
                message = "Masukkan API key cadangan yang valid terlebih dahulu.",
                isSuccess = false
            )
            return
        }
        if (!AiProviderDetector.isValidModelId(cleanModel)) {
            _backupTestState.value = BackupKeyTestUiState(
                isTesting = false,
                message = "Format ID model cadangan tidak valid.",
                isSuccess = false
            )
            return
        }

        viewModelScope.launch {
            _backupTestState.value = BackupKeyTestUiState(isTesting = true)
            val result = aiClient.generateReply(
                rawApiKey = effectiveKey,
                provider = provider,
                modelId = cleanModel,
                systemPrompt = "Balas singkat saja.",
                senderName = "Tes",
                incomingMessage = "Tes koneksi singkat. Balas dengan kata: OK",
                replyLength = ReplyLength.SHORT,
                systemPromptAlreadyComposed = true
            )
            result.onSuccess { res ->
                _backupTestState.value = BackupKeyTestUiState(
                    isTesting = false,
                    message = "Berhasil terhubung ke ${res.provider.displayName} (${res.modelId}, ${res.latencyMs} ms).",
                    isSuccess = true
                )
            }.onFailure { err ->
                val safeMsg = ReplyFailoverExecutor.sanitizeErrorSummary(err.message, listOf(effectiveKey))
                _backupTestState.value = BackupKeyTestUiState(
                    isTesting = false,
                    message = "Tes gagal: $safeMsg",
                    isSuccess = false
                )
            }
        }
    }

    fun setSystemPrompt(prompt: String) {
        savePresetPrompt(prefsRepo.settings.value.activePresetId, prompt)
    }

    fun savePresetPrompt(presetId: String, prompt: String): Boolean {
        val saved = prefsRepo.savePresetPrompt(presetId, prompt)
        if (saved) {
            _toastMessage.value = getApplication<Application>().getString(R.string.settings_prompt_saved)
        }
        return saved
    }

    fun resetPresetToDefault(presetId: String): Boolean {
        val reset = prefsRepo.resetPresetToDefault(presetId)
        if (reset) {
            _toastMessage.value = getApplication<Application>().getString(R.string.preset_reset_done_toast)
        }
        return reset
    }

    fun createCustomPreset(name: String, prompt: String): com.example.model.PromptPreset? {
        val created = prefsRepo.createCustomPreset(name, prompt)
        if (created != null) {
            _toastMessage.value = getApplication<Application>().getString(R.string.preset_created_toast, created.title)
        }
        return created
    }

    fun renameCustomPreset(presetId: String, newName: String): Boolean {
        val renamed = prefsRepo.renameCustomPreset(presetId, newName)
        if (renamed) {
            _toastMessage.value = getApplication<Application>().getString(R.string.preset_renamed_toast)
        }
        return renamed
    }

    fun duplicatePreset(presetId: String): com.example.model.PromptPreset? {
        val copy = prefsRepo.duplicatePreset(presetId)
        if (copy != null) {
            _toastMessage.value = getApplication<Application>().getString(R.string.preset_duplicated_toast, copy.title)
        }
        return copy
    }

    fun deleteCustomPreset(presetId: String): Boolean {
        val deleted = prefsRepo.deleteCustomPreset(presetId)
        if (deleted) {
            _toastMessage.value = getApplication<Application>().getString(R.string.preset_deleted_toast)
        }
        return deleted
    }

    fun setPresetEnabled(enabled: Boolean) {
        prefsRepo.setPresetEnabled(enabled)
    }

    fun setCustomRulesText(rules: String) {
        prefsRepo.setCustomRulesText(rules)
        _toastMessage.value = "Aturan teks kustom disimpan."
    }

    fun setCustomRulesTextEnabled(enabled: Boolean) {
        prefsRepo.setCustomRulesTextEnabled(enabled)
    }

    fun importCustomRulesFile(uri: Uri) {
        viewModelScope.launch {
            _rulesError.value = null
            val result = withContext(Dispatchers.IO) {
                CustomRulesManager.importFromUri(getApplication(), uri)
            }
            result.onSuccess { parsed ->
                prefsRepo.saveCustomRulesFile(parsed.fileName, parsed.content)
                val truncNote = if (parsed.wasTruncated) " (dipotong otomatis ke ${CustomRulesManager.MAX_CHARS_IN_PROMPT} karakter)" else ""
                _toastMessage.value = "Berhasil impor ${parsed.fileName} (${parsed.wordCount} kata)$truncNote"
            }.onFailure { err ->
                _rulesError.value = err.message ?: "Gagal mengimpor file aturan."
            }
        }
    }

    fun setCustomRulesFileEnabled(enabled: Boolean) {
        prefsRepo.setCustomRulesFileEnabled(enabled)
    }

    fun clearCustomRulesFile() {
        prefsRepo.clearCustomRulesFile()
        _rulesError.value = null
        _toastMessage.value = "File aturan kustom dihapus."
    }

    fun setGitHubSourceEnabled(enabled: Boolean) {
        prefsRepo.setGitHubSourceEnabled(enabled)
    }

    fun setGitHubAutoIncludeNewFiles(enabled: Boolean) {
        prefsRepo.setGitHubAutoIncludeNewFiles(enabled)
    }

    fun saveGitHubConfig(repoUrl: String, branch: String, token: String) {
        prefsRepo.saveGitHubConfig(repoUrl, branch, token)
    }

    fun dismissGitHubMessages() {
        _githubSyncState.value = _githubSyncState.value.copy(
            errorMessage = null,
            warningMessage = null,
            infoMessage = null
        )
    }

    fun syncGitHubSource(repoUrl: String, branch: String, token: String) {
        val cleanUrl = repoUrl.trim()
        val cleanBranch = branch.trim()
        val cleanToken = token.trim()
        prefsRepo.saveGitHubConfig(cleanUrl, cleanBranch, cleanToken)

        val currentSettings = settings.value
        val previousManifest = _githubManifest.value

        viewModelScope.launch {
            _githubSyncState.value = GitHubSyncUiState(isSyncing = true)
            val result = gitHubRepo.sync(
                rawRepoUrl = cleanUrl,
                rawBranch = cleanBranch,
                rawToken = cleanToken,
                previousManifest = previousManifest,
                previousSelectedPaths = currentSettings.githubSelectedPaths,
                hasSyncedOnce = currentSettings.githubHasSyncedOnce && previousManifest != null,
                autoIncludeNewFiles = currentSettings.githubAutoIncludeNewFiles
            )
            result.onSuccess { syncRes ->
                _githubManifest.value = syncRes.manifest
                _githubDocuments.value = withContext(Dispatchers.IO) {
                    gitHubRepo.loadDocuments(syncRes.manifest)
                }
                prefsRepo.saveGitHubSyncState(syncRes.mergedSelectedPaths, hasSyncedOnce = true)
                val warningText = syncRes.manifest.truncatedWarnings
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString("\n")
                val info = "Sinkron selesai: ${syncRes.manifest.rulesCount} rules, ${syncRes.manifest.skillsCount} skills, ${syncRes.manifest.knowledgeCount} knowledge."
                val templateSync = replyTemplateRepo.syncFromGitHub(cleanUrl, cleanBranch, cleanToken)
                val templateNote = templateSync.getOrNull()?.let { outcome ->
                    when {
                        outcome.preservedLocalUnsent && outcome.remoteChangedWhileDirty -> {
                            _replyTemplateUiState.value = ReplyTemplateUiState(warningMessage = outcome.infoMessage)
                            " ${outcome.infoMessage}"
                        }
                        outcome.preservedLocalUnsent -> {
                            _replyTemplateUiState.value = ReplyTemplateUiState(infoMessage = outcome.infoMessage)
                            " ${outcome.infoMessage}"
                        }
                        outcome.remoteFileExists -> {
                            _replyTemplateUiState.value = ReplyTemplateUiState(infoMessage = outcome.infoMessage)
                            " Templat: ${outcome.state.templates.size}."
                        }
                        else -> ""
                    }
                }.orEmpty()
                _githubSyncState.value = GitHubSyncUiState(
                    isSyncing = false,
                    warningMessage = warningText,
                    infoMessage = info + templateNote
                )
                _toastMessage.value = info + templateNote
            }.onFailure { err ->
                val safeMsg = err.message ?: "Gagal menyinkronkan repositori GitHub."
                _githubSyncState.value = GitHubSyncUiState(
                    isSyncing = false,
                    errorMessage = safeMsg
                )
            }
        }
    }

    fun toggleGitHubFileSelection(path: String, selected: Boolean) {
        val updated = settings.value.githubSelectedPaths.toMutableSet()
        if (selected) updated.add(path) else updated.remove(path)
        prefsRepo.setGitHubSelectedPaths(updated)
    }

    fun selectAllGitHubCategory(category: GitHubSourceCategory, selected: Boolean) {
        val manifest = _githubManifest.value ?: return
        val categoryPaths = manifest.filesFor(category).map { it.path }.toSet()
        val updated = settings.value.githubSelectedPaths.toMutableSet()
        if (selected) updated.addAll(categoryPaths) else updated.removeAll(categoryPaths)
        prefsRepo.setGitHubSelectedPaths(updated)
    }

    fun clearGitHubLocalData() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                gitHubRepo.clearLocalData()
            }
            _githubManifest.value = null
            _githubDocuments.value = emptyList()
            prefsRepo.clearGitHubLocalState()
            _githubSyncState.value = GitHubSyncUiState(
                infoMessage = "Data lokal GitHub berhasil dihapus."
            )
            _toastMessage.value = "Data lokal GitHub berhasil dihapus."
        }
    }

    fun addReplyTemplate(
        id: String,
        title: String,
        reply: String,
        enabled: Boolean,
        groupId: String? = null
    ): ReplyTemplateValidationResult {
        val result = replyTemplateRepo.addTemplate(id, title, reply, enabled, groupId)
        if (result.isValid) {
            _toastMessage.value = "Templat disimpan lokal (belum dikirim)."
        }
        return result
    }

    fun updateReplyTemplate(
        originalId: String,
        newId: String,
        title: String,
        reply: String,
        enabled: Boolean,
        groupId: String? = null
    ): ReplyTemplateValidationResult {
        val result = replyTemplateRepo.updateTemplate(originalId, newId, title, reply, enabled, groupId)
        if (result.isValid) {
            _toastMessage.value = "Templat disimpan lokal (belum dikirim)."
        }
        return result
    }

    fun duplicateReplyTemplate(id: String) {
        val duplicated = replyTemplateRepo.duplicateTemplate(id)
        if (duplicated != null) {
            _toastMessage.value = "Templat diduplikasi lokal (belum dikirim)."
        }
    }

    fun moveReplyTemplatesToGroup(templateIds: Set<String>, targetGroupId: String?) {
        val moved = replyTemplateRepo.moveTemplatesToGroup(templateIds, targetGroupId)
        if (moved > 0) {
            val targetName = if (targetGroupId.isNullOrBlank()) {
                "Tanpa grup"
            } else {
                replyTemplateRepo.state.value.groups.firstOrNull { it.id == targetGroupId }?.name ?: "Tanpa grup"
            }
            _toastMessage.value = "$moved templat dipindahkan ke $targetName (belum dikirim)."
        }
    }

    fun addReplyTemplateGroup(name: String): ReplyTemplateGroupValidationResult {
        val (validation, _) = replyTemplateRepo.addGroup(name)
        if (validation.isValid) {
            _toastMessage.value = "Grup disimpan lokal (belum dikirim)."
        }
        return validation
    }

    fun renameReplyTemplateGroup(groupId: String, newName: String): ReplyTemplateGroupValidationResult {
        val validation = replyTemplateRepo.renameGroup(groupId, newName)
        if (validation.isValid) {
            _toastMessage.value = "Grup disimpan lokal (belum dikirim)."
        }
        return validation
    }

    fun moveReplyTemplateGroup(groupId: String, moveUp: Boolean) {
        replyTemplateRepo.moveGroup(groupId, moveUp)
    }

    fun deleteReplyTemplateGroup(groupId: String) {
        replyTemplateRepo.deleteGroup(groupId)
        _toastMessage.value = "Grup dihapus. Templat dipindahkan ke Tanpa grup."
    }

    fun toggleReplyTemplateEnabled(id: String, enabled: Boolean) {
        replyTemplateRepo.toggleEnabled(id, enabled)
    }

    fun deleteReplyTemplate(id: String) {
        replyTemplateRepo.deleteTemplate(id)
        _toastMessage.value = "Templat dihapus lokal (belum dikirim)."
    }

    fun syncReplyTemplatesFromGitHub() {
        val currentSettings = settings.value
        viewModelScope.launch {
            _replyTemplateUiState.value = ReplyTemplateUiState(isSyncing = true)
            val result = replyTemplateRepo.syncFromGitHub(
                rawRepoUrl = currentSettings.githubRepoUrl,
                rawBranch = currentSettings.githubBranch,
                rawToken = currentSettings.githubToken
            )
            result.onSuccess { outcome ->
                _replyTemplateUiState.value = if (outcome.preservedLocalUnsent && outcome.remoteChangedWhileDirty) {
                    ReplyTemplateUiState(warningMessage = outcome.infoMessage)
                } else {
                    ReplyTemplateUiState(infoMessage = outcome.infoMessage)
                }
                _toastMessage.value = outcome.infoMessage
            }.onFailure { err ->
                val msg = err.message ?: "Gagal menyinkronkan templat dari GitHub."
                _replyTemplateUiState.value = ReplyTemplateUiState(errorMessage = msg)
            }
        }
    }

    fun pushReplyTemplatesToGitHub(forceOverwrite: Boolean = false) {
        val currentSettings = settings.value
        viewModelScope.launch {
            _replyTemplateUiState.value = ReplyTemplateUiState(isPushing = true)
            when (val result = replyTemplateRepo.pushToGitHub(
                rawRepoUrl = currentSettings.githubRepoUrl,
                rawBranch = currentSettings.githubBranch,
                rawToken = currentSettings.githubToken,
                forceOverwrite = forceOverwrite
            )) {
                is ReplyTemplatePushResult.Success -> {
                    val msg = if (result.createdNewFile) {
                        "File templates/balasan.json dibuat di GitHub (${result.updatedState.templates.size} templat)."
                    } else {
                        "Templat berhasil dikirim ke GitHub (${result.updatedState.templates.size} templat)."
                    }
                    _replyTemplateUiState.value = ReplyTemplateUiState(infoMessage = msg)
                    _toastMessage.value = msg
                }
                is ReplyTemplatePushResult.Conflict -> {
                    _replyTemplateUiState.value = ReplyTemplateUiState(
                        conflict = result.conflict
                    )
                }
                is ReplyTemplatePushResult.Failure -> {
                    _replyTemplateUiState.value = ReplyTemplateUiState(
                        errorMessage = result.message
                    )
                }
            }
        }
    }

    fun useGitHubTemplatesVersion() {
        val conflict = _replyTemplateUiState.value.conflict ?: return
        val currentSettings = settings.value
        replyTemplateRepo.applyRemoteVersion(
            remoteTemplates = conflict.remoteTemplates,
            remoteSha = conflict.remoteSha,
            repoUrl = currentSettings.githubRepoUrl,
            branch = currentSettings.githubBranch,
            remoteGroups = conflict.remoteGroups
        )
        val groupSuffix = if (conflict.remoteGroups.isNotEmpty()) ", ${conflict.remoteGroups.size} grup" else ""
        val msg = if (conflict.remoteDeleted) {
            "Mengikuti versi GitHub: file tidak ada, daftar lokal dikosongkan."
        } else {
            "Versi GitHub dipakai (${conflict.remoteTemplates.size} templat$groupSuffix)."
        }
        _replyTemplateUiState.value = ReplyTemplateUiState(infoMessage = msg)
        _toastMessage.value = msg
    }

    fun dismissReplyTemplateConflict() {
        _replyTemplateUiState.value = _replyTemplateUiState.value.copy(conflict = null)
    }

    fun dismissReplyTemplateMessages() {
        _replyTemplateUiState.value = _replyTemplateUiState.value.copy(
            errorMessage = null,
            warningMessage = null,
            infoMessage = null
        )
    }

    fun setWaPersonalEnabled(enabled: Boolean) = prefsRepo.setWaPersonalEnabled(enabled)
    fun setWaBusinessEnabled(enabled: Boolean) = prefsRepo.setWaBusinessEnabled(enabled)
    fun setIgnoreGroups(enabled: Boolean) = prefsRepo.setIgnoreGroups(enabled)
    fun setAntiLoopEnabled(enabled: Boolean) = prefsRepo.setAntiLoopEnabled(enabled)
    fun setReplyDelaySeconds(seconds: Int) = prefsRepo.setReplyDelaySeconds(seconds)
    fun setCooldownSeconds(seconds: Int) = prefsRepo.setCooldownSeconds(seconds)
    fun setReplyLength(length: ReplyLength) = prefsRepo.setReplyLength(length)
    fun setExcludedContacts(raw: String) = prefsRepo.setExcludedContacts(raw)

    fun setOnlyAllowedEnabled(enabled: Boolean) {
        prefsRepo.setOnlyAllowedEnabled(enabled)
    }

    fun addAllowedContact(identifier: String, alias: String = ""): Boolean {
        val added = prefsRepo.addAllowedContact(identifier, alias)
        if (added) {
            _toastMessage.value = getApplication<Application>().getString(R.string.allowed_added_toast)
        }
        return added
    }

    fun updateAllowedContact(oldIdentifier: String, newIdentifier: String, newAlias: String): Boolean {
        val updated = prefsRepo.updateAllowedContact(oldIdentifier, newIdentifier, newAlias)
        if (updated) {
            _toastMessage.value = getApplication<Application>().getString(R.string.allowed_updated_toast)
        }
        return updated
    }

    fun removeAllowedContact(identifier: String) {
        prefsRepo.removeAllowedContact(identifier)
        _toastMessage.value = getApplication<Application>().getString(R.string.allowed_removed_toast)
    }

    fun saveContact(contact: AllowedContact, editingExistingKey: String? = null): Result<AllowedContact> {
        // Saat admin menyimpan pilihan status secara manual, simpan signature tiket saat ini
        // agar sinkronisasi otomatis tidak menimpa pilihan admin sampai status tiket berubah lagi.
        val currentTicketSignature = currentTicketSignatureForPhone(contact.effectiveWaNumber)
        val contactWithSig = if (currentTicketSignature.isNotBlank()) {
            contact.copy(lastSyncedTicketSignature = currentTicketSignature)
        } else {
            contact
        }
        val result = prefsRepo.saveContact(contactWithSig, editingExistingKey)
        result.onSuccess {
            _toastMessage.value = getApplication<Application>().getString(
                if (editingExistingKey.isNullOrBlank()) R.string.contacts_saved_toast
                else R.string.contacts_updated_toast
            )
        }
        return result
    }

    fun updateContactCustomerStatus(contactKey: String, newStatus: CustomerStatus) {
        val target = settings.value.allowedContacts.firstOrNull {
            (it.id.isNotBlank() && it.id == contactKey) ||
                it.effectiveKey == contactKey ||
                AllowedContactHelper.normalizeIdentifier(it.identifier) ==
                AllowedContactHelper.normalizeIdentifier(contactKey)
        } ?: return
        val currentTicketSignature = currentTicketSignatureForPhone(target.effectiveWaNumber)
            .takeIf { it.isNotBlank() }
        if (prefsRepo.updateContactCustomerStatus(contactKey, newStatus, currentTicketSignature)) {
            _toastMessage.value = getApplication<Application>().getString(
                R.string.contacts_customer_status_updated_toast,
                newStatus.label
            )
        }
    }

    fun syncContactStatusesFromTickets() {
        val current = settings.value
        if (!current.serviceTicketEnabled || current.allowedContacts.isEmpty()) return
        viewModelScope.launch {
            val snapshot = container.serviceTicketRepository.refreshSnapshotIfEnabled(
                enabled = current.serviceTicketEnabled,
                rawBaseUrl = current.serviceTicketBaseUrl
            ) ?: return@launch
            val matches = container.serviceTicketRepository.matchContactStatuses(
                contacts = settings.value.allowedContacts,
                snapshot = snapshot
            )
            if (matches.isNotEmpty()) {
                prefsRepo.applyTicketStatusSync(matches)
            }
        }
    }

    private fun currentTicketSignatureForPhone(rawPhone: String): String {
        val normPhone = AllowedContactHelper.normalizePhoneOnly(rawPhone)
        if (normPhone.isEmpty()) return ""
        val snapshot = container.serviceTicketRepository.getCachedSnapshotIfFreshEnough() ?: return ""
        val tickets = snapshot.ticketsByPhone[normPhone].orEmpty()
        if (tickets.isEmpty()) return ""
        return ServiceTicketRepository.deriveCustomerStatusForTickets(tickets).second
    }

    fun removeContactByKey(contactKey: String) {
        prefsRepo.removeContactByKey(contactKey)
        _toastMessage.value = getApplication<Application>().getString(R.string.contacts_deleted_toast)
    }

    fun exportContactsBackup(context: Context) {
        val app = getApplication<Application>()
        if (settings.value.allowedContacts.isEmpty()) {
            _toastMessage.value = app.getString(R.string.contacts_export_empty_toast)
            return
        }
        viewModelScope.launch {
            runCatching {
                val json = prefsRepo.exportContactsBackupJson()
                val exportDir = File(app.cacheDir, "exports").apply { mkdirs() }
                val file = File(exportDir, "kontak_balasai_backup_${System.currentTimeMillis()}.json")
                file.writeText(json, Charsets.UTF_8)
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TITLE, file.name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(
                    shareIntent,
                    app.getString(R.string.contacts_export_share_title)
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }.onFailure { err ->
                _toastMessage.value = app.getString(
                    R.string.contacts_export_failed_toast,
                    err.message ?: err.javaClass.simpleName
                )
            }
        }
    }

    fun importContactsBackupUri(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: throw IllegalStateException("Tidak dapat membaca file.")
                }
                prefsRepo.importContactsBackupJson(raw).getOrThrow()
            }.onSuccess { (merge, skipped) ->
                _toastMessage.value = if (skipped > 0) {
                    app.getString(
                        R.string.contacts_import_success_skipped_toast,
                        merge.addedCount,
                        merge.updatedCount,
                        skipped
                    )
                } else {
                    app.getString(
                        R.string.contacts_import_success_toast,
                        merge.addedCount,
                        merge.updatedCount
                    )
                }
                syncContactStatusesFromTickets()
            }.onFailure { err ->
                _toastMessage.value = app.getString(
                    R.string.contacts_import_failed_toast,
                    err.message ?: err.javaClass.simpleName
                )
            }
        }
    }

    fun setRecordIncomingEnabled(enabled: Boolean) {
        prefsRepo.setRecordIncomingEnabled(enabled)
        if (enabled) {
            container.incomingMessageRecorder.refreshCount()
        }
    }

    fun clearIncomingRecords() {
        viewModelScope.launch {
            container.incomingMessageRecorder.clearAll()
            _toastMessage.value = getApplication<Application>().getString(R.string.recorder_cleared_toast)
        }
    }

    fun exportIncomingRecords(context: Context, maskData: Boolean) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val result = container.incomingMessageRecorder.exportToShareFile(maskData = maskData)
            result.onSuccess { file ->
                runCatching {
                    val uri = FileProvider.getUriForFile(
                        app,
                        "${app.packageName}.fileprovider",
                        file
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_TITLE, file.name)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(
                        shareIntent,
                        app.getString(R.string.recorder_share_title)
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(chooser)
                }.onFailure { err ->
                    _toastMessage.value = app.getString(
                        R.string.recorder_export_failed_toast,
                        err.message ?: err.javaClass.simpleName
                    )
                }
            }.onFailure { err ->
                _toastMessage.value = if (err is IllegalStateException) {
                    app.getString(R.string.recorder_exported_empty)
                } else {
                    app.getString(
                        R.string.recorder_export_failed_toast,
                        err.message ?: err.javaClass.simpleName
                    )
                }
            }
        }
    }

    fun setReplyMode(mode: ReplyMode) {
        val current = settings.value.replyMode
        if (current == mode) return
        prefsRepo.setReplyMode(mode)
        val activeLabel = settings.value.activeModeDisplayLabel
        viewModelScope.launch {
            val cancelledCount = container.cancelAllPendingReplies(
                "Dibatalkan karena beralih ke mode $activeLabel."
            )
            container.diagnosticsTracker.record(
                DiagnosticStage.FGS,
                "Mode Balasan diubah ke $activeLabel ($cancelledCount antrean dibatalkan)"
            )
            _toastMessage.value = if (cancelledCount > 0) {
                "Mode $activeLabel aktif. $cancelledCount antrean dibatalkan."
            } else {
                "Mode $activeLabel aktif."
            }
        }
    }

    fun selectCustomReplyProfile(profileId: String) {
        val currentActiveId = settings.value.activeCustomReplyProfileId
        val targetProfile = settings.value.customReplyProfiles.firstOrNull { it.id == profileId } ?: return
        if (currentActiveId == profileId) return
        if (!prefsRepo.selectCustomReplyProfile(profileId)) return
        viewModelScope.launch {
            val cancelledCount = container.cancelAllPendingReplies(
                "Dibatalkan karena beralih ke setelan Custom \"${targetProfile.name}\"."
            )
            container.diagnosticsTracker.record(
                DiagnosticStage.FGS,
                "Setelan Custom diubah ke ${targetProfile.name} ($cancelledCount antrean dibatalkan)"
            )
            _toastMessage.value = if (cancelledCount > 0) {
                "Setelan \"${targetProfile.name}\" aktif. $cancelledCount antrean dibatalkan."
            } else {
                "Setelan \"${targetProfile.name}\" aktif."
            }
        }
    }

    fun createCustomReplyProfile(name: String, rules: Map<MessageKind, ReplyActionType>): CustomReplyProfile? {
        val created = prefsRepo.createCustomReplyProfile(name, rules)
        if (created != null) {
            viewModelScope.launch {
                val cancelledCount = container.cancelAllPendingReplies(
                    "Dibatalkan karena membuat dan mengaktifkan setelan Custom \"${created.name}\"."
                )
                container.diagnosticsTracker.record(
                    DiagnosticStage.FGS,
                    "Setelan Custom baru dibuat: ${created.name} ($cancelledCount antrean dibatalkan)"
                )
            }
            _toastMessage.value = "Setelan \"${created.name}\" disimpan."
        }
        return created
    }

    fun updateCustomReplyProfile(
        profileId: String,
        newName: String? = null,
        rules: Map<MessageKind, ReplyActionType>? = null
    ): Boolean {
        val ok = prefsRepo.updateCustomReplyProfile(profileId, newName, rules)
        if (ok) {
            val updated = settings.value.customReplyProfiles.firstOrNull { it.id == profileId }
            val nameLabel = updated?.name ?: "Custom"
            if (settings.value.activeCustomReplyProfileId == profileId && settings.value.replyMode == ReplyMode.CUSTOM) {
                viewModelScope.launch {
                    val cancelledCount = container.cancelAllPendingReplies(
                        "Dibatalkan karena setelan Custom \"$nameLabel\" diperbarui."
                    )
                    container.diagnosticsTracker.record(
                        DiagnosticStage.FGS,
                        "Setelan Custom diperbarui: $nameLabel ($cancelledCount antrean dibatalkan)"
                    )
                    _toastMessage.value = if (cancelledCount > 0) {
                        "Setelan \"$nameLabel\" diperbarui. $cancelledCount antrean dibatalkan."
                    } else {
                        "Setelan \"$nameLabel\" diperbarui."
                    }
                }
            } else {
                _toastMessage.value = "Setelan \"$nameLabel\" diperbarui."
            }
        }
        return ok
    }

    fun deleteCustomReplyProfile(profileId: String): Boolean {
        val ok = prefsRepo.deleteCustomReplyProfile(profileId)
        if (ok) {
            _toastMessage.value = "Setelan Custom dihapus."
        }
        return ok
    }

    fun dismissFullAutoGuardInfo() {
        prefsRepo.dismissFullAutoGuardInfo()
    }

    fun setAutoDraftInManualMode(enabled: Boolean) {
        prefsRepo.setAutoDraftInManualMode(enabled)
        container.diagnosticsTracker.record(
            DiagnosticStage.FGS,
            if (enabled) "Draf AI otomatis (Mode Manual) diaktifkan"
            else "Draf AI otomatis (Mode Manual) dinonaktifkan"
        )
    }

    fun setOwnerHandoffEnabled(enabled: Boolean) {
        prefsRepo.setOwnerHandoffEnabled(enabled)
        if (!enabled) {
            container.ownerHandoffManager.clearAllPauses()
            container.diagnosticsTracker.record(
                com.example.service.DiagnosticStage.FGS,
                "Serahkan ke owner OFF: semua jeda owner aktif dihapus"
            )
            _toastMessage.value = "Serahkan ke owner dinonaktifkan. Semua jeda owner dihapus."
        } else {
            _toastMessage.value = "Serahkan ke owner diaktifkan."
        }
    }

    fun setOwnerHandoffPauseMinutes(minutes: Int) {
        prefsRepo.setOwnerHandoffPauseMinutes(minutes)
    }

    fun saveOwnerHandoffConfig(phrases: String, replyText: String) {
        prefsRepo.setOwnerHandoffPhrases(phrases)
        prefsRepo.setOwnerHandoffReplyText(replyText)
        _toastMessage.value = "Pengaturan Serahkan ke owner disimpan."
    }

    fun setServiceTicketEnabled(enabled: Boolean) {
        prefsRepo.setServiceTicketEnabled(enabled)
        _toastMessage.value = if (enabled) {
            "Cek status servis diaktifkan."
        } else {
            "Cek status servis dinonaktifkan."
        }
    }

    fun saveServiceTicketBaseUrl(rawUrl: String) {
        val normalized = ServiceTicketRepository.validateAndNormalizeBaseUrl(rawUrl).getOrElse { err ->
            val msg = err.message ?: "Alamat data servis tidak valid."
            _serviceTicketTestState.value = ServiceTicketTestUiState(
                isTesting = false,
                message = msg,
                isSuccess = false
            )
            _toastMessage.value = msg
            return
        }
        val previous = settings.value.serviceTicketBaseUrl
        prefsRepo.setServiceTicketBaseUrl(normalized)
        container.serviceTicketRepository.clearCache()
        _serviceTicketTestState.value = ServiceTicketTestUiState()
        _toastMessage.value = if (normalized != previous) {
            "Alamat data servis disimpan & cache dibersihkan."
        } else {
            "Alamat data servis disimpan."
        }
    }

    fun testServiceTicketConnection(rawUrl: String) {
        viewModelScope.launch {
            _serviceTicketTestState.value = ServiceTicketTestUiState(isTesting = true)
            when (val result = container.serviceTicketRepository.testConnection(rawUrl)) {
                is ServiceTicketConnectionTestResult.Success -> {
                    val generatedText = result.generatedAtRaw.ifBlank { "tidak tercantum" }
                    val warning = if (result.isStaleOver24h) {
                        "Peringatan: waktu data dibuat lebih dari 24 jam (atau tidak valid). Bot tidak akan menyebutkan status ke pelanggan."
                    } else {
                        null
                    }
                    _serviceTicketTestState.value = ServiceTicketTestUiState(
                        isTesting = false,
                        message = "Terhubung: ${result.ticketCount} tiket · dibuat: $generatedText",
                        warningMessage = warning,
                        isSuccess = true
                    )
                    syncContactStatusesFromTickets()
                }

                is ServiceTicketConnectionTestResult.Error -> {
                    _serviceTicketTestState.value = ServiceTicketTestUiState(
                        isTesting = false,
                        message = "Tes koneksi gagal: ${result.message}",
                        isSuccess = false
                    )
                }
            }
        }
    }

    fun setChatListFilter(filter: ChatListFilter) {
        _chatListFilter.value = filter
    }

    fun setChatCustomerStatusFilter(status: CustomerStatus?) {
        _chatCustomerStatusFilter.value = status
    }

    fun setImportantStatusFilter(status: ImportantChatStatus?) {
        _importantStatusFilter.value = status
    }

    fun setImportantCategoryFilter(category: ImportantCategory?) {
        _importantCategoryFilter.value = category
    }

    fun setImportantSearchQuery(query: String) {
        _importantSearchQuery.value = query
    }

    fun openImportantRoom(thread: ImportantChatThread) {
        _activeRoomSenderKey.value = thread.senderKey
        val primaryChat = allImportantChats.value.firstOrNull { it.id == thread.primaryChatId && thread.primaryChatId > 0L }
            ?: allImportantChats.value.firstOrNull { it.senderKey == thread.senderKey }
        val roomEntity = primaryChat ?: ImportantChatEntity(
            id = 0L,
            senderKey = thread.senderKey,
            timestamp = thread.lastTimestamp,
            senderName = thread.senderName,
            packageName = thread.packageName,
            appLabel = thread.appLabel,
            category = ImportantCategory.LAINNYA.name,
            summary = thread.summary,
            originalMessage = thread.originalMessageFallback,
            botReply = "",
            messageCount = thread.totalMessageCount,
            status = ImportantChatStatus.SELESAI.name
        )
        openManualReply(roomEntity)
        viewModelScope.launch(Dispatchers.IO) {
            val senderChats = allImportantChats.value.filter { it.senderKey == thread.senderKey }
            if (senderChats.isNotEmpty()) {
                val recentLogs = logRepo.getRecentForSender(
                    senderName = thread.senderName,
                    packageName = thread.packageName,
                    limit = 10
                )
                importantChatRepo.ensureSeededForThread(
                    thread = thread,
                    logs = recentLogs,
                    chatsForSender = senderChats
                )
            }
            importantChatRepo.markMessagesRead(thread.senderKey)
        }
    }

    fun openImportantRoomByChatId(chatId: Long) {
        val thread = importantChatThreads.value.firstOrNull { t ->
            t.primaryChatId == chatId ||
                allImportantChats.value.any { it.id == chatId && it.senderKey == t.senderKey }
        } ?: return
        openImportantRoom(thread)
    }

    fun closeImportantRoom() {
        _activeRoomSenderKey.value = null
        dismissManualReply()
    }

    fun markRoomDone(senderKey: String) {
        viewModelScope.launch {
            importantChatRepo.updateStatusBySenderKey(senderKey, ImportantChatStatus.SELESAI)
            _toastMessage.value = "Percakapan ditandai Selesai."
            closeImportantRoom()
        }
    }

    fun deleteImportantRoom(senderKey: String) {
        viewModelScope.launch {
            importantChatRepo.deleteThreadBySenderKey(senderKey)
            _toastMessage.value = "Riwayat Chat Penting pengirim ini dihapus."
            if (_activeRoomSenderKey.value == senderKey) {
                closeImportantRoom()
            }
        }
    }

    fun updateImportantChatStatus(id: Long, status: ImportantChatStatus) {
        viewModelScope.launch {
            importantChatRepo.updateStatus(id, status)
            _toastMessage.value = "Status diubah menjadi ${status.label}."
        }
    }

    fun deleteImportantChat(id: Long) {
        viewModelScope.launch {
            importantChatRepo.deleteById(id)
            _toastMessage.value = "Chat penting dihapus."
        }
    }

    fun resumeBotForSender(senderKey: String, senderName: String = "") {
        container.ownerHandoffManager.resumeSender(senderKey)
        val notifId = OwnerAlertNotifier.notificationIdForSender(senderKey)
        val manager = getApplication<Application>()
            .getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.cancel(notifId)
        container.diagnosticsTracker.record(
            DiagnosticStage.FGS,
            "Bot diaktifkan lagi dari halaman Chat Penting",
            sender = senderName.ifBlank { senderKey.substringAfter('|', "") }
        )
        _toastMessage.value = "Bot diaktifkan lagi untuk pengirim ini."
    }

    fun requestOpenImportantChat(chatId: Long) {
        if (chatId > 0L) {
            _pendingOpenImportantChatId.value = chatId
        }
    }

    fun consumePendingOpenImportantChat() {
        _pendingOpenImportantChatId.value = null
    }

    fun openManualReply(chat: ImportantChatEntity) {
        manualDraftJob?.cancel()
        val openRevision = ++draftLocalRevision
        val hasAction = container.replyActionStore.hasAction(chat.packageName, chat.senderName)
        val phone = container.replyActionStore.getPhoneNumber(chat.packageName, chat.senderName)
        val greetingPref = prefsRepo.getChatGreetingPref(chat.senderKey)
        val matchedContact = AllowedContactHelper.findMatch(
            identifier = chat.senderName,
            allowedContacts = settings.value.allowedContacts,
            phoneNumber = phone
        )
        val resolvedSalutation = matchedContact?.salutation ?: greetingPref.salutation
        _manualReplyState.value = ManualReplyUiState(
            chat = chat,
            isLoadingHistory = true,
            draftText = chat.draftText,
            hasReplyAction = hasAction,
            knownPhoneNumber = phone,
            lastDraftMeta = chat.draftMeta.takeIf { it.isNotBlank() },
            lastDraftProvider = chat.draftProvider,
            lastDraftModelId = chat.draftModelId,
            lastDraftLatencyMs = chat.draftLatencyMs,
            usedBackup = chat.draftUsedBackup,
            selectedGreeting = greetingPref.greeting,
            selectedSalutation = resolvedSalutation,
            isDraftAdminEdited = chat.draftIsAdminEdited,
            activeDraftLogId = chat.activeDraftLogId
        )
        viewModelScope.launch {
            val recent = withContext(Dispatchers.IO) {
                logRepo.getRecentForSender(
                    senderName = chat.senderName,
                    packageName = chat.packageName,
                    limit = 6
                ).sortedWith(compareBy({ it.timestamp }, { it.id }))
            }
            val freshChat = if (chat.id > 0L) {
                withContext(Dispatchers.IO) { importantChatRepo.getById(chat.id) }
            } else {
                null
            }
            val resolvedLogId = freshChat?.activeDraftLogId ?: chat.activeDraftLogId
            val freshEvalStatus = if (resolvedLogId > 0L) {
                withContext(Dispatchers.IO) {
                    draftEvalRepo.getById(resolvedLogId)?.let {
                        DraftEvaluationStatus.fromName(it.status)
                    }
                }
            } else {
                null
            }
            _manualReplyState.update { state ->
                if (state.chat?.senderKey == chat.senderKey && state.chat.id == chat.id) {
                    val shouldApplyFreshDraft = freshChat != null && draftLocalRevision == openRevision
                    state.copy(
                        chat = freshChat ?: state.chat,
                        recentMessages = recent,
                        isLoadingHistory = false,
                        hasReplyAction = container.replyActionStore.hasAction(chat.packageName, chat.senderName),
                        knownPhoneNumber = container.replyActionStore.getPhoneNumber(chat.packageName, chat.senderName),
                        draftText = if (shouldApplyFreshDraft) freshChat!!.draftText else state.draftText,
                        lastDraftMeta = if (shouldApplyFreshDraft) freshChat!!.draftMeta.takeIf { it.isNotBlank() } else state.lastDraftMeta,
                        lastDraftProvider = if (shouldApplyFreshDraft) freshChat!!.draftProvider else state.lastDraftProvider,
                        lastDraftModelId = if (shouldApplyFreshDraft) freshChat!!.draftModelId else state.lastDraftModelId,
                        lastDraftLatencyMs = if (shouldApplyFreshDraft) freshChat!!.draftLatencyMs else state.lastDraftLatencyMs,
                        usedBackup = if (shouldApplyFreshDraft) freshChat!!.draftUsedBackup else state.usedBackup,
                        isDraftAdminEdited = if (shouldApplyFreshDraft) freshChat!!.draftIsAdminEdited else state.isDraftAdminEdited,
                        activeDraftLogId = if (shouldApplyFreshDraft) resolvedLogId else state.activeDraftLogId,
                        activeDraftStatus = if (shouldApplyFreshDraft) freshEvalStatus else state.activeDraftStatus
                    )
                } else {
                    state
                }
            }
        }
    }

    fun dismissManualReply() {
        manualDraftJob?.cancel()
        manualDraftJob = null
        _manualReplyState.value = ManualReplyUiState()
    }

    fun updateManualReplyIntent(text: String) {
        _manualReplyState.update { it.copy(adminIntent = text, errorMessage = null) }
    }

    fun selectManualReplyStyle(style: ManualReplyStyle) {
        _manualReplyState.update { it.copy(selectedStyle = style, errorMessage = null) }
    }

    fun updateManualReplyDraft(text: String) {
        val chat = _manualReplyState.value.chat
        val isEdited = text.isNotBlank()
        draftLocalRevision++
        _manualReplyState.update {
            it.copy(
                draftText = text,
                isDraftAdminEdited = isEdited,
                warningMessage = null,
                errorMessage = null
            )
        }
        if (chat != null && chat.id > 0L) {
            saveDraftJob?.cancel()
            saveDraftJob = viewModelScope.launch(Dispatchers.IO) {
                importantChatRepo.saveAdminDraft(chat.id, text)
            }
        }
    }

    fun generateManualReplyDraft(isRegenerate: Boolean = false) {
        val state = _manualReplyState.value
        val chat = state.chat ?: return
        val current = settings.value
        if (!current.isConfigured) {
            _manualReplyState.update {
                it.copy(errorMessage = "Atur API Key terlebih dahulu di halaman Pengaturan.")
            }
            return
        }

        val previousDraftLogId = state.activeDraftLogId
        manualDraftJob?.cancel()
        _manualReplyState.update {
            it.copy(
                isGenerating = true,
                errorMessage = null,
                warningMessage = null
            )
        }

        manualDraftJob = viewModelScope.launch {
            val latestCustomerMsg = chat.originalMessage.trim().ifBlank { chat.summary.trim() }
            val result = withContext(Dispatchers.IO) {
                container.generateManualReplyDraft(
                    settings = current,
                    senderName = chat.senderName,
                    packageName = chat.packageName,
                    incomingMessage = latestCustomerMsg,
                    style = state.selectedStyle,
                    adminIntent = state.adminIntent,
                    phoneNumber = state.knownPhoneNumber
                )
            }

            var newEvalLogId = 0L
            if (result.outcome is ManualDraftOutcome.Success && result.cleanedDraft.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    if (isRegenerate && previousDraftLogId > 0L) {
                        draftEvalRepo.markRegenerated(previousDraftLogId)
                    }
                    newEvalLogId = draftEvalRepo.recordGeneratedDraft(
                        chatId = chat.id,
                        senderKey = chat.senderKey,
                        senderName = chat.senderName,
                        customerMessage = latestCustomerMsg,
                        originalDraft = result.cleanedDraft,
                        modelName = result.modelId,
                        providerName = result.providerName,
                        source = if (isRegenerate) DraftEvaluationSource.REGENERATE else DraftEvaluationSource.MANUAL
                    )
                    if (chat.id > 0L) {
                        importantChatRepo.saveManualGeneratedDraft(
                            chatId = chat.id,
                            draftText = result.cleanedDraft,
                            draftMeta = result.meta,
                            provider = result.providerName,
                            modelId = result.modelId,
                            latencyMs = result.latencyMs,
                            usedBackup = result.usedBackup,
                            draftLogId = newEvalLogId
                        )
                    }
                }
            }

            _manualReplyState.update { currentState ->
                if (currentState.chat?.senderKey != chat.senderKey || currentState.chat.id != chat.id) {
                    return@update currentState
                }
                when (val outcome = result.outcome) {
                    is ManualDraftOutcome.Success -> {
                        draftLocalRevision++
                        if (result.cleanedDraft.isBlank()) {
                            currentState.copy(
                                isGenerating = false,
                                errorMessage = null,
                                warningMessage = "Draf AI kosong. Silakan klik Buat ulang atau ketik manual."
                            )
                        } else {
                            currentState.copy(
                                draftText = result.cleanedDraft,
                                isGenerating = false,
                                lastDraftMeta = result.meta,
                                lastDraftProvider = result.providerName,
                                lastDraftModelId = result.modelId,
                                lastDraftLatencyMs = result.latencyMs,
                                usedBackup = result.usedBackup,
                                isDraftAdminEdited = false,
                                activeDraftLogId = newEvalLogId,
                                activeDraftStatus = DraftEvaluationStatus.BELUM_DINILAI,
                                errorMessage = null,
                                warningMessage = null
                            )
                        }
                    }

                    is ManualDraftOutcome.Failed -> {
                        val prefix = if (outcome.isKeyOrQuotaIssue) "Cek API key / kuota AI: " else "Gagal membuat draf: "
                        currentState.copy(
                            isGenerating = false,
                            errorMessage = prefix + outcome.finalErrorSummary
                        )
                    }
                }
            }
        }
    }

    fun markActiveDraftWrong() {
        val logId = _manualReplyState.value.activeDraftLogId
        if (logId <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            draftEvalRepo.markWrong(logId)
        }
        _manualReplyState.update { current ->
            if (current.activeDraftLogId == logId) {
                current.copy(activeDraftStatus = DraftEvaluationStatus.SALAH)
            } else {
                current
            }
        }
        _toastMessage.value = getApplication<Application>().getString(R.string.draft_log_marked_wrong_toast)
    }

    fun setDraftEvaluationFilter(status: DraftEvaluationStatus?) {
        _draftEvaluationFilter.value = status
    }

    fun clearDraftEvaluationLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            draftEvalRepo.clearAll()
        }
        _manualReplyState.update {
            it.copy(activeDraftLogId = 0L, activeDraftStatus = null)
        }
        _toastMessage.value = getApplication<Application>().getString(R.string.draft_log_cleared_toast)
    }

    fun exportDraftEvaluationCsv(context: Context) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val currentLogs = draftEvaluationLogs.value
            val result = draftEvalRepo.exportToCsvFile(app, currentLogs)
            result.onSuccess { file ->
                runCatching {
                    val uri = FileProvider.getUriForFile(
                        app,
                        "${app.packageName}.fileprovider",
                        file
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_TITLE, file.name)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(
                        shareIntent,
                        app.getString(R.string.draft_log_export_share_title)
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(chooser)
                }.onFailure { err ->
                    _toastMessage.value = app.getString(
                        R.string.draft_log_export_failed_toast,
                        err.message ?: err.javaClass.simpleName
                    )
                }
            }.onFailure { err ->
                _toastMessage.value = if (err is IllegalStateException) {
                    app.getString(R.string.draft_log_export_empty_toast)
                } else {
                    app.getString(
                        R.string.draft_log_export_failed_toast,
                        err.message ?: err.javaClass.simpleName
                    )
                }
            }
        }
    }

    fun startPolishDraft() {
        val state = _manualReplyState.value
        val chat = state.chat ?: return
        val sourceNote = if (state.isPolishPanelVisible && state.polishSourceNote.isNotBlank()) {
            state.polishSourceNote.trim()
        } else {
            state.draftText.trim()
        }
        if (sourceNote.isEmpty()) {
            _manualReplyState.update {
                it.copy(errorMessage = getApplication<Application>().getString(R.string.polish_empty_note_error))
            }
            return
        }
        launchPolishDraft(
            chat = chat,
            sourceNote = sourceNote,
            greeting = state.selectedGreeting,
            salutation = state.selectedSalutation
        )
    }

    fun selectPolishGreeting(greeting: com.example.model.DraftGreeting) {
        val state = _manualReplyState.value
        val chat = state.chat ?: return
        prefsRepo.setChatGreetingPref(chat.senderKey, greeting, state.selectedSalutation)
        _manualReplyState.update {
            it.copy(selectedGreeting = greeting, polishErrorMessage = null)
        }
        if (state.isPolishPanelVisible && state.polishSourceNote.isNotBlank()) {
            launchPolishDraft(
                chat = chat,
                sourceNote = state.polishSourceNote,
                greeting = greeting,
                salutation = state.selectedSalutation
            )
        }
    }

    fun selectPolishSalutation(salutation: com.example.model.DraftSalutation) {
        val state = _manualReplyState.value
        val chat = state.chat ?: return
        prefsRepo.setChatGreetingPref(chat.senderKey, state.selectedGreeting, salutation)
        _manualReplyState.update {
            it.copy(selectedSalutation = salutation, polishErrorMessage = null)
        }
        if (state.isPolishPanelVisible && state.polishSourceNote.isNotBlank()) {
            launchPolishDraft(
                chat = chat,
                sourceNote = state.polishSourceNote,
                greeting = state.selectedGreeting,
                salutation = salutation
            )
        }
    }

    fun retryPolishDraft() {
        val state = _manualReplyState.value
        val chat = state.chat ?: return
        val sourceNote = state.polishSourceNote.ifBlank { state.draftText.trim() }
        if (sourceNote.isEmpty()) {
            _manualReplyState.update {
                it.copy(polishErrorMessage = getApplication<Application>().getString(R.string.polish_empty_note_error))
            }
            return
        }
        launchPolishDraft(
            chat = chat,
            sourceNote = sourceNote,
            greeting = state.selectedGreeting,
            salutation = state.selectedSalutation
        )
    }

    fun applyPolishDraft() {
        val state = _manualReplyState.value
        val chat = state.chat
        val polished = state.polishPreviewDraft?.trim().orEmpty()
        if (polished.isEmpty()) return
        draftLocalRevision++
        _manualReplyState.update {
            it.copy(
                draftText = polished,
                isDraftAdminEdited = true,
                isPolishPanelVisible = false,
                polishPreviewDraft = null,
                polishSourceNote = "",
                polishErrorMessage = null,
                errorMessage = null,
                warningMessage = null
            )
        }
        if (chat != null && chat.id > 0L) {
            saveDraftJob?.cancel()
            saveDraftJob = viewModelScope.launch(Dispatchers.IO) {
                importantChatRepo.saveAdminDraft(chat.id, polished)
            }
        }
    }

    fun cancelPolishDraft() {
        manualDraftJob?.cancel()
        manualDraftJob = null
        _manualReplyState.update {
            it.copy(
                isGenerating = false,
                isPolishPanelVisible = false,
                polishPreviewDraft = null,
                polishSourceNote = "",
                polishErrorMessage = null
            )
        }
    }

    private fun launchPolishDraft(
        chat: ImportantChatEntity,
        sourceNote: String,
        greeting: com.example.model.DraftGreeting,
        salutation: com.example.model.DraftSalutation
    ) {
        val current = settings.value
        manualDraftJob?.cancel()
        if (!current.isConfigured) {
            _manualReplyState.update {
                it.copy(
                    isPolishPanelVisible = true,
                    polishSourceNote = sourceNote,
                    polishPreviewDraft = null,
                    isGenerating = false,
                    polishErrorMessage = "Atur API Key terlebih dahulu di halaman Pengaturan.",
                    errorMessage = null
                )
            }
            return
        }

        _manualReplyState.update {
            it.copy(
                isPolishPanelVisible = true,
                polishSourceNote = sourceNote,
                polishPreviewDraft = null,
                isGenerating = true,
                polishErrorMessage = null,
                errorMessage = null,
                warningMessage = null
            )
        }

        manualDraftJob = viewModelScope.launch {
            val lastFiveMessages = activeRoomMessages.value
                .filter { it.text.isNotBlank() }
                .takeLast(5)
            val customerMsgsForGreeting = lastFiveMessages
                .filter { ChatMessageOrigin.fromString(it.origin) == ChatMessageOrigin.CUSTOMER }
                .map { it.text }
                .ifEmpty {
                    listOfNotNull(chat.originalMessage.takeIf { it.isNotBlank() })
                }
            val matchedContact = AllowedContactHelper.findMatch(
                identifier = chat.senderName,
                allowedContacts = current.allowedContacts,
                phoneNumber = _manualReplyState.value.knownPhoneNumber
            )
            val customAlias = matchedContact
                ?.alias
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val outcome = executePolishRequest(
                current = current,
                sourceNote = sourceNote,
                greeting = greeting,
                salutation = salutation,
                customAlias = customAlias,
                recentMessages = lastFiveMessages,
                customerMsgsForGreeting = customerMsgsForGreeting,
                packageName = chat.packageName,
                senderName = chat.senderName,
                isNewChatNoHistory = false,
                customerStatus = matchedContact?.customerStatus
            )

            _manualReplyState.update { currentState ->
                if (currentState.chat?.senderKey != chat.senderKey || currentState.chat.id != chat.id) {
                    return@update currentState
                }
                applyPolishOutcome(currentState, outcome)
            }
        }
    }

    fun startNewChatPolish(rawMessage: String) {
        val sourceNote = rawMessage.trim()
        if (sourceNote.isEmpty()) {
            _newChatPolishState.update {
                it.copy(polishErrorMessage = getApplication<Application>().getString(R.string.polish_empty_note_error))
            }
            return
        }
        val state = _newChatPolishState.value
        val defaults = settings.value
        val greeting = if (state.isPolishPanelVisible) state.selectedGreeting else defaults.polishDefaultGreeting
        val salutation = if (state.isPolishPanelVisible) state.selectedSalutation else defaults.polishDefaultSalutation
        launchNewChatPolish(
            sourceNote = sourceNote,
            greeting = greeting,
            salutation = salutation
        )
    }

    fun selectNewChatPolishGreeting(greeting: com.example.model.DraftGreeting) {
        val state = _newChatPolishState.value
        _newChatPolishState.update {
            it.copy(selectedGreeting = greeting, polishErrorMessage = null)
        }
        if (state.isPolishPanelVisible && state.polishSourceNote.isNotBlank()) {
            launchNewChatPolish(
                sourceNote = state.polishSourceNote,
                greeting = greeting,
                salutation = state.selectedSalutation
            )
        }
    }

    fun selectNewChatPolishSalutation(salutation: com.example.model.DraftSalutation) {
        val state = _newChatPolishState.value
        _newChatPolishState.update {
            it.copy(selectedSalutation = salutation, polishErrorMessage = null)
        }
        if (state.isPolishPanelVisible && state.polishSourceNote.isNotBlank()) {
            launchNewChatPolish(
                sourceNote = state.polishSourceNote,
                greeting = state.selectedGreeting,
                salutation = salutation
            )
        }
    }

    fun retryNewChatPolish() {
        val state = _newChatPolishState.value
        val sourceNote = state.polishSourceNote.trim()
        if (sourceNote.isEmpty()) {
            _newChatPolishState.update {
                it.copy(polishErrorMessage = getApplication<Application>().getString(R.string.polish_empty_note_error))
            }
            return
        }
        launchNewChatPolish(
            sourceNote = sourceNote,
            greeting = state.selectedGreeting,
            salutation = state.selectedSalutation
        )
    }

    fun applyNewChatPolishDraft(): String? {
        val polished = _newChatPolishState.value.polishPreviewDraft?.trim().orEmpty()
        if (polished.isEmpty()) return null
        newChatPolishJob?.cancel()
        newChatPolishJob = null
        _newChatPolishState.update {
            it.copy(
                isGenerating = false,
                isPolishPanelVisible = false,
                polishPreviewDraft = null,
                polishSourceNote = "",
                polishErrorMessage = null
            )
        }
        return polished
    }

    fun cancelNewChatPolish() {
        newChatPolishJob?.cancel()
        newChatPolishJob = null
        _newChatPolishState.update {
            it.copy(
                isGenerating = false,
                isPolishPanelVisible = false,
                polishPreviewDraft = null,
                polishSourceNote = "",
                polishErrorMessage = null
            )
        }
    }

    fun resetNewChatPolish() {
        newChatPolishJob?.cancel()
        newChatPolishJob = null
        val defaults = settings.value
        _newChatPolishState.value = ManualReplyUiState(
            selectedGreeting = defaults.polishDefaultGreeting,
            selectedSalutation = defaults.polishDefaultSalutation
        )
    }

    private fun launchNewChatPolish(
        sourceNote: String,
        greeting: com.example.model.DraftGreeting,
        salutation: com.example.model.DraftSalutation
    ) {
        val current = settings.value
        newChatPolishJob?.cancel()
        if (!current.isConfigured) {
            _newChatPolishState.update {
                it.copy(
                    selectedGreeting = greeting,
                    selectedSalutation = salutation,
                    isPolishPanelVisible = true,
                    polishSourceNote = sourceNote,
                    polishPreviewDraft = null,
                    isGenerating = false,
                    polishErrorMessage = "Atur API Key terlebih dahulu di halaman Pengaturan.",
                    errorMessage = null
                )
            }
            return
        }

        _newChatPolishState.update {
            it.copy(
                selectedGreeting = greeting,
                selectedSalutation = salutation,
                isPolishPanelVisible = true,
                polishSourceNote = sourceNote,
                polishPreviewDraft = null,
                isGenerating = true,
                polishErrorMessage = null,
                errorMessage = null,
                warningMessage = null
            )
        }

        newChatPolishJob = viewModelScope.launch {
            val outcome = executePolishRequest(
                current = current,
                sourceNote = sourceNote,
                greeting = greeting,
                salutation = salutation,
                customAlias = null,
                recentMessages = emptyList(),
                customerMsgsForGreeting = emptyList(),
                packageName = "",
                senderName = "Chat Baru",
                isNewChatNoHistory = true
            )

            _newChatPolishState.update { currentState ->
                if (!currentState.isPolishPanelVisible || currentState.polishSourceNote != sourceNote) {
                    return@update currentState
                }
                applyPolishOutcome(currentState, outcome)
            }
        }
    }

    private suspend fun executePolishRequest(
        current: AppSettings,
        sourceNote: String,
        greeting: com.example.model.DraftGreeting,
        salutation: com.example.model.DraftSalutation,
        customAlias: String?,
        recentMessages: List<ImportantChatMessageEntity>,
        customerMsgsForGreeting: List<String>,
        packageName: String,
        senderName: String,
        isNewChatNoHistory: Boolean,
        customerStatus: CustomerStatus? = null
    ): ManualDraftOutcome {
        val systemPrompt = ManualReplyHelper.composePolishDraftPrompt(
            ruleTemplate = current.polishAiRule,
            greeting = greeting,
            salutation = salutation,
            customAlias = customAlias,
            customerMessagesForGreetingCheck = customerMsgsForGreeting,
            isNewChatNoHistory = isNewChatNoHistory,
            customerStatus = customerStatus
        )
        val userContextMessage = ManualReplyHelper.buildPolishUserMessage(
            adminNote = sourceNote,
            recentMessages = recentMessages
        )

        val primaryEndpoint = AiEndpointConfig(
            apiKey = current.apiKey,
            provider = current.detectedProvider,
            modelId = current.selectedModel
        )
        val backupEndpoint = if (current.hasBackupConfigured) {
            AiEndpointConfig(
                apiKey = current.backupApiKey,
                provider = current.backupProvider,
                modelId = current.backupModel
            )
        } else {
            null
        }
        val targetLength = if (current.replyLength == ReplyLength.DETAILED) {
            ReplyLength.DETAILED
        } else {
            ReplyLength.NORMAL
        }

        return container.failoverExecutor.executeManualDraft(
            primary = primaryEndpoint,
            backup = backupEndpoint,
            invokeAi = { endpoint ->
                aiClient.generateReply(
                    rawApiKey = endpoint.apiKey,
                    provider = endpoint.provider,
                    modelId = endpoint.modelId,
                    systemPrompt = systemPrompt,
                    senderName = "",
                    incomingMessage = userContextMessage,
                    replyLength = targetLength,
                    systemPromptAlreadyComposed = true
                )
            },
            onDiagnostic = { stage, detail ->
                container.diagnosticsTracker.record(
                    stage = stage,
                    detail = detail,
                    packageName = packageName,
                    sender = senderName
                )
            }
        )
    }

    private fun applyPolishOutcome(
        currentState: ManualReplyUiState,
        outcome: ManualDraftOutcome
    ): ManualReplyUiState = when (outcome) {
        is ManualDraftOutcome.Success -> {
            val cleanedDraft = ManualReplyHelper.sanitizeDraft(outcome.reply.replyText)
            val backupNote = if (outcome.usedBackup) " · via cadangan" else ""
            if (cleanedDraft.isBlank()) {
                currentState.copy(
                    isGenerating = false,
                    polishPreviewDraft = null,
                    polishErrorMessage = getApplication<Application>().getString(R.string.polish_empty_draft_error)
                )
            } else {
                currentState.copy(
                    isGenerating = false,
                    polishPreviewDraft = cleanedDraft,
                    polishErrorMessage = null,
                    lastDraftMeta = "${outcome.reply.provider.shortName} · ${outcome.reply.modelId} · ${outcome.reply.latencyMs} ms$backupNote",
                    lastDraftProvider = outcome.reply.provider.shortName,
                    lastDraftModelId = outcome.reply.modelId,
                    lastDraftLatencyMs = outcome.reply.latencyMs,
                    usedBackup = outcome.usedBackup
                )
            }
        }

        is ManualDraftOutcome.Failed -> {
            val prefix = if (outcome.isKeyOrQuotaIssue) "Cek API key / kuota AI: " else "Gagal merapikan: "
            currentState.copy(
                isGenerating = false,
                polishPreviewDraft = null,
                polishErrorMessage = prefix + outcome.finalErrorSummary
            )
        }
    }

    fun setPolishDefaultGreeting(greeting: com.example.model.DraftGreeting) {
        prefsRepo.setPolishDefaultGreeting(greeting)
    }

    fun setPolishDefaultSalutation(salutation: com.example.model.DraftSalutation) {
        prefsRepo.setPolishDefaultSalutation(salutation)
    }

    fun savePolishAiRule(rule: String) {
        prefsRepo.setPolishAiRule(rule)
        _toastMessage.value = getApplication<Application>().getString(R.string.polish_settings_saved_toast)
    }

    fun resetPolishAiRule() {
        prefsRepo.resetPolishAiRule()
        _toastMessage.value = getApplication<Application>().getString(R.string.polish_settings_reset_toast)
    }

    fun sendManualReply(context: Context) {
        val state = _manualReplyState.value
        val chat = state.chat ?: return
        val safeDraft = ManualReplyHelper.sanitizeDraft(state.draftText)
        if (safeDraft.isEmpty()) {
            _manualReplyState.update { it.copy(errorMessage = "Draf balasan masih kosong.") }
            return
        }

        _manualReplyState.update { it.copy(isSending = true, errorMessage = null, warningMessage = null) }
        viewModelScope.launch {
            val storedAction = container.replyActionStore.get(chat.packageName, chat.senderName)
            val sent = if (storedAction != null) {
                container.sendRemoteInput(context.applicationContext, storedAction.action, safeDraft)
            } else {
                false
            }

            if (sent) {
                container.filterEngine.recordReplySent(chat.packageName, chat.senderName, safeDraft)
                val queueKey = container.replyQueueScheduler.buildSenderKey(chat.packageName, chat.senderName)
                container.cancelPendingReply(queueKey)
                if (state.activeDraftLogId > 0L) {
                    draftEvalRepo.recordSent(state.activeDraftLogId, safeDraft)
                }
                if (chat.id > 0L) {
                    importantChatRepo.updateStatus(chat.id, ImportantChatStatus.DIPROSES)
                    saveDraftJob?.cancel()
                    importantChatRepo.clearDraft(chat.id)
                }
                val isGroupThread = activeRoomThread.value?.takeIf { it.senderKey == chat.senderKey }?.isGroup
                    ?: chat.senderKey.contains("|${ImportantChatRepository.GROUP_KEY_PREFIX}")
                importantChatRepo.recordMessage(
                    senderKey = chat.senderKey,
                    packageName = chat.packageName,
                    senderName = chat.senderName,
                    text = safeDraft,
                    origin = ChatMessageOrigin.ME,
                    isRead = true,
                    isGroup = isGroupThread
                )

                val latestIncoming = chat.originalMessage.lines()
                    .map { it.trim() }
                    .lastOrNull { it.isNotEmpty() }
                    ?: chat.originalMessage.trim()
                val backupNote = if (state.usedBackup) " · via cadangan" else ""
                logRepo.insert(
                    ReplyLogEntity(
                        packageName = chat.packageName,
                        appLabel = chat.appLabel,
                        senderName = chat.senderName,
                        incomingMessage = latestIncoming,
                        replyMessage = safeDraft,
                        providerName = state.lastDraftProvider.ifBlank { "Manual" },
                        modelId = state.lastDraftModelId.ifBlank { "manual_reply" },
                        status = LogStatus.SENT.name,
                        reason = if (chat.id > 0L) {
                            "Balasan manual dari Chat Penting (${state.selectedStyle.label}$backupNote)"
                        } else {
                            "Balasan manual dari Pesan (${state.selectedStyle.label}$backupNote)"
                        },
                        latencyMs = state.lastDraftLatencyMs,
                        isSimulated = false
                    )
                )
                container.diagnosticsTracker.record(
                    DiagnosticStage.SENT,
                    "Balasan manual terkirim (${state.selectedStyle.label}$backupNote)",
                    packageName = chat.packageName,
                    sender = chat.senderName
                )
                val displayName = if (isGroupThread) {
                    chat.senderName
                } else {
                    AllowedContactHelper.displayNameFor(chat.senderName, settings.value.allowedContacts)
                }
                _toastMessage.value = if (chat.id > 0L) {
                    "Balasan terkirim ke $displayName. Status diubah jadi Diproses."
                } else {
                    "Balasan terkirim ke $displayName."
                }
                if (_activeRoomSenderKey.value == chat.senderKey) {
                    _manualReplyState.update {
                        it.copy(
                            draftText = "",
                            adminIntent = "",
                            isSending = false,
                            lastDraftMeta = null,
                            lastDraftProvider = "",
                            lastDraftModelId = "",
                            lastDraftLatencyMs = 0L,
                            usedBackup = false,
                            errorMessage = null,
                            warningMessage = null,
                            polishSourceNote = "",
                            polishPreviewDraft = null,
                            isPolishPanelVisible = false,
                            polishErrorMessage = null,
                            isDraftAdminEdited = false,
                            activeDraftLogId = 0L,
                            activeDraftStatus = null
                        )
                    }
                } else {
                    dismissManualReply()
                }
            } else {
                val cleanDraft = OwnerHandoffManager.stripAdminTagsOnly(safeDraft)
                val phone = container.replyActionStore.getPhoneNumber(chat.packageName, chat.senderName)
                val displayName = AllowedContactHelper.displayNameFor(
                    chat.senderName,
                    settings.value.allowedContacts
                )
                val latestIncoming = chat.originalMessage.lines()
                    .map { it.trim() }
                    .lastOrNull { it.isNotEmpty() }
                    ?: chat.originalMessage.trim()
                val backupNote = if (state.usedBackup) " · via cadangan" else ""

                logRepo.insert(
                    ReplyLogEntity(
                        packageName = chat.packageName,
                        appLabel = chat.appLabel,
                        senderName = chat.senderName,
                        incomingMessage = latestIncoming,
                        replyMessage = cleanDraft,
                        providerName = state.lastDraftProvider.ifBlank { "Manual" },
                        modelId = state.lastDraftModelId.ifBlank { "manual_reply" },
                        status = LogStatus.FAILED.name,
                        reason = "Balasan manual gagal kirim langsung (${state.selectedStyle.label}$backupNote)",
                        latencyMs = state.lastDraftLatencyMs,
                        isSimulated = false
                    )
                )
                OwnerAlertNotifier.notifySendFailed(
                    context = container.appContext,
                    senderKey = chat.senderKey,
                    displayName = displayName,
                    rawSenderName = chat.senderName,
                    packageName = chat.packageName,
                    replyText = cleanDraft,
                    reason = "Balasan manual gagal dikirim langsung."
                )

                val openResult = ManualReplyHelper.openAndPasteReply(
                    activityContext = context,
                    packageName = chat.packageName,
                    senderName = chat.senderName,
                    replyText = cleanDraft,
                    replyActionStore = container.replyActionStore
                )
                if (state.activeDraftLogId > 0L && openResult.target != com.example.service.OpenPasteTarget.NONE) {
                    draftEvalRepo.recordRedirectedToWhatsApp(state.activeDraftLogId, cleanDraft)
                }
                val notice = when {
                    openResult.target == com.example.service.OpenPasteTarget.WA_ME_PREFILLED && !phone.isNullOrBlank() ->
                        "Belum terkirim — teks disalin dan chat WhatsApp nomor tersebut dibuka dengan teks terisi. Tempel jika perlu lalu kirim manual."
                    openResult.target == com.example.service.OpenPasteTarget.CONTENT_INTENT ->
                        "Belum terkirim — teks disalin dan chat asli dibuka. Tempel lalu kirim secara manual."
                    openResult.target == com.example.service.OpenPasteTarget.WHATSAPP_APP ->
                        "Belum terkirim — teks disalin dan WhatsApp dibuka. Tempel lalu kirim secara manual."
                    else ->
                        "Belum terkirim — teks sudah disalin, tetapi WhatsApp gagal dibuka."
                }
                container.diagnosticsTracker.record(
                    DiagnosticStage.ERROR,
                    "Balas manual fallback: $notice",
                    packageName = chat.packageName,
                    sender = chat.senderName
                )
                _toastMessage.value = notice
                _manualReplyState.update {
                    it.copy(
                        isSending = false,
                        hasReplyAction = false,
                        warningMessage = notice
                    )
                }
            }
        }
    }

    fun openAndPasteFromRoom(activityContext: Context, thread: ImportantChatThread) {
        val rawDraft = _manualReplyState.value.draftText
        val cleanDraft = OwnerHandoffManager.stripAdminTagsOnly(ManualReplyHelper.sanitizeDraft(rawDraft))
        if (cleanDraft.isEmpty()) {
            _manualReplyState.update { it.copy(errorMessage = "Draf balasan masih kosong.") }
            return
        }
        val openResult = ManualReplyHelper.openAndPasteReply(
            activityContext = activityContext,
            packageName = thread.packageName,
            senderName = thread.senderName,
            replyText = cleanDraft,
            replyActionStore = container.replyActionStore
        )
        val activeLogId = _manualReplyState.value.activeDraftLogId
        if (activeLogId > 0L && openResult.target != com.example.service.OpenPasteTarget.NONE) {
            viewModelScope.launch(Dispatchers.IO) {
                draftEvalRepo.recordRedirectedToWhatsApp(activeLogId, cleanDraft)
            }
        }
        val notice = when (openResult.target) {
            com.example.service.OpenPasteTarget.WA_ME_PREFILLED ->
                "Teks disalin dan chat nomor tersebut dibuka dengan teks terisi. Tempel jika perlu lalu kirim."
            com.example.service.OpenPasteTarget.CONTENT_INTENT ->
                "Teks disalin dan chat asli dibuka. Tempel lalu kirim secara manual."
            com.example.service.OpenPasteTarget.WHATSAPP_APP ->
                "Teks disalin dan aplikasi tujuan dibuka. Tempel lalu kirim secara manual."
            com.example.service.OpenPasteTarget.NONE ->
                "Teks sudah disalin, tetapi aplikasi tujuan gagal dibuka."
        }
        _toastMessage.value = notice
        _manualReplyState.update { it.copy(warningMessage = notice, errorMessage = null) }
    }

    fun setLogFilter(filter: LogFilter) {
        _logFilter.value = filter
    }

    fun setLogSearchQuery(query: String) {
        _logSearchQuery.value = query
    }

    fun deleteLog(id: Long) {
        viewModelScope.launch { logRepo.deleteById(id) }
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            logRepo.clearAll()
            _toastMessage.value = "Seluruh riwayat berhasil dihapus."
        }
    }

    fun resetSimulator() {
        _simulatorState.value = SimulatorUiState.Idle
    }

    fun runSimulator(senderName: String, message: String) {
        val current = settings.value
        if (!current.isConfigured) {
            _simulatorState.value = SimulatorUiState.Error(
                "Atur API Key terlebih dahulu di halaman Pengaturan sebelum menjalankan simulasi."
            )
            return
        }
        val cleanMsg = message.trim()
        if (cleanMsg.isEmpty()) {
            _simulatorState.value = SimulatorUiState.Error("Tuliskan pesan uji terlebih dahulu.")
            return
        }
        val cleanSender = senderName.trim().ifBlank { "Budi Santoso" }

        viewModelScope.launch {
            _simulatorState.value = SimulatorUiState.Loading(current.detectedProvider.displayName)
            val mediaResult = IncomingMessageClassifier.inspectMessage(cleanMsg)
            if (mediaResult is MediaInspectionResult.MediaOnly) {
                val fixed = IncomingMessageClassifier.MEDIA_ONLY_REPLY_TEXT
                _simulatorState.value = SimulatorUiState.Success(
                    reply = fixed,
                    latencyMs = 1L,
                    modelId = "media_only"
                )
                logRepo.insert(
                    ReplyLogEntity(
                        packageName = MessageFilterEngine.PKG_WHATSAPP,
                        appLabel = "Simulasi WA",
                        senderName = cleanSender,
                        incomingMessage = cleanMsg,
                        replyMessage = fixed,
                        providerName = "Media",
                        modelId = "media_only",
                        status = LogStatus.SENT.name,
                        reason = "${mediaResult.count} media (${mediaResult.labelText}) tanpa keterangan",
                        latencyMs = 1L,
                        isSimulated = true
                    )
                )
                return@launch
            }
            val effectiveSimMsg = when (mediaResult) {
                is MediaInspectionResult.MediaWithCaption -> mediaResult.caption
                else -> cleanMsg
            }
            val simMediaPrompt = when (mediaResult) {
                is MediaInspectionResult.MediaWithCaption ->
                    IncomingMessageClassifier.buildMediaCaptionPromptSection(mediaResult)
                else -> ""
            }
            if (IncomingMessageClassifier.isLostReceipt(effectiveSimMsg)) {
                val fixed = IncomingMessageClassifier.LOST_RECEIPT_REPLY_TEXT
                _simulatorState.value = SimulatorUiState.Success(
                    reply = fixed,
                    latencyMs = 1L,
                    modelId = "struk_hilang"
                )
                logRepo.insert(
                    ReplyLogEntity(
                        packageName = MessageFilterEngine.PKG_WHATSAPP,
                        appLabel = "Simulasi WA",
                        senderName = cleanSender,
                        incomingMessage = cleanMsg,
                        replyMessage = fixed,
                        providerName = "Admin",
                        modelId = "struk_hilang",
                        status = LogStatus.SENT.name,
                        reason = "Struk/kode hilang",
                        latencyMs = 1L,
                        isSimulated = true
                    )
                )
                return@launch
            }
            val ticketDecision = container.serviceTicketRepository.evaluateMessage(
                message = effectiveSimMsg,
                enabled = current.serviceTicketEnabled,
                rawBaseUrl = current.serviceTicketBaseUrl
            )
            if (ticketDecision is ServiceTicketDecision.EscalateNoStatus) {
                _simulatorState.value = SimulatorUiState.Success(
                    reply = ticketDecision.replyText,
                    latencyMs = 1L,
                    modelId = "tickets.json"
                )
                logRepo.insert(
                    ReplyLogEntity(
                        packageName = MessageFilterEngine.PKG_WHATSAPP,
                        appLabel = "Simulasi WA",
                        senderName = cleanSender,
                        incomingMessage = cleanMsg,
                        replyMessage = ticketDecision.replyText,
                        providerName = "Tiket",
                        modelId = "tickets.json",
                        status = LogStatus.SENT.name,
                        reason = ticketDecision.logReason,
                        latencyMs = 1L,
                        isSimulated = true
                    )
                )
                return@launch
            }
            if (ticketDecision is ServiceTicketDecision.AskCodeFixed) {
                _simulatorState.value = SimulatorUiState.Success(
                    reply = ticketDecision.replyText,
                    latencyMs = 1L,
                    modelId = "minta_kode"
                )
                logRepo.insert(
                    ReplyLogEntity(
                        packageName = MessageFilterEngine.PKG_WHATSAPP,
                        appLabel = "Simulasi WA",
                        senderName = cleanSender,
                        incomingMessage = cleanMsg,
                        replyMessage = ticketDecision.replyText,
                        providerName = "Tiket",
                        modelId = "minta_kode",
                        status = LogStatus.SENT.name,
                        reason = ticketDecision.logReason,
                        latencyMs = 1L,
                        isSimulated = true
                    )
                )
                return@launch
            }
            val ticketPrompt = when (ticketDecision) {
                is ServiceTicketDecision.Found -> ticketDecision.promptSection
                is ServiceTicketDecision.FoundMultiple -> ticketDecision.promptSection
                else -> ""
            }
            val composedPrompt = withContext(Dispatchers.IO) {
                container.buildComposedPrompt(
                    settings = current,
                    incomingMessage = effectiveSimMsg,
                    serviceTicketContext = ticketPrompt,
                    mediaContext = simMediaPrompt
                )
            }
            val result = aiClient.generateReply(
                rawApiKey = current.apiKey,
                provider = current.detectedProvider,
                modelId = current.selectedModel,
                systemPrompt = composedPrompt,
                senderName = cleanSender,
                incomingMessage = effectiveSimMsg,
                replyLength = current.replyLength,
                systemPromptAlreadyComposed = true
            )
            result.onSuccess { res ->
                var cleanSimReply = OwnerHandoffManager.parseAndStripAiReply(res.replyText)
                    .cleanReply
                    .ifBlank { current.ownerHandoffReplyText }
                    .let(OwnerHandoffManager::stripAdminTagsOnly)
                val requiredLinks = when (ticketDecision) {
                    is ServiceTicketDecision.Found -> listOf(ticketDecision.trackingUrl)
                    is ServiceTicketDecision.FoundMultiple -> ticketDecision.trackingUrls
                    else -> emptyList()
                }
                val missingLinks = requiredLinks.filter { url ->
                    url.isNotBlank() && !cleanSimReply.contains(url, ignoreCase = true)
                }
                if (missingLinks.isNotEmpty()) {
                    cleanSimReply = "$cleanSimReply\n\nCek status servis:\n${missingLinks.joinToString("\n")}"
                }
                _simulatorState.value = SimulatorUiState.Success(
                    reply = cleanSimReply,
                    latencyMs = res.latencyMs,
                    modelId = res.modelId
                )
                logRepo.insert(
                    ReplyLogEntity(
                        packageName = MessageFilterEngine.PKG_WHATSAPP,
                        appLabel = "Simulasi WA",
                        senderName = cleanSender,
                        incomingMessage = cleanMsg,
                        replyMessage = cleanSimReply,
                        providerName = res.provider.shortName,
                        modelId = res.modelId,
                        status = LogStatus.SENT.name,
                        latencyMs = res.latencyMs,
                        isSimulated = true
                    )
                )
            }.onFailure { err ->
                val errMsg = err.message ?: "Gagal menghubungi AI."
                _simulatorState.value = SimulatorUiState.Error(errMsg)
                logRepo.insert(
                    ReplyLogEntity(
                        packageName = MessageFilterEngine.PKG_WHATSAPP,
                        appLabel = "Simulasi WA",
                        senderName = cleanSender,
                        incomingMessage = cleanMsg,
                        providerName = current.detectedProvider.shortName,
                        modelId = current.selectedModel,
                        status = LogStatus.FAILED.name,
                        reason = errMsg,
                        isSimulated = true
                    )
                )
            }
        }
    }

    private fun computeTodayStats(logs: List<ReplyLogEntity>, activeQueueCount: Int): TodayStats {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfDay = cal.timeInMillis
        val todayLogs = logs.filter { it.timestamp >= startOfDay }
        val sent = todayLogs.filter { LogStatus.fromString(it.status) == LogStatus.SENT }
        val skipped = todayLogs.count { LogStatus.fromString(it.status) == LogStatus.SKIPPED }
        val failed = todayLogs.count { LogStatus.fromString(it.status) == LogStatus.FAILED }
        val latencies = sent.map { it.latencyMs }.filter { it > 0L }
        val avg = if (latencies.isNotEmpty()) latencies.average().toLong() else 0L
        return TodayStats(
            sentCount = sent.size,
            skippedCount = skipped,
            failedCount = failed,
            pendingCount = activeQueueCount,
            avgLatencyMs = avg
        )
    }

    companion object {
        fun countUnresolvedNonGroupImportant(
            chats: List<ImportantChatEntity>,
            messages: List<ImportantChatMessageEntity>
        ): Int {
            val groupSenderKeys = messages
                .asSequence()
                .filter { it.isGroup }
                .map { it.senderKey }
                .toSet()
            return chats.count { chat ->
                ImportantChatStatus.fromString(chat.status) != ImportantChatStatus.SELESAI &&
                    !chat.senderKey.contains("|${ImportantChatRepository.GROUP_KEY_PREFIX}") &&
                    chat.senderKey !in groupSenderKeys &&
                    !MessageFilterEngine.isSystemNotificationTitle(chat.senderName)
            }
        }

        fun countUnreadNonGroupChats(threads: List<ImportantChatThread>): Int =
            threads.count {
                !it.isGroup &&
                    !MessageFilterEngine.isSystemNotificationTitle(it.senderName) &&
                    it.unreadCount > 0
            }

        fun filterThreadsForChatList(
            threads: List<ImportantChatThread>,
            listFilter: ChatListFilter,
            query: String,
            allowedContacts: List<com.example.model.AllowedContact> = emptyList(),
            customerStatusFilter: CustomerStatus? = null
        ): List<ImportantChatThread> {
            val q = query.trim().lowercase()
            return threads.filter { thread ->
                if (thread.isGroup || MessageFilterEngine.isSystemNotificationTitle(thread.senderName)) {
                    return@filter false
                }
                val matchesFilter = when (listFilter) {
                    ChatListFilter.ALL -> true
                    ChatListFilter.UNREAD -> thread.unreadCount > 0
                    ChatListFilter.IMPORTANT -> thread.isImportant
                }
                val matchedContact = AllowedContactHelper.findMatch(
                    identifier = thread.senderName,
                    allowedContacts = allowedContacts
                )
                val matchesCustomerStatus = if (customerStatusFilter == null) {
                    true
                } else {
                    matchedContact?.customerStatus == customerStatusFilter
                }
                val displayAlias = matchedContact?.displayName?.takeIf { it.isNotEmpty() } ?: thread.senderName
                val matchesQuery = q.isEmpty() ||
                    thread.senderName.lowercase().contains(q) ||
                    displayAlias.lowercase().contains(q) ||
                    thread.lastMessagePreview.lowercase().contains(q) ||
                    thread.lastMessageSenderName.lowercase().contains(q) ||
                    (matchedContact?.customerStatus?.label?.lowercase()?.contains(q) == true) ||
                    (thread.isImportant && (
                        thread.summary.lowercase().contains(q) ||
                            thread.highestCategory.label.lowercase().contains(q)
                        ))
                matchesFilter && matchesCustomerStatus && matchesQuery
            }
        }
    }
}

package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AiProviderDetector
import com.example.data.ApiKeyValidationResult
import com.example.data.CustomRulesManager
import com.example.data.SecureKeyStore
import com.example.data.ServiceTicketRepository
import com.example.model.AiModelOption
import com.example.model.AiProvider
import com.example.model.AllowedContact
import com.example.model.AppSettings
import com.example.model.DraftGreeting
import com.example.model.DraftSalutation
import com.example.model.GitHubSourceCategory
import com.example.model.GitHubSourceDocument
import com.example.model.GitHubSourceManifest
import com.example.model.GitHubSyncUiState
import com.example.model.PromptPreset
import com.example.model.PromptPresets
import com.example.model.CustomReplyProfile
import com.example.model.MessageKind
import com.example.model.ReplyActionType
import com.example.model.ReplyLength
import com.example.model.ReplyMode
import com.example.ui.components.CustomReplyProfileEditor
import com.example.ui.components.FullAutoGuardInfoBanner
import com.example.model.ReplyTemplateGroupValidationResult
import com.example.model.ReplyTemplateLocalState
import com.example.model.ReplyTemplateUiState
import com.example.model.ReplyTemplateValidationResult
import com.example.ui.components.AllowedContactsSection
import com.example.ui.components.BackgroundResilienceCard
import com.example.ui.components.BackupApiKeyCard
import com.example.ui.components.CreatePresetDialog
import com.example.ui.components.DeletePresetConfirmDialog
import com.example.ui.components.GitHubSourceCard
import com.example.ui.components.IncomingRecorderCard
import com.example.ui.components.OwnerHandoffCard
import com.example.ui.components.PolishDraftSettingsCard
import com.example.ui.components.PromptPresetsCard
import com.example.ui.components.RenamePresetDialog
import com.example.ui.components.ReplyTemplateShortcutCard
import com.example.ui.components.ReplyTemplatesScreen
import com.example.ui.components.ResetPresetConfirmDialog
import com.example.ui.components.SectionCard
import com.example.ui.components.UnsavedPresetChangesDialog
import com.example.ui.components.UnsavedPromptStickyBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.ServiceTicketCard
import com.example.ui.components.SettingsCategory
import com.example.ui.components.SettingsCategoryCard
import com.example.ui.components.ImportantChatShortcutCard
import com.example.ui.components.StatusPill
import com.example.ui.components.providerAccentColor
import com.example.viewmodel.BackupKeyTestUiState
import com.example.viewmodel.ModelFetchUiState
import com.example.viewmodel.ServiceTicketTestUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    modelFetchState: ModelFetchUiState,
    rulesError: String?,
    isKeystoreEncrypted: Boolean,
    isNotificationAccessGranted: Boolean,
    isForegroundServiceRunning: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    onSaveApiConfig: (apiKey: String, modelId: String) -> Unit,
    onClearApiKey: () -> Unit,
    onFetchModels: (apiKey: String) -> Unit,
    onSaveSystemPrompt: (String) -> Unit,
    onSavePresetPrompt: (presetId: String, prompt: String) -> Boolean = { _, prompt ->
        onSaveSystemPrompt(prompt)
        true
    },
    onResetPresetToDefault: (presetId: String) -> Boolean = { false },
    onCreateCustomPreset: (name: String, prompt: String) -> PromptPreset? = { _, _ -> null },
    onRenameCustomPreset: (presetId: String, newName: String) -> Boolean = { _, _ -> false },
    onDuplicatePreset: (presetId: String) -> PromptPreset? = { null },
    onDeleteCustomPreset: (presetId: String) -> Boolean = { false },
    onTogglePresetEnabled: (Boolean) -> Unit = {},
    onSaveCustomRulesText: (String) -> Unit,
    onToggleCustomRulesTextEnabled: (Boolean) -> Unit = {},
    onImportCustomRulesUri: (android.net.Uri) -> Unit,
    onToggleCustomRulesFileEnabled: (Boolean) -> Unit,
    onClearCustomRulesFile: () -> Unit,
    onDismissRulesError: () -> Unit,
    onToggleIgnoreGroups: (Boolean) -> Unit,
    onToggleAntiLoop: (Boolean) -> Unit,
    onSetReplyDelaySeconds: (Int) -> Unit,
    onSetCooldownSeconds: (Int) -> Unit,
    onSetReplyLength: (ReplyLength) -> Unit,
    onSetExcludedContacts: (String) -> Unit,
    onSetReplyMode: (ReplyMode) -> Unit = {},
    onToggleAutoDraftInManualMode: (Boolean) -> Unit = {},
    onSelectCustomReplyProfile: (String) -> Unit = {},
    onCreateCustomReplyProfile: (name: String, rules: Map<MessageKind, ReplyActionType>) -> CustomReplyProfile? = { _, _ -> null },
    onUpdateCustomReplyProfile: (profileId: String, newName: String?, rules: Map<MessageKind, ReplyActionType>?) -> Boolean = { _, _, _ -> false },
    onDeleteCustomReplyProfile: (profileId: String) -> Boolean = { false },
    onDismissFullAutoGuardInfo: () -> Unit = {},
    draftEvaluationCount: Int = 0,
    onOpenDraftLogs: () -> Unit = {},
    onToggleWaPersonal: (Boolean) -> Unit,
    onToggleWaBusiness: (Boolean) -> Unit,
    onClearAllLogs: () -> Unit,
    githubManifest: GitHubSourceManifest? = null,
    githubDocuments: List<GitHubSourceDocument> = emptyList(),
    githubSyncState: GitHubSyncUiState = GitHubSyncUiState(),
    onToggleGitHubEnabled: (Boolean) -> Unit = {},
    onToggleGitHubAutoIncludeNew: (Boolean) -> Unit = {},
    onSyncGitHub: (repoUrl: String, branch: String, token: String) -> Unit = { _, _, _ -> },
    onToggleGitHubFileSelection: (path: String, selected: Boolean) -> Unit = { _, _ -> },
    onSelectAllGitHubCategory: (GitHubSourceCategory, Boolean) -> Unit = { _, _ -> },
    onClearGitHubLocalData: () -> Unit = {},
    onDismissGitHubMessages: () -> Unit = {},
    backupModelFetchState: ModelFetchUiState = ModelFetchUiState(),
    backupTestState: BackupKeyTestUiState = BackupKeyTestUiState(),
    onSaveBackupApiConfig: (apiKey: String, modelId: String) -> Unit = { _, _ -> },
    onClearBackupApiKey: () -> Unit = {},
    onFetchBackupModels: (apiKey: String) -> Unit = {},
    onTestBackupApiKey: (apiKey: String, modelId: String) -> Unit = { _, _ -> },
    onToggleOwnerHandoffEnabled: (Boolean) -> Unit = {},
    onSelectOwnerHandoffPauseMinutes: (Int) -> Unit = {},
    onSaveOwnerHandoffConfig: (phrases: String, replyText: String) -> Unit = { _, _ -> },
    onSelectPolishDefaultGreeting: (DraftGreeting) -> Unit = {},
    onSelectPolishDefaultSalutation: (DraftSalutation) -> Unit = {},
    onSavePolishAiRule: (String) -> Unit = {},
    onResetPolishAiRule: () -> Unit = {},
    serviceTicketTestState: ServiceTicketTestUiState = ServiceTicketTestUiState(),
    onToggleServiceTicketEnabled: (Boolean) -> Unit = {},
    onSaveServiceTicketBaseUrl: (String) -> Unit = {},
    onTestServiceTicketConnection: (String) -> Unit = {},
    unresolvedImportantCount: Int = 0,
    onOpenImportantChats: () -> Unit = {},
    onToggleOnlyAllowed: (Boolean) -> Unit = {},
    onAddAllowedContact: (identifier: String, alias: String) -> Boolean = { _, _ -> false },
    onUpdateAllowedContact: (oldIdentifier: String, newIdentifier: String, newAlias: String) -> Boolean = { _, _, _ -> false },
    onRemoveAllowedContact: (identifier: String) -> Unit = {},
    onSaveContact: (contact: AllowedContact, editingKey: String?) -> Result<AllowedContact> = { contact, editingKey ->
        val ok = if (editingKey.isNullOrBlank()) {
            onAddAllowedContact(contact.identifier, contact.alias)
        } else {
            onUpdateAllowedContact(editingKey, contact.identifier, contact.alias)
        }
        if (ok) Result.success(contact) else Result.failure(IllegalArgumentException("Gagal menyimpan kontak."))
    },
    onRemoveContactByKey: (String) -> Unit = onRemoveAllowedContact,
    onExportContactsBackup: (Context) -> Unit = {},
    onImportContactsBackupUri: (android.net.Uri) -> Unit = {},
    incomingRecordCount: Int = 0,
    onToggleRecordIncoming: (Boolean) -> Unit = {},
    onExportIncomingRecords: (Context, Boolean) -> Unit = { _, _ -> },
    onClearIncomingRecords: () -> Unit = {},
    replyTemplateState: ReplyTemplateLocalState = ReplyTemplateLocalState(),
    replyTemplateUiState: ReplyTemplateUiState = ReplyTemplateUiState(),
    onAddReplyTemplate: (id: String, title: String, reply: String, enabled: Boolean, groupId: String?) -> ReplyTemplateValidationResult = { _, _, _, _, _ ->
        ReplyTemplateValidationResult(isValid = false)
    },
    onUpdateReplyTemplate: (originalId: String, newId: String, title: String, reply: String, enabled: Boolean, groupId: String?) -> ReplyTemplateValidationResult = { _, _, _, _, _, _ ->
        ReplyTemplateValidationResult(isValid = false)
    },
    onToggleReplyTemplateEnabled: (id: String, enabled: Boolean) -> Unit = { _, _ -> },
    onDeleteReplyTemplate: (id: String) -> Unit = {},
    onDuplicateReplyTemplate: (id: String) -> Unit = {},
    onMoveReplyTemplatesToGroup: (templateIds: Set<String>, targetGroupId: String?) -> Unit = { _, _ -> },
    onAddReplyTemplateGroup: (name: String) -> ReplyTemplateGroupValidationResult = {
        ReplyTemplateGroupValidationResult(isValid = false)
    },
    onRenameReplyTemplateGroup: (groupId: String, newName: String) -> ReplyTemplateGroupValidationResult = { _, _ ->
        ReplyTemplateGroupValidationResult(isValid = false)
    },
    onMoveReplyTemplateGroup: (groupId: String, moveUp: Boolean) -> Unit = { _, _ -> },
    onDeleteReplyTemplateGroup: (groupId: String) -> Unit = {},
    onSyncReplyTemplates: () -> Unit = {},
    onPushReplyTemplates: (forceOverwrite: Boolean) -> Unit = {},
    onUseGitHubTemplatesVersion: () -> Unit = {},
    onDismissReplyTemplateConflict: () -> Unit = {},
    onDismissReplyTemplateMessages: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var draftKey by rememberSaveable { mutableStateOf("") }
    var showKey by rememberSaveable { mutableStateOf(false) }
    var draftModel by rememberSaveable(settings.selectedModel) { mutableStateOf(settings.selectedModel) }
    var selectedPresetId by rememberSaveable { mutableStateOf(settings.activePresetId) }
    var draftPrompt by rememberSaveable {
        mutableStateOf(
            settings.promptPresets.firstOrNull { it.id == settings.activePresetId }?.prompt
                ?: settings.systemPrompt
        )
    }
    var draftRulesText by rememberSaveable(settings.customRulesText) { mutableStateOf(settings.customRulesText) }
    var draftExcluded by rememberSaveable(settings.excludedContacts) { mutableStateOf(settings.excludedContacts) }
    var sliderDelay by remember(settings.replyDelaySeconds) {
        mutableFloatStateOf(settings.replyDelaySeconds.toFloat())
    }
    var sliderCooldown by remember(settings.cooldownSeconds) {
        mutableFloatStateOf(settings.cooldownSeconds.toFloat())
    }

    var showModelPicker by remember { mutableStateOf(false) }
    var showResetLogsDialog by remember { mutableStateOf(false) }
    var showComposedPreview by rememberSaveable { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var showReplyTemplates by rememberSaveable { mutableStateOf(false) }
    var pendingReplyMode by remember { mutableStateOf<ReplyMode?>(null) }
    var showCreatePresetDialog by remember { mutableStateOf(false) }
    var renamingPreset by remember { mutableStateOf<PromptPreset?>(null) }
    var resettingPreset by remember { mutableStateOf<PromptPreset?>(null) }
    var deletingPreset by remember { mutableStateOf<PromptPreset?>(null) }
    var pendingUnsavedAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val selectedPreset = remember(settings.promptPresets, selectedPresetId) {
        settings.promptPresets.firstOrNull { it.id == selectedPresetId }
            ?: settings.promptPresets.firstOrNull { it.id == settings.activePresetId }
            ?: settings.promptPresets.first()
    }
    val isPromptDirty = draftPrompt.trim() != selectedPreset.prompt.trim()

    LaunchedEffect(settings.promptPresets, settings.activePresetId) {
        if (settings.promptPresets.none { it.id == selectedPresetId }) {
            val fallback = settings.promptPresets.firstOrNull { it.id == settings.activePresetId }
                ?: settings.promptPresets.first()
            selectedPresetId = fallback.id
            draftPrompt = fallback.prompt
        }
    }

    fun guardUnsavedPrompt(action: () -> Unit) {
        if (selectedCategory == SettingsCategory.RULES_DATA && isPromptDirty) {
            pendingUnsavedAction = action
        } else {
            action()
        }
    }

    fun saveCurrentDraft(): Boolean {
        val clean = draftPrompt.trim()
        if (clean.isEmpty()) return false
        val ok = onSavePresetPrompt(selectedPreset.id, clean)
        if (ok) {
            draftPrompt = clean
        }
        return ok
    }

    BackHandler(enabled = showReplyTemplates || selectedCategory != null) {
        if (showReplyTemplates) {
            showReplyTemplates = false
        } else {
            guardUnsavedPrompt { selectedCategory = null }
        }
    }

    val rulesFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportCustomRulesUri(uri)
        }
    }

    val contactsBackupPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportContactsBackupUri(uri)
        }
    }

    val hasSavedKey = settings.apiKey.isNotBlank()
    val savedMaskedKey = remember(settings.apiKey) { SecureKeyStore.maskApiKey(settings.apiKey) }
    val savedProvider = remember(settings.apiKey) { SecureKeyStore.resolveProvider(settings.apiKey) }
    val normalizedDraftKey = remember(draftKey) { SecureKeyStore.normalizeApiKey(draftKey) }
    val keyValidation = remember(draftKey) { SecureKeyStore.validateApiKeyFormat(draftKey) }
    val isDraftWhitespaceOnly = draftKey.isNotEmpty() && normalizedDraftKey.isEmpty()
    val isDraftInvalid = normalizedDraftKey.isNotEmpty() && !keyValidation.isValid
    val detectedProvider = remember(normalizedDraftKey, settings.apiKey) {
        if (normalizedDraftKey.isNotEmpty()) {
            SecureKeyStore.resolveProvider(normalizedDraftKey)
        } else {
            SecureKeyStore.resolveProvider(settings.apiKey)
        }
    }
    val isDraftAqGemini = remember(normalizedDraftKey, settings.apiKey) {
        if (normalizedDraftKey.isNotEmpty()) {
            normalizedDraftKey.startsWith("AQ.")
        } else {
            settings.apiKey.startsWith("AQ.")
        }
    }
    val availableModels = remember(detectedProvider, modelFetchState.models, modelFetchState.provider) {
        if (modelFetchState.models.isNotEmpty() && modelFetchState.provider == detectedProvider) {
            modelFetchState.models
        } else {
            AiProviderDetector.defaultModelsFor(detectedProvider)
        }
    }

    LaunchedEffect(settings.apiKey) {
        if (settings.apiKey.isNotBlank() && normalizedDraftKey == settings.apiKey) {
            draftKey = ""
            showKey = false
        }
    }

    LaunchedEffect(detectedProvider) {
        if (detectedProvider != AiProvider.UNKNOWN) {
            val defaultModel = detectedProvider.defaultFastModel
            val currentLooksValidForProvider = availableModels.any { it.id == draftModel }
            if (draftModel.isBlank() || !currentLooksValidForProvider) {
                draftModel = defaultModel
            }
        }
    }

    val composedPromptPreview = remember(
        draftPrompt,
        draftRulesText,
        settings.presetEnabled,
        settings.customRulesTextEnabled,
        settings.customRulesFileContent,
        settings.customRulesFileName,
        settings.customRulesFileEnabled,
        settings.replyLength
    ) {
        CustomRulesManager.composeSystemPrompt(
            systemPrompt = draftPrompt,
            customRulesText = draftRulesText,
            customRulesFileContent = settings.customRulesFileContent,
            customRulesFileName = settings.customRulesFileName,
            customRulesFileEnabled = settings.customRulesFileEnabled,
            replyLength = settings.replyLength,
            presetEnabled = settings.presetEnabled,
            customRulesTextEnabled = settings.customRulesTextEnabled
        )
    }

    if (showModelPicker && detectedProvider != AiProvider.UNKNOWN) {
        ModelPickerBottomSheet(
            provider = detectedProvider,
            models = availableModels,
            selectedModel = draftModel,
            onSelect = { modelId ->
                draftModel = modelId
                showModelPicker = false
            },
            onDismiss = { showModelPicker = false }
        )
    }

    if (showResetLogsDialog) {
        AlertDialog(
            onDismissRequest = { showResetLogsDialog = false },
            title = { Text(stringResource(R.string.history_clear_confirm_title)) },
            text = { Text(stringResource(R.string.history_clear_confirm_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllLogs()
                        showResetLogsDialog = false
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_clear_all),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetLogsDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showCreatePresetDialog) {
        CreatePresetDialog(
            existingPresets = settings.promptPresets,
            onConfirm = { name, prompt ->
                val created = onCreateCustomPreset(name, prompt)
                if (created != null) {
                    selectedPresetId = created.id
                    draftPrompt = created.prompt
                    showCreatePresetDialog = false
                    true
                } else {
                    false
                }
            },
            onDismiss = { showCreatePresetDialog = false }
        )
    }

    renamingPreset?.let { presetToRename ->
        RenamePresetDialog(
            preset = presetToRename,
            existingPresets = settings.promptPresets,
            onConfirm = { newName ->
                val ok = onRenameCustomPreset(presetToRename.id, newName)
                if (ok) {
                    renamingPreset = null
                }
                ok
            },
            onDismiss = { renamingPreset = null }
        )
    }

    resettingPreset?.let { presetToReset ->
        ResetPresetConfirmDialog(
            preset = presetToReset,
            onConfirm = {
                val ok = onResetPresetToDefault(presetToReset.id)
                if (ok && selectedPreset.id == presetToReset.id) {
                    draftPrompt = PromptPresets.defaultById(presetToReset.id)?.prompt ?: draftPrompt
                }
                resettingPreset = null
            },
            onDismiss = { resettingPreset = null }
        )
    }

    deletingPreset?.let { presetToDelete ->
        DeletePresetConfirmDialog(
            preset = presetToDelete,
            onConfirm = {
                val wasSelected = selectedPreset.id == presetToDelete.id
                val ok = onDeleteCustomPreset(presetToDelete.id)
                if (ok && wasSelected) {
                    val friendly = settings.promptPresets.firstOrNull {
                        it.id == PromptPresets.DEFAULT_ACTIVE_ID
                    } ?: PromptPresets.defaults.first()
                    selectedPresetId = friendly.id
                    draftPrompt = friendly.prompt
                }
                deletingPreset = null
            },
            onDismiss = { deletingPreset = null }
        )
    }

    pendingUnsavedAction?.let { nextAction ->
        UnsavedPresetChangesDialog(
            presetTitle = selectedPreset.title,
            canSave = draftPrompt.isNotBlank(),
            onSave = {
                if (saveCurrentDraft()) {
                    pendingUnsavedAction = null
                    nextAction()
                }
            },
            onDiscard = {
                draftPrompt = selectedPreset.prompt
                pendingUnsavedAction = null
                nextAction()
            },
            onCancel = { pendingUnsavedAction = null }
        )
    }

    val aiSummary = when {
        !hasSavedKey -> "Key belum diisi"
        settings.hasBackupConfigured -> "${savedProvider.shortName} · ${settings.selectedModel.ifBlank { savedProvider.defaultFastModel }} + cadangan"
        else -> "${savedProvider.shortName} · ${settings.selectedModel.ifBlank { savedProvider.defaultFastModel }}"
    }
    val hasAnyActiveRules = remember(settings, githubManifest) {
        CustomRulesManager.hasAnyActiveRules(settings, githubManifest)
    }
    val noActiveRulesLabel = stringResource(R.string.rules_none_active_warning)
    val rulesParts = buildList {
        if (!hasAnyActiveRules) add(noActiveRulesLabel)
        if (settings.githubSourceEnabled) add("GitHub aktif")
        if (replyTemplateState.hasUnsentChanges) add("Templat belum dikirim")
        else if (replyTemplateState.templates.isNotEmpty()) add("${replyTemplateState.templates.size} templat")
        if (settings.hasActiveFileRules) add("File aturan aktif")
        add("Data servis ${if (settings.serviceTicketEnabled) "ON" else "OFF"}")
    }
    val rulesSummary = rulesParts.joinToString(" · ")
    val activeAppsSummary = when {
        settings.waPersonalEnabled && settings.waBusinessEnabled -> "WA & WA Business"
        settings.waPersonalEnabled -> "WA Personal"
        settings.waBusinessEnabled -> "WA Business"
        else -> "Tidak ada aplikasi aktif"
    }
    val modePrefix = "${settings.activeModeDisplayLabel} · "
    val repliesSummary = "$modePrefix$activeAppsSummary · jeda ${settings.replyDelaySeconds} dtk"
    val adminSummary = buildString {
        if (unresolvedImportantCount > 0) {
            append("$unresolvedImportantCount chat belum selesai · ")
        }
        append("Handoff ${if (settings.ownerHandoffEnabled) "ON" else "OFF"}")
    }
    val systemWarning = !isNotificationAccessGranted || !isIgnoringBatteryOptimizations
    val systemSummary = when {
        !isNotificationAccessGranted -> "Akses notifikasi belum aktif"
        !isIgnoringBatteryOptimizations -> "Optimasi baterai masih aktif"
        isKeystoreEncrypted -> "Latar belakang siap · Terenkripsi"
        else -> "Latar belakang siap"
    }

    if (showReplyTemplates) {
        ReplyTemplatesScreen(
            settings = settings,
            templateState = replyTemplateState,
            uiState = replyTemplateUiState,
            onBack = { showReplyTemplates = false },
            onAddTemplate = onAddReplyTemplate,
            onUpdateTemplate = onUpdateReplyTemplate,
            onToggleEnabled = onToggleReplyTemplateEnabled,
            onDeleteTemplate = onDeleteReplyTemplate,
            onDuplicateTemplate = onDuplicateReplyTemplate,
            onMoveTemplatesToGroup = onMoveReplyTemplatesToGroup,
            onAddGroup = onAddReplyTemplateGroup,
            onRenameGroup = onRenameReplyTemplateGroup,
            onMoveGroup = onMoveReplyTemplateGroup,
            onDeleteGroup = onDeleteReplyTemplateGroup,
            onSync = onSyncReplyTemplates,
            onPush = { onPushReplyTemplates(false) },
            onUseGitHubVersion = onUseGitHubTemplatesVersion,
            onOverwriteWithPhone = { onPushReplyTemplates(true) },
            onDismissConflict = onDismissReplyTemplateConflict,
            onDismissMessages = onDismissReplyTemplateMessages,
            modifier = modifier
        )
        return
    }

    AnimatedContent(
        targetState = selectedCategory,
        transitionSpec = {
            fadeIn(animationSpec = tween(160)) togetherWith fadeOut(animationSpec = tween(120))
        },
        modifier = modifier.fillMaxSize(),
        label = "settings_category_content"
    ) { category ->
        if (category == null) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("settings_category_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }

                item {
                    SettingsCategoryCard(
                        category = SettingsCategory.AI,
                        statusSummary = aiSummary,
                        isWarning = !hasSavedKey,
                        onClick = { selectedCategory = SettingsCategory.AI }
                    )
                }

                item {
                    SettingsCategoryCard(
                        category = SettingsCategory.RULES_DATA,
                        statusSummary = rulesSummary,
                        isWarning = !hasAnyActiveRules || (
                            settings.serviceTicketEnabled &&
                                ServiceTicketRepository.validateAndNormalizeBaseUrl(settings.serviceTicketBaseUrl).isFailure
                            ),
                        onClick = { selectedCategory = SettingsCategory.RULES_DATA }
                    )
                }

                item {
                    SettingsCategoryCard(
                        category = SettingsCategory.REPLIES,
                        statusSummary = repliesSummary,
                        isWarning = !settings.waPersonalEnabled && !settings.waBusinessEnabled,
                        onClick = { selectedCategory = SettingsCategory.REPLIES }
                    )
                }

                item {
                    SettingsCategoryCard(
                        category = SettingsCategory.ADMIN,
                        statusSummary = adminSummary,
                        isWarning = unresolvedImportantCount > 0,
                        onClick = { selectedCategory = SettingsCategory.ADMIN }
                    )
                }

                item {
                    SettingsCategoryCard(
                        category = SettingsCategory.SYSTEM,
                        statusSummary = systemSummary,
                        isWarning = systemWarning,
                        onClick = { selectedCategory = SettingsCategory.SYSTEM }
                    )
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
            ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("settings_subpage_${category.id}"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { guardUnsavedPrompt { selectedCategory = null } },
                            modifier = Modifier.testTag("settings_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Kembali ke daftar pengaturan",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = category.title,
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = category.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (category == SettingsCategory.AI) {
        // Section 1: API Key & Auto-Detect Provider/Model
        item {
            SectionCard {
                SectionHeader(
                    title = stringResource(R.string.settings_section_api),
                    icon = Icons.Filled.Key
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("api_key_status_indicator"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (hasSavedKey) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (hasSavedKey) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (hasSavedKey) Icons.Filled.Lock else Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = if (hasSavedKey) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (hasSavedKey) {
                                    "Status: Terpasang (${savedProvider.displayName})"
                                } else {
                                    "Status: Belum diatur"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (hasSavedKey) {
                                    val storageText = if (isKeystoreEncrypted) "Android Keystore" else "Mode privat lokal"
                                    "Kunci: $savedMaskedKey · $storageText"
                                } else {
                                    "Tambahkan API Key valid (termasuk Gemini berawalan AQ.…) untuk mulai membalas."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            text = if (hasSavedKey) "Aktif" else "Kosong",
                            containerColor = if (hasSavedKey) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            contentColor = if (hasSavedKey) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = draftKey,
                    onValueChange = { draftKey = it },
                    label = {
                        Text(
                            if (hasSavedKey) "Ganti API Key AI" else stringResource(R.string.settings_api_key_label)
                        )
                    },
                    placeholder = { Text("AIza…, AQ.…, sk-…, gsk_…, xai-…, sk-ant-…") },
                    singleLine = true,
                    isError = isDraftInvalid || isDraftWhitespaceOnly,
                    textStyle = MaterialTheme.typography.labelMedium,
                    visualTransformation = if (showKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    supportingText = {
                        val message = when {
                            isDraftWhitespaceOnly -> "API Key tidak boleh hanya berisi spasi."
                            isDraftInvalid && keyValidation is ApiKeyValidationResult.Invalid -> keyValidation.message
                            keyValidation is ApiKeyValidationResult.Valid -> {
                                val aqSuffix = if (normalizedDraftKey.startsWith("AQ.")) " (format AQ.)" else ""
                                "Format valid · ${keyValidation.provider.displayName}$aqSuffix"
                            }
                            hasSavedKey -> "Biarkan kosong jika tidak ingin mengganti kunci tersimpan."
                            else -> "API Key tidak boleh kosong."
                        }
                        val tint = when {
                            isDraftInvalid || isDraftWhitespaceOnly -> MaterialTheme.colorScheme.error
                            keyValidation is ApiKeyValidationResult.Valid -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            text = message,
                            color = tint,
                            modifier = Modifier.testTag("api_key_validation_message")
                        )
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clipText = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                                    if (!clipText.isNullOrBlank()) {
                                        draftKey = SecureKeyStore.normalizeApiKey(clipText)
                                    }
                                },
                                modifier = Modifier.testTag("paste_api_key_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentPaste,
                                    contentDescription = stringResource(R.string.cd_paste_key),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = { showKey = !showKey },
                                modifier = Modifier.testTag("toggle_api_key_visibility")
                            ) {
                                Icon(
                                    imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_visibility),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("api_key_input")
                )

                val accent = providerAccentColor(detectedProvider)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (detectedProvider != AiProvider.UNKNOWN) {
                        accent.copy(alpha = 0.11f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (detectedProvider != AiProvider.UNKNOWN) {
                            accent.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = if (detectedProvider != AiProvider.UNKNOWN) {
                                accent
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    normalizedDraftKey.isEmpty() && !hasSavedKey ->
                                        stringResource(R.string.settings_provider_empty)
                                    detectedProvider == AiProvider.UNKNOWN ->
                                        stringResource(R.string.settings_provider_unknown)
                                    isDraftAqGemini ->
                                        "${stringResource(R.string.settings_provider_detected)}: ${detectedProvider.displayName} (format AQ.)"
                                    else ->
                                        "${stringResource(R.string.settings_provider_detected)}: ${detectedProvider.displayName}"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (detectedProvider != AiProvider.UNKNOWN) {
                                    accent
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Text(
                                text = "Mendukung: Gemini (AIza… / AQ.…), OpenAI (sk-…), Groq (gsk_…), xAI (xai-…), Anthropic (sk-ant-…)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = detectedProvider != AiProvider.UNKNOWN) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { showModelPicker = true }
                                .testTag("open_model_picker_button"),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.settings_model_label),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = draftModel.ifBlank { detectedProvider.defaultFastModel },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (AiProviderDetector.isFastModelId(draftModel)) {
                                        StatusPill(
                                            text = stringResource(R.string.settings_model_recommended),
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { onFetchModels(normalizedDraftKey.ifEmpty { settings.apiKey }) },
                            enabled = !modelFetchState.isLoading && (keyValidation.isValid || (normalizedDraftKey.isEmpty() && hasSavedKey)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("fetch_models_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (modelFetchState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_fetching_models))
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.CloudDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_fetch_models))
                            }
                        }

                        if (!modelFetchState.message.isNullOrBlank() && modelFetchState.provider == detectedProvider) {
                            Text(
                                text = modelFetchState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (modelFetchState.isError) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (hasSavedKey || draftKey.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                draftKey = ""
                                draftModel = ""
                                showKey = false
                                onClearApiKey()
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("clear_api_key_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Clear,
                                contentDescription = stringResource(R.string.cd_clear_key),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (keyValidation is ApiKeyValidationResult.Valid) {
                                onSaveApiConfig(keyValidation.normalizedKey, draftModel)
                            }
                        },
                        enabled = keyValidation.isValid,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_api_key_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_save_key))
                    }
                }

                Text(
                    text = stringResource(R.string.settings_api_storage_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Section 1b: Optional Backup API Key
        item {
            BackupApiKeyCard(
                settings = settings,
                modelFetchState = backupModelFetchState,
                testState = backupTestState,
                isKeystoreEncrypted = isKeystoreEncrypted,
                onSaveBackupConfig = onSaveBackupApiConfig,
                onClearBackupKey = onClearBackupApiKey,
                onFetchBackupModels = onFetchBackupModels,
                onTestBackupKey = onTestBackupApiKey
            )
        }

        // Panjang Balasan AI (dipindahkan dari bagian Filter ke kategori AI)
        item {
            SectionCard {
                SectionHeader(
                    title = stringResource(R.string.settings_reply_length_title),
                    icon = Icons.Filled.AutoAwesome
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ReplyLength.entries.forEachIndexed { index, len ->
                        val label = when (len) {
                            ReplyLength.SHORT -> stringResource(R.string.length_short)
                            ReplyLength.NORMAL -> stringResource(R.string.length_normal)
                            ReplyLength.DETAILED -> stringResource(R.string.length_detailed)
                        }
                        SegmentedButton(
                            selected = settings.replyLength == len,
                            onClick = { onSetReplyLength(len) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ReplyLength.entries.size
                            ),
                            modifier = Modifier.testTag("reply_length_${len.name.lowercase()}")
                        ) {
                            Text(label, maxLines = 1)
                        }
                    }
                }
            }
        }
                }

                if (category == SettingsCategory.RULES_DATA) {
        if (!hasAnyActiveRules) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("no_active_rules_warning"),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.rules_none_active_warning),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = stringResource(R.string.rules_none_active_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                            )
                        }
                    }
                }
            }
        }

        // Section 2: Personality Instruction Presets
        item {
            PromptPresetsCard(
                presets = settings.promptPresets,
                selectedPresetId = selectedPreset.id,
                activePresetId = settings.activePresetId,
                draftPrompt = draftPrompt,
                isDirty = isPromptDirty,
                presetEnabled = settings.presetEnabled,
                onTogglePresetEnabled = onTogglePresetEnabled,
                onSelectPreset = { target ->
                    if (target.id != selectedPreset.id) {
                        guardUnsavedPrompt {
                            selectedPresetId = target.id
                            draftPrompt = target.prompt
                        }
                    }
                },
                onDraftChange = { draftPrompt = it },
                onSave = { saveCurrentDraft() },
                onAddPresetClick = {
                    guardUnsavedPrompt { showCreatePresetDialog = true }
                },
                onResetClick = { target -> resettingPreset = target },
                onRenameClick = { target -> renamingPreset = target },
                onDuplicateClick = { target ->
                    guardUnsavedPrompt {
                        val copy = onDuplicatePreset(target.id)
                        if (copy != null) {
                            selectedPresetId = copy.id
                            draftPrompt = copy.prompt
                        }
                    }
                },
                onDeleteClick = { target -> deletingPreset = target }
            )
        }

        // Section 3: Custom AI Rules (Free text + SAF .md/.txt import)
        item {
            SectionCard {
                SectionHeader(
                    title = stringResource(R.string.rules_section_title),
                    icon = Icons.Outlined.Rule
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = stringResource(R.string.rules_priority_banner),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }

                // Imported .md/.txt file block
                if (settings.customRulesFileContent.isNotBlank()) {
                    val wordCount = remember(settings.customRulesFileContent) {
                        settings.customRulesFileContent.split(Regex("\\s+")).count { it.isNotBlank() }
                    }
                    val lineCount = remember(settings.customRulesFileContent) {
                        settings.customRulesFileContent.lines().size
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Description,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = settings.customRulesFileName.ifBlank { "aturan.md" },
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$lineCount baris · $wordCount kata",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = settings.customRulesFileEnabled,
                                    onCheckedChange = onToggleCustomRulesFileEnabled,
                                    modifier = Modifier.testTag("switch_rules_file_enabled")
                                )
                            }

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 120.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Text(
                                    text = settings.customRulesFileContent.take(800),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .padding(10.dp)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { rulesFilePicker.launch(CustomRulesManager.supportedMimeTypes) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("replace_rules_file_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.UploadFile,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.rules_replace_btn), maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onClearCustomRulesFile,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("remove_rules_file_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(R.string.rules_remove_btn),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = { rulesFilePicker.launch(CustomRulesManager.supportedMimeTypes) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("import_rules_file_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.rules_import_btn))
                    }
                }

                AnimatedVisibility(visible = !rulesError.isNullOrBlank()) {
                    if (!rulesError.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = rulesError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = onDismissRulesError) {
                                    Icon(
                                        imageVector = Icons.Filled.Clear,
                                        contentDescription = stringResource(R.string.action_close),
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.rules_file_limit_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.rules_text_enable_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.rules_text_enable_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.customRulesTextEnabled,
                        onCheckedChange = onToggleCustomRulesTextEnabled,
                        modifier = Modifier.testTag("switch_custom_rules_text_enabled")
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (settings.customRulesTextEnabled) 1f else 0.48f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = draftRulesText,
                        onValueChange = { draftRulesText = it },
                        label = { Text(stringResource(R.string.rules_text_label)) },
                        placeholder = { Text(stringResource(R.string.rules_text_hint)) },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_rules_text_input")
                    )

                    Button(
                        onClick = { onSaveCustomRulesText(draftRulesText) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_custom_rules_text_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.rules_save_text))
                    }
                }

                TextButton(
                    onClick = { showComposedPreview = !showComposedPreview },
                    modifier = Modifier.testTag("toggle_composed_prompt_preview")
                ) {
                    Icon(
                        imageVector = if (showComposedPreview) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (showComposedPreview) {
                            stringResource(R.string.rules_preview_hide)
                        } else {
                            stringResource(R.string.rules_preview_composed)
                        }
                    )
                }

                AnimatedVisibility(visible = showComposedPreview) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = composedPromptPreview,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        )
                    }
                }
            }
        }

        // Section 3b: GitHub Sources (rules/, skills/, knowledge/)
        item {
            GitHubSourceCard(
                settings = settings,
                manifest = githubManifest,
                documents = githubDocuments,
                syncState = githubSyncState,
                onToggleEnabled = onToggleGitHubEnabled,
                onToggleAutoIncludeNew = onToggleGitHubAutoIncludeNew,
                onSync = onSyncGitHub,
                onToggleFileSelection = onToggleGitHubFileSelection,
                onSelectAllCategory = onSelectAllGitHubCategory,
                onClearLocalData = onClearGitHubLocalData,
                onDismissMessages = onDismissGitHubMessages
            )
        }

        // Section 3b-1: Templat Balasan (templates/balasan.json)
        item {
            ReplyTemplateShortcutCard(
                templateState = replyTemplateState,
                onOpenTemplates = { showReplyTemplates = true }
            )
        }

        // Section 3b-2: Alamat data servis (tickets.json)
        item {
            ServiceTicketCard(
                settings = settings,
                testState = serviceTicketTestState,
                onToggleEnabled = onToggleServiceTicketEnabled,
                onSaveBaseUrl = onSaveServiceTicketBaseUrl,
                onTestConnection = onTestServiceTicketConnection
            )
        }
                }

                if (category == SettingsCategory.ADMIN) {
        // Section 3c: Serahkan ke owner
        item {
            OwnerHandoffCard(
                settings = settings,
                onToggleEnabled = onToggleOwnerHandoffEnabled,
                onSelectPauseMinutes = onSelectOwnerHandoffPauseMinutes,
                onSaveConfig = onSaveOwnerHandoffConfig
            )
        }

        item {
            ImportantChatShortcutCard(
                unresolvedCount = unresolvedImportantCount,
                onOpenImportantChats = onOpenImportantChats
            )
        }

        item {
            PolishDraftSettingsCard(
                settings = settings,
                onSelectDefaultGreeting = onSelectPolishDefaultGreeting,
                onSelectDefaultSalutation = onSelectPolishDefaultSalutation,
                onSaveRule = onSavePolishAiRule,
                onResetRule = onResetPolishAiRule
            )
        }
                }

                if (category == SettingsCategory.REPLIES) {
        // Section: Mode Balasan (Otomatis / Manual)
        item {
            SectionCard {
                SectionHeader(
                    title = "Mode Balasan",
                    icon = Icons.Outlined.ChatBubbleOutline
                )
                Text(
                    text = "Pilih cara bot menangani pesan masuk. Mengganti mode atau setelan aktif akan membatalkan antrean kirim yang tertunda.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!settings.fullAutoGuardInfoDismissed) {
                    FullAutoGuardInfoBanner(onDismiss = onDismissFullAutoGuardInfo)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReplyMode.entries.forEach { mode ->
                        val isSelected = settings.replyMode == mode
                        val isManualOption = mode == ReplyMode.MANUAL
                        val isCustomOption = mode == ReplyMode.CUSTOM
                        val containerColor = when {
                            isSelected && isManualOption -> MaterialTheme.colorScheme.tertiaryContainer
                            isSelected && isCustomOption -> MaterialTheme.colorScheme.secondaryContainer
                            isSelected -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        }
                        val contentColor = when {
                            isSelected && isManualOption -> MaterialTheme.colorScheme.onTertiaryContainer
                            isSelected && isCustomOption -> MaterialTheme.colorScheme.onSecondaryContainer
                            isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        val borderColor = when {
                            isSelected && isManualOption -> MaterialTheme.colorScheme.tertiary
                            isSelected && isCustomOption -> MaterialTheme.colorScheme.secondary
                            isSelected -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                        val tag = "reply_mode_${mode.name.lowercase()}"
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    if (!isSelected) {
                                        pendingReplyMode = mode
                                    }
                                }
                                .testTag(tag),
                            shape = RoundedCornerShape(14.dp),
                            color = containerColor,
                            border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = contentColor
                                        )
                                        if (isSelected) {
                                            StatusPill(
                                                text = if (isManualOption) "MODE MANUAL" else "Aktif",
                                                containerColor = if (isManualOption) {
                                                    MaterialTheme.colorScheme.tertiary
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                                contentColor = if (isManualOption) {
                                                    MaterialTheme.colorScheme.onTertiary
                                                } else {
                                                    MaterialTheme.colorScheme.onPrimary
                                                }
                                            )
                                        }
                                    }
                                    Text(
                                        text = mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = contentColor.copy(alpha = 0.85f)
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = "Mode aktif",
                                        tint = contentColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(visible = settings.replyMode == ReplyMode.CUSTOM) {
                    CustomReplyProfileEditor(
                        profiles = settings.customReplyProfiles,
                        activeProfile = settings.activeCustomReplyProfile,
                        onSelectProfile = onSelectCustomReplyProfile,
                        onCreateProfile = onCreateCustomReplyProfile,
                        onUpdateProfile = onUpdateCustomReplyProfile,
                        onDeleteProfile = onDeleteCustomReplyProfile,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                AnimatedVisibility(visible = settings.replyMode == ReplyMode.MANUAL) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.auto_draft_manual_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.auto_draft_manual_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = settings.autoDraftInManualMode,
                                    onCheckedChange = onToggleAutoDraftInManualMode,
                                    modifier = Modifier.testTag("switch_auto_draft_manual_mode")
                                )
                            }
                            if (settings.autoDraftInManualMode && !settings.isConfigured) {
                                Text(
                                    text = stringResource(R.string.auto_draft_manual_no_key_note),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = onOpenDraftLogs,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("open_draft_log_from_settings_btn")
                ) {
                    Text(
                        text = if (draftEvaluationCount > 0) {
                            stringResource(R.string.draft_log_open_with_count, draftEvaluationCount)
                        } else {
                            stringResource(R.string.draft_log_open_btn)
                        }
                    )
                }
                Text(
                    text = "Sakelar utama di halaman Status tetap berlaku. Saat OFF, aplikasi tidak memproses pesan masuk.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Section 4: Timing, Filters & Anti-Spam
        item {
            SectionCard {
                SectionHeader(
                    title = stringResource(R.string.settings_section_filters),
                    icon = Icons.Filled.Shield
                )

                // Reply Delay (Actual debounce wait timer before sending!)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_delay_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        StatusPill(
                            text = if (sliderDelay.roundToInt() == 0) {
                                stringResource(R.string.settings_delay_instant)
                            } else {
                                stringResource(R.string.settings_delay_value, sliderDelay.roundToInt())
                            },
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            useMono = true
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_delay_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = sliderDelay,
                        onValueChange = { sliderDelay = it },
                        onValueChangeFinished = {
                            onSetReplyDelaySeconds(sliderDelay.roundToInt())
                        },
                        valueRange = 0f..300f,
                        steps = 59,
                        modifier = Modifier.testTag("reply_delay_slider")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Cooldown per contact (gap AFTER a reply has been sent)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_cooldown_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        StatusPill(
                            text = stringResource(
                                R.string.settings_cooldown_value,
                                sliderCooldown.roundToInt()
                            ),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            useMono = true
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_cooldown_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = sliderCooldown,
                        onValueChange = { sliderCooldown = it },
                        onValueChangeFinished = {
                            onSetCooldownSeconds(sliderCooldown.roundToInt())
                        },
                        valueRange = 5f..300f,
                        steps = 58,
                        modifier = Modifier.testTag("cooldown_slider")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SettingSwitchRow(
                    title = stringResource(R.string.settings_ignore_groups_title),
                    description = stringResource(R.string.settings_ignore_groups_desc),
                    checked = settings.ignoreGroups,
                    testTag = "switch_ignore_groups",
                    onCheckedChange = onToggleIgnoreGroups
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SettingSwitchRow(
                    title = stringResource(R.string.settings_anti_loop_title),
                    description = stringResource(R.string.settings_anti_loop_desc),
                    checked = settings.antiLoopEnabled,
                    testTag = "switch_anti_loop",
                    onCheckedChange = onToggleAntiLoop
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_excluded_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    OutlinedTextField(
                        value = draftExcluded,
                        onValueChange = {
                            draftExcluded = it
                            onSetExcludedContacts(it)
                        },
                        placeholder = { Text(stringResource(R.string.settings_excluded_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("excluded_contacts_input")
                    )
                    Text(
                        text = stringResource(R.string.settings_excluded_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                AllowedContactsSection(
                    onlyAllowedEnabled = settings.onlyAllowedEnabled,
                    allowedContacts = settings.allowedContacts,
                    onToggleOnlyAllowed = onToggleOnlyAllowed,
                    onAddContact = onAddAllowedContact,
                    onUpdateContact = onUpdateAllowedContact,
                    onRemoveContact = onRemoveAllowedContact,
                    onSaveContact = onSaveContact,
                    onRemoveContactByKey = onRemoveContactByKey,
                    onExportContactsBackup = { onExportContactsBackup(context) },
                    onImportContactsBackup = {
                        contactsBackupPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                )
            }
        }

        // Section 5: Target Apps
        item {
            SectionCard {
                SectionHeader(
                    title = stringResource(R.string.settings_section_apps),
                    icon = Icons.Outlined.ChatBubbleOutline
                )
                SettingSwitchRow(
                    title = stringResource(R.string.status_wa_personal),
                    description = stringResource(R.string.settings_wa_desc),
                    checked = settings.waPersonalEnabled,
                    testTag = "settings_switch_wa",
                    onCheckedChange = onToggleWaPersonal
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingSwitchRow(
                    title = stringResource(R.string.status_wa_business),
                    description = stringResource(R.string.settings_wab_desc),
                    checked = settings.waBusinessEnabled,
                    testTag = "settings_switch_wab",
                    onCheckedChange = onToggleWaBusiness
                )
            }
        }
                }

                if (category == SettingsCategory.SYSTEM) {
        // Section 6: Background & Battery Resilience + OEM Guide
        item {
            BackgroundResilienceCard(
                isNotificationAccessGranted = isNotificationAccessGranted,
                isForegroundServiceRunning = isForegroundServiceRunning,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations
            )
        }

        // Section 6b: Developer Incoming Message Recorder (JSONL)
        item {
            IncomingRecorderCard(
                recordIncomingEnabled = settings.recordIncomingEnabled,
                recordCount = incomingRecordCount,
                onToggleRecordIncoming = onToggleRecordIncoming,
                onExport = { maskData -> onExportIncomingRecords(context, maskData) },
                onClearAll = onClearIncomingRecords
            )
        }

        // Section 7: Security & Reset
        item {
            SectionCard {
                SectionHeader(
                    title = stringResource(R.string.settings_section_privacy),
                    icon = Icons.Filled.Lock
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.settings_encryption_title),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = if (isKeystoreEncrypted) {
                                stringResource(R.string.settings_encryption_desc)
                            } else {
                                stringResource(R.string.settings_encryption_fallback)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                OutlinedButton(
                    onClick = { showResetLogsDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_reset_logs_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings_reset_title),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
                AnimatedVisibility(visible = category == SettingsCategory.RULES_DATA && isPromptDirty) {
                    UnsavedPromptStickyBar(
                        canSave = draftPrompt.isNotBlank(),
                        onSave = { saveCurrentDraft() }
                    )
                }
            }
        }
    }

    pendingReplyMode?.let { targetMode ->
        AlertDialog(
            onDismissRequest = { pendingReplyMode = null },
            title = {
                Text(stringResource(R.string.reply_mode_confirm_switch_title, targetMode.label))
            },
            text = {
                Text(
                    text = if (targetMode == ReplyMode.MANUAL) {
                        "Semua kiriman otomatis akan dimatikan. Antrean yang belum terkirim akan dibatalkan, dan semua pesan yang lolos filter akan masuk ke Chat Penting untuk dibalas admin."
                    } else {
                        "${stringResource(R.string.reply_mode_confirm_switch_desc)}\n\n${targetMode.description}"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetReplyMode(targetMode)
                        pendingReplyMode = null
                    },
                    modifier = Modifier.testTag("confirm_reply_mode_change")
                ) {
                    Text("Aktifkan ${targetMode.label}")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingReplyMode = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPickerBottomSheet(
    provider: AiProvider,
    models: List<AiModelOption>,
    selectedModel: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var search by remember { mutableStateOf("") }
    var customModel by remember { mutableStateOf("") }

    val filtered = remember(models, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) models else models.filter {
            it.id.lowercase().contains(q) || it.displayName.lowercase().contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_model_picker_title, provider.displayName),
                style = MaterialTheme.typography.titleLarge
            )
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text(stringResource(R.string.settings_model_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filtered, key = { it.id }) { option ->
                    val isSelected = option.id == selectedModel
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(option.id) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = option.id,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (option.isRecommendedFast) {
                                    StatusPill(
                                        text = stringResource(R.string.settings_model_recommended),
                                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                        contentColor = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = customModel,
                    onValueChange = { customModel = it },
                    placeholder = { Text(stringResource(R.string.settings_model_custom_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (customModel.trim().isNotEmpty()) {
                            onSelect(customModel.trim())
                        }
                    },
                    enabled = AiProviderDetector.isValidModelId(customModel),
                    modifier = Modifier.height(52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }
}

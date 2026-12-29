package com.example

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MarkChatUnread
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.CustomRulesManager
import com.example.data.ReplyLogEntity
import com.example.service.BatteryOptimizationHelper
import com.example.service.ManualReplyHelper
import com.example.service.OwnerAlertNotifier
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.ImportantChatScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SimulatorBottomSheet
import com.example.ui.screens.StatusScreen
import com.example.ui.theme.BalasAiTheme
import com.example.viewmodel.MainViewModel

enum class NavTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    STATUS(
        R.string.nav_status,
        Icons.Filled.Dashboard,
        Icons.Outlined.Dashboard,
        "nav_tab_status"
    ),
    IMPORTANT(
        R.string.nav_important,
        Icons.Filled.MarkChatUnread,
        Icons.Outlined.MarkChatUnread,
        "nav_tab_important"
    ),
    HISTORY(
        R.string.nav_history,
        Icons.Filled.History,
        Icons.Outlined.History,
        "nav_tab_history"
    ),
    SETTINGS(
        R.string.nav_settings,
        Icons.Filled.Settings,
        Icons.Outlined.Settings,
        "nav_tab_settings"
    )
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val openImportantTabSignal = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleNavigationIntent(intent)
        setContent {
            BalasAiTheme {
                BalasAiApp(
                    viewModel = viewModel,
                    openImportantTabSignal = openImportantTabSignal.value,
                    onOpenAndPasteFailedReply = { log ->
                        val container = (application as BalasAiApplication).container
                        ManualReplyHelper.openAndPasteReply(
                            activityContext = this@MainActivity,
                            packageName = log.packageName,
                            senderName = log.senderName,
                            replyText = log.replyMessage,
                            replyActionStore = container.replyActionStore
                        )
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    private fun handleNavigationIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(OwnerAlertNotifier.EXTRA_OPEN_AND_PASTE, false)) {
            val pkg = intent.getStringExtra(OwnerAlertNotifier.EXTRA_PASTE_PACKAGE).orEmpty()
            val sender = intent.getStringExtra(OwnerAlertNotifier.EXTRA_PASTE_SENDER).orEmpty()
            val text = intent.getStringExtra(OwnerAlertNotifier.EXTRA_PASTE_TEXT).orEmpty()
            val notifId = intent.getIntExtra(OwnerAlertNotifier.EXTRA_PASTE_NOTIFICATION_ID, 0)
            if (notifId != 0) {
                NotificationManagerCompat.from(this).cancel(notifId)
            }
            intent.removeExtra(OwnerAlertNotifier.EXTRA_OPEN_AND_PASTE)
            intent.removeExtra(OwnerAlertNotifier.EXTRA_PASTE_PACKAGE)
            intent.removeExtra(OwnerAlertNotifier.EXTRA_PASTE_SENDER)
            intent.removeExtra(OwnerAlertNotifier.EXTRA_PASTE_TEXT)
            intent.removeExtra(OwnerAlertNotifier.EXTRA_PASTE_NOTIFICATION_ID)
            if (text.isNotBlank()) {
                val container = (application as BalasAiApplication).container
                ManualReplyHelper.openAndPasteReply(
                    activityContext = this,
                    packageName = pkg,
                    senderName = sender,
                    replyText = text,
                    replyActionStore = container.replyActionStore
                )
            }
            return
        }
        val targetTab = intent.getStringExtra(OwnerAlertNotifier.EXTRA_OPEN_TAB)
        val chatId = intent.getLongExtra(OwnerAlertNotifier.EXTRA_OPEN_IMPORTANT_CHAT_ID, 0L)
        if (targetTab == OwnerAlertNotifier.TAB_IMPORTANT || chatId > 0L) {
            if (chatId > 0L) {
                viewModel.requestOpenImportantChat(chatId)
            }
            openImportantTabSignal.value++
            intent.removeExtra(OwnerAlertNotifier.EXTRA_OPEN_TAB)
            intent.removeExtra(OwnerAlertNotifier.EXTRA_OPEN_IMPORTANT_CHAT_ID)
        }
    }
}

@Composable
private fun BalasAiApp(
    viewModel: MainViewModel,
    openImportantTabSignal: Int,
    onOpenAndPasteFailedReply: (ReplyLogEntity) -> Unit
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val allLogs by viewModel.allLogs.collectAsStateWithLifecycle()
    val filteredLogs by viewModel.filteredLogs.collectAsStateWithLifecycle()
    val importantChatThreads by viewModel.importantChatThreads.collectAsStateWithLifecycle()
    val filteredImportantThreads by viewModel.filteredImportantThreads.collectAsStateWithLifecycle()
    val unresolvedImportantCount by viewModel.unresolvedImportantCount.collectAsStateWithLifecycle()
    val unreadChatCount by viewModel.unreadChatCount.collectAsStateWithLifecycle()
    val pausedSenderKeys by viewModel.pausedSenderKeys.collectAsStateWithLifecycle()
    val chatListFilter by viewModel.chatListFilter.collectAsStateWithLifecycle()
    val chatCustomerStatusFilter by viewModel.chatCustomerStatusFilter.collectAsStateWithLifecycle()
    val importantSearchQuery by viewModel.importantSearchQuery.collectAsStateWithLifecycle()
    val activeRoomThread by viewModel.activeRoomThread.collectAsStateWithLifecycle()
    val activeRoomMessages by viewModel.activeRoomMessages.collectAsStateWithLifecycle()
    val pendingOpenImportantChatId by viewModel.pendingOpenImportantChatId.collectAsStateWithLifecycle()
    val manualReplyState by viewModel.manualReplyState.collectAsStateWithLifecycle()
    val newChatPolishState by viewModel.newChatPolishState.collectAsStateWithLifecycle()
    val activeQueue by viewModel.activeQueue.collectAsStateWithLifecycle()
    val todayStats by viewModel.todayStats.collectAsStateWithLifecycle()
    val logFilter by viewModel.logFilter.collectAsStateWithLifecycle()
    val logSearchQuery by viewModel.logSearchQuery.collectAsStateWithLifecycle()
    val modelFetchState by viewModel.modelFetchState.collectAsStateWithLifecycle()
    val backupModelFetchState by viewModel.backupModelFetchState.collectAsStateWithLifecycle()
    val backupTestState by viewModel.backupTestState.collectAsStateWithLifecycle()
    val serviceTicketTestState by viewModel.serviceTicketTestState.collectAsStateWithLifecycle()
    val rulesError by viewModel.rulesError.collectAsStateWithLifecycle()
    val githubManifest by viewModel.githubManifest.collectAsStateWithLifecycle()
    val githubDocuments by viewModel.githubDocuments.collectAsStateWithLifecycle()
    val githubSyncState by viewModel.githubSyncState.collectAsStateWithLifecycle()
    val replyTemplateState by viewModel.replyTemplateState.collectAsStateWithLifecycle()
    val replyTemplateUiState by viewModel.replyTemplateUiState.collectAsStateWithLifecycle()
    val simulatorState by viewModel.simulatorState.collectAsStateWithLifecycle()
    val isAccessGranted by viewModel.isNotificationAccessGranted.collectAsStateWithLifecycle()
    val isServiceConnected by viewModel.isServiceConnected.collectAsStateWithLifecycle()
    val isForegroundServiceRunning by viewModel.isForegroundServiceRunning.collectAsStateWithLifecycle()
    val isIgnoringBatteryOptimizations by viewModel.isIgnoringBatteryOptimizations.collectAsStateWithLifecycle()
    val diagnosticEvents by viewModel.diagnosticEvents.collectAsStateWithLifecycle()
    val diagnosticCounters by viewModel.diagnosticCounters.collectAsStateWithLifecycle()
    val incomingRecordCount by viewModel.incomingRecordCount.collectAsStateWithLifecycle()
    val filteredDraftEvalLogs by viewModel.filteredDraftEvaluationLogs.collectAsStateWithLifecycle()
    val draftEvalStats by viewModel.draftEvaluationStats.collectAsStateWithLifecycle()
    val draftEvalFilter by viewModel.draftEvaluationFilter.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(NavTab.STATUS) }
    var showSimulator by rememberSaveable { mutableStateOf(false) }
    var showDraftLog by rememberSaveable { mutableStateOf(false) }
    var askedExactAlarm by rememberSaveable { mutableStateOf(false) }
    var askedBatteryOpt by rememberSaveable { mutableStateOf(false) }
    val currentSettings by rememberUpdatedState(settings)

    LaunchedEffect(openImportantTabSignal) {
        if (openImportantTabSignal > 0) {
            currentTab = NavTab.IMPORTANT
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Graceful runtime POST_NOTIFICATIONS request on Android 13+ when enabling auto-reply FGS
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.setAutoReplyEnabled(true)
    }

    val handleToggleEnabled: (Boolean) -> Unit = { enabled ->
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.setAutoReplyEnabled(true)
            }
        } else {
            viewModel.setAutoReplyEnabled(enabled)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onAppResumed()
                if (currentSettings.isEnabled) {
                    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                    val needsExactAlarm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        alarmManager != null && !alarmManager.canScheduleExactAlarms()
                    if (needsExactAlarm) {
                        if (!askedExactAlarm) {
                            askedExactAlarm = true
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                )
                            }
                        }
                    } else if (!BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)) {
                        if (!askedBatteryOpt) {
                            askedBatteryOpt = true
                            BatteryOptimizationHelper.openRequestIgnoreBatteryOptimizations(context)
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeToast()
    }

    val isInImportantRoom = currentTab == NavTab.IMPORTANT && activeRoomThread != null
    val hasAnyActiveRules = remember(settings, githubManifest) {
        CustomRulesManager.hasAnyActiveRules(settings, githubManifest)
    }

    BackHandler(enabled = currentTab != NavTab.STATUS && !isInImportantRoom && !showDraftLog) {
        currentTab = NavTab.STATUS
    }

    if (showSimulator) {
        SimulatorBottomSheet(
            simulatorState = simulatorState,
            hasAnyActiveRules = hasAnyActiveRules,
            onRunSimulation = viewModel::runSimulator,
            onDismiss = {
                showSimulator = false
                viewModel.resetSimulator()
            }
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.statusBars,
                bottomBar = {
                    if (!useRail && !isInImportantRoom && !showDraftLog) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            NavTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        NavTabIcon(
                                            tab = tab,
                                            selected = selected,
                                            unresolvedImportantCount = unresolvedImportantCount
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail && !isInImportantRoom && !showDraftLog) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxHeight()
                                .windowInsetsPadding(WindowInsets.navigationBars)
                        ) {
                            NavTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        NavTabIcon(
                                            tab = tab,
                                            selected = selected,
                                            unresolvedImportantCount = unresolvedImportantCount
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        if (showDraftLog) {
                            com.example.ui.screens.DraftLogScreen(
                                logs = filteredDraftEvalLogs,
                                stats = draftEvalStats,
                                selectedFilter = draftEvalFilter,
                                onSelectFilter = viewModel::setDraftEvaluationFilter,
                                onExportCsv = { viewModel.exportDraftEvaluationCsv(context) },
                                onClearAll = viewModel::clearDraftEvaluationLogs,
                                onBack = { showDraftLog = false },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 680.dp)
                            )
                        } else AnimatedContent(
                            targetState = currentTab,
                            transitionSpec = {
                                fadeIn(animationSpec = tween(180)) togetherWith
                                    fadeOut(animationSpec = tween(140))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 680.dp),
                            label = "tab_content"
                        ) { tab ->
                            when (tab) {
                                NavTab.STATUS -> StatusScreen(
                                    settings = settings,
                                    stats = todayStats,
                                    activeQueue = activeQueue,
                                    isNotificationAccessGranted = isAccessGranted,
                                    isServiceConnected = isServiceConnected,
                                    isForegroundServiceRunning = isForegroundServiceRunning,
                                    isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                                    hasAnyActiveRules = hasAnyActiveRules,
                                    diagnosticCounters = diagnosticCounters,
                                    diagnosticEvents = diagnosticEvents,
                                    onToggleEnabled = handleToggleEnabled,
                                    onToggleWaPersonal = viewModel::setWaPersonalEnabled,
                                    onToggleWaBusiness = viewModel::setWaBusinessEnabled,
                                    onCancelPending = viewModel::cancelPendingReply,
                                    onRebindListener = viewModel::requestRebindListener,
                                    onRefreshDiagnostics = viewModel::refreshSystemStatuses,
                                    onClearDiagnostics = viewModel::clearDiagnosticLogs,
                                    onDiagnosticsCopied = {
                                        viewModel.showInfoToast(context.getString(R.string.diag_copied_toast))
                                    },
                                    onOpenSettings = { currentTab = NavTab.SETTINGS },
                                    onOpenSimulator = { showSimulator = true },
                                    onDismissFullAutoGuardInfo = viewModel::dismissFullAutoGuardInfo
                                )

                                NavTab.IMPORTANT -> ImportantChatScreen(
                                    threads = filteredImportantThreads,
                                    allThreadsCount = remember(importantChatThreads) {
                                        importantChatThreads.count {
                                            !it.isGroup && !com.example.service.MessageFilterEngine.isSystemNotificationTitle(it.senderName)
                                        }
                                    },
                                    unresolvedCount = unresolvedImportantCount,
                                    unreadChatsCount = unreadChatCount,
                                    pausedSenderKeys = pausedSenderKeys,
                                    selectedFilter = chatListFilter,
                                    selectedCustomerStatusFilter = chatCustomerStatusFilter,
                                    searchQuery = importantSearchQuery,
                                    activeRoomThread = activeRoomThread,
                                    activeRoomMessages = activeRoomMessages,
                                    manualReplyState = manualReplyState,
                                    pendingOpenChatId = pendingOpenImportantChatId,
                                    onSelectFilter = viewModel::setChatListFilter,
                                    onSelectCustomerStatusFilter = viewModel::setChatCustomerStatusFilter,
                                    onUpdateContactCustomerStatus = viewModel::updateContactCustomerStatus,
                                    onSearchChange = viewModel::setImportantSearchQuery,
                                    onOpenRoom = viewModel::openImportantRoom,
                                    onOpenRoomByChatId = viewModel::openImportantRoomByChatId,
                                    onCloseRoom = viewModel::closeImportantRoom,
                                    onConsumePendingOpenChat = viewModel::consumePendingOpenImportantChat,
                                    onManualReplyIntentChange = viewModel::updateManualReplyIntent,
                                    onSelectManualReplyStyle = viewModel::selectManualReplyStyle,
                                    onManualReplyDraftChange = viewModel::updateManualReplyDraft,
                                    onGenerateManualReplyDraft = { viewModel.generateManualReplyDraft(isRegenerate = false) },
                                    onRegenerateManualReplyDraft = { viewModel.generateManualReplyDraft(isRegenerate = true) },
                                    onMarkDraftWrong = viewModel::markActiveDraftWrong,
                                    onStartPolishDraft = viewModel::startPolishDraft,
                                    onSelectPolishGreeting = viewModel::selectPolishGreeting,
                                    onSelectPolishSalutation = viewModel::selectPolishSalutation,
                                    onApplyPolishDraft = viewModel::applyPolishDraft,
                                    onRetryPolishDraft = viewModel::retryPolishDraft,
                                    onCancelPolishDraft = viewModel::cancelPolishDraft,
                                    onSendManualReply = viewModel::sendManualReply,
                                    onOpenAndPasteRoom = viewModel::openAndPasteFromRoom,
                                    onMarkRoomDone = viewModel::markRoomDone,
                                    onResumeBot = viewModel::resumeBotForSender,
                                    onDeleteRoom = viewModel::deleteImportantRoom,
                                    onInfoMessage = viewModel::showInfoToast,
                                    allowedContacts = settings.allowedContacts,
                                    ignoreGroups = settings.ignoreGroups,
                                    replyTemplates = replyTemplateState.templates,
                                    replyTemplateGroups = replyTemplateState.groups,
                                    onAddAllowedContact = viewModel::addAllowedContact,
                                    onUpdateAllowedContact = viewModel::updateAllowedContact,
                                    onRemoveAllowedContact = viewModel::removeAllowedContact,
                                    onSaveContact = viewModel::saveContact,
                                    onRemoveContactByKey = viewModel::removeContactByKey,
                                    isAiConfigured = settings.isConfigured,
                                    newChatPolishState = newChatPolishState,
                                    onStartNewChatPolish = viewModel::startNewChatPolish,
                                    onSelectNewChatPolishGreeting = viewModel::selectNewChatPolishGreeting,
                                    onSelectNewChatPolishSalutation = viewModel::selectNewChatPolishSalutation,
                                    onApplyNewChatPolishDraft = viewModel::applyNewChatPolishDraft,
                                    onRetryNewChatPolishDraft = viewModel::retryNewChatPolish,
                                    onCancelNewChatPolishDraft = viewModel::cancelNewChatPolish,
                                    onResetNewChatPolish = viewModel::resetNewChatPolish
                                )

                                NavTab.HISTORY -> HistoryScreen(
                                    logs = filteredLogs,
                                    activeQueue = activeQueue,
                                    totalLogsCount = allLogs.size,
                                    selectedFilter = logFilter,
                                    searchQuery = logSearchQuery,
                                    onSelectFilter = viewModel::setLogFilter,
                                    onSearchChange = viewModel::setLogSearchQuery,
                                    onCancelPending = viewModel::cancelPendingReply,
                                    onDeleteLog = viewModel::deleteLog,
                                    onClearAll = viewModel::clearAllLogs,
                                    allowedContacts = settings.allowedContacts,
                                    onAddAllowedContact = viewModel::addAllowedContact,
                                    onSaveContact = viewModel::saveContact,
                                    onOpenAndPaste = onOpenAndPasteFailedReply,
                                    draftEvaluationCount = draftEvalStats.total,
                                    onOpenDraftLogs = { showDraftLog = true }
                                )

                                NavTab.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    modelFetchState = modelFetchState,
                                    rulesError = rulesError,
                                    isKeystoreEncrypted = viewModel.isKeystoreEncrypted,
                                    isNotificationAccessGranted = isAccessGranted,
                                    isForegroundServiceRunning = isForegroundServiceRunning,
                                    isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                                    onSaveApiConfig = viewModel::saveApiKeyAndModel,
                                    onClearApiKey = viewModel::clearApiKey,
                                    onFetchModels = viewModel::fetchModels,
                                    onSaveSystemPrompt = viewModel::setSystemPrompt,
                                    onSavePresetPrompt = viewModel::savePresetPrompt,
                                    onResetPresetToDefault = viewModel::resetPresetToDefault,
                                    onCreateCustomPreset = viewModel::createCustomPreset,
                                    onRenameCustomPreset = viewModel::renameCustomPreset,
                                    onDuplicatePreset = viewModel::duplicatePreset,
                                    onDeleteCustomPreset = viewModel::deleteCustomPreset,
                                    onTogglePresetEnabled = viewModel::setPresetEnabled,
                                    onSaveCustomRulesText = viewModel::setCustomRulesText,
                                    onToggleCustomRulesTextEnabled = viewModel::setCustomRulesTextEnabled,
                                    onImportCustomRulesUri = viewModel::importCustomRulesFile,
                                    onToggleCustomRulesFileEnabled = viewModel::setCustomRulesFileEnabled,
                                    onClearCustomRulesFile = viewModel::clearCustomRulesFile,
                                    onDismissRulesError = viewModel::clearRulesError,
                                    onToggleIgnoreGroups = viewModel::setIgnoreGroups,
                                    onToggleAntiLoop = viewModel::setAntiLoopEnabled,
                                    onSetReplyDelaySeconds = viewModel::setReplyDelaySeconds,
                                    onSetCooldownSeconds = viewModel::setCooldownSeconds,
                                    onSetReplyLength = viewModel::setReplyLength,
                                    onSetExcludedContacts = viewModel::setExcludedContacts,
                                    onSetReplyMode = viewModel::setReplyMode,
                                    onToggleAutoDraftInManualMode = viewModel::setAutoDraftInManualMode,
                                    onSelectCustomReplyProfile = viewModel::selectCustomReplyProfile,
                                    onCreateCustomReplyProfile = viewModel::createCustomReplyProfile,
                                    onUpdateCustomReplyProfile = viewModel::updateCustomReplyProfile,
                                    onDeleteCustomReplyProfile = viewModel::deleteCustomReplyProfile,
                                    onDismissFullAutoGuardInfo = viewModel::dismissFullAutoGuardInfo,
                                    draftEvaluationCount = draftEvalStats.total,
                                    onOpenDraftLogs = { showDraftLog = true },
                                    onToggleWaPersonal = viewModel::setWaPersonalEnabled,
                                    onToggleWaBusiness = viewModel::setWaBusinessEnabled,
                                    onClearAllLogs = viewModel::clearAllLogs,
                                    githubManifest = githubManifest,
                                    githubDocuments = githubDocuments,
                                    githubSyncState = githubSyncState,
                                    onToggleGitHubEnabled = viewModel::setGitHubSourceEnabled,
                                    onToggleGitHubAutoIncludeNew = viewModel::setGitHubAutoIncludeNewFiles,
                                    onSyncGitHub = viewModel::syncGitHubSource,
                                    onToggleGitHubFileSelection = viewModel::toggleGitHubFileSelection,
                                    onSelectAllGitHubCategory = viewModel::selectAllGitHubCategory,
                                    onClearGitHubLocalData = viewModel::clearGitHubLocalData,
                                    onDismissGitHubMessages = viewModel::dismissGitHubMessages,
                                    backupModelFetchState = backupModelFetchState,
                                    backupTestState = backupTestState,
                                    onSaveBackupApiConfig = viewModel::saveBackupApiKeyAndModel,
                                    onClearBackupApiKey = viewModel::clearBackupApiKey,
                                    onFetchBackupModels = viewModel::fetchBackupModels,
                                    onTestBackupApiKey = viewModel::testBackupApiKey,
                                    onToggleOwnerHandoffEnabled = viewModel::setOwnerHandoffEnabled,
                                    onSelectOwnerHandoffPauseMinutes = viewModel::setOwnerHandoffPauseMinutes,
                                    onSaveOwnerHandoffConfig = viewModel::saveOwnerHandoffConfig,
                                    onSelectPolishDefaultGreeting = viewModel::setPolishDefaultGreeting,
                                    onSelectPolishDefaultSalutation = viewModel::setPolishDefaultSalutation,
                                    onSavePolishAiRule = viewModel::savePolishAiRule,
                                    onResetPolishAiRule = viewModel::resetPolishAiRule,
                                    serviceTicketTestState = serviceTicketTestState,
                                    onToggleServiceTicketEnabled = viewModel::setServiceTicketEnabled,
                                    onSaveServiceTicketBaseUrl = viewModel::saveServiceTicketBaseUrl,
                                    onTestServiceTicketConnection = viewModel::testServiceTicketConnection,
                                    unresolvedImportantCount = unresolvedImportantCount,
                                    onOpenImportantChats = { currentTab = NavTab.IMPORTANT },
                                    onToggleOnlyAllowed = viewModel::setOnlyAllowedEnabled,
                                    onAddAllowedContact = viewModel::addAllowedContact,
                                    onUpdateAllowedContact = viewModel::updateAllowedContact,
                                    onRemoveAllowedContact = viewModel::removeAllowedContact,
                                    onSaveContact = viewModel::saveContact,
                                    onRemoveContactByKey = viewModel::removeContactByKey,
                                    onExportContactsBackup = viewModel::exportContactsBackup,
                                    onImportContactsBackupUri = viewModel::importContactsBackupUri,
                                    incomingRecordCount = incomingRecordCount,
                                    onToggleRecordIncoming = viewModel::setRecordIncomingEnabled,
                                    onExportIncomingRecords = viewModel::exportIncomingRecords,
                                    onClearIncomingRecords = viewModel::clearIncomingRecords,
                                    replyTemplateState = replyTemplateState,
                                    replyTemplateUiState = replyTemplateUiState,
                                    onAddReplyTemplate = viewModel::addReplyTemplate,
                                    onUpdateReplyTemplate = viewModel::updateReplyTemplate,
                                    onToggleReplyTemplateEnabled = viewModel::toggleReplyTemplateEnabled,
                                    onDeleteReplyTemplate = viewModel::deleteReplyTemplate,
                                    onDuplicateReplyTemplate = viewModel::duplicateReplyTemplate,
                                    onMoveReplyTemplatesToGroup = viewModel::moveReplyTemplatesToGroup,
                                    onAddReplyTemplateGroup = viewModel::addReplyTemplateGroup,
                                    onRenameReplyTemplateGroup = viewModel::renameReplyTemplateGroup,
                                    onMoveReplyTemplateGroup = viewModel::moveReplyTemplateGroup,
                                    onDeleteReplyTemplateGroup = viewModel::deleteReplyTemplateGroup,
                                    onSyncReplyTemplates = viewModel::syncReplyTemplatesFromGitHub,
                                    onPushReplyTemplates = viewModel::pushReplyTemplatesToGitHub,
                                    onUseGitHubTemplatesVersion = viewModel::useGitHubTemplatesVersion,
                                    onDismissReplyTemplateConflict = viewModel::dismissReplyTemplateConflict,
                                    onDismissReplyTemplateMessages = viewModel::dismissReplyTemplateMessages
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavTabIcon(
    tab: NavTab,
    selected: Boolean,
    unresolvedImportantCount: Int
) {
    val iconVector = if (selected) tab.selectedIcon else tab.unselectedIcon
    val description = stringResource(tab.labelRes)
    if (tab == NavTab.IMPORTANT && unresolvedImportantCount > 0) {
        val badgeText = if (unresolvedImportantCount > 99) "99+" else unresolvedImportantCount.toString()
        BadgedBox(
            badge = {
                Badge(modifier = Modifier.testTag("nav_important_badge")) {
                    Text(badgeText)
                }
            }
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = description
            )
        }
    } else {
        Icon(
            imageVector = iconVector,
            contentDescription = description
        )
    }
}


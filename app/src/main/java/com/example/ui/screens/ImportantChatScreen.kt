package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PriceChange
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AllowedContactHelper
import com.example.data.ContactMatchResult
import com.example.data.ImportantChatMessageEntity
import com.example.data.ImportantChatThread
import com.example.model.AllowedContact
import com.example.model.ChatMessageOrigin
import com.example.model.ContactReplyRule
import com.example.model.CustomerStatus
import com.example.model.DraftGreeting
import com.example.model.DraftSalutation
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.model.ReplyTemplate
import com.example.model.ReplyTemplateGroup
import com.example.service.ManualReplyStyle
import com.example.ui.components.AllowedContactDeleteConfirmDialog
import com.example.ui.components.BalasAiContactDialog
import com.example.ui.components.ContactReplyRuleBadge
import com.example.ui.components.CustomerStatusBadge
import com.example.ui.components.NewChatBottomSheet
import com.example.ui.components.StatusPill
import com.example.ui.theme.ChatColors
import com.example.ui.theme.rememberChatColors
import com.example.viewmodel.ChatListFilter
import com.example.viewmodel.ManualReplyUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun ImportantChatScreen(
    threads: List<ImportantChatThread>,
    allThreadsCount: Int,
    unresolvedCount: Int,
    unreadChatsCount: Int,
    pausedSenderKeys: Set<String>,
    selectedFilter: ChatListFilter,
    selectedCustomerStatusFilter: CustomerStatus? = null,
    searchQuery: String,
    activeRoomThread: ImportantChatThread?,
    activeRoomMessages: List<ImportantChatMessageEntity>,
    manualReplyState: ManualReplyUiState,
    pendingOpenChatId: Long?,
    onSelectFilter: (ChatListFilter) -> Unit,
    onSelectCustomerStatusFilter: (CustomerStatus?) -> Unit = {},
    onUpdateContactCustomerStatus: (contactKey: String, newStatus: CustomerStatus) -> Unit = { _, _ -> },
    onSearchChange: (String) -> Unit,
    onOpenRoom: (ImportantChatThread) -> Unit,
    onOpenRoomByChatId: (Long) -> Unit,
    onCloseRoom: () -> Unit,
    onConsumePendingOpenChat: () -> Unit,
    onManualReplyIntentChange: (String) -> Unit,
    onSelectManualReplyStyle: (ManualReplyStyle) -> Unit,
    onManualReplyDraftChange: (String) -> Unit,
    onGenerateManualReplyDraft: () -> Unit,
    onRegenerateManualReplyDraft: () -> Unit = {},
    onMarkDraftWrong: () -> Unit = {},
    onStartPolishDraft: () -> Unit = {},
    onSelectPolishGreeting: (DraftGreeting) -> Unit = {},
    onSelectPolishSalutation: (DraftSalutation) -> Unit = {},
    onApplyPolishDraft: () -> Unit = {},
    onRetryPolishDraft: () -> Unit = {},
    onCancelPolishDraft: () -> Unit = {},
    onSendManualReply: (Context) -> Unit,
    onOpenAndPasteRoom: (Context, ImportantChatThread) -> Unit,
    onMarkRoomDone: (String) -> Unit,
    onResumeBot: (senderKey: String, senderName: String) -> Unit,
    onDeleteRoom: (String) -> Unit,
    onInfoMessage: (String) -> Unit,
    allowedContacts: List<AllowedContact> = emptyList(),
    ignoreGroups: Boolean = false,
    replyTemplates: List<ReplyTemplate> = emptyList(),
    replyTemplateGroups: List<ReplyTemplateGroup> = emptyList(),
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
    isAiConfigured: Boolean = false,
    newChatPolishState: ManualReplyUiState = ManualReplyUiState(),
    onStartNewChatPolish: (String) -> Unit = {},
    onSelectNewChatPolishGreeting: (DraftGreeting) -> Unit = {},
    onSelectNewChatPolishSalutation: (DraftSalutation) -> Unit = {},
    onApplyNewChatPolishDraft: () -> String? = { null },
    onRetryNewChatPolishDraft: () -> Unit = {},
    onCancelNewChatPolishDraft: () -> Unit = {},
    onResetNewChatPolish: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val chatColors = rememberChatColors()
    var showNewChatSheet by remember { mutableStateOf(false) }
    var pendingAddIdentifier by remember { mutableStateOf<String?>(null) }
    var editingAllowedContact by remember { mutableStateOf<AllowedContact?>(null) }
    var pendingDeleteAllowed by remember { mutableStateOf<AllowedContact?>(null) }

    val visibleThreads = remember(threads) {
        threads.filterNot {
            it.isGroup || com.example.service.MessageFilterEngine.isSystemNotificationTitle(it.senderName)
        }
    }

    LaunchedEffect(pendingOpenChatId, visibleThreads) {
        val targetId = pendingOpenChatId ?: return@LaunchedEffect
        if (allThreadsCount > 0) {
            onOpenRoomByChatId(targetId)
            onConsumePendingOpenChat()
        }
    }

    pendingAddIdentifier?.let { identifier ->
        val isPhoneTitle = AllowedContact.isPhoneLikeString(identifier)
        val prefillPhone = when {
            activeRoomThread?.senderName == identifier && !manualReplyState.knownPhoneNumber.isNullOrBlank() ->
                manualReplyState.knownPhoneNumber
            isPhoneTitle -> identifier
            else -> ""
        }
        BalasAiContactDialog(
            title = stringResource(R.string.contacts_dialog_save_from_chat_title),
            initialName = if (isPhoneTitle) "" else identifier,
            initialWaNumber = prefillPhone,
            initialWaNotificationName = if (isPhoneTitle) "" else identifier,
            defaultInAllowlist = true,
            onDismiss = { pendingAddIdentifier = null },
            onSave = { draft, editingKey ->
                val result = onSaveContact(draft, editingKey)
                if (result.isSuccess) {
                    pendingAddIdentifier = null
                }
                result
            }
        )
    }

    editingAllowedContact?.let { target ->
        BalasAiContactDialog(
            title = stringResource(R.string.contacts_dialog_edit_title),
            initialContact = target,
            onDismiss = { editingAllowedContact = null },
            onSave = { draft, editingKey ->
                val result = onSaveContact(draft, editingKey)
                if (result.isSuccess) {
                    editingAllowedContact = null
                }
                result
            }
        )
    }

    pendingDeleteAllowed?.let { target ->
        AllowedContactDeleteConfirmDialog(
            contact = target,
            onDismiss = { pendingDeleteAllowed = null },
            onConfirm = {
                onRemoveContactByKey(target.effectiveKey)
                pendingDeleteAllowed = null
            }
        )
    }

    if (activeRoomThread != null) {
        ImportantChatRoomScreen(
            thread = activeRoomThread,
            messages = activeRoomMessages,
            isPaused = activeRoomThread.senderKey in pausedSenderKeys,
            replyState = manualReplyState,
            onBack = onCloseRoom,
            onIntentChange = onManualReplyIntentChange,
            onSelectStyle = onSelectManualReplyStyle,
            onDraftChange = onManualReplyDraftChange,
            onGenerateDraft = onGenerateManualReplyDraft,
            onRegenerateDraft = onRegenerateManualReplyDraft,
            onMarkDraftWrong = onMarkDraftWrong,
            onStartPolishDraft = onStartPolishDraft,
            onSelectPolishGreeting = onSelectPolishGreeting,
            onSelectPolishSalutation = onSelectPolishSalutation,
            onApplyPolishDraft = onApplyPolishDraft,
            onRetryPolishDraft = onRetryPolishDraft,
            onCancelPolishDraft = onCancelPolishDraft,
            onSendReply = onSendManualReply,
            onOpenAndPaste = { ctx -> onOpenAndPasteRoom(ctx, activeRoomThread) },
            onMarkDone = { onMarkRoomDone(activeRoomThread.senderKey) },
            onResumeBot = { onResumeBot(activeRoomThread.senderKey, activeRoomThread.senderName) },
            onDeleteThread = { onDeleteRoom(activeRoomThread.senderKey) },
            onInfoMessage = onInfoMessage,
            allowedContacts = allowedContacts,
            ignoreGroups = ignoreGroups,
            onRequestAddAllowed = { pendingAddIdentifier = activeRoomThread.senderName },
            onRequestEditAllowedAlias = { editingAllowedContact = it },
            onRequestRemoveAllowed = { pendingDeleteAllowed = it },
            onUpdateContactCustomerStatus = onUpdateContactCustomerStatus,
            replyTemplates = replyTemplates,
            replyTemplateGroups = replyTemplateGroups,
            modifier = modifier
        )
        return
    }

    if (showNewChatSheet) {
        NewChatBottomSheet(
            templates = replyTemplates,
            groups = replyTemplateGroups,
            contacts = allowedContacts,
            isAiConfigured = isAiConfigured,
            polishState = newChatPolishState,
            onStartPolish = onStartNewChatPolish,
            onSelectPolishGreeting = onSelectNewChatPolishGreeting,
            onSelectPolishSalutation = onSelectNewChatPolishSalutation,
            onApplyPolishDraft = onApplyNewChatPolishDraft,
            onRetryPolishDraft = onRetryNewChatPolishDraft,
            onCancelPolishDraft = onCancelNewChatPolishDraft,
            onResetPolish = onResetNewChatPolish,
            onAddAllowedContact = onAddAllowedContact,
            onInfoMessage = onInfoMessage,
            onDismiss = { showNewChatSheet = false }
        )
    }

    val yesterdayLabel = stringResource(R.string.chat_time_yesterday)
    val botPrefix = stringResource(R.string.chat_prefix_bot)
    val fixedPrefix = stringResource(R.string.chat_prefix_fixed)
    val mePrefix = stringResource(R.string.chat_prefix_me)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(chatColors.listBackground)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header Daftar Chat bergaya WhatsApp
            Surface(
                color = chatColors.headerBackground,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.chat_list_title),
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = chatColors.bubbleText
                        )
                        Text(
                            text = stringResource(
                                R.string.chat_list_subtitle_counts,
                                unreadChatsCount,
                                allThreadsCount
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = chatColors.metaText
                        )
                    }
                    if (unresolvedCount > 0) {
                        StatusPill(
                            text = "$unresolvedCount ${stringResource(R.string.chat_filter_important)}",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            leadingIcon = Icons.Filled.PriorityHigh
                        )
                    }
                }
            }

            // Kolom pencarian pill
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.chat_list_search_hint),
                        color = chatColors.metaText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = chatColors.metaText
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.testTag("important_search_clear")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_clear_search),
                                tint = chatColors.metaText
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = chatColors.searchBackground,
                    unfocusedContainerColor = chatColors.searchBackground,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = chatColors.bubbleText,
                    unfocusedTextColor = chatColors.bubbleText,
                    cursorColor = chatColors.accent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("important_search_input")
            )

            // Chip filter: Semua, Belum dibaca, Penting
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChatFilterChipItem(
                    label = stringResource(R.string.chat_filter_all),
                    selected = selectedFilter == ChatListFilter.ALL,
                    chatColors = chatColors,
                    testTag = "chat_filter_all",
                    onClick = { onSelectFilter(ChatListFilter.ALL) }
                )
                ChatFilterChipItem(
                    label = stringResource(R.string.chat_filter_unread),
                    selected = selectedFilter == ChatListFilter.UNREAD,
                    chatColors = chatColors,
                    testTag = "chat_filter_unread",
                    onClick = { onSelectFilter(ChatListFilter.UNREAD) }
                )
                ChatFilterChipItem(
                    label = stringResource(R.string.chat_filter_important),
                    selected = selectedFilter == ChatListFilter.IMPORTANT,
                    chatColors = chatColors,
                    testTag = "chat_filter_important",
                    onClick = { onSelectFilter(ChatListFilter.IMPORTANT) }
                )
                CustomerStatus.entries.forEach { status ->
                    val isStatusSelected = selectedCustomerStatusFilter == status
                    ChatFilterChipItem(
                        label = status.label,
                        selected = isStatusSelected,
                        chatColors = chatColors,
                        testTag = "chat_filter_status_${status.id}",
                        onClick = {
                            onSelectCustomerStatusFilter(if (isStatusSelected) null else status)
                        }
                    )
                }
            }

            if (visibleThreads.isEmpty()) {
                EmptyImportantChatsState(
                    isFiltered = allThreadsCount > 0 ||
                        searchQuery.isNotBlank() ||
                        selectedFilter != ChatListFilter.ALL ||
                        selectedCustomerStatusFilter != null,
                    chatColors = chatColors,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp)
                ) {
                    items(visibleThreads, key = { it.senderKey }) { thread ->
                        val canManageAllowed = !(thread.isGroup && ignoreGroups)
                        val contactMatch = if (canManageAllowed) {
                            AllowedContactHelper.matchIncoming(thread.senderName, null, allowedContacts)
                        } else {
                            ContactMatchResult.None
                        }
                        val allowedEntry = (contactMatch as? ContactMatchResult.Single)?.contact
                        val ambiguousCount = (contactMatch as? ContactMatchResult.Ambiguous)?.contacts?.size ?: 0
                        val displayName = if (canManageAllowed) {
                            AllowedContactHelper.displayNameFor(thread.senderName, allowedContacts)
                        } else {
                            thread.senderName
                        }
                        ChatThreadListRow(
                            thread = thread,
                            displayName = displayName,
                            isPaused = thread.senderKey in pausedSenderKeys,
                            canManageAllowed = canManageAllowed,
                            allowedEntry = allowedEntry,
                            ambiguousCount = ambiguousCount,
                            chatColors = chatColors,
                            yesterdayLabel = yesterdayLabel,
                            botPrefix = botPrefix,
                            fixedPrefix = fixedPrefix,
                            mePrefix = mePrefix,
                            onClick = { onOpenRoom(thread) },
                            onRequestAddAllowed = { pendingAddIdentifier = thread.senderName },
                            onRequestEditAllowedAlias = { editingAllowedContact = it },
                            onRequestRemoveAllowed = { pendingDeleteAllowed = it }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 76.dp, end = 16.dp),
                            color = chatColors.divider
                        )
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { showNewChatSheet = true },
            containerColor = chatColors.unreadBadge,
            contentColor = chatColors.onUnreadBadge,
            icon = {
                Icon(
                    imageVector = Icons.Filled.AddComment,
                    contentDescription = null
                )
            },
            text = { Text(stringResource(R.string.new_chat_button)) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
                .testTag("important_new_chat_button")
        )
    }
}

@Composable
private fun ChatFilterChipItem(
    label: String,
    selected: Boolean,
    chatColors: ChatColors,
    testTag: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        },
        shape = RoundedCornerShape(50),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = chatColors.divider,
            selectedBorderColor = Color.Transparent
        ),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = chatColors.searchBackground,
            labelColor = chatColors.metaText,
            selectedContainerColor = chatColors.outgoingBubble,
            selectedLabelColor = chatColors.bubbleText
        ),
        modifier = Modifier.testTag(testTag)
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ChatThreadListRow(
    thread: ImportantChatThread,
    displayName: String,
    isPaused: Boolean,
    canManageAllowed: Boolean,
    allowedEntry: AllowedContact?,
    ambiguousCount: Int = 0,
    chatColors: ChatColors,
    yesterdayLabel: String,
    botPrefix: String,
    fixedPrefix: String,
    mePrefix: String,
    onClick: () -> Unit,
    onRequestAddAllowed: () -> Unit,
    onRequestEditAllowedAlias: (AllowedContact) -> Unit,
    onRequestRemoveAllowed: (AllowedContact) -> Unit
) {
    var showLongPressMenu by remember { mutableStateOf(false) }
    val previewPrefix = when (thread.lastMessageOrigin) {
        ChatMessageOrigin.CUSTOMER -> {
            if (thread.isGroup && thread.lastMessageSenderName.isNotBlank()) {
                "${thread.lastMessageSenderName}: "
            } else {
                ""
            }
        }
        ChatMessageOrigin.BOT -> botPrefix
        ChatMessageOrigin.FIXED -> fixedPrefix
        ChatMessageOrigin.ME -> mePrefix
    }
    val hasUnread = thread.unreadCount > 0
    val rowTag = if (thread.primaryChatId > 0L) {
        "important_thread_row_${thread.primaryChatId}"
    } else {
        "important_thread_row_${thread.senderKey}"
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (canManageAllowed) {
                        { showLongPressMenu = true }
                    } else {
                        null
                    }
                )
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag(rowTag),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SenderInitialAvatar(
                name = displayName,
                sizeDp = 50,
                isGroup = thread.isGroup
            )
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.SemiBold
                            ),
                            color = chatColors.bubbleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (thread.isGroup) {
                            Icon(
                                imageVector = Icons.Filled.Groups,
                                contentDescription = stringResource(R.string.chat_label_group),
                                tint = chatColors.metaText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        if (allowedEntry != null) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = stringResource(R.string.allowed_in_list_badge),
                                tint = chatColors.accent,
                                modifier = Modifier
                                    .size(15.dp)
                                    .testTag("thread_allowed_badge_${thread.senderKey}")
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatThreadTime(thread.lastTimestamp, yesterdayLabel),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (hasUnread) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (hasUnread) chatColors.unreadBadge else chatColors.metaText
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = (previewPrefix + thread.lastMessagePreview).ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (hasUnread) FontWeight.Medium else FontWeight.Normal
                        ),
                        color = if (hasUnread) chatColors.bubbleText else chatColors.metaText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasUnread) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(chatColors.unreadBadge)
                                .testTag("thread_unread_${thread.senderKey}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (thread.unreadCount > 99) "99+" else thread.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = chatColors.onUnreadBadge
                            )
                        }
                    }
                }

                if (thread.isImportant || isPaused || ambiguousCount > 1 || allowedEntry != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 1.dp)
                    ) {
                        if (thread.isImportant) {
                            val (catBg, catFg, catIcon) = categoryVisuals(thread.highestCategory)
                            StatusPill(
                                text = thread.highestCategory.label,
                                containerColor = catBg,
                                contentColor = catFg,
                                leadingIcon = catIcon
                            )
                            if (thread.status == ImportantChatStatus.SELESAI) {
                                Text(
                                    text = ImportantChatStatus.SELESAI.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chatColors.metaText
                                )
                            }
                        }
                        if (allowedEntry != null) {
                            CustomerStatusBadge(
                                status = allowedEntry.customerStatus,
                                modifier = Modifier.testTag("thread_customer_status_${thread.senderKey}")
                            )
                        }
                        if (ambiguousCount > 1) {
                            StatusPill(
                                text = stringResource(R.string.contacts_ambiguous_badge, ambiguousCount),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        } else if (allowedEntry != null && allowedEntry.replyRule != ContactReplyRule.FOLLOW_MODE) {
                            ContactReplyRuleBadge(rule = allowedEntry.replyRule)
                        }
                        if (isPaused) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PauseCircle,
                                    contentDescription = stringResource(R.string.chat_label_bot_paused),
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.chat_label_bot_paused),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                }
            }
        }

        if (canManageAllowed) {
            DropdownMenu(
                expanded = showLongPressMenu,
                onDismissRequest = { showLongPressMenu = false }
            ) {
                if (allowedEntry == null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.contacts_save_from_chat_action)) },
                        leadingIcon = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
                        onClick = {
                            showLongPressMenu = false
                            onRequestAddAllowed()
                        },
                        modifier = Modifier.testTag("thread_menu_add_allowed")
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.contacts_edit_from_chat_action)) },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = {
                            showLongPressMenu = false
                            onRequestEditAllowedAlias(allowedEntry)
                        },
                        modifier = Modifier.testTag("thread_menu_edit_alias")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.allowed_remove_from_list_action),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            showLongPressMenu = false
                            onRequestRemoveAllowed(allowedEntry)
                        },
                        modifier = Modifier.testTag("thread_menu_remove_allowed")
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyImportantChatsState(
    isFiltered: Boolean,
    chatColors: ChatColors,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Forum,
                contentDescription = null,
                tint = chatColors.accent.copy(alpha = 0.75f),
                modifier = Modifier.size(56.dp)
            )
            Text(
                text = stringResource(
                    if (isFiltered) R.string.chat_empty_filtered_title else R.string.chat_empty_title
                ),
                style = MaterialTheme.typography.titleMedium,
                color = chatColors.bubbleText,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(
                    if (isFiltered) R.string.chat_empty_filtered_desc else R.string.chat_empty_desc
                ),
                style = MaterialTheme.typography.bodySmall,
                color = chatColors.metaText,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
internal fun categoryVisuals(category: ImportantCategory): Triple<Color, Color, ImageVector> =
    when (category) {
        ImportantCategory.MENDESAK -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Filled.PriorityHigh
        )
        ImportantCategory.KOMPLAIN -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Filled.ReportProblem
        )
        ImportantCategory.UNIT_DI_KONTER -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Filled.Storefront
        )
        ImportantCategory.CARI_ADMIN -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Filled.Person
        )
        ImportantCategory.CEK_STATUS -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Filled.HourglassTop
        )
        ImportantCategory.CEK_HARGA -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Filled.PriceChange
        )
        ImportantCategory.INDEN_DP -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Filled.Build
        )
        ImportantCategory.PERSETUJUAN -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Filled.ThumbUp
        )
        ImportantCategory.ANTAR_JEMPUT -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Filled.LocalShipping
        )
        ImportantCategory.LAINNYA -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.AutoMirrored.Outlined.HelpOutline
        )
    }

@Composable
internal fun statusVisuals(status: ImportantChatStatus): Pair<Color, Color> = when (status) {
    ImportantChatStatus.BARU ->
        MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    ImportantChatStatus.DIPROSES ->
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    ImportantChatStatus.SELESAI ->
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
}

private fun formatThreadTime(timestampMs: Long, yesterdayLabel: String): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val todayKey = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR)
    val targetKey = target.get(Calendar.YEAR) * 1000 + target.get(Calendar.DAY_OF_YEAR)
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yesterdayKey = yesterday.get(Calendar.YEAR) * 1000 + yesterday.get(Calendar.DAY_OF_YEAR)
    return when (targetKey) {
        todayKey -> SimpleDateFormat("HH:mm", Locale.forLanguageTag("id-ID")).format(Date(timestampMs))
        yesterdayKey -> yesterdayLabel
        else -> SimpleDateFormat("dd/MM/yy", Locale.forLanguageTag("id-ID")).format(Date(timestampMs))
    }
}

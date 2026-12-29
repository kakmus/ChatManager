package com.example.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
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
import com.example.model.ImportantChatStatus
import com.example.model.ReplyTemplate
import com.example.model.ReplyTemplateGroup
import com.example.service.ManualReplyHelper
import com.example.service.ManualReplyStyle
import com.example.ui.components.ContactReplyRuleBadge
import com.example.ui.components.CustomerStatusBadge
import com.example.ui.components.PlaceholderWarningDialog
import com.example.ui.components.PolishDraftPanel
import com.example.ui.components.StatusPill
import com.example.ui.components.TemplatePickerDialog
import com.example.ui.theme.ChatColors
import com.example.ui.theme.rememberChatColors
import com.example.viewmodel.ManualReplyUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class RoomAiActionMode {
    SUGGEST,
    REGENERATE,
    POLISH
}

internal fun resolveRoomAiActionMode(
    draftText: String,
    isDraftAdminEdited: Boolean,
    hasAiDraftOrigin: Boolean
): RoomAiActionMode = when {
    draftText.isBlank() -> RoomAiActionMode.SUGGEST
    !isDraftAdminEdited && hasAiDraftOrigin -> RoomAiActionMode.REGENERATE
    else -> RoomAiActionMode.POLISH
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportantChatRoomScreen(
    thread: ImportantChatThread,
    messages: List<ImportantChatMessageEntity>,
    isPaused: Boolean,
    replyState: ManualReplyUiState,
    onBack: () -> Unit,
    onIntentChange: (String) -> Unit,
    onSelectStyle: (ManualReplyStyle) -> Unit,
    onDraftChange: (String) -> Unit,
    onGenerateDraft: () -> Unit,
    onRegenerateDraft: () -> Unit = {},
    onMarkDraftWrong: () -> Unit = {},
    onStartPolishDraft: () -> Unit = {},
    onSelectPolishGreeting: (DraftGreeting) -> Unit = {},
    onSelectPolishSalutation: (DraftSalutation) -> Unit = {},
    onApplyPolishDraft: () -> Unit = {},
    onRetryPolishDraft: () -> Unit = {},
    onCancelPolishDraft: () -> Unit = {},
    onSendReply: (Context) -> Unit,
    onOpenAndPaste: (Context) -> Unit = {},
    onMarkDone: () -> Unit,
    onResumeBot: () -> Unit,
    onDeleteThread: () -> Unit,
    onInfoMessage: (String) -> Unit,
    allowedContacts: List<AllowedContact> = emptyList(),
    ignoreGroups: Boolean = false,
    onRequestAddAllowed: () -> Unit = {},
    onRequestEditAllowedAlias: (AllowedContact) -> Unit = {},
    onRequestRemoveAllowed: (AllowedContact) -> Unit = {},
    onUpdateContactCustomerStatus: (contactKey: String, newStatus: CustomerStatus) -> Unit = { _, _ -> },
    replyTemplates: List<ReplyTemplate> = emptyList(),
    replyTemplateGroups: List<ReplyTemplateGroup> = emptyList(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val chatColors = rememberChatColors()
    val listState = rememberLazyListState()
    var showMenu by remember { mutableStateOf(false) }
    var showStatusMenu by remember { mutableStateOf(false) }
    var showTemplatePicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pendingPlaceholderAction by remember { mutableStateOf<String?>(null) }
    val draftPlaceholders = remember(replyState.draftText) {
        ManualReplyHelper.findPlaceholders(replyState.draftText)
    }
    val hasCustomerMessage = remember(messages, replyState.chat?.originalMessage, replyState.recentMessages) {
        messages.any { ChatMessageOrigin.fromString(it.origin) == ChatMessageOrigin.CUSTOMER } ||
            replyState.chat?.originalMessage?.isNotBlank() == true ||
            replyState.recentMessages.any { it.incomingMessage.isNotBlank() }
    }
    val aiActionMode = remember(
        replyState.draftText,
        replyState.isDraftAdminEdited,
        replyState.activeDraftLogId,
        replyState.lastDraftMeta
    ) {
        resolveRoomAiActionMode(
            draftText = replyState.draftText,
            isDraftAdminEdited = replyState.isDraftAdminEdited,
            hasAiDraftOrigin = replyState.activeDraftLogId > 0L || !replyState.lastDraftMeta.isNullOrBlank()
        )
    }
    val emptyTemplateToast = stringResource(R.string.room_template_empty_toast)
    val todayLabel = stringResource(R.string.chat_date_today)
    val yesterdayLabel = stringResource(R.string.chat_time_yesterday)
    val groupLabel = stringResource(R.string.chat_label_group)
    val pausedLabel = stringResource(R.string.chat_label_bot_paused)
    val canManageAllowed = !(thread.isGroup && ignoreGroups)
    val contactMatch = remember(thread.senderName, replyState.knownPhoneNumber, canManageAllowed, allowedContacts) {
        if (canManageAllowed) {
            AllowedContactHelper.matchIncoming(
                senderName = thread.senderName,
                phoneNumber = replyState.knownPhoneNumber,
                contacts = allowedContacts
            )
        } else {
            ContactMatchResult.None
        }
    }
    val allowedEntry = (contactMatch as? ContactMatchResult.Single)?.contact
    val ambiguousMatches = (contactMatch as? ContactMatchResult.Ambiguous)?.contacts.orEmpty()
    val displayName = remember(thread.senderName, replyState.knownPhoneNumber, canManageAllowed, allowedContacts) {
        if (canManageAllowed) {
            AllowedContactHelper.displayNameFor(
                identifier = thread.senderName,
                allowedContacts = allowedContacts,
                phoneNumber = replyState.knownPhoneNumber
            )
        } else {
            thread.senderName
        }
    }

    BackHandler {
        if (replyState.isPolishPanelVisible) {
            onCancelPolishDraft()
        } else {
            onBack()
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.chat_room_delete_title)) },
            text = { Text(stringResource(R.string.chat_room_delete_desc, displayName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDeleteThread()
                    },
                    modifier = Modifier.testTag("room_confirm_delete")
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showTemplatePicker) {
        TemplatePickerDialog(
            templates = replyTemplates,
            groups = replyTemplateGroups,
            onSelect = { tpl ->
                val nextDraft = if (replyState.draftText.isBlank()) {
                    tpl.reply
                } else {
                    "${replyState.draftText.trimEnd()}\n${tpl.reply}"
                }
                onDraftChange(nextDraft)
                showTemplatePicker = false
            },
            onDismiss = { showTemplatePicker = false }
        )
    }

    pendingPlaceholderAction?.let { actionType ->
        val isSend = actionType == "send"
        PlaceholderWarningDialog(
            placeholders = draftPlaceholders,
            confirmLabel = stringResource(
                if (isSend) R.string.polish_placeholder_send_anyway
                else R.string.polish_placeholder_open_anyway
            ),
            onConfirm = {
                pendingPlaceholderAction = null
                if (isSend) {
                    onSendReply(context)
                } else {
                    onOpenAndPaste(context)
                }
            },
            onDismiss = { pendingPlaceholderAction = null }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(chatColors.wallpaper)
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Header Ruang Chat bergaya WhatsApp
        Surface(
            color = chatColors.headerBackground,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("room_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = chatColors.bubbleText
                    )
                }
                SenderInitialAvatar(
                    name = displayName,
                    sizeDp = 40,
                    isGroup = thread.isGroup
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = chatColors.bubbleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (allowedEntry != null) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = stringResource(R.string.allowed_in_list_badge),
                                tint = chatColors.accent,
                                modifier = Modifier
                                    .size(15.dp)
                                    .testTag("room_allowed_badge")
                            )
                            if (allowedEntry.replyRule != ContactReplyRule.FOLLOW_MODE) {
                                ContactReplyRuleBadge(
                                    rule = allowedEntry.replyRule,
                                    modifier = Modifier.testTag("room_contact_rule_badge")
                                )
                            }
                        } else if (ambiguousMatches.isNotEmpty()) {
                            StatusPill(
                                text = stringResource(R.string.contacts_ambiguous_badge, ambiguousMatches.size),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                leadingIcon = Icons.Filled.WarningAmber,
                                modifier = Modifier.testTag("room_contact_ambiguous_badge")
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val subtitle = buildList {
                            if (thread.isGroup) add(groupLabel)
                            add(thread.appLabel)
                            if (isPaused) add(pausedLabel)
                        }.joinToString(" · ")
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isPaused) MaterialTheme.colorScheme.tertiary else chatColors.metaText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (allowedEntry != null) {
                            Box {
                                CustomerStatusBadge(
                                    status = allowedEntry.customerStatus,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { showStatusMenu = true }
                                        .testTag("room_customer_status_badge")
                                )
                                DropdownMenu(
                                    expanded = showStatusMenu,
                                    onDismissRequest = { showStatusMenu = false }
                                ) {
                                    CustomerStatus.entries.forEach { status ->
                                        val isSelected = allowedEntry.customerStatus == status
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = status.label,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            leadingIcon = if (isSelected) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Filled.CheckCircle,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            } else null,
                                            onClick = {
                                                showStatusMenu = false
                                                onUpdateContactCustomerStatus(allowedEntry.effectiveKey, status)
                                            },
                                            modifier = Modifier.testTag("room_status_option_${status.id}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.testTag("room_menu_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Menu percakapan",
                            tint = chatColors.bubbleText
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        if (canManageAllowed) {
                            if (allowedEntry == null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contacts_save_from_chat_action)) },
                                    leadingIcon = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        onRequestAddAllowed()
                                    },
                                    modifier = Modifier.testTag("room_menu_add_allowed")
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.contacts_edit_from_chat_action)) },
                                    leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        onRequestEditAllowedAlias(allowedEntry)
                                    },
                                    modifier = Modifier.testTag("room_menu_edit_alias")
                                )
                                CustomerStatus.entries.forEach { status ->
                                    val isCurrent = allowedEntry.customerStatus == status
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "${stringResource(R.string.contacts_customer_status_change_action)}: ${status.label}",
                                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        leadingIcon = if (isCurrent) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Filled.CheckCircle,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            showMenu = false
                                            onUpdateContactCustomerStatus(allowedEntry.effectiveKey, status)
                                        },
                                        modifier = Modifier.testTag("room_menu_status_${status.id}")
                                    )
                                }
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
                                        showMenu = false
                                        onRequestRemoveAllowed(allowedEntry)
                                    },
                                    modifier = Modifier.testTag("room_menu_remove_allowed")
                                )
                            }
                            HorizontalDivider()
                        }
                        if (thread.isImportant) {
                            DropdownMenuItem(
                                text = { Text(ImportantChatStatus.SELESAI.label) },
                                leadingIcon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
                                enabled = thread.status != ImportantChatStatus.SELESAI,
                                onClick = {
                                    showMenu = false
                                    onMarkDone()
                                },
                                modifier = Modifier.testTag("room_menu_done")
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.draft_log_generate_menu)) },
                            leadingIcon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null) },
                            enabled = !replyState.isGenerating && !replyState.isSending,
                            onClick = {
                                showMenu = false
                                if (replyState.activeDraftLogId > 0L) onRegenerateDraft() else onGenerateDraft()
                            },
                            modifier = Modifier.testTag("room_menu_generate_draft")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_room_open_source)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                val openIntent = ManualReplyHelper.buildWhatsAppOpenIntent(
                                    packageName = thread.packageName,
                                    phoneNumber = replyState.knownPhoneNumber,
                                    packageManager = context.packageManager
                                )
                                val opened = openIntent != null && runCatching {
                                    context.startActivity(openIntent)
                                    true
                                }.getOrDefault(false)
                                if (!opened) {
                                    onInfoMessage("Aplikasi tujuan tidak ditemukan.")
                                }
                            },
                            modifier = Modifier.testTag("room_menu_open_wa")
                        )
                        if (isPaused) {
                            DropdownMenuItem(
                                text = { Text("Aktifkan bot lagi") },
                                leadingIcon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onResumeBot()
                                },
                                modifier = Modifier.testTag("room_menu_resume_bot")
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.action_delete),
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showMenu = false
                                confirmDelete = true
                            },
                            modifier = Modifier.testTag("room_menu_delete")
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = ambiguousMatches.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("room_contact_ambiguous_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.contacts_ambiguous_warning, ambiguousMatches.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        // Pita Kategori & Ringkasan hanya untuk chat penting
        if (thread.isImportant) {
            val (catBg, catFg, catIcon) = categoryVisuals(thread.highestCategory)
            Surface(
                color = chatColors.headerBackground.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, chatColors.divider),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("room_category_banner")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = thread.highestCategory.label,
                            containerColor = catBg,
                            contentColor = catFg,
                            leadingIcon = catIcon
                        )
                        val (statusBg, statusFg) = statusVisuals(thread.status)
                        StatusPill(
                            text = thread.status.label,
                            containerColor = statusBg,
                            contentColor = statusFg
                        )
                        if (isPaused) {
                            StatusPill(
                                text = pausedLabel,
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                leadingIcon = Icons.Filled.PauseCircle
                            )
                        }
                    }
                    if (thread.summary.isNotBlank()) {
                        Text(
                            text = thread.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = chatColors.bubbleText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Daftar gelembung pesan dengan pemisah tanggal
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = chatColors.datePillBg,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.chat_room_empty_bubbles),
                                style = MaterialTheme.typography.bodySmall,
                                color = chatColors.datePillText,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(messages, key = { _, msg -> msg.id }) { index, message ->
                    val currentDayKey = dayKeyFor(message.timestamp)
                    val prevDayKey = if (index > 0) dayKeyFor(messages[index - 1].timestamp) else null
                    if (currentDayKey != prevDayKey) {
                        DateSeparatorChip(
                            label = formatDateSeparator(message.timestamp, todayLabel, yesterdayLabel),
                            chatColors = chatColors
                        )
                    }
                    ChatBubbleRow(
                        message = message,
                        isGroupThread = thread.isGroup,
                        chatColors = chatColors
                    )
                }
            }
        }

        // Error / warning banner
        AnimatedVisibility(visible = !replyState.errorMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = replyState.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        AnimatedVisibility(visible = !replyState.warningMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("room_warning_banner"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = replyState.warningMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        // Panel Rapikan AI (chip Salam/Sapaan + 1 draf + Pakai/Ulangi/Batal)
        AnimatedVisibility(visible = replyState.isPolishPanelVisible) {
            PolishDraftPanel(
                replyState = replyState,
                onSelectGreeting = onSelectPolishGreeting,
                onSelectSalutation = onSelectPolishSalutation,
                onApplyDraft = onApplyPolishDraft,
                onRetryDraft = onRetryPolishDraft,
                onCancelDraft = onCancelPolishDraft
            )
        }

        // Peringatan inline jika draf di kolom ketik masih berisi [isi ...]
        AnimatedVisibility(visible = draftPlaceholders.isNotEmpty() && !replyState.isPolishPanelVisible) {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("room_placeholder_warning_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(
                            R.string.polish_placeholder_banner,
                            draftPlaceholders.joinToString(", ")
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        // Info + tombol Buka & tempel bila balasan langsung tidak tersedia
        AnimatedVisibility(visible = !replyState.hasReplyAction) {
            Surface(
                color = chatColors.headerBackground,
                border = BorderStroke(1.dp, chatColors.divider),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("room_direct_unavailable_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.chat_room_direct_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = chatColors.bubbleText,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (draftPlaceholders.isNotEmpty()) {
                                pendingPlaceholderAction = "open_paste"
                            } else {
                                onOpenAndPaste(context)
                            }
                        },
                        enabled = replyState.draftText.isNotBlank() && !replyState.isSending && !replyState.isGenerating,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = chatColors.accent,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("room_open_paste_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.chat_room_open_paste_btn),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Label ringkas + tombol "Draf salah" & "Buat ulang" saat draf AI ada
        AnimatedVisibility(
            visible = !replyState.isPolishPanelVisible &&
                (replyState.activeDraftLogId > 0L ||
                    (replyState.draftText.isNotBlank() &&
                        (!replyState.lastDraftMeta.isNullOrBlank() || replyState.isDraftAdminEdited)))
        ) {
            val isMarkedWrong = replyState.activeDraftStatus == com.example.model.DraftEvaluationStatus.SALAH
            Surface(
                color = chatColors.composerBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("room_draft_status_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = if (isMarkedWrong) MaterialTheme.colorScheme.error else chatColors.accent,
                        modifier = Modifier.size(14.dp)
                    )
                    val labelText = when {
                        isMarkedWrong -> stringResource(R.string.draft_log_marked_wrong_badge)
                        replyState.isDraftAdminEdited -> stringResource(R.string.room_draft_edited_badge)
                        else -> {
                            val meta = replyState.lastDraftMeta.orEmpty()
                            if (meta.isNotBlank()) {
                                "${stringResource(R.string.room_draft_ai_badge)} · $meta"
                            } else {
                                stringResource(R.string.room_draft_ai_badge)
                            }
                        }
                    }
                    Text(
                        text = labelText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isMarkedWrong) MaterialTheme.colorScheme.error else chatColors.metaText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (replyState.activeDraftLogId > 0L) {
                        TextButton(
                            onClick = onMarkDraftWrong,
                            enabled = !isMarkedWrong && !replyState.isSending,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("room_mark_draft_wrong_btn")
                        ) {
                            Text(
                                text = if (isMarkedWrong) {
                                    stringResource(R.string.draft_log_marked_wrong_badge)
                                } else {
                                    stringResource(R.string.draft_log_mark_wrong_btn)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isMarkedWrong) {
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Bilah ketik bawah bergaya WhatsApp
        Surface(
            color = chatColors.composerBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val aiButtonEnabled = !replyState.isGenerating &&
                    !replyState.isSending &&
                    (aiActionMode != RoomAiActionMode.SUGGEST || hasCustomerMessage)
                val aiButtonLabel = when (aiActionMode) {
                    RoomAiActionMode.SUGGEST -> stringResource(R.string.room_ai_suggest_label)
                    RoomAiActionMode.REGENERATE -> stringResource(R.string.draft_log_regenerate_btn)
                    RoomAiActionMode.POLISH -> stringResource(R.string.polish_button_label)
                }
                val aiButtonCd = when (aiActionMode) {
                    RoomAiActionMode.SUGGEST -> stringResource(R.string.room_ai_suggest_cd)
                    RoomAiActionMode.REGENERATE -> stringResource(R.string.room_ai_regenerate_cd)
                    RoomAiActionMode.POLISH -> stringResource(R.string.polish_button_cd)
                }
                Surface(
                    onClick = {
                        when (aiActionMode) {
                            RoomAiActionMode.SUGGEST -> onGenerateDraft()
                            RoomAiActionMode.REGENERATE -> {
                                if (replyState.activeDraftLogId > 0L) onRegenerateDraft() else onGenerateDraft()
                            }
                            RoomAiActionMode.POLISH -> onStartPolishDraft()
                        }
                    },
                    enabled = aiButtonEnabled,
                    shape = RoundedCornerShape(24.dp),
                    color = if (aiActionMode == RoomAiActionMode.POLISH && replyState.isPolishPanelVisible) {
                        chatColors.outgoingBubble
                    } else {
                        chatColors.composerInputBg
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("room_ai_action_btn")
                ) {
                    val contentAlpha = if (aiButtonEnabled || replyState.isGenerating) 1f else 0.45f
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (replyState.isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = chatColors.accent
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = aiButtonCd,
                                tint = chatColors.accent.copy(alpha = contentAlpha),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = aiButtonLabel,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = chatColors.bubbleText.copy(alpha = contentAlpha),
                            maxLines = 1
                        )
                    }
                }

                FilledTonalIconButton(
                    onClick = {
                        if (replyTemplates.any { it.enabled }) {
                            showTemplatePicker = true
                        } else {
                            onInfoMessage(emptyTemplateToast)
                        }
                    },
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = chatColors.composerInputBg,
                        contentColor = chatColors.bubbleText
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("room_template_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ChatBubbleOutline,
                        contentDescription = stringResource(R.string.room_template_button_cd),
                        modifier = Modifier.size(20.dp)
                    )
                }

                OutlinedTextField(
                    value = replyState.draftText,
                    onValueChange = onDraftChange,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.chat_room_composer_hint),
                            color = chatColors.metaText
                        )
                    },
                    minLines = 1,
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = chatColors.composerInputBg,
                        unfocusedContainerColor = chatColors.composerInputBg,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = chatColors.bubbleText,
                        unfocusedTextColor = chatColors.bubbleText,
                        cursorColor = chatColors.accent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("room_composer_input")
                )

                if (replyState.hasReplyAction) {
                    FilledIconButton(
                        onClick = {
                            if (draftPlaceholders.isNotEmpty()) {
                                pendingPlaceholderAction = "send"
                            } else {
                                onSendReply(context)
                            }
                        },
                        enabled = replyState.draftText.isNotBlank() && !replyState.isSending && !replyState.isGenerating,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = chatColors.accent,
                            contentColor = Color.White,
                            disabledContainerColor = chatColors.composerInputBg,
                            disabledContentColor = chatColors.metaText
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("room_send_btn")
                    ) {
                        if (replyState.isSending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Kirim balasan"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubbleRow(
    message: ImportantChatMessageEntity,
    isGroupThread: Boolean,
    chatColors: ChatColors
) {
    val origin = ChatMessageOrigin.fromString(message.origin)
    val isOutgoing = origin.isOutgoing
    val bubbleColor = when (origin) {
        ChatMessageOrigin.CUSTOMER -> chatColors.incomingBubble
        ChatMessageOrigin.BOT -> chatColors.botBubble
        ChatMessageOrigin.ME, ChatMessageOrigin.FIXED -> chatColors.outgoingBubble
    }
    val textColor = chatColors.bubbleText
    val metaColor = chatColors.metaText
    val shape = if (isOutgoing) {
        RoundedCornerShape(topStart = 14.dp, topEnd = 3.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    } else {
        RoundedCornerShape(topStart = 3.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
    }
    val showGroupMemberName = !isOutgoing && (isGroupThread || message.isGroup) && message.memberSenderName.isNotBlank()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(if (isOutgoing) "chat_bubble_out_${message.id}" else "chat_bubble_in_${message.id}"),
        horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = bubbleColor,
            shape = shape,
            shadowElevation = 0.5.dp,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (showGroupMemberName) {
                    Text(
                        text = message.memberSenderName,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = chatColors.memberColorFor(message.memberSenderName),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (origin == ChatMessageOrigin.BOT || origin == ChatMessageOrigin.FIXED) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (origin == ChatMessageOrigin.BOT) {
                            Icon(
                                imageVector = Icons.Filled.SmartToy,
                                contentDescription = null,
                                tint = chatColors.accent,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = origin.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = chatColors.accent
                        )
                    }
                }
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor
                )
                Text(
                    text = formatClockTime(message.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = metaColor,
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}

@Composable
private fun DateSeparatorChip(
    label: String,
    chatColors: ChatColors
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = chatColors.datePillBg,
            shape = RoundedCornerShape(10.dp),
            shadowElevation = 0.5.dp
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = chatColors.datePillText,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
internal fun SenderInitialAvatar(
    name: String,
    sizeDp: Int = 46,
    isGroup: Boolean = false
) {
    val clean = name.trim()
    val initial = clean.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    val palette = listOf(
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer,
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    )
    val idx = (clean.lowercase().hashCode() and Int.MAX_VALUE) % palette.size
    val (bg, fg) = palette[idx]

    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        if (isGroup) {
            Icon(
                imageVector = Icons.Filled.Groups,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size((sizeDp * 0.55f).dp)
            )
        } else {
            Text(
                text = initial,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = fg
            )
        }
    }
}

private fun dayKeyFor(timestampMs: Long): Int {
    val cal = Calendar.getInstance().apply { timeInMillis = timestampMs }
    return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
}

private fun formatDateSeparator(
    timestampMs: Long,
    todayLabel: String,
    yesterdayLabel: String
): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val todayKey = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR)
    val targetKey = target.get(Calendar.YEAR) * 1000 + target.get(Calendar.DAY_OF_YEAR)
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yesterdayKey = yesterday.get(Calendar.YEAR) * 1000 + yesterday.get(Calendar.DAY_OF_YEAR)
    return when (targetKey) {
        todayKey -> todayLabel
        yesterdayKey -> yesterdayLabel
        else -> SimpleDateFormat("dd MMM yyyy", Locale.forLanguageTag("id-ID")).format(Date(timestampMs))
    }
}

private fun formatClockTime(timestampMs: Long): String =
    SimpleDateFormat("HH:mm", Locale.forLanguageTag("id-ID")).format(Date(timestampMs))

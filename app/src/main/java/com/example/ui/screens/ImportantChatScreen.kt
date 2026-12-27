package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PriceChange
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Forum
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
import com.example.data.ImportantChatMessageEntity
import com.example.data.ImportantChatThread
import com.example.model.AllowedContact
import com.example.model.ChatMessageOrigin
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.model.ReplyTemplate
import com.example.model.ReplyTemplateGroup
import com.example.service.ManualReplyStyle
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
    searchQuery: String,
    activeRoomThread: ImportantChatThread?,
    activeRoomMessages: List<ImportantChatMessageEntity>,
    manualReplyState: ManualReplyUiState,
    pendingOpenChatId: Long?,
    onSelectFilter: (ChatListFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onOpenRoom: (ImportantChatThread) -> Unit,
    onOpenRoomByChatId: (Long) -> Unit,
    onCloseRoom: () -> Unit,
    onConsumePendingOpenChat: () -> Unit,
    onManualReplyIntentChange: (String) -> Unit,
    onSelectManualReplyStyle: (ManualReplyStyle) -> Unit,
    onManualReplyDraftChange: (String) -> Unit,
    onGenerateManualReplyDraft: () -> Unit,
    onSendManualReply: (Context) -> Unit,
    onOpenAndPasteRoom: (Context, ImportantChatThread) -> Unit,
    onMarkRoomDone: (String) -> Unit,
    onResumeBot: (senderKey: String, senderName: String) -> Unit,
    onDeleteRoom: (String) -> Unit,
    onInfoMessage: (String) -> Unit,
    allowedContacts: List<AllowedContact> = emptyList(),
    replyTemplates: List<ReplyTemplate> = emptyList(),
    replyTemplateGroups: List<ReplyTemplateGroup> = emptyList(),
    onAddAllowedContact: (identifier: String, alias: String) -> Boolean = { _, _ -> false },
    modifier: Modifier = Modifier
) {
    val chatColors = rememberChatColors()
    var showNewChatSheet by remember { mutableStateOf(false) }

    LaunchedEffect(pendingOpenChatId, threads) {
        val targetId = pendingOpenChatId ?: return@LaunchedEffect
        if (allThreadsCount > 0) {
            onOpenRoomByChatId(targetId)
            onConsumePendingOpenChat()
        }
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
            onSendReply = onSendManualReply,
            onOpenAndPaste = { ctx -> onOpenAndPasteRoom(ctx, activeRoomThread) },
            onMarkDone = { onMarkRoomDone(activeRoomThread.senderKey) },
            onResumeBot = { onResumeBot(activeRoomThread.senderKey, activeRoomThread.senderName) },
            onDeleteThread = { onDeleteRoom(activeRoomThread.senderKey) },
            onInfoMessage = onInfoMessage,
            allowedContacts = allowedContacts,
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

            // Chip filter: Semua, Belum dibaca, Penting, Grup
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
                ChatFilterChipItem(
                    label = stringResource(R.string.chat_filter_group),
                    selected = selectedFilter == ChatListFilter.GROUP,
                    chatColors = chatColors,
                    testTag = "chat_filter_group",
                    onClick = { onSelectFilter(ChatListFilter.GROUP) }
                )
            }

            if (threads.isEmpty()) {
                EmptyImportantChatsState(
                    isFiltered = allThreadsCount > 0 || searchQuery.isNotBlank() || selectedFilter != ChatListFilter.ALL,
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
                    items(threads, key = { it.senderKey }) { thread ->
                        val displayName = if (thread.isGroup) {
                            thread.senderName
                        } else {
                            AllowedContactHelper.displayNameFor(thread.senderName, allowedContacts)
                        }
                        ChatThreadListRow(
                            thread = thread,
                            displayName = displayName,
                            isPaused = thread.senderKey in pausedSenderKeys,
                            chatColors = chatColors,
                            yesterdayLabel = yesterdayLabel,
                            botPrefix = botPrefix,
                            fixedPrefix = fixedPrefix,
                            mePrefix = mePrefix,
                            onClick = { onOpenRoom(thread) }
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

@Composable
private fun ChatThreadListRow(
    thread: ImportantChatThread,
    displayName: String,
    isPaused: Boolean,
    chatColors: ChatColors,
    yesterdayLabel: String,
    botPrefix: String,
    fixedPrefix: String,
    mePrefix: String,
    onClick: () -> Unit
) {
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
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

            if (thread.isImportant || isPaused) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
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
                    if (isPaused) {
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

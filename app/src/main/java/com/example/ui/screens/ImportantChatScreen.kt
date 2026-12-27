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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PriceChange
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AllowedContactHelper
import com.example.data.ImportantChatMessageEntity
import com.example.data.ImportantChatThread
import com.example.model.AllowedContact
import com.example.model.ChatMessageOrigin
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.service.ManualReplyStyle
import com.example.ui.components.StatusPill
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
    pausedSenderKeys: Set<String>,
    selectedStatus: ImportantChatStatus?,
    searchQuery: String,
    activeRoomThread: ImportantChatThread?,
    activeRoomMessages: List<ImportantChatMessageEntity>,
    manualReplyState: ManualReplyUiState,
    pendingOpenChatId: Long?,
    onSelectStatus: (ImportantChatStatus?) -> Unit,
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
    onMarkRoomDone: (String) -> Unit,
    onResumeBot: (senderKey: String, senderName: String) -> Unit,
    onDeleteRoom: (String) -> Unit,
    onInfoMessage: (String) -> Unit,
    allowedContacts: List<AllowedContact> = emptyList(),
    modifier: Modifier = Modifier
) {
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
            onMarkDone = { onMarkRoomDone(activeRoomThread.senderKey) },
            onResumeBot = { onResumeBot(activeRoomThread.senderKey, activeRoomThread.senderName) },
            onDeleteThread = { onDeleteRoom(activeRoomThread.senderKey) },
            onInfoMessage = onInfoMessage,
            allowedContacts = allowedContacts,
            modifier = modifier
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header Daftar Chat
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Chat Penting",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "$unresolvedCount perlu tindak lanjut · $allThreadsCount percakapan",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (unresolvedCount > 0) {
                StatusPill(
                    text = "$unresolvedCount aktif",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    leadingIcon = Icons.Filled.MarkChatUnread
                )
            }
        }

        // Kolom pencarian
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Cari nama, pesan, atau kategori…") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null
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
                            contentDescription = "Hapus pencarian"
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("important_search_input")
        )

        // Filter Status
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedStatus == null,
                onClick = { onSelectStatus(null) },
                label = { Text("Semua") },
                modifier = Modifier.testTag("important_status_all")
            )
            ImportantChatStatus.entries.forEach { status ->
                FilterChip(
                    selected = selectedStatus == status,
                    onClick = { onSelectStatus(status) },
                    label = { Text(status.label) },
                    modifier = Modifier.testTag("important_status_${status.name.lowercase()}")
                )
            }
        }

        if (threads.isEmpty()) {
            EmptyImportantChatsState(
                isFiltered = allThreadsCount > 0,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(threads, key = { it.senderKey }) { thread ->
                    val displayName = AllowedContactHelper.displayNameFor(thread.senderName, allowedContacts)
                    ChatThreadListRow(
                        thread = thread,
                        displayName = displayName,
                        isPaused = thread.senderKey in pausedSenderKeys,
                        onClick = { onOpenRoom(thread) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 74.dp, end = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatThreadListRow(
    thread: ImportantChatThread,
    displayName: String,
    isPaused: Boolean,
    onClick: () -> Unit
) {
    val (catBg, catFg, catIcon) = categoryVisuals(thread.highestCategory)
    val previewPrefix = when (thread.lastMessageOrigin) {
        ChatMessageOrigin.CUSTOMER -> ""
        ChatMessageOrigin.BOT -> "Bot: "
        ChatMessageOrigin.FIXED -> "Tetap: "
        ChatMessageOrigin.ME -> "Saya: "
    }
    val hasUnread = thread.unreadCount > 0
    val isUrgent = thread.status != ImportantChatStatus.SELESAI &&
        (thread.highestCategory == ImportantCategory.MENDESAK || thread.highestCategory == ImportantCategory.KOMPLAIN)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("important_thread_row_${thread.primaryChatId}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SenderInitialAvatar(name = displayName, sizeDp = 48)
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
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = if (hasUnread || isUrgent) FontWeight.Bold else FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatThreadTime(thread.lastTimestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasUnread) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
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
                    color = if (hasUnread) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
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
                            .background(MaterialTheme.colorScheme.primary)
                            .testTag("thread_unread_${thread.primaryChatId}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (thread.unreadCount > 99) "99+" else thread.unreadCount.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    text = thread.highestCategory.label,
                    containerColor = catBg,
                    contentColor = catFg,
                    leadingIcon = catIcon
                )
                if (thread.status == ImportantChatStatus.SELESAI) {
                    Text(
                        text = "Selesai",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (isPaused) {
                    Icon(
                        imageVector = Icons.Filled.PauseCircle,
                        contentDescription = "Bot dijeda",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Bot dijeda",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyImportantChatsState(
    isFiltered: Boolean,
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
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier.size(56.dp)
            )
            Text(
                text = if (isFiltered) "Tidak Ada Chat yang Cocok" else "Belum Ada Chat Penting",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (isFiltered) {
                    "Coba ubah pencarian atau filter status di atas."
                } else {
                    "Pesan mendesak, komplain, pencarian owner, atau permintaan yang butuh konfirmasi admin akan otomatis masuk ke sini."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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

private fun formatThreadTime(timestampMs: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val todayKey = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR)
    val targetKey = target.get(Calendar.YEAR) * 1000 + target.get(Calendar.DAY_OF_YEAR)
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yesterdayKey = yesterday.get(Calendar.YEAR) * 1000 + yesterday.get(Calendar.DAY_OF_YEAR)
    return when (targetKey) {
        todayKey -> SimpleDateFormat("HH:mm", Locale.forLanguageTag("id-ID")).format(Date(timestampMs))
        yesterdayKey -> "Kemarin"
        else -> SimpleDateFormat("dd MMM", Locale.forLanguageTag("id-ID")).format(Date(timestampMs))
    }
}

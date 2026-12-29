package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AllowedContactHelper
import com.example.data.ReplyLogEntity
import com.example.model.AllowedContact
import com.example.model.LogStatus
import com.example.service.PendingQueueItem
import com.example.ui.components.BalasAiContactDialog
import com.example.ui.components.StatusPill
import com.example.viewmodel.LogFilter
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    logs: List<ReplyLogEntity>,
    activeQueue: List<PendingQueueItem>,
    totalLogsCount: Int,
    selectedFilter: LogFilter,
    searchQuery: String,
    onSelectFilter: (LogFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onCancelPending: (String) -> Unit,
    onDeleteLog: (Long) -> Unit,
    onClearAll: () -> Unit,
    allowedContacts: List<AllowedContact> = emptyList(),
    onAddAllowedContact: (identifier: String, alias: String) -> Boolean = { _, _ -> false },
    onSaveContact: (contact: AllowedContact, editingKey: String?) -> Result<AllowedContact> = { contact, _ ->
        val ok = onAddAllowedContact(contact.identifier, contact.alias)
        if (ok) Result.success(contact) else Result.failure(IllegalArgumentException("Gagal menyimpan kontak."))
    },
    onOpenAndPaste: (ReplyLogEntity) -> Unit = {},
    draftEvaluationCount: Int = 0,
    onOpenDraftLogs: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showClearDialog by remember { mutableStateOf(false) }
    var pendingAddIdentifier by remember { mutableStateOf<String?>(null) }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeQueue.isNotEmpty()) {
        while (activeQueue.isNotEmpty()) {
            nowMs = System.currentTimeMillis()
            delay(500L)
        }
    }

    val pendingByRowId = remember(activeQueue) {
        activeQueue.filter { it.logRowId > 0L }.associateBy { it.logRowId }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.history_clear_confirm_title)) },
            text = { Text(stringResource(R.string.history_clear_confirm_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAll()
                        showClearDialog = false
                    },
                    modifier = Modifier.testTag("confirm_clear_logs_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_clear_all),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    pendingAddIdentifier?.let { identifier ->
        val isPhoneTitle = AllowedContact.isPhoneLikeString(identifier)
        BalasAiContactDialog(
            title = stringResource(R.string.contacts_dialog_add_title),
            initialName = if (isPhoneTitle) "" else identifier,
            initialWaNumber = if (isPhoneTitle) identifier else "",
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

    Column(modifier = modifier.fillMaxSize()) {
        // Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = stringResource(R.string.history_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (activeQueue.isNotEmpty()) {
                        "$totalLogsCount catatan · ${activeQueue.size} menunggu"
                    } else {
                        "$totalLogsCount catatan tersimpan lokal"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.TextButton(
                    onClick = onOpenDraftLogs,
                    modifier = Modifier.testTag("open_draft_log_from_history_btn")
                ) {
                    Text(
                        text = if (draftEvaluationCount > 0) {
                            stringResource(R.string.draft_log_open_with_count, draftEvaluationCount)
                        } else {
                            stringResource(R.string.draft_log_open_btn)
                        }
                    )
                }
                if (totalLogsCount > 0) {
                    IconButton(
                        onClick = { showClearDialog = true },
                        modifier = Modifier.testTag("clear_all_logs_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = stringResource(R.string.action_clear_all),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Search input
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text(stringResource(R.string.history_search_hint)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(
                            imageVector = Icons.Filled.Clear,
                            contentDescription = stringResource(R.string.cd_clear_search),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("history_search_input")
        )

        // Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LogFilter.entries.forEach { filter ->
                val label = when (filter) {
                    LogFilter.ALL -> stringResource(R.string.filter_all)
                    LogFilter.PENDING -> stringResource(R.string.filter_pending)
                    LogFilter.SENT -> stringResource(R.string.filter_sent)
                    LogFilter.SKIPPED -> stringResource(R.string.filter_skipped)
                    LogFilter.FAILED -> stringResource(R.string.filter_failed)
                }
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = { Text(label) },
                    modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                )
            }
        }

        if (logs.isEmpty()) {
            EmptyHistoryState(
                isFiltered = totalLogsCount > 0,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(logs, key = { it.id }) { log ->
                    val pendingItem = pendingByRowId[log.id]
                    val displayName = remember(log.senderName, allowedContacts) {
                        AllowedContactHelper.displayNameFor(log.senderName, allowedContacts)
                    }
                    val isAlreadyAllowed = remember(log.senderName, allowedContacts) {
                        AllowedContactHelper.isInList(log.senderName, allowedContacts)
                    }
                    LogEntryCard(
                        log = log,
                        displaySenderName = displayName,
                        isInAllowedList = isAlreadyAllowed,
                        pendingItem = pendingItem,
                        nowMs = nowMs,
                        onAddToAllowedList = { pendingAddIdentifier = log.senderName },
                        onOpenAndPaste = { onOpenAndPaste(log) },
                        onCancelPending = { pendingItem?.let { onCancelPending(it.senderKey) } },
                        onDelete = { onDeleteLog(log.id) }
                    )
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun EmptyHistoryState(
    isFiltered: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (!isFiltered) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_empty_logs),
                    contentDescription = stringResource(R.string.cd_empty_logs),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(240.dp)
                        .height(170.dp)
                )
            }
            Spacer(Modifier.height(20.dp))
        }
        Text(
            text = if (isFiltered) {
                stringResource(R.string.history_empty_filter)
            } else {
                stringResource(R.string.history_empty_title)
            },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        if (!isFiltered) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.history_empty_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun LogEntryCard(
    log: ReplyLogEntity,
    displaySenderName: String,
    isInAllowedList: Boolean,
    pendingItem: PendingQueueItem?,
    nowMs: Long,
    onAddToAllowedList: () -> Unit,
    onOpenAndPaste: () -> Unit,
    onCancelPending: () -> Unit,
    onDelete: () -> Unit
) {
    val status = LogStatus.fromString(log.status)
    val timeFormatter = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.forLanguageTag("id-ID")) }
    val formattedTime = remember(log.timestamp) { timeFormatter.format(Date(log.timestamp)) }

    val countdownText = pendingItem?.let {
        stringResource(R.string.queue_countdown_format, it.remainingSeconds(nowMs))
    }

    val (badgeText, badgeBg, badgeFg, badgeIcon) = when (status) {
        LogStatus.PENDING -> Quad(
            countdownText ?: stringResource(R.string.status_badge_pending),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Filled.Schedule
        )
        LogStatus.SENT -> Quad(
            stringResource(R.string.status_badge_sent),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Filled.CheckCircle
        )
        LogStatus.SKIPPED -> Quad(
            stringResource(R.string.status_badge_skipped),
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Outlined.FilterAlt
        )
        LogStatus.FAILED -> Quad(
            stringResource(R.string.status_badge_failed),
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Outlined.ErrorOutline
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Meta Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = displaySenderName.take(1).uppercase().ifBlank { "?" },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column {
                        Text(
                            text = displaySenderName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${log.appLabel} · $formattedTime",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(
                    text = badgeText,
                    containerColor = badgeBg,
                    contentColor = badgeFg,
                    leadingIcon = badgeIcon,
                    useMono = status == LogStatus.PENDING
                )
            }

            // Incoming Message Bubble
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(
                    topStart = 4.dp,
                    topEnd = 14.dp,
                    bottomEnd = 14.dp,
                    bottomStart = 14.dp
                ),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Text(
                        text = stringResource(R.string.label_incoming),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = log.incomingMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // AI Reply Bubble (if present)
            if (log.replyMessage.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(
                        topStart = 14.dp,
                        topEnd = 4.dp,
                        bottomEnd = 14.dp,
                        bottomStart = 14.dp
                    ),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = stringResource(R.string.label_reply),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = log.replyMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            // Reason / delay note
            if (log.reason.isNotBlank()) {
                Text(
                    text = log.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = when (status) {
                        LogStatus.FAILED -> MaterialTheme.colorScheme.error
                        LogStatus.PENDING -> MaterialTheme.colorScheme.secondary
                        LogStatus.SKIPPED -> MaterialTheme.colorScheme.tertiary
                        LogStatus.SENT -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            // Bottom Footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (log.modelId.isNotBlank()) {
                        StatusPill(
                            text = if (log.providerName.isNotBlank()) {
                                "${log.providerName} · ${log.modelId}"
                            } else {
                                log.modelId
                            },
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            useMono = true
                        )
                    }
                    if (log.latencyMs > 0L) {
                        Text(
                            text = "${log.latencyMs} ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (pendingItem != null) {
                    TextButton(
                        onClick = onCancelPending,
                        modifier = Modifier.testTag("history_cancel_pending_${log.id}")
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel_reply),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_log_${log.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_log),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            val canOpenAndPaste = status == LogStatus.FAILED && log.replyMessage.isNotBlank()
            val showAllowedRow = !log.isSimulated && log.senderName.isNotBlank()
            if (canOpenAndPaste) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onOpenAndPaste,
                        modifier = Modifier.testTag("history_open_paste_${log.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.failed_send_open_and_paste))
                    }
                }
            }
            if (showAllowedRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isInAllowedList) {
                        StatusPill(
                            text = stringResource(R.string.allowed_in_list_badge),
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            leadingIcon = Icons.Filled.Check
                        )
                    } else {
                        TextButton(
                            onClick = onAddToAllowedList,
                            modifier = Modifier.testTag("history_add_allowed_${log.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.allowed_add_from_history))
                        }
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

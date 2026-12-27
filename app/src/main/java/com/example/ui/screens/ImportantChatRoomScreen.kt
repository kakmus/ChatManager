package com.example.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AllowedContactHelper
import com.example.data.ImportantChatMessageEntity
import com.example.data.ImportantChatThread
import com.example.model.AllowedContact
import com.example.model.ChatMessageOrigin
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.service.ManualReplyHelper
import com.example.service.ManualReplyStyle
import com.example.ui.components.StatusPill
import com.example.viewmodel.ManualReplyUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
    onSendReply: (Context) -> Unit,
    onMarkDone: () -> Unit,
    onResumeBot: () -> Unit,
    onDeleteThread: () -> Unit,
    onInfoMessage: (String) -> Unit,
    allowedContacts: List<AllowedContact> = emptyList(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var showMenu by remember { mutableStateOf(false) }
    var showAiBar by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val displayName = remember(thread.senderName, allowedContacts) {
        AllowedContactHelper.displayNameFor(thread.senderName, allowedContacts)
    }

    BackHandler {
        if (showAiBar) {
            showAiBar = false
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
            title = { Text("Hapus Percakapan?") },
            text = { Text("Semua pesan dan catatan Chat Penting dari $displayName akan dihapus dari perangkat.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDeleteThread()
                    },
                    modifier = Modifier.testTag("room_confirm_delete")
                ) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Batal")
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Header Ruang Chat
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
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
                        contentDescription = "Kembali"
                    )
                }
                SenderInitialAvatar(
                    name = displayName,
                    sizeDp = 40
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isPaused) {
                            "${thread.appLabel} · Bot dijeda"
                        } else {
                            thread.appLabel
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isPaused) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.testTag("room_menu_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Menu percakapan"
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Selesai") },
                            leadingIcon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
                            enabled = thread.status != ImportantChatStatus.SELESAI,
                            onClick = {
                                showMenu = false
                                onMarkDone()
                            },
                            modifier = Modifier.testTag("room_menu_done")
                        )
                        DropdownMenuItem(
                            text = { Text("Buka WhatsApp") },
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
                                    onInfoMessage("Aplikasi WhatsApp tidak ditemukan.")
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
                                    "Hapus",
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

        // Pita Kategori & Ringkasan di atas
        val (catBg, catFg, catIcon) = categoryVisuals(thread.highestCategory)
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("room_category_banner")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                            text = "Bot dijeda",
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
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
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
                        Text(
                            text = "Belum ada gelembung pesan tersimpan untuk pengirim ini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                itemsIndexed(messages, key = { _, msg -> msg.id }) { index, message ->
                    val currentDayKey = dayKeyFor(message.timestamp)
                    val prevDayKey = if (index > 0) dayKeyFor(messages[index - 1].timestamp) else null
                    if (currentDayKey != prevDayKey) {
                        DateSeparatorChip(label = formatDateSeparator(message.timestamp))
                    }
                    ChatBubbleRow(message = message)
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

        // Panel AI (opsional: maksud balasan + gaya + buat draf ke kolom ketik)
        AnimatedVisibility(visible = showAiBar) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = replyState.adminIntent,
                        onValueChange = onIntentChange,
                        label = { Text("Maksud balasan (opsional)") },
                        placeholder = { Text("Contoh: sudah jadi, bisa diambil sore") },
                        singleLine = false,
                        maxLines = 2,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("room_ai_intent_input")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ManualReplyStyle.entries.forEach { style ->
                            FilterChip(
                                selected = replyState.selectedStyle == style,
                                onClick = { onSelectStyle(style) },
                                label = { Text(style.label) },
                                modifier = Modifier.testTag("room_ai_style_${style.name.lowercase()}")
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = replyState.lastDraftMeta ?: "Draf masuk ke kolom ketik, tidak langsung terkirim.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onGenerateDraft,
                            enabled = !replyState.isGenerating && !replyState.isSending,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("room_ai_generate_btn")
                        ) {
                            if (replyState.isGenerating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Menyusun…")
                            } else {
                                Icon(
                                    imageVector = if (replyState.draftText.isBlank()) {
                                        Icons.Filled.AutoAwesome
                                    } else {
                                        Icons.Filled.Refresh
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (replyState.draftText.isBlank()) "Buat draf" else "Buat ulang")
                            }
                        }
                    }
                }
            }
        }

        // Bilah ketik bawah: tombol "AI", kolom ketik, dan tombol kirim terpisah
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilledTonalIconButton(
                    onClick = { showAiBar = !showAiBar },
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (showAiBar) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        }
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("room_ai_toggle_btn")
                ) {
                    if (replyState.isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = "Buat draf AI",
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "AI",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = replyState.draftText,
                    onValueChange = onDraftChange,
                    placeholder = { Text("Tulis balasan…") },
                    minLines = 1,
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("room_composer_input")
                )

                FilledIconButton(
                    onClick = { onSendReply(context) },
                    enabled = replyState.draftText.isNotBlank() && !replyState.isSending && !replyState.isGenerating,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("room_send_btn")
                ) {
                    if (replyState.isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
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

@Composable
private fun ChatBubbleRow(message: ImportantChatMessageEntity) {
    val origin = ChatMessageOrigin.fromString(message.origin)
    val isOutgoing = origin.isOutgoing
    val bubbleColor = if (isOutgoing) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val textColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val shape = if (isOutgoing) {
        RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(if (isOutgoing) "chat_bubble_out_${message.id}" else "chat_bubble_in_${message.id}"),
        horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = bubbleColor,
            shape = shape,
            tonalElevation = if (isOutgoing) 1.dp else 0.dp,
            border = if (isOutgoing) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isOutgoing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (origin == ChatMessageOrigin.BOT) {
                            Icon(
                                imageVector = Icons.Filled.SmartToy,
                                contentDescription = null,
                                tint = textColor.copy(alpha = 0.8f),
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = origin.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = textColor.copy(alpha = 0.85f)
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
                    color = textColor.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}

@Composable
private fun DateSeparatorChip(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(50)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
internal fun SenderInitialAvatar(
    name: String,
    sizeDp: Int = 46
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
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = fg
        )
    }
}

private fun dayKeyFor(timestampMs: Long): Int {
    val cal = Calendar.getInstance().apply { timeInMillis = timestampMs }
    return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
}

private fun formatDateSeparator(timestampMs: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val todayKey = now.get(Calendar.YEAR) * 1000 + now.get(Calendar.DAY_OF_YEAR)
    val targetKey = target.get(Calendar.YEAR) * 1000 + target.get(Calendar.DAY_OF_YEAR)
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yesterdayKey = yesterday.get(Calendar.YEAR) * 1000 + yesterday.get(Calendar.DAY_OF_YEAR)
    return when (targetKey) {
        todayKey -> "Hari ini"
        yesterdayKey -> "Kemarin"
        else -> SimpleDateFormat("dd MMM yyyy", Locale.forLanguageTag("id-ID")).format(Date(timestampMs))
    }
}

private fun formatClockTime(timestampMs: Long): String =
    SimpleDateFormat("HH:mm", Locale.forLanguageTag("id-ID")).format(Date(timestampMs))

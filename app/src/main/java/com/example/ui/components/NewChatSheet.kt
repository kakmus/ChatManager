package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AllowedContact
import com.example.model.DraftGreeting
import com.example.model.DraftSalutation
import com.example.model.ReplyTemplate
import com.example.model.ReplyTemplateGroup
import com.example.service.ManualReplyHelper
import com.example.service.MessageFilterEngine
import com.example.viewmodel.ManualReplyUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatBottomSheet(
    templates: List<ReplyTemplate>,
    groups: List<ReplyTemplateGroup> = emptyList(),
    contacts: List<AllowedContact> = emptyList(),
    isAiConfigured: Boolean = false,
    polishState: ManualReplyUiState = ManualReplyUiState(),
    onStartPolish: (String) -> Unit = {},
    onSelectPolishGreeting: (DraftGreeting) -> Unit = {},
    onSelectPolishSalutation: (DraftSalutation) -> Unit = {},
    onApplyPolishDraft: () -> String? = { null },
    onRetryPolishDraft: () -> Unit = {},
    onCancelPolishDraft: () -> Unit = {},
    onResetPolish: () -> Unit = {},
    onAddAllowedContact: (identifier: String, alias: String) -> Boolean,
    onInfoMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    DisposableEffect(Unit) {
        onDispose { onResetPolish() }
    }
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val installedPackages = remember(context) {
        ManualReplyHelper.getInstalledWhatsAppPackages(context.packageManager)
    }
    val activeTemplates = remember(templates) {
        templates.filter { it.enabled }
    }

    var phoneInput by rememberSaveable { mutableStateOf("") }
    var pickedContactName by rememberSaveable { mutableStateOf("") }
    var messageInput by rememberSaveable { mutableStateOf("") }
    var selectedPackage by rememberSaveable(installedPackages) {
        mutableStateOf(installedPackages.firstOrNull().orEmpty())
    }
    var addToAllowlist by rememberSaveable { mutableStateOf(false) }
    var phoneError by remember { mutableStateOf<String?>(null) }
    var showTemplatePicker by remember { mutableStateOf(false) }
    var showContactPicker by remember { mutableStateOf(false) }
    var pendingPlaceholders by remember { mutableStateOf<List<String>?>(null) }

    val contactNoNumberMsg = stringResource(R.string.contacts_picker_missing_number_toast)
    val emptyPhoneMsg = stringResource(R.string.new_chat_phone_error_empty)
    val invalidPhoneMsg = stringResource(R.string.new_chat_phone_error_invalid)
    val openFailedMsg = stringResource(R.string.new_chat_open_failed)

    val normalizedPreview = remember(phoneInput) {
        ManualReplyHelper.extractPhoneNumberForWhatsApp(phoneInput)
    }

    if (showContactPicker) {
        BalasAiContactPickerDialog(
            contacts = contacts,
            onSelect = { selected ->
                val phone = selected.effectiveWaNumber
                if (phone.isBlank()) {
                    pickedContactName = selected.displayName
                    showContactPicker = false
                    onInfoMessage(contactNoNumberMsg)
                } else {
                    phoneInput = phone
                    pickedContactName = selected.displayName
                    phoneError = null
                    showContactPicker = false
                }
            },
            onDismiss = { showContactPicker = false }
        )
    }

    fun executeOpenWhatsApp(normalizedPhone: String) {
        if (addToAllowlist) {
            onAddAllowedContact(normalizedPhone, pickedContactName)
        }
        val intent = ManualReplyHelper.buildWhatsAppOpenIntent(
            packageName = selectedPackage,
            phoneNumber = normalizedPhone,
            packageManager = context.packageManager,
            prefillText = messageInput,
            strictPackage = true
        )
        val opened = intent != null && runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (opened) {
            onDismiss()
        } else {
            onInfoMessage(openFailedMsg)
        }
    }

    if (showTemplatePicker) {
        TemplatePickerDialog(
            templates = templates,
            groups = groups,
            onSelect = { tpl ->
                messageInput = tpl.reply
                showTemplatePicker = false
            },
            onDismiss = { showTemplatePicker = false }
        )
    }

    pendingPlaceholders?.let { placeholders ->
        AlertDialog(
            onDismissRequest = { pendingPlaceholders = null },
            icon = {
                Icon(
                    imageVector = Icons.Filled.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
                )
            },
            title = { Text(stringResource(R.string.new_chat_placeholder_warning_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.new_chat_placeholder_warning_desc,
                        placeholders.joinToString(", ")
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingPlaceholders = null
                        val validPhone = ManualReplyHelper.extractPhoneNumberForWhatsApp(phoneInput)
                        if (validPhone != null) {
                            executeOpenWhatsApp(validPhone)
                        }
                    },
                    modifier = Modifier.testTag("new_chat_placeholder_continue_button")
                ) {
                    Text(stringResource(R.string.new_chat_placeholder_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingPlaceholders = null },
                    modifier = Modifier.testTag("new_chat_placeholder_edit_button")
                ) {
                    Text(stringResource(R.string.new_chat_placeholder_edit))
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("new_chat_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.new_chat_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.new_chat_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Nomor + tombol Pilih kontak
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = {
                        phoneInput = it
                        pickedContactName = ""
                        phoneError = null
                    },
                    label = { Text(stringResource(R.string.new_chat_phone_label)) },
                    placeholder = { Text(stringResource(R.string.new_chat_phone_hint)) },
                    singleLine = true,
                    isError = phoneError != null,
                    supportingText = {
                        when {
                            phoneError != null -> Text(phoneError.orEmpty())
                            normalizedPreview != null -> Text(
                                stringResource(R.string.new_chat_phone_normalized_preview, normalizedPreview)
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_chat_phone_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (pickedContactName.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.new_chat_picked_contact_note, pickedContactName),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    OutlinedButton(
                        onClick = { showContactPicker = true },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("new_chat_pick_contact_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Contacts,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.new_chat_pick_contact))
                    }
                }
            }

            // Pesan + tombol Pilih templat
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = messageInput,
                    onValueChange = { messageInput = it },
                    label = { Text(stringResource(R.string.new_chat_message_label)) },
                    placeholder = { Text(stringResource(R.string.new_chat_message_hint)) },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_chat_message_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activeTemplates.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showTemplatePicker = true },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("new_chat_pick_template_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ChatBubbleOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.new_chat_pick_template))
                        }
                    }

                    OutlinedButton(
                        onClick = { onStartPolish(messageInput) },
                        enabled = messageInput.isNotBlank() && isAiConfigured && !polishState.isGenerating,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("new_chat_polish_btn"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = stringResource(R.string.polish_button_cd),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.polish_button_label))
                    }
                }

                if (!isAiConfigured && messageInput.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.new_chat_polish_no_key_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("new_chat_polish_no_key_note")
                    )
                }

                AnimatedVisibility(visible = polishState.isPolishPanelVisible) {
                    PolishDraftPanel(
                        replyState = polishState,
                        onSelectGreeting = onSelectPolishGreeting,
                        onSelectSalutation = onSelectPolishSalutation,
                        onApplyDraft = {
                            val polished = onApplyPolishDraft()
                            if (!polished.isNullOrBlank()) {
                                messageInput = polished
                            }
                        },
                        onRetryDraft = onRetryPolishDraft,
                        onCancelDraft = onCancelPolishDraft,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            // Pilihan WhatsApp / WhatsApp Business (hanya yang terpasang)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.new_chat_app_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (installedPackages.isEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.new_chat_no_whatsapp_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        installedPackages.forEach { pkg ->
                            val label = if (pkg == MessageFilterEngine.PKG_WHATSAPP_BUSINESS) {
                                stringResource(R.string.status_wa_business)
                            } else {
                                stringResource(R.string.status_wa_personal)
                            }
                            FilterChip(
                                selected = selectedPackage == pkg,
                                onClick = { selectedPackage = pkg },
                                label = { Text(label) },
                                modifier = Modifier.testTag("new_chat_app_chip_$pkg")
                            )
                        }
                    }
                }
            }

            // Opsi "Tambahkan ke daftar balasan" (default mati)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.new_chat_add_allowed_title),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.new_chat_add_allowed_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = addToAllowlist,
                        onCheckedChange = { addToAllowlist = it },
                        modifier = Modifier.testTag("new_chat_add_allowed_switch")
                    )
                }
            }

            Button(
                onClick = {
                    val trimmed = phoneInput.trim()
                    if (trimmed.isEmpty()) {
                        phoneError = emptyPhoneMsg
                        return@Button
                    }
                    val validPhone = ManualReplyHelper.extractPhoneNumberForWhatsApp(trimmed)
                    if (validPhone == null) {
                        phoneError = invalidPhoneMsg
                        return@Button
                    }
                    val placeholders = ManualReplyHelper.findPlaceholders(messageInput)
                    if (placeholders.isNotEmpty()) {
                        pendingPlaceholders = placeholders
                    } else {
                        executeOpenWhatsApp(validPhone)
                    }
                },
                enabled = installedPackages.isNotEmpty() && selectedPackage.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("new_chat_open_whatsapp_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.new_chat_open_whatsapp))
            }
        }
    }
}

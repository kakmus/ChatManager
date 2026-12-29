package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AllowedContactHelper
import com.example.model.AllowedContact
import com.example.model.ContactReplyRule
import com.example.model.CustomerStatus
import com.example.model.DraftSalutation
import com.example.service.ManualReplyHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BalasAiContactDialog(
    title: String,
    initialContact: AllowedContact? = null,
    initialName: String = "",
    initialWaNumber: String = "",
    initialWaNotificationName: String = "",
    defaultInAllowlist: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (contact: AllowedContact, editingKey: String?) -> Result<AllowedContact>
) {
    val editingKey = initialContact?.effectiveKey?.takeIf { it.isNotBlank() }

    var name by remember(initialContact, initialName) {
        mutableStateOf(initialContact?.alias?.ifBlank { initialContact.displayName } ?: initialName)
    }
    var waNumber by remember(initialContact, initialWaNumber) {
        mutableStateOf(initialContact?.effectiveWaNumber ?: initialWaNumber)
    }
    var waNotificationName by remember(initialContact, initialWaNotificationName) {
        mutableStateOf(initialContact?.effectiveWaNotificationName ?: initialWaNotificationName)
    }
    var selectedSalutation by remember(initialContact) {
        mutableStateOf(initialContact?.salutation)
    }
    var label by remember(initialContact) {
        mutableStateOf(initialContact?.label.orEmpty())
    }
    var notes by remember(initialContact) {
        mutableStateOf(initialContact?.notes.orEmpty())
    }
    var replyRule by remember(initialContact) {
        mutableStateOf(initialContact?.replyRule ?: ContactReplyRule.FOLLOW_MODE)
    }
    var customerStatus by remember(initialContact) {
        mutableStateOf(initialContact?.customerStatus ?: CustomerStatus.TANYA)
    }
    var inAllowlist by remember(initialContact, defaultInAllowlist) {
        mutableStateOf(initialContact?.inAllowlist ?: defaultInAllowlist)
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    val nameRequiredError = stringResource(R.string.contacts_error_name_required)
    val keyRequiredError = stringResource(R.string.contacts_error_key_required)
    val normalizedPhonePreview = remember(waNumber) {
        ManualReplyHelper.extractPhoneNumberForWhatsApp(waNumber)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        errorText = null
                    },
                    label = { Text(stringResource(R.string.contacts_name_label)) },
                    placeholder = { Text(stringResource(R.string.contacts_name_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_name_input")
                )

                OutlinedTextField(
                    value = waNumber,
                    onValueChange = {
                        waNumber = it
                        errorText = null
                    },
                    label = { Text(stringResource(R.string.contacts_wa_number_label)) },
                    placeholder = { Text(stringResource(R.string.contacts_wa_number_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    supportingText = if (normalizedPhonePreview != null) {
                        { Text(stringResource(R.string.new_chat_phone_normalized_preview, normalizedPhonePreview)) }
                    } else {
                        null
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_wa_number_input")
                )

                OutlinedTextField(
                    value = waNotificationName,
                    onValueChange = {
                        waNotificationName = it
                        errorText = null
                    },
                    label = { Text(stringResource(R.string.contacts_wa_notif_name_label)) },
                    placeholder = { Text(stringResource(R.string.contacts_wa_notif_name_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_wa_notif_name_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.contacts_salutation_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = selectedSalutation == null,
                            onClick = { selectedSalutation = null },
                            label = { Text(stringResource(R.string.contacts_salutation_default)) },
                            modifier = Modifier.testTag("contact_salutation_default")
                        )
                        DraftSalutation.entries.forEach { salutation ->
                            FilterChip(
                                selected = selectedSalutation == salutation,
                                onClick = { selectedSalutation = salutation },
                                label = { Text(salutation.label) },
                                modifier = Modifier.testTag("contact_salutation_${salutation.id}")
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.contacts_reply_rule_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ContactReplyRule.entries.forEach { rule ->
                            FilterChip(
                                selected = replyRule == rule,
                                onClick = { replyRule = rule },
                                label = { Text(rule.label) },
                                modifier = Modifier.testTag("contact_rule_${rule.id}")
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.contacts_customer_status_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CustomerStatus.entries.forEach { status ->
                            FilterChip(
                                selected = customerStatus == status,
                                onClick = { customerStatus = status },
                                label = { Text(status.label) },
                                modifier = Modifier.testTag("contact_customer_status_${status.id}")
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            if (waNumber.isNotBlank()) R.string.contacts_customer_status_auto_hint
                            else R.string.contacts_customer_status_manual_hint
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.contacts_label_field)) },
                    placeholder = { Text(stringResource(R.string.contacts_label_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_label_input")
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(stringResource(R.string.contacts_notes_label)) },
                    placeholder = { Text(stringResource(R.string.contacts_notes_hint)) },
                    supportingText = { Text(stringResource(R.string.contacts_notes_privacy_note)) },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_notes_input")
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.contacts_in_allowlist_title),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.contacts_in_allowlist_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = inAllowlist,
                            onCheckedChange = { inAllowlist = it },
                            modifier = Modifier.testTag("contact_in_allowlist_switch")
                        )
                    }
                }

                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("contact_dialog_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim()
                    val cleanPhone = waNumber.trim()
                    val cleanWaName = waNotificationName.trim()
                    if (cleanName.isEmpty()) {
                        errorText = nameRequiredError
                        return@Button
                    }
                    if (cleanPhone.isEmpty() && cleanWaName.isEmpty()) {
                        errorText = keyRequiredError
                        return@Button
                    }
                    val draft = AllowedContactHelper.buildNormalizedContact(
                        name = cleanName,
                        waNumber = cleanPhone,
                        waNotificationName = cleanWaName,
                        salutation = selectedSalutation,
                        label = label,
                        notes = notes,
                        replyRule = replyRule,
                        customerStatus = customerStatus,
                        lastSyncedTicketSignature = initialContact?.lastSyncedTicketSignature.orEmpty(),
                        inAllowlist = inAllowlist,
                        existingId = initialContact?.id.orEmpty()
                    )
                    val res = onSave(draft, editingKey)
                    if (res.isFailure) {
                        errorText = res.exceptionOrNull()?.message ?: keyRequiredError
                    }
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("contact_dialog_save_btn")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BalasAiContactPickerDialog(
    contacts: List<AllowedContact>,
    onSelect: (AllowedContact) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(contacts, query) {
        val searched = AllowedContactHelper.searchContacts(contacts, query)
        searched.sortedByDescending { it.effectiveWaNumber.isNotBlank() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.contacts_picker_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (contacts.isNotEmpty()) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.contacts_search_hint)) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.cd_clear_search)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("new_chat_contact_search_input")
                    )
                }

                when {
                    contacts.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.contacts_picker_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }

                    filtered.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.contacts_empty_filtered),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }

                    else -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                        ) {
                            LazyColumn {
                                items(filtered, key = { it.effectiveKey + "|" + it.displayName }) { contact ->
                                    val phone = contact.effectiveWaNumber
                                    val hasPhone = phone.isNotBlank()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelect(contact) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                            .testTag("new_chat_contact_item_${contact.effectiveKey}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.PersonOutline,
                                            contentDescription = null,
                                            tint = if (hasPhone) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = contact.displayName,
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontWeight = FontWeight.Medium
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (hasPhone) {
                                                    phone
                                                } else {
                                                    stringResource(R.string.contacts_picker_no_number)
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (hasPhone) {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                } else {
                                                    MaterialTheme.colorScheme.tertiary
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(3.dp))
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                CustomerStatusBadge(status = contact.customerStatus)
                                                if (contact.label.isNotBlank()) {
                                                    Text(
                                                        text = contact.label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.align(Alignment.CenterVertically)
                                                    )
                                                }
                                                if (contact.replyRule != ContactReplyRule.FOLLOW_MODE) {
                                                    ContactReplyRuleBadge(rule = contact.replyRule)
                                                }
                                            }
                                        }
                                    }
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun ContactReplyRuleBadge(
    rule: ContactReplyRule,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (rule) {
        ContactReplyRule.FOLLOW_MODE ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        ContactReplyRule.ALWAYS_DRAFT ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ContactReplyRule.NEVER_REPLY ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Text(
            text = rule.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun CustomerStatusBadge(
    status: CustomerStatus,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (status) {
        CustomerStatus.TANYA ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        CustomerStatus.SERVIS_AKTIF ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        CustomerStatus.SELESAI_GARANSI ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

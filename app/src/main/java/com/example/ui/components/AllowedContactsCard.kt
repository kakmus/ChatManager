package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AllowedContactHelper
import com.example.model.AllowedContact

@Composable
fun AllowedContactsSection(
    onlyAllowedEnabled: Boolean,
    allowedContacts: List<AllowedContact>,
    onToggleOnlyAllowed: (Boolean) -> Unit,
    onAddContact: (identifier: String, alias: String) -> Boolean,
    onUpdateContact: (oldIdentifier: String, newIdentifier: String, newAlias: String) -> Boolean,
    onRemoveContact: (identifier: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var editingContact by remember { mutableStateOf<AllowedContact?>(null) }
    var pendingDelete by remember { mutableStateOf<AllowedContact?>(null) }

    if (showAddDialog) {
        AllowedContactDialog(
            title = stringResource(R.string.allowed_add_title),
            initialIdentifier = "",
            initialAlias = "",
            existingContacts = allowedContacts,
            editingIdentifier = null,
            onDismiss = { showAddDialog = false },
            onConfirm = { id, alias ->
                if (onAddContact(id, alias)) {
                    showAddDialog = false
                    true
                } else {
                    false
                }
            }
        )
    }

    editingContact?.let { target ->
        AllowedContactDialog(
            title = stringResource(R.string.allowed_edit_title),
            initialIdentifier = target.identifier,
            initialAlias = target.alias,
            existingContacts = allowedContacts,
            editingIdentifier = target.identifier,
            onDismiss = { editingContact = null },
            onConfirm = { id, alias ->
                if (onUpdateContact(target.identifier, id, alias)) {
                    editingContact = null
                    true
                } else {
                    false
                }
            }
        )
    }

    pendingDelete?.let { target ->
        AllowedContactDeleteConfirmDialog(
            contact = target,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                onRemoveContact(target.identifier)
                pendingDelete = null
            }
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = stringResource(R.string.allowed_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.allowed_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = onlyAllowedEnabled,
                onCheckedChange = onToggleOnlyAllowed,
                modifier = Modifier.testTag("switch_only_allowed")
            )
        }

        if (onlyAllowedEnabled && allowedContacts.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("allowed_empty_warning"),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.allowed_empty_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.allowed_count_format, allowedContacts.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = { showAddDialog = true },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("add_allowed_contact_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.PersonAdd,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.allowed_add_btn))
            }
        }

        if (allowedContacts.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    allowedContacts.forEachIndexed { index, contact ->
                        val hasAlias = contact.alias.isNotBlank()
                        val displayTitle = if (hasAlias) contact.alias.trim() else contact.identifier
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                                .testTag("allowed_contact_row_$index"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayTitle,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (hasAlias) {
                                    Text(
                                        text = contact.identifier,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { editingContact = contact },
                                modifier = Modifier.testTag("edit_allowed_contact_$index")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = stringResource(R.string.allowed_cd_edit),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = { pendingDelete = contact },
                                modifier = Modifier.testTag("delete_allowed_contact_$index")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = stringResource(R.string.allowed_cd_delete),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        if (index < allowedContacts.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AllowedContactDeleteConfirmDialog(
    contact: AllowedContact,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val display = contact.alias.trim().ifEmpty { contact.identifier }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.allowed_delete_confirm_title)) },
        text = { Text(stringResource(R.string.allowed_delete_confirm_desc, display)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_delete_allowed_contact")
            ) {
                Text(
                    text = stringResource(R.string.action_delete),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun AllowedContactDialog(
    title: String,
    initialIdentifier: String,
    initialAlias: String,
    existingContacts: List<AllowedContact>,
    editingIdentifier: String?,
    onDismiss: () -> Unit,
    onConfirm: (identifier: String, alias: String) -> Boolean,
    identifierReadOnly: Boolean = false,
    aliasLabel: String? = null
) {
    var identifier by remember(initialIdentifier) { mutableStateOf(initialIdentifier) }
    var alias by remember(initialAlias) { mutableStateOf(initialAlias) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val emptyError = stringResource(R.string.allowed_empty_error)
    val duplicateError = stringResource(R.string.allowed_duplicate_error)
    val resolvedAliasLabel = aliasLabel ?: stringResource(R.string.allowed_alias_label)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = identifier,
                    onValueChange = {
                        if (!identifierReadOnly) {
                            identifier = it
                            errorText = null
                        }
                    },
                    readOnly = identifierReadOnly,
                    label = { Text(stringResource(R.string.allowed_identifier_label)) },
                    placeholder = { Text(stringResource(R.string.allowed_identifier_hint)) },
                    singleLine = true,
                    isError = errorText != null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("allowed_identifier_input")
                )
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text(resolvedAliasLabel) },
                    placeholder = { Text(stringResource(R.string.allowed_alias_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("allowed_alias_input")
                )
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("allowed_dialog_error")
                    )
                }
                Text(
                    text = stringResource(R.string.allowed_alias_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanId = if (identifierReadOnly) initialIdentifier else identifier.trim()
                    val normId = AllowedContactHelper.normalizeIdentifier(cleanId)
                    if (normId.isEmpty()) {
                        errorText = emptyError
                        return@Button
                    }
                    val editingNorm = editingIdentifier?.let(AllowedContactHelper::normalizeIdentifier)
                    val isDuplicate = existingContacts.any { item ->
                        val itemNorm = AllowedContactHelper.normalizeIdentifier(item.identifier)
                        itemNorm == normId && itemNorm != editingNorm
                    }
                    if (isDuplicate) {
                        errorText = duplicateError
                        return@Button
                    }
                    if (!onConfirm(cleanId, alias.trim())) {
                        errorText = duplicateError
                    }
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("allowed_dialog_save_button")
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

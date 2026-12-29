package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.CustomReplyDefaults
import com.example.model.CustomReplyProfile
import com.example.model.MessageKind
import com.example.model.ReplyActionType

@Composable
fun FullAutoGuardInfoBanner(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("full_auto_guard_info_banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.reply_mode_full_auto_guard_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = stringResource(R.string.reply_mode_full_auto_guard_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dismiss_full_auto_guard_info_btn")
                ) {
                    Text(stringResource(R.string.reply_mode_info_ack))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomReplyProfileEditor(
    profiles: List<CustomReplyProfile>,
    activeProfile: CustomReplyProfile,
    onSelectProfile: (String) -> Unit,
    onCreateProfile: (name: String, rules: Map<MessageKind, ReplyActionType>) -> CustomReplyProfile?,
    onUpdateProfile: (profileId: String, newName: String?, rules: Map<MessageKind, ReplyActionType>?) -> Boolean,
    onDeleteProfile: (profileId: String) -> Boolean,
    modifier: Modifier = Modifier
) {
    var draftRules by remember(activeProfile.id, activeProfile.updatedAt) {
        mutableStateOf(CustomReplyDefaults.normalizedRules(activeProfile.rules))
    }
    var pendingSelectProfile by remember { mutableStateOf<CustomReplyProfile?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showSaveConfirmDialog by remember { mutableStateOf(false) }

    val hasUnsavedChanges = remember(draftRules, activeProfile) {
        MessageKind.entries.any { kind -> draftRules[kind] != activeProfile.actionFor(kind) }
    }
    val riskyAutoKinds = remember(draftRules) {
        MessageKind.entries.filter { it.isRiskyAuto && draftRules[it] == ReplyActionType.AUTO }
    }

    if (showCreateDialog) {
        CustomProfileNameDialog(
            title = stringResource(R.string.reply_mode_custom_new_btn),
            initialName = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                onCreateProfile(name, draftRules)
                showCreateDialog = false
            }
        )
    }

    if (showRenameDialog) {
        CustomProfileNameDialog(
            title = stringResource(R.string.reply_mode_custom_rename_btn),
            initialName = activeProfile.name,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                onUpdateProfile(activeProfile.id, newName, null)
                showRenameDialog = false
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.reply_mode_custom_delete_title)) },
            text = { Text(stringResource(R.string.reply_mode_custom_delete_desc, activeProfile.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteProfile(activeProfile.id)
                        showDeleteDialog = false
                    },
                    modifier = Modifier.testTag("confirm_delete_custom_profile_btn")
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    pendingSelectProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSelectProfile = null },
            title = { Text(stringResource(R.string.reply_mode_confirm_profile_title, target.name)) },
            text = { Text(stringResource(R.string.reply_mode_confirm_profile_desc, target.name)) },
            confirmButton = {
                Button(
                    onClick = {
                        onSelectProfile(target.id)
                        pendingSelectProfile = null
                    },
                    modifier = Modifier.testTag("confirm_select_custom_profile_btn")
                ) {
                    Text("Aktifkan")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingSelectProfile = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showSaveConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showSaveConfirmDialog = false },
            title = { Text(stringResource(R.string.reply_mode_confirm_update_title, activeProfile.name)) },
            text = { Text(stringResource(R.string.reply_mode_confirm_update_desc)) },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateProfile(activeProfile.id, null, draftRules)
                        showSaveConfirmDialog = false
                    },
                    modifier = Modifier.testTag("confirm_update_custom_profile_btn")
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveConfirmDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("custom_reply_profile_editor")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.reply_mode_custom_profiles_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                profiles.forEach { profile ->
                    val selected = profile.id == activeProfile.id
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (!selected) pendingSelectProfile = profile
                        },
                        label = { Text(profile.name) },
                        modifier = Modifier.testTag("custom_profile_chip_${profile.id}")
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { showCreateDialog = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("custom_profile_create_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.reply_mode_custom_new_btn))
                }
                OutlinedButton(
                    onClick = { showRenameDialog = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("custom_profile_rename_btn")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.reply_mode_custom_rename_btn))
                }
                OutlinedButton(
                    onClick = { showDeleteDialog = true },
                    enabled = profiles.size > 1,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("custom_profile_delete_btn")
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = null,
                        tint = if (profiles.size > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.reply_mode_custom_delete_btn),
                        color = if (profiles.size > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = stringResource(R.string.reply_mode_custom_mixed_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            AnimatedVisibility(visible = riskyAutoKinds.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_profile_risky_warning")
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(
                                R.string.reply_mode_custom_risky_warning,
                                riskyAutoKinds.joinToString(", ") { it.label }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            MessageKind.entries.forEach { kind ->
                val currentAction = draftRules[kind] ?: activeProfile.actionFor(kind)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = kind.label,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ReplyActionType.entries.forEach { action ->
                            val selected = currentAction == action
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    draftRules = draftRules.toMutableMap().apply {
                                        put(kind, action)
                                    }
                                },
                                label = { Text(action.label) },
                                modifier = Modifier.testTag("custom_rule_${kind.id}_${action.id}")
                            )
                        }
                    }
                }
            }

            Button(
                onClick = { showSaveConfirmDialog = true },
                enabled = hasUnsavedChanges,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("custom_profile_save_btn")
            ) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.reply_mode_custom_save_btn))
            }
        }
    }
}

@Composable
private fun CustomProfileNameDialog(
    title: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val canSave = name.trim().isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text(stringResource(R.string.reply_mode_custom_name_label)) },
                placeholder = { Text(stringResource(R.string.reply_mode_custom_name_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_profile_name_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim()) },
                enabled = canSave,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("custom_profile_name_save_btn")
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

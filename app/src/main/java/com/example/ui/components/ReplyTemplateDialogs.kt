package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ReplyTemplateRepository
import com.example.model.ReplyTemplate
import com.example.model.ReplyTemplateGroup
import com.example.model.ReplyTemplateGroupValidationResult
import com.example.model.ReplyTemplateValidationResult

@Composable
fun ReplyTemplateEditorDialog(
    titleRes: Int,
    initialTemplate: ReplyTemplate?,
    initialGroupId: String?,
    existingTemplates: List<ReplyTemplate>,
    groups: List<ReplyTemplateGroup>,
    onDismiss: () -> Unit,
    onSave: (id: String, title: String, reply: String, enabled: Boolean, groupId: String?) -> ReplyTemplateValidationResult
) {
    var title by remember(initialTemplate) { mutableStateOf(initialTemplate?.title.orEmpty()) }
    var id by remember(initialTemplate) { mutableStateOf(initialTemplate?.id.orEmpty()) }
    var idEditedManually by remember(initialTemplate) { mutableStateOf(initialTemplate != null) }
    var reply by remember(initialTemplate) { mutableStateOf(initialTemplate?.reply.orEmpty()) }
    var enabled by remember(initialTemplate) { mutableStateOf(initialTemplate?.enabled ?: true) }
    var selectedGroupId by remember(initialTemplate, initialGroupId, groups) {
        val candidate = initialTemplate?.groupId ?: initialGroupId
        mutableStateOf(candidate?.takeIf { cid -> groups.any { it.id == cid } })
    }
    var validation by remember { mutableStateOf<ReplyTemplateValidationResult?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        if (!idEditedManually) {
                            id = ReplyTemplateRepository.slugifyId(it)
                        }
                        validation = null
                    },
                    label = { Text(stringResource(R.string.templates_field_title)) },
                    placeholder = { Text(stringResource(R.string.templates_field_title_hint)) },
                    singleLine = true,
                    isError = validation?.titleError != null,
                    supportingText = validation?.titleError?.let { msg -> { Text(msg) } },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("template_title_input")
                )

                OutlinedTextField(
                    value = id,
                    onValueChange = {
                        id = it
                        idEditedManually = true
                        validation = null
                    },
                    label = { Text(stringResource(R.string.templates_field_id)) },
                    placeholder = { Text(stringResource(R.string.templates_field_id_hint)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelMedium,
                    isError = validation?.idError != null,
                    supportingText = validation?.idError?.let { msg -> { Text(msg) } },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("template_id_input")
                )

                if (groups.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.templates_field_group),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedGroupId == null,
                                onClick = { selectedGroupId = null },
                                label = { Text(stringResource(R.string.templates_ungrouped)) },
                                modifier = Modifier.testTag("template_dialog_group_none")
                            )
                            groups.forEach { group ->
                                FilterChip(
                                    selected = selectedGroupId == group.id,
                                    onClick = { selectedGroupId = group.id },
                                    label = { Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.testTag("template_dialog_group_${group.id}")
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = reply,
                    onValueChange = {
                        reply = it
                        validation = null
                    },
                    label = { Text(stringResource(R.string.templates_field_reply)) },
                    placeholder = { Text(stringResource(R.string.templates_field_reply_hint)) },
                    minLines = 3,
                    maxLines = 6,
                    isError = validation?.replyError != null,
                    supportingText = validation?.replyError?.let { msg -> { Text(msg) } },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("template_reply_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.templates_field_enabled),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                        modifier = Modifier.testTag("template_dialog_enabled_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val localCheck = ReplyTemplateRepository.validateTemplate(
                        id = id,
                        title = title,
                        reply = reply,
                        existingTemplates = existingTemplates,
                        editingOriginalId = initialTemplate?.id
                    )
                    if (!localCheck.isValid) {
                        validation = localCheck
                    } else {
                        validation = onSave(id, title, reply, enabled, selectedGroupId)
                    }
                },
                modifier = Modifier.testTag("template_dialog_save_button")
            ) {
                Text(stringResource(R.string.action_save))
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
fun ReplyTemplateGroupsDialog(
    groups: List<ReplyTemplateGroup>,
    templates: List<ReplyTemplate>,
    onAddGroup: (String) -> ReplyTemplateGroupValidationResult,
    onRenameGroup: (groupId: String, newName: String) -> ReplyTemplateGroupValidationResult,
    onMoveGroup: (groupId: String, moveUp: Boolean) -> Unit,
    onDeleteGroup: (groupId: String) -> Unit,
    onDismiss: () -> Unit
) {
    var newGroupName by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf<String?>(null) }
    var renamingGroup by remember { mutableStateOf<ReplyTemplateGroup?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var renameError by remember { mutableStateOf<String?>(null) }
    var deletingGroup by remember { mutableStateOf<ReplyTemplateGroup?>(null) }

    renamingGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { renamingGroup = null },
            title = { Text(stringResource(R.string.templates_group_rename_title)) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = {
                        renameDraft = it
                        renameError = null
                    },
                    label = { Text(stringResource(R.string.templates_group_name_label)) },
                    singleLine = true,
                    isError = renameError != null,
                    supportingText = renameError?.let { msg -> { Text(msg) } },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_rename_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val res = onRenameGroup(group.id, renameDraft)
                        if (res.isValid) {
                            renamingGroup = null
                        } else {
                            renameError = res.nameError
                        }
                    },
                    modifier = Modifier.testTag("group_rename_save_button")
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingGroup = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    deletingGroup?.let { group ->
        val countInGroup = templates.count { it.groupId == group.id }
        AlertDialog(
            onDismissRequest = { deletingGroup = null },
            title = { Text(stringResource(R.string.templates_group_delete_title)) },
            text = {
                Text(stringResource(R.string.templates_group_delete_desc, group.name, countInGroup))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteGroup(group.id)
                        deletingGroup = null
                    },
                    modifier = Modifier.testTag("group_confirm_delete_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingGroup = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.templates_groups_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newGroupName,
                        onValueChange = {
                            newGroupName = it
                            addError = null
                        },
                        label = { Text(stringResource(R.string.templates_group_name_label)) },
                        placeholder = { Text(stringResource(R.string.templates_group_name_hint)) },
                        singleLine = true,
                        isError = addError != null,
                        supportingText = addError?.let { msg -> { Text(msg) } },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("group_new_name_input")
                    )
                    Button(
                        onClick = {
                            val res = onAddGroup(newGroupName)
                            if (res.isValid) {
                                newGroupName = ""
                                addError = null
                            } else {
                                addError = res.nameError
                            }
                        },
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .height(48.dp)
                            .testTag("group_add_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.templates_group_add_btn),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (groups.isEmpty()) {
                    Text(
                        text = stringResource(R.string.templates_groups_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    groups.forEachIndexed { index, group ->
                        val count = templates.count { it.groupId == group.id }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("group_manage_row_${group.id}"),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = group.name,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = stringResource(R.string.templates_group_count_format, count),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { onMoveGroup(group.id, true) },
                                        enabled = index > 0,
                                        modifier = Modifier.testTag("group_move_up_${group.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ArrowUpward,
                                            contentDescription = stringResource(R.string.templates_group_cd_move_up),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onMoveGroup(group.id, false) },
                                        enabled = index < groups.lastIndex,
                                        modifier = Modifier.testTag("group_move_down_${group.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ArrowDownward,
                                            contentDescription = stringResource(R.string.templates_group_cd_move_down),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    IconButton(
                                        onClick = {
                                            renamingGroup = group
                                            renameDraft = group.name
                                            renameError = null
                                        },
                                        modifier = Modifier.testTag("group_rename_btn_${group.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Edit,
                                            contentDescription = stringResource(R.string.templates_group_cd_rename),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { deletingGroup = group },
                                        modifier = Modifier.testTag("group_delete_btn_${group.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = stringResource(R.string.templates_group_cd_delete),
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
fun MoveTemplatesGroupDialog(
    selectedCount: Int,
    groups: List<ReplyTemplateGroup>,
    onSelectGroup: (targetGroupId: String?) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.templates_move_dialog_title, selectedCount)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.templates_move_dialog_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                MoveGroupOptionRow(
                    label = stringResource(R.string.templates_ungrouped),
                    testTag = "move_target_group_none",
                    onClick = { onSelectGroup(null) }
                )

                groups.forEach { group ->
                    MoveGroupOptionRow(
                        label = group.name,
                        testTag = "move_target_group_${group.id}",
                        onClick = { onSelectGroup(group.id) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun MoveGroupOptionRow(
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PromptPresetHelper
import com.example.model.PromptPreset

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PromptPresetsCard(
    presets: List<PromptPreset>,
    selectedPresetId: String,
    activePresetId: String,
    draftPrompt: String,
    isDirty: Boolean,
    presetEnabled: Boolean = true,
    onTogglePresetEnabled: (Boolean) -> Unit = {},
    onSelectPreset: (PromptPreset) -> Unit,
    onDraftChange: (String) -> Unit,
    onSave: () -> Unit,
    onAddPresetClick: () -> Unit,
    onResetClick: (PromptPreset) -> Unit,
    onRenameClick: (PromptPreset) -> Unit,
    onDuplicateClick: (PromptPreset) -> Unit,
    onDeleteClick: (PromptPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val selectedPreset = remember(presets, selectedPresetId) {
        presets.firstOrNull { it.id == selectedPresetId }
    }
    val showResetButton = remember(selectedPreset, draftPrompt) {
        selectedPreset != null && !selectedPreset.isCustom && (
            PromptPresetHelper.isCustomized(selectedPreset) ||
                draftPrompt.trim() != (PromptPresetHelper.defaultPromptFor(selectedPreset.id)?.trim().orEmpty())
            )
    }
    val isDraftBlank = draftPrompt.isBlank()

    SectionCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(modifier = Modifier.weight(1f)) {
                SectionHeader(
                    title = stringResource(R.string.settings_section_prompt),
                    icon = Icons.Outlined.EditNote
                )
            }
            if (isDirty) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.testTag("prompt_unsaved_badge")
                ) {
                    Text(
                        text = stringResource(R.string.preset_unsaved_label),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.preset_enable_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.preset_enable_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = presetEnabled,
                onCheckedChange = onTogglePresetEnabled,
                modifier = Modifier.testTag("switch_preset_enabled")
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (presetEnabled) 1f else 0.48f),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_prompt_presets),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            presets.forEach { preset ->
                val isSelected = preset.id == selectedPresetId
                val isActiveSaved = preset.id == activePresetId
                var menuExpanded by remember(preset.id) { mutableStateOf(false) }

                Box {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = { onSelectPreset(preset) },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menuExpanded = true
                                }
                            )
                            .testTag("prompt_preset_${preset.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = preset.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1
                            )
                            if (isActiveSaved && !isSelected) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(7.dp)
                                ) {}
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        if (preset.isCustom) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.preset_action_rename)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.DriveFileRenameOutline,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRenameClick(preset)
                                },
                                modifier = Modifier.testTag("preset_menu_rename_${preset.id}")
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.preset_action_duplicate)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDuplicateClick(preset)
                            },
                            modifier = Modifier.testTag("preset_menu_duplicate_${preset.id}")
                        )
                        if (preset.isCustom) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.preset_action_delete),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onDeleteClick(preset)
                                },
                                modifier = Modifier.testTag("preset_menu_delete_${preset.id}")
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .combinedClickable(onClick = onAddPresetClick)
                    .testTag("add_prompt_preset_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.preset_add_button).removePrefix("+ ").trim(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.preset_long_press_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = draftPrompt,
            onValueChange = onDraftChange,
            label = { Text(stringResource(R.string.settings_prompt_label)) },
            placeholder = { Text(stringResource(R.string.settings_prompt_hint)) },
            isError = isDraftBlank,
            supportingText = if (isDraftBlank) {
                { Text(stringResource(R.string.preset_error_instruction_required)) }
            } else {
                null
            },
            minLines = 4,
            maxLines = 8,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("system_prompt_input")
        )

        Text(
            text = stringResource(R.string.settings_prompt_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = onSave,
            enabled = !isDraftBlank,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("save_prompt_button"),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.settings_save_prompt))
        }

        if (showResetButton && selectedPreset != null) {
            OutlinedButton(
                onClick = { onResetClick(selectedPreset) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("reset_prompt_preset_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.preset_reset_button))
            }
        }
    }
    }
}

@Composable
fun UnsavedPromptStickyBar(
    canSave: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 4.dp
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.preset_unsaved_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onSave,
                    enabled = canSave,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("sticky_save_prompt_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.preset_unsaved_save))
                }
            }
        }
    }
}

@Composable
fun CreatePresetDialog(
    existingPresets: List<PromptPreset>,
    onConfirm: (name: String, prompt: String) -> Boolean,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var nameError by remember { mutableStateOf<String?>(null) }
    var promptError by remember { mutableStateOf<String?>(null) }

    val errNameRequired = stringResource(R.string.preset_error_name_required)
    val errNameDuplicate = stringResource(R.string.preset_error_name_duplicate)
    val errPromptRequired = stringResource(R.string.preset_error_instruction_required)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.preset_create_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        nameError = null
                    },
                    label = { Text(stringResource(R.string.preset_name_label)) },
                    placeholder = { Text(stringResource(R.string.preset_name_hint)) },
                    singleLine = true,
                    isError = nameError != null,
                    supportingText = nameError?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_preset_name_input")
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = {
                        prompt = it
                        promptError = null
                    },
                    label = { Text(stringResource(R.string.preset_instruction_label)) },
                    placeholder = { Text(stringResource(R.string.settings_prompt_hint)) },
                    minLines = 3,
                    maxLines = 6,
                    isError = promptError != null,
                    supportingText = promptError?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_preset_instruction_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanName = name.trim()
                    val cleanPrompt = prompt.trim()
                    var valid = true
                    if (cleanName.isEmpty()) {
                        nameError = errNameRequired
                        valid = false
                    } else if (PromptPresetHelper.isNameTaken(cleanName, existingPresets)) {
                        nameError = errNameDuplicate
                        valid = false
                    }
                    if (cleanPrompt.isEmpty()) {
                        promptError = errPromptRequired
                        valid = false
                    }
                    if (valid) {
                        val ok = onConfirm(cleanName, cleanPrompt)
                        if (!ok) {
                            nameError = errNameDuplicate
                        }
                    }
                },
                modifier = Modifier.testTag("create_preset_save_button")
            ) {
                Text(stringResource(R.string.preset_unsaved_save))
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
fun RenamePresetDialog(
    preset: PromptPreset,
    existingPresets: List<PromptPreset>,
    onConfirm: (newName: String) -> Boolean,
    onDismiss: () -> Unit
) {
    var name by remember(preset.id) { mutableStateOf(preset.title) }
    var nameError by remember(preset.id) { mutableStateOf<String?>(null) }

    val errNameRequired = stringResource(R.string.preset_error_name_required)
    val errNameDuplicate = stringResource(R.string.preset_error_name_duplicate)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.preset_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    nameError = null
                },
                label = { Text(stringResource(R.string.preset_name_label)) },
                singleLine = true,
                isError = nameError != null,
                supportingText = nameError?.let { msg -> { Text(msg) } },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_preset_name_input")
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanName = name.trim()
                    when {
                        cleanName.isEmpty() -> nameError = errNameRequired
                        PromptPresetHelper.isNameTaken(cleanName, existingPresets, excludeId = preset.id) ->
                            nameError = errNameDuplicate
                        !onConfirm(cleanName) -> nameError = errNameDuplicate
                    }
                },
                modifier = Modifier.testTag("rename_preset_save_button")
            ) {
                Text(stringResource(R.string.preset_unsaved_save))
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
fun ResetPresetConfirmDialog(
    preset: PromptPreset,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.preset_reset_confirm_title)) },
        text = { Text(stringResource(R.string.preset_reset_confirm_desc, preset.title)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_reset_preset_button")
            ) {
                Text(stringResource(R.string.preset_reset_confirm_action))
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
fun DeletePresetConfirmDialog(
    preset: PromptPreset,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.preset_delete_confirm_title)) },
        text = { Text(stringResource(R.string.preset_delete_confirm_desc, preset.title)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_delete_preset_button")
            ) {
                Text(
                    text = stringResource(R.string.preset_action_delete),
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
fun UnsavedPresetChangesDialog(
    presetTitle: String,
    canSave: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.preset_unsaved_dialog_title)) },
        text = { Text(stringResource(R.string.preset_unsaved_dialog_desc, presetTitle)) },
        confirmButton = {
            TextButton(
                onClick = onSave,
                enabled = canSave,
                modifier = Modifier.testTag("unsaved_preset_save_button")
            ) {
                Text(stringResource(R.string.preset_unsaved_save))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("unsaved_preset_cancel_button")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                TextButton(
                    onClick = onDiscard,
                    modifier = Modifier.testTag("unsaved_preset_discard_button")
                ) {
                    Text(
                        text = stringResource(R.string.preset_unsaved_discard),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    )
}

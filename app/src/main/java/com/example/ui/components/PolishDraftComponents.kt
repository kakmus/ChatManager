package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppSettings
import com.example.model.DraftGreeting
import com.example.model.DraftSalutation
import com.example.model.PolishDraftDefaults
import com.example.viewmodel.ManualReplyUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PolishDraftPanel(
    replyState: ManualReplyUiState,
    onSelectGreeting: (DraftGreeting) -> Unit,
    onSelectSalutation: (DraftSalutation) -> Unit,
    onApplyDraft: () -> Unit,
    onRetryDraft: () -> Unit,
    onCancelDraft: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("room_polish_panel")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.polish_panel_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (!replyState.lastDraftMeta.isNullOrBlank() && !replyState.isGenerating) {
                    Text(
                        text = replyState.lastDraftMeta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Chip Salam
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.polish_greeting_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DraftGreeting.entries.forEach { greeting ->
                        FilterChip(
                            selected = replyState.selectedGreeting == greeting,
                            onClick = { onSelectGreeting(greeting) },
                            enabled = !replyState.isSending,
                            label = { Text(greeting.label, maxLines = 1) },
                            modifier = Modifier.testTag("polish_greeting_${greeting.id}")
                        )
                    }
                }
            }

            // Chip Sapaan
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.polish_salutation_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DraftSalutation.entries.forEach { salutation ->
                        FilterChip(
                            selected = replyState.selectedSalutation == salutation,
                            onClick = { onSelectSalutation(salutation) },
                            enabled = !replyState.isSending,
                            label = { Text(salutation.label, maxLines = 1) },
                            modifier = Modifier.testTag("polish_salutation_${salutation.id}")
                        )
                    }
                }
            }

            if (replyState.polishSourceNote.isNotBlank()) {
                Text(
                    text = stringResource(R.string.polish_source_note_label, replyState.polishSourceNote),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            when {
                replyState.isGenerating -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = stringResource(R.string.polish_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                !replyState.polishErrorMessage.isNullOrBlank() -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("room_polish_error_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = replyState.polishErrorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                !replyState.polishPreviewDraft.isNullOrBlank() -> {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("room_polish_preview_text")
                    ) {
                        Text(
                            text = replyState.polishPreviewDraft.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Tombol: Pakai, Ulangi, Batal
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onCancelDraft,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("polish_cancel_btn")
                ) {
                    Text(stringResource(R.string.polish_action_cancel))
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = onRetryDraft,
                    enabled = !replyState.isGenerating && !replyState.isSending,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("polish_retry_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.polish_action_retry))
                }
                Button(
                    onClick = onApplyDraft,
                    enabled = !replyState.isGenerating &&
                        !replyState.polishPreviewDraft.isNullOrBlank(),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("polish_apply_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.polish_action_use))
                }
            }
        }
    }
}

@Composable
fun PlaceholderWarningDialog(
    placeholders: List<String>,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary
            )
        },
        title = { Text(stringResource(R.string.polish_placeholder_dialog_title)) },
        text = {
            Text(
                stringResource(
                    R.string.polish_placeholder_dialog_desc,
                    placeholders.joinToString(", ")
                )
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("placeholder_warning_confirm_btn")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("placeholder_warning_edit_btn")
            ) {
                Text(stringResource(R.string.polish_placeholder_edit))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PolishDraftSettingsCard(
    settings: AppSettings,
    onSelectDefaultGreeting: (DraftGreeting) -> Unit,
    onSelectDefaultSalutation: (DraftSalutation) -> Unit,
    onSaveRule: (String) -> Unit,
    onResetRule: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draftRule by rememberSaveable(settings.polishAiRule) { mutableStateOf(settings.polishAiRule) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val isRuleDirty = draftRule.trim() != settings.polishAiRule.trim()
    val isRuleCustomized = settings.polishAiRule.trim() != PolishDraftDefaults.DEFAULT_RULE.trim() ||
        draftRule.trim() != PolishDraftDefaults.DEFAULT_RULE.trim()

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.polish_settings_reset_title)) },
            text = { Text(stringResource(R.string.polish_settings_reset_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onResetRule()
                        draftRule = PolishDraftDefaults.DEFAULT_RULE
                        showResetConfirm = false
                    },
                    modifier = Modifier.testTag("confirm_reset_polish_rule_btn")
                ) {
                    Text(stringResource(R.string.preset_reset_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    SectionCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SectionHeader(
                title = stringResource(R.string.polish_settings_title),
                icon = Icons.Filled.AutoAwesome
            )
            if (isRuleDirty) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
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

        Text(
            text = stringResource(R.string.polish_settings_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.polish_settings_default_greeting),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DraftGreeting.entries.forEach { greeting ->
                    FilterChip(
                        selected = settings.polishDefaultGreeting == greeting,
                        onClick = { onSelectDefaultGreeting(greeting) },
                        label = { Text(greeting.label) },
                        modifier = Modifier.testTag("settings_polish_greeting_${greeting.id}")
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.polish_settings_default_salutation),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DraftSalutation.entries.forEach { salutation ->
                    FilterChip(
                        selected = settings.polishDefaultSalutation == salutation,
                        onClick = { onSelectDefaultSalutation(salutation) },
                        label = { Text(salutation.label) },
                        modifier = Modifier.testTag("settings_polish_salutation_${salutation.id}")
                    )
                }
            }
        }

        OutlinedTextField(
            value = draftRule,
            onValueChange = { draftRule = it },
            label = { Text(stringResource(R.string.polish_settings_rule_label)) },
            supportingText = { Text(stringResource(R.string.polish_settings_rule_hint)) },
            minLines = 6,
            maxLines = 12,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_polish_rule_input")
        )

        Button(
            onClick = { onSaveRule(draftRule) },
            enabled = draftRule.isNotBlank() && isRuleDirty,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("settings_polish_save_rule_btn")
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.polish_settings_save_rule))
        }

        if (isRuleCustomized) {
            OutlinedButton(
                onClick = { showResetConfirm = true },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("settings_polish_reset_rule_btn")
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.polish_settings_reset_rule))
            }
        }
    }
}

package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppSettings
import com.example.model.ReplyTemplate
import com.example.model.ReplyTemplateGroupValidationResult
import com.example.model.ReplyTemplateLocalState
import com.example.model.ReplyTemplateUiState
import com.example.model.ReplyTemplateValidationResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SECTION_KEY_UNGROUPED = "__UNGROUPED__"

private data class TemplateGroupSection(
    val key: String,
    val groupId: String?,
    val title: String,
    val templates: List<ReplyTemplate>
)

@Composable
fun ReplyTemplateShortcutCard(
    templateState: ReplyTemplateLocalState,
    onOpenTemplates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalCount = templateState.templates.size
    val activeCount = templateState.templates.count { it.enabled }
    val groupCount = templateState.groups.size

    SectionCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionHeader(
                title = stringResource(R.string.templates_title),
                icon = Icons.Outlined.ChatBubbleOutline
            )
            if (templateState.hasUnsentChanges) {
                StatusPill(
                    text = stringResource(R.string.templates_unsent_badge),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    leadingIcon = Icons.Filled.WarningAmber
                )
            } else if (!templateState.lastSyncedSha.isNullOrBlank()) {
                StatusPill(
                    text = stringResource(R.string.templates_synced_badge),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    leadingIcon = Icons.Filled.CheckCircle
                )
            }
        }

        Text(
            text = when {
                totalCount == 0 -> stringResource(R.string.templates_shortcut_empty)
                groupCount > 0 -> stringResource(
                    R.string.templates_shortcut_count_with_groups,
                    totalCount,
                    activeCount,
                    groupCount
                )
                else -> stringResource(R.string.templates_shortcut_count, totalCount, activeCount)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = onOpenTemplates,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("open_reply_templates_button"),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.templates_shortcut_cta))
        }
    }
}

@Composable
fun ReplyTemplatesScreen(
    settings: AppSettings,
    templateState: ReplyTemplateLocalState,
    uiState: ReplyTemplateUiState,
    onBack: () -> Unit,
    onAddTemplate: (id: String, title: String, reply: String, enabled: Boolean, groupId: String?) -> ReplyTemplateValidationResult,
    onUpdateTemplate: (originalId: String, newId: String, title: String, reply: String, enabled: Boolean, groupId: String?) -> ReplyTemplateValidationResult,
    onToggleEnabled: (id: String, enabled: Boolean) -> Unit,
    onDeleteTemplate: (id: String) -> Unit,
    onDuplicateTemplate: (id: String) -> Unit = {},
    onMoveTemplatesToGroup: (templateIds: Set<String>, targetGroupId: String?) -> Unit = { _, _ -> },
    onAddGroup: (name: String) -> ReplyTemplateGroupValidationResult = {
        ReplyTemplateGroupValidationResult(isValid = false)
    },
    onRenameGroup: (groupId: String, newName: String) -> ReplyTemplateGroupValidationResult = { _, _ ->
        ReplyTemplateGroupValidationResult(isValid = false)
    },
    onMoveGroup: (groupId: String, moveUp: Boolean) -> Unit = { _, _ -> },
    onDeleteGroup: (groupId: String) -> Unit = {},
    onSync: () -> Unit,
    onPush: () -> Unit,
    onUseGitHubVersion: () -> Unit,
    onOverwriteWithPhone: () -> Unit,
    onDismissConflict: () -> Unit,
    onDismissMessages: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var addDialogInitialGroupId by remember { mutableStateOf<String?>(null) }
    var showGroupsDialog by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var editingTemplate by remember { mutableStateOf<ReplyTemplate?>(null) }
    var deletingTemplate by remember { mutableStateOf<ReplyTemplate?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var collapsedSections by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    BackHandler {
        if (selectionMode) {
            selectionMode = false
            selectedIds = emptySet()
        } else {
            onBack()
        }
    }

    val sortedGroups = remember(templateState.groups) { templateState.sortedGroups() }
    val validGroupIds = remember(sortedGroups) { sortedGroups.map { it.id }.toSet() }
    val ungroupedLabel = stringResource(R.string.templates_ungrouped)
    val timeFormatter = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.forLanguageTag("id-ID")) }
    val busy = uiState.isPushing || uiState.isSyncing
    val normalizedQuery = remember(searchQuery) { searchQuery.trim().lowercase() }

    val matchingTemplates = remember(templateState.templates, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            templateState.templates
        } else {
            templateState.templates.filter { tpl ->
                tpl.title.lowercase().contains(normalizedQuery) ||
                    tpl.reply.lowercase().contains(normalizedQuery)
            }
        }
    }

    val sections = remember(sortedGroups, matchingTemplates, validGroupIds, normalizedQuery, ungroupedLabel) {
        val grouped = matchingTemplates.groupBy { tpl ->
            tpl.groupId?.takeIf { it in validGroupIds }
        }
        val list = mutableListOf<TemplateGroupSection>()
        sortedGroups.forEach { group ->
            val items = grouped[group.id].orEmpty()
            if (normalizedQuery.isEmpty() || items.isNotEmpty()) {
                list.add(
                    TemplateGroupSection(
                        key = group.id,
                        groupId = group.id,
                        title = group.name,
                        templates = items
                    )
                )
            }
        }
        val ungroupedItems = grouped[null].orEmpty()
        if (ungroupedItems.isNotEmpty()) {
            list.add(
                TemplateGroupSection(
                    key = SECTION_KEY_UNGROUPED,
                    groupId = null,
                    title = ungroupedLabel,
                    templates = ungroupedItems
                )
            )
        }
        list
    }

    if (showAddDialog) {
        ReplyTemplateEditorDialog(
            titleRes = R.string.templates_add_dialog_title,
            initialTemplate = null,
            initialGroupId = addDialogInitialGroupId,
            existingTemplates = templateState.templates,
            groups = sortedGroups,
            onDismiss = { showAddDialog = false },
            onSave = { id, title, reply, enabled, groupId ->
                val result = onAddTemplate(id, title, reply, enabled, groupId)
                if (result.isValid) {
                    showAddDialog = false
                }
                result
            }
        )
    }

    editingTemplate?.let { current ->
        ReplyTemplateEditorDialog(
            titleRes = R.string.templates_edit_dialog_title,
            initialTemplate = current,
            initialGroupId = current.groupId,
            existingTemplates = templateState.templates,
            groups = sortedGroups,
            onDismiss = { editingTemplate = null },
            onSave = { newId, title, reply, enabled, groupId ->
                val result = onUpdateTemplate(current.id, newId, title, reply, enabled, groupId)
                if (result.isValid) {
                    editingTemplate = null
                }
                result
            }
        )
    }

    if (showGroupsDialog) {
        ReplyTemplateGroupsDialog(
            groups = sortedGroups,
            templates = templateState.templates,
            onAddGroup = onAddGroup,
            onRenameGroup = onRenameGroup,
            onMoveGroup = onMoveGroup,
            onDeleteGroup = onDeleteGroup,
            onDismiss = { showGroupsDialog = false }
        )
    }

    if (showMoveDialog && selectedIds.isNotEmpty()) {
        MoveTemplatesGroupDialog(
            selectedCount = selectedIds.size,
            groups = sortedGroups,
            onSelectGroup = { targetGroupId ->
                onMoveTemplatesToGroup(selectedIds, targetGroupId)
                showMoveDialog = false
                selectionMode = false
                selectedIds = emptySet()
            },
            onDismiss = { showMoveDialog = false }
        )
    }

    deletingTemplate?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTemplate = null },
            title = { Text(stringResource(R.string.templates_delete_title)) },
            text = { Text(stringResource(R.string.templates_delete_desc, target.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteTemplate(target.id)
                        selectedIds = selectedIds - target.id
                        deletingTemplate = null
                    },
                    modifier = Modifier.testTag("template_confirm_delete_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTemplate = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    uiState.conflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = onDismissConflict,
            title = { Text(stringResource(R.string.templates_conflict_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (conflict.remoteDeleted) {
                            stringResource(R.string.templates_conflict_deleted_desc)
                        } else {
                            stringResource(R.string.templates_conflict_desc)
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = if (conflict.remoteGroups.isNotEmpty() || templateState.groups.isNotEmpty()) {
                            stringResource(
                                R.string.templates_conflict_summary_with_groups,
                                conflict.remoteTemplates.size,
                                conflict.remoteGroups.size,
                                templateState.templates.size,
                                templateState.groups.size
                            )
                        } else {
                            stringResource(
                                R.string.templates_conflict_summary,
                                conflict.remoteTemplates.size,
                                templateState.templates.size
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onOverwriteWithPhone,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("template_conflict_overwrite_button")
                ) {
                    Text(stringResource(R.string.templates_conflict_overwrite))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = onUseGitHubVersion,
                    modifier = Modifier.testTag("template_conflict_use_github_button")
                ) {
                    Text(stringResource(R.string.templates_conflict_use_github))
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("reply_templates_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = {
                        if (selectionMode) {
                            selectionMode = false
                            selectedIds = emptySet()
                        } else {
                            onBack()
                        }
                    },
                    modifier = Modifier.testTag("templates_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.templates_cd_back),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.templates_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.templates_subtitle),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Sync & Push Card
        item(key = "sync_card") {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (sortedGroups.isNotEmpty()) {
                            stringResource(
                                R.string.templates_summary_with_groups,
                                templateState.templates.size,
                                sortedGroups.size
                            )
                        } else {
                            "${templateState.templates.size} templat"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    when {
                        templateState.hasUnsentChanges -> StatusPill(
                            text = stringResource(R.string.templates_unsent_badge),
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            leadingIcon = Icons.Filled.WarningAmber
                        )
                        !templateState.lastSyncedSha.isNullOrBlank() -> StatusPill(
                            text = stringResource(R.string.templates_synced_badge),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            leadingIcon = Icons.Filled.CheckCircle
                        )
                        else -> StatusPill(
                            text = stringResource(R.string.templates_local_only_badge),
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                val repoLabel = settings.githubRepoUrl.trim().ifBlank { null }
                val branchLabel = settings.githubBranch.trim().ifBlank { "default" }
                if (repoLabel != null) {
                    Text(
                        text = "$repoLabel ($branchLabel)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = stringResource(R.string.templates_no_repo_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (settings.githubToken.isBlank()) {
                    Text(
                        text = stringResource(R.string.templates_no_token_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (templateState.lastSyncedAtMs > 0L) {
                    Text(
                        text = stringResource(
                            R.string.templates_last_sync,
                            timeFormatter.format(Date(templateState.lastSyncedAtMs))
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onPush,
                        enabled = !busy,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("templates_push_github_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (uiState.isPushing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.templates_pushing), maxLines = 1)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.CloudUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.templates_push_btn), maxLines = 1)
                        }
                    }

                    OutlinedButton(
                        onClick = onSync,
                        enabled = !busy,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("templates_sync_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (uiState.isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.templates_syncing), maxLines = 1)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.templates_sync_btn), maxLines = 1)
                        }
                    }
                }

                // Banners
                AnimatedVisibility(visible = !uiState.errorMessage.isNullOrBlank()) {
                    if (!uiState.errorMessage.isNullOrBlank()) {
                        TemplateStatusBanner(
                            message = uiState.errorMessage,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            icon = Icons.Filled.ErrorOutline,
                            onDismiss = onDismissMessages
                        )
                    }
                }

                AnimatedVisibility(visible = !uiState.warningMessage.isNullOrBlank()) {
                    if (!uiState.warningMessage.isNullOrBlank()) {
                        TemplateStatusBanner(
                            message = uiState.warningMessage,
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f),
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            icon = Icons.Filled.WarningAmber,
                            onDismiss = onDismissMessages
                        )
                    }
                }

                AnimatedVisibility(visible = !uiState.infoMessage.isNullOrBlank()) {
                    if (!uiState.infoMessage.isNullOrBlank()) {
                        TemplateStatusBanner(
                            message = uiState.infoMessage,
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            icon = Icons.Filled.CheckCircle,
                            onDismiss = onDismissMessages
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(R.string.templates_token_security_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Actions: Tambah templat + Kelola grup
        item(key = "actions_row") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        addDialogInitialGroupId = null
                        showAddDialog = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("templates_add_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.templates_add_btn), maxLines = 1)
                }

                OutlinedButton(
                    onClick = { showGroupsDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("templates_manage_groups_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.templates_manage_groups_btn), maxLines = 1)
                }
            }
        }

        // Search & Multi-select controls
        if (templateState.templates.isNotEmpty() || searchQuery.isNotEmpty()) {
            item(key = "search_and_select") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.templates_search_hint)) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.testTag("templates_search_clear")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.cd_clear_search)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("templates_search_input")
                    )

                    if (selectionMode) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.templates_selected_count, selectedIds.size),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = { showMoveDialog = true },
                                    enabled = selectedIds.isNotEmpty(),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("templates_bulk_move_button"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.templates_move_group_btn), maxLines = 1)
                                }
                                TextButton(
                                    onClick = {
                                        selectionMode = false
                                        selectedIds = emptySet()
                                    },
                                    modifier = Modifier.testTag("templates_selection_cancel_button")
                                ) {
                                    Text(stringResource(R.string.templates_select_cancel_btn))
                                }
                            }
                        }
                    } else if (templateState.templates.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = {
                                    selectionMode = true
                                    selectedIds = emptySet()
                                },
                                modifier = Modifier.testTag("templates_select_multiple_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Checklist,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.templates_select_multiple_btn))
                            }
                        }
                    }
                }
            }
        }

        when {
            templateState.templates.isEmpty() && sortedGroups.isEmpty() -> {
                item(key = "empty_all") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ChatBubbleOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = stringResource(R.string.templates_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.templates_empty_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            sections.isEmpty() && normalizedQuery.isNotEmpty() -> {
                item(key = "empty_search") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = stringResource(R.string.templates_search_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            }

            else -> {
                sections.forEach { section ->
                    val isExpanded = normalizedQuery.isNotEmpty() || section.key !in collapsedSections
                    item(key = "group_header_${section.key}") {
                        TemplateGroupSectionHeader(
                            title = section.title,
                            count = section.templates.size,
                            isExpanded = isExpanded,
                            canQuickAdd = section.groupId != null && !selectionMode,
                            onToggleExpand = {
                                if (normalizedQuery.isEmpty()) {
                                    collapsedSections = if (section.key in collapsedSections) {
                                        collapsedSections - section.key
                                    } else {
                                        collapsedSections + section.key
                                    }
                                }
                            },
                            onQuickAdd = {
                                addDialogInitialGroupId = section.groupId
                                showAddDialog = true
                            },
                            testTagKey = section.key
                        )
                    }
                    if (isExpanded) {
                        if (section.templates.isEmpty()) {
                            item(key = "group_empty_${section.key}") {
                                Text(
                                    text = stringResource(R.string.templates_group_count_format, 0),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }
                        } else {
                            items(section.templates, key = { it.id }) { template ->
                                val isSelected = template.id in selectedIds
                                ReplyTemplateItemCard(
                                    template = template,
                                    selectionMode = selectionMode,
                                    isSelected = isSelected,
                                    onToggleSelect = {
                                        selectedIds = if (isSelected) {
                                            selectedIds - template.id
                                        } else {
                                            selectedIds + template.id
                                        }
                                    },
                                    onToggleEnabled = { enabled -> onToggleEnabled(template.id, enabled) },
                                    onDuplicate = { onDuplicateTemplate(template.id) },
                                    onEdit = { editingTemplate = template },
                                    onDelete = { deletingTemplate = template }
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "bottom_spacer") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun TemplateStatusBanner(
    message: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Clear,
                    contentDescription = stringResource(R.string.action_close),
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun TemplateGroupSectionHeader(
    title: String,
    count: Int,
    isExpanded: Boolean,
    canQuickAdd: Boolean,
    onToggleExpand: () -> Unit,
    onQuickAdd: () -> Unit,
    testTagKey: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onToggleExpand)
            .testTag("template_group_header_$testTagKey"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            if (canQuickAdd) {
                IconButton(
                    onClick = onQuickAdd,
                    modifier = Modifier.testTag("template_group_add_$testTagKey")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.templates_add_btn),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.testTag("template_group_toggle_$testTagKey")
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = stringResource(
                        if (isExpanded) R.string.templates_group_cd_collapse
                        else R.string.templates_group_cd_expand
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ReplyTemplateItemCard(
    template: ReplyTemplate,
    selectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onDuplicate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selectionMode) {
                    Modifier.clickable(onClick = onToggleSelect)
                } else {
                    Modifier
                }
            )
            .testTag("template_item_${template.id}"),
        shape = MaterialTheme.shapes.large,
        color = if (selectionMode && isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (selectionMode && isSelected) 1.5.dp else 1.dp,
            color = if (selectionMode && isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectionMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier.testTag("template_checkbox_${template.id}")
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = template.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (template.enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = template.id,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            useMono = true
                        )
                        StatusPill(
                            text = stringResource(
                                if (template.enabled) R.string.templates_status_active
                                else R.string.templates_status_inactive
                            ),
                            containerColor = if (template.enabled) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = if (template.enabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
                if (!selectionMode) {
                    Switch(
                        checked = template.enabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier.testTag("template_switch_${template.id}")
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                Text(
                    text = template.reply,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }

            if (!selectionMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDuplicate,
                        modifier = Modifier.testTag("template_duplicate_${template.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.templates_cd_duplicate),
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("template_edit_${template.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.templates_cd_edit),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("template_delete_${template.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.templates_cd_delete),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

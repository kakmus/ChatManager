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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PromptContextSelector
import com.example.model.AppSettings
import com.example.model.CharLimitStatus
import com.example.model.GitHubFolderCharStats
import com.example.model.GitHubSourceCategory
import com.example.model.GitHubSourceDocument
import com.example.model.GitHubSourceFileEntry
import com.example.model.GitHubSourceManifest
import com.example.model.GitHubSyncUiState
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitHubSourceCard(
    settings: AppSettings,
    manifest: GitHubSourceManifest?,
    documents: List<GitHubSourceDocument> = emptyList(),
    syncState: GitHubSyncUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleAutoIncludeNew: (Boolean) -> Unit,
    onSync: (repoUrl: String, branch: String, token: String) -> Unit,
    onToggleFileSelection: (path: String, selected: Boolean) -> Unit,
    onSelectAllCategory: (GitHubSourceCategory, Boolean) -> Unit,
    onClearLocalData: () -> Unit,
    onDismissMessages: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draftRepoUrl by rememberSaveable(settings.githubRepoUrl) { mutableStateOf(settings.githubRepoUrl) }
    var draftBranch by rememberSaveable(settings.githubBranch) { mutableStateOf(settings.githubBranch) }
    var draftToken by rememberSaveable(settings.githubToken) { mutableStateOf(settings.githubToken) }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var showFilePicker by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showFileList by rememberSaveable { mutableStateOf(false) }

    val activeSelectedCount = remember(manifest, settings.githubSelectedPaths) {
        manifest?.files?.count { it.path in settings.githubSelectedPaths } ?: 0
    }
    val folderCharStats = remember(documents, settings.githubSelectedPaths) {
        PromptContextSelector.analyzeFolderCharStats(
            documents = documents,
            selectedPaths = settings.githubSelectedPaths
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.github_clear_confirm_title)) },
            text = { Text(stringResource(R.string.github_clear_confirm_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearLocalData()
                        showClearDialog = false
                    },
                    modifier = Modifier.testTag("github_confirm_clear_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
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

    if (showFilePicker && manifest != null) {
        GitHubFilePickerBottomSheet(
            manifest = manifest,
            folderCharStats = folderCharStats,
            selectedPaths = settings.githubSelectedPaths,
            autoIncludeNewFiles = settings.githubAutoIncludeNewFiles,
            onToggleAutoIncludeNew = onToggleAutoIncludeNew,
            onToggleFile = onToggleFileSelection,
            onSelectAllCategory = onSelectAllCategory,
            onDismiss = { showFilePicker = false }
        )
    }

    SectionCard(modifier = modifier) {
        SectionHeader(
            title = stringResource(R.string.github_section_title),
            icon = Icons.Filled.CloudSync
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Text(
                    text = stringResource(R.string.github_enable_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.github_enable_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = settings.githubSourceEnabled,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("switch_github_source_enabled")
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.github_ai_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }

        OutlinedTextField(
            value = draftRepoUrl,
            onValueChange = { draftRepoUrl = it },
            label = { Text(stringResource(R.string.github_repo_url_label)) },
            placeholder = { Text(stringResource(R.string.github_repo_url_hint)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.labelMedium,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("github_repo_url_input")
        )

        OutlinedTextField(
            value = draftBranch,
            onValueChange = { draftBranch = it },
            label = { Text(stringResource(R.string.github_branch_label)) },
            placeholder = { Text(stringResource(R.string.github_branch_hint)) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("github_branch_input")
        )

        OutlinedTextField(
            value = draftToken,
            onValueChange = { draftToken = it },
            label = { Text(stringResource(R.string.github_token_label)) },
            placeholder = { Text(stringResource(R.string.github_token_hint)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.labelMedium,
            visualTransformation = if (showToken) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                IconButton(
                    onClick = { showToken = !showToken },
                    modifier = Modifier.testTag("toggle_github_token_visibility")
                ) {
                    Icon(
                        imageVector = if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = stringResource(R.string.cd_toggle_github_token),
                        modifier = Modifier.size(19.dp)
                    )
                }
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("github_token_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { onSync(draftRepoUrl, draftBranch, draftToken) },
                enabled = !syncState.isSyncing,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("github_sync_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (syncState.isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.github_syncing))
                } else {
                    Icon(
                        imageVector = Icons.Filled.CloudSync,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.github_sync_button))
                }
            }

            if (manifest != null) {
                OutlinedButton(
                    onClick = { showClearDialog = true },
                    enabled = !syncState.isSyncing,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("github_clear_local_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.github_clear_button),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.github_clear_button),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1
                    )
                }
            }
        }

        // Error banner
        AnimatedVisibility(visible = !syncState.errorMessage.isNullOrBlank()) {
            if (!syncState.errorMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = syncState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissMessages) {
                            Icon(
                                imageVector = Icons.Filled.Clear,
                                contentDescription = stringResource(R.string.action_close),
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Truncation / limit warning banner
        val combinedWarning = remember(syncState.warningMessage, manifest?.truncatedWarnings) {
            syncState.warningMessage?.takeIf { it.isNotBlank() }
                ?: manifest?.truncatedWarnings?.takeIf { it.isNotEmpty() }?.joinToString("\n")
        }
        AnimatedVisibility(visible = !combinedWarning.isNullOrBlank()) {
            if (!combinedWarning.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = combinedWarning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }

        // Info banner
        AnimatedVisibility(visible = !syncState.infoMessage.isNullOrBlank()) {
            if (!syncState.infoMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = syncState.infoMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Sync Status & File Picker Entry
        if (manifest == null) {
            Text(
                text = stringResource(R.string.github_not_synced),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val formattedTime = remember(manifest.syncedAtMs) {
                formatSyncTime(manifest.syncedAtMs)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.github_last_sync, formattedTime),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${manifest.repoUrl} · branch: ${manifest.resolvedBranch}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill(
                        text = "rules: ${manifest.rulesCount}",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        useMono = true
                    )
                    StatusPill(
                        text = "skills: ${manifest.skillsCount}",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        useMono = true
                    )
                    StatusPill(
                        text = "knowledge: ${manifest.knowledgeCount}",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        useMono = true
                    )
                }

                if (manifest.rulesCount > 0 && documents.isNotEmpty()) {
                    GitHubFolderCounterBanner(
                        category = GitHubSourceCategory.RULES,
                        stats = folderCharStats,
                        tagPrefix = "github_summary_folder_counter"
                    )
                }

                OutlinedButton(
                    onClick = { showFilePicker = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("github_pick_files_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Checklist,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("${stringResource(R.string.github_pick_files_button)} ($activeSelectedCount/${manifest.files.size} aktif)")
                }

                TextButton(
                    onClick = { showFileList = !showFileList },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("github_toggle_file_list")
                ) {
                    Icon(
                        imageVector = if (showFileList) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (showFileList) {
                            stringResource(R.string.github_hide_files)
                        } else {
                            stringResource(R.string.github_show_files)
                        }
                    )
                }

                AnimatedVisibility(visible = showFileList) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GitHubSourceCategory.entries.forEach { category ->
                                val files = manifest.filesFor(category)
                                if (files.isEmpty()) return@forEach
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.FolderOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "${category.folderName}/ (${files.size})",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }

                                    if (documents.isNotEmpty()) {
                                        GitHubFolderCounterBanner(
                                            category = category,
                                            stats = folderCharStats,
                                            tagPrefix = "github_list_folder_counter"
                                        )
                                    }

                                    files.forEach { file ->
                                        val isActive = file.path in settings.githubSelectedPaths
                                        val isTruncatedRule = category == GitHubSourceCategory.RULES &&
                                            file.path in folderCharStats.rules.truncatedFilePaths
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = file.fileName,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                                    color = if (isActive) {
                                                        MaterialTheme.colorScheme.onSurface
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (isTruncatedRule) {
                                                        StatusPill(
                                                            text = stringResource(R.string.github_rules_truncated_badge),
                                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                                                        )
                                                    }
                                                    if (file.isNew) {
                                                        StatusPill(
                                                            text = stringResource(R.string.github_badge_new),
                                                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                                        )
                                                    }
                                                    Text(
                                                        text = if (isActive) "aktif" else "nonaktif",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (isActive) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        }
                                                    )
                                                }
                                            }
                                            if (documents.isNotEmpty()) {
                                                GitHubFileCharDetails(
                                                    entry = file,
                                                    stats = folderCharStats,
                                                    tagPrefix = "github_list_file_char"
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (manifest.skippedFiles.isNotEmpty()) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                                Text(
                                    text = stringResource(R.string.github_skipped_title, manifest.skippedFiles.size),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.error
                                )
                                manifest.skippedFiles.forEach { skipped ->
                                    Text(
                                        text = "• ${skipped.path} — ${skipped.reason}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = stringResource(R.string.github_token_storage_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitHubFilePickerBottomSheet(
    manifest: GitHubSourceManifest,
    folderCharStats: GitHubFolderCharStats,
    selectedPaths: Set<String>,
    autoIncludeNewFiles: Boolean,
    onToggleAutoIncludeNew: (Boolean) -> Unit,
    onToggleFile: (path: String, selected: Boolean) -> Unit,
    onSelectAllCategory: (GitHubSourceCategory, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.github_picker_title),
                style = MaterialTheme.typography.titleLarge
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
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
                            .padding(end = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.github_auto_include_new_title),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                        )
                        Text(
                            text = stringResource(R.string.github_auto_include_new_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoIncludeNewFiles,
                        onCheckedChange = onToggleAutoIncludeNew,
                        modifier = Modifier.testTag("switch_github_auto_include_new")
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .testTag("github_picker_list"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GitHubSourceCategory.entries.forEach { category ->
                    val files = manifest.filesFor(category)
                    if (files.isEmpty()) return@forEach
                    val allChecked = files.all { it.path in selectedPaths }

                    item(key = "header_${category.folderName}") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "${category.folderName}/ (${files.size})",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                }
                                TextButton(
                                    onClick = { onSelectAllCategory(category, !allChecked) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("github_select_all_${category.folderName}")
                                ) {
                                    Text(
                                        if (allChecked) {
                                            stringResource(R.string.github_deselect_all)
                                        } else {
                                            stringResource(R.string.github_select_all)
                                        }
                                    )
                                }
                            }
                            if (folderCharStats.rules.perFileChars.isNotEmpty() ||
                                folderCharStats.skillsByPath.isNotEmpty() ||
                                folderCharStats.knowledgeByPath.isNotEmpty()
                            ) {
                                GitHubFolderCounterBanner(
                                    category = category,
                                    stats = folderCharStats,
                                    tagPrefix = "github_picker_folder_counter"
                                )
                            }
                        }
                    }

                    items(files, key = { it.path }) { entry ->
                        val checked = entry.path in selectedPaths
                        val isTruncatedRule = category == GitHubSourceCategory.RULES &&
                            entry.path in folderCharStats.rules.truncatedFilePaths
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onToggleFile(entry.path, !checked) },
                            shape = RoundedCornerShape(12.dp),
                            color = when {
                                isTruncatedRule -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
                                checked -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onToggleFile(entry.path, it) },
                                    modifier = Modifier.testTag("github_file_checkbox_${entry.path}")
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = entry.fileName,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isTruncatedRule) {
                                            StatusPill(
                                                text = stringResource(R.string.github_rules_truncated_badge),
                                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                        if (entry.isNew) {
                                            StatusPill(
                                                text = stringResource(R.string.github_badge_new),
                                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${entry.path} · ${formatBytes(entry.byteSize)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    GitHubFileCharDetails(
                                        entry = entry,
                                        stats = folderCharStats,
                                        tagPrefix = "github_picker_file_char"
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("github_picker_done_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    }
}

@Composable
private fun GitHubFolderCounterBanner(
    category: GitHubSourceCategory,
    stats: GitHubFolderCharStats,
    tagPrefix: String
) {
    val limitColors = @Composable { status: CharLimitStatus ->
        when (status) {
            CharLimitStatus.NORMAL -> Triple(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                MaterialTheme.colorScheme.onSurface,
                MaterialTheme.colorScheme.primary
            )
            CharLimitStatus.WARNING -> Triple(
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.78f),
                MaterialTheme.colorScheme.onTertiaryContainer,
                MaterialTheme.colorScheme.tertiary
            )
            CharLimitStatus.EXCEEDED -> Triple(
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                MaterialTheme.colorScheme.onErrorContainer,
                MaterialTheme.colorScheme.error
            )
        }
    }

    when (category) {
        GitHubSourceCategory.RULES -> {
            val rules = stats.rules
            val (bg, fg, accent) = limitColors(rules.status)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}_rules"),
                shape = RoundedCornerShape(10.dp),
                color = bg
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(
                                R.string.github_rules_counter_title,
                                formatCharCount(rules.usedChars),
                                formatCharCount(rules.maxChars)
                            ),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = fg
                        )
                        Text(
                            text = if (rules.overLimitChars > 0) {
                                stringResource(
                                    R.string.github_rules_over_limit,
                                    formatCharCount(rules.overLimitChars)
                                )
                            } else {
                                stringResource(
                                    R.string.github_rules_remaining,
                                    formatCharCount(rules.remainingChars)
                                )
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = fg
                        )
                    }
                    LinearProgressIndicator(
                        progress = {
                            if (rules.maxChars > 0) {
                                (rules.usedChars.toFloat() / rules.maxChars.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = accent,
                        trackColor = fg.copy(alpha = 0.16f)
                    )
                    if (rules.truncatedFileNames.isNotEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.github_rules_truncated_list,
                                rules.truncatedFileNames.joinToString(", ")
                            ),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("${tagPrefix}_rules_truncated")
                        )
                    }
                }
            }
        }

        GitHubSourceCategory.SKILLS -> {
            val worstSkillStatus = when {
                stats.skillsByPath.values.any { it.status == CharLimitStatus.EXCEEDED } -> CharLimitStatus.EXCEEDED
                stats.skillsByPath.values.any { it.status == CharLimitStatus.WARNING } -> CharLimitStatus.WARNING
                else -> CharLimitStatus.NORMAL
            }
            val (bg, fg, _) = limitColors(worstSkillStatus)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}_skills"),
                shape = RoundedCornerShape(10.dp),
                color = bg
            ) {
                Text(
                    text = stringResource(
                        R.string.github_skills_folder_note,
                        formatCharCount(PromptContextSelector.MAX_SKILLS_CHARS),
                        PromptContextSelector.MAX_SKILLS_COUNT
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = fg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }

        GitHubSourceCategory.KNOWLEDGE -> {
            val worstKnowledgeStatus = when {
                stats.knowledgeByPath.values.any { it.status == CharLimitStatus.EXCEEDED } -> CharLimitStatus.EXCEEDED
                stats.knowledgeByPath.values.any { it.status == CharLimitStatus.WARNING } -> CharLimitStatus.WARNING
                else -> CharLimitStatus.NORMAL
            }
            val (bg, fg, _) = limitColors(worstKnowledgeStatus)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}_knowledge"),
                shape = RoundedCornerShape(10.dp),
                color = bg
            ) {
                Text(
                    text = stringResource(
                        R.string.github_knowledge_folder_note,
                        formatCharCount(PromptContextSelector.MAX_KNOWLEDGE_CHARS)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = fg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun GitHubFileCharDetails(
    entry: GitHubSourceFileEntry,
    stats: GitHubFolderCharStats,
    tagPrefix: String
) {
    when (entry.category) {
        GitHubSourceCategory.RULES -> {
            val blockChars = stats.rules.perFileChars[entry.path] ?: return
            val isTruncated = entry.path in stats.rules.truncatedFilePaths
            Text(
                text = if (isTruncated) {
                    "${formatCharCount(blockChars)} karakter (dengan judul) · ${stringResource(R.string.github_rules_truncated_badge)}"
                } else {
                    "${formatCharCount(blockChars)} karakter (dengan judul)"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (isTruncated) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.testTag("${tagPrefix}_${entry.path}")
            )
        }

        GitHubSourceCategory.SKILLS -> {
            val skillStats = stats.skillsByPath[entry.path] ?: return
            val textColor = statusTextColor(skillStats.status)
            val summary = if (skillStats.overLimitChars > 0) {
                stringResource(
                    R.string.github_file_char_over,
                    formatCharCount(skillStats.usedChars),
                    formatCharCount(skillStats.maxChars),
                    formatCharCount(skillStats.overLimitChars)
                )
            } else {
                stringResource(
                    R.string.github_file_char_remaining,
                    formatCharCount(skillStats.usedChars),
                    formatCharCount(skillStats.maxChars),
                    formatCharCount(skillStats.remainingChars)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .testTag("${tagPrefix}_${entry.path}")
                )
                LimitStatusPill(skillStats.status)
            }
        }

        GitHubSourceCategory.KNOWLEDGE -> {
            val knowledgeStats = stats.knowledgeByPath[entry.path] ?: return
            val textColor = statusTextColor(knowledgeStats.status)
            val summary = if (knowledgeStats.sections.size <= 1) {
                if (knowledgeStats.overLimitChars > 0) {
                    stringResource(
                        R.string.github_file_char_over,
                        formatCharCount(knowledgeStats.maxSectionChars),
                        formatCharCount(knowledgeStats.maxChars),
                        formatCharCount(knowledgeStats.overLimitChars)
                    )
                } else {
                    stringResource(
                        R.string.github_file_char_remaining,
                        formatCharCount(knowledgeStats.maxSectionChars),
                        formatCharCount(knowledgeStats.maxChars),
                        formatCharCount(knowledgeStats.remainingChars)
                    )
                }
            } else {
                if (knowledgeStats.overLimitChars > 0) {
                    stringResource(
                        R.string.github_knowledge_multi_section_over,
                        knowledgeStats.sections.size,
                        formatCharCount(knowledgeStats.maxSectionChars),
                        formatCharCount(knowledgeStats.maxChars),
                        formatCharCount(knowledgeStats.overLimitChars)
                    )
                } else {
                    stringResource(
                        R.string.github_knowledge_multi_section_remaining,
                        knowledgeStats.sections.size,
                        formatCharCount(knowledgeStats.maxSectionChars),
                        formatCharCount(knowledgeStats.maxChars),
                        formatCharCount(knowledgeStats.remainingChars)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("${tagPrefix}_${entry.path}")
                    )
                    LimitStatusPill(knowledgeStats.status)
                }
                knowledgeStats.sections
                    .filter { it.status != CharLimitStatus.NORMAL }
                    .forEach { section ->
                        val sectionText = if (section.status == CharLimitStatus.EXCEEDED) {
                            stringResource(
                                R.string.github_knowledge_oversized_section,
                                formatCharCount(section.maxChars),
                                section.title,
                                formatCharCount(section.usedChars),
                                formatCharCount(section.overLimitChars)
                            )
                        } else {
                            stringResource(
                                R.string.github_knowledge_warning_section,
                                section.title,
                                formatCharCount(section.usedChars),
                                formatCharCount(section.maxChars),
                                formatCharCount(section.remainingChars)
                            )
                        }
                        Text(
                            text = "• $sectionText",
                            style = MaterialTheme.typography.labelSmall,
                            color = statusTextColor(section.status),
                            modifier = Modifier.testTag("${tagPrefix}_section_${entry.path}_${section.title}")
                        )
                    }
            }
        }
    }
}

@Composable
private fun LimitStatusPill(status: CharLimitStatus) {
    when (status) {
        CharLimitStatus.NORMAL -> Unit
        CharLimitStatus.WARNING -> StatusPill(
            text = stringResource(R.string.github_near_limit_badge),
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
        )
        CharLimitStatus.EXCEEDED -> StatusPill(
            text = stringResource(R.string.github_over_limit_badge),
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        )
    }
}

@Composable
private fun statusTextColor(status: CharLimitStatus): Color = when (status) {
    CharLimitStatus.NORMAL -> MaterialTheme.colorScheme.onSurfaceVariant
    CharLimitStatus.WARNING -> MaterialTheme.colorScheme.tertiary
    CharLimitStatus.EXCEEDED -> MaterialTheme.colorScheme.error
}

private fun formatCharCount(value: Int): String =
    NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID")).format(value)

private fun formatSyncTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "-"
    val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"))
    return sdf.format(Date(timestampMs))
}

private fun formatBytes(bytes: Int): String {
    return if (bytes < 1024) "$bytes B" else "${(bytes / 1024.0).let { String.format(Locale.US, "%.1f", it) }} KB"
}

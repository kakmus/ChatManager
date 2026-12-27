package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ReplyTemplate
import com.example.model.ReplyTemplateGroup

private const val PICKER_FILTER_ALL = "__ALL__"
private const val PICKER_FILTER_UNGROUPED = "__UNGROUPED__"

@Composable
fun TemplatePickerDialog(
    templates: List<ReplyTemplate>,
    groups: List<ReplyTemplateGroup>,
    onSelect: (ReplyTemplate) -> Unit,
    onDismiss: () -> Unit,
    title: String = stringResource(R.string.new_chat_template_picker_title)
) {
    val activeTemplates = remember(templates) { templates.filter { it.enabled } }
    val sortedGroups = remember(groups) {
        groups.sortedWith(compareBy<ReplyTemplateGroup> { it.order }.thenBy { it.name.lowercase() })
    }
    val validGroupIds = remember(sortedGroups) { sortedGroups.map { it.id }.toSet() }
    val groupNameMap = remember(sortedGroups) { sortedGroups.associate { it.id to it.name } }
    val hasUngrouped = remember(activeTemplates, validGroupIds) {
        activeTemplates.any { it.groupId.isNullOrBlank() || it.groupId !in validGroupIds }
    }

    var selectedFilter by remember { mutableStateOf(PICKER_FILTER_ALL) }
    var searchQuery by remember { mutableStateOf("") }

    val filteredTemplates = remember(activeTemplates, selectedFilter, searchQuery, validGroupIds) {
        val q = searchQuery.trim().lowercase()
        activeTemplates.filter { tpl ->
            val effectiveGroupId = tpl.groupId?.takeIf { it in validGroupIds }
            val matchesGroup = when (selectedFilter) {
                PICKER_FILTER_ALL -> true
                PICKER_FILTER_UNGROUPED -> effectiveGroupId == null
                else -> effectiveGroupId == selectedFilter
            }
            val matchesQuery = q.isEmpty() ||
                tpl.title.lowercase().contains(q) ||
                tpl.reply.lowercase().contains(q)
            matchesGroup && matchesQuery
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (activeTemplates.size > 3) {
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
                                    modifier = Modifier.testTag("template_picker_search_clear")
                                ) {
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
                            .testTag("template_picker_search_input")
                    )
                }

                if (sortedGroups.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedFilter == PICKER_FILTER_ALL,
                            onClick = { selectedFilter = PICKER_FILTER_ALL },
                            label = { Text(stringResource(R.string.templates_filter_all_groups)) },
                            modifier = Modifier.testTag("template_picker_filter_all")
                        )
                        sortedGroups.forEach { group ->
                            FilterChip(
                                selected = selectedFilter == group.id,
                                onClick = { selectedFilter = group.id },
                                label = { Text(group.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("template_picker_filter_${group.id}")
                            )
                        }
                        if (hasUngrouped) {
                            FilterChip(
                                selected = selectedFilter == PICKER_FILTER_UNGROUPED,
                                onClick = { selectedFilter = PICKER_FILTER_UNGROUPED },
                                label = { Text(stringResource(R.string.templates_ungrouped)) },
                                modifier = Modifier.testTag("template_picker_filter_ungrouped")
                            )
                        }
                    }
                }

                if (filteredTemplates.isEmpty()) {
                    Text(
                        text = if (searchQuery.isNotBlank()) {
                            stringResource(R.string.templates_search_empty)
                        } else {
                            stringResource(R.string.templates_picker_empty)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredTemplates, key = { it.id }) { tpl ->
                            val groupLabel = tpl.groupId?.let { groupNameMap[it] }
                                ?: stringResource(R.string.templates_ungrouped)
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelect(tpl) }
                                    .testTag("template_picker_option_${tpl.id}"),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = tpl.title,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (sortedGroups.isNotEmpty()) {
                                            Text(
                                                text = groupLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(start = 8.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = tpl.reply,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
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

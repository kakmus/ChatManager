package com.example.model

data class ReplyTemplateGroup(
    val id: String,
    val name: String,
    val order: Int = 0
)

data class ReplyTemplate(
    val id: String,
    val title: String,
    val reply: String,
    val enabled: Boolean = true,
    val updatedAtMs: Long = 0L,
    val groupId: String? = null
)

data class ReplyTemplateLocalState(
    val templates: List<ReplyTemplate> = emptyList(),
    val groups: List<ReplyTemplateGroup> = emptyList(),
    val hasUnsentChanges: Boolean = false,
    val lastSyncedSha: String? = null,
    val lastSyncedRepoUrl: String = "",
    val lastSyncedBranch: String = "",
    val lastSyncedAtMs: Long = 0L
) {
    fun sortedGroups(): List<ReplyTemplateGroup> =
        groups.sortedWith(compareBy<ReplyTemplateGroup> { it.order }.thenBy { it.name.lowercase() })
}

data class ReplyTemplateConflict(
    val remoteSha: String?,
    val remoteTemplates: List<ReplyTemplate>,
    val remoteGroups: List<ReplyTemplateGroup> = emptyList(),
    val remoteDeleted: Boolean = false
)

sealed interface ReplyTemplatePushResult {
    data class Success(
        val updatedState: ReplyTemplateLocalState,
        val createdNewFile: Boolean
    ) : ReplyTemplatePushResult

    data class Conflict(
        val conflict: ReplyTemplateConflict
    ) : ReplyTemplatePushResult

    data class Failure(
        val message: String,
        val code: Int? = null
    ) : ReplyTemplatePushResult
}

data class ReplyTemplateSyncOutcome(
    val state: ReplyTemplateLocalState,
    val preservedLocalUnsent: Boolean = false,
    val remoteFileExists: Boolean = false,
    val remoteChangedWhileDirty: Boolean = false,
    val infoMessage: String = ""
)

data class ReplyTemplateUiState(
    val isSyncing: Boolean = false,
    val isPushing: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val warningMessage: String? = null,
    val conflict: ReplyTemplateConflict? = null
)

data class ReplyTemplateValidationResult(
    val isValid: Boolean,
    val idError: String? = null,
    val titleError: String? = null,
    val replyError: String? = null
)

data class ReplyTemplateGroupValidationResult(
    val isValid: Boolean,
    val nameError: String? = null
)

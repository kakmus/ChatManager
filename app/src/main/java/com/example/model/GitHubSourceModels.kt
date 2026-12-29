package com.example.model

enum class GitHubSourceCategory(
    val folderName: String,
    val displayLabel: String
) {
    RULES("rules", "Rules"),
    SKILLS("skills", "Skills"),
    KNOWLEDGE("knowledge", "Knowledge");

    companion object {
        fun fromFolderName(name: String): GitHubSourceCategory? =
            entries.firstOrNull { it.folderName.equals(name, ignoreCase = true) }
    }
}

data class GitHubRepoRef(
    val owner: String,
    val repo: String
) {
    val canonicalUrl: String
        get() = "https://github.com/$owner/$repo"
}

data class GitHubSourceFileEntry(
    val path: String,
    val category: GitHubSourceCategory,
    val fileName: String,
    val byteSize: Int,
    val isNew: Boolean = false
)

data class GitHubSkippedFile(
    val path: String,
    val reason: String
)

data class GitHubSkillDoc(
    val path: String,
    val name: String,
    val description: String,
    val keywords: List<String>,
    val body: String
)

data class GitHubSourceDocument(
    val entry: GitHubSourceFileEntry,
    val content: String
)

data class GitHubSourceManifest(
    val repoUrl: String,
    val branch: String,
    val resolvedBranch: String,
    val syncedAtMs: Long,
    val files: List<GitHubSourceFileEntry>,
    val skippedFiles: List<GitHubSkippedFile> = emptyList(),
    val truncatedWarnings: List<String> = emptyList()
) {
    val rulesCount: Int
        get() = files.count { it.category == GitHubSourceCategory.RULES }

    val skillsCount: Int
        get() = files.count { it.category == GitHubSourceCategory.SKILLS }

    val knowledgeCount: Int
        get() = files.count { it.category == GitHubSourceCategory.KNOWLEDGE }

    fun filesFor(category: GitHubSourceCategory): List<GitHubSourceFileEntry> =
        files.filter { it.category == category }.sortedBy { it.path.lowercase() }
}

data class GitHubSelectedContext(
    val rulesContent: String = "",
    val rulesWasTruncated: Boolean = false,
    val skillsContent: String = "",
    val matchedSkillNames: List<String> = emptyList(),
    val skillsWasTruncated: Boolean = false,
    val knowledgeContent: String = "",
    val matchedKnowledgeTitles: List<String> = emptyList(),
    val knowledgeWasTruncated: Boolean = false
) {
    val hasAnyContent: Boolean
        get() = rulesContent.isNotBlank() || skillsContent.isNotBlank() || knowledgeContent.isNotBlank()
}

data class GitHubSyncUiState(
    val isSyncing: Boolean = false,
    val errorMessage: String? = null,
    val warningMessage: String? = null,
    val infoMessage: String? = null
)

enum class CharLimitStatus {
    NORMAL,
    WARNING,
    EXCEEDED
}

data class GitHubRulesFolderStats(
    val usedChars: Int = 0,
    val maxChars: Int = 8_000,
    val selectedCount: Int = 0,
    val perFileChars: Map<String, Int> = emptyMap(),
    val truncatedFileNames: List<String> = emptyList(),
    val truncatedFilePaths: Set<String> = emptySet(),
    val status: CharLimitStatus = CharLimitStatus.NORMAL
) {
    val remainingChars: Int
        get() = (maxChars - usedChars).coerceAtLeast(0)

    val overLimitChars: Int
        get() = (usedChars - maxChars).coerceAtLeast(0)
}

data class GitHubSkillFileStats(
    val path: String,
    val fileName: String,
    val skillName: String,
    val usedChars: Int,
    val maxChars: Int = 4_000,
    val status: CharLimitStatus
) {
    val remainingChars: Int
        get() = (maxChars - usedChars).coerceAtLeast(0)

    val overLimitChars: Int
        get() = (usedChars - maxChars).coerceAtLeast(0)
}

data class GitHubKnowledgeSectionStats(
    val title: String,
    val usedChars: Int,
    val maxChars: Int = 8_000,
    val status: CharLimitStatus
) {
    val remainingChars: Int
        get() = (maxChars - usedChars).coerceAtLeast(0)

    val overLimitChars: Int
        get() = (usedChars - maxChars).coerceAtLeast(0)
}

data class GitHubKnowledgeFileStats(
    val path: String,
    val fileName: String,
    val totalChars: Int,
    val sections: List<GitHubKnowledgeSectionStats>,
    val maxChars: Int = 8_000,
    val status: CharLimitStatus
) {
    val maxSectionChars: Int
        get() = sections.maxOfOrNull { it.usedChars } ?: 0

    val remainingChars: Int
        get() = (maxChars - maxSectionChars).coerceAtLeast(0)

    val overLimitChars: Int
        get() = (maxSectionChars - maxChars).coerceAtLeast(0)

    val oversizedSections: List<GitHubKnowledgeSectionStats>
        get() = sections.filter { it.usedChars > maxChars }
}

data class GitHubFolderCharStats(
    val rules: GitHubRulesFolderStats = GitHubRulesFolderStats(),
    val skillsByPath: Map<String, GitHubSkillFileStats> = emptyMap(),
    val knowledgeByPath: Map<String, GitHubKnowledgeFileStats> = emptyMap()
) {
    val anySkillOverLimit: Boolean
        get() = skillsByPath.values.any { it.status == CharLimitStatus.EXCEEDED }

    val anyKnowledgeOverLimit: Boolean
        get() = knowledgeByPath.values.any { it.status == CharLimitStatus.EXCEEDED }
}


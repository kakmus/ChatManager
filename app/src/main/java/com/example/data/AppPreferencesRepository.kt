package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.BuildConfig
import com.example.model.AiProvider
import com.example.model.AllowedContact
import com.example.model.AppSettings
import com.example.model.ChatGreetingPref
import com.example.model.DraftGreeting
import com.example.model.DraftSalutation
import com.example.model.OwnerHandoffDefaults
import com.example.model.PolishDraftDefaults
import com.example.model.PromptPreset
import com.example.model.PromptPresets
import com.example.model.ReplyLength
import com.example.model.ReplyMode
import com.example.model.ServiceTicketDefaults
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ApiKeySource {
    NONE,
    KEYSTORE,
    BUILD_CONFIG_FALLBACK
}

data class ApiKeyStatus(
    val isConfigured: Boolean = false,
    val source: ApiKeySource = ApiKeySource.NONE,
    val provider: AiProvider = AiProvider.UNKNOWN,
    val maskedKey: String = "",
    val isHardwareEncrypted: Boolean = false
)

class AppPreferencesRepository(
    context: Context,
    private val secureKeyStore: SecureKeyStore,
    private val fallbackApiKeyProvider: () -> String = { readBuildConfigGeminiKey() }
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _apiKeyStatus = MutableStateFlow(ApiKeyStatus())
    val apiKeyStatus: StateFlow<ApiKeyStatus> = _apiKeyStatus.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val isKeystoreEncrypted: Boolean
        get() = secureKeyStore.isHardwareBackedAvailable

    fun getMaskedApiKey(): String = SecureKeyStore.maskApiKey(_settings.value.apiKey)

    private fun loadSettings(): AppSettings {
        val storedKey = SecureKeyStore.normalizeApiKey(secureKeyStore.getApiKey())
        val fallbackKey = if (storedKey.isEmpty()) resolveSafeFallbackKey() else ""
        val apiKey = storedKey.ifEmpty { fallbackKey }
        val keySource = when {
            storedKey.isNotEmpty() -> ApiKeySource.KEYSTORE
            fallbackKey.isNotEmpty() -> ApiKeySource.BUILD_CONFIG_FALLBACK
            else -> ApiKeySource.NONE
        }
        val detected = SecureKeyStore.resolveProvider(apiKey)
        val savedModel = prefs.getString(KEY_SELECTED_MODEL, null).orEmpty()
        val effectiveModel = if (savedModel.isNotBlank()) savedModel else detected.defaultFastModel
        val backupApiKey = SecureKeyStore.normalizeApiKey(secureKeyStore.getBackupApiKey())
        val backupProvider = AiProviderDetector.detectProvider(backupApiKey)
        val savedBackupModel = prefs.getString(KEY_BACKUP_MODEL, null).orEmpty()
        val effectiveBackupModel = if (savedBackupModel.isNotBlank()) {
            savedBackupModel
        } else {
            backupProvider.defaultFastModel
        }
        val lengthName = prefs.getString(KEY_REPLY_LENGTH, ReplyLength.NORMAL.name)
        val replyLength = ReplyLength.entries.firstOrNull { it.name == lengthName } ?: ReplyLength.NORMAL

        _apiKeyStatus.value = buildApiKeyStatus(
            apiKey = apiKey,
            source = keySource,
            provider = detected,
            modelId = effectiveModel
        )

        val rawAllowedContacts = prefs.getString(KEY_ALLOWED_CONTACTS, null)
        val parsedAllowed = AllowedContactHelper.parseAndMigrate(rawAllowedContacts)
        if (parsedAllowed.migratedFromLegacy) {
            prefs.edit()
                .putString(KEY_ALLOWED_CONTACTS, AllowedContactHelper.toJson(parsedAllowed.contacts))
                .apply()
        }

        val legacyPlainGitHubToken = prefs.getString(KEY_LEGACY_GITHUB_TOKEN, null)?.trim().orEmpty()
        if (legacyPlainGitHubToken.isNotEmpty()) {
            if (secureKeyStore.getGitHubToken().isEmpty()) {
                secureKeyStore.saveGitHubToken(legacyPlainGitHubToken)
            }
            prefs.edit().remove(KEY_LEGACY_GITHUB_TOKEN).apply()
        } else if (prefs.contains(KEY_LEGACY_GITHUB_TOKEN)) {
            prefs.edit().remove(KEY_LEGACY_GITHUB_TOKEN).apply()
        }

        val legacySystemPrompt = prefs.getString(KEY_SYSTEM_PROMPT, null)
        val storedPresetsJson = if (prefs.contains(KEY_PROMPT_PRESETS)) {
            prefs.getString(KEY_PROMPT_PRESETS, "[]")
        } else {
            null
        }
        val storedActivePresetId = prefs.getString(KEY_ACTIVE_PRESET_ID, null)
        val resolvedPresets = PromptPresetHelper.loadAndMigrate(
            legacySystemPrompt = legacySystemPrompt,
            storedJson = storedPresetsJson,
            storedActiveId = storedActivePresetId
        )
        if (resolvedPresets.migratedOrChanged) {
            prefs.edit()
                .putString(KEY_PROMPT_PRESETS, PromptPresetHelper.toJson(resolvedPresets.entries))
                .putString(KEY_ACTIVE_PRESET_ID, resolvedPresets.activePresetId)
                .putString(KEY_SYSTEM_PROMPT, resolvedPresets.activeSystemPrompt)
                .apply()
        }

        return AppSettings(
            isEnabled = prefs.getBoolean(KEY_ENABLED, false),
            apiKey = apiKey,
            detectedProvider = detected,
            selectedModel = effectiveModel,
            systemPrompt = resolvedPresets.activeSystemPrompt,
            promptPresets = resolvedPresets.presets,
            activePresetId = resolvedPresets.activePresetId,
            presetEnabled = prefs.getBoolean(KEY_PRESET_ENABLED, true),
            customRulesText = prefs.getString(KEY_CUSTOM_RULES_TEXT, "").orEmpty(),
            customRulesTextEnabled = prefs.getBoolean(KEY_CUSTOM_RULES_TEXT_ENABLED, true),
            customRulesFileName = prefs.getString(KEY_CUSTOM_RULES_FILE_NAME, "").orEmpty(),
            customRulesFileContent = prefs.getString(KEY_CUSTOM_RULES_FILE_CONTENT, "").orEmpty(),
            customRulesFileUpdatedAt = prefs.getLong(KEY_CUSTOM_RULES_FILE_UPDATED_AT, 0L),
            customRulesFileEnabled = prefs.getBoolean(KEY_CUSTOM_RULES_FILE_ENABLED, true),
            waPersonalEnabled = prefs.getBoolean(KEY_WA_PERSONAL, true),
            waBusinessEnabled = prefs.getBoolean(KEY_WA_BUSINESS, true),
            ignoreGroups = prefs.getBoolean(KEY_IGNORE_GROUPS, true),
            antiLoopEnabled = prefs.getBoolean(KEY_ANTI_LOOP, true),
            replyDelaySeconds = prefs.getInt(KEY_REPLY_DELAY_SECONDS, 30).coerceIn(0, 300),
            cooldownSeconds = prefs.getInt(KEY_COOLDOWN_SECONDS, 30).coerceIn(5, 300),
            replyLength = replyLength,
            excludedContacts = prefs.getString(KEY_EXCLUDED_CONTACTS, "").orEmpty(),
            onlyAllowedEnabled = prefs.getBoolean(KEY_ONLY_ALLOWED_ENABLED, false),
            allowedContacts = parsedAllowed.contacts,
            recordIncomingEnabled = prefs.getBoolean(KEY_RECORD_INCOMING_ENABLED, false),
            githubSourceEnabled = prefs.getBoolean(KEY_GITHUB_ENABLED, false),
            githubRepoUrl = prefs.getString(KEY_GITHUB_REPO_URL, "").orEmpty(),
            githubBranch = prefs.getString(KEY_GITHUB_BRANCH, "").orEmpty(),
            githubToken = secureKeyStore.getGitHubToken(),
            githubAutoIncludeNewFiles = prefs.getBoolean(KEY_GITHUB_AUTO_INCLUDE_NEW, true),
            githubSelectedPaths = prefs.getStringSet(KEY_GITHUB_SELECTED_PATHS, emptySet())?.toSet().orEmpty(),
            githubHasSyncedOnce = prefs.getBoolean(KEY_GITHUB_HAS_SYNCED_ONCE, false),
            backupApiKey = backupApiKey,
            backupProvider = backupProvider,
            backupModel = effectiveBackupModel,
            ownerHandoffEnabled = prefs.getBoolean(KEY_OWNER_HANDOFF_ENABLED, false),
            ownerHandoffPauseMinutes = prefs.getInt(
                KEY_OWNER_HANDOFF_PAUSE_MINUTES,
                OwnerHandoffDefaults.DEFAULT_PAUSE_MINUTES
            ).let { stored ->
                if (stored in OwnerHandoffDefaults.PAUSE_OPTIONS_MINUTES) stored
                else OwnerHandoffDefaults.DEFAULT_PAUSE_MINUTES
            },
            ownerHandoffPhrases = prefs.getString(
                KEY_OWNER_HANDOFF_PHRASES,
                OwnerHandoffDefaults.DEFAULT_TRIGGER_PHRASES
            ) ?: OwnerHandoffDefaults.DEFAULT_TRIGGER_PHRASES,
            ownerHandoffReplyText = prefs.getString(
                KEY_OWNER_HANDOFF_REPLY_TEXT,
                OwnerHandoffDefaults.DEFAULT_REPLY_TEXT
            )?.takeIf { it.isNotBlank() } ?: OwnerHandoffDefaults.DEFAULT_REPLY_TEXT,
            serviceTicketEnabled = prefs.getBoolean(KEY_SERVICE_TICKET_ENABLED, true),
            serviceTicketBaseUrl = prefs.getString(
                KEY_SERVICE_TICKET_BASE_URL,
                ServiceTicketDefaults.DEFAULT_BASE_URL
            ) ?: ServiceTicketDefaults.DEFAULT_BASE_URL,
            replyMode = ReplyMode.fromString(prefs.getString(KEY_REPLY_MODE, ReplyMode.OTOMATIS.name)),
            autoDraftInManualMode = prefs.getBoolean(KEY_AUTO_DRAFT_IN_MANUAL_MODE, false),
            polishDefaultGreeting = DraftGreeting.fromId(
                prefs.getString(KEY_POLISH_DEFAULT_GREETING, PolishDraftDefaults.DEFAULT_GREETING.id)
            ),
            polishDefaultSalutation = DraftSalutation.fromId(
                prefs.getString(KEY_POLISH_DEFAULT_SALUTATION, PolishDraftDefaults.DEFAULT_SALUTATION.id)
            ),
            polishAiRule = prefs.getString(KEY_POLISH_AI_RULE, PolishDraftDefaults.DEFAULT_RULE)
                ?.takeIf { it.isNotBlank() } ?: PolishDraftDefaults.DEFAULT_RULE
        )
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(isEnabled = enabled)
    }

    fun saveApiConfig(rawKey: String, modelId: String) {
        val validation = SecureKeyStore.validateApiKeyFormat(rawKey)
        if (validation !is ApiKeyValidationResult.Valid) {
            return
        }
        val trimmedKey = validation.normalizedKey
        val provider = validation.provider
        val cleanModel = modelId.trim().ifBlank { provider.defaultFastModel }
        secureKeyStore.saveApiKey(trimmedKey)
        prefs.edit()
            .putString(KEY_SELECTED_MODEL, cleanModel)
            .apply()
        _apiKeyStatus.value = buildApiKeyStatus(
            apiKey = trimmedKey,
            source = ApiKeySource.KEYSTORE,
            provider = provider,
            modelId = cleanModel
        )
        _settings.value = _settings.value.copy(
            apiKey = trimmedKey,
            detectedProvider = provider,
            selectedModel = cleanModel
        )
    }

    fun clearApiKey() {
        secureKeyStore.clearApiKey()
        prefs.edit()
            .remove(KEY_SELECTED_MODEL)
            .putBoolean(KEY_ENABLED, false)
            .apply()
        _apiKeyStatus.value = ApiKeyStatus(
            isConfigured = false,
            source = ApiKeySource.NONE,
            provider = AiProvider.UNKNOWN,
            maskedKey = "",
            isHardwareEncrypted = isKeystoreEncrypted
        )
        _settings.value = _settings.value.copy(
            isEnabled = false,
            apiKey = "",
            detectedProvider = AiProvider.UNKNOWN,
            selectedModel = ""
        )
    }

    fun saveBackupApiConfig(rawKey: String, modelId: String) {
        val validation = SecureKeyStore.validateApiKeyFormat(rawKey)
        if (validation !is ApiKeyValidationResult.Valid) {
            return
        }
        val trimmedKey = validation.normalizedKey
        val provider = AiProviderDetector.detectProvider(trimmedKey)
        if (provider == AiProvider.UNKNOWN) {
            return
        }
        val cleanModel = modelId.trim().ifBlank { provider.defaultFastModel }
        secureKeyStore.saveBackupApiKey(trimmedKey)
        prefs.edit()
            .putString(KEY_BACKUP_MODEL, cleanModel)
            .apply()
        _settings.value = _settings.value.copy(
            backupApiKey = trimmedKey,
            backupProvider = provider,
            backupModel = cleanModel
        )
    }

    fun clearBackupApiKey() {
        secureKeyStore.clearBackupApiKey()
        prefs.edit()
            .remove(KEY_BACKUP_MODEL)
            .apply()
        _settings.value = _settings.value.copy(
            backupApiKey = "",
            backupProvider = AiProvider.UNKNOWN,
            backupModel = ""
        )
    }

    private fun resolveSafeFallbackKey(): String {
        val candidate = runCatching { fallbackApiKeyProvider() }
            .getOrDefault("")
            .let(SecureKeyStore::normalizeApiKey)
        if (candidate.isEmpty() || isPlaceholderKey(candidate)) return ""
        return if (SecureKeyStore.validateApiKeyFormat(candidate).isValid) candidate else ""
    }

    private fun buildApiKeyStatus(
        apiKey: String,
        source: ApiKeySource,
        provider: AiProvider,
        modelId: String
    ): ApiKeyStatus = ApiKeyStatus(
        isConfigured = apiKey.isNotEmpty() && provider != AiProvider.UNKNOWN && modelId.isNotBlank(),
        source = source,
        provider = provider,
        maskedKey = SecureKeyStore.maskApiKey(apiKey),
        isHardwareEncrypted = source == ApiKeySource.KEYSTORE && isKeystoreEncrypted
    )

    private fun readPresetEntries(): List<StoredPromptPresetEntry> =
        PromptPresetHelper.parseEntries(prefs.getString(KEY_PROMPT_PRESETS, null))

    private fun persistPresetState(
        entries: List<StoredPromptPresetEntry>,
        activePresetId: String
    ): Pair<List<PromptPreset>, String> {
        val presets = PromptPresetHelper.resolvePresets(entries)
        val resolvedActive = presets.firstOrNull { it.id == activePresetId }
            ?: presets.first { it.id == PromptPresets.DEFAULT_ACTIVE_ID }
        prefs.edit()
            .putString(KEY_PROMPT_PRESETS, PromptPresetHelper.toJson(entries))
            .putString(KEY_ACTIVE_PRESET_ID, resolvedActive.id)
            .putString(KEY_SYSTEM_PROMPT, resolvedActive.prompt)
            .apply()
        _settings.value = _settings.value.copy(
            promptPresets = presets,
            activePresetId = resolvedActive.id,
            systemPrompt = resolvedActive.prompt
        )
        return presets to resolvedActive.id
    }

    fun setSystemPrompt(prompt: String) {
        savePresetPrompt(_settings.value.activePresetId, prompt)
    }

    fun savePresetPrompt(presetId: String, prompt: String): Boolean {
        val currentEntries = readPresetEntries()
        val targetBuiltIn = PromptPresets.defaultById(presetId)
        val updatedEntries = if (targetBuiltIn != null) {
            PromptPresetHelper.upsertBuiltInOverride(currentEntries, presetId, prompt)
        } else {
            val clean = prompt.trim()
            if (clean.isEmpty()) return false
            val targetIdx = currentEntries.indexOfFirst { it.id == presetId }
            if (targetIdx == -1) return false
            currentEntries.toMutableList().apply {
                val existing = this[targetIdx]
                this[targetIdx] = existing.copy(text = clean)
            }
        }
        persistPresetState(updatedEntries, presetId)
        return true
    }

    fun resetPresetToDefault(presetId: String): Boolean {
        if (!PromptPresetHelper.isBuiltIn(presetId)) return false
        val currentEntries = readPresetEntries()
        val updatedEntries = currentEntries.filterNot { it.id == presetId }
        val activeId = _settings.value.activePresetId
        persistPresetState(updatedEntries, activeId)
        return true
    }

    fun createCustomPreset(name: String, prompt: String): PromptPreset? {
        val cleanName = name.trim()
        val cleanPrompt = prompt.trim()
        if (cleanName.isEmpty() || cleanPrompt.isEmpty()) return null
        val currentEntries = readPresetEntries()
        val currentPresets = PromptPresetHelper.resolvePresets(currentEntries)
        if (PromptPresetHelper.isNameTaken(cleanName, currentPresets)) return null
        val existingIds = currentPresets.map { it.id }.toSet()
        val newId = PromptPresetHelper.generateUniqueId(cleanName, existingIds)
        val updatedEntries = currentEntries + StoredPromptPresetEntry(
            id = newId,
            name = cleanName,
            text = cleanPrompt
        )
        val (presets, _) = persistPresetState(updatedEntries, newId)
        return presets.firstOrNull { it.id == newId }
    }

    fun renameCustomPreset(presetId: String, newName: String): Boolean {
        if (PromptPresetHelper.isBuiltIn(presetId)) return false
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return false
        val currentEntries = readPresetEntries()
        val currentPresets = PromptPresetHelper.resolvePresets(currentEntries)
        if (PromptPresetHelper.isNameTaken(cleanName, currentPresets, excludeId = presetId)) {
            return false
        }
        val targetIdx = currentEntries.indexOfFirst { it.id == presetId }
        if (targetIdx == -1) return false
        val updatedEntries = currentEntries.toMutableList().apply {
            val existing = this[targetIdx]
            this[targetIdx] = existing.copy(name = cleanName)
        }
        persistPresetState(updatedEntries, _settings.value.activePresetId)
        return true
    }

    fun duplicatePreset(presetId: String): PromptPreset? {
        val currentEntries = readPresetEntries()
        val currentPresets = PromptPresetHelper.resolvePresets(currentEntries)
        val source = currentPresets.firstOrNull { it.id == presetId } ?: return null
        val newTitle = PromptPresetHelper.generateDuplicateTitle(source.title, currentPresets)
        val newId = PromptPresetHelper.generateUniqueId(newTitle, currentPresets.map { it.id }.toSet())
        val updatedEntries = currentEntries + StoredPromptPresetEntry(
            id = newId,
            name = newTitle,
            text = source.prompt.trim()
        )
        val (presets, _) = persistPresetState(updatedEntries, newId)
        return presets.firstOrNull { it.id == newId }
    }

    fun deleteCustomPreset(presetId: String): Boolean {
        if (PromptPresetHelper.isBuiltIn(presetId)) return false
        val currentEntries = readPresetEntries()
        val updatedEntries = currentEntries.filterNot { it.id == presetId }
        if (updatedEntries.size == currentEntries.size) return false
        val nextActiveId = if (_settings.value.activePresetId == presetId) {
            PromptPresets.DEFAULT_ACTIVE_ID
        } else {
            _settings.value.activePresetId
        }
        persistPresetState(updatedEntries, nextActiveId)
        return true
    }

    fun setPresetEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PRESET_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(presetEnabled = enabled)
    }

    fun setCustomRulesText(rules: String) {
        val clean = rules.trim()
        prefs.edit().putString(KEY_CUSTOM_RULES_TEXT, clean).apply()
        _settings.value = _settings.value.copy(customRulesText = clean)
    }

    fun setCustomRulesTextEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CUSTOM_RULES_TEXT_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(customRulesTextEnabled = enabled)
    }

    fun saveCustomRulesFile(fileName: String, content: String) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_CUSTOM_RULES_FILE_NAME, fileName.trim())
            .putString(KEY_CUSTOM_RULES_FILE_CONTENT, content)
            .putLong(KEY_CUSTOM_RULES_FILE_UPDATED_AT, now)
            .putBoolean(KEY_CUSTOM_RULES_FILE_ENABLED, true)
            .apply()
        _settings.value = _settings.value.copy(
            customRulesFileName = fileName.trim(),
            customRulesFileContent = content,
            customRulesFileUpdatedAt = now,
            customRulesFileEnabled = true
        )
    }

    fun setCustomRulesFileEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CUSTOM_RULES_FILE_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(customRulesFileEnabled = enabled)
    }

    fun clearCustomRulesFile() {
        prefs.edit()
            .remove(KEY_CUSTOM_RULES_FILE_NAME)
            .remove(KEY_CUSTOM_RULES_FILE_CONTENT)
            .remove(KEY_CUSTOM_RULES_FILE_UPDATED_AT)
            .putBoolean(KEY_CUSTOM_RULES_FILE_ENABLED, true)
            .apply()
        _settings.value = _settings.value.copy(
            customRulesFileName = "",
            customRulesFileContent = "",
            customRulesFileUpdatedAt = 0L,
            customRulesFileEnabled = true
        )
    }

    fun setWaPersonalEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WA_PERSONAL, enabled).apply()
        _settings.value = _settings.value.copy(waPersonalEnabled = enabled)
    }

    fun setWaBusinessEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WA_BUSINESS, enabled).apply()
        _settings.value = _settings.value.copy(waBusinessEnabled = enabled)
    }

    fun setIgnoreGroups(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_IGNORE_GROUPS, enabled).apply()
        _settings.value = _settings.value.copy(ignoreGroups = enabled)
    }

    fun setAntiLoopEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ANTI_LOOP, enabled).apply()
        _settings.value = _settings.value.copy(antiLoopEnabled = enabled)
    }

    fun setReplyDelaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 300)
        prefs.edit().putInt(KEY_REPLY_DELAY_SECONDS, clamped).apply()
        _settings.value = _settings.value.copy(replyDelaySeconds = clamped)
    }

    fun setCooldownSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(5, 300)
        prefs.edit().putInt(KEY_COOLDOWN_SECONDS, clamped).apply()
        _settings.value = _settings.value.copy(cooldownSeconds = clamped)
    }

    fun setReplyLength(length: ReplyLength) {
        prefs.edit().putString(KEY_REPLY_LENGTH, length.name).apply()
        _settings.value = _settings.value.copy(replyLength = length)
    }

    fun setReplyMode(mode: ReplyMode) {
        prefs.edit().putString(KEY_REPLY_MODE, mode.name).apply()
        _settings.value = _settings.value.copy(replyMode = mode)
    }

    fun setAutoDraftInManualMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DRAFT_IN_MANUAL_MODE, enabled).apply()
        _settings.value = _settings.value.copy(autoDraftInManualMode = enabled)
    }

    fun setExcludedContacts(raw: String) {
        prefs.edit().putString(KEY_EXCLUDED_CONTACTS, raw.trim()).apply()
        _settings.value = _settings.value.copy(excludedContacts = raw.trim())
    }

    fun setOnlyAllowedEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ONLY_ALLOWED_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(onlyAllowedEnabled = enabled)
    }

    fun setAllowedContacts(contacts: List<AllowedContact>) {
        val cleaned = contacts
            .map { AllowedContact(it.identifier.trim(), it.alias.trim()) }
            .filter { it.identifier.isNotEmpty() }
            .distinctBy { AllowedContactHelper.normalizeIdentifier(it.identifier) }
        prefs.edit().putString(KEY_ALLOWED_CONTACTS, AllowedContactHelper.toJson(cleaned)).apply()
        _settings.value = _settings.value.copy(allowedContacts = cleaned)
    }

    fun addAllowedContact(identifier: String, alias: String = ""): Boolean {
        val cleanId = identifier.trim()
        val normalized = AllowedContactHelper.normalizeIdentifier(cleanId)
        if (normalized.isEmpty()) return false
        val current = _settings.value.allowedContacts
        if (current.any { AllowedContactHelper.normalizeIdentifier(it.identifier) == normalized }) {
            return false
        }
        setAllowedContacts(current + AllowedContact(cleanId, alias.trim()))
        return true
    }

    fun updateAllowedContact(oldIdentifier: String, newIdentifier: String, newAlias: String): Boolean {
        val oldNorm = AllowedContactHelper.normalizeIdentifier(oldIdentifier)
        val cleanNewId = newIdentifier.trim()
        val newNorm = AllowedContactHelper.normalizeIdentifier(cleanNewId)
        if (oldNorm.isEmpty() || newNorm.isEmpty()) return false
        val current = _settings.value.allowedContacts
        val targetIndex = current.indexOfFirst {
            AllowedContactHelper.normalizeIdentifier(it.identifier) == oldNorm
        }
        if (targetIndex == -1) return false
        val conflict = current.withIndex().any { (idx, item) ->
            idx != targetIndex && AllowedContactHelper.normalizeIdentifier(item.identifier) == newNorm
        }
        if (conflict) return false
        val updated = current.toMutableList()
        updated[targetIndex] = AllowedContact(cleanNewId, newAlias.trim())
        setAllowedContacts(updated)
        return true
    }

    fun removeAllowedContact(identifier: String) {
        val targetNorm = AllowedContactHelper.normalizeIdentifier(identifier)
        if (targetNorm.isEmpty()) return
        val updated = _settings.value.allowedContacts.filterNot {
            AllowedContactHelper.normalizeIdentifier(it.identifier) == targetNorm
        }
        setAllowedContacts(updated)
    }

    fun setRecordIncomingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RECORD_INCOMING_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(recordIncomingEnabled = enabled)
    }

    fun setOwnerHandoffEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OWNER_HANDOFF_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(ownerHandoffEnabled = enabled)
    }

    fun setOwnerHandoffPauseMinutes(minutes: Int) {
        val valid = if (minutes in OwnerHandoffDefaults.PAUSE_OPTIONS_MINUTES) {
            minutes
        } else {
            OwnerHandoffDefaults.DEFAULT_PAUSE_MINUTES
        }
        prefs.edit().putInt(KEY_OWNER_HANDOFF_PAUSE_MINUTES, valid).apply()
        _settings.value = _settings.value.copy(ownerHandoffPauseMinutes = valid)
    }

    fun setOwnerHandoffPhrases(rawPhrases: String) {
        val clean = rawPhrases.trim()
        prefs.edit().putString(KEY_OWNER_HANDOFF_PHRASES, clean).apply()
        _settings.value = _settings.value.copy(ownerHandoffPhrases = clean)
    }

    fun setOwnerHandoffReplyText(rawReply: String) {
        val clean = rawReply.trim().ifBlank { OwnerHandoffDefaults.DEFAULT_REPLY_TEXT }
        prefs.edit().putString(KEY_OWNER_HANDOFF_REPLY_TEXT, clean).apply()
        _settings.value = _settings.value.copy(ownerHandoffReplyText = clean)
    }

    fun setServiceTicketEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SERVICE_TICKET_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(serviceTicketEnabled = enabled)
    }

    fun setServiceTicketBaseUrl(baseUrl: String) {
        val clean = baseUrl.trim()
        prefs.edit().putString(KEY_SERVICE_TICKET_BASE_URL, clean).apply()
        _settings.value = _settings.value.copy(serviceTicketBaseUrl = clean)
    }

    fun setGitHubSourceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GITHUB_ENABLED, enabled).apply()
        _settings.value = _settings.value.copy(githubSourceEnabled = enabled)
    }

    fun setGitHubAutoIncludeNewFiles(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GITHUB_AUTO_INCLUDE_NEW, enabled).apply()
        _settings.value = _settings.value.copy(githubAutoIncludeNewFiles = enabled)
    }

    fun saveGitHubConfig(repoUrl: String, branch: String, token: String) {
        val cleanUrl = repoUrl.trim()
        val cleanBranch = branch.trim()
        val cleanToken = token.trim()
        secureKeyStore.saveGitHubToken(cleanToken)
        prefs.edit()
            .putString(KEY_GITHUB_REPO_URL, cleanUrl)
            .putString(KEY_GITHUB_BRANCH, cleanBranch)
            .remove(KEY_LEGACY_GITHUB_TOKEN)
            .apply()
        _settings.value = _settings.value.copy(
            githubRepoUrl = cleanUrl,
            githubBranch = cleanBranch,
            githubToken = cleanToken
        )
    }

    fun saveGitHubSyncState(selectedPaths: Set<String>, hasSyncedOnce: Boolean = true) {
        val copy = selectedPaths.toSet()
        prefs.edit()
            .putStringSet(KEY_GITHUB_SELECTED_PATHS, copy)
            .putBoolean(KEY_GITHUB_HAS_SYNCED_ONCE, hasSyncedOnce)
            .apply()
        _settings.value = _settings.value.copy(
            githubSelectedPaths = copy,
            githubHasSyncedOnce = hasSyncedOnce
        )
    }

    fun setGitHubSelectedPaths(selectedPaths: Set<String>) {
        val copy = selectedPaths.toSet()
        prefs.edit().putStringSet(KEY_GITHUB_SELECTED_PATHS, copy).apply()
        _settings.value = _settings.value.copy(githubSelectedPaths = copy)
    }

    fun clearGitHubLocalState() {
        prefs.edit()
            .remove(KEY_GITHUB_SELECTED_PATHS)
            .putBoolean(KEY_GITHUB_HAS_SYNCED_ONCE, false)
            .apply()
        _settings.value = _settings.value.copy(
            githubSelectedPaths = emptySet(),
            githubHasSyncedOnce = false
        )
    }

    fun setPolishDefaultGreeting(greeting: DraftGreeting) {
        prefs.edit().putString(KEY_POLISH_DEFAULT_GREETING, greeting.id).apply()
        _settings.value = _settings.value.copy(polishDefaultGreeting = greeting)
    }

    fun setPolishDefaultSalutation(salutation: DraftSalutation) {
        prefs.edit().putString(KEY_POLISH_DEFAULT_SALUTATION, salutation.id).apply()
        _settings.value = _settings.value.copy(polishDefaultSalutation = salutation)
    }

    fun setPolishAiRule(rule: String) {
        val clean = rule.trim().ifBlank { PolishDraftDefaults.DEFAULT_RULE }
        prefs.edit().putString(KEY_POLISH_AI_RULE, clean).apply()
        _settings.value = _settings.value.copy(polishAiRule = clean)
    }

    fun resetPolishAiRule() {
        prefs.edit().remove(KEY_POLISH_AI_RULE).apply()
        _settings.value = _settings.value.copy(polishAiRule = PolishDraftDefaults.DEFAULT_RULE)
    }

    fun getChatGreetingPref(senderKey: String): ChatGreetingPref {
        val current = _settings.value
        val fallback = ChatGreetingPref(
            greeting = current.polishDefaultGreeting,
            salutation = current.polishDefaultSalutation
        )
        val cleanKey = senderKey.trim()
        if (cleanKey.isEmpty()) return fallback
        val rawJson = prefs.getString(KEY_CHAT_GREETING_PREFS, null) ?: return fallback
        return runCatching {
            val root = JSONObject(rawJson)
            val entry = root.optJSONObject(cleanKey) ?: return fallback
            ChatGreetingPref(
                greeting = DraftGreeting.fromId(entry.optString("salam", fallback.greeting.id)),
                salutation = DraftSalutation.fromId(entry.optString("sapaan", fallback.salutation.id))
            )
        }.getOrDefault(fallback)
    }

    fun setChatGreetingPref(
        senderKey: String,
        greeting: DraftGreeting,
        salutation: DraftSalutation
    ) {
        val cleanKey = senderKey.trim()
        if (cleanKey.isEmpty()) return
        val rawJson = prefs.getString(KEY_CHAT_GREETING_PREFS, null)
        val root = runCatching {
            if (rawJson.isNullOrBlank()) JSONObject() else JSONObject(rawJson)
        }.getOrDefault(JSONObject())
        root.put(
            cleanKey,
            JSONObject()
                .put("salam", greeting.id)
                .put("sapaan", salutation.id)
        )
        prefs.edit().putString(KEY_CHAT_GREETING_PREFS, root.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "balasai_settings"
        private const val KEY_ENABLED = "auto_reply_enabled"
        private const val KEY_SELECTED_MODEL = "selected_model"
        private const val KEY_BACKUP_MODEL = "backup_selected_model"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_PROMPT_PRESETS = "prompt_presets_json"
        private const val KEY_ACTIVE_PRESET_ID = "active_preset_id"
        private const val KEY_PRESET_ENABLED = "preset_enabled"
        private const val KEY_CUSTOM_RULES_TEXT = "custom_rules_text"
        private const val KEY_CUSTOM_RULES_TEXT_ENABLED = "custom_rules_text_enabled"
        private const val KEY_CUSTOM_RULES_FILE_NAME = "custom_rules_file_name"
        private const val KEY_CUSTOM_RULES_FILE_CONTENT = "custom_rules_file_content"
        private const val KEY_CUSTOM_RULES_FILE_UPDATED_AT = "custom_rules_file_updated_at"
        private const val KEY_CUSTOM_RULES_FILE_ENABLED = "custom_rules_file_enabled"
        private const val KEY_WA_PERSONAL = "wa_personal_enabled"
        private const val KEY_WA_BUSINESS = "wa_business_enabled"
        private const val KEY_IGNORE_GROUPS = "ignore_groups"
        private const val KEY_ANTI_LOOP = "anti_loop_enabled"
        private const val KEY_REPLY_DELAY_SECONDS = "reply_delay_seconds"
        private const val KEY_COOLDOWN_SECONDS = "cooldown_seconds"
        private const val KEY_REPLY_LENGTH = "reply_length"
        private const val KEY_EXCLUDED_CONTACTS = "excluded_contacts"
        private const val KEY_ONLY_ALLOWED_ENABLED = "only_allowed_enabled"
        private const val KEY_ALLOWED_CONTACTS = "allowed_contacts"
        private const val KEY_RECORD_INCOMING_ENABLED = "record_incoming_enabled"
        private const val KEY_GITHUB_ENABLED = "github_source_enabled"
        private const val KEY_GITHUB_REPO_URL = "github_repo_url"
        private const val KEY_GITHUB_BRANCH = "github_branch"
        private const val KEY_GITHUB_AUTO_INCLUDE_NEW = "github_auto_include_new"
        private const val KEY_GITHUB_SELECTED_PATHS = "github_selected_paths"
        private const val KEY_GITHUB_HAS_SYNCED_ONCE = "github_has_synced_once"
        private const val KEY_LEGACY_GITHUB_TOKEN = "github_token"
        private const val KEY_OWNER_HANDOFF_ENABLED = "owner_handoff_enabled"
        private const val KEY_OWNER_HANDOFF_PAUSE_MINUTES = "owner_handoff_pause_minutes"
        private const val KEY_OWNER_HANDOFF_PHRASES = "owner_handoff_phrases"
        private const val KEY_OWNER_HANDOFF_REPLY_TEXT = "owner_handoff_reply_text"
        private const val KEY_SERVICE_TICKET_ENABLED = "service_ticket_enabled"
        private const val KEY_SERVICE_TICKET_BASE_URL = "service_ticket_base_url"
        private const val KEY_REPLY_MODE = "reply_mode"
        private const val KEY_AUTO_DRAFT_IN_MANUAL_MODE = "auto_draft_in_manual_mode"
        private const val KEY_POLISH_DEFAULT_GREETING = "polish_default_greeting"
        private const val KEY_POLISH_DEFAULT_SALUTATION = "polish_default_salutation"
        private const val KEY_POLISH_AI_RULE = "polish_ai_rule"
        private const val KEY_CHAT_GREETING_PREFS = "chat_greeting_prefs_json"

        private fun readBuildConfigGeminiKey(): String = runCatching {
            val field = BuildConfig::class.java.getDeclaredField("GEMINI_API_KEY")
            (field.get(null) as? String)?.let(SecureKeyStore::normalizeApiKey).orEmpty()
        }.getOrDefault("")

        private fun isPlaceholderKey(key: String): Boolean {
            return key.equals("MY_GEMINI_API_KEY", ignoreCase = true) ||
                key.contains("YOUR_API_KEY", ignoreCase = true) ||
                key.equals("PLACEHOLDER", ignoreCase = true)
        }
    }
}

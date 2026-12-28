package com.example.data

import com.example.model.PromptPreset
import com.example.model.PromptPresets
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class StoredPromptPresetEntry(
    val id: String,
    val name: String,
    val text: String
)

data class ResolvedPromptPresetState(
    val entries: List<StoredPromptPresetEntry>,
    val presets: List<PromptPreset>,
    val activePresetId: String,
    val activeSystemPrompt: String,
    val migratedOrChanged: Boolean
)

object PromptPresetHelper {
    private const val FIELD_ID = "id"
    private const val FIELD_NAME = "nama"
    private const val FIELD_TEXT = "teks"
    private const val FALLBACK_FIELD_NAME = "title"
    private const val FALLBACK_FIELD_TEXT = "prompt"

    fun isBuiltIn(id: String): Boolean = id in PromptPresets.builtInIds

    fun defaultPromptFor(id: String): String? = PromptPresets.defaultById(id)?.prompt

    fun isCustomized(preset: PromptPreset): Boolean {
        if (preset.isCustom) return false
        val defaultText = defaultPromptFor(preset.id) ?: return false
        return preset.prompt.trim() != defaultText.trim()
    }

    fun normalizeNameKey(name: String): String =
        name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    fun isNameTaken(
        candidateName: String,
        presets: List<PromptPreset>,
        excludeId: String? = null
    ): Boolean {
        val norm = normalizeNameKey(candidateName)
        if (norm.isEmpty()) return false
        return presets.any { preset ->
            preset.id != excludeId && normalizeNameKey(preset.title) == norm
        }
    }

    fun generateUniqueId(name: String, existingIds: Set<String>): String {
        val slug = name.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(24)
            .ifEmpty { "preset" }
        var candidate = "custom_$slug"
        var index = 2
        while (candidate in existingIds || candidate in PromptPresets.builtInIds) {
            candidate = "custom_${slug}_$index"
            index++
        }
        return candidate
    }

    fun generateDuplicateTitle(baseTitle: String, existingPresets: List<PromptPreset>): String {
        val cleanBase = baseTitle.trim().ifEmpty { "Preset" }
        val firstCandidate = "$cleanBase (Salinan)"
        if (!isNameTaken(firstCandidate, existingPresets)) return firstCandidate
        var index = 2
        while (true) {
            val candidate = "$cleanBase (Salinan $index)"
            if (!isNameTaken(candidate, existingPresets)) return candidate
            index++
        }
    }

    fun parseEntries(rawJson: String?): List<StoredPromptPresetEntry> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(rawJson)
            val seenIds = mutableSetOf<String>()
            val result = mutableListOf<StoredPromptPresetEntry>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString(FIELD_ID, "").trim()
                if (id.isEmpty() || !seenIds.add(id)) continue
                val name = obj.optString(FIELD_NAME, obj.optString(FALLBACK_FIELD_NAME, "")).trim()
                val text = obj.optString(FIELD_TEXT, obj.optString(FALLBACK_FIELD_TEXT, "")).trim()
                val effectiveName = if (isBuiltIn(id)) {
                    PromptPresets.defaultById(id)?.title ?: name
                } else {
                    name
                }
                if (!isBuiltIn(id) && effectiveName.isEmpty()) continue
                if (text.isEmpty()) continue
                result.add(StoredPromptPresetEntry(id = id, name = effectiveName, text = text))
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun toJson(entries: List<StoredPromptPresetEntry>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            val obj = JSONObject()
            obj.put(FIELD_ID, entry.id.trim())
            obj.put(FIELD_NAME, entry.name.trim())
            obj.put(FIELD_TEXT, entry.text.trim())
            array.put(obj)
        }
        return array.toString()
    }

    /**
     * Resolves full ordered preset list: built-in presets first (applying stored custom text
     * overrides), then user-created presets in stored order.
     */
    fun resolvePresets(entries: List<StoredPromptPresetEntry>): List<PromptPreset> {
        val overrideById = entries
            .filter { isBuiltIn(it.id) }
            .associateBy { it.id }

        val builtIns = PromptPresets.defaults.map { base ->
            val override = overrideById[base.id]
            if (override != null && override.text.isNotBlank()) {
                base.copy(prompt = override.text.trim(), isCustom = false)
            } else {
                base.copy(isCustom = false)
            }
        }

        val customs = entries
            .filter { !isBuiltIn(it.id) }
            .map { entry ->
                PromptPreset(
                    id = entry.id,
                    title = entry.name.trim(),
                    prompt = entry.text.trim(),
                    isCustom = true
                )
            }

        return builtIns + customs
    }

    /**
     * Migrates legacy single `systemPrompt` into per-preset JSON storage without losing user text.
     */
    fun loadAndMigrate(
        legacySystemPrompt: String?,
        storedJson: String?,
        storedActiveId: String?
    ): ResolvedPromptPresetState {
        var mutated = false
        val hasStoredJson = storedJson != null
        val entries = if (hasStoredJson) {
            parseEntries(storedJson).toMutableList()
        } else {
            mutableListOf()
        }

        var activeId = storedActiveId?.trim().orEmpty()

        if (!hasStoredJson) {
            mutated = true
            val cleanLegacy = legacySystemPrompt?.trim().orEmpty()
            if (cleanLegacy.isNotEmpty()) {
                val matchingDefault = PromptPresets.defaults.firstOrNull {
                    it.prompt.trim() == cleanLegacy
                }
                if (matchingDefault != null) {
                    activeId = matchingDefault.id
                } else {
                    val friendly = PromptPresets.defaults.first()
                    entries.add(
                        StoredPromptPresetEntry(
                            id = friendly.id,
                            name = friendly.title,
                            text = cleanLegacy
                        )
                    )
                    activeId = friendly.id
                }
            } else {
                activeId = PromptPresets.DEFAULT_ACTIVE_ID
            }
        }

        val presets = resolvePresets(entries)
        val validActive = presets.firstOrNull { it.id == activeId }
        val resolvedActiveId = if (validActive != null) {
            validActive.id
        } else {
            mutated = true
            PromptPresets.DEFAULT_ACTIVE_ID
        }
        val activePreset = presets.first { it.id == resolvedActiveId }
        val effectiveSystemPrompt = activePreset.prompt

        if (storedActiveId.isNullOrBlank() || storedActiveId.trim() != resolvedActiveId) {
            mutated = true
        }
        if (legacySystemPrompt?.trim() != effectiveSystemPrompt.trim()) {
            mutated = true
        }

        return ResolvedPromptPresetState(
            entries = entries,
            presets = presets,
            activePresetId = resolvedActiveId,
            activeSystemPrompt = effectiveSystemPrompt,
            migratedOrChanged = mutated
        )
    }

    fun upsertBuiltInOverride(
        entries: List<StoredPromptPresetEntry>,
        presetId: String,
        newText: String
    ): List<StoredPromptPresetEntry> {
        val builtIn = PromptPresets.defaultById(presetId) ?: return entries
        val clean = newText.trim().ifBlank { builtIn.prompt }
        val without = entries.filterNot { it.id == presetId }
        return if (clean == builtIn.prompt.trim()) {
            without
        } else {
            listOf(StoredPromptPresetEntry(builtIn.id, builtIn.title, clean)) + without
        }
    }
}

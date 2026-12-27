package com.example.data

import com.example.model.AllowedContact
import org.json.JSONArray
import org.json.JSONObject

data class AllowedContactsParseResult(
    val contacts: List<AllowedContact>,
    val migratedFromLegacy: Boolean
)

/**
 * Pure helper for normalizing, matching, displaying, and JSON-serializing the
 * "Balas hanya ke daftar" allowlist.
 *
 * Matching rules:
 * - Only `identifier` is matched (NEVER `alias`).
 * - Exact normalized equality (no substring/contains matching).
 * - Case-insensitive and collapses repeated whitespace.
 * - Normalizes Indonesian phone formats (08xx, 628xx, +628xx) ignoring spaces/hyphens.
 */
object AllowedContactHelper {

    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val PHONE_ALLOWED_CHARS_REGEX = Regex("^[+]?[\\d\\s\\-().]+$")
    private val PHONE_STRIP_REGEX = Regex("[\\s\\-().+]")

    fun normalizeIdentifier(raw: String): String {
        val collapsed = raw.trim().replace(MULTI_SPACE_REGEX, " ")
        if (collapsed.isEmpty()) return ""

        if (PHONE_ALLOWED_CHARS_REGEX.matches(collapsed)) {
            val digits = collapsed.replace(PHONE_STRIP_REGEX, "")
            if (digits.length >= 7) {
                return normalizePhoneDigits(digits)
            }
        }
        return collapsed.lowercase()
    }

    private fun normalizePhoneDigits(digits: String): String = when {
        digits.startsWith("00628") -> "628" + digits.removePrefix("00628")
        digits.startsWith("628") -> digits
        digits.startsWith("08") -> "628" + digits.removePrefix("08")
        else -> digits
    }

    fun isAllowed(senderName: String, allowedContacts: List<AllowedContact>): Boolean {
        if (allowedContacts.isEmpty()) return false
        val normalizedSender = normalizeIdentifier(senderName)
        if (normalizedSender.isEmpty()) return false
        return allowedContacts.any { entry ->
            val normalizedEntry = normalizeIdentifier(entry.identifier)
            normalizedEntry.isNotEmpty() && normalizedEntry == normalizedSender
        }
    }

    fun findMatch(identifier: String, allowedContacts: List<AllowedContact>): AllowedContact? {
        val normalizedTarget = normalizeIdentifier(identifier)
        if (normalizedTarget.isEmpty()) return null
        return allowedContacts.firstOrNull { entry ->
            val normalizedEntry = normalizeIdentifier(entry.identifier)
            normalizedEntry.isNotEmpty() && normalizedEntry == normalizedTarget
        }
    }

    fun isInList(identifier: String, allowedContacts: List<AllowedContact>): Boolean =
        findMatch(identifier, allowedContacts) != null

    /**
     * Returns the display alias when configured and non-blank, otherwise the raw identifier.
     * Display-only: never persisted to DB, used as senderKey, or sent to AI.
     */
    fun displayNameFor(identifier: String, allowedContacts: List<AllowedContact>): String {
        val match = findMatch(identifier, allowedContacts)
        return match?.alias?.trim()?.takeIf { it.isNotEmpty() } ?: identifier
    }

    fun toJson(contacts: List<AllowedContact>): String {
        val array = JSONArray()
        contacts.forEach { contact ->
            val id = contact.identifier.trim()
            if (id.isNotEmpty()) {
                val obj = JSONObject()
                    .put("identifier", id)
                    .put("alias", contact.alias.trim())
                array.put(obj)
            }
        }
        return array.toString()
    }

    fun parseAndMigrate(raw: String?): AllowedContactsParseResult {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return AllowedContactsParseResult(contacts = emptyList(), migratedFromLegacy = false)
        }

        if (trimmed.startsWith("[")) {
            val parsed = runCatching { parseJsonArray(trimmed) }.getOrNull()
            if (parsed != null) {
                return AllowedContactsParseResult(contacts = parsed, migratedFromLegacy = false)
            }
        }

        // Legacy comma-separated migration -> alias empty
        val migrated = deduplicate(
            trimmed.split(",", "\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { AllowedContact(identifier = it, alias = "") }
        )
        return AllowedContactsParseResult(contacts = migrated, migratedFromLegacy = true)
    }

    private fun parseJsonArray(json: String): List<AllowedContact> {
        val array = JSONArray(json)
        val result = mutableListOf<AllowedContact>()
        for (i in 0 until array.length()) {
            when (val item = array.opt(i)) {
                is JSONObject -> {
                    val identifier = item.optString("identifier", "").trim()
                    val alias = item.optString("alias", "").trim()
                    if (identifier.isNotEmpty()) {
                        result.add(AllowedContact(identifier = identifier, alias = alias))
                    }
                }
                is String -> {
                    val identifier = item.trim()
                    if (identifier.isNotEmpty()) {
                        result.add(AllowedContact(identifier = identifier, alias = ""))
                    }
                }
            }
        }
        return deduplicate(result)
    }

    private fun deduplicate(contacts: List<AllowedContact>): List<AllowedContact> {
        val seen = HashSet<String>()
        val result = mutableListOf<AllowedContact>()
        for (contact in contacts) {
            val cleanId = contact.identifier.trim()
            val key = normalizeIdentifier(cleanId)
            if (key.isNotEmpty() && seen.add(key)) {
                result.add(AllowedContact(identifier = cleanId, alias = contact.alias.trim()))
            }
        }
        return result
    }
}

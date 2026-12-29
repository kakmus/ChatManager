package com.example.data

import com.example.model.AllowedContact
import com.example.model.ContactReplyRule
import com.example.model.CustomerStatus
import com.example.model.DraftSalutation
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class AllowedContactsParseResult(
    val contacts: List<AllowedContact>,
    val migratedFromLegacy: Boolean
)

enum class MatchSource {
    PHONE,
    NOTIFICATION_NAME
}

sealed class ContactMatchResult {
    data object None : ContactMatchResult()
    data class Single(
        val contact: AllowedContact,
        val matchedBy: MatchSource
    ) : ContactMatchResult()
    data class Ambiguous(
        val contacts: List<AllowedContact>
    ) : ContactMatchResult()
}

data class ContactBackupParseResult(
    val contacts: List<AllowedContact>,
    val skippedCount: Int
)

data class ContactMergeResult(
    val merged: List<AllowedContact>,
    val addedCount: Int,
    val updatedCount: Int
)

/**
 * Single helper for normalizing, matching, displaying, migrating, searching,
 * and JSON backup/restore of "Kontak BalasAI" (unified with the legacy
 * "Balas hanya ke daftar" allowlist so there is never a duplicate contact list).
 *
 * Matching rules:
 * 1. Phone number first (exact normalized digits, Indonesian 08xx/628xx/+628xx).
 * 2. Exact WA notification name (case-insensitive, collapsed whitespace).
 * 3. NEVER matches display name / alias, label, or notes.
 * 4. If multiple contacts share the same matched name/number, returns Ambiguous
 *    so callers never auto-send to the wrong person.
 */
object AllowedContactHelper {

    const val BACKUP_SCHEMA_VERSION = 1

    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val PHONE_ALLOWED_CHARS_REGEX = Regex("^[+]?[\\d\\s\\-().]+$")
    private val PHONE_STRIP_REGEX = Regex("[\\s\\-().+]")

    fun generateContactId(): String = UUID.randomUUID().toString()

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

    fun normalizePhoneOnly(raw: String?): String {
        val collapsed = raw?.trim()?.removePrefix("tel:")?.removePrefix("TEL:")
            ?.replace(MULTI_SPACE_REGEX, " ")
            .orEmpty()
        if (collapsed.isEmpty() || !PHONE_ALLOWED_CHARS_REGEX.matches(collapsed)) return ""
        val digits = collapsed.replace(PHONE_STRIP_REGEX, "")
        if (digits.length < 7) return ""
        return normalizePhoneDigits(digits)
    }

    fun normalizeNameOnly(raw: String?): String =
        raw?.trim()?.replace(MULTI_SPACE_REGEX, " ")?.lowercase().orEmpty()

    private fun normalizePhoneDigits(digits: String): String = when {
        digits.startsWith("00628") -> "628" + digits.removePrefix("00628")
        digits.startsWith("00") -> digits.removePrefix("00")
        digits.startsWith("628") -> digits
        digits.startsWith("08") -> "628" + digits.removePrefix("08")
        else -> digits
    }

    /**
     * Matches an incoming notification sender by phone number first, then by exact
     * WA notification name. Returns [ContactMatchResult.Ambiguous] if more than one
     * contact matches.
     */
    fun matchIncoming(
        senderName: String,
        phoneNumber: String?,
        contacts: List<AllowedContact>
    ): ContactMatchResult {
        if (contacts.isEmpty()) return ContactMatchResult.None

        val candidatePhones = buildSet {
            normalizePhoneOnly(phoneNumber).takeIf { it.isNotEmpty() }?.let(::add)
            normalizePhoneOnly(senderName).takeIf { it.isNotEmpty() }?.let(::add)
        }
        if (candidatePhones.isNotEmpty()) {
            val phoneMatches = contacts.filter { entry ->
                val entryPhone = normalizePhoneOnly(entry.effectiveWaNumber)
                entryPhone.isNotEmpty() && entryPhone in candidatePhones
            }
            when {
                phoneMatches.size == 1 ->
                    return ContactMatchResult.Single(phoneMatches.first(), MatchSource.PHONE)
                phoneMatches.size > 1 ->
                    return ContactMatchResult.Ambiguous(phoneMatches)
            }
        }

        val normalizedSenderName = normalizeNameOnly(senderName)
        if (normalizedSenderName.isNotEmpty()) {
            val nameMatches = contacts.filter { entry ->
                val entryName = normalizeNameOnly(entry.effectiveWaNotificationName)
                entryName.isNotEmpty() && entryName == normalizedSenderName
            }
            when {
                nameMatches.size == 1 ->
                    return ContactMatchResult.Single(nameMatches.first(), MatchSource.NOTIFICATION_NAME)
                nameMatches.size > 1 ->
                    return ContactMatchResult.Ambiguous(nameMatches)
            }
        }

        return ContactMatchResult.None
    }

    fun isAllowed(
        senderName: String,
        allowedContacts: List<AllowedContact>,
        phoneNumber: String? = null
    ): Boolean {
        return when (val result = matchIncoming(senderName, phoneNumber, allowedContacts)) {
            is ContactMatchResult.Single -> result.contact.inAllowlist
            is ContactMatchResult.Ambiguous -> result.contacts.any { it.inAllowlist }
            ContactMatchResult.None -> false
        }
    }

    fun findMatch(
        identifier: String,
        allowedContacts: List<AllowedContact>,
        phoneNumber: String? = null
    ): AllowedContact? {
        return when (val result = matchIncoming(identifier, phoneNumber, allowedContacts)) {
            is ContactMatchResult.Single -> result.contact
            is ContactMatchResult.Ambiguous, ContactMatchResult.None -> null
        }
    }

    fun findById(id: String, contacts: List<AllowedContact>): AllowedContact? {
        if (id.isBlank()) return null
        return contacts.firstOrNull { it.id == id }
    }

    fun isInList(
        identifier: String,
        allowedContacts: List<AllowedContact>,
        phoneNumber: String? = null
    ): Boolean = matchIncoming(identifier, phoneNumber, allowedContacts) != ContactMatchResult.None

    /**
     * Returns the display name/alias when matched unambiguously, otherwise the raw identifier.
     * Display-only: never persisted as senderKey or used as a matching key.
     */
    fun displayNameFor(
        identifier: String,
        allowedContacts: List<AllowedContact>,
        phoneNumber: String? = null
    ): String {
        val match = findMatch(identifier, allowedContacts, phoneNumber)
        return match?.displayName?.takeIf { it.isNotEmpty() } ?: identifier
    }

    fun searchContacts(
        contacts: List<AllowedContact>,
        query: String
    ): List<AllowedContact> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return contacts
        val phoneQ = normalizePhoneOnly(query)
        return contacts.filter { c ->
            c.displayName.lowercase().contains(q) ||
                c.effectiveWaNotificationName.lowercase().contains(q) ||
                c.effectiveWaNumber.lowercase().contains(q) ||
                c.label.lowercase().contains(q) ||
                c.notes.lowercase().contains(q) ||
                c.replyRule.label.lowercase().contains(q) ||
                c.customerStatus.label.lowercase().contains(q) ||
                (phoneQ.isNotEmpty() && normalizePhoneOnly(c.effectiveWaNumber).contains(phoneQ))
        }
    }

    /**
     * Normalizes a contact created or updated from UI so legacy `identifier`/`alias`
     * stay synchronized with the richer Kontak BalasAI fields.
     */
    fun buildNormalizedContact(
        name: String,
        waNumber: String,
        waNotificationName: String,
        salutation: DraftSalutation? = null,
        label: String = "",
        notes: String = "",
        replyRule: ContactReplyRule = ContactReplyRule.FOLLOW_MODE,
        customerStatus: CustomerStatus = CustomerStatus.TANYA,
        lastSyncedTicketSignature: String = "",
        inAllowlist: Boolean = true,
        existingId: String = "",
        updatedAt: Long = System.currentTimeMillis()
    ): AllowedContact {
        val cleanName = name.trim()
        val cleanPhone = waNumber.trim()
        val cleanWaName = waNotificationName.trim()
        val primaryId = cleanWaName.ifBlank { cleanPhone }
        val resolvedId = existingId.trim().ifBlank { generateContactId() }
        return AllowedContact(
            identifier = primaryId,
            alias = cleanName,
            id = resolvedId,
            waNumber = cleanPhone,
            waNotificationName = cleanWaName,
            salutation = salutation,
            label = label.trim(),
            notes = notes.trim(),
            replyRule = replyRule,
            customerStatus = customerStatus,
            lastSyncedTicketSignature = lastSyncedTicketSignature.trim(),
            inAllowlist = inAllowlist,
            updatedAt = updatedAt
        )
    }

    fun toJson(contacts: List<AllowedContact>): String {
        val array = JSONArray()
        contacts.forEach { contact ->
            val obj = contactToJsonObject(contact) ?: return@forEach
            array.put(obj)
        }
        return array.toString()
    }

    fun exportBackupJson(
        contacts: List<AllowedContact>,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val array = JSONArray()
        contacts.forEach { contact ->
            contactToJsonObject(contact)?.let(array::put)
        }
        return JSONObject()
            .put("type", "balasai_contacts_backup")
            .put("schemaVersion", BACKUP_SCHEMA_VERSION)
            .put("exportedAt", exportedAtMs)
            .put("count", array.length())
            .put("contacts", array)
            .toString(2)
    }

    fun parseBackupJson(raw: String): Result<ContactBackupParseResult> = runCatching {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "File cadangan kosong." }

        val array = when {
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                val contactsArr = root.optJSONArray("contacts")
                    ?: throw IllegalArgumentException("Format file cadangan kontak tidak valid (field 'contacts' tidak ditemukan).")
                contactsArr
            }
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> throw IllegalArgumentException("Format file cadangan harus berupa JSON.")
        }

        val parsed = mutableListOf<AllowedContact>()
        var skipped = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i)
            val contact = if (obj != null) parseJsonObject(obj, assignIdIfMissing = false) else null
            if (contact != null) {
                parsed.add(contact)
            } else {
                skipped++
            }
        }
        ContactBackupParseResult(contacts = parsed, skippedCount = skipped)
    }

    fun mergeImportedContacts(
        existing: List<AllowedContact>,
        imported: List<AllowedContact>
    ): ContactMergeResult {
        val result = existing.toMutableList()
        var added = 0
        var updated = 0

        for (raw in imported) {
            val cleanPhone = normalizePhoneOnly(raw.effectiveWaNumber)
            val matchIndex = when {
                raw.id.isNotBlank() -> result.indexOfFirst { it.id == raw.id }
                else -> -1
            }.takeIf { it >= 0 } ?: if (cleanPhone.isNotEmpty()) {
                result.indexOfFirst { normalizePhoneOnly(it.effectiveWaNumber) == cleanPhone }
            } else {
                val normWaName = normalizeNameOnly(raw.effectiveWaNotificationName)
                if (normWaName.isNotEmpty() && raw.alias.isNotBlank()) {
                    result.indexOfFirst {
                        normalizeNameOnly(it.effectiveWaNotificationName) == normWaName &&
                            it.displayName.equals(raw.displayName, ignoreCase = true)
                    }
                } else {
                    -1
                }
            }

            if (matchIndex >= 0) {
                val prev = result[matchIndex]
                val keptId = prev.id.ifBlank { raw.id.ifBlank { generateContactId() } }
                result[matchIndex] = raw.copy(
                    id = keptId,
                    identifier = raw.effectiveWaNotificationName.ifBlank { raw.effectiveWaNumber },
                    updatedAt = System.currentTimeMillis()
                )
                updated++
            } else {
                val freshId = raw.id.ifBlank { generateContactId() }
                result.add(
                    raw.copy(
                        id = freshId,
                        identifier = raw.effectiveWaNotificationName.ifBlank { raw.effectiveWaNumber },
                        updatedAt = if (raw.updatedAt > 0L) raw.updatedAt else System.currentTimeMillis()
                    )
                )
                added++
            }
        }
        return ContactMergeResult(merged = result, addedCount = added, updatedCount = updated)
    }

    fun parseAndMigrate(raw: String?): AllowedContactsParseResult {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return AllowedContactsParseResult(contacts = emptyList(), migratedFromLegacy = false)
        }

        if (trimmed.startsWith("[")) {
            val parsed = runCatching { parseJsonArrayWithMigrationFlag(trimmed) }.getOrNull()
            if (parsed != null) {
                return parsed
            }
        }

        // Legacy comma-separated migration -> alias empty, inAllowlist true
        val migrated = deduplicateLegacy(
            trimmed.split(",", "\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { rawId ->
                    AllowedContact(
                        identifier = rawId,
                        alias = "",
                        inAllowlist = true
                    )
                }
        )
        return AllowedContactsParseResult(contacts = migrated, migratedFromLegacy = true)
    }

    private fun contactToJsonObject(contact: AllowedContact): JSONObject? {
        val rawWaNum = contact.waNumber.trim()
        val rawWaName = contact.waNotificationName.trim()
        val primaryId = contact.identifier.trim().ifBlank { rawWaName.ifBlank { rawWaNum } }
        if (primaryId.isEmpty() && rawWaNum.isEmpty() && rawWaName.isEmpty()) return null

        val obj = JSONObject()
            .put("identifier", primaryId)
            .put("alias", contact.alias.trim())
        if (contact.id.isNotBlank()) obj.put("id", contact.id.trim())
        obj.put("waNumber", rawWaNum)
        obj.put("waNotificationName", rawWaName)
        obj.put("salutation", contact.salutation?.id.orEmpty())
        obj.put("label", contact.label.trim())
        obj.put("notes", contact.notes.trim())
        obj.put("replyRule", contact.replyRule.id)
        obj.put("customerStatus", contact.customerStatus.id)
        if (contact.lastSyncedTicketSignature.isNotBlank()) {
            obj.put("lastSyncedTicketSignature", contact.lastSyncedTicketSignature.trim())
        }
        obj.put("inAllowlist", contact.inAllowlist)
        if (contact.updatedAt > 0L) obj.put("updatedAt", contact.updatedAt)
        return obj
    }

    private fun parseJsonArrayWithMigrationFlag(json: String): AllowedContactsParseResult {
        val array = JSONArray(json)
        val result = mutableListOf<AllowedContact>()
        var hasLegacyEntry = false
        for (i in 0 until array.length()) {
            when (val item = array.opt(i)) {
                is JSONObject -> {
                    val hasNewSchema = item.has("waNumber") ||
                        item.has("waNotificationName") ||
                        item.has("replyRule") ||
                        item.has("customerStatus")
                    if (!hasNewSchema) hasLegacyEntry = true
                    parseJsonObject(item, assignIdIfMissing = false)?.let(result::add)
                }
                is String -> {
                    val identifier = item.trim()
                    if (identifier.isNotEmpty()) {
                        hasLegacyEntry = true
                        result.add(
                            AllowedContact(
                                identifier = identifier,
                                alias = "",
                                inAllowlist = true
                            )
                        )
                    }
                }
            }
        }
        val finalList = if (hasLegacyEntry) {
            deduplicateLegacy(result)
        } else {
            deduplicateById(result)
        }
        return AllowedContactsParseResult(contacts = finalList, migratedFromLegacy = hasLegacyEntry)
    }

    private fun parseJsonObject(item: JSONObject, assignIdIfMissing: Boolean): AllowedContact? {
        val rawIdentifier = item.optString("identifier", "").trim()
        val alias = item.optString("alias", "").trim()
        val rawWaNumber = item.optString("waNumber", "").trim()
        val rawWaName = item.optString("waNotificationName", "").trim()

        val identifier = rawIdentifier.ifBlank { rawWaName.ifBlank { rawWaNumber } }
        if (identifier.isEmpty() && rawWaNumber.isEmpty() && rawWaName.isEmpty()) return null

        val rawId = item.optString("id", "").trim()
        val resolvedId = if (rawId.isNotEmpty()) rawId else if (assignIdIfMissing) generateContactId() else ""
        val salutationRaw = item.optString("salutation", "").trim()
        val salutation = if (salutationRaw.isNotEmpty()) {
            DraftSalutation.entries.firstOrNull {
                it.id.equals(salutationRaw, ignoreCase = true) ||
                    it.label.equals(salutationRaw, ignoreCase = true)
            }
        } else {
            null
        }
        val label = item.optString("label", "").trim()
        val notes = item.optString("notes", "").trim()
        val replyRule = ContactReplyRule.fromId(item.optString("replyRule", ContactReplyRule.FOLLOW_MODE.id))
        val customerStatus = CustomerStatus.fromId(item.optString("customerStatus", CustomerStatus.TANYA.id))
        val lastSyncedTicketSignature = item.optString("lastSyncedTicketSignature", "").trim()
        val inAllowlist = if (item.has("inAllowlist")) item.optBoolean("inAllowlist", true) else true
        val updatedAt = item.optLong("updatedAt", 0L)

        return AllowedContact(
            identifier = identifier,
            alias = alias,
            id = resolvedId,
            waNumber = rawWaNumber,
            waNotificationName = rawWaName,
            salutation = salutation,
            label = label,
            notes = notes,
            replyRule = replyRule,
            customerStatus = customerStatus,
            lastSyncedTicketSignature = lastSyncedTicketSignature,
            inAllowlist = inAllowlist,
            updatedAt = updatedAt
        )
    }

    private fun deduplicateLegacy(contacts: List<AllowedContact>): List<AllowedContact> {
        val seen = HashSet<String>()
        val result = mutableListOf<AllowedContact>()
        for (contact in contacts) {
            val cleanId = contact.identifier.trim().ifBlank {
                contact.effectiveWaNotificationName.ifBlank { contact.effectiveWaNumber }
            }
            val key = normalizeIdentifier(cleanId)
            if (key.isNotEmpty() && seen.add(key)) {
                result.add(contact.copy(identifier = cleanId, alias = contact.alias.trim()))
            }
        }
        return result
    }

    private fun deduplicateById(contacts: List<AllowedContact>): List<AllowedContact> {
        val seenIds = HashSet<String>()
        val result = mutableListOf<AllowedContact>()
        for (contact in contacts) {
            val cid = contact.id.trim()
            if (cid.isNotEmpty()) {
                if (seenIds.add(cid)) {
                    result.add(contact)
                }
            } else {
                result.add(contact)
            }
        }
        return result
    }
}

package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AllowedContactHelper
import com.example.data.AppPreferencesRepository
import com.example.data.ContactMatchResult
import com.example.data.MatchSource
import com.example.data.SecureKeyStore
import com.example.model.AiProvider
import com.example.model.AllowedContact
import com.example.model.AppSettings
import com.example.model.ContactReplyRule
import com.example.model.DraftGreeting
import com.example.model.DraftSalutation
import com.example.service.FilterDecision
import com.example.service.IncomingMessageCandidate
import com.example.service.ManualReplyHelper
import com.example.service.MessageFilterEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BalasAiContactsTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(SecureKeyStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun legacyMigration_preservesAllowlistFlagAndMatchingBehavior() {
        val prefs = context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE)
        prefs.edit().putString(
            "allowed_contacts",
            """[{"identifier":"Andi Wijaya","alias":"VIP Andi"},{"identifier":"0812-3456-7890","alias":""}]"""
        ).commit()

        val repo = AppPreferencesRepository(context, SecureKeyStore(context), fallbackApiKeyProvider = { "" })
        val migrated = repo.settings.value.allowedContacts
        assertEquals(2, migrated.size)
        assertTrue(migrated.all { it.inAllowlist })
        assertTrue(migrated.all { it.replyRule == ContactReplyRule.FOLLOW_MODE })
        assertTrue(AllowedContactHelper.isAllowed("andi  wijaya", migrated))
        assertTrue(AllowedContactHelper.isAllowed("+62 812 3456 7890", migrated))
        assertEquals("VIP Andi", AllowedContactHelper.displayNameFor("Andi Wijaya", migrated))
        assertFalse(AllowedContactHelper.isAllowed("VIP Andi", migrated))
    }

    @Test
    fun matchIncoming_phoneFirstBeatsAmbiguousOrChangedNotificationName() {
        val c1 = AllowedContactHelper.buildNormalizedContact(
            name = "Budi Jakarta",
            waNumber = "0812-1111-2222",
            waNotificationName = "Budi",
            label = "VIP",
            notes = "Langganan servis LCD",
            replyRule = ContactReplyRule.FOLLOW_MODE,
            existingId = "id-1"
        )
        val c2 = AllowedContactHelper.buildNormalizedContact(
            name = "Budi Bandung",
            waNumber = "0813-3333-4444",
            waNotificationName = "Budi",
            label = "Supplier",
            notes = "Jangan balas promo",
            replyRule = ContactReplyRule.NEVER_REPLY,
            existingId = "id-2"
        )
        val contacts = listOf(c1, c2)

        // Matching by phone disambiguates even when notification name is shared
        val phoneMatch = AllowedContactHelper.matchIncoming(
            senderName = "Budi",
            phoneNumber = "+62 812 1111 2222",
            contacts = contacts
        )
        assertTrue(phoneMatch is ContactMatchResult.Single)
        assertEquals("id-1", (phoneMatch as ContactMatchResult.Single).contact.id)
        assertEquals(MatchSource.PHONE, phoneMatch.matchedBy)

        // Phone wins even if WA notification name changed completely
        val renamedPhoneMatch = AllowedContactHelper.matchIncoming(
            senderName = "Budi New Name",
            phoneNumber = "6281333334444",
            contacts = contacts
        )
        assertTrue(renamedPhoneMatch is ContactMatchResult.Single)
        assertEquals("id-2", (renamedPhoneMatch as ContactMatchResult.Single).contact.id)
        assertEquals(MatchSource.PHONE, renamedPhoneMatch.matchedBy)

        // Without phone, duplicate WA notification name returns Ambiguous and hides alias
        val ambiguous = AllowedContactHelper.matchIncoming(
            senderName = "  budi ",
            phoneNumber = null,
            contacts = contacts
        )
        assertTrue(ambiguous is ContactMatchResult.Ambiguous)
        assertEquals(2, (ambiguous as ContactMatchResult.Ambiguous).contacts.size)
        assertNull(AllowedContactHelper.findMatch("Budi", contacts))
        assertEquals("Budi", AllowedContactHelper.displayNameFor("Budi", contacts))

        // Must never match alias, label, or notes
        assertEquals(ContactMatchResult.None, AllowedContactHelper.matchIncoming("Budi Jakarta", null, contacts))
        assertEquals(ContactMatchResult.None, AllowedContactHelper.matchIncoming("VIP", null, contacts))
        assertEquals(ContactMatchResult.None, AllowedContactHelper.matchIncoming("Langganan servis LCD", null, contacts))
    }

    @Test
    fun messageFilter_blocksNeverReplyByPhoneOrNotificationName() {
        val engine = MessageFilterEngine(clock = { 1_000_000L })
        val blockedContact = AllowedContactHelper.buildNormalizedContact(
            name = "Supplier Rahasia",
            waNumber = "0819-0000-1111",
            waNotificationName = "Toko Sparepart",
            replyRule = ContactReplyRule.NEVER_REPLY,
            existingId = "blocked-1"
        )
        val settings = AppSettings(
            isEnabled = true,
            apiKey = "AIza" + "demo12345678901234567890",
            detectedProvider = AiProvider.GOOGLE_GEMINI,
            selectedModel = "gemini-2.5-flash",
            onlyAllowedEnabled = false,
            allowedContacts = listOf(blockedContact)
        )

        val byName = engine.evaluate(
            IncomingMessageCandidate(
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                senderName = "toko  sparepart",
                messageText = "Stok ready",
                isGroupConversation = false,
                isSummaryNotification = false
            ),
            settings
        )
        assertTrue(byName is FilterDecision.Skip)
        assertEquals("CONTACT_NEVER_REPLY", (byName as FilterDecision.Skip).code)

        val byPhone = engine.evaluate(
            IncomingMessageCandidate(
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                senderName = "Nama Baru",
                messageText = "Info harga",
                isGroupConversation = false,
                isSummaryNotification = false,
                phoneNumber = "+6281900001111"
            ),
            settings
        )
        assertTrue(byPhone is FilterDecision.Skip)
        assertEquals("CONTACT_NEVER_REPLY", (byPhone as FilterDecision.Skip).code)
    }

    @Test
    fun repository_allowsDuplicateNotificationNamesRejectsDuplicatePhonesAndBackupRoundTrips() {
        val repo = AppPreferencesRepository(context, SecureKeyStore(context), fallbackApiKeyProvider = { "" })
        val first = AllowedContactHelper.buildNormalizedContact(
            name = "Andi Satu",
            waNumber = "0812-0000-0001",
            waNotificationName = "Andi",
            salutation = DraftSalutation.BAPAK,
            label = "VIP",
            notes = "Catatan rahasia internal 1",
            replyRule = ContactReplyRule.ALWAYS_DRAFT,
            inAllowlist = true,
            existingId = "c-1"
        )
        val sameNotifDifferentPhone = AllowedContactHelper.buildNormalizedContact(
            name = "Andi Dua",
            waNumber = "0812-0000-0002",
            waNotificationName = "Andi",
            salutation = DraftSalutation.MAS,
            label = "Reguler",
            notes = "Catatan rahasia internal 2",
            replyRule = ContactReplyRule.NEVER_REPLY,
            inAllowlist = false,
            existingId = "c-2"
        )
        val duplicatePhone = AllowedContactHelper.buildNormalizedContact(
            name = "Andi Duplikat HP",
            waNumber = "+62 812 0000 0001",
            waNotificationName = "Andi Lain",
            existingId = "c-3"
        )

        assertTrue(repo.saveContact(first).isSuccess)
        assertTrue(repo.saveContact(sameNotifDifferentPhone).isSuccess)
        assertTrue(repo.saveContact(duplicatePhone).isFailure)
        assertEquals(2, repo.settings.value.allowedContacts.size)

        // Search across fields
        assertEquals(1, AllowedContactHelper.searchContacts(repo.settings.value.allowedContacts, "rahasia internal 1").size)
        assertEquals(1, AllowedContactHelper.searchContacts(repo.settings.value.allowedContacts, "081200000002").size)
        assertEquals(1, AllowedContactHelper.searchContacts(repo.settings.value.allowedContacts, "VIP").size)
        assertEquals(2, AllowedContactHelper.searchContacts(repo.settings.value.allowedContacts, "andi").size)

        // Export & import merge preserves existing contacts and all fields
        val backupJson = repo.exportContactsBackupJson()
        val parsed = AllowedContactHelper.parseBackupJson(backupJson).getOrThrow()
        assertEquals(2, parsed.contacts.size)
        assertEquals(0, parsed.skippedCount)

        val existingOther = AllowedContactHelper.buildNormalizedContact(
            name = "Citra Lama",
            waNumber = "0857-9999-8888",
            waNotificationName = "Citra",
            notes = "Tetap ada setelah impor",
            existingId = "c-existing"
        )
        val mergeResult = AllowedContactHelper.mergeImportedContacts(
            existing = listOf(existingOther, first.copy(notes = "Lama")),
            imported = parsed.contacts
        )
        assertEquals(1, mergeResult.addedCount)
        assertEquals(1, mergeResult.updatedCount)
        assertEquals(3, mergeResult.merged.size)

        val restoredFirst = mergeResult.merged.first { it.id == "c-1" }
        assertEquals("Catatan rahasia internal 1", restoredFirst.notes)
        assertEquals(DraftSalutation.BAPAK, restoredFirst.salutation)
        assertEquals("VIP", restoredFirst.label)
        assertEquals(ContactReplyRule.ALWAYS_DRAFT, restoredFirst.replyRule)
        assertTrue(restoredFirst.inAllowlist)

        val restoredSecond = mergeResult.merged.first { it.id == "c-2" }
        assertEquals(ContactReplyRule.NEVER_REPLY, restoredSecond.replyRule)
        assertFalse(restoredSecond.inAllowlist)
    }

    @Test
    fun polishPrompts_neverReceiveLocalNotesOrLabel() {
        val secretNote = "RAHASIA_UTANG_500RB_JANGAN_KIRIM"
        val prompt = ManualReplyHelper.composePolishDraftPrompt(
            ruleTemplate = com.example.model.PolishDraftDefaults.DEFAULT_RULE,
            greeting = DraftGreeting.HALO,
            salutation = DraftSalutation.KAK,
            customAlias = "Andi"
        )
        val userMsg = ManualReplyHelper.buildPolishUserMessage(
            adminNote = "siap diambil besok",
            recentMessages = emptyList()
        )
        assertFalse(prompt.contains(secretNote))
        assertFalse(userMsg.contains(secretNote))
    }
}

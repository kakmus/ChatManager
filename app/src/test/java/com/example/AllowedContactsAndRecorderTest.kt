package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AllowedContactHelper
import com.example.data.AppPreferencesRepository
import com.example.data.SecureKeyStore
import com.example.model.AiProvider
import com.example.model.AllowedContact
import com.example.model.AppSettings
import com.example.service.FilterDecision
import com.example.service.IncomingDebugRecord
import com.example.service.IncomingMessageCandidate
import com.example.service.IncomingMessageRecorder
import com.example.service.MessageFilterEngine
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AllowedContactsAndRecorderTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(SecureKeyStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        File(context.filesDir, IncomingMessageRecorder.LOG_DIR_NAME).deleteRecursively()
        File(context.cacheDir, IncomingMessageRecorder.EXPORT_DIR_NAME).deleteRecursively()
    }

    @Test
    fun allowlistMatcher_exactIdentifierOnlyAndPhoneNormalization() {
        val list = listOf(
            AllowedContact(identifier = "Budi Santoso", alias = "Pelanggan VIP"),
            AllowedContact(identifier = "0812-3456-7890", alias = "Toko A")
        )

        // Exact case-insensitive + collapsed spaces
        assertTrue(AllowedContactHelper.isAllowed("budi   santoso", list))
        // Must NOT match substring
        assertFalse(AllowedContactHelper.isAllowed("Budi", list))
        assertFalse(AllowedContactHelper.isAllowed("Budi Santoso Jr", list))
        // Must NOT match alias
        assertFalse(AllowedContactHelper.isAllowed("Pelanggan VIP", list))
        assertFalse(AllowedContactHelper.isAllowed("Toko A", list))

        // Phone normalization across 08xx, 628xx, +628xx with spaces/hyphens
        assertTrue(AllowedContactHelper.isAllowed("081234567890", list))
        assertTrue(AllowedContactHelper.isAllowed("62812 3456 7890", list))
        assertTrue(AllowedContactHelper.isAllowed("+62 812-3456-7890", list))
        assertTrue(AllowedContactHelper.isAllowed("+6281234567890", list))
        assertFalse(AllowedContactHelper.isAllowed("081234567891", list))

        // Alias display fallback
        assertEquals("Pelanggan VIP", AllowedContactHelper.displayNameFor("budi santoso", list))
        assertEquals("Toko A", AllowedContactHelper.displayNameFor("+6281234567890", list))
        assertEquals("Unknown", AllowedContactHelper.displayNameFor("Unknown", list))
    }

    @Test
    fun allowlistFilter_precedenceEmptyListAndNotAllowedCode() {
        val engine = MessageFilterEngine(clock = { 1_000_000L })
        val baseSettings = AppSettings(
            isEnabled = true,
            apiKey = "AIza" + "demo12345678901234567890",
            detectedProvider = AiProvider.GOOGLE_GEMINI,
            selectedModel = "gemini-2.5-flash",
            ignoreGroups = true,
            excludedContacts = "Bos, Budi",
            onlyAllowedEnabled = true,
            allowedContacts = emptyList()
        )

        fun candidate(sender: String, isGroup: Boolean = false) = IncomingMessageCandidate(
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = sender,
            messageText = "Halo",
            isGroupConversation = isGroup,
            isSummaryNotification = false
        )

        // Empty list = reply to nobody
        val emptyResult = engine.evaluate(candidate("Andi"), baseSettings)
        assertTrue(emptyResult is FilterDecision.Skip)
        assertEquals("NOT_ALLOWED", (emptyResult as FilterDecision.Skip).code)

        val settingsWithList = baseSettings.copy(
            allowedContacts = listOf(
                AllowedContact("Andi", "VIP"),
                AllowedContact("Budi Santoso", "Budi VIP"),
                AllowedContact("+62812-3456-7890", "Supplier")
            )
        )

        // Not in list or using alias -> NOT_ALLOWED
        assertEquals("NOT_ALLOWED", (engine.evaluate(candidate("Citra"), settingsWithList) as FilterDecision.Skip).code)
        assertEquals("NOT_ALLOWED", (engine.evaluate(candidate("VIP"), settingsWithList) as FilterDecision.Skip).code)

        // Allowed contact succeeds
        assertEquals(FilterDecision.Allow, engine.evaluate(candidate("andi"), settingsWithList))
        assertEquals(FilterDecision.Allow, engine.evaluate(candidate("0812 3456 7890"), settingsWithList))

        // excludedContacts still wins over allowedContacts
        assertEquals("EXCLUDED", (engine.evaluate(candidate("Budi Santoso"), settingsWithList) as FilterDecision.Skip).code)

        // ignoreGroups still wins over allowedContacts
        assertEquals("GROUP", (engine.evaluate(candidate("Andi", isGroup = true), settingsWithList) as FilterDecision.Skip).code)

        // Toggle OFF -> normal behavior resumes
        val disabled = settingsWithList.copy(onlyAllowedEnabled = false)
        assertEquals(FilterDecision.Allow, engine.evaluate(candidate("Citra"), disabled))
    }

    @Test
    fun preferencesRepository_migratesLegacyCommaSeparatedAndPersistsJsonCrud() {
        val prefs = context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE)
        prefs.edit().putString("allowed_contacts", "Andi, 0812-3456-7890,  Budi ").commit()

        val ks = SecureKeyStore(context)
        val repo1 = AppPreferencesRepository(context, ks, fallbackApiKeyProvider = { "" })

        assertFalse(repo1.settings.value.onlyAllowedEnabled)
        assertFalse(repo1.settings.value.recordIncomingEnabled)
        assertEquals(
            listOf(
                AllowedContact("Andi", ""),
                AllowedContact("0812-3456-7890", ""),
                AllowedContact("Budi", "")
            ),
            repo1.settings.value.allowedContacts
        )

        // Stored value must now be migrated to JSON array
        val storedAfterMigration = prefs.getString("allowed_contacts", "").orEmpty()
        assertTrue(storedAfterMigration.startsWith("["))

        // Duplicate phone format rejected
        assertFalse(repo1.addAllowedContact("+62812 3456 7890", "Duplikat"))
        assertTrue(repo1.addAllowedContact("Citra", "Pelanggan"))
        assertTrue(repo1.updateAllowedContact("Andi", "Andi Jaya", "VIP Andi"))
        repo1.removeAllowedContact("Budi")
        repo1.setOnlyAllowedEnabled(true)
        repo1.setRecordIncomingEnabled(true)

        val repo2 = AppPreferencesRepository(context, ks, fallbackApiKeyProvider = { "" })
        assertTrue(repo2.settings.value.onlyAllowedEnabled)
        assertTrue(repo2.settings.value.recordIncomingEnabled)
        assertEquals(
            listOf(
                AllowedContact("Andi Jaya", "VIP Andi"),
                AllowedContact("0812-3456-7890", ""),
                AllowedContact("Citra", "Pelanggan")
            ),
            repo2.settings.value.allowedContacts
        )
    }

    @Test
    fun incomingRecorder_capsLinesMasksDataOnExportAndClears() = runTest {
        val recorder = IncomingMessageRecorder(context, maxRecords = 3)

        val samples = listOf(
            IncomingDebugRecord(
                timestamp = 1L,
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                sender = "Andi",
                conversationTitle = "Andi",
                message = "Nomor saya 0812-3456-7890",
                hasReplyAction = true,
                filterDecision = "ALLOW",
                filterCode = "ALLOW"
            ),
            IncomingDebugRecord(
                timestamp = 2L,
                packageName = MessageFilterEngine.PKG_WHATSAPP_BUSINESS,
                sender = "Budi",
                conversationTitle = "Grup 081399998888",
                message = "Hubungi +62 813-9999-8888",
                isGroup = true,
                filterDecision = "SKIP",
                filterCode = "GROUP"
            ),
            IncomingDebugRecord(
                timestamp = 3L,
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                sender = "Andi",
                conversationTitle = "Andi",
                message = "Pesan lanjutan",
                hasReplyAction = true,
                filterDecision = "SKIP",
                filterCode = "NOT_ALLOWED"
            ),
            IncomingDebugRecord(
                timestamp = 4L,
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                sender = "Citra",
                conversationTitle = "Citra",
                message = "Cek stok",
                hasReplyAction = false,
                filterDecision = "SKIP",
                filterCode = "EXCLUDED"
            )
        )

        samples.forEach { assertTrue(recorder.appendNow(it)) }
        assertEquals(3, recorder.recordCount.value)

        val rawLines = recorder.readRawLines()
        assertEquals(3, rawLines.size)
        // Oldest record (timestamp=1) trimmed
        assertEquals(2L, JSONObject(rawLines[0]).getLong("timestamp"))
        // Ensure no secret keys exist
        assertFalse(rawLines.any { it.contains("apiKey") || it.contains("token") })

        // Masked export maps senders consistently and hides phone numbers
        val maskedFile = recorder.exportToShareFile(maskData = true).getOrThrow()
        val maskedLines = maskedFile.readLines().filter { it.isNotBlank() }
        assertEquals(3, maskedLines.size)

        val rec0 = JSONObject(maskedLines[0])
        val rec1 = JSONObject(maskedLines[1])
        val rec2 = JSONObject(maskedLines[2])

        assertEquals("Kontak-1", rec0.getString("sender"))
        assertFalse(rec0.getString("conversationTitle").contains("081399998888"))
        assertTrue(rec0.getString("message").contains("[NOMOR]"))
        assertEquals("Kontak-2", rec1.getString("sender"))
        assertEquals("Kontak-2", rec1.getString("conversationTitle"))
        assertEquals("Kontak-3", rec2.getString("sender"))

        // Clear all deletes records and resets count
        assertTrue(recorder.clearAll())
        assertEquals(0, recorder.recordCount.value)
        assertTrue(recorder.readRawLines().isEmpty())
    }
}

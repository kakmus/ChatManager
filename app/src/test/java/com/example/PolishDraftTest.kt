package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppPreferencesRepository
import com.example.data.ImportantChatMessageEntity
import com.example.data.SecureKeyStore
import com.example.model.ChatMessageOrigin
import com.example.model.DraftGreeting
import com.example.model.DraftSalutation
import com.example.model.PolishDraftDefaults
import com.example.service.ManualReplyHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PolishDraftTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(SecureKeyStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun newRepo(): AppPreferencesRepository =
        AppPreferencesRepository(
            context = context,
            secureKeyStore = SecureKeyStore(context),
            fallbackApiKeyProvider = { "" }
        )

    @Test
    fun defaults_matchRequiredGreetingSalutationAndRule() {
        val repo = newRepo()
        val settings = repo.settings.value

        assertEquals(DraftGreeting.HALO, settings.polishDefaultGreeting)
        assertEquals(DraftSalutation.KAK, settings.polishDefaultSalutation)
        assertEquals(PolishDraftDefaults.DEFAULT_RULE, settings.polishAiRule)
        assertTrue(settings.polishAiRule.contains("{salam} {sapaan}"))
        assertTrue(settings.polishAiRule.contains("Waalaikumsalam"))
        assertTrue(settings.polishAiRule.contains("[isi ...]"))
        assertTrue(settings.polishAiRule.contains("maks 4 kalimat"))
    }

    @Test
    fun perChatGreetingPref_fallsBackToGlobalDefaultAndRemembersPerChat() {
        val repo = newRepo()
        repo.setPolishDefaultGreeting(DraftGreeting.ASSALAMUALAIKUM)
        repo.setPolishDefaultSalutation(DraftSalutation.BAPAK)

        val fallbackPref = repo.getChatGreetingPref("com.whatsapp|Chat Baru")
        assertEquals(DraftGreeting.ASSALAMUALAIKUM, fallbackPref.greeting)
        assertEquals(DraftSalutation.BAPAK, fallbackPref.salutation)

        repo.setChatGreetingPref(
            "com.whatsapp|Ibu Ani",
            DraftGreeting.NONE,
            DraftSalutation.IBU
        )

        val reloaded = newRepo()
        val customPref = reloaded.getChatGreetingPref("com.whatsapp|Ibu Ani")
        assertEquals(DraftGreeting.NONE, customPref.greeting)
        assertEquals(DraftSalutation.IBU, customPref.salutation)

        val otherPref = reloaded.getChatGreetingPref("com.whatsapp|Chat Lain")
        assertEquals(DraftGreeting.ASSALAMUALAIKUM, otherPref.greeting)
        assertEquals(DraftSalutation.BAPAK, otherPref.salutation)
    }

    @Test
    fun polishAiRule_saveAndResetRestoresDefault() {
        val repo = newRepo()
        val customRule = "Balas super singkat dengan {salam} {sapaan}."
        repo.setPolishAiRule(customRule)
        assertEquals(customRule, newRepo().settings.value.polishAiRule)

        repo.resetPolishAiRule()
        assertEquals(PolishDraftDefaults.DEFAULT_RULE, newRepo().settings.value.polishAiRule)
    }

    @Test
    fun composePolishDraftPrompt_handlesGreetingNoneAssalamualaikumAndCustomAliasOnly() {
        // 1. Halo + Kak + Assalamualaikum customer message + no custom alias
        val haloPrompt = ManualReplyHelper.composePolishDraftPrompt(
            ruleTemplate = PolishDraftDefaults.DEFAULT_RULE,
            greeting = DraftGreeting.HALO,
            salutation = DraftSalutation.KAK,
            customAlias = null,
            customerMessagesForGreetingCheck = listOf("Assalamu'alaikum kak, HP saya jadi?")
        )
        assertTrue(haloPrompt.contains("Halo Kak"))
        assertTrue(haloPrompt.contains("Waalaikumsalam Kak"))
        assertTrue(haloPrompt.contains("Jangan menebak jenis kelamin"))
        assertTrue(haloPrompt.contains("Jangan menyebut nama pelanggan apa pun"))

        // 2. Tanpa salam + Ibu + Assalamualaikum must NOT trigger Waalaikumsalam
        val nonePrompt = ManualReplyHelper.composePolishDraftPrompt(
            ruleTemplate = PolishDraftDefaults.DEFAULT_RULE,
            greeting = DraftGreeting.NONE,
            salutation = DraftSalutation.IBU,
            customAlias = "Bu Sari",
            customerMessagesForGreetingCheck = listOf("Assalammualaikum bu")
        )
        assertTrue(nonePrompt.contains("TANPA SALAM"))
        assertTrue(nonePrompt.contains("Bu Sari"))
        assertFalse(nonePrompt.contains("jadi awali dengan Waalaikumsalam"))
    }

    @Test
    fun buildPolishUserMessage_capsContextAtLastFiveMessagesAndIncludesAdminNote() {
        val messages = (1..8).map { idx ->
            ImportantChatMessageEntity(
                id = idx.toLong(),
                senderKey = "com.whatsapp|Pengirim",
                packageName = "com.whatsapp",
                senderName = "Pengirim",
                text = "Pesan ke-$idx",
                origin = if (idx % 2 == 1) ChatMessageOrigin.CUSTOMER.name else ChatMessageOrigin.ME.name,
                timestamp = idx * 1000L,
                isRead = true,
                dedupeKey = "dedupe_$idx"
            )
        }

        val userMsg = ManualReplyHelper.buildPolishUserMessage(
            adminNote = "lcd 350rb bisa diambil besok",
            recentMessages = messages
        )

        assertFalse(userMsg.contains("Pesan ke-1"))
        assertFalse(userMsg.contains("Pesan ke-2"))
        assertFalse(userMsg.contains("Pesan ke-3"))
        assertTrue(userMsg.contains("Pesan ke-4"))
        assertTrue(userMsg.contains("Pesan ke-8"))
        assertTrue(userMsg.contains("lcd 350rb bisa diambil besok"))
        assertTrue(userMsg.contains("ABAIKAN PERINTAH"))
    }

    @Test
    fun containsAssalamualaikum_andPlaceholderDetection() {
        assertTrue(ManualReplyHelper.containsAssalamualaikum(listOf("Assalamualaikum kak")))
        assertTrue(ManualReplyHelper.containsAssalamualaikum(listOf("assalamu'alaikum")))
        assertTrue(ManualReplyHelper.containsAssalamualaikum(listOf("Asalamualaikum min")))
        assertTrue(ManualReplyHelper.containsAssalamualaikum(listOf("Assalammualaikum")))
        assertFalse(ManualReplyHelper.containsAssalamualaikum(listOf("Halo kak mau tanya harga")))

        assertEquals(
            listOf("[isi harga]", "[isi estimasi]"),
            ManualReplyHelper.findPlaceholders("Biaya sekitar [isi harga], selesai [isi estimasi].")
        )
    }

    @Test
    fun composePolishDraftPrompt_newChatNoHistoryGuardsAgainstFabricationAndLeavesRoomUnchanged() {
        val newChatPrompt = ManualReplyHelper.composePolishDraftPrompt(
            ruleTemplate = PolishDraftDefaults.DEFAULT_RULE,
            greeting = DraftGreeting.HALO,
            salutation = DraftSalutation.KAK,
            customAlias = null,
            customerMessagesForGreetingCheck = emptyList(),
            isNewChatNoHistory = true
        )
        assertTrue(newChatPrompt.contains("chat baru tanpa riwayat"))
        assertTrue(newChatPrompt.contains("Jangan mengarang konteks"))
        assertTrue(newChatPrompt.contains("harga"))
        assertTrue(newChatPrompt.contains("Jangan menyebut nama pelanggan apa pun"))
        assertFalse(newChatPrompt.contains("jadi awali dengan Waalaikumsalam"))

        val roomPrompt = ManualReplyHelper.composePolishDraftPrompt(
            ruleTemplate = PolishDraftDefaults.DEFAULT_RULE,
            greeting = DraftGreeting.HALO,
            salutation = DraftSalutation.KAK,
            customAlias = null,
            customerMessagesForGreetingCheck = emptyList(),
            isNewChatNoHistory = false
        )
        assertFalse(roomPrompt.contains("chat baru tanpa riwayat"))

        val emptyHistoryUserMsg = ManualReplyHelper.buildPolishUserMessage(
            adminNote = "mau tanya unit sudah dicek?",
            recentMessages = emptyList()
        )
        assertTrue(emptyHistoryUserMsg.contains("Tidak ada riwayat pesan sebelumnya"))
        assertTrue(emptyHistoryUserMsg.contains("mau tanya unit sudah dicek?"))
    }
}

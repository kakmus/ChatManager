package com.example

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AiReplyResult
import com.example.data.AppDatabase
import com.example.data.ReplyLogEntity
import com.example.data.ReplyLogRepository
import com.example.model.AiProvider
import com.example.model.LogStatus
import com.example.service.AiEndpointConfig
import com.example.service.ManualDraftOutcome
import com.example.service.ManualReplyHelper
import com.example.service.ManualReplyStyle
import com.example.service.MessageFilterEngine
import com.example.service.ReplyActionStore
import com.example.service.ReplyFailoverExecutor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ManualReplyImportantChatTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var replyLogRepository: ReplyLogRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        replyLogRepository = ReplyLogRepository(database.replyLogDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun composeManualDraftPrompt_includesBaseContextStyleIntentAndAntiHallucinationRules() {
        val basePrompt = "ATURAN TOKO: Buka jam 09.00-21.00.\nRIWAYAT: Pelanggan menanyakan unit Poco X3."
        val intentText = "sudah jadi, bisa diambil sore"

        val prompt = ManualReplyHelper.composeManualDraftPrompt(
            baseComposedPrompt = basePrompt,
            style = ManualReplyStyle.MINTA_MAAF,
            adminIntent = intentText
        )

        assertTrue(prompt.contains(basePrompt))
        assertTrue(prompt.contains("Minta maaf"))
        assertTrue(prompt.contains(intentText))
        assertTrue(prompt.contains("JANGAN mengarang harga, stok, status servis"))
        assertTrue(prompt.contains("JANGAN menambahkan tag [ADMIN|...]"))
    }

    @Test
    fun composeManualDraftPrompt_handlesEmptyIntentSafely() {
        val prompt = ManualReplyHelper.composeManualDraftPrompt(
            baseComposedPrompt = "ATURAN UTAMA",
            style = ManualReplyStyle.SINGKAT,
            adminIntent = "   "
        )

        assertTrue(prompt.contains("Singkat"))
        assertTrue(prompt.contains("Belum diisi admin"))
        assertTrue(prompt.contains("tanpa menjanjikan hasil, harga, stok, atau status servis"))
    }

    @Test
    fun sanitizeDraft_stripsCompleteBrokenAndTruncatedAdminTags() {
        val raw1 = "\"Siap Kak, unit sudah jadi dan bisa diambil sore ini.\"\n[ADMIN|CEK_STATUS|Unit siap]"
        assertEquals(
            "Siap Kak, unit sudah jadi dan bisa diambil sore ini.",
            ManualReplyHelper.sanitizeDraft(raw1)
        )

        val raw2 = "Mohon maaf atas keterlambatannya Kak.\n[ADMIN|KOMPLAIN|Terlambat"
        assertEquals(
            "Mohon maaf atas keterlambatannya Kak.",
            ManualReplyHelper.sanitizeDraft(raw2)
        )

        val raw3 = "Baik Kak, kami proses ya. [ADM"
        assertEquals("Baik Kak, kami proses ya.", ManualReplyHelper.sanitizeDraft(raw3))
    }

    @Test
    fun extractPhoneNumberForWhatsApp_normalizesNumbersAndRejectsNamesOrTicketCodes() {
        assertEquals("6281234567890", ManualReplyHelper.extractPhoneNumberForWhatsApp("0812-3456-7890"))
        assertEquals("6281234567890", ManualReplyHelper.extractPhoneNumberForWhatsApp("+62 812 3456 7890"))
        assertEquals("6281234567890", ManualReplyHelper.extractPhoneNumberForWhatsApp("tel:+6281234567890"))
        assertEquals("6281234567890", ManualReplyHelper.extractPhoneNumberForWhatsApp("6281234567890"))

        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("Budi Santoso"))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("Budi 2024"))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("SRV-1797931190"))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("12345"))
    }

    @Test
    fun buildWhatsAppOpenIntent_usesWaMeUriWhenPhoneKnown() {
        val intent = ManualReplyHelper.buildWhatsAppOpenIntent(
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            phoneNumber = "+62 812-3456-7890",
            packageManager = context.packageManager
        )
        assertNotNull(intent)
        assertEquals(Intent.ACTION_VIEW, intent?.action)
        assertEquals("https://wa.me/6281234567890", intent?.data?.toString())
    }

    @Test
    fun replyActionStore_keepsLatestActionPerNormalizedSenderKey() {
        val store = ReplyActionStore()
        val pi = PendingIntent.getBroadcast(
            context,
            101,
            Intent("com.example.TEST_REPLY"),
            PendingIntent.FLAG_IMMUTABLE
        )
        val ri = RemoteInput.Builder("key_text_reply").setLabel("Balas").build()
        val action1 = Notification.Action.Builder(0, "Balas 1", pi).addRemoteInput(ri).build()
        val action2 = Notification.Action.Builder(0, "Balas 2", pi).addRemoteInput(ri).build()

        store.put(MessageFilterEngine.PKG_WHATSAPP, "  Budi   Santoso ", action1, "tel:+6281299988877")
        store.put(MessageFilterEngine.PKG_WHATSAPP, "budi santoso", action2, null)

        val stored = store.get(MessageFilterEngine.PKG_WHATSAPP, "BUDI SANTOSO")
        assertNotNull(stored)
        assertEquals("Balas 2", stored?.action?.title?.toString())
        assertEquals("6281299988877", store.getPhoneNumber(MessageFilterEngine.PKG_WHATSAPP, "Budi Santoso"))
        assertTrue(store.hasAction(MessageFilterEngine.PKG_WHATSAPP, "Budi Santoso"))
        assertFalse(store.hasAction(MessageFilterEngine.PKG_WHATSAPP, "Siti"))
    }

    @Test
    fun executeManualDraft_failsOverToBackupWithoutCustomerFallback() = runBlocking {
        val delays = mutableListOf<Long>()
        val executor = ReplyFailoverExecutor(sleeper = { delays.add(it) })
        val primary = AiEndpointConfig("sk-primary-test-1234", AiProvider.OPENAI, "gpt-4o-mini")
        val backup = AiEndpointConfig("AIza-backup-test-5678", AiProvider.GOOGLE_GEMINI, "gemini-2.5-flash")

        val calls = mutableListOf<AiProvider>()
        val outcome = executor.executeManualDraft(
            primary = primary,
            backup = backup,
            invokeAi = { endpoint ->
                calls.add(endpoint.provider)
                if (endpoint.provider == AiProvider.OPENAI) {
                    Result.failure(IOException("HTTP 401: Unauthorized"))
                } else {
                    Result.success(
                        AiReplyResult(
                            replyText = "Siap Kak, sudah bisa diambil sore ini.\n[ADMIN|CEK_STATUS|Siap]",
                            latencyMs = 120L,
                            provider = endpoint.provider,
                            modelId = endpoint.modelId
                        )
                    )
                }
            }
        )

        assertTrue(outcome is ManualDraftOutcome.Success)
        val success = outcome as ManualDraftOutcome.Success
        assertTrue(success.usedBackup)
        assertTrue(success.primaryKeyOrQuotaIssue)
        assertEquals(listOf(AiProvider.OPENAI, AiProvider.GOOGLE_GEMINI), calls)
        assertTrue(delays.isEmpty())
    }

    @Test
    fun getRecentForSender_returnsNonSimulatedLogsForTargetSenderOnly() = runBlocking {
        replyLogRepository.insert(
            ReplyLogEntity(
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                appLabel = "WhatsApp",
                senderName = "Teguh",
                incomingMessage = "HP saya gimana?",
                replyMessage = "",
                status = LogStatus.SKIPPED.name,
                timestamp = 1_000L
            )
        )
        replyLogRepository.insert(
            ReplyLogEntity(
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                appLabel = "WhatsApp",
                senderName = "Teguh",
                incomingMessage = "Halo kak",
                replyMessage = "Halo Kak, ada yang bisa dibantu?",
                status = LogStatus.SENT.name,
                timestamp = 2_000L
            )
        )
        replyLogRepository.insert(
            ReplyLogEntity(
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                appLabel = "WhatsApp",
                senderName = "Teguh",
                incomingMessage = "Simulasi",
                replyMessage = "Ini simulasi",
                status = LogStatus.SENT.name,
                isSimulated = true,
                timestamp = 3_000L
            )
        )
        replyLogRepository.insert(
            ReplyLogEntity(
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                appLabel = "WhatsApp",
                senderName = "Orang Lain",
                incomingMessage = "Pesan orang lain",
                replyMessage = "",
                status = LogStatus.SENT.name,
                timestamp = 4_000L
            )
        )

        val recent = replyLogRepository.getRecentForSender(
            senderName = "Teguh",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            limit = 6
        )
        assertEquals(2, recent.size)
        assertEquals("Halo kak", recent[0].incomingMessage)
        assertEquals("HP saya gimana?", recent[1].incomingMessage)
    }
}

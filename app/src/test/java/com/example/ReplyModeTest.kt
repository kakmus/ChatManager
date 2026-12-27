package com.example

import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.AppPreferencesRepository
import com.example.data.ImportantChatRepository
import com.example.data.SecureKeyStore
import com.example.model.AppSettings
import com.example.model.ChatMessageOrigin
import com.example.model.ImportantCategory
import com.example.model.ReplyMode
import com.example.service.FilterDecision
import com.example.service.IncomingMessageCandidate
import com.example.service.MessageFilterEngine
import com.example.service.OwnerAlertNotifier
import com.example.service.OwnerHandoffManager
import com.example.service.ReplyQueueScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReplyModeTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var importantRepo: ImportantChatRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("balasai_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        importantRepo = ImportantChatRepository(
            dao = database.importantChatDao(),
            messageDao = database.importantChatMessageDao()
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun replyMode_defaultsToOtomatis_andPersistsManual() {
        val prefs1 = AppPreferencesRepository(context, SecureKeyStore(context))
        assertEquals(ReplyMode.OTOMATIS, prefs1.settings.value.replyMode)

        prefs1.setReplyMode(ReplyMode.MANUAL)
        assertEquals(ReplyMode.MANUAL, prefs1.settings.value.replyMode)

        // Muat ulang instance repository untuk memastikan tersimpan permanen
        val prefs2 = AppPreferencesRepository(context, SecureKeyStore(context))
        assertEquals(ReplyMode.MANUAL, prefs2.settings.value.replyMode)

        prefs2.setReplyMode(ReplyMode.OTOMATIS)
        val prefs3 = AppPreferencesRepository(context, SecureKeyStore(context))
        assertEquals(ReplyMode.OTOMATIS, prefs3.settings.value.replyMode)
    }

    @Test
    fun filterEngine_manualModeAllowsWithoutApiKey_butRespectsMasterSwitchAndFilters() {
        val engine = MessageFilterEngine()
        val candidate = IncomingMessageCandidate(
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Budi",
            messageText = "Halo kak mau tanya buka jam berapa?",
            isGroupConversation = false,
            isSummaryNotification = false,
            isSelfSent = false
        )

        // Otomatis tanpa API key tetap dilewati
        val autoNoKey = AppSettings(isEnabled = true, replyMode = ReplyMode.OTOMATIS, apiKey = "", selectedModel = "")
        assertTrue(engine.evaluate(candidate, autoNoKey) is FilterDecision.Skip)

        // Manual tanpa API key tetap lolos ke Chat Penting
        val manualNoKey = AppSettings(isEnabled = true, replyMode = ReplyMode.MANUAL, apiKey = "", selectedModel = "")
        assertEquals(FilterDecision.Allow, engine.evaluate(candidate, manualNoKey))

        // Sakelar utama OFF tetap mengabaikan semua pesan walau Mode Manual
        val manualDisabled = manualNoKey.copy(isEnabled = false)
        assertTrue(engine.evaluate(candidate, manualDisabled) is FilterDecision.Skip)

        // Filter grup tetap berlaku pada Mode Manual
        val groupCandidate = candidate.copy(isGroupConversation = true)
        assertTrue(engine.evaluate(groupCandidate, manualNoKey) is FilterDecision.Skip)
    }

    @Test
    fun switchingToManual_cancelsAllPendingQueuedReplies() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var sentCount = 0
        try {
            val scheduler = ReplyQueueScheduler<String>(
                scope = scope,
                onReadyToSend = { sentCount++ }
            )
            scheduler.enqueue(
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                senderName = "Andi",
                appLabel = "WhatsApp",
                messageText = "Halo",
                delaySeconds = 60,
                payload = "action-1"
            )
            scheduler.enqueue(
                packageName = MessageFilterEngine.PKG_WHATSAPP,
                senderName = "Siti",
                appLabel = "WhatsApp",
                messageText = "Bisa servis LCD?",
                delaySeconds = 60,
                payload = "action-2"
            )
            assertEquals(2, scheduler.activeQueue.value.size)

            val cancelled = scheduler.cancelAll()
            assertEquals(2, cancelled.size)
            assertTrue(scheduler.activeQueue.value.isEmpty())
            assertEquals(0, sentCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun manualMode_recordsAllFilteredMessagesAndDedupesRepeats() = runBlocking {
        val senderKey = OwnerHandoffManager.buildSenderKey(MessageFilterEngine.PKG_WHATSAPP, "Pelanggan Tes")
        val ts = 1_760_000_000_000L

        val firstSaved = importantRepo.recordMessage(
            senderKey = senderKey,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Pelanggan Tes",
            text = "Halo kak, alamat konternya di mana?",
            origin = ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = ts,
            isRead = false
        )
        assertTrue(firstSaved)

        val upsert = importantRepo.recordOrMerge(
            senderKey = senderKey,
            senderName = "Pelanggan Tes",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            appLabel = "WhatsApp",
            category = ImportantCategory.LAINNYA,
            summary = "Pesan masuk (Mode Manual)",
            incomingMessage = "Halo kak, alamat konternya di mana?",
            botReply = ""
        )
        assertEquals("", database.importantChatDao().getById(upsert.id)?.botReply)

        // Notifikasi ulang dengan teks & timestamp sama tidak menduplikasi
        val duplicateSaved = importantRepo.recordMessage(
            senderKey = senderKey,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Pelanggan Tes",
            text = "Halo kak, alamat konternya di mana?",
            origin = ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = ts,
            isRead = false
        )
        assertFalse(duplicateSaved)

        val msgs = importantRepo.messagesForSender(senderKey).first()
        assertEquals(1, msgs.size)
    }

    @Test
    fun manualNotification_mergesPerSender_andUsesModeManualTitle() {
        val app = Shadows.shadowOf(context as android.app.Application)
        app.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = Shadows.shadowOf(manager)

        val senderKey = OwnerHandoffManager.buildSenderKey(MessageFilterEngine.PKG_WHATSAPP, "Rina")
        OwnerAlertNotifier.notifyManualIncoming(
            context = context,
            senderKey = senderKey,
            senderName = "Rina",
            incomingMessage = "Halo kak",
            category = ImportantCategory.LAINNYA,
            chatId = 10L,
            messageCount = 1
        )
        OwnerAlertNotifier.notifyManualIncoming(
            context = context,
            senderKey = senderKey,
            senderName = "Rina",
            incomingMessage = "Mau tanya harga LCD",
            category = ImportantCategory.LAINNYA,
            chatId = 10L,
            messageCount = 2
        )

        val notifId = OwnerAlertNotifier.notificationIdForSender(senderKey)
        val active = shadowNm.allNotifications.filter { it.extras != null }
        val posted = shadowNm.getNotification(notifId)
        assertNotNull(posted)
        assertEquals(1, active.count { shadowNm.getNotification(notifId) != null })
        val title = posted.extras.getCharSequence("android.title")?.toString().orEmpty()
        assertTrue("Judul harus memuat MODE MANUAL, actual: $title", title.contains("MODE MANUAL"))
        assertTrue("Judul harus menggabung jumlah pesan, actual: $title", title.contains("2 pesan"))
        assertEquals(OwnerAlertNotifier.CHANNEL_ID_MANUAL, posted.channelId)
    }
}

package com.example

import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.AppPreferencesRepository
import com.example.data.CustomRulesManager
import com.example.data.ImportantChatRepository
import com.example.data.SecureKeyStore
import com.example.model.AppSettings
import com.example.model.ChatMessageOrigin
import com.example.model.CustomReplyDefaults
import com.example.model.CustomReplyProfile
import com.example.model.GitHubSourceCategory
import com.example.model.GitHubSourceFileEntry
import com.example.model.GitHubSourceManifest
import com.example.model.ImportantCategory
import com.example.model.MessageKind
import com.example.model.ReplyActionType
import com.example.model.ReplyMode
import com.example.service.FilterDecision
import com.example.service.IncomingMessageCandidate
import com.example.service.IncomingMessageClassifier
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
        context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(SecureKeyStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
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

    @Test
    fun classifyMessageKinds_detectsGreetingsAddressHoursPriceStatusComplaintAndMixed() {
        val greeting = IncomingMessageClassifier.classifyMessageKinds("Halo kak, selamat pagi")
        assertEquals(setOf(MessageKind.SAPAAN), greeting)

        val address = IncomingMessageClassifier.classifyMessageKinds("Alamat konternya dimana ya?")
        assertEquals(setOf(MessageKind.ALAMAT), address)

        val hours = IncomingMessageClassifier.classifyMessageKinds("Toko buka jam berapa hari ini?")
        assertEquals(setOf(MessageKind.JAM_BUKA), hours)
        assertFalse("jam berapa buka tidak boleh terdeteksi sebagai harga", MessageKind.HARGA in hours)

        val price = IncomingMessageClassifier.classifyMessageKinds("Halo kak, berapa harga ganti LCD?")
        assertTrue(MessageKind.SAPAAN in price)
        assertTrue(MessageKind.HARGA in price)

        val status = IncomingMessageClassifier.classifyMessageKinds("Cek SRV-102 sudah jadi belum?")
        assertEquals(setOf(MessageKind.STATUS_SERVIS), status)

        val complaintNego = IncomingMessageClassifier.classifyMessageKinds("Bisa nego gak kak, mahal banget")
        assertEquals(setOf(MessageKind.KOMPLAIN_GARANSI_NEGO), complaintNego)

        val warranty = IncomingMessageClassifier.classifyMessageKinds("Mau klaim garansi baterai kemarin")
        assertEquals(setOf(MessageKind.KOMPLAIN_GARANSI_NEGO), warranty)

        val other = IncomingMessageClassifier.classifyMessageKinds("Apakah melayani pengiriman luar kota?")
        assertEquals(setOf(MessageKind.LAINNYA), other)
    }

    @Test
    fun resolveEffectiveAction_enforcesModeRulesAndStrictestMixedAction() {
        // Full Otomatis: komplain/garansi/nego selalu Draf; harga & lainnya Otomatis
        assertEquals(
            ReplyActionType.AUTO,
            IncomingMessageClassifier.resolveEffectiveAction(
                ReplyMode.OTOMATIS,
                null,
                setOf(MessageKind.SAPAAN, MessageKind.HARGA)
            )
        )
        assertEquals(
            ReplyActionType.DRAFT,
            IncomingMessageClassifier.resolveEffectiveAction(
                ReplyMode.OTOMATIS,
                null,
                setOf(MessageKind.SAPAAN, MessageKind.KOMPLAIN_GARANSI_NEGO)
            )
        )

        // Semi Otomatis: hanya sapaan, alamat, jam buka yang Otomatis; campuran dengan harga -> Draf
        assertEquals(
            ReplyActionType.AUTO,
            IncomingMessageClassifier.resolveEffectiveAction(
                ReplyMode.SEMI_OTOMATIS,
                null,
                setOf(MessageKind.SAPAAN, MessageKind.ALAMAT, MessageKind.JAM_BUKA)
            )
        )
        assertEquals(
            ReplyActionType.DRAFT,
            IncomingMessageClassifier.resolveEffectiveAction(
                ReplyMode.SEMI_OTOMATIS,
                null,
                setOf(MessageKind.SAPAAN, MessageKind.HARGA)
            )
        )

        // Manual selalu Manual
        assertEquals(
            ReplyActionType.MANUAL,
            IncomingMessageClassifier.resolveEffectiveAction(
                ReplyMode.MANUAL,
                null,
                setOf(MessageKind.SAPAAN)
            )
        )

        // Custom mengikuti tindakan paling ketat Manual > Draf > Otomatis
        val customProfile = CustomReplyProfile(
            id = "test_profile",
            name = "Toko Ramai",
            rules = CustomReplyDefaults.semiRules().toMutableMap().apply {
                put(MessageKind.SAPAAN, ReplyActionType.AUTO)
                put(MessageKind.HARGA, ReplyActionType.DRAFT)
                put(MessageKind.KOMPLAIN_GARANSI_NEGO, ReplyActionType.MANUAL)
            }
        )
        assertEquals(
            ReplyActionType.DRAFT,
            IncomingMessageClassifier.resolveEffectiveAction(
                ReplyMode.CUSTOM,
                customProfile,
                setOf(MessageKind.SAPAAN, MessageKind.HARGA)
            )
        )
        assertEquals(
            ReplyActionType.MANUAL,
            IncomingMessageClassifier.resolveEffectiveAction(
                ReplyMode.CUSTOM,
                customProfile,
                setOf(MessageKind.SAPAAN, MessageKind.HARGA, MessageKind.KOMPLAIN_GARANSI_NEGO)
            )
        )
    }

    @Test
    fun customReplyProfile_flagsRiskyAutoKinds_andPersistsMultipleProfiles() {
        val defaultProfile = CustomReplyDefaults.defaultProfile()
        assertEquals(ReplyActionType.AUTO, defaultProfile.actionFor(MessageKind.SAPAAN))
        assertEquals(ReplyActionType.AUTO, defaultProfile.actionFor(MessageKind.ALAMAT))
        assertEquals(ReplyActionType.AUTO, defaultProfile.actionFor(MessageKind.JAM_BUKA))
        assertEquals(ReplyActionType.DRAFT, defaultProfile.actionFor(MessageKind.HARGA))
        assertEquals(ReplyActionType.DRAFT, defaultProfile.actionFor(MessageKind.STATUS_SERVIS))
        assertEquals(ReplyActionType.DRAFT, defaultProfile.actionFor(MessageKind.KOMPLAIN_GARANSI_NEGO))
        assertEquals(ReplyActionType.DRAFT, defaultProfile.actionFor(MessageKind.LAINNYA))
        assertTrue(defaultProfile.riskyAutoKinds().isEmpty())

        val prefs = AppPreferencesRepository(context, SecureKeyStore(context))
        val created = prefs.createCustomReplyProfile(
            name = "Mode Cepat",
            rules = CustomReplyDefaults.semiRules().toMutableMap().apply {
                put(MessageKind.HARGA, ReplyActionType.AUTO)
                put(MessageKind.STATUS_SERVIS, ReplyActionType.AUTO)
                put(MessageKind.KOMPLAIN_GARANSI_NEGO, ReplyActionType.AUTO)
            }
        )
        assertNotNull(created)
        assertEquals(
            listOf(MessageKind.HARGA, MessageKind.STATUS_SERVIS, MessageKind.KOMPLAIN_GARANSI_NEGO),
            created!!.riskyAutoKinds()
        )
        prefs.setReplyMode(ReplyMode.CUSTOM)
        prefs.dismissFullAutoGuardInfo()

        // Muat ulang instance baru: setelan Custom, pilihan aktif, mode, dan banner ter-dismiss tetap tersimpan
        val reloaded = AppPreferencesRepository(context, SecureKeyStore(context))
        assertEquals(ReplyMode.CUSTOM, reloaded.settings.value.replyMode)
        assertEquals(created.id, reloaded.settings.value.activeCustomReplyProfileId)
        assertEquals("Custom · Mode Cepat", reloaded.settings.value.activeModeDisplayLabel)
        assertEquals(2, reloaded.settings.value.customReplyProfiles.size)
        assertTrue(reloaded.settings.value.fullAutoGuardInfoDismissed)

        // Rename & ubah aturan
        assertTrue(
            reloaded.updateCustomReplyProfile(
                profileId = created.id,
                newName = "Mode Ramai",
                rules = CustomReplyDefaults.semiRules()
            )
        )
        val afterRename = AppPreferencesRepository(context, SecureKeyStore(context))
        assertEquals("Custom · Mode Ramai", afterRename.settings.value.activeModeDisplayLabel)
        assertTrue(afterRename.settings.value.activeCustomReplyProfile.riskyAutoKinds().isEmpty())

        // Hapus salah satu berhasil; tidak boleh menghapus setelan terakhir
        assertTrue(afterRename.deleteCustomReplyProfile(created.id))
        assertEquals(1, afterRename.settings.value.customReplyProfiles.size)
        assertFalse(afterRename.deleteCustomReplyProfile(afterRename.settings.value.customReplyProfiles.first().id))
    }

    @Test
    fun legacyReplyModeNames_preservedAfterUpdate() {
        assertEquals(ReplyMode.OTOMATIS, ReplyMode.fromString("OTOMATIS"))
        assertEquals(ReplyMode.MANUAL, ReplyMode.fromString("MANUAL"))
        assertEquals(ReplyMode.SEMI_OTOMATIS, ReplyMode.fromString("SEMI_OTOMATIS"))
        assertEquals(ReplyMode.CUSTOM, ReplyMode.fromString("CUSTOM"))
    }

    @Test
    fun hasActiveStoreData_excludesPersonalityPresetAlone_andGuardCatchesUnsureReplies() {
        val presetOnly = AppSettings(
            presetEnabled = true,
            systemPrompt = "Kamu ramah",
            customRulesTextEnabled = true,
            customRulesText = "",
            customRulesFileEnabled = false,
            customRulesFileContent = ""
        )
        assertFalse(CustomRulesManager.hasActiveStoreData(presetOnly, null))

        val withTextRules = presetOnly.copy(customRulesText = "Harga ganti LCD iPhone 11: 650rb")
        assertTrue(CustomRulesManager.hasActiveStoreData(withTextRules, null))

        val withGitHubDocs = presetOnly.copy(
            githubSourceEnabled = true,
            githubHasSyncedOnce = true,
            githubSelectedPaths = setOf("pricelist.md")
        )
        val manifest = GitHubSourceManifest(
            repoUrl = "https://github.com/example/repo",
            branch = "main",
            resolvedBranch = "main",
            syncedAtMs = 1L,
            files = listOf(
                GitHubSourceFileEntry(
                    path = "pricelist.md",
                    category = GitHubSourceCategory.KNOWLEDGE,
                    fileName = "pricelist.md",
                    byteSize = 128
                )
            )
        )
        assertTrue(CustomRulesManager.hasActiveStoreData(withGitHubDocs, manifest))

        assertTrue(IncomingMessageClassifier.isUnsureAiReply("Maaf kak, belum ada datanya di sistem."))
        assertTrue(IncomingMessageClassifier.isUnsureAiReply("Harga estimasi [isi harga] kak."))
        assertFalse(IncomingMessageClassifier.isUnsureAiReply("Halo kak, toko buka jam 09.00-21.00 WIB."))

        val guardPrompt = IncomingMessageClassifier.buildReplyModeGuardPromptSection(
            replyMode = ReplyMode.OTOMATIS,
            detectedKinds = setOf(MessageKind.HARGA, MessageKind.STATUS_SERVIS),
            hasStoreData = false,
            hasVerifiedTicketData = false
        )
        assertTrue(guardPrompt.contains("[ADMIN|CEK_HARGA"))
        assertTrue(guardPrompt.contains("[ADMIN|CEK_STATUS"))
    }
}

package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.AppPreferencesRepository
import com.example.data.ImportantChatRepository
import com.example.data.SecureKeyStore
import com.example.model.ImportantCategory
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ManualAutoDraftTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: ImportantChatRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ImportantChatRepository(
            dao = db.importantChatDao(),
            messageDao = db.importantChatMessageDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun autoDraftInManualMode_defaultsOffAndPersists() {
        val keyStore = SecureKeyStore(context)
        val repo1 = AppPreferencesRepository(context, keyStore, fallbackApiKeyProvider = { "" })
        assertFalse(repo1.settings.value.autoDraftInManualMode)

        repo1.setAutoDraftInManualMode(true)
        assertTrue(repo1.settings.value.autoDraftInManualMode)

        val repo2 = AppPreferencesRepository(context, keyStore, fallbackApiKeyProvider = { "" })
        assertTrue(repo2.settings.value.autoDraftInManualMode)

        repo2.setAutoDraftInManualMode(false)
        assertFalse(AppPreferencesRepository(context, keyStore, fallbackApiKeyProvider = { "" }).settings.value.autoDraftInManualMode)
    }

    @Test
    fun migration4To5_preservesExistingImportantChatsWithEmptyDraftDefaults() = runBlocking {
        val dbFile = context.getDatabasePath("migration_4_5_test_${System.nanoTime()}.db")
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { rawDb ->
            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `reply_logs` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `packageName` TEXT NOT NULL,
                    `appLabel` TEXT NOT NULL,
                    `senderName` TEXT NOT NULL,
                    `incomingMessage` TEXT NOT NULL,
                    `replyMessage` TEXT NOT NULL,
                    `providerName` TEXT NOT NULL,
                    `modelId` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `reason` TEXT NOT NULL,
                    `latencyMs` INTEGER NOT NULL,
                    `isSimulated` INTEGER NOT NULL,
                    `timestamp` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `important_chats` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `senderKey` TEXT NOT NULL,
                    `timestamp` INTEGER NOT NULL,
                    `senderName` TEXT NOT NULL,
                    `packageName` TEXT NOT NULL,
                    `appLabel` TEXT NOT NULL,
                    `category` TEXT NOT NULL,
                    `summary` TEXT NOT NULL,
                    `originalMessage` TEXT NOT NULL,
                    `botReply` TEXT NOT NULL,
                    `messageCount` INTEGER NOT NULL,
                    `status` TEXT NOT NULL
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_important_chats_senderKey` ON `important_chats` (`senderKey`)"
            )
            rawDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `important_chat_messages` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `senderKey` TEXT NOT NULL,
                    `packageName` TEXT NOT NULL,
                    `senderName` TEXT NOT NULL,
                    `text` TEXT NOT NULL,
                    `origin` TEXT NOT NULL,
                    `isRead` INTEGER NOT NULL,
                    `timestamp` INTEGER NOT NULL,
                    `dedupeKey` TEXT NOT NULL,
                    `isGroup` INTEGER NOT NULL DEFAULT 0,
                    `memberSenderName` TEXT NOT NULL DEFAULT ''
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_important_chat_messages_senderKey` ON `important_chat_messages` (`senderKey`)"
            )
            rawDb.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_important_chat_messages_timestamp` ON `important_chat_messages` (`timestamp`)"
            )
            rawDb.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_important_chat_messages_senderKey_dedupeKey` ON `important_chat_messages` (`senderKey`, `dedupeKey`)"
            )
            rawDb.execSQL(
                """
                INSERT INTO `important_chats` (
                    `senderKey`, `timestamp`, `senderName`, `packageName`, `appLabel`,
                    `category`, `summary`, `originalMessage`, `botReply`, `messageCount`, `status`
                ) VALUES (
                    'com.whatsapp|rina', 1700000000000, 'Rina', 'com.whatsapp', 'WhatsApp',
                    'LAINNYA', 'Pesan masuk (Mode Manual)', 'Cek harga LCD', '', 1, 'BARU'
                )
                """.trimIndent()
            )
            rawDb.version = 4
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()
        try {
            val chats = migratedDb.importantChatDao().getAllImportantChats().first()
            assertEquals(1, chats.size)
            val chat = chats[0]
            assertEquals("Rina", chat.senderName)
            assertEquals("Cek harga LCD", chat.originalMessage)
            assertEquals("", chat.draftText)
            assertFalse(chat.draftIsAdminEdited)
            assertEquals("", chat.draftMeta)
            assertEquals("", chat.draftProvider)
            assertEquals("", chat.draftModelId)
            assertEquals(0L, chat.draftLatencyMs)
            assertFalse(chat.draftUsedBackup)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun autoDraft_overwritesUneditedDraft_butRespectsAdminEdit_andClearsAfterSend() = runBlocking {
        val upsert = repository.recordOrMerge(
            senderKey = "com.whatsapp|agus",
            senderName = "Agus",
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            category = ImportantCategory.LAINNYA,
            summary = "Pesan masuk (Mode Manual)",
            incomingMessage = "Halo, LCD retak bisa ganti?"
        )

        // First auto-draft saves cleanly
        val savedFirst = repository.saveAutoDraftIfAllowed(
            chatId = upsert.id,
            draftText = "Halo Kak, bisa kami bantu cek kondisi LCD-nya.",
            draftMeta = "Gemini · gemini-2.5-flash · 320 ms",
            provider = "Gemini",
            modelId = "gemini-2.5-flash",
            latencyMs = 320L,
            usedBackup = false
        )
        assertTrue(savedFirst)

        // New message arrives before admin edits -> new auto-draft replaces old one
        val upsert2 = repository.recordOrMerge(
            senderKey = "com.whatsapp|agus",
            senderName = "Agus",
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            category = ImportantCategory.LAINNYA,
            summary = "Pesan masuk (Mode Manual)",
            incomingMessage = "Tipe HP Redmi Note 12"
        )
        assertEquals(upsert.id, upsert2.id)

        val savedSecond = repository.saveAutoDraftIfAllowed(
            chatId = upsert.id,
            draftText = "Halo Kak, untuk Redmi Note 12 silakan bawa unitnya ke konter untuk pengecekan.",
            draftMeta = "Gemini · gemini-2.5-flash · 290 ms",
            provider = "Gemini",
            modelId = "gemini-2.5-flash",
            latencyMs = 290L,
            usedBackup = false
        )
        assertTrue(savedSecond)
        assertEquals(
            "Halo Kak, untuk Redmi Note 12 silakan bawa unitnya ke konter untuk pengecekan.",
            repository.getById(upsert.id)?.draftText
        )

        // Admin edits the draft -> draftIsAdminEdited becomes true
        repository.saveAdminDraft(upsert.id, "Baik Kak Agus, kami cek stok dulu ya.")
        val afterAdminEdit = repository.getById(upsert.id)
        assertNotNull(afterAdminEdit)
        assertTrue(afterAdminEdit!!.draftIsAdminEdited)
        assertEquals("Baik Kak Agus, kami cek stok dulu ya.", afterAdminEdit.draftText)

        // Another message arrives -> recordOrMerge keeps admin draft intact
        repository.recordOrMerge(
            senderKey = "com.whatsapp|agus",
            senderName = "Agus",
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            category = ImportantCategory.LAINNYA,
            summary = "Pesan masuk (Mode Manual)",
            incomingMessage = "Kira-kira kapan bisa diambil?"
        )
        assertEquals("Baik Kak Agus, kami cek stok dulu ya.", repository.getById(upsert.id)?.draftText)

        // Auto-draft must NOT overwrite admin-edited draft
        val blocked = repository.saveAutoDraftIfAllowed(
            chatId = upsert.id,
            draftText = "Draf baru AI yang harusnya ditolak",
            draftMeta = "Gemini · gemini-2.5-flash · 250 ms",
            provider = "Gemini",
            modelId = "gemini-2.5-flash",
            latencyMs = 250L,
            usedBackup = false
        )
        assertFalse(blocked)
        assertEquals("Baik Kak Agus, kami cek stok dulu ya.", repository.getById(upsert.id)?.draftText)

        // Admin clears draft -> auto-draft is allowed again
        repository.saveAdminDraft(upsert.id, "")
        assertFalse(repository.getById(upsert.id)!!.draftIsAdminEdited)
        val savedAfterClear = repository.saveAutoDraftIfAllowed(
            chatId = upsert.id,
            draftText = "Draf segar setelah admin mengosongkan kolom.",
            draftMeta = "Gemini · gemini-2.5-flash · 280 ms"
        )
        assertTrue(savedAfterClear)

        // Clearing after send wipes draft completely
        repository.clearDraft(upsert.id)
        val afterSend = repository.getById(upsert.id)!!
        assertEquals("", afterSend.draftText)
        assertEquals("", afterSend.draftMeta)
        assertFalse(afterSend.draftIsAdminEdited)
    }
}

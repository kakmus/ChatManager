package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.DraftEvaluationRepository
import com.example.model.DraftEvaluationSource
import com.example.model.DraftEvaluationStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DraftEvaluationLogTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: DraftEvaluationRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = DraftEvaluationRepository(
            dao = db.draftEvaluationLogDao(),
            clock = { 1735400000000L }
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun migration5To6_preservesExistingChatsAndAddsEvaluationTable() = runBlocking {
        val dbFile = context.getDatabasePath("migration_5_6_test_${System.nanoTime()}.db")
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
                    `status` TEXT NOT NULL,
                    `draftText` TEXT NOT NULL DEFAULT '',
                    `draftIsAdminEdited` INTEGER NOT NULL DEFAULT 0,
                    `draftMeta` TEXT NOT NULL DEFAULT '',
                    `draftProvider` TEXT NOT NULL DEFAULT '',
                    `draftModelId` TEXT NOT NULL DEFAULT '',
                    `draftLatencyMs` INTEGER NOT NULL DEFAULT 0,
                    `draftUsedBackup` INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_important_chats_senderKey` ON `important_chats` (`senderKey`)")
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
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_important_chat_messages_senderKey` ON `important_chat_messages` (`senderKey`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_important_chat_messages_timestamp` ON `important_chat_messages` (`timestamp`)")
            rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_important_chat_messages_senderKey_dedupeKey` ON `important_chat_messages` (`senderKey`, `dedupeKey`)")
            rawDb.execSQL(
                """
                INSERT INTO `important_chats` (
                    `senderKey`, `timestamp`, `senderName`, `packageName`, `appLabel`,
                    `category`, `summary`, `originalMessage`, `botReply`, `messageCount`,
                    `status`, `draftText`, `draftIsAdminEdited`
                ) VALUES (
                    'com.whatsapp|sari', 1700000000000, 'Sari', 'com.whatsapp', 'WhatsApp',
                    'LAINNYA', 'Pesan masuk', 'Berapa harga baterai?', '', 1,
                    'BARU', 'Halo Kak, silakan bawa unitnya.', 0
                )
                """.trimIndent()
            )
            rawDb.version = 5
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
            assertEquals("Sari", chats[0].senderName)
            assertEquals("Halo Kak, silakan bawa unitnya.", chats[0].draftText)
            assertEquals(0L, chats[0].activeDraftLogId)
            val evalLogs = migratedDb.draftEvaluationLogDao().getAllLogs().first()
            assertTrue(evalLogs.isEmpty())
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun evaluationRules_benarPerbaikanSalahDibuatUlangRedirectAndImmutability() = runBlocking {
        // Empty draft must NOT be logged
        assertEquals(
            0L,
            repo.recordGeneratedDraft(
                chatId = 1L,
                senderKey = "k",
                senderName = "Budi",
                customerMessage = "Halo",
                originalDraft = "   ",
                modelName = "gemini-2.5-flash",
                providerName = "Gemini",
                source = DraftEvaluationSource.AUTO
            )
        )

        // BENAR (ignoring leading/trailing spaces)
        val idBenar = repo.recordGeneratedDraft(
            chatId = 1L,
            senderKey = "k1",
            senderName = "Budi",
            customerMessage = "Cek LCD",
            originalDraft = "Halo Kak, silakan bawa ke konter.",
            modelName = "gemini-2.5-flash",
            providerName = "Gemini",
            source = DraftEvaluationSource.AUTO
        )
        assertEquals(
            DraftEvaluationStatus.BENAR,
            repo.recordSent(idBenar, "  Halo Kak, silakan bawa ke konter.  ")
        )
        assertEquals("Halo Kak, silakan bawa ke konter.", repo.getById(idBenar)?.originalDraft)

        // PERBAIKAN (edited before sending; originalDraft untouched)
        val idPerbaikan = repo.recordGeneratedDraft(
            chatId = 2L,
            senderKey = "k2",
            senderName = "Ani",
            customerMessage = "Ganti baterai",
            originalDraft = "Halo Kak, estimasi 1 jam.",
            modelName = "gemini-2.5-flash",
            providerName = "Gemini",
            source = DraftEvaluationSource.MANUAL
        )
        assertEquals(
            DraftEvaluationStatus.PERBAIKAN,
            repo.recordSent(idPerbaikan, "Halo Kak, estimasi 2 jam setelah dicek.")
        )
        val perbaikanRow = repo.getById(idPerbaikan)!!
        assertEquals("Halo Kak, estimasi 1 jam.", perbaikanRow.originalDraft)
        assertEquals("Halo Kak, estimasi 2 jam setelah dicek.", perbaikanRow.sentText)

        // SALAH is permanent even after redirect, sent, or regenerate
        val idSalah = repo.recordGeneratedDraft(
            chatId = 3L,
            senderKey = "k3",
            senderName = "Dodi",
            customerMessage = "HP kena air",
            originalDraft = "Pasti bisa sembuh total!",
            modelName = "gemini-2.5-flash",
            providerName = "Gemini",
            source = DraftEvaluationSource.AUTO
        )
        repo.markWrong(idSalah)
        repo.recordRedirectedToWhatsApp(idSalah, "Teks edit untuk WA")
        assertEquals(DraftEvaluationStatus.SALAH.name, repo.getById(idSalah)?.status)
        assertEquals("Teks edit untuk WA", repo.getById(idSalah)?.sentText)

        repo.markRegenerated(idSalah)
        assertEquals(DraftEvaluationStatus.SALAH.name, repo.getById(idSalah)?.status)

        assertEquals(
            DraftEvaluationStatus.SALAH,
            repo.recordSent(idSalah, "Pasti bisa sembuh total!")
        )
        assertEquals(DraftEvaluationStatus.SALAH.name, repo.getById(idSalah)?.status)
        assertEquals("Pasti bisa sembuh total!", repo.getById(idSalah)?.originalDraft)

        // DIBUAT_ULANG on un-evaluated draft, and regenerated entry is independent
        val idOld = repo.recordGeneratedDraft(
            chatId = 4L,
            senderKey = "k4",
            senderName = "Eka",
            customerMessage = "Cek harga",
            originalDraft = "Draf pertama",
            modelName = "gemini-2.5-flash",
            providerName = "Gemini",
            source = DraftEvaluationSource.AUTO
        )
        repo.markRegenerated(idOld)
        assertEquals(DraftEvaluationStatus.DIBUAT_ULANG.name, repo.getById(idOld)?.status)

        val idRegen = repo.recordGeneratedDraft(
            chatId = 4L,
            senderKey = "k4",
            senderName = "Eka",
            customerMessage = "Cek harga",
            originalDraft = "Draf kedua",
            modelName = "gemini-2.5-flash",
            providerName = "Gemini",
            source = DraftEvaluationSource.REGENERATE
        )
        assertEquals(DraftEvaluationStatus.BELUM_DINILAI.name, repo.getById(idRegen)?.status)

        // Redirect without changing status
        repo.recordRedirectedToWhatsApp(idRegen, "Draf kedua diedit untuk tempel")
        val afterRedirect = repo.getById(idRegen)!!
        assertEquals(DraftEvaluationStatus.BELUM_DINILAI.name, afterRedirect.status)
        assertEquals("Draf kedua diedit untuk tempel", afterRedirect.sentText)

        // Stats check
        val all = repo.allLogs.first()
        val stats = DraftEvaluationRepository.computeStats(all)
        assertEquals(5, stats.total)
        assertEquals(1, stats.countOf(DraftEvaluationStatus.BENAR))
        assertEquals(1, stats.countOf(DraftEvaluationStatus.PERBAIKAN))
        assertEquals(1, stats.countOf(DraftEvaluationStatus.SALAH))
        assertEquals(1, stats.countOf(DraftEvaluationStatus.DIBUAT_ULANG))
        assertEquals(1, stats.countOf(DraftEvaluationStatus.BELUM_DINILAI))
        assertEquals(20f, stats.percentageOf(DraftEvaluationStatus.BENAR), 0.01f)
    }

    @Test
    fun csvExport_removesContactNamesAndMasksPhoneNumbersInMessages() = runBlocking {
        repo.recordGeneratedDraft(
            chatId = 10L,
            senderKey = "com.whatsapp|budi santoso",
            senderName = "Budi Santoso",
            customerMessage = "Halo saya Budi Santoso, hubungi 0812-3456-7890 atau +62 813 9876 5432, \"urgent\"",
            originalDraft = "Baik Budi Santoso, kami catat nomor 081234567890 ya.",
            modelName = "gemini-2.5-flash",
            providerName = "Gemini",
            source = DraftEvaluationSource.AUTO
        )
        val logs = repo.allLogs.first()
        val csv = DraftEvaluationRepository.buildPrivacySafeCsv(logs)

        assertTrue(csv.startsWith(DraftEvaluationRepository.CSV_HEADER))
        assertFalse(csv.contains("senderName", ignoreCase = true))
        assertFalse(csv.contains("Budi Santoso", ignoreCase = true))
        assertFalse(csv.contains("0812-3456-7890"))
        assertFalse(csv.contains("+62 813 9876 5432"))
        assertFalse(csv.contains("081234567890"))
        assertTrue(csv.contains("[NOMOR]"))
        assertTrue(csv.contains("[KONTAK]"))
        assertTrue(csv.contains("\"\"urgent\"\""))
    }
}

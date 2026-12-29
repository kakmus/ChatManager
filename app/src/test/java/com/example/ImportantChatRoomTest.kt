package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.ImportantChatEntity
import com.example.data.ImportantChatRepository
import com.example.data.ReplyLogEntity
import com.example.model.ChatMessageOrigin
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.model.LogStatus
import com.example.service.MessageFilterEngine
import com.example.service.OwnerHandoffManager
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
@Config(sdk = [36])
class ImportantChatRoomTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var repository: ImportantChatRepository
    private var fakeNowMs: Long = 1_760_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ImportantChatRepository(
            dao = database.importantChatDao(),
            messageDao = database.importantChatMessageDao(),
            clock = { fakeNowMs }
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun migration2To3_preservesExistingDataAndCreatesMessagesTable() = runBlocking {
        val dbFile = context.getDatabasePath("migration_v2_v3_test.db")
        dbFile.delete()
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
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_important_chats_senderKey` ON `important_chats` (`senderKey`)")
            rawDb.execSQL(
                """
                INSERT INTO `reply_logs` (`packageName`,`appLabel`,`senderName`,`incomingMessage`,`replyMessage`,`providerName`,`modelId`,`status`,`reason`,`latencyMs`,`isSimulated`,`timestamp`)
                VALUES ('com.whatsapp','WhatsApp','Andi','Halo kak','Halo Kak!','Gemini','gemini-2.5-flash','SENT','',120,0,1000)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO `important_chats` (`senderKey`,`timestamp`,`senderName`,`packageName`,`appLabel`,`category`,`summary`,`originalMessage`,`botReply`,`messageCount`,`status`)
                VALUES ('com.whatsapp|andi',2000,'Andi','com.whatsapp','WhatsApp','KOMPLAIN','LCD bergaris','LCD baru dipasang bergaris','Mohon maaf Kak',1,'BARU')
                """.trimIndent()
            )
            rawDb.version = 2
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val oldLogs = migratedDb.replyLogDao().getAllLogs().first()
            val oldChats = migratedDb.importantChatDao().getAllImportantChats().first()
            assertEquals(1, oldLogs.size)
            assertEquals("Andi", oldLogs[0].senderName)
            assertEquals(1, oldChats.size)
            assertEquals("KOMPLAIN", oldChats[0].category)

            val repo = ImportantChatRepository(
                dao = migratedDb.importantChatDao(),
                messageDao = migratedDb.importantChatMessageDao(),
                clock = { fakeNowMs }
            )
            assertTrue(
                repo.recordMessage(
                    senderKey = "com.whatsapp|andi",
                    packageName = "com.whatsapp",
                    senderName = "Andi",
                    text = "Pesan lanjutan setelah migrasi",
                    origin = ChatMessageOrigin.CUSTOMER,
                    sourceTimestampMs = fakeNowMs
                )
            )
            val msgs = migratedDb.importantChatMessageDao().getMessagesForSender("com.whatsapp|andi").first()
            assertEquals(1, msgs.size)
            assertEquals("Pesan lanjutan setelah migrasi", msgs[0].text)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun threeMessagesFromSameSender_groupIntoSingleThreadAndSingleRoom() = runBlocking {
        val senderKey = OwnerHandoffManager.buildSenderKey(MessageFilterEngine.PKG_WHATSAPP, "Rina")
        repository.recordOrMerge(
            senderKey = senderKey,
            senderName = "Rina",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            appLabel = "WhatsApp",
            category = ImportantCategory.CEK_STATUS,
            summary = "Tanya unit",
            incomingMessage = "Pesan pertama",
            timestamp = fakeNowMs + 1_000L
        )

        repository.recordMessage(senderKey, MessageFilterEngine.PKG_WHATSAPP, "Rina", "Pesan pertama", ChatMessageOrigin.CUSTOMER, sourceTimestampMs = fakeNowMs + 1_000L)
        repository.recordMessage(senderKey, MessageFilterEngine.PKG_WHATSAPP, "Rina", "Pesan kedua", ChatMessageOrigin.CUSTOMER, sourceTimestampMs = fakeNowMs + 2_000L)
        repository.recordMessage(senderKey, MessageFilterEngine.PKG_WHATSAPP, "Rina", "Pesan ketiga", ChatMessageOrigin.CUSTOMER, sourceTimestampMs = fakeNowMs + 3_000L)

        val chats = repository.allChats.first()
        val messages = repository.allMessages.first()
        val threads = ImportantChatRepository.buildThreads(chats, messages)

        assertEquals(1, threads.size)
        assertEquals("Rina", threads[0].senderName)
        assertEquals(3, threads[0].unreadCount)
        assertEquals("Pesan ketiga", threads[0].lastMessagePreview)

        val roomMessages = repository.messagesForSender(senderKey).first()
        assertEquals(3, roomMessages.size)
        assertEquals(listOf("Pesan pertama", "Pesan kedua", "Pesan ketiga"), roomMessages.map { it.text })

        repository.markMessagesRead(senderKey)
        val afterReadThreads = ImportantChatRepository.buildThreads(
            repository.allChats.first(),
            repository.allMessages.first()
        )
        assertEquals(0, afterReadThreads[0].unreadCount)
    }

    @Test
    fun duplicateNotificationRepost_isPreventedByUniqueDedupeKey() = runBlocking {
        val senderKey = OwnerHandoffManager.buildSenderKey(MessageFilterEngine.PKG_WHATSAPP, "Dodi")
        val first = repository.recordMessage(
            senderKey, MessageFilterEngine.PKG_WHATSAPP, "Dodi",
            "HP kena air", ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = fakeNowMs + 5_000L
        )
        val duplicateExact = repository.recordMessage(
            senderKey, MessageFilterEngine.PKG_WHATSAPP, "Dodi",
            "  hp   kena air ", ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = fakeNowMs + 5_000L
        )
        val distinctSameTextLater = repository.recordMessage(
            senderKey, MessageFilterEngine.PKG_WHATSAPP, "Dodi",
            "HP kena air", ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = fakeNowMs + 120_000L
        )

        assertTrue(first)
        assertFalse(duplicateExact)
        assertTrue(distinctSameTextLater)
        assertEquals(2, repository.messagesForSender(senderKey).first().size)
    }

    @Test
    fun buildThreads_sortsNewestFirst_andSeparatesByPackage() = runBlocking {
        val chats = listOf(
            ImportantChatEntity(
                id = 1, senderKey = "com.whatsapp|harga", timestamp = 9_000L,
                senderName = "Harga Baru", packageName = "com.whatsapp", appLabel = "WhatsApp",
                category = ImportantCategory.CEK_HARGA.name, summary = "Tanya harga", originalMessage = "Berapa?",
                status = ImportantChatStatus.BARU.name
            ),
            ImportantChatEntity(
                id = 2, senderKey = "com.whatsapp|komplain", timestamp = 5_000L,
                senderName = "Komplain Lama", packageName = "com.whatsapp", appLabel = "WhatsApp",
                category = ImportantCategory.KOMPLAIN.name, summary = "Komplain", originalMessage = "Rusak lagi",
                status = ImportantChatStatus.BARU.name
            ),
            ImportantChatEntity(
                id = 3, senderKey = "com.whatsapp|mendesak", timestamp = 2_000L,
                senderName = "Mendesak Paling Lama", packageName = "com.whatsapp", appLabel = "WhatsApp",
                category = ImportantCategory.MENDESAK.name, summary = "Air", originalMessage = "Kecemplung",
                status = ImportantChatStatus.BARU.name
            ),
            ImportantChatEntity(
                id = 4, senderKey = "com.whatsapp.w4b|mendesak", timestamp = 3_000L,
                senderName = "Mendesak Paling Lama", packageName = "com.whatsapp.w4b", appLabel = "WA Business",
                category = ImportantCategory.MENDESAK.name, summary = "Air WA Biz", originalMessage = "Kecemplung lagi",
                status = ImportantChatStatus.BARU.name
            )
        )

        val threads = ImportantChatRepository.buildThreads(chats, emptyList())
        assertEquals(4, threads.size)
        assertEquals("com.whatsapp|harga", threads[0].senderKey)
        assertEquals("com.whatsapp|komplain", threads[1].senderKey)
        assertEquals("com.whatsapp.w4b|mendesak", threads[2].senderKey)
        assertEquals("com.whatsapp|mendesak", threads[3].senderKey)
        assertTrue(threads.all { it.isImportant })
    }

    @Test
    fun migration3To4_preservesExistingMessagesAndAddsGroupColumns() = runBlocking {
        val dbFile = context.getDatabasePath("migration_v3_v4_test.db")
        dbFile.delete()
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
                    `dedupeKey` TEXT NOT NULL
                )
                """.trimIndent()
            )
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_important_chat_messages_senderKey` ON `important_chat_messages` (`senderKey`)")
            rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_important_chat_messages_timestamp` ON `important_chat_messages` (`timestamp`)")
            rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_important_chat_messages_senderKey_dedupeKey` ON `important_chat_messages` (`senderKey`, `dedupeKey`)")
            rawDb.execSQL(
                """
                INSERT INTO `important_chat_messages` (`senderKey`,`packageName`,`senderName`,`text`,`origin`,`isRead`,`timestamp`,`dedupeKey`)
                VALUES ('com.whatsapp|budi','com.whatsapp','Budi','Halo lama','CUSTOMER',0,1500,'CUSTOMER|ts1500|halo lama')
                """.trimIndent()
            )
            rawDb.version = 3
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val msgs = migratedDb.importantChatMessageDao().getMessagesForSender("com.whatsapp|budi").first()
            assertEquals(1, msgs.size)
            assertEquals("Halo lama", msgs[0].text)
            assertFalse(msgs[0].isGroup)
            assertEquals("", msgs[0].memberSenderName)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun buildThreads_includesMessageOnlyThreadsAndLabelsImportantOnlyWhenPresent() = runBlocking {
        val regularKey = OwnerHandoffManager.buildSenderKey(MessageFilterEngine.PKG_WHATSAPP, "Doni")
        val importantKey = OwnerHandoffManager.buildSenderKey(MessageFilterEngine.PKG_WHATSAPP, "Sinta")

        repository.recordMessage(
            senderKey = regularKey,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Doni",
            text = "Halo bang",
            origin = ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = fakeNowMs + 5_000L
        )
        repository.recordOrMerge(
            senderKey = importantKey,
            senderName = "Sinta",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            appLabel = "WhatsApp",
            category = ImportantCategory.KOMPLAIN,
            summary = "LCD rusak",
            incomingMessage = "Layar bergaris",
            timestamp = fakeNowMs + 2_000L
        )
        repository.recordMessage(
            senderKey = importantKey,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Sinta",
            text = "Layar bergaris",
            origin = ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = fakeNowMs + 2_000L
        )

        val threads = ImportantChatRepository.buildThreads(
            repository.allChats.first(),
            repository.allMessages.first()
        )
        assertEquals(2, threads.size)
        assertEquals(regularKey, threads[0].senderKey)
        assertFalse(threads[0].isImportant)
        assertEquals(0L, threads[0].primaryChatId)
        assertEquals(1, threads[0].unreadCount)

        assertEquals(importantKey, threads[1].senderKey)
        assertTrue(threads[1].isImportant)
        assertEquals(ImportantCategory.KOMPLAIN, threads[1].highestCategory)
    }

    @Test
    fun groupThread_keepsSingleThreadPerGroupAndDoesNotDedupeDifferentMembers() = runBlocking {
        val groupKey = ImportantChatRepository.buildGroupThreadKey(
            MessageFilterEngine.PKG_WHATSAPP,
            "Komunitas Servis"
        )
        val firstInserted = repository.recordMessage(
            senderKey = groupKey,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Komunitas Servis",
            text = "Siap",
            origin = ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = fakeNowMs + 10_000L,
            isGroup = true,
            memberSenderName = "Adi"
        )
        val secondInserted = repository.recordMessage(
            senderKey = groupKey,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Komunitas Servis",
            text = "Siap",
            origin = ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = fakeNowMs + 10_000L,
            isGroup = true,
            memberSenderName = "Beni"
        )
        val duplicateSameMember = repository.recordMessage(
            senderKey = groupKey,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Komunitas Servis",
            text = "Siap",
            origin = ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = fakeNowMs + 10_000L,
            isGroup = true,
            memberSenderName = "Adi"
        )

        assertTrue(firstInserted)
        assertTrue(secondInserted)
        assertFalse(duplicateSameMember)

        val msgs = repository.messagesForSender(groupKey).first()
        assertEquals(2, msgs.size)
        assertTrue(msgs.all { it.isGroup })
        assertEquals(setOf("Adi", "Beni"), msgs.map { it.memberSenderName }.toSet())

        val threads = ImportantChatRepository.buildThreads(emptyList(), repository.allMessages.first())
        assertEquals(1, threads.size)
        assertTrue(threads[0].isGroup)
        assertFalse(threads[0].isImportant)
        assertEquals("Komunitas Servis", threads[0].senderName)
        assertEquals(2, threads[0].unreadCount)
    }

    @Test
    fun pruneOldMessages_removesOlderThan30DaysAndKeepsRecent() = runBlocking {
        val senderKey = "com.whatsapp|sari"
        val dayMs = 24L * 60 * 60 * 1000L
        repository.recordMessage(
            senderKey, "com.whatsapp", "Sari", "Pesan 31 hari lalu",
            ChatMessageOrigin.CUSTOMER, sourceTimestampMs = fakeNowMs - (31L * dayMs)
        )
        repository.recordMessage(
            senderKey, "com.whatsapp", "Sari", "Pesan 2 hari lalu",
            ChatMessageOrigin.CUSTOMER, sourceTimestampMs = fakeNowMs - (2L * dayMs)
        )

        val deleted = repository.pruneOldMessages(nowMs = fakeNowMs)
        assertEquals(1, deleted)
        val remaining = repository.messagesForSender(senderKey).first()
        assertEquals(1, remaining.size)
        assertEquals("Pesan 2 hari lalu", remaining[0].text)
    }

    @Test
    fun backfillFromLogs_infersOriginSkipsSimulatedAndMarksRead() = runBlocking {
        val senderKey = "com.whatsapp|teguh"
        val logs = listOf(
            ReplyLogEntity(
                packageName = "com.whatsapp", appLabel = "WhatsApp", senderName = "Teguh",
                incomingMessage = "Tanya jam buka", replyMessage = "Buka jam 09.00",
                providerName = "Gemini", modelId = "gemini-2.5-flash", status = LogStatus.SENT.name,
                timestamp = fakeNowMs - 50_000L
            ),
            ReplyLogEntity(
                packageName = "com.whatsapp", appLabel = "WhatsApp", senderName = "Teguh",
                incomingMessage = "Owner ada?", replyMessage = "Diteruskan ke admin",
                providerName = "Owner", modelId = "handoff", status = LogStatus.SENT.name,
                timestamp = fakeNowMs - 30_000L
            ),
            ReplyLogEntity(
                packageName = "com.whatsapp", appLabel = "WhatsApp", senderName = "Teguh",
                incomingMessage = "Manual", replyMessage = "Bisa diambil sore",
                providerName = "Manual", modelId = "manual_reply", reason = "Balasan manual dari Chat Penting",
                status = LogStatus.SENT.name, timestamp = fakeNowMs - 10_000L
            ),
            ReplyLogEntity(
                packageName = "com.whatsapp", appLabel = "WhatsApp", senderName = "Teguh",
                incomingMessage = "Simulasi", replyMessage = "Abaikan",
                providerName = "Gemini", modelId = "gemini-2.5-flash", status = LogStatus.SENT.name,
                isSimulated = true, timestamp = fakeNowMs - 5_000L
            )
        )

        repository.backfillFromLogs(senderKey, "com.whatsapp", "Teguh", logs)
        val stored = repository.messagesForSender(senderKey).first()
        assertEquals(6, stored.size)
        assertTrue(stored.all { it.isRead })
        assertTrue(stored.any { it.origin == ChatMessageOrigin.BOT.name && it.text == "Buka jam 09.00" })
        assertTrue(stored.any { it.origin == ChatMessageOrigin.FIXED.name && it.text == "Diteruskan ke admin" })
        assertTrue(stored.any { it.origin == ChatMessageOrigin.ME.name && it.text == "Bisa diambil sore" })
        assertFalse(stored.any { it.text == "Simulasi" })
    }
}

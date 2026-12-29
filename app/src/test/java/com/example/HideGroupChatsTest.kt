package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.ImportantChatRepository
import com.example.data.ImportantChatThread
import com.example.model.ChatMessageOrigin
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.service.MessageFilterEngine
import com.example.service.OwnerHandoffManager
import com.example.ui.screens.ImportantChatScreen
import com.example.ui.theme.BalasAiTheme
import com.example.viewmodel.ChatListFilter
import com.example.viewmodel.MainViewModel
import com.example.viewmodel.ManualReplyUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HideGroupChatsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var repository: ImportantChatRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ImportantChatRepository(
            dao = database.importantChatDao(),
            messageDao = database.importantChatMessageDao()
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun groupThreadsRemainInDb_butAreExcludedFromAllFiltersSearchUnreadAndBadges() = runBlocking {
        val personalKey = OwnerHandoffManager.buildSenderKey(MessageFilterEngine.PKG_WHATSAPP, "Andi")
        val groupKey = ImportantChatRepository.buildGroupThreadKey(
            MessageFilterEngine.PKG_WHATSAPP,
            "Grup Teknisi"
        )

        repository.recordMessage(
            senderKey = personalKey,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Andi",
            text = "Halo, LCD ready?",
            origin = ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = 1_000L
        )
        repository.recordMessage(
            senderKey = groupKey,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Grup Teknisi",
            text = "Ada yang punya stok IC?",
            origin = ChatMessageOrigin.CUSTOMER,
            sourceTimestampMs = 2_000L,
            isGroup = true,
            memberSenderName = "Budi"
        )
        repository.recordOrMerge(
            senderKey = groupKey,
            senderName = "Grup Teknisi",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            appLabel = "WhatsApp",
            category = ImportantCategory.MENDESAK,
            summary = "Pesan penting di grup",
            incomingMessage = "Ada yang punya stok IC?",
            timestamp = 2_000L
        )
        repository.recordOrMerge(
            senderKey = personalKey,
            senderName = "Andi",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            appLabel = "WhatsApp",
            category = ImportantCategory.CEK_HARGA,
            summary = "Tanya harga LCD",
            incomingMessage = "Halo, LCD ready?",
            timestamp = 1_000L
        )

        val chats = repository.allChats.first()
        val messages = repository.allMessages.first()
        val allThreads = ImportantChatRepository.buildThreads(chats, messages)

        // Group messages and threads remain preserved in database / repository
        assertEquals(2, messages.size)
        assertTrue(allThreads.any { it.isGroup && it.senderKey == groupKey })

        // ViewModel filter hides group across ALL, UNREAD, IMPORTANT and search
        ChatListFilter.entries.forEach { filter ->
            val filtered = MainViewModel.filterThreadsForChatList(
                threads = allThreads,
                listFilter = filter,
                query = ""
            )
            assertEquals(1, filtered.size)
            assertEquals(personalKey, filtered.first().senderKey)
            assertFalse(filtered.any { it.isGroup })
        }

        val searchGroupResult = MainViewModel.filterThreadsForChatList(
            threads = allThreads,
            listFilter = ChatListFilter.ALL,
            query = "Grup Teknisi"
        )
        assertTrue(searchGroupResult.isEmpty())

        val searchMemberResult = MainViewModel.filterThreadsForChatList(
            threads = allThreads,
            listFilter = ChatListFilter.ALL,
            query = "Budi"
        )
        assertTrue(searchMemberResult.isEmpty())

        // Unread count and unresolved important badge count exclude group chats
        assertEquals(1, MainViewModel.countUnreadNonGroupChats(allThreads))
        assertEquals(1, MainViewModel.countUnresolvedNonGroupImportant(chats, messages))
    }

    @Test
    fun importantChatScreen_removesGroupChipAndNeverRendersGroupThread() {
        val personalThread = ImportantChatThread(
            senderKey = "com.whatsapp|andi",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Andi Servis",
            appLabel = "WhatsApp",
            primaryChatId = 1L,
            highestCategory = ImportantCategory.CEK_STATUS,
            summary = "Cek unit",
            status = ImportantChatStatus.BARU,
            lastMessagePreview = "Unit sudah selesai?",
            lastMessageOrigin = ChatMessageOrigin.CUSTOMER,
            lastTimestamp = 1_760_000_000_000L,
            unreadCount = 1,
            totalMessageCount = 1,
            originalMessageFallback = "Unit sudah selesai?",
            isImportant = true,
            isGroup = false
        )
        val groupThread = ImportantChatThread(
            senderKey = "com.whatsapp|grp:komunitas",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Komunitas Teknisi",
            appLabel = "WhatsApp",
            primaryChatId = 2L,
            highestCategory = ImportantCategory.MENDESAK,
            summary = "Diskusi grup",
            status = ImportantChatStatus.BARU,
            lastMessagePreview = "Info stok baterai",
            lastMessageOrigin = ChatMessageOrigin.CUSTOMER,
            lastTimestamp = 1_760_000_010_000L,
            unreadCount = 4,
            totalMessageCount = 4,
            originalMessageFallback = "Info stok baterai",
            isImportant = true,
            isGroup = true,
            lastMessageSenderName = "Riko"
        )

        composeRule.setContent {
            BalasAiTheme {
                ImportantChatScreen(
                    threads = listOf(groupThread, personalThread),
                    allThreadsCount = 1,
                    unresolvedCount = 1,
                    unreadChatsCount = 1,
                    pausedSenderKeys = emptySet(),
                    selectedFilter = ChatListFilter.ALL,
                    searchQuery = "",
                    activeRoomThread = null,
                    activeRoomMessages = emptyList(),
                    manualReplyState = ManualReplyUiState(),
                    pendingOpenChatId = null,
                    onSelectFilter = {},
                    onSearchChange = {},
                    onOpenRoom = {},
                    onOpenRoomByChatId = {},
                    onCloseRoom = {},
                    onConsumePendingOpenChat = {},
                    onManualReplyIntentChange = {},
                    onSelectManualReplyStyle = {},
                    onManualReplyDraftChange = {},
                    onGenerateManualReplyDraft = {},
                    onSendManualReply = {},
                    onOpenAndPasteRoom = { _, _ -> },
                    onMarkRoomDone = {},
                    onResumeBot = { _, _ -> },
                    onDeleteRoom = {},
                    onInfoMessage = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat_filter_all").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_filter_unread").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_filter_important").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_filter_group").assertDoesNotExist()

        composeRule.onNodeWithText("Andi Servis").assertIsDisplayed()
        composeRule.onNodeWithText("Komunitas Teknisi").assertDoesNotExist()
        composeRule.onNodeWithText("1 belum dibaca · 1 obrolan").assertIsDisplayed()
    }
}

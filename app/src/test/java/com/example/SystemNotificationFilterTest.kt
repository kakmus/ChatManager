package com.example

import android.app.Notification
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.example.data.ImportantChatEntity
import com.example.data.ImportantChatThread
import com.example.model.ChatMessageOrigin
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.service.MessageFilterEngine
import com.example.service.WhatsAppNotificationListenerService
import com.example.ui.screens.ImportantChatScreen
import com.example.ui.theme.BalasAiTheme
import com.example.viewmodel.ChatListFilter
import com.example.viewmodel.MainViewModel
import com.example.viewmodel.ManualReplyUiState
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
class SystemNotificationFilterTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun isSystemNotification_detectsFlagsCategoriesAndExactTitlesWithoutMessagingStyle() {
        val ongoing = Notification().apply {
            flags = Notification.FLAG_ONGOING_EVENT
        }
        assertTrue(WhatsAppNotificationListenerService.isSystemNotification(ongoing, "Budi", true))

        val foreground = Notification().apply {
            flags = Notification.FLAG_FOREGROUND_SERVICE
        }
        assertTrue(WhatsAppNotificationListenerService.isSystemNotification(foreground, "Budi", true))

        listOf(
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_SYSTEM,
            Notification.CATEGORY_STATUS
        ).forEach { cat ->
            val catNotif = Notification().apply { category = cat }
            assertTrue(
                "Category $cat should be detected as system",
                WhatsAppNotificationListenerService.isSystemNotification(catNotif, "Budi", true)
            )
        }

        listOf("WhatsApp", "WhatsApp Business", "WA Business", "WhatsApp Web", " whatsapp web ").forEach { title ->
            val plain = Notification()
            assertTrue(
                "Title '$title' without MessagingStyle should be system",
                WhatsAppNotificationListenerService.isSystemNotification(plain, title, false)
            )
            assertFalse(
                "Title '$title' WITH MessagingStyle should NOT be treated as system solely by title",
                WhatsAppNotificationListenerService.isSystemNotification(plain, title, true)
            )
        }
    }

    @Test
    fun isSystemNotification_keepsCustomerMessagesMentioningCadanganOrBackup() {
        val notif = NotificationCompat.Builder(context, "test")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Rina")
            .setContentText("Kak bisa bantu backup dan cadangan chat sebelum servis?")
            .build()

        assertFalse(
            WhatsAppNotificationListenerService.isSystemNotification(
                notification = notif,
                rawTitle = "Rina",
                hasMessagingStyle = false
            )
        )
        assertFalse(
            WhatsAppNotificationListenerService.isSystemNotification(
                notification = notif,
                rawTitle = "Admin WhatsApp",
                hasMessagingStyle = false
            )
        )
        assertFalse(MessageFilterEngine.isSystemNotificationTitle("Admin WhatsApp"))
    }

    @Test
    fun storedSystemThreads_areHiddenFromListCountsAndScreen() {
        val normalThread = ImportantChatThread(
            senderKey = "com.whatsapp|rina",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Rina",
            appLabel = "WhatsApp",
            primaryChatId = 1L,
            highestCategory = ImportantCategory.CEK_STATUS,
            summary = "Tanya backup",
            status = ImportantChatStatus.BARU,
            lastMessagePreview = "Bisa bantu cadangan data?",
            lastMessageOrigin = ChatMessageOrigin.CUSTOMER,
            lastTimestamp = 1_760_000_000_000L,
            unreadCount = 1,
            totalMessageCount = 1,
            originalMessageFallback = "Bisa bantu cadangan data?",
            isImportant = true
        )
        val systemThreads = listOf("WhatsApp", "WhatsApp Business", "WA Business", "WhatsApp Web")
            .mapIndexed { index, title ->
                normalThread.copy(
                    senderKey = "com.whatsapp|sys_$index",
                    senderName = title,
                    primaryChatId = (index + 2).toLong(),
                    lastMessagePreview = "Memeriksa pesan baru",
                    unreadCount = 2
                )
            }

        val all = systemThreads + normalThread
        val filtered = MainViewModel.filterThreadsForChatList(
            threads = all,
            listFilter = ChatListFilter.ALL,
            query = ""
        )
        assertEquals(1, filtered.size)
        assertEquals("Rina", filtered.first().senderName)
        assertEquals(1, MainViewModel.countUnreadNonGroupChats(all))

        val chats = listOf(
            ImportantChatEntity(
                id = 1L, senderKey = "com.whatsapp|rina", timestamp = 1_000L,
                senderName = "Rina", packageName = MessageFilterEngine.PKG_WHATSAPP,
                appLabel = "WhatsApp", category = ImportantCategory.CEK_STATUS.name,
                summary = "Backup", originalMessage = "Backup", status = ImportantChatStatus.BARU.name
            ),
            ImportantChatEntity(
                id = 2L, senderKey = "com.whatsapp|whatsapp", timestamp = 2_000L,
                senderName = "WhatsApp", packageName = MessageFilterEngine.PKG_WHATSAPP,
                appLabel = "WhatsApp", category = ImportantCategory.LAINNYA.name,
                summary = "Sistem", originalMessage = "Pencadangan", status = ImportantChatStatus.BARU.name
            )
        )
        assertEquals(1, MainViewModel.countUnresolvedNonGroupImportant(chats, emptyList()))

        composeRule.setContent {
            BalasAiTheme {
                ImportantChatScreen(
                    threads = all,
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

        composeRule.onNodeWithText("Rina").assertIsDisplayed()
        composeRule.onNodeWithText("WhatsApp").assertDoesNotExist()
        composeRule.onNodeWithText("WhatsApp Business").assertDoesNotExist()
        composeRule.onNodeWithText("WA Business").assertDoesNotExist()
        composeRule.onNodeWithText("WhatsApp Web").assertDoesNotExist()
    }
}

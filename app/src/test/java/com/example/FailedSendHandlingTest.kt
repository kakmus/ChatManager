package com.example

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.service.ManualReplyHelper
import com.example.service.MessageFilterEngine
import com.example.service.OpenPasteTarget
import com.example.service.OwnerAlertNotifier
import com.example.service.OwnerHandoffManager
import com.example.service.ReplyActionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FailedSendHandlingTest {

    private lateinit var context: Context
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        ShadowToast.reset()
    }

    @Test
    fun buildWhatsAppOpenIntent_encodesPrefillTextAndStripsAdminTags() {
        val raw = "Halo Kak, unit siap diambil.\n[ADMIN|CEK_STATUS|Siap]"
        val intent = ManualReplyHelper.buildWhatsAppOpenIntent(
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            phoneNumber = "0812-3456-7890",
            packageManager = context.packageManager,
            prefillText = raw
        )

        assertNotNull(intent)
        assertEquals(Intent.ACTION_VIEW, intent?.action)
        val uriString = intent?.data?.toString().orEmpty()
        assertTrue(uriString.startsWith("https://wa.me/6281234567890?text="))
        assertFalse(uriString.contains("ADMIN"))
        assertEquals("Halo Kak, unit siap diambil.", Uri.parse(uriString).getQueryParameter("text"))
    }

    @Test
    fun copyToClipboard_stripsAdminTags() {
        val copied = ManualReplyHelper.copyToClipboard(
            context,
            "Siap Kak, sedang kami proses.\n[ADMIN|KOMPLAIN|Menunggu part"
        )
        assertTrue(copied)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val actual = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertEquals("Siap Kak, sedang kami proses.", actual)
    }

    @Test
    fun replyActionStore_storesAndRetrievesContentIntentAndClearsIt() {
        val store = ReplyActionStore()
        val pi = PendingIntent.getActivity(
            context,
            501,
            Intent("com.example.OPEN_WA_CHAT"),
            PendingIntent.FLAG_IMMUTABLE
        )

        store.putContentIntent(
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "  Budi   Santoso ",
            contentIntent = pi
        )

        assertEquals(pi, store.getContentIntent(MessageFilterEngine.PKG_WHATSAPP, "budi santoso"))
        store.clear()
        assertNull(store.getContentIntent(MessageFilterEngine.PKG_WHATSAPP, "Budi Santoso"))
    }

    @Test
    fun notifySendFailed_postsNotificationWithAliasAndActivityPendingIntent() {
        shadowOf(context.applicationContext as Application)
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val senderKey = OwnerHandoffManager.buildSenderKey(MessageFilterEngine.PKG_WHATSAPP, "081234567890")
        OwnerAlertNotifier.notifySendFailed(
            context = context,
            senderKey = senderKey,
            displayName = "Pak Budi VIP",
            rawSenderName = "081234567890",
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            replyText = "Halo Pak Budi, silakan diambil.\n[ADMIN|CEK_STATUS|Siap]",
            reason = "RemoteInput gagal"
        )

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notifId = OwnerAlertNotifier.notificationIdForSendFailed(senderKey)
        assertNotEquals(OwnerAlertNotifier.notificationIdForSender(senderKey), notifId)

        val posted = shadowOf(nm).getNotification(notifId)
        assertNotNull(posted)
        assertEquals("Gagal kirim ke Pak Budi VIP", posted.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(1, posted.actions.size)
        val action = posted.actions[0]
        assertEquals("Buka & tempel", action.title.toString())
        assertTrue(shadowOf(action.actionIntent).isActivity)

        val savedIntent = shadowOf(action.actionIntent).savedIntent
        assertTrue(savedIntent.getBooleanExtra(OwnerAlertNotifier.EXTRA_OPEN_AND_PASTE, false))
        assertEquals("081234567890", savedIntent.getStringExtra(OwnerAlertNotifier.EXTRA_PASTE_SENDER))
        assertEquals("Halo Pak Budi, silakan diambil.", savedIntent.getStringExtra(OwnerAlertNotifier.EXTRA_PASTE_TEXT))
        assertEquals(notifId, savedIntent.getIntExtra(OwnerAlertNotifier.EXTRA_PASTE_NOTIFICATION_ID, 0))
    }

    @Test
    fun openAndPasteReply_phoneNumber_copiesStrippedTextAndOpensWaMePrefilled() {
        val store = ReplyActionStore()
        val result = ManualReplyHelper.openAndPasteReply(
            activityContext = activity,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "0812-3456-7890",
            replyText = "Baik Kak, pesanan sudah siap. [ADMIN|PESANAN|Siap]",
            replyActionStore = store
        )

        assertTrue(result.copied)
        assertEquals(OpenPasteTarget.WA_ME_PREFILLED, result.target)
        assertEquals("Baik Kak, pesanan sudah siap.", result.cleanText)

        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("Baik Kak, pesanan sudah siap.", clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        val started = shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://wa.me/6281234567890", started.data?.toString()?.substringBefore("?"))
        assertEquals("Baik Kak, pesanan sudah siap.", started.data?.getQueryParameter("text"))
        assertEquals("Teks disalin, tempel lalu kirim", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun openAndPasteReply_nameOnlyWithContentIntent_sendsContentIntentAndCopies() {
        val store = ReplyActionStore()
        val chatIntent = Intent("com.example.CHAT_ROOM")
        val pi = PendingIntent.getActivity(
            activity,
            701,
            chatIntent,
            PendingIntent.FLAG_IMMUTABLE
        )
        store.putContentIntent(MessageFilterEngine.PKG_WHATSAPP, "Siti Rahma", pi)

        val result = ManualReplyHelper.openAndPasteReply(
            activityContext = activity,
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            senderName = "Siti Rahma",
            replyText = "Halo Kak Siti.\n[ADMIN|LAINNYA|Info]",
            replyActionStore = store
        )

        assertTrue(result.copied)
        assertEquals(OpenPasteTarget.CONTENT_INTENT, result.target)
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("Halo Kak Siti.", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertEquals("Teks disalin, tempel lalu kirim", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun openAndPasteReply_nameOnlyWithoutContentIntent_fallsBackToWhatsAppLaunch() {
        val shadowPm = shadowOf(activity.packageManager)
        val waPackage = MessageFilterEngine.PKG_WHATSAPP
        val waActivityInfo = ActivityInfo().apply {
            packageName = waPackage
            name = "$waPackage.Main"
            applicationInfo = ApplicationInfo().apply { packageName = waPackage }
        }
        val packageInfo = PackageInfo().apply {
            packageName = waPackage
            applicationInfo = waActivityInfo.applicationInfo
            activities = arrayOf(waActivityInfo)
        }
        shadowPm.installPackage(packageInfo)
        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(waPackage)
        }
        shadowPm.addResolveInfoForIntent(
            launchIntent,
            ResolveInfo().apply { activityInfo = waActivityInfo }
        )

        val store = ReplyActionStore()
        val result = ManualReplyHelper.openAndPasteReply(
            activityContext = activity,
            packageName = waPackage,
            senderName = "Siti Tanpa Intent",
            replyText = "Terima kasih Kak. [ADMIN|SELESAI|OK]",
            replyActionStore = store
        )

        assertTrue(result.copied)
        assertEquals(OpenPasteTarget.WHATSAPP_APP, result.target)
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("Terima kasih Kak.", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        val started = shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(waPackage, started.`package` ?: started.component?.packageName)
        assertEquals("Teks disalin, tempel lalu kirim", ShadowToast.getTextOfLatestToast())
    }
}

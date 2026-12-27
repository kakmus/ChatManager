package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.AiProvider
import com.example.model.ImportantCategory

/**
 * Mengirim notifikasi peringatan ke pemilik HP:
 * - Channel berbunyi (IMPORTANCE_HIGH) untuk error API key serta kategori MENDESAK dan KOMPLAIN.
 * - Channel senyap (IMPORTANCE_LOW, tanpa suara/getar) untuk kategori Chat Penting lainnya.
 */
object OwnerAlertNotifier {

    const val CHANNEL_ID = "balasai_owner_alerts"
    const val CHANNEL_ID_SILENT = "balasai_important_silent"
    const val CHANNEL_ID_MANUAL = "balasai_manual_inbox"
    private const val CHANNEL_NAME = "Peringatan BalasAI"
    private const val CHANNEL_DESC = "Pemberitahuan penting (Mendesak, Komplain) dan masalah API key AI."
    private const val CHANNEL_SILENT_NAME = "Chat Penting (Senyap)"
    private const val CHANNEL_SILENT_DESC = "Pemberitahuan Chat Penting tanpa suara selain Mendesak dan Komplain."
    private const val CHANNEL_MANUAL_NAME = "Pesan Masuk (Mode Manual)"
    private const val CHANNEL_MANUAL_DESC = "Notifikasi pesan baru saat Mode Balasan berada di Mode Manual."
    private const val NOTIF_ID_FAILOVER = 4201
    private const val NOTIF_ID_ALL_FAILED = 4202

    const val EXTRA_OPEN_TAB = "extra_open_tab"
    const val EXTRA_OPEN_IMPORTANT_CHAT_ID = "extra_open_important_chat_id"
    const val TAB_IMPORTANT = "IMPORTANT"

    const val EXTRA_OPEN_AND_PASTE = "extra_open_and_paste"
    const val EXTRA_PASTE_PACKAGE = "extra_paste_package"
    const val EXTRA_PASTE_SENDER = "extra_paste_sender"
    const val EXTRA_PASTE_TEXT = "extra_paste_text"
    const val EXTRA_PASTE_NOTIFICATION_ID = "extra_paste_notification_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val urgentChannel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = CHANNEL_DESC
                }
                manager.createNotificationChannel(urgentChannel)
            }
            if (manager.getNotificationChannel(CHANNEL_ID_SILENT) == null) {
                val silentChannel = NotificationChannel(
                    CHANNEL_ID_SILENT,
                    CHANNEL_SILENT_NAME,
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = CHANNEL_SILENT_DESC
                    setSound(null, null)
                    enableVibration(false)
                }
                manager.createNotificationChannel(silentChannel)
            }
            if (manager.getNotificationChannel(CHANNEL_ID_MANUAL) == null) {
                val manualChannel = NotificationChannel(
                    CHANNEL_ID_MANUAL,
                    CHANNEL_MANUAL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = CHANNEL_MANUAL_DESC
                }
                manager.createNotificationChannel(manualChannel)
            }
        }
    }

    fun channelIdForCategory(category: ImportantCategory): String =
        if (category.soundAlert) CHANNEL_ID else CHANNEL_ID_SILENT

    fun notificationIdForSender(senderKey: String): Int =
        4300 + (senderKey.hashCode() and 0x0FFF)

    fun notificationIdForSendFailed(senderKey: String): Int =
        8400 + (senderKey.hashCode() and 0x0FFF)

    fun notifyBackupUsed(
        context: Context,
        senderName: String,
        primaryProvider: AiProvider,
        backupProvider: AiProvider,
        isKeyOrQuotaIssue: Boolean
    ) {
        val title = if (isKeyOrQuotaIssue) {
            "Cek API key / kuota AI"
        } else {
            "BalasAI beralih ke key cadangan"
        }
        val text = "Key utama (${primaryProvider.shortName}) gagal, balasan ke $senderName dikirim lewat cadangan (${backupProvider.shortName})."
        post(context, NOTIF_ID_FAILOVER, title, text)
    }

    fun notifyAllFailed(
        context: Context,
        senderName: String,
        errorSummary: String,
        isKeyOrQuotaIssue: Boolean
    ) {
        val safeSummary = ReplyFailoverExecutor.sanitizeErrorSummary(errorSummary)
        val title = if (isKeyOrQuotaIssue) {
            "Cek API key / kuota AI"
        } else {
            "BalasAI gagal membalas $senderName"
        }
        val text = "BalasAI gagal membalas $senderName: $safeSummary"
        post(context, NOTIF_ID_ALL_FAILED, title, text)
    }

    fun notifyOwnerHandoff(
        context: Context,
        senderKey: String,
        senderName: String,
        incomingMessage: String,
        pauseMinutes: Int,
        category: ImportantCategory = ImportantCategory.CARI_ADMIN,
        chatId: Long = 0L,
        isPaused: Boolean = true,
        messageCount: Int = 1,
        summary: String = ""
    ) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notifId = notificationIdForSender(senderKey)
        val channelId = channelIdForCategory(category)
        val isUrgent = category.soundAlert

        val previewMsg = incomingMessage.lines().lastOrNull { it.isNotBlank() }
            .orEmpty()
            .replace(Regex("[\\r\\n]+"), " ")
            .trim()
            .take(240)
            .ifBlank { incomingMessage.trim().take(240) }
        val countSuffix = if (messageCount > 1) " ($messageCount pesan)" else ""
        val title = "[${category.label}] $senderName$countSuffix"

        val body = buildString {
            if (summary.isNotBlank()) {
                append(summary.trim())
                append("\n")
            }
            append(previewMsg)
            if (isPaused) {
                append("\n(Bot dijeda $pauseMinutes menit untuk pengirim ini)")
            }
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_IMPORTANT)
            if (chatId > 0L) {
                putExtra(EXTRA_OPEN_IMPORTANT_CHAT_ID, chatId)
            }
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_balasai)
            .setContentTitle(title)
            .setContentText(previewMsg)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (isUrgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_LOW)
            .setSilent(!isUrgent)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)

        if (isPaused) {
            val resumeIntent = Intent(context, OwnerHandoffActionReceiver::class.java).apply {
                action = OwnerHandoffActionReceiver.ACTION_RESUME_SENDER
                putExtra(OwnerHandoffActionReceiver.EXTRA_SENDER_KEY, senderKey)
                putExtra(OwnerHandoffActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
            }
            val resumePendingIntent = PendingIntent.getBroadcast(
                context,
                notifId,
                resumeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Aktifkan lagi", resumePendingIntent)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    /**
     * Notifikasi pesan baru pada Mode Manual, digabung per pengirim memakai
     * notificationIdForSender(senderKey). Mengetuk membuka ruang chat di Chat Penting.
     */
    fun notifyManualIncoming(
        context: Context,
        senderKey: String,
        senderName: String,
        incomingMessage: String,
        category: ImportantCategory = ImportantCategory.LAINNYA,
        chatId: Long = 0L,
        messageCount: Int = 1
    ) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notifId = notificationIdForSender(senderKey)
        val isUrgent = category.soundAlert
        val channelId = if (isUrgent) CHANNEL_ID else CHANNEL_ID_MANUAL
        val previewMsg = incomingMessage.lines().lastOrNull { it.isNotBlank() }
            .orEmpty()
            .replace(Regex("[\\r\\n]+"), " ")
            .trim()
            .take(240)
            .ifBlank { incomingMessage.trim().take(240) }
        val countSuffix = if (messageCount > 1) " ($messageCount pesan)" else ""
        val title = if (isUrgent) {
            "[${category.label}] $senderName$countSuffix"
        } else {
            "$senderName$countSuffix · MODE MANUAL"
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_IMPORTANT)
            if (chatId > 0L) {
                putExtra(EXTRA_OPEN_IMPORTANT_CHAT_ID, chatId)
            }
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_balasai)
            .setContentTitle(title)
            .setContentText(previewMsg)
            .setStyle(NotificationCompat.BigTextStyle().bigText(previewMsg))
            .setPriority(if (isUrgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    /**
     * Menampilkan notifikasi "Gagal kirim ke [alias/pengirim]" dengan tombol "Buka & tempel"
     * yang membuka MainActivity (Activity, bukan background receiver) agar penyalinan clipboard
     * aman di Android 10+.
     */
    fun notifySendFailed(
        context: Context,
        senderKey: String,
        displayName: String,
        rawSenderName: String,
        packageName: String,
        replyText: String,
        reason: String = ""
    ) {
        val cleanReply = OwnerHandoffManager.stripAdminTagsOnly(replyText)
        if (cleanReply.isBlank()) return

        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notifId = notificationIdForSendFailed(senderKey)
        val safeDisplayName = displayName.ifBlank { rawSenderName }.ifBlank { "Kontak" }
        val title = context.getString(R.string.failed_send_notif_title, safeDisplayName)
        val actionLabel = context.getString(R.string.failed_send_open_and_paste)
        val preview = cleanReply.replace(Regex("[\\r\\n]+"), " ").trim().take(240)
        val body = buildString {
            append(preview)
            if (reason.isNotBlank()) {
                append("\n")
                append(reason.trim())
            }
        }

        val openAndPasteIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_AND_PASTE, true)
            putExtra(EXTRA_PASTE_PACKAGE, packageName)
            putExtra(EXTRA_PASTE_SENDER, rawSenderName)
            putExtra(EXTRA_PASTE_TEXT, cleanReply)
            putExtra(EXTRA_PASTE_NOTIFICATION_ID, notifId)
        }
        val openAndPastePendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openAndPasteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_balasai)
            .setContentTitle(title)
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAndPastePendingIntent)
            .addAction(0, actionLabel, openAndPastePendingIntent)

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }

    private fun post(
        context: Context,
        notificationId: Int,
        title: String,
        text: String
    ) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_balasai)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}

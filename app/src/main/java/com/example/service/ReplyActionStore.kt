package com.example.service

import android.app.Notification
import android.app.PendingIntent
import java.util.concurrent.ConcurrentHashMap

data class StoredReplyAction(
    val action: Notification.Action,
    val capturedAtMs: Long,
    val phoneNumber: String? = null,
    val contentIntent: PendingIntent? = null
)

/**
 * Menyimpan aksi balas cepat (RemoteInput) terakhir dan contentIntent notifikasi asli
 * per pengirim di memori. Dipakai saat admin menekan "Balas" di tab Chat Penting
 * atau "Buka & tempel" saat balasan gagal kirim.
 */
class ReplyActionStore(
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val actionsBySender = ConcurrentHashMap<String, StoredReplyAction>()
    private val phoneBySender = ConcurrentHashMap<String, String>()
    private val contentIntentBySender = ConcurrentHashMap<String, PendingIntent>()

    fun put(
        packageName: String,
        senderName: String,
        action: Notification.Action,
        phoneNumber: String? = null,
        contentIntent: PendingIntent? = null
    ) {
        val key = OwnerHandoffManager.buildSenderKey(packageName, senderName)
        val cleanPhone = ManualReplyHelper.extractPhoneNumberForWhatsApp(phoneNumber)
            ?: ManualReplyHelper.extractPhoneNumberForWhatsApp(senderName)
        if (!cleanPhone.isNullOrBlank()) {
            phoneBySender[key] = cleanPhone
        }
        if (contentIntent != null) {
            contentIntentBySender[key] = contentIntent
        }
        actionsBySender[key] = StoredReplyAction(
            action = action,
            capturedAtMs = clock(),
            phoneNumber = cleanPhone ?: phoneBySender[key],
            contentIntent = contentIntent ?: contentIntentBySender[key]
        )
    }

    fun putContentIntent(
        packageName: String,
        senderName: String,
        contentIntent: PendingIntent?,
        phoneNumber: String? = null
    ) {
        val key = OwnerHandoffManager.buildSenderKey(packageName, senderName)
        val cleanPhone = ManualReplyHelper.extractPhoneNumberForWhatsApp(phoneNumber)
            ?: ManualReplyHelper.extractPhoneNumberForWhatsApp(senderName)
        if (!cleanPhone.isNullOrBlank()) {
            phoneBySender[key] = cleanPhone
        }
        if (contentIntent != null) {
            contentIntentBySender[key] = contentIntent
        }
    }

    fun get(packageName: String, senderName: String): StoredReplyAction? {
        val key = OwnerHandoffManager.buildSenderKey(packageName, senderName)
        return actionsBySender[key]
    }

    fun getPhoneNumber(packageName: String, senderName: String): String? {
        val key = OwnerHandoffManager.buildSenderKey(packageName, senderName)
        return phoneBySender[key]
            ?: actionsBySender[key]?.phoneNumber
            ?: ManualReplyHelper.extractPhoneNumberForWhatsApp(senderName)
    }

    fun getContentIntent(packageName: String, senderName: String): PendingIntent? {
        val key = OwnerHandoffManager.buildSenderKey(packageName, senderName)
        return contentIntentBySender[key] ?: actionsBySender[key]?.contentIntent
    }

    fun hasAction(packageName: String, senderName: String): Boolean =
        get(packageName, senderName) != null

    fun remove(packageName: String, senderName: String) {
        val key = OwnerHandoffManager.buildSenderKey(packageName, senderName)
        actionsBySender.remove(key)
    }

    fun clear() {
        actionsBySender.clear()
        phoneBySender.clear()
        contentIntentBySender.clear()
    }
}

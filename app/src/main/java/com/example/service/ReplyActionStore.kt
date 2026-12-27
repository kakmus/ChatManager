package com.example.service

import android.app.Notification
import java.util.concurrent.ConcurrentHashMap

data class StoredReplyAction(
    val action: Notification.Action,
    val capturedAtMs: Long,
    val phoneNumber: String? = null
)

/**
 * Menyimpan aksi balas cepat (RemoteInput) terakhir per pengirim di memori.
 * Tidak mengubah alur balasan otomatis; dipakai saat admin menekan "Balas"
 * di tab Chat Penting.
 */
class ReplyActionStore(
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val actionsBySender = ConcurrentHashMap<String, StoredReplyAction>()
    private val phoneBySender = ConcurrentHashMap<String, String>()

    fun put(
        packageName: String,
        senderName: String,
        action: Notification.Action,
        phoneNumber: String? = null
    ) {
        val key = OwnerHandoffManager.buildSenderKey(packageName, senderName)
        val cleanPhone = ManualReplyHelper.extractPhoneNumberForWhatsApp(phoneNumber)
            ?: ManualReplyHelper.extractPhoneNumberForWhatsApp(senderName)
        if (!cleanPhone.isNullOrBlank()) {
            phoneBySender[key] = cleanPhone
        }
        actionsBySender[key] = StoredReplyAction(
            action = action,
            capturedAtMs = clock(),
            phoneNumber = cleanPhone ?: phoneBySender[key]
        )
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

    fun hasAction(packageName: String, senderName: String): Boolean =
        get(packageName, senderName) != null

    fun remove(packageName: String, senderName: String) {
        val key = OwnerHandoffManager.buildSenderKey(packageName, senderName)
        actionsBySender.remove(key)
    }

    fun clear() {
        actionsBySender.clear()
        phoneBySender.clear()
    }
}

package com.example

import com.example.data.CustomRulesManager
import com.example.model.ImportantCategory
import com.example.model.ReplyLength
import com.example.service.IncomingMessageClassifier
import com.example.service.MediaInspectionResult
import com.example.service.MediaKind
import com.example.service.MediaReplyCooldownTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LostReceiptAndMediaTest {

    @Test
    fun lostReceiptPhrases_areDetectedAsWholePhrases() {
        assertTrue(IncomingMessageClassifier.isLostReceipt("Kak, struk hilang nih gimana ya?"))
        assertTrue(IncomingMessageClassifier.isLostReceipt("kode hilang pak"))
        assertTrue(IncomingMessageClassifier.isLostReceipt("Maaf nota hilang"))
        assertTrue(IncomingMessageClassifier.isLostReceipt("gak ada struk kak"))
        assertTrue(IncomingMessageClassifier.isLostReceipt("saya lupa kode servisnya"))
        assertTrue(IncomingMessageClassifier.isLostReceipt("tidak ada nota di dompet"))

        assertFalse(IncomingMessageClassifier.isLostReceipt("Cek status SRV-1797931190"))
        assertFalse(IncomingMessageClassifier.isLostReceipt("Harga LCD Poco x3 berapa?"))
        assertTrue(
            IncomingMessageClassifier.LOST_RECEIPT_REPLY_TEXT.contains("nama dan tipe HP", ignoreCase = true)
        )
    }

    @Test
    fun mediaWithoutCaption_detectsPhotoVideoVoiceAndDocument() {
        val photo = IncomingMessageClassifier.inspectMessage("📷 Foto")
        assertTrue(photo is MediaInspectionResult.MediaOnly)
        assertEquals(setOf(MediaKind.PHOTO), (photo as MediaInspectionResult.MediaOnly).kinds)

        val photoEmojiOnly = IncomingMessageClassifier.inspectMessage("📷")
        assertTrue(photoEmojiOnly is MediaInspectionResult.MediaOnly)

        val video = IncomingMessageClassifier.inspectMessage("🎥 Video (0:15)")
        assertTrue(video is MediaInspectionResult.MediaOnly)
        assertEquals(setOf(MediaKind.VIDEO), (video as MediaInspectionResult.MediaOnly).kinds)

        val voice = IncomingMessageClassifier.inspectMessage("🎤 Pesan suara (0:08)")
        assertTrue(voice is MediaInspectionResult.MediaOnly)
        assertEquals(setOf(MediaKind.VOICE), (voice as MediaInspectionResult.MediaOnly).kinds)

        val doc = IncomingMessageClassifier.inspectMessage("📄 nota_servis.pdf (2 halaman)")
        assertTrue(doc is MediaInspectionResult.MediaOnly)
        assertEquals(setOf(MediaKind.DOCUMENT), (doc as MediaInspectionResult.MediaOnly).kinds)

        // Beberapa media berurutan digabung menjadi satu batch MediaOnly
        val consecutive = IncomingMessageClassifier.inspectMessage("📷 Foto\n📷 Foto\n🎥 Video (0:10)")
        assertTrue(consecutive is MediaInspectionResult.MediaOnly)
        val batch = consecutive as MediaInspectionResult.MediaOnly
        assertEquals(3, batch.count)
        assertEquals(setOf(MediaKind.PHOTO, MediaKind.VIDEO), batch.kinds)

        assertTrue(
            IncomingMessageClassifier.MEDIA_ONLY_REPLY_TEXT.contains("Fotonya/filenya sudah masuk", ignoreCase = true)
        )
        assertTrue(
            IncomingMessageClassifier.MEDIA_ONLY_REPLY_TEXT.contains("SRV-", ignoreCase = true)
        )
    }

    @Test
    fun mimeDecoration_capturesSilentMediaAndAvoidsDuplicateMarkers() {
        assertEquals("[Foto]", IncomingMessageClassifier.decorateMessageWithMime("", "image/jpeg", true))
        assertEquals("[Video]", IncomingMessageClassifier.decorateMessageWithMime("", "video/mp4", true))
        assertEquals("[Pesan suara]", IncomingMessageClassifier.decorateMessageWithMime("", "audio/ogg", true))
        assertEquals("[Dokumen]", IncomingMessageClassifier.decorateMessageWithMime("", "application/pdf", true))
        assertEquals(
            "[Foto] Ini retaknya",
            IncomingMessageClassifier.decorateMessageWithMime("Ini retaknya", "image/jpeg", true)
        )
        assertEquals(
            "📷 Ini retaknya",
            IncomingMessageClassifier.decorateMessageWithMime("📷 Ini retaknya", "image/jpeg", true)
        )
        assertEquals(
            "Halo kak",
            IncomingMessageClassifier.decorateMessageWithMime("Halo kak", null, false)
        )
    }

    @Test
    fun mediaWithCaption_extractsCaption_forbidsClaimingVisualAccess_andComposesPrompt() {
        val singleLine = IncomingMessageClassifier.inspectMessage("📷 Ini HP saya sudah jadi belum?")
        assertTrue(singleLine is MediaInspectionResult.MediaWithCaption)
        val withCaption = singleLine as MediaInspectionResult.MediaWithCaption
        assertEquals(setOf(MediaKind.PHOTO), withCaption.kinds)
        assertEquals("Ini HP saya sudah jadi belum?", withCaption.caption)
        assertEquals(ImportantCategory.CEK_STATUS, IncomingMessageClassifier.inferMediaCategory(withCaption.caption))

        val multiLine = IncomingMessageClassifier.inspectMessage("📄 Lampiran PDF\nKak tolong cek warna layarnya")
        assertTrue(multiLine is MediaInspectionResult.MediaWithCaption)
        assertEquals("Kak tolong cek warna layarnya", (multiLine as MediaInspectionResult.MediaWithCaption).caption)
        assertEquals(ImportantCategory.CEK_STATUS, IncomingMessageClassifier.inferMediaCategory("Kak tolong cek warna layarnya"))
        assertEquals(ImportantCategory.LAINNYA, IncomingMessageClassifier.inferMediaCategory("Ini warna casing yang saya mau"))

        val promptSection = IncomingMessageClassifier.buildMediaCaptionPromptSection(withCaption)
        assertTrue(promptSection.contains("JANGAN PERNAH mengaku sudah melihat", ignoreCase = true))
        assertTrue(promptSection.contains("SRV-", ignoreCase = true))

        val composed = CustomRulesManager.composeSystemPrompt(
            systemPrompt = "CS ramah",
            customRulesText = "",
            customRulesFileContent = "",
            customRulesFileName = "",
            customRulesFileEnabled = false,
            replyLength = ReplyLength.NORMAL,
            mediaContext = promptSection
        )
        assertTrue(composed.contains("PESAN BERISI MEDIA"))
    }

    @Test
    fun consecutiveMediaCooldown_allowsFirstOnlyWithinWindow() {
        var nowMs = 1_000_000L
        val tracker = MediaReplyCooldownTracker(
            clock = { nowMs },
            cooldownMs = 60_000L
        )
        val key = "com.whatsapp|budi"
        assertTrue(tracker.shouldSendFixedMediaReply(key))
        tracker.recordFixedMediaReplySent(key)

        nowMs += 10_000L
        assertFalse(tracker.shouldSendFixedMediaReply(key))

        // Pengirim lain tetap boleh dibalas
        assertTrue(tracker.shouldSendFixedMediaReply("com.whatsapp|siti"))

        // Setelah jendela cooldown habis, media baru boleh dibalas lagi
        nowMs += 55_000L
        assertTrue(tracker.shouldSendFixedMediaReply(key))
    }
}

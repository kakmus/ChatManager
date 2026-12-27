package com.example.service

import com.example.data.ServiceTicketRepository
import com.example.model.ImportantCategory
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class MediaKind(val label: String) {
    PHOTO("Foto"),
    VIDEO("Video"),
    VOICE("Pesan suara"),
    DOCUMENT("Dokumen")
}

sealed interface MediaInspectionResult {
    data object None : MediaInspectionResult

    data class MediaOnly(
        val kinds: Set<MediaKind>,
        val count: Int,
        val rawSummary: String
    ) : MediaInspectionResult {
        val labelText: String
            get() = kinds.joinToString(", ") { it.label }.ifBlank { "Media" }
    }

    data class MediaWithCaption(
        val kinds: Set<MediaKind>,
        val caption: String,
        val count: Int
    ) : MediaInspectionResult {
        val labelText: String
            get() = kinds.joinToString(", ") { it.label }.ifBlank { "Media" }
    }
}

/**
 * Mengklasifikasikan pesan "struk hilang" dan pesan berisi media (foto, video,
 * pesan suara, dokumen) agar AI tidak pernah mengarang isi media atau status tiket.
 */
object IncomingMessageClassifier {

    const val LOST_RECEIPT_REPLY_TEXT =
        "Baik Kak, kami teruskan ke admin untuk dicek. Mohon info nama dan tipe HP yang dititipkan ya."

    const val MEDIA_ONLY_REPLY_TEXT =
        "Fotonya/filenya sudah masuk ya Kak, nanti dicek admin. Jika mau cek status servis, boleh ketik kode SRV-... di struk ya."

    const val CONSECUTIVE_MEDIA_COOLDOWN_MS = 60_000L

    private val LOST_RECEIPT_PHRASES = listOf(
        "struk hilang",
        "kode hilang",
        "nota hilang",
        "gak ada struk",
        "lupa kode",
        "ga ada struk",
        "nggak ada struk",
        "tidak ada struk",
        "gak ada nota",
        "ga ada nota",
        "nggak ada nota",
        "tidak ada nota",
        "struk ilang",
        "nota ilang",
        "kode ilang",
        "struknya hilang",
        "notanya hilang",
        "kodenya hilang",
        "struknya ilang",
        "notanya ilang",
        "kodenya ilang",
        "lupa kode servis",
        "lupa struk",
        "lupa nota",
        "gak bawa struk",
        "ga bawa struk",
        "tidak bawa struk"
    )

    private val PHOTO_EMOJI_REGEX = Regex("""(?:📷|📸|🖼\uFE0F?|🏞\uFE0F?)""")
    private val VIDEO_EMOJI_REGEX = Regex("""(?:🎥|📹|🎬|🎞\uFE0F?)""")
    private val VOICE_EMOJI_REGEX = Regex("""(?:🎤|🎙\uFE0F?|🎧|🔊|🔉|🔈)""")
    private val DOCUMENT_EMOJI_REGEX = Regex("""(?:📄|📃|📑|📎|📁|📂|📋)""")

    private val BRACKET_PHOTO_REGEX = Regex("""(?i)[\[(]\s*(?:foto|photo|gambar|image|img|gif)\s*[\])]""")
    private val BRACKET_VIDEO_REGEX = Regex("""(?i)[\[(]\s*video\s*[\])]""")
    private val BRACKET_VOICE_REGEX = Regex("""(?i)[\[(]\s*(?:pesan\s+suara|voice\s*(?:message|note)?|audio|vn)\s*[\])]""")
    private val BRACKET_DOC_REGEX = Regex("""(?i)[\[(]\s*(?:dokumen|document|file|pdf|lampiran)\s*[\])]""")

    private val STANDALONE_OR_PREFIX_PHOTO_REGEX = Regex(
        """(?i)^\s*(?:foto|photo|gambar|image|gif)(?:\s*[:\-–•]\s*|\s*$)"""
    )
    private val STANDALONE_OR_PREFIX_VIDEO_REGEX = Regex(
        """(?i)^\s*video(?:\s*[:\-–•]\s*|\s*\(\d+:\d+(?::\d+)?\)\s*|\s*$)"""
    )
    private val VOICE_TEXT_REGEX = Regex(
        """(?i)(?<![\p{L}\p{N}])(?:pesan\s+suara|voice\s+message|voice\s+note|audio)(?:\s*\(\d+:\d+(?::\d+)?\))?(?![\p{L}\p{N}])"""
    )
    private val DOCUMENT_TEXT_REGEX = Regex(
        """(?i)(?<![\p{L}\p{N}])(?:dokumen|document|lampiran)(?:\s+(?:pdf|dokumen|document|file))?(?:\s*[:\-–•])?(?![\p{L}\p{N}])"""
    )
    private val FILE_EXTENSION_REGEX = Regex(
        """(?i)[\w .\-()+]+\.(?:pdf|docx?|xlsx?|pptx?|zip|rar|7z|csv|txt|apk)(?=\s|\(|$|•)"""
    )
    private val MEDIA_META_REGEX = Regex(
        """(?i)(?:\(\s*\d+:\d+(?::\d+)?\s*\)|\(\s*\d+\s*(?:halaman|pages?|lembar|kb|mb|gb)\s*\)|\b\d+\s*(?:halaman|pages?|lembar)\b|\b\d+(?:[.,]\d+)?\s*(?:kb|mb|gb)\b|[•·|]+)"""
    )
    private val MEDIA_WORD_ONLY_REGEX = Regex(
        """(?i)^(?:foto|photo|gambar|image|gif|video|pesan\s+suara|voice\s+message|voice\s+note|audio|dokumen|document|file|pdf|lampiran|[:\-–•.,!?()\s])+$"""
    )

    fun isLostReceipt(message: String): Boolean {
        if (message.isBlank()) return false
        val normalized = message.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
        return LOST_RECEIPT_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }
    }

    /**
     * Memetakan MIME type dari MessagingStyle.Message menjadi penanda teks eksplisit
     * agar status media tidak hilang saat diteruskan ke antrean atau balasan.
     */
    fun markerForMimeType(mimeType: String?, hasDataUri: Boolean): String? {
        val clean = mimeType?.lowercase(Locale.ROOT)?.trim().orEmpty()
        return when {
            clean.startsWith("image/") -> "[Foto]"
            clean.startsWith("video/") -> "[Video]"
            clean.startsWith("audio/") -> "[Pesan suara]"
            clean.isNotEmpty() || hasDataUri -> "[Dokumen]"
            else -> null
        }
    }

    fun decorateMessageWithMime(rawText: String, mimeType: String?, hasDataUri: Boolean): String {
        val marker = markerForMimeType(mimeType, hasDataUri) ?: return rawText.trim()
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return marker
        val alreadyHasMarker = inspectMessage(trimmed) !is MediaInspectionResult.None
        return if (alreadyHasMarker) trimmed else "$marker $trimmed"
    }

    fun inspectMessage(mergedMessage: String): MediaInspectionResult {
        if (mergedMessage.isBlank()) return MediaInspectionResult.None

        val detectedKinds = LinkedHashSet<MediaKind>()
        val captionLines = mutableListOf<String>()
        var mediaCount = 0

        for (rawLine in mergedMessage.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val lineResult = inspectSingleLine(line)
            if (lineResult.kinds.isNotEmpty()) {
                detectedKinds.addAll(lineResult.kinds)
                mediaCount += 1
                if (lineResult.caption.isNotBlank()) {
                    captionLines.add(lineResult.caption)
                }
            } else {
                captionLines.add(line)
            }
        }

        if (detectedKinds.isEmpty()) return MediaInspectionResult.None

        val combinedCaption = captionLines.joinToString("\n").trim()
        return if (combinedCaption.isEmpty()) {
            MediaInspectionResult.MediaOnly(
                kinds = detectedKinds,
                count = mediaCount.coerceAtLeast(1),
                rawSummary = mergedMessage.trim().take(160)
            )
        } else {
            MediaInspectionResult.MediaWithCaption(
                kinds = detectedKinds,
                caption = combinedCaption,
                count = mediaCount.coerceAtLeast(1)
            )
        }
    }

    fun buildMediaCaptionPromptSection(media: MediaInspectionResult.MediaWithCaption): String =
        buildString {
            append("Pelanggan mengirim ${media.count} media (${media.labelText}) disertai keterangan teks.\n")
            append("ATURAN WAJIB:\n")
            append("- Tanggapi HANYA keterangan teks pelanggan.\n")
            append("- JANGAN PERNAH mengaku sudah melihat, membuka, mendengar, atau mengetahui isi foto/video/pesan suara/file.\n")
            append("- Sampaikan dengan sopan bahwa foto/file sudah masuk dan akan dicek admin bila relevan.\n")
            append("- Jika pelanggan menanyakan status servis lewat media tersebut, minta kode SRV-... diketik.")
        }

    fun inferMediaCategory(caption: String): ImportantCategory {
        if (caption.isBlank()) return ImportantCategory.LAINNYA
        val lower = caption.lowercase(Locale.ROOT)
        return if (ServiceTicketRepository.isStatusInquiryWithoutCode(caption) ||
            ServiceTicketRepository.extractServiceCodes(caption).isNotEmpty() ||
            lower.contains("struk") ||
            lower.contains("nota") ||
            lower.contains("kode")
        ) {
            ImportantCategory.CEK_STATUS
        } else {
            ImportantCategory.LAINNYA
        }
    }

    private data class LineInspection(
        val kinds: Set<MediaKind>,
        val caption: String
    )

    private fun inspectSingleLine(line: String): LineInspection {
        val kinds = LinkedHashSet<MediaKind>()

        if (PHOTO_EMOJI_REGEX.containsMatchIn(line) ||
            BRACKET_PHOTO_REGEX.containsMatchIn(line) ||
            STANDALONE_OR_PREFIX_PHOTO_REGEX.containsMatchIn(line)
        ) {
            kinds.add(MediaKind.PHOTO)
        }
        if (VIDEO_EMOJI_REGEX.containsMatchIn(line) ||
            BRACKET_VIDEO_REGEX.containsMatchIn(line) ||
            STANDALONE_OR_PREFIX_VIDEO_REGEX.containsMatchIn(line)
        ) {
            kinds.add(MediaKind.VIDEO)
        }
        if (VOICE_EMOJI_REGEX.containsMatchIn(line) ||
            BRACKET_VOICE_REGEX.containsMatchIn(line) ||
            VOICE_TEXT_REGEX.containsMatchIn(line)
        ) {
            kinds.add(MediaKind.VOICE)
        }
        if (DOCUMENT_EMOJI_REGEX.containsMatchIn(line) ||
            BRACKET_DOC_REGEX.containsMatchIn(line) ||
            DOCUMENT_TEXT_REGEX.containsMatchIn(line) ||
            FILE_EXTENSION_REGEX.containsMatchIn(line)
        ) {
            kinds.add(MediaKind.DOCUMENT)
        }

        if (kinds.isEmpty()) {
            return LineInspection(emptySet(), line)
        }

        // Bersihkan penanda media, durasi, ukuran file, halaman, serta nama file dokumen murni
        var remainder = line
            .replace(PHOTO_EMOJI_REGEX, " ")
            .replace(VIDEO_EMOJI_REGEX, " ")
            .replace(VOICE_EMOJI_REGEX, " ")
            .replace(DOCUMENT_EMOJI_REGEX, " ")
            .replace(BRACKET_PHOTO_REGEX, " ")
            .replace(BRACKET_VIDEO_REGEX, " ")
            .replace(BRACKET_VOICE_REGEX, " ")
            .replace(BRACKET_DOC_REGEX, " ")
            .replace(VOICE_TEXT_REGEX, " ")
            .replace(DOCUMENT_TEXT_REGEX, " ")
            .replace(FILE_EXTENSION_REGEX, " ")
            .replace(MEDIA_META_REGEX, " ")
            .replace(Regex("""(?i)^\s*(?:foto|photo|gambar|image|gif|video)\s*[:\-–•]?\s*"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimStart(':', '-', '–', '•', ',')
            .trim()

        if (remainder.isNotEmpty() && MEDIA_WORD_ONLY_REGEX.matches(remainder)) {
            remainder = ""
        }

        return LineInspection(kinds = kinds, caption = remainder)
    }
}

/**
 * Menjaga agar beberapa pesan media berurutan dari pengirim yang sama
 * cukup mendapat satu balasan tetap dalam jendela singkat (meskipun jeda = 0 dtk).
 */
class MediaReplyCooldownTracker(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val cooldownMs: Long = IncomingMessageClassifier.CONSECUTIVE_MEDIA_COOLDOWN_MS
) {
    private val lastMediaReplyAtBySender = ConcurrentHashMap<String, Long>()

    fun shouldSendFixedMediaReply(senderKey: String): Boolean {
        val now = clock()
        prune(now)
        val lastSent = lastMediaReplyAtBySender[senderKey] ?: return true
        return (now - lastSent) >= cooldownMs
    }

    fun recordFixedMediaReplySent(senderKey: String) {
        val now = clock()
        prune(now)
        lastMediaReplyAtBySender[senderKey] = now
    }

    private fun prune(now: Long) {
        lastMediaReplyAtBySender.entries.removeIf { (now - it.value) > cooldownMs * 5 }
    }
}

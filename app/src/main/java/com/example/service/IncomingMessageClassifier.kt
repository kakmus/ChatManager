package com.example.service

import com.example.data.ServiceTicketRepository
import com.example.model.CustomReplyDefaults
import com.example.model.CustomReplyProfile
import com.example.model.ImportantCategory
import com.example.model.MessageKind
import com.example.model.ReplyActionType
import com.example.model.ReplyMode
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

    private val COMPLAINT_OR_WARRANTY_PHRASES = listOf(
        "komplain",
        "complain",
        "garansi",
        "warranty",
        "klaim",
        "claim",
        "rusak lagi",
        "masalah lagi",
        "bermasalah lagi",
        "error lagi",
        "kambuh",
        "refund",
        "ganti rugi",
        "uang kembali",
        "kecewa",
        "data hilang",
        "belum beres",
        "blm beres",
        "ga beres",
        "gak beres",
        "tidak beres",
        "tetap rusak",
        "tetep rusak",
        "masih rusak",
        "retur",
        "return",
        "servis ulang",
        "service ulang",
        "minta ganti"
    )

    private val NEGO_PHRASES = listOf(
        "nego",
        "bisa kurang",
        "kurang dikit",
        "kurang sedikit",
        "kurangin",
        "diskon",
        "potongan harga",
        "harga pas",
        "pasnya",
        "tawar",
        "ditawar",
        "minta murah",
        "kemahalan",
        "mahal banget",
        "mahal amat",
        "budget kurang",
        "harga teman",
        "harga dulur",
        "cicil",
        "kredit",
        "dp dulu"
    )

    private val ADDRESS_PHRASES = listOf(
        "alamat",
        "lokasi",
        "share loc",
        "shareloc",
        "gmaps",
        "google maps",
        "maps",
        "dimana",
        "di mana",
        "dmn",
        "sebelah mana",
        "patokan",
        "ancer",
        "jalan apa",
        "daerah mana",
        "tokonya mana",
        "konternya mana",
        "outletnya mana",
        "cabang",
        "posisi toko",
        "lokasi toko",
        "arah ke toko"
    )

    private val OPENING_HOURS_PHRASES = listOf(
        "jam buka",
        "buka jam",
        "tutup jam",
        "jam tutup",
        "jam operasional",
        "operasional",
        "jam kerja",
        "jadwal buka",
        "buka gak",
        "buka ga",
        "buka nggak",
        "buka tidak",
        "buka ndak",
        "buka kah",
        "masih buka",
        "sudah buka",
        "udah buka",
        "udh buka",
        "sdh buka",
        "lagi buka",
        "hari ini buka",
        "besok buka",
        "minggu buka",
        "sabtu buka",
        "libur",
        "kapan buka",
        "jam berapa buka",
        "jam berapa tutup"
    )

    private val PRICE_PHRASES = listOf(
        "harga",
        "biaya",
        "tarif",
        "ongkos",
        "pricelist",
        "price list",
        "kena berapa",
        "habis berapa",
        "total berapa",
        "estimasi biaya",
        "estimasi harga",
        "ganti lcd",
        "ganti layar",
        "ganti baterai",
        "ganti batre",
        "ganti batrai",
        "ganti konektor",
        "ganti ic",
        "ganti kaca",
        "ganti touchscreen",
        "ganti ts",
        "service lcd",
        "servis lcd",
        "servis baterai",
        "servis mati",
        "benerin",
        "perbaikan",
        "stok",
        "stock",
        "ready gak",
        "ready ga",
        "ready nggak",
        "brp"
    )

    private val SERVICE_STATUS_PHRASES = listOf(
        "sudah jadi",
        "udah jadi",
        "udh jadi",
        "sdh jadi",
        "belum jadi",
        "blm jadi",
        "kapan jadi",
        "cek servis",
        "cek service",
        "cek status",
        "status servis",
        "status service",
        "progres",
        "progress",
        "gimana hp",
        "gimana perkembangan",
        "sudah selesai",
        "udah selesai",
        "udh selesai",
        "siap diambil",
        "bisa diambil",
        "sudah bisa diambil",
        "udah bisa diambil"
    )

    private val EXPLICIT_GREETING_TOKENS = setOf(
        "halo", "hallo", "hello", "hai", "hi", "hey", "hei",
        "assalamualaikum", "assalamu'alaikum", "assalammualaikum", "asalamualaikum", "salam", "slm",
        "selamat", "pagi", "siang", "sore", "malam", "mlm",
        "permisi", "misi", "punten"
    )

    private val GREETING_TOKENS = EXPLICIT_GREETING_TOKENS + setOf(
        "p", "ping", "test", "tes",
        "min", "admin", "kak", "ka", "bang", "bg", "mas", "mbak", "mba",
        "bos", "boss", "om", "pak", "bapak", "bu", "ibu", "gan", "sis", "bro",
        "terima", "kasih", "makasih", "mksh", "thanks", "thank", "you", "tq",
        "ok", "oke", "okey", "okay", "siap", "baik", "sip", "sipp", "ya", "yap", "iya"
    )

    private val TIME_BEFORE_BERAPA_REGEX = Regex("""\b(?:jam|pukul|tgl|tanggal|hari)\s+berapa\b""")
    private val STANDALONE_BERAPA_REGEX = Regex("""\bberapa\b""")
    private val NON_ALNUM_SPACE_REGEX = Regex("""[^\p{L}\p{N}'\s]+""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    private val UNSURE_REPLY_MARKERS = listOf(
        "belum ada datanya",
        "tidak ada di data",
        "tidak tersedia di data",
        "belum tersedia di data",
        "belum bisa memastikan harga",
        "tidak bisa memastikan harga",
        "belum bisa memastikan status",
        "tidak mengetahui status",
        "kurang yakin",
        "perlu dicek admin",
        "tanyakan langsung ke admin",
        "konfirmasi ke admin",
        "saya belum punya informasi",
        "[isi "
    )

    fun isLostReceipt(message: String): Boolean {
        if (message.isBlank()) return false
        val normalized = message.lowercase(Locale.ROOT).replace(MULTI_SPACE_REGEX, " ").trim()
        return LOST_RECEIPT_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }
    }

    fun isComplaintOrWarranty(message: String): Boolean {
        if (message.isBlank()) return false
        val normalized = message.lowercase(Locale.ROOT).replace(MULTI_SPACE_REGEX, " ").trim()
        return COMPLAINT_OR_WARRANTY_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }
    }

    fun isComplaintWarrantyOrNego(message: String, ownerHandoffPhrases: String = ""): Boolean {
        if (message.isBlank()) return false
        if (isComplaintOrWarranty(message)) return true
        val normalized = message.lowercase(Locale.ROOT).replace(MULTI_SPACE_REGEX, " ").trim()
        if (NEGO_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }) return true
        if (ownerHandoffPhrases.isNotBlank()) {
            val phraseMatch = OwnerHandoffManager.findMatchingPhraseWithCategory(message, ownerHandoffPhrases)
            if (phraseMatch?.category == ImportantCategory.KOMPLAIN) return true
        }
        return false
    }

    /**
     * Mengklasifikasikan semua jenis intent yang terdeteksi dalam satu pesan.
     * Digunakan untuk mode Full Otomatis, Semi Otomatis, dan Custom (aturan pesan campuran:
     * pilih tindakan paling ketat Manual > Draf > Otomatis).
     */
    fun classifyMessageKinds(
        message: String,
        ownerHandoffPhrases: String = ""
    ): Set<MessageKind> {
        val clean = message.trim()
        if (clean.isEmpty()) return setOf(MessageKind.LAINNYA)
        val normalized = clean.lowercase(Locale.ROOT).replace(MULTI_SPACE_REGEX, " ").trim()
        val kinds = LinkedHashSet<MessageKind>()

        if (isComplaintWarrantyOrNego(clean, ownerHandoffPhrases)) {
            kinds.add(MessageKind.KOMPLAIN_GARANSI_NEGO)
        }

        if (ServiceTicketRepository.extractServiceCodes(clean).isNotEmpty() ||
            ServiceTicketRepository.isStatusInquiryWithoutCode(clean) ||
            isLostReceipt(clean) ||
            SERVICE_STATUS_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }
        ) {
            kinds.add(MessageKind.STATUS_SERVIS)
        }

        val withoutTimeBerapa = normalized.replace(TIME_BEFORE_BERAPA_REGEX, " ")
        if (PRICE_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) } ||
            STANDALONE_BERAPA_REGEX.containsMatchIn(withoutTimeBerapa)
        ) {
            kinds.add(MessageKind.HARGA)
        }

        if (ADDRESS_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }) {
            kinds.add(MessageKind.ALAMAT)
        }

        if (OPENING_HOURS_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }) {
            kinds.add(MessageKind.JAM_BUKA)
        }

        val strippedTokens = normalized
            .replace(NON_ALNUM_SPACE_REGEX, " ")
            .split(' ')
            .filter { it.isNotBlank() }

        val hasExplicitGreetingToken = strippedTokens.any { it in EXPLICIT_GREETING_TOKENS }
        if (kinds.isEmpty()) {
            val isPureGreeting = strippedTokens.isNotEmpty() &&
                strippedTokens.size <= 8 &&
                strippedTokens.all { it in GREETING_TOKENS }
            if (isPureGreeting) {
                kinds.add(MessageKind.SAPAAN)
            } else {
                kinds.add(MessageKind.LAINNYA)
            }
        } else if (hasExplicitGreetingToken) {
            kinds.add(MessageKind.SAPAAN)
        }

        return kinds
    }

    /**
     * Menentukan tindakan efektif berdasarkan mode balasan dan himpunan jenis pesan.
     * Untuk pesan campuran, selalu memilih tindakan paling ketat (Manual > Draf > Otomatis).
     */
    fun resolveEffectiveAction(
        mode: ReplyMode,
        customProfile: CustomReplyProfile?,
        kinds: Set<MessageKind>
    ): ReplyActionType {
        val safeKinds = kinds.ifEmpty { setOf(MessageKind.LAINNYA) }
        return when (mode) {
            ReplyMode.MANUAL -> ReplyActionType.MANUAL
            ReplyMode.OTOMATIS -> {
                val rules = CustomReplyDefaults.fullAutoRules()
                ReplyActionType.strictestOf(safeKinds.map { rules[it] ?: ReplyActionType.AUTO })
            }
            ReplyMode.SEMI_OTOMATIS -> {
                val rules = CustomReplyDefaults.semiRules()
                ReplyActionType.strictestOf(safeKinds.map { rules[it] ?: ReplyActionType.DRAFT })
            }
            ReplyMode.CUSTOM -> {
                val profile = customProfile ?: CustomReplyDefaults.defaultProfile()
                ReplyActionType.strictestOf(safeKinds.map { profile.actionFor(it) })
            }
        }
    }

    fun buildReplyModeGuardPromptSection(
        replyMode: ReplyMode,
        detectedKinds: Set<MessageKind>,
        hasStoreData: Boolean,
        hasVerifiedTicketData: Boolean
    ): String {
        if (replyMode == ReplyMode.MANUAL) return ""
        val lines = mutableListOf<String>()
        lines.add("[PENGAMAN MODE BALASAN (${replyMode.label.uppercase(Locale.ROOT)})]")
        lines.add("- Jangan mengarang harga, stok, estimasi biaya/waktu, status servis, atau janji garansi.")
        lines.add("- Jika kamu ragu, informasi yang ditanyakan tidak tersedia di data resmi di atas, atau pesan menyangkut komplain/garansi/nego, JANGAN menebak: sertakan tag [ADMIN|LAINNYA|alasan singkat] agar jawaban dialihkan menjadi draf untuk ditinjau admin.")
        if (MessageKind.HARGA in detectedKinds && !hasStoreData) {
            lines.add("- Data harga toko resmi tidak tersedia: wajib tandai [ADMIN|CEK_HARGA|data harga tidak tersedia].")
        }
        if (MessageKind.STATUS_SERVIS in detectedKinds && !hasVerifiedTicketData) {
            lines.add("- Data tiket servis resmi tidak ditemukan untuk pesan ini: wajib tandai [ADMIN|CEK_STATUS|data tiket tidak ditemukan].")
        }
        if (MessageKind.KOMPLAIN_GARANSI_NEGO in detectedKinds) {
            lines.add("- Pesan terkait komplain/garansi/nego: wajib tandai [ADMIN|KOMPLAIN|perlu tinjauan admin].")
        }
        return lines.joinToString("\n")
    }

    fun isUnsureAiReply(replyText: String): Boolean {
        val clean = replyText.lowercase(Locale.ROOT).replace(MULTI_SPACE_REGEX, " ").trim()
        if (clean.isEmpty()) return true
        return UNSURE_REPLY_MARKERS.any { clean.contains(it) }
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

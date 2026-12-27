package com.example.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager

enum class ManualReplyStyle(
    val label: String,
    val promptInstruction: String
) {
    RAMAH(
        label = "Ramah",
        promptInstruction = "Gunakan bahasa Indonesia yang ramah, hangat, sopan, dan enak dibaca. Sapa pelanggan dengan sebutan Kak."
    ),
    SINGKAT(
        label = "Singkat",
        promptInstruction = "Tulis balasan singkat, padat, langsung ke inti (maksimal 1-2 kalimat pendek) tanpa basa-basi berlebih."
    ),
    FORMAL(
        label = "Formal",
        promptInstruction = "Gunakan bahasa Indonesia yang rapi, sopan, profesional, dan jelas tanpa bahasa gaul atau singkatan informal."
    ),
    MINTA_MAAF(
        label = "Minta maaf",
        promptInstruction = "Awali dengan permintaan maaf yang tulus dan sopan atas ketidaknyamanan atau keterlambatan, lalu sampaikan tindak lanjut dengan jelas dan menenangkan."
    )
}

/**
 * Fungsi murni pembantu fitur "Balas dengan AI" di tab Chat Penting.
 */
object ManualReplyHelper {

    private val PHONE_ONLY_REGEX = Regex("""^[+\d\s\-().]+$""")
    private val NON_DIGITS_REGEX = Regex("""\D+""")

    /**
     * Menyusun prompt akhir untuk pembuatan draf balasan manual dengan tetap
     * memakai prompt dasar (aturan, skill, knowledge, riwayat) yang sudah ada.
     */
    fun composeManualDraftPrompt(
        baseComposedPrompt: String,
        style: ManualReplyStyle,
        adminIntent: String
    ): String {
        val cleanIntent = adminIntent.trim()
        val intentSection = if (cleanIntent.isNotEmpty()) {
            """
            [FAKTA / MAKSUD BALASAN DARI ADMIN]
            $cleanIntent
            """.trimIndent()
        } else {
            """
            [FAKTA / MAKSUD BALASAN DARI ADMIN]
            (Belum diisi admin. Buat balasan aman yang sopan tanpa menjanjikan hasil, harga, stok, atau status servis yang belum pasti.)
            """.trimIndent()
        }

        val instructions = """
            [INSTRUKSI BALASAN MANUAL ADMIN — DRAF SAJA]
            Kamu sedang membantu admin menyusun DRAF balasan WhatsApp untuk ditinjau dan diedit sebelum dikirim manual.
            Gaya balasan wajib: ${style.label} — ${style.promptInstruction}

            $intentSection

            ATURAN WAJIB DRAF MANUAL:
            - "Maksud balasan" dari admin di atas adalah fakta resmi yang boleh dan harus disampaikan dengan jelas.
            - Selain fakta dari admin (serta aturan/knowledge/riwayat resmi di atas), JANGAN mengarang harga, stok, status servis, estimasi waktu, atau janji apa pun.
            - JANGAN menambahkan tag [ADMIN|...] pada draf ini.
            - Kembalikan hanya teks draf balasan siap kirim tanpa tanda kutip pembuka/penutup dan tanpa penjelasan tambahan.
        """.trimIndent()

        return if (baseComposedPrompt.isBlank()) {
            instructions
        } else {
            "${baseComposedPrompt.trim()}\n\n$instructions"
        }
    }

    /**
     * Membersihkan draf balasan AI dari tag [ADMIN|...] (termasuk tag rusak/terpotong).
     */
    fun sanitizeDraft(rawReply: String): String {
        val parsed = OwnerHandoffManager.parseAndStripAiReply(rawReply)
        return OwnerHandoffManager.stripAdminTagsOnly(parsed.cleanReply)
            .removeSurrounding("\"")
            .trim()
    }

    /**
     * Mengekstrak nomor telepon untuk tautan wa.me jika string memang berupa nomor telepon
     * (menolak nama kontak biasa atau kode tiket SRV-...).
     */
    fun extractPhoneNumberForWhatsApp(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("tel:").removePrefix("TEL:").trim()
        if (cleaned.isEmpty() || !PHONE_ONLY_REGEX.matches(cleaned)) return null
        var digits = cleaned.replace(NON_DIGITS_REGEX, "")
        if (digits.startsWith("0")) {
            digits = "62${digits.substring(1)}"
        }
        return if (digits.length in 8..15) digits else null
    }

    /**
     * Membangun Intent untuk membuka WhatsApp (langsung ke chat nomor jika diketahui).
     */
    fun buildWhatsAppOpenIntent(
        packageName: String,
        phoneNumber: String?,
        packageManager: PackageManager
    ): Intent? {
        val cleanDigits = extractPhoneNumberForWhatsApp(phoneNumber)
        if (cleanDigits != null) {
            val uri = Uri.parse("https://wa.me/$cleanDigits")
            val candidates = listOf(packageName, MessageFilterEngine.PKG_WHATSAPP, MessageFilterEngine.PKG_WHATSAPP_BUSINESS)
                .filter { it.isNotBlank() }
                .distinct()
            for (pkg in candidates) {
                if (packageManager.getLaunchIntentForPackage(pkg) != null) {
                    return Intent(Intent.ACTION_VIEW, uri).apply {
                        setPackage(pkg)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
            }
            return Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return (packageManager.getLaunchIntentForPackage(packageName)
            ?: packageManager.getLaunchIntentForPackage(MessageFilterEngine.PKG_WHATSAPP)
            ?: packageManager.getLaunchIntentForPackage(MessageFilterEngine.PKG_WHATSAPP_BUSINESS))
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }

    fun copyToClipboard(context: Context, text: String): Boolean {
        return runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                ?: return false
            val clip = android.content.ClipData.newPlainText("Draf Balasan BalasAI", text)
            clipboard.setPrimaryClip(clip)
            true
        }.getOrDefault(false)
    }
}

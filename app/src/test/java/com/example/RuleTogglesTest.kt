package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppPreferencesRepository
import com.example.data.CustomRulesManager
import com.example.data.SecureKeyStore
import com.example.model.AppSettings
import com.example.model.GitHubSelectedContext
import com.example.model.GitHubSourceCategory
import com.example.model.GitHubSourceFileEntry
import com.example.model.GitHubSourceManifest
import com.example.model.ReplyLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RuleTogglesTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(SecureKeyStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun newRepo(): AppPreferencesRepository =
        AppPreferencesRepository(
            context = context,
            secureKeyStore = SecureKeyStore(context),
            fallbackApiKeyProvider = { "" }
        )

    @Test
    fun switchesDefaultToTrueAndPersistAcrossReloadWithoutDeletingText() {
        val repo = newRepo()
        assertTrue(repo.settings.value.presetEnabled)
        assertTrue(repo.settings.value.customRulesTextEnabled)

        repo.savePresetPrompt("friendly", "Tetap ramah dan jelas.")
        repo.setCustomRulesText("Jangan janjikan harga pasti.")
        repo.setPresetEnabled(false)
        repo.setCustomRulesTextEnabled(false)

        val reloaded = newRepo().settings.value
        assertFalse(reloaded.presetEnabled)
        assertFalse(reloaded.customRulesTextEnabled)
        assertEquals("Tetap ramah dan jelas.", reloaded.systemPrompt)
        assertEquals("Jangan janjikan harga pasti.", reloaded.customRulesText)
        assertFalse(reloaded.hasActiveTextRules)

        // Turning back on restores active flags without losing text
        val repo2 = newRepo()
        repo2.setPresetEnabled(true)
        repo2.setCustomRulesTextEnabled(true)
        val reenabled = repo2.settings.value
        assertTrue(reenabled.presetEnabled)
        assertTrue(reenabled.customRulesTextEnabled)
        assertTrue(reenabled.hasActiveTextRules)
        assertEquals("Tetap ramah dan jelas.", reenabled.systemPrompt)
        assertEquals("Jangan janjikan harga pasti.", reenabled.customRulesText)
    }

    @Test
    fun composeFromSettings_excludesDisabledSectionsAndKeepsSequentialPriorities() {
        val baseSettings = AppSettings(
            systemPrompt = "Kamu asisten servis HP yang sopan.",
            presetEnabled = false,
            customRulesText = "Jangan kasih diskon di atas 10%.",
            customRulesTextEnabled = true,
            customRulesFileName = "sop.md",
            customRulesFileContent = "Buka jam 09:00-20:00.",
            customRulesFileEnabled = true,
            replyLength = ReplyLength.NORMAL
        )
        val githubContext = GitHubSelectedContext(
            rulesContent = "Wajib tulis estimasi kasar.",
            skillsContent = "Skill ganti LCD",
            knowledgeContent = "Harga LCD Seri X mulai 350rb"
        )

        val noPresetPrompt = CustomRulesManager.composeFromSettings(
            settings = baseSettings,
            githubContext = githubContext,
            conversationHistory = "Pelanggan: Halo\nSaya: Halo kak",
            serviceTicketContext = "Nota #123 selesai"
        )

        assertFalse(noPresetPrompt.contains("SYSTEM PROMPT UTAMA"))
        assertFalse(noPresetPrompt.contains("Kamu asisten servis HP yang sopan."))
        assertTrue(noPresetPrompt.contains("[PRIORITAS 1 - ATURAN KUSTOM FILE (sop.md)]"))
        assertTrue(noPresetPrompt.contains("[PRIORITAS 2 - ATURAN KUSTOM TEKS]"))
        assertTrue(noPresetPrompt.contains("[PRIORITAS 3 - ATURAN GITHUB (rules/)]"))
        assertTrue(noPresetPrompt.contains("[PRIORITAS 4 - SKILL RELEVAN (skills/)]"))
        assertTrue(noPresetPrompt.contains("[PRIORITAS 5 - KNOWLEDGE RELEVAN (knowledge/)]"))
        assertTrue(noPresetPrompt.contains("[PRIORITAS 6 - Riwayat percakapan]"))
        assertTrue(noPresetPrompt.contains("[PRIORITAS 7 - STATUS SERVIS (tickets.json)]"))
        assertTrue(noPresetPrompt.contains("[PRIORITAS 8 - FORMAT BALASAN WHATSAPP]"))
        assertTrue(noPresetPrompt.contains("[PRIORITAS 9 - PENANDA ADMIN (CHAT PENTING)]"))

        // Now turn off customRulesTextEnabled too, keep presetEnabled = false
        val neitherRulePrompt = CustomRulesManager.composeFromSettings(
            settings = baseSettings.copy(
                presetEnabled = false,
                customRulesTextEnabled = false,
                customRulesFileEnabled = false
            ),
            githubContext = null,
            conversationHistory = "",
            serviceTicketContext = ""
        )

        assertFalse(neitherRulePrompt.contains("SYSTEM PROMPT UTAMA"))
        assertFalse(neitherRulePrompt.contains("ATURAN KUSTOM TEKS"))
        assertFalse(neitherRulePrompt.contains("ATURAN KUSTOM FILE"))
        assertTrue(neitherRulePrompt.contains("[PRIORITAS 1 - FORMAT BALASAN WHATSAPP]"))
        assertTrue(neitherRulePrompt.contains("[PRIORITAS 2 - PENANDA ADMIN (CHAT PENTING)]"))
    }

    @Test
    fun composeFromSettings_disablesOnlyCustomRulesText_keepsPreset() {
        val settings = AppSettings(
            systemPrompt = "Asisten ramah toko HP.",
            presetEnabled = true,
            customRulesText = "Aturan rahasia nonaktif.",
            customRulesTextEnabled = false,
            customRulesFileEnabled = false,
            replyLength = ReplyLength.SHORT
        )
        val prompt = CustomRulesManager.composeFromSettings(settings = settings)

        assertFalse(prompt.contains("ATURAN KUSTOM TEKS"))
        assertFalse(prompt.contains("Aturan rahasia nonaktif."))
        assertTrue(prompt.contains("[PRIORITAS 1 - SYSTEM PROMPT UTAMA]"))
        assertTrue(prompt.contains("[PRIORITAS 2 - FORMAT BALASAN WHATSAPP]"))
        assertTrue(prompt.contains("[PRIORITAS 3 - PENANDA ADMIN (CHAT PENTING)]"))
    }

    @Test
    fun hasAnyActiveRules_detectsAllFourRuleSourcesAccurately() {
        val manifestWithRulesAndSkill = GitHubSourceManifest(
            repoUrl = "https://github.com/test/repo",
            branch = "main",
            resolvedBranch = "main",
            syncedAtMs = 1L,
            files = listOf(
                GitHubSourceFileEntry(
                    path = "rules/utama.md",
                    category = GitHubSourceCategory.RULES,
                    fileName = "utama.md",
                    byteSize = 100
                ),
                GitHubSourceFileEntry(
                    path = "skills/lcd.md",
                    category = GitHubSourceCategory.SKILLS,
                    fileName = "lcd.md",
                    byteSize = 100
                )
            )
        )

        val allOff = AppSettings(
            systemPrompt = "Teks tersimpan",
            presetEnabled = false,
            customRulesText = "Teks aturan",
            customRulesTextEnabled = false,
            customRulesFileContent = "Isi file",
            customRulesFileEnabled = false,
            githubSourceEnabled = false,
            githubHasSyncedOnce = true,
            githubSelectedPaths = setOf("rules/utama.md")
        )
        assertFalse(CustomRulesManager.hasAnyActiveRules(allOff, manifestWithRulesAndSkill))

        // GitHub enabled with only skills/ selected -> still no active rules
        assertFalse(
            CustomRulesManager.hasAnyActiveRules(
                allOff.copy(
                    githubSourceEnabled = true,
                    githubSelectedPaths = setOf("skills/lcd.md")
                ),
                manifestWithRulesAndSkill
            )
        )

        // Enabling any one of the 4 sources makes hasAnyActiveRules = true
        assertTrue(CustomRulesManager.hasAnyActiveRules(allOff.copy(presetEnabled = true), null))
        assertTrue(CustomRulesManager.hasAnyActiveRules(allOff.copy(customRulesTextEnabled = true), null))
        assertTrue(CustomRulesManager.hasAnyActiveRules(allOff.copy(customRulesFileEnabled = true), null))
        assertTrue(
            CustomRulesManager.hasAnyActiveRules(
                allOff.copy(githubSourceEnabled = true),
                manifestWithRulesAndSkill
            )
        )
    }
}

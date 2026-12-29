package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.data.CustomRulesManager
import com.example.data.GitHubSourceRepository
import com.example.data.PromptContextSelector
import com.example.model.AppSettings
import com.example.model.CharLimitStatus
import com.example.model.GitHubSourceCategory
import com.example.model.GitHubSourceDocument
import com.example.model.GitHubSourceFileEntry
import com.example.model.GitHubSourceManifest
import com.example.model.GitHubSyncUiState
import com.example.model.ReplyLength
import com.example.ui.components.GitHubSourceCard
import com.example.ui.theme.BalasAiTheme
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BalasAiGitHubSourceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun parseRepoUrl_validAndInvalidCases() {
        val valid1 = GitHubSourceRepository.parseRepoUrl("https://github.com/pemilik/repo").getOrThrow()
        assertEquals("pemilik", valid1.owner)
        assertEquals("repo", valid1.repo)
        assertEquals("https://github.com/pemilik/repo", valid1.canonicalUrl)

        val valid2 = GitHubSourceRepository.parseRepoUrl("https://github.com/my-org/my_repo.git/").getOrThrow()
        assertEquals("my-org", valid2.owner)
        assertEquals("my_repo", valid2.repo)

        assertTrue(GitHubSourceRepository.parseRepoUrl("").isFailure)
        assertTrue(GitHubSourceRepository.parseRepoUrl("http://github.com/owner/repo").isFailure)
        assertTrue(GitHubSourceRepository.parseRepoUrl("https://gitlab.com/owner/repo").isFailure)
        assertTrue(GitHubSourceRepository.parseRepoUrl("https://github.com/owner").isFailure)
        assertTrue(GitHubSourceRepository.parseRepoUrl("https://github.com/owner/repo/tree/main").isFailure)
        assertTrue(GitHubSourceRepository.parseRepoUrl("https://github.com/owner/repo?token=abc").isFailure)
        assertTrue(GitHubSourceRepository.parseRepoUrl("https://user@github.com/owner/repo").isFailure)
        assertTrue(GitHubSourceRepository.parseRepoUrl("https://github.com/../repo").isFailure)
    }

    @Test
    fun parseSkillFrontmatter_handlesCompleteIncompleteAndMissing() {
        val complete = """
            ---
            name: cek-ongkir
            description: Menjawab pertanyaan ongkos kirim
            keywords: ongkir, kirim, ekspedisi
            ---
            Tanyakan kota tujuan, lalu jelaskan estimasi dari knowledge.
        """.trimIndent()
        val parsed = PromptContextSelector.parseSkillFrontmatter("skills/cek-ongkir.md", complete)
        assertEquals("cek-ongkir", parsed.name)
        assertEquals("Menjawab pertanyaan ongkos kirim", parsed.description)
        assertEquals(listOf("ongkir", "kirim", "ekspedisi"), parsed.keywords)
        assertTrue(parsed.body.startsWith("Tanyakan kota tujuan"))

        val partial = """
            ---
            description: "Bantuan retur barang"
            ---
            Minta nomor pesanan dan foto kondisi produk.
        """.trimIndent()
        val parsedPartial = PromptContextSelector.parseSkillFrontmatter("skills/retur.md", partial)
        assertEquals("retur", parsedPartial.name)
        assertEquals("Bantuan retur barang", parsedPartial.description)
        assertTrue(parsedPartial.keywords.isEmpty())
        assertEquals("Minta nomor pesanan dan foto kondisi produk.", parsedPartial.body)

        val noFrontmatter = "Langsung jawab sopan jika pelanggan menanyakan lokasi toko."
        val parsedPlain = PromptContextSelector.parseSkillFrontmatter("skills/lokasi.txt", noFrontmatter)
        assertEquals("lokasi", parsedPlain.name)
        assertEquals("", parsedPlain.description)
        assertTrue(parsedPlain.keywords.isEmpty())
        assertEquals(noFrontmatter, parsedPlain.body)
    }

    @Test
    fun extractZipballSafely_rejectsZipSlipOversizedAndUnsupportedExtensions() {
        // 1. Zip slip must fail extraction completely
        val slipBytes = buildZip(
            "owner-repo-abc/rules/../../evil.md" to "jahat"
        )
        val slipTarget = tempFolder.newFolder("slip_out")
        val slipResult = GitHubSourceRepository.extractZipballSafely(ByteArrayInputStream(slipBytes), slipTarget)
        assertTrue(slipResult.isFailure)
        assertTrue(slipResult.exceptionOrNull() is SecurityException)

        // 2. Direct root zip slip
        val directSlip = buildZip("../escape.md" to "jahat")
        val directTarget = tempFolder.newFolder("direct_slip_out")
        assertTrue(GitHubSourceRepository.extractZipballSafely(ByteArrayInputStream(directSlip), directTarget).isFailure)

        // 3. Valid files kept; oversized (>128KB), unsupported ext, binary, and other folders handled properly
        val hugeText = "A".repeat(GitHubSourceRepository.MAX_FILE_BYTES + 100)
        val mixedZip = buildZipBytes(
            "owner-repo-abc/README.md" to "ignored".toByteArray(),
            "owner-repo-abc/rules/sop.md" to "# SOP\nSelalu ramah".toByteArray(),
            "owner-repo-abc/rules/huge.md" to hugeText.toByteArray(),
            "owner-repo-abc/skills/script.py" to "print(1)".toByteArray(),
            "owner-repo-abc/knowledge/faq.txt" to "# FAQ\nBuka jam 09:00".toByteArray(),
            "owner-repo-abc/knowledge/bin.md" to byteArrayOf('a'.code.toByte(), 0, 'b'.code.toByte())
        )
        val target = tempFolder.newFolder("mixed_out")
        val summary = GitHubSourceRepository.extractZipballSafely(ByteArrayInputStream(mixedZip), target).getOrThrow()

        assertEquals(listOf("knowledge/faq.txt", "rules/sop.md"), summary.files.map { it.path })
        assertTrue(summary.skippedFiles.any { it.path == "rules/huge.md" && it.reason.contains("128 KB") })
        assertTrue(summary.skippedFiles.any { it.path == "skills/script.py" && it.reason.contains("Ekstensi") })
        assertTrue(summary.skippedFiles.any { it.path == "knowledge/bin.md" && it.reason.contains("teks") })
        assertFalse(File(target, "README.md").exists())
        assertTrue(File(target, "rules/sop.md").exists())
    }

    @Test
    fun mergeFileSelection_preservesChoicesAndHandlesAutoIncludeNewFiles() {
        val f1 = GitHubSourceFileEntry("rules/a.md", GitHubSourceCategory.RULES, "a.md", 10)
        val f2 = GitHubSourceFileEntry("skills/b.md", GitHubSourceCategory.SKILLS, "b.md", 10)
        val f3 = GitHubSourceFileEntry("knowledge/c.md", GitHubSourceCategory.KNOWLEDGE, "c.md", 10)

        // First sync: all selected
        val first = GitHubSourceRepository.mergeFileSelection(
            newFiles = listOf(f1, f2),
            previousFiles = emptyList(),
            previousSelectedPaths = emptySet(),
            hasSyncedOnce = false,
            autoIncludeNewFiles = false
        )
        assertEquals(setOf("rules/a.md", "skills/b.md"), first.selectedPaths)
        assertTrue(first.filesWithNewFlag.none { it.isNew })

        // User unchecks skills/b.md, then re-sync finds new knowledge/c.md with autoInclude = false
        val resyncManual = GitHubSourceRepository.mergeFileSelection(
            newFiles = listOf(f1, f2, f3),
            previousFiles = first.filesWithNewFlag,
            previousSelectedPaths = setOf("rules/a.md"),
            hasSyncedOnce = true,
            autoIncludeNewFiles = false
        )
        assertEquals(setOf("rules/a.md"), resyncManual.selectedPaths)
        assertTrue(resyncManual.filesWithNewFlag.first { it.path == "knowledge/c.md" }.isNew)
        assertFalse(resyncManual.filesWithNewFlag.first { it.path == "skills/b.md" }.isNew)

        // Unchecked file MUST NOT enter prompt
        val docs = listOf(
            GitHubSourceDocument(f1, "Wajib sopan"),
            GitHubSourceDocument(f2, "---\nname: rahasia\nkeywords: rahasia\n---\nJANGAN MASUK"),
            GitHubSourceDocument(f3, "# Rahasia\nJANGAN MASUK")
        )
        val selected = PromptContextSelector.selectContext(
            incomingMessage = "info rahasia",
            documents = docs,
            enabledPaths = resyncManual.selectedPaths
        )
        assertTrue(selected.rulesContent.contains("Wajib sopan"))
        assertEquals("", selected.skillsContent)
        assertEquals("", selected.knowledgeContent)

        // Re-sync with autoInclude = true -> new file auto-checked while unchecked old file stays unchecked
        val resyncAuto = GitHubSourceRepository.mergeFileSelection(
            newFiles = listOf(f1, f2, f3),
            previousFiles = first.filesWithNewFlag,
            previousSelectedPaths = setOf("rules/a.md"),
            hasSyncedOnce = true,
            autoIncludeNewFiles = true
        )
        assertEquals(setOf("rules/a.md", "knowledge/c.md"), resyncAuto.selectedPaths)
        assertFalse(resyncAuto.filesWithNewFlag.first { it.path == "knowledge/c.md" }.isNew)
    }

    @Test
    fun selectContext_respectsSkillCountKnowledgeHeadingAndCharacterLimits() {
        val longRule = "R".repeat(9_000)
        val docs = listOf(
            GitHubSourceDocument(
                GitHubSourceFileEntry("rules/02.md", GitHubSourceCategory.RULES, "02.md", 10),
                longRule
            ),
            GitHubSourceDocument(
                GitHubSourceFileEntry("rules/01.md", GitHubSourceCategory.RULES, "01.md", 10),
                "Aturan pertama"
            ),
            GitHubSourceDocument(
                GitHubSourceFileEntry("skills/ongkir.md", GitHubSourceCategory.SKILLS, "ongkir.md", 10),
                "---\nname: cek-ongkir\ndescription: Cek ongkos kirim ekspedisi\nkeywords: ongkir, kirim, jne\n---\n" + "O".repeat(2_500)
            ),
            GitHubSourceDocument(
                GitHubSourceFileEntry("skills/kirim-cepat.md", GitHubSourceCategory.SKILLS, "kirim-cepat.md", 10),
                "---\nname: kirim-cepat\ndescription: Info pengiriman cepat\nkeywords: kirim, jne, kilat\n---\n" + "K".repeat(2_500)
            ),
            GitHubSourceDocument(
                GitHubSourceFileEntry("skills/extra.md", GitHubSourceCategory.SKILLS, "extra.md", 10),
                "---\nname: extra\ndescription: Ekspedisi tambahan\nkeywords: ekspedisi\n---\nExtra body"
            ),
            GitHubSourceDocument(
                GitHubSourceFileEntry("knowledge/faq.md", GitHubSourceCategory.KNOWLEDGE, "faq.md", 10),
                """
                # Jam Buka
                Toko buka setiap hari pukul 08:00 sampai 21:00.

                # Ongkos Kirim
                Ongkir flat Jakarta Rp10.000 via JNE dan SiCepat. ${"J".repeat(8_500)}
                """.trimIndent()
            )
        )

        val matched = PromptContextSelector.selectContext(
            incomingMessage = "kak mau tanya ongkir kirim via ekspedisi jne",
            documents = docs
        )
        assertTrue(matched.rulesContent.startsWith("### 01.md"))
        assertTrue(matched.rulesContent.length <= PromptContextSelector.MAX_RULES_CHARS)
        assertTrue(matched.rulesWasTruncated)

        assertTrue(matched.matchedSkillNames.size <= PromptContextSelector.MAX_SKILLS_COUNT)
        assertTrue(matched.skillsContent.length <= PromptContextSelector.MAX_SKILLS_CHARS)
        assertTrue(matched.skillsWasTruncated)

        assertTrue(matched.knowledgeContent.contains("Ongkos Kirim"))
        assertFalse(matched.knowledgeContent.contains("Jam Buka"))
        assertTrue(matched.knowledgeContent.length <= PromptContextSelector.MAX_KNOWLEDGE_CHARS)
        assertTrue(matched.knowledgeWasTruncated)

        // Unrelated message must NOT include skills or knowledge
        val unrelated = PromptContextSelector.selectContext(
            incomingMessage = "selamat malam",
            documents = docs
        )
        assertTrue(unrelated.rulesContent.isNotBlank())
        assertEquals("", unrelated.skillsContent)
        assertEquals("", unrelated.knowledgeContent)
    }

    @Test
    fun composeSystemPrompt_withoutGitHubMatchesLegacyExactlyAndFollowsPriorityWithGitHub() {
        val legacyExpected = buildString {
            append("Hierarki prioritas instruksi: ikuti urutan dari PRIORITAS 1 ke bawah. Jika ada konflik aturan, aturan dengan nomor prioritas lebih kecil selalu menang.")
            append("\n\n[PRIORITAS 1 - ATURAN KUSTOM FILE (sop.md)]\nAturan file")
            append("\n\n[PRIORITAS 2 - ATURAN KUSTOM TEKS]\nAturan teks")
            append("\n\n[PRIORITAS 3 - SYSTEM PROMPT UTAMA]\nPrompt utama")
            append("\n\n[PRIORITAS 4 - FORMAT BALASAN WHATSAPP]\n${ReplyLength.SHORT.promptHint} Kembalikan hanya teks balasan siap kirim tanpa tanda kutip pembuka/penutup.")
        }
        val actualWithoutGitHub = CustomRulesManager.composeSystemPrompt(
            systemPrompt = "Prompt utama",
            customRulesText = "Aturan teks",
            customRulesFileContent = "Aturan file",
            customRulesFileName = "sop.md",
            customRulesFileEnabled = true,
            replyLength = ReplyLength.SHORT
        )
        assertTrue(actualWithoutGitHub.startsWith(legacyExpected))
        assertTrue(actualWithoutGitHub.contains("[PRIORITAS 5 - PENANDA ADMIN (CHAT PENTING)]"))

        val ghContext = com.example.model.GitHubSelectedContext(
            rulesContent = "Aturan repo GitHub",
            skillsContent = "Skill cek ongkir",
            knowledgeContent = "Knowledge harga produk"
        )
        val composedWithGitHub = CustomRulesManager.composeSystemPrompt(
            systemPrompt = "Prompt utama",
            customRulesText = "Aturan teks",
            customRulesFileContent = "Aturan file",
            customRulesFileName = "sop.md",
            customRulesFileEnabled = true,
            replyLength = ReplyLength.NORMAL,
            githubContext = ghContext
        )

        val idx1 = composedWithGitHub.indexOf("PRIORITAS 1 - ATURAN KUSTOM FILE")
        val idx2 = composedWithGitHub.indexOf("PRIORITAS 2 - ATURAN KUSTOM TEKS")
        val idx3 = composedWithGitHub.indexOf("PRIORITAS 3 - ATURAN GITHUB (rules/)")
        val idx4 = composedWithGitHub.indexOf("PRIORITAS 4 - SYSTEM PROMPT UTAMA")
        val idx5 = composedWithGitHub.indexOf("PRIORITAS 5 - SKILL RELEVAN (skills/)")
        val idx6 = composedWithGitHub.indexOf("PRIORITAS 6 - KNOWLEDGE RELEVAN (knowledge/)")
        val idx7 = composedWithGitHub.indexOf("PRIORITAS 7 - FORMAT BALASAN WHATSAPP")
        val idx8 = composedWithGitHub.indexOf("PRIORITAS 8 - PENANDA ADMIN (CHAT PENTING)")

        assertTrue(idx1 in 0 until idx2)
        assertTrue(idx2 in 0 until idx3)
        assertTrue(idx3 in 0 until idx4)
        assertTrue(idx4 in 0 until idx5)
        assertTrue(idx5 in 0 until idx6)
        assertTrue(idx6 in 0 until idx7)
        assertTrue(idx7 in 0 until idx8)
    }

    @Test
    fun sync_preservesOldDataOnFailureAndStripsTokenOnCrossHostRedirect() = runBlocking {
        val baseDir = tempFolder.newFolder("repo_store")
        val goodZip = buildZip("owner-repo-1/rules/aturan.md" to "Data lama aman")
        val seenAuthHeaders = mutableListOf<Pair<String, String?>>()

        var mode = "ok"
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                seenAuthHeaders.add(req.url.host to req.header("Authorization"))
                when (mode) {
                    "ok" -> {
                        if (req.url.host == "api.github.com") {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(302)
                                .message("Found")
                                .header("Location", "https://codeload.github.com/owner/repo/zip/main")
                                .body("".toResponseBody())
                                .build()
                        } else {
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(goodZip.toResponseBody())
                                .build()
                        }
                    }
                    "fail_404" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody())
                        .build()
                    else -> error("unexpected mode")
                }
            }
            .build()

        val repository = GitHubSourceRepository(baseDir, fakeClient)
        val secretToken = "ghp_super_secret_token_12345"

        val okResult = repository.sync(
            rawRepoUrl = "https://github.com/owner/repo",
            rawBranch = "main",
            rawToken = secretToken,
            previousManifest = null,
            previousSelectedPaths = emptySet(),
            hasSyncedOnce = false,
            autoIncludeNewFiles = true
        ).getOrThrow()

        assertEquals(1, okResult.manifest.rulesCount)
        assertEquals("Bearer $secretToken", seenAuthHeaders.first { it.first == "api.github.com" }.second)
        assertNull(seenAuthHeaders.first { it.first == "codeload.github.com" }.second)

        // Failed sync must keep existing data untouched and never leak token
        mode = "fail_404"
        val failResult = repository.sync(
            rawRepoUrl = "https://github.com/owner/repo",
            rawBranch = "main",
            rawToken = secretToken,
            previousManifest = okResult.manifest,
            previousSelectedPaths = okResult.mergedSelectedPaths,
            hasSyncedOnce = true,
            autoIncludeNewFiles = true
        )
        assertTrue(failResult.isFailure)
        assertFalse(failResult.exceptionOrNull()?.message.orEmpty().contains(secretToken))

        val loadedManifest = repository.loadManifest()
        assertNotNull(loadedManifest)
        val docs = repository.loadDocuments(loadedManifest)
        assertEquals(1, docs.size)
        assertEquals("Data lama aman", docs.first().content)

        // Also verify sanitizeError masks tokens directly
        assertFalse(GitHubSourceRepository.sanitizeError("error with $secretToken", secretToken).contains(secretToken))
    }

    @Test
    fun analyzeFolderCharStats_usesExactPromptFormatsThresholdsAndTruncatedFiles() {
        val rule1Doc = GitHubSourceDocument(
            GitHubSourceFileEntry("rules/01-sopan.md", GitHubSourceCategory.RULES, "01-sopan.md", 100),
            "Selalu ramah."
        )
        val rule2ContentLen = 8_000 - PromptContextSelector.formatRuleBlock(rule1Doc).length - 2 - "### 02-aturan.md\n".length
        val rule2Doc = GitHubSourceDocument(
            GitHubSourceFileEntry("rules/02-aturan.md", GitHubSourceCategory.RULES, "02-aturan.md", 8_000),
            "A".repeat(rule2ContentLen + 250) // melebihi 8.000
        )
        val rule3Doc = GitHubSourceDocument(
            GitHubSourceFileEntry("rules/03-tambahan.md", GitHubSourceCategory.RULES, "03-tambahan.md", 50),
            "Tambahan penutup."
        )
        val skillWarningDoc = GitHubSourceDocument(
            GitHubSourceFileEntry("skills/sopan.md", GitHubSourceCategory.SKILLS, "sopan.md", 3_700),
            "---\nname: sopan\n---\n" + "S".repeat(3_650)
        )
        val skillOverDoc = GitHubSourceDocument(
            GitHubSourceFileEntry("skills/panjang.md", GitHubSourceCategory.SKILLS, "panjang.md", 4_200),
            "---\nname: panjang\n---\n" + "P".repeat(4_100)
        )
        val knowledgeDoc = GitHubSourceDocument(
            GitHubSourceFileEntry("knowledge/faq.md", GitHubSourceCategory.KNOWLEDGE, "faq.md", 9_000),
            "# Jam Buka\nBuka 09.00\n\n# Daftar Harga Lengkap\n" + "H".repeat(8_250)
        )
        val docs = listOf(rule1Doc, rule2Doc, rule3Doc, skillWarningDoc, skillOverDoc, knowledgeDoc)

        // Semua dicentang: rules/ melewati 8.000 dan memotong 02-aturan.md + 03-tambahan.md
        val allChecked = docs.map { it.entry.path }.toSet()
        val statsOver = PromptContextSelector.analyzeFolderCharStats(docs, allChecked)
        val actualSelectedRules = PromptContextSelector.selectContext("", docs, allChecked)
        val expectedJoinedLen = PromptContextSelector.formatRuleBlock(rule1Doc).length + 2 +
            PromptContextSelector.formatRuleBlock(rule2Doc).length + 2 +
            PromptContextSelector.formatRuleBlock(rule3Doc).length

        assertTrue(actualSelectedRules.rulesWasTruncated)
        assertEquals(expectedJoinedLen, statsOver.rules.usedChars)
        assertEquals(CharLimitStatus.EXCEEDED, statsOver.rules.status)
        assertEquals(0, statsOver.rules.remainingChars)
        assertEquals(expectedJoinedLen - 8_000, statsOver.rules.overLimitChars)
        assertEquals(listOf("02-aturan.md", "03-tambahan.md"), statsOver.rules.truncatedFileNames)

        // Batas 90% (> 7.200 kuning, <= 7.200 normal)
        assertEquals(CharLimitStatus.NORMAL, PromptContextSelector.charLimitStatus(7_200, 8_000))
        assertEquals(CharLimitStatus.WARNING, PromptContextSelector.charLimitStatus(7_201, 8_000))
        assertEquals(CharLimitStatus.EXCEEDED, PromptContextSelector.charLimitStatus(8_001, 8_000))

        // Lepas centang rule2 & rule3: langsung turun ke normal dengan sisa karakter tepat
        val onlyRule1Stats = PromptContextSelector.analyzeFolderCharStats(docs, setOf(rule1Doc.entry.path))
        val rule1Len = PromptContextSelector.formatRuleBlock(rule1Doc).length
        assertEquals(rule1Len, onlyRule1Stats.rules.usedChars)
        assertEquals(8_000 - rule1Len, onlyRule1Stats.rules.remainingChars)
        assertEquals(CharLimitStatus.NORMAL, onlyRule1Stats.rules.status)
        assertTrue(onlyRule1Stats.rules.truncatedFileNames.isEmpty())

        // skills/: per file, tidak dijumlahkan
        val skillWarnStats = statsOver.skillsByPath.getValue("skills/sopan.md")
        assertEquals(CharLimitStatus.WARNING, skillWarnStats.status)
        assertTrue(skillWarnStats.usedChars in 3_601..4_000)

        val skillOverStats = statsOver.skillsByPath.getValue("skills/panjang.md")
        assertEquals(CharLimitStatus.EXCEEDED, skillOverStats.status)
        assertTrue(skillOverStats.usedChars > 4_000)
        assertEquals(0, skillOverStats.remainingChars)

        // knowledge/: tandai bagian > 8.000
        val knowledgeStats = statsOver.knowledgeByPath.getValue("knowledge/faq.md")
        assertEquals(CharLimitStatus.EXCEEDED, knowledgeStats.status)
        assertEquals(1, knowledgeStats.oversizedSections.size)
        assertEquals("Daftar Harga Lengkap", knowledgeStats.oversizedSections.first().title)
    }

    @Test
    fun githubSourceCard_updatesRulesCounterLiveAndDisplaysSkillsAndKnowledgeInfo() {
        val rule1 = GitHubSourceDocument(
            GitHubSourceFileEntry("rules/01-inti.md", GitHubSourceCategory.RULES, "01-inti.md", 100),
            "Gunakan bahasa sopan."
        )
        val rule2 = GitHubSourceDocument(
            GitHubSourceFileEntry("rules/02-panjang.md", GitHubSourceCategory.RULES, "02-panjang.md", 8_200),
            "R".repeat(8_100)
        )
        val skill = GitHubSourceDocument(
            GitHubSourceFileEntry("skills/cek.md", GitHubSourceCategory.SKILLS, "cek.md", 200),
            "---\nname: cek\n---\nCek stok."
        )
        val knowledge = GitHubSourceDocument(
            GitHubSourceFileEntry("knowledge/katalog.md", GitHubSourceCategory.KNOWLEDGE, "katalog.md", 8_500),
            "# Katalog\n" + "K".repeat(8_200)
        )
        val docs = listOf(rule1, rule2, skill, knowledge)
        val manifest = GitHubSourceManifest(
            repoUrl = "https://github.com/owner/repo",
            branch = "main",
            resolvedBranch = "main",
            syncedAtMs = 1_700_000_000_000L,
            files = docs.map { it.entry }
        )

        var currentSettings by mutableStateOf(
            AppSettings(
                githubSourceEnabled = true,
                githubHasSyncedOnce = true,
                githubSelectedPaths = docs.map { it.entry.path }.toSet()
            )
        )

        composeTestRule.setContent {
            BalasAiTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    GitHubSourceCard(
                        settings = currentSettings,
                        manifest = manifest,
                        documents = docs,
                        syncState = GitHubSyncUiState(),
                        onToggleEnabled = {},
                        onToggleAutoIncludeNew = {},
                        onSync = { _, _, _ -> },
                        onToggleFileSelection = { path, checked ->
                            val next = currentSettings.githubSelectedPaths.toMutableSet()
                            if (checked) next.add(path) else next.remove(path)
                            currentSettings = currentSettings.copy(githubSelectedPaths = next)
                        },
                        onSelectAllCategory = { _, _ -> },
                        onClearLocalData = {},
                        onDismissMessages = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Ringkasan rules/ menampilkan file terpotong saat masih lewat batas
        composeTestRule.onNodeWithTag("github_summary_folder_counter_rules_truncated")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Terpotong: 02-panjang.md", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        // Buka daftar file inline per folder -> pastikan counter skills & knowledge tampil
        composeTestRule.onNodeWithTag("github_toggle_file_list")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("github_list_folder_counter_rules").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("github_list_folder_counter_skills").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("github_list_folder_counter_knowledge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("maks. 2 file dipilih", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("dipilih otomatis per bagian", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Bagian > 8.000", substring = true).performScrollTo().assertIsDisplayed()

        // Buka bottom sheet pemilih file dan lepas centang 02-panjang.md -> counter langsung turun
        composeTestRule.onNodeWithTag("github_pick_files_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(timeoutMillis = 3_000) {
            composeTestRule.onAllNodesWithTag("github_picker_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("github_picker_list")
            .performScrollToNode(hasTestTag("github_file_checkbox_rules/02-panjang.md"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("github_file_checkbox_rules/02-panjang.md").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("github_picker_folder_counter_rules_truncated").assertDoesNotExist()
        composeTestRule.onNodeWithTag("github_summary_folder_counter_rules_truncated").assertDoesNotExist()
    }

    private fun buildZip(vararg entries: Pair<String, String>): ByteArray =
        buildZipBytes(*entries.map { it.first to it.second.toByteArray(Charsets.UTF_8) }.toTypedArray())

    private fun buildZipBytes(vararg entries: Pair<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}

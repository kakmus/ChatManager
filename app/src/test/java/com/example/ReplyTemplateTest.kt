package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppPreferencesRepository
import com.example.data.ReplyTemplateRepository
import com.example.data.SecureKeyStore
import com.example.model.ReplyTemplate
import com.example.model.ReplyTemplateGroup
import com.example.model.ReplyTemplatePushResult
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReplyTemplateTest {

    private lateinit var context: Context
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "reply_template_test_${System.nanoTime()}").apply { mkdirs() }
    }

    private fun buildClient(handler: (Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()

    private fun jsonResponse(request: Request, code: Int, json: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    private fun readRequestBody(request: Request): String {
        val body = request.body ?: return ""
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun encodeGitHubContent(templates: List<ReplyTemplate>, sha: String): String {
        val raw = ReplyTemplateRepository.toRemoteJson(templates)
        val b64 = Base64.encodeToString(raw.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return JSONObject()
            .put("sha", sha)
            .put("content", b64)
            .toString()
    }

    @Test
    fun validation_requiresTitleReplyAndUniqueId() {
        val existing = listOf(
            ReplyTemplate(id = "salam_pagi", title = "Salam", reply = "Halo!", enabled = true)
        )

        val missing = ReplyTemplateRepository.validateTemplate("", "  ", " ", existing)
        assertFalse(missing.isValid)
        assertNotNull(missing.idError)
        assertNotNull(missing.titleError)
        assertNotNull(missing.replyError)

        val duplicate = ReplyTemplateRepository.validateTemplate("SALAM_PAGI", "Baru", "Isi", existing)
        assertFalse(duplicate.isValid)
        assertNotNull(duplicate.idError)

        val editSelf = ReplyTemplateRepository.validateTemplate(
            id = "salam_pagi",
            title = "Salam Updated",
            reply = "Halo Kak!",
            existingTemplates = existing,
            editingOriginalId = "salam_pagi"
        )
        assertTrue(editSelf.isValid)
    }

    @Test
    fun crudPersistsLocallyAndMarksUnsentWithoutWritingToken() {
        val repo = ReplyTemplateRepository(tempDir)
        val addRes = repo.addTemplate("jam_buka", "Jam Buka", "Kami buka jam 09.00-21.00.", true)
        assertTrue(addRes.isValid)
        assertTrue(repo.state.value.hasUnsentChanges)

        repo.toggleEnabled("jam_buka", false)
        assertFalse(repo.state.value.templates.first().enabled)

        val reloaded = ReplyTemplateRepository(tempDir)
        assertEquals(1, reloaded.state.value.templates.size)
        assertEquals("Jam Buka", reloaded.state.value.templates.first().title)
        assertFalse(reloaded.state.value.templates.first().enabled)
        assertTrue(reloaded.state.value.hasUnsentChanges)

        val stateFileText = File(tempDir, "${ReplyTemplateRepository.DIR_NAME}/${ReplyTemplateRepository.STATE_FILE_NAME}")
            .readText(Charsets.UTF_8)
        assertFalse(stateFileText.contains("ghp_"))
        assertFalse(stateFileText.contains("token", ignoreCase = true))

        reloaded.deleteTemplate("jam_buka")
        assertTrue(reloaded.state.value.templates.isEmpty())
        assertTrue(reloaded.state.value.hasUnsentChanges)
    }

    @Test
    fun syncFromGitHub_preservesUnsentLocalChanges() = runBlocking {
        val remoteTemplates = listOf(
            ReplyTemplate(id = "from_gh", title = "Dari GitHub", reply = "Isi GH", enabled = true)
        )
        val client = buildClient { req ->
            assertEquals("GET", req.method)
            jsonResponse(req, 200, encodeGitHubContent(remoteTemplates, sha = "sha_remote_2"))
        }

        val repo = ReplyTemplateRepository(tempDir, httpClient = client)
        repo.addTemplate("local_edit", "Edit Lokal", "Belum dikirim", true)

        val result = repo.syncFromGitHub(
            rawRepoUrl = "https://github.com/owner/repo",
            rawBranch = "main",
            rawToken = "ghp_secret_test_token"
        )
        assertTrue(result.isSuccess)
        val outcome = result.getOrThrow()
        assertTrue(outcome.preservedLocalUnsent)
        assertTrue(outcome.remoteChangedWhileDirty)
        assertEquals(1, repo.state.value.templates.size)
        assertEquals("local_edit", repo.state.value.templates.first().id)
        assertTrue(repo.state.value.hasUnsentChanges)
    }

    @Test
    fun pushToGitHub_createsFileWhenMissingAndOmitsSha() = runBlocking {
        val methods = mutableListOf<String>()
        var putBody = ""
        val client = buildClient { req ->
            methods.add(req.method)
            when (req.method) {
                "GET" -> jsonResponse(req, 404, "{\"message\":\"Not Found\"}")
                "PUT" -> {
                    assertEquals("Bearer ghp_write_token", req.header("Authorization"))
                    putBody = readRequestBody(req)
                    jsonResponse(req, 201, "{\"content\":{\"sha\":\"sha_created_1\"}}")
                }
                else -> jsonResponse(req, 500, "{}")
            }
        }

        val repo = ReplyTemplateRepository(tempDir, httpClient = client)
        repo.addTemplate("salam", "Salam", "Halo Kak!", true)

        val result = repo.pushToGitHub(
            rawRepoUrl = "https://github.com/owner/repo",
            rawBranch = "main",
            rawToken = "ghp_write_token"
        )

        assertTrue(result is ReplyTemplatePushResult.Success)
        val success = result as ReplyTemplatePushResult.Success
        assertTrue(success.createdNewFile)
        assertEquals(listOf("GET", "PUT"), methods)
        assertFalse(success.updatedState.hasUnsentChanges)
        assertEquals("sha_created_1", success.updatedState.lastSyncedSha)

        val parsedPut = JSONObject(putBody)
        assertFalse(parsedPut.has("sha"))
        assertEquals("main", parsedPut.getString("branch"))
        val decoded = String(Base64.decode(parsedPut.getString("content"), Base64.NO_WRAP), Charsets.UTF_8)
        assertTrue(decoded.contains("Halo Kak!"))
    }

    @Test
    fun pushToGitHub_detectsRemoteConflictWithoutOverwritingAndAllowsForceOverwrite() = runBlocking {
        val remoteTemplates = listOf(
            ReplyTemplate(id = "remote_id", title = "Remote", reply = "Versi GitHub", enabled = true)
        )
        val methods = mutableListOf<String>()
        var lastPutSha: String? = null
        val client = buildClient { req ->
            methods.add(req.method)
            when (req.method) {
                "GET" -> jsonResponse(req, 200, encodeGitHubContent(remoteTemplates, sha = "sha_new_remote"))
                "PUT" -> {
                    lastPutSha = JSONObject(readRequestBody(req)).optString("sha")
                    jsonResponse(req, 200, "{\"content\":{\"sha\":\"sha_after_overwrite\"}}")
                }
                else -> jsonResponse(req, 500, "{}")
            }
        }

        val repo = ReplyTemplateRepository(tempDir, httpClient = client)
        repo.applyRemoteVersion(
            remoteTemplates = listOf(ReplyTemplate(id = "old", title = "Old", reply = "Old")),
            remoteSha = "sha_old",
            repoUrl = "https://github.com/owner/repo",
            branch = "main"
        )
        repo.addTemplate("hp_edit", "Versi HP", "Dari HP", true)

        val conflictRes = repo.pushToGitHub(
            rawRepoUrl = "https://github.com/owner/repo",
            rawBranch = "main",
            rawToken = "ghp_write_token",
            forceOverwrite = false
        )
        assertTrue(conflictRes is ReplyTemplatePushResult.Conflict)
        assertEquals(listOf("GET"), methods)
        assertEquals("sha_new_remote", (conflictRes as ReplyTemplatePushResult.Conflict).conflict.remoteSha)
        assertTrue(repo.state.value.hasUnsentChanges)

        val overwriteRes = repo.pushToGitHub(
            rawRepoUrl = "https://github.com/owner/repo",
            rawBranch = "main",
            rawToken = "ghp_write_token",
            forceOverwrite = true
        )
        assertTrue(overwriteRes is ReplyTemplatePushResult.Success)
        assertEquals("sha_new_remote", lastPutSha)
        assertEquals("sha_after_overwrite", repo.state.value.lastSyncedSha)
        assertFalse(repo.state.value.hasUnsentChanges)
    }

    @Test
    fun pushToGitHub_mapsErrorsClearlyWithoutLeakingToken() = runBlocking {
        val secretToken = "ghp_super_secret_12345"

        val repoEmptyToken = ReplyTemplateRepository(tempDir, httpClient = buildClient { jsonResponse(it, 200, "{}") })
        val emptyErr = repoEmptyToken.pushToGitHub("https://github.com/owner/repo", "main", "   ")
        assertTrue(emptyErr is ReplyTemplatePushResult.Failure)
        assertTrue((emptyErr as ReplyTemplatePushResult.Failure).message.contains("Token GitHub belum diatur"))

        // 401
        val repo401 = ReplyTemplateRepository(tempDir, httpClient = buildClient { jsonResponse(it, 401, "{}") })
        val err401 = repo401.pushToGitHub("https://github.com/owner/repo", "main", secretToken)
        assertTrue(err401 is ReplyTemplatePushResult.Failure)
        assertTrue((err401 as ReplyTemplatePushResult.Failure).message.contains("401"))
        assertFalse(err401.message.contains(secretToken))

        // 403 on PUT (missing write scope)
        val client403 = buildClient { req ->
            if (req.method == "GET") jsonResponse(req, 404, "{}")
            else jsonResponse(req, 403, "{}")
        }
        val repo403 = ReplyTemplateRepository(tempDir, httpClient = client403)
        repo403.addTemplate("a", "Judul", "Balasan")
        val err403 = repo403.pushToGitHub("https://github.com/owner/repo", "main", secretToken)
        assertTrue(err403 is ReplyTemplatePushResult.Failure)
        assertTrue((err403 as ReplyTemplatePushResult.Failure).message.contains("Izin tulis"))

        // 404 on PUT
        val client404Put = buildClient { req ->
            if (req.method == "GET") jsonResponse(req, 404, "{}")
            else jsonResponse(req, 404, "{}")
        }
        val repo404 = ReplyTemplateRepository(tempDir, httpClient = client404Put)
        repo404.addTemplate("b", "Judul", "Balasan")
        val err404 = repo404.pushToGitHub("https://github.com/owner/repo", "main", secretToken)
        assertTrue(err404 is ReplyTemplatePushResult.Failure)
        assertTrue((err404 as ReplyTemplatePushResult.Failure).message.contains("404"))

        // 409 on PUT
        val client409 = buildClient { req ->
            if (req.method == "GET") jsonResponse(req, 404, "{}")
            else jsonResponse(req, 409, "{}")
        }
        val repo409 = ReplyTemplateRepository(tempDir, httpClient = client409)
        repo409.addTemplate("c", "Judul", "Balasan")
        val err409 = repo409.pushToGitHub("https://github.com/owner/repo", "main", secretToken)
        assertTrue(err409 is ReplyTemplatePushResult.Failure)
        assertTrue((err409 as ReplyTemplatePushResult.Failure).message.contains("409"))

        // Offline
        val repoOffline = ReplyTemplateRepository(tempDir, httpClient = buildClient { throw UnknownHostException("offline") })
        val errOffline = repoOffline.pushToGitHub("https://github.com/owner/repo", "main", secretToken)
        assertTrue(errOffline is ReplyTemplatePushResult.Failure)
        assertTrue((errOffline as ReplyTemplatePushResult.Failure).message.contains("offline", ignoreCase = true))
        assertFalse(errOffline.message.contains(secretToken))
    }

    @Test
    fun legacyPlainGitHubToken_migratesToSecureKeyStoreAndIsRemovedFromPlainPrefs() {
        val plainPrefs = context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE)
        plainPrefs.edit().putString("github_token", "ghp_legacy_plain_token").commit()

        val keyStore = SecureKeyStore(context)
        keyStore.clearGitHubToken()
        val prefsRepo = AppPreferencesRepository(context, keyStore)

        assertEquals("ghp_legacy_plain_token", prefsRepo.settings.value.githubToken)
        assertEquals("ghp_legacy_plain_token", keyStore.getGitHubToken())
        assertFalse(plainPrefs.contains("github_token"))
        assertNull(plainPrefs.getString("github_token", null))
    }

    @Test
    fun groupsCrud_validatesUniqueNameReordersAndMarksUnsent() {
        val repo = ReplyTemplateRepository(tempDir)
        val (emptyRes, _) = repo.addGroup("   ")
        assertFalse(emptyRes.isValid)
        assertNotNull(emptyRes.nameError)

        val (add1Res, g1) = repo.addGroup("Sapaan")
        assertTrue(add1Res.isValid)
        assertNotNull(g1)
        assertTrue(repo.state.value.hasUnsentChanges)

        val (dupRes, _) = repo.addGroup("sapaan")
        assertFalse(dupRes.isValid)
        assertNotNull(dupRes.nameError)

        val (add2Res, g2) = repo.addGroup("Harga & Promo")
        assertTrue(add2Res.isValid)
        assertNotNull(g2)

        assertEquals(listOf("Sapaan", "Harga & Promo"), repo.state.value.sortedGroups().map { it.name })

        // Reorder: move second group up
        assertTrue(repo.moveGroup(g2!!.id, moveUp = true))
        assertEquals(listOf("Harga & Promo", "Sapaan"), repo.state.value.sortedGroups().map { it.name })
        assertEquals(listOf(0, 1), repo.state.value.sortedGroups().map { it.order })

        // Rename validation against duplicate
        val renameDup = repo.renameGroup(g1!!.id, "harga & promo")
        assertFalse(renameDup.isValid)
        val renameOk = repo.renameGroup(g1.id, "Sambutan")
        assertTrue(renameOk.isValid)

        // Persists across reload
        val reloaded = ReplyTemplateRepository(tempDir)
        assertEquals(listOf("Harga & Promo", "Sambutan"), reloaded.state.value.sortedGroups().map { it.name })
        assertTrue(reloaded.state.value.hasUnsentChanges)
    }

    @Test
    fun deleteGroup_movesTemplatesToUngroupedWithoutDeletingThem() {
        val repo = ReplyTemplateRepository(tempDir)
        val (_, group) = repo.addGroup("Komplain")
        repo.addTemplate("t1", "Minta Maaf", "Mohon maaf Kak.", true, groupId = group!!.id)
        repo.addTemplate("t2", "Info Garansi", "Garansi 7 hari.", true, groupId = null)

        val affected = repo.deleteGroup(group.id)
        assertEquals(1, affected)
        assertTrue(repo.state.value.groups.isEmpty())
        assertEquals(2, repo.state.value.templates.size)
        assertNull(repo.state.value.templates.first { it.id == "t1" }.groupId)
        assertNull(repo.state.value.templates.first { it.id == "t2" }.groupId)
        assertTrue(repo.state.value.hasUnsentChanges)
    }

    @Test
    fun duplicateAndBulkMoveTemplates_workAndMarkUnsent() {
        val repo = ReplyTemplateRepository(tempDir)
        val (_, gA) = repo.addGroup("A")
        val (_, gB) = repo.addGroup("B")
        repo.addTemplate("salam", "Salam", "Halo!", true, groupId = gA!!.id)

        val copy1 = repo.duplicateTemplate("salam")
        val copy2 = repo.duplicateTemplate("salam")
        assertNotNull(copy1)
        assertNotNull(copy2)
        assertEquals("salam_salinan", copy1!!.id)
        assertEquals("salam_salinan_2", copy2!!.id)
        assertEquals("Halo!", copy1.reply)
        assertEquals(gA.id, copy1.groupId)
        assertTrue(copy1.title.contains("Salinan"))

        val movedToB = repo.moveTemplatesToGroup(setOf("salam", copy1.id), gB!!.id)
        assertEquals(2, movedToB)
        assertEquals(gB.id, repo.state.value.templates.first { it.id == "salam" }.groupId)
        assertEquals(gB.id, repo.state.value.templates.first { it.id == copy1.id }.groupId)
        assertEquals(gA.id, repo.state.value.templates.first { it.id == copy2.id }.groupId)

        // Move back to Tanpa grup (null)
        val movedToNone = repo.moveTemplatesToGroup(setOf("salam", copy1.id), null)
        assertEquals(2, movedToNone)
        assertNull(repo.state.value.templates.first { it.id == "salam" }.groupId)
        assertTrue(repo.state.value.hasUnsentChanges)
    }

    @Test
    fun jsonFormat_isBackwardsCompatibleAndIncludesGroupsAndGroupId() {
        val legacyJson = """
            {
              "version": 1,
              "templates": [
                {
                  "id": "lama_1",
                  "title": "Templat Lama",
                  "reply": "Halo dari format lama",
                  "enabled": true,
                  "updatedAtMs": 123456
                }
              ]
            }
        """.trimIndent()

        val (legacyGroups, legacyTemplates) = ReplyTemplateRepository.parseRemoteBundle(legacyJson)
        assertTrue(legacyGroups.isEmpty())
        assertEquals(1, legacyTemplates.size)
        assertEquals("lama_1", legacyTemplates.first().id)
        assertNull(legacyTemplates.first().groupId)

        val groups = listOf(
            ReplyTemplateGroup(id = "sapaan", name = "Sapaan", order = 0),
            ReplyTemplateGroup(id = "harga", name = "Harga", order = 1)
        )
        val templates = listOf(
            ReplyTemplate(id = "t1", title = "Halo", reply = "Hai Kak", enabled = true, updatedAtMs = 999L, groupId = "sapaan"),
            ReplyTemplate(id = "t2", title = "Umum", reply = "Siap", enabled = false, updatedAtMs = 1000L, groupId = null)
        )
        val encoded = ReplyTemplateRepository.toRemoteJson(templates, groups)
        val root = JSONObject(encoded)
        assertEquals(1, root.getInt("version"))
        assertEquals(2, root.getJSONArray("groups").length())

        val (parsedGroups, parsedTemplates) = ReplyTemplateRepository.parseRemoteBundle(encoded)
        assertEquals(groups, parsedGroups)
        assertEquals(templates, parsedTemplates)
    }

    @Test
    fun pushAndConflict_includeGroupsAndPreserveLocalGroupEditsOnSync() = runBlocking {
        val remoteGroups = listOf(ReplyTemplateGroup(id = "gh_g", name = "Dari GH", order = 0))
        val remoteTemplates = listOf(
            ReplyTemplate(id = "gh_t", title = "Remote", reply = "Isi GH", enabled = true, groupId = "gh_g")
        )
        val remoteJson = ReplyTemplateRepository.toRemoteJson(remoteTemplates, remoteGroups)
        val remoteEncoded = JSONObject()
            .put("sha", "sha_remote_groups")
            .put("content", Base64.encodeToString(remoteJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            .toString()

        var putDecoded = ""
        val client = buildClient { req ->
            when (req.method) {
                "GET" -> jsonResponse(req, 200, remoteEncoded)
                "PUT" -> {
                    val b64 = JSONObject(readRequestBody(req)).getString("content")
                    putDecoded = String(Base64.decode(b64, Base64.NO_WRAP), Charsets.UTF_8)
                    jsonResponse(req, 200, "{\"content\":{\"sha\":\"sha_after_push\"}}")
                }
                else -> jsonResponse(req, 500, "{}")
            }
        }

        val repo = ReplyTemplateRepository(tempDir, httpClient = client)
        repo.applyRemoteVersion(
            remoteTemplates = emptyList(),
            remoteSha = "sha_old",
            repoUrl = "https://github.com/owner/repo",
            branch = "main",
            remoteGroups = emptyList()
        )
        val (_, localGroup) = repo.addGroup("Lokal")
        repo.addTemplate("loc_t", "Lokal", "Halo lokal", true, groupId = localGroup!!.id)

        // Sync while dirty must preserve local group and template
        val syncOutcome = repo.syncFromGitHub("https://github.com/owner/repo", "main", "ghp_tok").getOrThrow()
        assertTrue(syncOutcome.preservedLocalUnsent)
        assertEquals(listOf("Lokal"), repo.state.value.groups.map { it.name })

        // Push detects conflict and carries remoteGroups
        val conflictRes = repo.pushToGitHub("https://github.com/owner/repo", "main", "ghp_tok")
        assertTrue(conflictRes is ReplyTemplatePushResult.Conflict)
        val conflict = (conflictRes as ReplyTemplatePushResult.Conflict).conflict
        assertEquals(remoteGroups, conflict.remoteGroups)

        // Force overwrite pushes groups and groupId to GitHub
        val overwriteRes = repo.pushToGitHub("https://github.com/owner/repo", "main", "ghp_tok", forceOverwrite = true)
        assertTrue(overwriteRes is ReplyTemplatePushResult.Success)
        val (pushedGroups, pushedTemplates) = ReplyTemplateRepository.parseRemoteBundle(putDecoded)
        assertEquals(listOf("Lokal"), pushedGroups.map { it.name })
        assertEquals(localGroup.id, pushedTemplates.first().groupId)
    }
}

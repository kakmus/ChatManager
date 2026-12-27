package com.example.data

import android.content.Context
import android.util.Base64
import com.example.model.ReplyTemplate
import com.example.model.ReplyTemplateConflict
import com.example.model.ReplyTemplateGroup
import com.example.model.ReplyTemplateGroupValidationResult
import com.example.model.ReplyTemplateLocalState
import com.example.model.ReplyTemplatePushResult
import com.example.model.ReplyTemplateSyncOutcome
import com.example.model.ReplyTemplateValidationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale

data class RemoteTemplatesSnapshot(
    val exists: Boolean,
    val sha: String? = null,
    val templates: List<ReplyTemplate> = emptyList(),
    val groups: List<ReplyTemplateGroup> = emptyList()
)

class ReplyTemplateRepository(
    private val rootBaseDir: File,
    private val httpClient: OkHttpClient = GitHubSourceRepository.defaultHttpClient(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(rootBaseDir = context.filesDir)

    private val storageDir: File
        get() = File(rootBaseDir, DIR_NAME)

    private val stateFile: File
        get() = File(storageDir, STATE_FILE_NAME)

    private val _state = MutableStateFlow(loadStateFromDisk())
    val state: StateFlow<ReplyTemplateLocalState> = _state.asStateFlow()

    fun addTemplate(
        id: String,
        title: String,
        reply: String,
        enabled: Boolean = true,
        groupId: String? = null
    ): ReplyTemplateValidationResult {
        val cleanId = id.trim()
        val cleanTitle = title.trim()
        val cleanReply = reply.trim()
        val current = _state.value
        val validation = validateTemplate(
            id = cleanId,
            title = cleanTitle,
            reply = cleanReply,
            existingTemplates = current.templates,
            editingOriginalId = null
        )
        if (!validation.isValid) return validation

        val normalizedGroupId = normalizeGroupId(groupId, current.groups)
        val next = current.copy(
            templates = current.templates + ReplyTemplate(
                id = cleanId,
                title = cleanTitle,
                reply = cleanReply,
                enabled = enabled,
                updatedAtMs = clock(),
                groupId = normalizedGroupId
            ),
            hasUnsentChanges = true
        )
        saveAndEmit(next)
        return validation
    }

    fun updateTemplate(
        originalId: String,
        newId: String,
        title: String,
        reply: String,
        enabled: Boolean,
        groupId: String? = null
    ): ReplyTemplateValidationResult {
        val cleanId = newId.trim()
        val cleanTitle = title.trim()
        val cleanReply = reply.trim()
        val current = _state.value
        val validation = validateTemplate(
            id = cleanId,
            title = cleanTitle,
            reply = cleanReply,
            existingTemplates = current.templates,
            editingOriginalId = originalId
        )
        if (!validation.isValid) return validation

        val normalizedGroupId = normalizeGroupId(groupId, current.groups)
        val updatedList = current.templates.map { item ->
            if (item.id.equals(originalId, ignoreCase = true)) {
                item.copy(
                    id = cleanId,
                    title = cleanTitle,
                    reply = cleanReply,
                    enabled = enabled,
                    updatedAtMs = clock(),
                    groupId = normalizedGroupId
                )
            } else {
                item
            }
        }
        saveAndEmit(current.copy(templates = updatedList, hasUnsentChanges = true))
        return validation
    }

    fun duplicateTemplate(sourceId: String): ReplyTemplate? {
        val current = _state.value
        val source = current.templates.firstOrNull { it.id == sourceId } ?: return null
        val newId = generateUniqueCopyId(source.id, current.templates)
        val copyTitle = "${source.title} (Salinan)"
        val duplicated = source.copy(
            id = newId,
            title = copyTitle,
            updatedAtMs = clock()
        )
        val insertIndex = current.templates.indexOfFirst { it.id == sourceId } + 1
        val nextList = current.templates.toMutableList().apply {
            add(insertIndex.coerceIn(0, size), duplicated)
        }
        saveAndEmit(current.copy(templates = nextList, hasUnsentChanges = true))
        return duplicated
    }

    fun moveTemplatesToGroup(templateIds: Set<String>, targetGroupId: String?): Int {
        if (templateIds.isEmpty()) return 0
        val current = _state.value
        val normalizedTarget = normalizeGroupId(targetGroupId, current.groups)
        var movedCount = 0
        val now = clock()
        val updated = current.templates.map { item ->
            if (item.id in templateIds && item.groupId != normalizedTarget) {
                movedCount++
                item.copy(groupId = normalizedTarget, updatedAtMs = now)
            } else {
                item
            }
        }
        if (movedCount > 0) {
            saveAndEmit(current.copy(templates = updated, hasUnsentChanges = true))
        }
        return movedCount
    }

    fun addGroup(rawName: String): Pair<ReplyTemplateGroupValidationResult, ReplyTemplateGroup?> {
        val cleanName = rawName.trim()
        val current = _state.value
        val validation = validateGroupName(cleanName, current.groups, editingGroupId = null)
        if (!validation.isValid) return validation to null

        val newId = generateUniqueGroupId(cleanName, current.groups)
        val nextOrder = (current.groups.maxOfOrNull { it.order } ?: -1) + 1
        val newGroup = ReplyTemplateGroup(id = newId, name = cleanName, order = nextOrder)
        val sortedNext = normalizeGroupOrders(current.groups + newGroup)
        saveAndEmit(current.copy(groups = sortedNext, hasUnsentChanges = true))
        return validation to sortedNext.first { it.id == newId }
    }

    fun renameGroup(groupId: String, rawNewName: String): ReplyTemplateGroupValidationResult {
        val cleanName = rawNewName.trim()
        val current = _state.value
        if (current.groups.none { it.id == groupId }) {
            return ReplyTemplateGroupValidationResult(isValid = false, nameError = "Grup tidak ditemukan.")
        }
        val validation = validateGroupName(cleanName, current.groups, editingGroupId = groupId)
        if (!validation.isValid) return validation

        val updatedGroups = current.groups.map { g ->
            if (g.id == groupId) g.copy(name = cleanName) else g
        }
        saveAndEmit(current.copy(groups = updatedGroups, hasUnsentChanges = true))
        return validation
    }

    fun moveGroup(groupId: String, moveUp: Boolean): Boolean {
        val current = _state.value
        val sorted = current.sortedGroups().toMutableList()
        val index = sorted.indexOfFirst { it.id == groupId }
        if (index < 0) return false
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in sorted.indices) return false
        val moved = sorted.removeAt(index)
        sorted.add(targetIndex, moved)
        val reindexed = sorted.mapIndexed { idx, group -> group.copy(order = idx) }
        saveAndEmit(current.copy(groups = reindexed, hasUnsentChanges = true))
        return true
    }

    fun deleteGroup(groupId: String): Int {
        val current = _state.value
        if (current.groups.none { it.id == groupId }) return 0
        val remainingGroups = normalizeGroupOrders(current.groups.filterNot { it.id == groupId })
        var affectedTemplates = 0
        val now = clock()
        val updatedTemplates = current.templates.map { tpl ->
            if (tpl.groupId == groupId) {
                affectedTemplates++
                tpl.copy(groupId = null, updatedAtMs = now)
            } else {
                tpl
            }
        }
        saveAndEmit(
            current.copy(
                groups = remainingGroups,
                templates = updatedTemplates,
                hasUnsentChanges = true
            )
        )
        return affectedTemplates
    }

    fun toggleEnabled(id: String, enabled: Boolean) {
        val current = _state.value
        val updated = current.templates.map { item ->
            if (item.id == id) {
                item.copy(enabled = enabled, updatedAtMs = clock())
            } else {
                item
            }
        }
        if (updated != current.templates) {
            saveAndEmit(current.copy(templates = updated, hasUnsentChanges = true))
        }
    }

    fun deleteTemplate(id: String) {
        val current = _state.value
        val updated = current.templates.filterNot { it.id == id }
        if (updated.size != current.templates.size) {
            saveAndEmit(current.copy(templates = updated, hasUnsentChanges = true))
        }
    }

    fun applyRemoteVersion(
        remoteTemplates: List<ReplyTemplate>,
        remoteSha: String?,
        repoUrl: String,
        branch: String,
        remoteGroups: List<ReplyTemplateGroup> = emptyList()
    ): ReplyTemplateLocalState {
        val updated = ReplyTemplateLocalState(
            templates = remoteTemplates,
            groups = normalizeGroupOrders(remoteGroups),
            hasUnsentChanges = false,
            lastSyncedSha = remoteSha,
            lastSyncedRepoUrl = repoUrl.trim(),
            lastSyncedBranch = branch.trim(),
            lastSyncedAtMs = clock()
        )
        saveAndEmit(updated)
        return updated
    }

    suspend fun syncFromGitHub(
        rawRepoUrl: String,
        rawBranch: String,
        rawToken: String
    ): Result<ReplyTemplateSyncOutcome> = withContext(Dispatchers.IO) {
        val repoRef = GitHubSourceRepository.parseRepoUrl(rawRepoUrl)
            .getOrElse { return@withContext Result.failure(it) }
        val branch = GitHubSourceRepository.validateBranch(rawBranch)
            .getOrElse { return@withContext Result.failure(it) }
        val token = rawToken.trim()

        val remote = fetchRemoteSnapshot(repoRef.owner, repoRef.repo, branch, token)
            .getOrElse { return@withContext Result.failure(it) }

        val current = _state.value
        if (current.hasUnsentChanges) {
            val remoteChanged = remote.sha != current.lastSyncedSha &&
                !(remote.sha == null && current.lastSyncedSha == null)
            val info = if (remoteChanged) {
                "Perubahan lokal templat dipertahankan (belum dikirim). Versi GitHub berbeda — tinjau saat mengirim."
            } else {
                "Perubahan lokal templat dipertahankan (belum dikirim)."
            }
            return@withContext Result.success(
                ReplyTemplateSyncOutcome(
                    state = current,
                    preservedLocalUnsent = true,
                    remoteFileExists = remote.exists,
                    remoteChangedWhileDirty = remoteChanged,
                    infoMessage = info
                )
            )
        }

        if (!remote.exists) {
            val updated = current.copy(
                lastSyncedSha = null,
                lastSyncedRepoUrl = repoRef.canonicalUrl,
                lastSyncedBranch = branch,
                lastSyncedAtMs = clock()
            )
            saveAndEmit(updated)
            return@withContext Result.success(
                ReplyTemplateSyncOutcome(
                    state = updated,
                    preservedLocalUnsent = false,
                    remoteFileExists = false,
                    infoMessage = "File $REMOTE_TEMPLATE_PATH belum ada di GitHub. Anda dapat membuatnya dengan Kirim ke GitHub."
                )
            )
        }

        val updated = applyRemoteVersion(
            remoteTemplates = remote.templates,
            remoteSha = remote.sha,
            repoUrl = repoRef.canonicalUrl,
            branch = branch,
            remoteGroups = remote.groups
        )
        val groupSuffix = if (updated.groups.isNotEmpty()) ", ${updated.groups.size} grup" else ""
        Result.success(
            ReplyTemplateSyncOutcome(
                state = updated,
                preservedLocalUnsent = false,
                remoteFileExists = true,
                infoMessage = "Templat tersinkron dari GitHub (${updated.templates.size} templat$groupSuffix)."
            )
        )
    }

    suspend fun pushToGitHub(
        rawRepoUrl: String,
        rawBranch: String,
        rawToken: String,
        forceOverwrite: Boolean = false
    ): ReplyTemplatePushResult = withContext(Dispatchers.IO) {
        val token = rawToken.trim()
        if (token.isEmpty()) {
            return@withContext ReplyTemplatePushResult.Failure(
                message = "Token GitHub belum diatur. Isi token dengan izin tulis (Contents: Read and write) di menu Sumber GitHub."
            )
        }
        val repoRef = GitHubSourceRepository.parseRepoUrl(rawRepoUrl)
            .getOrElse {
                return@withContext ReplyTemplatePushResult.Failure(
                    message = "URL repositori GitHub belum diatur atau tidak valid. Atur di menu Sumber GitHub."
                )
            }
        val branch = GitHubSourceRepository.validateBranch(rawBranch)
            .getOrElse {
                return@withContext ReplyTemplatePushResult.Failure(
                    message = it.message ?: "Nama branch tidak valid."
                )
            }

        val current = _state.value
        val remote = fetchRemoteSnapshot(repoRef.owner, repoRef.repo, branch, token)
            .getOrElse { err ->
                val msg = GitHubSourceRepository.sanitizeError(err.message, token)
                val code = (err as? GitHubHttpException)?.code
                return@withContext ReplyTemplatePushResult.Failure(message = msg, code = code)
            }

        // Cek konflik sebelum menimpa versi GitHub
        if (!forceOverwrite) {
            val remoteDeletedAfterSync = !remote.exists && !current.lastSyncedSha.isNullOrBlank()
            val remoteModifiedAfterSync = remote.exists &&
                (current.lastSyncedSha.isNullOrBlank() || remote.sha != current.lastSyncedSha)
            if (remoteDeletedAfterSync || remoteModifiedAfterSync) {
                return@withContext ReplyTemplatePushResult.Conflict(
                    ReplyTemplateConflict(
                        remoteSha = remote.sha,
                        remoteTemplates = remote.templates,
                        remoteGroups = remote.groups,
                        remoteDeleted = remoteDeletedAfterSync
                    )
                )
            }
        }

        val contentJson = toRemoteJson(current.templates, current.sortedGroups())
        val encodedContent = Base64.encodeToString(contentJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val bodyObj = JSONObject()
            .put("message", if (remote.exists) "Perbarui templates/balasan.json dari BalasAI" else "Buat templates/balasan.json dari BalasAI")
            .put("content", encodedContent)
        if (branch.isNotEmpty()) {
            bodyObj.put("branch", branch)
        }
        if (remote.exists && !remote.sha.isNullOrBlank()) {
            bodyObj.put("sha", remote.sha)
        }

        val url = "https://${GitHubSourceRepository.ALLOWED_TOKEN_HOST}/repos/${repoRef.owner}/${repoRef.repo}/contents/$REMOTE_TEMPLATE_PATH"
        val request = buildAuthorizedRequest(url, token)
            .put(bodyObj.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val noRedirectClient = httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        val response = try {
            noRedirectClient.newCall(request).execute()
        } catch (e: UnknownHostException) {
            return@withContext ReplyTemplatePushResult.Failure(message = OFFLINE_MESSAGE)
        } catch (e: ConnectException) {
            return@withContext ReplyTemplatePushResult.Failure(message = OFFLINE_MESSAGE)
        } catch (e: SocketTimeoutException) {
            return@withContext ReplyTemplatePushResult.Failure(message = OFFLINE_MESSAGE)
        } catch (e: IOException) {
            return@withContext ReplyTemplatePushResult.Failure(
                message = "Gagal mengirim ke GitHub: ${GitHubSourceRepository.sanitizeError(e.message, token)}"
            )
        }

        response.use { resp ->
            if (!resp.isSuccessful) {
                val msg = mapHttpError(resp.code, isWrite = true)
                return@withContext ReplyTemplatePushResult.Failure(message = msg, code = resp.code)
            }
            val respBody = resp.body?.string().orEmpty()
            val newSha = runCatching {
                JSONObject(respBody).optJSONObject("content")?.optString("sha")?.takeIf { it.isNotBlank() }
            }.getOrNull() ?: remote.sha

            val updated = current.copy(
                hasUnsentChanges = false,
                lastSyncedSha = newSha,
                lastSyncedRepoUrl = repoRef.canonicalUrl,
                lastSyncedBranch = branch,
                lastSyncedAtMs = clock()
            )
            saveAndEmit(updated)
            return@withContext ReplyTemplatePushResult.Success(
                updatedState = updated,
                createdNewFile = !remote.exists
            )
        }
    }

    private fun fetchRemoteSnapshot(
        owner: String,
        repo: String,
        branch: String,
        token: String
    ): Result<RemoteTemplatesSnapshot> {
        val baseUrl = "https://${GitHubSourceRepository.ALLOWED_TOKEN_HOST}/repos/$owner/$repo/contents/$REMOTE_TEMPLATE_PATH"
        val url = if (branch.isNotEmpty()) {
            val encodedRef = URLEncoder.encode(branch, "UTF-8").replace("+", "%20")
            "$baseUrl?ref=$encodedRef"
        } else {
            baseUrl
        }

        val uri = runCatching { URI(url) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("URL GitHub tidak valid."))
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            !uri.host.equals(GitHubSourceRepository.ALLOWED_TOKEN_HOST, ignoreCase = true)
        ) {
            return Result.failure(SecurityException("Koneksi non-HTTPS atau host tidak diizinkan ditolak."))
        }

        val noRedirectClient = httpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        val request = buildAuthorizedRequest(url, token).get().build()
        val response = try {
            noRedirectClient.newCall(request).execute()
        } catch (_: UnknownHostException) {
            return Result.failure(IOException(OFFLINE_MESSAGE))
        } catch (_: ConnectException) {
            return Result.failure(IOException(OFFLINE_MESSAGE))
        } catch (_: SocketTimeoutException) {
            return Result.failure(IOException(OFFLINE_MESSAGE))
        } catch (e: IOException) {
            return Result.failure(IOException("Gagal mengambil templat dari GitHub: ${GitHubSourceRepository.sanitizeError(e.message, token)}"))
        }

        response.use { resp ->
            if (resp.code == 404) {
                return Result.success(RemoteTemplatesSnapshot(exists = false))
            }
            if (!resp.isSuccessful) {
                return Result.failure(GitHubHttpException(resp.code, mapHttpError(resp.code, isWrite = false)))
            }
            val rawBody = resp.body?.string().orEmpty()
            return runCatching {
                val root = JSONObject(rawBody)
                val sha = root.optString("sha").takeIf { it.isNotBlank() }
                val encoded = root.optString("content").replace("\n", "").replace("\r", "")
                val decoded = if (encoded.isNotEmpty()) {
                    String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
                } else {
                    ""
                }
                val (parsedGroups, parsedTemplates) = parseRemoteBundle(decoded)
                RemoteTemplatesSnapshot(
                    exists = true,
                    sha = sha,
                    templates = parsedTemplates,
                    groups = parsedGroups
                )
            }.recoverCatching { err ->
                throw IOException("Format $REMOTE_TEMPLATE_PATH di GitHub tidak valid: ${GitHubSourceRepository.sanitizeError(err.message, token)}")
            }
        }
    }

    private fun buildAuthorizedRequest(url: String, token: String): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "BalasAI-Android")
        val uri = runCatching { URI(url) }.getOrNull()
        if (token.isNotEmpty() && uri?.host.equals(GitHubSourceRepository.ALLOWED_TOKEN_HOST, ignoreCase = true)) {
            builder.header("Authorization", "Bearer $token")
        }
        return builder
    }

    private fun saveAndEmit(next: ReplyTemplateLocalState) {
        saveStateToDisk(next)
        _state.value = next
    }

    private fun loadStateFromDisk(): ReplyTemplateLocalState {
        val file = stateFile
        if (!file.exists() || !file.isFile) return ReplyTemplateLocalState()
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val groups = parseGroupsArray(root.optJSONArray("groups") ?: JSONArray())
            val templates = parseTemplatesArray(root.optJSONArray("templates") ?: JSONArray())
            ReplyTemplateLocalState(
                templates = templates,
                groups = normalizeGroupOrders(groups),
                hasUnsentChanges = root.optBoolean("hasUnsentChanges", false),
                lastSyncedSha = root.optString("lastSyncedSha").takeIf { it.isNotBlank() },
                lastSyncedRepoUrl = root.optString("lastSyncedRepoUrl"),
                lastSyncedBranch = root.optString("lastSyncedBranch"),
                lastSyncedAtMs = root.optLong("lastSyncedAtMs", 0L)
            )
        }.getOrDefault(ReplyTemplateLocalState())
    }

    private fun saveStateToDisk(state: ReplyTemplateLocalState) {
        runCatching {
            if (!storageDir.exists()) {
                storageDir.mkdirs()
            }
            val root = JSONObject()
                .put("hasUnsentChanges", state.hasUnsentChanges)
                .put("lastSyncedSha", state.lastSyncedSha.orEmpty())
                .put("lastSyncedRepoUrl", state.lastSyncedRepoUrl)
                .put("lastSyncedBranch", state.lastSyncedBranch)
                .put("lastSyncedAtMs", state.lastSyncedAtMs)
                .put("groups", buildGroupsArray(state.sortedGroups()))
                .put("templates", buildTemplatesArray(state.templates))
            val tempFile = File(storageDir, "$STATE_FILE_NAME.tmp")
            tempFile.writeText(root.toString(2), Charsets.UTF_8)
            if (!tempFile.renameTo(stateFile)) {
                stateFile.writeText(root.toString(2), Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }

    companion object {
        const val DIR_NAME = "reply_templates"
        const val STATE_FILE_NAME = "state.json"
        const val REMOTE_TEMPLATE_PATH = "templates/balasan.json"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val OFFLINE_MESSAGE =
            "Perangkat sedang offline atau GitHub tidak dapat dijangkau. Perubahan tetap tersimpan lokal."

        fun mapHttpError(code: Int, isWrite: Boolean): String = when (code) {
            401 -> "Token GitHub tidak valid atau kedaluwarsa (HTTP 401). Periksa kembali token Anda."
            403 -> if (isWrite) {
                "Izin tulis GitHub kurang atau akses ditolak (HTTP 403). Pastikan token memiliki izin Contents: Read and write."
            } else {
                "Akses ditolak atau kuota API GitHub habis (HTTP 403). Pastikan token memiliki akses ke repositori."
            }
            404 -> "Repositori, branch, atau file $REMOTE_TEMPLATE_PATH tidak ditemukan (HTTP 404)."
            409 -> "Konflik versi di GitHub (HTTP 409). File berubah di server saat mengirim — sinkronkan atau coba kirim ulang."
            else -> if (isWrite) {
                "Gagal mengirim $REMOTE_TEMPLATE_PATH ke GitHub (HTTP $code)."
            } else {
                "Gagal membaca $REMOTE_TEMPLATE_PATH dari GitHub (HTTP $code)."
            }
        }

        fun slugifyId(rawTitle: String): String {
            val base = rawTitle.trim()
                .lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
            return base.take(40)
        }

        fun validateTemplate(
            id: String,
            title: String,
            reply: String,
            existingTemplates: List<ReplyTemplate>,
            editingOriginalId: String? = null
        ): ReplyTemplateValidationResult {
            val cleanId = id.trim()
            val cleanTitle = title.trim()
            val cleanReply = reply.trim()

            val idError = when {
                cleanId.isEmpty() -> "ID templat wajib diisi."
                !Regex("^[A-Za-z0-9._-]+$").matches(cleanId) ->
                    "ID hanya boleh berisi huruf, angka, titik, strip (-), atau garis bawah (_)."
                existingTemplates.any {
                    it.id.equals(cleanId, ignoreCase = true) &&
                        !it.id.equals(editingOriginalId.orEmpty(), ignoreCase = true)
                } -> "ID '$cleanId' sudah dipakai templat lain."
                else -> null
            }
            val titleError = if (cleanTitle.isEmpty()) "Judul templat wajib diisi." else null
            val replyError = if (cleanReply.isEmpty()) "Isi balasan wajib diisi." else null

            return ReplyTemplateValidationResult(
                isValid = idError == null && titleError == null && replyError == null,
                idError = idError,
                titleError = titleError,
                replyError = replyError
            )
        }

        fun validateGroupName(
            name: String,
            existingGroups: List<ReplyTemplateGroup>,
            editingGroupId: String? = null
        ): ReplyTemplateGroupValidationResult {
            val cleanName = name.trim()
            val nameError = when {
                cleanName.isEmpty() -> "Nama grup wajib diisi."
                existingGroups.any {
                    it.name.trim().equals(cleanName, ignoreCase = true) &&
                        it.id != editingGroupId
                } -> "Nama grup '$cleanName' sudah ada."
                else -> null
            }
            return ReplyTemplateGroupValidationResult(
                isValid = nameError == null,
                nameError = nameError
            )
        }

        fun generateUniqueGroupId(
            name: String,
            existingGroups: List<ReplyTemplateGroup>
        ): String {
            val base = slugifyId(name).ifEmpty { "grup" }
            val existingIds = existingGroups.map { it.id.lowercase(Locale.ROOT) }.toSet()
            if (base.lowercase(Locale.ROOT) !in existingIds) return base
            var counter = 2
            while ("${base}_$counter".lowercase(Locale.ROOT) in existingIds) {
                counter++
            }
            return "${base}_$counter"
        }

        fun generateUniqueCopyId(
            sourceId: String,
            existingTemplates: List<ReplyTemplate>
        ): String {
            val base = "${sourceId.trim().ifEmpty { "templat" }}_salinan"
            val existingIds = existingTemplates.map { it.id.lowercase(Locale.ROOT) }.toSet()
            if (base.lowercase(Locale.ROOT) !in existingIds) return base
            var counter = 2
            while ("${base}_$counter".lowercase(Locale.ROOT) in existingIds) {
                counter++
            }
            return "${base}_$counter"
        }

        private fun normalizeGroupId(rawGroupId: String?, groups: List<ReplyTemplateGroup>): String? {
            val clean = rawGroupId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return if (groups.any { it.id == clean }) clean else null
        }

        private fun normalizeGroupOrders(groups: List<ReplyTemplateGroup>): List<ReplyTemplateGroup> =
            groups
                .sortedWith(compareBy<ReplyTemplateGroup> { it.order }.thenBy { it.name.lowercase(Locale.ROOT) })
                .mapIndexed { idx, g -> g.copy(order = idx) }

        fun toRemoteJson(
            templates: List<ReplyTemplate>,
            groups: List<ReplyTemplateGroup> = emptyList()
        ): String {
            val root = JSONObject()
                .put("version", 1)
                .put("groups", buildGroupsArray(normalizeGroupOrders(groups)))
                .put("templates", buildTemplatesArray(templates))
            return root.toString(2)
        }

        fun parseRemoteBundle(rawJson: String): Pair<List<ReplyTemplateGroup>, List<ReplyTemplate>> {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) return emptyList<ReplyTemplateGroup>() to emptyList()
            if (trimmed.startsWith("[")) {
                return emptyList<ReplyTemplateGroup>() to parseTemplatesArray(JSONArray(trimmed))
            }
            val root = JSONObject(trimmed)
            val groups = normalizeGroupOrders(parseGroupsArray(root.optJSONArray("groups") ?: JSONArray()))
            val templates = parseTemplatesArray(root.optJSONArray("templates") ?: JSONArray())
            return groups to templates
        }

        fun parseRemoteJson(rawJson: String): List<ReplyTemplate> =
            parseRemoteBundle(rawJson).second

        private fun buildGroupsArray(groups: List<ReplyTemplateGroup>): JSONArray {
            val arr = JSONArray()
            groups.forEach { g ->
                arr.put(
                    JSONObject()
                        .put("id", g.id)
                        .put("name", g.name)
                        .put("order", g.order)
                )
            }
            return arr
        }

        private fun parseGroupsArray(arr: JSONArray): List<ReplyTemplateGroup> {
            val out = mutableListOf<ReplyTemplateGroup>()
            val seenIds = mutableSetOf<String>()
            val seenNames = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val name = obj.optString("name").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                val idKey = id.lowercase(Locale.ROOT)
                val nameKey = name.lowercase(Locale.ROOT)
                if (!seenIds.add(idKey) || !seenNames.add(nameKey)) continue
                out.add(
                    ReplyTemplateGroup(
                        id = id,
                        name = name,
                        order = obj.optInt("order", i)
                    )
                )
            }
            return out
        }

        private fun buildTemplatesArray(templates: List<ReplyTemplate>): JSONArray {
            val arr = JSONArray()
            templates.forEach { t ->
                val obj = JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("reply", t.reply)
                    .put("enabled", t.enabled)
                    .put("updatedAtMs", t.updatedAtMs)
                if (!t.groupId.isNullOrBlank()) {
                    obj.put("groupId", t.groupId)
                }
                arr.put(obj)
            }
            return arr
        }

        private fun parseTemplatesArray(arr: JSONArray): List<ReplyTemplate> {
            val out = mutableListOf<ReplyTemplate>()
            val seenIds = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val title = obj.optString("title").trim()
                val reply = obj.optString("reply").trim()
                if (id.isEmpty() || title.isEmpty() || reply.isEmpty()) continue
                val dedupeKey = id.lowercase(Locale.ROOT)
                if (!seenIds.add(dedupeKey)) continue
                val rawGroupId = if (obj.isNull("groupId")) {
                    null
                } else {
                    obj.optString("groupId").trim().takeIf { it.isNotEmpty() }
                }
                out.add(
                    ReplyTemplate(
                        id = id,
                        title = title,
                        reply = reply,
                        enabled = obj.optBoolean("enabled", true),
                        updatedAtMs = obj.optLong("updatedAtMs", 0L),
                        groupId = rawGroupId
                    )
                )
            }
            return out
        }
    }
}

class GitHubHttpException(
    val code: Int,
    override val message: String
) : IOException(message)

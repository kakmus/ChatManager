package com.example.data

import android.content.Context
import com.example.model.AllowedContact
import com.example.model.CustomerStatus
import com.example.model.ServiceTicketDefaults
import com.example.service.OwnerHandoffManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.UnknownHostException
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class ServiceTicketInfo(
    val serviceId: String,
    val deviceType: String,
    val statusLabel: String,
    val estimate: String,
    val updatedAt: String,
    val trackingUrl: String = ""
)

data class TicketPhoneRecord(
    val serviceId: String,
    val statusLabel: String,
    val isPickedUp: Boolean
)

data class ContactTicketStatusMatch(
    val normalizedPhone: String,
    val derivedStatus: CustomerStatus,
    val signature: String,
    val ticketCount: Int
)

data class ServiceTicketSnapshot(
    val fetchedAtMs: Long,
    val generatedAtMs: Long?,
    val generatedAtRaw: String,
    val ticketsById: Map<String, ServiceTicketInfo>,
    val sourceUrl: String = "",
    val ticketsByPhone: Map<String, List<TicketPhoneRecord>> = emptyMap()
)

sealed interface TicketLookupResult {
    data class Found(val ticket: ServiceTicketInfo) : TicketLookupResult
    data class NotFound(val requestedCode: String) : TicketLookupResult
    data class StaleData(val requestedCode: String, val generatedAtRaw: String) : TicketLookupResult
    data class FetchFailed(val requestedCode: String, val reason: String) : TicketLookupResult
}

sealed interface ServiceTicketConnectionTestResult {
    data class Success(
        val normalizedBaseUrl: String,
        val ticketsUrl: String,
        val ticketCount: Int,
        val generatedAtRaw: String,
        val isStaleOver24h: Boolean
    ) : ServiceTicketConnectionTestResult

    data class Error(val message: String) : ServiceTicketConnectionTestResult
}

sealed interface ServiceTicketDecision {
    data object None : ServiceTicketDecision

    /**
     * Balasan tetap meminta kode SRV-... tanpa memanggil AI dan tanpa memakai riwayat chat.
     */
    data class AskCodeFixed(
        val replyText: String,
        val trackingUrl: String,
        val logReason: String
    ) : ServiceTicketDecision

    /**
     * Satu atau beberapa tiket valid ditemukan dari kode SRV-... di pesan SAAT INI.
     */
    data class Found(
        val ticket: ServiceTicketInfo,
        val promptSection: String,
        val trackingUrl: String
    ) : ServiceTicketDecision

    data class FoundMultiple(
        val tickets: List<ServiceTicketInfo>,
        val promptSection: String,
        val trackingUrls: List<String>
    ) : ServiceTicketDecision

    /**
     * Eskalasi ke Chat Penting (CEK_STATUS) tanpa menyebut status apa pun dan tanpa memanggil AI.
     */
    data class EscalateNoStatus(
        val requestedCode: String,
        val replyText: String,
        val summary: String,
        val logReason: String
    ) : ServiceTicketDecision
}

/**
 * Mengambil dan menyimpan cache lokal `tickets.json` selama 10 menit dari alamat
 * HTTPS `*.github.io` yang dapat diatur pengguna (tanpa token/kredensial apa pun).
 *
 * ATURAN KETAT:
 * - Status servis HANYA boleh dijawab jika pesan SAAT INI memuat kode `SRV-...`.
 * - Tidak pernah memakai kode, status, atau tautan `?kode=...` dari riwayat chat.
 * - Tanpa kode di pesan saat ini -> balasan tetap minta kode (tanpa memanggil AI).
 * - Permintaan kedua tanpa kode atau keluhan "belum dikabari" -> eskalasi ke Chat Penting (CEK_STATUS).
 */
class ServiceTicketRepository(
    private val cacheFile: File,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
    private val localTimeZone: TimeZone = TimeZone.getDefault()
) {
    constructor(context: Context) : this(
        cacheFile = File(context.filesDir, CACHE_FILE_NAME)
    )

    private val mutex = Mutex()
    private val cacheLock = Any()
    private val askTrackerLock = Any()
    private val askTrackerFile: File = File(
        cacheFile.parentFile ?: File("."),
        ASKED_CODE_FILE_NAME
    )

    @Volatile
    private var memoryCache: ServiceTicketSnapshot? = null

    @Volatile
    private var memoryRawJson: String? = null

    @Volatile
    private var cacheGeneration: Int = 0

    @Volatile
    private var lastFetchedRawJson: String = ""

    private var askedCodeTimestamps: MutableMap<String, Long>? = null

    fun clearCache() {
        synchronized(cacheLock) {
            cacheGeneration += 1
            memoryCache = null
            memoryRawJson = null
            runCatching { if (cacheFile.exists()) cacheFile.delete() }
            runCatching {
                val tmpFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                if (tmpFile.exists()) tmpFile.delete()
            }
        }
    }

    private fun hasAskedCodeRecently(senderKey: String, nowMs: Long): Boolean {
        if (senderKey.isBlank()) return false
        synchronized(askTrackerLock) {
            val map = loadAskTrackerLocked(nowMs)
            return map.containsKey(senderKey.trim())
        }
    }

    private fun recordAskedCode(senderKey: String, nowMs: Long) {
        if (senderKey.isBlank()) return
        synchronized(askTrackerLock) {
            val map = loadAskTrackerLocked(nowMs)
            map[senderKey.trim()] = nowMs
            writeAskTrackerLocked(map)
        }
    }

    private fun clearAskedCode(senderKey: String) {
        if (senderKey.isBlank()) return
        synchronized(askTrackerLock) {
            val map = loadAskTrackerLocked(clock())
            if (map.remove(senderKey.trim()) != null) {
                writeAskTrackerLocked(map)
            }
        }
    }

    private fun loadAskTrackerLocked(nowMs: Long): MutableMap<String, Long> {
        val loaded = askedCodeTimestamps ?: readAskTrackerFromDisk().also { askedCodeTimestamps = it }
        val iterator = loaded.entries.iterator()
        var removed = false
        while (iterator.hasNext()) {
            val ts = iterator.next().value
            if (nowMs - ts > ASKED_CODE_TTL_MS || ts > nowMs + 60_000L) {
                iterator.remove()
                removed = true
            }
        }
        if (removed) writeAskTrackerLocked(loaded)
        return loaded
    }

    private fun readAskTrackerFromDisk(): MutableMap<String, Long> {
        val map = LinkedHashMap<String, Long>()
        if (!askTrackerFile.exists()) return map
        runCatching {
            val root = JSONObject(askTrackerFile.readText(Charsets.UTF_8))
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val ts = root.optLong(key, 0L)
                if (ts > 0L) map[key] = ts
            }
        }
        return map
    }

    private fun writeAskTrackerLocked(map: Map<String, Long>) {
        runCatching {
            askTrackerFile.parentFile?.mkdirs()
            val root = JSONObject()
            for ((k, v) in map) {
                root.put(k, v)
            }
            val tmpFile = File(askTrackerFile.parentFile, "${askTrackerFile.name}.tmp")
            tmpFile.writeText(root.toString(), Charsets.UTF_8)
            if (!tmpFile.renameTo(askTrackerFile)) {
                askTrackerFile.writeText(root.toString(), Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }

    suspend fun evaluateMessage(
        message: String,
        enabled: Boolean = true,
        rawBaseUrl: String = ServiceTicketDefaults.DEFAULT_BASE_URL,
        senderKey: String = "",
        recentConversationTexts: List<String> = emptyList()
    ): ServiceTicketDecision {
        if (!enabled) return ServiceTicketDecision.None

        val now = clock()
        val codesInCurrentMessage = extractServiceCodes(message)
        val normalizedBaseUrlOrNull = validateAndNormalizeBaseUrl(rawBaseUrl).getOrNull()
        val publicBaseUrl = normalizedBaseUrlOrNull ?: ServiceTicketDefaults.DEFAULT_BASE_URL

        // Tanpa kode SRV di pesan SAAT INI -> JANGAN pakai kode/status/tautan dari riwayat chat!
        if (codesInCurrentMessage.isEmpty()) {
            val isUnansweredComplaint = isDelayedOrUnansweredStatusComplaint(message)
            val isStatusQuery = isStatusInquiry(message) || isTrackingLinkRequest(message)
            val isFollowUp = isStatusFollowUp(message, recentConversationTexts)

            if (!isUnansweredComplaint && !isStatusQuery && !isFollowUp) {
                return ServiceTicketDecision.None
            }

            if (isUnansweredComplaint) {
                return ServiceTicketDecision.EscalateNoStatus(
                    requestedCode = "",
                    replyText = buildUnansweredStatusReply(publicBaseUrl),
                    summary = "Pelanggan menanyakan servis belum dikabari tanpa kode SRV: ${message.trim().take(120)}",
                    logReason = "Keluhan status tanpa kode SRV (dicatat ke Chat Penting)"
                )
            }

            val alreadyAsked = hasAskedCodeRecently(senderKey, now) ||
                recentConversationTexts.any { text ->
                    text.contains(ASK_CODE_MARKER, ignoreCase = true)
                }

            if (alreadyAsked) {
                clearAskedCode(senderKey)
                return ServiceTicketDecision.EscalateNoStatus(
                    requestedCode = "",
                    replyText = buildSecondAttemptEscalationReply(publicBaseUrl),
                    summary = "Permintaan status kedua tanpa kode SRV: ${message.trim().take(120)}",
                    logReason = "Tanya status berulang tanpa kode SRV (dicatat ke Chat Penting)"
                )
            }

            recordAskedCode(senderKey, now)
            return ServiceTicketDecision.AskCodeFixed(
                replyText = buildAskCodeFixedReply(publicBaseUrl),
                trackingUrl = publicBaseUrl,
                logReason = "Minta kode SRV (tanpa memanggil AI)"
            )
        }

        // Pengirim mengirim kode SRV di pesan saat ini -> reset status minta-kode
        clearAskedCode(senderKey)

        val normalizedBaseUrl = validateAndNormalizeBaseUrl(rawBaseUrl).getOrElse { err ->
            val reason = err.message.orEmpty().ifBlank { "Alamat data servis tidak valid" }
            val codeLabel = codesInCurrentMessage.joinToString(", ")
            return ServiceTicketDecision.EscalateNoStatus(
                requestedCode = codesInCurrentMessage.first(),
                replyText = "Mohon maaf Kak, sistem cek status servis untuk kode $codeLabel sedang belum dikonfigurasi dengan benar. Admin akan segera membantu mengecek statusnya langsung ya.",
                summary = "Alamat data servis kosong/tidak valid saat cek $codeLabel: $reason",
                logReason = "Alamat data servis tidak valid ($codeLabel)"
            )
        }

        // Terlalu banyak kode sekaligus -> serahkan ke admin tanpa menebak
        if (codesInCurrentMessage.size > MAX_CODES_PER_MESSAGE) {
            val codeLabel = codesInCurrentMessage.joinToString(", ")
            return ServiceTicketDecision.EscalateNoStatus(
                requestedCode = codesInCurrentMessage.first(),
                replyText = "Baik Kak, karena ada beberapa kode servis ($codeLabel), kami teruskan ke admin agar dicek satu per satu ya. Bisa juga dicek di $normalizedBaseUrl",
                summary = "Permintaan cek banyak kode sekaligus: $codeLabel",
                logReason = "Banyak kode SRV sekaligus (diserahkan ke admin)"
            )
        }

        // Satu kode tiket
        if (codesInCurrentMessage.size == 1) {
            val requestedCode = codesInCurrentMessage.first()
            val fallbackTrackingUrl = trackingUrlFor(normalizedBaseUrl, requestedCode)
            return when (val result = lookupTicket(requestedCode, normalizedBaseUrl)) {
                is TicketLookupResult.Found -> ServiceTicketDecision.Found(
                    ticket = result.ticket,
                    promptSection = buildFoundTicketPromptSection(result.ticket),
                    trackingUrl = result.ticket.trackingUrl
                )

                is TicketLookupResult.NotFound -> ServiceTicketDecision.EscalateNoStatus(
                    requestedCode = result.requestedCode,
                    replyText = "Mohon maaf Kak, kode servis ${result.requestedCode} tidak ditemukan di sistem kami. Mohon periksa kembali kode di struk atau tunggu admin membantu mengecek langsung ya.",
                    summary = "Kode servis ${result.requestedCode} tidak ditemukan di tickets.json",
                    logReason = "Tiket ${result.requestedCode} tidak ditemukan"
                )

                is TicketLookupResult.StaleData -> ServiceTicketDecision.EscalateNoStatus(
                    requestedCode = result.requestedCode,
                    replyText = "Mohon maaf Kak, data status servis untuk kode ${result.requestedCode} belum diperbarui lebih dari 24 jam. Admin akan segera mengonfirmasi status terbarunya secara langsung ya.",
                    summary = "Data tickets.json kedaluwarsa (>24 jam) saat cek ${result.requestedCode}",
                    logReason = "Data status servis >24 jam (${result.requestedCode})"
                )

                is TicketLookupResult.FetchFailed -> ServiceTicketDecision.EscalateNoStatus(
                    requestedCode = result.requestedCode,
                    replyText = "Mohon maaf Kak, sistem cek status servis untuk kode ${result.requestedCode} sedang belum bisa diakses. Admin akan segera membantu mengecek statusnya langsung ya.\n\nCek status servis: $fallbackTrackingUrl",
                    summary = "Gagal mengambil tickets.json untuk ${result.requestedCode} setelah 2 percobaan: ${result.reason}",
                    logReason = "Gagal mengambil tickets.json (${result.requestedCode})"
                )
            }
        }

        // Beberapa kode (2..MAX_CODES_PER_MESSAGE): jawab masing-masing jika semua ditemukan & valid, else serahkan ke admin
        val foundTickets = mutableListOf<ServiceTicketInfo>()
        for (code in codesInCurrentMessage) {
            when (val result = lookupTicket(code, normalizedBaseUrl)) {
                is TicketLookupResult.Found -> foundTickets.add(result.ticket)
                is TicketLookupResult.NotFound -> {
                    val links = codesInCurrentMessage.joinToString("\n") { "- $it: ${trackingUrlFor(normalizedBaseUrl, it)}" }
                    return ServiceTicketDecision.EscalateNoStatus(
                        requestedCode = code,
                        replyText = "Mohon maaf Kak, salah satu kode servis ($code) tidak ditemukan sehingga kami teruskan ke admin agar dicek langsung ya.\n\n$links",
                        summary = "Beberapa kode (${codesInCurrentMessage.joinToString(", ")}) · $code tidak ditemukan",
                        logReason = "Beberapa kode SRV: $code tidak ditemukan"
                    )
                }
                is TicketLookupResult.StaleData -> {
                    val codeLabel = codesInCurrentMessage.joinToString(", ")
                    return ServiceTicketDecision.EscalateNoStatus(
                        requestedCode = code,
                        replyText = "Mohon maaf Kak, data status servis untuk kode $codeLabel belum diperbarui lebih dari 24 jam. Admin akan segera mengonfirmasi status terbarunya secara langsung ya.",
                        summary = "Data tickets.json kedaluwarsa (>24 jam) saat cek $codeLabel",
                        logReason = "Data status servis >24 jam ($codeLabel)"
                    )
                }
                is TicketLookupResult.FetchFailed -> {
                    val links = codesInCurrentMessage.joinToString("\n") { "- $it: ${trackingUrlFor(normalizedBaseUrl, it)}" }
                    return ServiceTicketDecision.EscalateNoStatus(
                        requestedCode = code,
                        replyText = "Mohon maaf Kak, sistem cek status servis sedang belum bisa diakses. Admin akan segera membantu mengecek langsung ya.\n\n$links",
                        summary = "Gagal mengambil tickets.json saat cek ${codesInCurrentMessage.joinToString(", ")}: ${result.reason}",
                        logReason = "Gagal mengambil tickets.json (beberapa kode)"
                    )
                }
            }
        }

        return ServiceTicketDecision.FoundMultiple(
            tickets = foundTickets,
            promptSection = buildMultipleFoundTicketsPromptSection(foundTickets),
            trackingUrls = foundTickets.map { it.trackingUrl }
        )
    }

    suspend fun lookupTicket(
        rawCode: String,
        rawBaseUrl: String = ServiceTicketDefaults.DEFAULT_BASE_URL
    ): TicketLookupResult = withContext(Dispatchers.IO) {
        val code = rawCode.trim().uppercase(Locale.ROOT)
        if (code.isEmpty()) {
            return@withContext TicketLookupResult.NotFound(rawCode)
        }

        val normalizedBaseUrl = validateAndNormalizeBaseUrl(rawBaseUrl).getOrElse { err ->
            return@withContext TicketLookupResult.FetchFailed(
                requestedCode = code,
                reason = err.message.orEmpty().ifBlank { "Alamat data servis tidak valid" }
            )
        }
        val ticketsUrl = ticketsUrlFor(normalizedBaseUrl)

        val now = clock()
        val snapshot = mutex.withLock {
            val freshCached = resolveFreshCacheLocked(now, ticketsUrl)
            if (freshCached != null) {
                Result.success(freshCached)
            } else {
                fetchAndCacheWithRetryLocked(now, ticketsUrl)
            }
        }.getOrElse { err ->
            return@withContext TicketLookupResult.FetchFailed(
                requestedCode = code,
                reason = err.message?.take(120).orEmpty().ifBlank { "Koneksi gagal" }
            )
        }

        val generatedAtMs = snapshot.generatedAtMs
        if (generatedAtMs == null || (now - generatedAtMs) > STALE_AFTER_MS) {
            return@withContext TicketLookupResult.StaleData(
                requestedCode = code,
                generatedAtRaw = snapshot.generatedAtRaw
            )
        }

        val found = snapshot.ticketsById[code]
            ?: return@withContext TicketLookupResult.NotFound(requestedCode = code)

        TicketLookupResult.Found(
            found.copy(trackingUrl = trackingUrlFor(normalizedBaseUrl, found.serviceId))
        )
    }

    suspend fun testConnection(rawBaseUrl: String): ServiceTicketConnectionTestResult =
        withContext(Dispatchers.IO) {
            val normalizedBaseUrl = validateAndNormalizeBaseUrl(rawBaseUrl).getOrElse { err ->
                return@withContext ServiceTicketConnectionTestResult.Error(
                    err.message.orEmpty().ifBlank { "Alamat data servis tidak valid." }
                )
            }
            val ticketsUrl = ticketsUrlFor(normalizedBaseUrl)
            val now = clock()
            val result = fetchTicketsSnapshot(ticketsUrl, now)
            result.fold(
                onSuccess = { snapshot ->
                    val generatedAtMs = snapshot.generatedAtMs
                    val isStale = generatedAtMs == null || (now - generatedAtMs) > STALE_AFTER_MS
                    ServiceTicketConnectionTestResult.Success(
                        normalizedBaseUrl = normalizedBaseUrl,
                        ticketsUrl = ticketsUrl,
                        ticketCount = snapshot.ticketsById.size,
                        generatedAtRaw = snapshot.generatedAtRaw,
                        isStaleOver24h = isStale
                    )
                },
                onFailure = { err ->
                    ServiceTicketConnectionTestResult.Error(
                        err.message?.take(160).orEmpty().ifBlank { "Gagal menghubungi alamat data servis." }
                    )
                }
            )
        }

    /**
     * Mengembalikan snapshot cache lokal jika tersedia dan belum kedaluwarsa (>24 jam).
     * Dipakai untuk pencocokan status pelanggan Kontak BalasAI tanpa request jaringan tambahan.
     */
    fun getCachedSnapshotIfFreshEnough(): ServiceTicketSnapshot? {
        val now = clock()
        val snapshot = synchronized(cacheLock) {
            memoryCache ?: readDiskCache()?.also { memoryCache = it }
        } ?: return null
        val generatedAtMs = snapshot.generatedAtMs ?: return null
        if ((now - generatedAtMs) > STALE_AFTER_MS) return null
        return snapshot
    }

    /**
     * Memperbarui cache tiket (memakai TTL 10 menit yang sama) bila fitur aktif.
     */
    suspend fun refreshSnapshotIfEnabled(
        enabled: Boolean,
        rawBaseUrl: String
    ): ServiceTicketSnapshot? = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext null
        val normalizedBaseUrl = validateAndNormalizeBaseUrl(rawBaseUrl).getOrNull() ?: return@withContext null
        val ticketsUrl = ticketsUrlFor(normalizedBaseUrl)
        val now = clock()
        val snapshot = mutex.withLock {
            val freshCached = resolveFreshCacheLocked(now, ticketsUrl)
            if (freshCached != null) {
                Result.success(freshCached)
            } else {
                fetchAndCacheWithRetryLocked(now, ticketsUrl)
            }
        }.getOrNull() ?: return@withContext null
        val generatedAtMs = snapshot.generatedAtMs ?: return@withContext null
        if ((now - generatedAtMs) > STALE_AFTER_MS) return@withContext null
        snapshot
    }

    /**
     * Mencocokkan status pelanggan Kontak BalasAI HANYA lewat nomor WA yang cocok pasti
     * dengan data tiket. Tidak pernah menebak dari nama atau isi chat.
     */
    fun matchContactStatuses(
        contacts: List<AllowedContact>,
        snapshot: ServiceTicketSnapshot? = getCachedSnapshotIfFreshEnough()
    ): Map<String, ContactTicketStatusMatch> {
        if (snapshot == null || snapshot.ticketsByPhone.isEmpty() || contacts.isEmpty()) {
            return emptyMap()
        }
        val phoneCounts = contacts
            .map { AllowedContactHelper.normalizePhoneOnly(it.effectiveWaNumber) }
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()

        val matches = LinkedHashMap<String, ContactTicketStatusMatch>()
        for (contact in contacts) {
            val normPhone = AllowedContactHelper.normalizePhoneOnly(contact.effectiveWaNumber)
            if (normPhone.isEmpty()) continue
            if ((phoneCounts[normPhone] ?: 0) != 1) continue
            val tickets = snapshot.ticketsByPhone[normPhone].orEmpty()
            if (tickets.isEmpty()) continue
            val (derivedStatus, signature) = deriveCustomerStatusForTickets(tickets)
            val key = contact.effectiveKey
            if (key.isNotBlank()) {
                matches[key] = ContactTicketStatusMatch(
                    normalizedPhone = normPhone,
                    derivedStatus = derivedStatus,
                    signature = signature,
                    ticketCount = tickets.size
                )
            }
        }
        return matches
    }

    private fun resolveFreshCacheLocked(nowMs: Long, expectedTicketsUrl: String): ServiceTicketSnapshot? {
        synchronized(cacheLock) {
            val inMemory = memoryCache
            if (inMemory != null &&
                inMemory.sourceUrl == expectedTicketsUrl &&
                (nowMs - inMemory.fetchedAtMs) in 0L until CACHE_TTL_MS
            ) {
                return inMemory
            }

            val diskSnapshot = readDiskCache() ?: return null
            if (diskSnapshot.sourceUrl == expectedTicketsUrl &&
                (nowMs - diskSnapshot.fetchedAtMs) in 0L until CACHE_TTL_MS
            ) {
                memoryCache = diskSnapshot
                return diskSnapshot
            }
            return null
        }
    }

    private suspend fun fetchAndCacheWithRetryLocked(
        nowMs: Long,
        ticketsUrl: String
    ): Result<ServiceTicketSnapshot> {
        val generationAtStart = synchronized(cacheLock) { cacheGeneration }
        var lastResult = fetchTicketsSnapshot(ticketsUrl, nowMs)
        if (lastResult.isFailure) {
            if (retryDelayMs > 0L) delay(retryDelayMs)
            lastResult = fetchTicketsSnapshot(ticketsUrl, clock())
        }
        lastResult.onSuccess { snapshot ->
            synchronized(cacheLock) {
                if (cacheGeneration == generationAtStart) {
                    writeDiskCache(snapshot.sourceUrl, snapshot.fetchedAtMs, lastFetchedRawJson)
                    memoryCache = snapshot
                    memoryRawJson = lastFetchedRawJson
                }
            }
        }
        return lastResult
    }

    private fun fetchTicketsSnapshot(ticketsUrl: String, nowMs: Long): Result<ServiceTicketSnapshot> {
        // Jangan pernah mengirim header token atau Authorization
        val request = Request.Builder()
            .url(ticketsUrl)
            .header("Accept", "application/json")
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IOException("HTTP ${response.code}"))
                }
                val body = response.body ?: return Result.failure(IOException("Respons kosong"))
                val rawJson = readBoundedUtf8(body.byteStream(), MAX_RESPONSE_BYTES)
                val snapshot = parseTicketsJson(
                    rawJson = rawJson,
                    fetchedAtMs = nowMs,
                    sourceUrl = ticketsUrl,
                    localTimeZone = localTimeZone
                ).getOrElse { return Result.failure(it) }
                lastFetchedRawJson = rawJson
                Result.success(snapshot)
            }
        } catch (_: UnknownHostException) {
            Result.failure(IOException("Tidak ada koneksi internet"))
        } catch (e: IOException) {
            Result.failure(IOException(e.message ?: "Koneksi gagal"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "Format JSON tidak valid"))
        }
    }

    private fun readDiskCache(): ServiceTicketSnapshot? {
        if (!cacheFile.exists()) return null
        return runCatching {
            val envelope = JSONObject(cacheFile.readText(Charsets.UTF_8))
            val fetchedAtMs = envelope.optLong("fetchedAtMs", 0L)
            val sourceUrl = envelope.optString("sourceUrl", "").trim()
            val rawJson = envelope.optString("rawJson", "")
            if (fetchedAtMs <= 0L || rawJson.isBlank() || sourceUrl.isBlank()) return null
            val snapshot = parseTicketsJson(
                rawJson = rawJson,
                fetchedAtMs = fetchedAtMs,
                sourceUrl = sourceUrl,
                localTimeZone = localTimeZone
            ).getOrNull() ?: return null
            memoryRawJson = rawJson
            snapshot
        }.getOrNull()
    }

    private fun writeDiskCache(sourceUrl: String, fetchedAtMs: Long, rawJson: String) {
        if (rawJson.isBlank()) return
        runCatching {
            cacheFile.parentFile?.mkdirs()
            val envelope = JSONObject()
                .put("sourceUrl", sourceUrl)
                .put("fetchedAtMs", fetchedAtMs)
                .put("rawJson", rawJson)
            val tmpFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tmpFile.writeText(envelope.toString(), Charsets.UTF_8)
            if (!tmpFile.renameTo(cacheFile)) {
                cacheFile.writeText(envelope.toString(), Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }

    private fun readBoundedUtf8(input: java.io.InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        input.use { stream ->
            while (true) {
                val read = stream.read(buf)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Ukuran file melebihi batas aman")
                }
                out.write(buf, 0, read)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val CACHE_TTL_MS = 10 * 60 * 1000L
        const val STALE_AFTER_MS = 24 * 60 * 60 * 1000L
        const val ASKED_CODE_TTL_MS = 24 * 60 * 60 * 1000L
        const val DEFAULT_RETRY_DELAY_MS = 1000L
        const val MAX_CODES_PER_MESSAGE = 5
        const val CACHE_FILE_NAME = "service_tickets_cache.json"
        const val ASKED_CODE_FILE_NAME = "service_ticket_asked_code.json"
        private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
        private const val ASK_CODE_MARKER = "mohon kirim kode servis (SRV-...)"

        private val GITHUB_IO_HOST_REGEX = Regex(
            """^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*\.github\.io$"""
        )

        private val SERVICE_CODE_REGEX = Regex(
            """(?<![\p{L}\p{N}])(SRV-[A-Za-z0-9][A-Za-z0-9-]{0,31})(?![\p{L}\p{N}])""",
            RegexOption.IGNORE_CASE
        )

        private val STATUS_INQUIRY_PHRASES = listOf(
            "sudah jadi",
            "udah jadi",
            "belum jadi",
            "blm jadi",
            "sudah dicek",
            "udah dicek",
            "sudah di cek",
            "udah di cek",
            "jadi po dreng",
            "dadi po dreng",
            "dadi opo durung",
            "cek status",
            "status servis",
            "status service",
            "status hp",
            "tlng cekno",
            "tolong cek",
            "cekno",
            "sampai mana",
            "gimana hp",
            "gimana hp saya",
            "gimana hpnya",
            "gimana hape",
            "gmn hp",
            "hp saya gimana",
            "hpnya gimana",
            "perkembangan servis",
            "perkembangan service",
            "gimana perkembangan",
            "kabar hp",
            "sudah selesai",
            "udah selesai",
            "sudah beres",
            "udah beres",
            "sudah bisa diambil",
            "udah bisa diambil",
            "bisa diambil",
            "boleh diambil",
            "kapan jadi",
            "kapan selesai",
            "belum dikabari",
            "blm dikabari",
            "gak dikabari",
            "ga dikabari",
            "belum ada kabar",
            "blm ada kabar",
            "gak ada kabar",
            "ga ada kabar",
            "tidak ada kabar",
            "belum dihubungi",
            "blm dihubungi"
        )

        private val DELAYED_UNANSWERED_PHRASES = listOf(
            "belum dikabari",
            "blm dikabari",
            "gak dikabari",
            "ga dikabari",
            "belum ada kabar",
            "blm ada kabar",
            "gak ada kabar",
            "ga ada kabar",
            "tidak ada kabar",
            "belum dikasih kabar",
            "blm dikasih kabar",
            "belum dihubungi",
            "blm dihubungi"
        )

        private val TRACKING_LINK_PHRASES = listOf(
            "link tracking",
            "link cek",
            "link status",
            "link servis",
            "link service",
            "tautan tracking",
            "tautan cek",
            "tautan status",
            "minta link",
            "kirim link",
            "mana link",
            "linknya"
        )

        private val FOLLOW_UP_PHRASES = listOf(
            "gimana",
            "gmn",
            "belum",
            "blm",
            "sudah",
            "udah",
            "dicek",
            "di cek",
            "jadi",
            "selesai",
            "beres",
            "kelar",
            "hasil",
            "hasilnya",
            "update",
            "progres",
            "progress",
            "status",
            "sampai mana",
            "info",
            "infonya",
            "kabar",
            "kabarnya",
            "cek"
        )

        private val UNRELATED_TOPIC_PHRASES = listOf(
            "harga",
            "biaya",
            "ongkos",
            "buka jam",
            "tutup jam",
            "alamat",
            "lokasi",
            "stok",
            "ready"
        )

        fun buildAskCodeFixedReply(baseUrl: String): String =
            "Untuk cek status, mohon kirim kode servis (SRV-...) yang ada di struk ya Kak. Bisa juga dicek di $baseUrl"

        fun buildUnansweredStatusReply(baseUrl: String): String =
            "Mohon maaf Kak sudah menunggu. Pesan ini kami teruskan ke admin agar segera dicek langsung ya. Jika ada kode servis (SRV-...) di struk, boleh kirim juga atau cek di $baseUrl"

        fun buildSecondAttemptEscalationReply(baseUrl: String): String =
            "Baik Kak, kami teruskan ke admin untuk segera dicek langsung ya. Mohon tunggu konfirmasi dari admin. Bisa juga dicek di $baseUrl"

        /**
         * Memvalidasi bahwa alamat hanya menggunakan HTTPS dengan domain `*.github.io`
         * dan merapikan garis miring di akhir menjadi tepat satu `/`.
         */
        fun validateAndNormalizeBaseUrl(rawUrl: String): Result<String> {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("Alamat data servis belum diisi."))
            }

            val uri = try {
                URI(trimmed)
            } catch (_: Exception) {
                return Result.failure(IllegalArgumentException("Format alamat URL tidak valid."))
            }

            val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
            if (scheme != "https") {
                return Result.failure(IllegalArgumentException("Alamat wajib menggunakan HTTPS (https://...)."))
            }

            if (uri.rawUserInfo != null) {
                return Result.failure(IllegalArgumentException("Alamat tidak boleh memuat username atau token."))
            }

            if (uri.rawQuery != null || uri.rawFragment != null) {
                return Result.failure(IllegalArgumentException("Alamat tidak boleh memuat parameter ? atau #."))
            }

            if (uri.port != -1 && uri.port != 443) {
                return Result.failure(IllegalArgumentException("Port kustom tidak diizinkan."))
            }

            val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.').orEmpty()
            if (!GITHUB_IO_HOST_REGEX.matches(host)) {
                return Result.failure(
                    IllegalArgumentException("Domain harus berupa *.github.io (contoh: https://namatoko.github.io/Publik/).")
                )
            }

            val rawPath = uri.rawPath.orEmpty()
            if (rawPath.contains("..")) {
                return Result.failure(IllegalArgumentException("Path alamat tidak valid."))
            }

            val collapsedPath = rawPath.replace(Regex("/+"), "/").trimEnd('/')
            val normalizedPath = if (collapsedPath.isEmpty()) "/" else "$collapsedPath/"
            return Result.success("https://$host$normalizedPath")
        }

        fun ticketsUrlFor(normalizedBaseUrl: String): String {
            val base = if (normalizedBaseUrl.endsWith("/")) normalizedBaseUrl else "$normalizedBaseUrl/"
            return "${base}tickets.json"
        }

        fun trackingUrlFor(normalizedBaseUrl: String, serviceId: String): String {
            val base = if (normalizedBaseUrl.endsWith("/")) normalizedBaseUrl else "$normalizedBaseUrl/"
            return "$base?kode=$serviceId"
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

        fun extractServiceCodes(message: String): List<String> {
            if (message.isBlank()) return emptyList()
            return SERVICE_CODE_REGEX.findAll(message)
                .map { match ->
                    match.groupValues[1]
                        .trim()
                        .trimEnd('-', '.', ',', '?', '!')
                        .uppercase(Locale.ROOT)
                }
                .filter { it.length > 4 && it.startsWith("SRV-") }
                .distinct()
                .toList()
        }

        fun isTrackingLinkRequest(message: String): Boolean {
            if (message.isBlank()) return false
            val normalized = normalizeForMatch(message)
            return TRACKING_LINK_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }
        }

        fun isDelayedOrUnansweredStatusComplaint(message: String): Boolean {
            if (message.isBlank()) return false
            val normalized = normalizeForMatch(message)
            return DELAYED_UNANSWERED_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }
        }

        fun isStatusInquiry(message: String): Boolean {
            if (message.isBlank()) return false
            val normalized = normalizeForMatch(message)
            return STATUS_INQUIRY_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }
        }

        fun isStatusInquiryWithoutCode(message: String): Boolean {
            if (message.isBlank()) return false
            if (extractServiceCodes(message).isNotEmpty()) return false
            return isStatusInquiry(message) || isTrackingLinkRequest(message)
        }

        fun isStatusFollowUp(
            message: String,
            recentConversationTexts: List<String>
        ): Boolean {
            if (message.isBlank() || recentConversationTexts.isEmpty()) return false
            val hasStatusContext = recentConversationTexts.any { text ->
                text.isNotBlank() && (
                    extractServiceCodes(text).isNotEmpty() ||
                        text.contains(ASK_CODE_MARKER, ignoreCase = true) ||
                        text.contains("?kode=", ignoreCase = true) ||
                        text.contains("struk", ignoreCase = true) ||
                        text.contains("status servis", ignoreCase = true) ||
                        isStatusInquiry(text) ||
                        isTrackingLinkRequest(text)
                    )
            }
            if (!hasStatusContext) return false

            val normalized = normalizeForMatch(message)
            if (UNRELATED_TOPIC_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }) {
                return false
            }
            return FOLLOW_UP_PHRASES.any { OwnerHandoffManager.containsWholePhrase(normalized, it) }
        }

        private fun normalizeForMatch(text: String): String =
            text.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

        fun formatEpochMsToLocalDateTime(
            epochMs: Long,
            timeZone: TimeZone = TimeZone.getDefault()
        ): String {
            val normalizedMs = if (epochMs in 1_000_000_000L..9_999_999_999L) epochMs * 1000L else epochMs
            val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID")).apply {
                this.timeZone = timeZone
            }
            return sdf.format(Date(normalizedMs))
        }

        private fun formatDateOrRaw(
            rawValue: Any?,
            timeZone: TimeZone
        ): String {
            if (rawValue == null || rawValue === JSONObject.NULL) return ""
            when (rawValue) {
                is Number -> {
                    val longVal = rawValue.toLong()
                    if (longVal > 0L) return formatEpochMsToLocalDateTime(longVal, timeZone)
                    return ""
                }
                is String -> {
                    val trimmed = rawValue.trim()
                    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return ""
                    val numeric = trimmed.toLongOrNull()
                    if (numeric != null && numeric > 0L) {
                        return formatEpochMsToLocalDateTime(numeric, timeZone)
                    }
                    val isoMs = parseTimestampMs(trimmed)
                    if (isoMs != null && (trimmed.contains('T') || trimmed.matches(Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}.*""")))) {
                        return formatEpochMsToLocalDateTime(isoMs, timeZone)
                    }
                    return trimmed
                }
                else -> return rawValue.toString().trim().takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
            }
        }

        fun parseTicketsJson(
            rawJson: String,
            fetchedAtMs: Long,
            sourceUrl: String = "",
            localTimeZone: TimeZone = TimeZone.getDefault()
        ): Result<ServiceTicketSnapshot> {
            return try {
                val root = JSONObject(rawJson)
                val shopObj = root.optJSONObject("shop")
                val generatedAtRaw = shopObj?.optString("generatedAt", "")?.trim().orEmpty()
                val generatedAtMs = parseTimestampMs(
                    rawString = generatedAtRaw,
                    rawNumeric = shopObj?.optLong("generatedAt", 0L) ?: 0L
                )

                val ticketsArray = root.optJSONArray("tickets")
                    ?: root.optJSONArray("data")
                    ?: root.optJSONArray("items")
                    ?: return Result.failure(IllegalStateException("Daftar tiket tidak ditemukan"))

                val map = LinkedHashMap<String, ServiceTicketInfo>(ticketsArray.length())
                val phoneIndex = LinkedHashMap<String, MutableList<TicketPhoneRecord>>()
                for (i in 0 until ticketsArray.length()) {
                    val item = ticketsArray.optJSONObject(i) ?: continue
                    val serviceId = item.optString("serviceId").trim()
                        .ifBlank { item.optString("id").trim() }
                        .ifBlank { item.optString("code").trim() }
                        .ifBlank { item.optString("kode").trim() }
                        .uppercase(Locale.ROOT)
                    if (serviceId.isEmpty() || !serviceId.startsWith("SRV-")) continue

                    val brand = item.optString("brand").trim()
                    val model = item.optString("model").trim()
                    val combinedBrandModel = listOf(brand, model).filter { it.isNotBlank() }.joinToString(" ")
                    val deviceType = firstNonBlank(
                        item.optString("deviceModel"),
                        item.optString("deviceType"),
                        item.optString("phoneType"),
                        item.optString("tipeHp"),
                        item.optString("device"),
                        item.optString("hp"),
                        item.optString("unit"),
                        combinedBrandModel
                    )
                    val statusLabel = firstNonBlank(
                        item.optString("statusLabel"),
                        item.optString("status_label"),
                        item.optString("status")
                    )
                    val estimateRaw = firstNonNull(
                        item.opt("estimatedCompletionTime"),
                        item.opt("estimasi"),
                        item.opt("estimate"),
                        item.opt("estimatedAt"),
                        item.opt("estimatedCompletion"),
                        item.opt("estimasiSelesai"),
                        item.opt("eta")
                    )
                    val estimate = formatDateOrRaw(estimateRaw, localTimeZone)

                    val updatedAtRaw = firstNonNull(
                        item.opt("updatedAt"),
                        item.opt("updated_at"),
                        item.opt("lastUpdated"),
                        item.opt("waktuUpdate")
                    )
                    val updatedAt = formatDateOrRaw(updatedAtRaw, localTimeZone)

                    // Simpan HANYA 4 data status + serviceId di ServiceTicketInfo (tanpa nama, nomor HP, alamat, dll.)
                    map[serviceId] = ServiceTicketInfo(
                        serviceId = serviceId,
                        deviceType = deviceType.ifBlank { "-" },
                        statusLabel = statusLabel.ifBlank { "-" },
                        estimate = estimate.ifBlank { "-" },
                        updatedAt = updatedAt.ifBlank { "-" }
                    )

                    // Indeks terpisah khusus pencocokan nomor WA lokal Kontak BalasAI (tidak pernah masuk ke prompt AI)
                    val rawPhone = firstNonBlank(
                        item.optString("phone"),
                        item.optString("phoneNumber"),
                        item.optString("waNumber"),
                        item.optString("whatsapp"),
                        item.optString("noWa"),
                        item.optString("noHp"),
                        item.optString("nomorWa"),
                        item.optString("nomorHp"),
                        item.optString("customerPhone"),
                        item.optString("contactPhone"),
                        item.optString("telp"),
                        item.optString("telepon")
                    )
                    val normalizedPhone = AllowedContactHelper.normalizePhoneOnly(rawPhone)
                    if (normalizedPhone.isNotEmpty()) {
                        val explicitPickedUp = readOptionalBoolean(
                            item,
                            "isPickedUp",
                            "pickedUp",
                            "sudahDiambil",
                            "diambil"
                        )
                        val record = TicketPhoneRecord(
                            serviceId = serviceId,
                            statusLabel = statusLabel.ifBlank { "-" },
                            isPickedUp = isTicketPickedUp(statusLabel, explicitPickedUp)
                        )
                        phoneIndex.getOrPut(normalizedPhone) { mutableListOf() }.add(record)
                    }
                }

                Result.success(
                    ServiceTicketSnapshot(
                        fetchedAtMs = fetchedAtMs,
                        generatedAtMs = generatedAtMs,
                        generatedAtRaw = generatedAtRaw,
                        ticketsById = map,
                        sourceUrl = sourceUrl,
                        ticketsByPhone = phoneIndex
                    )
                )
            } catch (e: Exception) {
                Result.failure(IllegalStateException("Format tickets.json tidak valid: ${e.message ?: "error"}"))
            }
        }

        private fun readOptionalBoolean(obj: JSONObject, vararg keys: String): Boolean? {
            for (key in keys) {
                if (obj.has(key) && !obj.isNull(key)) {
                    val value = obj.opt(key)
                    if (value is Boolean) return value
                    if (value is String) {
                        when (value.trim().lowercase(Locale.ROOT)) {
                            "true", "1", "ya", "yes" -> return true
                            "false", "0", "tidak", "no" -> return false
                        }
                    }
                }
            }
            return null
        }

        /**
         * Menentukan apakah unit tiket sudah diambil pelanggan.
         * Status seperti "Selesai", "Siap Diambil", atau "Bisa Diambil" dianggap BELUM diambil
         * sehingga status pelanggan tetap "Servis Aktif".
         */
        fun isTicketPickedUp(statusLabel: String, explicitPickedUp: Boolean? = null): Boolean {
            if (explicitPickedUp != null) return explicitPickedUp
            val norm = statusLabel.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
            if (norm.isEmpty() || norm == "-") return false

            val notYetPickedPhrases = listOf(
                "belum diambil",
                "blm diambil",
                "siap diambil",
                "bisa diambil",
                "boleh diambil",
                "menunggu pengambilan",
                "menunggu diambil",
                "belum ambil",
                "not picked"
            )
            if (notYetPickedPhrases.any { norm.contains(it) }) return false

            val pickedOrClosedPhrases = listOf(
                "sudah diambil",
                "telah diambil",
                "selesai diambil",
                "selesai & diambil",
                "picked up",
                "garansi",
                "warranty",
                "closed",
                "batal diambil"
            )
            if (pickedOrClosedPhrases.any { norm.contains(it) }) return true

            return norm == "diambil" || (norm.contains("diambil") && !norm.contains("siap") && !norm.contains("bisa") && !norm.contains("boleh"))
        }

        /**
         * Menurunkan status pelanggan Kontak BalasAI dari daftar tiket milik nomor WA yang sama.
         * Jika ada beberapa tiket dan salah satunya belum diambil -> Servis Aktif.
         */
        fun deriveCustomerStatusForTickets(tickets: List<TicketPhoneRecord>): Pair<CustomerStatus, String> {
            val status = if (tickets.any { !it.isPickedUp }) {
                CustomerStatus.SERVIS_AKTIF
            } else {
                CustomerStatus.SELESAI_GARANSI
            }
            val details = tickets
                .sortedBy { it.serviceId }
                .joinToString(",") { ticket ->
                    val labelNorm = ticket.statusLabel.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
                    "${ticket.serviceId}:$labelNorm:${if (ticket.isPickedUp) 1 else 0}"
                }
            return status to "${status.id}|$details"
        }

        fun parseTimestampMs(rawString: String, rawNumeric: Long = 0L): Long? {
            val trimmed = rawString.trim()
            if (trimmed.isNotEmpty()) {
                trimmed.toLongOrNull()?.let { num ->
                    return if (num in 1_000_000_000L..9_999_999_999L) num * 1000L else num.takeIf { it > 0L }
                }

                // Normalisasi ISO-8601 agar kompatibel dengan SimpleDateFormat di API 24+
                val normalized = trimmed
                    .replace(Regex("""\.(\d{3})\d+"""), ".$1")
                    .replace(Regex("""\.(\d{1,2})(?=[Z+-])""")) { m ->
                        "." + m.groupValues[1].padEnd(3, '0')
                    }
                    .replace(Regex("""([+-]\d{2}):(\d{2})$"""), "$1$2")
                    .replace(Regex("""Z$"""), "+0000")

                val patterns = listOf(
                    "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
                    "yyyy-MM-dd'T'HH:mm:ssZ",
                    "yyyy-MM-dd'T'HH:mmZ",
                    "yyyy-MM-dd'T'HH:mm:ss",
                    "yyyy-MM-dd HH:mm:ssZ",
                    "yyyy-MM-dd HH:mm:ss"
                )
                for (pattern in patterns) {
                    val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                        isLenient = false
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val pos = ParsePosition(0)
                    val parsed = sdf.parse(normalized, pos)
                    if (parsed != null && pos.index == normalized.length) {
                        return parsed.time
                    }
                }
            }

            if (rawNumeric > 0L) {
                return if (rawNumeric in 1_000_000_000L..9_999_999_999L) rawNumeric * 1000L else rawNumeric
            }
            return null
        }

        fun buildFoundTicketPromptSection(ticket: ServiceTicketInfo): String = buildString {
            append("Gunakan HANYA data resmi tiket berikut untuk menjawab pertanyaan status servis pelanggan:\n")
            append("- Kode servis: ${ticket.serviceId}\n")
            append("- Tipe HP: ${ticket.deviceType}\n")
            append("- Status: ${ticket.statusLabel}\n")
            append("- Estimasi: ${ticket.estimate}\n")
            append("- Waktu update: ${ticket.updatedAt}\n")
            append("- Tautan cek status: ${ticket.trackingUrl}\n")
            append("ATURAN WAJIB:\n")
            append("- Sebutkan tipe HP dari tiket (${ticket.deviceType}) dan statusnya (${ticket.statusLabel}).\n")
            append("- Sertakan tautan ${ticket.trackingUrl} apa adanya di balasan.\n")
            append("- JANGAN gunakan kode, status, atau tautan apa pun dari riwayat chat sebelumnya.\n")
            append("- Jangan mengarang data lain di luar informasi di atas.")
        }

        fun buildMultipleFoundTicketsPromptSection(tickets: List<ServiceTicketInfo>): String = buildString {
            append("Pelanggan menanyakan beberapa kode servis sekaligus. Jawab MASING-MASING tiket hanya dari data berikut:\n")
            tickets.forEach { t ->
                append("\nTiket ${t.serviceId}:\n")
                append("- Tipe HP: ${t.deviceType}\n")
                append("- Status: ${t.statusLabel}\n")
                append("- Estimasi: ${t.estimate}\n")
                append("- Waktu update: ${t.updatedAt}\n")
                append("- Tautan cek status: ${t.trackingUrl}\n")
            }
            append("\nATURAN WAJIB:\n")
            append("- Sebutkan tipe HP, status, dan tautan cek status masing-masing tiket di atas.\n")
            append("- JANGAN gunakan kode, status, atau tautan apa pun dari riwayat chat sebelumnya.\n")
            append("- Jangan mengarang data lain di luar informasi di atas.")
        }

        private fun firstNonBlank(vararg values: String): String =
            values.firstOrNull { it.isNotBlank() && !it.equals("null", ignoreCase = true) }?.trim().orEmpty()

        private fun firstNonNull(vararg values: Any?): Any? =
            values.firstOrNull { value ->
                when (value) {
                    null, JSONObject.NULL -> false
                    is String -> value.isNotBlank() && !value.equals("null", ignoreCase = true)
                    else -> true
                }
            }
    }
}

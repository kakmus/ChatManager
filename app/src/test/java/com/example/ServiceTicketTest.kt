package com.example

import com.example.data.CustomRulesManager
import com.example.data.ServiceTicketDecision
import com.example.data.ServiceTicketRepository
import com.example.data.TicketLookupResult
import com.example.model.ReplyLength
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ServiceTicketTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun fakeClient(
        requestCount: AtomicInteger,
        code: Int = 200,
        body: String = "",
        throwIo: Boolean = false
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            requestCount.incrementAndGet()
            if (throwIo) throw IOException("No network")
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "Error")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
        .build()

    private fun sampleJson(generatedAt: String): String = """
        {
          "shop": {
            "name": "iCell Jepara",
            "generatedAt": "$generatedAt"
          },
          "tickets": [
            {
              "serviceId": "SRV-1001",
              "customerName": "Rahasia Budi",
              "phone": "081234567890",
              "address": "Jl. Mawar No 10",
              "deviceType": "Oppo A15",
              "statusLabel": "Menunggu Sparepart",
              "estimasi": "25 Des 2026",
              "updatedAt": "2026-12-23T10:00:00Z",
              "internalNote": "Catatan teknisi rahasia"
            },
            {
              "serviceId": "SRV-2002",
              "deviceType": "iPhone 13",
              "statusLabel": "Selesai Siap Diambil",
              "estimasi": "Hari ini",
              "updatedAt": "2026-12-23T11:30:00Z"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun extractServiceCodes_andAskCodeDetection_workAccurately() {
        assertEquals(
            listOf("SRV-1001"),
            ServiceTicketRepository.extractServiceCodes("cek status srv-1001? terima kasih")
        )
        assertEquals(
            listOf("SRV-ABC12"),
            ServiceTicketRepository.extractServiceCodes("Kode saya (SRV-ABC12).")
        )
        assertTrue(ServiceTicketRepository.extractServiceCodes("ini xSRV-1001").isEmpty())

        assertTrue(ServiceTicketRepository.isStatusInquiryWithoutCode("HP saya sudah jadi belum?"))
        assertTrue(ServiceTicketRepository.isStatusInquiryWithoutCode("jadi po dreng mas?"))
        assertTrue(ServiceTicketRepository.isStatusInquiryWithoutCode("tolong cek status servis saya"))
        assertFalse(ServiceTicketRepository.isStatusInquiryWithoutCode("cek status SRV-1001"))
        assertFalse(ServiceTicketRepository.isStatusInquiryWithoutCode("Harga LCD Oppo A15 berapa kak?"))
    }

    @Test
    fun validCode_uses10MinCache_andSendsOnlyFourFieldsPlusLink() = runBlocking {
        // 2026-12-23T12:00:00Z
        var nowMs = ServiceTicketRepository.parseTimestampMs("2026-12-23T12:00:00Z")!!
        val count = AtomicInteger(0)
        val cacheFile = tempFolder.newFile("tickets_cache.json").apply { delete() }

        val repo = ServiceTicketRepository(
            cacheFile = cacheFile,
            httpClient = fakeClient(count, body = sampleJson("2026-12-23T11:00:00Z")),
            clock = { nowMs }
        )

        val first = repo.evaluateMessage("Kak cek SRV-1001")
        assertTrue(first is ServiceTicketDecision.Found)
        val found = first as ServiceTicketDecision.Found
        assertEquals(1, count.get())
        assertEquals("https://icelljpr.github.io/Publik/?kode=SRV-1001", found.trackingUrl)

        // Pastikan HANYA tipe HP, statusLabel, estimasi, waktu update, dan link yang masuk prompt
        val expectedUpdated = ServiceTicketRepository.formatEpochMsToLocalDateTime(
            ServiceTicketRepository.parseTimestampMs("2026-12-23T10:00:00Z")!!
        )
        assertTrue(found.promptSection.contains("Oppo A15"))
        assertTrue(found.promptSection.contains("Menunggu Sparepart"))
        assertTrue(found.promptSection.contains("25 Des 2026"))
        assertTrue(found.promptSection.contains(expectedUpdated))
        assertTrue(found.promptSection.contains("https://icelljpr.github.io/Publik/?kode=SRV-1001"))
        assertFalse(found.promptSection.contains("Rahasia Budi"))
        assertFalse(found.promptSection.contains("081234567890"))
        assertFalse(found.promptSection.contains("Jl. Mawar"))
        assertFalse(found.promptSection.contains("Catatan teknisi rahasia"))
        assertFalse(found.promptSection.contains("SRV-2002"))
        assertFalse(found.promptSection.contains("iPhone 13"))

        // 5 menit kemudian: harus pakai cache tanpa request jaringan baru
        nowMs += 5 * 60 * 1000L
        val second = repo.lookupTicket("srv-2002")
        assertTrue(second is TicketLookupResult.Found)
        assertEquals(1, count.get())

        // 11 menit setelah fetch awal: cache kedaluwarsa, harus fetch ulang
        nowMs += 6 * 60 * 1000L
        val third = repo.lookupTicket("SRV-1001")
        assertTrue(third is TicketLookupResult.Found)
        assertEquals(2, count.get())
    }

    @Test
    fun wrongCode_staleData_andFetchFailure_neverExposeAnyStatus() = runBlocking {
        val nowMs = ServiceTicketRepository.parseTimestampMs("2026-12-23T12:00:00Z")!!

        // 1. Kode salah meski menyebut nama & tipe HP yang ada di tickets.json
        val repoNotFound = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_nf.json").apply { delete() },
            httpClient = fakeClient(AtomicInteger(0), body = sampleJson("2026-12-23T11:00:00Z")),
            clock = { nowMs }
        )
        val wrong = repoNotFound.evaluateMessage("Saya Rahasia Budi, Oppo A15 kode SRV-9999")
        assertTrue(wrong is ServiceTicketDecision.EscalateNoStatus)
        val wrongEsc = wrong as ServiceTicketDecision.EscalateNoStatus
        assertEquals("SRV-9999", wrongEsc.requestedCode)
        assertFalse(wrongEsc.replyText.contains("Menunggu Sparepart", ignoreCase = true))
        assertFalse(wrongEsc.replyText.contains("Selesai Siap Diambil", ignoreCase = true))
        assertFalse(wrongEsc.replyText.contains("Oppo A15", ignoreCase = true))

        // 2. shop.generatedAt lebih dari 24 jam
        val repoStale = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_stale.json").apply { delete() },
            httpClient = fakeClient(AtomicInteger(0), body = sampleJson("2026-12-22T10:00:00Z")),
            clock = { nowMs }
        )
        val stale = repoStale.evaluateMessage("Cek SRV-1001")
        assertTrue(stale is ServiceTicketDecision.EscalateNoStatus)
        val staleEsc = stale as ServiceTicketDecision.EscalateNoStatus
        assertFalse(staleEsc.replyText.contains("Menunggu Sparepart", ignoreCase = true))
        assertTrue(staleEsc.summary.contains("24 jam"))

        // 3. Gagal ambil tickets.json (IO error / HTTP error)
        val repoFail = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_fail.json").apply { delete() },
            httpClient = fakeClient(AtomicInteger(0), throwIo = true),
            clock = { nowMs }
        )
        val failed = repoFail.evaluateMessage("Cek SRV-1001")
        assertTrue(failed is ServiceTicketDecision.EscalateNoStatus)
        val failedEsc = failed as ServiceTicketDecision.EscalateNoStatus
        assertFalse(failedEsc.replyText.contains("Menunggu Sparepart", ignoreCase = true))
        assertTrue(failedEsc.summary.contains("Gagal mengambil"))
    }

    @Test
    fun statusInquiryWithoutCode_asksReceiptCodeFixed_andEscalatesUnansweredOrSecondAttempt() = runBlocking {
        val count = AtomicInteger(0)
        val repo = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_ask.json").apply { delete() },
            httpClient = fakeClient(count, body = sampleJson("2026-12-23T11:00:00Z")),
            retryDelayMs = 0L
        )

        // Kasus wajib 1: "poco x3 atas nama teguh sudah jadi?" -> hanya dibalas minta kode
        val decision1 = repo.evaluateMessage(
            message = "poco x3 atas nama teguh sudah jadi?",
            senderKey = "com.whatsapp|Teguh"
        )
        assertTrue(decision1 is ServiceTicketDecision.AskCodeFixed)
        val ask1 = decision1 as ServiceTicketDecision.AskCodeFixed
        assertEquals(
            "Untuk cek status, mohon kirim kode servis (SRV-...) yang ada di struk ya Kak. Bisa juga dicek di https://icelljpr.github.io/Publik/",
            ask1.replyText
        )
        assertEquals(0, count.get())

        // Permintaan kedua tanpa kode -> eskalasi ke admin / Chat Penting tanpa status
        val decision2 = repo.evaluateMessage(
            message = "sudah dicek belum kak?",
            senderKey = "com.whatsapp|Teguh"
        )
        assertTrue(decision2 is ServiceTicketDecision.EscalateNoStatus)
        val esc2 = decision2 as ServiceTicketDecision.EscalateNoStatus
        assertFalse(esc2.replyText.contains("Selesai", ignoreCase = true))
        assertFalse(esc2.replyText.contains("Menunggu Sparepart", ignoreCase = true))
        assertEquals(0, count.get())

        // Kasus wajib 2: "udah 1 minggu belum dikabari" -> masuk Chat Penting tanpa status
        val unanswered = repo.evaluateMessage(
            message = "udah 1 minggu belum dikabari",
            senderKey = "com.whatsapp|Dewi"
        )
        assertTrue(unanswered is ServiceTicketDecision.EscalateNoStatus)
        val escUnanswered = unanswered as ServiceTicketDecision.EscalateNoStatus
        assertFalse(escUnanswered.replyText.contains("Selesai", ignoreCase = true))
        assertFalse(escUnanswered.replyText.contains("Menunggu Sparepart", ignoreCase = true))
        assertEquals(0, count.get())
    }

    @Test
    fun validateAndNormalizeBaseUrl_enforcesHttpsAndGithubIoDomain() {
        assertEquals(
            "https://icelljpr.github.io/Publik/",
            ServiceTicketRepository.validateAndNormalizeBaseUrl("https://icelljpr.github.io/Publik").getOrNull()
        )
        assertEquals(
            "https://icelljpr.github.io/Publik/",
            ServiceTicketRepository.validateAndNormalizeBaseUrl("  https://icelljpr.github.io/Publik///  ").getOrNull()
        )
        assertEquals(
            "https://namatoko.github.io/",
            ServiceTicketRepository.validateAndNormalizeBaseUrl("https://namatoko.github.io").getOrNull()
        )
        assertEquals(
            "https://namatoko.github.io/servis/tickets.json",
            ServiceTicketRepository.ticketsUrlFor("https://namatoko.github.io/servis/")
        )
        assertEquals(
            "https://namatoko.github.io/servis/?kode=SRV-1001",
            ServiceTicketRepository.trackingUrlFor("https://namatoko.github.io/servis/", "SRV-1001")
        )

        // Harus ditolak
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("").isFailure)
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("   ").isFailure)
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("http://icelljpr.github.io/Publik/").isFailure)
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("https://github.io/Publik/").isFailure)
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("https://evilgithub.io/Publik/").isFailure)
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("https://icelljpr.github.io.evil.com/Publik/").isFailure)
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("https://user:pass@icelljpr.github.io/Publik/").isFailure)
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("https://icelljpr.github.io/Publik/?token=abc").isFailure)
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("https://icelljpr.github.io/Publik/#hash").isFailure)
        assertTrue(ServiceTicketRepository.validateAndNormalizeBaseUrl("https://icelljpr.github.io:8443/Publik/").isFailure)
    }

    @Test
    fun disabledOrInvalidOrEmptyUrl_handlesSafely_andClearCacheForcesRefetch() = runBlocking {
        var nowMs = ServiceTicketRepository.parseTimestampMs("2026-12-23T12:00:00Z")!!
        val count = AtomicInteger(0)
        val seenAuthHeaders = mutableListOf<String?>()
        val cacheFile = tempFolder.newFile("cache_cfg.json").apply { delete() }

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                count.incrementAndGet()
                seenAuthHeaders.add(req.header("Authorization"))
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(sampleJson("2026-12-23T11:00:00Z").toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val repo = ServiceTicketRepository(
            cacheFile = cacheFile,
            httpClient = client,
            clock = { nowMs }
        )

        // Saat sakelar OFF, tidak mengambil jaringan & tidak menyebut status
        val disabledDecision = repo.evaluateMessage(
            message = "Cek SRV-1001",
            enabled = false,
            rawBaseUrl = "https://toko.github.io/data"
        )
        assertTrue(disabledDecision is ServiceTicketDecision.None)
        assertEquals(0, count.get())

        // Saat alamat kosong/salah, eskalasi ke Chat Penting tanpa menyebut status & tanpa request
        val emptyUrlDecision = repo.evaluateMessage(
            message = "Cek SRV-1001",
            enabled = true,
            rawBaseUrl = ""
        )
        assertTrue(emptyUrlDecision is ServiceTicketDecision.EscalateNoStatus)
        assertFalse((emptyUrlDecision as ServiceTicketDecision.EscalateNoStatus).replyText.contains("Menunggu Sparepart", true))
        assertEquals(0, count.get())

        val badDomainDecision = repo.evaluateMessage(
            message = "Cek SRV-1001",
            enabled = true,
            rawBaseUrl = "https://bukan-github.com/data/"
        )
        assertTrue(badDomainDecision is ServiceTicketDecision.EscalateNoStatus)
        assertEquals(0, count.get())

        // Fetch valid URL -> pakai cache -> clearCache() -> wajib fetch ulang tanpa Authorization header
        val first = repo.evaluateMessage(
            message = "Cek SRV-1001",
            enabled = true,
            rawBaseUrl = "https://toko.github.io/data"
        )
        assertTrue(first is ServiceTicketDecision.Found)
        assertEquals("https://toko.github.io/data/?kode=SRV-1001", (first as ServiceTicketDecision.Found).trackingUrl)
        assertEquals(1, count.get())

        val second = repo.evaluateMessage(
            message = "Cek SRV-1001",
            enabled = true,
            rawBaseUrl = "https://toko.github.io/data/"
        )
        assertTrue(second is ServiceTicketDecision.Found)
        assertEquals(1, count.get())

        repo.clearCache()
        val third = repo.evaluateMessage(
            message = "Cek SRV-1001",
            enabled = true,
            rawBaseUrl = "https://toko.github.io/data/"
        )
        assertTrue(third is ServiceTicketDecision.Found)
        assertEquals(2, count.get())
        assertTrue(seenAuthHeaders.all { it == null })
    }

    @Test
    fun testConnection_reportsTicketCountTimestampAndStaleWarning() = runBlocking {
        val nowMs = ServiceTicketRepository.parseTimestampMs("2026-12-23T12:00:00Z")!!
        val repoFresh = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_test_fresh.json").apply { delete() },
            httpClient = fakeClient(AtomicInteger(0), body = sampleJson("2026-12-23T11:00:00Z")),
            clock = { nowMs }
        )
        val freshRes = repoFresh.testConnection("https://toko.github.io/Publik")
        assertTrue(freshRes is com.example.data.ServiceTicketConnectionTestResult.Success)
        val freshSuccess = freshRes as com.example.data.ServiceTicketConnectionTestResult.Success
        assertEquals(2, freshSuccess.ticketCount)
        assertEquals("2026-12-23T11:00:00Z", freshSuccess.generatedAtRaw)
        assertFalse(freshSuccess.isStaleOver24h)
        assertEquals("https://toko.github.io/Publik/", freshSuccess.normalizedBaseUrl)

        val repoStale = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_test_stale.json").apply { delete() },
            httpClient = fakeClient(AtomicInteger(0), body = sampleJson("2026-12-22T09:00:00Z")),
            clock = { nowMs }
        )
        val staleRes = repoStale.testConnection("https://toko.github.io/Publik/")
        assertTrue(staleRes is com.example.data.ServiceTicketConnectionTestResult.Success)
        assertTrue((staleRes as com.example.data.ServiceTicketConnectionTestResult.Success).isStaleOver24h)

        val badRes = repoFresh.testConnection("http://toko.github.io/Publik/")
        assertTrue(badRes is com.example.data.ServiceTicketConnectionTestResult.Error)
    }

    @Test
    fun appPreferences_serviceTicketDefaultsAndPersistence_work() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefsName = "balasai_settings"
        context.getSharedPreferences(prefsName, android.content.Context.MODE_PRIVATE).edit().clear().commit()

        val keyStore = com.example.data.SecureKeyStore(context)
        val repo1 = com.example.data.AppPreferencesRepository(context, keyStore) { "" }
        assertTrue(repo1.settings.value.serviceTicketEnabled)
        assertEquals(
            com.example.model.ServiceTicketDefaults.DEFAULT_BASE_URL,
            repo1.settings.value.serviceTicketBaseUrl
        )

        repo1.setServiceTicketEnabled(false)
        repo1.setServiceTicketBaseUrl("https://tokolain.github.io/data/")

        val repo2 = com.example.data.AppPreferencesRepository(context, keyStore) { "" }
        assertFalse(repo2.settings.value.serviceTicketEnabled)
        assertEquals("https://tokolain.github.io/data/", repo2.settings.value.serviceTicketBaseUrl)
    }

    @Test
    fun realTicketsFormat_srv1797931190_readsDeviceModelEstimatedAndMillisUpdatedAt() = runBlocking {
        // 2026-12-23T10:30:00Z = 1797935400000? Hitung pasti dengan parseTimestampMs
        val updatedMs = ServiceTicketRepository.parseTimestampMs("2026-12-23T08:15:00Z")!!
        val estimateMs = ServiceTicketRepository.parseTimestampMs("2026-12-24T11:00:00Z")!!
        val nowMs = ServiceTicketRepository.parseTimestampMs("2026-12-23T12:00:00Z")!!
        val wib = java.util.TimeZone.getTimeZone("Asia/Jakarta")

        val realFormatJson = """
            {
              "shop": {
                "name": "iCell Jepara",
                "generatedAt": $nowMs
              },
              "tickets": [
                {
                  "serviceId": "SRV-1797931190",
                  "deviceModel": "Poco x3",
                  "statusLabel": "Selesai",
                  "estimatedCompletionTime": $estimateMs,
                  "updatedAt": $updatedMs
                }
              ]
            }
        """.trimIndent()

        val repo = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_real.json").apply { delete() },
            httpClient = fakeClient(AtomicInteger(0), body = realFormatJson),
            clock = { nowMs },
            retryDelayMs = 0L,
            localTimeZone = wib
        )

        val decision = repo.evaluateMessage(
            message = "Cek SRV-1797931190",
            senderKey = "com.whatsapp|Budi"
        )
        assertTrue(decision is ServiceTicketDecision.Found)
        val found = decision as ServiceTicketDecision.Found
        assertEquals("Poco x3", found.ticket.deviceType)
        assertEquals("Selesai", found.ticket.statusLabel)
        assertEquals("24 Des 2026, 18:00", found.ticket.estimate)
        assertEquals("23 Des 2026, 15:15", found.ticket.updatedAt)
        assertEquals("https://icelljpr.github.io/Publik/?kode=SRV-1797931190", found.trackingUrl)
        assertTrue(found.promptSection.contains("Poco x3"))
        assertTrue(found.promptSection.contains("Selesai"))
        assertTrue(found.promptSection.contains("https://icelljpr.github.io/Publik/?kode=SRV-1797931190"))
    }

    @Test
    fun neverReusesCodeFromHistory_andHandlesMultipleCodesSafely() = runBlocking {
        val nowMs = ServiceTicketRepository.parseTimestampMs("2026-12-23T12:00:00Z")!!
        val updatedMs = ServiceTicketRepository.parseTimestampMs("2026-12-23T08:15:00Z")!!
        val multiJson = """
            {
              "shop": { "generatedAt": "2026-12-23T11:30:00Z" },
              "tickets": [
                {
                  "serviceId": "SRV-1797931190",
                  "deviceModel": "Poco x3",
                  "statusLabel": "Selesai",
                  "estimatedCompletionTime": "Hari ini",
                  "updatedAt": $updatedMs
                },
                {
                  "serviceId": "SRV-2002",
                  "deviceModel": "iPhone 13",
                  "statusLabel": "Menunggu Sparepart",
                  "estimatedCompletionTime": "Besok",
                  "updatedAt": $updatedMs
                }
              ]
            }
        """.trimIndent()

        val count = AtomicInteger(0)
        val repo = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_strict.json").apply { delete() },
            httpClient = fakeClient(count, body = multiJson),
            clock = { nowMs },
            retryDelayMs = 0L,
            localTimeZone = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        )

        // 1. Kirim kode SRV-1797931190 -> dijawab dari tiket itu + larang pakai riwayat
        val foundSingle = repo.evaluateMessage("SRV-1797931190", senderKey = "com.whatsapp|Budi")
        assertTrue(foundSingle is ServiceTicketDecision.Found)
        val singlePrompt = (foundSingle as ServiceTicketDecision.Found).promptSection
        assertTrue(singlePrompt.contains("Poco x3"))
        assertTrue(singlePrompt.contains("Selesai"))
        assertTrue(singlePrompt.contains("JANGAN gunakan kode, status, atau tautan", ignoreCase = true))

        // 2. Pesan berikutnya tanpa kode (meski SRV-1797931190 ada di riwayat) -> tetap minta kode, TIDAK pakai riwayat!
        val noCodeFollowUp = repo.evaluateMessage(
            message = "sudah dicek?",
            senderKey = "com.whatsapp|Budi",
            recentConversationTexts = listOf("Cek status servis SRV-1797931190")
        )
        assertTrue(noCodeFollowUp is ServiceTicketDecision.AskCodeFixed)
        val askReply = (noCodeFollowUp as ServiceTicketDecision.AskCodeFixed).replyText
        assertFalse(askReply.contains("SRV-1797931190"))
        assertFalse(askReply.contains("?kode="))
        assertFalse(askReply.contains("Poco x3"))
        assertFalse(askReply.contains("Selesai"))

        // 3. Minta link tracking tanpa kode -> tetap balasan minta kode + link dasar tanpa ?kode=
        val linkWithoutCode = repo.evaluateMessage("link tracking", senderKey = "com.whatsapp|Siti")
        assertTrue(linkWithoutCode is ServiceTicketDecision.AskCodeFixed)
        assertEquals(
            "https://icelljpr.github.io/Publik/",
            (linkWithoutCode as ServiceTicketDecision.AskCodeFixed).trackingUrl
        )

        // 4. Pertanyaan tidak terkait TIDAK memicu cek status
        val unrelated = repo.evaluateMessage("Harga LCD iPhone 13 berapa?", senderKey = "com.whatsapp|Budi")
        assertTrue(unrelated is ServiceTicketDecision.None)

        // 5. Beberapa kode valid -> FoundMultiple dengan kedua tiket & tautan masing-masing
        val multiValid = repo.evaluateMessage(
            message = "Cek SRV-1797931190 dan SRV-2002",
            senderKey = "com.whatsapp|Rina"
        )
        assertTrue(multiValid is ServiceTicketDecision.FoundMultiple)
        val mf = multiValid as ServiceTicketDecision.FoundMultiple
        assertEquals(2, mf.tickets.size)
        assertTrue(mf.trackingUrls.contains("https://icelljpr.github.io/Publik/?kode=SRV-1797931190"))
        assertTrue(mf.trackingUrls.contains("https://icelljpr.github.io/Publik/?kode=SRV-2002"))
        assertTrue(mf.promptSection.contains("Poco x3"))
        assertTrue(mf.promptSection.contains("iPhone 13"))

        // 6. Beberapa kode dengan salah satu tidak ditemukan -> eskalasi ke admin tanpa membocorkan status
        val multiPartialFail = repo.evaluateMessage(
            message = "Cek SRV-1797931190 dan SRV-9999",
            senderKey = "com.whatsapp|Rina"
        )
        assertTrue(multiPartialFail is ServiceTicketDecision.EscalateNoStatus)
        val escMulti = multiPartialFail as ServiceTicketDecision.EscalateNoStatus
        assertFalse(escMulti.replyText.contains("Selesai", ignoreCase = true))
        assertFalse(escMulti.replyText.contains("Poco x3", ignoreCase = true))
    }

    @Test
    fun fetchFailure_retriesOnce_andIncludesTrackingLinkWhenBothFail() = runBlocking {
        val nowMs = ServiceTicketRepository.parseTimestampMs("2026-12-23T12:00:00Z")!!
        val jsonOk = """
            {
              "shop": { "generatedAt": "2026-12-23T11:30:00Z" },
              "tickets": [
                {
                  "serviceId": "SRV-1797931190",
                  "deviceModel": "Poco x3",
                  "statusLabel": "Selesai",
                  "estimatedCompletionTime": "Hari ini",
                  "updatedAt": $nowMs
                }
              ]
            }
        """.trimIndent()

        // Gagal sekali lalu berhasil di percobaan kedua
        val flakyCount = AtomicInteger(0)
        val flakyClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val attempt = flakyCount.incrementAndGet()
                if (attempt == 1) throw IOException("Transient timeout")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(jsonOk.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val flakyRepo = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_flaky.json").apply { delete() },
            httpClient = flakyClient,
            clock = { nowMs },
            retryDelayMs = 0L
        )
        val recovered = flakyRepo.evaluateMessage("SRV-1797931190")
        assertTrue(recovered is ServiceTicketDecision.Found)
        assertEquals(2, flakyCount.get())

        // Gagal terus -> coba tepat 2 kali lalu tetap sertakan tautan di balasan eskalasi
        val failCount = AtomicInteger(0)
        val failRepo = ServiceTicketRepository(
            cacheFile = tempFolder.newFile("cache_always_fail.json").apply { delete() },
            httpClient = fakeClient(failCount, throwIo = true),
            clock = { nowMs },
            retryDelayMs = 0L
        )
        val escalated = failRepo.evaluateMessage("SRV-1797931190")
        assertTrue(escalated is ServiceTicketDecision.EscalateNoStatus)
        assertEquals(2, failCount.get())
        val reply = (escalated as ServiceTicketDecision.EscalateNoStatus).replyText
        assertTrue(reply.contains("https://icelljpr.github.io/Publik/?kode=SRV-1797931190"))
        assertFalse(reply.contains("Selesai", ignoreCase = true))
        assertFalse(reply.contains("Poco x3", ignoreCase = true))
    }
}

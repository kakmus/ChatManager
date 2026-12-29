package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AllowedContactHelper
import com.example.data.AppPreferencesRepository
import com.example.data.ImportantChatThread
import com.example.data.SecureKeyStore
import com.example.data.ServiceTicketRepository
import com.example.data.TicketPhoneRecord
import com.example.model.ChatMessageOrigin
import com.example.model.CustomerStatus
import com.example.model.DraftGreeting
import com.example.model.DraftSalutation
import com.example.model.ImportantCategory
import com.example.model.ImportantChatStatus
import com.example.model.PolishDraftDefaults
import com.example.service.IncomingMessageClassifier
import com.example.service.ManualReplyHelper
import com.example.service.ManualReplyStyle
import com.example.viewmodel.ChatListFilter
import com.example.viewmodel.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CustomerStatusTest {

    private lateinit var context: Context
    private lateinit var tempCacheFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(SecureKeyStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        tempCacheFile = File.createTempFile("tickets_cache_test", ".json", context.cacheDir)
        tempCacheFile.delete()
    }

    @Test
    fun isTicketPickedUp_distinguishesReadyToPickupVsPickedUpAndRespectsExplicitFlag() {
        assertFalse(ServiceTicketRepository.isTicketPickedUp("Selesai"))
        assertFalse(ServiceTicketRepository.isTicketPickedUp("Selesai Siap Diambil"))
        assertFalse(ServiceTicketRepository.isTicketPickedUp("Siap Diambil"))
        assertFalse(ServiceTicketRepository.isTicketPickedUp("Bisa Diambil"))
        assertFalse(ServiceTicketRepository.isTicketPickedUp("Menunggu Sparepart"))
        assertFalse(ServiceTicketRepository.isTicketPickedUp("Belum Diambil"))

        assertTrue(ServiceTicketRepository.isTicketPickedUp("Sudah Diambil"))
        assertTrue(ServiceTicketRepository.isTicketPickedUp("Diambil"))
        assertTrue(ServiceTicketRepository.isTicketPickedUp("Garansi"))
        assertTrue(ServiceTicketRepository.isTicketPickedUp("Picked Up"))
        assertTrue(ServiceTicketRepository.isTicketPickedUp("Closed"))

        // Explicit flag overrides ambiguous/opposite label
        assertTrue(ServiceTicketRepository.isTicketPickedUp("Selesai", explicitPickedUp = true))
        assertFalse(ServiceTicketRepository.isTicketPickedUp("Diambil", explicitPickedUp = false))
    }

    @Test
    fun deriveCustomerStatusForTickets_multiTicketWithOneUnpickedIsServisAktif() {
        val mixed = listOf(
            TicketPhoneRecord(serviceId = "SRV-001", statusLabel = "Sudah Diambil", isPickedUp = true),
            TicketPhoneRecord(serviceId = "SRV-002", statusLabel = "Selesai Siap Diambil", isPickedUp = false)
        )
        val (mixedStatus, _) = ServiceTicketRepository.deriveCustomerStatusForTickets(mixed)
        assertEquals(CustomerStatus.SERVIS_AKTIF, mixedStatus)

        val allPickedUp = listOf(
            TicketPhoneRecord(serviceId = "SRV-001", statusLabel = "Sudah Diambil", isPickedUp = true),
            TicketPhoneRecord(serviceId = "SRV-002", statusLabel = "Garansi", isPickedUp = true)
        )
        val (doneStatus, _) = ServiceTicketRepository.deriveCustomerStatusForTickets(allPickedUp)
        assertEquals(CustomerStatus.SELESAI_GARANSI, doneStatus)
    }

    @Test
    fun parseTicketsJson_indexesByPhoneWithoutLeakingPhoneOrNameToPromptSection() {
        val nowMs = 1_760_000_000_000L
        val rawJson = """
            {
              "shop": { "generatedAt": "2026-12-28T10:00:00Z" },
              "tickets": [
                {
                  "serviceId": "SRV-101",
                  "deviceType": "Samsung A52",
                  "status": "Menunggu Sparepart",
                  "estimate": "2 hari",
                  "updatedAt": "2026-12-28T09:00:00Z",
                  "waNumber": "0812-3456-7890",
                  "customerName": "Rahasia Budi"
                },
                {
                  "serviceId": "SRV-102",
                  "deviceType": "iPhone 11",
                  "status": "Sudah Diambil",
                  "estimate": "-",
                  "updatedAt": "2026-12-27T09:00:00Z",
                  "noWa": "+62 812 3456 7890"
                }
              ]
            }
        """.trimIndent()

        val snapshot = ServiceTicketRepository.parseTicketsJson(rawJson, fetchedAtMs = nowMs).getOrThrow()
        val phoneRecords = snapshot.ticketsByPhone["6281234567890"].orEmpty()
        assertEquals(2, phoneRecords.size)

        val ticket = snapshot.ticketsById["SRV-101"]!!
        val promptSection = ServiceTicketRepository.buildFoundTicketPromptSection(ticket)
        assertFalse(promptSection.contains("0812-3456-7890"))
        assertFalse(promptSection.contains("6281234567890"))
        assertFalse(promptSection.contains("Rahasia Budi"))
        assertFalse(ticket.deviceType.contains("0812"))
    }

    @Test
    fun matchContactStatuses_matchesOnlyExactUniqueNormalizedPhoneAndIgnoresStaleSnapshots() {
        val nowMs = 1_760_000_000_000L
        val repo = ServiceTicketRepository(cacheFile = tempCacheFile, clock = { nowMs })
        val freshSnapshot = ServiceTicketRepository.parseTicketsJson(
            rawJson = """
                {
                  "tickets": [
                    {
                      "serviceId": "SRV-201",
                      "deviceType": "Redmi Note 12",
                      "status": "Selesai Siap Diambil",
                      "phone": "0812-9999-0001",
                      "customerName": "Budi"
                    }
                  ]
                }
            """.trimIndent(),
            fetchedAtMs = nowMs
        ).getOrThrow()

        val exactPhoneContact = AllowedContactHelper.buildNormalizedContact(
            name = "Customer A",
            waNumber = "+62 812 9999 0001",
            waNotificationName = "CustA",
            existingId = "c-phone"
        )
        val sameNameNoPhone = AllowedContactHelper.buildNormalizedContact(
            name = "Budi",
            waNumber = "",
            waNotificationName = "Budi",
            existingId = "c-name-only"
        )

        val matches = repo.matchContactStatuses(
            contacts = listOf(exactPhoneContact, sameNameNoPhone),
            snapshot = freshSnapshot
        )
        assertEquals(1, matches.size)
        assertTrue(matches.containsKey("c-phone"))
        assertFalse(matches.containsKey("c-name-only"))
        assertEquals(CustomerStatus.SERVIS_AKTIF, matches["c-phone"]!!.derivedStatus)

        // Duplicate phones across contacts must not auto-match
        val duplicatePhoneContact = AllowedContactHelper.buildNormalizedContact(
            name = "Customer A Dup",
            waNumber = "6281299990001",
            waNotificationName = "CustADup",
            existingId = "c-phone-dup"
        )
        val dupMatches = repo.matchContactStatuses(
            contacts = listOf(exactPhoneContact, duplicatePhoneContact),
            snapshot = freshSnapshot
        )
        assertTrue(dupMatches.isEmpty())

        // Stale snapshot (>24h old) is ignored by getCachedSnapshotIfFreshEnough
        val staleMs = nowMs - (25L * 60L * 60L * 1000L)
        tempCacheFile.writeText(
            """
            {
              "fetchedAtMs": $staleMs,
              "sourceUrl": "https://example.github.io/tickets.json",
              "rawJson": "{\"tickets\":[{\"serviceId\":\"SRV-1\",\"status\":\"Sudah Diambil\",\"phone\":\"081299990001\"}]}"
            }
            """.trimIndent()
        )
        val staleRepo = ServiceTicketRepository(cacheFile = tempCacheFile, clock = { nowMs })
        assertTrue(staleRepo.matchContactStatuses(listOf(exactPhoneContact)).isEmpty())
    }

    @Test
    fun applyTicketStatusSync_respectsAdminOverrideUntilTicketStatusChanges() {
        val prefsRepo = AppPreferencesRepository(context, SecureKeyStore(context), fallbackApiKeyProvider = { "" })
        val contact = AllowedContactHelper.buildNormalizedContact(
            name = "Rani",
            waNumber = "0813-1111-2222",
            waNotificationName = "Rani WA",
            customerStatus = CustomerStatus.TANYA,
            existingId = "c-rani"
        )
        assertTrue(prefsRepo.saveContact(contact).isSuccess)

        val repo = ServiceTicketRepository(cacheFile = tempCacheFile)
        val snap1 = ServiceTicketRepository.parseTicketsJson(
            rawJson = """{"tickets":[{"serviceId":"SRV-301","status":"Dikerjakan","phone":"081311112222"}]}""",
            fetchedAtMs = 1_000L
        ).getOrThrow()
        val match1 = repo.matchContactStatuses(prefsRepo.settings.value.allowedContacts, snap1)

        // First sync updates TANYA -> SERVIS_AKTIF
        assertEquals(1, prefsRepo.applyTicketStatusSync(match1))
        assertEquals(CustomerStatus.SERVIS_AKTIF, prefsRepo.settings.value.allowedContacts.first().customerStatus)

        // Admin manually overrides to TANYA with current ticket signature
        val sig1 = match1["c-rani"]!!.signature
        assertTrue(prefsRepo.updateContactCustomerStatus("c-rani", CustomerStatus.TANYA, sig1))
        assertEquals(CustomerStatus.TANYA, prefsRepo.settings.value.allowedContacts.first().customerStatus)

        // Re-sync with same ticket status MUST NOT overwrite admin's choice
        assertEquals(0, prefsRepo.applyTicketStatusSync(match1))
        assertEquals(CustomerStatus.TANYA, prefsRepo.settings.value.allowedContacts.first().customerStatus)

        // Once ticket changes to Sudah Diambil, sync updates automatically again
        val snap2 = ServiceTicketRepository.parseTicketsJson(
            rawJson = """{"tickets":[{"serviceId":"SRV-301","status":"Sudah Diambil","phone":"081311112222"}]}""",
            fetchedAtMs = 2_000L
        ).getOrThrow()
        val match2 = repo.matchContactStatuses(prefsRepo.settings.value.allowedContacts, snap2)
        assertEquals(1, prefsRepo.applyTicketStatusSync(match2))
        assertEquals(CustomerStatus.SELESAI_GARANSI, prefsRepo.settings.value.allowedContacts.first().customerStatus)
    }

    @Test
    fun draftAndPolishPrompts_includeRequiredCustomerStatusInstructions() {
        val tanyaDraft = ManualReplyHelper.composeManualDraftPrompt(
            baseComposedPrompt = "",
            style = ManualReplyStyle.RAMAH,
            adminIntent = "cek harga lcd",
            customerStatus = CustomerStatus.TANYA
        )
        assertTrue(tanyaDraft.contains("data toko"))
        assertTrue(tanyaDraft.contains("datang"))

        val aktifDraft = ManualReplyHelper.composeManualDraftPrompt(
            baseComposedPrompt = "",
            style = ManualReplyStyle.RAMAH,
            adminIntent = "info servis",
            customerStatus = CustomerStatus.SERVIS_AKTIF
        )
        assertTrue(aktifDraft.contains("data resmi tiket"))
        assertTrue(aktifDraft.contains("jangan mengarang"))

        val garansiPolish = ManualReplyHelper.composePolishDraftPrompt(
            ruleTemplate = PolishDraftDefaults.DEFAULT_RULE,
            greeting = DraftGreeting.HALO,
            salutation = DraftSalutation.KAK,
            customAlias = null,
            customerStatus = CustomerStatus.SELESAI_GARANSI
        )
        assertTrue(garansiPolish.contains("Selesai/Garansi"))
        assertTrue(garansiPolish.contains("tidak boleh dibalas otomatis"))
    }

    @Test
    fun isComplaintOrWarranty_detectsWarrantyComplaintsAndSkipsNormalQueries() {
        assertTrue(IncomingMessageClassifier.isComplaintOrWarranty("Kak mau klaim garansi LCD masih mati lagi"))
        assertTrue(IncomingMessageClassifier.isComplaintOrWarranty("Saya kecewa setelah servis kemarin malah error"))
        assertFalse(IncomingMessageClassifier.isComplaintOrWarranty("Halo kak, buka jam berapa hari ini?"))
        assertFalse(IncomingMessageClassifier.isComplaintOrWarranty("Berapa harga ganti baterai Samsung A52?"))
    }

    @Test
    fun filterThreadsForChatList_filtersByCustomerStatusAndSearchesStatusLabel() {
        val cTanya = AllowedContactHelper.buildNormalizedContact(
            name = "Andi Tanya",
            waNumber = "",
            waNotificationName = "Andi WA",
            customerStatus = CustomerStatus.TANYA,
            existingId = "id-tanya"
        )
        val cAktif = AllowedContactHelper.buildNormalizedContact(
            name = "Budi Servis",
            waNumber = "",
            waNotificationName = "Budi WA",
            customerStatus = CustomerStatus.SERVIS_AKTIF,
            existingId = "id-aktif"
        )
        val cGaransi = AllowedContactHelper.buildNormalizedContact(
            name = "Citra Garansi",
            waNumber = "",
            waNotificationName = "Citra WA",
            customerStatus = CustomerStatus.SELESAI_GARANSI,
            existingId = "id-garansi"
        )
        val contacts = listOf(cTanya, cAktif, cGaransi)

        val t1 = threadFor("k1", "Andi WA")
        val t2 = threadFor("k2", "Budi WA")
        val t3 = threadFor("k3", "Citra WA")
        val t4 = threadFor("k4", "Orang Baru")
        val threads = listOf(t1, t2, t3, t4)

        val onlyAktif = MainViewModel.filterThreadsForChatList(
            threads = threads,
            listFilter = ChatListFilter.ALL,
            query = "",
            allowedContacts = contacts,
            customerStatusFilter = CustomerStatus.SERVIS_AKTIF
        )
        assertEquals(listOf("k2"), onlyAktif.map { it.senderKey })

        val byQuery = MainViewModel.filterThreadsForChatList(
            threads = threads,
            listFilter = ChatListFilter.ALL,
            query = "garansi",
            allowedContacts = contacts
        )
        assertEquals(listOf("k3"), byQuery.map { it.senderKey })
    }

    @Test
    fun legacyContactsJson_migratesCustomerStatusToTanyaWithoutDataLoss() {
        val prefs = context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE)
        prefs.edit().putString(
            "allowed_contacts",
            """[{"identifier":"Siti WA","alias":"Ibu Siti","waNumber":"081200001234","replyRule":"always_draft"}]"""
        ).commit()

        val repo = AppPreferencesRepository(context, SecureKeyStore(context), fallbackApiKeyProvider = { "" })
        val contacts = repo.settings.value.allowedContacts
        assertEquals(1, contacts.size)
        assertEquals("Ibu Siti", contacts.first().alias)
        assertEquals("081200001234", contacts.first().effectiveWaNumber)
        assertEquals(CustomerStatus.TANYA, contacts.first().customerStatus)
        assertEquals("", contacts.first().lastSyncedTicketSignature)
    }

    private fun threadFor(key: String, senderName: String): ImportantChatThread = ImportantChatThread(
        senderKey = key,
        packageName = "com.whatsapp",
        senderName = senderName,
        appLabel = "WhatsApp",
        primaryChatId = 1L,
        highestCategory = ImportantCategory.CEK_STATUS,
        summary = "",
        status = ImportantChatStatus.BARU,
        lastMessagePreview = "Halo",
        lastMessageOrigin = ChatMessageOrigin.CUSTOMER,
        lastTimestamp = 1_000L,
        unreadCount = 1,
        totalMessageCount = 1,
        originalMessageFallback = "Halo"
    )
}

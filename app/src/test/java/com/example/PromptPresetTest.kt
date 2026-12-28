package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppPreferencesRepository
import com.example.data.PromptPresetHelper
import com.example.data.SecureKeyStore
import com.example.model.PromptPresets
import org.json.JSONArray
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PromptPresetTest {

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
    fun legacyMigration_preservesUnmatchedSystemPromptInFriendlyPreset() {
        val prefs = context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE)
        val customLegacy = "Balas dengan gaya teknisi servis HP yang santai dan jujur."
        prefs.edit().putString("system_prompt", customLegacy).commit()

        val repo = newRepo()
        val settings = repo.settings.value

        assertEquals("friendly", settings.activePresetId)
        assertEquals(customLegacy, settings.systemPrompt)
        val friendly = settings.promptPresets.first { it.id == "friendly" }
        assertEquals(customLegacy, friendly.prompt)
        assertTrue(PromptPresetHelper.isCustomized(friendly))

        // Verify JSON persisted with required field names: id, nama, teks
        val json = JSONArray(prefs.getString("prompt_presets_json", "[]"))
        assertEquals(1, json.length())
        val obj = json.getJSONObject(0)
        assertEquals("friendly", obj.getString("id"))
        assertEquals("Asisten Ramah", obj.getString("nama"))
        assertEquals(customLegacy, obj.getString("teks"))
        assertEquals("friendly", prefs.getString("active_preset_id", null))
    }

    @Test
    fun legacyMigration_matchingBuiltInSelectsWithoutOverride() {
        val prefs = context.getSharedPreferences("balasai_settings", Context.MODE_PRIVATE)
        val formalDefault = PromptPresets.defaults.first { it.id == "formal" }.prompt
        prefs.edit().putString("system_prompt", formalDefault).commit()

        val repo = newRepo()
        val settings = repo.settings.value

        assertEquals("formal", settings.activePresetId)
        assertEquals(formalDefault, settings.systemPrompt)
        val json = JSONArray(prefs.getString("prompt_presets_json", "[]"))
        assertEquals(0, json.length())
    }

    @Test
    fun savePerPreset_keepsOtherPresetsIntactAndPersistsAcrossReload() {
        val repo = newRepo()

        assertTrue(repo.savePresetPrompt("friendly", "Custom ramah baru"))
        assertTrue(repo.savePresetPrompt("cs_store", "Custom CS toko"))

        val reloaded = newRepo().settings.value
        assertEquals("cs_store", reloaded.activePresetId)
        assertEquals("Custom CS toko", reloaded.systemPrompt)
        assertEquals("Custom ramah baru", reloaded.promptPresets.first { it.id == "friendly" }.prompt)
        assertEquals("Custom CS toko", reloaded.promptPresets.first { it.id == "cs_store" }.prompt)
        // Untouched built-in stays at default
        assertEquals(
            PromptPresets.defaultById("busy")!!.prompt,
            reloaded.promptPresets.first { it.id == "busy" }.prompt
        )
    }

    @Test
    fun resetBuiltInPreset_restoresDefaultAndUpdatesActiveSystemPrompt() {
        val repo = newRepo()
        repo.savePresetPrompt("friendly", "Teks sementara ramah")

        assertTrue(repo.resetPresetToDefault("friendly"))

        val settings = repo.settings.value
        val expected = PromptPresets.defaultById("friendly")!!.prompt
        assertEquals(expected, settings.promptPresets.first { it.id == "friendly" }.prompt)
        assertEquals(expected, settings.systemPrompt)
        assertFalse(PromptPresetHelper.isCustomized(settings.promptPresets.first { it.id == "friendly" }))
    }

    @Test
    fun customPresetCrud_validatesDuplicatesOrderingAndActiveDeleteFallback() {
        val repo = newRepo()

        // Blank validation
        assertNull(repo.createCustomPreset("   ", "Isi instruksi"))
        assertNull(repo.createCustomPreset("Nama Valid", "   "))
        // Duplicate against built-in (case-insensitive)
        assertNull(repo.createCustomPreset("asisten ramah", "Tidak boleh"))

        val created1 = repo.createCustomPreset("Promo Weekend", "Fokus info promo akhir pekan.")
        assertNotNull(created1)
        assertTrue(created1!!.isCustom)
        assertEquals(created1.id, repo.settings.value.activePresetId)
        assertEquals("Fokus info promo akhir pekan.", repo.settings.value.systemPrompt)

        // Duplicate against custom preset
        assertNull(repo.createCustomPreset("  promo weekend  ", "Duplikat nama"))

        val created2 = repo.createCustomPreset("Garansi Servis", "Jelaskan syarat garansi.")
        assertNotNull(created2)

        // Ordering: built-ins first, then user-created in order
        val ids = repo.settings.value.promptPresets.map { it.id }
        assertEquals(
            listOf("friendly", "cs_store", "busy", "formal", created1.id, created2!!.id),
            ids
        )

        // Rename validation and update
        assertFalse(repo.renameCustomPreset("friendly", "Ganti Bawaan"))
        assertFalse(repo.renameCustomPreset(created2.id, "PROMO WEEKEND"))
        assertFalse(repo.renameCustomPreset(created2.id, "   "))
        assertTrue(repo.renameCustomPreset(created2.id, "Info Garansi"))
        assertEquals("Info Garansi", repo.settings.value.promptPresets.first { it.id == created2.id }.title)

        // Built-in cannot be deleted
        assertFalse(repo.deleteCustomPreset("friendly"))
        assertFalse(repo.resetPresetToDefault(created2.id))

        // Deleting active custom preset switches back to Asisten Ramah
        repo.savePresetPrompt("friendly", "Ramah custom saya")
        repo.savePresetPrompt(created2.id, "Garansi diperbarui")
        assertEquals(created2.id, repo.settings.value.activePresetId)

        assertTrue(repo.deleteCustomPreset(created2.id))
        assertEquals("friendly", repo.settings.value.activePresetId)
        assertEquals("Ramah custom saya", repo.settings.value.systemPrompt)
        assertTrue(repo.settings.value.promptPresets.none { it.id == created2.id })
    }

    @Test
    fun duplicatePreset_worksForBuiltInAndCustomWithUniqueNames() {
        val repo = newRepo()
        repo.savePresetPrompt("busy", "Rapat panjang sampai jam 5.")

        val copy1 = repo.duplicatePreset("busy")
        assertNotNull(copy1)
        assertTrue(copy1!!.isCustom)
        assertEquals("Sedang Rapat (Salinan)", copy1.title)
        assertEquals("Rapat panjang sampai jam 5.", copy1.prompt)

        val copy2 = repo.duplicatePreset("busy")
        assertNotNull(copy2)
        assertEquals("Sedang Rapat (Salinan 2)", copy2!!.title)
    }

    @Test
    fun selectionById_distinguishesPresetsEvenWithIdenticalText() {
        val repo = newRepo()
        val sameText = "Teks instruksi identik."
        repo.savePresetPrompt("friendly", sameText)
        repo.savePresetPrompt("formal", sameText)

        val settings = repo.settings.value
        assertEquals("formal", settings.activePresetId)
        assertEquals(sameText, settings.promptPresets.first { it.id == "friendly" }.prompt)
        assertEquals(sameText, settings.promptPresets.first { it.id == "formal" }.prompt)
    }
}

package com.example

import com.example.ui.screens.RoomAiActionMode
import com.example.ui.screens.resolveRoomAiActionMode
import org.junit.Assert.assertEquals
import org.junit.Test

class RoomAiActionButtonTest {

    @Test
    fun emptyOrWhitespaceDraft_alwaysUsesSuggestMode() {
        assertEquals(
            RoomAiActionMode.SUGGEST,
            resolveRoomAiActionMode(draftText = "", isDraftAdminEdited = false, hasAiDraftOrigin = false)
        )
        assertEquals(
            RoomAiActionMode.SUGGEST,
            resolveRoomAiActionMode(draftText = "   \n\t ", isDraftAdminEdited = false, hasAiDraftOrigin = true)
        )
        assertEquals(
            RoomAiActionMode.SUGGEST,
            resolveRoomAiActionMode(draftText = "  ", isDraftAdminEdited = true, hasAiDraftOrigin = true)
        )
    }

    @Test
    fun uneditedAiDraftIncludingAutoDraft_usesRegenerateMode() {
        assertEquals(
            RoomAiActionMode.REGENERATE,
            resolveRoomAiActionMode(
                draftText = "Halo kak, kami cek dulu ya.",
                isDraftAdminEdited = false,
                hasAiDraftOrigin = true
            )
        )
    }

    @Test
    fun typedOrAdminEditedDraft_usesPolishMode() {
        assertEquals(
            RoomAiActionMode.POLISH,
            resolveRoomAiActionMode(
                draftText = "ready lcd bsk",
                isDraftAdminEdited = true,
                hasAiDraftOrigin = false
            )
        )
        assertEquals(
            RoomAiActionMode.POLISH,
            resolveRoomAiActionMode(
                draftText = "Halo kak, lcd ready besok ya",
                isDraftAdminEdited = true,
                hasAiDraftOrigin = true
            )
        )
        assertEquals(
            RoomAiActionMode.POLISH,
            resolveRoomAiActionMode(
                draftText = "pesan tersimpan tanpa metadata ai",
                isDraftAdminEdited = false,
                hasAiDraftOrigin = false
            )
        )
    }
}

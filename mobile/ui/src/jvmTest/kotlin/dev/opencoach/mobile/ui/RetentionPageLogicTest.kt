package dev.opencoach.mobile.ui

import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.Retention
import dev.opencoach.mobile.api.RetentionPreview
import dev.opencoach.mobile.state.RetentionNote
import dev.opencoach.mobile.state.RetentionPending
import dev.opencoach.mobile.text.AccountError
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.RetentionGroup
import dev.opencoach.mobile.ui.screens.settings.confirmLabelColor
import dev.opencoach.mobile.ui.screens.settings.isAsked
import dev.opencoach.mobile.ui.screens.settings.noteWearsRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The pure decisions of the retention page and of the confirmation card's controls (design review app-46b). */
class RetentionPageLogicTest {
    private val card = RetentionPending.Card(RetentionGroup.HISTORY, 12, RetentionPreview(), Retention(24, 3))

    @Test
    fun `only the row a card is open for is asked`() {
        assertTrue(isAsked(card, RetentionGroup.HISTORY, 12))
        assertFalse(isAsked(card, RetentionGroup.HISTORY, 24))
        assertFalse(isAsked(card, RetentionGroup.CHATS, 12))
        assertFalse(isAsked(RetentionPending.None, RetentionGroup.HISTORY, 12))
        assertFalse(isAsked(RetentionPending.Preview(RetentionGroup.HISTORY, 12), RetentionGroup.HISTORY, 12))
    }

    @Test
    fun `a saved line has no rule and an error line has one`() {
        assertFalse(noteWearsRule(RetentionNote(RetentionGroup.HISTORY, RetentionNote.Saved.AFTER_CONFIRM, null)))
        assertTrue(noteWearsRule(RetentionNote(RetentionGroup.HISTORY, null, AccountError(AccountProblem.WRONG_PASSWORD))))
    }

    @Test
    fun `the confirmation controls look off while they are off`() {
        assertEquals("ink", confirmLabelColor(true, "ink", "ink3"))
        assertEquals("ink3", confirmLabelColor(false, "ink", "ink3"))
        assertEquals("edge", confirmLabelColor(true, "edge", "hair"))
        assertEquals("hair", confirmLabelColor(false, "edge", "hair"))
    }
}

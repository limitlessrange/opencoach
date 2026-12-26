package dev.opencoach.mobile

import dev.opencoach.mobile.api.ChatsPreview
import dev.opencoach.mobile.api.HistoryPreview
import dev.opencoach.mobile.api.Retention
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.RetentionConfirm
import dev.opencoach.mobile.text.RetentionGroup
import dev.opencoach.mobile.text.RetentionTap
import dev.opencoach.mobile.text.RetentionText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0049 section 2 (#46): the pure decisions and sentences, on the fixture `retention.json`. */
class RetentionTextTest {
    private val fixture = Json.parseToJsonElement(Fixtures.retention).jsonObject
    private fun num(o: kotlinx.serialization.json.JsonObject, k: String): Int? = (o[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.int

    @Test
    fun `a shorter period is one that needs a confirmation in every row of the fixture`() {
        fixture.getValue("needsConfirmation").jsonArray.forEach { row ->
            val r = row.jsonObject
            val stored = r.getValue("stored").jsonObject
            val put = r.getValue("put").jsonObject
            val shorter = RetentionText.isShorter(num(stored, "history"), num(put, "history")) || RetentionText.isShorter(num(stored, "chats"), num(put, "chats"))
            assertEquals(r.getValue("needed").jsonPrimitive.boolean, shorter, "row $r")
        }
    }

    @Test
    fun `the choices stand longest first with Alles bewaren on top`() {
        assertEquals(listOf(null, 60, 24, 12), RetentionText.choices(RetentionGroup.HISTORY))
        assertEquals(listOf(null, 12, 3), RetentionText.choices(RetentionGroup.CHATS))
    }

    @Test
    fun `a tap is nothing for the same choice and a question only for a shorter one`() {
        val stored = Retention(24, 3)
        assertEquals(RetentionTap.NOTHING, RetentionText.tap(stored, RetentionGroup.HISTORY, 24))
        assertEquals(RetentionTap.ASK_FIRST, RetentionText.tap(stored, RetentionGroup.HISTORY, 12))
        assertEquals(RetentionTap.SAVE_NOW, RetentionText.tap(stored, RetentionGroup.HISTORY, 60))
        assertEquals(RetentionTap.SAVE_NOW, RetentionText.tap(stored, RetentionGroup.HISTORY, null))
        assertEquals(RetentionTap.ASK_FIRST, RetentionText.tap(Retention(null, null), RetentionGroup.CHATS, 12))
        assertEquals(RetentionTap.NOTHING, RetentionText.tap(Retention(null, null), RetentionGroup.CHATS, null))
    }

    @Test
    fun `the verb is sent for the card's own group only while that group is as it was`() {
        val base = Retention(24, 3)
        val sent = RetentionText.confirm(base, Retention(24, null), RetentionGroup.HISTORY, 12)
        assertIs<RetentionConfirm.Send>(sent)
        assertEquals(RetentionGroup.HISTORY, sent.group)
        assertEquals(12, sent.value)
        assertEquals(RetentionConfirm.Again, RetentionText.confirm(base, Retention(60, 3), RetentionGroup.HISTORY, 12))
    }

    @Test
    fun `the row value is none while loading Alles bewaren for both off and Aangepast otherwise`() {
        assertNull(RetentionText.rowValue(null, Lang.NL))
        assertEquals("Alles bewaren", RetentionText.rowValue(Retention(null, null), Lang.NL))
        assertEquals("Aangepast", RetentionText.rowValue(Retention(24, null), Lang.NL))
        assertEquals("Aangepast", RetentionText.rowValue(Retention(null, 3), Lang.NL))
        assertEquals("Keep everything", RetentionText.rowValue(Retention(null, null), Lang.EN))
        assertEquals("Changed", RetentionText.rowValue(Retention(12, 3), Lang.EN))
    }

    @Test
    fun `a choice reads its own words`() {
        assertEquals("Alles bewaren", RetentionText.choiceLabel(null, Lang.NL))
        assertEquals("1 jaar", RetentionText.choiceLabel(12, Lang.NL))
        assertEquals("5 jaar", RetentionText.choiceLabel(60, Lang.NL))
        assertEquals("3 maanden", RetentionText.choiceLabel(3, Lang.NL))
        assertEquals("2 years", RetentionText.choiceLabel(24, Lang.EN))
    }

    private fun history(key: String): HistoryPreview {
        val h = fixture.getValue(key).jsonObject.getValue("history").jsonObject
        return HistoryPreview(h.getValue("keepFrom").jsonPrimitive.content, num(h, "days") ?: 0, num(h, "workouts") ?: 0)
    }

    @Test
    fun `the history card names the date the days and the workouts in both languages`() {
        val p = history("preview")
        assertEquals(
            "Alles van vóór 22 december 2025 wordt komende nacht verwijderd: nu 412 dagen en 130 trainingen. Daarna schuift die datum elke dag op. Records en vergelijkingen gaan dan alleen over wat er nog is.",
            RetentionText.historyConsequence(p, Lang.NL),
        )
        assertEquals(
            "Everything from before 22 December 2025 is deleted tonight: now 412 days and 130 workouts. After that the date moves on every day. Records and comparisons then only cover what is left.",
            RetentionText.historyConsequence(p, Lang.EN),
        )
    }

    @Test
    fun `with one day and one workout the singular words stand`() {
        val p = history("previewHistoryOnly")
        assertTrue("nu 1 dag en 1 training." in RetentionText.historyConsequence(p, Lang.NL), RetentionText.historyConsequence(p, Lang.NL))
        assertTrue("now 1 day and 1 workout." in RetentionText.historyConsequence(p, Lang.EN))
    }

    @Test
    fun `when every number is 0 the none sentence stands`() {
        val p = history("previewNothing")
        assertEquals("Er is nu niets van vóór 22 december 2021. Vanaf nu wordt elke nacht verwijderd wat ouder is.", RetentionText.historyConsequence(p, Lang.NL))
        assertEquals("There is nothing from before 22 December 2021 now. From now on, whatever is older is deleted every night.", RetentionText.historyConsequence(p, Lang.EN))
    }

    @Test
    fun `the chats card names the messages with their word`() {
        val c = fixture.getValue("preview").jsonObject.getValue("chats").jsonObject
        val p = ChatsPreview(c.getValue("keepFrom").jsonPrimitive.content, num(c, "messages") ?: 0)
        assertEquals("Berichten van vóór 22 september 2026 worden komende nacht verwijderd: nu 210 berichten. Daarna schuift die datum elke dag op.", RetentionText.chatsConsequence(p, Lang.NL))
        assertEquals("Messages from before 22 September 2026 are deleted tonight: now 210 messages. After that the date moves on every day.", RetentionText.chatsConsequence(p, Lang.EN))
        assertTrue("nu 1 bericht." in RetentionText.chatsConsequence(p.copy(messages = 1), Lang.NL))
        assertTrue("now 1 message." in RetentionText.chatsConsequence(p.copy(messages = 1), Lang.EN))
        assertEquals("Er zijn nu geen berichten van vóór 22 september 2026. Vanaf nu wordt elke nacht verwijderd wat ouder is.", RetentionText.chatsConsequence(p.copy(messages = 0), Lang.NL))
    }
}

package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.text.withoutTick
import kotlin.test.Test
import kotlin.test.assertEquals

class TickTest {
    private val tick = Char(0x2713)
    private val nb = Char(0xA0)

    @Test
    fun `a leading mark goes with its space plain or no-break`() {
        assertEquals("gedaan", withoutTick("$tick gedaan"))
        assertEquals("gewogen", withoutTick("$tick${nb}gewogen"))
    }

    @Test
    fun `a mark in the middle of a line goes and the words stay`() {
        assertEquals("Zwaar · 90 min · gedaan", withoutTick("Zwaar · 90 min · $tick gedaan"))
    }

    @Test
    fun `a text without a mark is the same text`() {
        assertEquals("Ja, het is gedaan", withoutTick("Ja, het is gedaan"))
    }

    @Test
    fun `a lone mark leaves nothing and several marks all go`() {
        assertEquals("", withoutTick("$tick"))
        assertEquals("a b", withoutTick("$tick a $tick b"))
    }

    @Test
    fun `the spoken line of a done workout has the word and no mark`() {
        val lang = Lang.NL
        val line = PlanText.statusInline(ItemStatus.DONE, lang).orEmpty()
        assertEquals("gedaan", withoutTick(line))
    }
}

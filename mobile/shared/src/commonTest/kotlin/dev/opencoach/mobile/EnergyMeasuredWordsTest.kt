package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0034 section 21.10: the words of "Je horloge en wat jij invulde" (`energy.measured.*`, 32 rows per language) name no cause and no medical word. The same gate
 * as [EnergyQuestionWordsTest] and the web's `measured.test.tsx`.
 */
class EnergyMeasuredWordsTest {
    private val cause = Regex("\\b(omdat|doordat|door|zorgt|veroorzaakt|because|due to|causes)\\b", RegexOption.IGNORE_CASE)

    private fun keys(lang: Lang) = lang.energy.keys.filter { it.startsWith("energy.measured.") }

    @Test
    fun `no word of the part names a cause in either language and there are 32 rows each`() {
        for (lang in listOf(Lang.NL, Lang.EN)) {
            val keys = keys(lang)
            assertEquals(32, keys.size, "${lang.name}: the gate reads ${keys.size} rows")
            for (k in keys) assertTrue(!cause.containsMatchIn(lang.energy[k]), "${lang.name} $k: ${lang.energy[k]}")
        }
    }

    @Test
    fun `both languages have the same keys`() {
        assertEquals(keys(Lang.NL).toSet(), keys(Lang.EN).toSet())
    }

    @Test
    fun `the gate catches a cause word`() {
        for (w in listOf("Je sliep slecht omdat je stress had.", "Door je horloge.", "It was due to stress.", "Sleep causes this.", "because")) assertTrue(cause.containsMatchIn(w), w)
    }
}

package dev.opencoach.mobile

import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0034 section 20.10 and EB7: no word of a question names a cause or a medical word. The same gate as the web's `insights.test.tsx` ("no word of a
 * question (#339) names a cause"): `energy.question.*`, `energy.questions.*`, `energy.chart.alt.questions` and `energy.explain.4`, both languages.
 */
class EnergyQuestionWordsTest {
    private val cause = Regex("\\b(omdat|doordat|door|zorgt|veroorzaakt|because|due to|causes)\\b", RegexOption.IGNORE_CASE)

    private fun keys(lang: Lang) = lang.energy.keys.filter { it.startsWith("energy.question.") || it.startsWith("energy.questions.") || it == "energy.chart.alt.questions" || it == "energy.explain.4" }

    @Test
    fun `no word of a question names a cause in either language`() {
        for (lang in listOf(Lang.NL, Lang.EN)) {
            val keys = keys(lang)
            assertTrue(keys.size > 14, "${lang.name}: the gate reads ${keys.size} rows")
            for (k in keys) assertTrue(!cause.containsMatchIn(lang.energy[k]), "${lang.name} $k: ${lang.energy[k]}")
        }
    }

    @Test
    fun `the gate catches a cause word`() {
        for (w in listOf("Je energie zakte omdat je liep.", "Door het eten.", "It was due to stress.", "This causes a drop.", "because")) assertTrue(cause.containsMatchIn(w), w)
        // the words the questions use are not caught for their look alike (energie, "doorgaan" is another word)
        assertTrue(!cause.containsMatchIn("Je horloge zag dit als stress."))
    }
}

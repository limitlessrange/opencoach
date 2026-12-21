package dev.opencoach.mobile

import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.ExerciseRole
import dev.opencoach.mobile.api.SuggestionMode
import dev.opencoach.mobile.i18n.body
import dev.opencoach.mobile.i18n.v3
import dev.opencoach.mobile.api.FactorKey
import dev.opencoach.mobile.api.InsightGroupKey
import dev.opencoach.mobile.api.InsightKind
import dev.opencoach.mobile.api.JournalItem
import dev.opencoach.mobile.api.MissingReason
import dev.opencoach.mobile.api.ReadinessBand
import dev.opencoach.mobile.api.SettingsSource
import dev.opencoach.mobile.api.StrengthTrend
import dev.opencoach.mobile.api.TrendDirection
import dev.opencoach.mobile.api.TrendMetric
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.strength
import dev.opencoach.mobile.text.StrengthText
import kotlin.enums.EnumEntries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The maps are not checked by the compiler: every known code has words in both languages. */
class DictTest {
    private fun <E : Enum<E>> known(entries: EnumEntries<E>, vararg skip: String) = entries.filter { it.name != "UNKNOWN" && it.name !in skip }.toSet()

    @Test
    fun `every known code has words in Dutch and English`() {
        Lang.entries.forEach { lang ->
            val d = lang.dict
            assertEquals(known(CallLevel.entries), d.day.call.line.levels.keys, "$lang call lines")
            assertEquals(known(CallLevel.entries), d.day.call.short.keys, "$lang call short")
            assertEquals(known(ReadinessBand.entries), d.day.band.keys, "$lang bands")
            assertEquals(known(ReadinessBand.entries), d.day.call.bandWord.keys, "$lang band words")
            assertEquals(known(FactorKey.entries), d.day.factorLabel.keys, "$lang factor labels")
            assertEquals(known(FactorKey.entries), d.day.rangeName.keys, "$lang range names")
            assertEquals(known(MissingReason.entries), d.day.missing.keys, "$lang missing")
            assertEquals(known(TrendMetric.entries), d.day.trends.label.keys, "$lang trend labels")
            assertEquals(known(TrendDirection.entries), d.day.trends.direction.keys, "$lang trend directions")
            assertEquals(known(EffectMetric.entries), d.insights.metrics.keys, "$lang effect metrics")
            assertEquals(known(InsightKind.entries), d.insights.kindHeadings.keys, "$lang kinds")
            assertEquals(known(InsightGroupKey.entries, "WITH", "WITHOUT"), d.insights.groups.keys, "$lang groups")
            assertEquals(known(JournalItem.entries), d.journal.items.keys, "$lang journal items")
            assertEquals(known(JournalItem.entries), d.insights.journal.sameDayPhrase.keys, "$lang same-day phrases")
            assertEquals(known(BodyKind.entries), d.home.kind.keys, "$lang kinds")
            assertEquals(known(BodySeverity.entries), d.home.severity.keys, "$lang severities")
            assertEquals(known(BodyAnswer.entries), d.home.answer.keys, "$lang answers")
        }
    }

    @Test
    fun `the four answers of a sore spot read Beter Zelfde Slechter Weg in Dutch`() {
        val a = Lang.NL.dict.home.answer
        assertEquals(listOf("Beter", "Zelfde", "Slechter", "Weg"), listOf(a[BodyAnswer.BETTER], a[BodyAnswer.SAME], a[BodyAnswer.WORSE], a[BodyAnswer.GONE]))
        assertEquals(listOf("Beter", "Zelfde", "Slechter", "Weg"), Lang.NL.v3.answerWords, "the spot page's own words are the same four")
    }

    @Test
    fun `both languages name the same 37 muscles of the body-part catalogue`() {
        assertEquals(37, Lang.NL.dict.home.parts.muscles.size)
        assertEquals(Lang.NL.dict.home.parts.muscles.keys, Lang.EN.dict.home.parts.muscles.keys)
        assertTrue(Lang.EN.dict.home.parts.muscles.values.all { it.name.isNotBlank() })
    }

    @Test
    fun `Kracht has words for every code in both languages and a label for every exercise it names`() {
        Lang.entries.forEach { lang ->
            val t = lang.strength
            assertEquals(known(StrengthTrend.entries), t.trend.keys, "$lang strength trends")
            assertEquals(known(SettingsSource.entries), t.source.keys, "$lang settings sources")
            assertEquals(Lang.NL.strength.categories.keys, t.categories.keys, "$lang categories")
            assertEquals(Lang.NL.strength.names.keys, t.names.keys, "$lang names")
            assertEquals(Lang.NL.strength.ranges.size, t.ranges.size)
            assertEquals(t.ranges.size, t.rangeNames.size)
            listOf(
                "BENCH_PRESS", "SHOULDER_PRESS", "ROW", "PULL_UP", "DEADLIFT", "SQUAT", "LUNGE", "CURL", "TRICEPS_EXTENSION",
                "LATERAL_RAISE", "CALF_RAISE", "HIP_RAISE", "PLANK", "CRUNCH",
            ).forEach { assertTrue(it in t.categories, "$lang has no label for $it") }
            listOf("BENCH_PRESS.DUMBBELL_BENCH_PRESS", "ROW.DUMBBELL_ROW", "SQUAT.GOBLET_SQUAT", "PLANK").forEach { key ->
                val label = StrengthText.label(key, lang)
                assertTrue(label.isNotBlank() && !label.contains('_') && label.first().isUpperCase(), "$lang label of $key: '$label'")
            }
        }
    }

    @Test
    fun `the pain-aware coach has words for every code in both languages`() {
        val library = listOf(
            "abdominals", "abductors", "adductors", "biceps", "calves", "chest", "forearms", "glutes", "hamstrings", "lats",
            "lower back", "middle back", "neck", "quadriceps", "shoulders", "traps", "triceps",
        )
        Lang.entries.forEach { lang ->
            val t = lang.body
            assertEquals(known(SuggestionMode.entries), t.modeLine.keys, "$lang mode lines")
            assertEquals(known(SuggestionMode.entries), t.modeWord.keys, "$lang mode words")
            assertEquals(known(ExerciseRole.entries), t.roleWord.keys, "$lang role words")
            assertEquals(Lang.NL.body.equipment.keys, t.equipment.keys, "$lang equipment")
            assertEquals(library.toSet(), t.muscles.keys, "$lang muscles")
            assertTrue(t.modeLine.values.all { it.isNotBlank() } && t.roleWord.values.all { it.isNotBlank() }, "$lang blank word")
            // Calm copy: no diagnosis or alarm words (ADR 0016 P1, glossary "Oefeningen").
            val all = (t.modeLine.values + t.modeWord.values + t.roleWord.values + listOf(t.physioLine, t.sensitive("X"), t.heldLine("A", "1 kg"), t.holdChange("1 kg", null)))
                .joinToString(" ").lowercase()
            listOf("blessure", "letsel", "diagnos", "injur", "pijnlijk", "geblesseerd", "behandeling", "treatment").forEach {
                assertTrue(it !in all, "$lang copy has '$it'")
            }
        }
        assertEquals("Rek en beweeg dit gebied", Lang.NL.body.modeLine[SuggestionMode.STRETCH])
        assertEquals("Rustig bewegen, niets forceren", Lang.NL.body.modeLine[SuggestionMode.GENTLE])
        assertEquals("Laat dit rusten", Lang.NL.body.modeLine[SuggestionMode.REST])
        assertEquals("Laat het nakijken als het blijft", Lang.NL.body.physioLine)
        assertEquals(listOf("Rekken", "Losmaken", "Kracht"), listOf(ExerciseRole.STRETCH, ExerciseRole.MOBILITY, ExerciseRole.STRENGTH).map { Lang.NL.body.roleWord.getValue(it) })
        assertEquals("Blijf op 30 kg: onderrug is gevoelig", Lang.NL.body.holdChange("30 kg", Lang.NL.body.sensitive("onderrug")))
    }

    @Test
    fun `an exercise the tables do not know is humanised and not shown as a code`() {
        assertEquals("Dumbbell bench press", StrengthText.humanise("DUMBBELL_BENCH_PRESS"))
        assertEquals("Cable fly", StrengthText.label("CHEST_FLY.CABLE_FLY", Lang.NL))
        assertEquals("Hyperextension", StrengthText.label("HYPEREXTENSION", Lang.EN))
        assertEquals("Hammer curl", StrengthText.label("CURL", "HAMMER_CURL", Lang.NL))
        // Exercise names stay English in NL too (glossary-nl.md "Kracht"): never half translated.
        assertEquals("Bench press", StrengthText.label("BENCH_PRESS", Lang.NL))
        assertEquals(Lang.EN.strength.names, Lang.NL.strength.names)
    }
}

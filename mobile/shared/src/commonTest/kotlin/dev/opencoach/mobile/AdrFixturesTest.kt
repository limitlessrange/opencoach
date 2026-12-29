package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.AdviceKind
import dev.opencoach.mobile.api.AdviceState
import dev.opencoach.mobile.api.AdviceReason
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.BodySuggestions
import dev.opencoach.mobile.api.ExerciseDetail
import dev.opencoach.mobile.api.ExerciseRole
import dev.opencoach.mobile.api.Healing
import dev.opencoach.mobile.api.PartSuggestions
import dev.opencoach.mobile.api.SuggestionMode
import dev.opencoach.mobile.api.SettingsSource
import dev.opencoach.mobile.api.StrengthExerciseDetail
import dev.opencoach.mobile.api.StrengthOverview
import dev.opencoach.mobile.api.StrengthTrend
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.CijfersText
import dev.opencoach.mobile.text.HealingText
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.VerloopText
import dev.opencoach.mobile.text.plain
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The backend's ADR 0014 contract fixtures (docs/adr/0014-fixtures, generated from the stub backend, synthetic):
 * every field is mirrored (a strict decode with unknown keys forbidden passes), no code decodes to UNKNOWN, and every
 * scenario yields Today, Verloop and Cijfers text in NL and EN without raw codes.
 */
class AdrFixturesTest {
    private val strict = Json { ignoreUnknownKeys = false }

    private val scenarios = mapOf(
        "t1-good-day" to Fixtures.adrT1GoodDay, "t2-night-pending" to Fixtures.adrT2NightPending, "t3-new" to Fixtures.adrT3New,
        "t4-morning-healing" to Fixtures.adrT4MorningHealing, "t5-evening" to Fixtures.adrT5Evening, "t5-evening-busy" to Fixtures.adrT5EveningBusy,
        "t6-after-session" to Fixtures.adrT6AfterSession, "t7-no-training" to Fixtures.adrT7NoTraining,
        "t8-feel-higher" to Fixtures.adrT8FeelHigher, "t8-feel-lower" to Fixtures.adrT8FeelLower,
    )

    private fun codes(s: Status): List<Pair<String, String?>> = buildList {
        add("phase" to s.phase.name)
        add("night" to s.night.status.name)
        add("lead" to s.verdict.lead.domain.name)
        s.verdict.call.level?.let { add("level" to it.name) }
        s.verdict.baseLevel?.let { add("baseLevel" to it.name) }
        s.verdict.disagreement?.let { add("disagreement" to it.name) }
        s.performing.state?.let { add("performing" to it.name) }
        s.recovery.state?.let { add("recovery" to it.name) }
        s.sleepStress.state?.let { add("sleep" to it.name) }
        listOf(s.performing.availability, s.recovery.availability, s.sleepStress.availability).forEach { add("availability" to it.status.name) }
        s.recovery.spots.forEach { add("healing" to it.healingState.name); add("kind" to it.kind.name); add("severity" to it.severity.name) }
        s.recovery.metrics.forEach { add("metric" to it.metric.name) }
        s.verdict.fits.ok.forEach { add("intensity" to it.intensity.name) }
        s.verdict.fits.avoid.forEach { add("because" to it.because.name) }
        s.thenVsNow.forEach { add("slope" to it.metric.name); it.direction?.let { d -> add("direction" to d.name) } }
        s.weeks.forEach { w -> w.performingState?.let { add("weekState" to it.name) } }
        s.performing.todaySessions.forEach { add("sessionIntensity" to it.intensity.name) }
        s.sleepStress.stress?.let { st -> st.level?.let { add("stressLevel" to it.name) }; st.usual?.let { add("stressUsual" to it.name) } }
    }

    @Test
    fun `every backend fixture decodes strictly and carries no unknown code`() {
        scenarios.forEach { (name, json) ->
            val s = strict.decodeFromString<Status>(json)
            val unknown = codes(s).filter { it.second == "UNKNOWN" }
            assertTrue(unknown.isEmpty(), "$name has codes the client does not know: $unknown")
        }
        strict.decodeFromString<Healing>(Fixtures.adrHealingGastrocnemiusRight)
        strict.decodeFromString<Healing>(Fixtures.adrHealingNoEpisode)
    }

    @Test
    fun `every scenario reads as Today Verloop and Cijfers text in both languages`() {
        scenarios.forEach { (name, json) ->
            val s = ApiJson.decodeFromString<Status>(json)
            Lang.entries.forEach { lang ->
                val t = StatusText.today(s, lang)
                val all = listOfNotNull(t.verdict.sentence1, t.verdict.sentence2, t.verdict.because?.plain(), t.verdict.spoken, t.strip.title, t.strip.questions.plain(), t.doorPreview) +
                    t.answers.flatMap { listOf(it.word, it.line.plain()) } + t.healing.lines.mapNotNull { it.word } + t.verdict.fits.map { it.text.plain() } +
                    VerloopText.model(s, null, lang).let { v -> listOf(v.ledeHead + v.ledeTail, v.slopeTakeaway) + v.weeks.mapNotNull { it.performing } } +
                    listOfNotNull(CijfersText.receipt(s, lang)?.cap)
                all.forEach { text ->
                    assertFalse(Regex("[A-Z]{2,}_[A-Z_]+|\\bnull\\b|UNKNOWN").containsMatchIn(text), "$name/$lang shows a raw code: '$text'")
                }
                t.answers.forEach { assertTrue(it.word.isNotBlank(), "$name/$lang: ${it.domain} has no word") }
                assertTrue(t.verdict.sentence2.isNotBlank(), "$name/$lang: no verb")
            }
        }
        val h = ApiJson.decodeFromString<Healing>(Fixtures.adrHealingGastrocnemiusRight)
        val m = HealingText.model(h, "2026-11-22", Lang.NL)
        assertTrue(m.reports.isNotEmpty())
        assertEquals(null, HealingText.asked(ApiJson.decodeFromString<Healing>(Fixtures.adrHealingNoEpisode), "2026-11-22", null, dev.opencoach.mobile.state.SaverView.EMPTY))
    }

    @Test
    fun `the stub scenarios land on the codes ADR 0014 section 7 names`() {
        fun t(json: String) = StatusText.today(ApiJson.decodeFromString<Status>(json), Lang.NL)
        fun words(json: String) = t(json).answers.map { it.word }
        assertEquals("Goed om te gaan", t(Fixtures.adrT1GoodDay).verdict.stair.word)
        assertEquals(listOf("Je houdt vast", "Hersteld", "Goed geslapen"), words(Fixtures.adrT1GoodDay))
        assertEquals("Je slaap is nog niet binnen.", t(Fixtures.adrT2NightPending).verdict.sentence1)
        assertEquals(listOf("Je bouwt op", "Komt met je slaap", "Komt met je slaap"), words(Fixtures.adrT2NightPending))
        // T3 (S8a widened): the HRV reason can't lead while recovery is learning, so the short sleep leads.
        assertEquals("Je sliep kort.", t(Fixtures.adrT3New).verdict.sentence1)
        assertEquals(listOf("4 van 14 dagen"), t(Fixtures.adrT3New).verdict.learningRows.map { it.text }.filter { it.contains("14") })
        assertEquals(listOf("5 van 28 dagen"), t(Fixtures.adrT3New).verdict.learningRows.map { it.text }.filter { it.contains("28") })
        assertEquals("Je herstel loopt achter.", t(Fixtures.adrT4MorningHealing).verdict.sentence1)
        // Three open spots in served order (lastEntryDate desc): two lines, the third behind "en 1 andere".
        assertEquals(listOf("Nieuw", "Nieuw"), t(Fixtures.adrT4MorningHealing).healing.lines.map { it.word })
        assertTrue(t(Fixtures.adrT4MorningHealing).healing.more!!.startsWith("en 1 andere: "))
        assertEquals("Ga rond 22:30 slapen.", t(Fixtures.adrT5Evening).verdict.sentence2)
        assertEquals("Druk geweest", words(Fixtures.adrT5EveningBusy)[2])
        assertEquals("Je bewoog licht, zoals gevraagd. Rust nu verder.", t(Fixtures.adrT6AfterSession).verdict.sentence2)
        assertEquals("Nog geen trainingen", words(Fixtures.adrT7NoTraining)[0])
        assertTrue(t(Fixtures.adrT8FeelHigher).verdict.note!!.plain().startsWith("Jij voelt je"))
        assertEquals("Je voelt je leeg.", t(Fixtures.adrT8FeelLower).verdict.sentence1)
    }

    @Test
    fun `the ADR 0015 strength fixtures decode strictly and carry no unknown code`() {
        val overview = strict.decodeFromString<StrengthOverview>(Fixtures.adrStrengthOverview)
        assertEquals(listOf(AdviceKind.UPDATE_WORKOUT, AdviceKind.ADD_WEIGHT), overview.advice.map { it.kind })
        assertTrue(overview.advice.all { it.reason == AdviceReason.TARGET_REACHED })
        assertEquals(listOf(18.0 to 20.0, 16.0 to 18.0), overview.advice.map { it.fromKg to it.toKg })
        assertEquals(24801123073L, overview.advice.first().activityId)
        assertEquals(listOf(12, 12, 13), overview.advice.last().evidence.repsPerSet)
        assertEquals(null, overview.advice.last().workoutName)
        assertEquals(listOf(StrengthTrend.UP, StrengthTrend.FLAT, StrengthTrend.NOT_ENOUGH, StrengthTrend.NOT_ENOUGH, StrengthTrend.NOT_ENOUGH), overview.exercises.map { it.trend })
        val plank = overview.exercises.first { it.exerciseKey == "PLANK" }
        assertEquals(listOf(null, null, null, null), listOf(plank.exerciseName, plank.topKg, plank.plannedKg, plank.nextKg))
        assertEquals(listOf(true, false, true, false, false), overview.exercises.map { it.openAdvice })
        // Amendment 2026-12-26: the decided suggestion carries the shape of an open one.
        assertEquals(listOf(AdviceState.DISMISSED to AdviceKind.ADD_WEIGHT), overview.decided.map { it.decision to it.advice.kind })

        val empty = strict.decodeFromString<StrengthOverview>(Fixtures.adrStrengthEmpty)
        assertTrue(empty.advice.isEmpty() && empty.exercises.isEmpty() && empty.decided.isEmpty())

        val detail = strict.decodeFromString<StrengthExerciseDetail>(Fixtures.adrStrengthExercise)
        assertEquals(SettingsSource.WORKOUT, detail.settings.source)
        assertEquals(listOf(8, 12, 3, 2.0), listOf(detail.settings.repLow, detail.settings.repHigh, detail.settings.sets, detail.settings.stepKg))
        assertTrue(detail.sessions.size >= 3)
        assertEquals(detail.sessions.map { it.date }, detail.sessions.map { it.date }.sorted())
        // ADR 0016 amendment: every advice carries `part`, null unless it is a HOLD.
        assertTrue(overview.advice.all { it.part == null })
    }

    @Test
    fun `the ADR 0016 body fixtures decode strictly and carry no unknown code`() {
        val s = strict.decodeFromString<BodySuggestions>(Fixtures.adrBodySuggestions)
        assertEquals(
            listOf("lower-back", "hamstring-inner-right", "middle-trapezius-left", "knee-left", "gastrocnemius-right"),
            s.spots.map { it.part },
        )
        assertEquals(
            listOf(SuggestionMode.STRETCH, SuggestionMode.STRETCH, SuggestionMode.STRETCH, SuggestionMode.GENTLE, SuggestionMode.REST),
            s.spots.map { it.mode },
        )
        assertEquals(listOf(false, false, true, false, false), s.spots.map { it.recurring })
        assertEquals(listOf(false, false, false, true, true), s.spots.map { it.physio })
        assertEquals(listOf(3, 1, 5, 2, 0), s.spots.map { it.exercises.size })
        assertTrue(s.spots.flatMap { it.exercises }.none { it.role == ExerciseRole.UNKNOWN })
        assertTrue(s.spots.none { it.kind == BodyKind.UNKNOWN || it.severity == BodySeverity.UNKNOWN })
        assertEquals(listOf(true), s.spots.first().exercises.map { it.doneToday }.filter { it })
        assertEquals("WARM_UP.STRETCH_HAMSTRING", s.spots[1].exercises.single().garmin)
        assertEquals(30.0, s.held.single().stayKg)
        assertEquals("knee-left", s.held.single().part)
        assertEquals(BodyKind.PAIN, s.held.single().kind)

        val empty = strict.decodeFromString<BodySuggestions>(Fixtures.adrBodySuggestionsEmpty)
        assertTrue(empty.spots.isEmpty() && empty.held.isEmpty())

        val part = strict.decodeFromString<PartSuggestions>(Fixtures.adrBodySuggestionsPart)
        assertTrue(part.open)
        assertEquals("lower-back", part.spot?.part)
        assertTrue(part.held.isEmpty())
        val closed = strict.decodeFromString<PartSuggestions>(Fixtures.adrBodySuggestionsPartClosed)
        assertFalse(closed.open)
        assertNull(closed.spot)

        val e = strict.decodeFromString<ExerciseDetail>(Fixtures.adrBodyExercise)
        assertEquals(ExerciseRole.STRETCH, e.role)
        assertEquals(2, e.photos.size)
        assertEquals(2, e.instructions.nl.size)
        assertNull(e.garmin)
        assertNull(e.equipment)

        val hold = strict.decodeFromString<StrengthOverview>(Fixtures.adrBodyStrengthHold)
        assertEquals(listOf(AdviceKind.UPDATE_WORKOUT, AdviceKind.HOLD, AdviceKind.HOLD), hold.advice.map { it.kind })
        assertEquals(AdviceReason.PART_SORE, hold.advice[1].reason)
        assertEquals(listOf(null, "lower-back", "lower-back"), hold.advice.map { it.part })
        assertTrue(hold.advice.none { it.reason == AdviceReason.UNKNOWN })
    }

    @Test
    fun `a code the app does not know decodes to UNKNOWN in the body coach DTOs`() {
        val s = ApiJson.decodeFromString<BodySuggestions>(
            Fixtures.adrBodySuggestions.replace("\"GENTLE\"", "\"SLOW\"").replace("\"MOBILITY\"", "\"BALANCE\""),
        )
        assertEquals(SuggestionMode.UNKNOWN, s.spots[3].mode)
        assertTrue(s.spots.flatMap { it.exercises }.any { it.role == ExerciseRole.UNKNOWN })
        val h = ApiJson.decodeFromString<StrengthOverview>(Fixtures.adrBodyStrengthHold.replace("PART_SORE", "PART_NUMB"))
        assertEquals(AdviceReason.UNKNOWN, h.advice[1].reason)
    }
}

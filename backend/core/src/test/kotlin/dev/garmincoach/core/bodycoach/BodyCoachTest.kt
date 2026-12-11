package dev.garmincoach.core.bodycoach

import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.body.answer
import dev.garmincoach.core.body.rating
import dev.garmincoach.core.status.HealingRules
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0016 section 2, rule by rule, on hand-written libraries. Today = 2026-11-23. */
class BodyCoachTest {
    private val today = LocalDate.of(2026, 11, 23)

    private val hamstringLibrary = libraryOf(
        exercise("stretch_a", ExerciseRole.STRETCH, "hamstrings", rank = 1),
        exercise("stretch_b", ExerciseRole.STRETCH, "hamstrings", rank = 2),
        exercise("stretch_c", ExerciseRole.STRETCH, "hamstrings", rank = 3),
        exercise("mobility_a", ExerciseRole.MOBILITY, "hamstrings", rank = 1),
        exercise("mobility_b", ExerciseRole.MOBILITY, "hamstrings", rank = 2),
        exercise("strength_a", ExerciseRole.STRENGTH, "hamstrings", rank = 1),
        exercise("strength_b", ExerciseRole.STRENGTH, "hamstrings", rank = 2),
        exercise("strength_c", ExerciseRole.STRENGTH, "hamstrings", rank = 3),
    )

    private fun suggest(
        rows: List<BodyLogRow>,
        library: ExerciseLibrary = hamstringLibrary,
        done: Set<Pair<String, String>> = emptySet(),
        keys: Set<String> = emptySet(),
    ): List<SpotSuggestion> =
        BodyCoach(library, TEST_MAPPINGS).suggest(HealingRules.spots(rows, today), rows, today, done, keys)

    private fun one(rows: List<BodyLogRow>, library: ExerciseLibrary = hamstringLibrary) = suggest(rows, library).single()

    private fun hamstring(kind: BodyKind, severity: BodySeverity, date: String = "2026-11-23") =
        rating(date, BodyPart.HAMSTRING_INNER_LEFT, kind, severity)

    private fun SpotSuggestion.ids() = exercises.map { it.exercise.id }

    // --- mode ---------------------------------------------------------------------------------------------------

    @Test
    fun `STIFF and SORE of any severity are STRETCH, PAIN MILD is GENTLE and PAIN MODERATE or BAD is REST`() {
        val expected = listOf(
            Triple(BodyKind.STIFF, BodySeverity.MILD, SuggestionMode.STRETCH),
            Triple(BodyKind.STIFF, BodySeverity.BAD, SuggestionMode.STRETCH),
            Triple(BodyKind.SORE, BodySeverity.MILD, SuggestionMode.STRETCH),
            Triple(BodyKind.SORE, BodySeverity.MODERATE, SuggestionMode.STRETCH),
            Triple(BodyKind.SORE, BodySeverity.BAD, SuggestionMode.STRETCH),
            Triple(BodyKind.PAIN, BodySeverity.MILD, SuggestionMode.GENTLE),
            Triple(BodyKind.PAIN, BodySeverity.MODERATE, SuggestionMode.REST),
            Triple(BodyKind.PAIN, BodySeverity.BAD, SuggestionMode.REST),
        )
        for ((kind, severity, mode) in expected) {
            assertThat(one(listOf(hamstring(kind, severity))).mode).`as`("$kind $severity").isEqualTo(mode)
        }
    }

    // --- exercises per spot ------------------------------------------------------------------------------------

    @Test
    fun `STRETCH gives 2 stretches and 1 mobility move, no strength when the part is not recurring`() {
        val s = one(listOf(hamstring(BodyKind.STIFF, BodySeverity.MILD)))

        assertThat(s.ids()).containsExactly("stretch_a", "stretch_b", "mobility_a")
        assertThat(s.recurring).isFalse()
    }

    @Test
    fun `a recurring part adds 2 strength exercises after the stretches`() {
        val rows = (17..23).map { hamstring(BodyKind.STIFF, BodySeverity.MILD, "2026-11-$it") }

        val s = one(rows)

        assertThat(s.recurring).isTrue()
        assertThat(s.ids()).containsExactly("stretch_a", "stretch_b", "mobility_a", "strength_a", "strength_b")
    }

    @Test
    fun `GENTLE gives up to 2 gentle stretch or mobility moves and never a strength exercise`() {
        val library = libraryOf(
            exercise("not_gentle", ExerciseRole.STRETCH, "hamstrings", rank = 1),
            exercise("gentle_stretch", ExerciseRole.STRETCH, "hamstrings", gentle = true, rank = 2),
            exercise("gentle_mobility", ExerciseRole.MOBILITY, "hamstrings", gentle = true, rank = 3),
            exercise("gentle_third", ExerciseRole.STRETCH, "hamstrings", gentle = true, rank = 4),
            exercise("gentle_strength", ExerciseRole.STRENGTH, "hamstrings", gentle = true, rank = 0),
        )

        val s = one(listOf(hamstring(BodyKind.PAIN, BodySeverity.MILD)), library)

        assertThat(s.mode).isEqualTo(SuggestionMode.GENTLE)
        assertThat(s.ids()).containsExactly("gentle_stretch", "gentle_mobility")
    }

    @Test
    fun `REST gives no exercises`() {
        val s = one(listOf(hamstring(BodyKind.PAIN, BodySeverity.BAD)))

        assertThat(s.mode).isEqualTo(SuggestionMode.REST)
        assertThat(s.exercises).isEmpty()
    }

    @Test
    fun `counts are maxima, a thin group gives fewer rows and never a filler from another muscle group`() {
        val library = libraryOf(
            exercise("only_stretch", ExerciseRole.STRETCH, "hamstrings"),
            exercise("calf_stretch_1", ExerciseRole.STRETCH, "calves", rank = 1),
            exercise("calf_stretch_2", ExerciseRole.STRETCH, "calves", rank = 2),
            exercise("calf_mobility", ExerciseRole.MOBILITY, "calves"),
        )

        val s = one(listOf(hamstring(BodyKind.STIFF, BodySeverity.MILD)), library)

        assertThat(s.ids()).containsExactly("only_stretch")
    }

    @Test
    fun `a spot with no candidate at all has an empty list`() {
        assertThat(one(listOf(hamstring(BodyKind.STIFF, BodySeverity.MILD)), libraryOf()).exercises).isEmpty()
    }

    // --- order ---------------------------------------------------------------------------------------------------

    @Test
    fun `an exercise whose primary muscle is the part's first mapped muscle comes before one for a later muscle`() {
        // lower-back maps to ["lower back", "glutes"]
        val library = libraryOf(
            exercise("glutes_first_by_rank", ExerciseRole.STRETCH, "glutes", rank = 1),
            exercise("lower_back_late_rank", ExerciseRole.STRETCH, "lower back", rank = 9),
        )

        val s = one(listOf(rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD)), library)

        assertThat(s.ids()).containsExactly("lower_back_late_rank", "glutes_first_by_rank")
    }

    @Test
    fun `within the same muscle beginner comes first, then rank, then id`() {
        val library = libraryOf(
            exercise("c_intermediate_rank1", ExerciseRole.STRETCH, "hamstrings", rank = 1, level = "intermediate"),
            exercise("b_beginner_rank2", ExerciseRole.STRETCH, "hamstrings", rank = 2),
            exercise("a_beginner_rank2", ExerciseRole.STRETCH, "hamstrings", rank = 2),
            exercise("d_beginner_rank5", ExerciseRole.STRETCH, "hamstrings", rank = 5),
        )
        val rows = listOf(hamstring(BodyKind.STIFF, BodySeverity.MILD))

        // 2 STRETCH rows: beginner before intermediate, then rank, then id (d_beginner_rank5 and c_intermediate are cut)
        assertThat(one(rows, library).ids()).containsExactly("a_beginner_rank2", "b_beginner_rank2")
    }

    @Test
    fun `no exercise appears twice in one spot and the result is deterministic`() {
        val rows = (17..23).map { hamstring(BodyKind.STIFF, BodySeverity.MILD, "2026-11-$it") }

        val first = suggest(rows)
        val second = suggest(rows.reversed())

        assertThat(first).isEqualTo(second)
        assertThat(first.single().ids()).doesNotHaveDuplicates()
    }

    // --- recurring -----------------------------------------------------------------------------------------------

    @Test
    fun `recurring by episodes counts both sides together and open plus closed episodes`() {
        val rows = listOf(
            rating("2026-10-20", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.STIFF, BodySeverity.MILD),
            answer("2026-10-22", BodyAnswer.GONE, BodyPart.HAMSTRING_INNER_LEFT),
            rating("2026-11-22", BodyPart.HAMSTRING_INNER_RIGHT, BodyKind.STIFF, BodySeverity.MILD),
        )

        assertThat(suggest(rows).single().recurring).isTrue()
    }

    @Test
    fun `one episode in 42 days is not recurring`() {
        assertThat(one(listOf(rating("2026-11-20", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.STIFF, BodySeverity.MILD))).recurring).isFalse()
    }

    @Test
    fun `an earlier episode that started 42 days ago still counts and one from 43 days ago does not`() {
        fun rows(first: String) = listOf(
            rating(first, BodyPart.HAMSTRING_INNER_LEFT, BodyKind.STIFF, BodySeverity.MILD),
            answer(LocalDate.parse(first).plusDays(1).toString(), BodyAnswer.GONE, BodyPart.HAMSTRING_INNER_LEFT),
            rating("2026-11-22", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.STIFF, BodySeverity.MILD),
        )

        assertThat(one(rows("2026-10-12")).recurring).isTrue()
        assertThat(one(rows("2026-10-11")).recurring).isFalse()
    }

    @Test
    fun `recurring by entry days needs 7 distinct days in the last 42, both sides together`() {
        val six = (18..23).map { hamstring(BodyKind.STIFF, BodySeverity.MILD, "2026-11-$it") }
        val sevenAcrossSides = (18..20).map { rating("2026-11-$it", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.STIFF, BodySeverity.MILD) } +
            (21..23).map { rating("2026-11-$it", BodyPart.HAMSTRING_INNER_RIGHT, BodyKind.STIFF, BodySeverity.MILD) } +
            rating("2026-11-17", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.STIFF, BodySeverity.MILD)

        assertThat(suggest(six).single().recurring).isFalse()
        assertThat(suggest(sevenAcrossSides).first().recurring).isTrue()
    }

    // --- physio --------------------------------------------------------------------------------------------------

    @Test
    fun `physio is set for REST`() {
        assertThat(one(listOf(hamstring(BodyKind.PAIN, BodySeverity.MODERATE))).physio).isTrue()
    }

    @Test
    fun `physio is not set for a fresh mild pain outside the joint parts, or for a stiff joint`() {
        assertThat(one(listOf(rating("2026-11-23", BodyPart.BICEPS_LEFT, BodyKind.PAIN, BodySeverity.MILD))).physio).isFalse()
        assertThat(one(listOf(rating("2026-11-23", BodyPart.KNEE_LEFT, BodyKind.STIFF, BodySeverity.MILD))).physio).isFalse()
    }

    @Test
    fun `physio is set for pain from an episode that is 14 days old and not at 13`() {
        fun biceps(since: String, vararg later: String) =
            (listOf(since) + later).map { rating(it, BodyPart.BICEPS_LEFT, BodyKind.PAIN, BodySeverity.MILD) }

        assertThat(one(biceps("2026-11-09", "2026-11-16", "2026-11-23")).physio).isTrue()
        assertThat(one(biceps("2026-11-10", "2026-11-17", "2026-11-23")).physio).isFalse()
    }

    @Test
    fun `physio is set for pain that got worse three answers in a row`() {
        fun biceps(answer: BodyAnswer) = listOf(rating("2026-11-20", BodyPart.BICEPS_LEFT, BodyKind.PAIN, BodySeverity.MILD)) +
            (21..23).map { answer("2026-11-$it", answer, BodyPart.BICEPS_LEFT) }

        assertThat(one(biceps(BodyAnswer.WORSE)).physio).isTrue()
        assertThat(one(biceps(BodyAnswer.SAME)).physio).isFalse()
    }

    @Test
    fun `physio is set for pain of any severity on a joint part`() {
        assertThat(one(listOf(rating("2026-11-23", BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.MILD))).physio).isTrue()
        assertThat(one(listOf(rating("2026-11-23", BodyPart.ACHILLES_RIGHT, BodyKind.PAIN, BodySeverity.MILD))).physio).isTrue()
    }

    // --- cross-spot safety ---------------------------------------------------------------------------------------

    @Test
    fun `an exercise that avoids the part of ANY weight-holding open spot is not suggested for another spot`() {
        val library = libraryOf(
            exercise("kneeling_stretch", ExerciseRole.STRETCH, "lower back", rank = 1, avoid = listOf("knee")),
            exercise("lying_stretch", ExerciseRole.STRETCH, "lower back", rank = 2),
        )
        val back = rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD)

        val alone = suggest(listOf(back), library).single()
        val withKnee = suggest(listOf(back, rating("2026-11-22", BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.MILD)), library)
            .first { it.part == BodyPart.LOWER_BACK }

        assertThat(alone.ids()).containsExactly("kneeling_stretch", "lying_stretch")
        assertThat(withKnee.ids()).containsExactly("lying_stretch")
    }

    @Test
    fun `an avoidParts entry of a spot that does not hold weight is ignored for other spots, but never for its own`() {
        val library = libraryOf(
            exercise("kneeling_stretch", ExerciseRole.STRETCH, "lower back", rank = 1, avoid = listOf("knee")),
            exercise("knee_stretch", ExerciseRole.STRETCH, "quadriceps", rank = 1, avoid = listOf("knee")),
        )
        val back = rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.STIFF, BodySeverity.MILD)
        val stiffKnee = rating("2026-11-22", BodyPart.KNEE_LEFT, BodyKind.STIFF, BodySeverity.MILD)

        val spots = suggest(listOf(back, stiffKnee), library)

        assertThat(spots.first { it.part == BodyPart.LOWER_BACK }.ids()).containsExactly("kneeling_stretch")
        assertThat(spots.first { it.part == BodyPart.KNEE_LEFT }.ids()).isEmpty()
    }

    @Test
    fun `a strength candidate is dropped when its muscles overlap any weight-holding open spot, primary or secondary`() {
        val library = libraryOf(
            exercise("row_primary", ExerciseRole.STRENGTH, "middle back", rank = 1),
            exercise("row_secondary_lower_back", ExerciseRole.STRENGTH, "middle back", rank = 2, secondary = listOf("lower back")),
            exercise("row_clean", ExerciseRole.STRENGTH, "traps", rank = 3, secondary = listOf("biceps")),
            exercise("row_clean_2", ExerciseRole.STRENGTH, "middle back", rank = 4),
        )
        val rows = (17..23).map { rating("2026-11-$it", BodyPart.MIDDLE_TRAPEZIUS_LEFT, BodyKind.STIFF, BodySeverity.MILD) }
        val sore = rating("2026-11-22", BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE)

        val trap = suggest(rows + sore, library).first { it.part == BodyPart.MIDDLE_TRAPEZIUS_LEFT }
        val free = suggest(rows, library).single()

        assertThat(trap.recurring).isTrue()
        assertThat(trap.ids()).containsExactly("row_primary", "row_clean_2")
        assertThat(free.ids()).containsExactly("row_primary", "row_secondary_lower_back")
    }

    @Test
    fun `SORE MILD and STIFF do not hold weight, SORE MODERATE and BAD and PAIN do`() {
        val coach = BodyCoach(libraryOf(), TEST_MAPPINGS)
        fun holds(kind: BodyKind, severity: BodySeverity) =
            coach.holdsWeight(HealingRules.spots(listOf(rating("2026-11-23", BodyPart.BICEPS_LEFT, kind, severity)), today).single())

        assertThat(holds(BodyKind.STIFF, BodySeverity.BAD)).isFalse()
        assertThat(holds(BodyKind.SORE, BodySeverity.MILD)).isFalse()
        assertThat(holds(BodyKind.SORE, BodySeverity.MODERATE)).isTrue()
        assertThat(holds(BodyKind.SORE, BodySeverity.BAD)).isTrue()
        assertThat(holds(BodyKind.PAIN, BodySeverity.MILD)).isTrue()
    }

    // --- stricter mode on shared muscles (P7) --------------------------------------------------------------------

    private val hamstringStretches = libraryOf(
        exercise("ham_gentle", ExerciseRole.STRETCH, "hamstrings", gentle = true, rank = 1),
        exercise("ham_plain", ExerciseRole.STRETCH, "hamstrings", rank = 2),
        exercise("ham_mobility_gentle", ExerciseRole.MOBILITY, "hamstrings", gentle = true, rank = 1),
        exercise("ham_calf_secondary", ExerciseRole.STRETCH, "hamstrings", rank = 0, secondary = listOf("calves")),
    )

    @Test
    fun `a right hamstring in REST leaves no hamstring stretch for the left one`() {
        val spots = suggest(
            listOf(
                rating("2026-11-23", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.STIFF, BodySeverity.MILD),
                rating("2026-11-23", BodyPart.HAMSTRING_INNER_RIGHT, BodyKind.PAIN, BodySeverity.BAD),
            ),
            hamstringStretches,
        )

        assertThat(spots.first { it.part == BodyPart.HAMSTRING_INNER_LEFT }.exercises).isEmpty()
        assertThat(spots.first { it.part == BodyPart.HAMSTRING_INNER_RIGHT }.mode).isEqualTo(SuggestionMode.REST)
    }

    @Test
    fun `a knee in GENTLE makes the hamstring stretches gentle only`() {
        val spots = suggest(
            listOf(
                rating("2026-11-23", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.STIFF, BodySeverity.MILD),
                rating("2026-11-22", BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.MILD),
            ),
            hamstringStretches,
        )

        assertThat(spots.first { it.part == BodyPart.HAMSTRING_INNER_LEFT }.ids()).containsExactly("ham_gentle", "ham_mobility_gentle")
    }

    @Test
    fun `the overlap also counts through secondary muscles, and an unrelated REST spot changes nothing`() {
        val calfRest = rating("2026-11-22", BodyPart.GASTROCNEMIUS_RIGHT, BodyKind.PAIN, BodySeverity.BAD)
        val ham = rating("2026-11-23", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.STIFF, BodySeverity.MILD)
        val bicepsRest = rating("2026-11-22", BodyPart.BICEPS_LEFT, BodyKind.PAIN, BodySeverity.BAD)

        val withCalf = suggest(listOf(ham, calfRest), hamstringStretches).first { it.part == BodyPart.HAMSTRING_INNER_LEFT }
        val withBiceps = suggest(listOf(ham, bicepsRest), hamstringStretches).first { it.part == BodyPart.HAMSTRING_INNER_LEFT }

        assertThat(withCalf.ids()).containsExactly("ham_gentle", "ham_plain", "ham_mobility_gentle")
        assertThat(withBiceps.ids()).containsExactly("ham_calf_secondary", "ham_gentle", "ham_mobility_gentle")
    }

    @Test
    fun `the strictest of several spots applies and the spot's own mode is not counted against itself`() {
        val spots = suggest(
            listOf(
                rating("2026-11-23", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.PAIN, BodySeverity.MILD),
                rating("2026-11-22", BodyPart.KNEE_LEFT, BodyKind.PAIN, BodySeverity.MILD),
                rating("2026-11-21", BodyPart.HAMSTRING_INNER_RIGHT, BodyKind.PAIN, BodySeverity.MODERATE),
            ),
            hamstringStretches,
        )

        assertThat(spots.first { it.part == BodyPart.HAMSTRING_INNER_LEFT }.exercises).isEmpty()
        assertThat(spots.first { it.part == BodyPart.KNEE_LEFT }.exercises).isEmpty()
    }

    @Test
    fun `a recurring spot that holds weight itself drops its own strength rows`() {
        val rows = (17..23).map { rating("2026-11-$it", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.SORE, BodySeverity.MODERATE) }

        val s = one(rows)

        assertThat(s.recurring).isTrue()
        assertThat(s.exercises.map { it.exercise.role }).doesNotContain(ExerciseRole.STRENGTH)
        assertThat(s.ids()).containsExactly("stretch_a", "stretch_b", "mobility_a")
    }

    // --- hold back -----------------------------------------------------------------------------------------------

    private fun spotsOf(vararg rows: BodyLogRow) = HealingRules.spots(rows.toList(), today)

    @Test
    fun `hold by category overlap, hold by name override, and no hold when the override leaves the muscles`() {
        val coach = BodyCoach(libraryOf(), TEST_MAPPINGS)
        val pec = spotsOf(rating("2026-11-23", BodyPart.PEC_LEFT, BodyKind.SORE, BodySeverity.MODERATE))

        // category BENCH_PRESS = chest, triceps, shoulders: overlaps the pec
        assertThat(coach.holdFor("BENCH_PRESS.DUMBBELL_BENCH_PRESS", "BENCH_PRESS", pec)?.part).isEqualTo(BodyPart.PEC_LEFT)
        // the name override CLOSE_GRIP = triceps replaces the category muscles: no overlap with the pec
        assertThat(coach.holdFor("BENCH_PRESS.CLOSE_GRIP", "BENCH_PRESS", pec)).isNull()
        // a category with no muscles never holds
        assertThat(coach.holdFor("WARM_UP.X", "WARM_UP", pec)).isNull()
        // an unknown category has no muscles either
        assertThat(coach.holdFor("NOPE.X", "NOPE", pec)).isNull()
    }

    @Test
    fun `hold uses PAIN of any severity and SORE MODERATE or BAD only`() {
        val coach = BodyCoach(libraryOf(), TEST_MAPPINGS)
        fun held(kind: BodyKind, severity: BodySeverity) =
            coach.holdFor("BENCH_PRESS.X", "BENCH_PRESS", spotsOf(rating("2026-11-23", BodyPart.PEC_LEFT, kind, severity))) != null

        assertThat(held(BodyKind.PAIN, BodySeverity.MILD)).isTrue()
        assertThat(held(BodyKind.SORE, BodySeverity.BAD)).isTrue()
        assertThat(held(BodyKind.SORE, BodySeverity.MILD)).isFalse()
        assertThat(held(BodyKind.STIFF, BodySeverity.BAD)).isFalse()
    }

    @Test
    fun `hold names PAIN before SORE even when the SORE spot is newer or worse (P9)`() {
        val coach = BodyCoach(libraryOf(), TEST_MAPPINGS)
        val spots = spotsOf(
            rating("2026-11-21", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.PAIN, BodySeverity.MILD),
            rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.BAD),
        )

        assertThat(coach.holdFor("DEADLIFT.ROMANIAN_DEADLIFT", "DEADLIFT", spots)?.part).isEqualTo(BodyPart.HAMSTRING_INNER_LEFT)
    }

    @Test
    fun `hold names the worse severity of the same kind before the newer entry (P9)`() {
        val coach = BodyCoach(libraryOf(), TEST_MAPPINGS)
        val spots = spotsOf(
            rating("2026-11-21", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.SORE, BodySeverity.BAD),
            rating("2026-11-23", BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE),
        )

        assertThat(coach.holdFor("DEADLIFT.ROMANIAN_DEADLIFT", "DEADLIFT", spots)?.part).isEqualTo(BodyPart.HAMSTRING_INNER_LEFT)
    }

    @Test
    fun `hold names the worst overlapping spot in ADR 0014 S13 order`() {
        val coach = BodyCoach(libraryOf(), TEST_MAPPINGS)
        // both hit DEADLIFT (hamstrings / lower back), same kind and severity: the later entry wins
        val spots = spotsOf(
            rating("2026-11-21", BodyPart.HAMSTRING_INNER_LEFT, BodyKind.SORE, BodySeverity.MODERATE),
            rating("2026-11-22", BodyPart.LOWER_BACK, BodyKind.SORE, BodySeverity.MODERATE),
        )

        assertThat(coach.holdFor("DEADLIFT.ROMANIAN_DEADLIFT", "DEADLIFT", spots)?.part).isEqualTo(BodyPart.LOWER_BACK)
    }
}

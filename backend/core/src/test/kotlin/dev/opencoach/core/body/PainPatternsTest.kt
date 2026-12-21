package dev.opencoach.core.body

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.journal.EntrySource
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.model.BodyPart
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0009 section 4 (rulings B2, B3, B5, B10). */
class PainPatternsTest {
    private val repo = FakeBodyLogRepository()
    private val journal = FakeJournalRepository()
    private val service = BodyService(repo, Clock.fixed(EPOCH_NOW, ZoneOffset.UTC), ZoneOffset.UTC, journal)
    private var nextId = 100L
    private val start = LocalDate.parse("2026-10-01")

    /** One part's history on every second day from 2026-10-01; each obs may have an activity the day before. */
    private inner class Series(val part: BodyPart = BodyPart.LOWER_BACK, firstOffset: Long = 1L, private val step: Long = 2L) {
        private var offset = firstOffset
        private var first = true

        /** Adds one observation; the first becomes the onset rating (a WORSE observation). */
        fun obs(
            outcome: BodyAnswer, type: String?, tag: Long? = null,
            journalItem: JournalItem? = null, parts: List<BodyPart> = emptyList(),
        ): Series {
            val date = start.plusDays(offset)
            offset += step
            if (journalItem != null) journal.upsert(TEST_USER, entry(date.minusDays(1), journalItem, parts))
            if (type != null && tag == null) repo.activities += activity(nextId++, type, "${date.minusDays(1)}T18:00:00")
            val s = date.toString()
            if (first) {
                repo.upsert(TEST_USER, rating(s, part, tag = tag))
                first = false
            } else {
                repo.upsert(TEST_USER, answer(s, outcome, part, tag))
            }
            return this
        }

        fun times(count: Int, outcome: BodyAnswer, type: String?) = apply { repeat(count) { obs(outcome, type) } }
    }

    private fun entry(date: LocalDate, item: JournalItem, parts: List<BodyPart>) =
        JournalEntry(date, item, null, parts, EntrySource.USER, null, EPOCH_NOW, EPOCH_NOW)

    private fun journalPattern(item: JournalItem) = lowerBack().patterns.single { it.journalItem == item }

    private fun patterns() = service.painPatterns(TEST_USER)
    private fun lowerBack() = patterns().parts.single { it.part == BodyPart.LOWER_BACK }
    private fun pattern(key: String?) = lowerBack().patterns.single { it.typeKey == key && it.journalItem == null }

    /** B14: a direction needs at least 3 other days; these are SAME days after a run. */
    private fun Series.otherDays(count: Int = 3) = apply { repeat(count) { obs(BodyAnswer.SAME, "run") } }

    private fun basketball(worse: Int, same: Int, better: Int = 0): Series {
        val s = Series()
        s.obs(BodyAnswer.WORSE, "basketball") // onset
        repeat(worse - 1) { s.obs(BodyAnswer.WORSE, "basketball") }
        repeat(same) { s.obs(BodyAnswer.SAME, "basketball") }
        repeat(better) { s.obs(BodyAnswer.BETTER, "basketball") }
        return s
    }

    @Test
    fun `no rows means no parts and the minimum is 5`() {
        assertThat(patterns()).isEqualTo(PainPatterns(5, emptyList()))
    }

    @Test
    fun `an onset after a workout is a WORSE observation of that type`() {
        Series().obs(BodyAnswer.WORSE, "basketball")
        val p = pattern("basketball")
        assertThat(p.n).isEqualTo(1)
        assertThat(p.worse).isEqualTo(1)
        assertThat(p.auto).isEqualTo(1)
        assertThat(p.observations.single().outcome).isEqualTo(BodyAnswer.WORSE)
        assertThat(p.observations.single().activityId).isNull()
    }

    @Test
    fun `answers map WORSE SAME BETTER and GONE counts as BETTER`() {
        val s = Series().obs(BodyAnswer.WORSE, "run")
        s.obs(BodyAnswer.SAME, "run").obs(BodyAnswer.BETTER, "run").obs(BodyAnswer.GONE, "run")
        val p = pattern("run")
        assertThat(listOf(p.n, p.worse, p.same, p.better)).containsExactly(4, 1, 1, 2)
        assertThat(p.observations.map { it.outcome }).containsExactly(BodyAnswer.WORSE, BodyAnswer.SAME, BodyAnswer.BETTER, BodyAnswer.BETTER)
    }

    @Test
    fun `a day without a workout is the null typeKey pattern`() {
        Series().obs(BodyAnswer.WORSE, null)
        assertThat(pattern(null).n).isEqualTo(1)
    }

    @Test
    fun `two sessions of one type the day before count once, two types count for each`() {
        val day0 = start.plusDays(1)
        repo.activities += listOf(
            activity(1, "run", "${day0.minusDays(1)}T07:00:00"), activity(2, "run", "${day0.minusDays(1)}T18:00:00"),
            activity(3, "strength_training", "${day0.minusDays(1)}T12:00:00"),
        )
        repo.upsert(TEST_USER, rating(day0.toString()))
        assertThat(pattern("run").n).isEqualTo(1)
        assertThat(pattern("strength_training").n).isEqualTo(1)
        assertThat(lowerBack().observations).isEqualTo(1)
    }

    @Test
    fun `a tag overrides auto attribution and exposes the activity id`() {
        repo.activities += activity(50, "tennis", "2026-09-20T10:00:00")
        repo.activities += activity(51, "run", "${start.plusDays(1).minusDays(1)}T10:00:00")
        repo.upsert(TEST_USER, rating(start.plusDays(1).toString(), tag = 50))
        assertThat(lowerBack().patterns.map { it.typeKey }).containsExactly("tennis")
        val p = pattern("tennis")
        assertThat(p.tagged).isEqualTo(1)
        assertThat(p.auto).isEqualTo(0)
        assertThat(p.observations.single().source).isEqualTo(OnsetSource.TAGGED)
        assertThat(p.observations.single().activityId).isEqualTo(50L)
    }

    @Test
    fun `a tagged answer attributes only that answer`() {
        repo.activities += activity(50, "tennis", "2026-09-20T10:00:00")
        val s = Series().obs(BodyAnswer.WORSE, "run")
        repo.upsert(TEST_USER, answer(start.plusDays(3).toString(), BodyAnswer.BETTER, tag = 50))
        assertThat(pattern("tennis").better).isEqualTo(1)
        assertThat(pattern("run").n).isEqualTo(1)
        assertThat(s.part).isEqualTo(BodyPart.LOWER_BACK)
    }

    @Test
    fun `4 observations are NOT_ENOUGH_DATA with null direction and 5 are OK`() {
        basketball(worse = 4, same = 0)
        assertThat(pattern("basketball").status).isEqualTo(PatternStatus.NOT_ENOUGH_DATA)
        assertThat(pattern("basketball").direction).isNull()
        assertThat(lowerBack().headline).isEqualTo(PartHeadline(null, null))
        repo.rows.clear()
        repo.activities.clear()
        basketball(worse = 5, same = 0).otherDays()
        assertThat(pattern("basketball").status).isEqualTo(PatternStatus.OK)
        assertThat(pattern("basketball").direction).isEqualTo(PatternDirection.WORSE)
    }

    @Test
    fun `WORSE needs at least 6 of 10, 5 of 10 is NO_PATTERN`() {
        basketball(worse = 6, same = 4).otherDays()
        assertThat(pattern("basketball").direction).isEqualTo(PatternDirection.WORSE)
        repo.rows.clear()
        repo.activities.clear()
        basketball(worse = 5, same = 5).otherDays()
        assertThat(pattern("basketball").direction).isEqualTo(PatternDirection.NO_PATTERN)
    }

    @Test
    fun `BETTER needs at least 6 of 10`() {
        val s = Series().obs(BodyAnswer.WORSE, "yoga")
        repeat(6) { s.obs(BodyAnswer.BETTER, "yoga") }
        repeat(3) { s.obs(BodyAnswer.SAME, "yoga") }
        s.otherDays()
        assertThat(pattern("yoga").direction).isEqualTo(PatternDirection.BETTER)
    }

    @Test
    fun `a split between worse and better is NO_PATTERN`() {
        val s = Series().obs(BodyAnswer.WORSE, "yoga")
        repeat(2) { s.obs(BodyAnswer.WORSE, "yoga") }
        repeat(3) { s.obs(BodyAnswer.BETTER, "yoga") }
        assertThat(pattern("yoga").direction).isEqualTo(PatternDirection.NO_PATTERN)
    }

    @Test
    fun `a part that is worse on most other days too turns WORSE into NO_PATTERN`() {
        val s = basketball(worse = 5, same = 0)
        repeat(3) { s.obs(BodyAnswer.WORSE, "run") }
        assertThat(pattern("basketball").otherDays).isEqualTo(OtherDays(3, 3, 0, 0))
        assertThat(pattern("basketball").direction).isEqualTo(PatternDirection.NO_PATTERN)
        assertThat(lowerBack().headline.worse).isNull()
    }

    @Test
    fun `a direction that other days show even more often is NO_PATTERN (one-sided contrast), worse and better`() {
        // basketball 3 of 5 worse = 0.6, other days 9 of 10 worse = 0.9: worse after basketball is not a pattern.
        val s = basketball(worse = 3, same = 2)
        repeat(9) { s.obs(BodyAnswer.WORSE, "run") }
        s.obs(BodyAnswer.SAME, "run")
        assertThat(pattern("basketball").otherDays).isEqualTo(OtherDays(10, 9, 1, 0))
        assertThat(pattern("basketball").direction).isEqualTo(PatternDirection.NO_PATTERN)
        assertThat(lowerBack().headline.worse).isEqualTo("run")
    }

    @Test
    fun `better is NO_PATTERN when other days are better even more often (mirror)`() {
        // yoga 3 of 5 better = 0.6, other days 9 of 10 better = 0.9
        val s = Series().obs(BodyAnswer.WORSE, "yoga")
        s.obs(BodyAnswer.SAME, "yoga")
        repeat(3) { s.obs(BodyAnswer.BETTER, "yoga") }
        repeat(9) { s.obs(BodyAnswer.BETTER, "run") }
        s.obs(BodyAnswer.SAME, "run")
        assertThat(pattern("yoga").otherDays).isEqualTo(OtherDays(10, 0, 1, 9))
        assertThat(pattern("yoga").direction).isEqualTo(PatternDirection.NO_PATTERN)
        assertThat(lowerBack().headline.better).isEqualTo("run")
    }

    @Test
    fun `a tag that resolves to no activity attributes nothing but still counts as another day and in the total`() {
        Series().obs(BodyAnswer.WORSE, "run")
        repo.upsert(TEST_USER, answer(start.plusDays(3).toString(), BodyAnswer.BETTER, tag = 999))

        assertThat(lowerBack().patterns.map { it.typeKey }).containsExactly("run")
        assertThat(pattern("run").n).isEqualTo(1)
        assertThat(pattern("run").otherDays).isEqualTo(OtherDays(1, 0, 0, 1))
        assertThat(lowerBack().observations).isEqualTo(2)
    }

    @Test
    fun `with fewer than 3 other days there is no contrast and so no direction (B14)`() {
        val s = basketball(worse = 5, same = 0)
        repeat(2) { s.obs(BodyAnswer.SAME, "run") }
        assertThat(pattern("basketball").otherDays.n).isEqualTo(2)
        assertThat(pattern("basketball").direction).isEqualTo(PatternDirection.NO_PATTERN)
        assertThat(lowerBack().headline).isEqualTo(PartHeadline(null, null))
    }

    @Test
    fun `a daily runner without non-running days gets no worse after running`() {
        Series().times(1, BodyAnswer.WORSE, "run").times(5, BodyAnswer.WORSE, "run")
        assertThat(pattern("run").otherDays.n).isZero()
        assertThat(pattern("run").direction).isEqualTo(PatternDirection.NO_PATTERN)
    }

    @Test
    fun `other days that differ by 0_2 or more keep the direction`() {
        // basketball 5/5 worse = 1.0; others 4 of 5 worse = 0.8, diff 0.2 is not < 0.2
        val s = basketball(worse = 5, same = 0)
        repeat(4) { s.obs(BodyAnswer.WORSE, "run") }
        s.obs(BodyAnswer.SAME, "run")
        assertThat(pattern("basketball").otherDays.n).isEqualTo(5)
        assertThat(pattern("basketball").direction).isEqualTo(PatternDirection.WORSE)
    }

    @Test
    fun `NO_WORKOUT is the headline value for the null typeKey pattern`() {
        Series().times(1, BodyAnswer.WORSE, null).times(5, BodyAnswer.WORSE, null).otherDays()
        assertThat(lowerBack().headline).isEqualTo(PartHeadline("NO_WORKOUT", null))
    }

    @Test
    fun `headline picks the highest share, then n, then typeKey`() {
        val s = Series(step = 1L)
        // run: 5 obs 3 worse (60%); ride: 5 obs 4 worse (80%); walk: 10 obs 8 worse (80%); noise: 25 SAME (contrast)
        s.obs(BodyAnswer.WORSE, "run")
        repeat(2) { s.obs(BodyAnswer.WORSE, "run") }
        repeat(2) { s.obs(BodyAnswer.SAME, "run") }
        repeat(4) { s.obs(BodyAnswer.WORSE, "ride") }
        s.obs(BodyAnswer.SAME, "ride")
        repeat(8) { s.obs(BodyAnswer.WORSE, "walk") }
        repeat(2) { s.obs(BodyAnswer.SAME, "walk") }
        repeat(25) { s.obs(BodyAnswer.SAME, "noise") }
        assertThat(lowerBack().headline.worse).isEqualTo("walk")
        assertThat(lowerBack().patterns.map { it.typeKey }.take(3)).containsExactly("walk", "ride", "run")
    }

    @Test
    fun `patterns are ordered directional first, then NO_PATTERN, then NOT_ENOUGH_DATA by n`() {
        val s = Series()
        s.obs(BodyAnswer.WORSE, "aaa-few")
        s.obs(BodyAnswer.WORSE, "aaa-few")
        repeat(3) { s.obs(BodyAnswer.WORSE, "zzz-few") }
        repeat(6) { s.obs(BodyAnswer.WORSE, "mid") }
        repeat(2) { s.obs(BodyAnswer.SAME, "split") }
        repeat(2) { s.obs(BodyAnswer.WORSE, "split") }
        repeat(1) { s.obs(BodyAnswer.BETTER, "split") }
        assertThat(lowerBack().patterns.map { it.typeKey }).containsExactly("mid", "split", "zzz-few", "aaa-few")
        assertThat(lowerBack().patterns.map { it.direction }).containsExactly(PatternDirection.WORSE, PatternDirection.NO_PATTERN, null, null)
    }

    @Test
    fun `observations are the newest 10 oldest first`() {
        val s = Series().obs(BodyAnswer.WORSE, "run")
        repeat(11) { s.obs(BodyAnswer.SAME, "run") } // 12 observations: the onset and 11 answers
        val dates = pattern("run").observations.map { it.date }
        assertThat(dates).hasSize(10)
        assertThat(dates).isSorted()
        assertThat(dates.first()).isEqualTo(start.plusDays(1 + 2 * 2L))
        assertThat(pattern("run").n).isEqualTo(12)
    }

    @Test
    fun `an answer on a closed part is not an observation`() {
        repo.upsert(TEST_USER, answer("2026-10-05", BodyAnswer.WORSE))
        assertThat(patterns().parts).isEmpty()
    }

    @Test
    fun `parts are ordered open first, then headline, then observations, then catalogue`() {
        // closed with headline: KNEE_LEFT (5 worse then GONE)
        val knee = Series(BodyPart.KNEE_LEFT).times(5, BodyAnswer.WORSE, "run")
        repo.upsert(TEST_USER, answer(start.plusDays(13).toString(), BodyAnswer.GONE, BodyPart.KNEE_LEFT))
        // closed, no headline, many observations: ABS
        Series(BodyPart.ABS).times(3, BodyAnswer.SAME, "ride")
        // closed, no headline, 1 obs, early in catalogue: NECK_BACK
        Series(BodyPart.NECK_BACK).obs(BodyAnswer.WORSE, null)
        repo.upsert(TEST_USER, answer(start.plusDays(5).toString(), BodyAnswer.GONE, BodyPart.NECK_BACK))
        // open, no headline: SHIN_LEFT, rating on 2026-11-19
        repo.upsert(TEST_USER, rating("2026-11-19", BodyPart.SHIN_LEFT))
        // closed, no headline, 1 obs, same count as NECK_BACK but later in catalogue: WRIST_LEFT
        Series(BodyPart.WRIST_LEFT).obs(BodyAnswer.WORSE, null)
        repo.upsert(TEST_USER, answer(start.plusDays(5).toString(), BodyAnswer.GONE, BodyPart.WRIST_LEFT))
        assertThat(knee.part).isEqualTo(BodyPart.KNEE_LEFT)
        assertThat(patterns().parts.map { it.part }).containsExactly(
            BodyPart.SHIN_LEFT, BodyPart.KNEE_LEFT, BodyPart.ABS, BodyPart.NECK_BACK, BodyPart.WRIST_LEFT,
        )
        assertThat(patterns().parts.first().open).isTrue()
    }

    @Test
    fun `lower back worse after basketball and hips better after strength both get headlines`() {
        // lower back: 4 of 5 after basketball WORSE
        basketball(worse = 4, same = 1).otherDays()
        // hips: onset then 4 BETTER after strength training (4 of 5 BETTER? onset is WORSE, so 3 + onset)
        val hips = Series(BodyPart.HIP_FLEXOR_LEFT, firstOffset = 2L)
        hips.obs(BodyAnswer.WORSE, "strength_training")
        repeat(4) { hips.obs(BodyAnswer.BETTER, "strength_training") }
        hips.otherDays()
        val parts = patterns().parts
        assertThat(parts.single { it.part == BodyPart.LOWER_BACK }.headline).isEqualTo(PartHeadline("basketball", null))
        val hip = parts.single { it.part == BodyPart.HIP_FLEXOR_LEFT }
        assertThat(hip.headline).isEqualTo(PartHeadline(null, "strength_training"))
        assertThat(hip.patterns.single { it.typeKey == "strength_training" }.let { listOf(it.n, it.worse, it.better) }).containsExactly(5, 1, 4)
        assertThat(parts.map { it.part }).containsExactly(BodyPart.LOWER_BACK, BodyPart.HIP_FLEXOR_LEFT)
    }

    // --- ADR 0010 section 6: journal items as previous-day events ---

    private fun massage(s: Series, count: Int, outcome: BodyAnswer = BodyAnswer.BETTER, item: JournalItem = JournalItem.SPORTS_MASSAGE, parts: List<BodyPart> = listOf(BodyPart.LOWER_BACK)) =
        repeat(count) { s.obs(outcome, "run", journalItem = item, parts = parts) }

    @Test
    fun `massage on the lower back the day before 5 better observations is an OK BETTER journal pattern and the workout pattern still counts them`() {
        val s = Series().obs(BodyAnswer.WORSE, "run")
        massage(s, 5)
        s.otherDays(3)
        val p = journalPattern(JournalItem.SPORTS_MASSAGE)
        assertThat(p.typeKey).isNull()
        assertThat(listOf(p.n, p.worse, p.same, p.better)).containsExactly(5, 0, 0, 5)
        assertThat(p.status).isEqualTo(PatternStatus.OK)
        assertThat(p.direction).isEqualTo(PatternDirection.BETTER)
        assertThat(p.otherDays).isEqualTo(OtherDays(4, 1, 3, 0))
        assertThat(p.auto).isEqualTo(5)
        assertThat(pattern("run").n).isEqualTo(9)
        assertThat(lowerBack().headline.better).isEqualTo("JOURNAL:SPORTS_MASSAGE")
    }

    @Test
    fun `a whole-body massage with no parts attributes to any part but a massage on another part does not`() {
        val whole = Series().obs(BodyAnswer.WORSE, "run")
        massage(whole, 2, parts = emptyList())
        massage(whole, 2, parts = listOf(BodyPart.LOWER_BACK))
        massage(whole, 2, parts = listOf(BodyPart.NECK_BACK))
        assertThat(journalPattern(JournalItem.SPORTS_MASSAGE).n).isEqualTo(4)
    }

    @Test
    fun `lifestyle and stress items are never attributed to a body part`() {
        val s = Series().obs(BodyAnswer.WORSE, "run")
        massage(s, 6, item = JournalItem.ALCOHOL, parts = emptyList())
        massage(s, 1, item = JournalItem.ILL, parts = emptyList())
        assertThat(lowerBack().patterns.mapNotNull { it.journalItem }).isEmpty()
        assertThat(lowerBack().headline.better).isNull()
    }

    @Test
    fun `a tagged observation gets no journal attribution`() {
        val s = Series().obs(BodyAnswer.WORSE, "run")
        repeat(5) {
            val id = nextId++
            repo.activities += activity(id, "run", "${start.plusDays(1 + 2L * (it + 1)).minusDays(1)}T18:00:00")
            val date = start.plusDays(1 + 2L * (it + 1))
            journal.upsert(TEST_USER, entry(date.minusDays(1), JournalItem.SPORTS_MASSAGE, emptyList()))
            repo.upsert(TEST_USER, answer(date.toString(), BodyAnswer.BETTER, tag = id))
        }
        assertThat(lowerBack().patterns.mapNotNull { it.journalItem }).isEmpty()
        assertThat(s.part).isEqualTo(BodyPart.LOWER_BACK)
    }

    @Test
    fun `journal patterns are ranked with the workout patterns, equal ranks keep catalogue order`() {
        val s = Series().obs(BodyAnswer.WORSE, "run")
        repeat(5) { s.obs(BodyAnswer.BETTER, "run", journalItem = JournalItem.SAUNA) }
        repeat(5) { s.obs(BodyAnswer.BETTER, "run", journalItem = JournalItem.SPORTS_MASSAGE, parts = emptyList()) }
        s.otherDays(3)
        // The "run" pattern has 11 observations of which only 5 BETTER; the journal patterns are all BETTER (ADR 0009 order: share desc).
        assertThat(lowerBack().patterns.map { it.journalItem to it.typeKey }).containsExactly(
            JournalItem.SPORTS_MASSAGE to null, JournalItem.SAUNA to null, null to "run",
        )
    }

    @Test
    fun `a headline tie between a workout and a journal pattern goes to the workout pattern`() {
        val s = Series().obs(BodyAnswer.WORSE, "run")
        repeat(5) { s.obs(BodyAnswer.BETTER, null, journalItem = JournalItem.SPORTS_MASSAGE) }
        s.otherDays(3)
        assertThat(pattern(null).direction).isEqualTo(PatternDirection.BETTER)
        assertThat(journalPattern(JournalItem.SPORTS_MASSAGE).direction).isEqualTo(PatternDirection.BETTER)
        assertThat(lowerBack().headline.better).isEqualTo("NO_WORKOUT")
    }

    @Test
    fun `a recovery care entry on the observation day or two days before gives no journal attribution but the day before does`() {
        val s = Series().obs(BodyAnswer.WORSE, "run")
        repeat(5) { s.obs(BodyAnswer.BETTER, "run") }
        val dates = lowerBack().patterns.single { it.typeKey == "run" }.observations.map { it.date }
        // D and D - 2 for every observation, but D - 1 for none: no journal pattern at all
        dates.forEach {
            journal.upsert(TEST_USER, entry(it, JournalItem.SPORTS_MASSAGE, emptyList()))
            journal.upsert(TEST_USER, entry(it.minusDays(2), JournalItem.SAUNA, emptyList()))
        }
        assertThat(lowerBack().patterns.mapNotNull { it.journalItem }).isEmpty()
        // control: D - 1 for exactly one observation attributes exactly that one
        journal.upsert(TEST_USER, entry(dates.last().minusDays(1), JournalItem.SPORTS_MASSAGE, emptyList()))
        val p = journalPattern(JournalItem.SPORTS_MASSAGE)
        assertThat(p.n).isEqualTo(1)
        assertThat(p.observations.map { it.date }).containsExactly(dates.last())
        assertThat(lowerBack().patterns.mapNotNull { it.journalItem }).containsExactly(JournalItem.SPORTS_MASSAGE)
    }
}

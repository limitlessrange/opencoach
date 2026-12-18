package dev.opencoach.core.journal

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.insights.InsightsWorld
import dev.opencoach.core.insights.effectDays
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/** The insights page: the effect cards and the journal cards of one request, with the daily series read once when that is enough. */
class InsightsPageServiceTest {
    private val world = InsightsWorld()
    private val today = world.today
    private val repo = FakeJournalRepository()

    private fun entry(date: LocalDate, item: JournalItem) =
        repo.upsert(TEST_USER, JournalEntry(date, item, null, emptyList(), EntrySource.USER, null, Instant.EPOCH, Instant.EPOCH))

    /** Entries on [first] + k * [stride], each with a next-morning spike. */
    private fun log(item: JournalItem, first: LocalDate, count: Int = 6, stride: Long = 30, hrv: Int = -10) {
        for (k in 0 until count) {
            val day = first.plusDays(k * stride)
            entry(day, item)
            world.spike(day.plusDays(1), hrv = hrv)
        }
    }

    private val journalService
        get() = JournalInsightsService(repo, FakeJournalQueries(), world.queries, world.inputs.effectDays(), world.inputs, world.clock, world.zone)

    /** The page on the world's data; the samples are in place after `world.service()`. */
    private fun page(): InsightsPage {
        val insights = world.service()
        return InsightsPageService(insights, journalService).page(TEST_USER)
    }

    private fun resetCounts() {
        world.inputs.daysCalls = 0
        world.inputs.sampleCalls = 0
    }

    private val firstWorkout = today.minusDays(250)

    private fun workouts() = world.series("yoga", firstWorkout, count = 5, stride = 30, hrv = 6)

    private fun separately(): InsightsPage {
        val result = world.service().insights(TEST_USER)
        return InsightsPage(result, journalService.insights(TEST_USER, result.asOf))
    }

    @Test
    fun `a journal that starts after the first workout reads the days and the samples once for both`() {
        workouts()
        log(JournalItem.ALCOHOL, firstWorkout.plusDays(60))
        val expected = separately()
        world.service()
        resetCounts()

        val page = page()

        assertThat(world.inputs.daysCalls).isEqualTo(1)
        assertThat(world.inputs.sampleCalls).isEqualTo(1)
        assertThat(page.effects.cards).isNotEmpty()
        assertThat(page.journal.cards).isNotEmpty()
        assertThat(page).isEqualTo(expected)
    }

    @Test
    fun `a journal that starts on the day of the first workout still shares the read`() {
        workouts()
        log(JournalItem.ALCOHOL, firstWorkout)
        val expected = separately()
        resetCounts()

        val page = page()

        assertThat(world.inputs.daysCalls).isEqualTo(1)
        assertThat(world.inputs.sampleCalls).isEqualTo(1)
        assertThat(page).isEqualTo(expected)
    }

    @Test
    fun `a journal that starts before the first workout shares one longer read and no card changes`() {
        workouts()
        log(JournalItem.ALCOHOL, firstWorkout.minusDays(100))
        val expected = separately()
        resetCounts()

        val page = page()

        assertThat(world.inputs.daysCalls).isEqualTo(1)
        assertThat(world.inputs.sampleCalls).isEqualTo(1)
        assertThat(page).isEqualTo(expected)
        assertThat(page.effects.cards).isNotEmpty()
        assertThat(page.journal.cards).isNotEmpty()
    }

    @Test
    fun `a series that was read for less than the journal needs is not used`() {
        workouts()
        log(JournalItem.ALCOHOL, firstWorkout.minusDays(100))
        val tooShort = checkNotNull(world.service().evaluate(TEST_USER, today).series)
        val expected = journalService.insights(TEST_USER, today)
        resetCounts()

        val journal = journalService.insights(TEST_USER, today, journalService.entries(TEST_USER), tooShort)

        assertThat(world.inputs.daysCalls).isEqualTo(1)
        assertThat(journal).isEqualTo(expected)
        assertThat(journal.cards).isNotEmpty()
    }

    @Test
    fun `with no typed workout the insights read nothing and the journal reads its own`() {
        world.session(null, firstWorkout) // an activity without a type is no workout
        log(JournalItem.ALCOHOL, firstWorkout.plusDays(60))
        world.service() // fills the samples
        val expected = journalService.insights(TEST_USER, today)
        resetCounts()

        val page = page()

        assertThat(page.effects.cards).isEmpty()
        assertThat(world.inputs.daysCalls).isEqualTo(1)
        assertThat(world.inputs.sampleCalls).isEqualTo(1)
        assertThat(page.journal).isEqualTo(expected)
        assertThat(page.journal.cards).isNotEmpty()
    }

    @Test
    fun `without journal entries the page has the effect cards and an empty journal`() {
        workouts()

        val page = page()

        assertThat(page.journal).isEqualTo(JournalInsights(JournalInsightsService.MIN_DAYS, null, emptyList()))
        assertThat(page.effects).isEqualTo(world.service().insights(TEST_USER))
    }

    @Test
    fun `the page is judged for the day of the effect cards`() {
        workouts()
        log(JournalItem.SAUNA, firstWorkout.plusDays(10))

        val page = page()

        assertThat(page.effects.asOf).isEqualTo(today)
        assertThat(page.journal.startedOn).isEqualTo(firstWorkout.plusDays(10))
    }
}

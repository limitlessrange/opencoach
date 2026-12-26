package dev.opencoach.core.sync

import dev.opencoach.core.model.DateRange
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class SyncPlannerTest {
    private val today = LocalDate.parse("2026-11-18")
    private val settings = SyncSettings(zone = ZoneOffset.UTC, backfillDays = 100, perDayBackfillDays = 3, overlapDays = 3)

    private fun d(offsetFromToday: Long): LocalDate = today.plusDays(offsetFromToday)
    private fun range(from: Long, to: Long) = DateRange(d(from), d(to))

    private fun state(
        stream: SyncStream,
        oldest: Long? = null,
        newest: Long? = null,
        complete: Boolean = false,
    ) = SyncState(
        stream = stream,
        oldestSyncedDate = oldest?.let(::d),
        newestSyncedDate = newest?.let(::d),
        backfillCompletedAt = Instant.EPOCH.takeIf { complete },
    )

    private fun plan(state: SyncState) = SyncPlanner.plan(state.stream, state, today, settings)

    private fun planKeeping(state: SyncState, keepFrom: Long?) = SyncPlanner.plan(state.stream, state, today, settings, keepFrom?.let(::d))

    @Test
    fun `a first day kept later than the floor ends the backfill there, and it still completes`() {
        val plan = planKeeping(SyncState.initial(SyncStream.SLEEP), keepFrom = -50) // the floor is today - 99

        assertThat(plan.chunks).containsExactly(range(-30, 0), range(-50, -31))
        assertThat(plan.completesBackfill).isTrue()
    }

    @Test
    fun `a first day kept equal to the floor changes nothing, and so does none or an earlier one`() {
        val everything = plan(SyncState.initial(SyncStream.SLEEP))

        assertThat(planKeeping(SyncState.initial(SyncStream.SLEEP), keepFrom = -99)).isEqualTo(everything)
        assertThat(planKeeping(SyncState.initial(SyncStream.SLEEP), keepFrom = -200)).describedAs("before the lowest day").isEqualTo(everything)
        assertThat(planKeeping(SyncState.initial(SyncStream.SLEEP), keepFrom = null)).isEqualTo(everything)
        assertThat(planKeeping(SyncState.initial(SyncStream.SLEEP), keepFrom = -98).chunks.last()).describedAs("one day above the floor").isEqualTo(range(-98, -93))
    }

    @Test
    fun `an unfinished backfill that the first day kept cuts is done, with nothing fetched below it`() {
        val state = state(SyncStream.SLEEP, oldest = -60, newest = 0, complete = false)

        val plan = planKeeping(state, keepFrom = -50)

        assertThat(plan.chunks).describedAs("only the re-read of the last days").containsExactly(range(-3, 0))
        assertThat(plan.completesBackfill).isTrue()
        assertThat(planKeeping(state, keepFrom = null).chunks).describedAs("without a choice the backfill goes on").contains(range(-91, -61))
    }

    @Test
    fun `the re-read of the last days never starts before the first day kept, and equal to it is allowed`() {
        val done = state(SyncStream.SLEEP, oldest = -90, newest = -1, complete = true)

        assertThat(planKeeping(done, keepFrom = null).chunks).describedAs("the overlap is 3 days before newest").containsExactly(range(-4, 0))
        assertThat(planKeeping(done, keepFrom = -4).chunks).describedAs("equal").containsExactly(range(-4, 0))
        assertThat(planKeeping(done, keepFrom = -2).chunks).describedAs("later than the overlap").containsExactly(range(-2, 0))
        assertThat(planKeeping(done, keepFrom = -10).chunks).describedAs("earlier than the overlap").containsExactly(range(-4, 0))
        val gap = state(SyncStream.SLEEP, oldest = -90, newest = -40, complete = true)
        assertThat(planKeeping(gap, keepFrom = -10).chunks).describedAs("after a long pause only from the first day kept").containsExactly(range(-10, 0))
    }

    @Test
    fun `a snapshot stream and the per-day streams are cut by the first day kept too`() {
        assertThat(planKeeping(SyncState.initial(SyncStream.WEIGHT_GOAL), keepFrom = -5).chunks).containsExactly(DateRange.single(today))
        assertThat(planKeeping(SyncState.initial(SyncStream.FOOD_LOG), keepFrom = -50).chunks.last().start).describedAs("the food log's 120 days stop at the first day kept").isEqualTo(d(-50))
    }

    @Test
    fun `first run backfills newest first and clips the last chunk at the floor`() {
        val plan = plan(SyncState.initial(SyncStream.SLEEP)) // chunk 31 days, floor = today - 99

        assertThat(plan.chunks).containsExactly(range(-30, 0), range(-61, -31), range(-92, -62), range(-99, -93))
        assertThat(plan.completesBackfill).isTrue()
    }

    @Test
    fun `chunks are contiguous and never larger than the stream limit`() {
        for (stream in SyncStream.entries.filter { it.kind == SyncStream.Kind.RANGE }) {
            val chunks = plan(SyncState.initial(stream)).chunks

            assertThat(chunks).allSatisfy { assertThat(it.days).isLessThanOrEqualTo(stream.maxChunkDays.toLong()) }
            assertThat(chunks.first().end).isEqualTo(today)
            assertThat(chunks.last().start).isEqualTo(d(-(maxOf(settings.backfillDays, stream.minBackfillDays) - 1L)))
            chunks.zipWithNext { newer, older -> assertThat(older.end).isEqualTo(newer.start.minusDays(1)) }
        }
    }

    @Test
    fun `weight backfills 365 days even when the configured window is shorter, in chunks of 31 days`() {
        val plan = plan(SyncState.initial(SyncStream.WEIGHT))

        assertThat(plan.chunks).hasSize(12)
        assertThat(plan.chunks.first()).isEqualTo(range(-30, 0))
        assertThat(plan.chunks.last().start).isEqualTo(d(-364))
        assertThat(plan.completesBackfill).isTrue()
    }

    @Test
    fun `a longer configured window wins over the weight minimum`() {
        val plan = SyncPlanner.plan(SyncStream.WEIGHT, SyncState.initial(SyncStream.WEIGHT), today, settings.copy(backfillDays = 400))

        assertThat(plan.chunks.last().start).isEqualTo(d(-399))
    }

    @Test
    fun `the food log backfills 120 days one request per day even when the per-day window is 3, newest first`() {
        val plan = plan(SyncState.initial(SyncStream.FOOD_LOG))

        assertThat(plan.chunks).hasSize(120)
        assertThat(plan.chunks.first()).isEqualTo(range(0, 0))
        assertThat(plan.chunks.last()).isEqualTo(range(-119, -119))
        assertThat(plan.completesBackfill).isTrue()
    }

    @Test
    fun `a longer per-day window wins over the food log minimum, and other per-day streams keep the short window`() {
        val long = SyncPlanner.plan(SyncStream.FOOD_LOG, SyncState.initial(SyncStream.FOOD_LOG), today, settings.copy(perDayBackfillDays = 150))
        assertThat(long.chunks).hasSize(150)

        val heartRate = plan(SyncState.initial(SyncStream.DAILY_HEART_RATE))
        assertThat(heartRate.chunks).containsExactly(range(0, 0), range(-1, -1), range(-2, -2))
    }

    @Test
    fun `a resumed food log backfill continues below the oldest day and starts with the overlap`() {
        val plan = plan(state(SyncStream.FOOD_LOG, oldest = -100, newest = 0))

        assertThat(plan.chunks.take(4)).containsExactly(range(-3, -3), range(-2, -2), range(-1, -1), range(0, 0))
        assertThat(plan.chunks.drop(4).first()).isEqualTo(range(-101, -101))
        assertThat(plan.chunks.last()).isEqualTo(range(-119, -119))
    }

    @Test
    fun `the weight goal is a snapshot of today`() {
        val plan = plan(SyncState.initial(SyncStream.WEIGHT_GOAL))

        assertThat(plan.chunks).containsExactly(DateRange.single(today))
    }

    @Test
    fun `first run of a stream with a large chunk limit is a single chunk`() {
        val plan = plan(SyncState.initial(SyncStream.DAILY_SUMMARY))

        assertThat(plan.chunks).containsExactly(range(-99, 0))
    }

    @Test
    fun `resumed backfill continues below oldest and starts with incremental overlap`() {
        val plan = plan(state(SyncStream.SLEEP, oldest = -61, newest = 0))

        assertThat(plan.chunks).containsExactly(range(-3, 0), range(-92, -62), range(-99, -93))
        assertThat(plan.completesBackfill).isTrue()
    }

    @Test
    fun `completed backfill only syncs incrementally with overlap`() {
        val plan = plan(state(SyncStream.SLEEP, oldest = -99, newest = -2, complete = true))

        assertThat(plan.chunks).containsExactly(range(-5, 0))
        assertThat(plan.completesBackfill).isFalse()
    }

    @Test
    fun `incremental sync after a long pause is chunked forward`() {
        val plan = plan(state(SyncStream.SLEEP, oldest = -99, newest = -70, complete = true))

        assertThat(plan.chunks).containsExactly(range(-73, -43), range(-42, -12), range(-11, 0))
    }

    @Test
    fun `overlap never reaches before oldest`() {
        val plan = plan(state(SyncStream.SLEEP, oldest = -1, newest = 0))

        assertThat(plan.chunks.first()).isEqualTo(range(-1, 0))
    }

    @Test
    fun `newest equal to today re-fetches the overlap window`() {
        val plan = plan(state(SyncStream.STRESS, oldest = -99, newest = 0, complete = true))

        assertThat(plan.chunks).containsExactly(range(-3, 0))
    }

    @Test
    fun `newest after today is clamped so no range reaches into the future`() {
        val plan = plan(state(SyncStream.STRESS, oldest = -99, newest = 5, complete = true))

        assertThat(plan.chunks).containsExactly(range(-3, 0))
    }

    @Test
    fun `oldest and newest both after today still yield a valid plan`() {
        val plan = plan(state(SyncStream.STRESS, oldest = 3, newest = 5, complete = true))

        assertThat(plan.chunks).containsExactly(range(0, 0))
    }

    @Test
    fun `per-day stream uses the shorter window one day at a time`() {
        val plan = plan(SyncState.initial(SyncStream.DAILY_HEART_RATE))

        assertThat(plan.chunks).containsExactly(range(0, 0), range(-1, -1), range(-2, -2))
        assertThat(plan.completesBackfill).isTrue()
    }

    @Test
    fun `snapshot stream is fetched for today only and counts as backfilled`() {
        for (stream in listOf(SyncStream.FITNESS_AGE, SyncStream.HEART_RATE_ZONES)) {
            val fresh = plan(SyncState.initial(stream))
            val later = plan(state(stream, oldest = -1, newest = 0, complete = true))

            assertThat(fresh).isEqualTo(SyncPlan(listOf(range(0, 0)), completesBackfill = true))
            assertThat(later.chunks).containsExactly(range(0, 0))
        }
    }

    @ParameterizedTest(name = "oldest {0} is at or past the floor -> no backfill chunks")
    @CsvSource("-99", "-100", "-250")
    fun `backfill already past the floor plans no backfill but completes it`(oldest: Long) {
        val plan = plan(state(SyncStream.SLEEP, oldest = oldest, newest = 0))

        assertThat(plan.chunks).containsExactly(range(-3, 0))
        assertThat(plan.completesBackfill).isTrue()
    }

    @Test
    fun `oldest just inside the floor plans a single day`() {
        val plan = plan(state(SyncStream.SLEEP, oldest = -98, newest = 0))

        assertThat(plan.chunks).containsExactly(range(-3, 0), range(-99, -99))
    }
}

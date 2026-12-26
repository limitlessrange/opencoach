package dev.opencoach.app.scheduling

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.opencoach.app.settings.RetentionProperties
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.app.scope.UserScope
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** ADR 0046 section 2.1 and 2.2: the plan the job hands the store (cutoffs, `0`, 30 days at least), every user in their own scope, one failure never stops the next. */
class GarminDataRetentionTest {

    private val now = Instant.parse("2026-12-22T01:00:00Z")
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val sync = SyncProperties(zone = zone)

    private class Users(val all: List<Long>, val enabled: List<Long> = all) : SyncUsers {
        override fun enabledUserIds() = enabled.map(::UserId)
        override fun allUserIds() = all.map(::UserId)
        override fun isEnabled(userId: UserId) = userId.value in enabled
        override fun ownerId(): UserId? = all.minOrNull()?.let(::UserId)
    }

    private class Store(val failing: Set<Long> = emptySet(), val result: GarminRetentionResult = GarminRetentionResult(2, 1)) : GarminRetentionStore {
        val calls = mutableListOf<Triple<Long, Long?, GarminRetentionPlan>>()

        override fun purge(userId: Long, plan: GarminRetentionPlan): GarminRetentionResult {
            calls += Triple(userId, UserScope.currentUserId(), plan)
            if (userId in failing) throw IllegalStateException("LEAK-detail of a row")
            return result
        }
    }

    private fun job(store: Store, users: Users = Users(listOf(1)), settings: RetentionProperties = RetentionProperties()) = GarminDataRetention(store, users, settings, sync, clock)

    private fun <T> logged(block: () -> T): Pair<T, List<String>> {
        val logger = LoggerFactory.getLogger(GarminDataRetention::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        try {
            val result = block()
            return result to appender.list.map { it.level.toString() + " " + it.formattedMessage }
        } finally {
            logger.detachAppender(appender)
        }
    }

    @Test
    fun `the defaults are 90 days of raw, 1 day of a finished file and 30 days of a failed one, in the person's zone`() {
        val plan = job(Store()).plan()

        // Today is 2026-12-22 in Amsterdam (02:00 local): day 90 is 2026-09-23, kept; the cutoff is its first instant.
        assertThat(plan.rawBeforeDate).isEqualTo(LocalDate.parse("2026-09-23"))
        assertThat(plan.rawBefore).isEqualTo(Instant.parse("2026-09-22T22:00:00Z"))
        assertThat(plan.fitFileBefore).isEqualTo(Instant.parse("2026-12-21T01:00:00Z"))
        assertThat(plan.failedFitFileBefore).isEqualTo(Instant.parse("2026-11-22T01:00:00Z"))
        assertThat(plan.batchSize).isEqualTo(200)
        assertThat(plan.maxRows).isEqualTo(20_000)
    }

    @Test
    fun `0 is keep for ever for each of the three, and with all three at 0 the store is still called for the parts that are no setting`() {
        val store = Store()

        assertThat(job(store, settings = RetentionProperties(0, 1, 30)).plan().rawBefore).isNull()
        assertThat(job(store, settings = RetentionProperties(90, 0, 30)).plan().fitFileBefore).isNull()
        assertThat(job(store, settings = RetentionProperties(90, 1, 0)).plan().failedFitFileBefore).isNull()
        assertThat(store.calls).isEmpty()

        // Location keys, the cut of stored routes and the files of a person whose routes are off run every night (ADR 0046 section 2.3 and 2.4).
        job(store, settings = RetentionProperties(0, 0, 0)).purge()
        assertThat(store.calls).hasSize(1)
        val plan = store.calls.single().third
        assertThat(plan.rawBefore).isNull()
        assertThat(plan.fitFileBefore).isNull()
        assertThat(plan.failedFitFileBefore).isNull()
    }

    @Test
    fun `1 to 29 days of raw count as 30 with one WARN at start, 30 and 90 and 0 give none, a negative number is refused`() {
        val plan = job(Store(), settings = RetentionProperties(rawDays = 7)).plan()
        assertThat(plan.rawBeforeDate).isEqualTo(LocalDate.parse("2026-11-22"))

        val (_, raised) = logged { job(Store(), settings = RetentionProperties(rawDays = 29)).warnWhenRaised() }
        assertThat(raised.single()).startsWith("WARN").contains("raw-days=29", "30 days are kept")
        for (days in listOf(0, 30, 90)) assertThat(logged { job(Store(), settings = RetentionProperties(rawDays = days)).warnWhenRaised() }.second).isEmpty()
        assertThatThrownBy { RetentionProperties(rawDays = -1) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { RetentionProperties(fitFileDays = -1) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { RetentionProperties(failedFitFileDays = -1) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `every user is visited, a disabled one too, each in their own scope, and a failing person does not stop the next one nor leak a value into the log`() {
        val store = Store(failing = setOf(2L))
        val users = Users(all = listOf(1, 2, 3), enabled = listOf(1, 3))

        val (total, lines) = logged { job(store, users).purge() }

        assertThat(store.calls.map { it.first }).containsExactly(1L, 2L, 3L)
        assertThat(store.calls).allSatisfy { assertThat(it.second).isEqualTo(it.first) }
        assertThat(total).describedAs("persons 1 and 3 give 3 each").isEqualTo(6)
        val text = lines.joinToString("\n")
        assertThat(text).contains("user 2 failed (IllegalStateException)", "cleared raw of 2 rows, deleted 1 FIT files, took the location out of 0 activities, cut 0 routes of user 1")
        assertThat(text).doesNotContain("LEAK-detail")
        assertThat(UserScope.currentUserId()).describedAs("no scope is left behind").isNull()
    }

    @Test
    fun `a part that failed is still reported with the counts of what was done`() {
        val (total, lines) = logged { job(Store(result = GarminRetentionResult(5, 2, partsFailed = 1))).purge() }

        assertThat(total).isEqualTo(7)
        assertThat(lines.single()).contains("cleared raw of 5 rows, deleted 2 FIT files, took the location out of 0 activities, cut 0 routes of user 1 (1 parts failed)")
        val onlyFailures = logged { job(Store(result = GarminRetentionResult(0, 0, partsFailed = 2))).purge() }.second
        assertThat(onlyFailures.single()).contains("(2 parts failed)")
    }

    @Test
    fun `a person with nothing to clear is not logged`() {
        val (_, lines) = logged { job(Store(result = GarminRetentionResult(0, 0))).purge() }

        assertThat(lines).isEmpty()
    }
}

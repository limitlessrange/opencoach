package dev.opencoach.app.scheduling

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.opencoach.app.account.ChatsPreview
import dev.opencoach.app.account.HistoryPreview
import dev.opencoach.app.account.OwnRetention
import dev.opencoach.app.account.OwnRetentionStore
import dev.opencoach.app.account.OwnTable
import dev.opencoach.app.account.Purged
import dev.opencoach.app.account.RetentionChange
import dev.opencoach.app.account.RetentionChoice
import dev.opencoach.app.account.RetentionPut
import dev.opencoach.app.account.StoredRetention
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.MutableClock
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** ADR 0049 section 2.4: every user, disabled ones too, each in its own scope, one person's failure never stops the next, ids and counts in the log. */
class OwnRetentionJobTest {

    private val clock = MutableClock(Instant.parse("2026-12-22T03:50:00Z"))
    private val zone = ZoneId.of("Europe/Amsterdam")

    private class Users(val enabled: List<Long>, val all: List<Long>) : SyncUsers {
        override fun enabledUserIds() = enabled.map(::UserId)
        override fun allUserIds() = all.map(::UserId)
        override fun isEnabled(userId: UserId) = userId.value in enabled
        override fun ownerId(): UserId? = all.minOrNull()?.let(::UserId)
    }

    /** [rows] by user; a user in [unreadable] fails on read, one in [failingTable] fails on its table "sleep". */
    private class Store(
        val rows: Map<Long, StoredRetention>,
        val unreadable: Set<Long> = emptySet(),
        val failingTable: Set<Long> = emptySet(),
    ) : OwnRetentionStore {
        val scopes = mutableListOf<Pair<Long, Long?>>()

        override fun read(userId: Long): StoredRetention? {
            if (userId in unreadable) throw IllegalStateException("LEAK-detail of the read")
            return rows[userId]
        }

        override fun put(userId: Long, change: RetentionChange, confirmed: Boolean, now: Instant): RetentionPut = RetentionPut.Saved(change.over(RetentionChoice.EVERYTHING))
        override fun previewHistory(userId: Long, keepFrom: LocalDate, today: LocalDate, zone: ZoneId) = HistoryPreview(keepFrom, 0, 0)
        override fun previewChats(userId: Long, keepFrom: LocalDate, zone: ZoneId) = ChatsPreview(keepFrom, 0)

        override fun purge(userId: Long, began: StoredRetention, table: OwnTable, keepFrom: LocalDate, today: LocalDate, zone: ZoneId): Purged {
            scopes += userId to UserScope.currentUserId()
            if (userId in failingTable && table.name == "sleep") throw IllegalStateException("LEAK-detail of the table")
            return Purged(1)
        }
    }

    private fun old(history: Int? = 12, chats: Int? = null) = StoredRetention(RetentionChoice(history, chats), Instant.parse("2026-12-01T00:00:00Z"))

    private fun <T> logged(block: () -> T): Pair<T, List<String>> {
        val logger = LoggerFactory.getLogger(OwnRetentionJob::class.java) as Logger
        val retentionLogger = LoggerFactory.getLogger("dev.opencoach.app.account.OwnRetention") as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        retentionLogger.addAppender(appender)
        try {
            val result = block()
            return result to appender.list.map { it.level.toString() + " " + it.formattedMessage }
        } finally {
            logger.detachAppender(appender)
            retentionLogger.detachAppender(appender)
        }
    }

    @Test
    fun `every user is visited, a disabled one too, each inside its own user scope`() {
        val store = Store(mapOf(1L to old(), 2L to old(), 3L to old()))
        val job = OwnRetentionJob(OwnRetention(store, clock, zone), Users(enabled = listOf(1, 3), all = listOf(1, 2, 3)))

        val (removed, _) = logged { job.purge() }

        assertThat(store.scopes.map { it.first }.toSet()).describedAs("user 2 is disabled and is visited").containsExactlyInAnyOrder(1L, 2L, 3L)
        assertThat(store.scopes).describedAs("the scope at the time of each delete is that user's").allSatisfy { assertThat(it.second).isEqualTo(it.first) }
        assertThat(removed).isEqualTo(store.scopes.size)
        assertThat(UserScope.currentUserId()).describedAs("no scope is left behind").isNull()
    }

    @Test
    fun `a person who cannot be read or whose table fails does not stop the next person, and the log holds ids and counts only`() {
        val store = Store(mapOf(1L to old(), 2L to old(), 3L to old()), unreadable = setOf(1L), failingTable = setOf(2L))
        val job = OwnRetentionJob(OwnRetention(store, clock, zone), Users(enabled = listOf(1, 2, 3), all = listOf(1, 2, 3)))

        val (removed, lines) = logged { job.purge() }

        val third = store.scopes.filter { it.first == 3L }
        assertThat(third).describedAs("user 3 was done after 1 failed to read and 2 failed in a table").isNotEmpty()
        assertThat(store.scopes.none { it.first == 1L }).describedAs("nothing is deleted for a person whose row could not be read").isTrue()
        assertThat(store.scopes.filter { it.first == 2L }.map { it.first }).describedAs("the tables after the failing one were still tried for user 2").hasSizeGreaterThan(1)
        assertThat(removed).isEqualTo(store.scopes.size - 1)
        val text = lines.joinToString("\n")
        assertThat(text).contains("user 1 failed (IllegalStateException)", "user 2 stopped", "1 tables failed", "removed ${third.size} rows of user 3")
        assertThat(text).describedAs("no message of an exception, no table content").doesNotContain("LEAK-detail")
    }

    @Test
    fun `a person with no row, a null choice or a choice of the last hour is not touched and not logged`() {
        val fresh = StoredRetention(RetentionChoice(12, 3), clock.instant().minusSeconds(60))
        val store = Store(mapOf(2L to StoredRetention(RetentionChoice(null, null), Instant.parse("2026-12-01T00:00:00Z")), 3L to fresh))
        val job = OwnRetentionJob(OwnRetention(store, clock, zone), Users(enabled = listOf(1, 2, 3), all = listOf(1, 2, 3)))

        val (removed, lines) = logged { job.purge() }

        assertThat(removed).isZero()
        assertThat(store.scopes).isEmpty()
        assertThat(lines).isEmpty()
    }
}

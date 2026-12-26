package dev.opencoach.app.account

import dev.opencoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** ADR 0049 section 2: the fixture's days and answers, and the job's fail-closed rules with a fake store. */
class OwnRetentionTest {

    private val zone = ZoneId.of("Europe/Amsterdam")
    private val clock = MutableClock(Instant.parse("2026-12-22T12:00:00Z"))
    private val fixture = JsonMapper.builder().build().readTree(Files.readString(Path.of("../../docs/adr/0049-fixtures/retention.json")))

    private class FakeStore(var stored: StoredRetention?, private val failing: Set<String> = emptySet()) : OwnRetentionStore {
        val purged = mutableListOf<Triple<Long, String, LocalDate>>()
        var readFails = false

        /** The person turns the choice back while the table of this name is being deleted: that table answers `turnedBack`. */
        var turnsBackAt: String? = null

        /** This table lost its first 200 rows in batches that committed, then a later batch failed. */
        var failsAfterBatchesAt: String? = null

        override fun read(userId: Long): StoredRetention? {
            if (readFails) throw IllegalStateException("database down")
            return stored
        }

        override fun put(userId: Long, change: RetentionChange, confirmed: Boolean, now: Instant): RetentionPut = RetentionPut.Saved(change.over(RetentionChoice.EVERYTHING))
        override fun previewHistory(userId: Long, keepFrom: LocalDate, today: LocalDate, zone: ZoneId) = HistoryPreview(keepFrom, 0, 0)
        override fun previewChats(userId: Long, keepFrom: LocalDate, zone: ZoneId) = ChatsPreview(keepFrom, 0)

        override fun purge(userId: Long, began: StoredRetention, table: OwnTable, keepFrom: LocalDate, today: LocalDate, zone: ZoneId): Purged {
            purged += Triple(userId, table.name, keepFrom)
            if (table.name in failing) throw IllegalStateException("secret detail of ${table.name}")
            if (table.name == turnsBackAt) return Purged(0, turnedBack = true)
            if (table.name == failsAfterBatchesAt) throw PartlyPurged(200, IllegalStateException("later batch"))
            return Purged(1)
        }
    }

    private fun stored(history: Int?, chats: Int?, age: Long = 7200) = StoredRetention(RetentionChoice(history, chats), clock.instant().minusSeconds(age))

    @Test
    fun `the first day kept is today minus the months, as the fixture says`() {
        for (case in fixture.get("keepFrom").values()) {
            val today = LocalDate.parse(case.get("today").asString())
            assertThat(FirstDayKept.of(today, case.get("months").asInt())).describedAs(case.toString()).isEqualTo(LocalDate.parse(case.get("keepFrom").asString()))
        }
    }

    @Test
    fun `a period that became shorter needs the yes, on every row of the fixture`() {
        fun choice(node: JsonNode) = RetentionChoice(node.get("history").takeUnless { it.isNull }?.asInt(), node.get("chats").takeUnless { it.isNull }?.asInt())
        for (case in fixture.get("needsConfirmation").values()) {
            assertThat(choice(case.get("put")).needsConfirmationOver(choice(case.get("stored")))).describedAs(case.toString()).isEqualTo(case.get("needed").asBoolean())
        }
    }

    @Test
    fun `a key that was not sent keeps the stored choice, a null that was sent keeps everything, and the yes covers only the keys sent`() {
        fun part(node: JsonNode, key: String) = if (node.has(key)) PartChange.Months(node.get(key).takeUnless { it.isNull }?.asInt()) else PartChange.Unchanged
        fun choice(node: JsonNode) = RetentionChoice(node.get("history").takeUnless { it.isNull }?.asInt(), node.get("chats").takeUnless { it.isNull }?.asInt())
        for (case in fixture.get("putOneGroup").values()) {
            val put = case.get("put")
            val change = RetentionChange(part(put, "history"), part(put, "chats"))
            val after = change.over(choice(case.get("stored")))
            assertThat(after).describedAs(case.toString()).isEqualTo(choice(case.get("after")))
            // In the fixture a row says confirmed:true exactly when a sent key became shorter; the group that was not sent never asks for a yes.
            assertThat(after.needsConfirmationOver(choice(case.get("stored")))).describedAs(case.toString()).isEqualTo(put.get("confirmed").asBoolean())
        }
        assertThat(RetentionChange(PartChange.Unchanged, PartChange.Unchanged).sendsNothing).isTrue()
        assertThat(RetentionChange(PartChange.Months(null), PartChange.Unchanged).sendsNothing).describedAs("an explicit null is a choice").isFalse()
    }

    @Test
    fun `only 12, 24 and 60 months of history and 3 and 12 of chats are valid, and null always is`() {
        assertThat(RetentionChoice.valid(null, null)).isTrue()
        assertThat(RetentionChoice.valid(12, 3)).isTrue()
        assertThat(RetentionChoice.valid(60, 12)).isTrue()
        assertThat(RetentionChoice.valid(6, null)).isFalse()
        assertThat(RetentionChoice.valid(null, 6)).isFalse()
        assertThat(RetentionChoice.valid(3, 3)).describedAs("3 months of history is not allowed").isFalse()
        assertThat(RetentionChoice.valid(12, 24)).isFalse()
    }

    @Test
    fun `no row deletes nothing and a failed read deletes nothing`() {
        val store = FakeStore(null)
        val retention = OwnRetention(store, clock, zone)

        assertThat(retention.purge(1)).isZero()
        assertThat(store.purged).isEmpty()

        store.stored = stored(12, 3)
        store.readFails = true
        assertThatThrownBy { retention.purge(1) }.isInstanceOf(IllegalStateException::class.java)
        assertThat(store.purged).isEmpty()
    }

    @Test
    fun `a row with both choices null deletes nothing`() {
        val store = FakeStore(stored(null, null))
        assertThat(OwnRetention(store, clock, zone).purge(1)).isZero()
        assertThat(store.purged).isEmpty()
    }

    @Test
    fun `a choice of less than an hour ago waits for the next night, exactly an hour old is done`() {
        val store = FakeStore(stored(12, 3, age = 3599))
        val retention = OwnRetention(store, clock, zone)
        assertThat(retention.purge(1)).describedAs("59 minutes 59 seconds").isZero()
        assertThat(store.purged).isEmpty()

        store.stored = stored(12, 3, age = 3600)
        assertThat(retention.purge(1)).isPositive()
        assertThat(store.purged).isNotEmpty()
    }

    @Test
    fun `the history choice names the History tables with its day, the chats choice the Chats tables with theirs, and nothing else`() {
        val store = FakeStore(stored(24, 3))

        OwnRetention(store, clock, zone).purge(7)

        val history = OwnTables.EXPORTED.filter { it.retention is Retention.History }.map { it.name }
        val chats = OwnTables.EXPORTED.filter { it.retention is Retention.Chats }.map { it.name }
        assertThat(store.purged.filter { it.third == LocalDate.parse("2024-12-22") }.map { it.second }).containsExactlyInAnyOrderElementsOf(history)
        assertThat(store.purged.filter { it.third == LocalDate.parse("2026-09-22") }.map { it.second }).containsExactlyInAnyOrderElementsOf(chats)
        assertThat(store.purged.map { it.first }.toSet()).containsExactly(7L)
        assertThat(store.purged).hasSize(history.size + chats.size)
    }

    @Test
    fun `the day is the server's, not UTC`() {
        // 23:30 UTC on the 22nd is 00:30 on the 23rd in Amsterdam.
        clock.now = Instant.parse("2026-12-22T23:30:00Z")
        val store = FakeStore(stored(12, null))

        OwnRetention(store, clock, zone).purge(1)

        assertThat(store.purged.map { it.third }.toSet()).containsExactly(LocalDate.parse("2025-12-23"))
    }

    @Test
    fun `a table that fails does not stop the next one, the others are done, and the failure names counts only`() {
        val store = FakeStore(stored(12, 3), failing = setOf("sleep"))

        val failure = runCatching { OwnRetention(store, clock, zone).purge(1) }.exceptionOrNull()

        assertThat(failure).isInstanceOf(RetentionIncomplete::class.java)
        val incomplete = failure as RetentionIncomplete
        assertThat(incomplete.failed).isEqualTo(1)
        assertThat(incomplete.removed).isEqualTo(store.purged.size - 1)
        assertThat(store.purged.map { it.second }).describedAs("the tables after sleep were tried").contains("stress", "coach_message", "weight_entry")
        assertThat(incomplete.message).doesNotContain("secret detail")
    }

    @Test
    fun `a table that fails after some batches went still counts those rows in the total`() {
        val store = FakeStore(stored(12, null)).also { it.failsAfterBatchesAt = "sleep" }

        val incomplete = runCatching { OwnRetention(store, clock, zone).purge(1) }.exceptionOrNull() as RetentionIncomplete

        assertThat(incomplete.failed).isEqualTo(1)
        assertThat(incomplete.removed).describedAs("the rows of the other tables, one each, and the 200 of the batches before the failure").isEqualTo(store.purged.size - 1 + 200)
    }

    @Test
    fun `a choice that is turned back during the run stops the run for this person, in both groups`() {
        val store = FakeStore(stored(12, 3)).apply { turnsBackAt = "sleep" }

        val removed = OwnRetention(store, clock, zone).purge(1)

        val names = store.purged.map { it.second }
        assertThat(names.last()).isEqualTo("sleep")
        assertThat(names).describedAs("no table after the one that saw the change, and the chats group is not started").doesNotContain("coach_message")
        assertThat(removed).describedAs("only what was removed before").isEqualTo(names.size - 1)
    }

    @Test
    fun `a turned back choice is not a failure, and a failing table before it is still reported`() {
        val store = FakeStore(stored(12, null), failing = setOf("hrv")).apply { turnsBackAt = "stress" }

        val failure = runCatching { OwnRetention(store, clock, zone).purge(1) }.exceptionOrNull()

        assertThat(failure).isInstanceOf(RetentionIncomplete::class.java)
        assertThat((failure as RetentionIncomplete).failed).isEqualTo(1)
        assertThat(store.purged.map { it.second }.last()).isEqualTo("stress")
    }

    @Test
    fun `a preview asks only for what was asked and uses the same first day`() {
        val retention = OwnRetention(FakeStore(null), clock, zone)

        assertThat(retention.preview(1, 12, null)).isEqualTo(RetentionPreview(HistoryPreview(LocalDate.parse("2025-12-22"), 0, 0), null))
        assertThat(retention.preview(1, null, 3)).isEqualTo(RetentionPreview(null, ChatsPreview(LocalDate.parse("2026-09-22"), 0)))
    }
}

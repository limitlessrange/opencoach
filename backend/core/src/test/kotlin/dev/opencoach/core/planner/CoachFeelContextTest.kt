package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.chat.ChatPrompts
import dev.opencoach.core.chat.DailyNotePrompts
import dev.opencoach.core.chat.PartOfDay
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.notify.FakeFeels
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.workout.workout
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0021 R42: the coach reads the per-workout feel label, never its note. */
class CoachFeelContextTest {
    private val note = "my knee and my boss, secret-feel-note-31"

    private class NoWeights : WeightQueries {
        override fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<WeightReading> = emptyList()
        override fun latest(userId: UserId, upTo: LocalDate): WeightReading? = null
        override fun garminGoalGrams(userId: UserId): Double? = null
    }

    private fun contextWithFeels(): CoachContext {
        val world = PlannerWorld().apply { enable() }
        world.workouts.activities += workout(1, "2026-11-27T08:00:00Z", "running")
        world.workouts.activities += workout(2, "2026-11-28T08:00:00Z", "cycling")
        world.workouts.activities += workout(3, "2026-10-01T08:00:00Z", "running") // older than 14 days
        val feels = FakeFeels()
        feels.save(TEST_USER, 1, Feel.HARD, note, world.clock.instant())
        feels.save(TEST_USER, 3, Feel.GOOD, null, world.clock.instant())
        val contexts = PlannerContexts(world.sig, world.calendar, world.recipes, WeightService(NoWeights(), world.clock, ZONE), world.workouts, world.clock, ZONE, feels = feels)
        return contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER))
    }

    @Test
    fun `the context lists the feel of an activity that has one and no feel key for one without`() {
        val history = contextWithFeels().history
        assertThat(history).hasSize(2)
        assertThat(history.single { it.typeKey == "running" }.feel).isEqualTo(Feel.HARD)
        assertThat(history.single { it.typeKey == "cycling" }.feel).isNull()

        @Suppress("UNCHECKED_CAST")
        val days = (dev.opencoach.core.json.MiniJson.parse(contextWithFeels().toJson()) as Map<String, Any?>)
            .let { (it["history"] as Map<String, Any?>)["last14Days"] as List<Map<String, Any?>> }
        assertThat(days.single { it["type"] == "running" }["feel"]).isEqualTo("HARD")
        assertThat(days.single { it["type"] == "cycling" }.keys).doesNotContain("feel")
    }

    @Test
    fun `the serialized context never holds a feel note`() {
        val json = contextWithFeels().toJson()
        assertThat(json).contains("\"feel\":\"HARD\"").doesNotContain("secret-feel-note-31").doesNotContain("my knee")
    }

    @Test
    fun `the chat, draft, adjust and daily note prompts carry the feel rule`() {
        val ctx = contextWithFeels()
        for (consults in listOf(false, true)) {
            assertThat(ChatPrompts.system(CoachProfile(), ctx, LocalTime.of(10, 0), consults = consults)).describedAs("chat consults=$consults").contains(PlannerPrompts.FEEL_RULE)
        }
        for (language in listOf("nl", "en")) {
            assertThat(PlannerPrompts.draftSystem(language)).describedAs("draft $language").contains(PlannerPrompts.FEEL_RULE)
            assertThat(PlannerPrompts.adjustSystem(language)).describedAs("adjust $language").contains(PlannerPrompts.FEEL_RULE)
        }
        for (part in PartOfDay.entries.filter { it != PartOfDay.NIGHT }) {
            assertThat(DailyNotePrompts.system(CoachProfile(), ctx, part, "09:00")).describedAs("daily note $part").contains(PlannerPrompts.FEEL_RULE)
        }
        assertThat(PlannerPrompts.FEEL_RULE).contains("GOOD").contains("HARD")
    }
}

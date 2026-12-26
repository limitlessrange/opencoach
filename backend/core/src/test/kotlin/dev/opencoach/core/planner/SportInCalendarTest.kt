package dev.opencoach.core.planner

import dev.opencoach.core.chat.ChatPrompts
import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.planner.port.BusyInterval
import dev.opencoach.core.profile.CoachProfile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalTime

/** ADR 0023 section 9: a busy span can carry the kind of training; the coach sees it and the prompts say what to do with it. */
class SportInCalendarTest {
    private val day = day(1)

    private fun context(vararg spans: LocalSpan) =
        guard(busy = mapOf(day to DayBusy(spans.toList(), false))).let {
            CoachContext("UTC", signals(), it, emptyList(), emptyList(), WeightFacts(null, null, null, null), emptyList())
        }

    @Test
    fun `the coach context names the sport of a busy span and leaves plain spans as they were`() {
        val json = context(
            LocalSpan(LocalTime.of(19, 0), LocalTime.of(20, 0), PlannedKind.YOGA),
            LocalSpan(LocalTime.of(9, 0), LocalTime.of(10, 0)),
        ).toJson()

        assertThat(json).contains("{\"start\":\"19:00\",\"end\":\"20:00\",\"sport\":\"YOGA\"}")
        assertThat(json).contains("{\"start\":\"09:00\",\"end\":\"10:00\"}")
    }

    @Test
    fun `a context without sports has no sport key in its busy spans`() {
        assertThat(context(LocalSpan(LocalTime.of(9, 0), LocalTime.of(10, 0))).toJson()).doesNotContain("\"sport\"")
    }

    @Test
    fun `the sport of an interval survives into the day's busy spans`() {
        val intervals = listOf(
            BusyInterval(instantAt(day, "19:00"), instantAt(day, "20:00"), false, PlannedKind.YOGA),
            BusyInterval(instantAt(day, "12:00"), instantAt(day, "13:00"), false),
        )
        val spans = PlannerContexts.busyByDay(intervals, listOf(day), ZONE).getValue(day).spans

        assertThat(spans.map { it.sport }).containsExactlyInAnyOrder(PlannedKind.YOGA, null)
    }

    @Test
    fun `the chat prompt carries the medical rule with consults on and off, and the planner prompts carry theirs (ADR 0025 A20)`() {
        for (consults in listOf(false, true)) {
            val chat = ChatPrompts.system(CoachProfile(), context(), LocalTime.of(10, 0), consults = consults)
            assertThat(chat).describedAs("consults=$consults").contains(PlannerPrompts.MEDICAL_RULE)
                .contains("no diagnosis, no medication or dose advice, no blood glucose or blood pressure advice")
                .contains("doctor (huisarts)").contains("never push a harder session or a bigger deficit")
                .contains("swelling, numbness or pain at night")
        }
        for (language in listOf("nl", "en")) {
            assertThat(PlannerPrompts.draftSystem(language)).contains(PlannerPrompts.MEDICAL_RULE_PLANNER)
            assertThat(PlannerPrompts.adjustSystem(language)).contains(PlannerPrompts.MEDICAL_RULE_PLANNER)
        }
    }

    @Test
    fun `the chat prompt and the week planner prompt carry the sport rule`() {
        val chat = ChatPrompts.system(CoachProfile(), context(), LocalTime.of(10, 0))
        val planner = PlannerPrompts.draftSystem("nl")

        for (prompt in listOf(chat, planner)) {
            assertThat(prompt).contains("\"sport\"").contains("count it as that day's training").contains("3 hours before")
        }
    }
}

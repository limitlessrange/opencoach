package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.call.CallReason
import dev.opencoach.core.call.ReasonCode
import dev.opencoach.core.chat.ChatPrompts
import dev.opencoach.core.chat.DailyNotePrompts
import dev.opencoach.core.chat.PartOfDay
import dev.opencoach.core.chat.ServiceCoachReads
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.profile.CoachProfile
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test
import java.time.LocalTime

/**
 * Issue 25 ("Sign worse is niet bekend"): the coach wrote a reason code to the person. Every prompt whose text the person reads carries the rule
 * that codes are never words for the person, the rule explains every reason code, and the context names the signal behind a SIGN_WORSE.
 */
class CoachPlainWordsTest {
    private fun context(): CoachContext {
        val world = PlannerWorld().apply { enable() }
        world.sig.current = signals(callLevel = CallLevel.EASY).copy(
            callReasons = listOf("SIGN_WORSE", "SIGN_WORSE", "READINESS"),
            callWorseSigns = listOf("HRV", "SLEEP_DURATION"),
        )
        return world.contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER))
    }

    @Test
    fun `todaysCall names the signal behind each SIGN_WORSE reason`() {
        val todaysCall = Regex("\"todaysCall\":\\{[^}]*\\}").find(context().toJson())?.value
        assertThat(todaysCall).contains("\"worseSigns\":[\"HRV\",\"SLEEP_DURATION\"]")
    }

    @Test
    fun `the chat, daily note, draft and adjust prompts forbid codes in the text the person reads`() {
        val ctx = context()
        for (consults in listOf(false, true)) {
            assertThat(ChatPrompts.system(CoachProfile(), ctx, LocalTime.of(10, 0), consults = consults)).describedAs("chat consults=$consults").contains(PlannerPrompts.PLAIN_WORDS_RULE)
        }
        for (part in PartOfDay.entries.filter { it != PartOfDay.NIGHT }) {
            assertThat(DailyNotePrompts.system(CoachProfile(), ctx, part, "09:00")).describedAs("daily note $part").contains(PlannerPrompts.PLAIN_WORDS_RULE)
        }
        for (language in listOf("nl", "en")) {
            assertThat(PlannerPrompts.draftSystem(language)).describedAs("draft $language").contains(PlannerPrompts.PLAIN_WORDS_RULE)
            assertThat(PlannerPrompts.adjustSystem(language)).describedAs("adjust $language").contains(PlannerPrompts.PLAIN_WORDS_RULE)
        }
    }

    @Test
    fun `a get_status SIGN_WORSE mover names its metric and another mover has no metric key`() {
        assertThat(ServiceCoachReads.moverJson(CallReason.SignWorse(EffectMetric.HRV, 40, 50.0, -10.0, CallLevel.NORMAL)))
            .containsExactly(entry("code", "SIGN_WORSE"), entry("effect", "LIMITS"), entry("metric", "HRV"))
        assertThat(ServiceCoachReads.moverJson(CallReason.LoadHigh(1.6, CallLevel.EASY)))
            .containsExactly(entry("code", "LOAD_HIGH"), entry("effect", "LIMITS"))
    }

    @Test
    fun `the rule says what every reason code means`() {
        for (code in ReasonCode.entries) {
            assertThat(PlannerPrompts.PLAIN_WORDS_RULE).describedAs(code.name).contains("${code.name} = ")
        }
        assertThat(PlannerPrompts.PLAIN_WORDS_RULE).contains("worseSigns")
    }
}

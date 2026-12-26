package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.chat.ChatPrompts
import dev.opencoach.core.chat.DailyNotePrompts
import dev.opencoach.core.chat.PartOfDay
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.ActiveFunctions
import dev.opencoach.core.onboarding.ActiveFunctionsReader
import dev.opencoach.core.onboarding.DefaultsFrom
import dev.opencoach.core.onboarding.FakeFunctionEvidence
import dev.opencoach.core.onboarding.FakeFunctionsRepository
import dev.opencoach.core.onboarding.FakeGarminModes
import dev.opencoach.core.onboarding.FunctionDefaults
import dev.opencoach.core.onboarding.StoredFunctions
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.weight.WeightDirection
import dev.opencoach.core.weight.WeightService
import dev.opencoach.core.weight.port.WeightQueries
import dev.opencoach.core.weight.port.WeightReading
import dev.opencoach.core.weight.port.WeightSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** ADR 0036 section 6: `weight.composition` in the coach context, its keys and rounding, absent when null or with WEIGHT off, and the prompt rule. */
class CoachCompositionContextTest {
    private class Readings(private val rows: List<WeightReading>) : WeightQueries {
        override fun readings(userId: UserId, from: LocalDate, to: LocalDate) = rows.filter { it.date in from..to }
        override fun latest(userId: UserId, upTo: LocalDate) = rows.filter { !it.date.isAfter(upTo) }.maxByOrNull { it.date }
        override fun garminGoalGrams(userId: UserId): Double? = null
    }

    /** Fourteen composition days to Sunday: weight +0.5 kg a week, fat +0.25, so GAIN_MIXED. */
    private fun withComposition() = (0L..26L step 2).map { back ->
        val date = SUNDAY.minusDays(back)
        val fat = 25.0 - 0.25 / 7 * back
        val weight = 90.0 - 0.5 / 7 * back
        WeightReading(date.atTime(LocalTime.of(7, 0)).toInstant(ZoneOffset.UTC), date, weight, WeightSource.GARMIN, fat / weight * 100.0, 38_000.0 - 20.0 * back, waterPct = 55.0 + 0.1 * back)
    }

    private fun contextOf(readings: List<WeightReading>, weightOn: Boolean = true, direction: WeightDirection? = WeightDirection.LOSE): CoachContext {
        val world = PlannerWorld().apply { enable(CoachProfile(weightDirection = direction)) }
        val repo = FakeFunctionsRepository()
        repo.rows[world.user] = StoredFunctions(ActiveFunctions(week = true, food = true, weight = weightOn), false, false, false, DefaultsFrom.PLAIN, world.clock.now, world.clock.now)
        val modes = FakeGarminModes(GarminMode.CONNECTED)
        val weights = WeightService(Readings(readings), world.clock, ZONE, direction = { direction })
        val contexts = PlannerContexts(
            world.sig, world.calendar, world.recipes, weights, world.workouts, world.clock, ZONE,
            functions = ActiveFunctionsReader(repo, FunctionDefaults(modes, FakeFunctionEvidence(), world.clock, ZONE)), modes = modes,
        )
        return contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER))
    }

    @Suppress("UNCHECKED_CAST")
    private fun weightOf(ctx: CoachContext): Map<String, Any?>? = (MiniJson.parse(ctx.toJson()) as Map<String, Any?>)["weight"] as Map<String, Any?>?

    @Test
    fun `composition is in the weight object with the keys of the ADR, numbers at two decimals and the enum names`() {
        val ctx = contextOf(withComposition())

        @Suppress("UNCHECKED_CAST")
        val composition = checkNotNull(weightOf(ctx))["composition"] as Map<String, Any?>
        assertThat(composition.keys).containsExactly(
            "latestDate", "fatKg", "fatPct", "muscleKg", "fatChangePerWeekKg", "leanChangePerWeekKg", "muscleChangePerWeekKg", "verdict", "course",
        )
        assertThat(composition["latestDate"]).isEqualTo(SUNDAY.toString())
        assertThat(composition["verdict"]).isEqualTo("GAIN_MIXED")
        assertThat(composition["course"]).isEqualTo("DIFFERS")
        assertThat((composition["fatChangePerWeekKg"] as Number).toDouble()).isEqualTo(0.25)
        assertThat((composition["leanChangePerWeekKg"] as Number).toDouble()).isEqualTo(0.25)
        assertThat((composition["muscleChangePerWeekKg"] as Number).toDouble()).isEqualTo(0.14)
        assertThat((composition["fatKg"] as Number).toDouble()).isEqualTo(25.0)
        // ADR 0037 C6: water, points and trend lines never reach the model (the readings above carry water).
        assertThat(ctx.toJson()).doesNotContain("waterPct").doesNotContain("fatLine").doesNotContain("muscleLine").doesNotContain("\"points\"")
    }

    @Test
    fun `the get_weight_trend result and the context share the same weight facts with the composition`() {
        val ctx = contextOf(withComposition())

        assertThat(ctx.weight.toMap().keys).contains("composition")
        assertThat((ctx.weight.toMap()["composition"] as Map<*, *>)["verdict"]).isEqualTo("GAIN_MIXED")
        assertThat(ctx.weight.copy(composition = null).toMap().keys).containsExactly("latestKg", "avg7Kg", "changePerWeekKg", "goalKg")
    }

    @Test
    fun `without a composition day the weight object has no composition key`() {
        val manual = withComposition().map { it.copy(source = WeightSource.MANUAL) }

        assertThat(checkNotNull(weightOf(contextOf(manual))).keys).doesNotContain("composition")
        assertThat(checkNotNull(weightOf(contextOf(emptyList()))).keys).doesNotContain("composition")
    }

    @Test
    fun `with WEIGHT off the whole weight object, composition included, is not sent`() {
        val json = contextOf(withComposition(), weightOn = false).toJson()

        assertThat(weightOf(contextOf(withComposition(), weightOn = false))).isNull()
        assertThat(json).doesNotContain("composition").doesNotContain("fatKg").doesNotContain("GAIN_MIXED")
    }

    @Test
    fun `an unclear verdict sends null changes and no course`() {
        val sparse = withComposition().take(3)

        @Suppress("UNCHECKED_CAST")
        val composition = checkNotNull(weightOf(contextOf(sparse)))["composition"] as Map<String, Any?>
        assertThat(composition["verdict"]).isEqualTo("UNCLEAR")
        assertThat(composition["fatChangePerWeekKg"]).isNull()
        assertThat(composition["leanChangePerWeekKg"]).isNull()
        assertThat(composition["course"]).isNull()
    }

    @Test
    fun `the composition rule is in the chat and daily note prompts and not in the planner prompts`() {
        val ctx = contextOf(withComposition())
        val rule = PlannerPrompts.COMPOSITION_RULE

        for (consults in listOf(false, true)) {
            assertThat(ChatPrompts.system(CoachProfile(), ctx, LocalTime.of(10, 0), consults = consults)).describedAs("chat consults=$consults").contains(rule)
        }
        for (part in PartOfDay.entries.filter { it != PartOfDay.NIGHT }) {
            assertThat(DailyNotePrompts.system(CoachProfile(), ctx, part, "09:00")).describedAs("daily note $part").contains(rule)
        }
        for (language in listOf("nl", "en")) {
            assertThat(PlannerPrompts.draftSystem(language)).describedAs("draft $language").doesNotContain(rule)
            assertThat(PlannerPrompts.adjustSystem(language)).describedAs("adjust $language").doesNotContain(rule)
        }
        assertThat(rule).contains("weight.composition").contains("Never compare two single weigh-ins")
            .contains("Do not mention metabolic age or visceral fat. In Dutch, say 'spieren en vocht', never 'vetvrije massa'.")
    }
}

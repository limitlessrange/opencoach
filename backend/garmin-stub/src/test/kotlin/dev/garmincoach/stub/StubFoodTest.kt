package dev.garmincoach.stub

import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.FoodLogDay
import dev.garmincoach.garmin.GarminClientConfig
import dev.garmincoach.garmin.GarminPersonalApiClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/** ADR 0022 section 9: the stub serves a MyFitnessPal-synced Garmin food log: items on most days, empty days, one invalid item. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubFoodTest {
    private val stub = StubHarness()
    private val client = GarminPersonalApiClient(
        GarminClientConfig(baseUrl = URI.create(stub.baseUrl), minRequestInterval = Duration.ZERO),
        ApiKeySupplier { "stub-key" },
        Clock.fixed(NOW, ZONE),
    )

    @AfterAll
    fun stopStub() = stub.close()

    private fun log(rel: Long): FoodLogDay? = client.foodLog(TODAY.plusDays(rel))

    private fun FoodLogDay.items() = meals.flatMap { it.loggedFoods }.map { it.dto }

    private class Eaten(val kcal: Double, val protein: Double, val carbs: Double, val fat: Double)

    /** What was eaten: one serving times `servingQty`. */
    private fun eaten(item: dev.garmincoach.garmin.model.LoggedFoodDTO): Eaten {
        val n = item.nutritionContent
        return Eaten((n.calories ?: 0) * item.servingQty, (n.protein ?: 0.0) * item.servingQty, (n.carbs ?: 0.0) * item.servingQty, (n.fat ?: 0.0) * item.servingQty)
    }

    /** Days -119..-1 that have Garmin data at all (no gap week), as the importer asks for them. */
    private val importedDays = (-119L..-1L).filter { Scenarios.rhythmDay(it) || Scenarios.basketballStreak(it) || Scenarios.yogaWeek(it) }

    @Test
    fun `most days have a log with items, about one in four is an empty log, and a day without Garmin data is an empty body`() {
        val logs = importedDays.map { it to log(it)!! }

        val empty = logs.count { it.second.items().isEmpty() }
        assertThat(empty).describedAs("empty logs among ${logs.size} days").isBetween(logs.size / 10, logs.size / 2)
        assertThat(logs.filter { it.second.items().isEmpty() }).allSatisfy {
            assertThat(it.second.meals).isEmpty()
            assertThat(it.second.summary.dto.dailyNutritionContent).isNull()
        }
        assertThat(logs.count { it.second.items().isNotEmpty() }).isGreaterThan(logs.size / 2)
        assertThat(importedDays.size).isGreaterThan(100)

        (-59L..-54L).forEach { assertThat(log(it)).describedAs("gap day $it").isNull() } // Scenarios.gap
        assertThat(log(-200)).isNull()
        assertThat(log(1)).isNull()
    }

    @Test
    fun `a day's totals are the sum of its items and each meal's totals the sum of its own`() {
        importedDays.mapNotNull { log(it) }.filter { it.items().isNotEmpty() }.forEach { day ->
            // Ruling F3: nutritionContent is ONE serving, servingQty the multiplier; the totals are of what was eaten.
            val total = checkNotNull(day.summary.dto.dailyNutritionContent)
            assertThat(total.calories!!.toDouble()).isCloseTo(day.items().sumOf { eaten(it).kcal }, org.assertj.core.data.Offset.offset(1.0))
            assertThat(total.protein).isCloseTo(day.items().sumOf { eaten(it).protein }, org.assertj.core.data.Offset.offset(0.11))
            day.meals.forEach { meal ->
                assertThat(meal.meal?.mealName).isIn("Breakfast", "Lunch", "Dinner", "Snacks")
                val expected = checkNotNull(day.summary.dto.mealDetails).single { m -> m.meal == meal.meal }.mealNutritionContent.calories
                assertThat(meal.loggedFoods.sumOf { eaten(it.dto).kcal }).isCloseTo(checkNotNull(expected).toDouble(), org.assertj.core.data.Offset.offset(1.0))
            }
        }
    }

    @Test
    fun `exactly one item over the 120 days is invalid for S1, on day -3 and summed into Garmin's own totals`() {
        val bad = importedDays.flatMap { rel -> (log(rel)?.items().orEmpty()).map { rel to it } }.filter { eaten(it.second).kcal > 3000 }

        assertThat(bad).hasSize(1)
        assertThat(bad.single().first).isEqualTo(Foods.BAD_ITEM_DAY)
        assertThat(bad.single().second.foodMetaData?.foodName).isEqualTo(Foods.BAD_ITEM_NAME)
        assertThat(checkNotNull(log(-3)).summary.dto.dailyNutritionContent?.calories).isGreaterThan(Foods.BAD_ITEM_KCAL)
        // Every other item, as eaten, is valid for S1's energy balance: the stub's macros agree with its kcal.
        importedDays.flatMap { log(it)?.items().orEmpty() }.map { it to eaten(it) }.filter { it.second.kcal <= 3000 }.forEach { (item, e) ->
            val energy = 4 * e.protein + 4 * e.carbs + 9 * e.fat
            assertThat(Math.abs(energy - e.kcal)).describedAs(item.foodMetaData?.foodName).isLessThanOrEqualTo(maxOf(20.0, 0.15 * e.kcal))
        }
    }

    @Test
    fun `log ids are unique over all days, the slots come from the meal names and every item names its serving`() {
        val items = importedDays.flatMap { log(it)?.items().orEmpty() }

        assertThat(items.map { it.logId }).doesNotHaveDuplicates().allSatisfy { assertThat(it).startsWith("stub-log-") }
        assertThat(items.mapNotNull { it.foodMetaData?.foodName }).isNotEmpty().allSatisfy { assertThat(it).isNotBlank() }
        assertThat(items).allSatisfy {
            assertThat(it.servingQty).isBetween(1.0, 3.0)
            assertThat(it.nutritionContent.servingUnit).isNotBlank()
        }
    }

    @Test
    fun `today fills up with the time of day, items before their meal time are not in Garmin yet`() {
        val now = LocalDateTime.ofInstant(NOW, ZONE)
        val mealTimes = mapOf("Breakfast" to 8, "Lunch" to 12, "Dinner" to 18, "Snacks" to 15)
        val today = log(0)!!

        assertThat(now.hour).isEqualTo(11)
        // 11:00 local: only breakfast has passed.
        assertThat(today.meals.map { it.meal?.mealName }.toSet()).isSubsetOf("Breakfast")
        assertThat(mealTimes["Dinner"]).isGreaterThan(now.hour)

        stub.clock.set(TODAY.atTime(21, 30).atZone(ZONE).toInstant())
        try {
            val evening = log(0)!!
            assertThat(evening.meals.map { it.meal?.mealName }).contains("Breakfast", "Lunch", "Dinner")
        } finally {
            stub.clock.set(NOW)
        }
    }

    @Test
    fun `the same day gives the same bytes twice`() {
        val path = "/nutrition-service/food/logs/${TODAY.minusDays(5)}?includeGoals=false&includeMedia=false"

        assertThat(stub.get(path).body).isNotEmpty().isEqualTo(stub.get(path).body)
    }

    @Test
    fun `the first day of the window has a log too`() {
        val first: LocalDate = TODAY.minusDays(Scenarios.WINDOW_DAYS - 1)
        assertThat(client.foodLog(first)).isNotNull()
    }
}

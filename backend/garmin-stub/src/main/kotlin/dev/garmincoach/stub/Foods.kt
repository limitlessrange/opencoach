package dev.garmincoach.stub

import dev.garmincoach.garmin.model.DailyNutritionSummaryDTO
import dev.garmincoach.garmin.model.FoodMetadataDTO
import dev.garmincoach.garmin.model.LoggedFoodDTO
import dev.garmincoach.garmin.model.MealDTO
import dev.garmincoach.garmin.model.MealDetailsDTO
import dev.garmincoach.garmin.model.NutritionContentDTO
import dev.garmincoach.garmin.model.ThinNutritionContentDTO
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Synthetic Garmin food log (ADR 0022 section 9): what a MyFitnessPal-synced day looks like at
 * `GET /nutrition-service/food/logs/{date}`. A pure function of the seed, the date and "now", like [Days]:
 * - every day Garmin has data for has a log, except about one in four, which is an empty log (a `mealDetails` list without
 *   items, no totals); outside the window, in the gap week and in the future Garmin has nothing (an empty body);
 * - the macros of every item satisfy S1, but ONE item, on day -3, has 9000 kcal: Garmin sums it into its day totals, and
 *   the importer must store it hidden and invalid;
 * - items are served once their meal time has passed, so today fills up during the day.
 */
internal class Foods(seed: Long, private val zone: ZoneId, private val days: Days, private val now: Instant) {
    private val noise = Noise(seed)

    /** One item of the pool: values per serving. */
    private class Food(val name: String, val brand: String?, val kcal: Int, val protein: Double, val carbs: Double, val fat: Double, val unit: String)

    private class Meal(val id: Long, val index: Int, val name: String, val time: LocalTime)

    private class Item(val meal: Meal, val seq: Int, val food: Food, val servings: Double, val category: LoggedFoodDTO.LogCategory)

    /** The day's log, or null when Garmin has nothing for [date] (the route answers an empty body). */
    fun foodLog(date: LocalDate): DailyNutritionSummaryDTO? {
        if (days.day(date) == null) return null
        val items = itemsOf(date).filter { !date.atTime(it.meal.time).atZone(zone).toInstant().isAfter(now) }
        if (items.isEmpty()) return DailyNutritionSummaryDTO(mealDate = date.toString(), mealDetails = emptyList())
        val meals = items.groupBy { it.meal }.toSortedMap(compareBy { it.index }).map { (meal, mealItems) ->
            MealDetailsDTO(
                meal = MealDTO(
                    mealName = meal.name,
                    defaultMealName = meal.name,
                    displayOrder = meal.index,
                    mealId = meal.id,
                    mealIndex = meal.index,
                    translated = false,
                ),
                mealNutritionContent = totals(mealItems),
                loggedFoods = mealItems.map { logged(date, it) },
            )
        }
        return DailyNutritionSummaryDTO(
            mealDate = date.toString(),
            // D10: Garmin sends the day's bounds as strings, not as the spec's LocalTime objects.
            dayStartTime = "00:00:00",
            dayEndTime = "23:59:59",
            dailyNutritionContent = totals(items),
            mealDetails = meals,
        )
    }

    private fun itemsOf(date: LocalDate): List<Item> {
        val rel = days.rel(date)
        // Day -3 and yesterday always have a log; the others are empty one time in four.
        if (rel != BAD_ITEM_DAY && rel != -1L && noise.unit(date, "food-empty") < EMPTY_SHARE) return emptyList()
        fun pick(pool: List<Food>, key: String) = pool[(noise.unit(date, key) * pool.size).toInt().coerceAtMost(pool.size - 1)]
        val items = mutableListOf<Item>()
        fun add(meal: Meal, food: Food, servings: Double = 1.0, category: LoggedFoodDTO.LogCategory = LoggedFoodDTO.LogCategory.REGULAR_LOG) {
            items += Item(meal, items.size + 1, food, servings, category)
        }
        add(BREAKFAST, pick(BREAKFAST_FOODS, "food-b1"), servings = 1.0 + (noise.unit(date, "food-b1-qty") * 2).toInt())
        add(BREAKFAST, pick(BREAKFAST_SIDES, "food-b2"))
        if (rel == BAD_ITEM_DAY) add(BREAKFAST, MYSTERY_SHAKE, category = LoggedFoodDTO.LogCategory.QUICK_ADD)
        add(LUNCH, pick(LUNCH_FOODS, "food-l1"))
        if (noise.unit(date, "food-l-fruit") < FRUIT_SHARE) add(LUNCH, APPLE)
        add(DINNER, pick(DINNER_FOODS, "food-d1"), category = LoggedFoodDTO.LogCategory.REGULAR_LOG)
        if (noise.unit(date, "food-snack") < SNACK_SHARE) add(SNACK, pick(SNACKS, "food-s1"), category = LoggedFoodDTO.LogCategory.BARCODE)
        return items
    }

    private fun logged(date: LocalDate, item: Item): LoggedFoodDTO {
        val food = item.food
        val key = date.toEpochDay() * 100 + item.seq
        val at = LocalDateTime.of(date, item.meal.time)
        return LoggedFoodDTO(
            nutritionContent = content(food),
            servingQty = item.servings,
            type = LoggedFoodDTO.Type.FOOD,
            foodInactive = false,
            foodMetaData = FoodMetadataDTO(
                foodName = food.name,
                languageCode = "en",
                regionCode = "NL",
                brandName = food.brand,
                foodId = "stub-food-${food.name.hashCode().toUInt()}",
                foodType = if (food.brand == null) FoodMetadataDTO.FoodType.GENERIC else FoodMetadataDTO.FoodType.BRAND,
                source = FoodMetadataDTO.Source.FATSECRET,
            ),
            id = key.toString(),
            isFavorite = false,
            logCategory = item.category,
            logId = "stub-log-$key",
            logSource = "MFP",
            logTimestamp = at.minusMinutes(LOGGED_BEFORE_MINUTES),
            mealDateTimeWithOffset = at,
            mealId = item.meal.id,
        )
    }

    /** Per the spec `nutritionContent` is ONE serving of [food]; `servingQty` is the multiplier (ADR 0022 ruling F3). */
    private fun content(food: Food) = NutritionContentDTO(
        calories = food.kcal,
        numberOfUnits = 1.0,
        servingUnit = food.unit,
        carbs = food.carbs,
        protein = food.protein,
        fat = food.fat,
        servingId = "stub-serving-${food.unit}",
        unitHasServing = true,
    )

    /** Meal and day totals are the sum of what was eaten: each item's serving times its `servingQty`. */
    private fun totals(items: List<Item>) = ThinNutritionContentDTO(
        calories = items.sumOf { it.food.kcal * it.servings }.roundToInt(),
        carbs = rounded(items.sumOf { it.food.carbs * it.servings }),
        protein = rounded(items.sumOf { it.food.protein * it.servings }),
        fat = rounded(items.sumOf { it.food.fat * it.servings }),
    )

    private fun rounded(value: Double) = (value * 10).roundToInt() / 10.0

    companion object {
        /** The day whose log carries the one item that S1 must reject. */
        const val BAD_ITEM_DAY = -3L
        const val BAD_ITEM_KCAL = 9000
        const val BAD_ITEM_NAME = "Stub mystery shake"
        private const val EMPTY_SHARE = 0.25
        private const val FRUIT_SHARE = 0.5
        private const val SNACK_SHARE = 0.6
        private const val LOGGED_BEFORE_MINUTES = 5L

        private val BREAKFAST = Meal(1, 1, "Breakfast", LocalTime.of(8, 0))
        private val LUNCH = Meal(2, 2, "Lunch", LocalTime.of(12, 30))
        private val DINNER = Meal(3, 3, "Dinner", LocalTime.of(18, 30))
        private val SNACK = Meal(4, 4, "Snacks", LocalTime.of(15, 30))

        private val BREAKFAST_FOODS = listOf(
            Food("Oatmeal with milk", null, 320, 12.0, 48.0, 9.0, "bowl"),
            Food("Whole wheat bread", "Test Bakery", 80, 3.0, 15.0, 1.0, "slice"),
            Food("Muesli with yoghurt", null, 380, 14.0, 55.0, 11.0, "bowl"),
        )
        private val BREAKFAST_SIDES = listOf(
            Food("Greek yoghurt", "Test Dairy", 180, 14.0, 15.0, 7.0, "cup"),
            Food("Banana", null, 105, 1.3, 27.0, 0.4, "piece"),
            Food("Latte", null, 150, 8.0, 12.0, 8.0, "cup"),
        )
        private val LUNCH_FOODS = listOf(
            Food("Chicken salad", null, 450, 38.0, 20.0, 24.0, "plate"),
            Food("Lentil soup with bread", null, 420, 22.0, 58.0, 9.0, "bowl"),
            Food("Hummus wrap", "Test Deli", 480, 16.0, 60.0, 18.0, "wrap"),
        )
        private val DINNER_FOODS = listOf(
            Food("Pasta with tomato sauce", null, 620, 20.0, 105.0, 12.0, "plate"),
            Food("Salmon with rice", null, 640, 36.0, 60.0, 26.0, "plate"),
            Food("Vegetable curry with rice", null, 560, 18.0, 90.0, 14.0, "plate"),
        )
        private val SNACKS = listOf(
            Food("Almonds", null, 175, 6.0, 6.0, 15.0, "handful"),
            Food("Protein bar", "Test Sports", 210, 20.0, 22.0, 6.0, "bar"),
            Food("Rice cake with peanut butter", null, 190, 7.0, 18.0, 10.0, "piece"),
        )
        private val APPLE = Food("Apple", null, 95, 0.5, 25.0, 0.3, "piece")

        /** Garmin sums it into the day totals; S1 rejects it (kcal above 3000). */
        private val MYSTERY_SHAKE = Food(BAD_ITEM_NAME, "Test Sports", BAD_ITEM_KCAL, 20.0, 22.0, 6.0, "bottle")
    }
}

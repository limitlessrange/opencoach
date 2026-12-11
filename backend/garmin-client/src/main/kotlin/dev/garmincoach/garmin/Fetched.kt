package dev.garmincoach.garmin

import dev.garmincoach.garmin.model.DailyNutritionSummaryDTO
import dev.garmincoach.garmin.model.LoggedFoodDTO
import dev.garmincoach.garmin.model.MealDTO

/** A typed DTO together with the compact JSON of the one record it was parsed from. */
data class Fetched<T>(val dto: T, val rawJson: String)

/** One meal of a food log day (`mealDetails[]`) with its logged items, each with the untouched JSON of that item. */
data class FoodLogMeal(val meal: MealDTO?, val loggedFoods: List<Fetched<LoggedFoodDTO>>)

/** `GET /nutrition-service/food/logs/{date}`: the whole day (its raw JSON is the response body) and its meals. */
data class FoodLogDay(val summary: Fetched<DailyNutritionSummaryDTO>, val meals: List<FoodLogMeal>)

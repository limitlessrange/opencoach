package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.FoodRecent
import dev.garmincoach.mobile.api.FoodRecentItem
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.food
import dev.garmincoach.mobile.text.FoodText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0022 F29 / D87 (6 and 7 as superseded): "Eerder toegevoegd" puts the picked meal's items first, the label "Andere maaltijden", then the rest. */
class RecentMealFirstTest {
    private val items = ApiJson.decodeFromString(FoodRecent.serializer(), Fixtures.foodRecent).items
    private fun names(slot: MealSlot?) = FoodText.mealFirst(items, slot).map { it.item.name }
    private fun labels(slot: MealSlot?) = FoodText.mealFirst(items, slot).filter { it.labelBefore }.map { it.item.name }

    @Test
    fun `dinner puts the dinner items first and the label before the first of the rest`() {
        assertEquals(listOf("Halfvolle melk", "Eiwitpannenkoek", "Havermout", "Volkoren brood", "Griekse yoghurt 10%", "Koffie met melk"), names(MealSlot.DINNER))
        assertEquals(listOf("Havermout"), labels(MealSlot.DINNER))
    }

    @Test
    fun `breakfast keeps the server order inside both groups`() {
        assertEquals(listOf("Havermout", "Halfvolle melk", "Griekse yoghurt 10%", "Volkoren brood", "Eiwitpannenkoek", "Koffie met melk"), names(MealSlot.BREAKFAST))
        assertEquals(listOf("Volkoren brood"), labels(MealSlot.BREAKFAST))
    }

    @Test
    fun `every row keeps its server position`() {
        assertEquals(listOf(1, 4, 0, 2, 3, 5), FoodText.mealFirst(items, MealSlot.DINNER).map { it.index })
    }

    @Test
    fun `no meal picked keeps the server order with no label`() {
        val rows = FoodText.mealFirst(items, null)
        assertEquals(items.map { it.name }, rows.map { it.item.name })
        assertTrue(rows.none { it.labelBefore })
        assertTrue(FoodText.mealFirst(items, MealSlot.UNKNOWN).none { it.labelBefore })
    }

    @Test
    fun `with the first group empty the label leads the list and the order is the server order`() {
        val noLunch = items.map { it.copy(slots = it.slots - MealSlot.LUNCH) }
        val rows = FoodText.mealFirst(noLunch, MealSlot.LUNCH)
        assertEquals(items.map { it.name }, rows.map { it.item.name })
        assertEquals(listOf(true), rows.map { it.labelBefore }.filter { it })
        assertTrue(rows.first().labelBefore)
    }

    @Test
    fun `with the second group empty there is no label`() {
        val all = items.map { it.copy(slots = listOf(MealSlot.LUNCH)) }
        assertTrue(FoodText.mealFirst(all, MealSlot.LUNCH).none { it.labelBefore })
        assertTrue(FoodText.mealFirst(emptyList(), MealSlot.LUNCH).isEmpty())
    }

    @Test
    fun `an answer without meals never gets the label`() {
        val none = items.map { it.copy(slots = emptyList()) }
        assertEquals(items.map { it.name }, FoodText.mealFirst(none, MealSlot.LUNCH).map { it.item.name })
        assertTrue(FoodText.mealFirst(none, MealSlot.LUNCH).none { it.labelBefore })
    }

    @Test
    fun `the label words are the contract words in both languages`() {
        assertEquals("Andere maaltijden", Lang.NL.food["food.search.recentRest"])
        assertEquals("Other meals", Lang.EN.food["food.search.recentRest"])
    }

    @Test
    fun `an item without slots decodes to an empty list and an unknown slot never matches`() {
        val item = ApiJson.decodeFromString(FoodRecentItem.serializer(), """{"name":"Kaas","slots":["BRUNCH"]}""")
        assertEquals(listOf(MealSlot.UNKNOWN), item.slots)
        assertEquals(emptyList(), ApiJson.decodeFromString(FoodRecentItem.serializer(), """{"name":"Kaas"}""").slots)
        assertTrue(FoodText.mealFirst(listOf(item), MealSlot.UNKNOWN).none { it.labelBefore })
    }
}

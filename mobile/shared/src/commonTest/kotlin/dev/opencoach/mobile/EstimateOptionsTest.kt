package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EstimateItem
import dev.opencoach.mobile.api.EstimateResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.EstimateDraft
import dev.opencoach.mobile.text.FoodText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0029 P6: which product an estimated item is, the products to choose from, and what a pick keeps. `adr29-estimate-options.json` is the
 * contract fixture (`docs/adr/0029-fixtures/estimate-options.json`; the backend's PhotoEndToEndTest holds it equal to the server's answer).
 */
class EstimateOptionsTest {
    private val nl = Lang.NL
    private val nb = FoodText.NBSP
    private val items = ApiJson.decodeFromString(EstimateResponse.serializer(), Fixtures.adr29EstimateOptions).items
    private val jumbo get() = EstimateDraft(0, items[0], nl)
    private val ah get() = EstimateDraft(1, items[1], nl)

    private fun line(text: String?) = text?.replace(nb, ' ')

    @Test
    fun `a product says its brand and kcal per 100 and a doubt says that there are products`() {
        assertEquals("Jumbo · 110 kcal per 100 g", line(FoodText.estimateProductLine(items[0], nl)))
        assertEquals("Meerdere producten gevonden", FoodText.estimateProductLine(items[1], nl))
        assertEquals("Several products found", FoodText.estimateProductLine(items[1], Lang.EN))
        assertNull(FoodText.estimateProductLine(items[2], nl), "an item without options")
        val one = items[1].copy(options = listOf(items[1].options[0], items[1].options[2]))
        assertEquals("1 mogelijk product gevonden", FoodText.estimateProductLine(one, nl))
        assertEquals("Schatting van de coach · 110 kcal per 100 g", line(FoodText.estimateProductLine(items[1], nl, chosen = true)), "the person kept the coach's estimate")
        assertNull(FoodText.estimateProductLine(items[2], nl, chosen = true))
        assertEquals("Albert Heijn · 179 kcal per 100 g", line(FoodText.estimatePerHundredLine(items[1].options[1], nl)))
        assertEquals("113 kcal per 100 g", line(FoodText.estimatePerHundredLine(items[0].options[3], nl)), "the coach's own estimate has no brand")
        assertEquals("95 kcal", line(FoodText.estimatePerHundredLine(items[2], nl)), "servings have no 100 g")
        assertTrue(FoodText.estimateItemSpoken(items[0], nl, productLine = FoodText.estimateProductLine(items[0], nl)).contains("uit Open Food Facts, Jumbo · 110 kcal per 100 g, NOVA"))
    }

    @Test
    fun `an answer of an older server has no options`() {
        val old = ApiJson.decodeFromString(EstimateItem.serializer(), """{"name":"Pindakaas","amount":15,"unit":"g","kcal":94,"product":{"code":"1","name":"Pindakaas","brand":"Calvé"}}""")
        assertTrue(old.options.isEmpty())
        assertEquals("Calvé · 627 kcal per 100 g", line(FoodText.estimateProductLine(old, nl)))
    }

    @Test
    fun `a pick replaces the whole item and keeps the options and an open Aanpassen`() {
        val draft = jumbo.also { it.editing.value = true; it.choosing.value = true }.withOption(items[0].options[1])
        val now = draft.current()
        assertEquals("Gerookte Kipfilet Jumbo", now.name)
        assertEquals(157.5, now.kcal)
        assertEquals("2379216703493", now.product?.code)
        assertEquals(4, now.nova?.group)
        assertEquals(items[0].options, draft.picked.options)
        assertTrue(draft.editing.value)
        assertEquals(false, draft.choosing.value)
        assertNull(draft.withOption(items[0].options[3]).current().product, "back to the coach's own estimate")
    }

    @Test
    fun `the count the person set stays and the nutrition of the chosen product follows it`() {
        val draft = ah.also { it.step(1) }.withOption(items[1].options[0])
        val now = draft.current()
        assertEquals(5.0, now.count)
        assertEquals(50.0, now.amount)
        assertEquals(63.0, now.kcal)
        assertEquals(13.0, now.proteinG)
    }

    @Test
    fun `a changed portion size goes along too`() {
        val now = ah.also { it.setSize("20") }.withOption(items[1].options[0]).current()
        assertEquals(20.0, now.portion?.grams)
        assertEquals(80.0, now.amount)
        assertEquals(100.8, now.kcal)
    }

    @Test
    fun `a typed amount stays over two picks and a typed kcal does not`() {
        val typed = jumbo.also { it.fields.amount.value = "300"; it.fields.kcal.value = "999" }
        val smoked = typed.withOption(items[0].options[1])
        assertEquals(300.0 to 315.0, smoked.current().amount to smoked.current().kcal)
        val plain = smoked.withOption(items[0].options[0])
        assertEquals(300.0 to 330.0, plain.current().amount to plain.current().kcal)
        assertEquals(74.1, plain.current().proteinG)
    }

    @Test
    fun `an amount in another unit does not go along`() {
        val now = jumbo.also { it.fields.amount.value = "2"; it.fields.unit.value = dev.opencoach.mobile.api.FoodUnit.SERVING }.withOption(items[0].options[1]).current()
        assertEquals(150.0 to 157.5, now.amount to now.kcal)
    }

    @Test
    fun `any answer settles the doubt and hands the focus over once`() {
        val doubt = ah
        assertTrue(FoodText.estimateUnsure(doubt.picked, doubt.chosen.value))
        assertEquals(false, doubt.takeRefocus())
        for (option in items[1].options) {
            val now = ah.withOption(option)
            assertEquals(false, FoodText.estimateUnsure(now.picked, now.chosen.value), option.name)
            assertEquals(listOf(true, false), listOf(now.takeRefocus(), now.takeRefocus()))
        }
    }

    @Test
    fun `micros scale with a carried amount`() {
        val withMicros = items[0].options[1].copy(micros = mapOf("salt" to 1.5))
        val now = jumbo.also { it.fields.amount.value = "300" }.withOption(withMicros).current()
        assertEquals(mapOf("salt" to 3.0), now.micros)
    }
}

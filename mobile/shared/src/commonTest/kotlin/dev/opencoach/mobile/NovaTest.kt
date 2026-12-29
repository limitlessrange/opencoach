package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.EstimateResponse
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodEntry
import dev.opencoach.mobile.api.FoodEntryInput
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.NovaDto
import dev.opencoach.mobile.api.NovaSource
import dev.opencoach.mobile.api.NovaState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.nova
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.text.Nova
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0042 (NOVA), the app's day section and item chip: the contract fixtures decode strictly, the day shows the server's numbers in each state (24 of
 * 86 partial, 35 of 100 full, none, the N13 block), the chip says OFF, USER and ESTIMATE as words ("±" for the estimate), none on a GARMIN row, and
 * nothing depends on the group's number but its digit and name (N11).
 */
class NovaTest {
    private val strict = Json { ignoreUnknownKeys = false }
    private val nb = FoodText.NBSP

    private fun day(json: String): FoodDay = strict.decodeFromString(FoodDay.serializer(), json)
    private fun partial(): FoodDay = day(Fixtures.adr42FoodDayPartial)
    private fun full(): FoodDay = day(Fixtures.adr42FoodDayFull)
    private fun none(): FoodDay = day(Fixtures.adr42FoodDayNoneKnown)

    private fun view(d: FoodDay, lang: Lang = Lang.NL) = assertNotNull(Nova.dayViewOf(d, lang))

    // ---- decoding ----

    @Test
    fun `every ADR 0042 fixture decodes strictly`() {
        val block = assertNotNull(partial().nova)
        assertEquals(NovaState.PARTIAL, block.state)
        assertEquals(4, block.counted)
        assertEquals(571.0, block.kcal)
        assertEquals(491.0, block.knownKcal)
        assertEquals(139.0, block.upfKcal)
        assertEquals(24, block.percent)
        assertEquals(86, block.knownPercent)
        val fullBlock = assertNotNull(full().nova)
        assertEquals(NovaState.FULL, fullBlock.state)
        assertEquals(35, fullBlock.percent)
        assertEquals(100, fullBlock.knownPercent)
        val noneBlock = assertNotNull(none().nova)
        assertEquals(NovaState.NONE, noneBlock.state)
        assertNull(noneBlock.percent)
        assertEquals(0, noneBlock.knownPercent)
        assertEquals(
            listOf(NovaDto(1, NovaSource.OFF), NovaDto(4, NovaSource.ESTIMATE), NovaDto(1, NovaSource.USER), null),
            partial().entries.map { it.nova },
        )
        assertEquals(NovaDto(4, NovaSource.ESTIMATE), strict.decodeFromString(FoodEntry.serializer(), Fixtures.adr42Entry).nova)
        val items = strict.decodeFromString(EstimateResponse.serializer(), Fixtures.adr42EstimatePhoto).items
        assertEquals(listOf(NovaDto(4, NovaSource.OFF), NovaDto(1, NovaSource.ESTIMATE), null), items.map { it.nova })
        val post = strict.decodeFromString(FoodEntryInput.serializer(), Fixtures.adr42EntryPostEstimate)
        assertEquals(NovaDto(4, NovaSource.ESTIMATE), post.nova)
        assertEquals(NovaDto(3, null), strict.decodeFromString(FoodEntryInput.serializer(), Fixtures.adr42EntryPatchNova).nova)
        val clear = strict.decodeFromString(FoodEntryInput.serializer(), Fixtures.adr42EntryPatchNovaClear).nova
        assertEquals(NovaDto(null, null), clear)
    }

    @Test
    fun `the re-copied ADR 0041 day fixtures carry the nova block and still decode strictly`() {
        // B1 added a NONE block to both (no item of the ADR 0041 fixtures has a group)
        assertEquals(483.0, assertNotNull(day(Fixtures.adr41FoodDayPartial).nova).kcal)
        assertEquals(NovaState.NONE, assertNotNull(day(Fixtures.adr41FoodDayPartial).nova).state)
        assertEquals(NovaState.NONE, assertNotNull(day(Fixtures.adr41FoodDayNoneKnown).nova).state)
    }

    @Test
    fun `a day without a nova key decodes with none and shows no section`() {
        val d = ApiJson.decodeFromString(FoodDay.serializer(), Fixtures.foodDay)
        assertNull(d.nova)
        assertNull(Nova.dayViewOf(d, Lang.NL))
        assertTrue(d.entries.all { it.nova == null })
        assertNull(day(Fixtures.adr33FoodBodyTarget).nova)
    }

    @Test
    fun `an unknown state or source decodes to UNKNOWN and shows no section and no chip`() {
        val json = Fixtures.adr42FoodDayPartial.replace("\"state\": \"PARTIAL\"", "\"state\": \"SOMETIMES\"").replace("\"nova\": { \"group\": 1, \"source\": \"OFF\" }", "\"nova\": { \"group\": 1, \"source\": \"MAGIC\" }")
        val d = ApiJson.decodeFromString(FoodDay.serializer(), json)
        assertEquals(NovaState.UNKNOWN, d.nova?.state)
        assertEquals(NovaSource.UNKNOWN, d.entries[0].nova?.source)
        assertNull(Nova.dayViewOf(d, Lang.NL))
        assertNull(FoodText.entryRow(d.entries[0], Lang.NL).chip)
    }

    // ---- the day section ----

    @Test
    fun `the partial day says at least 24 percent and 86 percent known`() {
        val v = view(partial())
        assertEquals(Nova.DayState.PARTIAL, v.state)
        assertEquals("Ultrabewerkt eten", v.title)
        assertEquals(listOf("Minstens 24$nb% van je kcal kwam uit ultrabewerkt eten", "NOVA-groep bekend voor 86$nb% van je kcal"), v.lines)
        assertEquals(listOf("24$nb%"), v.strong)
        assertEquals(0.24f, v.fraction)
        val en = view(partial(), Lang.EN)
        assertEquals(listOf("At least 24$nb% of your kcal came from ultra-processed food", "NOVA group known for 86$nb% of your kcal"), en.lines)
    }

    @Test
    fun `the full day says 35 percent and all known`() {
        val v = view(full())
        assertEquals(Nova.DayState.FULL, v.state)
        assertEquals(listOf("35$nb% van je kcal kwam uit ultrabewerkt eten", "NOVA-groep bekend voor al je kcal"), v.lines)
        assertEquals(listOf("35$nb%"), v.strong)
        assertEquals(0.35f, v.fraction)
        assertEquals(listOf("35$nb% of your kcal came from ultra-processed food", "NOVA group known for all your kcal"), view(full(), Lang.EN).lines)
    }

    @Test
    fun `a full day without ultra-processed food says so and draws no bar`() {
        val json = Fixtures.adr42FoodDayFull.replace("\"upfKcal\": 139.0, \"percent\": 35", "\"upfKcal\": 0.0, \"percent\": 0")
        val v = view(day(json))
        assertEquals(listOf("Geen ultrabewerkt eten op deze dag", "NOVA-groep bekend voor al je kcal"), v.lines)
        assertNull(v.fraction)
        assertTrue(v.strong.isEmpty())
    }

    @Test
    fun `a partial day without ultra-processed food says so with its coverage and draws no bar`() {
        val json = Fixtures.adr42FoodDayPartial.replace("\"upfKcal\": 139.0, \"percent\": 24", "\"upfKcal\": 0.0, \"percent\": 0")
        val v = view(day(json))
        assertEquals(listOf("Geen ultrabewerkt eten bij wat bekend is", "NOVA-groep bekend voor 86$nb% van je kcal"), v.lines)
        assertNull(v.fraction)
        assertEquals(listOf("No ultra-processed food in what is known", "NOVA group known for 86$nb% of your kcal"), view(day(json), Lang.EN).lines)
    }

    @Test
    fun `the none day says only the none sentence and draws no bar`() {
        val v = view(none())
        assertEquals(Nova.DayState.NONE, v.state)
        assertEquals(listOf(Lang.NL.nova["food.nova.none"]), v.lines)
        assertNull(v.fraction)
        assertTrue(v.strong.isEmpty())
        assertEquals(listOf(Lang.EN.nova["food.nova.none"]), view(none(), Lang.EN).lines)
    }

    @Test
    fun `a day of only zero kcal is a block with state NONE and kcal 0 and says the none sentence`() {
        val json = Fixtures.adr42FoodDayNoneKnown.replace("\"kcal\": 80.0,", "\"kcal\": 0.0,")
        val d = day(json)
        assertEquals(0.0, d.nova?.kcal)
        val v = view(d)
        assertEquals(listOf(Lang.NL.nova["food.nova.none"]), v.lines)
        assertNull(v.fraction)
    }

    @Test
    fun `a share the server gave no number for is not shown as zero`() {
        val json = Fixtures.adr42FoodDayPartial.replace("\"percent\": 24", "\"percent\": null")
        val v = view(day(json))
        assertEquals(Nova.DayState.NONE, v.state)
        assertEquals(listOf(Lang.NL.nova["food.nova.none"]), v.lines)
    }

    @Test
    fun `a partial share without knownPercent is not shown as zero known`() {
        val without = Fixtures.adr42FoodDayPartial.replace(", \"knownPercent\": 86", "")
        assertFalse("knownPercent" in without)
        val explicitNull = Fixtures.adr42FoodDayPartial.replace("\"knownPercent\": 86", "\"knownPercent\": null")
        for (json in listOf(without, explicitNull)) {
            val d = day(json)
            assertNull(d.nova?.knownPercent)
            val v = view(d)
            assertEquals(Nova.DayState.NONE, v.state)
            assertEquals(listOf(Lang.NL.nova["food.nova.none"]), v.lines)
        }
        // FULL does not need it
        val fullWithout = Fixtures.adr42FoodDayFull.replace("\"knownPercent\": 100", "\"knownPercent\": null")
        assertEquals(Nova.DayState.FULL, view(day(fullWithout)).state)
    }

    @Test
    fun `the bar follows the server percent and is never longer than the track`() {
        // a share of 1 % still shows a sliver (the micros bar rule), 99 % stays under the whole track
        assertEquals(0.02f, view(day(Fixtures.adr42FoodDayPartial.replace("\"percent\": 24", "\"percent\": 1"))).fraction)
        assertEquals(0.99f, view(day(Fixtures.adr42FoodDayPartial.replace("\"percent\": 24", "\"percent\": 99"))).fraction)
    }

    @Test
    fun `the foot has the explain disclosure with the four groups and the source line`() {
        val v = view(partial())
        assertEquals("Wat zijn de NOVA-groepen?", v.explainToggle)
        assertEquals("NOVA deelt eten in vier groepen in, naar hoe sterk het bewerkt is.", v.explainIntro)
        assertEquals(4, v.explain.size)
        assertTrue(v.explain[0].startsWith("1 Onbewerkt") && v.explain[3].startsWith("4 Ultrabewerkt"))
        assertEquals("NOVA-indeling volgens Monteiro e.a., van Open Food Facts of geschat.", v.source)
        assertEquals("What are the NOVA groups?", view(partial(), Lang.EN).explainToggle)
    }

    // ---- the chip ----

    @Test
    fun `OFF and USER read NOVA and the estimate reads plus-minus NOVA`() {
        val off = assertNotNull(Nova.chip(NovaDto(4, NovaSource.OFF), FoodSource.OFF, Lang.NL))
        assertEquals("NOVA${nb}4", off.text)
        assertFalse(off.estimate)
        assertEquals("NOVA-groep 4, Ultrabewerkt", off.spoken)
        assertEquals("NOVA${nb}1", Nova.chip(NovaDto(1, NovaSource.USER), FoodSource.ESTIMATE, Lang.NL)?.text)
        val est = assertNotNull(Nova.chip(NovaDto(4, NovaSource.ESTIMATE), FoodSource.ESTIMATE, Lang.NL))
        assertEquals("±${nb}NOVA${nb}4", est.text)
        assertTrue(est.estimate)
        assertEquals("NOVA-groep 4, Ultrabewerkt, geschat", est.spoken)
        val en = assertNotNull(Nova.chip(NovaDto(2, NovaSource.ESTIMATE), FoodSource.ESTIMATE, Lang.EN))
        assertEquals("NOVA group 2, Culinary ingredient, estimated", en.spoken)
    }

    @Test
    fun `no chip without a group or with one outside 1 to 4 or an unknown source or on a GARMIN row`() {
        assertNull(Nova.chip(null, FoodSource.OFF, Lang.NL))
        assertNull(Nova.chip(NovaDto(null, NovaSource.OFF), FoodSource.OFF, Lang.NL))
        assertNull(Nova.chip(NovaDto(0, NovaSource.OFF), FoodSource.OFF, Lang.NL))
        assertNull(Nova.chip(NovaDto(5, NovaSource.OFF), FoodSource.OFF, Lang.NL))
        assertNull(Nova.chip(NovaDto(3, NovaSource.UNKNOWN), FoodSource.OFF, Lang.NL))
        assertNull(Nova.chip(NovaDto(3, null), FoodSource.OFF, Lang.NL))
        assertNull(Nova.chip(NovaDto(3, NovaSource.OFF), FoodSource.GARMIN, Lang.NL))
    }

    @Test
    fun `a recent row has a chip only for a product and a quick entry and an estimate`() {
        val set = NovaDto(3, NovaSource.USER)
        val with = FoodSource.entries.filter { Nova.recentChip(set, it, Lang.NL) != null }
        assertEquals(listOf(FoodSource.OFF, FoodSource.ESTIMATE, FoodSource.QUICK), with)
    }

    @Test
    fun `every group has the same look and only its digit and name differ`() {
        val one = assertNotNull(Nova.chip(NovaDto(1, NovaSource.OFF), FoodSource.OFF, Lang.NL))
        val four = assertNotNull(Nova.chip(NovaDto(4, NovaSource.OFF), FoodSource.OFF, Lang.NL))
        assertEquals(one.text.replace("1", "4"), four.text)
        assertEquals(one.spoken.replace("1", "4").replace("Onbewerkt", "Ultrabewerkt"), four.spoken)
        for (g in 1..4) assertTrue(Lang.NL.nova["food.nova.group.$g"].isNotBlank())
    }

    @Test
    fun `a day row carries the chip at the end of its note line and in its spoken name`() {
        val d = partial()
        val milk = FoodText.entryRow(d.entries.single { it.id == 51L }, Lang.NL, marker = true)
        assertEquals("NOVA${nb}1", milk.chip?.text)
        assertTrue(milk.spoken.contains("NOVA-groep 1, Onbewerkt"), milk.spoken)
        val cola = FoodText.entryRow(d.entries.single { it.id == 55L }, Lang.NL, marker = true)
        assertEquals("±${nb}NOVA${nb}4", cola.chip?.text)
        assertTrue(cola.spoken.contains("schatting, NOVA-groep 4, Ultrabewerkt, geschat. "), cola.spoken)
        val en = FoodText.entryRow(d.entries.single { it.id == 55L }, Lang.EN, marker = true)
        assertTrue(en.spoken.contains("estimate, NOVA group 4, Ultra-processed, estimated. "), en.spoken)
        assertEquals("NOVA${nb}1", FoodText.entryRow(d.entries.single { it.id == 52L }, Lang.NL, marker = true).chip?.text)
        val quick = FoodText.entryRow(d.entries.single { it.id == 54L }, Lang.NL, marker = true)
        assertNull(quick.chip)
        assertFalse(quick.spoken.contains("NOVA"), quick.spoken)
    }

    @Test
    fun `an explain row weights what stands up to and including the colon`() {
        val rows = Nova.explain(Lang.NL).groups
        assertEquals(4, rows.size)
        rows.forEach { assertTrue(Nova.explainLead(it) > 0 && it[Nova.explainLead(it) - 1] == ':', it) }
        assertEquals("1 Onbewerkt of weinig bewerkt:", rows[0].substring(0, Nova.explainLead(rows[0])))
        assertEquals(0, Nova.explainLead("no colon here"))
        assertEquals("Wat is dit?", "Wat is dit?".substring(Nova.explainLead("Wat is dit?")), "no colon: nothing is weighted")
    }

    @Test
    fun `the disclosure row of a fixed meal item shows the chosen option or Onbekend`() {
        assertEquals("4${nb}·${nb}Ultrabewerkt", Nova.chosenOption(4, Lang.NL).text)
        assertEquals("Onbekend", Nova.chosenOption(null, Lang.NL).text)
        assertEquals("Onbekend", Nova.chosenOption(9, Lang.NL).text, "a group outside 1..4 reads as unknown")
        assertEquals(Lang.EN.nova["food.nova.unknown"], Nova.chosenOption(null, Lang.EN).text)
    }

    @Test
    fun `a GARMIN row never gets a chip even when the server sent a group`() {
        val garmin = partial().entries[0].copy(source = FoodSource.GARMIN)
        assertNotNull(garmin.nova)
        val row = FoodText.entryRow(garmin, Lang.NL)
        assertNull(row.chip)
        assertFalse(row.spoken.contains("NOVA"), row.spoken)
    }
}

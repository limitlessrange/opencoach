package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.BodyAnswer
import dev.garmincoach.mobile.api.BodyFlag
import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.api.DataStatus
import dev.garmincoach.mobile.api.EntrySource
import dev.garmincoach.mobile.api.Home
import dev.garmincoach.mobile.api.InsightGroup
import dev.garmincoach.mobile.api.InsightGroupKey
import dev.garmincoach.mobile.api.InsightsResponse
import dev.garmincoach.mobile.api.Journal
import dev.garmincoach.mobile.api.JournalCard
import dev.garmincoach.mobile.api.JournalEntry
import dev.garmincoach.mobile.api.JournalInsights
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.api.OpenPart
import dev.garmincoach.mobile.api.PainPartPatterns
import dev.garmincoach.mobile.api.PainPattern
import dev.garmincoach.mobile.api.PainPatterns
import dev.garmincoach.mobile.api.PatternDirection
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.dagboek
import dev.garmincoach.mobile.text.DagboekText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Dagboek tab's sentences and derived rows, on the stub fixtures and small invented cases. */
class DagboekTextTest {
    private val journal = ApiJson.decodeFromString<Journal>(Fixtures.journal)
    private val home = ApiJson.decodeFromString<Home>(Fixtures.home)
    private val insights = ApiJson.decodeFromString<InsightsResponse>(Fixtures.insights)

    @Test
    fun `the three groups hold the 13 catalogue items in order`() {
        assertEquals(JournalItem.catalogue, DagboekText.groups.flatMap { it.items })
        assertEquals(listOf("Herstelzorg", "Leefstijl", "Stress en stemming"), DagboekText.groups.map { Lang.NL.dict.journal.groups[it.key] })
    }

    @Test
    fun `the day switch names the weekday and date`() {
        assertEquals("Vandaag · zo 22 nov", DagboekText.dayLabel(journal.today.date, false, Lang.NL))
        assertEquals("Yesterday · Sat 21 Nov", DagboekText.dayLabel(journal.yesterday.date, true, Lang.EN))
    }

    @Test
    fun `a logged row shows its time and its parts`() {
        assertEquals("gelogd 19:30", DagboekText.loggedLine(journal.today.entries.single(), Lang.NL))
        assertEquals("gelogd · linker bovenste kuit", DagboekText.loggedLine(journal.yesterday.entries.single(), Lang.NL))
        val many = JournalEntry("2026-11-22", JournalItem.FOAM_ROLLING, "07:55", listOf("gastrocnemius-left", "gastrocnemius-right", "knee-left", "shin-left"), EntrySource.USER, null, "x")
        assertEquals("gelogd 07:55 · linker bovenste kuit, rechter bovenste kuit en 2 meer", DagboekText.loggedLine(many, Lang.NL))
        assertEquals("left knee and right knee", DagboekText.partsText(listOf("knee-left", "knee-right"), Lang.EN))
        assertNull(DagboekText.partsText(emptyList(), Lang.NL))
    }

    @Test
    fun `how often counts the logged days of the last five weeks today on the right`() {
        val rows = DagboekText.frequency(insights.journal, "2026-11-22")
        val massage = rows.first { it.item == JournalItem.SPORTS_MASSAGE }
        assertEquals(35, massage.days.size)
        assertEquals(listOf(true, false), massage.days.takeLast(2)) // logged yesterday, not today
        assertEquals(1, massage.count)
        assertEquals(1, massage.counted) // 1 of the 5 WITH days
    }

    @Test
    fun `how often sorts by count drops old days and marks a ready card`() {
        fun card(item: JournalItem, status: DataStatus, with: Int, vararg days: String) =
            JournalCard("J:$item", item, status, groups = listOf(InsightGroup(InsightGroupKey.WITH, dayCount = with)), days = days.toList())
        val j = JournalInsights(
            minDays = 5,
            cards = listOf(
                card(JournalItem.SAUNA, DataStatus.NOT_ENOUGH_DATA, 3, "2026-11-20", "2026-10-01"),
                card(JournalItem.ALCOHOL, DataStatus.OK, 9, "2026-11-22", "2026-11-15", "2026-11-08"),
                card(JournalItem.TRAVEL, DataStatus.NOT_ENOUGH_DATA, 1, "2026-09-01"),
            ),
        )
        val rows = DagboekText.frequency(j, "2026-11-22")
        assertEquals(listOf(JournalItem.ALCOHOL, JournalItem.SAUNA), rows.map { it.item })
        assertTrue(rows[0].ready)
        assertEquals(3, rows[0].count)
        assertEquals(1, rows[1].count) // the October day is outside the 35 days
        assertEquals(3, rows[1].counted) // Wat werkt counts all WITH days, also the October one
    }

    @Test
    fun `an item logged today shows in the count but is not counted by Wat werkt until it is measured`() {
        val j = JournalInsights(
            minDays = 5,
            cards = listOf(
                JournalCard(
                    "J:SAUNA",
                    JournalItem.SAUNA,
                    DataStatus.NOT_ENOUGH_DATA,
                    groups = listOf(InsightGroup(InsightGroupKey.WITH, dayCount = 0)),
                    days = listOf("2026-11-22"),
                ),
            ),
        )
        val row = DagboekText.frequency(j, "2026-11-22").single()
        assertEquals(true, row.days.last())
        assertEquals(1, row.count)
        assertEquals(0, row.counted)
        // The two figures never add up to more than the minimum the note names: "1× · 0 van 5 geteld".
        val t = Lang.NL.dagboek
        assertEquals("1× · 0 van 5 geteld", "${t.times(row.count)} · ${t.counted(row.counted, j.minDays)}")
        assertTrue("telt mee zodra de metingen" in t.freqNote(j.minDays))
        assertEquals("0 of 5 counted", Lang.EN.dagboek.counted(row.counted, j.minDays))
    }

    @Test
    fun `counted never exceeds the minimum`() {
        val j = JournalInsights(
            minDays = 5,
            cards = listOf(
                JournalCard("J:ALCOHOL", JournalItem.ALCOHOL, DataStatus.NOT_ENOUGH_DATA, groups = listOf(InsightGroup(InsightGroupKey.WITH, dayCount = 8)), days = listOf("2026-11-20")),
            ),
        )
        assertEquals(5, DagboekText.frequency(j, "2026-11-22").single().counted)
    }

    @Test
    fun `the body row sums up the open spots`() {
        assertEquals("Linkerknie pijn · matig", DagboekText.bodySummary(home.body.open, Lang.NL))
        val calf = OpenPart("gastrocnemius-right", BodyKind.STIFF, BodySeverity.MODERATE, "2026-11-19", "2026-11-22", trend = BodyAnswer.SAME)
        assertEquals("Linkerknie pijn · matig, rechter bovenste kuit hetzelfde", DagboekText.bodySummary(home.body.open + calf, Lang.NL))
        assertNull(DagboekText.bodySummary(emptyList(), Lang.NL))
    }

    @Test
    fun `a marked spot says kind severity and since when`() {
        assertEquals("pijn · matig · sinds vandaag", DagboekText.openMeta(home.body.open.single(), home.date, Lang.NL))
        val calf = OpenPart("gastrocnemius-right", BodyKind.STIFF, BodySeverity.MODERATE, "2026-11-19", "2026-11-22")
        assertEquals("stijf · matig · sinds do 19 nov (4 dagen)", DagboekText.openMeta(calf, "2026-11-22", Lang.NL))
        assertEquals("stiff · moderate · since Thu 19 Nov (4 days)", DagboekText.openMeta(calf, "2026-11-22", Lang.EN))
    }

    @Test
    fun `the follow-up asks about the part in running text`() {
        assertEquals("Hoe is je linkerknie vandaag?", DagboekText.followQuestion("knee-left", Lang.NL))
        assertEquals("How is your left knee today?", DagboekText.followQuestion("knee-left", Lang.EN))
    }

    @Test
    fun `patterns still waiting collapse into one line naming the closest`() {
        val s = DagboekText.patterns(home.painPatterns, home.body.open, Lang.NL)
        assertEquals(emptyList(), s.rows)
        assertEquals("Nog 2 hebben meer gegevens nodig. Dichtstbij: linkerknie na basketbal, 1 van 5.", s.progress)
        assertEquals(emptyList(), s.flags)
    }

    @Test
    fun `a pattern with a direction is a row and a flagged spot gets the gentle note`() {
        val p = PainPatterns(
            5,
            listOf(
                PainPartPatterns(
                    "gastrocnemius-right",
                    patterns = listOf(
                        PainPattern("basketball", DataStatus.OK, PatternDirection.WORSE, n = 4, worse = 3),
                        PainPattern(null, DataStatus.OK, PatternDirection.NO_PATTERN, n = 6, worse = 1, tagged = 2, journalItem = JournalItem.SPORTS_MASSAGE),
                    ),
                ),
            ),
        )
        val open = listOf(OpenPart("knee-left", BodyKind.PAIN, BodySeverity.BAD, "2026-11-01", "2026-11-22", flags = listOf(BodyFlag.BAD_PAIN, BodyFlag.PERSISTENT)))
        val s = DagboekText.patterns(p, open, Lang.NL)
        assertEquals(
            listOf(
                "Rechter bovenste kuit: slechter de dag na basketbal (3 van 4)",
                "Rechter bovenste kuit na sportmassage: geen duidelijk patroon, 1 van de 6 keer slechter",
            ),
            s.rows,
        )
        assertNull(s.progress)
        assertEquals(listOf("Linkerknie is pijnlijk en ernstig, al twee weken of langer aan de gang. Overweeg een fysio of huisarts."), s.flags)
    }

    @Test
    fun `every region has a name in both languages`() {
        val regions = dev.garmincoach.mobile.body.BodyMap.regions
        assertEquals(10, regions.size)
        Lang.entries.forEach { lang -> regions.forEach { assertTrue(lang.dagboek.regions[it] != null, "$lang $it") } }
    }
}

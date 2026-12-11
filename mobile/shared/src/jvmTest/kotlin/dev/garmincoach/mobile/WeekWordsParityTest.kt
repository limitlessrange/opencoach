package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.WeekSignal
import dev.garmincoach.mobile.api.WeekVerdict
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.v3
import dev.garmincoach.mobile.i18n.week
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0020 section 7 is the source of the words: every row of its table (NL and EN) must equal what the dictionaries
 * produce, character for character, with the placeholders filled by their own `{name}`. The test fails (never skips)
 * when the ADR file is missing, when a row has no mapping, or when a mapping has no row.
 */
class WeekWordsParityTest {
    private fun adrRows(): Map<String, Pair<String, String>> {
        val path = System.getProperty("gc.adr20") ?: fail("system property gc.adr20 is not set")
        val file = File(path)
        if (!file.exists()) fail("ADR 0020 not found at $path")
        val lines = file.readLines()
        val from = lines.indexOfFirst { it.startsWith("## 7.") }
        val to = lines.indexOfFirst { it.startsWith("## 8.") }
        assertTrue(from in 0 until to, "section 7 not found in $path")
        val rows = linkedMapOf<String, Pair<String, String>>()
        for (line in lines.subList(from, to).filter { it.startsWith("|") && !it.startsWith("|---") }) {
            val cells = line.removePrefix("| ").removeSuffix(" |").split(" | ")
            if (cells.size != 3) fail("table row with ${cells.size} cells: $line")
            // Only the real header is skipped; the row whose key is also "key" has the words in its cells.
            if (cells[0] == "key" && cells[1] == "NL" && cells[2] == "EN") continue
            rows[cells[0]] = cells[1] to cells[2]
        }
        return rows
    }

    private fun mapping(): Map<String, (Lang) -> String> {
        val m = linkedMapOf<String, (Lang) -> String>()
        fun put(key: String, f: (Lang) -> String) { m[key] = f }
        WeekVerdict.entries.filter { it != WeekVerdict.UNKNOWN }.forEach { v ->
            put("verdict.$v") { it.week.verdict.getValue(v) }
        }
        put("early") { it.week.early }
        put("verdict.LEARNING") { it.week.learning(11111, 22222).replace("11111", "{have}").replace("22222", "{need}") }
        put("verdict.NO_DATA") { it.week.noData }
        put("tail.signals") { it.week.tailSignals("{signals}") }
        put("tail.STABLE") { it.week.tailStable }
        put("tail.LEARNING") { it.week.tailLearning }
        put("tail.NO_DATA") { it.week.tailNoData }
        put("week.range") { it.week.weekRange("{range}") }
        put("week.early") { it.week.weekEarly("{range}") }
        put("page.title") { it.week.pageTitle }
        put("page.lede") { it.week.pageLede }
        put("page.cadence") { it.week.pageCadence }
        put("section.evidence") { it.week.sectionEvidence }
        put("section.evidenceSub") { it.week.sectionEvidenceSub }
        put("section.weeks") { it.week.sectionWeeks }
        put("key") { it.week.key }
        put("error") { it.week.error }
        WeekSignal.entries.filter { it != WeekSignal.UNKNOWN }.forEach { s ->
            put("signal.$s") { it.week.signal.getValue(s) }
            if (s != WeekSignal.LOAD && s != WeekSignal.RECOVERY) put("signal.fitter.$s") { it.week.signalFitter.getValue(s) }
            if (s != WeekSignal.VO2_MAX && s != WeekSignal.FITNESS_AGE) put("signal.careful.$s") { it.week.signalCareful.getValue(s) }
        }
        put("row.VO2_MAX") { it.week.rowVo2("{then}", "{now}") }
        put("row.FITNESS_AGE") { it.week.rowFitnessAge("{then}", "{now}") }
        put("row.FITNESS_AGE.context") { it.week.rowFitnessAgeContext("{now}") }
        put("row.RESTING_HR") { it.week.rowRestingHr("{now}", "{then}") }
        put("row.HRV") { it.week.rowHrv("{now}", "{then}") }
        put("row.LOAD") { it.week.rowLoad("{now}") }
        put("row.LOAD.detail") { it.week.rowLoadDetail("{acute}", "{chronic}") }
        put("row.RECOVERY") { it.week.rowRecovery("{now}", "{of}") }
        put("row.RECOVERY.few") { it.week.rowRecoveryFew("{now}", "{of}") }
        put("row.nowOnly") { it.week.rowNowOnly("{value}") }
        put("row.value.FITNESS_AGE / RESTING_HR / HRV (VO2: bare number)") {
            val years = if (it == Lang.NL) "jaar" else "years"
            "{now} $years / ${it.week.valueRestingHr("{now}")} / ${it.week.valueHrv("{now}")}"
        }
        put("row.missing") { it.week.rowMissing }
        put("row.notCounted (spoken)") { it.week.rowNotCounted }
        put("push.FITTER") { it.week.pushFitter }
        put("push.CAREFUL") { it.week.pushCareful }
        put("push.NONE") { it.week.pushNone }
        put("push.BLOCKS (push NONE + valence WORSE)") { it.week.pushBlocks }
        put("verloop.FITTER / STABLE / WATCH") { l ->
            listOf(WeekVerdict.FITTER, WeekVerdict.STABLE, WeekVerdict.WATCH).joinToString(" / ") { l.week.verloopWord.getValue(it) }
        }
        put("verloop.current (current week, null)") { it.week.verloopCurrent }
        put("verloop.none (spoken; past null shown as —)") { it.week.verloopNone }
        put("verloop.wordA11y") { it.week.verloopWordA11y("{word}") }
        put("verloop.weeksSub") { it.v3.perWeekSub }
        put("reason.WEEK_CAREFUL") { it.week.reasonCareful("{signals}") }
        put("reason.WEEK_CAREFUL.early") { it.week.reasonCarefulEarly("{signals}") }
        put("reason.WEEK_FITTER") { it.week.reasonFitter("{signals}") }
        put("because.WEEK_CAREFUL (mover)") { it.week.becauseCareful }
        put("because.WEEK_CAREFUL.early") { it.week.becauseCarefulEarly }
        put("hold.WEEK_CAREFUL") { it.week.holdCareful("{kg} kg") }
        put("a11y.todayRow") { it.week.a11yTodayRow("{sentence}") }
        put("door (Presteren page lead door)") { it.week.door }
        put("cijfers.fitnessAge (rename, both clients)") { it.v3.fitnessAge }
        put("cijfers.capWeek (W17)") { it.v3.capWeek("{score}", "{base}", "{final}") }
        return m
    }

    @Test
    fun `every words row of ADR 0020 section 7 equals the dictionaries in NL and EN`() {
        val rows = adrRows()
        val mapping = mapping()
        assertEquals(emptySet(), rows.keys - mapping.keys, "rows without a mapping")
        assertEquals(emptySet(), mapping.keys - rows.keys, "mappings without a row")
        assertTrue(rows.containsKey("key"), "the real `key` row must be read")
        rows.forEach { (key, cells) ->
            val f = mapping.getValue(key)
            assertEquals(cells.first, f(Lang.NL), "NL $key")
            assertEquals(cells.second, f(Lang.EN), "EN $key")
        }
    }
}

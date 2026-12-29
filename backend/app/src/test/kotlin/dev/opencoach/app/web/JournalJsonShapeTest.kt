package dev.opencoach.app.web

import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.insights.CardStatus
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.journal.EntrySource
import dev.opencoach.core.journal.HeartRateContext
import dev.opencoach.core.journal.Journal
import dev.opencoach.core.journal.JournalCard
import dev.opencoach.core.journal.JournalDay
import dev.opencoach.core.journal.JournalEffectGroup
import dev.opencoach.core.journal.JournalEntry
import dev.opencoach.core.journal.JournalGroupKey
import dev.opencoach.core.journal.JournalHeadline
import dev.opencoach.core.journal.JournalInsights
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.JournalMetric
import dev.opencoach.core.journal.JournalMetricEffect
import dev.opencoach.core.journal.Moment
import dev.opencoach.core.journal.MomentKind
import dev.opencoach.core.journal.MomentRules
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * ADR 0010 section 7 "Contract nullability fixtures", backend side: hand-built core values go through the real MVC
 * serialisation and are compared STRICT with literal JSON, so field names, "HH:mm", local datetimes without offset,
 * enum spelling and explicit nulls are pinned.
 */
@WebMvcTest(controllers = [JournalJsonShapeTest.ShapeController::class])
@Import(JournalJsonShapeTest.ShapeController::class)
class JournalJsonShapeTest {

    @RestController
    @RequestMapping("/shape")
    class ShapeController {
        @GetMapping("/journal/{name}")
        fun journal(@PathVariable name: String): JournalResponse = JOURNALS.getValue(name).toResponse()

        @GetMapping("/insights/{name}")
        fun insights(@PathVariable name: String): JournalInsightsResponse = INSIGHTS.getValue(name).toResponse()
    }

    @Autowired lateinit var mvc: MockMvc

    private fun check(path: String, expected: String) {
        mvc.get("/shape/$path").andExpect {
            status { isOk() }
            content { json(expected, JsonCompareMode.STRICT) }
        }
    }

    private val noDays = """"today":{"date":"2026-11-22","entries":[]},"yesterday":{"date":"2026-11-21","entries":[]}"""

    @Test
    fun `an empty journal has both days with empty entries and no moments`() {
        check("journal/empty", """{$noDays,"moments":[]}""")
    }

    @Test
    fun `entries show null time, empty parts and a null momentId, and the sources USER and AUTO_CONFIRMED with a set momentId`() {
        check(
            "journal/entries",
            """{"today":{"date":"2026-11-22","entries":[
                {"date":"2026-11-22","item":"SAUNA","time":null,"parts":[],"source":"USER","momentId":null,"updatedAt":"2026-11-22T07:00:00Z"},
                {"date":"2026-11-22","item":"ALCOHOL","time":"00:05","parts":[],"source":"AUTO_CONFIRMED","momentId":"RECOVERY-1763737800","updatedAt":"2026-11-22T07:10:00Z"}]},
              "yesterday":{"date":"2026-11-21","entries":[
                {"date":"2026-11-21","item":"SPORTS_MASSAGE","time":"15:10","parts":["lower-back","knee-left"],"source":"USER","momentId":null,"updatedAt":"2026-11-21T15:40:00Z"}]},
              "moments":[]}""",
        )
    }

    @Test
    fun `moments show each kind and eventType, heartRate null and set with a negative and a positive delta`() {
        check(
            "journal/moments",
            """{$noDays,"moments":[
              {"id":"STRESS-1763803800","date":"2026-11-22","kind":"STRESSFUL","eventType":"STRESS","start":"2026-11-22T09:30:00","end":"2026-11-22T10:05:00",
               "durationMinutes":35,"bodyBatteryImpact":-6,"heartRate":{"mean":88,"usual":80.5,"delta":7.5},
               "labelOptions":["STRESSFUL_DAY","TRAVEL","ILL","LATE_CAFFEINE"]},
              {"id":"NAP-1763737800","date":"2026-11-21","kind":"RELAXED","eventType":"NAP","start":"2026-11-21T14:00:00","end":"2026-11-21T14:12:00",
               "durationMinutes":12,"bodyBatteryImpact":4,"heartRate":null,
               "labelOptions":["SPORTS_MASSAGE","SAUNA","STRETCHING","PHYSIO","FOAM_ROLLING","COLD_EXPOSURE"]},
              {"id":"RECOVERY-1763737801","date":"2026-11-21","kind":"RELAXED","eventType":"RECOVERY","start":"2026-11-21T15:10:00","end":"2026-11-21T16:00:00",
               "durationMinutes":50,"bodyBatteryImpact":12,"heartRate":{"mean":64,"usual":76.0,"delta":-12.0},
               "labelOptions":["SPORTS_MASSAGE","SAUNA","STRETCHING","PHYSIO","FOAM_ROLLING","COLD_EXPOSURE"]}]}""",
        )
    }

    @Test
    fun `journal insights without entries have a null startedOn and no cards`() {
        check("insights/empty", """{"minDays":5,"startedOn":null,"cards":[]}""")
    }

    private fun effectsJson(metric: String, n: Int, enough: Boolean) =
        if (enough) """{"metric":"$metric","sampleSize":$n,"delta":-6.9,"effectSd":-1.0,"sameDirection":$n}"""
        else """{"metric":"$metric","sampleSize":$n,"delta":null,"effectSd":null,"sameDirection":null}"""

    private fun allEffects(n: Int, enoughMetric: String?) = JournalMetric.entries.joinToString(",", "[", "]") {
        effectsJson(it.name, n, it.name == enoughMetric)
    }

    @Test
    fun `an OK CLEAR next-morning card has a headline with valence, both groups with seven effects and its WITH days`() {
        check(
            "insights/ok-clear",
            """{"minDays":5,"startedOn":"2026-10-20","cards":[{
              "id":"JOURNAL:ALCOHOL","item":"ALCOHOL","status":"OK","strength":"CLEAR","sampleSize":6,"alsoWorkoutDays":2,
              "headline":{"metric":"HRV","delta":-7.4,"effectSd":-1.1,"valence":"WORSE"},
              "groups":[{"key":"WITH","dayCount":6,"effects":${allEffects(6, "HRV")}},{"key":"WITHOUT","dayCount":30,"effects":${allEffects(30, "HRV")}}],
              "days":["2026-11-15","2026-11-08"],"fixedDays":false}]}""",
        )
    }

    @Test
    fun `a CLEAR card whose days are fixed weekdays says so with fixedDays true (ADR 0008 amendment 337)`() {
        check(
            "insights/fixed-days",
            """{"minDays":5,"startedOn":"2026-10-20","cards":[{
              "id":"JOURNAL:ALCOHOL","item":"ALCOHOL","status":"OK","strength":"CLEAR","sampleSize":6,"alsoWorkoutDays":2,
              "headline":{"metric":"HRV","delta":-7.4,"effectSd":-1.1,"valence":"WORSE"},
              "groups":[{"key":"WITH","dayCount":6,"effects":${allEffects(6, "HRV")}},{"key":"WITHOUT","dayCount":30,"effects":${allEffects(30, "HRV")}}],
              "days":[],"fixedDays":true}]}""",
        )
    }

    @Test
    fun `an OK SMALL card has a null valence and NOT_ENOUGH_DATA has a null headline and strength`() {
        check(
            "insights/small-and-progress",
            """{"minDays":5,"startedOn":"2026-10-20","cards":[
              {"id":"JOURNAL:STRETCHING","item":"STRETCHING","status":"OK","strength":"SMALL","sampleSize":5,"alsoWorkoutDays":0,
               "headline":{"metric":"SLEEP_SCORE","delta":1.0,"effectSd":0.2,"valence":null},
               "groups":[{"key":"WITH","dayCount":5,"effects":${allEffects(5, "SLEEP_SCORE")}},{"key":"WITHOUT","dayCount":30,"effects":${allEffects(30, "SLEEP_SCORE")}}],
               "days":[],"fixedDays":false},
              {"id":"JOURNAL:SAUNA","item":"SAUNA","status":"NOT_ENOUGH_DATA","strength":null,"sampleSize":2,"alsoWorkoutDays":0,
               "headline":null,
               "groups":[{"key":"WITH","dayCount":2,"effects":${allEffects(2, null)}},{"key":"WITHOUT","dayCount":30,"effects":${allEffects(2, null)}}],
               "days":["2026-11-02","2026-10-30"],"fixedDays":false}]}""",
        )
    }

    @Test
    fun `a headline can be a same-day metric DAY_STRESS or DAY_RECHARGE and BETTER`() {
        check(
            "insights/same-day",
            """{"minDays":5,"startedOn":"2026-10-20","cards":[
              {"id":"JOURNAL:SAUNA","item":"SAUNA","status":"OK","strength":"CLEAR","sampleSize":5,"alsoWorkoutDays":1,
               "headline":{"metric":"DAY_STRESS","delta":-4.0,"effectSd":-1.3,"valence":"BETTER"},
               "groups":[{"key":"WITH","dayCount":5,"effects":${allEffects(5, "DAY_STRESS")}},{"key":"WITHOUT","dayCount":30,"effects":${allEffects(30, "DAY_STRESS")}}],
               "days":[],"fixedDays":false},
              {"id":"JOURNAL:PHYSIO","item":"PHYSIO","status":"OK","strength":"CLEAR","sampleSize":5,"alsoWorkoutDays":0,
               "headline":{"metric":"DAY_RECHARGE","delta":9.0,"effectSd":1.8,"valence":"BETTER"},
               "groups":[{"key":"WITH","dayCount":5,"effects":${allEffects(5, "DAY_RECHARGE")}},{"key":"WITHOUT","dayCount":30,"effects":${allEffects(30, "DAY_RECHARGE")}}],
               "days":[],"fixedDays":false}]}""",
        )
    }

    companion object {
        private val TODAY = LocalDate.of(2026, 11, 22)
        private val NONE = Journal(JournalDay(TODAY, emptyList()), JournalDay(TODAY.minusDays(1), emptyList()), emptyList())

        private fun entry(date: LocalDate, item: JournalItem, time: LocalTime?, parts: List<BodyPart>, source: EntrySource, momentId: String?, at: String) =
            JournalEntry(date, item, time, parts, source, momentId, Instant.parse("2026-11-20T00:00:00Z"), Instant.parse(at))

        private val relaxed = MomentRules.LABEL_OPTIONS.getValue(MomentKind.RELAXED)
        private val stressful = MomentRules.LABEL_OPTIONS.getValue(MomentKind.STRESSFUL)

        val JOURNALS: Map<String, Journal> = mapOf(
            "empty" to NONE,
            "entries" to Journal(
                JournalDay(
                    TODAY,
                    listOf(
                        entry(TODAY, JournalItem.SAUNA, null, emptyList(), EntrySource.USER, null, "2026-11-22T07:00:00Z"),
                        entry(TODAY, JournalItem.ALCOHOL, LocalTime.of(0, 5), emptyList(), EntrySource.AUTO_CONFIRMED, "RECOVERY-1763737800", "2026-11-22T07:10:00Z"),
                    ),
                ),
                JournalDay(
                    TODAY.minusDays(1),
                    listOf(
                        entry(
                            TODAY.minusDays(1), JournalItem.SPORTS_MASSAGE, LocalTime.of(15, 10), listOf(BodyPart.LOWER_BACK, BodyPart.KNEE_LEFT),
                            EntrySource.USER, null, "2026-11-21T15:40:00Z",
                        ),
                    ),
                ),
                emptyList(),
            ),
            "moments" to NONE.copy(
                moments = listOf(
                    Moment(
                        "STRESS-1763803800", TODAY, MomentKind.STRESSFUL, "STRESS", LocalDateTime.parse("2026-11-22T09:30:00"),
                        LocalDateTime.parse("2026-11-22T10:05:00"), 35, -6, HeartRateContext(88, 80.5, 7.5), stressful,
                    ),
                    Moment(
                        "NAP-1763737800", TODAY.minusDays(1), MomentKind.RELAXED, "NAP", LocalDateTime.parse("2026-11-21T14:00:00"),
                        LocalDateTime.parse("2026-11-21T14:12:00"), 12, 4, null, relaxed,
                    ),
                    Moment(
                        "RECOVERY-1763737801", TODAY.minusDays(1), MomentKind.RELAXED, "RECOVERY", LocalDateTime.parse("2026-11-21T15:10:00"),
                        LocalDateTime.parse("2026-11-21T16:00:00"), 50, 12, HeartRateContext(64, 76.0, -12.0), relaxed,
                    ),
                ),
            ),
        )

        /** [n] observations for the [enough] metric in a group, nulls elsewhere (mirrors `allEffects` above). */
        private fun group(key: JournalGroupKey, dayCount: Int, n: Int, enough: JournalMetric?) = JournalEffectGroup(
            key, dayCount,
            JournalMetric.entries.map {
                if (it == enough) JournalMetricEffect(it, n, -6.9, -1.0, n) else JournalMetricEffect(it, n, null, null, null)
            },
        )

        private fun card(
            item: JournalItem, status: CardStatus, strength: Strength?, size: Int, also: Int, headline: JournalHeadline?, metric: JournalMetric?,
            withDays: Int, withoutDays: Int, withN: Int, withoutN: Int, days: List<LocalDate>, fixedDays: Boolean = false,
        ) = JournalCard(
            "JOURNAL:$item", item, status, strength, size, also, headline,
            listOf(group(JournalGroupKey.WITH, withDays, withN, metric), group(JournalGroupKey.WITHOUT, withoutDays, withoutN, metric)), days, fixedDays,
        )

        private val START = LocalDate.of(2026, 10, 20)

        val INSIGHTS: Map<String, JournalInsights> = mapOf(
            "empty" to JournalInsights(5, null, emptyList()),
            "ok-clear" to JournalInsights(
                5, START,
                listOf(
                    card(
                        JournalItem.ALCOHOL, CardStatus.OK, Strength.CLEAR, 6, 2, JournalHeadline(JournalMetric.HRV, -7.4, -1.1, Valence.WORSE),
                        JournalMetric.HRV, 6, 30, 6, 30, listOf(LocalDate.of(2026, 11, 15), LocalDate.of(2026, 11, 8)),
                    ),
                ),
            ),
            "fixed-days" to JournalInsights(
                5, START,
                listOf(
                    card(
                        JournalItem.ALCOHOL, CardStatus.OK, Strength.CLEAR, 6, 2, JournalHeadline(JournalMetric.HRV, -7.4, -1.1, Valence.WORSE),
                        JournalMetric.HRV, 6, 30, 6, 30, emptyList(), fixedDays = true,
                    ),
                ),
            ),
            "small-and-progress" to JournalInsights(
                5, START,
                listOf(
                    card(
                        JournalItem.STRETCHING, CardStatus.OK, Strength.SMALL, 5, 0, JournalHeadline(JournalMetric.SLEEP_SCORE, 1.0, 0.2, null),
                        JournalMetric.SLEEP_SCORE, 5, 30, 5, 30, emptyList(),
                    ),
                    card(
                        JournalItem.SAUNA, CardStatus.NOT_ENOUGH_DATA, null, 2, 0, null, null, 2, 30, 2, 2,
                        listOf(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 10, 30)),
                    ),
                ),
            ),
            "same-day" to JournalInsights(
                5, START,
                listOf(
                    card(
                        JournalItem.SAUNA, CardStatus.OK, Strength.CLEAR, 5, 1, JournalHeadline(JournalMetric.DAY_STRESS, -4.0, -1.3, Valence.BETTER),
                        JournalMetric.DAY_STRESS, 5, 30, 5, 30, emptyList(),
                    ),
                    card(
                        JournalItem.PHYSIO, CardStatus.OK, Strength.CLEAR, 5, 0, JournalHeadline(JournalMetric.DAY_RECHARGE, 9.0, 1.8, Valence.BETTER),
                        JournalMetric.DAY_RECHARGE, 5, 30, 5, 30, emptyList(),
                    ),
                ),
            ),
        )
    }
}

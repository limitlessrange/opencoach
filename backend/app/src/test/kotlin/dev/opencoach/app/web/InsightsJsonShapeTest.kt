package dev.opencoach.app.web

import dev.opencoach.core.insights.CardKind
import dev.opencoach.core.insights.CardSession
import dev.opencoach.core.insights.CardStatus
import dev.opencoach.core.insights.EffectGroup
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.insights.GroupKey
import dev.opencoach.core.insights.Headline
import dev.opencoach.core.insights.InsightCard
import dev.opencoach.core.insights.InsightsResult
import dev.opencoach.core.insights.MetricEffect
import dev.opencoach.core.insights.RecoveredBy
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import dev.opencoach.core.journal.JournalInsights
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * ADR 0008 section 4 "Contract nullability fixtures", backend side: hand-built core results go through the real MVC
 * serialization (no Jackson customisation) and are compared STRICT, so field names, enum spelling and explicit nulls
 * are pinned. The frontend relies on explicit `null` for headline/strength/recoveredBy/delta/effectSd/sameDirection/
 * valence/group.
 */
@WebMvcTest(controllers = [InsightsJsonShapeTest.ShapeController::class])
@Import(InsightsJsonShapeTest.ShapeController::class)
class InsightsJsonShapeTest {

    @RestController
    @RequestMapping("/shape")
    class ShapeController {
        @GetMapping("/{name}")
        fun shape(@PathVariable name: String): InsightsResponse = InsightsResult(DAY, 5, FIXTURES.getValue(name)).toResponse(JournalInsights(5, null, emptyList()))
    }

    @Autowired lateinit var mvc: MockMvc

    private fun check(name: String, expected: String) {
        mvc.get("/shape/$name").andExpect {
            status { isOk() }
            content { json(expected, JsonCompareMode.STRICT) }
        }
    }

    /** The five effects in EffectMetric order; mirrors `effects(n, true)` below (values are the same table). */
    private fun effectsJson(n: Int) =
        """[{"metric":"HRV","sampleSize":$n,"delta":6.2,"effectSd":0.9,"sameDirection":${n - 1}},
          {"metric":"RESTING_HR","sampleSize":$n,"delta":-1.5,"effectSd":-0.8,"sameDirection":${n - 2}},
          {"metric":"SLEEP_SCORE","sampleSize":$n,"delta":2.0,"effectSd":0.3,"sameDirection":${n - 3}},
          {"metric":"SLEEP_DURATION","sampleSize":$n,"delta":-600.0,"effectSd":-0.6,"sameDirection":${n - 3}},
          {"metric":"BODY_BATTERY_AT_WAKE","sampleSize":3,"delta":null,"effectSd":null,"sameDirection":null}]"""

    @Test
    fun `an OK CLEAR type card has every field of the ADR example and a null recoveredBy, group, with excludedOverlap above 0`() {
        check(
            "type-clear",
            """{"asOf":"2026-11-20","minSessions":5,"cards":[{
              "id":"TYPE:yoga","kind":"TYPE","typeKey":"yoga","status":"OK","strength":"CLEAR","sampleSize":7,"excludedOverlap":1,
              "headline":{"metric":"HRV","delta":6.2,"effectSd":0.9,"valence":"BETTER"},
              "recoveredBy":null,
              "groups":[{"key":"ALL","sessionCount":7,"effects":${effectsJson(7)}}],
              "sessions":[{"id":1234567890,"startTimeLocal":"2026-11-16T07:30:00","group":null}],
              "fixedDays":false
            }],"journal":{"minDays":5,"startedOn":null,"cards":[]}}""",
        )
    }

    @Test
    fun `a CLEAR card whose sessions fall on fixed weekdays says so with fixedDays true (ADR 0008 amendment 337)`() {
        check(
            "fixed-days",
            """{"asOf":"2026-11-20","minSessions":5,"cards":[{
              "id":"TYPE:yoga","kind":"TYPE","typeKey":"yoga","status":"OK","strength":"CLEAR","sampleSize":7,"excludedOverlap":0,
              "headline":{"metric":"HRV","delta":6.2,"effectSd":0.9,"valence":"BETTER"},
              "recoveredBy":null,
              "groups":[{"key":"ALL","sessionCount":7,"effects":${effectsJson(7)}}],
              "sessions":[],
              "fixedDays":true
            }],"journal":{"minDays":5,"startedOn":null,"cards":[]}}""",
        )
    }

    @Test
    fun `a NOT_ENOUGH_DATA card has null headline and strength and excludedOverlap 0 and null effect numbers`() {
        check(
            "not-enough",
            """{"asOf":"2026-11-20","minSessions":5,"cards":[{
              "id":"TYPE:running","kind":"TYPE","typeKey":"running","status":"NOT_ENOUGH_DATA","strength":null,"sampleSize":3,
              "excludedOverlap":0,"headline":null,"recoveredBy":null,
              "groups":[{"key":"ALL","sessionCount":3,"effects":${notEnoughEffects()}}],
              "sessions":[],"fixedDays":false
            }],"journal":{"minDays":5,"startedOn":null,"cards":[]}}""",
        )
    }

    private fun notEnoughEffects() = "[" + EffectMetric.entries.joinToString(",") {
        """{"metric":"${it.name}","sampleSize":3,"delta":null,"effectSd":null,"sameDirection":null}"""
    } + "]"

    @Test
    fun `a SMALL strength card has a null valence in its headline`() {
        check(
            "small",
            """{"asOf":"2026-11-20","minSessions":5,"cards":[{
              "id":"TYPE:yoga","kind":"TYPE","typeKey":"yoga","status":"OK","strength":"SMALL","sampleSize":5,"excludedOverlap":0,
              "headline":{"metric":"SLEEP_SCORE","delta":2.0,"effectSd":0.3,"valence":null},
              "recoveredBy":null,
              "groups":[{"key":"ALL","sessionCount":5,"effects":${effectsJson(5)}}],
              "sessions":[],"fixedDays":false
            }],"journal":{"minDays":5,"startedOn":null,"cards":[]}}""",
        )
    }

    @Test
    fun `RECOVERY cards serialize each recoveredBy value`() {
        for (r in RecoveredBy.entries) {
            check(
                "recovery-${r.name}",
                """{"asOf":"2026-11-20","minSessions":5,"cards":[{
                  "id":"RECOVERY:yoga","kind":"RECOVERY","typeKey":"yoga","status":"OK","strength":"CLEAR","sampleSize":6,"excludedOverlap":2,
                  "headline":{"metric":"SLEEP_DURATION","delta":-600.0,"effectSd":-0.6,"valence":"WORSE"},
                  "recoveredBy":"${r.name}",
                  "groups":[{"key":"MORNING_1","sessionCount":6,"effects":${effectsJson(6)}},{"key":"MORNING_2","sessionCount":6,"effects":${effectsJson(6)}}],
                  "sessions":[],"fixedDays":false
                }],"journal":{"minDays":5,"startedOn":null,"cards":[]}}""",
            )
        }
    }

    @Test
    fun `TIME_OF_DAY and BACK_TO_BACK cards carry the session group key, null when it has none`() {
        check(
            "time-of-day",
            """{"asOf":"2026-11-20","minSessions":5,"cards":[{
              "id":"TIME_OF_DAY:yoga","kind":"TIME_OF_DAY","typeKey":"yoga","status":"OK","strength":"CLEAR","sampleSize":5,"excludedOverlap":0,
              "headline":{"metric":"HRV","delta":6.2,"effectSd":0.9,"valence":"BETTER"},
              "recoveredBy":null,
              "groups":[{"key":"MORNING","sessionCount":5,"effects":${effectsJson(5)}},{"key":"EVENING","sessionCount":5,"effects":${effectsJson(5)}}],
              "sessions":[{"id":2,"startTimeLocal":"2026-11-17T18:00:00","group":"EVENING"},
                          {"id":1,"startTimeLocal":"2026-11-17T07:00:00","group":null}],"fixedDays":false
            }],"journal":{"minDays":5,"startedOn":null,"cards":[]}}""",
        )
        check(
            "back-to-back",
            """{"asOf":"2026-11-20","minSessions":5,"cards":[{
              "id":"BACK_TO_BACK:yoga","kind":"BACK_TO_BACK","typeKey":"yoga","status":"OK","strength":"CLEAR","sampleSize":5,"excludedOverlap":0,
              "headline":{"metric":"SLEEP_DURATION","delta":-600.0,"effectSd":-0.6,"valence":"WORSE"},
              "recoveredBy":null,
              "groups":[{"key":"BACK_TO_BACK","sessionCount":5,"effects":${effectsJson(5)}},{"key":"SINGLE","sessionCount":5,"effects":${effectsJson(5)}}],
              "sessions":[{"id":3,"startTimeLocal":"2026-11-18T07:00:00","group":"BACK_TO_BACK"},
                          {"id":4,"startTimeLocal":"2026-11-15T07:00:00","group":"SINGLE"}],"fixedDays":false
            }],"journal":{"minDays":5,"startedOn":null,"cards":[]}}""",
        )
    }

    @Test
    fun `no cards is an empty list`() {
        check("empty", """{"asOf":"2026-11-20","minSessions":5,"cards":[],"journal":{"minDays":5,"startedOn":null,"cards":[]}}""")
    }

    companion object {
        private val DAY = LocalDate.of(2026, 11, 20)

        /** Mirrors effectsJson: first four metrics have n observations, Body Battery has 3 (so null). */
        private fun effects(n: Int, enough: Boolean = true) = EffectMetric.entries.mapIndexed { i, m ->
            if (enough && i < 4) {
                val v = listOf(6.2 to 0.9, -1.5 to -0.8, 2.0 to 0.3, -600.0 to -0.6)[i]
                MetricEffect(m, n, v.first, v.second, n - listOf(1, 2, 3, 3)[i])
            } else {
                MetricEffect(m, if (enough) 3 else n, null, null, null)
            }
        }

        private fun both(a: GroupKey, b: GroupKey, n: Int) = listOf(EffectGroup(a, n, effects(n)), EffectGroup(b, n, effects(n)))

        private fun card(
            kind: CardKind,
            status: CardStatus = CardStatus.OK,
            strength: Strength? = Strength.CLEAR,
            sampleSize: Int = 7,
            excluded: Int = 0,
            headline: Headline? = Headline(EffectMetric.HRV, 6.2, 0.9, Valence.BETTER),
            recoveredBy: RecoveredBy? = null,
            groups: List<EffectGroup> = emptyList(),
            sessions: List<CardSession> = emptyList(),
            type: String = "yoga",
            fixedDays: Boolean = false,
        ) = InsightCard("${kind.name}:$type", kind, type, status, strength, sampleSize, excluded, headline, recoveredBy, groups, sessions, fixedDays)

        private fun recovery(r: RecoveredBy?) = listOf(
            card(
                CardKind.RECOVERY, sampleSize = 6, excluded = 2, headline = Headline(EffectMetric.SLEEP_DURATION, -600.0, -0.6, Valence.WORSE),
                recoveredBy = r, groups = both(GroupKey.MORNING_1, GroupKey.MORNING_2, 6),
            ),
        )

        val FIXTURES: Map<String, List<InsightCard>> = mapOf(
            "type-clear" to listOf(
                card(
                    CardKind.TYPE, excluded = 1, groups = listOf(EffectGroup(GroupKey.ALL, 7, effects(7))),
                    sessions = listOf(CardSession(1234567890, LocalDateTime.of(2026, 11, 16, 7, 30), null)),
                ),
            ),
            "fixed-days" to listOf(card(CardKind.TYPE, groups = listOf(EffectGroup(GroupKey.ALL, 7, effects(7))), fixedDays = true)),
            "not-enough" to listOf(
                card(
                    CardKind.TYPE, CardStatus.NOT_ENOUGH_DATA, null, 3, 0, null, null,
                    listOf(EffectGroup(GroupKey.ALL, 3, effects(3, false))), type = "running",
                ),
            ),
            "small" to listOf(
                card(
                    CardKind.TYPE, strength = Strength.SMALL, sampleSize = 5,
                    headline = Headline(EffectMetric.SLEEP_SCORE, 2.0, 0.3, null),
                    groups = listOf(EffectGroup(GroupKey.ALL, 5, effects(5))),
                ),
            ),
            "time-of-day" to listOf(
                card(
                    CardKind.TIME_OF_DAY, sampleSize = 5, headline = Headline(EffectMetric.HRV, 6.2, 0.9, Valence.BETTER),
                    groups = both(GroupKey.MORNING, GroupKey.EVENING, 5),
                    sessions = listOf(
                        CardSession(2, LocalDateTime.of(2026, 11, 17, 18, 0), GroupKey.EVENING),
                        CardSession(1, LocalDateTime.of(2026, 11, 17, 7, 0), null),
                    ),
                ),
            ),
            "back-to-back" to listOf(
                card(
                    CardKind.BACK_TO_BACK, sampleSize = 5,
                    headline = Headline(EffectMetric.SLEEP_DURATION, -600.0, -0.6, Valence.WORSE),
                    groups = both(GroupKey.BACK_TO_BACK, GroupKey.SINGLE, 5),
                    sessions = listOf(
                        CardSession(3, LocalDateTime.of(2026, 11, 18, 7, 0), GroupKey.BACK_TO_BACK),
                        CardSession(4, LocalDateTime.of(2026, 11, 15, 7, 0), GroupKey.SINGLE),
                    ),
                ),
            ),
            "empty" to emptyList(),
        ) + RecoveredBy.entries.associate { "recovery-${it.name}" to recovery(it) }
    }
}

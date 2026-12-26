package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.AvoidBecause
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.CallBasis
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.DataStatus
import dev.opencoach.mobile.api.Disagreement
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.FactorRange
import dev.opencoach.mobile.api.FitAvoid
import dev.opencoach.mobile.api.Fits
import dev.opencoach.mobile.api.Intensity
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.Lead
import dev.opencoach.mobile.api.LeadDomain
import dev.opencoach.mobile.api.LeadSession
import dev.opencoach.mobile.api.Night
import dev.opencoach.mobile.api.NightStatus
import dev.opencoach.mobile.api.Phase
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.api.RangeStatus
import dev.opencoach.mobile.api.RecoveryMetric
import dev.opencoach.mobile.api.RecoveryMetricValue
import dev.opencoach.mobile.api.RecoveryState
import dev.opencoach.mobile.api.SignVerdict
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.StatusCheckin
import dev.opencoach.mobile.api.TodaySession
import dev.opencoach.mobile.api.TodaysCall
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.CardReasonKind
import dev.opencoach.mobile.text.PlanSign
import dev.opencoach.mobile.text.StatusText
import dev.opencoach.mobile.text.TodayLine
import dev.opencoach.mobile.text.plain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * ADR 0014 amendment 2026-12-16 (S29 to S32): the client rules of Vandaag run against the shared case file
 * docs/adr/0014-today-line-cases.json, all 78 cases of the four groups, in Dutch and in English. The file is the contract of both clients (the
 * web runs the same one): a failing case is a finding for the lead, never a value to adjust here. The test FAILS (never skips) when the file is
 * missing or a group is empty.
 */
class TodayLineCasesTest {
    private val file: JsonObject by lazy {
        val path = System.getProperty("gc.todayline") ?: fail("system property gc.todayline is not set")
        val f = File(path)
        if (!f.exists()) fail("the case file is not found at $path")
        Json.parseToJsonElement(f.readText()).jsonObject
    }
    private val base = ApiJson.decodeFromString<Status>(Fixtures.status)
    private val langs = listOf(Lang.NL to "nl", Lang.EN to "en")

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    /** The cases of one group with the group's `defaults` under every case (shallow, as the file says). */
    private fun group(name: String): List<JsonObject> {
        val g = file[name]?.jsonObject ?: fail("group $name is missing")
        val defaults = g["defaults"]?.jsonObject ?: JsonObject(emptyMap())
        val cases = g["cases"]?.jsonArray ?: fail("group $name has no cases")
        return cases.map { JsonObject(defaults + it.jsonObject) }
    }

    private fun level(s: String?): CallLevel? = s?.let { CallLevel.valueOf(it) }

    private fun status(
        level: CallLevel?, callStatus: String = "OK", basis: String = "GARMIN", night: String = "IN", phase: String = "MORNING",
        avoid: List<FitAvoid> = emptyList(), date: String = "2026-12-16",
    ): Status = base.copy(
        date = date,
        phase = Phase.valueOf(phase),
        night = Night(NightStatus.valueOf(night)),
        verdict = base.verdict.copy(
            call = TodaysCall(status = DataStatus.valueOf(callStatus), level = level, reasons = emptyList(), basis = CallBasis.valueOf(basis)),
            step = level?.let { StatusText.stepOf(it) },
            fits = Fits(emptyList(), avoid),
        ),
    )

    private fun avoidOf(c: JsonObject): List<FitAvoid> = (c["avoid"] as? JsonArray).orEmpty().map { a ->
        val o = a.jsonObject
        FitAvoid(o.str("typeKey") ?: "", Intensity.HARD, AvoidBecause.valueOf(o.str("because") ?: "UNKNOWN"), o.str("part"), null)
    }

    private fun item(kind: PlannedKind = PlannedKind.OTHER, intensity: String?, status: String, id: Long = 1): PlannedWorkout =
        PlannedWorkout(
            id = id, kind = kind, intensity = intensity?.let { PlanIntensity.valueOf(it) } ?: PlanIntensity.UNKNOWN, start = "19:30", minutes = 60,
            status = ItemStatus.valueOf(status),
        )

    @Test
    fun `the case file holds the four groups and every one is filled`() {
        assertEquals(21, group("planSign").size)
        assertEquals(11, group("plannedHeadline").size)
        assertEquals(40, group("heroReason").size)
        assertEquals(6, group("lastSevenDays").size)
    }

    @Test
    fun `the kind to type key table of the case file is the one the sign reads`() {
        val table = file["kindTypeKeys"]?.jsonObject ?: fail("kindTypeKeys is missing")
        for ((kind, keys) in table) {
            if (kind == "why") continue
            val k = PlannedKind.valueOf(kind)
            assertEquals(keys.jsonArray.map { it.jsonPrimitive.content }, TodayLine.kindTypeKeys[k], "type keys of $kind")
        }
        assertEquals(PlannedKind.entries.filter { it != PlannedKind.UNKNOWN }.toSet(), TodayLine.kindTypeKeys.keys, "every kind has an entry")
    }

    @Test
    fun `all 21 plan sign cases give the sign and its words in NL and EN`() {
        for (c in group("planSign")) {
            val why = c.str("why")
            val s = status(
                level(c.str("level")), c.str("callStatus") ?: "OK", c.str("basis") ?: "GARMIN", c.str("night") ?: "IN", avoid = avoidOf(c),
            )
            val w = item(PlannedKind.valueOf(c.str("kind") ?: "OTHER"), c.str("intensity"), c.str("status") ?: "PLANNED")
            val sign = TodayLine.planSign(s, w)
            val expected = c.str("sign")
            val actual = when (sign) {
                is PlanSign.Harder -> "HARDER"
                is PlanSign.BetterNot -> "BETTER_NOT"
                null -> null
            }
            assertEquals(expected, actual, "sign: $why")
            if (sign == null) continue
            for ((lang, key) in langs) assertEquals(c.str(key), TodayLine.signText(sign, lang), "words $key: $why")
            when (sign) {
                is PlanSign.Harder -> assertEquals(c["stairStep"]?.jsonPrimitive?.int, sign.step, "stair step: $why")
                is PlanSign.BetterNot -> assertEquals(c.str("part"), sign.part, "part: $why")
            }
        }
    }

    @Test
    fun `all 11 headline cases say as planned only beside a session that fits`() {
        for (c in group("plannedHeadline")) {
            val why = c.str("why")
            val checkinPlain = c["checkinPlain"]?.jsonPrimitive?.boolean == true
            val behind = c.str("lead") == "BEHIND"
            val base = status(level(c.str("level")), basis = if (checkinPlain) "CHECKIN" else "GARMIN")
            val s = base.copy(
                verdict = base.verdict.copy(
                    lead = Lead(LeadDomain.RECOVERY, if (behind) RecoveryState.BEHIND.name else RecoveryState.RECOVERED.name),
                    checkin = StatusCheckin(done = true, energy = 4),
                ),
            )
            val items = c["items"]!!.jsonArray.mapIndexed { i, e -> item(intensity = e.jsonObject.str("intensity"), status = e.jsonObject.str("status") ?: "PLANNED", id = i + 1L) }
            val planned = TodayLine.planFitsAdvice(s, items)
            val heavier = TodayLine.heavierThanCall(s, items)
            for ((lang, key) in langs) assertEquals(c.str(key), StatusText.sentence2(s, lang, planned, heavier), "sentence 2 $key: $why")
        }
    }

    // ---- heroReason ----

    private val metricsOrder = listOf(RecoveryMetric.HRV, RecoveryMetric.RESTING_HR, RecoveryMetric.BODY_BATTERY_AT_WAKE)

    private fun metricRow(metric: RecoveryMetric, state: String): RecoveryMetricValue {
        val row = base.recovery.metrics.first { it.metric == metric }
        val bad = if (metric == RecoveryMetric.RESTING_HR) RangeStatus.ABOVE else RangeStatus.BELOW
        val range = when (state) {
            "IN_ORDER" -> RangeStatus.IN_RANGE
            "NOT_JUDGED" -> RangeStatus.WARMING_UP
            else -> bad
        }
        val worse = state == "OFF" || state == "FAR"
        return row.copy(
            range = FactorRange(status = range, low = 50.0, high = 70.0),
            sign = if (worse) SignVerdict.WORSE else SignVerdict.IN_LINE, off = worse, farOff = state == "FAR",
        )
    }

    private fun heroStatus(c: JsonObject): Status {
        val s = status(level(c.str("level")), basis = c.str("basis") ?: "GARMIN", night = c.str("night") ?: "IN", phase = c.str("phase") ?: "MORNING", date = c.str("date") ?: "2026-12-16")
        val metrics = c["metrics"]!!.jsonObject
        val lead = c["lead"]!!.jsonObject
        val rs = c["recoveryState"]
        val session = TodaySession(1, "basketball", "2026-12-16T17:00:00Z", "2026-12-16T18:00:00Z", 60, 100.0, Intensity.HARD, null)
        val because = (c["because"] as? JsonArray).orEmpty().map { b ->
            val o = b.jsonObject
            CallReason(
                code = CallReasonCode.valueOf(o.str("code") ?: "UNKNOWN"), effect = dev.opencoach.mobile.api.ReasonEffect.LIMITS,
                metric = o.str("metric")?.let { EffectMetric.valueOf(it) }, part = o.str("part"), kind = o.str("kind")?.let { BodyKind.valueOf(it) },
                typeKey = o.str("typeKey"), early = o["early"]?.jsonPrimitive?.boolean ?: false,
            )
        }
        return s.copy(
            verdict = s.verdict.copy(
                disagreement = c.str("disagreement")?.let { Disagreement.valueOf(it) },
                lead = Lead(
                    LeadDomain.valueOf(lead.str("domain") ?: "NONE"), lead.str("state"), lead.str("part"),
                    lead.str("sessionDate")?.let { LeadSession(1, "basketball", it) },
                ),
                because = because,
            ),
            recovery = s.recovery.copy(
                state = if (rs == null) RecoveryState.RECOVERED else if (rs is JsonNull) null else RecoveryState.valueOf(rs.jsonPrimitive.content),
                metrics = metricsOrder.map { metricRow(it, metrics[it.name]!!.jsonPrimitive.content) },
                spots = emptyList(),
            ),
            performing = s.performing.copy(todaySessions = List(c["todaySessions"]?.jsonPrimitive?.int ?: 0) { session }),
            sleepStress = s.sleepStress.copy(bodyBattery = c.str("bodyBattery")?.let { s.sleepStress.bodyBattery?.copy(latest = it.toDouble()) ?: fail("no Body Battery in the base fixture") }),
        )
    }

    @Test
    fun `all 40 reason cases draw the hero line the link and the why card slot in NL and EN`() {
        for (c in group("heroReason")) {
            val why = c.str("why")
            val s = heroStatus(c)
            for ((lang, key) in langs) {
                val model = StatusText.today(s, lang).verdict
                val hero = model.heroReason
                val expected = c.str(key)
                if (expected == null) {
                    assertNull(hero, "no line ($key): $why")
                } else {
                    assertNotNull(hero, "a line ($key): $why")
                    assertEquals(expected, hero.rich.plain(), "line ($key): $why")
                    assertEquals(c.str("app"), hero.target, "target ($key): $why")
                    if (hero.target != null) assertTrue(hero.spoken?.startsWith("$expected. ") == true, "spoken ($key): $why: ${hero.spoken}")
                    else assertNull(hero.spoken, "plain text has no spoken label ($key): $why")
                    // no metric mark: no data hue enters the day panel
                    assertTrue(hero.rich.all { it.mark == null }, "no mark ($key): $why")
                }
                // the why card's because slot while the hero keeps its line
                val kind = TodayLine.cardKind(s, model)
                val card = TodayLine.cardReason(model, heroKept = true)
                val wanted = c.str("card")
                if (wanted == "NONE") {
                    assertEquals(CardReasonKind.NONE, kind, "card NONE ($key): $why")
                    assertNull(card, "an empty slot ($key): $why")
                }
                if (wanted == "MOVERS") {
                    assertEquals(CardReasonKind.MOVERS, kind, "card MOVERS ($key): $why")
                    val text = c.str(if (key == "nl") "cardNl" else "cardEn")
                    if (text != null) assertEquals(text, card?.rich?.plain(), "card text ($key): $why")
                    assertNotNull(card?.target, "the card's line is a link ($key): $why")
                }
                if (wanted == "OWN") {
                    // S31.6: no hero line, and the state decides what the card says: the same sentence on both clients where the file gives one
                    assertNull(hero, "own card, no hero line ($key): $why")
                    assertEquals(model.because, card?.rich, "own card ($key): $why")
                    c.str(if (key == "nl") "cardNl" else "cardEn")?.let { text ->
                        assertEquals(text, card?.rich?.plain(), "card text ($key): $why")
                        assertEquals(c["cardLinked"]?.jsonPrimitive?.boolean ?: false, card?.target != null, "a link only on the movers ($key): $why")
                    }
                }
            }
        }
    }

    @Test
    fun `all 6 seven day cases add the clause only for a value in range that is worse`() {
        for (c in group("lastSevenDays")) {
            val why = c.str("why")
            val m = metricRow(RecoveryMetric.valueOf(c.str("metric") ?: "HRV"), "IN_ORDER").copy(
                range = FactorRange(status = RangeStatus.valueOf(c.str("range") ?: "IN_RANGE"), low = 50.0, high = 70.0),
                sign = SignVerdict.valueOf(c.str("sign") ?: "IN_LINE"),
            )
            for ((lang, key) in langs) {
                val expected = if (c["clause"] is JsonNull) null else c.str(key)
                assertEquals(expected, TodayLine.lastSevenDaysClause(m, lang), "clause ($key): $why")
            }
        }
    }

    // ---- the places the rules stand on (not in the case file) ----

    @Test
    fun `the first sync headline and a noGarmin model carry no hero line`() {
        val c = group("heroReason").first { it.str("why") == "easy day, two reasons" }
        val s = heroStatus(c)
        assertNotNull(StatusText.today(s, Lang.NL).verdict.heroReason)
        assertNull(StatusText.today(s, Lang.NL, noGarmin = true).verdict.heroReason)
    }

    @Test
    fun `when the fold takes the line out of the hero the card draws it`() {
        val moverCase = group("heroReason").first { it.str("why") == "easy day, two reasons" }
        val v1 = StatusText.today(heroStatus(moverCase), Lang.NL).verdict
        assertNull(TodayLine.cardReason(v1, heroKept = true), "the hero keeps it: no second place")
        // movers: the card says "Vooral door ..." (S9a), the same two causes, one link
        assertEquals("Vooral door lagere HRV en hogere rusthartslag.", TodayLine.cardReason(v1, heroKept = false)?.rich?.plain())
        assertEquals("herstel:hrv", TodayLine.cardReason(v1, heroKept = false)?.target)
        // a line without movers: the card draws the hero line itself, with its own words
        val values = group("heroReason").first { it.str("why") == "good day, all in order" }
        val v2 = StatusText.today(heroStatus(values), Lang.NL).verdict
        assertNull(v2.because)
        assertEquals("HRV en rusthartslag zijn in orde", TodayLine.cardReason(v2, heroKept = false)?.rich?.plain())
        assertEquals("herstel", TodayLine.cardReason(v2, heroKept = false)?.target)
        // no hero line at all: the card keeps its own, whatever the fold does
        val own = group("heroReason").first { it.str("why") == "the headline `Je sliep kort.` is the whole cause" }
        val v3 = StatusText.today(heroStatus(own), Lang.NL).verdict
        assertEquals("Vooral door korte slaap.", TodayLine.cardReason(v3, heroKept = true)?.rich?.plain())
        assertEquals("Vooral door korte slaap.", TodayLine.cardReason(v3, heroKept = false)?.rich?.plain())
    }

    @Test
    fun `a sign on BETTER_NOT carries the severity of that spot and none for a part that is not a spot`() {
        val avoid = listOf(FitAvoid("basketball", Intensity.HARD, AvoidBecause.PATTERN, "lower-back", BodyKind.STIFF))
        val s = status(CallLevel.GO, avoid = avoid)
        val w = item(PlannedKind.BASKETBALL, "HARD", "PLANNED")
        assertEquals(PlanSign.BetterNot("lower-back", null), TodayLine.planSign(s, w))
        val spot = base.recovery.spots.firstOrNull() ?: dev.opencoach.mobile.api.Spot(
            "lower-back", BodyKind.STIFF, dev.opencoach.mobile.api.BodySeverity.MODERATE, since = "2026-12-10", day = 6,
        )
        val withSpot = s.copy(recovery = s.recovery.copy(spots = listOf(spot.copy(part = "lower-back", severity = dev.opencoach.mobile.api.BodySeverity.MODERATE))))
        assertEquals(PlanSign.BetterNot("lower-back", dev.opencoach.mobile.api.BodySeverity.MODERATE), TodayLine.planSign(withSpot, w))
    }
}

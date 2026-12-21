package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.AvoidBecause
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.CallReason
import dev.opencoach.mobile.api.CallReasonCode
import dev.opencoach.mobile.api.EffectMetric
import dev.opencoach.mobile.api.FitAvoid
import dev.opencoach.mobile.api.Intensity
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.api.Spot
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.WeekResponse
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * BL-206 part 1 (ADR 0014 S29 to S31): Vandaag with the sign under a session that clashes with the advice and the reason line in the hero.
 * Four states (careful day with a hard session, normal day with a hard session, a go day with a spot, two sessions), light and dark on the
 * iPhone, English once and the largest text once. Run: `./gradlew :mobile-ui:snapshots --tests '*VandaagReasonSnapshotTest*'`;
 * PNGs in ui/build/snapshots/vandaag-reason/<state>-<lang>/. A snapshot proves only that the state renders; the rules are in
 * TodayLineCasesTest and the page's places in VandaagReasonUiTest.
 */
class VandaagReasonSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val baseWeek = ApiJson.decodeFromString<WeekResponse>(File(fixtures, "plan-week-accepted.json").readText())
    private val work = baseWeek.acceptedToday.single()

    private fun session(id: Long, intensity: PlanIntensity, start: String): PlannedWorkout = work.copy(id = id, intensity = intensity, start = start, fixed = false, why = null)

    private fun week(vararg items: PlannedWorkout): String = ApiJson.encodeToString(WeekResponse.serializer(), baseWeek.copy(acceptedToday = items.toList()))

    private val twoMovers = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.HRV), CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.RESTING_HR))

    private fun goodSpot(): String {
        val good = ApiJson.decodeFromString<Status>(File(fixtures, "adr-t1-good-day.json").readText())
        val spot = Spot("lower-back", BodyKind.STIFF, BodySeverity.MODERATE, since = "2026-11-25", day = 6)
        return ApiJson.encodeToString(
            Status.serializer(),
            good.copy(
                verdict = good.verdict.copy(
                    call = good.verdict.call.copy(level = CallLevel.GO),
                    fits = good.verdict.fits.copy(avoid = listOf(FitAvoid("basketball", Intensity.HARD, AvoidBecause.PATTERN, "lower-back", BodyKind.STIFF))),
                ),
                recovery = good.recovery.copy(spots = listOf(spot)),
            ),
        )
    }

    private val light = Variant("iphone-light", 393, 852)
    private val dark = Variant("iphone-dark", 393, 852, dark = true)
    private val large = Variant("iphone-light-ax5", 393, 2600, ax5 = true)

    /** state -> (status JSON, week JSON) */
    private val states: Map<String, Pair<String, String>> = mapOf(
        "careful-heavy" to (BehindNormal.json(CallLevel.EASY, because = twoMovers) to week(session(81, PlanIntensity.HARD, "19:30"))),
        "normal-heavy" to (BehindNormal.json(CallLevel.NORMAL, because = twoMovers) to week(session(81, PlanIntensity.HARD, "19:30"))),
        "good-spot" to (goodSpot() to week(session(81, PlanIntensity.HARD, "19:30"))),
        "two-sessions" to (BehindNormal.json(CallLevel.EASY, because = twoMovers) to week(session(81, PlanIntensity.HARD, "08:00"), session(85, PlanIntensity.NORMAL, "19:30"))),
    )

    private fun shoot(state: String, lang: String, variants: List<Variant>): List<File> {
        val (status, week) = states.getValue(state)
        return Snapshots.render("vandaag-reason/$state-$lang", "today", variants, lang = lang, routes = mapOf("/api/status" to status, "/api/week" to week))
    }

    @Test
    fun `the four states render light and dark in Dutch`() {
        val files = states.keys.flatMap { shoot(it, "nl", listOf(light, dark)) }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test
    fun `the four states render in English`() {
        val files = states.keys.flatMap { shoot(it, "en", listOf(light)) }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    // The content area under the bar on the two devices the fold is measured on (TodayFoldTest): iPhone 17 402 x 874 minus the 116 pt bar,
    // iPhone SE 375 x 667 minus 74. A careful day with two movers is the longest headline, with sign and reason under it.
    @Test
    fun `a careful day with sign and reason renders at the real screen height of iPhone 17 and SE`() {
        val real = listOf(Variant("iphone17-real-light", 402, 758), Variant("iphone-se-real-light", 375, 593))
        val files = listOf("nl", "en").flatMap { shoot("careful-heavy", it, real) }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    // v5 §13.4: with a meal still to eat beside the session the readout charts give way; advice and reason stay (TodayFoldTest measures it).
    @Test
    fun `a careful day with a session and an open meal renders at the real screen height of iPhone 17`() {
        val (status, week) = states.getValue("careful-heavy")
        val food = File(fixtures, "food-day.json").readText().let { day ->
            val o = ApiJson.parseToJsonElement(day) as JsonObject
            val meals = (o.getValue("plannedMeals") as JsonArray).map { m ->
                val meal = m as JsonObject
                if (meal["slot"] == JsonPrimitive("LUNCH")) JsonObject(meal + ("logged" to JsonPrimitive(false))) else meal
            }
            JsonObject(o + ("plannedMeals" to JsonArray(meals))).toString()
        }
        val file = Snapshots.render(
            "vandaag-reason/careful-heavy-meal-nl", "today", listOf(Variant("iphone17-real-light", 402, 758)),
            routes = mapOf("/api/status" to status, "/api/week" to week, "/api/food" to food),
        ).single()
        assertTrue(file.length() > 5_000, "the snapshot has content: ${file.length()}")
    }

    @Test
    fun `the four states render at the largest text size`() {
        val files = states.keys.flatMap { shoot(it, "nl", listOf(large)) }
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }
}

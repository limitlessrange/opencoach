package dev.opencoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0033 O3 (design D92): the no-Garmin screens of the app, from the ADR's contract fixtures (`adr33-*.json`, copied verbatim). Each state at the
 * default size and at AX5, light and dark. Run with `./gradlew :mobile-ui:snapshots --tests '*NoGarminSnapshot*'`; PNGs in
 * ui/build/snapshots/nogarmin/<state>/.
 */
class NoGarminSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val all = listOf(
        Variant("iphone-light", 393, 1300), Variant("iphone-dark", 393, 1300, dark = true),
        Variant("ax5-light", 393, 3200, ax5 = true), Variant("ax5-dark", 393, 3200, dark = true, ax5 = true),
    )
    private val one = all.take(1)
    private val today = "2026-12-05"
    private val none get() = mapOf("/api/functions" to fx("adr33-functions-none"))

    private fun shoot(
        name: String, tab: String, detail: String? = null, status: String = "adr33-status-checkin-none", routes: Map<String, String> = none, vs: List<Variant> = all,
        lang: String = "nl", ready: ((dev.opencoach.mobile.ui.AppHost) -> Boolean)? = null, prepare: ((dev.opencoach.mobile.ui.AppHost) -> Unit)? = null,
    ) {
        val files = Snapshots.render("nogarmin/$name", tab, vs, detail = detail, status = status, routes = routes, lang = lang, today = today, ready = ready, prepare = prepare)
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    /** A1: the key state of a PENDING person who has not saved a key yet (the shape of `GET /api/garmin/connection`). */
    private val noKey = """{"state":"NOT_CONNECTED","source":null,"managedByEnvironment":false,"keySetAt":null,"expiresOn":null,"daysUntilExpiry":null,"rejectedAt":null,"rejectedReason":null}"""

    /** E42: the NONE person's weigh-ins, all entered by hand (the contract fixture's one Garmin point read as manual: no Garmin history). */
    private val manualWeights get() = fx("adr33-weight-manual-points").replace("\"source\" : \"GARMIN\"", "\"source\" : \"MANUAL\"")

    /** E42: a NONE person's target history: every day estimated from body data (source BODY, the contract's 2138 kcal), no Garmin day. */
    private val bodyHistory: String by lazy {
        val days = (22..34).map { i ->
            val date = if (i <= 30) "2026-11-$i" else "2026-12-0${i - 30}"
            """{"date":"$date","intakeKcal":${1900 + (i % 4) * 90},"complete":true,"weightAvg7Kg":${81.0 + (34 - i) * 0.05},"expenditureKcal":2138,"source":"BODY","targetKcal":2140}"""
        }
        """{"days":[${days.joinToString(",")}]}"""
    }

    /**
     * E49 (o3-fixes-2 C7): the `no-garmin-food` world has its own coach profile, the realistic new-user state: no direction chosen
     * (`weightDirection` null, computed as HOLD) and pace 0, not the LOSE profile of the plan fixtures.
     */
    private val newUserProfile: String by lazy {
        val plan = fx("plan-profile")
        val chosen = "\"weightPaceKgPerWeek\": 0.5, \"weightDirection\": \"LOSE\""
        check(chosen in plan) { "plan-profile changed: update newUserProfile" }
        plan.replace(chosen, "\"weightPaceKgPerWeek\": 0.0, \"weightDirection\": null")
    }

    /** E44, E47: a no-Garmin target history with [source] expenditure ([e] per day) against a 2140 kcal target. */
    private fun history(source: String, e: (Int) -> Int): String {
        val days = (22..34).map { i ->
            val date = if (i <= 30) "2026-11-$i" else "2026-12-0${i - 30}"
            """{"date":"$date","intakeKcal":${1900 + (i % 4) * 90},"complete":true,"weightAvg7Kg":${81.0 + (34 - i) * 0.05},"expenditureKcal":${e(i)},"source":"$source","targetKcal":2140}"""
        }
        return """{"days":[${days.joinToString(",")}]}"""
    }

    /** The food world of a NONE person: the body target, its history and the new-user profile (C7). */
    private val foodWorld get() = none + ("/api/food" to fx("adr33-food-body-target")) + ("/api/food/target/history" to bodyHistory) + ("/api/coach/profile" to newUserProfile)

    /** B7: the NONE status with this week's manual sessions (the ADR's Verloop week fixture in place of the last week). */
    private val manualWeekStatus: String by lazy {
        val base = kotlinx.serialization.json.Json.parseToJsonElement(fx("adr33-status-checkin-none")) as kotlinx.serialization.json.JsonObject
        val weeks = base.getValue("weeks") as kotlinx.serialization.json.JsonArray
        val week = kotlinx.serialization.json.Json.parseToJsonElement(fx("adr33-verloop-week-manual-run"))
        kotlinx.serialization.json.JsonObject(base + ("weeks" to kotlinx.serialization.json.JsonArray(weeks.dropLast(1) + week))).toString()
    }

    @Test
    fun `Vandaag without a Garmin in each state of the call`() {
        shoot("today-ask", "today")
        shoot("today-ok", "today", status = "adr33-status-checkin-energy3", vs = one)
        // o3-fixes-2 C1 (E43): the answered check-in on a CHECKIN call is the one door "Check-in aanpassen".
        shoot("today-good", "today", status = "adr33-status-checkin-energy4")
        // A6: because line, then nog.honest, then the rest note.
        shoot("today-pain-bad", "today", status = "adr33-status-checkin-pain-bad")
        shoot("today-low", "today", status = "adr33-status-checkin-energy1", vs = one)
        // A1/A12: a real PENDING (no key saved yet): the key banner above the verdict, the check-in under it.
        shoot("today-pending", "today", routes = mapOf("/api/functions" to fx("adr33-functions-pending"), "/api/garmin/connection" to noKey))
        shoot("today-ask-en", "today", vs = one, lang = "en")
    }

    @Test
    fun `Verloop without a Garmin`() {
        shoot("verloop-none", "days", routes = none + ("/api/status" to manualWeekStatus))
        shoot("verloop-none-en", "days", routes = none + ("/api/status" to manualWeekStatus), vs = one, lang = "en")
    }

    @Test
    fun `Gewicht with the entry form and the own list`() {
        // E42: a NONE person's target and chart history are estimated from body data; E44: the BODY key; C7: the new-user profile.
        val routes = foodWorld + ("/api/weight" to manualWeights)
        shoot("weight", "weight", routes = routes)
        shoot("weight-en", "weight", routes = routes, vs = one, lang = "en")
        // E30, o3-fixes-2 A7: a 409 on the form; the re-read answers CONNECTED (Garmin weight, no entry), so the form is gone and
        // `nog.weight.fromGarmin` shows under the connected line. One flipping server per rendering.
        val put = "PUT /api/weight/manual/$today"
        all.forEach { v ->
            shoot(
                "weight-409", "weight", vs = listOf(v),
                routes = FlipRoutes(
                    before = routes + (put to "409 {\"code\":\"GARMIN_CONNECTED\"}"),
                    after = routes + ("/api/functions" to fx("adr33-functions-connected-evidence")) + ("/api/weight" to manualWeights.replace("\"canEnter\" : true", "\"canEnter\" : false")),
                    trigger = put,
                ),
                prepare = { h -> h.stores.manual.weightEntry().apply { setKg("81,4"); save() } },
                ready = { h -> (h.stores.plan.weight.state.value as? dev.opencoach.mobile.state.LoadState.Data)?.value?.canEnter == false },
            )
        }
    }

    @Test
    fun `Trainingen with the Zelf ingevoerd group`() {
        val routes = none + ("/api/workouts/manual" to fx("adr33-manual-workouts-list"))
        shoot("workouts", "workouts", routes = routes)
        shoot("workouts-empty", "workouts", routes = none + ("/api/workouts/manual" to "{\"workouts\":[]}"), vs = one)
        // B13: PENDING has the manual lede and no Garmin empty line.
        shoot(
            "workouts-pending", "workouts",
            routes = mapOf("/api/functions" to fx("adr33-functions-pending"), "/api/workouts" to "{\"workouts\":[],\"nextBefore\":null,\"types\":[]}", "/api/workouts/manual" to "{\"workouts\":[]}"), vs = one,
        )
        // B11/D92: a workout opened after it was deleted: the gone line over the list.
        shoot("workouts-gone", "workouts", routes = routes, vs = one, prepare = { h -> h.stores.manual.workoutGone() })
        // B8 (E41): 25 manual workouts show 20 and "Toon alle 25".
        val many = (1..25).joinToString(",") { i ->
            val day = (5 - (i % 5)).toString().padStart(2, '0')
            """{"id":$i,"date":"2026-12-$day","kind":"RUN","title":null,"minutes":${20 + i},"intensity":"NORMAL","distanceKm":null,"planItem":null,"createdAt":"2026-12-05T09:14:03Z"}"""
        }
        shoot("workouts-many", "workouts", routes = none + ("/api/workouts/manual" to "{\"workouts\":[$many]}"), vs = listOf(Variant("iphone-light", 393, 2600)))
    }

    @Test
    fun `The workout sheet new and edit`() {
        val routes = none + ("/api/workouts/manual" to fx("adr33-manual-workouts-list"))
        // #320: "Anders" as wide as the others, also on a narrow phone and at the largest ordinary text size
        shoot(
            "sheet-new", "manual-workout", detail = "new", routes = routes,
            vs = all + listOf(
                Variant("320-light", 320, 1300), Variant("360-light", 360, 1300), Variant("360-xxxl", 360, 1500, xxxl = true), Variant("393-xxxl", 393, 1500, xxxl = true),
            ),
        )
        // The edit opens on the stored values once the list is read (captured after it answered).
        shoot("sheet-edit", "manual-workout", detail = "3", routes = routes, ready = { h -> h.stores.manual.workouts.state.value is dev.opencoach.mobile.state.LoadState.Data })
    }

    @Test
    fun `The workout sheet opened from Gedaan`() {
        shoot(
            "sheet-plan", "manual-workout", detail = "plan", routes = none,
            prepare = { h ->
                h.stores.manual.beginFromPlan(
                    dev.opencoach.mobile.state.ManualStore.PlanEntry(
                        7L,
                        dev.opencoach.mobile.state.ManualWorkoutDraft(
                            kind = dev.opencoach.mobile.api.PlannedKind.RUN, date = today, minutes = "45",
                            intensity = dev.opencoach.mobile.api.PlanIntensity.EASY, title = "Duurloop",
                        ),
                        "Duurloop", {},
                    ),
                )
            },
        )
    }

    @Test
    fun `Dagdoel with a body target and with its doors`() {
        // E44 (o3-fixes-3): the contract's 2138 against the target 2140 is within 5 kcal on every day: neither line nor key entry.
        // C7: the new-user profile (no direction).
        shoot("target-body", "today", detail = "food-target", routes = foodWorld)
        // E44: a BODY line that is not flat keeps its own key "wat je verbrandt (geschat)" and end label "geschat …".
        shoot("target-body-line", "today", detail = "food-target", routes = foodWorld + ("/api/food/target/history" to history("BODY") { 2300 }))
        // C5 (E47): a learned ADAPTIVE line is drawn without a Garmin, with its existing words.
        shoot("target-adaptive", "today", detail = "food-target", routes = foodWorld + ("/api/food/target/history" to history("ADAPTIVE") { i -> 2480 + (i % 3) * 20 }))
        shoot("target-needs-body", "today", detail = "food-target", routes = none + ("/api/food" to fx("adr33-food-target-needs-body")))
        shoot("target-needs-weight", "today", detail = "food-target", routes = none + ("/api/food" to fx("adr33-food-target-needs-weight")), vs = one)
    }

    @Test
    fun `The startdoel form new and with a row`() {
        val noRow = none + ("/api/food/body" to "{\"body\":null}") + ("/api/weight" to "{\"points\":[],\"canEnter\":true}")
        shoot("body-new", "food-body", routes = noRow)
        shoot("body-edit", "food-body", routes = none + ("/api/food/body" to fx("adr33-food-body")) + ("/api/weight" to fx("adr33-weight-manual-points")), vs = one)
    }
}

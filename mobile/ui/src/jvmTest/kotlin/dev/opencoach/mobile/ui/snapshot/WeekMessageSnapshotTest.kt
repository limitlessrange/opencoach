package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.settings.FunctionsTags
import dev.opencoach.mobile.ui.screens.today.TodayTags
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0051 step 2, looks (c) and (g): the week message on Vandaag and the pause row in Functies, from the ADR's contract fixtures
 * (`adr51-week-message-*.json`, `adr51-functions-planning-paused.json`). The clock is pinned: Sunday 2027-01-10, 18:30 (Monday 2027-01-11 where it says so).
 * A snapshot proves only that the state renders; what each state says and does is `WeekMessageUiTest` and `PausedRowUiTest`.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*WeekMessageSnapshotTest'`; PNGs in ui/build/snapshots/week-message/<state>/.
 */
class WeekMessageSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()
    private fun msg(name: String) = fx("adr51-week-message-$name")

    private val next = "/api/week?week=2027-W02"
    private val sunday = "2027-01-10"
    private val monday = "2027-01-11"
    private val evening = 18 * 60 + 30

    private val se = Variant("se-375", 375, 2200)
    private val phone = Variant("iphone-393", 393, 2200)
    private val dark = Variant("iphone-dark-393", 393, 2200, dark = true)
    private val ax3 = Variant("ax3", 393, 4600, ax3 = true)
    private val ax5 = Variant("ax5-375", 375, 7000, ax5 = true)
    private val ipad = Variant("ipad-landscape", 1180, 1500)

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 8_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    private fun shoot(
        name: String, vs: List<Variant>, routes: Map<String, String>, status: String = "adr-t4-morning-healing", today: String = sunday, minute: Int = evening,
        lang: String = "nl", inspect: ((SnapshotScene, MutableMap<String, String>) -> Unit)? = null, tag: String = TodayTags.MESSAGE,
    ) {
        val served = (routes + ("/api/status" to statusOn(status, today))).toMutableMap()
        check(
            Snapshots.render(
                "week-message/$name", "today", vs, status = status, auth = AuthState.Ready, today = today, minute = minute, onScreenTag = tag,
                routes = served, lang = lang, inspect = inspect?.let { look -> { scene -> look(scene, served) } },
            ),
        )
    }

    /** The status fixture (Sunday 2026-11-22) with every date moved to [today], so the top line names the pinned day. */
    private fun statusOn(name: String, today: String): String {
        val days = ChronoUnit.DAYS.between(LocalDate.parse("2026-11-22"), LocalDate.parse(today))
        return Regex("20\\d\\d-\\d\\d-\\d\\d").replace(fx(name)) { LocalDate.parse(it.value).plusDays(days).toString() }
    }

    // ---- a person's tap, as VoiceOver or a finger gives it ----

    private fun find(scene: SnapshotScene, tag: String): SemanticsNode? {
        fun walk(n: SemanticsNode): SemanticsNode? = if (n.config.getOrNull(SemanticsProperties.TestTag) == tag) n else n.children.firstNotNullOfOrNull(::walk)
        return scene.semanticsOwners.firstNotNullOfOrNull { walk(it.unmergedRootSemanticsNode) }
    }

    private fun frames(scene: SnapshotScene, n: Int) { val start = System.nanoTime(); repeat(n) { scene.render(System.nanoTime() - start); Thread.sleep(50) } }

    private fun waitFor(scene: SnapshotScene, tag: String): SemanticsNode {
        val start = System.nanoTime()
        while (find(scene, tag) == null && (System.nanoTime() - start) / 1_000_000 < 10_000) { scene.render(System.nanoTime() - start); Thread.sleep(50) }
        return checkNotNull(find(scene, tag)) { "$tag never came" }
    }

    private fun clickOf(n: SemanticsNode): (() -> Boolean)? = n.config.getOrNull(SemanticsActions.OnClick)?.action ?: n.children.firstNotNullOfOrNull(::clickOf)

    /** Waits for the card, lets its 400 ms rest pass (a tap in it is no tap), then taps [tag]. */
    private fun tapOn(scene: SnapshotScene, tag: String) {
        waitFor(scene, tag)
        frames(scene, 16)
        checkNotNull(clickOf(waitFor(scene, tag))) { "$tag has no click" }.invoke()
        frames(scene, 6)
    }

    /** [then]: what the server serves for next week from the tap on (the weeks are read again after it); the next picture starts with the first answer again. */
    private fun afterTap(tag: String, shows: String, then: String? = null): (SnapshotScene, MutableMap<String, String>) -> Unit = { scene, served ->
        val first = served.getValue(next)
        waitFor(scene, tag)
        if (then != null) served[next] = then
        try {
            tapOn(scene, tag); waitFor(scene, shows); frames(scene, 30)
        } finally {
            served[next] = first
        }
    }

    // ---- (c) the proposal ----

    @Test
    fun `the proposal`() = shoot("proposal", listOf(se, phone, dark, ax3, ipad), mapOf(next to msg("open")))

    @Test
    fun `the proposal at the largest text`() = shoot("proposal-ax5", listOf(ax5), mapOf(next to msg("open")))

    /** The proposal with Thursday's session on Wednesday: "Wed" is the widest day word of the English column. */
    private fun onWednesday(): String {
        val week = ApiJson.decodeFromString(WeekResponse.serializer(), msg("open"))
        val moved = week.days.first { it.date == "2027-01-14" }.workouts
        return ApiJson.encodeToString(
            WeekResponse.serializer(),
            week.copy(days = week.days.map { d -> when (d.date) { "2027-01-13" -> d.copy(workouts = moved); "2027-01-14" -> d.copy(workouts = emptyList()); else -> d } }),
        )
    }

    @Test
    fun `the proposal in English`() = shoot("proposal-en", listOf(se), mapOf(next to onWednesday()), lang = "en")

    @Test
    fun `the proposal while the verdict still says Nu ophalen`() = shoot("proposal-quiet", listOf(phone), mapOf(next to msg("open")), status = "adr-t2-night-pending")

    @Test
    fun `the proposal with its meals`() = shoot("proposal-meals", listOf(phone), mapOf(next to msg("meals")))

    @Test
    fun `the proposal of the rules with a sore spot and no coach`() = shoot("proposal-rules", listOf(phone), mapOf(next to msg("open-rules")))

    @Test
    fun `taken`() = shoot("taken", listOf(phone, ax5), mapOf(next to msg("taken")))

    /** H32 (#348): the week that ends today has no plan; Gepland says "Geen training" under "Je plan staat.". */
    @Test
    fun `taken without a plan for the week that ends`() {
        val none = ApiJson.decodeFromString(WeekResponse.serializer(), msg("none"))
        val ending = none.copy(week = "2027-W01", from = "2027-01-04", to = sunday, view = WeekView.NONE, draft = null, days = emptyList())
        shoot("taken-no-plan", listOf(phone, ax5, ipad), mapOf(next to msg("taken"), "/api/week" to ApiJson.encodeToString(WeekResponse.serializer(), ending)))
    }

    @Test
    fun `not this week`() = shoot("skipped", listOf(phone), mapOf(next to msg("skipped")))

    @Test
    fun `an empty week`() = shoot("empty", listOf(phone), mapOf(next to msg("empty")))

    @Test
    fun `only fixed sessions`() = shoot("fixed", listOf(phone), mapOf(next to msg("fixed")))

    @Test
    fun `a pause`() = shoot("pause", listOf(phone), mapOf(next to msg("pause")))

    /** The only line without a link under it: the card's own 16 pt under the words. */
    @Test
    fun `the line after Weer sturen`() {
        val routes = mutableMapOf(
            next to msg("pause"), "/api/functions" to fx("adr51-functions-planning-paused"), "PUT /api/functions/planning" to fx("adr51-functions-planning-yes"),
        )
        shoot("resumed", listOf(phone), routes, inspect = afterTap(TodayTags.MESSAGE_LINK, TodayTags.MESSAGE_LINE, then = msg("none")))
    }

    @Test
    fun `not this week and its undo is over`() {
        val routes = mutableMapOf(next to msg("skipped"), "POST /api/week/plans/412/reopen" to "409 " + msg("undo-over"))
        shoot("skipped-undo-over", listOf(phone), routes, inspect = afterTap(TodayTags.MESSAGE_UNDO, TodayTags.MESSAGE_NOTE))
    }

    /** Monday 2027-01-11: this week (2027-W02) has the open proposal, next week (2027-W03) has none; the check-in is still open. */
    @Test
    fun `Monday with an open check-in`() = shoot(
        "monday-checkin", listOf(phone, ipad), mapOf("/api/week" to msg("monday"), "/api/week?week=2027-W03" to msg("none")), today = monday, minute = 9 * 60,
    )

    @Test
    fun `Monday with an open check-in at the largest text`() = shoot(
        "monday-checkin-ax5", listOf(ax5), mapOf("/api/week" to msg("monday"), "/api/week?week=2027-W03" to msg("none")), today = monday, minute = 9 * 60,
    )

    @Test
    fun `the undo is over`() {
        val routes = mutableMapOf(next to msg("taken"), "POST /api/week/plans/412/reopen" to "409 " + msg("undo-over"))
        shoot("undo-over", listOf(phone, ax5), routes, inspect = afterTap(TodayTags.MESSAGE_UNDO, TodayTags.MESSAGE_NOTE))
    }

    @Test
    fun `stopped with Zet terug and no refused undo beside it`() {
        val routes = mutableMapOf(
            next to msg("skipped"), "/api/functions" to fx("adr51-functions-planning-yes"), "PUT /api/functions/planning" to fx("adr51-functions-planning-never"),
        )
        shoot("stopped", listOf(phone, ax5), routes, inspect = afterTap(TodayTags.MESSAGE_STOP, TodayTags.MESSAGE_LINE, then = msg("none")))
    }

    @Test
    fun `a failed take`() {
        val routes = mutableMapOf(next to msg("open"), "POST /api/week/plans/412/accept" to "NETWORK")
        shoot("failed-take", listOf(phone), routes, inspect = afterTap(TodayTags.MESSAGE_ACCEPT, TodayTags.MESSAGE_FAILED))
    }

    @Test
    fun `a failed Toch niet`() {
        val routes = mutableMapOf(next to msg("taken"), "POST /api/week/plans/412/reopen" to "NETWORK")
        shoot("failed-undo", listOf(phone), routes, inspect = afterTap(TodayTags.MESSAGE_UNDO, TodayTags.MESSAGE_FAILED))
    }

    // ---- step 1 leftover: the planning card's answer line at the largest text keeps the plain space in "rond 18:00" ----

    private fun answerLine(name: String, v: Variant, lang: String) {
        val routes = mutableMapOf("/api/functions" to fx("adr51-functions-planning-ask"), "PUT /api/functions/planning" to fx("adr51-functions-planning-yes"))
        check(
            Snapshots.render(
                "week-message/answer-line-$name", "today", listOf(v), status = "adr-t4-morning-healing", auth = AuthState.Ready, today = "2026-12-05", minute = 12 * 60,
                onScreenTag = TodayTags.PLANNING, routes = routes, lang = lang,
                inspect = { scene -> tapOn(scene, TodayTags.PLANNING_YES); routes["/api/functions"] = fx("adr51-functions-planning-yes"); waitFor(scene, TodayTags.PLANNING_LINE); frames(scene, 30) },
            ),
        )
    }

    @Test
    fun `the answer line at 320 and the largest text in Dutch`() = answerLine("nl-320-ax5", Variant("ax5-320", 320, 6500, ax5 = true), "nl")

    @Test
    fun `the answer line at 375 and the largest text in English`() = answerLine("en-375-ax5", Variant("ax5-375", 375, 6500, ax5 = true), "en")

    // ---- (g) the pause row ----

    private fun pause(name: String, vs: List<Variant>) = check(
        Snapshots.render(
            "week-message/pause-row-$name", "settings", vs, detail = "functions", auth = AuthState.Ready, today = "2027-01-12", onScreenTag = FunctionsTags.RESUME,
            routes = mapOf("/api/functions" to fx("adr51-functions-planning-paused")),
        ),
    )

    @Test
    fun `the pause row`() = pause("paused", listOf(Variant("iphone-393", 393, 1700), Variant("ax5", 393, 5600, ax5 = true)))
}

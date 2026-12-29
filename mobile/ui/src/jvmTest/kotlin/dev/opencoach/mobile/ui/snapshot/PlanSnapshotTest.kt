package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.BusyInterval
import dev.opencoach.mobile.api.CoachMessages
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.api.FallbackReason
import dev.opencoach.mobile.api.IntegrationsResponse
import dev.opencoach.mobile.api.MealieSync
import dev.opencoach.mobile.api.PlanInfo
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.PlanStatus
import dev.opencoach.mobile.api.WeekCoach
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.opencoach.mobile.ui.screens.plan.PINNED_BAR_TAG
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Snapshots of the week planner and coach (ADR 0021, docs/design/v4/week-coach.md section 14): Week in every state,
 * Vandaag with Gepland and a proposal, Presteren with the weight row, Settings > Coach and > Koppelingen, and the chat
 * (the states that need a tap are in [PlanChatSnapshotTest]). iPhone 393 and iPad 1180, light and dark. Synthetic
 * fixtures only: `plan-*.json` in :shared. Run with `./gradlew :mobile-ui:snapshots --tests '*PlanSnapshot*'`;
 * PNGs in ui/build/snapshots/plan-<state>/.
 */
class PlanSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val variants = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-long-light", 393, 2600),
        Variant("iphone-long-dark", 393, 2600, dark = true),
        Variant("ipad-light", 1180, 820),
        Variant("ipad-dark", 1180, 820, dark = true),
        Variant("ipad-long-light", 1180, 1500),
    )
    private val phone = listOf(Variant("iphone-long-light", 393, 1400), Variant("iphone-long-dark", 393, 1400, dark = true))

    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val accepted: WeekResponse = ApiJson.decodeFromString(WeekResponse.serializer(), read("plan-week-accepted"))
    private fun WeekResponse.json() = ApiJson.encodeToString(WeekResponse.serializer(), this)

    /** No plan: the days keep their busy blocks, the plan cells go. */
    private fun none(w: WeekResponse = accepted) =
        w.copy(view = WeekView.NONE, accepted = null, draft = null, proposals = emptyList(), acceptedToday = emptyList(), days = w.days.map { it.copy(workouts = emptyList(), meals = emptyList()) })

    private fun draft(status: PlanStatus, source: PlanSource = PlanSource.MODEL, reason: FallbackReason? = null, focus: String? = "Twee keer kracht, basketbal op dinsdag, vrijdag rustig.") =
        accepted.copy(
            view = WeekView.DRAFT,
            draft = PlanInfo(12, status, source, focus, "2026-11-29T17:00:02Z", MealieSync.NONE, reason),
            accepted = null, proposals = emptyList(), acceptedToday = emptyList(),
            days = when (status) {
                PlanStatus.DRAFT -> accepted.days.map { d -> d.copy(workouts = d.workouts.map { it.copy(status = dev.opencoach.mobile.api.ItemStatus.PLANNED, activityId = null) }) }
                else -> accepted.days.map { it.copy(workouts = emptyList(), meals = emptyList()) }
            },
        )

    private fun integrations(edit: IntegrationsResponse.() -> IntegrationsResponse = { this }) =
        ApiJson.encodeToString(IntegrationsResponse.serializer(), ApiJson.decodeFromString(IntegrationsResponse.serializer(), read("plan-integrations")).edit())

    private fun profile(edit: CoachProfile.() -> CoachProfile = { this }) =
        ApiJson.encodeToString(CoachProfile.serializer(), ApiJson.decodeFromString(CoachProfile.serializer(), read("plan-profile")).edit())

    private fun run(screen: String, tab: String, routes: Map<String, String> = emptyMap(), detail: String? = null, v: List<Variant> = variants, lang: String = "nl") {
        val files = Snapshots.render("plan-$screen", tab, v, detail = detail, routes = routes, lang = lang)
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    private fun week(w: WeekResponse, extra: Map<String, String> = emptyMap()) = mapOf("/api/week" to w.json()) + extra

    // ---- Week ----

    @Test fun `week accepted with a proposal`() = run("week-accepted", "week")
    @Test fun `week accepted in English`() = run("week-accepted-en", "week", v = phone, lang = "en")
    /** ADR 0023 section 9: the days of Tuesday and Wednesday carry a span that names a sport ("Yoga 19:00-20:00", OTHER reads "Sport"). */
    private fun withSport(): WeekResponse = accepted.copy(
        days = accepted.days.map { d ->
            when (d.date) {
                "2026-12-01" -> d.copy(busy = d.busy + BusyInterval("19:00", "20:00", PlannedKind.YOGA))
                "2026-12-02" -> d.copy(busy = d.busy + BusyInterval("18:30", "19:30", PlannedKind.OTHER))
                else -> d
            }
        },
    )

    @Test fun `week with busy spans that name a sport`() = run("week-sport", "week", week(withSport()), v = phone)
    @Test fun `week with busy spans that name a sport in English`() = run("week-sport-en", "week", week(withSport()), v = phone.take(1), lang = "en")

    @Test fun `week draft from the model with the decision bar`() = run("week-draft-model", "week", week(draft(PlanStatus.DRAFT)))

    /** Review R4 finding 5: the overlap check cuts every line under the bar, so the room at the end of the page is checked here. */
    @Test fun `week draft scrolled to the end keeps its last line above the decision bar`() {
        var checked = false
        Snapshots.render("plan-week-draft-end", "week", phone.take(1).map { it.copy(height = 852) }, routes = week(draft(PlanStatus.DRAFT)), toEnd = true, inspect = { scene ->
            var barTop = Float.MAX_VALUE
            var lastBottom = 0f
            fun walk(n: SemanticsNode, inScroll: Boolean) {
                if (n.config.getOrNull(SemanticsProperties.TestTag) == PINNED_BAR_TAG) { barTop = n.boundsInRoot.top; return }
                if (inScroll && n.config.getOrNull(SemanticsProperties.Text) != null && n.size.height > 0) lastBottom = maxOf(lastBottom, n.positionInRoot.y + n.size.height)
                val scrolls = inScroll || n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null
                n.children.forEach { walk(it, scrolls) }
            }
            scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode, false) }
            assertTrue(barTop < Float.MAX_VALUE, "the decision bar is on the page")
            assertTrue(lastBottom > 0f && lastBottom <= barTop, "the last line ends at $lastBottom, the bar starts at $barTop")
            checked = true
        })
        assertTrue(checked)
    }
    @Test fun `week draft from the rules because the coach is off`() =
        run("week-draft-fallback-off", "week", week(draft(PlanStatus.DRAFT, PlanSource.FALLBACK, FallbackReason.OFF, focus = "Tekst van de server die niet getoond wordt")))
    @Test fun `week draft from the rules because no model is set up`() =
        run("week-draft-fallback-notconfigured", "week", week(draft(PlanStatus.DRAFT, PlanSource.FALLBACK, FallbackReason.NOT_CONFIGURED)), v = phone)
    @Test fun `week draft from the rules because the coach gave no usable answer`() =
        run("week-draft-fallback-failed", "week", week(draft(PlanStatus.DRAFT, PlanSource.FALLBACK, FallbackReason.FAILED)), v = phone)
    @Test fun `week draft next to an accepted plan is a new proposal`() =
        run("week-draft-new", "week", week(draft(PlanStatus.DRAFT).copy(accepted = accepted.accepted)), v = phone)
    @Test fun `week generating`() = run("week-generating", "week", week(draft(PlanStatus.GENERATING, focus = null)))
    @Test fun `week generating without the coach`() =
        run("week-generating-rules", "week", week(draft(PlanStatus.GENERATING, focus = null).copy(coach = WeekCoach(available = true, enabled = false))), v = phone)
    @Test fun `week failed`() = run("week-failed", "week", week(draft(PlanStatus.FAILED, focus = null)))
    @Test fun `week without a plan and with a calendar`() = run("week-none", "week", week(none()))
    @Test fun `week without a plan and without a calendar`() = run(
        "week-none-nocalendar", "week",
        week(none().let { w -> w.copy(days = w.days.map { it.copy(busy = emptyList(), allDayBusy = false) }) }, mapOf("/api/integrations" to integrations { copy(calendar = calendar.copy(feeds = emptyList()), mealie = mealie.copy(configured = false)) })),
    )
    @Test fun `week without a plan and with the coach off`() =
        run("week-none-rules", "week", week(none().copy(coach = WeekCoach(available = true, enabled = false))), v = phone)
    @Test fun `week with next week ready as a draft`() = run(
        "week-next-ready", "week",
        week(accepted, mapOf("/api/week?week=2026-W50" to draft(PlanStatus.DRAFT).copy(week = "2026-W50", from = "2026-12-07", to = "2026-12-13").json())),
        v = phone,
    )
    @Test fun `week with its meals not in Mealie`() = run("week-mealie-failed", "week", week(accepted.copy(accepted = accepted.accepted?.copy(mealieSync = MealieSync.FAILED))), v = phone)
    @Test fun `week with its meals going to Mealie`() = run("week-mealie-pending", "week", week(accepted.copy(accepted = accepted.accepted?.copy(mealieSync = MealieSync.PENDING))), v = phone)
    @Test fun `week with a fallback proposal`() = run(
        "week-proposal-fallback", "week",
        week(accepted.copy(proposals = accepted.proposals.map { it.copy(source = PlanSource.FALLBACK, why = "Tekst van de server die niet getoond wordt") })),
        v = phone,
    )
    @Test fun `week that could not be loaded`() = run("week-error", "week", mapOf("/api/week" to """{"code":"X"}"""), v = phone)

    // ---- Vandaag and Presteren ----

    @Test fun `Vandaag with Gepland and a proposal`() = run("today-planned", "today")
    @Test fun `Vandaag with a draft door and no workout planned`() = run(
        "today-draft-door", "today",
        week(accepted.copy(acceptedToday = emptyList(), proposals = emptyList()), mapOf("/api/week?week=2026-W50" to draft(PlanStatus.DRAFT).copy(week = "2026-W50", from = "2026-12-07", to = "2026-12-13").json())),
        v = phone,
    )
    @Test fun `Presteren with the weight row`() = run("presteren-weight", "today", detail = "presteren")
    @Test fun `Presteren without weigh-ins`() = run(
        "presteren-weight-none", "today", mapOf("/api/weight" to """{"latestKg":null,"latestDate":null,"avg7Kg":null,"changePerWeekKg":null,"goalKg":null,"goalSource":null,"points":[]}"""), detail = "presteren", v = phone,
    )

    // ---- Settings ----

    @Test fun `the settings sheet has the Week en coach group`() = run("settings-group", "settings")
    @Test fun `settings Coach read mode`() = run("settings-coach", "settings", detail = "coach")
    @Test fun `settings Coach edit form`() = run("settings-coach-edit", "settings", detail = "coach-edit")
    @Test fun `settings Coach fixed session form`() = run("settings-coach-fixed", "settings", detail = "coach-fixed", v = phone)
    @Test fun `the opt-in sheet`() = run("optin", "settings", detail = "coach-optin")
    @Test fun `settings Coach when no model is set up`() = run(
        "settings-coach-unavailable", "settings", mapOf("/api/integrations" to integrations { copy(coach = coach.copy(available = false, enabled = false)) }), detail = "coach", v = phone,
    )
    @Test fun `settings Coach when the coach is off`() = run(
        "settings-coach-off", "settings", mapOf("/api/functions" to read("adr33-functions-all-on-coach-off"), "/api/integrations" to integrations { copy(coach = coach.copy(enabled = false)) },"/api/coach/profile" to profile { copy(enabled = false, intakeDone = false) }), detail = "coach", v = phone,
    )
    @Test fun `settings Aan de slag shows the setup steps as status rows`() = run("settings-setup", "settings", detail = "setup", v = phone)
    @Test fun `settings Coach with the model managed by the server configuration`() = run(
        "settings-coach-env", "settings", mapOf("/api/coach/connection" to read("plan-connection").replace("\"managedBy\": \"UI\"", "\"managedBy\": \"ENV\"")), detail = "coach", v = phone,
    )
    // Koppelingen is split (step B): the feeds on Agenda's, Mealie on its own page (step-B review: each state on the page it names).
    @Test fun `settings Koppelingen with a failed feed`() = run("settings-links", "settings", detail = "calendars")
    @Test fun `settings Koppelingen all fine`() = run(
        "settings-links-ok", "settings", mapOf("/api/integrations" to integrations { copy(calendar = calendar.copy(feeds = calendar.feeds.take(1))) }), detail = "calendars", v = phone,
    )
    @Test fun `settings Koppelingen when the server has no secrets key`() = run(
        "settings-links-secrets", "settings", mapOf("/api/integrations" to integrations { copy(secretsReady = false, calendar = calendar.copy(feeds = emptyList()), mealie = mealie.copy(configured = false)) }), detail = "mealie", v = phone,
    )

    // ---- Chat (the states that are in the data) ----

    private val noMessages = ApiJson.encodeToString(CoachMessages.serializer(), CoachMessages())

    @Test fun `chat with a conversation and an open proposal`() = run("chat-conversation", "coach")
    @Test fun `chat empty before the intake`() = run(
        "chat-empty-intake", "coach", mapOf("/api/coach/messages" to noMessages, "/api/coach/profile" to profile { copy(intakeDone = false) }),
    )
    @Test fun `chat empty after the intake`() = run("chat-empty", "coach", mapOf("/api/coach/messages" to noMessages), v = phone)
    /** Weekplan and Eten off (ADR 0033 section 12.5, #188). */
    @Test fun `chat empty before the intake with parts off`() = run(
        "chat-empty-intake-off", "coach",
        mapOf("/api/functions" to read("adr33-functions-off"), "/api/coach/messages" to noMessages, "/api/coach/profile" to profile { copy(intakeDone = false) }), v = phone,
    )
    @Test fun `chat with the coach off`() = run("chat-off", "coach", mapOf("/api/integrations" to integrations { copy(coach = coach.copy(enabled = false)) }))
    @Test fun `chat when no model is set up`() = run("chat-not-configured", "coach", mapOf("/api/integrations" to integrations { copy(coach = coach.copy(available = false, enabled = false)) }))

    private val narrowAx5 = listOf(Variant("320-ax5", 320, 6000, ax5 = true))

    /** #331: the page that switches the coach on, the empty chat and the chat that is off, at the largest text size on the narrowest phone. */
    @Test fun `opt-in, empty chat and off chat at the largest text size`() {
        run("optin", "settings", detail = "coach-optin", v = narrowAx5)
        run("chat-empty", "coach", mapOf("/api/coach/messages" to noMessages), v = narrowAx5)
        run("chat-empty-intake", "coach", mapOf("/api/coach/messages" to noMessages, "/api/coach/profile" to profile { copy(intakeDone = false) }), v = narrowAx5)
        run("chat-off", "coach", mapOf("/api/integrations" to integrations { copy(coach = coach.copy(enabled = false)) }), v = narrowAx5)
    }

    /** The functions fixture with [off] switched off. */
    private fun functionsWithout(vararg off: String): String = off.fold(read("adr33-functions-all-on")) { text, name ->
        val on = Regex("(\"$name\" : \\{\\s*\"on\" : )true")
        check(on.containsMatchIn(text)) { "adr33-functions-all-on has no `$name` that is on" }
        on.replace(text) { it.groupValues[1] + "false" }
    }

    /**
     * #315: the empty chat names only what is on: with Gewicht off, and with only training on. After the intake the sentence follows Weekplan and
     * Gewicht; before it (`-intake`) the intro follows Weekplan and Eten, so Gewicht off changes nothing there.
     */
    @Test fun `chat empty with Gewicht off and with only training on`() {
        val shown = phone.take(1) + narrowAx5
        fun empty(name: String, off: String, intakeDone: Boolean) = run(
            name, "coach",
            mapOf("/api/functions" to off, "/api/coach/messages" to noMessages, "/api/coach/profile" to profile { copy(intakeDone = intakeDone) }), v = shown,
        )
        val noWeight = functionsWithout("weight")
        val trainingOnly = functionsWithout("week", "food", "weight")
        empty("chat-empty-no-weight", noWeight, intakeDone = true)
        empty("chat-empty-training-only", trainingOnly, intakeDone = true)
        empty("chat-empty-intake-training-only", trainingOnly, intakeDone = false)
    }
}

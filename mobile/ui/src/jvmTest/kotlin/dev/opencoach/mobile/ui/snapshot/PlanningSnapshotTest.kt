package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.semantics.getOrNull
import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.screens.onboarding.OnboardingTags
import dev.opencoach.mobile.ui.screens.settings.FunctionsTags
import dev.opencoach.mobile.ui.screens.today.TodayTags
import java.io.File
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0051 step 1, looks (a), (b) and (g): the question in the setup, the card on Vandaag and the switch in Functies, from the ADR's contract
 * fixtures (`adr51-*.json`). A snapshot proves only that the state renders; what each state says and does is `PlanningCardUiTest` and
 * `PlanningFunctionsUiTest`. Run with `./gradlew :mobile-ui:snapshots --tests '*PlanningSnapshotTest'`; PNGs in ui/build/snapshots/planning/<state>/.
 */
class PlanningSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun fx(name: String): String = File(fixtures, "$name.json").readText()

    private val ask by lazy { fx("adr51-functions-planning-ask") }
    private val yes by lazy { fx("adr51-functions-planning-yes") }
    private val no by lazy { fx("adr51-functions-planning-no") }

    private val se = Variant("se-375", 375, 1500)
    private val phone = Variant("iphone-393", 393, 1500)
    private val ax5 = Variant("ax5", 393, 5200, ax5 = true)

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 8_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    /** Taps once the answer read today is in (the card and the setup send nothing before it), as the app does when a person taps. */
    private fun tap(on: Boolean, routes: MutableMap<String, String>, afterwards: String? = null): (AppHost) -> Unit = { h ->
        // every variant starts from the question again (an earlier variant may have turned the served answer into the saved one)
        routes["/api/functions"] = ask
        h.stores.functions.view.reload()
        thread(isDaemon = true) {
            val start = System.nanoTime()
            while (h.stores.functions.live.value == null && (System.nanoTime() - start) / 1_000_000 < 8_000) Thread.sleep(20)
            // The card has to be on screen first: a tap made before it is composed is not its tap (the card starts from the tap that stood there).
            Thread.sleep(800)
            h.stores.functions.savePlanning(on)
            if (afterwards != null) routes["/api/functions"] = afterwards
        }
    }

    // ---- (a) the setup, step Functies ----

    private fun setup(name: String, functions: String, vs: List<Variant>) = check(
        Snapshots.render(
            "planning/setup-$name", "today", vs, auth = AuthState.Ready, today = "2026-12-05", onScreenTag = OnboardingTags.PLANNING,
            routes = mapOf("/api/onboarding" to fx("adr33-onboarding-functions"), "/api/functions" to functions),
        ),
    )

    @Test
    fun `the setup asks the question`() = setup("open", ask, listOf(se, Variant("ax5", 393, 4800, ax5 = true)))

    @Test
    fun `the setup after a no`() = setup("no", no, listOf(se))

    /** Eten on (a state the server gives): the weight question stands under the planning question as a new group, with its own "Mag later.". */
    @Test
    fun `the setup with Eten on`() = setup("food-on", ask.replace("\"food\" : {\n    \"on\" : false", "\"food\" : {\n    \"on\" : true"), listOf(se))

    /** A failed save in the setup: "Niet opgeslagen." in ink and heavier than the help text, "Verder" where it stood. */
    @Test
    fun `the setup after a save that failed`() {
        val routes = mutableMapOf("/api/onboarding" to fx("adr33-onboarding-functions"), "/api/functions" to ask, "PUT /api/functions/planning" to "NETWORK")
        check(
            Snapshots.render(
                "planning/setup-failed", "today", listOf(se), auth = AuthState.Ready, today = "2026-12-05", onScreenTag = OnboardingTags.PLANNING_FAILED,
                routes = routes, prepare = tap(true, routes),
            ),
        )
    }

    // ---- (b) the card on Vandaag ----

    private fun card(
        name: String, vs: List<Variant>, routes: MutableMap<String, String>, prepare: ((AppHost) -> Unit)? = null, tag: String = TodayTags.PLANNING,
        status: String = "adr-t4-morning-healing", lang: String = "nl", inspect: ((SnapshotScene) -> Unit)? = null,
    ) = check(
        Snapshots.render(
            "planning/card-$name", "today", vs, status = status, auth = AuthState.Ready, today = "2026-12-05", onScreenTag = tag, routes = routes, prepare = prepare,
            lang = lang, inspect = inspect,
        ),
    )

    // ---- a person's tap: the button's own click action, as VoiceOver or a finger gives it (the card then knows which button was tapped) ----

    private fun find(scene: SnapshotScene, tag: String): androidx.compose.ui.semantics.SemanticsNode? {
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode): androidx.compose.ui.semantics.SemanticsNode? =
            if (n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) == tag) n else n.children.firstNotNullOfOrNull(::walk)
        return scene.semanticsOwners.firstNotNullOfOrNull { walk(it.unmergedRootSemanticsNode) }
    }

    private fun frames(scene: SnapshotScene, n: Int) { val start = System.nanoTime(); repeat(n) { scene.render(System.nanoTime() - start); Thread.sleep(50) } }

    private fun waitFor(scene: SnapshotScene, tag: String): androidx.compose.ui.semantics.SemanticsNode {
        val start = System.nanoTime()
        while (find(scene, tag) == null && (System.nanoTime() - start) / 1_000_000 < 10_000) { scene.render(System.nanoTime() - start); Thread.sleep(50) }
        return checkNotNull(find(scene, tag)) { "$tag never came" }
    }

    private fun clickOf(n: androidx.compose.ui.semantics.SemanticsNode): (() -> Boolean)? =
        n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.action ?: n.children.firstNotNullOfOrNull(::clickOf)

    private fun tapOn(scene: SnapshotScene, tag: String) { checkNotNull(clickOf(waitFor(scene, tag))) { "$tag has no click" }.invoke(); frames(scene, 6) }

    /** Any key makes the input mode the keyboard's: the focus ring shows where the focus is (a person with a keyboard on an iPad). */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    private fun keyboard(scene: SnapshotScene) {
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.ShiftLeft, androidx.compose.ui.input.key.KeyEventType.KeyDown))
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.ShiftLeft, androidx.compose.ui.input.key.KeyEventType.KeyUp))
        frames(scene, 8)
    }

    /** Every variant starts from the question again (an earlier variant may have turned the served answer into the saved one); no tap is made here. */
    private fun fresh(routes: MutableMap<String, String>): (AppHost) -> Unit = { h -> routes["/api/functions"] = ask; h.stores.functions.view.reload() }

    /** A real tap on [tag] of the card; [afterwards] is what the server serves from then on; waits for the result line unless the save is held. */
    private fun realTap(tag: String, routes: MutableMap<String, String>, afterwards: String?, held: Boolean = false, wijzig: Boolean = false, keys: Boolean = false): (SnapshotScene) -> Unit = { scene ->
        waitFor(scene, TodayTags.PLANNING_YES)
        frames(scene, 16) // the answer read today is in and the card has settled
        tapOn(scene, tag)
        if (afterwards != null) routes["/api/functions"] = afterwards
        if (!held) {
            waitFor(scene, TodayTags.PLANNING_LINE)
            frames(scene, 30)
        }
        if (wijzig) { tapOn(scene, TodayTags.PLANNING_CHANGE); waitFor(scene, TodayTags.PLANNING_YES); frames(scene, 30) }
        if (keys) keyboard(scene)
        frames(scene, 10)
    }

    private val dark = Variant("iphone-dark-393", 393, 1500, dark = true)
    // The iPad's landscape width (1180); the window is made tall so the whole page, with the card low in its left column, is in the picture.
    private val ipad = Variant("ipad-landscape", 1180, 1500)

    @Test
    fun `the question on Vandaag`() = card("question", listOf(se, ax5, dark, ipad), mutableMapOf("/api/functions" to ask))

    /** The result line after a yes, through the button's own tap: the tick drawn beside 17/560 words, the links under it, at the largest size too. */
    @Test
    fun `the question after a yes`() {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes)
        card("yes", listOf(se, dark, ipad, ax5), routes, fresh(routes), TodayTags.PLANNING, inspect = realTap(TodayTags.PLANNING_YES, routes, yes))
    }

    /** After "Nee, ik plan zelf": "Wijzig" alone, on the card's text edge. */
    @Test
    fun `the question after a no`() {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to no)
        card("no", listOf(se), routes, fresh(routes), TodayTags.PLANNING, inspect = realTap(TodayTags.PLANNING_NO, routes, no))
    }

    /** The two-line "Nee, ik plan zelf" at the largest size while its save is held: chosen edge on the full-width button, nothing moved. */
    @Test
    fun `the no while the answer is being saved at the largest size`() {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "HANG")
        card("saving-no", listOf(ax5), routes, fresh(routes), TodayTags.PLANNING, inspect = realTap(TodayTags.PLANNING_NO, routes, null, held = true))
    }

    /** The tapped answer while its save is on the way (the PUT is held): the dark edge, on the tapped button only. */
    @Test
    fun `the question while the answer is being saved`() {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "HANG")
        card("saving", listOf(se, phone, dark), routes, tap(true, routes), TodayTags.PLANNING_YES)
    }

    /** The same held save in English: "Yes, please" is the longer pair of words; the two answers stand where they stood (2 dp edge, no tick). */
    @Test
    fun `the question while the answer is being saved in English`() {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "HANG")
        card("saving-en", listOf(phone), routes, tap(true, routes), TodayTags.PLANNING_YES, lang = "en")
    }

    /**
     * After a real tap on "Nee, ik plan zelf" and "Wijzig", with a keyboard: the stored no is marked (its ink edge) until a new tap, and the card
     * has put the focus on that same button, so its ring stands inside the edge: both show together.
     */
    @Test
    fun `the question after Wijzig`() {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to no)
        card("wijzig", listOf(se, phone), routes, fresh(routes), TodayTags.PLANNING, inspect = realTap(TodayTags.PLANNING_NO, routes, no, wijzig = true, keys = true))
    }

    @Test
    fun `the question in English`() = card("question-en", listOf(phone), mutableMapOf("/api/functions" to ask), lang = "en")

    @Test
    fun `the question after a save that failed`() {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to "NETWORK")
        card("failed", listOf(se), routes, tap(true, routes), TodayTags.PLANNING_FAILED)
    }

    @Test
    fun `the question with the check-in open`() = card("checkin-open", listOf(se), mutableMapOf("/api/functions" to ask), status = "status")

    // ---- (g) the switch in Functies ----

    private fun row(name: String, functions: String, vs: List<Variant>) = check(
        Snapshots.render("planning/switch-$name", "settings", vs, detail = "functions", auth = AuthState.Ready, today = "2026-12-05", onScreenTag = FunctionsTags.PLANNING, routes = mapOf("/api/functions" to functions)),
    )

    @Test
    fun `the switch is off`() = row("off", ask, listOf(phone))

    /** The switch turned on by a tap on the row: the result line the page gives under it (what happens now), from the held-then-answered save. */
    @Test
    fun `the switch after it was turned on`() {
        val routes = mutableMapOf("/api/functions" to ask, "PUT /api/functions/planning" to yes)
        check(
            Snapshots.render(
                "planning/switch-on-result", "settings", listOf(phone), detail = "functions", auth = AuthState.Ready, today = "2026-12-05", onScreenTag = FunctionsTags.PLANNING,
                routes = routes, prepare = fresh(routes),
                inspect = { scene ->
                    frames(scene, 16)
                    tapOn(scene, FunctionsTags.PLANNING)
                    routes["/api/functions"] = yes
                    waitFor(scene, FunctionsTags.RESULT)
                    frames(scene, 30)
                },
            ),
        )
    }

    @Test
    fun `the switch is on`() = row("on", yes, listOf(phone, Variant("ax5", 393, 4400, ax5 = true)))
}

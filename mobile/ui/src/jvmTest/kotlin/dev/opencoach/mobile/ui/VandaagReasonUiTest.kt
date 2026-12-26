package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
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
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.Spot
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.screens.plan.PLAN_SIGN_TAG
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.snapshot.BehindNormal
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0014 S29 to S31 on the Vandaag page (BL-206, part 1): the sign under a planned session that clashes with the advice, the reason
 * line in the hero, and the one place for the reason. The rules themselves are pure functions in `shared` (TodayLine, TodayFit, run
 * against the case file); this class proves where the page draws them: the block's place against its neighbour, the target, the label.
 */
@OptIn(ExperimentalTestApi::class)
class VandaagReasonUiTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val baseWeek = ApiJson.decodeFromString<WeekResponse>(File(fixtures, "plan-week-accepted.json").readText())
    private val baseWork = baseWeek.acceptedToday.single()

    private fun week(vararg items: dev.opencoach.mobile.api.PlannedWorkout): String =
        ApiJson.encodeToString(WeekResponse.serializer(), baseWeek.copy(acceptedToday = items.toList()))

    private fun session(id: Long, intensity: PlanIntensity, status: ItemStatus = ItemStatus.PLANNED, start: String = "19:30") =
        baseWork.copy(id = id, intensity = intensity, status = status, start = start, fixed = false, why = null)

    private fun run(
        status: String, weekJson: String? = null, lang: Lang = Lang.NL, width: Int = 393, height: Int = 1400, a11y: PlatformA11y? = null,
        detail: String? = null, ready: String = TodayTags.PLAN,
        body: androidx.compose.ui.test.ComposeUiTest.(find: (String) -> List<SemanticsNode>) -> Unit,
    ) = runDesktopComposeUiTest(width, height) {
        var hostRef: AppHost? = null
        setContent {
            val scope = rememberCoroutineScope()
            val h = remember {
                val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to lang.code)))
                val routes = mutableMapOf("/api/status" to status)
                weekJson?.let { routes["/api/week"] = it }
                val api = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("status", routes = routes))
                AppHost(settings, { api }, scope, todayDate = { "2026-12-01" }, minuteOfDay = { 12 * 60 }).also { hostRef = it }
            }
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(
                    LocalLang provides lang, LocalNativeNav provides NativeNav({ _, _ -> }, {}), LocalBottomClearance provides 0.dp, LocalInitialDetail provides detail,
                ) {
                    val s = h.stores
                    TodayScreen(
                        s.today, h.settings.jargon, {}, {}, regular = false, strength = s.strength, body = s.body, plan = s.plan, food = s.food,
                        foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach,
                    )
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithTag(ready, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                (detail != null || hostRef?.stores?.plan?.thisWeek?.state?.value is LoadState.Data)
        }
        waitForIdle()
        body { tag -> onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes() }
    }

    private val careful = BehindNormal.json(
        CallLevel.EASY,
        because = listOf(CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.HRV), CallReason(CallReasonCode.SIGN_WORSE, metric = EffectMetric.RESTING_HR)),
    )

    private fun SemanticsNode.top() = positionInRoot.y
    private fun SemanticsNode.bottom() = positionInRoot.y + size.height
    private fun SemanticsNode.label() = config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull()

    // ---- S31: the hero line ----

    @Test
    fun `a careful day draws the hero reason inside the hero under the headline and above the plan`() =
        run(careful, week(session(81, PlanIntensity.HARD))) { find ->
            val hero = find(TodayTags.HERO).single()
            val verdict = find(TodayTags.HERO_VERDICT).single()
            val line = find(TodayTags.HERO_REASON).single()
            val plan = find(TodayTags.PLAN).single()
            assertTrue(line.top() >= verdict.bottom() - 1f, "the line is under the headline: ${line.top()} against ${verdict.bottom()}")
            assertTrue(line.bottom() <= hero.bottom() + 1f, "the line is inside the hero: ${line.bottom()} against ${hero.bottom()}")
            assertTrue(plan.top() >= hero.bottom(), "the plan is under the hero")
            assertTrue(line.size.height >= 44 * density.density - 1f, "one target of at least 44: ${line.size.height}")
            assertEquals("Door lagere HRV en hogere rusthartslag. Opent Herstel.", line.label())
            assertTrue(find(TodayTags.BECAUSE).isEmpty(), "one place for the reason: the why card has no Vooral door")
        }

    @Test
    fun `at the largest text size the hero reason wraps and stays inside the hero`() =
        run(careful, week(session(81, PlanIntensity.HARD)), a11y = PlatformA11y.Ax5, height = 3200) { find ->
            val hero = find(TodayTags.HERO).single()
            val line = find(TodayTags.HERO_REASON).single()
            assertTrue(line.size.height > 44 * density.density + 1f, "the line wraps to several lines: ${line.size.height}")
            assertTrue(line.bottom() <= hero.bottom() + 1f, "the wrapped line is inside the hero")
            assertEquals("Door lagere HRV en hogere rusthartslag. Opent Herstel.", line.label())
        }

    // A-M2: the line has its own vertical padding, so a reason of two lines keeps the hero's bottom padding like a one-line reason.
    @Test
    fun `a two line reason keeps the same space under it as a one line reason`() {
        val gaps = mutableListOf<Float>()
        val heights = mutableListOf<Float>()
        for (lang in listOf(Lang.NL, Lang.EN)) run(careful, week(session(81, PlanIntensity.HARD)), lang = lang, width = 375) { find ->
            val hero = find(TodayTags.HERO).single()
            val line = find(TodayTags.HERO_REASON).single()
            gaps += hero.bottom() - line.bottom()
            heights += line.size.height / density.density
        }
        assertTrue(heights.last() > heights.first() + 10f, "the English line wraps to a second line: $heights")
        assertEquals(gaps.first(), gaps.last(), 1f, "the same space under the line: $gaps")
    }

    @Test
    fun `in English the hero reason carries the English words`() =
        run(careful, week(session(81, PlanIntensity.HARD)), lang = Lang.EN) { find ->
            assertEquals("Because of lower HRV and higher resting heart rate. Opens Recovery.", find(TodayTags.HERO_REASON).single().label())
        }

    // The fold takes the line out of the hero at step 3 and the why card draws it (a short screen starts at step 4).
    @Test
    fun `on a short screen the hero has no reason line and the why card draws it`() =
        run(careful, week(session(81, PlanIntensity.HARD)), height = 560) { find ->
            assertTrue(find(TodayTags.HERO_REASON).isEmpty(), "the hero has given the line up")
            val why = find(TodayTags.WHY).single()
            val because = find(TodayTags.BECAUSE).single()
            assertTrue(because.top() >= why.top() && because.bottom() <= why.bottom() + 1f, "Vooral door stands inside the why card")
            assertEquals("Vooral door lagere HRV en hogere rusthartslag. Opent Herstel.", because.label())
        }

    // The line takes its height from below the headline: the stair word and the headline stand where they stood without a line.
    private fun tops(status: String, a11y: PlatformA11y?, height: Int): List<Float> {
        var out = emptyList<Float>()
        run(status, week(session(81, PlanIntensity.HARD)), a11y = a11y, height = height) { find ->
            out = listOf(TodayTags.DATE, TodayTags.STAIR, TodayTags.HERO_VERDICT).map { find(it).first().top() }
        }
        return out
    }

    @Test
    fun `the stair and the headline stay in place with or without a hero reason at the default size and at AX5`() {
        val without = BehindNormal.json(CallLevel.EASY, because = emptyList())
        assertEquals(tops(without, null, 1400), tops(careful, null, 1400), "default size")
        assertEquals(tops(without, PlatformA11y.Ax5, 3200), tops(careful, PlatformA11y.Ax5, 3200), "AX5")
    }

    // ---- #309: the hero's first line ----

    /** The day word and "Gereedheid 83 ›" of every call, at [width] and [scale] times the normal text: true when they stand beside each other. */
    private fun heroLine(width: Int, scale: Float): List<Boolean> = CallLevel.entries.filter { it != CallLevel.UNKNOWN }.map { level ->
        var beside = false
        run(BehindNormal.json(level), width = width, a11y = PlatformA11y(scale = { scale }), height = 2600) { find ->
            val where = "$level at $width, $scale"
            val word = find(TodayTags.STAIR).single()
            val ready = onAllNodesWithContentDescription("Gereedheid 83", useUnmergedTree = true).fetchSemanticsNodes().single()
            beside = ready.top() < word.bottom()
            if (beside) {
                val gap = ready.positionInRoot.x - (word.positionInRoot.x + word.size.width)
                assertTrue(gap >= 12 * density.density - 1f, "$where: at least 12 between the two (was $gap)")
            } else assertEquals(word.positionInRoot.x, ready.positionInRoot.x, 1f, "$where: on its own line it starts at the left")
            assertTrue(ready.positionInRoot.x + ready.size.width <= find(TodayTags.HERO).single().let { it.positionInRoot.x + it.size.width }, "$where: inside the hero")
        }
        beside
    }

    @Test
    fun `the day word and the readiness keep 12 between them or stand under each other`() {
        assertTrue(heroLine(393, 1f).all { it }, "beside each other on a phone of 393")
        heroLine(320, 1f)
        assertTrue(heroLine(320, 1.35f).any { !it }, "the largest normal text on 320 does not fit on one line")
    }

    /** The size, in sp, the first text node that starts with [start] is drawn at. */
    private fun androidx.compose.ui.test.ComposeUiTest.sizeOf(start: String): Float {
        val node = onAllNodes(androidx.compose.ui.test.hasText(start, substring = true), useUnmergedTree = true).fetchSemanticsNodes().first()
        val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return (out.firstOrNull() ?: error("no layout for $start")).layoutInput.style.fontSize.value
    }

    @Test
    fun `at the largest text size Gereedheid is never larger than the day word and is the subhead size at the usual one`() {
        val day = 36.4f + 0.01f // dayWord at AX5, as TypeGrowthTest names it
        run(BehindNormal.json(CallLevel.NORMAL), a11y = PlatformA11y.Ax5, height = 3200) { _ ->
            assertTrue(sizeOf("Gereedheid") <= day, "the readiness (${sizeOf("Gereedheid")}) is at most the day word ($day)")
        }
        run(BehindNormal.json(CallLevel.NORMAL), height = 2000) { _ ->
            assertEquals(15f, sizeOf("Gereedheid"), 0.01f, "the usual size is the subhead, untouched")
        }
    }

    // ---- S31.6: the sentence of a state ----

    @Test
    fun `the sentence of a state is read by VoiceOver and is no link`() {
        val evening = File(fixtures, "status-evening.json").readText()
        run(evening) { find ->
            assertTrue(find(TodayTags.BECAUSE).isEmpty(), "no link")
            assertEquals("Body Battery 31 (je energievoorraad, 0–100): je lijf is toe aan slaap.", find(TodayTags.BECAUSE_PLAIN).single().label())
        }
    }

    // ---- S30: the headline beside a heavier session ----

    private fun normalDay(): String {
        val good = ApiJson.decodeFromString<Status>(File(fixtures, "adr-t1-good-day.json").readText())
        return ApiJson.encodeToString(Status.serializer(), good.copy(verdict = good.verdict.copy(call = good.verdict.call.copy(level = CallLevel.NORMAL))))
    }

    private fun androidx.compose.ui.test.ComposeUiTest.headlineHits(sentence: String) =
        onAllNodes(
            androidx.compose.ui.test.hasContentDescription(sentence, substring = true) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(TodayTags.HERO_VERDICT)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().size

    @Test
    fun `a normal day with a heavier session says you can just train and not as planned`() =
        run(normalDay(), week(session(81, PlanIntensity.HARD))) { _ ->
            assertEquals(1, headlineHits("Je kunt gewoon trainen."))
            assertEquals(0, headlineHits("Train zoals gepland."))
        }

    @Test
    fun `a normal day with a session that is not heavier says train as planned`() =
        run(normalDay(), week(session(81, PlanIntensity.NORMAL))) { _ ->
            assertEquals(1, headlineHits("Train zoals gepland."))
            assertEquals(0, headlineHits("Je kunt gewoon trainen."))
        }

    // ---- S32: the Herstel card's 7-day clause ----

    private fun herstel(metric: dev.opencoach.mobile.api.RecoveryMetric, sign: dev.opencoach.mobile.api.SignVerdict, inRange: Boolean): String {
        val s = BehindNormal.status(CallLevel.NORMAL)
        return ApiJson.encodeToString(
            Status.serializer(),
            s.copy(
                recovery = s.recovery.copy(
                    metrics = s.recovery.metrics.map { m ->
                        if (m.metric != metric) m else m.copy(
                            sign = sign, off = false, farOff = false,
                            range = m.range?.copy(status = if (inRange) dev.opencoach.mobile.api.RangeStatus.IN_RANGE else dev.opencoach.mobile.api.RangeStatus.BELOW),
                        )
                    },
                ),
            ),
        )
    }

    private fun androidx.compose.ui.test.ComposeUiTest.takeawayHits(key: String, clause: String) =
        onAllNodes(
            androidx.compose.ui.test.hasText(clause, substring = true) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(TodayTags.HERSTEL_CARD + key)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().size

    @Test
    fun `a Herstel value in range but worse than the last 7 days says so on its card`() {
        val rhr = dev.opencoach.mobile.api.RecoveryMetric.RESTING_HR
        run(herstel(rhr, dev.opencoach.mobile.api.SignVerdict.WORSE, inRange = true), detail = "herstel", ready = TodayTags.HERSTEL_CARD + "rhr") { _ ->
            assertEquals(1, takeawayHits("rhr", ", maar hoger dan de laatste 7 dagen"), "the resting heart rate card carries the clause")
            assertEquals(0, takeawayHits("hrv", "de laatste 7 dagen"), "a metric that is not worse has none")
        }
    }

    @Test
    fun `a Herstel value that is in range and not worse has no 7 day clause`() {
        val rhr = dev.opencoach.mobile.api.RecoveryMetric.RESTING_HR
        run(herstel(rhr, dev.opencoach.mobile.api.SignVerdict.IN_LINE, inRange = true), detail = "herstel", ready = TodayTags.HERSTEL_CARD + "rhr") { _ ->
            assertEquals(0, takeawayHits("rhr", "de laatste 7 dagen"))
        }
    }

    // ---- S29: the sign on the plan row ----

    private fun signLabel(w: dev.opencoach.mobile.api.PlannedWorkout, text: String) = PlanText.workoutSpoken(w, Lang.NL) + ". " + text

    @Test
    fun `an easy day with a hard session says harder than your advice on that row`() {
        val hard = session(81, PlanIntensity.HARD)
        run(careful, week(hard)) { find ->
            val sign = find(PLAN_SIGN_TAG).single()
            val plan = find(TodayTags.PLAN).single()
            assertTrue(sign.top() >= plan.top() && sign.bottom() <= plan.bottom(), "the sign is inside the plan section")
            assertEquals(1, onAllNodesWithContentDescription(signLabel(hard, "Zwaarder dan je advies")).fetchSemanticsNodes().size, "the sign is the last part of the row's one label")
        }
    }

    @Test
    fun `a session that fits the advice or is done or skipped gets no sign`() {
        // A walk: the fixture's own avoid row is for basketball, so only the intensity could give this row a sign.
        val easy = session(82, PlanIntensity.EASY).copy(kind = dev.opencoach.mobile.api.PlannedKind.WALK)
        val done = session(83, PlanIntensity.HARD, ItemStatus.DONE, "07:00")
        val skipped = session(84, PlanIntensity.HARD, ItemStatus.SKIPPED, "08:00")
        run(careful, week(easy, done, skipped)) { find ->
            assertTrue(find(PLAN_SIGN_TAG).isEmpty(), "no sign on a fitting, a done or a skipped session")
            assertEquals(1, onAllNodesWithContentDescription(PlanText.workoutSpoken(easy, Lang.NL)).fetchSemanticsNodes().size, "the label has no sign")
        }
    }

    @Test
    fun `each of two sessions has its own sign under its own row`() {
        // The page's clock stands at 12:00: a session at 08:00 would already say "tijd voorbij" (ADR 0048 R32) and change the label.
        val a = session(81, PlanIntensity.HARD, start = "13:00")
        val b = session(85, PlanIntensity.NORMAL, start = "19:30")
        run(careful, week(a, b)) { find ->
            val signs = find(PLAN_SIGN_TAG).sortedBy { it.top() }
            assertEquals(2, signs.size, "one sign per session")
            assertTrue(signs[1].top() > signs[0].bottom(), "two rows: the second sign is under the first")
            assertEquals(1, onAllNodesWithContentDescription(signLabel(a, "Zwaarder dan je advies")).fetchSemanticsNodes().size)
            assertEquals(1, onAllNodesWithContentDescription(signLabel(b, "Zwaarder dan je advies")).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun `a go day with sport in a pattern avoid row says better not with the spot`() {
        val good = ApiJson.decodeFromString<Status>(File(fixtures, "adr-t1-good-day.json").readText())
        val spot = Spot("lower-back", BodyKind.STIFF, BodySeverity.MODERATE, since = "2026-11-25", day = 6)
        val status = good.copy(
            verdict = good.verdict.copy(
                call = good.verdict.call.copy(level = CallLevel.GO),
                fits = good.verdict.fits.copy(avoid = listOf(FitAvoid("basketball", Intensity.HARD, AvoidBecause.PATTERN, "lower-back", BodyKind.STIFF))),
            ),
            recovery = good.recovery.copy(spots = listOf(spot)),
        )
        val w = session(81, PlanIntensity.HARD)
        run(ApiJson.encodeToString(Status.serializer(), status), week(w)) { find ->
            assertEquals(1, find(PLAN_SIGN_TAG).size)
            assertEquals(1, onAllNodesWithContentDescription(signLabel(w, "Liever niet: je onderrug")).fetchSemanticsNodes().size)
        }
    }
}

package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.Home
import dev.opencoach.mobile.api.InsightsResponse
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.DaysBrowser
import dev.opencoach.mobile.state.WorkoutPager
import dev.opencoach.mobile.text.WhatWorksText
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.screens.days.DayDetail
import dev.opencoach.mobile.ui.screens.insights.EffectDetail
import dev.opencoach.mobile.ui.screens.journal.JournalScreen
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.strength.StrengthExerciseScreen
import dev.opencoach.mobile.ui.screens.today.TodayScreen
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.screens.workouts.WorkoutDetailPage
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * #304: a chart under a sentence does not say that sentence again, and what is written in the drawing (the end value, the period, the key)
 * is no stop of its own. Each test holds what VoiceOver stops on, in order, for the cards with a chart ([IosSpoken] has iOS' rules).
 */
@OptIn(ExperimentalTestApi::class)
class ChartSpokenUiTest {
    /** The stops from the one that is [from] up to, not including, the first one after it that starts with [until]. */
    private fun ComposeUiTest.stops(from: String, until: String): List<String> {
        fun after(all: List<String>) = all.dropWhile { it != from }.drop(1)
        try {
            waitUntil(timeoutMillis = 10_000) { after(IosSpoken.stops(this)).any { it.startsWith(until) } }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("no stops from '$from' to '$until' in ${IosSpoken.stops(this)}", e)
        }
        waitForIdle()
        assertEquals(emptyList(), IosSpoken.nested(this), "a merged part inside a merged part is a second stop with the same words")
        return listOf(from) + after(IosSpoken.stops(this)).takeWhile { !it.startsWith(until) }
    }

    private companion object {
        /** Phone, iPad, and the phone at the largest text size. */
        val LAYOUTS = listOf(Triple(393, false, null), Triple(1180, true, null), Triple(393, false, PlatformA11y.Ax5))
    }

    @Composable
    private fun Status(detail: String, regular: Boolean = false, a11y: PlatformA11y? = null) = PageHost(mutableMapOf("/api/status" to read("status")), mutableListOf(), emptyMap(), {}, a11y = a11y) { h ->
        CompositionLocalProvider(LocalInitialDetail provides detail) {
            val s = h.stores
            TodayScreen(s.today, h.settings.jargon, {}, {}, regular = regular, strength = s.strength, body = s.body, plan = s.plan, food = s.food, foodAdd = s.foodAdd, garmin = s.garmin, coach = s.coach)
        }
    }

    @Test
    fun `a card of Herstel says its name and its sentence and its two rows`() {
        for ((width, regular, a11y) in LAYOUTS) runDesktopComposeUiTest(width, 9000) {
            setContent { Status("herstel", regular, a11y) }
            assertEquals(
                listOf(
                    "HRV", "46 ms vandaag, onder normaal (52–71).", "Je normaal (28 dagen), 52–71 ms", "Gemiddeld, 4 weken, 61 ms",
                    "Rusthartslag", "55 vandaag, boven normaal (49–54).", "Je normaal (28 dagen), 49–54", "Gemiddeld, 4 weken, 52",
                    "Body Battery bij wakker", "61 vandaag, binnen normaal (58–84).", "Je normaal (28 dagen), 58–84", "Gemiddeld, 4 weken, 66",
                ),
                stops("HRV", "Alle cijfers"), "at $width, iPad $regular, large text ${a11y != null}",
            )
        }
    }

    /** An answer is one button with its small chart in it: iOS puts every word under a button in its label, also a hidden one. */
    @Test
    fun `an answer of Vandaag leaves the words of its small chart out on the phone and on the iPad and in large text`() {
        for ((width, regular, a11y) in LAYOUTS) runDesktopComposeUiTest(width, 9000) {
            setContent { CheckinHarness.Today(read("status"), mutableMapOf(), mutableListOf(), regular = regular, a11y = a11y) }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(TodayTags.MORE, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag(TodayTags.MORE, useUnmergedTree = true).performScrollTo().performClick()
            assertEquals(
                listOf(
                    "Hoe het met je gaat",
                    "Presteren: Je bouwt op. 4 trainingen, iets meer dan je normale week.",
                    "Herstel: Nog bezig. HRV 46 ms (hoe soepel je hart varieert in je slaap): onder je normaal.",
                    "Slaap en stress: Korte slaap. 6 u 12, 1 u 18 korter dan je lijf vroeg. Stress tot nu toe laag.",
                ),
                stops("Hoe het met je gaat", "Bij jou gezien"), "at $width, iPad $regular, large text ${a11y != null}",
            )
        }
    }

    @Test
    fun `the cards of Presteren say each number once`() = runDesktopComposeUiTest(393, 3000) {
        setContent { Status("presteren") }
        assertEquals(
            listOf(
                "Belasting, 7 dagen opgeteld", "Je laatste 7 dagen liggen boven je normale week.", "Belasting 7 dagen, 540", "Je normale week (8 weken), 400–560",
                "VO2 max 47: gelijk in 12 weken.", "Hoe goed je lijf zuurstof gebruikt. Hij beweegt langzaam; pas 1 punt in 12 weken telt.",
            ),
            stops("Belasting, 7 dagen opgeteld", "Gewicht"),
        )
    }

    @Test
    fun `the sleep card says its name and its sentence`() = runDesktopComposeUiTest(393, 3000) {
        setContent { Status("slaap") }
        assertEquals(listOf("Slaap", "6 u 12, 1 u 18 korter dan je lijf vroeg. Stress tot nu toe laag."), stops("Slaap", "Slaap, 6 u 12, nodig"))
    }

    @Test
    fun `the load chart of Alle cijfers leaves its numbers to the rows under it`() = runDesktopComposeUiTest(393, 8000) {
        setContent { Status("cijfers") }
        assertEquals(
            listOf("Je laatste 7 dagen liggen boven je normale week.", "Belasting 7 dagen, 540", "Gemiddelde week, 4 weken, 492", "Je normale week (8 weken), 400–560"),
            stops("Je laatste 7 dagen liggen boven je normale week.", "Trainingen zonder"),
        )
    }

    @Test
    fun `the healing curve is explained once and its axes are not read out`() = runDesktopComposeUiTest(393, 3000) {
        setContent { PageHost(mutableMapOf("/api/healing/gastrocnemius-right" to sixDayHealing()), mutableListOf(), emptyMap(), {}) { h -> SpotPage(h.stores.today, "gastrocnemius-right", {}) } }
        assertEquals(
            listOf(
                "Het grijze vlak: daar was het de 3 keer hiervoor meestal over.", "Wat zie je?",
                "De dikke lijn met rondjes is deze keer, per dag hoe het voelde. Het grijze vlak is wanneer het bij jou meestal over was.",
            ),
            stops("Het grijze vlak: daar was het de 3 keer hiervoor meestal over.", "Wat bij jou samenvalt"),
        )
    }

    /** This chart says what no sentence says: the normal in full words. The days are the heading's, the day's value is the sentence's. */
    @Test
    fun `the chart of a day says the normal and leaves the rest to the heading and the sentence`() = runDesktopComposeUiTest(393, 6000) {
        setContent {
            PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}) { h ->
                val scope = rememberCoroutineScope()
                val browser = remember { DaysBrowser(scope, h.stores.api) }
                LaunchedEffect(browser) { browser.start() }
                DayDetail(browser, null)
            }
        }
        assertEquals(
            listOf(
                "HRV zakte vandaag naar 41 ms: onder je normaal en je laagste in 4 weken.", "Jouw normaal 52 tot 75 milliseconden.", "Wat zie je?",
                "De dikke lijn is je 7-daggemiddelde, de stippen zijn losse dagen. Van de 27 dagen ervoor lagen er 26 in het vlak van je normaal. Vandaag viel de stip eronder.",
            ),
            stops("HRV zakte vandaag naar 41 ms: onder je normaal en je laagste in 4 weken.", "Afgelopen 14 dagen"),
        )
        // The rows under it: no loose axis dates after the last one.
        assertEquals(listOf("Body Battery bij wakker worden, 36, binnen"), stops("Body Battery bij wakker worden, 36, binnen", "Tik een rij om die meting"))
        // The receipt above it: the three bands in one stop, and a factor is one stop, not the button and once more the row in it.
        assertEquals(
            listOf("57 = 19,2 + 13,7 + 8,9 + 5,4 + 10 (57,2, afgerond)", "Rustig aan < 50, Matig 50–74, Gereed ≥ 75"),
            stops("57 = 19,2 + 13,7 + 8,9 + 5,4 + 10 (57,2, afgerond)", "Slaap: 19,2 van 30 punten."),
        )
        val hrv = "HRV, 41 ms, ▼ onder normaal, 13,7 van 25 punten"
        assertEquals(listOf(hrv), stops(hrv, "Rusthartslag"))
    }

    @Test
    fun `the heart rate of a workout is explained once`() = runDesktopComposeUiTest(393, 5000) {
        setContent {
            PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}) { h ->
                val scope = rememberCoroutineScope()
                WorkoutDetailPage(h.stores.workouts, remember { WorkoutPager(scope, h.stores.api) }, 99002077900L) {}
            }
        }
        assertEquals(
            listOf(
                "Hartslag", "Je bleef onder zone 4: je hartslag kwam tot 112 bpm.", "Wat zie je?",
                "De lijn is je hartslag tijdens de training. De grijze vlakken zijn zone 4 en 5, de zware minuten. Je hoogste hartslag, 112 bpm, kwam na 15 minuten.",
            ),
            stops("Hartslag", "Tijd per zone"),
        )
    }

    @Test
    fun `the charts of an exercise leave their numbers to the sentence above them`() = runDesktopComposeUiTest(393, 4000) {
        setContent { PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}) { h -> StrengthExerciseScreen(h.stores.strength, "BENCH_PRESS.DUMBBELL_BENCH_PRESS", {}) } }
        assertEquals(
            listOf(
                "Zwaarste gewicht", "Van 16 naar 18 kg.", "Sinds 26 sep", "- - in je workout: gelijk aan wat je tilde",
                "Volume", "Laatste training: 648 kg getild.", "Sinds 26 sep",
            ),
            stops("Zwaarste gewicht", "Laatste trainingen"),
        )
    }

    @Test
    fun `the evidence of an effect says the difference once`() = runDesktopComposeUiTest(393, 2000) {
        val card = WhatWorksText.build(ApiJson.decodeFromString<InsightsResponse>(read("insights")), ApiJson.decodeFromString<Home>(read("home")).painPatterns, Lang.NL).ranked.first { it.clear }
        setContent { GcTheme(regular = false, darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { EffectDetail(card, Lang.NL, "Wat zie je?") } } }
        // 14f (#330): the meta line is one text, so one stop.
        val meta = (listOf(card.sizeWord) + listOfNotNull(card.valenceWord, card.countText, card.consistencyText)).joinToString(" · ")
        assertEquals(listOf(card.takeaway, meta), stops(card.takeaway, "Wat zie je?"))
    }

    @Test
    fun `how often of the Dagboek says the count of an item once`() = runDesktopComposeUiTest(393, 5000) {
        setContent { PageHost(mutableMapOf(), mutableListOf(), emptyMap(), {}) { h -> JournalScreen(h.stores.journal, h.stores.api, heldExtras = h.pages.dagboek, heldBody = h.pages.body) } }
        assertEquals(
            listOf("Hoe vaak · laatste 5 weken", "Sportmassage", "1× · 1 van 5 geteld", "Sauna", "1× · 0 van 5 geteld"),
            stops("Hoe vaak · laatste 5 weken", "Elk vakje"),
        )
    }
}

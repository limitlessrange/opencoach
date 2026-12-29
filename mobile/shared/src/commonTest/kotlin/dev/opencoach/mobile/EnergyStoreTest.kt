package dev.opencoach.mobile

import dev.opencoach.mobile.api.DisplayView
import dev.opencoach.mobile.api.EnergyConsentState
import dev.opencoach.mobile.api.EnergyFunction
import dev.opencoach.mobile.api.FunctionSwitch
import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.api.StartScreen
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.settings.ShellMemory
import dev.opencoach.mobile.state.ActiveFunctions
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.DisplayStore
import dev.opencoach.mobile.state.EnergyFlow
import dev.opencoach.mobile.state.EnergySection
import dev.opencoach.mobile.state.EnergyStore
import dev.opencoach.mobile.state.FunctionKey
import dev.opencoach.mobile.state.FunctionsResult
import dev.opencoach.mobile.state.FunctionsStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.WipeState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0034 E11a: Energie in the app's settings. The names of the first tests mirror the web's E8a behaviour (the tab shows only when the
 * function is on, the app opens on the Energie tab when it is the start screen, "Energie aan" opens the consent first, a refused switch shows the
 * consent again, the wipe needs a second step, six tabs on a phone move Week).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EnergyStoreTest {
    private class Server(answers: Map<String, Pair<Int, String>>) {
        val answers = answers.toMutableMap()
        val log = ConcurrentLog<String>()
        /** `METHOD path` -> milliseconds the answer is held back. */
        val delays = mutableMapOf<String, Long>()
        fun api(scope: TestScope) = OpenCoachApi(
            "http://stub",
            HttpClient(MockEngine(MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(scope.testScheduler)
                addHandler { req ->
                    val line = "${req.method.value} ${req.url.encodedPath}"
                    log += "$line ${(req.body as? TextContent)?.text.orEmpty()}".trimEnd()
                    this@Server.delays[line]?.let { kotlinx.coroutines.delay(it) }
                    val hit = this@Server.answers[line] ?: (200 to "{}")
                    if (hit.first == 0) throw IllegalStateException("offline")
                    if (hit.first == 204) respond("", HttpStatusCode.NoContent)
                    else respond(hit.second, HttpStatusCode.fromValue(hit.first), headersOf(HttpHeaders.ContentType, "application/json"))
                }
            })),
        )
        fun count(prefix: String) = log.toList().count { it.startsWith(prefix) }
    }

    private val wire = Json { encodeDefaults = true }
    private fun functions(energy: EnergyFunction) = 200 to wire.encodeToString(
        FunctionsView.serializer(), FunctionsView(week = FunctionSwitch(on = true), food = FunctionSwitch(on = true), weight = FunctionSwitch(on = true), energy = energy),
    )
    private val energyOff = functions(EnergyFunction(on = false, consent = EnergyConsentState.NONE))
    private val energyOffConsentCurrent = functions(EnergyFunction(on = false, consent = EnergyConsentState.CURRENT))
    private val energyOn = functions(EnergyFunction(on = true, consent = EnergyConsentState.CURRENT))
    private fun display(large: Boolean = false, start: StartScreen = StartScreen.TODAY) =
        200 to """{"largeText":$large,"startScreen":"${start.name}","storedStartScreen":"${start.name}"}"""
    // the ADR 0035 contract fixtures: never agreed, agreed to energie-2 (also the POST's 200 body), and an earlier consent (energie-1)
    private val consentNone = 200 to Fixtures.adr35EnergyConsentNone
    private val consentDone = 200 to Fixtures.adr35EnergyConsentCurrent
    private val consentOutdated = 200 to Fixtures.adr35EnergyConsentOutdated
    private fun settings(threshold: Int = 25, med: String = "null") = 200 to """{"heartRateMedication":$med,"threshold":$threshold}"""

    private class Rig(val functions: FunctionsStore, val display: DisplayStore, val energy: EnergyStore, val server: Server)

    private fun TestScope.rig(server: Server): Rig {
        val api = server.api(this)
        lateinit var energy: EnergyStore
        val functions = FunctionsStore(this, api, onConsentRequired = { energy.openConsent() })
        val display = DisplayStore(this, api)
        energy = EnergyStore(this, api, functions, display)
        return Rig(functions, display, energy, server)
    }

    // ---- ADR 0033 E65 (#328): a next start opens on Energie from the first frame ----

    @Test
    fun `a start whose last answers said Energie has it first and selected before anything answered and does not say it twice`() = runTest {
        val prefs = InMemoryStore()
        fun stores(server: Server) = AppStores(this, server.api(this), prefs = prefs, server = "http://stub")
        // The display answers before the switches: what is kept does not depend on the order.
        val answers = mapOf("GET /api/functions" to energyOn, "GET /api/display" to display(start = StartScreen.ENERGY))
        val first = stores(Server(answers))
        assertNull(first.display.launchTab.value, "a first start knows nothing")
        first.display.read()
        advanceUntilIdle()
        first.functions.onForeground()
        advanceUntilIdle()

        val next = stores(Server(answers))
        assertEquals("energy", next.display.launchTab.value)
        assertTrue(next.display.view.value.startsOnEnergy && next.functions.active.value.energy)
        next.display.takeLaunchTab()
        next.display.read()
        next.functions.onForeground()
        advanceUntilIdle()
        assertNull(next.display.launchTab.value, "the answer does not move the person a second time")

        // The start screen went back to Vandaag on another device: this start still opened on Energie, the one after it does not.
        val changed = stores(Server(mapOf("GET /api/functions" to energyOn, "GET /api/display" to display())))
        changed.display.read()
        advanceUntilIdle()
        assertNull(stores(Server(emptyMap())).display.launchTab.value)
    }

    @Test
    fun `Energie switched off does not start on Energie whatever start screen is kept`() = runTest {
        val prefs = InMemoryStore()
        val memory = ShellMemory(prefs, "http://stub")
        memory.rememberStart(true)
        memory.remember(ActiveFunctions(energy = false))
        assertEquals(false, memory.startsOnEnergy)
        assertNull(AppStores(this, Server(emptyMap()).api(this), prefs = prefs, server = "http://stub").display.launchTab.value)
    }

    // ---- the tab ----

    @Test
    fun `the Energie tab shows only when the function is on`() {
        assertEquals(listOf("today", "coach", "food", "week", "days"), ActiveFunctions().tabKeys)
        assertEquals(listOf("today", "energy", "coach", "food", "week", "days"), ActiveFunctions(energy = true).tabKeys)
        assertEquals(listOf("today", "energy", "coach", "days"), ActiveFunctions(week = false, food = false, energy = true).tabKeys)
    }

    @Test
    fun `six tabs on compact width move Week to Gepland`() {
        val all = ActiveFunctions(energy = true)
        assertEquals(listOf("today", "energy", "coach", "food", "days"), all.shellTabs(startEnergy = false, compact = true))
        assertEquals(listOf("today", "energy", "coach", "food", "week", "days"), all.shellTabs(startEnergy = false, compact = false), "regular width keeps six")
        assertEquals(listOf("today", "energy", "coach", "week", "days"), ActiveFunctions(food = false, energy = true).shellTabs(false, compact = true), "five tabs nothing leaves")
        assertEquals(listOf("today", "coach", "food", "week", "days"), ActiveFunctions().shellTabs(false, compact = true), "Energie off nothing leaves")
    }

    @Test
    fun `Energie is the first tab when it is the start screen`() {
        assertEquals(listOf("energy", "today", "coach", "food", "days"), ActiveFunctions(energy = true).shellTabs(startEnergy = true, compact = true))
        assertEquals(listOf("today", "coach", "food", "week", "days"), ActiveFunctions().shellTabs(startEnergy = true, compact = false), "no Energie no start tab")
    }

    @Test
    fun `the app opens on the Energie tab when it is the start screen`() = runTest {
        val r = rig(Server(mapOf("GET /api/display" to display(start = StartScreen.ENERGY))))
        assertNull(r.display.launchTab.value)
        r.display.read()
        advanceUntilIdle()
        assertEquals("energy", r.display.launchTab.value)
        assertTrue(r.display.view.value.startsOnEnergy)
        r.display.takeLaunchTab()
        r.display.read()
        advanceUntilIdle()
        assertNull(r.display.launchTab.value, "said once")
    }

    @Test
    fun `the app opens on Vandaag when the start screen is Vandaag`() = runTest {
        val r = rig(Server(mapOf("GET /api/display" to display(large = true))))
        r.display.read()
        advanceUntilIdle()
        assertNull(r.display.launchTab.value)
        assertTrue(r.display.view.value.largeText)
    }

    @Test
    fun `an old server without the display answer means normal text and Vandaag`() = runTest {
        val r = rig(Server(mapOf("GET /api/display" to (404 to "{}"))))
        r.display.read()
        advanceUntilIdle()
        assertEquals(DisplayView(), r.display.view.value)
    }

    @Test
    fun `a failed large text write gives the switch back`() = runTest {
        val r = rig(Server(mapOf("GET /api/display" to display(), "PUT /api/display" to (500 to "{}"))))
        r.display.read()
        advanceUntilIdle()
        r.display.setLargeText(true)
        assertTrue(r.display.view.value.largeText, "the page is its own preview")
        advanceUntilIdle()
        assertFalse(r.display.view.value.largeText)
        assertTrue(r.display.failed.value)
    }

    @Test
    fun `the large text write carries only that key`() = runTest {
        val r = rig(Server(mapOf("GET /api/display" to display(), "PUT /api/display" to display(large = true))))
        r.display.setLargeText(true)
        advanceUntilIdle()
        assertEquals(listOf("PUT /api/display {\"largeText\":true}"), r.server.log.toList())
    }

    // ---- "Energie aan" ----

    @Test
    fun `switching Energie on opens the consent first`() = runTest {
        val r = rig(Server(mapOf("GET /api/functions" to energyOff, "GET /api/energy/consent" to consentNone)))
        r.functions.onForeground()
        advanceUntilIdle()
        r.energy.requestOn()
        advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(), r.energy.flow.value)
        assertEquals(0, r.server.count("PUT /api/functions/energy"), "nothing is switched before the consent")
    }

    @Test
    fun `with the current consent stored the switch turns on at once`() = runTest {
        val r = rig(Server(mapOf("GET /api/functions" to energyOffConsentCurrent, "PUT /api/functions/energy" to energyOn)))
        r.functions.onForeground()
        advanceUntilIdle()
        r.energy.requestOn()
        advanceUntilIdle()
        assertNull(r.energy.flow.value)
        assertEquals(1, r.server.count("PUT /api/functions/energy {\"on\":true}"))
    }

    @Test
    fun `a refused switch shows the consent again`() = runTest {
        val r = rig(
            Server(
                mapOf(
                    "GET /api/functions" to energyOffConsentCurrent,
                    "PUT /api/functions/energy" to (409 to """{"code":"ENERGY_CONSENT_REQUIRED","message":"x"}"""),
                    "GET /api/energy/consent" to consentNone,
                ),
            ),
        )
        r.functions.onForeground()
        advanceUntilIdle()
        r.functions.set(FunctionKey.ENERGY, true)
        advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(), r.energy.flow.value)
        assertEquals(FunctionsResult.ConsentRequired, r.functions.result.value, "not a failure line")
        assertFalse(r.functions.active.value.energy)
    }

    @Test
    fun `agreeing posts the version and then asks the medication question`() = runTest {
        val r = rig(Server(mapOf("GET /api/functions" to energyOff, "GET /api/energy/consent" to consentNone, "POST /api/energy/consent" to consentDone)))
        r.energy.openConsent()
        advanceUntilIdle()
        r.energy.agree()
        advanceUntilIdle()
        assertEquals(EnergyFlow.Medication(), r.energy.flow.value)
        assertEquals(1, r.server.count("POST /api/energy/consent {\"version\":\"energie-2\"}"))
        assertEquals(0, r.server.count("PUT /api/functions/energy"), "the switch waits for the answer")
    }

    @Test
    fun `agreeing posts the version this app was built for`() = runTest {
        // the server's text is newer (energie-3): the app never posts the server's version, it posts its own
        val newer = 200 to Fixtures.adr35EnergyConsentNone.replace("energie-2", "energie-3")
        val r = rig(Server(mapOf("GET /api/functions" to energyOff, "GET /api/energy/consent" to newer, "POST /api/energy/consent" to (400 to """{"code":"CONSENT_VERSION_MISMATCH","status":400}"""))))
        r.energy.openConsent()
        advanceUntilIdle()
        r.energy.agree()
        advanceUntilIdle()
        assertEquals(1, r.server.count("POST /api/energy/consent {\"version\":\"energie-2\"}"))
        assertEquals(0, r.server.count("POST /api/energy/consent {\"version\":\"energie-3\"}"), "never the server's version")
        assertEquals(EnergyFlow.Consent(changed = true), r.energy.flow.value, "the sheet says the terms changed")
    }

    @Test
    fun `agreeing sends no consent read first and posts even when the consent was never read`() = runTest {
        val r = rig(Server(mapOf("POST /api/energy/consent" to consentDone)))
        r.energy.openConsent()
        r.energy.agree()
        advanceUntilIdle()
        assertEquals(1, r.server.count("POST /api/energy/consent {\"version\":\"energie-2\"}"))
        assertEquals(EnergyFlow.Medication(), r.energy.flow.value)
    }

    @Test
    fun `the sheet says the terms changed when the stored consent is an earlier one`() = runTest {
        val outdated = functions(EnergyFunction(on = false, consent = EnergyConsentState.OUTDATED))
        val r = rig(Server(mapOf("GET /api/functions" to outdated, "GET /api/energy/consent" to consentOutdated)))
        r.functions.onForeground()
        advanceUntilIdle()
        r.energy.openConsent()
        advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(changed = true), r.energy.flow.value, "B3: the line shows from the first moment")
    }

    @Test
    fun `a first consent does not say the terms changed`() = runTest {
        val r = rig(Server(mapOf("GET /api/functions" to energyOff, "GET /api/energy/consent" to consentNone)))
        r.functions.onForeground()
        advanceUntilIdle()
        r.energy.openConsent()
        advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(changed = false), r.energy.flow.value)
    }

    @Test
    fun `a stale consent version shows the new text with the changed line`() = runTest {
        val r = rig(Server(mapOf("GET /api/energy/consent" to consentNone, "POST /api/energy/consent" to (400 to """{"code":"CONSENT_VERSION_MISMATCH","message":"x"}"""))))
        r.energy.openConsent()
        advanceUntilIdle()
        r.energy.agree()
        advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(changed = true), r.energy.flow.value)
    }

    @Test
    fun `a failed agree keeps the consent open with a failed line`() = runTest {
        val r = rig(Server(mapOf("GET /api/energy/consent" to consentNone, "POST /api/energy/consent" to (500 to "{}"))))
        r.energy.openConsent()
        advanceUntilIdle()
        r.energy.agree()
        advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(failed = true), r.energy.flow.value)
    }

    @Test
    fun `a failed agree after an earlier consent keeps the changed line and adds the failed line`() = runTest {
        val outdated = functions(EnergyFunction(on = false, consent = EnergyConsentState.OUTDATED))
        val r = rig(Server(mapOf("GET /api/functions" to outdated, "GET /api/energy/consent" to consentOutdated, "POST /api/energy/consent" to (500 to "{}"))))
        r.functions.onForeground()
        advanceUntilIdle()
        r.energy.openConsent()
        advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(changed = true), r.energy.flow.value)
        r.energy.agree()
        advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(changed = true, failed = true), r.energy.flow.value)
    }

    @Test
    fun `Niet nu closes the sheet and changes nothing`() = runTest {
        val r = rig(Server(mapOf("GET /api/energy/consent" to consentNone)))
        r.energy.openConsent()
        advanceUntilIdle()
        r.energy.dismiss()
        assertNull(r.energy.flow.value)
        assertEquals(0, r.server.count("POST"))
        assertEquals(0, r.server.count("PUT"))
    }

    @Test
    fun `answering Ja saves the medication and turns Energie on`() = runTest {
        val r = rig(
            Server(mapOf("GET /api/energy/consent" to consentNone, "POST /api/energy/consent" to consentDone, "PUT /api/energy/settings" to settings(med = "true"), "PUT /api/functions/energy" to energyOn)),
        )
        r.energy.openConsent(); advanceUntilIdle()
        r.energy.agree(); advanceUntilIdle()
        r.energy.answerMedication(true); advanceUntilIdle()
        assertNull(r.energy.flow.value)
        assertEquals(1, r.server.count("PUT /api/energy/settings {\"heartRateMedication\":true}"))
        assertEquals(1, r.server.count("PUT /api/functions/energy {\"on\":true}"))
        assertTrue(r.functions.active.value.energy)
    }

    @Test
    fun `a 409 after the medication answer never closes the sheet and shows the consent again`() = runTest {
        val r = rig(
            Server(
                mapOf(
                    "GET /api/energy/consent" to consentNone, "POST /api/energy/consent" to consentDone, "PUT /api/energy/settings" to settings(med = "false"),
                    "PUT /api/functions/energy" to (409 to """{"code":"ENERGY_CONSENT_REQUIRED","message":"x"}"""),
                ),
            ),
        )
        val seen = mutableListOf<EnergyFlow?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { r.energy.flow.collect { seen += it } }
        r.energy.openConsent(); advanceUntilIdle()
        r.energy.agree(); advanceUntilIdle()
        r.energy.answerMedication(false); advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(), r.energy.flow.value)
        assertEquals(FunctionsResult.ConsentRequired, r.functions.result.value)
        assertTrue(seen.drop(1).none { it == null }, "no moment without a sheet once it opened: $seen")
        assertTrue(seen.contains(EnergyFlow.Medication(busy = true)), "the sheet waits busy for the PUT: $seen")
    }

    // ADR 0048 R26 (#62): the sheet's PUT is refused (409) after a newer switch tap took the result line; its settle still hears ITS outcome.
    @Test
    fun `a 409 of the Energie switch after a newer switch tap took the result line keeps the consent open`() = runTest {
        val r = rig(
            Server(
                mapOf(
                    "GET /api/energy/consent" to consentNone, "POST /api/energy/consent" to consentDone, "PUT /api/energy/settings" to settings(med = "false"),
                    "PUT /api/functions/energy" to (409 to """{"code":"ENERGY_CONSENT_REQUIRED","message":"x"}"""),
                    "PUT /api/functions/food" to energyOn,
                ),
            ),
        )
        r.server.delays["PUT /api/functions/energy"] = 1000
        r.energy.openConsent(); advanceUntilIdle()
        r.energy.agree(); advanceUntilIdle()
        r.energy.answerMedication(false)
        advanceTimeBy(100)
        r.functions.set(FunctionKey.FOOD, false)
        advanceTimeBy(200)
        assertTrue(r.functions.result.value is FunctionsResult.Done, "the newer tap's done line is on show: ${r.functions.result.value}")
        advanceUntilIdle()
        assertEquals(EnergyFlow.Consent(), r.energy.flow.value, "the 409 reopened the consent and the older tap's end did not close it")
    }

    @Test
    fun `Weet ik niet saves null shows the note and Verder turns Energie on`() = runTest {
        val r = rig(
            Server(mapOf("GET /api/energy/consent" to consentNone, "POST /api/energy/consent" to consentDone, "PUT /api/energy/settings" to settings(), "PUT /api/functions/energy" to energyOn)),
        )
        r.energy.openConsent(); advanceUntilIdle()
        r.energy.agree(); advanceUntilIdle()
        r.energy.answerMedication(null); advanceUntilIdle()
        assertEquals(EnergyFlow.Medication(unsure = true), r.energy.flow.value)
        assertEquals(1, r.server.count("PUT /api/energy/settings {\"heartRateMedication\":null}"), "an explicit null clears")
        assertEquals(0, r.server.count("PUT /api/functions/energy"))
        r.energy.continueAfterUnsure(); advanceUntilIdle()
        assertNull(r.energy.flow.value)
        assertEquals(1, r.server.count("PUT /api/functions/energy {\"on\":true}"))
    }

    @Test
    fun `a failed medication save keeps the question with a failed line`() = runTest {
        val r = rig(Server(mapOf("GET /api/energy/consent" to consentNone, "POST /api/energy/consent" to consentDone, "PUT /api/energy/settings" to (500 to "{}"))))
        r.energy.openConsent(); advanceUntilIdle()
        r.energy.agree(); advanceUntilIdle()
        r.energy.answerMedication(false); advanceUntilIdle()
        assertEquals(EnergyFlow.Medication(failed = true), r.energy.flow.value)
        assertEquals(0, r.server.count("PUT /api/functions/energy"))
    }

    // ---- Instellingen > Energie ----

    @Test
    fun `the limit steps by five stays between 5 and 60 and the newest tap wins`() = runTest {
        val r = rig(Server(mapOf("GET /api/energy/settings" to settings(threshold = 25), "PUT /api/energy/settings" to settings(threshold = 35))))
        r.energy.settings.reload(); advanceUntilIdle()
        r.energy.stepLimit(5); r.energy.stepLimit(5)
        assertEquals(35, (r.energy.settings.state.value as LoadState.Data).value.threshold, "the value follows every tap")
        advanceTimeBy(300)
        assertEquals(0, r.server.count("PUT"), "the save waits for the last tap")
        advanceUntilIdle()
        assertEquals(listOf("PUT /api/energy/settings {\"threshold\":35}"), r.server.log.toList().filter { it.startsWith("PUT") }, "one write for two taps")
    }

    @Test
    fun `a tap at the edge moves nothing and says why`() = runTest {
        val r = rig(Server(mapOf("GET /api/energy/settings" to settings(threshold = 60))))
        r.energy.settings.reload(); advanceUntilIdle()
        r.energy.stepLimit(5)
        advanceUntilIdle()
        assertTrue(r.energy.edge.value)
        assertEquals(60, (r.energy.settings.state.value as LoadState.Data).value.threshold)
        assertEquals(0, r.server.count("PUT"))
        r.energy.stepLimit(-5)
        assertFalse(r.energy.edge.value, "a tap that moves clears the line")
    }

    @Test
    fun `a failed limit save puts the old limit back`() = runTest {
        val r = rig(Server(mapOf("GET /api/energy/settings" to settings(threshold = 25), "PUT /api/energy/settings" to (500 to "{}"))))
        r.energy.settings.reload(); advanceUntilIdle()
        r.energy.stepLimit(-5)
        advanceUntilIdle()
        assertEquals(25, (r.energy.settings.state.value as LoadState.Data).value.threshold)
        assertEquals(EnergySection.LIMIT, r.energy.failed.value)
    }

    @Test
    fun `the medication answer in the settings saves at once`() = runTest {
        val r = rig(Server(mapOf("GET /api/energy/settings" to settings(), "PUT /api/energy/settings" to settings(med = "false"))))
        r.energy.settings.reload(); advanceUntilIdle()
        r.energy.setMedication(false)
        advanceUntilIdle()
        assertEquals(false, (r.energy.settings.state.value as LoadState.Data).value.heartRateMedication)
        assertEquals(1, r.server.count("PUT /api/energy/settings {\"heartRateMedication\":false}"))
    }

    // ---- the wipe ----

    @Test
    fun `the wipe needs a second step`() = runTest {
        val r = rig(Server(mapOf("DELETE /api/energy" to (204 to ""), "GET /api/functions" to energyOff, "GET /api/display" to display(), "GET /api/energy/consent" to consentNone, "GET /api/energy/settings" to settings())))
        r.energy.confirmWipe()
        advanceUntilIdle()
        assertEquals(0, r.server.count("DELETE"), "no confirm without the question")
        r.energy.askWipe()
        assertEquals(WipeState.Step.CONFIRM, r.energy.wipe.value.step)
        advanceUntilIdle()
        assertEquals(0, r.server.count("DELETE"), "the first step deletes nothing")
        r.energy.confirmWipe()
        advanceUntilIdle()
        assertEquals(1, r.server.count("DELETE /api/energy"))
        assertEquals(WipeState.Step.DONE, r.energy.wipe.value.step)
        assertTrue(r.server.count("GET /api/functions") >= 1 && r.server.count("GET /api/display") >= 1, "what shows Energie reads again")
    }

    @Test
    fun `Annuleren leaves the wipe question without deleting`() = runTest {
        val r = rig(Server(emptyMap()))
        r.energy.askWipe()
        r.energy.cancelWipe()
        assertEquals(WipeState(), r.energy.wipe.value)
        assertEquals(0, r.server.count("DELETE"))
    }

    @Test
    fun `a wipe a demo server refuses keeps the confirm and reads not available in the demo`() = runTest {
        val r = rig(Server(mapOf("DELETE /api/energy" to (403 to """{"code":"DEMO_READ_ONLY"}"""))))
        r.energy.askWipe()
        r.energy.confirmWipe()
        advanceUntilIdle()
        assertEquals(WipeState(WipeState.Step.CONFIRM, failed = true, refused = true), r.energy.wipe.value)
        assertEquals("Niet beschikbaar in de demo.", dev.opencoach.mobile.text.EnergyText.wipeFailed(true, dev.opencoach.mobile.i18n.Lang.NL))
        assertEquals("Niet gewist. Probeer het opnieuw.", dev.opencoach.mobile.text.EnergyText.wipeFailed(false, dev.opencoach.mobile.i18n.Lang.NL))
    }

    @Test
    fun `a failed wipe keeps the confirm with its failed line`() = runTest {
        val r = rig(Server(mapOf("DELETE /api/energy" to (500 to "{}"))))
        r.energy.askWipe()
        r.energy.confirmWipe()
        advanceUntilIdle()
        assertEquals(WipeState(WipeState.Step.CONFIRM, failed = true), r.energy.wipe.value)
        assertIs<WipeState>(r.energy.wipe.value)
    }
}

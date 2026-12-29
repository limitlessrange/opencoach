package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.api.IntegrationsResponse
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.text.FoodText
import dev.opencoach.mobile.state.CoachNotice
import dev.opencoach.mobile.state.CoachStore
import dev.opencoach.mobile.state.LoadState
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CoachStoreTest {
    private var stored = profile().copy(enabled = false)

    private fun server() = PlanServer { m, p, _, body ->
        when {
            p == "/api/coach/profile" && m == "GET" -> Answer(body = stored.encode())
            p == "/api/coach/profile" && m == "PUT" -> {
                val sent = ApiJson.decodeFromString(CoachProfile.serializer(), body ?: "{}")
                stored = sent
                Answer(body = sent.encode())
            }
            p == "/api/integrations" -> Answer(body = Fixtures.planIntegrations)
            else -> Answer(404, problem("NOT_IN_TEST"))
        }
    }

    private fun TestScope.coach(server: PlanServer) = CoachStore(this, server.api(this), language = { "en" })

    private fun CoachStore.saved(): CoachProfile = assertIs<LoadState.Data<CoachProfile>>(profile.state.value).value

    @Test
    fun `turning the coach on puts the saved profile with enabled and the app language`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.setEnabled(true)
        advanceUntilIdle()
        val sent = ApiJson.decodeFromString(CoachProfile.serializer(), server.seen.single { it.method == "PUT" }.body ?: "")
        assertTrue(sent.enabled)
        assertEquals("en", sent.language)
        assertEquals(stored.goalText, sent.goalText)
        assertEquals(CoachNotice.ON_DONE, coach.notice.value)
        assertTrue(coach.saved().enabled)
    }

    @Test
    fun `turning the coach off needs no confirmation and says so`() = runTest {
        stored = stored.copy(enabled = true)
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.setEnabled(false)
        advanceUntilIdle()
        assertEquals(CoachNotice.OFF_DONE, coach.notice.value)
        assertTrue(!coach.saved().enabled)
    }

    @Test
    fun `a failed opt-in write says not saved and keeps the old state`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "PUT") Answer(500, problem("BOOM")) else base(m, p, q, b) }
        coach.setEnabled(true)
        advanceUntilIdle()
        assertEquals(CoachNotice.FAILED, coach.notice.value)
        assertTrue(!coach.saved().enabled)
    }

    @Test
    fun `saving the form keeps the coach toggle as it was saved`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        var done = false
        coach.save(coach.saved().copy(enabled = true, goalText = "Marathon lopen")) { done = true }
        advanceUntilIdle()
        assertTrue(done)
        assertEquals(CoachNotice.SAVED, coach.notice.value)
        assertTrue(!stored.enabled, "the form never switches the coach")
        assertEquals("Marathon lopen", stored.goalText)
    }

    @Test
    fun `a form that is invalid is not sent`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.save(coach.saved().copy(earliest = "22:00", latestEnd = "21:30"))
        advanceUntilIdle()
        assertEquals(CoachNotice.INVALID, coach.notice.value)
        assertEquals(0, server.count("PUT"))
    }

    @Test
    fun `a 400 INVALID_PROFILE from the server shows the invalid line`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "PUT") Answer(400, problem("INVALID_PROFILE")) else base(m, p, q, b) }
        coach.save(coach.saved().copy(goalText = "x"))
        advanceUntilIdle()
        assertEquals(CoachNotice.INVALID, coach.notice.value)
    }

    @Test
    fun `the form draft is dirty only while it differs and Opslaan saves it and ends the edit`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.beginEdit()
        assertTrue(!coach.dirty.value)
        coach.updateDraft(coach.saved().copy(goalText = "Marathon"))
        assertTrue(coach.dirty.value, "an edited form must block the sheet from being dragged away")
        coach.updateDraft(coach.saved())
        assertTrue(!coach.dirty.value)
        coach.updateDraft(coach.saved().copy(goalText = "Marathon"))
        var done = false
        coach.saveDraft { done = true }
        advanceUntilIdle()
        assertTrue(done)
        assertTrue(coach.draft.value == null && !coach.dirty.value)
        assertEquals("Marathon", stored.goalText)
    }

    @Test
    fun `the weight pace is read from the profile and saved with it`() = runTest {
        stored = stored.copy(weightPaceKgPerWeek = 0.5)
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        assertEquals(0.5, coach.saved().weightPaceKgPerWeek)
        coach.beginEdit()
        coach.updateDraft(coach.saved().copy(weightPaceKgPerWeek = 0.25))
        assertTrue(coach.dirty.value)
        coach.saveDraft()
        advanceUntilIdle()
        val body = server.seen.single { it.method == "PUT" }.body ?: ""
        assertTrue(body.contains("\"weightPaceKgPerWeek\":0.25"), body)
        assertEquals(0.25, stored.weightPaceKgPerWeek)
    }

    @Test
    fun `the carb guide is a draft change saved with Opslaan and sent as carbGuide`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        assertTrue(!coach.saved().carbGuide)
        coach.beginEdit()
        coach.updateDraft(coach.saved().copy(carbGuide = true))
        assertTrue(coach.dirty.value)
        // Nothing is sent until Opslaan.
        assertTrue(server.seen.none { it.method == "PUT" })
        coach.saveDraft()
        advanceUntilIdle()
        val body = server.seen.single { it.method == "PUT" }.body ?: ""
        assertTrue(body.contains("\"carbGuide\":true"), body)
        assertTrue(stored.carbGuide)
        assertTrue(coach.saved().carbGuide)
    }

    @Test
    fun `a saved profile without the carb switch sends it unchanged as false and one with it sends true`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.setEnabled(true)
        advanceUntilIdle()
        assertTrue(server.seen.single { it.method == "PUT" }.body.orEmpty().contains("\"carbGuide\":false"))
        stored = profile(Fixtures.planProfileCarb)
        coach.reload()
        advanceUntilIdle()
        assertTrue(coach.saved().carbGuide)
        coach.setEnabled(false)
        advanceUntilIdle()
        val puts = server.seen.filter { it.method == "PUT" }
        assertEquals(2, puts.size)
        assertTrue(puts.last().body.orEmpty().contains("\"carbGuide\":true"), puts.last().body)
    }

    private fun TestScope.saveWith(change: (CoachProfile) -> CoachProfile, from: String = Fixtures.planProfile): String {
        stored = profile(from)
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.beginEdit()
        coach.updateDraft(change(coach.saved()))
        coach.saveDraft()
        advanceUntilIdle()
        return server.seen.single { it.method == "PUT" }.body.orEmpty()
    }

    @Test
    fun `saving the form sends the weigh days sorted and an empty list clears the plan`() = runTest {
        val body = saveWith({ it.copy(weighDays = dev.opencoach.mobile.text.WeighText.toggle(dev.opencoach.mobile.text.WeighText.toggle(it.weighDays, 5), 1)) })
        assertTrue(body.contains("\"weighDays\":[1,5]"), body)
        assertEquals(listOf(1, 5), stored.weighDays)
        val cleared = saveWith({ it.copy(weighDays = emptyList()) }, Fixtures.planProfileWeigh)
        assertTrue(cleared.contains("\"weighDays\":[]"), "an empty list is sent, so the plan is cleared: $cleared")
        assertEquals(emptyList(), stored.weighDays)
    }

    @Test
    fun `choosing Houden sends the direction HOLD with a pace of zero`() = runTest {
        val body = saveWith({ FoodText.withDirection(it, WeightDirection.HOLD) })
        assertTrue(body.contains("\"weightDirection\":\"HOLD\""), body)
        assertTrue(body.contains("\"weightPaceKgPerWeek\":0.0"), body)
        assertEquals(WeightDirection.HOLD, stored.weightDirection)
        assertEquals(0.0, stored.weightPaceKgPerWeek)
    }

    @Test
    fun `choosing Aankomen sends the direction GAIN with its default pace of a quarter kilo`() = runTest {
        val body = saveWith({ FoodText.withDirection(it.copy(weightPaceKgPerWeek = 0.75), WeightDirection.GAIN) })
        assertTrue(body.contains("\"weightDirection\":\"GAIN\""), body)
        assertTrue(body.contains("\"weightPaceKgPerWeek\":0.25"), body)
    }

    @Test
    fun `choosing Aankomen keeps a stored pace that GAIN offers`() = runTest {
        val body = saveWith({ FoodText.withDirection(it.copy(weightPaceKgPerWeek = 0.5), WeightDirection.GAIN) })
        assertTrue(body.contains("\"weightDirection\":\"GAIN\""), body)
        assertTrue(body.contains("\"weightPaceKgPerWeek\":0.5"), body)
    }

    @Test
    fun `an unknown direction with a pace goes back as LOSE`() = runTest {
        val body = saveWith({ it.copy(weightDirection = WeightDirection.UNKNOWN, weightPaceKgPerWeek = 0.5) })
        assertTrue(body.contains("\"weightDirection\":\"LOSE\""), body)
    }

    @Test
    fun `choosing Afvallen from Houden sends LOSE with the default pace of half a kilo and a chosen pace goes along`() = runTest {
        val body = saveWith({ FoodText.withDirection(it, WeightDirection.LOSE) }, Fixtures.planProfileHold)
        assertTrue(body.contains("\"weightDirection\":\"LOSE\""), body)
        assertTrue(body.contains("\"weightPaceKgPerWeek\":0.5"), body)
        val picked = saveWith({ FoodText.withDirection(it, WeightDirection.LOSE).copy(weightPaceKgPerWeek = 0.75) }, Fixtures.planProfileHold)
        assertTrue(picked.contains("\"weightPaceKgPerWeek\":0.75"), picked)
    }

    @Test
    fun `a profile that chose nothing keeps the direction as an explicit null in the PUT`() = runTest {
        val body = saveWith({ it.copy(goalText = "Anders") }, Fixtures.planProfileUnset)
        assertTrue(body.contains("\"weightDirection\":null"), body)
        assertTrue(body.contains("\"weightPaceKgPerWeek\":0.0"), body)
    }

    @Test
    fun `a direction this app does not know goes back as not chosen`() = runTest {
        val body = saveWith({ it.copy(weightDirection = WeightDirection.UNKNOWN, weightPaceKgPerWeek = 0.0) })
        assertTrue(body.contains("\"weightDirection\":null"), body)
    }

    @Test
    fun `tapping the direction already chosen keeps the pace and another direction starts at its default`() {
        val lose = profile(Fixtures.planProfile).copy(weightPaceKgPerWeek = 0.75)
        assertEquals(0.75, FoodText.withDirection(lose, WeightDirection.LOSE).weightPaceKgPerWeek)
        // 0.75 is no GAIN pace, so GAIN starts at its default; 0.5 is one, so it stays (server and web).
        assertEquals(0.25, FoodText.withDirection(lose, WeightDirection.GAIN).weightPaceKgPerWeek)
        assertEquals(0.5, FoodText.withDirection(lose.copy(weightPaceKgPerWeek = 0.5), WeightDirection.GAIN).weightPaceKgPerWeek)
        assertEquals(0.0, FoodText.withDirection(lose, WeightDirection.HOLD).weightPaceKgPerWeek)
        assertEquals(0.5, FoodText.withDirection(lose.copy(weightDirection = null, weightPaceKgPerWeek = 0.0), WeightDirection.LOSE).weightPaceKgPerWeek)
    }

    @Test
    fun `a double tap on Opslaan sends one PUT and runs onSaved once`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.beginEdit()
        coach.updateDraft(coach.saved().copy(goalText = "Marathon"))
        var saved = 0
        coach.saveDraft { saved++ }
        coach.saveDraft { saved++ }
        assertTrue(coach.saving.value)
        advanceUntilIdle()
        assertEquals(1, server.count("PUT"))
        assertEquals(1, saved)
        assertTrue(!coach.saving.value)
    }

    @Test
    fun `a Streefgewicht that is not a number blocks the save instead of clearing the goal`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.beginEdit()
        coach.updateDraft(coach.saved().copy(weightGoalKg = null))
        coach.setWeightInvalid(true)
        coach.saveDraft()
        advanceUntilIdle()
        assertEquals(CoachNotice.WEIGHT_INVALID, coach.notice.value)
        assertEquals(0, server.count("PUT"))
        assertEquals(80.0, stored.weightGoalKg)
    }

    @Test
    fun `the opt-in reports success only after the write and not when it fails`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        var done = 0
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "PUT") Answer(500, problem("BOOM")) else base(m, p, q, b) }
        coach.setEnabled(true) { done++ }
        advanceUntilIdle()
        assertEquals(0, done, "the sheet stays open when the write failed")
        assertEquals(CoachNotice.FAILED, coach.notice.value)
        server.handler = base
        coach.setEnabled(true) { done++ }
        advanceUntilIdle()
        assertEquals(1, done)
    }

    // ---- #329: "Opnieuw" beside "Niet opgeslagen" repeats the save that failed ----

    @Test
    fun `turning the coach off that failed is sent again once by its Opnieuw`() = runTest {
        stored = stored.copy(enabled = true)
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        val base = server.handler
        server.handler = { m, p, q, b -> if (m == "PUT") Answer(500, problem("BOOM")) else base(m, p, q, b) }
        coach.setEnabled(false)
        advanceUntilIdle()
        assertEquals(CoachNotice.FAILED, coach.notice.value)
        val again = assertNotNull(coach.again.value)
        server.handler = base
        val puts = server.seen.count { it.method == "PUT" }
        again()
        assertNull(coach.notice.value, "the line goes with the tap")
        assertNull(coach.again.value, "so a second tap finds nothing")
        advanceUntilIdle()
        assertEquals(puts + 1, server.seen.count { it.method == "PUT" })
        assertTrue(!coach.saved().enabled)
        assertEquals(CoachNotice.OFF_DONE, coach.notice.value)
    }

    @Test
    fun `a removal that failed can be repeated and one that fails again can be repeated again`() = runTest {
        val server = server()
        val coach = coach(server)
        val base = server.handler
        coach.removeModel()
        advanceUntilIdle()
        val first = server.seen.count { it.method == "DELETE" }
        assertNotNull(coach.again.value)()
        advanceUntilIdle()
        assertEquals(CoachNotice.FAILED, coach.notice.value)
        assertEquals(first + 1, server.seen.count { it.method == "DELETE" })
        server.handler = { m, p, q, b -> if (m == "DELETE") Answer(204, "") else base(m, p, q, b) }
        assertNotNull(coach.again.value)()
        advanceUntilIdle()
        assertEquals(first + 2, server.seen.count { it.method == "DELETE" })
        assertNull(coach.notice.value)
    }

    @Test
    fun `turning the coach on and the form offer no Opnieuw`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        val base = server.handler
        coach.removeModel()
        advanceUntilIdle()
        assertNotNull(coach.again.value, "an older failure left one")
        server.handler = { m, p, q, b -> if (m == "PUT") Answer(500, problem("BOOM")) else base(m, p, q, b) }
        coach.setEnabled(true)
        advanceUntilIdle()
        assertEquals(CoachNotice.FAILED, coach.notice.value)
        assertNull(coach.again.value, "the coach goes on only through the sheet that says what goes along")
        coach.save(coach.saved().copy(goalText = "Marathon"))
        advanceUntilIdle()
        assertEquals(CoachNotice.FAILED, coach.notice.value)
        assertNull(coach.again.value, "Opslaan stands in the form's bar")
    }

    @Test
    fun `Annuleren drops the draft without a write`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.reload()
        advanceUntilIdle()
        coach.beginEdit()
        coach.updateDraft(coach.saved().copy(goalText = "x"))
        coach.endEdit()
        advanceUntilIdle()
        assertTrue(coach.draft.value == null && !coach.dirty.value)
        assertEquals(0, server.count("PUT"))
    }

    @Test
    fun `the integrations are read as status only`() = runTest {
        val server = server()
        val coach = coach(server)
        coach.integrations.reload()
        advanceUntilIdle()
        val i = assertIs<LoadState.Data<IntegrationsResponse>>(coach.integrations.state.value).value
        assertEquals(2, i.calendar.feeds.size)
        assertEquals(124, i.mealie.recipeCount)
        assertEquals(listOf("GET /api/integrations"), server.seen.map { it.toString() })
    }
}

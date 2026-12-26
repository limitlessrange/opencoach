package dev.opencoach.mobile

import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.state.LoadState
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * ADR 0048 R35 (#292): the goal sentence is the server's, so a save that changes it (the profile's goal weight or direction, a weigh-in)
 * reads `GET /api/weight` again: the one weight loader (`plan.weight`) feeds Vandaag, the weight page, the week row and Settings, so one
 * read refreshes them all, also when they are still in memory. The first answer is the beyond-goal body, every later one the to-goal body.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WeightGoalRereadTest {
    private class World {
        var weightReads = 0
        var refusal: Answer? = null
        val server = PlanServer { method, path, _, _ ->
            when {
                method == "GET" && path == "/api/weight" -> Answer(body = if (weightReads++ == 0) Fixtures.adr48WeightBeyondGoal else Fixtures.adr48WeightToGoal)
                method == "PUT" && path == "/api/coach/profile" -> refusal ?: Answer(body = Fixtures.planProfile)
                method == "PUT" && path.startsWith("/api/weight/manual/") -> Answer(body = Fixtures.adr48WeightToGoal)
                else -> Answer(404, "{}")
            }
        }
    }

    private fun TestScope.stores(w: World): AppStores {
        val s = AppStores(this, w.server.api(this))
        s.plan.weight.reload()
        advanceUntilIdle()
        return s
    }

    private fun AppStores.shown(): WeightResponse = assertIs<LoadState.Data<WeightResponse>>(plan.weight.state.value).value

    @Test
    fun `the first read is the beyond-goal body and a later read replaces it`() = runTest {
        val w = World()
        val s = stores(w)
        assertEquals(true, s.shown().goalReached)
        assertEquals(0.6, s.shown().toGoalKg)
        s.plan.weight.reload()
        advanceUntilIdle()
        assertEquals(false, s.shown().goalReached)
        assertEquals(4.1, s.shown().toGoalKg)
    }

    @Test
    fun `saving the profile reads the weight again`() = runTest {
        val w = World()
        val s = stores(w)
        s.coach.profile.set(profile())
        s.coach.save(profile())
        advanceUntilIdle()
        assertEquals(2, w.server.count("GET /api/weight"), "one read to start and one after the save")
        assertEquals(4.1, s.shown().toGoalKg, "the page behind shows the new sentence")
    }

    @Test
    fun `choosing a direction on the track reads the weight again`() = runTest {
        val w = World()
        val s = stores(w)
        s.coach.profile.set(profile())
        s.onboarding.chooseDirection(WeightDirection.GAIN)
        advanceUntilIdle()
        assertEquals(1, w.server.count("PUT /api/coach/profile"))
        assertEquals(2, w.server.count("GET /api/weight"), "the server judges goalReached by the direction")
        assertEquals(4.1, s.shown().toGoalKg)
    }

    @Test
    fun `a direction the server refuses goes back and reads no weight`() = runTest {
        val w = World()
        w.refusal = Answer(403, """{"code":"DEMO_READ_ONLY"}""")
        val s = stores(w)
        s.coach.profile.set(profile())
        val before = s.onboarding.direction.value
        s.onboarding.chooseDirection(WeightDirection.GAIN)
        advanceUntilIdle()
        assertEquals(1, w.server.count("GET /api/weight"), "nothing was saved, the sentence is still right")
        assertEquals(before, s.onboarding.direction.value)
        assertEquals(true, s.onboarding.directionFailed.value)
    }

    @Test
    fun `saving a weigh-in reads the weight again`() = runTest {
        val w = World()
        val s = stores(w)
        val entry = s.manual.weightEntry()
        entry.setKg("94,1")
        entry.save()
        advanceUntilIdle()
        assertEquals(1, w.server.count("PUT /api/weight/manual/"))
        assertEquals(2, w.server.count("GET /api/weight"), "one read to start and one after the weigh-in")
        assertEquals(4.1, s.shown().toGoalKg)
    }
}

package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.ChatMessage
import dev.garmincoach.mobile.api.ItemStatus
import dev.garmincoach.mobile.api.PlannedWorkout
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.api.WeekView
import dev.garmincoach.mobile.state.AppStores
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.PlanStore
import dev.garmincoach.mobile.text.PlanText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0025 A15: one-day changes without a plan (items with an `occurrenceId` and no plan row id). */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlanOccurrenceTest {
    // A week without a plan that still lists its fixed session and a one-day extra (synthetic).
    private val noPlanWeek = """{"week":"2026-W49","from":"2026-11-30","to":"2026-12-06","view":"NONE","accepted":null,"draft":null,
        "days":[{"date":"2026-12-01","busy":[],"allDayBusy":false,"meals":[],"checkinEnergy":null,"callLevel":null,"workouts":[
          {"id":-29935890,"kind":"BASKETBALL","title":"Basketbal","intensity":"HARD","start":"19:30","minutes":90,"why":null,"status":"SKIPPED","statusManual":true,"adjustedBy":[],"activityId":null,"fixed":true,"workoutId":null,"occurrenceId":"fx:2026-12-01:19:30"},
          {"id":-1000000000007,"kind":"RUN","title":"Duurloop","intensity":"EASY","start":"16:30","minutes":45,"why":null,"status":"PLANNED","statusManual":false,"adjustedBy":[],"activityId":null,"fixed":false,"workoutId":null,"occurrenceId":"ov:7"}]}],
        "proposals":[],"acceptedToday":[
          {"id":-1000000000007,"kind":"RUN","title":"Duurloop","intensity":"EASY","start":"16:30","minutes":45,"why":null,"status":"PLANNED","statusManual":false,"adjustedBy":[],"activityId":null,"fixed":false,"workoutId":null,"occurrenceId":"ov:7"}],
        "coach":{"available":true,"enabled":true,"providerName":"Gemini"}}"""

    private fun decoded(): WeekResponse = ApiJson.decodeFromString(WeekResponse.serializer(), noPlanWeek)

    private fun TestScope.store(server: PlanServer) = PlanStore(this, server.api(this), today = { "2026-12-01" }, language = { "nl" })

    private fun PlanServer.serving(onPatch: (path: String) -> Answer) {
        handler = { method, path, _, _ ->
            when {
                method == "GET" && path == "/api/week" -> Answer(body = noPlanWeek)
                method == "PATCH" -> onPatch(path)
                else -> Answer(404, problem("NOT_IN_TEST"))
            }
        }
    }

    @Test
    fun `a week without a plan decodes its items with a null id and an occurrence id`() {
        val w = decoded()
        assertEquals(WeekView.NONE, w.view)
        val fixed = w.days.single().workouts.first()
        assertEquals(-29935890L, fixed.id)
        assertEquals("fx:2026-12-01:19:30", fixed.occurrenceId)
        assertEquals(ItemStatus.SKIPPED, fixed.status)
        assertEquals(-1000000000007L, w.acceptedToday.single().id)
    }

    @Test
    fun `a plan row decodes without an occurrence id`() {
        val row = ApiJson.decodeFromString(PlannedWorkout.serializer(), """{"id":81,"start":"19:30","minutes":60,"occurrenceId":null}""")
        assertEquals(81L, row.id)
        assertNull(row.occurrenceId)
        val absent = ApiJson.decodeFromString(PlannedWorkout.serializer(), """{"id":82,"start":"19:30","minutes":60}""")
        assertNull(absent.occurrenceId)
    }

    @Test
    fun `a status tap on an occurrence patches the encoded occurrence path and reads the week again`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving { Answer(body = ApiJson.encodeToString(PlannedWorkout.serializer(), decoded().acceptedToday.single().copy(status = ItemStatus.DONE))) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        val before = server.count("GET /api/week")
        store.setStatus(decoded().acceptedToday.single(), ItemStatus.DONE)
        advanceUntilIdle()
        val patch = server.seen.last { it.method == "PATCH" }
        assertEquals("/api/week/occurrences/ov%3A7", patch.path)
        assertEquals("""{"status":"DONE"}""", patch.body)
        assertTrue(patch.origin != null, "the write carries the Origin header")
        assertEquals(before + 1, server.count("GET /api/week"))
        assertTrue(store.statusFailed.value.isEmpty())
    }

    @Test
    fun `the colons of a fixed occurrence are encoded in the path`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving { Answer(body = ApiJson.encodeToString(PlannedWorkout.serializer(), decoded().days.single().workouts.first())) }
        val store = store(server)
        store.setStatus(decoded().days.single().workouts.first(), ItemStatus.PLANNED)
        advanceUntilIdle()
        assertEquals("/api/week/occurrences/fx%3A2026-12-01%3A19%3A30", server.seen.last { it.method == "PATCH" }.path)
    }

    @Test
    fun `a failed occurrence tap is marked by its occurrence id and a retry clears it`() = runTest {
        var fail = true
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving { if (fail) Answer(500, problem("BOOM")) else Answer(body = ApiJson.encodeToString(PlannedWorkout.serializer(), decoded().acceptedToday.single())) }
        val store = store(server)
        val item = decoded().acceptedToday.single()
        store.setStatus(item, ItemStatus.SKIPPED)
        advanceUntilIdle()
        assertEquals(mapOf(-1000000000007L to ItemStatus.SKIPPED), store.statusFailed.value)
        fail = false
        store.setStatus(item, ItemStatus.SKIPPED)
        advanceUntilIdle()
        assertTrue(store.statusFailed.value.isEmpty())
    }

    @Test
    fun `today has a planned session only while an accepted item is not skipped`() {
        val item = decoded().acceptedToday.single()
        assertTrue(PlanText.hasPlannedSession(listOf(item)))
        assertTrue(!PlanText.hasPlannedSession(listOf(item.copy(status = ItemStatus.SKIPPED))))
        assertTrue(PlanText.hasPlannedSession(listOf(item.copy(status = ItemStatus.SKIPPED), item.copy(status = ItemStatus.DONE))))
        assertTrue(!PlanText.hasPlannedSession(emptyList()))
    }

    @Test
    fun `a plan row patches the workouts path`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving { Answer(body = ApiJson.encodeToString(PlannedWorkout.serializer(), PlannedWorkout(id = 81, start = "19:30", minutes = 60))) }
        val store = store(server)
        store.setStatus(PlannedWorkout(id = 81, start = "19:30", minutes = 60), ItemStatus.DONE)
        advanceUntilIdle()
        assertEquals(listOf("/api/week/workouts/81"), server.seen.filter { it.method == "PATCH" }.map { it.path })
    }

    @Test
    fun `the workout card tokens workouts week and today all re-read what they name`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(404, "{}") }
        val stores = AppStores(this, server.api(this), { "2026-12-01" }, { "nl" })
        stores.refreshFor("workouts")
        stores.refreshFor("week")
        stores.refreshFor("today")
        advanceUntilIdle()
        assertTrue(server.count("GET /api/workouts/templates") >= 1, "workouts")
        assertTrue(server.count("GET /api/week") >= 1, "week")
        assertTrue(server.count("GET /api/home") >= 1, "today")
    }

    @Test
    fun `a coach card keeps the server schedule line among its lines`() {
        val m = ApiJson.decodeFromString(
            ChatMessage.serializer(),
            """{"id":1,"role":"COACH","text":"x","actions":[{"id":3,"kind":"WORKOUT_NEW","status":"OPEN","title":"Duurloop","lines":["Rustig, 45 min","vandaag 16:30"],
               "confirmLabel":"Zet erin","dismissLabel":"Laat maar","refresh":["workouts","week","today"]}]}""",
        )
        val card = m.actions.single()
        assertEquals(listOf("Rustig, 45 min", "vandaag 16:30"), card.lines)
        assertEquals(listOf("workouts", "week", "today"), card.refresh)
    }

    @Test
    fun `an occurrence item has Gepland and Overgeslagen on a future day and all three up to today`() {
        val item = decoded().days.single().workouts.first()
        val three = listOf(ItemStatus.PLANNED, ItemStatus.DONE, ItemStatus.SKIPPED)
        assertEquals(listOf(ItemStatus.PLANNED, ItemStatus.SKIPPED), PlanText.statusOptions(item, "2026-12-03", "2026-12-01", acceptedPlan = false))
        assertEquals(three, PlanText.statusOptions(item, "2026-12-01", "2026-12-01", acceptedPlan = false))
        assertEquals(three, PlanText.statusOptions(item, "2026-11-30", "2026-12-01", acceptedPlan = false))
        assertTrue(PlanText.statusOptions(item.copy(activityId = 5), "2026-12-01", "2026-12-01", acceptedPlan = false).isEmpty())
    }

    @Test
    fun `a plan row keeps its track rule with no track on a future day`() {
        val row = PlannedWorkout(id = 81, start = "19:30", minutes = 60)
        val three = listOf(ItemStatus.PLANNED, ItemStatus.DONE, ItemStatus.SKIPPED)
        assertEquals(three, PlanText.statusOptions(row, "2026-12-01", "2026-12-01", acceptedPlan = true))
        assertTrue(PlanText.statusOptions(row, "2026-12-03", "2026-12-01", acceptedPlan = true).isEmpty())
        assertTrue(PlanText.statusOptions(row, "2026-12-01", "2026-12-01", acceptedPlan = false).isEmpty())
    }

    @Test
    fun `occurrence items in the loaded week have distinct negative ids`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer() }
        server.serving { Answer(404, problem("NOT_IN_TEST")) }
        val store = store(server)
        store.thisWeek.reload()
        advanceUntilIdle()
        val w = assertIs<LoadState.Data<WeekResponse>>(store.thisWeek.state.value).value
        assertEquals(listOf(-29935890L, -1000000000007L), w.days.single().workouts.map { it.id })
    }
}

package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachFocusList
import dev.garmincoach.mobile.api.CoachProfile
import dev.garmincoach.mobile.api.FixedSession
import dev.garmincoach.mobile.api.FocusStatus
import dev.garmincoach.mobile.api.PlannedWorkout
import dev.garmincoach.mobile.api.TemplateKind
import dev.garmincoach.mobile.api.WorkoutStep
import dev.garmincoach.mobile.api.WorkoutTemplate
import dev.garmincoach.mobile.api.WorkoutTemplates
import dev.garmincoach.mobile.api.Weekday
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.state.AppStores
import dev.garmincoach.mobile.state.ChatStore
import dev.garmincoach.mobile.state.DoseField
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.WorkoutDraft
import dev.garmincoach.mobile.state.WorkoutStore
import dev.garmincoach.mobile.state.doseField
import dev.garmincoach.mobile.state.invalidWorkoutField
import dev.garmincoach.mobile.state.withDose
import dev.garmincoach.mobile.text.BuilderText
import dev.garmincoach.mobile.text.PlanText
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0026: the workout DTOs, the dose text, the PATCH payloads, the store, and the fixed session `workoutId` that a profile save keeps. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BuilderTest {
    private val template: WorkoutTemplate = ApiJson.decodeFromString(WorkoutTemplate.serializer(), Fixtures.adr26WorkoutTemplate)

    private fun step(over: WorkoutStep.() -> WorkoutStep = { this }) =
        WorkoutStep(exerciseId = null, name = "Eigen oefening", sets = 3, reps = 10, restSeconds = 45, why = "Omdat het helpt.").over()

    private fun TestScope.store(server: PlanServer, lang: String = "nl") = WorkoutStore(this, server.api(this), { lang })

    // ---- DTOs ----

    @Test
    fun `the workout of the contract decodes with its focus its schedule and library and own steps`() {
        assertEquals(1L, template.id)
        assertEquals(TemplateKind.MOBILITY, template.kind)
        assertEquals(1L, template.focus?.id)
        assertEquals("Stijve schouders en heupen", template.focus?.topic)
        assertEquals(listOf(3 to "18:30", 5 to "18:30"), template.schedule.map { it.weekday.iso to it.start })
        val (library, own) = template.steps
        assertTrue(library.library)
        assertEquals(2, library.photos)
        assertEquals(2, library.instructions?.size)
        assertEquals(20, library.holdSeconds)
        assertFalse(own.library)
        assertNull(own.exerciseId)
        assertEquals("Sta met je rug tegen de muur en schuif je armen langzaam omhoog.", own.how)
    }

    @Test
    fun `the list of workouts and the focus list decode and a closed focus has its outcome`() {
        val list = ApiJson.decodeFromString(WorkoutTemplates.serializer(), Fixtures.adr26WorkoutTemplates)
        assertEquals(listOf(1L, 2L), list.workouts.map { it.id })
        assertNull(list.workouts[1].focus)
        assertEquals(20.0, list.workouts[1].steps.single().weightKg)
        val focus = ApiJson.decodeFromString(CoachFocusList.serializer(), Fixtures.adr26CoachFocus).focus
        assertEquals(listOf(FocusStatus.ACTIVE, FocusStatus.CLOSED), focus.map { it.status })
        assertNull(focus[0].outcome)
        assertEquals("Knie is rustig; kracht blijft in de week.", focus[1].outcome)
    }

    @Test
    fun `an unknown kind and an unknown focus status decode to UNKNOWN`() {
        val w = ApiJson.decodeFromString(WorkoutTemplate.serializer(), """{"id":3,"name":"X","kind":"TELEPORT","minutes":10,"steps":[]}""")
        assertEquals(TemplateKind.UNKNOWN, w.kind)
        val f = ApiJson.decodeFromString(CoachFocusList.serializer(), """{"focus":[{"id":1,"topic":"t","status":"PAUSED"}]}""")
        assertEquals(FocusStatus.UNKNOWN, f.focus.single().status)
    }

    @Test
    fun `a planned workout and a fixed session carry a workoutId that may be absent`() {
        val planned = ApiJson.decodeFromString(PlannedWorkout.serializer(), """{"id":81,"start":"18:30","minutes":25,"workoutId":7}""")
        assertEquals(7L, planned.workoutId)
        assertNull(ApiJson.decodeFromString(PlannedWorkout.serializer(), """{"id":82,"start":"18:30","minutes":25}""").workoutId)
        val session = ApiJson.decodeFromString(FixedSession.serializer(), """{"weekday":"WEDNESDAY","start":"18:30","minutes":25,"workoutId":7}""")
        assertEquals(7L, session.workoutId)
    }

    // ---- dose text (the web's doseText) ----

    @Test
    fun `the dose of reps is sets times reps`() = assertEquals("3 × 10", BuilderText.dose(step(), Lang.NL))

    @Test
    fun `the dose of a hold is sets times seconds and per side is appended`() {
        val hold = step { copy(reps = null, holdSeconds = 30, perSide = true) }
        assertEquals("3 × 30 s per kant", BuilderText.dose(hold, Lang.NL))
        assertEquals("3 × 30 s per side", BuilderText.dose(hold, Lang.EN))
    }

    @Test
    fun `the dose of a duration is whole minutes or seconds and gets the sets in front when there are several`() {
        assertEquals("2 min", BuilderText.dose(step { copy(reps = null, durationSeconds = 120, sets = 1) }, Lang.NL))
        assertEquals("90 s", BuilderText.dose(step { copy(reps = null, durationSeconds = 90, sets = 1) }, Lang.NL))
        assertEquals("3 × 2 min", BuilderText.dose(step { copy(reps = null, durationSeconds = 120) }, Lang.NL))
        assertEquals("2 × 90 s", BuilderText.dose(step { copy(reps = null, durationSeconds = 90, sets = 2) }, Lang.EN))
    }

    @Test
    fun `the dose adds the weight after a middle dot in the number format of the language`() {
        assertEquals("3 × 10 · 20 kg", BuilderText.dose(step { copy(weightKg = 20.0) }, Lang.NL))
        assertEquals("3 × 10 · 22,5 kg", BuilderText.dose(step { copy(weightKg = 22.5) }, Lang.NL))
        assertEquals("3 × 10 · 22.5 kg", BuilderText.dose(step { copy(weightKg = 22.5) }, Lang.EN))
        assertEquals("3 × 10 per kant · 12 kg", BuilderText.dose(step { copy(perSide = true, weightKg = 12.0) }, Lang.NL))
    }

    @Test
    fun `a step that loads an open spot says so with the part word and a plain step does not`() {
        val loading = ApiJson.decodeFromString(WorkoutStep.serializer(), """{"exerciseId":"Goblet_Squat","name":"Goblet squat","sets":3,"reps":10,"why":"x","loadsSpot":"linkerknie"}""")
        assertEquals("linkerknie", loading.loadsSpot)
        assertEquals("Belast je linkerknie. Vraag de coach om een alternatief.", BuilderText.loadsSpot(loading, Lang.NL))
        assertEquals("Loads your linkerknie. Ask the coach for an alternative.", BuilderText.loadsSpot(loading, Lang.EN))
        assertNull(BuilderText.loadsSpot(step(), Lang.NL))
        assertNull(BuilderText.loadsSpot(loading.copy(loadsSpot = null), Lang.NL))
    }

    @Test
    fun `the photo paths are the library endpoint with at most two for a library step and none for an own step`() {
        val library = ApiJson.decodeFromString(WorkoutStep.serializer(), """{"exerciseId":"Worlds Greatest","name":"x","sets":1,"reps":1,"photos":5}""")
        assertEquals(listOf("/api/exercises/Worlds%20Greatest/photos/0", "/api/exercises/Worlds%20Greatest/photos/1"), BuilderText.photoPaths(library))
        assertEquals(emptyList(), BuilderText.photoPaths(step { copy(photos = 2) }))
    }

    @Test
    fun `the rest line is absent at zero and the schedule reads in week order`() {
        assertEquals("45 s rust", BuilderText.rest(step(), Lang.NL))
        assertEquals("45 s rest", BuilderText.rest(step(), Lang.EN))
        assertNull(BuilderText.rest(step { copy(restSeconds = 0) }, Lang.NL))
        assertEquals("wo 18:30, vr 18:30", BuilderText.schedule(template.schedule.reversed(), Lang.NL))
        assertEquals("wed 18:30, fri 18:30", BuilderText.schedule(template.schedule.reversed(), Lang.EN), "lower-case in English too, as the server's cards")
        assertNull(BuilderText.schedule(emptyList(), Lang.NL))
    }

    @Test
    fun `the page sub line has the minutes and the focus the ask text names the workout`() {
        assertEquals("25 min · Voor: Stijve schouders en heupen", BuilderText.sub(template, template.focus?.topic, Lang.NL))
        assertEquals(PlanText.minutes(25, Lang.NL), BuilderText.sub(template, null, Lang.NL))
        assertEquals("Kun je mijn workout \"Heupen los\" aanpassen?", BuilderText.askCoachText("Heupen los", Lang.NL))
        assertEquals("Could you change my workout \"Hips\"?", BuilderText.askCoachText("Hips", Lang.EN))
    }

    // ---- editing rules ----

    @Test
    fun `a step is edited in the field it has and the draft follows the server limits`() {
        val hold = step { copy(reps = null, holdSeconds = 30) }
        assertEquals(DoseField.HOLD, hold.doseField)
        assertEquals(45, hold.withDose(45).holdSeconds)
        assertNull(hold.withDose(45).reps)
        val draft = WorkoutDraft("Heupen", listOf(step(), hold))
        assertTrue(draft.valid)
        assertFalse(draft.withStep(0, step { copy(sets = 11) }).valid)
        assertFalse(draft.withStep(1, hold.withDose(4)).valid)
        assertFalse(draft.withStep(0, step { copy(reps = 101) }).valid)
        assertFalse(draft.withName("  ").valid)
        assertFalse(draft.withName("x".repeat(81)).valid)
    }

    @Test
    fun `reordering moves a step by one and stops at the ends and the last step cannot be removed`() {
        val a = step { copy(name = "A") }
        val b = step { copy(name = "B") }
        val c = step { copy(name = "C") }
        val draft = WorkoutDraft("W", listOf(a, b, c))
        assertEquals(listOf("A", "C", "B"), draft.moved(1, 1).steps.map { it.name })
        assertEquals(listOf("B", "A", "C"), draft.moved(1, -1).steps.map { it.name })
        assertEquals(listOf("A", "B", "C"), draft.moved(0, -1).steps.map { it.name })
        assertEquals(listOf("A", "B", "C"), draft.moved(2, 1).steps.map { it.name })
        assertEquals(listOf("A", "C"), draft.withoutStep(1).steps.map { it.name })
        assertEquals(1, WorkoutDraft("W", listOf(a)).withoutStep(0).steps.size)
    }

    // ---- requests ----

    @Test
    fun `the PATCH sends the whole steps array without photos or instructions and leaves out what did not change`() = runTest {
        var body: JsonObject? = null
        val server = PlanServer { m, p, q, b ->
            if (m == "PATCH" && p == "/api/workouts/templates/1") { body = ApiJson.parseToJsonElement(b ?: "{}").jsonObject; Answer(body = Fixtures.adr26WorkoutTemplate) }
            else Answer(404, "{}")
        }
        val api = server.api(this)
        api.patchWorkoutTemplate(1, steps = template.steps)
        advanceUntilIdle()
        val sent = body ?: error("no PATCH seen")
        assertEquals(setOf("steps"), sent.keys)
        val first = sent["steps"]?.jsonArray?.first()?.jsonObject ?: error("no steps")
        assertFalse("photos" in first.keys)
        assertFalse("instructions" in first.keys)
        assertEquals(JsonPrimitive(20), first["holdSeconds"])
        assertEquals(JsonNull, first["reps"])
        assertEquals(JsonNull, first["how"])
        assertEquals("app://garmincoach", server.seen.single().origin)
    }

    @Test
    fun `the PATCH of a rename sends only the name and the close sends an empty object`() = runTest {
        val bodies = mutableListOf<String?>()
        val server = PlanServer { m, p, _, b ->
            bodies += b
            when {
                m == "PATCH" -> Answer(body = Fixtures.adr26WorkoutTemplate)
                p.endsWith("/close") -> Answer(body = """{"id":1,"topic":"t","status":"CLOSED"}""")
                else -> Answer(404, "{}")
            }
        }
        val api = server.api(this)
        api.patchWorkoutTemplate(1, name = "Nieuw")
        api.closeFocus(1)
        advanceUntilIdle()
        assertEquals("""{"name":"Nieuw"}""", bodies[0])
        assertEquals("{}", bodies[1])
        assertEquals(listOf("PATCH /api/workouts/templates/1", "POST /api/coach/focus/1/close"), server.seen.map { it.toString() })
    }

    @Test
    fun `the reads carry the app language and a delete answers 204`() = runTest {
        val server = PlanServer { m, p, _, _ ->
            when {
                m == "DELETE" -> Answer(204, "")
                p == "/api/workouts/templates" -> Answer(body = Fixtures.adr26WorkoutTemplates)
                else -> Answer(body = Fixtures.adr26WorkoutTemplate)
            }
        }
        val s = store(server, "en")
        s.list.reload()
        s.page(1).reload()
        advanceUntilIdle()
        assertEquals(listOf("lang=en", "lang=en"), server.seen.map { it.query })
        s.remove(1)
        advanceUntilIdle()
        assertTrue(server.seen.any { it.toString() == "DELETE /api/workouts/templates/1" })
    }

    // ---- the store ----

    @Test
    fun `a saved edit replaces the workout in the list and on its page without another read`() = runTest {
        val renamed = Fixtures.adr26WorkoutTemplate.replace("Losmaken: schouders en heupen", "Heupen los")
        val server = PlanServer { m, p, _, _ ->
            when {
                m == "PATCH" -> Answer(body = renamed)
                p == "/api/workouts/templates" -> Answer(body = Fixtures.adr26WorkoutTemplates)
                else -> Answer(body = Fixtures.adr26WorkoutTemplate)
            }
        }
        val s = store(server)
        s.list.reload()
        val page = s.page(1)
        advanceUntilIdle()
        val reads = server.seen.size
        var saved: WorkoutTemplate? = null
        s.save(1, "Heupen los", template.steps) { saved = it }
        advanceUntilIdle()
        assertEquals("Heupen los", saved?.name)
        assertEquals("Heupen los", ((page.state.value as LoadState.Data).value).name)
        assertEquals("Heupen los", (s.list.state.value as LoadState.Data).value.workouts.first().name)
        assertEquals(reads + 1, server.seen.size)
    }

    @Test
    fun `a refused edit keeps the workout on screen and names the field`() = runTest {
        val server = PlanServer { m, p, _, _ ->
            when {
                m == "PATCH" -> Answer(400, """{"code":"INVALID_WORKOUT","status":400,"field":"steps[0].sets"}""")
                else -> Answer(body = Fixtures.adr26WorkoutTemplates)
            }
        }
        val s = store(server)
        s.list.reload()
        advanceUntilIdle()
        s.save(1, null, template.steps)
        advanceUntilIdle()
        assertEquals("steps[0].sets", s.action.error.value?.invalidWorkoutField)
        assertEquals("Losmaken: schouders en heupen", (s.list.state.value as LoadState.Data).value.workouts.first().name)
    }

    @Test
    fun `a removed workout leaves the list and a 404 page is an error with its code`() = runTest {
        val server = PlanServer { m, p, _, _ ->
            when {
                m == "DELETE" -> Answer(204, "")
                p == "/api/workouts/templates" -> Answer(body = Fixtures.adr26WorkoutTemplates)
                else -> Answer(404, """{"code":"WORKOUT_NOT_FOUND","status":404}""")
            }
        }
        val s = store(server)
        s.list.reload()
        advanceUntilIdle()
        s.remove(1)
        advanceUntilIdle()
        assertEquals(listOf(2L), (s.list.state.value as LoadState.Data).value.workouts.map { it.id })
        val gone = s.page(9)
        advanceUntilIdle()
        val err = assertIs<LoadState.Error>(gone.state.value)
        assertEquals(404, err.error.status)
        assertEquals("WORKOUT_NOT_FOUND", err.error.code)
    }

    @Test
    fun `deleting a workout reads the coach profile and the week again and shows what they answer`() = runTest {
        val server = PlanServer { m, p, _, _ ->
            when {
                m == "DELETE" -> Answer(204, "")
                p == "/api/week" -> Answer(body = Fixtures.planWeekAccepted)
                p == "/api/coach/profile" -> Answer(body = Fixtures.planProfile)
                p == "/api/workouts/templates" -> Answer(body = Fixtures.adr26WorkoutTemplates)
                else -> Answer(404, "{}")
            }
        }
        val stores = AppStores(this, server.api(this))
        stores.builder.list.reload()
        advanceUntilIdle()
        stores.builder.remove(1)
        advanceUntilIdle()
        assertEquals(listOf(2L), (stores.builder.list.state.value as LoadState.Data).value.workouts.map { it.id }, "gone from the list")
        assertEquals("Fitter worden en 4 kilo kwijt", (stores.coach.profile.state.value as LoadState.Data).value.goalText, "the profile that held the link is read again")
        assertEquals(dev.garmincoach.mobile.api.WeekView.ACCEPTED, (stores.plan.thisWeek.state.value as LoadState.Data).value.view, "and so is the week")
    }

    @Test
    fun `a save with nothing changed sends no request and a changed server copy blocks the save`() = runTest {
        var current = Fixtures.adr26WorkoutTemplate
        val server = PlanServer { m, _, _, _ -> if (m == "PATCH") Answer(body = current) else Answer(body = current) }
        val s = store(server)
        val page = s.page(1)
        advanceUntilIdle()
        var done = 0
        s.save(1, null, null) { done++ }
        advanceUntilIdle()
        assertEquals(1, done, "nothing to save: just done")
        assertEquals(0, server.count("PATCH"), "and no request")
        // the coach changed the workout meanwhile: the editor was opened on the old updatedAt
        current = Fixtures.adr26WorkoutTemplate.replace("\"updatedAt\":\"2026-11-30T08:00:00Z\"", "\"updatedAt\":\"2026-11-30T09:00:00Z\"").replace("Losmaken: schouders en heupen", "Door de coach")
        s.save(1, "Mijn naam", template.steps, base = template.updatedAt) { done++ }
        advanceUntilIdle()
        assertEquals(0, server.count("PATCH"), "the stale save writes nothing")
        assertTrue(s.conflict.value)
        assertEquals(1, done)
        assertEquals("Door de coach", (page.state.value as LoadState.Data).value.name, "the coach's copy is shown")
        // the same edit on the new copy goes through
        s.save(1, "Mijn naam", template.steps, base = "2026-11-30T09:00:00Z") { done++ }
        advanceUntilIdle()
        assertEquals(1, server.count("PATCH"))
        assertFalse(s.conflict.value)
        assertEquals(2, done)
    }

    @Test
    fun `a failed focus close is not the status of the workout editor`() = runTest {
        val server = PlanServer { m, _, _, _ -> if (m == "POST") Answer(404, """{"code":"FOCUS_NOT_FOUND","status":404}""") else Answer(body = Fixtures.adr26CoachFocus) }
        val s = store(server)
        s.focus.reload()
        advanceUntilIdle()
        s.closeFocus(1)
        advanceUntilIdle()
        assertEquals("FOCUS_NOT_FOUND", s.focusAction.error.value?.code)
        assertNull(s.action.error.value, "the editor's own status stays clean")
    }

    @Test
    fun `a failed delete reads nothing again`() = runTest {
        val server = PlanServer { m, _, _, _ -> if (m == "DELETE") Answer(404, """{"code":"WORKOUT_NOT_FOUND","status":404}""") else Answer(body = "{}") }
        val stores = AppStores(this, server.api(this))
        stores.builder.remove(1)
        advanceUntilIdle()
        assertEquals(0, server.count("GET /api/coach/profile"))
    }

    @Test
    fun `a profile save sends an explicit null workoutId for a session just added`() = runTest {
        var body: JsonObject? = null
        val server = PlanServer { _, _, _, b -> body = ApiJson.parseToJsonElement(b ?: "{}").jsonObject; Answer(body = "{}") }
        val profile = CoachProfile(fixedSessions = listOf(FixedSession(Weekday(3), "18:30", 25, workoutId = 7), FixedSession(Weekday(5), "07:00", 60), FixedSession(Weekday(6), "09:00", 45, fresh = true)))
        server.api(this).putCoachProfile(profile)
        advanceUntilIdle()
        val sessions = (body ?: error("no PUT seen"))["fixedSessions"] as JsonArray
        assertEquals(JsonPrimitive(7), sessions[0].jsonObject["workoutId"])
        assertFalse("workoutId" in sessions[1].jsonObject.keys)
        assertEquals(JsonNull, sessions[2].jsonObject["workoutId"], "a new session asks for no link")
        assertFalse("fresh" in sessions[2].jsonObject.keys, "the app-only flag is never sent")
    }

    @Test
    fun `closing a focus puts the answer in the list`() = runTest {
        val closed = """{"id":1,"topic":"Stijve schouders en heupen","conclusion":"x","status":"CLOSED","reviewOn":"2026-12-14","outcome":null}"""
        val server = PlanServer { m, _, _, _ -> if (m == "POST") Answer(body = closed) else Answer(body = Fixtures.adr26CoachFocus) }
        val s = store(server)
        s.focus.reload()
        advanceUntilIdle()
        s.closeFocus(1)
        advanceUntilIdle()
        assertEquals(listOf(FocusStatus.CLOSED, FocusStatus.CLOSED), (s.focus.state.value as LoadState.Data).value.focus.map { it.status })
    }

    @Test
    fun `the topic of a workout comes from its own focus before the focus list`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(body = Fixtures.adr26CoachFocus) }
        val s = store(server)
        assertEquals("Stijve schouders en heupen", s.topicOf(template))
        s.focus.reload()
        advanceUntilIdle()
        assertEquals("Stijve schouders en heupen", s.topicOf(template.copy(focus = null, focusId = 1)))
        assertNull(s.topicOf(template.copy(focus = null, focusId = null)))
    }

    @Test
    fun `the focus and workouts refresh tokens show what the server answers now`() = runTest {
        var renamed = false
        var closed = false
        val server = PlanServer { _, p, _, _ ->
            when {
                p == "/api/coach/focus" -> Answer(body = if (closed) Fixtures.adr26CoachFocus.replace("\"status\":\"ACTIVE\"", "\"status\":\"CLOSED\"") else Fixtures.adr26CoachFocus)
                p == "/api/workouts/templates" -> Answer(body = if (renamed) Fixtures.adr26WorkoutTemplates.replace("Kracht thuis", "Kracht thuis plus") else Fixtures.adr26WorkoutTemplates)
                p == "/api/workouts/templates/1" -> Answer(body = if (renamed) Fixtures.adr26WorkoutTemplate.replace("Losmaken", "Losser") else Fixtures.adr26WorkoutTemplate)
                else -> Answer(404, "{}")
            }
        }
        val stores = AppStores(this, server.api(this))
        val page = stores.builder.page(1)
        stores.builder.list.reload()
        stores.builder.focus.reload()
        advanceUntilIdle()
        assertEquals("Kracht thuis", (stores.builder.list.state.value as LoadState.Data).value.workouts[1].name)
        // the coach's card was tapped: the server has changed
        renamed = true
        stores.refreshFor("workouts")
        advanceUntilIdle()
        assertEquals("Kracht thuis plus", (stores.builder.list.state.value as LoadState.Data).value.workouts[1].name, "the list shows the new name")
        assertTrue((page.state.value as LoadState.Data).value.name.startsWith("Losser"), "so does the open workout page")
        closed = true
        stores.refreshFor("focus")
        advanceUntilIdle()
        assertEquals(listOf(FocusStatus.CLOSED, FocusStatus.CLOSED), (stores.builder.focus.state.value as LoadState.Data).value.focus.map { it.status })
    }

    // ---- the chat prefill ----

    @Test
    fun `the coach composer takes a prefilled text once and nothing is sent`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(404, "{}") }
        val chat = ChatStore(this, server.api(this), { "2026-11-30" }, { "nl" })
        chat.prefill(BuilderText.askCoachText("Heupen los", Lang.NL))
        assertEquals("Kun je mijn workout \"Heupen los\" aanpassen?", chat.prefill.value)
        assertEquals("Kun je mijn workout \"Heupen los\" aanpassen?", chat.takePrefill())
        assertNull(chat.takePrefill())
        advanceUntilIdle()
        assertTrue(server.seen.none { it.method == "POST" })
    }

    // ---- the profile save keeps a fixed session's workoutId ----

    @Test
    fun `a profile save sends the workoutId of a session that has one and leaves it out when it has none`() = runTest {
        var body: JsonObject? = null
        val server = PlanServer { _, _, _, b -> body = ApiJson.parseToJsonElement(b ?: "{}").jsonObject; Answer(body = "{}") }
        val profile = CoachProfile(
            fixedSessions = listOf(
                FixedSession(Weekday(3), "18:30", 25, workoutId = 7),
                FixedSession(Weekday(5), "07:00", 60),
            ),
        )
        server.api(this).putCoachProfile(profile)
        advanceUntilIdle()
        val sessions = (body ?: error("no PUT seen"))["fixedSessions"] as JsonArray
        assertEquals(JsonPrimitive(7), sessions[0].jsonObject["workoutId"])
        assertFalse("workoutId" in sessions[1].jsonObject.keys, "an absent workoutId keeps the stored link (ADR 0026 section 5)")
    }

    @Test
    fun `a failed PATCH is an ApiException with the status`() = runTest {
        val server = PlanServer { _, _, _, _ -> Answer(404, """{"code":"WORKOUT_NOT_FOUND","status":404}""") }
        val e = assertFailsWith<ApiException> { server.api(this).patchWorkoutTemplate(9, name = "x") }
        assertEquals(404, e.status)
    }
}

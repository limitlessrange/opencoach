package dev.garmincoach.core.planner

import dev.garmincoach.core.OTHER_USER
import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.coach.ActionCards
import dev.garmincoach.core.coach.ActionPayload
import dev.garmincoach.core.coach.CoachAction
import dev.garmincoach.core.coach.ActionStatus
import dev.garmincoach.core.coach.FakeLanguageModel
import dev.garmincoach.core.coach.FeelPayload
import dev.garmincoach.core.coach.FoodDeletePayload
import dev.garmincoach.core.coach.FoodEditPayload
import dev.garmincoach.core.coach.FoodPatch
import dev.garmincoach.core.coach.FoodSnapshot
import dev.garmincoach.core.coach.JournalPayload
import dev.garmincoach.core.coach.WeekDraftPayload
import dev.garmincoach.core.coach.WorkoutStatusPayload
import dev.garmincoach.core.coach.port.ModelMessage
import dev.garmincoach.core.coach.port.ModelReply
import dev.garmincoach.core.coach.port.ModelRequest
import dev.garmincoach.core.coach.port.ModelStop
import dev.garmincoach.core.coach.port.ToolCall
import dev.garmincoach.core.food.FoodEntry
import dev.garmincoach.core.food.FoodSlot
import dev.garmincoach.core.food.FoodSource
import dev.garmincoach.core.food.FoodUnit
import dev.garmincoach.core.journal.JournalItem
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

/** ADR 0025 A11: `log_journal`, `set_workout_status`, `edit_food`, `delete_food` and `request_week_draft` prepare ONE card each, or answer with a tool error and prepare none. */
class HubToolsTest {
    private val monday = day(0)

    private companion object {
        /**
         * The field names and values the three privacy end-to-end tests forbid in any model request (copied, keep in step): DataMinimisationEndToEndTest
         * (`forbidden`, the field names), BodyDataPrivacyEndToEndTest (`fields`) and ManualEntriesLogPrivacyEndToEndTest (the values it checks).
         */
        val PRIVACY_FORBIDDEN = listOf(
            "\"typeKey\"", "\"trainingLoad\"", "\"activityId\"", "summary_raw", "first_synced_at", "firstSyncedAt", "garminOnlyField", "alcohol_g", "alcohol_per_100",
            "heightCm", "birthYear", "height_cm", "birth_year", "body_profile", "\"sex\"", "\"activity\"",
            "87.3", "286.45", "86.9", "85.7", "84.6", "Geheime-Duinloop-Q7", "Verborgen-Bospad-K3", "Te-Lange-Titel-Z9", "Rustdag-Titel-M4", "Nul-Minuten-W2", "Onbekend-Id-P8", "Lijst-Titel-J5",
        )
    }

    private class Fixture(val world: PlannerWorld, val model: FakeLanguageModel, val chat: CoachChatService, val actions: FakeCoachActions, val reads: FakeReads) {
        fun results(): List<ModelMessage.ToolResult> = model.requests[1].messages.filterIsInstance<ModelMessage.ToolResult>()

        fun byId() = results().associateBy { it.callId }

        fun cards(language: String = "nl") = actions.of(TEST_USER).map { ActionCards.render(it, language, LocalDate.parse("2026-11-30")) }
    }

    private fun call(name: String, args: String, id: String = "c-$name") = ToolCall(id, name, args)

    private fun fixture(vararg calls: ToolCall, answer: String = "Ik heb het klaargezet.", setup: (Fixture) -> Unit = {}): Fixture {
        val model = FakeLanguageModel { _, n -> if (n == 1) ModelReply(null, calls.toList(), ModelStop.TOOL_CALLS) else ModelReply(answer, emptyList(), ModelStop.END) }
        return build(model, setup)
    }

    private fun build(model: FakeLanguageModel, setup: (Fixture) -> Unit = {}): Fixture {
        val world = PlannerWorld(model = model)
        world.clock.now = instantAt(monday, "08:00")
        world.sig.current = signals(today = monday)
        world.enable()
        val messages = FakeCoachMessages()
        val actions = FakeCoachActions()
        val reads = FakeReads()
        val store = FakeChatTurnStore(world.plans, world.profiles, messages, actions)
        val chat = CoachChatService(world.plans, world.profiles, messages, store, actions, world.contexts, world.sig, reads, world.models, world.clock, ZONE, 40)
        return Fixture(world, model, chat, actions, reads).also(setup)
    }

    private fun Fixture.say(text: String = "doe het") = chat.send(TEST_USER, text, null)

    private fun acceptedPlan(w: PlannerWorld, user: dev.garmincoach.core.model.UserId = TEST_USER, vararg workouts: PlanWorkout): List<Long> {
        val id = w.plans.createGenerating(user, WEEK, w.clock.now)!!
        w.plans.complete(user, id, content(*workouts), w.clock.now)
        w.plans.accept(user, id, w.clock.now)
        return w.plans.workouts(user, id).map { it.id }
    }

    private fun entry(id: Long = 41, date: LocalDate = monday, source: FoodSource = FoodSource.ESTIMATE, slot: FoodSlot = FoodSlot.LUNCH) = FoodEntry(
        id, date, slot, source, "Brood met kaas", 2.0, FoodUnit.SERVING, 320.0, 16.0, 38.0, 10.0, null, null, null, hidden = false, invalid = false,
    )

    private fun payloads(f: Fixture): List<ActionPayload> = f.actions.of(TEST_USER).map { it.payload }

    // ------------------------------------------------------------------------------------------------ log_journal

    @Test
    fun `log_journal prepares exactly one JOURNAL card with the NL and EN words, and writes nothing`() {
        val f = fixture(call("log_journal", """{"day":"yesterday","item":"SPORTS_MASSAGE","time":"14:30","parts":["lower-back","knee-left"]}"""))

        f.say()

        assertThat(f.results().single().isError).isFalse()
        assertThat(payloads(f)).containsExactly(JournalPayload(day(-1), JournalItem.SPORTS_MASSAGE, LocalTime.of(14, 30), listOf(BodyPart.LOWER_BACK, BodyPart.KNEE_LEFT).sortedBy { it.ordinal }))
        val nl = f.cards().single()
        val en = f.cards("en").single()
        assertThat(nl.title).isEqualTo("Dagboek · gisteren")
        assertThat(nl.lines).containsExactly("Sportmassage · 14:30 · Onderrug, Linkerknie")
        assertThat(en.title).isEqualTo("Journal · yesterday")
        assertThat(en.lines.single()).startsWith("Sports massage · 14:30 · ")
        assertThat(nl).matches { it.kind == "JOURNAL" && it.refresh == listOf("journal", "today") && it.confirmLabel == "Vastleggen" && it.status == "OPEN" }
    }

    @Test
    fun `log_journal refuses parts on an item without body parts, and a bad day, item, time or part, without a card`() {
        val f = fixture(
            call("log_journal", """{"day":"today","item":"SAUNA","parts":["lower-back"]}""", "parts"),
            call("log_journal", """{"day":"last-week","item":"SAUNA"}""", "day"),
            call("log_journal", """{"day":"today","item":"JOGGING"}""", "item"),
            call("log_journal", """{"day":"today","item":"SAUNA","time":"25:00"}""", "time"),
            call("log_journal", """{"day":"today","item":"PHYSIO","parts":["elbow"]}""", "part"),
        )

        f.say()

        val byId = f.byId()
        assertThat(byId.values.map { it.isError }).containsOnly(true)
        assertThat(byId.getValue("parts").json).contains("PARTS_NOT_ALLOWED")
        assertThat(byId.getValue("day").json).contains("INVALID_DAY")
        assertThat(byId.getValue("item").json).contains("INVALID_ITEM")
        assertThat(byId.getValue("time").json).contains("INVALID_TIME")
        assertThat(byId.getValue("part").json).contains("UNKNOWN_PART")
        assertThat(f.actions.rows).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ set_workout_status

    @Test
    fun `set_workout_status prepares one WORKOUT_STATUS card for a workout of the accepted plan dated today or earlier`() {
        val ids = mutableListOf<Long>()
        val model = FakeLanguageModel { _, n ->
            if (n == 1) ModelReply(null, listOf(call("set_workout_status", """{"workoutId":${ids[0]},"status":"skipped"}""")), ModelStop.TOOL_CALLS)
            else ModelReply("Klaargezet.", emptyList(), ModelStop.END)
        }
        val f = build(model) { ids += acceptedPlan(it.world, TEST_USER, workout(day(0), title = "Rustige duurloop"), workout(day(2))) }

        f.say()

        assertThat(f.results().single().isError).isFalse()
        assertThat(payloads(f)).containsExactly(WorkoutStatusPayload(ids[0], "Rustige duurloop", day(0), WorkoutStatus.SKIPPED))
        assertThat(f.cards().single()).matches { it.title == "Training bijwerken · Rustige duurloop, vandaag" && it.lines == listOf("Overgeslagen") && it.refresh == listOf("week", "today") }
        assertThat(f.cards("en").single().title).isEqualTo("Update workout · Rustige duurloop, today")
    }

    @Test
    fun `set_workout_status refuses a future workout, a draft plan's workout, an unknown id, another user's workout and a bad status`() {
        val ids = mutableListOf<Long>()
        val otherIds = mutableListOf<Long>()
        val draftIds = mutableListOf<Long>()
        val model = FakeLanguageModel { _, n ->
            if (n == 1) {
                ModelReply(
                    null,
                    listOf(
                        call("set_workout_status", """{"workoutId":${ids[1]},"status":"DONE"}""", "future"),
                        call("set_workout_status", """{"workoutId":${draftIds[0]},"status":"DONE"}""", "draft"),
                        call("set_workout_status", """{"workoutId":99999,"status":"DONE"}""", "unknown"),
                        call("set_workout_status", """{"workoutId":${otherIds[0]},"status":"DONE"}""", "other-user"),
                        call("set_workout_status", """{"workoutId":${ids[0]},"status":"PLANNED"}""", "status"),
                    ),
                    ModelStop.TOOL_CALLS,
                )
            } else {
                ModelReply("Dat kan niet.", emptyList(), ModelStop.END)
            }
        }
        val f = build(model) {
            ids += acceptedPlan(it.world, TEST_USER, workout(day(0)), workout(day(2)))
            otherIds += acceptedPlan(it.world, OTHER_USER, workout(day(0)))
            val draft = it.world.plans.createGenerating(TEST_USER, WEEK.plusDays(7), it.world.clock.now)!!
            it.world.plans.complete(TEST_USER, draft, content(workout(WEEK.plusDays(7))), it.world.clock.now)
            draftIds += it.world.plans.workouts(TEST_USER, draft).map { w -> w.id }
        }

        f.say()

        val byId = f.byId()
        assertThat(byId.values.map { it.isError }).containsOnly(true)
        assertThat(byId.getValue("future").json).contains("WORKOUT_IN_FUTURE")
        assertThat(byId.getValue("draft").json).contains("NO_SUCH_WORKOUT")
        assertThat(byId.getValue("unknown").json).contains("NO_SUCH_WORKOUT")
        assertThat(byId.getValue("other-user").json).contains("NO_SUCH_WORKOUT")
        assertThat(byId.getValue("status").json).contains("INVALID_STATUS")
        assertThat(f.actions.rows).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ edit_food and delete_food

    @Test
    fun `edit_food prepares one FOOD_EDIT card that shows Was and Wordt, in NL and EN, and changes nothing`() {
        val f = fixture(call("edit_food", """{"entryId":41,"amount":1,"kcal":160,"proteinG":8,"carbsG":19,"fatG":5}""")) { it.reads.foodEntries[TEST_USER to 41L] = entry() }

        f.say()

        assertThat(f.results().single().isError).isFalse()
        val payload = payloads(f).single() as FoodEditPayload
        assertThat(payload.before).isEqualTo(FoodSnapshot.of(entry()))
        assertThat(payload.patch).isEqualTo(FoodPatch(1.0, null, 160.0, 8.0, 19.0, 5.0, null))
        assertThat(payload.after).matches { it.amount == 1.0 && it.kcal == 160.0 && it.slot == FoodSlot.LUNCH }
        assertThat(f.cards().single()).matches {
            it.title == "Eten aanpassen · Brood met kaas" && it.lines == listOf("Was: 2 porties · 320 kcal", "Wordt: 1 portie · 160 kcal") && it.refresh == listOf("food")
        }
        assertThat(f.cards("en").single().lines).containsExactly("Was: 2 servings · 320 kcal", "Becomes: 1 serving · 160 kcal")
        assertThat(f.reads.foodEntries.getValue(TEST_USER to 41L)).describedAs("nothing is changed by the tool").isEqualTo(entry())
    }

    @Test
    fun `edit_food refuses what cannot be edited, without a card`() {
        val f = fixture(
            call("edit_food", """{"entryId":41}""", "nothing"),
            call("edit_food", """{"entryId":41,"proteinG":8}""", "macros-without-kcal"),
            call("edit_food", """{"entryId":41,"amount":2}""", "no-change"),
            call("edit_food", """{"entryId":42,"kcal":100}""", "garmin"),
            call("edit_food", """{"entryId":43,"kcal":100}""", "old"),
            call("edit_food", """{"entryId":44,"kcal":100}""", "other-user"),
        ) {
            it.reads.foodEntries[TEST_USER to 41L] = entry()
            it.reads.foodEntries[TEST_USER to 42L] = entry(42, source = FoodSource.GARMIN)
            it.reads.foodEntries[TEST_USER to 43L] = entry(43, date = monday.minusDays(32))
            it.reads.foodEntries[OTHER_USER to 44L] = entry(44)
        }

        f.say()

        val byId = f.byId()
        assertThat(byId.values.map { it.isError }).containsOnly(true)
        assertThat(byId.getValue("nothing").json).contains("NOTHING_TO_CHANGE")
        assertThat(byId.getValue("macros-without-kcal").json).contains("KCAL_NEEDED")
        assertThat(byId.getValue("no-change").json).contains("NOTHING_CHANGES")
        assertThat(byId.getValue("garmin").json).contains("NOT_EDITABLE")
        assertThat(byId.getValue("old").json).contains("ENTRY_TOO_OLD")
        assertThat(byId.getValue("other-user").json).contains("NO_SUCH_ENTRY")
        assertThat(f.actions.rows).isEmpty()
    }

    @Test
    fun `edit_food refuses an unknown id, a unit, a slot or a number the log does not have, numbers that fail S1, and kcal on a recipe or product entry`() {
        val f = fixture(
            call("edit_food", """{"entryId":41,"kcal":99999}""", "s1"),
            call("edit_food", """{"entryId":46,"kcal":100}""", "recipe-kcal"),
            call("edit_food", """{"entryId":99,"kcal":100}""", "unknown"),
            call("edit_food", """{"entryId":41,"unit":"cup"}""", "unit"),
            call("edit_food", """{"entryId":41,"slot":"BRUNCH"}""", "slot"),
        ) {
            it.reads.foodEntries[TEST_USER to 41L] = entry()
            it.reads.foodEntries[TEST_USER to 46L] = entry(46, source = FoodSource.MEALIE)
        }

        f.say()

        val byId = f.byId()
        assertThat(byId.getValue("s1").json).contains("INVALID_NUTRITION")
        assertThat(byId.getValue("recipe-kcal").json).contains("FIELD_NOT_EDITABLE")
        assertThat(byId.getValue("unknown").json).contains("NO_SUCH_ENTRY")
        assertThat(byId.getValue("unit").json).contains("INVALID_UNIT")
        assertThat(byId.getValue("slot").json).contains("INVALID_SLOT")
        assertThat(byId.values.map { it.isError }).containsOnly(true)
        assertThat(f.actions.rows).isEmpty()
    }

    @Test
    fun `an entry gets one card per turn`() {
        val f = fixture(call("edit_food", """{"entryId":41,"kcal":100}""", "first"), call("delete_food", """{"entryId":41}""", "second")) {
            it.reads.foodEntries[TEST_USER to 41L] = entry()
        }

        f.say()

        assertThat(f.byId().getValue("first").isError).isFalse()
        assertThat(f.byId().getValue("second").json).contains("ALREADY_PREPARED")
        assertThat(f.actions.rows).hasSize(1)
    }

    @Test
    fun `delete_food prepares one FOOD_DELETE card with the entry's slot, day and numbers`() {
        val f = fixture(call("delete_food", """{"entryId":41}""")) { it.reads.foodEntries[TEST_USER to 41L] = entry(date = monday.minusDays(1), slot = FoodSlot.DINNER) }

        f.say()

        assertThat(payloads(f)).containsExactly(FoodDeletePayload(41, FoodSnapshot.of(entry(date = monday.minusDays(1), slot = FoodSlot.DINNER))))
        assertThat(f.cards().single()).matches {
            it.title == "Eten verwijderen · avondeten, gisteren" && it.lines == listOf("Brood met kaas · 2 porties · 320 kcal") && it.refresh == listOf("food")
        }
        assertThat(f.cards("en").single().title).isEqualTo("Remove food · dinner, yesterday")
    }

    @Test
    fun `delete_food refuses another user's entry, a Garmin entry, an old entry and an unknown id`() {
        val f = fixture(
            call("delete_food", """{"entryId":44}""", "other-user"), call("delete_food", """{"entryId":42}""", "garmin"),
            call("delete_food", """{"entryId":43}""", "old"), call("delete_food", """{"entryId":99}""", "unknown"),
        ) {
            it.reads.foodEntries[TEST_USER to 42L] = entry(42, source = FoodSource.GARMIN)
            it.reads.foodEntries[TEST_USER to 43L] = entry(43, date = monday.minusDays(32))
            it.reads.foodEntries[OTHER_USER to 44L] = entry(44)
        }

        f.say()

        assertThat(f.byId().mapValues { it.value.json.substringAfter("\"error\":\"").substringBefore('"') })
            .containsEntry("other-user", "NO_SUCH_ENTRY").containsEntry("garmin", "NOT_EDITABLE").containsEntry("old", "ENTRY_TOO_OLD").containsEntry("unknown", "NO_SUCH_ENTRY")
        assertThat(f.actions.rows).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ request_week_draft

    @Test
    fun `request_week_draft prepares one WEEK_DRAFT card for the current or the next week`() {
        val f = fixture(call("request_week_draft", """{"week":"next"}""", "next"), call("request_week_draft", """{"week":"current"}""", "current"))

        f.say()

        assertThat(payloads(f)).containsExactlyInAnyOrder(WeekDraftPayload(WEEK.plusDays(7)), WeekDraftPayload(WEEK))
        assertThat(f.cards().map { it.title }).containsExactlyInAnyOrder("Nieuw weekvoorstel · 7 – 13 december", "Nieuw weekvoorstel · 30 november – 6 december")
        assertThat(f.cards("en").map { it.title }).contains("New week proposal · 7 – 13 December")
        assertThat(f.cards().first()).matches { it.refresh == listOf("week") && it.confirmLabel == "Voorstel maken" }
    }

    @Test
    fun `request_week_draft refuses a bad week and a week that has a draft already`() {
        val f = fixture(call("request_week_draft", """{"week":"last"}""", "bad"), call("request_week_draft", """{"week":"next"}""", "exists")) {
            val id = it.world.plans.createGenerating(TEST_USER, WEEK.plusDays(7), it.world.clock.now)!!
            it.world.plans.complete(TEST_USER, id, content(workout(WEEK.plusDays(7))), it.world.clock.now)
        }

        f.say()

        assertThat(f.byId().getValue("bad").json).contains("INVALID_WEEK")
        assertThat(f.byId().getValue("exists").json).contains("DRAFT_EXISTS")
        assertThat(f.actions.rows).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ set_feel (ADR 0025 A24)

    private fun owns(f: Fixture, id: Long, date: LocalDate, typeKey: String? = "running", user: dev.garmincoach.core.model.UserId = TEST_USER) {
        f.reads.activityDays[user to id] = ActivityDay(date, typeKey)
    }

    @Test
    fun `set_feel prepares one FEEL card with the label only`() {
        val f = fixture(call("set_feel", """{"doneWorkout":7,"feel":"GOOD"}""")) { owns(it, 7, monday) }

        f.say()

        assertThat(f.results().single().isError).isFalse()
        assertThat(payloads(f)).containsExactly(FeelPayload(7, dev.garmincoach.core.notify.Feel.GOOD, monday, "running"))
        assertThat(dev.garmincoach.core.coach.ActionPayloads.toJson(payloads(f).single())).describedAs("no note anywhere in the card").doesNotContain("note")
        assertThat(f.model.requests.first().tools.single { it.name == "set_feel" }.description).isEqualTo("Prepare a card that saves how a workout went: GOOD or HARD only. The person taps to save it.")
        assertThat(f.model.requests.first().tools.single { it.name == "set_feel" }.parametersSchema).doesNotContain("note")
        val nl = f.cards().single()
        assertThat(nl).matches { it.kind == "FEEL" && it.title == "Hoe ging het? · Hardlopen, vandaag" && it.lines == listOf("Ging goed") && it.confirmLabel == "Opslaan" && it.refresh == listOf("today") }
        assertThat(f.cards("en").single()).matches { it.title == "How did it go? · Run, today" && it.lines == listOf("Went well") }
        assertThat(f.actions.of(TEST_USER).single().status).describedAs("nothing is stored until the tap").isEqualTo(ActionStatus.OPEN)
    }

    @Test
    fun `the set_feel schema names its parameter doneWorkout and no tool schema holds a word the privacy tests forbid`() {
        val f = fixture(call("set_feel", """{"doneWorkout":7,"feel":"GOOD"}""")) { owns(it, 7, monday) }

        f.say()

        val tools = f.model.requests.first().tools
        assertThat(tools.map { it.name }).contains("set_feel")
        assertThat(tools.single { it.name == "set_feel" }.parametersSchema).contains("\"doneWorkout\"")
        assertThat(tools).describedAs("every offered tool").allSatisfy { tool ->
            for (word in PRIVACY_FORBIDDEN) assertThat(tool.parametersSchema).describedAs("${tool.name} must not contain '$word'").doesNotContain(word)
        }
    }

    @Test
    fun `set_feel for another user's activity, a manual workout or a closed window is a tool error`() {
        val f = fixture(
            call("set_feel", """{"doneWorkout":8,"feel":"HARD"}""", "other-user"), call("set_feel", """{"doneWorkout":9,"feel":"HARD"}""", "manual"),
            call("set_feel", """{"doneWorkout":10,"feel":"HARD"}""", "old"), call("set_feel", """{"doneWorkout":11,"feel":"MEH"}""", "bad-feel"),
            call("set_feel", """{"doneWorkout":12,"feel":"HARD"}""", "edge"),
        ) {
            owns(it, 8, monday, user = OTHER_USER) // 9 is a manual workout: it has no activity row and no id the coach could know
            owns(it, 10, monday.minusDays(8))
            owns(it, 11, monday)
            owns(it, 12, monday.minusDays(7)) // the last day of the window (ADR 0031 section 10.2)
        }

        f.say()

        val results = f.byId()
        assertThat(results.getValue("other-user").json).contains("NO_SUCH_WORKOUT")
        assertThat(results.getValue("manual").json).contains("NO_SUCH_WORKOUT")
        assertThat(results.getValue("old").json).contains("FEEL_WINDOW_CLOSED")
        assertThat(results.getValue("bad-feel").json).contains("INVALID_FEEL")
        assertThat(results.getValue("edge").isError).describedAs("today = local date + 7 is still open").isFalse()
        assertThat(payloads(f).map { (it as FeelPayload).activityId }).containsExactly(12L)
    }

    @Test
    fun `a second set_feel for the same activity in a turn keeps one card`() {
        val f = fixture(call("set_feel", """{"doneWorkout":7,"feel":"GOOD"}""", "first"), call("set_feel", """{"doneWorkout":7,"feel":"HARD"}""", "second")) { owns(it, 7, monday) }

        f.say()

        assertThat(f.results().none { it.isError }).isTrue()
        assertThat(payloads(f)).containsExactly(FeelPayload(7, dev.garmincoach.core.notify.Feel.HARD, monday, "running"))
    }

    // ------------------------------------------------------------------------------------------------ limits, opening, claim guard, prompt

    @Test
    fun `the five-card limit counts the new kinds with the old ones, whichever kind is the sixth`() {
        val sixth = listOf(
            call("log_journal", """{"day":"today","item":"TRAVEL"}""", "6"),
            call("log_food", """{"slot":"DINNER","items":[{"name":"Rijst","amount":100,"unit":"g","kcal":130,"proteinG":3,"carbsG":28,"fatG":0.3}]}""", "6"),
            call("edit_food", """{"entryId":45,"kcal":100}""", "6"),
            call("set_workout_status", """{"workoutId":100,"status":"DONE"}""", "6"),
            call("request_week_draft", """{"week":"current"}""", "6"),
            call("set_feel", """{"doneWorkout":7,"feel":"GOOD"}""", "6"),
        )
        for (extra in sixth) {
            val f = fixture(
                call("log_journal", """{"day":"today","item":"SAUNA"}""", "1"),
                call("log_journal", """{"day":"today","item":"ALCOHOL"}""", "2"),
                call("request_week_draft", """{"week":"next"}""", "3"),
                call("delete_food", """{"entryId":41}""", "4"),
                call("log_food", """{"slot":"LUNCH","items":[{"name":"Appel","amount":1,"unit":"serving","kcal":80,"proteinG":0.4,"carbsG":20,"fatG":0.2}]}""", "5"),
                extra,
            ) {
                it.reads.foodEntries[TEST_USER to 41L] = entry()
                it.reads.foodEntries[TEST_USER to 45L] = entry(45)
                owns(it, 7, day(0))
                acceptedPlan(it.world, TEST_USER, workout(day(0)))
            }

            f.say()

            val byId = f.byId()
            assertThat(listOf("1", "2", "3", "4", "5").map { byId.getValue(it).isError }).describedAs(extra.name).containsOnly(false)
            assertThat(byId.getValue("6").json).describedAs(extra.name).contains("TOO_MANY_ACTIONS")
            assertThat(f.actions.rows).describedAs(extra.name).hasSize(5)
        }
    }

    @Test
    fun `a new journal call for the same item replaces its card instead of making a second one`() {
        val f = fixture(call("log_journal", """{"day":"today","item":"SAUNA"}""", "a"), call("log_journal", """{"day":"today","item":"SAUNA","time":"20:00"}""", "b"))

        f.say()

        assertThat(payloads(f)).containsExactly(JournalPayload(monday, JournalItem.SAUNA, LocalTime.of(20, 0), emptyList()))
    }

    @Test
    fun `the tools prepare nothing in an opening, they answer with an error`() {
        val model = FakeLanguageModel { _, n ->
            if (n == 1) {
                ModelReply(
                    null,
                    listOf(
                        call("log_journal", """{"day":"today","item":"SAUNA"}""", "j"), call("set_workout_status", """{"workoutId":100,"status":"DONE"}""", "w"),
                        call("edit_food", """{"entryId":41,"kcal":100}""", "e"), call("delete_food", """{"entryId":41}""", "d"), call("request_week_draft", """{"week":"next"}""", "r"),
                        call("set_feel", """{"doneWorkout":7,"feel":"GOOD"}""", "f"),
                    ),
                    ModelStop.TOOL_CALLS,
                )
            } else {
                ModelReply("Hoi, hoe gaat het?", emptyList(), ModelStop.END)
            }
        }
        val f = build(model) {
            it.reads.foodEntries[TEST_USER to 41L] = entry()
            owns(it, 7, day(0))
        }

        f.chat.open(TEST_USER, null)

        assertThat(f.results().map { it.isError }).containsExactly(true, true, true, true, true, true)
        assertThat(f.results().map { it.json }).allMatch { it.contains("NOTHING_TO_PREPARE") }
        assertThat(f.actions.rows).isEmpty()
    }

    @Test
    fun `the claim guard covers the new tools like the others, a prepared card makes the claim true`() {
        val prepared = fixture(call("log_journal", """{"day":"today","item":"SAUNA"}"""), answer = "Ik heb het in je dagboek gezet; ik heb het klaargezet.")
        prepared.say()
        assertThat(prepared.model.requests).describedAs("a card was prepared: no corrective round").hasSize(2)

        val claimed = build(FakeLanguageModel { _, n -> ModelReply(if (n == 1) "Ik heb je dagboek bijgewerkt." else "Zal ik dat voor je klaarzetten?", emptyList(), ModelStop.END) })
        claimed.say()
        assertThat(claimed.model.requests).describedAs("a claim without a card: one corrective round").hasSize(2)
        assertThat((claimed.model.requests[1].messages.last() as ModelMessage.User).text).isEqualTo(ChatPrompts.CLAIM_CORRECTION)
    }

    @Test
    fun `the system prompt has a line for each of the tools, with when to use it`() {
        val f = fixture(call("get_week", "{}")) // any tool call, only the first request's prompt matters

        f.say()

        val system = f.model.requests.first().system
        for (tool in listOf("log_journal", "set_workout_status", "edit_food", "delete_food", "request_week_draft")) assertThat(system).contains(tool)
        assertThat(system).contains("only after the person said so").contains("too big for propose_change")
        assertThat(f.model.requests.first().tools.map { it.name }).contains("log_journal", "set_workout_status", "edit_food", "delete_food", "request_week_draft")
    }
}

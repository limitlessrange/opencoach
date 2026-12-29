package dev.opencoach.core.planner

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.shared.ModelException
import dev.opencoach.core.shared.ModelPurpose
import dev.opencoach.core.shared.ModelReply
import dev.opencoach.core.shared.ModelStatus
import dev.opencoach.core.shared.ModelStop
import dev.opencoach.core.fitness.WeekVerdict
import dev.opencoach.core.json.MiniJson
import dev.opencoach.core.plan.FallbackReason
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.MealSlot
import dev.opencoach.core.plan.MealieSync
import dev.opencoach.core.plan.PlanSource
import dev.opencoach.core.plan.PlanStatus
import dev.opencoach.core.plan.PlannerError
import dev.opencoach.core.plan.PlannerException
import dev.opencoach.core.plan.WorkoutStatus
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalTime

private fun planJson(vararg workouts: String, meals: String = "") =
    """{"focus":"Rustige week","workouts":[${workouts.joinToString(",")}],"restDays":["${day(6)}"],"meals":[$meals]}"""

private fun w(date: java.time.LocalDate, kind: String = "RUN", intensity: String = "NORMAL", start: String = "18:00", minutes: Int = 45, why: String = "omdat het kan") =
    """{"date":"$date","kind":"$kind","title":"Titel","intensity":"$intensity","start":"$start","minutes":$minutes,"why":"$why"}"""

/** ADR 0021 sections 3.3 and 3.4: the draft workflow with a scripted model, the repair loop, FALLBACK and the lifecycle. */
class WeekPlannerServiceTest {

    private fun world(model: FakeLanguageModel) = PlannerWorld(model = model).apply { enable() }

    @Test
    fun `a valid reply is stored as a MODEL draft after one call`() {
        val model = FakeLanguageModel.replying(planJson(w(day(1)), w(day(3), "STRENGTH")))
        val world = world(model)
        val id = world.planner.startDraft(TEST_USER, WEEK, "nl")
        assertThat(world.plans.plan(TEST_USER, id)?.status).isEqualTo(PlanStatus.GENERATING)

        world.planner.generate(TEST_USER, id)

        val plan = world.plans.plan(TEST_USER, id)
        assertThat(plan).matches { it?.status == PlanStatus.DRAFT && it.source == PlanSource.MODEL && it.fallbackReason == null && it.focus == "Rustige week" }
        assertThat(world.plans.workouts(TEST_USER, id)).hasSize(2)
        assertThat(model.requests).hasSize(1)
        assertThat(model.requests.single().purpose).isEqualTo(ModelPurpose.DRAFT_WEEK)
        assertThat(model.requests.single().responseSchema).isNotNull()
    }

    @Test
    fun `a model that keeps returning a forbidden HARD day ends downgraded with adjustedBy after two repair rounds`() {
        val model = FakeLanguageModel.replying(planJson(w(day(1), intensity = "HARD")))
        val world = world(model)
        world.sig.current = signals(weekVerdict = WeekVerdict.WATCH)

        val content = world.planner.draft(TEST_USER, WEEK)

        assertThat(content.source).isEqualTo(PlanSource.MODEL)
        val hard = content.workouts.single()
        assertThat(hard.intensity).isEqualTo(Intensity.NORMAL)
        assertThat(hard.adjustedBy).containsExactly("G2")
        assertThat(model.requests.map { it.purpose }).containsExactly(ModelPurpose.DRAFT_WEEK, ModelPurpose.REPAIR_WEEK, ModelPurpose.REPAIR_WEEK)
        // The repair message names the violated guardrail, in one message.
        val repair = model.requests[1].messages.last()
        assertThat((repair as dev.opencoach.core.shared.ModelMessage.User).text).contains("G2")
    }

    @Test
    fun `malformed JSON is repaired once and the repaired plan is used`() {
        val model = FakeLanguageModel { _, n -> ModelReply(if (n == 1) "Here is your plan: {oops" else planJson(w(day(2))), emptyList(), ModelStop.END) }
        val content = world(model).planner.draft(TEST_USER, WEEK)
        assertThat(content.source).isEqualTo(PlanSource.MODEL)
        assertThat(content.workouts).hasSize(1)
        assertThat(model.requests.map { it.purpose }).containsExactly(ModelPurpose.DRAFT_WEEK, ModelPurpose.REPAIR_WEEK)
    }

    @Test
    fun `malformed JSON that stays malformed after the repairs ends as a FALLBACK with reason FAILED`() {
        val model = FakeLanguageModel.replying("not json at all")
        val content = world(model).planner.draft(TEST_USER, WEEK)
        assertThat(content.source).isEqualTo(PlanSource.FALLBACK)
        assertThat(content.fallbackReason).isEqualTo(FallbackReason.FAILED)
        assertThat(model.requests).hasSize(3)
    }

    @Test
    fun `a model that fails on every call ends as FALLBACK FAILED`() {
        for (failure in listOf<() -> Nothing>({ throw ModelException.Unavailable("x") }, { throw ModelException.RateLimited("x") }, { throw ModelException.Rejected("x") })) {
            val model = FakeLanguageModel { _, _ -> failure() }
            val content = world(model).planner.draft(TEST_USER, WEEK)
            assertThat(content).matches { it.source == PlanSource.FALLBACK && it.fallbackReason == FallbackReason.FAILED }
        }
    }

    @Test
    fun `a refused reply counts as no usable answer`() {
        val model = FakeLanguageModel { _, _ -> ModelReply(null, emptyList(), ModelStop.REFUSED) }
        assertThat(world(model).planner.draft(TEST_USER, WEEK).fallbackReason).isEqualTo(FallbackReason.FAILED)
    }

    @Test
    fun `a failing repair call keeps the plan of the first reply, fixed`() {
        val model = FakeLanguageModel { _, n -> if (n == 1) ModelReply(planJson(w(day(1), intensity = "HARD")), emptyList(), ModelStop.END) else throw ModelException.Unavailable("x") }
        val world = world(model)
        world.sig.current = signals(weekVerdict = WeekVerdict.WATCH)
        val content = world.planner.draft(TEST_USER, WEEK)
        assertThat(content.source).isEqualTo(PlanSource.MODEL)
        assertThat(content.workouts.single()).matches { it.intensity == Intensity.NORMAL && it.adjustedBy == listOf("G2") }
    }

    @Test
    fun `without the opt-in nothing goes to the model and the plan is a FALLBACK with reason OFF`() {
        val model = FakeLanguageModel { _, _ -> error("the model must not be called") }
        val world = PlannerWorld(model = model) // not enabled
        val content = world.planner.draft(TEST_USER, WEEK)
        assertThat(content).matches { it.source == PlanSource.FALLBACK && it.fallbackReason == FallbackReason.OFF }
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `an opted in user whose model is NOT_CONFIGURED gets a FALLBACK with that reason`() {
        val model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("the model must not be called") }
        val world = PlannerWorld(model = model).apply { enable() }
        assertThat(world.planner.draft(TEST_USER, WEEK).fallbackReason).isEqualTo(FallbackReason.NOT_CONFIGURED)
    }

    @Test
    fun `the request carries the language and meals come with the recipe name`() {
        val meal = """{"date":"${day(1)}","slot":"DINNER","recipeId":"r-soup","servings":2}"""
        val model = FakeLanguageModel.replying(planJson(w(day(2)), meals = meal))
        val world = world(model).apply { profiles.rows[TEST_USER] = profiles.rows.getValue(TEST_USER).copy(language = "en") }
        val content = world.planner.draft(TEST_USER, WEEK)
        assertThat(model.requests.single().system).contains("English")
        assertThat(content.meals.single()).matches { it.recipeName == "Linzensoep" && it.kcalPerServing == 420.0 && it.slot == MealSlot.DINNER }
    }

    @Test
    fun `an unexpected failure marks the plan FAILED and a new draft is then possible`() {
        val world = world(FakeLanguageModel.replying(planJson()))
        val id = world.planner.startDraft(TEST_USER, WEEK, null)
        world.sig.current = signals()
        world.recipes.recipes = emptyList()
        val broken = object : dev.opencoach.core.plan.port.MealieRecipeQueries { override fun recipes(userId: dev.opencoach.core.model.UserId) = error("boom") }
        val planner = WeekPlannerService(world.plans, world.profiles.changes, PlannerContexts(world.sig, world.calendar, broken, dev.opencoach.core.weight.WeightService(FakeWeightQueries(), world.clock, ZONE), world.workouts, world.clock, ZONE), world.models, world.writer, world.clock, ZONE)
        planner.generate(TEST_USER, id)
        assertThat(world.plans.plan(TEST_USER, id)?.status).isEqualTo(PlanStatus.FAILED)
        assertThat(world.planner.startDraft(TEST_USER, WEEK, null)).isNotEqualTo(id)
    }

    // ------------------------------------------------------------------------------------------- lifecycle

    @Test
    fun `a second draft for the week is refused while one is generating or open, a past week is refused`() {
        val world = world(FakeLanguageModel.replying(planJson()))
        val id = world.planner.startDraft(TEST_USER, WEEK, "en")
        assertThat(world.profiles.rows.getValue(TEST_USER).language).isEqualTo("en")
        assertThatThrownBy { world.planner.startDraft(TEST_USER, WEEK, null) }.isInstanceOf(PlannerException::class.java).matches { (it as PlannerException).error == PlannerError.DRAFT_EXISTS }
        world.planner.generate(TEST_USER, id)
        assertThatThrownBy { world.planner.startDraft(TEST_USER, WEEK, null) }.matches { (it as PlannerException).error == PlannerError.DRAFT_EXISTS }
        world.clock.now = instantAt(day(7), "09:00")
        assertThatThrownBy { world.planner.startDraft(TEST_USER, WEEK, null) }.matches { (it as PlannerException).error == PlannerError.PAST_WEEK }
        assertThatThrownBy { world.planner.startDraft(TEST_USER, WEEK.plusDays(7), "fr") }.matches { (it as PlannerException).error == PlannerError.INVALID_LANGUAGE }
    }

    private fun draftOf(world: PlannerWorld, meals: String = ""): Long {
        world.recipes.recipes = listOf(SOUP, CURRY)
        val model = FakeLanguageModel.replying(planJson(w(day(1)), meals = meals))
        world.models = dev.opencoach.core.coach.FakeLanguageModels(model)
        val id = world.planner.startDraft(TEST_USER, WEEK, null)
        world.planner.generate(TEST_USER, id)
        return id
    }

    @Test
    fun `accepting a draft archives the previously accepted plan of the week and a draft is needed`() {
        val world = world(FakeLanguageModel.replying(""))
        val first = draftOf(world)
        val accepted = world.planner.accept(TEST_USER, first)
        assertThat(world.plans.plan(TEST_USER, first)?.status).isEqualTo(PlanStatus.ACCEPTED)
        assertThat(accepted.weekStart).isEqualTo(WEEK)
        assertThatThrownBy { world.planner.accept(TEST_USER, first) }.matches { (it as PlannerException).error == PlannerError.NOT_A_DRAFT }
        assertThatThrownBy { world.planner.accept(TEST_USER, 999) }.matches { (it as PlannerException).error == PlannerError.PLAN_NOT_FOUND }

        val second = draftOf(world)
        world.planner.accept(TEST_USER, second)
        assertThat(world.plans.plan(TEST_USER, first)?.status).isEqualTo(PlanStatus.ARCHIVED)
        assertThat(world.plans.plan(TEST_USER, second)?.status).isEqualTo(PlanStatus.ACCEPTED)
    }

    @Test
    fun `accept writes the meals to Mealie, a failure marks the plan FAILED and the retry sends only what is missing`() {
        val world = world(FakeLanguageModel.replying(""))
        val meals = """{"date":"${day(1)}","slot":"DINNER","recipeId":"r-soup","servings":2},{"date":"${day(2)}","slot":"DINNER","recipeId":"r-curry","servings":2}"""
        val id = draftOf(world, meals)
        val accepted = world.planner.accept(TEST_USER, id)
        assertThat(world.plans.plan(TEST_USER, id)?.mealieSync).isEqualTo(MealieSync.PENDING)

        world.writer.failFor = setOf("r-curry")
        world.planner.afterAccept(TEST_USER, id, accepted.archivedPlanIds)
        assertThat(world.plans.plan(TEST_USER, id)?.mealieSync).isEqualTo(MealieSync.FAILED)
        assertThat(world.plans.meals(TEST_USER, id).associate { it.recipeId to it.mealieStatus }).containsEntry("r-soup", MealieSync.DONE).containsEntry("r-curry", MealieSync.FAILED)
        assertThat(world.writer.created.map { it.third }).containsExactly("r-soup")

        world.writer.failFor = emptySet()
        world.planner.prepareMealieRetry(TEST_USER, id)
        assertThat(world.plans.plan(TEST_USER, id)?.mealieSync).isEqualTo(MealieSync.PENDING)
        world.planner.syncMeals(TEST_USER, id)
        assertThat(world.plans.plan(TEST_USER, id)?.mealieSync).isEqualTo(MealieSync.DONE)
        assertThat(world.writer.created.map { it.third }).containsExactly("r-soup", "r-curry") // r-soup was not sent twice
        assertThat(world.plans.meals(TEST_USER, id).all { it.mealieEntryId != null }).isTrue()
    }

    /** The sync ends between what a retry reads and what it writes: the second tap of "Opnieuw", while the first one's sync is creating the entry. */
    @Test
    fun `a retry prepared while a sync is creating the entry leaves that one entry`() {
        val world = world(FakeLanguageModel.replying(""))
        val id = draftOf(world, """{"date":"${day(1)}","slot":"DINNER","recipeId":"r-soup","servings":2}""")
        world.planner.accept(TEST_USER, id)
        var ended = false
        fun firstSyncEnds() {
            if (!ended) { ended = true; world.planner.syncMeals(TEST_USER, id) }
        }
        world.plans.afterMealsRead = ::firstSyncEnds

        world.planner.prepareMealieRetry(TEST_USER, id)
        world.plans.afterMealsRead = {}
        firstSyncEnds() // at the latest now
        world.planner.syncMeals(TEST_USER, id) // the retry's own sync, behind it on the executor

        assertThat(world.writer.created).describedAs("never twice").hasSize(1)
        assertThat(world.plans.meals(TEST_USER, id).single()).matches { it.mealieEntryId == "entry-1" && it.mealieStatus == MealieSync.DONE }
        assertThat(world.plans.plan(TEST_USER, id)?.mealieSync).isEqualTo(MealieSync.DONE)
        world.planner.prepareMealieRetry(TEST_USER, id)
        assertThat(world.plans.plan(TEST_USER, id)?.mealieSync).describedAs("nothing is open: nothing to send").isEqualTo(MealieSync.DONE)
    }

    @Test
    fun `a plan without meals has mealieSync NONE and the retry needs an accepted plan`() {
        val world = world(FakeLanguageModel.replying(""))
        val id = draftOf(world)
        assertThatThrownBy { world.planner.prepareMealieRetry(TEST_USER, id) }.matches { (it as PlannerException).error == PlannerError.NOT_ACCEPTED }
        world.planner.accept(TEST_USER, id)
        world.planner.afterAccept(TEST_USER, id, emptyList())
        assertThat(world.plans.plan(TEST_USER, id)?.mealieSync).isEqualTo(MealieSync.NONE)
    }

    @Test
    fun `re-accepting deletes only the Mealie entries OpenCoach created for the replaced plan, discarding an accepted plan too`() {
        val world = world(FakeLanguageModel.replying(""))
        val meal = """{"date":"${day(1)}","slot":"DINNER","recipeId":"r-soup","servings":2}"""
        val first = draftOf(world, meal)
        world.planner.afterAccept(TEST_USER, first, world.planner.accept(TEST_USER, first).archivedPlanIds)
        assertThat(world.writer.created).hasSize(1)

        val second = draftOf(world, meal)
        val accepted = world.planner.accept(TEST_USER, second)
        assertThat(accepted.archivedPlanIds).containsExactly(first)
        world.planner.afterAccept(TEST_USER, second, accepted.archivedPlanIds)
        assertThat(world.writer.deleted).containsExactly("entry-1")

        // Discarding only changes the status; the caller deletes the entries off the request thread (R24.4).
        world.planner.discard(TEST_USER, second)
        assertThat(world.writer.deleted).containsExactly("entry-1")
        world.planner.deleteEntriesOf(TEST_USER, second) // the executor task reads the ids when it runs
        assertThat(world.writer.deleted).containsExactly("entry-1", "entry-2")
        assertThat(world.plans.plan(TEST_USER, second)?.status).isEqualTo(PlanStatus.DISCARDED)
        assertThatThrownBy { world.planner.discard(TEST_USER, 999) }.matches { (it as PlannerException).error == PlannerError.PLAN_NOT_FOUND }
    }

    @Test
    fun `a manual status sets statusManual and PLANNED clears the activity`() {
        val world = world(FakeLanguageModel.replying(""))
        val id = draftOf(world)
        val itemId = world.plans.workouts(TEST_USER, id).single().id
        assertThatThrownBy { world.planner.setWorkoutStatus(TEST_USER, itemId, WorkoutStatus.DONE) }.matches { (it as PlannerException).error == PlannerError.NOT_ACCEPTED }
        world.planner.accept(TEST_USER, id)
        val done = world.planner.setWorkoutStatus(TEST_USER, itemId, WorkoutStatus.DONE)
        assertThat(done).matches { it.status == WorkoutStatus.DONE && it.statusManual }
        world.plans.linkActivity(TEST_USER, itemId, 77)
        val planned = world.planner.setWorkoutStatus(TEST_USER, itemId, WorkoutStatus.PLANNED)
        assertThat(planned).matches { it.status == WorkoutStatus.PLANNED && it.statusManual && it.activityId == null }
        assertThatThrownBy { world.planner.setWorkoutStatus(TEST_USER, itemId, WorkoutStatus.MOVED) }.matches { (it as PlannerException).error == PlannerError.INVALID_STATUS }
        assertThatThrownBy { world.planner.setWorkoutStatus(TEST_USER, 4242, WorkoutStatus.DONE) }.matches { (it as PlannerException).error == PlannerError.PLANNED_WORKOUT_NOT_FOUND }
    }

    // --------------------------------------------------------------------------------------- data minimisation

    @Test
    fun `the context sent to the model carries only computed facts, never a calendar title, link, token or address`() {
        val world = PlannerWorld().apply { enable(CoachProfile(goalText = "run a 10k", notes = "no weights")) }
        world.calendar.intervals += dev.opencoach.core.planner.port.BusyInterval(instantAt(day(1), "09:00"), instantAt(day(1), "17:00"), false)
        val json = world.contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER)).toJson()
        val tree = MiniJson.parse(json) as Map<*, *>
        assertThat(tree.keys).containsExactlyInAnyOrder("today", "week", "profile", "body", "history", "weight", "nutrition", "calendar", "recipes", "rules")
        // ADR 0022 section 5: numbers only, no food names.
        assertThat((tree["nutrition"] as Map<*, *>).keys).containsExactlyInAnyOrder(
            "targetKcal", "proteinTargetG", "todayIntakeKcal", "todayProteinG", "avg7IntakeKcal", "avg7TargetKcal", "completeDays7", "source",
            "carbGuide", "trainingMinutesToday", // ADR 0022 F22: the carb numbers join only with the guide on (CarbContextTest)
            "weightDirection", "paceKgPerWeek", "surplusKcal", // ADR 0022 F23: names and numbers only
        )
        val calendar = (tree["calendar"] as List<*>)[1] as Map<*, *>
        assertThat(calendar["busy"]).isEqualTo(listOf(mapOf("start" to "09:00", "end" to "17:00")))
        assertThat(json).contains("run a 10k").contains("Linzensoep").doesNotContain("http").doesNotContainIgnoringCase("token").doesNotContain("@")
        assertThat(json).contains(LocalTime.of(6, 30).toString())
    }

    @Test
    fun `the context names the planned weigh days as a plain fact, in week order (ADR 0022 F25 4)`() {
        val world = PlannerWorld().apply { enable(CoachProfile(weighDays = setOf(java.time.DayOfWeek.FRIDAY, java.time.DayOfWeek.MONDAY))) }
        val profile = (MiniJson.parse(world.contexts.context(TEST_USER, WEEK, world.profiles.rows.getValue(TEST_USER)).toJson()) as Map<*, *>)["profile"] as Map<*, *>
        assertThat(profile["weighDays"]).isEqualTo(listOf("MONDAY", "FRIDAY"))
        val none = PlannerWorld().apply { enable(CoachProfile()) }
        val empty = (MiniJson.parse(none.contexts.context(TEST_USER, WEEK, none.profiles.rows.getValue(TEST_USER)).toJson()) as Map<*, *>)["profile"] as Map<*, *>
        assertThat(empty["weighDays"]).describedAs("no plan").isEqualTo(emptyList<String>())
    }
}

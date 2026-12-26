package dev.opencoach.core.coach

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FakeFoodRepository
import dev.opencoach.core.food.FakePlannedMeals
import dev.opencoach.core.food.FakeProductSource
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodSource
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.InvalidFoodSourceException
import dev.opencoach.core.food.Micro
import dev.opencoach.core.food.Micros
import dev.opencoach.core.food.Nova
import dev.opencoach.core.food.NovaSource
import dev.opencoach.core.shared.NestedTransaction
import dev.opencoach.core.profile.CoachProfile
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.planner.clockAt
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import dev.opencoach.core.plan.MealSlot
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0025 sections 2 and 5: the tap on a card runs once, through the app's own services, and says what happened. */
class CoachActionServiceTest {
    private val today = LocalDate.parse("2026-11-30")
    private val clock = clockAt(today)
    private val foodRepo = FakeFoodRepository()
    private val actions = FakeCoachActions()
    private val profiles = FakeProfiles()
    private val recipes = FakeRecipes(emptyList())
    private val food = FoodService(foodRepo, FakePlannedMeals(), recipes, FoodProductService(foodRepo, FakeProductSource(), clock), clock, ZoneOffset.UTC, profiles)

    /** A savepoint over the fake food log: what the block inserted is deleted again when it throws. */
    private inner class RollbackNested(private val repo: FakeFoodRepository) : NestedTransaction {
        var rollbacks = 0

        override fun run(block: () -> Unit) {
            val before = repo.entries(TEST_USER, today).map { it.id }.toSet()
            try {
                block()
            } catch (e: Throwable) {
                repo.entries(TEST_USER, today).filter { it.id !in before }.forEach { repo.delete(TEST_USER, it.id) }
                rollbacks++
                throw e
            }
        }
    }

    private val nested = RollbackNested(foodRepo)
    private val service = CoachActionService(actions, food, profiles.changes, clock, ZoneOffset.UTC, nested)

    private val bread = EstimatedItem("Brood met kaas", 2.0, FoodUnit.SERVING, 320.0, 16.0, 38.0, 10.0)
    private val coffee = EstimatedItem("Koffie", 200.0, FoodUnit.MILLILITRE, 2.0, null, null, null)

    private fun foodCard(userId: dev.opencoach.core.model.UserId = TEST_USER, vararg items: EstimatedItem, dropped: Int = 0) =
        actions.insert(userId, 1, FoodLogPayload(today, FoodSlot.BREAKFAST, items.toList(), dropped), clock.instant())

    private fun profileCard(vararg changes: ProfileChange) = actions.insert(TEST_USER, 1, ProfilePayload(changes.toList()), clock.instant())

    private fun entries() = foodRepo.entries(TEST_USER, today)

    @Test
    fun `accepting a food card stores the micros of an item with its entry (ADR 0041)`() {
        val apple = EstimatedItem("Appel", 100.0, FoodUnit.GRAM, 52.0, 0.3, 14.0, 0.2, micros = Micros(mapOf(Micro.VITAMIN_C to 4.6, Micro.FIBRE to 2.4)))
        val card = foodCard(TEST_USER, apple, coffee)

        service.accept(TEST_USER, card.id)

        assertThat(entries().map { it.name to it.micros }).containsExactly("Appel" to apple.micros, "Koffie" to null)
    }

    @Test
    fun `row 14 - accepting a food card stores each item's NOVA group as an ESTIMATE entry's (ADR 0042)`() {
        val cola = EstimatedItem("Cola", 330.0, FoodUnit.MILLILITRE, 139.0, 0.0, 35.0, 0.0, nova = Nova(4, NovaSource.ESTIMATE))

        service.accept(TEST_USER, foodCard(TEST_USER, cola, coffee).id)

        assertThat(entries().map { it.name to it.nova }).containsExactly("Cola" to Nova(4, NovaSource.ESTIMATE), "Koffie" to null)
    }

    @Test
    fun `row 15 - accepting a fixed meal card keeps each item's NOVA group in the profile`() {
        val cola = bread.copy(name = "Cola", nova = Nova(4, NovaSource.ESTIMATE))
        val card = actions.insert(TEST_USER, 1, FixedMealPayload(MealSlot.BREAKFAST, "Ontbijt", DayOfWeek.entries, listOf(cola, coffee)), clock.instant())

        service.accept(TEST_USER, card.id)

        assertThat(profiles.rows.getValue(TEST_USER).fixedMeals.single().items.map { it.nova }).containsExactly(Nova(4, NovaSource.ESTIMATE), null)
    }

    @Test
    fun `a fixed breakfast made again with micros replaces the old one, and logging it stores them with the entries (ADR 0041 V17)`() {
        val micros = Micros(mapOf(Micro.FIBRE to 4.2, Micro.CALCIUM to 310.0))
        service.accept(TEST_USER, actions.insert(TEST_USER, 1, FixedMealPayload(MealSlot.BREAKFAST, "Ontbijt", DayOfWeek.entries, listOf(bread, coffee)), clock.instant()).id)

        service.accept(TEST_USER, actions.insert(TEST_USER, 2, FixedMealPayload(MealSlot.BREAKFAST, "Ontbijt", DayOfWeek.entries, listOf(bread.copy(micros = micros), coffee)), clock.instant()).id)

        val meal = profiles.rows.getValue(TEST_USER).fixedMeals.single()
        assertThat(meal.items).containsExactly(bread.copy(micros = micros), coffee)
        food.addAll(TEST_USER, dev.opencoach.core.food.EntryCommand(date = today, slot = FoodSlot.BREAKFAST, source = FoodSource.PLANNED, fixedMealId = meal.id))
        assertThat(entries().map { it.name to it.micros }).containsExactly("Brood met kaas" to micros, "Koffie" to null)
    }

    @Test
    fun `a fixed meal card with a fill day also gives today's logged items their micros, and one without it leaves them alone (ADR 0041 V18)`() {
        val micros = Micros(mapOf(Micro.FIBRE to 4.2))
        service.accept(TEST_USER, foodCard(TEST_USER, bread, coffee).id)
        val logged = entries()
        val again = FixedMealPayload(MealSlot.BREAKFAST, "Ontbijt", DayOfWeek.entries, listOf(bread.copy(micros = micros), coffee))

        service.accept(TEST_USER, actions.insert(TEST_USER, 2, again, clock.instant()).id)
        assertThat(entries()).describedAs("the card did not say it").isEqualTo(logged)

        service.accept(TEST_USER, actions.insert(TEST_USER, 3, again.copy(fillDate = today), clock.instant()).id)
        assertThat(entries()).containsExactly(logged[0].copy(micros = micros), logged[1])
        assertThat(profiles.rows.getValue(TEST_USER).fixedMeals.single().items.first().micros).isEqualTo(micros)
    }

    @Test
    fun `accepting a food card creates one estimate entry per item, once, and the card is DONE with its text and refresh`() {
        val card = foodCard(TEST_USER, bread, coffee)
        assertThat(entries()).describedAs("nothing is logged before the tap").isEmpty()

        val outcome = service.accept(TEST_USER, card.id) as ActionOutcome.Decided

        assertThat(entries().map { it.name to it.source }).containsExactly("Brood met kaas" to FoodSource.ESTIMATE, "Koffie" to FoodSource.ESTIMATE)
        assertThat(entries().first()).matches { it.slot == FoodSlot.BREAKFAST && it.kcal == 320.0 && it.proteinG == 16.0 && it.amount == 2.0 && it.unit == FoodUnit.SERVING }
        assertThat(outcome.card).matches { it.status == "DONE" && it.doneText == "Toegevoegd bij ontbijt." && it.refresh == listOf("food") }
        assertThat(actions.of(TEST_USER).single()).matches { it.status == ActionStatus.DONE && it.decidedAt == clock.instant() }
    }

    @Test
    fun `a second accept of the same card is closed and creates nothing more`() {
        val card = foodCard(TEST_USER, bread)
        service.accept(TEST_USER, card.id)

        assertThat(service.accept(TEST_USER, card.id)).isEqualTo(ActionOutcome.Closed)
        assertThat(service.dismiss(TEST_USER, card.id)).isEqualTo(ActionOutcome.Closed)

        assertThat(entries()).hasSize(1)
    }

    @Test
    fun `another user's card and a missing card are not found, and nothing is created`() {
        val theirs = foodCard(OTHER_USER, bread)

        assertThat(service.accept(TEST_USER, theirs.id)).isEqualTo(ActionOutcome.NotFound)
        assertThat(service.dismiss(TEST_USER, theirs.id)).isEqualTo(ActionOutcome.NotFound)
        assertThat(service.accept(TEST_USER, 9999)).isEqualTo(ActionOutcome.NotFound)

        assertThat(foodRepo.entries(OTHER_USER, today)).isEmpty()
        assertThat(entries()).isEmpty()
        assertThat(actions.of(OTHER_USER).single().status).isEqualTo(ActionStatus.OPEN)
    }

    @Test
    fun `dismissing a card changes nothing but its status and gives the dismissed text`() {
        val card = foodCard(TEST_USER, bread)

        val outcome = service.dismiss(TEST_USER, card.id) as ActionOutcome.Decided

        assertThat(outcome.card).matches { it.status == "DISMISSED" && it.doneText == "Niet gedaan." }
        assertThat(entries()).isEmpty()
        assertThat(service.accept(TEST_USER, card.id)).isEqualTo(ActionOutcome.Closed)
    }

    @Test
    fun `a food card the service rejects now is FAILED with an error code, writes no entry, and says so`() {
        val broken = EstimatedItem("Te veel", 1.0, FoodUnit.SERVING, 9000.0, null, null, null) // S1 refuses it
        val card = foodCard(TEST_USER, bread, broken)

        val outcome = service.accept(TEST_USER, card.id) as ActionOutcome.Invalid

        assertThat(outcome.card).matches { it.status == "FAILED" && it.doneText == "Dit lukte niet meer; er is niets veranderd." }
        assertThat(entries()).describedAs("not even the valid item: all or nothing").isEmpty()
        assertThat(actions.of(TEST_USER).single()).matches { it.status == ActionStatus.FAILED && it.errorCode == "INVALID" }
        assertThat(service.accept(TEST_USER, card.id)).isEqualTo(ActionOutcome.Closed)
    }

    @Test
    fun `a failure on the second item rolls the first back in the savepoint before the card turns FAILED`() {
        // S1 passes (the pre-check cannot see it): the food service itself refuses the second insert.
        val flaky = object : dev.opencoach.core.food.port.FoodRepository by foodRepo {
            var inserts = 0
            override fun insert(userId: dev.opencoach.core.model.UserId, entry: dev.opencoach.core.food.NewFoodEntry, now: java.time.Instant): dev.opencoach.core.food.FoodEntry {
                if (++inserts == 2) throw InvalidFoodSourceException()
                return foodRepo.insert(userId, entry, now)
            }
        }
        val flakyFood = FoodService(flaky, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(foodRepo, FakeProductSource(), clock), clock, ZoneOffset.UTC, profiles)
        val card = foodCard(TEST_USER, bread, coffee)
        var decidedAfterRollback = false
        val checking = object : dev.opencoach.core.coach.port.CoachActionRepository by actions {
            override fun decide(userId: dev.opencoach.core.model.UserId, id: Long, status: ActionStatus, errorCode: String?, now: java.time.Instant) {
                decidedAfterRollback = nested.rollbacks == 1 && entries().isEmpty()
                actions.decide(userId, id, status, errorCode, now)
            }
        }

        val outcome = CoachActionService(checking, flakyFood, profiles.changes, clock, ZoneOffset.UTC, nested).accept(TEST_USER, card.id)

        assertThat(outcome).isInstanceOf(ActionOutcome.Invalid::class.java)
        assertThat(entries()).describedAs("item 1 is not left behind under a nothing-changed card").isEmpty()
        assertThat(decidedAfterRollback).describedAs("the savepoint was rolled back before the FAILED status was written").isTrue()
        assertThat(actions.of(TEST_USER).single().status).isEqualTo(ActionStatus.FAILED)
    }

    @Test
    fun `accepting a profile card writes only its fields and never touches enabled or an edit made since`() {
        profiles.rows[TEST_USER] = CoachProfile(enabled = true, notes = "oud")
        val card = profileCard(ProfileChange("goalText", "Sterker worden"), ProfileChange("intakeDone", "true"))
        profiles.rows[TEST_USER] = profiles.rows.getValue(TEST_USER).copy(enabled = false, notes = "eigen notitie") // meanwhile

        val outcome = service.accept(TEST_USER, card.id) as ActionOutcome.Decided

        val saved = profiles.rows.getValue(TEST_USER)
        assertThat(saved).matches { it.goalText == "Sterker worden" && it.intakeDone && !it.enabled && it.notes == "eigen notitie" }
        assertThat(outcome.card).matches { it.status == "DONE" && it.doneText == "Opgeslagen in je profiel." && it.refresh == listOf("profile") }
    }

    @Test
    fun `accepting a carbGuide card turns the guide on and nothing else, the person's tap is the consent (ADR 0022 F22)`() {
        profiles.rows[TEST_USER] = CoachProfile(enabled = true, notes = "blijft")
        val card = profileCard(ProfileChange("carbGuide", "true"))

        val outcome = service.accept(TEST_USER, card.id) as ActionOutcome.Decided

        assertThat(profiles.rows.getValue(TEST_USER)).matches { it.carbGuide && it.enabled && it.notes == "blijft" }
        assertThat(outcome.card.status).isEqualTo("DONE")
    }

    @Test
    fun `accepting a weighDays card writes the plan and nothing else, and update_profile refuses a day that is not one (ADR 0022 F25)`() {
        profiles.rows[TEST_USER] = CoachProfile(enabled = true, notes = "blijft", carbGuide = true)
        val card = profileCard(ProfileChange("weighDays", "[\"monday\", 3, \"FRIDAY\"]"))

        service.accept(TEST_USER, card.id) as ActionOutcome.Decided

        assertThat(profiles.rows.getValue(TEST_USER)).matches {
            it.weighDays == setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.FRIDAY) && it.notes == "blijft" && it.carbGuide
        }
        assertThat(dev.opencoach.core.chat.ChatTools.PROFILE_FIELDS).contains("weighDays")
        assertThat(dev.opencoach.core.profile.ProfileFields.apply(CoachProfile(weighDays = setOf(java.time.DayOfWeek.MONDAY)), "weighDays", "[]").weighDays).isEmpty()
        for (bad in listOf("[8]", "[0]", "[\"Maandag\"]", "\"MONDAY\"", "[1.5]")) {
            org.junit.jupiter.api.assertThrows<RuntimeException>(bad) { dev.opencoach.core.profile.ProfileFields.apply(CoachProfile(), "weighDays", bad) }
        }
    }

    @Test
    fun `update_profile accepts carbGuide as a boolean and refuses anything else`() {
        assertThat(dev.opencoach.core.chat.ChatTools.PROFILE_FIELDS).contains("carbGuide")
        assertThat(dev.opencoach.core.profile.ProfileFields.apply(CoachProfile(), "carbGuide", "TRUE").carbGuide).isTrue()
        org.junit.jupiter.api.assertThrows<IllegalArgumentException> { dev.opencoach.core.profile.ProfileFields.apply(CoachProfile(), "carbGuide", "misschien") }
    }

    @Test
    fun `a profile card that is out of range now is FAILED and the profile stays as it was`() {
        profiles.rows[TEST_USER] = CoachProfile(enabled = true)
        val card = profileCard(ProfileChange("weightGoalKg", "5"))

        val outcome = service.accept(TEST_USER, card.id) as ActionOutcome.Invalid

        assertThat(outcome.card.status).isEqualTo("FAILED")
        assertThat(profiles.rows.getValue(TEST_USER).weightGoalKg).isNull()
    }

    @Test
    fun `a profile card that is fine alone but impossible with the profile as it is at the tap saves nothing, is FAILED and answers INVALID (ADR 0048 R7)`() {
        profiles.rows[TEST_USER] = CoachProfile(enabled = true) // earliest 06:30, latest end 21:30: the card's earliest 08:00 is fine
        val card = profileCard(ProfileChange("earliest", "08:00"))
        val meanwhile = profiles.rows.getValue(TEST_USER).copy(latestEnd = java.time.LocalTime.of(7, 30), notes = "eigen notitie") // 08:00 is not before 07:30
        profiles.rows[TEST_USER] = meanwhile

        val outcome = service.accept(TEST_USER, card.id)

        assertThat(outcome).isInstanceOf(ActionOutcome.Invalid::class.java)
        val shown = (outcome as ActionOutcome.Invalid).card
        assertThat(shown.status).isEqualTo("FAILED")
        assertThat(profiles.rows.getValue(TEST_USER)).describedAs("nothing is written, also not the fields that would fit").isEqualTo(meanwhile)
        assertThat(actions.of(TEST_USER).single()).matches { it.status == ActionStatus.FAILED && it.errorCode == "INVALID" }
        assertThat(service.accept(TEST_USER, card.id)).describedAs("the card is closed").isEqualTo(ActionOutcome.Closed)
    }

    private fun fixedCard(slot: MealSlot = MealSlot.BREAKFAST, days: List<DayOfWeek> = DayOfWeek.entries, name: String = "Boterham met kaas") =
        actions.insert(TEST_USER, 1, FixedMealPayload(slot, name, days, listOf(bread)), clock.instant())

    @Test
    fun `accepting a fixed meal card adds the meal to the profile with an id, only fixedMeals changes, and the card says so`() {
        profiles.rows[TEST_USER] = CoachProfile(enabled = true, notes = "blijft")
        val card = fixedCard(days = listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY))

        val outcome = service.accept(TEST_USER, card.id) as ActionOutcome.Decided

        val saved = profiles.rows.getValue(TEST_USER)
        assertThat(saved.fixedMeals.single()).matches { it.id.isNotBlank() && it.slot == MealSlot.BREAKFAST && it.name == "Boterham met kaas" && it.weekdays == listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY) && it.items == listOf(bread) }
        assertThat(saved).matches { it.enabled && it.notes == "blijft" }
        assertThat(outcome.card).matches {
            it.status == "DONE" && it.kind == "FIXED_MEAL" && it.doneText == "Ontbijt staat nu als vaste maaltijd in je plan." && it.refresh == listOf("profile", "food", "week")
        }
        assertThat(entries()).describedAs("nothing is logged by making it fixed").isEmpty()
    }

    @Test
    fun `a fixed meal card takes only the overlapping days from the meal of the same slot and leaves other slots alone`() {
        val first = fixedCard(days = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), name = "Oud")
        service.accept(TEST_USER, first.id)
        service.accept(TEST_USER, fixedCard(MealSlot.LUNCH, name = "Lunch").id)

        service.accept(TEST_USER, fixedCard(days = listOf(DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY), name = "Nieuw").id)

        val meals = profiles.rows.getValue(TEST_USER).fixedMeals
        assertThat(meals.map { it.name to it.weekdays }).containsExactly(
            "Oud" to listOf(DayOfWeek.MONDAY), "Lunch" to DayOfWeek.entries, "Nieuw" to listOf(DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY),
        )

        service.accept(TEST_USER, fixedCard(days = listOf(DayOfWeek.MONDAY), name = "Nog nieuwer").id)

        assertThat(profiles.rows.getValue(TEST_USER).fixedMeals.map { it.name }).describedAs("Oud has no day left and goes").containsExactly("Lunch", "Nieuw", "Nog nieuwer")
    }

    @Test
    fun `dismissing a fixed meal card changes nothing, and a list that would be invalid now makes it FAILED`() {
        profiles.rows[TEST_USER] = CoachProfile(enabled = true)
        val dismissed = fixedCard()
        assertThat((service.dismiss(TEST_USER, dismissed.id) as ActionOutcome.Decided).card.status).isEqualTo("DISMISSED")
        assertThat(profiles.rows.getValue(TEST_USER).fixedMeals).isEmpty()

        val broken = actions.insert(TEST_USER, 1, FixedMealPayload(MealSlot.LUNCH, "Kapot", DayOfWeek.entries, listOf(bread.copy(kcal = 9000.0))), clock.instant())
        val outcome = service.accept(TEST_USER, broken.id) as ActionOutcome.Invalid

        assertThat(outcome.card.status).isEqualTo("FAILED")
        assertThat(profiles.rows.getValue(TEST_USER).fixedMeals).isEmpty()
    }

    @Test
    fun `a fixed meal made while today's slot holds entries is marked madeFrom today, one made without entries is not`() {
        foodRepo.insert(TEST_USER, dev.opencoach.core.food.NewFoodEntry(today, FoodSlot.BREAKFAST, FoodSource.QUICK, "Brood", 1.0, FoodUnit.SERVING, 200.0, null, null, null, null, null, null), clock.instant())

        service.accept(TEST_USER, fixedCard().id)
        service.accept(TEST_USER, fixedCard(MealSlot.DINNER, name = "Avond").id)

        val meals = profiles.rows.getValue(TEST_USER).fixedMeals
        assertThat(meals.map { it.name to it.madeFrom }).containsExactly("Boterham met kaas" to today, "Avond" to null)
        assertThat(meals.map { it.since }).describedAs("both are new today").containsOnly(today)
    }

    @Test
    fun `the fixed meal card is rendered with the lines of a food card and the weekday words`() {
        val every = ActionCards.render(CoachAction(5, 1, ActionStatus.OPEN, FixedMealPayload(MealSlot.DINNER, "X", DayOfWeek.entries, listOf(bread)), clock.instant(), null, null), "nl", today)
        val some = ActionCards.render(CoachAction(5, 1, ActionStatus.OPEN, FixedMealPayload(MealSlot.LUNCH, "X", listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), listOf(bread)), clock.instant(), null, null), "en", today)

        assertThat(every).matches { it.title == "Vaste maaltijd instellen · avondeten, elke dag" && it.confirmLabel == "Instellen" && it.doneText == null }
        assertThat(every.lines).containsExactly("Brood met kaas · 2 porties · 320 kcal", "Samen 320 kcal, 16 g eiwit")
        assertThat(some).matches { it.title == "Set a fixed meal · lunch, Mon, Wed, Sun" && it.confirmLabel == "Set" }
    }

    @Test
    fun `the card texts follow the language of the profile`() {
        profiles.rows[TEST_USER] = CoachProfile(enabled = true, language = "en")
        val card = foodCard(TEST_USER, bread)

        val outcome = service.accept(TEST_USER, card.id) as ActionOutcome.Decided

        assertThat(outcome.card).matches { it.title == "Log food · breakfast, today" && it.doneText == "Added to breakfast." && it.confirmLabel == "Add" && it.dismissLabel == "Not now" }
    }

    // ------------------------------------------------------------------------------------------------ ADR 0025 A11: food edit and delete

    private fun loggedEntry() = food.add(
        TEST_USER,
        dev.opencoach.core.food.EntryCommand(date = today, slot = FoodSlot.LUNCH, source = FoodSource.ESTIMATE, name = "Brood", amount = 2.0, unit = FoodUnit.SERVING, kcal = 320.0, proteinG = 16.0, carbsG = 38.0, fatG = 10.0),
    )

    private fun editCard(e: dev.opencoach.core.food.FoodEntry, patch: FoodPatch = FoodPatch(1.0, null, 160.0, 8.0, 19.0, 5.0, null)) =
        actions.insert(TEST_USER, 1, FoodEditPayload(e.id, FoodSnapshot.of(e), patch, FoodSnapshot.of(e).copy(amount = 1.0, kcal = 160.0, proteinG = 8.0, carbsG = 19.0, fatG = 5.0)), clock.instant())

    @Test
    fun `accepting a food edit card changes the entry the way the PATCH does and is DONE with the food refresh`() {
        val e = loggedEntry()

        val outcome = service.accept(TEST_USER, editCard(e).id) as ActionOutcome.Decided

        assertThat(food.entry(TEST_USER, e.id)).matches { it != null && it.amount == 1.0 && it.kcal == 160.0 && it.proteinG == 8.0 && it.name == "Brood" }
        assertThat(outcome.card).matches { it.status == "DONE" && it.doneText == "Aangepast." && it.refresh == listOf("food") }
    }

    @Test
    fun `a food edit card whose entry changed or is gone since is FAILED and changes nothing`() {
        val changed = loggedEntry()
        val gone = loggedEntry()
        val changedCard = editCard(changed)
        val goneCard = editCard(gone)
        food.update(TEST_USER, changed.id, dev.opencoach.core.food.EntryCommand(amount = 3.0, kcal = 480.0)) // edited in the app after the card was made
        food.delete(TEST_USER, gone.id)

        val a = service.accept(TEST_USER, changedCard.id) as ActionOutcome.Invalid
        val b = service.accept(TEST_USER, goneCard.id) as ActionOutcome.Invalid

        assertThat(a.card).matches { it.status == "FAILED" && it.doneText == "Dit lukte niet meer; er is niets veranderd." }
        assertThat(b.card.status).isEqualTo("FAILED")
        assertThat(food.entry(TEST_USER, changed.id)).matches { it != null && it.amount == 3.0 && it.kcal == 480.0 }
        assertThat(actions.of(TEST_USER).map { it.errorCode }).containsOnly("INVALID")
    }

    @Test
    fun `a food edit card the food rules refuse now is FAILED and the entry stays as it was`() {
        val e = loggedEntry()

        val outcome = service.accept(TEST_USER, editCard(e, FoodPatch(null, null, 9000.0, null, null, null, null)).id)

        assertThat(outcome).isInstanceOf(ActionOutcome.Invalid::class.java)
        assertThat(food.entry(TEST_USER, e.id)).isEqualTo(e)
    }

    @Test
    fun `accepting a food delete card removes that entry only, and a card whose entry is gone or changed is FAILED`() {
        val a = loggedEntry()
        val keep = loggedEntry()
        val gone = loggedEntry()
        val changed = loggedEntry()
        val ok = actions.insert(TEST_USER, 1, FoodDeletePayload(a.id, FoodSnapshot.of(a)), clock.instant())
        val goneCard = actions.insert(TEST_USER, 1, FoodDeletePayload(gone.id, FoodSnapshot.of(gone)), clock.instant())
        val changedCard = actions.insert(TEST_USER, 1, FoodDeletePayload(changed.id, FoodSnapshot.of(changed)), clock.instant())
        food.delete(TEST_USER, gone.id)
        food.update(TEST_USER, changed.id, dev.opencoach.core.food.EntryCommand(kcal = 999.0))

        val done = service.accept(TEST_USER, ok.id) as ActionOutcome.Decided
        assertThat(service.accept(TEST_USER, goneCard.id)).isInstanceOf(ActionOutcome.Invalid::class.java)
        assertThat(service.accept(TEST_USER, changedCard.id)).isInstanceOf(ActionOutcome.Invalid::class.java)

        assertThat(done.card).matches { it.doneText == "Verwijderd." && it.refresh == listOf("food") }
        assertThat(food.entry(TEST_USER, a.id)).isNull()
        assertThat(food.entry(TEST_USER, keep.id)).isNotNull()
        assertThat(food.entry(TEST_USER, changed.id)).describedAs("a changed entry is not deleted blindly").isNotNull()
    }

    @Test
    fun `a food edit or delete tap reads the entry with the row lock before it changes it`() {
        val a = loggedEntry()
        val b = loggedEntry()

        service.accept(TEST_USER, editCard(a).id)
        service.accept(TEST_USER, actions.insert(TEST_USER, 1, FoodDeletePayload(b.id, FoodSnapshot.of(b)), clock.instant()).id)

        assertThat(foodRepo.lockedReads).containsExactly(a.id, b.id)
    }

    @Test
    fun `a food edit of a recipe entry whose recipe changed between the card and the tap is FAILED, the update is rolled back and the entry stays`() {
        val soup = dev.opencoach.core.plan.port.MealieRecipe("r-soup", "soup", "Linzensoep", emptyList(), 420.0, 22.0, 55.0, 10.0)
        recipes.recipes = listOf(soup)
        val entry = food.add(TEST_USER, dev.opencoach.core.food.EntryCommand(date = today, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "r-soup", servings = 1.0))
        val patch = FoodPatch(2.0, null, null, null, null, null, null)
        val preview = food.previewUpdate(TEST_USER, entry.id, dev.opencoach.core.food.EntryCommand(amount = 2.0))
        val card = actions.insert(TEST_USER, 1, FoodEditPayload(entry.id, FoodSnapshot.of(entry), patch, FoodSnapshot.of(preview)), clock.instant())
        recipes.recipes = listOf(soup.copy(kcalPerServing = 500.0)) // Mealie changed the recipe after the card was made
        val restoring = NestedTransaction { block ->
            try {
                block()
            } catch (e: Throwable) {
                foodRepo.seed(TEST_USER, entry) // the savepoint rolls the update back
                throw e
            }
        }
        val strict = CoachActionService(actions, food, profiles.changes, clock, ZoneOffset.UTC, restoring)

        val outcome = strict.accept(TEST_USER, card.id)

        assertThat(outcome).isInstanceOf(ActionOutcome.Invalid::class.java)
        assertThat(actions.of(TEST_USER).single().status).isEqualTo(ActionStatus.FAILED)
        assertThat(food.entry(TEST_USER, entry.id)).isEqualTo(entry)
    }

    @Test
    fun `a food edit of a recipe entry whose recipe is unchanged is DONE with exactly what the card showed`() {
        val soup = dev.opencoach.core.plan.port.MealieRecipe("r-soup", "soup", "Linzensoep", emptyList(), 420.0, 22.0, 55.0, 10.0)
        recipes.recipes = listOf(soup)
        val entry = food.add(TEST_USER, dev.opencoach.core.food.EntryCommand(date = today, slot = FoodSlot.LUNCH, source = FoodSource.MEALIE, recipeId = "r-soup", servings = 1.0))
        val preview = food.previewUpdate(TEST_USER, entry.id, dev.opencoach.core.food.EntryCommand(amount = 2.0))
        val card = actions.insert(TEST_USER, 1, FoodEditPayload(entry.id, FoodSnapshot.of(entry), FoodPatch(2.0, null, null, null, null, null, null), FoodSnapshot.of(preview)), clock.instant())

        assertThat(service.accept(TEST_USER, card.id)).isInstanceOf(ActionOutcome.Decided::class.java)
        assertThat(food.entry(TEST_USER, entry.id)).matches { it != null && it.kcal == 840.0 && it.amount == 2.0 }
    }

    @Test
    fun `another user's food entry is neither edited nor deleted by a card, even with a forged payload`() {
        val theirs = food.add(
            OTHER_USER,
            dev.opencoach.core.food.EntryCommand(date = today, slot = FoodSlot.LUNCH, source = FoodSource.ESTIMATE, name = "Hun brood", amount = 1.0, unit = FoodUnit.SERVING, kcal = 100.0),
        )
        val edit = editCard(theirs)
        val delete = actions.insert(TEST_USER, 1, FoodDeletePayload(theirs.id, FoodSnapshot.of(theirs)), clock.instant())

        assertThat(service.accept(TEST_USER, edit.id)).isInstanceOf(ActionOutcome.Invalid::class.java)
        assertThat(service.accept(TEST_USER, delete.id)).isInstanceOf(ActionOutcome.Invalid::class.java)

        assertThat(food.entry(OTHER_USER, theirs.id)).isEqualTo(theirs)
    }
}

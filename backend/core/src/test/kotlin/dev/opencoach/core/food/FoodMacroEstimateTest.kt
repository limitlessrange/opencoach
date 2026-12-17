package dev.opencoach.core.food

import dev.opencoach.core.OTHER_USER
import dev.opencoach.core.TEST_USER
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.FakeLanguageModels
import dev.opencoach.core.coach.port.ModelException
import dev.opencoach.core.coach.port.ModelMessage
import dev.opencoach.core.coach.port.ModelReply
import dev.opencoach.core.coach.port.ModelStop
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.CoachProfile
import dev.opencoach.core.planner.FakeProfiles
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.planner.ZONE
import dev.opencoach.core.planner.clockAt
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** ADR 0022 F32 through [FoodMacroEstimate], with in-memory fakes: the order of the checks, what goes to the model, the limit, and that nothing is stored. */
class FoodMacroEstimateTest {
    private val day = LocalDate.of(2026, 12, 6)
    private val clock = clockAt(day)
    private val repository = FakeFoodRepository()
    private val profiles = FakeProfiles().also {
        it.rows[TEST_USER] = CoachProfile(enabled = true)
        it.rows[OTHER_USER] = CoachProfile(enabled = true)
    }
    private val food = FoodService(repository, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(repository, FakeProductSource(), clock), clock, ZONE, profiles)

    private fun beer(kcal: Double = 215.0) = """{"name":"Bier","amount":1,"unit":"serving","kcal":$kcal,"protein":3,"carbs":27,"fat":0,"alcohol":28}"""
    private val beerReply = """{"items":[${beer(316.0)}]}"""

    private fun seed(
        id: Long, source: FoodSource = FoodSource.QUICK, name: String = "Bier", amount: Double = 1.0, unit: FoodUnit = FoodUnit.SERVING, kcal: Double = 215.0,
        protein: Double? = null, carbs: Double? = null, fat: Double? = null, hidden: Boolean = false, user: UserId = TEST_USER,
    ) = repository.seed(user, FoodEntry(id, day, FoodSlot.SNACK, source, name, amount, unit, kcal, protein, carbs, fat, null, null, null, hidden, false))

    private class World(val food: FoodService, val profiles: FakeProfiles, val clockWorld: FoodMacroEstimateTest, val model: FakeLanguageModel, limit: Int) {
        val service = FoodMacroEstimate(
            food,
            FoodEstimateService(profiles, FakeLanguageModels(model), EstimateLimits(), clockWorld.clock, ZONE, limit),
        )
    }

    private fun world(model: FakeLanguageModel, limit: Int = 30) = World(food, profiles, this, model, limit)

    private fun answering(text: String) = FakeLanguageModel.replying(text)

    private fun macroError(error: MacroEstimateError, block: () -> Unit) {
        assertThatThrownBy(block).isInstanceOf(MacroEstimateException::class.java).extracting { (it as MacroEstimateException).error }.isEqualTo(error)
    }

    private fun estimateError(error: EstimateError, block: () -> Unit) {
        assertThatThrownBy(block).isInstanceOf(EstimateException::class.java).extracting { (it as EstimateException).error }.isEqualTo(error)
    }

    @Test
    fun `only QUICK and ESTIMATE entries with an unknown macro are eligible`() {
        seed(1) // eligible QUICK
        seed(2, FoodSource.ESTIMATE, amount = 330.0, unit = FoodUnit.MILLILITRE, protein = 1.0) // eligible ESTIMATE
        seed(3, FoodSource.OFF)
        seed(4, FoodSource.OWN)
        seed(5, FoodSource.PLANNED)
        seed(6, FoodSource.MEALIE)
        seed(7, FoodSource.GARMIN)
        seed(8, hidden = true)
        seed(9, protein = 1.0, carbs = 2.0, fat = 3.0)
        seed(10, name = "")
        val model = answering(beerReply)
        val world = world(model)

        for (id in 3L..10L) macroError(MacroEstimateError.MACROS_KNOWN) { world.service.estimate(TEST_USER, id, "nl") }
        assertThat(model.requests).isEmpty() // not eligible: the model was never asked, nothing counted

        assertThat(world.service.estimate(TEST_USER, 1, "nl").filled).isEqualTo(listOf(MacroField.PROTEIN, MacroField.CARBS, MacroField.FAT, MacroField.ALCOHOL))
        assertThat(world.service.estimate(TEST_USER, 2, "nl").protein()).isEqualTo(1.0)
    }

    private fun MacroFilled.protein() = proteinG

    @Test
    fun `the check order is entry, eligibility, coach, limit, model, fill`() {
        seed(1)
        seed(2, protein = 1.0, carbs = 2.0, fat = 3.0)
        seed(3, user = OTHER_USER)
        val model = answering(beerReply)
        val world = world(model, limit = 1)

        assertThatThrownBy { world.service.estimate(TEST_USER, 99, "nl") }.isInstanceOf(FoodEntryNotFoundException::class.java)
        assertThatThrownBy { world.service.estimate(TEST_USER, 3, "nl") }.isInstanceOf(FoodEntryNotFoundException::class.java) // another user's
        profiles.rows[TEST_USER] = CoachProfile(enabled = false)
        macroError(MacroEstimateError.MACROS_KNOWN) { world.service.estimate(TEST_USER, 2, "nl") } // eligibility before the coach
        estimateError(EstimateError.COACH_DISABLED) { world.service.estimate(TEST_USER, 1, "nl") }
        profiles.rows[TEST_USER] = CoachProfile(enabled = true)
        world.service.estimate(TEST_USER, 1, "nl")
        estimateError(EstimateError.ESTIMATE_DAILY_LIMIT) { world.service.estimate(TEST_USER, 1, "nl") }
        assertThat(model.requests).hasSize(1)
    }

    @Test
    fun `the model gets only the name and amount, and one serving for QUICK`() {
        seed(1, amount = 5.0, unit = FoodUnit.GRAM, kcal = 215.0) // QUICK: the amount is a placeholder
        seed(2, FoodSource.ESTIMATE, name = "Bier", amount = 330.0, unit = FoodUnit.MILLILITRE)
        seed(3, FoodSource.ESTIMATE, name = "Toast", amount = 2.0, unit = FoodUnit.SERVING)
        val model = answering(beerReply)
        val world = world(model)

        world.service.estimate(TEST_USER, 1, "nl")
        world.service.estimate(TEST_USER, 1, "en")
        world.service.estimate(TEST_USER, 2, "nl")
        world.service.estimate(TEST_USER, 3, "en")

        val texts = model.requests.map { r -> r.messages.map { (it as ModelMessage.User).text } }
        assertThat(texts).containsExactly(listOf("Bier, 1 portie"), listOf("Bier, 1 serving"), listOf("Bier, 330 ml"), listOf("Toast, 2 servings"))
        // nothing else of the entry (kcal 215, the date) is in what was sent
        for (request in model.requests) {
            assertThat(request.messages.single()).isInstanceOf(ModelMessage.User::class.java)
            assertThat((request.messages.single() as ModelMessage.User).images).isEmpty()
            assertThat((request.messages.single() as ModelMessage.User).text).doesNotContain("215").doesNotContain("2026")
        }
    }

    @Test
    fun `an answered estimate counts toward the daily limit also when the fill is refused, a failed model call does not`() {
        seed(1)
        // the coach explains 57 kcal of the known 215: answered, but refused (s = 3.77)
        val tooSmall = """{"items":[{"name":"Bier","amount":1,"unit":"serving","kcal":57,"protein":2,"carbs":10,"fat":1,"alcohol":null}]}"""
        val world = world(answering(tooSmall), limit = 1)
        macroError(MacroEstimateError.MACROS_NOT_ESTIMATED) { world.service.estimate(TEST_USER, 1, "nl") }
        estimateError(EstimateError.ESTIMATE_DAILY_LIMIT) { world.service.estimate(TEST_USER, 1, "nl") }

        var fail = true
        val flaky = FakeLanguageModel { _, _ -> if (fail) throw ModelException.Unavailable("x") else ModelReply(beerReply, emptyList(), ModelStop.END) }
        val retry = World(food, profiles, this, flaky, limit = 1).service
        estimateError(EstimateError.ESTIMATE_FAILED) { retry.estimate(TEST_USER, 1, "nl") }
        estimateError(EstimateError.ESTIMATE_FAILED) { retry.estimate(TEST_USER, 1, "nl") }
        fail = false
        assertThat(retry.estimate(TEST_USER, 1, "nl").filled).isNotEmpty() // the failed calls gave their slot back
    }

    @Test
    fun `a language other than nl or en is 400 after the eligibility check and makes no model call`() {
        seed(1)
        seed(2, protein = 1.0, carbs = 2.0, fat = 3.0)
        val model = answering(beerReply)
        val world = world(model, limit = 1)

        macroError(MacroEstimateError.MACROS_KNOWN) { world.service.estimate(TEST_USER, 2, "fr") } // eligibility first
        estimateError(EstimateError.INVALID_PARAMETER) { world.service.estimate(TEST_USER, 1, "fr") }
        estimateError(EstimateError.INVALID_PARAMETER) { world.service.estimate(TEST_USER, 1, null) }

        assertThat(model.requests).isEmpty()
        assertThat(world.service.estimate(TEST_USER, 1, "nl").filled).isNotEmpty() // nothing was counted: the limit of 1 is untouched
    }

    // ------------------------------------------------------------------------------------------------ ADR 0022 F34: an item of a fixed meal

    private fun candidate(
        name: String? = "Bier", amount: Double? = 1.0, unit: FoodUnit = FoodUnit.SERVING, kcal: Double? = 215.0,
        protein: Double? = null, carbs: Double? = null, fat: Double? = null, alcohol: Double? = null,
    ) = NutritionCandidate(name, amount, unit, kcal, protein, carbs, fat, alcohol)

    private fun invalidField(block: () -> Unit) =
        assertThatThrownBy(block).isInstanceOf(InvalidNutritionException::class.java).extracting { (it as InvalidNutritionException).field }

    @Test
    fun `an item that fails S1 is refused with its field and makes no model call`() {
        val model = answering(beerReply)
        val world = world(model)

        invalidField { world.service.estimateItem(TEST_USER, candidate(kcal = null), "nl") }.isEqualTo(NutritionField.KCAL)
        invalidField { world.service.estimateItem(TEST_USER, candidate(amount = null), "nl") }.isEqualTo(NutritionField.AMOUNT)
        invalidField { world.service.estimateItem(TEST_USER, candidate(amount = 0.0), "nl") }.isEqualTo(NutritionField.AMOUNT)
        invalidField { world.service.estimateItem(TEST_USER, candidate(kcal = 3001.0), "nl") }.isEqualTo(NutritionField.KCAL)
        invalidField { world.service.estimateItem(TEST_USER, candidate(protein = -1.0), "nl") }.isEqualTo(NutritionField.PROTEIN)
        // S1 comes before eligibility: an all-known item that does not add up is INVALID_NUTRITION, not MACROS_KNOWN
        invalidField { world.service.estimateItem(TEST_USER, candidate(protein = 50.0, carbs = 50.0, fat = 50.0), "nl") }.isEqualTo(NutritionField.MACROS)
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `an item with every macro known or a blank name is MACROS_KNOWN and makes no model call`() {
        val model = answering(beerReply)
        val world = world(model)

        macroError(MacroEstimateError.MACROS_KNOWN) { world.service.estimateItem(TEST_USER, candidate(protein = 10.0, carbs = 25.0, fat = 8.0), "nl") }
        macroError(MacroEstimateError.MACROS_KNOWN) { world.service.estimateItem(TEST_USER, candidate(name = "  "), "nl") }
        macroError(MacroEstimateError.MACROS_KNOWN) { world.service.estimateItem(TEST_USER, candidate(name = null), "nl") }
        // eligibility before the coach and the language
        profiles.rows[TEST_USER] = CoachProfile(enabled = false)
        macroError(MacroEstimateError.MACROS_KNOWN) { world.service.estimateItem(TEST_USER, candidate(protein = 10.0, carbs = 25.0, fat = 8.0), "fr") }
        estimateError(EstimateError.COACH_DISABLED) { world.service.estimateItem(TEST_USER, candidate(), "nl") }
        assertThat(model.requests).isEmpty()
    }

    @Test
    fun `the model gets only the item's name and amount`() {
        val model = answering(beerReply)
        val world = world(model)

        // 215 kcal is what the canned reply (316 kcal explained) can be fitted to
        world.service.estimateItem(TEST_USER, candidate(name = "Banaan"), "nl")
        world.service.estimateItem(TEST_USER, candidate(name = "Banaan", amount = 2.0, protein = 1.0), "en")
        world.service.estimateItem(TEST_USER, candidate(name = "Havermout", amount = 60.0, unit = FoodUnit.GRAM), "nl")

        val texts = model.requests.map { r -> r.messages.map { (it as ModelMessage.User).text } }
        assertThat(texts).containsExactly(listOf("Banaan, 1 portie"), listOf("Banaan, 2 servings"), listOf("Havermout, 60 g"))
        for (request in model.requests) {
            val user = request.messages.single() as ModelMessage.User
            assertThat(user.images).isEmpty()
            assertThat(user.text).doesNotContain("215")
        }
    }

    @Test
    fun `an answered item estimate counts toward the daily limit also when the fill is refused, a failed model call does not`() {
        val tooSmall = """{"items":[{"name":"Bier","amount":1,"unit":"serving","kcal":57,"protein":2,"carbs":10,"fat":1,"alcohol":null}]}"""
        val world = world(answering(tooSmall), limit = 1)
        macroError(MacroEstimateError.MACROS_NOT_ESTIMATED) { world.service.estimateItem(TEST_USER, candidate(), "nl") }
        estimateError(EstimateError.ESTIMATE_DAILY_LIMIT) { world.service.estimateItem(TEST_USER, candidate(), "nl") }

        var fail = true
        val flaky = FakeLanguageModel { _, _ -> if (fail) throw ModelException.Unavailable("x") else ModelReply(beerReply, emptyList(), ModelStop.END) }
        val retry = World(food, profiles, this, flaky, limit = 1).service
        estimateError(EstimateError.ESTIMATE_FAILED) { retry.estimateItem(TEST_USER, candidate(), "nl") }
        estimateError(EstimateError.ESTIMATE_FAILED) { retry.estimateItem(TEST_USER, candidate(), "nl") }
        fail = false
        assertThat(retry.estimateItem(TEST_USER, candidate(), "nl").filled).isNotEmpty() // the failed calls gave their slot back
    }

    @Test
    fun `the macros come from the model only - a product with that name and without macros is never looked up (ADR 0029 P5)`() {
        val source = FakeProductSource().also { it.products["8710400000000"] = product(name = "Jumbo kipfilet", kcal = 110.0, protein = null, carbs = null, fat = null) }
        val reply = """{"items":[{"name":"Jumbo kipfilet","amount":150,"unit":"g","kcal":170,"protein":35,"carbs":0,"fat":3,"product":{"brand":"Jumbo","name":"kipfilet"}}]}"""
        val estimates = FoodEstimateService(profiles, FakeLanguageModels(answering(reply)), EstimateLimits(), clock, ZONE, 30, products = FoodProductService(repository, source, clock))
        assertThat(estimates.estimate(TEST_USER, "150 g Jumbo kipfilet", "nl").items.single().product).isNotNull // the describe route does find it
        source.calls.clear()
        seed(1, FoodSource.ESTIMATE, name = "Jumbo kipfilet", amount = 150.0, unit = FoodUnit.GRAM, kcal = 165.0)

        val logged = FoodMacroEstimate(food, estimates).estimate(TEST_USER, 1, "nl")
        val item = FoodMacroEstimate(food, estimates).estimateItem(TEST_USER, candidate(name = "Jumbo kipfilet", amount = 150.0, unit = FoodUnit.GRAM, kcal = 165.0), "nl")

        assertThat(listOf(logged, item).map { it.filled }).allMatch { MacroField.PROTEIN in it }
        assertThat(source.calls).isEmpty()
    }

    @Test
    fun `an item estimate stores nothing`() {
        seed(1)
        val before = repository.entries(TEST_USER, day)
        val world = world(answering(beerReply))

        val filled = world.service.estimateItem(TEST_USER, candidate(), "nl")

        assertThat(filled.filled).isEqualTo(listOf(MacroField.PROTEIN, MacroField.CARBS, MacroField.FAT, MacroField.ALCOHOL))
        assertThat(repository.entries(TEST_USER, day)).isEqualTo(before)
        assertThat(repository.lockedReads).isEmpty()
    }

    @Test
    fun `nothing is stored`() {
        seed(1)
        val before = repository.entry(TEST_USER, 1)
        val world = world(answering(beerReply))

        val filled = world.service.estimate(TEST_USER, 1, "nl")

        assertThat(filled.filled).isNotEmpty()
        assertThat(repository.entry(TEST_USER, 1)).isEqualTo(before)
        assertThat(repository.entries(TEST_USER, day)).containsExactly(before)
        assertThat(repository.lockedReads).isEmpty()
    }
}

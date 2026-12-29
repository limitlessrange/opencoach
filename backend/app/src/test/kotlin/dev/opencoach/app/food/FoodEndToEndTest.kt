package dev.opencoach.app.food

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.jayway.jsonpath.JsonPath
import org.skyscreamer.jsonassert.JSONAssert
import org.skyscreamer.jsonassert.JSONCompareMode
import dev.opencoach.app.scheduling.TargetSnapshotHook
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.Instant
import java.time.LocalDate

private val off: WireMockServer by lazy { loopbackWireMock() }

private const val BREAD = "8710400000000"
private const val MILK = "5000000000000"

/**
 * ADR 0022 section 7 (F2) end to end with auth off (every request is the owner): every status code of the food endpoints,
 * S1 on every write, server-side nutrition for PLANNED/MEALIE/OFF, the day intake rule in `GET /api/food`, and Open Food
 * Facts (WireMock) behind the product endpoints: cache, failure table, and only the barcode or query leaves the server.
 * The limiter has its own class (`FoodRateLimitEndToEndTest`).
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.zone=UTC",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.food.products-per-minute=15",
        "garmincoach.food.searches-per-minute=10",
        "garmincoach.food.off-timeout=1s",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class, FoodEndToEndTest.TestBeans::class)
class FoodEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock() = MutableClock(Instant.parse("2026-11-30T10:00:00Z"))
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun offUrls(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.food.off-base-url") { off.loopbackUrl }
            registry.add("garmincoach.food.off-search-url") { off.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun stop() = off.stop()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var snapshot: TargetSnapshotHook

    private val today = "2026-11-30"
    private var owner = 0L

    @BeforeEach
    fun seed() {
        off.resetAll()
        listOf("food_entry", "food_saved_meal", "food_meal_skip", "garmin_food_day", "food_day", "food_target_day", "food_product", "daily_summary", "weight_entry", "planned_meal", "planned_workout", "week_plan", "mealie_recipe", "coach_profile")
            .forEach { db.owner.update("DELETE FROM $it") }
        owner = db.ownerId()
        // An existing user as V35 leaves them (ADR 0022 F23): LOSE with the pace they had (0.5). The tests of a new person delete this row.
        db.owner.update("INSERT INTO coach_profile (user_id, weight_direction, weight_pace_kg_per_week, updated_at) VALUES (?, 'LOSE', 0.5, now())", owner)
        recipe("r-soup", "Linzensoep", 420.0, 22.0, 55.0, 10.0)
        recipe("r-curry", "Curry", null, null, null, null)
        db.owner.update(
            "INSERT INTO week_plan (user_id, id, week_start, status, source, focus, mealie_sync, created_at, updated_at, accepted_at) VALUES (?, 601, '2026-11-30', 'ACCEPTED', 'MODEL', 'x', 'NONE', now(), now(), now())",
            owner,
        )
        meal(40, "r-soup", "Linzensoep", 420.0)
        meal(41, "r-curry", "Curry", null)
    }

    private fun recipe(id: String, name: String, kcal: Double?, protein: Double?, carbs: Double?, fat: Double?) = db.owner.update(
        "INSERT INTO mealie_recipe (user_id, recipe_id, name, kcal_per_serving, protein_per_serving_g, carbs_per_serving_g, fat_per_serving_g, raw, synced_at) VALUES (?, ?, ?, ?, ?, ?, ?, '{}', now())",
        owner, id, name, kcal, protein, carbs, fat,
    )

    private fun meal(id: Long, recipeId: String, name: String, kcal: Double?) = db.owner.update(
        "INSERT INTO planned_meal (user_id, id, plan_id, plan_date, slot, recipe_id, recipe_name, kcal_per_serving, servings) VALUES (?, ?, 601, '2026-11-30', 'DINNER', ?, ?, ?, 2)",
        owner, id, recipeId, name, kcal,
    )

    // ------------------------------------------------------------------------------------------------- helpers

    private fun MvcResult.body(): String = response.contentAsString
    private fun MvcResult.status(): Int = response.status
    private fun MvcResult.code(): String? = JsonPath.read<String?>(body(), "$.code")
    private fun <T> MvcResult.json(path: String): T = JsonPath.read(body(), path)

    private fun getJson(path: String): MvcResult = mvc.get(path).andReturn()

    private fun post(path: String, body: String): MvcResult = mvc.post(path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = body
    }.andReturn()

    private fun patch(path: String, body: String): MvcResult = mvc.patch(path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = body
    }.andReturn()

    private fun put(path: String, body: String): MvcResult = mvc.put(path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = body
    }.andReturn()

    private fun delete(path: String): MvcResult = mvc.delete(path) { header("Origin", ALLOWED_ORIGIN) }.andReturn()

    private fun quick(kcal: String, extra: String = "", date: String = today) =
        """{"date":"$date","slot":"SNACK","source":"QUICK","name":"Reep","amount":1,"unit":"serving","kcal":$kcal$extra}"""

    private fun entryCount() = checkNotNull(db.owner.queryForObject("SELECT count(*) FROM food_entry", Long::class.java))

    private fun stubBread() {
        off.stubFor(
            get(urlPathEqualTo("/api/v3/product/$BREAD.json")).willReturn(
                aResponse().withBody(
                    """{"status":"success","result":{"id":"product_found"},"product":{"code":"$BREAD","product_name_nl":"Volkoren brood","brands":"Bakker","serving_size":"1 stuk (35 g)","serving_quantity":35,
                    "nutriments":{"energy-kcal_100g":250,"proteins_100g":10,"carbohydrates_100g":40,"fat_100g":4}}}""",
                ),
            ),
        )
    }

    // ------------------------------------------------------------------------------------------------- GET /api/food

    @Test
    fun `an empty day answers the contract shape, no target, nothing eaten, the planned meals not yet logged`() {
        val day = getJson("/api/food")

        assertThat(day.status()).isEqualTo(200)
        assertThat(day.json<String>("$.date")).isEqualTo(today)
        assertThat(day.json<Any?>("$.target")).isNull()
        assertThat(day.json<Any?>("$.remaining")).isNull()
        assertThat(day.json<Double>("$.totals.kcal")).isZero()
        assertThat(day.json<Any?>("$.totals.proteinG")).isNull()
        assertThat(day.json<String>("$.intakeSource")).isEqualTo("NONE")
        assertThat(day.json<Boolean>("$.incomplete")).isFalse()
        assertThat(day.json<List<Any>>("$.entries")).isEmpty()
        assertThat(day.json<Boolean>("$.offAttribution")).isFalse()
        assertThat(day.json<List<Int>>("$.plannedMeals[*].plannedMealId")).containsExactly(40, 41)
        assertThat(day.json<Double>("$.plannedMeals[0].kcalPerServing")).isEqualTo(420.0)
        assertThat(day.json<Double>("$.plannedMeals[0].proteinPerServingG")).isEqualTo(22.0)
        assertThat(day.json<Boolean>("$.plannedMeals[0].logged")).isFalse()
        assertThat(day.json<Any?>("$.plannedMeals[1].kcalPerServing")).isNull()
        assertThat(day.json<String>("$.plannedMeals[0].slot")).isEqualTo("DINNER")
        assertThat(getJson("/api/food?date=2026-11-29").json<List<Any>>("$.plannedMeals")).isEmpty()
    }

    @Test
    fun `a bad date is a 400 INVALID_PARAMETER`() {
        for (path in listOf("/api/food?date=tomorrow", "/api/food?date=2026-13-40", "/api/food?date=")) {
            val result = getJson(path)
            assertThat(result.status()).describedAs(path).isEqualTo(400)
            assertThat(result.code()).isEqualTo("INVALID_PARAMETER")
        }
        assertThat(put("/api/food/days/nonsense", """{"incomplete":true}""").status()).isEqualTo(400)
    }

    // ----------------------------------------------------------------------------------------------- ADR 0022 F35: Niet gegeten

    @Test
    fun `a planned meal is skipped and put back, skipped is always present and the skip is idempotent`() {
        assertThat(getJson("/api/food").json<Boolean>("$.plannedMeals[0].skipped")).isFalse()

        assertThat(put("/api/food/days/$today/skips", """{"plannedMealId":40,"skipped":true}""").status()).isEqualTo(204)
        assertThat(put("/api/food/days/$today/skips", """{"plannedMealId":40,"skipped":true}""").status()).isEqualTo(204)
        val skipped = getJson("/api/food")
        assertThat(skipped.json<Boolean>("$.plannedMeals[0].skipped")).isTrue()
        assertThat(skipped.json<Boolean>("$.plannedMeals[0].logged")).isFalse()
        assertThat(skipped.json<Boolean>("$.plannedMeals[1].skipped")).describedAs("the other meal").isFalse()

        assertThat(put("/api/food/days/$today/skips", """{"plannedMealId":40,"skipped":false}""").status()).isEqualTo(204)
        assertThat(put("/api/food/days/$today/skips", """{"plannedMealId":40,"skipped":false}""").status()).describedAs("put back without a skip").isEqualTo(204)
        assertThat(getJson("/api/food").json<Boolean>("$.plannedMeals[0].skipped")).isFalse()
    }

    @Test
    fun `a skip that is logged afterwards reads logged and not skipped`() {
        assertThat(put("/api/food/days/$today/skips", """{"plannedMealId":40,"skipped":true}""").status()).isEqualTo(204)
        assertThat(post("/api/food/entries", """{"date":"$today","slot":"DINNER","source":"PLANNED","plannedMealId":40}""").status()).isEqualTo(201)

        val day = getJson("/api/food")
        assertThat(day.json<Boolean>("$.plannedMeals[0].logged")).isTrue()
        assertThat(day.json<Boolean>("$.plannedMeals[0].skipped")).isFalse()
    }

    @Test
    fun `a skip body or date that does not fit is a 400, an unknown meal a 404, in the order date, body, meal`() {
        val path = "/api/food/days/$today/skips"
        for (body in listOf("{}", """{"skipped":true}""", """{"plannedMealId":40}""", """{"plannedMealId":40,"skipped":null}""", """{"plannedMealId":40,"fixedMealId":"x","skipped":true}""")) {
            val result = put(path, body)
            assertThat(result.status()).describedAs(body).isEqualTo(400)
            assertThat(result.code()).describedAs(body).isEqualTo("INVALID_PARAMETER")
        }
        val badDate = put("/api/food/days/nonsense/skips", """{"plannedMealId":999,"skipped":true}""")
        assertThat(badDate.status()).isEqualTo(400)
        assertThat(badDate.code()).describedAs("the date is checked before the meal").isEqualTo("INVALID_DATE")
        val unknown = put(path, """{"plannedMealId":999,"skipped":true}""")
        assertThat(unknown.status()).isEqualTo(404)
        assertThat(unknown.code()).isEqualTo("MEAL_NOT_FOUND")
        assertThat(put(path, """{"fixedMealId":"nope","skipped":true}""").code()).isEqualTo("MEAL_NOT_FOUND")
        assertThat(put("/api/food/days/2026-11-29/skips", """{"plannedMealId":40,"skipped":true}""").code()).describedAs("not that day's meal").isEqualTo("MEAL_NOT_FOUND")
    }

    // ------------------------------------------------------------------------------------------------- POST

    @Test
    fun `a quick entry is created with 201 and counts, the client's unit and amount are replaced by one serving`() {
        val created = post("/api/food/entries", """{"date":"$today","slot":"SNACK","source":"QUICK","name":"Reep","amount":50,"unit":"g","kcal":240,"proteinG":3,"carbsG":30,"fatG":12}""")

        assertThat(created.status()).isEqualTo(201)
        assertThat(created.json<Int>("$.id")).isPositive()
        assertThat(created.json<String>("$.slot")).isEqualTo("SNACK")
        assertThat(created.json<String>("$.source")).isEqualTo("QUICK")
        assertThat(created.json<Double>("$.amount")).isEqualTo(1.0)
        assertThat(created.json<String>("$.unit")).isEqualTo("serving")
        assertThat(created.json<Double>("$.kcal")).isEqualTo(240.0)
        assertThat(created.json<Boolean>("$.editable")).isTrue()
        assertThat(created.json<Boolean>("$.hidden")).isFalse()
        assertThat(created.json<Any?>("$.per100")).isNull()
        assertThat(created.json<Map<String, Any?>>("$")).describedAs("the F5.1 entry key set").containsOnlyKeys(
            "id", "date", "slot", "source", "name", "brand", "amount", "unit", "kcal", "proteinG", "carbsG", "fatG", "productCode", "recipeId",
            "plannedMealId", "fixedMealId", "per100", "servingG", "servingLabel", "editable", "hidden", "invalid",
            "portion", "count", // ADR 0030
            "alcoholG", // ADR 0022 F27
            "ownProductId", // ADR 0022 F28.3
            "micros", // ADR 0041
            "nova", // ADR 0042
        )

        val day = getJson("/api/food")
        assertThat(day.json<String>("$.intakeSource")).isEqualTo("GARMINCOACH")
        assertThat(day.json<Double>("$.totals.kcal")).isEqualTo(240.0)
        assertThat(day.json<Double>("$.totals.proteinG")).isEqualTo(3.0)
        assertThat(day.json<Double>("$.totals.carbsG")).isEqualTo(30.0)
        assertThat(day.json<Double>("$.totals.fatG")).isEqualTo(12.0)
        assertThat(day.json<Int>("$.entries.length()")).isEqualTo(1)
    }

    @Test
    fun `a quick entry needs no name and no macros`() {
        val created = post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"QUICK","amount":1,"unit":"serving","kcal":300}""")

        assertThat(created.status()).isEqualTo(201)
        assertThat(created.json<String>("$.name")).isEmpty()
        assertThat(created.json<Any?>("$.proteinG")).isNull()
    }

    @Test
    fun `an invalid nutrition is a 400 INVALID_NUTRITION with the field, and nothing is stored`() {
        val cases = mapOf(
            quick("3001") to "kcal",
            quick("-1") to "kcal",
            """{"date":"$today","slot":"SNACK","source":"QUICK","amount":1,"unit":"serving"}""" to "kcal",
            quick("100", ""","proteinG":-2""") to "protein",
            quick("100", ""","carbsG":-2""") to "carbs",
            quick("100", ""","fatG":-2""") to "fat",
            quick("100", ""","proteinG":50,"carbsG":50,"fatG":50""") to "macros",
            """{"date":"$today","slot":"SNACK","source":"QUICK","name":"${"x".repeat(121)}","amount":1,"unit":"serving","kcal":100}""" to "name",
            """{"date":"$today","slot":"SNACK","source":"ESTIMATE","name":"e","amount":0,"unit":"g","kcal":100}""" to "amount",
            """{"date":"$today","slot":"SNACK","source":"ESTIMATE","name":"e","amount":3001,"unit":"g","kcal":100}""" to "amount",
            """{"date":"$today","slot":"SNACK","source":"ESTIMATE","name":"e","amount":21,"unit":"serving","kcal":100}""" to "amount",
            """{"date":"$today","slot":"SNACK","source":"ESTIMATE","name":"e","amount":1,"unit":"cup","kcal":100}""" to "amount",
        )
        for ((body, field) in cases) {
            val result = post("/api/food/entries", body)
            assertThat(result.status()).describedAs(body).isEqualTo(400)
            assertThat(result.code()).describedAs(body).isEqualTo("INVALID_NUTRITION")
            assertThat(result.json<String>("$.field")).describedAs(body).isEqualTo(field)
        }
        assertThat(entryCount()).isZero()
    }

    @Test
    fun `GARMIN is never created through POST, nor an unknown source, a missing source or a source that cannot be resolved`() {
        val bodies = listOf(
            """{"date":"$today","slot":"SNACK","source":"GARMIN","name":"x","amount":1,"unit":"serving","kcal":100}""",
            """{"date":"$today","slot":"SNACK","source":"MAGIC","kcal":100}""",
            """{"date":"$today","slot":"SNACK","kcal":100}""",
            """{"date":"$today","slot":"DINNER","source":"MEALIE","recipeId":"nope"}""",
            """{"date":"$today","slot":"DINNER","source":"MEALIE","recipeId":"r-curry"}""",
            """{"date":"$today","source":"PLANNED","plannedMealId":41}""",
            """{"date":"$today","source":"PLANNED","plannedMealId":999}""",
            """{"date":"2026-12-01","source":"PLANNED","plannedMealId":40}""",
            """{"date":"$today","slot":"LUNCH","source":"OFF","productCode":"$BREAD","amount":50,"unit":"g"}""",
        )
        for (body in bodies) {
            val result = post("/api/food/entries", body)
            assertThat(result.status()).describedAs(body).isEqualTo(400)
            assertThat(result.code()).describedAs(body).isEqualTo("INVALID_SOURCE")
        }
        assertThat(entryCount()).isZero()
    }

    @Test
    fun `a missing date, an unknown slot and unreadable JSON are 400s`() {
        assertThat(post("/api/food/entries", """{"slot":"SNACK","source":"QUICK","kcal":100}""").code()).isEqualTo("INVALID_PARAMETER")
        assertThat(post("/api/food/entries", """{"date":"$today","slot":"BRUNCH","source":"QUICK","kcal":100}""").code()).isEqualTo("INVALID_PARAMETER")
        assertThat(post("/api/food/entries", """{"date":"nope","slot":"SNACK","source":"QUICK","kcal":100}""").code()).isEqualTo("INVALID_PARAMETER")
        assertThat(post("/api/food/entries", """{"date":""").code()).isEqualTo("INVALID_FORMAT")
        assertThat(entryCount()).isZero()
    }

    @Test
    fun `a planned meal is eaten with one tap, the server computes the nutrition and the day shows it logged`() {
        val created = post("/api/food/entries", """{"date":"$today","slot":"DINNER","source":"PLANNED","plannedMealId":40,"servings":1,"kcal":1,"proteinG":999,"name":"hack"}""")

        assertThat(created.status()).isEqualTo(201)
        assertThat(created.json<String>("$.name")).isEqualTo("Linzensoep")
        assertThat(created.json<Double>("$.kcal")).isEqualTo(420.0)
        assertThat(created.json<Double>("$.proteinG")).isEqualTo(22.0)
        assertThat(created.json<Double>("$.amount")).isEqualTo(1.0)
        assertThat(created.json<String>("$.unit")).isEqualTo("serving")
        assertThat(getJson("/api/food").json<Boolean>("$.plannedMeals[0].logged")).isTrue()

        val id = created.json<Int>("$.id")
        val edited = patch("/api/food/entries/$id", """{"servings":2.5,"kcal":5}""")
        assertThat(edited.status()).isEqualTo(200)
        assertThat(edited.json<Double>("$.kcal")).isEqualTo(1050.0)
        assertThat(edited.json<Double>("$.amount")).isEqualTo(2.5)
    }

    @Test
    fun `a Mealie recipe is logged from the cache with its servings`() {
        val created = post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"MEALIE","recipeId":"r-soup","servings":2}""")

        assertThat(created.status()).isEqualTo(201)
        assertThat(created.json<Double>("$.kcal")).isEqualTo(840.0)
        assertThat(created.json<Double>("$.carbsG")).isEqualTo(110.0)
        assertThat(created.json<String>("$.source")).isEqualTo("MEALIE")
    }

    @Test
    fun `POST of a Mealie recipe with only amount logs that many servings, and amount and servings that differ are 400 INVALID_NUTRITION amount (ADR 0022 F6)`() {
        val onlyAmount = post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"MEALIE","recipeId":"r-soup","amount":2,"unit":"serving"}""")
        assertThat(onlyAmount.status()).isEqualTo(201)
        assertThat(onlyAmount.json<Double>("$.amount")).isEqualTo(2.0)
        assertThat(onlyAmount.json<Double>("$.kcal")).isEqualTo(840.0)

        val conflict = post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"MEALIE","recipeId":"r-soup","amount":2,"servings":1}""")
        assertThat(conflict.status()).isEqualTo(400)
        assertThat(conflict.code()).isEqualTo("INVALID_NUTRITION")
        assertThat(conflict.json<String>("$.field")).isEqualTo("amount")
    }

    // ------------------------------------------------------------------------------------------------- OFF and PATCH/DELETE

    @Test
    fun `an OFF product is looked up, added from the cache and edited, with per100 in every answer and the attribution on`() {
        stubBread()
        assertThat(getJson("/api/food/products/barcode/$BREAD").status()).isEqualTo(200)

        val created = post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"OFF","productCode":"$BREAD","amount":70,"unit":"g","kcal":1}""")

        assertThat(created.status()).isEqualTo(201)
        assertThat(created.json<String>("$.name")).isEqualTo("Volkoren brood")
        assertThat(created.json<Double>("$.kcal")).isEqualTo(175.0)
        assertThat(created.json<Double>("$.proteinG")).isEqualTo(7.0)
        assertThat(created.json<String>("$.productCode")).isEqualTo(BREAD)
        assertThat(created.json<Double>("$.per100.kcal")).isEqualTo(250.0)
        assertThat(created.json<Double>("$.per100.fatG")).isEqualTo(4.0)
        val id = created.json<Int>("$.id")

        val day = getJson("/api/food")
        assertThat(day.json<Boolean>("$.offAttribution")).isTrue()
        assertThat(day.json<Double>("$.entries[0].per100.proteinG")).isEqualTo(10.0)

        val edited = patch("/api/food/entries/$id", """{"amount":2,"unit":"serving","kcal":5}""")
        assertThat(edited.status()).isEqualTo(200)
        assertThat(edited.json<Double>("$.kcal")).isEqualTo(175.0) // 2 x 35 g
        assertThat(edited.json<String>("$.unit")).isEqualTo("serving")
        assertThat(patch("/api/food/entries/$id", """{"amount":10000,"unit":"g"}""").json<String>("$.field")).isEqualTo("amount")
        off.verify(1, getRequestedFor(urlPathEqualTo("/api/v3/product/$BREAD.json")))
    }

    @Test
    fun `PATCH changes an own entry, rejects an invalid merge, and answers 404 ENTRY_NOT_FOUND for an unknown id`() {
        val id = post("/api/food/entries", quick("200", ""","proteinG":10""")).json<Int>("$.id")

        val edited = patch("/api/food/entries/$id", """{"kcal":260,"proteinG":10,"name":"Grote reep","slot":"LUNCH"}""")
        assertThat(edited.status()).isEqualTo(200)
        assertThat(edited.json<Double>("$.kcal")).isEqualTo(260.0)
        assertThat(edited.json<Double>("$.proteinG")).isEqualTo(10.0)
        assertThat(edited.json<String>("$.slot")).isEqualTo("LUNCH")
        assertThat(edited.json<String>("$.name")).isEqualTo("Grote reep")

        val bad = patch("/api/food/entries/$id", """{"kcal":9000}""")
        assertThat(bad.status()).isEqualTo(400)
        assertThat(bad.json<String>("$.field")).isEqualTo("kcal")
        assertThat(getJson("/api/food").json<Double>("$.entries[0].kcal")).describedAs("a rejected patch changes nothing").isEqualTo(260.0)

        val missing = patch("/api/food/entries/424242", """{"kcal":1}""")
        assertThat(missing.status()).isEqualTo(404)
        assertThat(missing.code()).isEqualTo("ENTRY_NOT_FOUND")
    }

    @Test
    fun `DELETE removes an own entry with 204 and an unknown one is a 404 ENTRY_NOT_FOUND`() {
        val id = post("/api/food/entries", quick("200")).json<Int>("$.id")

        assertThat(delete("/api/food/entries/$id").status()).isEqualTo(204)
        assertThat(entryCount()).isZero()
        val again = delete("/api/food/entries/$id")
        assertThat(again.status()).isEqualTo(404)
        assertThat(again.code()).isEqualTo("ENTRY_NOT_FOUND")
    }

    private fun seedGarmin(logId: String, kcal: Double): Long = checkNotNull(
        db.owner.queryForObject(
            "INSERT INTO food_entry (user_id, calendar_date, slot, source, external_id, name, kcal, created_at, updated_at, raw) " +
                "VALUES (?, '2026-11-30', 'LUNCH', 'GARMIN', ?, 'Pasta', ?, now(), now(), '{}') RETURNING id",
            Long::class.java, owner, logId, kcal,
        ),
    )

    @Test
    fun `Garmin items are listed read-only, can be hidden through PATCH but not edited or deleted, and own entries make Garmin not count`() {
        val pasta = seedGarmin("g-1", 500.0)
        seedGarmin("g-2", 300.0)
        db.owner.update("INSERT INTO garmin_food_day (user_id, calendar_date, kcal, raw, synced_at) VALUES (?, '2026-11-30', 800, '{}', now())", owner)

        val day = getJson("/api/food")
        assertThat(day.json<String>("$.intakeSource")).isEqualTo("GARMIN")
        assertThat(day.json<Double>("$.totals.kcal")).isEqualTo(800.0)
        assertThat(day.json<List<Boolean>>("$.entries[*].editable")).containsOnly(false)

        val hidden = patch("/api/food/entries/$pasta", """{"hidden":true,"kcal":1,"name":"x"}""")
        assertThat(hidden.status()).isEqualTo(200)
        assertThat(hidden.json<Boolean>("$.hidden")).isTrue()
        assertThat(hidden.json<Double>("$.kcal")).describedAs("only hidden is taken").isEqualTo(500.0)
        val after = getJson("/api/food")
        assertThat(after.json<Double>("$.totals.kcal")).describedAs("hidden items are listed, not counted").isEqualTo(300.0)
        assertThat(after.json<Int>("$.entries.length()")).isEqualTo(2)

        val refused = delete("/api/food/entries/$pasta")
        assertThat(refused.status()).isEqualTo(400)
        assertThat(refused.code()).isEqualTo("INVALID_SOURCE")
        assertThat(patch("/api/food/entries/$pasta", """{"hidden":false}""").json<Boolean>("$.hidden")).isFalse()

        post("/api/food/entries", quick("150"))
        val both = getJson("/api/food")
        assertThat(both.json<String>("$.intakeSource")).isEqualTo("GARMINCOACH")
        assertThat(both.json<Double>("$.totals.kcal")).describedAs("never both").isEqualTo(150.0)
        assertThat(both.json<Int>("$.entries.length()")).describedAs("Garmin items stay listed").isEqualTo(3)
    }

    @Test
    fun `an invalid Garmin item is listed with hidden false and invalid true, and showing it again keeps it invalid (ADR 0022 F5)`() {
        val bad = seedGarmin("g-bad", 9000.0)
        db.owner.update("UPDATE food_entry SET invalid = true WHERE id = ?", bad)

        val entry = getJson("/api/food").json<Map<String, Any?>>("$.entries[0]")
        assertThat(entry["hidden"]).isEqualTo(false)
        assertThat(entry["invalid"]).isEqualTo(true)
        assertThat(entry["date"]).isEqualTo(today)
        assertThat(patch("/api/food/entries/$bad", """{"hidden":true}""").json<Boolean>("$.hidden")).isTrue()
        val shown = patch("/api/food/entries/$bad", """{"hidden":false}""")
        assertThat(shown.json<Boolean>("$.hidden")).isFalse()
        assertThat(shown.json<Boolean>("$.invalid")).isTrue()
        assertThat(getJson("/api/food").json<Double>("$.totals.kcal")).describedAs("an invalid item never counts").isZero()
    }

    @Test
    fun `an entry carries date, brand, recipeId, plannedMealId, servingG, servingLabel and invalid (ADR 0022 F5)`() {
        stubBread()
        getJson("/api/food/products/barcode/$BREAD")
        val off = post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"OFF","productCode":"$BREAD","amount":2,"unit":"serving"}""")
        val planned = post("/api/food/entries", """{"date":"$today","source":"PLANNED","plannedMealId":40}""")
        val recipe = post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"MEALIE","recipeId":"r-soup"}""")
        val quick = post("/api/food/entries", quick("100"))

        assertThat(off.json<String>("$.date")).isEqualTo(today)
        assertThat(off.json<String>("$.brand")).isEqualTo("Bakker")
        assertThat(off.json<Double>("$.servingG")).isEqualTo(35.0)
        assertThat(off.json<String>("$.servingLabel")).isEqualTo("1 stuk (35 g)")
        assertThat(off.json<Boolean>("$.invalid")).isFalse()
        assertThat(off.json<Any?>("$.recipeId")).isNull()
        assertThat(planned.json<String>("$.recipeId")).isEqualTo("r-soup")
        assertThat(planned.json<Int>("$.plannedMealId")).isEqualTo(40)
        assertThat(recipe.json<String>("$.recipeId")).isEqualTo("r-soup")
        assertThat(recipe.json<Any?>("$.plannedMealId")).isNull()
        assertThat(listOf("$.brand", "$.servingG", "$.servingLabel", "$.productCode", "$.recipeId", "$.plannedMealId", "$.per100").map { quick.json<Any?>(it) }).containsOnlyNulls()
        val day = getJson("/api/food")
        assertThat(day.json<String>("$.entries[0].servingLabel")).isEqualTo("1 stuk (35 g)")
        assertThat(day.json<String>("$.entries[0].brand")).isEqualTo("Bakker")
    }

    @Test
    fun `when Open Food Facts is down a product cached over 30 days ago is served, one never cached is 502 (ADR 0022 F5)`() {
        db.owner.update(
            "INSERT INTO food_product (code, name, unit, kcal_per_100, fetched_at, raw) VALUES (?, 'Oud brood', 'g', 250, '2026-10-01T00:00:00Z'::timestamptz, '{}')", BREAD,
        )
        off.stubFor(get(urlPathEqualTo("/api/v3/product/$BREAD.json")).willReturn(aResponse().withStatus(503)))
        off.stubFor(get(urlPathEqualTo("/api/v3/product/$MILK.json")).willReturn(aResponse().withStatus(503)))

        val stale = getJson("/api/food/products/barcode/$BREAD")
        assertThat(stale.status()).isEqualTo(200)
        assertThat(stale.json<String>("$.name")).isEqualTo("Oud brood")
        off.verify(1, getRequestedFor(urlPathEqualTo("/api/v3/product/$BREAD.json")))
        assertThat(getJson("/api/food/products/barcode/$MILK").status()).isEqualTo(502)
    }

    @Test
    fun `the incomplete flag of a day is set with 204, shows on the day, and a body without it is a 400`() {
        assertThat(put("/api/food/days/$today", """{"incomplete":true}""").status()).isEqualTo(204)
        assertThat(getJson("/api/food").json<Boolean>("$.incomplete")).isTrue()
        assertThat(getJson("/api/food?date=2026-11-29").json<Boolean>("$.incomplete")).isFalse()
        assertThat(put("/api/food/days/$today", """{"incomplete":false}""").status()).isEqualTo(204)
        assertThat(getJson("/api/food").json<Boolean>("$.incomplete")).isFalse()
        assertThat(put("/api/food/days/$today", "{}").code()).isEqualTo("INVALID_PARAMETER")
    }

    // ------------------------------------------------------------------------------------------------- products

    @Test
    fun `a barcode answers 200 with the product, caches it for 30 days and asks Open Food Facts only once`() {
        stubBread()

        val first = getJson("/api/food/products/barcode/$BREAD")
        val second = getJson("/api/food/products/barcode/$BREAD")

        assertThat(first.status()).isEqualTo(200)
        assertThat(first.json<String>("$.code")).isEqualTo(BREAD)
        assertThat(first.json<String>("$.name")).isEqualTo("Volkoren brood")
        assertThat(first.json<String>("$.brand")).isEqualTo("Bakker")
        assertThat(first.json<Double>("$.per100.kcal")).isEqualTo(250.0)
        assertThat(first.json<Double>("$.servingG")).isEqualTo(35.0)
        assertThat(first.json<String>("$.servingLabel")).isEqualTo("1 stuk (35 g)")
        assertThat(first.json<String>("$.unit")).isEqualTo("g")
        assertThat(second.body()).isEqualTo(first.body())
        off.verify(1, getRequestedFor(urlPathEqualTo("/api/v3/product/$BREAD.json")))
        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_product WHERE code = '$BREAD'", Long::class.java)).isEqualTo(1L)
    }

    @Test
    fun `a barcode Open Food Facts does not know is 404 PRODUCT_NOT_FOUND, and a barcode that cannot be one asks nobody`() {
        off.stubFor(get(urlPathEqualTo("/api/v3/product/$MILK.json")).willReturn(aResponse().withStatus(404).withBody("""{"status":"failure","errors":[{"message":{"id":"product_not_found"}}]}""")))

        val missing = getJson("/api/food/products/barcode/$MILK")
        assertThat(missing.status()).isEqualTo(404)
        assertThat(missing.code()).isEqualTo("PRODUCT_NOT_FOUND")
        assertThat(missing.json<String>("$.detail")).describedAs("the barcode is not echoed in the text").doesNotContain(MILK)
        off.resetRequests()

        for (code in listOf("abc", "123", "1234567890123456789")) {
            assertThat(getJson("/api/food/products/barcode/$code").code()).describedAs(code).isEqualTo("PRODUCT_NOT_FOUND")
        }
        assertThat(off.allServeEvents).isEmpty()
    }

    @Test
    fun `an Open Food Facts failure is 502 FOOD_SOURCE_UNAVAILABLE, its 429 is 429 FOOD_RATE_LIMIT, nothing is cached or stored`() {
        off.stubFor(get(urlPathEqualTo("/api/v3/product/$BREAD.json")).willReturn(aResponse().withStatus(503)))
        off.stubFor(get(urlPathEqualTo("/api/v3/product/$MILK.json")).willReturn(aResponse().withStatus(429)))
        off.stubFor(get(urlPathEqualTo("/api/v3/product/1111111111111.json")).willReturn(aResponse().withFixedDelay(3000).withBody("{}")))

        val down = getJson("/api/food/products/barcode/$BREAD")
        assertThat(down.status()).isEqualTo(502)
        assertThat(down.code()).isEqualTo("FOOD_SOURCE_UNAVAILABLE")
        val limited = getJson("/api/food/products/barcode/$MILK")
        assertThat(limited.status()).isEqualTo(429)
        assertThat(limited.code()).isEqualTo("FOOD_RATE_LIMIT")
        val slow = getJson("/api/food/products/barcode/1111111111111")
        assertThat(slow.status()).describedAs("the 1 s deadline of this test class").isEqualTo(502)

        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_product", Long::class.java)).isZero()
    }

    @Test
    fun `a search returns at most 20 products, caches them so an entry can be added from one, and needs 3 to 80 characters`() {
        off.stubFor(
            get(urlPathEqualTo("/search")).willReturn(
                aResponse().withBody(
                    """{"hits":[{"code":"$BREAD","product_name":"Volkoren brood","nutriments":{"energy-kcal_100g":250,"proteins_100g":10,"carbohydrates_100g":40,"fat_100g":4}},
                       {"code":"$MILK","product_name_nl":"Melk","serving_size":"200 ml","serving_quantity":200,"nutriments":{"energy-kcal_100g":46}}]}""",
                ),
            ),
        )

        val found = getJson("/api/food/products?q=brood")
        assertThat(found.status()).isEqualTo(200)
        assertThat(found.json<List<String>>("$.products[*].code")).containsExactly(BREAD, MILK)
        assertThat(found.json<String>("$.products[1].unit")).isEqualTo("ml")
        assertThat(found.json<Any?>("$.products[1].per100.proteinG")).isNull()
        off.verify(1, getRequestedFor(urlPathEqualTo("/search")).withQueryParam("q", equalTo("brood")).withQueryParam("langs", equalTo("nl,en")).withQueryParam("page_size", equalTo("20")))

        val fromSearch = post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"OFF","productCode":"$MILK","amount":250,"unit":"ml"}""")
        assertThat(fromSearch.status()).isEqualTo(201)
        assertThat(fromSearch.json<Double>("$.kcal")).isEqualTo(115.0)

        for (q in listOf("ab", "  ab  ", "", null)) {
            val short = getJson(if (q == null) "/api/food/products" else "/api/food/products?q=$q")
            assertThat(short.status()).describedAs("q=$q").isEqualTo(400)
            assertThat(short.code()).describedAs("q=$q").isEqualTo("QUERY_TOO_SHORT")
        }
        val long = getJson("/api/food/products?q=${"x".repeat(81)}")
        assertThat(long.status()).isEqualTo(400)
        assertThat(long.code()).isEqualTo("INVALID_PARAMETER")
        off.verify(1, getRequestedFor(urlPathEqualTo("/search")))
    }

    // ------------------------------------------------------------------------------------------------- micronutrients (ADR 0041)

    private fun stubMilk() {
        off.stubFor(
            get(urlPathEqualTo("/api/v3/product/$MILK.json")).willReturn(
                aResponse().withBody(
                    """{"status":"success","result":{"id":"product_found"},"product":{"code":"$MILK","product_name_nl":"Halfvolle melk","brands":"Campina","serving_size":"200 ml",
                    "nutriments":{"energy-kcal_100g":46,"proteins_100g":3.4,"carbohydrates_100g":4.8,"fat_100g":1.5,"calcium_100g":0.12,"vitamin-b12_100g":0.0000004,"salt_100g":0.1}}}""",
                ),
            ),
        )
    }

    /** Every number as a double, so that 120 and 120.0 compare equal. */
    private fun normalised(value: Any?): Any? = when (value) {
        is Number -> value.toDouble()
        is Map<*, *> -> value.entries.associate { (k, v) -> k to normalised(v) }
        is List<*> -> value.map { normalised(it) }
        else -> value
    }

    private fun fixture(name: String): String = java.nio.file.Files.readString(java.nio.file.Path.of("../../docs/adr/0041-fixtures/$name"))

    @Test
    fun `an OFF entry gets its micros from the cached product on the server, whatever the client sends, and every answer carries per100 micros`() {
        stubMilk()
        val product = getJson("/api/food/products/barcode/$MILK")
        assertThat(normalised(product.json<Any?>("$.per100.micros"))).describedAs("OFF grams become mg and ug; salt_100g is read as it is")
            .isEqualTo(mapOf("calcium" to 120.0, "vitaminB12" to 0.4, "salt" to 0.1))

        val created = post(
            "/api/food/entries",
            """{"date":"$today","slot":"BREAKFAST","source":"OFF","productCode":"$MILK","amount":200,"unit":"ml","micros":{"vitaminC":999,"calcium":1}}""",
        )

        assertThat(created.status()).isEqualTo(201)
        assertThat(normalised(created.json<Any?>("$.micros"))).describedAs("200 ml = twice the per 100 values; the client's micros are not read")
            .isEqualTo(mapOf("calcium" to 240.0, "vitaminB12" to 0.8, "salt" to 0.2))
        val id = created.json<Int>("$.id")
        assertThat(normalised(patch("/api/food/entries/$id", """{"amount":100}""").json<Any?>("$.micros"))).isEqualTo(mapOf("calcium" to 120.0, "vitaminB12" to 0.4, "salt" to 0.1))
        val recent = getJson("/api/food/recent")
        assertThat(normalised(recent.json<Any?>("$.items[0].micros"))).isEqualTo(mapOf("calcium" to 120.0, "vitaminB12" to 0.4, "salt" to 0.1))
        assertThat(normalised(recent.json<Any?>("$.items[0].per100.micros"))).isEqualTo(mapOf("calcium" to 120.0, "vitaminB12" to 0.4, "salt" to 0.1))
    }

    @Test
    fun `a cached product row has micros at once, derived from its raw node, and an entry from it is computed without calling Open Food Facts`() {
        db.owner.update(
            "INSERT INTO food_product (code, name, unit, kcal_per_100, fetched_at, raw) VALUES (?, 'Melk', 'ml', 46, '2026-11-29T00:00:00Z'::timestamptz, CAST(? AS jsonb))",
            MILK, """{"code":"$MILK","nutriments":{"sodium_100g":0.04,"vitamin-b9_100g":0.0000001,"iron_100g":"0.1","calcium_100g":-1}}""",
        )

        val product = getJson("/api/food/products/barcode/$MILK")
        assertThat(normalised(product.json<Any?>("$.per100.micros"))).describedAs("sodium x 2.5 = salt; a string and a negative are unknown")
            .isEqualTo(mapOf("salt" to 0.1, "vitaminB9" to 0.1))
        val created = post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"OFF","productCode":"$MILK","amount":300,"unit":"ml"}""")

        assertThat(normalised(created.json<Any?>("$.micros"))).isEqualTo(mapOf("salt" to 0.3, "vitaminB9" to 0.3))
        off.verify(0, getRequestedFor(urlPathEqualTo("/api/v3/product/$MILK.json")))
    }

    @Test
    fun `the day micros block, the entry micros and the per100 micros equal the shapes of food-day-partial dot json`() {
        stubMilk()
        getJson("/api/food/products/barcode/$MILK")
        assertThat(post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"OFF","productCode":"$MILK","amount":200,"unit":"ml"}""").status()).isEqualTo(201)
        fun estimate(name: String, amount: Int, kcal: Int, p: String, c: String, f: String, micros: String) = post(
            "/api/food/entries",
            """{"date":"$today","slot":"DINNER","source":"ESTIMATE","name":"$name","amount":$amount,"unit":"g","kcal":$kcal,"proteinG":$p,"carbsG":$c,"fatG":$f,"micros":$micros}""",
        )
        assertThat(estimate("Zalm", 125, 260, "25.0", "0.0", "17.5", """{"vitaminB12":3.5,"vitaminD":11.0,"phosphorus":300,"potassium":450,"selenium":30,"salt":0.2}""").status()).isEqualTo(201)
        assertThat(
            estimate("Broccoli", 150, 51, "4.2", "6.0", "0.6", """{"fibre":4.5,"vitaminB9":90,"vitaminC":120,"vitaminK":150,"calcium":70,"potassium":450}""").status(),
        ).isEqualTo(201)
        assertThat(post("/api/food/entries", quick("80")).status()).isEqualTo(201)

        val day = getJson("/api/food").body()
        val expected = JsonPath.parse(fixture("food-day-partial.json"))
        val actual = JsonPath.parse(day)

        assertThat(normalised(actual.read<Any?>("$.micros"))).isEqualTo(normalised(expected.read<Any?>("$.micros")))
        for (name in listOf("Halfvolle melk", "Zalm", "Broccoli")) {
            assertThat(normalised(actual.read<List<Any?>>("$.entries[?(@.name=='$name')].micros").single())).describedAs(name)
                .isEqualTo(normalised(expected.read<List<Any?>>("$.entries[?(@.name=='$name')].micros").single()))
        }
        assertThat(normalised(actual.read<List<Any?>>("$.entries[?(@.name=='Halfvolle melk')].per100.micros").single()))
            .isEqualTo(normalised(expected.read<List<Any?>>("$.entries[?(@.name=='Halfvolle melk')].per100.micros").single()))
        assertThat(actual.read<List<Any?>>("$.entries[?(@.source=='QUICK')].micros").single()).isNull()
        assertThat(actual.read<Map<String, Any?>>("$").keys).containsAll(expected.read<Map<String, Any?>>("$").keys)
        // ADR 0042: entries without a group (nothing here set one) and the day block of the same entries
        assertThat(actual.read<List<Any?>>("$.entries[*].nova")).containsOnlyNulls().hasSize(4)
        assertThat(expected.read<List<Any?>>("$.entries[*].nova")).containsOnlyNulls().hasSize(4)
        assertThat(normalised(actual.read<Any?>("$.nova"))).isEqualTo(normalised(expected.read<Any?>("$.nova")))
    }

    @Test
    fun `a day with no entry or only a Garmin total has no micros block`() {
        assertThat(getJson("/api/food").json<Any?>("$.micros")).describedAs("intake NONE").isNull()
        db.owner.update(
            "INSERT INTO garmin_food_day (user_id, calendar_date, kcal, protein_g, carbs_g, fat_g, raw, synced_at) VALUES (?, '$today', 1800, 100, 200, 60, '{}', now())", owner,
        )

        val day = getJson("/api/food")
        assertThat(day.json<String>("$.intakeSource")).isEqualTo("GARMIN")
        assertThat(day.json<Any?>("$.micros")).describedAs("intake GARMIN: unknown (V9)").isNull()
    }

    @Test
    fun `a failing search is 502 FOOD_SOURCE_UNAVAILABLE and OFF's 429 is 429 FOOD_RATE_LIMIT`() {
        off.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withStatus(500)))
        val down = getJson("/api/food/products?q=brood")
        assertThat(down.status()).isEqualTo(502)
        assertThat(down.code()).isEqualTo("FOOD_SOURCE_UNAVAILABLE")

        off.resetAll()
        off.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withStatus(429)))
        val limited = getJson("/api/food/products?q=brood")
        assertThat(limited.status()).isEqualTo(429)
        assertThat(limited.code()).isEqualTo("FOOD_RATE_LIMIT")
    }

    @Test
    fun `what leaves the server is the barcode or the query, with no cookie, no user and nothing of the day`() {
        stubBread()
        off.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withBody("""{"hits":[]}""")))
        post("/api/food/entries", quick("200", ""","name":"secret-snack-name""""))

        mvc.get("/api/food/products/barcode/$BREAD") { header("Cookie", "garmincoach_session=SECRET-SESSION"); header("Authorization", "Bearer SECRET") }.andReturn()
        mvc.get("/api/food/products?q=brood") { header("Cookie", "garmincoach_session=SECRET-SESSION") }.andReturn()

        val requests = off.allServeEvents.map { it.request }
        assertThat(requests).hasSize(2)
        for (request in requests) {
            assertThat(request.url).doesNotContain("SECRET", "secret-snack-name", "user", owner.toString().let { "userId=$it" })
            assertThat(request.headers.all().map { it.key().lowercase() }).doesNotContain("cookie", "authorization", "origin", "x-forwarded-for")
            assertThat(request.getHeader("User-Agent")).startsWith("OpenCoach/").endsWith("(self-hosted)")
            assertThat(request.queryParams.keys).isSubsetOf("fields", "q", "langs", "page_size")
        }
    }

    // ------------------------------------------------------------------------------------------------- recent, recipes

    @Test
    fun `recent items are this user's distinct entries, newest first, with per100 for OFF, and ask nobody`() {
        stubBread()
        getJson("/api/food/products/barcode/$BREAD")
        post("/api/food/entries", quick("100", ""","name":"Reep""""))
        post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"OFF","productCode":"$BREAD","amount":50,"unit":"g"}""")
        post("/api/food/entries", """{"date":"$today","source":"PLANNED","plannedMealId":40}""")
        post("/api/food/entries", """{"date":"$today","slot":"LUNCH","source":"OFF","productCode":"$BREAD","amount":80,"unit":"g"}""")
        post("/api/food/entries", quick("150", ""","name":"Reep""""))
        seedGarmin("g-9", 99.0)
        off.resetRequests()

        val recent = getJson("/api/food/recent")

        assertThat(recent.status()).isEqualTo(200)
        assertThat(recent.json<List<String>>("$.items[*].source")).containsExactly("QUICK", "OFF", "MEALIE")
        assertThat(recent.json<Double>("$.items[0].kcal")).isEqualTo(150.0)
        assertThat(recent.json<Double>("$.items[1].amount")).isEqualTo(80.0)
        assertThat(recent.json<String>("$.items[1].brand")).isEqualTo("Bakker")
        assertThat(recent.json<Double>("$.items[1].per100.kcal")).isEqualTo(250.0)
        assertThat(recent.json<String>("$.items[2].recipeId")).isEqualTo("r-soup")
        assertThat(recent.json<Any?>("$.items[2].per100")).isNull()
        assertThat(getJson("/api/food/recent?limit=1").json<Int>("$.items.length()")).isEqualTo(1)
        assertThat(getJson("/api/food/recent?limit=0").code()).isEqualTo("INVALID_PARAMETER")
        assertThat(getJson("/api/food/recent?limit=51").status()).isEqualTo(400)
        assertThat(off.allServeEvents).isEmpty()
    }

    @Test
    fun `recent items answer their meals as slots`() {
        post("/api/food/entries", """{"date":"$today","slot":"DINNER","source":"QUICK","name":"Koek","amount":1,"unit":"serving","kcal":90}""")
        post("/api/food/entries", """{"date":"$today","slot":"SNACK","source":"QUICK","name":"Koek","amount":1,"unit":"serving","kcal":90}""")
        post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"QUICK","name":"Koek","amount":1,"unit":"serving","kcal":90}""")
        post("/api/food/entries", quick("150", ""","name":"Reep""""))

        val recent = getJson("/api/food/recent")

        assertThat(recent.status()).isEqualTo(200)
        assertThat(recent.json<List<String>>("$.items[*].name")).containsExactly("Reep", "Koek")
        assertThat(recent.json<List<String>>("$.items[0].slots")).containsExactly("SNACK")
        assertThat(recent.json<List<String>>("$.items[1].slots")).describedAs("day order, not logging order").containsExactly("BREAKFAST", "DINNER", "SNACK")
    }

    @Test
    fun `recipes come from the Mealie cache, filtered by name, with their macros`() {
        val all = getJson("/api/food/recipes")
        assertThat(all.status()).isEqualTo(200)
        assertThat(all.json<List<String>>("$.recipes[*].name")).containsExactly("Curry", "Linzensoep")

        val soup = getJson("/api/food/recipes?q=linz")
        assertThat(soup.json<List<String>>("$.recipes[*].recipeId")).containsExactly("r-soup")
        assertThat(soup.json<Double>("$.recipes[0].kcalPerServing")).isEqualTo(420.0)
        assertThat(soup.json<Double>("$.recipes[0].proteinPerServingG")).isEqualTo(22.0)
        assertThat(soup.json<Double>("$.recipes[0].carbsPerServingG")).isEqualTo(55.0)
        assertThat(soup.json<Double>("$.recipes[0].fatPerServingG")).isEqualTo(10.0)
        assertThat(getJson("/api/food/recipes?q=Curry").json<Any?>("$.recipes[0].kcalPerServing")).isNull()
        assertThat(getJson("/api/food/recipes?q=zzz").json<List<Any>>("$.recipes")).isEmpty()
        assertThat(getJson("/api/food/recipes?q=${"x".repeat(81)}").code()).isEqualTo("INVALID_PARAMETER")
        // One rule with /products: code points after trimming (80 two-unit characters are fine, 81 are not; padding does not count).
        fun recipesQ(q: String) = mvc.get("/api/food/recipes") { param("q", q) }.andReturn()
        assertThat(recipesQ("😀".repeat(80)).status()).isEqualTo(200)
        assertThat(recipesQ("😀".repeat(81)).code()).isEqualTo("INVALID_PARAMETER")
        assertThat(recipesQ("x".repeat(80) + "   ").status()).isEqualTo(200)
        assertThat(off.allServeEvents).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------- profile pace

    // ------------------------------------------------------------------------------------------------- target (ADR 0022 F3)

    private fun burned(daysBack: Long, total: Double, bmr: Double = 1700.0) = db.owner.update(
        "INSERT INTO daily_summary (user_id, calendar_date, raw, synced_at, total_kcal, bmr_kcal) VALUES (?, ?::date, '{}', now(), ?, ?)",
        owner, LocalDate.parse(today).minusDays(daysBack).toString(), total, bmr,
    )

    private fun weighed(daysBack: Long, kg: Double) = db.owner.update(
        "INSERT INTO weight_entry (user_id, timestamp_gmt, calendar_date, weight_kg, raw, synced_at) VALUES (?, ?::timestamptz, ?::date, ?, '{}', now())",
        owner, "${LocalDate.parse(today).minusDays(daysBack)}T07:00:00Z", LocalDate.parse(today).minusDays(daysBack).toString(), kg,
    )

    private fun seedGarminWeek(total: Double = 2600.0) {
        (1L..7L).forEach { burned(it, total) }
        (1L..4L).forEach { weighed(it, 90.0) }
    }

    @Test
    fun `with Garmin calories the day has a target, the remaining after what was eaten and a stored row`() {
        seedGarminWeek()
        db.owner.update(
            "INSERT INTO planned_workout (user_id, id, plan_id, plan_date, kind, title, intensity, start_time, minutes) VALUES (?, 701, 601, '2026-11-30', 'RUN', 'Duurloop', 'HARD', '18:00', 60)",
            owner,
        )
        assertThat(post("/api/food/entries", quick("500", ""","proteinG":30""")).status()).isEqualTo(201)

        val day = getJson("/api/food")

        assertThat(day.status()).isEqualTo(200)
        // 2600 burned, 0.5 kg a week = 550 kcal less, a HARD session today = 300 more
        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(2350)
        assertThat(day.json<Int>("$.target.proteinG")).isEqualTo(162)
        assertThat(day.json<String>("$.target.source")).isEqualTo("GARMIN")
        assertThat(day.json<Int>("$.target.expenditureKcal")).isEqualTo(2600)
        assertThat(day.json<Int>("$.target.deficitKcal")).isEqualTo(550)
        assertThat(day.json<Int>("$.target.trainingAdjustKcal")).isEqualTo(300)
        assertThat(day.json<Boolean>("$.target.floorApplied")).isFalse()
        assertThat(day.json<String>("$.target.floorBasis")).describedAs("the Garmin BMR (1700) set the floor even though it did not bind").isEqualTo("GARMIN")
        assertThat(day.json<Double>("$.remaining.kcal")).isEqualTo(1850.0)
        assertThat(day.json<Double>("$.remaining.proteinG")).isEqualTo(132.0)
        // ADR 0022 F24.5: weigh-ins on 4 days, but only 3 days apart: no slope
        assertThat(day.json<Map<String, Any?>>("$.target.weightGrip")).isEqualTo(mapOf("state" to "SPARSE", "weighIns" to 4, "reason" to "SHORT")) // ADR 0048 R16: enough days, too short a period
        assertThat(db.owner.queryForObject("SELECT target_kcal FROM food_target_day WHERE user_id = ? AND calendar_date = '2026-11-30'", Int::class.java, owner)).isEqualTo(2350)
    }

    @Test
    fun `eating more than the target makes remaining negative`() {
        seedGarminWeek()
        assertThat(post("/api/food/entries", quick("1500")).status()).isEqualTo(201)
        assertThat(post("/api/food/entries", quick("1500")).status()).isEqualTo(201)

        val day = getJson("/api/food")

        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(2050)
        assertThat(day.json<Double>("$.remaining.kcal")).isEqualTo(-950.0)
        assertThat(day.json<Any?>("$.remaining.proteinG")).describedAs("intake without any stated protein: remaining protein is unknown (ADR 0022 F8)").isNull()
    }

    @Test
    fun `the Garmin resting expenditure is the floor and floorApplied says so`() {
        (1L..7L).forEach { burned(it, 1900.0, bmr = 1800.0) }
        (1L..4L).forEach { weighed(it, 60.0) }

        val day = getJson("/api/food")

        // 1900 - 0.5 kg a week (550, below the 660 cap of 1 percent of 60 kg) = 1350, under the floor of 1800
        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(1800)
        assertThat(day.json<Boolean>("$.target.floorApplied")).isTrue()
        assertThat(day.json<String>("$.target.floorBasis")).describedAs("ADR 0033 E35: a Garmin BMR above 1200 set the floor").isEqualTo("GARMIN")
    }

    @Test
    fun `without a resting figure above 1200 the floor basis is NONE (ADR 0033 E35)`() {
        (1L..7L).forEach { burned(it, 1500.0, bmr = 1000.0) }
        (1L..4L).forEach { weighed(it, 60.0) }

        val day = getJson("/api/food")

        // 1500 - 550 = 950, under the 1200 minimum; the Garmin BMR of 1000 is lower and did not set the floor
        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(1200)
        assertThat(day.json<Boolean>("$.target.floorApplied")).isTrue()
        assertThat(day.json<String>("$.target.floorBasis")).isEqualTo("NONE")
    }

    @Test
    fun `an earlier day shows its stored target, a day without one and a later day show null, and neither is computed`() {
        db.owner.update(
            "INSERT INTO food_target_day (user_id, calendar_date, expenditure_garmin_kcal, expenditure_kcal, target_kcal, protein_target_g, deficit_kcal, training_adjust_kcal, floor_applied, source, computed_at) VALUES (?, '2026-11-29', 2600, 2600, 2250, 144, 550, 200, false, 'GARMIN', now())",
            owner,
        )

        val past = getJson("/api/food?date=2026-11-29")

        assertThat(past.json<Int>("$.target.kcal")).isEqualTo(2250)
        assertThat(past.json<Int>("$.target.trainingAdjustKcal")).isEqualTo(200)
        assertThat(past.json<Map<String, Any?>>("$.target.weightGrip")).describedAs("computed from the weigh-ins, not stored")
            .isEqualTo(mapOf("state" to "SPARSE", "weighIns" to 0, "reason" to "FEW"))
        assertThat(past.json<Double>("$.remaining.kcal")).isEqualTo(2250.0)
        assertThat(getJson("/api/food?date=2026-11-20").json<Any?>("$.target")).isNull()
        assertThat(getJson("/api/food?date=2026-12-05").json<Any?>("$.target")).isNull()
        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_target_day", Long::class.java)).isEqualTo(1L)
    }

    /** 7 Garmin days and 14 complete log days (2600 kcal each) in the 28 days before today. */
    private fun seedLearning() {
        (1L..7L).forEach { burned(it, 2600.0) }
        (1L..14L).forEach { assertThat(post("/api/food/entries", quick("2600", date = LocalDate.parse(today).minusDays(it).toString())).status()).isEqualTo(201) }
    }

    @Test
    fun `a weekly weigher with 14 complete days gets the adaptive target and weightGrip OK (ADR 0022 F24)`() {
        seedLearning()
        listOf(7L, 14L, 21L, 28L).forEach { weighed(it, 90.0) }

        val day = getJson("/api/food")

        assertThat(day.json<String>("$.target.source")).isEqualTo("ADAPTIVE")
        assertThat(day.json<Int>("$.target.expenditureKcal")).describedAs("2600 eaten, the weight flat").isEqualTo(2600)
        assertThat(day.json<Map<String, Any?>>("$.target.weightGrip")).isEqualTo(mapOf("state" to "OK", "weighIns" to 4, "reason" to null))
    }

    @Test
    fun `three weigh-ins 14 days apart are SPARSE, nothing is learned and the target stays on Garmin (ADR 0022 F24 8 1)`() {
        seedLearning()
        listOf(7L, 14L, 21L).forEach { weighed(it, 90.0) }

        val day = getJson("/api/food")

        assertThat(day.json<String>("$.target.source")).isEqualTo("GARMIN")
        assertThat(day.json<Map<String, Any?>>("$.target.weightGrip")).isEqualTo(mapOf("state" to "SPARSE", "weighIns" to 3, "reason" to "FEW"))
        assertThat(db.owner.queryForObject("SELECT expenditure_adaptive_kcal FROM food_target_day WHERE user_id = ? AND calendar_date = ?::date", Double::class.java, owner, today)).isNull()
    }

    @Test
    fun `a scattered weight is NOISY and without an earlier learned value the target stays on Garmin (ADR 0022 F24 8 1)`() {
        seedLearning()
        (0 until 10).forEach { weighed(1L + 2 * it, if (it % 2 == 0) 92.25 else 87.75) }

        val day = getJson("/api/food")

        assertThat(day.json<String>("$.target.source")).isEqualTo("GARMIN")
        assertThat(day.json<Map<String, Any?>>("$.target.weightGrip")).isEqualTo(mapOf("state" to "NOISY", "weighIns" to 10, "reason" to null))
    }

    @Test
    fun `a learned value is kept, source ADAPTIVE with grip SPARSE, within 28 days after the last OK day (ADR 0022 F24 8 2)`() {
        seedLearning()
        db.owner.update(
            "INSERT INTO food_target_day (user_id, calendar_date, expenditure_garmin_kcal, expenditure_adaptive_kcal, expenditure_kcal, target_kcal, protein_target_g, deficit_kcal, training_adjust_kcal, floor_applied, source, computed_at) VALUES (?, '2026-11-29', 2600, 2300, 2300, 1750, 162, 550, 0, false, 'ADAPTIVE', now())",
            owner,
        )
        // weekly until 29 days ago: the window of 22 days ago was the last OK one; nothing since
        listOf(29L, 36L, 43L, 50L).forEach { weighed(it, 90.0) }

        val day = getJson("/api/food")

        assertThat(day.json<String>("$.target.source")).isEqualTo("ADAPTIVE")
        assertThat(day.json<Int>("$.target.expenditureKcal")).isEqualTo(2300)
        assertThat(day.json<Map<String, Any?>>("$.target.weightGrip")).isEqualTo(mapOf("state" to "SPARSE", "weighIns" to 0, "reason" to "FEW"))
    }

    @Test
    fun `the history has one row per day of the weeks asked, defaults to 8 weeks, and checks the range`() {
        seedGarminWeek()
        assertThat(post("/api/food/entries", quick("2600", date = "2026-11-29")).status()).isEqualTo(201)
        assertThat(put("/api/food/days/2026-11-28", """{"incomplete":true}""").status()).isEqualTo(204)
        assertThat(post("/api/food/entries", quick("2600", date = "2026-11-28")).status()).isEqualTo(201)
        getJson("/api/food") // today's row is stored

        val history = getJson("/api/food/target/history?weeks=1")

        assertThat(history.status()).isEqualTo(200)
        assertThat(history.json<List<String>>("$.days[*].date")).containsExactly(
            "2026-11-24", "2026-11-25", "2026-11-26", "2026-11-27", "2026-11-28", "2026-11-29", "2026-11-30",
        )
        assertThat(history.json<Double>("$.days[5].intakeKcal")).isEqualTo(2600.0)
        assertThat(history.json<Boolean>("$.days[5].complete")).isTrue()
        assertThat(history.json<Boolean>("$.days[4].complete")).describedAs("marked incomplete").isFalse()
        assertThat(history.json<Any?>("$.days[3].intakeKcal")).isNull()
        assertThat(history.json<Double>("$.days[6].weightAvg7Kg")).isEqualTo(90.0)
        assertThat(history.json<Double>("$.days[6].expenditureKcal")).isEqualTo(2600.0)
        assertThat(history.json<String>("$.days[6].source")).isEqualTo("GARMIN")
        assertThat(history.json<Int>("$.days[6].targetKcal")).isEqualTo(2050)
        assertThat(history.json<String>("$.days[0].source")).isEqualTo("NONE")
        assertThat(history.json<Any?>("$.days[0].targetKcal")).isNull()
        assertThat(getJson("/api/food/target/history").json<List<Any>>("$.days")).hasSize(56)
        assertThat(getJson("/api/food/target/history?weeks=26").json<List<Any>>("$.days")).hasSize(182)
        for (bad in listOf("0", "27", "-1", "x")) {
            val result = getJson("/api/food/target/history?weeks=$bad")
            assertThat(result.status()).describedAs(bad).isEqualTo(400)
            assertThat(result.code()).describedAs(bad).isEqualTo("INVALID_PARAMETER")
        }
    }

    @Test
    fun `logStatus names why a day does or does not count, for all five cases, and a hard training day of 4085 with 1760 eaten is complete (ADR 0022 F38)`() {
        (1L..7L).forEach { burned(it, if (it == 3L) 4085.0 else 2600.0) }
        assertThat(post("/api/food/entries", quick("1760", date = "2026-11-27")).status()).describedAs("hard day, ENOUGH").isEqualTo(201)
        assertThat(post("/api/food/entries", quick("300", date = "2026-11-28")).status()).isEqualTo(201)
        assertThat(put("/api/food/days/2026-11-28", """{"complete":true}""").status()).describedAs("said complete").isEqualTo(204)
        assertThat(post("/api/food/entries", quick("3000", date = "2026-11-29")).status()).isEqualTo(201)
        assertThat(put("/api/food/days/2026-11-29", """{"incomplete":true}""").status()).isEqualTo(204)
        assertThat(post("/api/food/entries", quick("1299", date = "2026-11-26")).status()).describedAs("LOW: under half of 2600").isEqualTo(201)
        assertThat(put("/api/food/days/2026-11-25", """{"complete":true}""").status()).describedAs("said, but no food").isEqualTo(204)
        assertThat(post("/api/food/entries", quick("100")).status()).isEqualTo(201)

        val history = getJson("/api/food/target/history?weeks=1")

        assertThat(history.json<List<String?>>("$.days[*].logStatus")).containsExactly(null, null, "LOW", "ENOUGH", "CONFIRMED", "MARKED", "LOW")
        assertThat(history.json<List<Boolean>>("$.days[*].complete")).containsExactly(false, false, false, true, true, false, false)
        assertThat(history.json<Any?>("$.days[3].burnedKcal")).describedAs("this person has no Garmin: no burned numbers, but the reason is sent").isNull()
        val day = getJson("/api/food?date=2026-11-28")
        assertThat(day.json<Map<String, Any?>>("$").keys).contains("logStatus").doesNotContain("complete")
        assertThat(day.json<Boolean>("$.incomplete")).isFalse()
        // F40: Eten's day page gets the same answer as the history, and null for today
        val dates = listOf("2026-11-25", "2026-11-26", "2026-11-27", "2026-11-28", "2026-11-29", "2026-11-30")
        assertThat(dates.map { getJson("/api/food?date=$it").json<String?>("$.logStatus") }).containsExactly(null, "LOW", "ENOUGH", "CONFIRMED", "MARKED", null)
    }

    @Test
    fun `a second statement for a day wins over the first, and none or both is a 400 (ADR 0022 F38)`() {
        fun columns() = db.owner.queryForMap("SELECT incomplete, complete FROM food_day WHERE user_id = ? AND calendar_date = '2026-11-28'", owner)
        assertThat(post("/api/food/entries", quick("300", date = "2026-11-28")).status()).isEqualTo(201)

        assertThat(put("/api/food/days/2026-11-28", """{"incomplete":true}""").status()).isEqualTo(204)
        assertThat(columns()).containsEntry("incomplete", true).containsEntry("complete", false)
        assertThat(put("/api/food/days/2026-11-28", """{"complete":true}""").status()).isEqualTo(204)
        assertThat(columns()).containsEntry("incomplete", false).containsEntry("complete", true)
        assertThat(put("/api/food/days/2026-11-28", """{"incomplete":true}""").status()).describedAs("the later statement wins").isEqualTo(204)
        assertThat(columns()).containsEntry("incomplete", true).containsEntry("complete", false)
        assertThat(put("/api/food/days/2026-11-28", """{"complete":true}""").status()).isEqualTo(204)
        assertThat(put("/api/food/days/2026-11-28", """{"incomplete":false}""").status()).isEqualTo(204)
        assertThat(columns()).describedAs("a false clears only its own").containsEntry("complete", true)
        assertThat(put("/api/food/days/2026-11-28", """{"complete":false}""").status()).isEqualTo(204)
        assertThat(columns()).containsEntry("incomplete", false).containsEntry("complete", false)
        assertThat(getJson("/api/food/target/history?weeks=1").json<String>("$.days[4].logStatus")).isEqualTo("LOW")

        for (body in listOf("{}", """{"incomplete":true,"complete":true}""", """{"incomplete":false,"complete":false}""", """{"complete":null}""")) {
            val result = put("/api/food/days/2026-11-28", body)
            assertThat(result.status()).describedAs(body).isEqualTo(400)
            assertThat(result.code()).describedAs(body).isEqualTo("INVALID_PARAMETER")
        }
        assertThat(put("/api/food/days/nonsense", "{}").body()).describedAs("the date is checked first, then the body").contains("date must be")
        assertThat(columns()).describedAs("a refused body changes nothing").containsEntry("complete", false)
    }

    // ------------------------------------------------------------------------------------------------- carb target (ADR 0022 F22)

    private fun profile(carbGuide: Boolean, fixed: String = "[]") = db.owner.update(
        "INSERT INTO coach_profile (user_id, carb_guide, fixed_sessions, updated_at) VALUES (?, ?, ?::jsonb, now()) " +
            "ON CONFLICT (user_id) DO UPDATE SET carb_guide = EXCLUDED.carb_guide, fixed_sessions = EXCLUDED.fixed_sessions",
        owner, carbGuide, fixed,
    )

    private fun plannedRun(minutes: Int, intensity: String = "NORMAL") = db.owner.update(
        "INSERT INTO planned_workout (user_id, id, plan_id, plan_date, kind, title, intensity, start_time, minutes) VALUES (?, 702, 601, '2026-11-30', 'RUN', 'Duurloop', ?, '08:00', ?)",
        owner, intensity, minutes,
    )

    @Test
    fun `with the guide off the target has the old numbers and the new fields say so, the guide is offered when the week holds a run`() {
        seedGarminWeek()
        plannedRun(120)

        val day = getJson("/api/food")

        assertThat(day.json<Int>("$.target.kcal")).describedAs("E 2600 - 550 + 200: the long day changes nothing without the guide").isEqualTo(2250)
        assertThat(day.json<Int>("$.target.trainingAdjustKcal")).isEqualTo(200)
        assertThat(day.json<Int>("$.target.trainingMinutes")).isEqualTo(120)
        assertThat(day.json<Int>("$.target.longSpreadKcal")).isZero()
        assertThat(day.json<String>("$.target.carbGuide")).isEqualTo("OFFER")
        assertThat(day.json<Any?>("$.target.carbs")).isNull()
        assertThat(day.json<Any?>("$.target.carbsNone")).isNull()
        assertThat(day.json<Any?>("$.remaining.carbsG")).isNull()
    }

    @Test
    fun `with the guide off and no run, ride or swim in the week the guide is OFF, not offered`() {
        seedGarminWeek()

        val day = getJson("/api/food")

        assertThat(day.json<String>("$.target.carbGuide")).isEqualTo("OFF")
        assertThat(day.json<Int>("$.target.trainingMinutes")).isZero()
    }

    @Test
    fun `with the guide on a long run gives the long-day kcal, the capped carb number and the remaining carbs`() {
        seedGarminWeek()
        profile(carbGuide = true)
        plannedRun(120)

        val empty = getJson("/api/food")
        assertThat(post("/api/food/entries", quick("500", ""","proteinG":30,"carbsG":60""")).status()).isEqualTo(201)
        val eaten = getJson("/api/food")

        // E 2600 - 550 + t 200 + tLong 5 x (120 - 60) = 2550; 7 g/kg x 90 kg = 630 g asks more than the room (2550 - 4 x 162 - 9 x 57) / 4 = 347.25
        assertThat(empty.json<Int>("$.target.kcal")).isEqualTo(2550)
        assertThat(empty.json<Int>("$.target.trainingAdjustKcal")).isEqualTo(500)
        assertThat(empty.json<Int>("$.target.trainingMinutes")).isEqualTo(120)
        assertThat(empty.json<String>("$.target.carbGuide")).isEqualTo("ON")
        assertThat(empty.json<Map<String, Any?>>("$.target.carbs")).isEqualTo(
            mapOf("g" to 345, "gPerKg" to 7, "guideG" to 630, "capped" to true, "dayClass" to "LONG", "refKg" to "WEIGHT"),
        )
        assertThat(empty.json<Any?>("$.target.carbsNone")).isNull()
        assertThat(empty.json<Double>("$.remaining.carbsG")).describedAs("nothing eaten is 0 g eaten").isEqualTo(345.0)
        assertThat(eaten.json<Double>("$.remaining.carbsG")).isEqualTo(285.0)
        val row = db.owner.queryForMap("SELECT carb_target_g, carb_g_per_kg, carb_guide_g, carb_capped, carb_ref_kg, carb_day_class, training_minutes, long_spread_kcal FROM food_target_day WHERE user_id = ? AND calendar_date = '2026-11-30'", owner)
        assertThat(row).containsEntry("carb_target_g", 345).containsEntry("carb_g_per_kg", 7).containsEntry("carb_guide_g", 630).containsEntry("carb_capped", true)
            .containsEntry("carb_ref_kg", "WEIGHT").containsEntry("carb_day_class", "LONG").containsEntry("training_minutes", 120).containsEntry("long_spread_kcal", 0)
    }

    @Test
    fun `with the guide on and no weight the target says NO_WEIGHT instead of a carb number`() {
        (1L..7L).forEach { burned(it, 2600.0) }
        profile(carbGuide = true)

        val day = getJson("/api/food")

        assertThat(day.json<String>("$.target.carbGuide")).isEqualTo("ON")
        assertThat(day.json<Any?>("$.target.carbs")).isNull()
        assertThat(day.json<String>("$.target.carbsNone")).isEqualTo("NO_WEIGHT")
        assertThat(day.json<Any?>("$.remaining.carbsG")).isNull()
    }

    @Test
    fun `with the guide on and too little room under a floor target the target says NO_ROOM`() {
        (1L..7L).forEach { burned(it, 1800.0, bmr = 1700.0) }
        (1L..4L).forEach { weighed(it, 120.0) }
        profile(carbGuide = true)

        val day = getJson("/api/food")

        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(1700)
        assertThat(day.json<Any?>("$.target.carbs")).isNull()
        assertThat(day.json<String>("$.target.carbsNone")).isEqualTo("NO_ROOM")
    }

    @Test
    fun `a fixed session counts in the training add when the week has no accepted plan, as Vandaag shows it (F22 correction)`() {
        seedGarminWeek()
        db.owner.update("DELETE FROM planned_meal")
        db.owner.update("DELETE FROM week_plan")
        profile(carbGuide = false, fixed = """[{"weekday":"MONDAY","start":"18:00","minutes":45,"kind":"STRENGTH","intensity":"HARD","title":""}]""")

        val day = getJson("/api/food")

        assertThat(day.json<Int>("$.target.trainingAdjustKcal")).isEqualTo(300)
        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(2350)
    }

    @Test
    fun `an earlier day shows its stored carb target only while the guide is on, and the history names it`() {
        db.owner.update(
            "INSERT INTO food_target_day (user_id, calendar_date, expenditure_garmin_kcal, expenditure_kcal, target_kcal, protein_target_g, deficit_kcal, training_adjust_kcal, floor_applied, source, computed_at, " +
                "carb_target_g, carb_g_per_kg, carb_guide_g, carb_capped, carb_ref_kg, carb_day_class, training_minutes, long_spread_kcal) " +
                "VALUES (?, '2026-11-29', 2600, 2600, 3100, 144, 0, 500, false, 'GARMIN', now(), 490, 7, 490, false, 'GOAL', 'LONG', 120, 43)",
            owner,
        )
        profile(carbGuide = true)

        val on = getJson("/api/food?date=2026-11-29")
        val history = getJson("/api/food/target/history?weeks=1")

        assertThat(on.json<String>("$.target.carbGuide")).isEqualTo("ON")
        assertThat(on.json<Map<String, Any?>>("$.target.carbs")).isEqualTo(mapOf("g" to 490, "gPerKg" to 7, "guideG" to 490, "capped" to false, "dayClass" to "LONG", "refKg" to "GOAL"))
        assertThat(on.json<Int>("$.target.trainingMinutes")).isEqualTo(120)
        assertThat(on.json<Int>("$.target.longSpreadKcal")).isEqualTo(43)
        assertThat(on.json<Double>("$.remaining.carbsG")).isEqualTo(490.0)
        assertThat(history.json<Int>("$.days[5].carbTargetG")).isEqualTo(490)
        assertThat(history.json<Any?>("$.days[4].carbTargetG")).isNull()

        db.owner.update("UPDATE coach_profile SET carb_guide = false")
        val off = getJson("/api/food?date=2026-11-29")
        assertThat(off.json<String>("$.target.carbGuide")).isEqualTo("OFF")
        assertThat(off.json<Any?>("$.target.carbs")).isNull()
        assertThat(off.json<Any?>("$.remaining.carbsG")).isNull()
    }

    @Test
    fun `after a sync run the snapshot hook stores today's target, so the history has today's row without any GET of the day (ADR 0022 F7)`() {
        seedGarminWeek()
        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_target_day", Long::class.java)).isZero()

        snapshot.afterSync(UserId(owner))
        snapshot.afterSync(UserId(owner)) // idempotent

        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_target_day", Long::class.java)).isEqualTo(1L)
        assertThat(db.owner.queryForObject("SELECT target_kcal FROM food_target_day WHERE calendar_date = '2026-11-30'", Int::class.java)).isEqualTo(2050)
        val history = getJson("/api/food/target/history?weeks=1")
        assertThat(history.json<Int>("$.days[6].targetKcal")).isEqualTo(2050)
    }

    @Test
    fun `the target follows the pace of the profile, 0 holds the weight`() {
        seedGarminWeek()
        val profile = """"enabled":false,"intakeDone":false,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"" """.trim()

        assertThat(put("/api/coach/profile", "{$profile,\"weightPaceKgPerWeek\":0}").status()).isEqualTo(200)

        val day = getJson("/api/food")
        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(2600)
        assertThat(day.json<Int>("$.target.deficitKcal")).isZero()
    }

    // ------------------------------------------------------------------------------------------------- POST /days/{date}/copy (ADR 0022 F20)

    private val yesterday = "2026-11-29"

    private fun copy(date: String, from: String, slot: String = "BREAKFAST") = post("/api/food/days/$date/copy", """{"from":"$from","slot":"$slot"}""")

    private fun seedYesterday() {
        val bodies = listOf(
            """{"date":"$yesterday","slot":"BREAKFAST","source":"QUICK","name":"Brood","amount":1,"unit":"serving","kcal":210.5,"proteinG":7.5,"carbsG":null,"fatG":2.5}""",
            """{"date":"$yesterday","slot":"BREAKFAST","source":"ESTIMATE","name":"Kaas","amount":40,"unit":"g","kcal":160,"proteinG":10,"carbsG":0.5,"fatG":13,"portion":{"name":"plakje","grams":20,"ml":null},"count":2}""",
        )
        for (body in bodies) assertThat(post("/api/food/entries", body).status()).isEqualTo(201)
    }

    @Test
    fun `copy answers 201 with the created entries in order, equal to the source, and the day shows them`() {
        seedYesterday()

        val result = copy(today, yesterday)

        assertThat(result.status()).isEqualTo(201)
        assertThat(result.json<Int>("$.entries.length()")).isEqualTo(2)
        assertThat(result.json<List<String>>("$.entries[*].name")).containsExactly("Brood", "Kaas")
        assertThat(result.json<List<String>>("$.entries[*].date").toSet()).containsExactly(today)
        assertThat(result.json<Double>("$.entries[0].kcal")).isEqualTo(210.5)
        assertThat(result.json<Any?>("$.entries[0].carbsG")).isNull()
        assertThat(result.json<Double>("$.entries[1].amount")).isEqualTo(40.0)
        assertThat(result.json<Double>("$.entries[1].count")).isEqualTo(2.0)
        assertThat(result.json<String>("$.entries[1].portion.name")).isEqualTo("plakje")
        assertThat(result.json<Map<String, Any?>>("$.entries[0]")).containsKeys("id", "per100", "editable", "hidden", "invalid", "portion", "count")
        assertThat(getJson("/api/food?date=$today").json<Double>("$.totals.kcal")).isEqualTo(370.5)
        assertThat(getJson("/api/food?date=$yesterday").json<Int>("$.entries.length()")).describedAs("the source day is untouched").isEqualTo(2)
    }

    @Test
    fun `two copies of one user at the same moment give exactly one 201 and one 409 COPY_STALE, and the entries once`() {
        seedYesterday()
        repeat(6) { round ->
            db.owner.update("DELETE FROM food_entry WHERE calendar_date = ?::date", today)
            val start = java.util.concurrent.CountDownLatch(1)
            val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
            try {
                val results = List(2) {
                    pool.submit<MvcResult> {
                        start.await()
                        dev.opencoach.app.scope.UserScope.run(owner) { copy(today, yesterday) }
                    }
                }
                start.countDown()
                val outcomes = results.map { it.get(30, java.util.concurrent.TimeUnit.SECONDS) }

                assertThat(outcomes.map { it.status() }).describedAs("round $round").containsExactlyInAnyOrder(201, 409)
                assertThat(outcomes.single { it.status() == 409 }.code()).isEqualTo("COPY_STALE")
                assertThat(getJson("/api/food?date=$today").json<Int>("$.entries.length()")).describedAs("round $round: the entries once").isEqualTo(2)
            } finally {
                pool.shutdownNow()
            }
        }
    }

    @Test
    fun `copy is COPY_STALE 409 when the target slot already counts an entry or the source has nothing, and writes nothing`() {
        seedYesterday()
        post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"QUICK","name":"Al gegeten","amount":1,"unit":"serving","kcal":100}""")
        val before = entryCount()

        val taken = copy(today, yesterday)
        val nothing = copy(today, yesterday, "DINNER")

        assertThat(taken.status()).isEqualTo(409)
        assertThat(taken.code()).isEqualTo("COPY_STALE")
        assertThat(nothing.status()).isEqualTo(409)
        assertThat(nothing.code()).isEqualTo("COPY_STALE")
        assertThat(entryCount()).isEqualTo(before)
    }

    @Test
    fun `copy is a 400 for a bad date, a future target, a source not before the target and an unknown slot`() {
        seedYesterday()
        val before = entryCount()

        for (result in listOf(copy("2026-13-40", yesterday), copy(today, "nope"), copy("2026-12-01", today), copy(today, today), copy(yesterday, today))) {
            assertThat(result.status()).isEqualTo(400)
            assertThat(result.code()).isEqualTo("INVALID_DATE")
        }
        val slot = copy(today, yesterday, "BRUNCH")
        assertThat(slot.status()).isEqualTo(400)
        assertThat(slot.code()).isEqualTo("INVALID_PARAMETER")
        assertThat(post("/api/food/days/$today/copy", "{}").status()).isEqualTo(400)
        assertThat(entryCount()).isEqualTo(before)
    }

    @Test
    fun `undo of a copy is a DELETE of each returned id, and then the slot can be copied again`() {
        seedYesterday()
        val ids = copy(today, yesterday).json<List<Int>>("$.entries[*].id")

        for (id in ids) assertThat(delete("/api/food/entries/$id").status()).isEqualTo(204)

        assertThat(getJson("/api/food?date=$today").json<Int>("$.entries.length()")).isZero()
        assertThat(copy(today, yesterday).status()).isEqualTo(201)
    }

    @Test
    fun `a copy does not teach the portion memory`() {
        seedYesterday()
        db.owner.update("DELETE FROM food_portion_memory")

        copy(today, yesterday)

        assertThat(db.owner.queryForObject("SELECT count(*) FROM food_portion_memory", Long::class.java)).isZero()
    }

    @Test
    fun `an older client's profile PUT keeps the pace when it omits it, and only 0, 0_25, 0_5 or 0_75 are accepted`() {
        val profile = """"enabled":false,"intakeDone":false,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"" """.trim()

        assertThat(getJson("/api/coach/profile").json<Double>("$.weightPaceKgPerWeek")).describedAs("the seeded existing user").isEqualTo(0.5)
        assertThat(put("/api/coach/profile", "{$profile,\"weightPaceKgPerWeek\":0.25}").json<Double>("$.weightPaceKgPerWeek")).isEqualTo(0.25)
        assertThat(put("/api/coach/profile", "{$profile}").json<Double>("$.weightPaceKgPerWeek")).describedAs("omitted: unchanged").isEqualTo(0.25)
        assertThat(put("/api/coach/profile", "{$profile,\"weightPaceKgPerWeek\":0}").json<Double>("$.weightPaceKgPerWeek")).isEqualTo(0.0)
        for (bad in listOf("0.3", "1", "-0.5", "0.51")) {
            val result = put("/api/coach/profile", "{$profile,\"weightPaceKgPerWeek\":$bad}")
            assertThat(result.status()).describedAs(bad).isEqualTo(400)
            assertThat(result.code()).describedAs(bad).isEqualTo("INVALID_PROFILE")
        }
        assertThat(getJson("/api/coach/profile").json<Double>("$.weightPaceKgPerWeek")).isEqualTo(0.0)
    }

    // ------------------------------------------------------------------------------------------------- weight direction (ADR 0022 F23)

    private val profileBody = """"enabled":false,"intakeDone":false,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],"earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"" """.trim()

    private fun putProfile(extra: String) = put("/api/coach/profile", "{$profileBody$extra}")

    private fun storedProfile() = db.owner.queryForMap("SELECT weight_direction, weight_pace_kg_per_week FROM coach_profile WHERE user_id = ?", owner)

    @Test
    fun `the profile carries weightDirection, a valid direction and pace pair round trips and the target follows it`() {
        for ((direction, pace) in listOf("LOSE" to 0.75, "LOSE" to 0.25, "HOLD" to 0.0, "GAIN" to 0.25, "GAIN" to 0.5)) {
            val saved = putProfile(""","weightDirection":"$direction","weightPaceKgPerWeek":$pace""")
            assertThat(saved.status()).describedAs("$direction $pace").isEqualTo(200)
            assertThat(saved.json<String>("$.weightDirection")).isEqualTo(direction)
            assertThat(saved.json<Double>("$.weightPaceKgPerWeek")).isEqualTo(pace)
            assertThat(getJson("/api/coach/profile").json<String>("$.weightDirection")).isEqualTo(direction)
        }
        assertThat(storedProfile()).containsEntry("weight_direction", "GAIN")
    }

    @Test
    fun `a direction without a pace keeps the pace when the direction allows it, else takes the default of the direction`() {
        assertThat(putProfile(""","weightDirection":"GAIN"""").json<Double>("$.weightPaceKgPerWeek")).describedAs("LOSE 0.5 -> GAIN keeps 0.5").isEqualTo(0.5)
        assertThat(putProfile(""","weightDirection":"HOLD"""").json<Double>("$.weightPaceKgPerWeek")).isEqualTo(0.0)
        assertThat(putProfile(""","weightDirection":"LOSE"""").json<Double>("$.weightPaceKgPerWeek")).describedAs("LOSE default").isEqualTo(0.5)
        assertThat(putProfile(""","weightDirection":"GAIN","weightPaceKgPerWeek":0.25""").json<Double>("$.weightPaceKgPerWeek")).isEqualTo(0.25)
        assertThat(putProfile(""","weightDirection":"LOSE","weightPaceKgPerWeek":0.75""").json<Double>("$.weightPaceKgPerWeek")).isEqualTo(0.75)
        assertThat(putProfile(""","weightDirection":"GAIN"""").json<Double>("$.weightPaceKgPerWeek")).describedAs("0.75 is no GAIN pace: the default").isEqualTo(0.25)
        assertThat(putProfile(""","weightDirection":null""").json<Double>("$.weightPaceKgPerWeek")).describedAs("null = not chosen, pace 0").isEqualTo(0.0)
        assertThat(storedProfile()).containsEntry("weight_direction", null)
    }

    @Test
    fun `a pair that does not go together is 400 INVALID_PROFILE with field weightPace and stores nothing`() {
        putProfile(""","weightDirection":"LOSE","weightPaceKgPerWeek":0.5""")
        for (bad in listOf(
            ""","weightDirection":"LOSE","weightPaceKgPerWeek":0""",
            ""","weightDirection":"HOLD","weightPaceKgPerWeek":0.5""",
            ""","weightDirection":"GAIN","weightPaceKgPerWeek":0.75""",
            ""","weightDirection":null,"weightPaceKgPerWeek":0.5""",
            ""","weightDirection":"BULK"""",
            ""","weightDirection":"lose"""",
            ""","weightDirection":"GAIN","weightPaceKgPerWeek":0.3""",
        )) {
            val result = putProfile(bad)
            assertThat(result.status()).describedAs(bad).isEqualTo(400)
            assertThat(result.code()).describedAs(bad).isEqualTo("INVALID_PROFILE")
            assertThat(result.json<String>("$.field")).describedAs(bad).isEqualTo("weightPace")
        }
        assertThat(storedProfile()).containsEntry("weight_direction", "LOSE").containsEntry("weight_pace_kg_per_week", java.math.BigDecimal("0.50"))
    }

    @Test
    fun `an older client that sends a pace without a direction - 0 is HOLD, a pace keeps a stored direction that allows it, else LOSE, a repeated pace changes nothing`() {
        putProfile(""","weightDirection":"GAIN","weightPaceKgPerWeek":0.25""")
        assertThat(putProfile(""","weightPaceKgPerWeek":0.5""").json<String>("$.weightDirection")).describedAs("GAIN allows 0.5").isEqualTo("GAIN")
        assertThat(putProfile(""","weightPaceKgPerWeek":0.75""").json<String>("$.weightDirection")).describedAs("GAIN does not allow 0.75: LOSE").isEqualTo("LOSE")
        assertThat(putProfile(""","weightPaceKgPerWeek":0""").json<String>("$.weightDirection")).isEqualTo("HOLD")
        assertThat(putProfile(""","weightPaceKgPerWeek":0.25""").json<String>("$.weightDirection")).describedAs("HOLD then a pace: LOSE").isEqualTo("LOSE")
        assertThat(putProfile("").json<String>("$.weightDirection")).describedAs("nothing sent: kept").isEqualTo("LOSE")

        db.owner.update("DELETE FROM coach_profile")
        db.owner.update("INSERT INTO coach_profile (user_id, updated_at) VALUES (?, now())", owner)
        assertThat(putProfile(""","weightPaceKgPerWeek":0""").json<Any?>("$.weightDirection")).describedAs("an unchanged pace never chooses for the person").isNull()
        assertThat(putProfile(""","weightPaceKgPerWeek":0.5""").json<String>("$.weightDirection")).describedAs("not chosen, then a pace: LOSE").isEqualTo("LOSE")
    }

    @Test
    fun `the target of a GAIN person has a surplus, the direction, the pace and the cap, and the floor row adds up`() {
        seedGarminWeek() // 90 kg, 2600 burned
        putProfile(""","weightDirection":"GAIN","weightPaceKgPerWeek":0.5""")

        val day = getJson("/api/food")

        // 0.5 kg a week = 550, 0.5 % of 90 kg = 495: the weight cap binds
        assertThat(day.json<String>("$.target.direction")).isEqualTo("GAIN")
        assertThat(day.json<Double>("$.target.paceKgPerWeek")).isEqualTo(0.5)
        assertThat(day.json<Int>("$.target.surplusKcal")).isEqualTo(495)
        assertThat(day.json<Int>("$.target.deficitKcal")).isZero()
        assertThat(day.json<String>("$.target.paceCap")).isEqualTo("WEIGHT")
        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(3100)
        val ledger = day.json<Int>("$.target.expenditureKcal") - day.json<Int>("$.target.deficitKcal") - day.json<Int>("$.target.longSpreadKcal") +
            day.json<Int>("$.target.surplusKcal") + day.json<Int>("$.target.trainingAdjustKcal")
        assertThat(day.json<Int>("$.target.kcal") - ledger).describedAs("the floor row (rounding) is small").isBetween(-5, 5)
        assertThat(db.owner.queryForMap("SELECT direction, pace_kg_per_week, surplus_kcal, pace_cap FROM food_target_day WHERE user_id = ?", owner))
            .containsEntry("direction", "GAIN").containsEntry("surplus_kcal", 495).containsEntry("pace_cap", "WEIGHT")
    }

    @Test
    fun `an existing person's LOSE target keeps its numbers and says no cap, no surplus`() {
        seedGarminWeek()

        val day = getJson("/api/food")

        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(2050)
        assertThat(day.json<String>("$.target.direction")).isEqualTo("LOSE")
        assertThat(day.json<Double>("$.target.paceKgPerWeek")).isEqualTo(0.5)
        assertThat(day.json<Int>("$.target.deficitKcal")).isEqualTo(550)
        assertThat(day.json<Int>("$.target.surplusKcal")).isZero()
        assertThat(day.json<Any?>("$.target.paceCap")).isNull()
    }

    @Test
    fun `a new person who has not chosen gets no deficit and the target says direction null`() {
        db.owner.update("DELETE FROM coach_profile")
        seedGarminWeek()

        val day = getJson("/api/food")

        assertThat(day.json<Int>("$.target.kcal")).isEqualTo(2600)
        assertThat(day.json<Any?>("$.target.direction")).isNull()
        assertThat(day.json<Double>("$.target.paceKgPerWeek")).isEqualTo(0.0)
        assertThat(day.json<Int>("$.target.deficitKcal")).isZero()
        assertThat(day.json<Int>("$.target.surplusKcal")).isZero()
        assertThat(day.json<Any?>("$.target.paceCap")).isNull()
    }

    @Test
    fun `an earlier day keeps the direction it was computed with after the profile changes`() {
        seedGarminWeek()
        putProfile(""","weightDirection":"GAIN","weightPaceKgPerWeek":0.25""")
        assertThat(getJson("/api/food").json<Int>("$.target.surplusKcal")).isEqualTo(275)

        putProfile(""","weightDirection":"HOLD"""")
        // the stored row of today is what an earlier day shows: move the stored date back one day
        db.owner.update("UPDATE food_target_day SET calendar_date = '2026-11-29'")
        val past = getJson("/api/food?date=2026-11-29")

        assertThat(past.json<String>("$.target.direction")).isEqualTo("GAIN")
        assertThat(past.json<Double>("$.target.paceKgPerWeek")).isEqualTo(0.25)
        assertThat(past.json<Int>("$.target.surplusKcal")).isEqualTo(275)
    }

    private fun storedDay(daysBack: Long, target: Int) = db.owner.update(
        "INSERT INTO food_target_day (user_id, calendar_date, expenditure_kcal, target_kcal, source, computed_at, deficit_kcal, training_adjust_kcal, floor_applied) " +
            "VALUES (?, ?::date, 2600, ?, 'GARMIN', now(), 550, 0, false) ON CONFLICT (user_id, calendar_date) DO UPDATE SET target_kcal = EXCLUDED.target_kcal",
        owner, LocalDate.parse(today).minusDays(daysBack).toString(), target,
    )

    private fun ate(daysBack: Long, kcal: Int) =
        assertThat(post("/api/food/entries", quick(kcal.toString(), "", LocalDate.parse(today).minusDays(daysBack).toString())).status()).isEqualTo(201)

    @Test
    fun `the day carries weekBalance only on an over day or the morning after, with at least 4 complete days, the total either way`() {
        seedGarminWeek() // today's target: 2600 - 550 = 2050; the days before are stored with 2050 as well
        (1L..6L).forEach { storedDay(it, 2050); ate(it, if (it == 1L) 2050 else 2000) }

        assertThat(getJson("/api/food").json<Any?>("$.weekBalance")).describedAs("today is not over, yesterday was not over").isNull()

        ate(0, 3000) // today 950 over
        val over = getJson("/api/food")
        assertThat(over.json<Double>("$.remaining.kcal")).isEqualTo(-950.0)
        assertThat(over.json<Int>("$.weekBalance.kcal")).describedAs("+950 today, 0 yesterday, -50 for each of five days: +700").isEqualTo(700)
        assertThat(over.json<Int>("$.weekBalance.countedDays")).isEqualTo(7)
        assertThat(over.json<String>("$.weekBalance.through")).isEqualTo("2026-11-30")

        assertThat(getJson("/api/food?date=2026-11-29").json<Any?>("$.weekBalance")).describedAs("yesterday was on its target").isNull()
    }

    @Test
    fun `the morning after an over day the week line ends yesterday, and it needs 4 complete days`() {
        seedGarminWeek()
        (1L..6L).forEach { storedDay(it, 2050); ate(it, if (it == 1L) 3000 else 2050) }

        val morning = getJson("/api/food")
        assertThat(morning.json<Double>("$.remaining.kcal")).describedAs("nothing eaten yet today").isEqualTo(2050.0)
        assertThat(morning.json<Int>("$.weekBalance.kcal")).isEqualTo(950)
        assertThat(morning.json<Int>("$.weekBalance.countedDays")).isEqualTo(6)
        assertThat(morning.json<String>("$.weekBalance.through")).isEqualTo("2026-11-29")

        db.owner.update("DELETE FROM food_target_day WHERE calendar_date BETWEEN '2026-11-25' AND '2026-11-27'")
        assertThat(getJson("/api/food").json<Any?>("$.weekBalance")).describedAs("3 counted days: yesterday and two more").isNull()
    }

    @Test
    fun `the week line is negative when the week was under, and a day marked not fully logged is not counted`() {
        seedGarminWeek()
        (1L..6L).forEach { storedDay(it, 2050); ate(it, 1500) }
        ate(0, 2100) // 50 over today

        val under = getJson("/api/food")
        assertThat(under.json<Int>("$.weekBalance.kcal")).describedAs("+50 today and six days of -550").isEqualTo(-3250)
        assertThat(under.json<Int>("$.weekBalance.countedDays")).isEqualTo(7)

        assertThat(put("/api/food/days/2026-11-27", """{"incomplete":true}""").status()).isEqualTo(204)
        val partial = getJson("/api/food")
        assertThat(partial.json<Int>("$.weekBalance.countedDays")).describedAs("the day marked not fully logged is left out").isEqualTo(6)
        assertThat(partial.json<Int>("$.weekBalance.kcal")).isEqualTo(-2700)
    }

    // ------------------------------------------------------------------------------------------------- NOVA (ADR 0042)

    private fun stubNovaProduct(code: String, name: String, novaNode: String) {
        off.stubFor(
            get(urlPathEqualTo("/api/v3/product/$code.json")).willReturn(
                aResponse().withBody(
                    """{"status":"success","result":{"id":"product_found"},"product":{"code":"$code","product_name_nl":"$name","serving_size":"200 ml",
                    "nutriments":{"energy-kcal_100g":46,"proteins_100g":3.4,"carbohydrates_100g":4.8,"fat_100g":1.5}$novaNode}}""",
                ),
            ),
        )
    }

    /** A product that is already cached (fresh), with OFF's `nova_group` in its raw node as the fetch stores it: no call to OFF, so no token of the product bucket (15 for this class). */
    private fun cacheNovaProduct(code: String, name: String, unit: String, novaNode: String) = db.owner.update(
        "INSERT INTO food_product (code, name, unit, kcal_per_100, protein_per_100, carbs_per_100, fat_per_100, fetched_at, raw) " +
            "VALUES (?, ?, ?, 46, 3.4, 4.8, 1.5, '2026-11-29T00:00:00Z'::timestamptz, CAST(? AS jsonb))",
        code, name, unit, """{"code":"$code"$novaNode}""",
    )

    /** `GARMINCOACH_WRITE_FIXTURES=1` rewrites `docs/adr/0042-fixtures/product.json` from the served answer (synthetic data); otherwise it is pinned STRICT. */
    @Test
    fun `a product search answers the NOVA group of each product, source OFF or null, as product dot json`() {
        off.stubFor(
            get(urlPathEqualTo("/search")).willReturn(
                aResponse().withBody(
                    """{"hits":[{"code":"$MILK","product_name_nl":"Yoghurtdrink aardbei","brands":"Optimel","serving_size":"1 flesje (330 ml)","serving_quantity":330,"nova_group":4,
                        "nutriments":{"energy-kcal_100g":33,"proteins_100g":3.2,"carbohydrates_100g":3.9,"fat_100g":0.1}},
                       {"code":"$BREAD","product_name_nl":"Kwark","nutriments":{"energy-kcal_100g":54,"proteins_100g":9,"carbohydrates_100g":4,"fat_100g":0.2}}]}""",
                ),
            ),
        )

        val found = getJson("/api/food/products?q=yoghurt")

        assertThat(found.status()).describedAs(found.body()).isEqualTo(200)
        assertThat(found.json<List<Any?>>("$.products[*].nova")).containsExactly(mapOf("group" to 4, "source" to "OFF"), null)
        val file = java.nio.file.Path.of("../../docs/adr/0042-fixtures/product.json")
        if (System.getenv("GARMINCOACH_WRITE_FIXTURES") == "1") {
            val mapper = tools.jackson.databind.json.JsonMapper.builder().build()
            java.nio.file.Files.writeString(file, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(mapper.readTree(found.body())) + "\n")
        }
        JSONAssert.assertEquals(java.nio.file.Files.readString(file), found.body(), JSONCompareMode.STRICT)
    }

    @Test
    fun `a scanned product answers its NOVA group, and null when Open Food Facts has none`() {
        cacheNovaProduct(MILK, "Halfvolle melk", "ml", ""","nova_group":4""")
        cacheNovaProduct(BREAD, "Volkoren brood", "g", "")

        assertThat(getJson("/api/food/products/barcode/$MILK").json<Map<String, Any?>>("$.nova")).isEqualTo(mapOf("group" to 4, "source" to "OFF"))
        assertThat(getJson("/api/food/products/barcode/$BREAD").json<Any?>("$.nova")).isNull()
    }

    private fun estimateBody(nova: String?, name: String = "Cola") =
        """{"date":"$today","slot":"LUNCH","source":"ESTIMATE","name":"$name","amount":330,"unit":"ml","kcal":139,"proteinG":0,"carbsG":35,"fatG":0${nova?.let { ""","nova":$it""" } ?: ""}}"""

    private fun storedNova(id: Int): Pair<Int?, String?> = db.owner.queryForMap("SELECT nova_group, nova_source FROM food_entry WHERE id = ?", id).let {
        (it["nova_group"] as Number?)?.toInt() to it["nova_source"] as String?
    }

    @Test
    fun `a POST ESTIMATE or QUICK keeps the client's nova as sent, cleaned, and every response and the recent list carry it (ADR 0042 section 6)`() {
        val estimate = post("/api/food/entries", estimateBody("""{"group":4,"source":"ESTIMATE"}"""))
        assertThat(estimate.status()).describedAs(estimate.body()).isEqualTo(201)
        assertThat(estimate.json<Map<String, Any?>>("$.nova")).isEqualTo(mapOf("group" to 4, "source" to "ESTIMATE"))
        assertThat(storedNova(estimate.json("$.id"))).isEqualTo(4 to "ESTIMATE")

        val quick = post("/api/food/entries", quick("80", ""","nova":{"group":2,"source":"USER"}"""))
        assertThat(quick.status()).isEqualTo(201)
        assertThat(quick.json<Map<String, Any?>>("$.nova")).describedAs("a recent re-add of a QUICK entry keeps what the person chose").isEqualTo(mapOf("group" to 2, "source" to "USER"))

        val day = getJson("/api/food")
        assertThat(day.json<List<Map<String, Any?>>>("$.entries[?(@.source=='ESTIMATE')].nova").single()).isEqualTo(mapOf("group" to 4, "source" to "ESTIMATE"))
        assertThat(day.json<List<Map<String, Any?>>>("$.entries[?(@.source=='QUICK')].nova").single()).isEqualTo(mapOf("group" to 2, "source" to "USER"))
        val recent = getJson("/api/food/recent")
        assertThat(recent.json<List<Map<String, Any?>>>("$.items[?(@.source=='ESTIMATE')].nova").single()).isEqualTo(mapOf("group" to 4, "source" to "ESTIMATE"))
        assertThat(recent.json<List<Map<String, Any?>>>("$.items[?(@.source=='QUICK')].nova").single()).isEqualTo(mapOf("group" to 2, "source" to "USER"))
    }

    @Test
    fun `an unreadable nova on a POST is stored as unknown, never a 400, and group and source are never half set`() {
        val bad = listOf(
            """{"group":7,"source":"ESTIMATE"}""", """{"group":0,"source":"ESTIMATE"}""", """{"group":2.5,"source":"ESTIMATE"}""", """{"group":"x","source":"USER"}""",
            """{"group":3}""", """{"source":"USER"}""", """{"group":3,"source":"GUESS"}""", """{"group":null,"source":"USER"}""", "\"4\"", "[4]", "4", "true", "null",
        )
        for (nova in bad) {
            val created = post("/api/food/entries", estimateBody(nova))
            assertThat(created.status()).describedAs("nova $nova: ${created.body()}").isEqualTo(201)
            assertThat(created.json<Any?>("$.nova")).describedAs("nova $nova").isNull()
            assertThat(storedNova(created.json("$.id"))).describedAs("nova $nova").isEqualTo(null to null)
        }
    }

    @Test
    fun `a POST of another source never reads the client's nova, OFF takes the cached product's group with source OFF or none (ADR 0042 section 2)`() {
        val clientNova = """"nova":{"group":4,"source":"USER"}"""
        val planned = post("/api/food/entries", """{"date":"$today","source":"PLANNED","plannedMealId":40,$clientNova}""")
        assertThat(planned.status()).describedAs(planned.body()).isEqualTo(201)
        assertThat(planned.json<Any?>("$.nova")).describedAs("PLANNED from a recipe").isNull()
        val mealie = post("/api/food/entries", """{"date":"$today","slot":"DINNER","source":"MEALIE","recipeId":"r-soup",$clientNova}""")
        assertThat(mealie.status()).describedAs(mealie.body()).isEqualTo(201)
        assertThat(mealie.json<Any?>("$.nova")).describedAs("MEALIE").isNull()

        stubNovaProduct(MILK, "Halfvolle melk", ""","nova_group":1""")
        cacheNovaProduct(BREAD, "Volkoren brood", "g", "")
        val fetched = getJson("/api/food/products/barcode/$MILK")
        assertThat(fetched.status()).isEqualTo(200)
        assertThat(db.owner.queryForObject("SELECT raw->'nova_group' FROM food_product WHERE code = ?", String::class.java, MILK)).describedAs("the fetch asked for and stored OFF's group").isEqualTo("1")
        val withGroup = post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"OFF","productCode":"$MILK","amount":200,"unit":"ml",$clientNova}""")
        assertThat(withGroup.status()).describedAs(withGroup.body()).isEqualTo(201)
        assertThat(withGroup.json<Map<String, Any?>>("$.nova")).describedAs("the server's value, not the client's 4/USER").isEqualTo(mapOf("group" to 1, "source" to "OFF"))
        assertThat(storedNova(withGroup.json("$.id"))).isEqualTo(1 to "OFF")
        val without = post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"OFF","productCode":"$BREAD","amount":35,"unit":"g",$clientNova}""")
        assertThat(without.status()).describedAs(without.body()).isEqualTo(201)
        assertThat(without.json<Any?>("$.nova")).describedAs("OFF has no group for it: unknown, whatever the client sends").isNull()
        off.verify(1, getRequestedFor(urlPathEqualTo("/api/v3/product/$MILK.json")).withQueryParam("fields", equalTo("code,product_name,product_name_nl,product_name_en,brands,serving_size,serving_quantity,nutriments,nova_group")))
    }

    @Test
    fun `a cached product row has its NOVA group at once, derived from its raw node, and an OFF entry from it is computed without calling Open Food Facts`() {
        fun cache(code: String, raw: String) = db.owner.update(
            "INSERT INTO food_product (code, name, unit, kcal_per_100, fetched_at, raw) VALUES (?, 'Melk', 'ml', 46, '2026-11-29T00:00:00Z'::timestamptz, CAST(? AS jsonb))", code, raw,
        )
        cache(MILK, """{"code":"$MILK","nova_group":4}""")
        cache(BREAD, """{"code":"$BREAD","nova_group":"3"}""")
        cache("6000000000010", """{"code":"6000000000010","nova_group":9}""")
        cache("6000000000011", """{"code":"6000000000011"}""")
        cache("6000000000012", """{"code":"6000000000012","nova_group":null}""")

        val expected = mapOf(MILK to mapOf("group" to 4, "source" to "OFF"), BREAD to mapOf("group" to 3, "source" to "OFF"), "6000000000010" to null, "6000000000011" to null, "6000000000012" to null)
        for ((code, nova) in expected) {
            val created = post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"OFF","productCode":"$code","amount":100,"unit":"ml"}""")
            assertThat(created.status()).describedAs("$code ${created.body()}").isEqualTo(201)
            assertThat(created.json<Any?>("$.nova")).describedAs(code).isEqualTo(nova)
        }
        off.verify(0, getRequestedFor(urlPathEqualTo("/api/v3/product/$MILK.json")))
    }

    @Test
    fun `PATCH nova sets the group with source USER, clears it with a null group, leaves it with an absent or null nova, and a source in the body is ignored (ADR 0042 N12)`() {
        val id = post("/api/food/entries", estimateBody("""{"group":4,"source":"ESTIMATE"}""")).json<Int>("$.id")

        val set = patch("/api/food/entries/$id", """{"nova":{"group":3,"source":"OFF"}}""")
        assertThat(set.status()).describedAs(set.body()).isEqualTo(200)
        assertThat(set.json<Map<String, Any?>>("$.nova")).describedAs("the person's choice is USER, whatever source the body claims").isEqualTo(mapOf("group" to 3, "source" to "USER"))
        assertThat(storedNova(id)).isEqualTo(3 to "USER")

        val absent = patch("/api/food/entries/$id", """{"name":"Cola light"}""")
        assertThat(absent.json<Map<String, Any?>>("$.nova")).describedAs("absent = unchanged").isEqualTo(mapOf("group" to 3, "source" to "USER"))
        val explicitNull = patch("/api/food/entries/$id", """{"nova":null,"slot":"DINNER"}""")
        assertThat(explicitNull.json<Map<String, Any?>>("$.nova")).describedAs("null = unchanged").isEqualTo(mapOf("group" to 3, "source" to "USER"))
        val noGroupKey = patch("/api/food/entries/$id", """{"nova":{}}""")
        assertThat(noGroupKey.json<Map<String, Any?>>("$.nova")).describedAs("an object without group = unchanged").isEqualTo(mapOf("group" to 3, "source" to "USER"))

        val cleared = patch("/api/food/entries/$id", """{"nova":{"group":null}}""")
        assertThat(cleared.status()).describedAs(cleared.body()).isEqualTo(200)
        assertThat(cleared.json<Any?>("$.nova")).isNull()
        assertThat(storedNova(id)).isEqualTo(null to null)
        assertThat(patch("/api/food/entries/$id", """{"amount":1}""").json<Any?>("$.nova")).describedAs("still unknown afterwards").isNull()
        assertThat(patch("/api/food/entries/$id", """{"nova":{"group":4}}""").json<Map<String, Any?>>("$.nova")).isEqualTo(mapOf("group" to 4, "source" to "USER"))
    }

    @Test
    fun `PATCH keeps the stored nova on every other edit and never re-derives it from the product, an OFF entry included (ADR 0042 N7)`() {
        cacheNovaProduct(MILK, "Halfvolle melk", "ml", ""","nova_group":1""")
        val offId = post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"OFF","productCode":"$MILK","amount":200,"unit":"ml"}""").json<Int>("$.id")
        assertThat(patch("/api/food/entries/$offId", """{"nova":{"group":4}}""").json<Map<String, Any?>>("$.nova")).isEqualTo(mapOf("group" to 4, "source" to "USER"))

        val resized = patch("/api/food/entries/$offId", """{"amount":400}""")
        assertThat(resized.json<Double>("$.kcal")).describedAs("the product is recomputed").isEqualTo(184.0)
        assertThat(resized.json<Map<String, Any?>>("$.nova")).describedAs("the product's group 1 is NOT read again").isEqualTo(mapOf("group" to 4, "source" to "USER"))

        val estimate = post("/api/food/entries", estimateBody("""{"group":4,"source":"ESTIMATE"}""")).json<Int>("$.id")
        val edited = patch("/api/food/entries/$estimate", """{"amount":660,"kcal":278,"name":"Grote cola","slot":"DINNER"}""")
        assertThat(edited.status()).describedAs(edited.body()).isEqualTo(200)
        assertThat(edited.json<Map<String, Any?>>("$.nova")).describedAs("NOVA never scales or changes with amount, kcal, name or slot").isEqualTo(mapOf("group" to 4, "source" to "ESTIMATE"))
        assertThat(storedNova(estimate)).isEqualTo(4 to "ESTIMATE")
    }

    @Test
    fun `a PATCH nova that is not an integer group 1 to 4 is 400 INVALID_PARAMETER and the entry is unchanged (ADR 0042 N12)`() {
        val id = post("/api/food/entries", estimateBody("""{"group":4,"source":"ESTIMATE"}""")).json<Int>("$.id")

        for (nova in listOf("""{"group":0}""", """{"group":5}""", """{"group":-1}""", """{"group":2.5}""", """{"group":"3"}""", """{"group":"x"}""", """{"group":true}""", """{"group":[3]}""", """{"group":{}}""", "\"3\"", "3", "[3]", "true")) {
            val refused = patch("/api/food/entries/$id", """{"name":"Anders","nova":$nova}""")
            assertThat(refused.status()).describedAs("nova $nova: ${refused.body()}").isEqualTo(400)
            assertThat(refused.code()).describedAs("nova $nova").isEqualTo("INVALID_PARAMETER")
        }
        assertThat(storedNova(id)).describedAs("nothing was changed").isEqualTo(4 to "ESTIMATE")
        assertThat(db.owner.queryForObject("SELECT name FROM food_entry WHERE id = ?", String::class.java, id)).isEqualTo("Cola")
    }

    @Test
    fun `a GARMIN entry has no NOVA, and a PATCH with nova does not give it one`() {
        val pasta = seedGarmin("g-nova", 500.0)

        val day = getJson("/api/food")
        assertThat(day.json<Any?>("$.entries[0].nova")).isNull()
        val patched = patch("/api/food/entries/$pasta", """{"hidden":false,"nova":{"group":4}}""")
        assertThat(patched.status()).describedAs(patched.body()).isEqualTo(200)
        assertThat(patched.json<Any?>("$.nova")).isNull()
        assertThat(storedNova(pasta.toInt())).isEqualTo(null to null)
    }

    /** The three day shapes of `docs/adr/0042-fixtures`, built from entries through the API: the server's numbers equal the fixture's. */
    private fun novaFixture(name: String): String = java.nio.file.Files.readString(java.nio.file.Path.of("../../docs/adr/0042-fixtures/$name"))

    private fun assertDayEqualsNovaFixture(day: MvcResult, name: String) {
        val expected = JsonPath.parse(novaFixture(name))
        val actual = JsonPath.parse(day.body())
        assertThat(normalised(actual.read<Any?>("$.nova"))).describedAs("$name: the day nova block").isEqualTo(normalised(expected.read<Any?>("$.nova")))
        assertThat(normalised(actual.read<Any?>("$.totals.kcal"))).describedAs("$name: totals.kcal").isEqualTo(normalised(expected.read<Any?>("$.totals.kcal")))
        assertThat(actual.read<List<Any?>>("$.entries[*].nova").map { normalised(it) }).describedAs("$name: entries nova")
            .containsExactlyInAnyOrderElementsOf(expected.read<List<Any?>>("$.entries[*].nova").map { normalised(it) })
        assertThat(actual.read<Map<String, Any?>>("$").keys).describedAs("$name: every top-level key of the fixture is in the response").containsAll(expected.read<Map<String, Any?>>("$").keys)
    }

    @Test
    fun `the day nova block equals the shapes of food-day-partial, food-day-full and food-day-none-known of ADR 0042`() {
        // none-known: one 80 kcal QUICK entry without a group
        assertThat(post("/api/food/entries", quick("80")).status()).isEqualTo(201)
        assertDayEqualsNovaFixture(getJson("/api/food"), "food-day-none-known.json")

        // full: a cola (ESTIMATE 4) and a salmon the person set to 1; the quick entry is gone
        db.owner.update("DELETE FROM food_entry")
        post("/api/food/entries", estimateBody("""{"group":4,"source":"ESTIMATE"}"""))
        val zalm = post(
            "/api/food/entries",
            """{"date":"$today","slot":"DINNER","source":"ESTIMATE","name":"Zalm","amount":125,"unit":"g","kcal":260,"proteinG":25.0,"carbsG":0.0,"fatG":17.5,"nova":{"group":1,"source":"ESTIMATE"}}""",
        )
        assertThat(zalm.status()).isEqualTo(201)
        assertDayEqualsNovaFixture(getJson("/api/food"), "food-day-full.json")

        // partial: plus a milk from Open Food Facts (group 1) and the 80 kcal entry that has no group
        cacheNovaProduct(MILK, "Halfvolle melk", "ml", ""","nova_group":1""")
        assertThat(post("/api/food/entries", """{"date":"$today","slot":"BREAKFAST","source":"OFF","productCode":"$MILK","amount":200,"unit":"ml"}""").status()).isEqualTo(201)
        assertThat(post("/api/food/entries", quick("80")).status()).isEqualTo(201)
        patch("/api/food/entries/${zalm.json<Int>("$.id")}", """{"nova":{"group":1}}""")
        val partial = getJson("/api/food")
        assertDayEqualsNovaFixture(partial, "food-day-partial.json")
        assertThat(partial.json<Map<String, Any?>>("$.nova")).containsOnlyKeys("state", "counted", "kcal", "knownKcal", "upfKcal", "percent", "knownPercent")
    }

    @Test
    fun `the day nova block is null for a Garmin day and for an empty day, and a hidden or 0 kcal entry moves nothing`() {
        assertThat(getJson("/api/food").json<Any?>("$.nova")).describedAs("intake NONE").isNull()
        seedGarmin("g-n", 500.0)
        db.owner.update("INSERT INTO garmin_food_day (user_id, calendar_date, kcal, raw, synced_at) VALUES (?, '2026-11-30', 800, '{}', now())", owner)
        assertThat(getJson("/api/food").json<Any?>("$.nova")).describedAs("intake GARMIN").isNull()
        db.owner.update("DELETE FROM food_entry")
        db.owner.update("DELETE FROM garmin_food_day")

        val cola = post("/api/food/entries", estimateBody("""{"group":4,"source":"ESTIMATE"}""")).json<Int>("$.id")
        post("/api/food/entries", """{"date":"$today","slot":"SNACK","source":"QUICK","name":"Water","amount":1,"unit":"serving","kcal":0,"nova":{"group":1,"source":"USER"}}""")
        val both = getJson("/api/food")
        assertThat(both.json<Int>("$.nova.counted")).isEqualTo(2)
        assertThat(both.json<String>("$.nova.state")).describedAs("a 0 kcal entry never makes the day partial").isEqualTo("FULL")
        assertThat(both.json<Int>("$.nova.percent")).isEqualTo(100)

        db.owner.update("UPDATE food_entry SET hidden = true WHERE id = ?", cola)
        val left = getJson("/api/food")
        assertThat(left.json<Int>("$.nova.counted")).describedAs("the hidden cola is not counted").isEqualTo(1)
        assertThat(left.json<String>("$.nova.state")).describedAs("what is left is 0 kcal").isEqualTo("NONE")
        assertThat(left.json<Any?>("$.nova.percent")).isNull()
    }
}

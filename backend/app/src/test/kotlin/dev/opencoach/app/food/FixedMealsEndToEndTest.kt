package dev.opencoach.app.food

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.week.SwitchableModels
import dev.opencoach.core.coach.FakeLanguageModel
import dev.opencoach.core.coach.port.ModelReply
import dev.opencoach.core.coach.port.ModelStatus
import dev.opencoach.core.coach.port.ModelStop
import dev.opencoach.core.coach.port.ToolCall
import dev.opencoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Sunday 2026-11-29 10:00 UTC; the next day, 2026-11-30, is a Monday and the first day of week 2026-W49. */
private val NOW: Instant = Instant.parse("2026-11-29T10:00:00Z")

/** ADR 0022 F15 end to end (REST -> core -> Postgres, V27): fixed meals on the profile, the food day, the week and the coach card. */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, FixedMealsEndToEndTest.TestConfig::class)
class FixedMealsEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun testApiKeySupplier(): ApiKeySupplier = ApiKeySupplier { "test-api-key" }

        @Bean
        @Primary
        fun fixedClock(): Clock = Clock.fixed(NOW, ZoneOffset.UTC)

        @Bean
        @Primary
        fun switchableModels() = SwitchableModels()
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var models: SwitchableModels

    private val bread = """{"name":"Brood met kaas","amount":2,"unit":"serving","kcal":320,"proteinG":16,"carbsG":38,"fatG":10}"""
    private val milk = """{"name":"Melk","amount":200,"unit":"ml","kcal":92,"proteinG":6,"carbsG":9,"fatG":3}"""

    private fun profileBody(fixedMeals: String?, notes: String = "") =
        """{"enabled":true,"intakeDone":true,"goalText":"","weightGoalKg":null,"weightGoalDate":null,"sessionsPerWeek":null,"fixedSessions":[],
           "earliest":"06:30","latestEnd":"21:30","bufferMinutes":30,"mealSlots":["DINNER"],"dislikes":"","notes":"$notes","language":"nl"
           ${if (fixedMeals != null) ""","fixedMeals":$fixedMeals""" else ""}}"""

    private fun meal(slot: String = "BREAKFAST", days: String = """["MONDAY","TUESDAY"]""", name: String = "Boterham met kaas", id: String? = null, items: String = "[$bread,$milk]") =
        """{${if (id != null) """"id":"$id",""" else ""}"slot":"$slot","name":"$name","weekdays":$days,"items":$items}"""

    @BeforeEach
    fun clean() {
        listOf("coach_action", "coach_message", "food_entry", "activity", "week_plan", "coach_profile").forEach { postgres.owner.update("DELETE FROM $it") }
        postgres.owner.update("DELETE FROM app_user WHERE id <> ?", postgres.ownerId())
        models.model = FakeLanguageModel(ModelStatus.NOT_CONFIGURED) { _, _ -> error("no model") }
        assertThat(call("PUT", "/api/coach/profile", profileBody(null)).status).isEqualTo(200)
    }

    private fun call(method: String, path: String, body: String? = null): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
        if (method != "GET") {
            request.header("Origin", ALLOWED_ORIGIN).contentType(MediaType.APPLICATION_JSON)
            if (body != null) request.content(body)
        }
        return mvc.perform(request).andReturn().response
    }

    private fun put(fixedMeals: String?, notes: String = "") = call("PUT", "/api/coach/profile", profileBody(fixedMeals, notes))

    private fun mealIds(): List<String> = JsonPath.read(call("GET", "/api/coach/profile").contentAsString, "$.fixedMeals[*].id")

    // ------------------------------------------------------------------------------------------------ profile API (F15.2)

    @Test
    fun `a profile PUT without fixedMeals keeps the stored list, with an empty list clears it, and ids are assigned`() {
        val saved = put("[${meal()}]", "eerste")
        assertThat(saved.status).describedAs(saved.contentAsString).isEqualTo(200)
        val id = JsonPath.read<String>(saved.contentAsString, "$.fixedMeals[0].id")
        assertThat(id).isNotBlank()
        assertThat(JsonPath.parse(saved.contentAsString).read<List<String>>("$.fixedMeals[0].weekdays")).containsExactly("MONDAY", "TUESDAY")
        assertThat(JsonPath.read<Double>(saved.contentAsString, "$.fixedMeals[0].items[1].kcal")).isEqualTo(92.0)
        assertThat(JsonPath.read<Any?>(saved.contentAsString, "$.fixedMeals[0].madeFrom")).isNull()

        val older = put(null, "tweede") // an older client that does not know fixedMeals
        assertThat(older.status).isEqualTo(200)
        assertThat(JsonPath.read<String>(older.contentAsString, "$.notes")).isEqualTo("tweede")
        assertThat(mealIds()).containsExactly(id)

        assertThat(put("[${meal(id = id, name = "Hernoemd")}]").status).isEqualTo(200)
        assertThat(mealIds()).describedAs("a sent id is kept").containsExactly(id)

        assertThat(put("[]").status).isEqualTo(200)
        assertThat(mealIds()).isEmpty()
    }

    @Test
    fun `a fixed meal item with alcohol round-trips through the profile, an item without it reads null, and the item with too much alcohol is refused (ADR 0022 F27)`() {
        val pils = """{"name":"Pils","amount":500,"unit":"ml","kcal":215,"proteinG":2.5,"carbsG":18,"fatG":0,"alcoholG":19.7}"""
        val saved = put("[${meal(items = "[$bread,$pils]")}]")
        assertThat(saved.status).describedAs(saved.contentAsString).isEqualTo(200)

        val read = call("GET", "/api/coach/profile").contentAsString
        assertThat(JsonPath.read<Double>(read, "$.fixedMeals[0].items[1].alcoholG")).isEqualTo(19.7)
        assertThat(JsonPath.read<Any?>(read, "$.fixedMeals[0].items[0].alcoholG")).describedAs("absent is none").isNull()

        val tooMuch = """{"name":"Pils","amount":500,"unit":"ml","kcal":215,"proteinG":2.5,"carbsG":18,"fatG":0,"alcoholG":80}"""
        val refused = put("[${meal(items = "[$bread,$tooMuch]")}]")
        assertThat(refused.status).isEqualTo(400)
        assertThat(JsonPath.read<String>(refused.contentAsString, "$.field")).isEqualTo("fixedMeals")
    }

    @Test
    fun `fixed meal item micros round-trip cleaned through the profile, a bad micros is never INVALID_PROFILE, and logging the meal gives the entries those micros (ADR 0041 V15)`() {
        val cheese = """{"name":"Kaas","amount":40,"unit":"g","kcal":160,"proteinG":10,"carbsG":0,"fatG":13,"micros":{"calcium":300,"vitaminB12":0.8,"vitaminZ":1,"iron":99999,"zinc":"veel"}}"""
        val saved = put("[${meal(items = "[$cheese,$milk]")}]")
        assertThat(saved.status).describedAs(saved.contentAsString).isEqualTo(200)
        val id = JsonPath.read<String>(saved.contentAsString, "$.fixedMeals[0].id")

        val read = call("GET", "/api/coach/profile").contentAsString
        assertThat(JsonPath.read<Map<String, Number>>(read, "$.fixedMeals[0].items[0].micros").mapValues { it.value.toDouble() })
            .describedAs("unknown id, out of bound and non-number keys are dropped, the item stays").isEqualTo(mapOf("calcium" to 300.0, "vitaminB12" to 0.8))
        assertThat(JsonPath.read<Any?>(read, "$.fixedMeals[0].items[1].micros")).describedAs("an item without micros reads null").isNull()
        assertThat(postgres.owner.queryForObject("SELECT fixed_meals::text FROM coach_profile", String::class.java)).doesNotContain("vitaminZ", "iron")

        val garbage = put("[${meal(id = id, items = """[{"name":"Kaas","amount":40,"unit":"g","kcal":160,"micros":"veel"},{"name":"Melk","amount":200,"unit":"ml","kcal":92,"micros":[1,2]}]""")}]")
        assertThat(garbage.status).describedAs("micros that is not an object is dropped, not INVALID_PROFILE").isEqualTo(200)
        assertThat(JsonPath.read<Any?>(garbage.contentAsString, "$.fixedMeals[0].items[0].micros")).isNull()

        assertThat(put("[${meal(id = id, items = "[$cheese,$milk]")}]").status).isEqualTo(200)
        val posted = call("POST", "/api/food/entries", """{"date":"2026-11-30","slot":"BREAKFAST","source":"PLANNED","fixedMealId":"$id"}""")
        assertThat(posted.status).describedAs(posted.contentAsString).isEqualTo(201)
        val day = JsonPath.parse(call("GET", "/api/food?date=2026-11-30").contentAsString)
        assertThat(day.read<List<Map<String, Number>>>("$.entries[?(@.name=='Kaas')].micros").single().mapValues { it.value.toDouble() }).isEqualTo(mapOf("calcium" to 300.0, "vitaminB12" to 0.8))
        assertThat(day.read<List<Any?>>("$.entries[?(@.name=='Melk')].micros").single()).isNull()
        assertThat(day.read<Int>("$.micros.counted")).isEqualTo(2)
        assertThat(day.read<Int>("$.micros.withAny")).isEqualTo(1)
    }

    @Test
    fun `fixed meal item nova round-trips through the profile, an unreadable nova is dropped and never INVALID_PROFILE, and logging the meal gives the entries that nova (ADR 0042 row 17)`() {
        val cheese = """{"name":"Kaas","amount":40,"unit":"g","kcal":160,"proteinG":10,"carbsG":0,"fatG":13,"nova":{"group":3,"source":"USER"}}"""
        val cola = """{"name":"Cola","amount":330,"unit":"ml","kcal":139,"nova":{"group":4,"source":"ESTIMATE"}}"""
        val saved = put("[${meal(items = "[$cheese,$cola,$milk]")}]")
        assertThat(saved.status).describedAs(saved.contentAsString).isEqualTo(200)
        val id = JsonPath.read<String>(saved.contentAsString, "$.fixedMeals[0].id")

        val read = call("GET", "/api/coach/profile").contentAsString
        assertThat(JsonPath.read<Map<String, Any?>>(read, "$.fixedMeals[0].items[0].nova")).isEqualTo(mapOf("group" to 3, "source" to "USER"))
        assertThat(JsonPath.read<Map<String, Any?>>(read, "$.fixedMeals[0].items[1].nova")).isEqualTo(mapOf("group" to 4, "source" to "ESTIMATE"))
        assertThat(JsonPath.read<Any?>(read, "$.fixedMeals[0].items[2].nova")).describedAs("an item without nova reads null").isNull()

        for (bad in listOf("""{"group":7,"source":"USER"}""", """{"group":2.5,"source":"USER"}""", """{"group":"x","source":"USER"}""", """{"group":3}""", """{"group":3,"source":"GUESS"}""", "\"4\"", "[4]", "4")) {
            val garbage = put("[${meal(id = id, items = """[{"name":"Kaas","amount":40,"unit":"g","kcal":160,"nova":$bad}]""")}]")
            assertThat(garbage.status).describedAs("nova $bad is dropped, not INVALID_PROFILE").isEqualTo(200)
            assertThat(JsonPath.read<Any?>(garbage.contentAsString, "$.fixedMeals[0].items[0].nova")).describedAs("nova $bad").isNull()
        }
        assertThat(postgres.owner.queryForObject("SELECT fixed_meals::text FROM coach_profile", String::class.java)).doesNotContain("\"nova\"")

        assertThat(put("[${meal(id = id, items = "[$cheese,$cola,$milk]")}]").status).isEqualTo(200)
        val posted = call("POST", "/api/food/entries", """{"date":"2026-11-30","slot":"BREAKFAST","source":"PLANNED","fixedMealId":"$id"}""")
        assertThat(posted.status).describedAs(posted.contentAsString).isEqualTo(201)
        val day = JsonPath.parse(call("GET", "/api/food?date=2026-11-30").contentAsString)
        assertThat(day.read<List<Map<String, Any?>>>("$.entries[?(@.name=='Kaas')].nova").single()).isEqualTo(mapOf("group" to 3, "source" to "USER"))
        assertThat(day.read<List<Map<String, Any?>>>("$.entries[?(@.name=='Cola')].nova").single()).isEqualTo(mapOf("group" to 4, "source" to "ESTIMATE"))
        assertThat(day.read<List<Any?>>("$.entries[?(@.name=='Melk')].nova").single()).isNull()
    }

    @Test
    fun `a stored fixed meal item whose nova cannot be read reads as unknown and the item stays`() {
        val saved = put("[${meal(items = "[$milk]")}]")
        assertThat(saved.status).isEqualTo(200)
        postgres.owner.update(
            "UPDATE coach_profile SET fixed_meals = jsonb_set(fixed_meals, '{0,items,0,nova}', '{\"group\": 9, \"source\": \"OFF\"}'::jsonb)",
        )

        val read = call("GET", "/api/coach/profile").contentAsString

        assertThat(JsonPath.read<Any?>(read, "$.fixedMeals[0].items[0].nova")).isNull()
        assertThat(JsonPath.read<String>(read, "$.fixedMeals[0].items[0].name")).isEqualTo("Melk")
    }

    @Test
    fun `an invalid fixedMeals list is 400 INVALID_PROFILE with field fixedMeals and nothing changes`() {
        put("[${meal()}]")
        val before = mealIds()
        val eleven = (0 until 11).joinToString(",", "[", "]") { meal(slot = listOf("BREAKFAST", "LUNCH", "DINNER", "SNACK")[it % 4], days = """["${java.time.DayOfWeek.of(it % 7 + 1)}"]""", id = "i$it") }
        val bad = listOf(
            "[${meal(items = "[]")}]", eleven, "[${meal(days = "[]")}]", "[${meal()},${meal(id = "other")}]", // two for one slot and weekday
            "[${meal(slot = "BRUNCH")}]", "[${meal(days = """["FUNDAY"]""")}]", "[${meal(name = "")}]", """[{"slot":"LUNCH"}]""",
            "[${meal(items = """[{"name":"Te veel","amount":1,"unit":"serving","kcal":9000}]""")}]",
        )

        for (list in bad) {
            val r = put(list, "x")
            assertThat(r.status).describedAs(list).isEqualTo(400)
            assertThat(JsonPath.read<String>(r.contentAsString, "$.code")).isEqualTo("INVALID_PROFILE")
            assertThat(JsonPath.read<String>(r.contentAsString, "$.field")).describedAs(list).isEqualTo("fixedMeals")
        }
        assertThat(mealIds()).isEqualTo(before)
    }

    @Test
    fun `a fixed meal name is trimmed and cleaned, and a meal does not apply to days before it was made`() {
        val saved = put("[${meal(name = "  Brood\\u0007kaas  ")}]")

        assertThat(JsonPath.read<String>(saved.contentAsString, "$.fixedMeals[0].name")).isEqualTo("Brood kaas")
        assertThat(JsonPath.read<String>(saved.contentAsString, "$.fixedMeals[0].since")).isEqualTo("2026-11-29")
        assertThat(JsonPath.read<List<Any>>(call("GET", "/api/food?date=2026-11-23").contentAsString, "$.plannedMeals")).describedAs("a Monday before since").isEmpty()
        assertThat(JsonPath.read<List<Any>>(call("GET", "/api/food?date=2026-11-30").contentAsString, "$.plannedMeals")).hasSize(1)
    }

    @Test
    fun `ten fixed meals are accepted`() {
        val ten = (0 until 10).joinToString(",", "[", "]") { meal(slot = listOf("BREAKFAST", "LUNCH", "DINNER", "SNACK")[it % 4], days = """["${java.time.DayOfWeek.of(it % 7 + 1)}"]""") }

        assertThat(put(ten).status).isEqualTo(200)
        assertThat(mealIds()).hasSize(10)
    }

    @Test
    fun `a new fixed meal saved while today's slot holds entries gets madeFrom today, and the sent value is ignored`() {
        assertThat(call("POST", "/api/food/entries", """{"date":"2026-11-29","slot":"BREAKFAST","source":"QUICK","name":"Brood","amount":1,"unit":"serving","kcal":200}""").status).isEqualTo(201)

        val saved = put("[${meal(days = """["SUNDAY"]""").replace("\"slot\"", "\"madeFrom\":\"2020-01-01\",\"slot\"")}]")

        assertThat(JsonPath.read<String>(saved.contentAsString, "$.fixedMeals[0].madeFrom")).isEqualTo("2026-11-29")
        assertThat(JsonPath.read<String>(saved.contentAsString, "$.fixedMeals[0].since")).isEqualTo("2026-11-29")
        val day = call("GET", "/api/food?date=2026-11-29").contentAsString
        assertThat(JsonPath.read<Boolean>(day, "$.plannedMeals[0].logged")).describedAs("no double logging of the breakfast just logged").isTrue()
        assertThat(JsonPath.read<String>(put("[${meal(days = """["SUNDAY"]""", id = mealIds().single())}]").contentAsString, "$.fixedMeals[0].madeFrom")).describedAs("an existing meal keeps it").isEqualTo("2026-11-29")
    }

    // ------------------------------------------------------------------------------------------------ food day and entries (F15.4, F15.6)

    @Test
    fun `the food day of a Monday lists the fixed meal, POST with its id logs one summed entry, and the day says logged`() {
        val id = JsonPath.read<String>(put("[${meal()}]").contentAsString, "$.fixedMeals[0].id")

        val before = JsonPath.parse(call("GET", "/api/food?date=2026-11-30").contentAsString)
        assertThat(before.read<Any?>("$.plannedMeals[0].plannedMealId")).isNull()
        assertThat(before.read<String>("$.plannedMeals[0].fixedMealId")).isEqualTo(id)
        assertThat(before.read<String>("$.plannedMeals[0].slot")).isEqualTo("BREAKFAST")
        assertThat(before.read<String>("$.plannedMeals[0].recipeName")).isEqualTo("Boterham met kaas")
        assertThat(before.read<Double>("$.plannedMeals[0].kcalPerServing")).isEqualTo(412.0)
        assertThat(before.read<Double>("$.plannedMeals[0].proteinPerServingG")).isEqualTo(22.0)
        assertThat(before.read<Boolean>("$.plannedMeals[0].logged")).isFalse()
        assertThat(JsonPath.read<List<Any>>(call("GET", "/api/food?date=2026-12-02").contentAsString, "$.plannedMeals")).describedAs("a Wednesday").isEmpty()

        val posted = call("POST", "/api/food/entries", """{"date":"2026-11-30","slot":"BREAKFAST","source":"PLANNED","fixedMealId":"$id","kcal":1,"name":"hack"}""")
        assertThat(posted.status).describedAs(posted.contentAsString).isEqualTo(201)
        // ADR 0022 F21.1: the response is the FIRST created entry (the first item), the meal made one entry per item.
        val entry = JsonPath.parse(posted.contentAsString)
        assertThat(entry.read<String>("$.name")).isEqualTo("Brood met kaas")
        assertThat(entry.read<Double>("$.kcal")).isEqualTo(320.0)
        assertThat(entry.read<Double>("$.amount")).isEqualTo(2.0)
        assertThat(entry.read<String>("$.unit")).isEqualTo("serving")
        assertThat(entry.read<String>("$.fixedMealId")).isEqualTo(id)
        assertThat(entry.read<String>("$.source")).isEqualTo("PLANNED")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM food_entry WHERE fixed_meal_id = ?", Int::class.java, id)).isEqualTo(2)

        val after = JsonPath.parse(call("GET", "/api/food?date=2026-11-30").contentAsString)
        assertThat(after.read<Boolean>("$.plannedMeals[0].logged")).isTrue()
        assertThat(after.read<Double>("$.totals.kcal")).isEqualTo(412.0)
        assertThat(after.read<List<String>>("$.entries[*].name")).containsExactly("Brood met kaas", "Melk")
        assertThat(after.read<List<Double>>("$.entries[*].proteinG")).containsExactly(16.0, 6.0)

        val milkId = after.read<Int>("$.entries[1].id")
        val edited = call("PATCH", "/api/food/entries/$milkId", """{"amount":100}""")
        assertThat(edited.status).describedAs(edited.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<Double>(edited.contentAsString, "$.kcal")).isEqualTo(46.0)
        assertThat(JsonPath.read<String>(edited.contentAsString, "$.unit")).isEqualTo("ml")
        assertThat(JsonPath.read<String>(edited.contentAsString, "$.fixedMealId")).isEqualTo(id)
    }

    @Test
    fun `a four item meal logs four lines with their own nutrition, an item without macros keeps null macros, and the copy copies all four with the fixed meal id`() {
        val items = """[
            {"name":"Magere kwark","amount":300,"unit":"g","kcal":180,"proteinG":30,"carbsG":12,"fatG":1},
            {"name":"Banaan","amount":1,"unit":"serving","kcal":105,"proteinG":1,"carbsG":27,"fatG":0.4},
            {"name":"Granola","amount":30,"unit":"g","kcal":135,"proteinG":3,"carbsG":20,"fatG":4},
            {"name":"Koffie","amount":200,"unit":"ml","kcal":2}]"""
        val id = JsonPath.read<String>(put("[${meal(items = items)}]").contentAsString, "$.fixedMeals[0].id")

        val posted = call("POST", "/api/food/entries", """{"date":"2026-11-28","slot":"BREAKFAST","source":"PLANNED","fixedMealId":"$id"}""")

        assertThat(posted.status).describedAs(posted.contentAsString).isEqualTo(201)
        assertThat(JsonPath.read<String>(posted.contentAsString, "$.name")).isEqualTo("Magere kwark")
        val day = JsonPath.parse(call("GET", "/api/food?date=2026-11-28").contentAsString)
        assertThat(day.read<List<String>>("$.entries[*].name")).containsExactly("Magere kwark", "Banaan", "Granola", "Koffie")
        assertThat(day.read<List<String>>("$.entries[*].fixedMealId").distinct()).containsExactly(id)
        assertThat(day.read<List<Double>>("$.entries[*].kcal")).containsExactly(180.0, 105.0, 135.0, 2.0)
        assertThat(day.read<Double>("$.entries[0].amount")).isEqualTo(300.0)
        assertThat(day.read<String>("$.entries[0].unit")).isEqualTo("g")
        assertThat(day.read<Any?>("$.entries[3].proteinG")).describedAs("an item without macros stays unknown").isNull()
        assertThat(day.read<Double>("$.totals.kcal")).isEqualTo(422.0)

        val copied = call("POST", "/api/food/days/2026-11-29/copy", """{"from":"2026-11-28","slot":"BREAKFAST"}""")

        assertThat(copied.status).describedAs(copied.contentAsString).isEqualTo(201)
        assertThat(JsonPath.read<List<String>>(copied.contentAsString, "$.entries[*].name")).containsExactly("Magere kwark", "Banaan", "Granola", "Koffie")
        assertThat(JsonPath.read<List<String>>(copied.contentAsString, "$.entries[*].fixedMealId").distinct()).containsExactly(id)
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM food_entry WHERE fixed_meal_id = ?", Int::class.java, id)).isEqualTo(8)
    }


    @Test
    fun `an unknown fixed meal id, also another user's, is 400 INVALID_SOURCE and logs nothing`() {
        postgres.owner.update("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('other-fixed', 'x', 'USER', now())")
        val other = postgres.owner.queryForObject("SELECT id FROM app_user WHERE username = 'other-fixed'", Long::class.java)
        postgres.owner.update(
            "INSERT INTO coach_profile (user_id, fixed_meals, updated_at) VALUES (?, CAST(? AS jsonb), now())", other,
            """[{"id":"theirs","slot":"BREAKFAST","name":"Hun ontbijt","weekdays":["MONDAY"],"items":[{"name":"Havermout","amount":50,"unit":"g","kcal":190,"proteinG":null,"carbsG":null,"fatG":null}]}]""",
        )

        for (id in listOf("theirs", "nope")) {
            val r = call("POST", "/api/food/entries", """{"date":"2026-11-30","slot":"BREAKFAST","source":"PLANNED","fixedMealId":"$id"}""")
            assertThat(r.status).describedAs(id).isEqualTo(400)
            assertThat(JsonPath.read<String>(r.contentAsString, "$.code")).isEqualTo("INVALID_SOURCE")
        }
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM food_entry", Int::class.java)).isZero()
        assertThat(JsonPath.read<List<Any>>(call("GET", "/api/food?date=2026-11-30").contentAsString, "$.plannedMeals")).describedAs("their meal is not mine").isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ week (F15.5)

    @Test
    fun `the week lists the fixed meal on its weekdays with fixed true, null ids and the summed kcal`() {
        val id = JsonPath.read<String>(put("[${meal()}]").contentAsString, "$.fixedMeals[0].id")

        val json = JsonPath.parse(call("GET", "/api/week?week=2026-W49").contentAsString)

        assertThat(json.read<String>("$.days[0].meals[0].fixedMealId")).isEqualTo(id)
        assertThat(json.read<Boolean>("$.days[0].meals[0].fixed")).isTrue()
        assertThat(json.read<Any?>("$.days[0].meals[0].id")).isNull()
        assertThat(json.read<Any?>("$.days[0].meals[0].recipeId")).isNull()
        assertThat(json.read<String>("$.days[0].meals[0].slot")).isEqualTo("BREAKFAST")
        assertThat(json.read<String>("$.days[0].meals[0].recipeName")).isEqualTo("Boterham met kaas")
        assertThat(json.read<Double>("$.days[0].meals[0].kcal")).isEqualTo(412.0)
        assertThat(json.read<List<Any>>("$.days[1].meals")).hasSize(1)
        assertThat(json.read<List<Any>>("$.days[2].meals")).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ the coach card (A9)

    @Test
    fun `set_fixed_meal makes a card, the tap adds the meal to the profile once and a dismissed card changes nothing`() {
        val setMeal = ToolCall("a", "set_fixed_meal", """{"slot":"breakfast","name":"Boterham met kaas","weekdays":["MONDAY","SUNDAY"],"items":[$bread]}""")
        models.model = FakeLanguageModel { _, n -> if (n == 1) ModelReply(null, listOf(setMeal), ModelStop.TOOL_CALLS) else ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END) }

        val turn = call("POST", "/api/coach/messages", """{"text":"ik eet elke maandag en zondag een boterham"}""")

        val json = JsonPath.parse(turn.contentAsString)
        assertThat(json.read<String>("$.reply.actions[0].kind")).isEqualTo("FIXED_MEAL")
        assertThat(json.read<String>("$.reply.actions[0].title")).isEqualTo("Vaste maaltijd instellen · ontbijt, ma, zo")
        assertThat(json.read<List<String>>("$.reply.actions[0].lines")).containsExactly("Brood met kaas · 2 porties · 320 kcal", "Samen 320 kcal, 16 g eiwit")
        assertThat(json.read<List<String>>("$.reply.actions[0].refresh")).containsExactly("profile", "food", "week")
        assertThat(mealIds()).describedAs("nothing before the tap").isEmpty()

        val cardId = json.read<Int>("$.reply.actions[0].id")
        val accepted = call("POST", "/api/coach/actions/$cardId/accept")
        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)
        assertThat(JsonPath.read<String>(accepted.contentAsString, "$.action.doneText")).isEqualTo("Ontbijt staat nu als vaste maaltijd in je plan.")
        assertThat(mealIds()).hasSize(1)
        assertThat(call("POST", "/api/coach/actions/$cardId/accept").status).isEqualTo(409)
        assertThat(mealIds()).hasSize(1)
    }

    @Test
    fun `a fixed meal made again with micros also fills them in on what is logged of it today, with the same kcal and amounts (ADR 0041 V18)`() {
        val id = JsonPath.read<String>(put("[${meal()}]").contentAsString, "$.fixedMeals[0].id")
        assertThat(call("POST", "/api/food/entries", """{"date":"2026-11-29","slot":"BREAKFAST","source":"PLANNED","fixedMealId":"$id"}""").status).isEqualTo(201)
        val numbers = "$.entries[*]['id','name','amount','unit','kcal','proteinG','carbsG','fatG']"
        val before = JsonPath.read<List<Any>>(call("GET", "/api/food?date=2026-11-29").contentAsString, numbers)
        assertThat(before).hasSize(2)
        val withMicros = bread.dropLast(1) + ""","micros":[{"id":"fibre","amount":4.2},{"id":"calcium","amount":310}]}"""
        val setMeal = ToolCall("a", "set_fixed_meal", """{"slot":"breakfast","name":"Boterham met kaas","weekdays":["MONDAY","TUESDAY"],"items":[$withMicros,$milk]}""")
        models.model = FakeLanguageModel { _, n -> if (n == 1) ModelReply(null, listOf(setMeal), ModelStop.TOOL_CALLS) else ModelReply("Ik heb het klaargezet.", emptyList(), ModelStop.END) }

        val card = JsonPath.parse(call("POST", "/api/coach/messages", """{"text":"zet de vitamines ook bij het ontbijt van vandaag"}""").contentAsString)
        assertThat(card.read<List<String>>("$.reply.actions[0].lines").last()).startsWith("Vult ook de vitamines en mineralen in bij wat je vandaag al")
        assertThat(JsonPath.read<Int>(call("GET", "/api/food?date=2026-11-29").contentAsString, "$.micros.withAny")).describedAs("nothing before the tap").isZero()

        val accepted = call("POST", "/api/coach/actions/${card.read<Int>("$.reply.actions[0].id")}/accept")
        assertThat(accepted.status).describedAs(accepted.contentAsString).isEqualTo(200)

        val day = call("GET", "/api/food?date=2026-11-29").contentAsString
        assertThat(JsonPath.read<List<Any>>(day, numbers)).isEqualTo(before)
        assertThat(JsonPath.read<List<Map<String, Number>>>(day, "$.entries[?(@.name=='Brood met kaas')].micros").single().mapValues { it.value.toDouble() })
            .isEqualTo(mapOf("fibre" to 4.2, "calcium" to 310.0))
        assertThat(JsonPath.read<List<Any?>>(day, "$.entries[?(@.name=='Melk')].micros").single()).isNull()
    }

    @Test
    fun `a claim without a card is asked once more and the second answer is the reply`() {
        val model = FakeLanguageModel { _, n -> ModelReply(if (n == 1) "Ik heb je notitie in je profiel bijgewerkt." else "Wil je dat ik het klaarzet?", emptyList(), ModelStop.END) }
        models.model = model

        val turn = call("POST", "/api/coach/messages", """{"text":"ik hou niet van spruitjes"}""")

        assertThat(model.requests).hasSize(2)
        assertThat(JsonPath.read<String>(turn.contentAsString, "$.reply.text")).isEqualTo("Wil je dat ik het klaarzet?")
        assertThat(JsonPath.read<List<Any>>(turn.contentAsString, "$.reply.actions")).isEmpty()
    }
}

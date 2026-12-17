package dev.opencoach.app.food

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import org.assertj.core.api.Assertions.assertThat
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
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

private const val TODAY = "2026-11-30"
private const val LATER = "2026-12-05"

/**
 * ADR 0022 F36 end to end with auth off (every request is the owner): save the entries of a day as a named meal, list it, log it on another
 * day in two portions, change it, delete it, and see that no logged entry moved; every route with every error in its order, the name
 * (case-insensitive, replace, a race), the limit, another user's entry, and the demo filter.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.sync.zone=UTC",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class, SavedMealsEndToEndTest.TestBeans::class)
class SavedMealsEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun fixedClock() = MutableClock(Instant.parse("2026-11-30T10:00:00Z"))
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var clock: MutableClock

    @BeforeEach
    fun clean() {
        listOf("food_saved_meal", "food_entry", "food_own_product", "food_portion_memory").forEach { db.owner.update("DELETE FROM $it") }
        db.owner.update("DELETE FROM app_user WHERE username = 'saved-meals-other'")
    }

    private fun MvcResult.body(): String = response.contentAsString
    private fun MvcResult.status(): Int = response.status
    private fun <T> MvcResult.json(path: String): T = JsonPath.read(body(), path)
    private fun MvcResult.num(path: String): Double = json<Number>(path).toDouble()
    private fun MvcResult.code(): String = json("$.code")

    private fun getJson(path: String): MvcResult = mvc.get(path).andReturn()
    private fun post(path: String, body: String): MvcResult = mvc.post(path) { contentType = MediaType.APPLICATION_JSON; header("Origin", ALLOWED_ORIGIN); content = body }.andReturn()
    private fun put(path: String, body: String): MvcResult = mvc.put(path) { contentType = MediaType.APPLICATION_JSON; header("Origin", ALLOWED_ORIGIN); content = body }.andReturn()
    private fun delete(path: String): MvcResult = mvc.delete(path) { header("Origin", ALLOWED_ORIGIN) }.andReturn()

    private fun count(table: String) = checkNotNull(db.owner.queryForObject("SELECT count(*) FROM $table", Long::class.java))

    private fun entry(json: String): Long {
        val r = post("/api/food/entries", json)
        assertThat(r.status()).describedAs(r.body()).isEqualTo(201)
        return r.json<Number>("$.id").toLong()
    }

    private fun quick(name: String, kcal: Int = 100, date: String = TODAY) =
        entry("""{"date":"$date","slot":"BREAKFAST","source":"QUICK","name":"$name","kcal":$kcal}""")

    private fun plakjes(name: String = "Boterham") = entry(
        """{"date":"$TODAY","slot":"BREAKFAST","source":"ESTIMATE","name":"$name","amount":40,"unit":"g","kcal":100,"proteinG":4,"carbsG":18,"fatG":1,""" +
            """"portion":{"name":"plakje","grams":20,"ml":null},"count":2,"micros":{"fibre":2.5}}""",
    )

    private fun saveMeal(name: String, vararg ids: Long, replace: Boolean = false): MvcResult =
        post("/api/food/meals", """{"name":"$name","entryIds":[${ids.joinToString(",")}],"replace":$replace}""")

    private fun logMeal(mealId: Long, portions: String = "1", slot: String = "LUNCH", date: String = LATER): MvcResult =
        post("/api/food/days/$date/meals", """{"mealId":$mealId,"slot":"$slot","portions":$portions}""")

    private fun mealRows() = db.owner.queryForList("SELECT name FROM food_saved_meal ORDER BY id", String::class.java)

    @Test
    fun `save, list, log in two portions, change, delete, and no logged entry moved`() {
        val bread = plakjes()
        val coffee = quick("Koffie", kcal = 12)

        // 1. save: the items are the entries in the order given
        val saved = saveMeal("Ontbijt", bread, coffee)
        assertThat(saved.status()).describedAs(saved.body()).isEqualTo(201)
        val mealId = saved.json<Number>("$.id").toLong()
        assertThat(saved.json<Map<String, Any?>>("$").keys).containsExactly("id", "name", "kcal", "proteinG", "carbsG", "fatG", "items")
        assertThat(saved.json<String>("$.name")).isEqualTo("Ontbijt")
        assertThat(saved.num("$.kcal")).isEqualTo(112.0)
        assertThat(saved.json<Any?>("$.proteinG")).describedAs("the coffee does not know it").isNull()
        assertThat(saved.json<List<String>>("$.items[*].name")).containsExactly("Boterham", "Koffie")
        assertThat(saved.json<Map<String, Any?>>("$.items[0]").keys)
            .containsExactly("id", "source", "name", "brand", "amount", "unit", "portion", "count", "kcal", "proteinG", "carbsG", "fatG", "alcoholG")
        assertThat(saved.json<String>("$.items[0].portion.name")).isEqualTo("plakje")
        assertThat(saved.num("$.items[0].portion.grams")).isEqualTo(20.0)
        assertThat(saved.num("$.items[0].count")).isEqualTo(2.0)
        assertThat(saved.num("$.items[0].amount")).isEqualTo(40.0)
        assertThat(saved.json<Any?>("$.items[1].portion")).isNull()
        assertThat(saved.json<Any?>("$.items[1].count")).isNull()
        assertThat(saved.body()).describedAs("micros and NOVA are kept, not shown").doesNotContain("micros", "nova", "fibre")

        // 2. list
        val listed = getJson("/api/food/meals")
        assertThat(listed.status()).isEqualTo(200)
        assertThat(listed.json<List<String>>("$.meals[*].name")).containsExactly("Ontbijt")
        assertThat(listed.json<Map<String, Any?>>("$").keys).containsExactly("meals")

        // 3. log it on another day in 2 portions: entries in item order, the numbers doubled, one portion of the nutrition kept, micros and NOVA on the entries
        clock.now = Instant.parse("2026-11-30T12:00:00Z")
        db.owner.update("DELETE FROM food_portion_memory") // logging the first entries taught one; only what logging the meal teaches is asserted below
        val logged = logMeal(mealId, "2", "LUNCH")
        assertThat(logged.status()).describedAs(logged.body()).isEqualTo(201)
        assertThat(logged.json<List<String>>("$.entries[*].name")).containsExactly("Boterham", "Koffie")
        assertThat(logged.json<List<String>>("$.entries[*].slot")).containsOnly("LUNCH")
        assertThat(logged.json<List<String>>("$.entries[*].date")).containsOnly(LATER)
        assertThat(logged.num("$.entries[0].amount")).isEqualTo(80.0)
        assertThat(logged.num("$.entries[0].count")).isEqualTo(4.0)
        assertThat(logged.num("$.entries[0].kcal")).isEqualTo(200.0)
        assertThat(logged.num("$.entries[0].portion.grams")).describedAs("one plakje still weighs 20 g").isEqualTo(20.0)
        assertThat(logged.num("$.entries[0].micros.fibre")).isEqualTo(5.0)
        assertThat(logged.num("$.entries[1].kcal")).isEqualTo(24.0)
        assertThat(logged.num("$.entries[1].amount")).describedAs("a quick item stays one serving").isEqualTo(1.0)
        assertThat(db.owner.queryForObject("SELECT last_used_at FROM food_saved_meal", java.sql.Timestamp::class.java)?.toInstant()).isEqualTo(clock.instant())
        assertThat(db.owner.queryForList("SELECT food_key FROM food_portion_memory", String::class.java)).describedAs("logging teaches no portion").isEmpty()
        val day = getJson("/api/food?date=$LATER")
        assertThat(day.json<List<String>>("$.entries[*].name")).containsExactly("Boterham", "Koffie")

        // 4. change: name, a size, one item out
        val itemIds = saved.json<List<Number>>("$.items[*].id").map { it.toLong() }
        val changed = put("/api/food/meals/$mealId", """{"name":"Ontbijt 2","items":[{"id":${itemIds[0]},"count":3}]}""")
        assertThat(changed.status()).describedAs(changed.body()).isEqualTo(200)
        assertThat(changed.json<String>("$.name")).isEqualTo("Ontbijt 2")
        assertThat(changed.json<List<Number>>("$.items[*].id").map { it.toLong() }).containsExactly(itemIds[0])
        assertThat(changed.num("$.items[0].count")).isEqualTo(3.0)
        assertThat(changed.num("$.items[0].amount")).isEqualTo(60.0)
        assertThat(changed.num("$.kcal")).isEqualTo(150.0)
        assertThat(count("food_saved_meal_item")).isEqualTo(1L)

        // 5. delete: the meal and its items go, the logged entries stay as they were
        val before = db.owner.queryForList("SELECT id, name, kcal, amount FROM food_entry ORDER BY id").toString()
        assertThat(delete("/api/food/meals/$mealId").status()).isEqualTo(204)
        assertThat(count("food_saved_meal")).isZero()
        assertThat(count("food_saved_meal_item")).isZero()
        assertThat(db.owner.queryForList("SELECT id, name, kcal, amount FROM food_entry ORDER BY id").toString()).isEqualTo(before)
        assertThat(count("food_entry")).isEqualTo(4L)
        assertThat(getJson("/api/food/meals").json<List<Any>>("$.meals")).isEmpty()
    }

    @Test
    fun `the meals are listed last used first and saving counts as using`() {
        val a = quick("A")
        val first = saveMeal("Eerste", a).json<Number>("$.id").toLong()
        clock.now = Instant.parse("2026-11-30T11:00:00Z")
        val second = saveMeal("Tweede", a).json<Number>("$.id").toLong()
        assertThat(getJson("/api/food/meals").json<List<Number>>("$.meals[*].id").map { it.toLong() }).containsExactly(second, first)

        clock.now = Instant.parse("2026-11-30T12:00:00Z")
        assertThat(logMeal(first).status()).isEqualTo(201)

        assertThat(getJson("/api/food/meals").json<List<Number>>("$.meals[*].id").map { it.toLong() }).containsExactly(first, second)
    }

    @Test
    fun `POST meals checks in order - name, ids, stale, name taken, limit`() {
        val a = quick("A")
        assertThat(saveMeal("Genomen", a).status()).isEqualTo(201)

        val noName = post("/api/food/meals", """{"name":"  ","entryIds":[]}""")
        assertThat(noName.status()).isEqualTo(400)
        assertThat(noName.code()).isEqualTo("INVALID_NUTRITION")
        assertThat(noName.json<String>("$.field")).isEqualTo("name")
        assertThat(post("/api/food/meals", """{"entryIds":[$a]}""").json<String>("$.field")).isEqualTo("name")
        assertThat(post("/api/food/meals", """{"name":"${"x".repeat(121)}","entryIds":[$a]}""").json<String>("$.field")).isEqualTo("name")

        listOf(
            """{"name":"Nieuw","entryIds":[]}""", """{"name":"Nieuw"}""", """{"name":"Nieuw","entryIds":[$a,$a]}""", """{"name":"Nieuw","entryIds":[${(1..31).joinToString(",")}]}""",
            """{"name":"Nieuw","entryIds":[null]}""",
        ).forEach {
            val r = post("/api/food/meals", it)
            assertThat(r.status()).describedAs(it).isEqualTo(400)
            assertThat(r.code()).describedAs(it).isEqualTo("INVALID_PARAMETER")
        }

        val stale = post("/api/food/meals", """{"name":"Genomen","entryIds":[$a,424242]}""")
        assertThat(stale.status()).describedAs("stale beats a name that is taken").isEqualTo(409)
        assertThat(stale.code()).isEqualTo("MEAL_STALE")

        val taken = saveMeal("GENOMEN", a)
        assertThat(taken.status()).isEqualTo(409)
        assertThat(taken.code()).isEqualTo("SAVED_MEAL_NAME_TAKEN")
        assertThat(mealRows()).containsExactly("Genomen")
    }

    @Test
    fun `replace keeps the id, takes the new spelling and the new items, and creates when the name is free`() {
        val a = quick("A")
        val b = quick("B")
        val id = saveMeal("Havermout", a).json<Number>("$.id").toLong()

        val replaced = saveMeal("HAVERMOUT", b, a, replace = true)

        assertThat(replaced.status()).describedAs(replaced.body()).isEqualTo(201)
        assertThat(replaced.json<Number>("$.id").toLong()).isEqualTo(id)
        assertThat(replaced.json<String>("$.name")).isEqualTo("HAVERMOUT")
        assertThat(replaced.json<List<String>>("$.items[*].name")).containsExactly("B", "A")
        assertThat(mealRows()).containsExactly("HAVERMOUT")
        assertThat(count("food_saved_meal_item")).isEqualTo(2L)

        val created = saveMeal("Anders", a, replace = true)
        assertThat(created.status()).isEqualTo(201)
        assertThat(created.json<Number>("$.id").toLong()).isNotEqualTo(id)
    }

    @Test
    fun `the hundred-and-first meal is SAVED_MEAL_LIMIT, a replace at the limit is not`() {
        val a = quick("A")
        val owner = db.ownerId()
        db.owner.update(
            "INSERT INTO food_saved_meal (user_id, name, created_at, updated_at, last_used_at) SELECT ?, 'meal ' || g, now(), now(), now() FROM generate_series(1, 100) g", owner,
        )

        val limit = saveMeal("Een te veel", a)
        assertThat(limit.status()).isEqualTo(409)
        assertThat(limit.code()).isEqualTo("SAVED_MEAL_LIMIT")
        assertThat(saveMeal("MEAL 7", a, replace = true).status()).describedAs("a replace needs no room").isEqualTo(201)
        assertThat(count("food_saved_meal")).isEqualTo(100L)
    }

    @Test
    fun `at 99 meals two saves with different names leave exactly 100 - one 201 and one SAVED_MEAL_LIMIT`() {
        val a = quick("A")
        db.owner.update(
            "INSERT INTO food_saved_meal (user_id, name, created_at, updated_at, last_used_at) SELECT ?, 'meal ' || g, now(), now(), now() FROM generate_series(1, 99) g", db.ownerId(),
        )
        val pool = Executors.newFixedThreadPool(2)
        try {
            val ready = CountDownLatch(2)
            val go = CountDownLatch(1)
            val results = listOf("Eerste", "Tweede").map { name ->
                pool.submit<Pair<Int, String?>> {
                    ready.countDown()
                    go.await()
                    saveMeal(name, a).let { it.status() to if (it.status() == 409) it.code() else null }
                }
            }
            ready.await()
            go.countDown()
            assertThat(results.map { it.get() }).containsExactlyInAnyOrder(201 to null, 409 to "SAVED_MEAL_LIMIT")
        } finally {
            pool.shutdownNow()
        }
        assertThat(count("food_saved_meal")).isEqualTo(100L)
    }

    @Test
    fun `a log waits for the row lock of its meal, and a delete next to it gives all entries or 404, never some`() {
        val meal = saveMeal("Lunch", plakjes(), quick("Koffie"))
        val id = meal.json<Number>("$.id").toLong()
        val logged = { checkNotNull(db.owner.queryForObject("SELECT count(*) FROM food_entry WHERE calendar_date = '$LATER'", Long::class.java)) }
        val pool = Executors.newFixedThreadPool(2)
        // Its own connection: the owner template shares one connection that must stay in autocommit for every other test.
        val holder = java.sql.DriverManager.getConnection(db.url, db.user, db.secret)
        try {
            holder.autoCommit = false
            holder.createStatement().use { it.execute("SELECT 1 FROM food_saved_meal WHERE id = $id FOR UPDATE") }
            val log = pool.submit<MvcResult> { logMeal(id) }
            Thread.sleep(700)
            assertThat(log.isDone).describedAs("the log waits for the lock held here").isFalse()
            // It waits at the READ of its meal (FOR UPDATE), not later at the update of last_used_at: that is what keeps a PUT or a delete from changing the meal under it.
            val waiting = db.owner.queryForList(
                "SELECT query FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query LIKE '%food_saved_meal%'", String::class.java,
            )
            assertThat(waiting).singleElement().asString().contains("FOR UPDATE")
            val delete = pool.submit<MvcResult> { delete("/api/food/meals/$id") }
            Thread.sleep(300)
            holder.commit()

            val answer = log.get(20, java.util.concurrent.TimeUnit.SECONDS)
            assertThat(delete.get(20, java.util.concurrent.TimeUnit.SECONDS).status()).isEqualTo(204)
            when (answer.status()) {
                201 -> assertThat(logged()).describedAs("all entries").isEqualTo(2L)
                404 -> assertThat(logged()).describedAs("none").isEqualTo(0L)
                else -> throw AssertionError("a log next to a delete answered ${answer.status()}: ${answer.body()}")
            }
        } finally {
            holder.rollback()
            holder.close()
            pool.shutdownNow()
        }
        assertThat(count("food_saved_meal")).isEqualTo(0L)
    }

    @Test
    fun `a size and back through PUT answers the numbers it started with and the answer is rounded as entries are`() {
        val e = entry("""{"date":"$TODAY","slot":"BREAKFAST","source":"ESTIMATE","name":"Kruid","amount":15,"unit":"g","kcal":6.3,"proteinG":0.3,"carbsG":1.1,"fatG":0.1}""")
        val meal = saveMeal("Kruidig", e)
        val id = meal.json<Number>("$.id").toLong()
        val item = meal.json<Number>("$.items[0].id").toLong()

        val small = put("/api/food/meals/$id", """{"name":"Kruidig","items":[{"id":$item,"amount":1}]}""")
        assertThat(small.status()).describedAs(small.body()).isEqualTo(200)
        assertThat(small.num("$.items[0].kcal")).describedAs("0.42 as an entry shows it").isEqualTo(0.4)
        assertThat(small.num("$.items[0].proteinG")).describedAs("0.02 is shown 0.0 but is not a lost macro").isEqualTo(0.0)
        val back = put("/api/food/meals/$id", """{"name":"Kruidig","items":[{"id":$item,"amount":15}]}""")

        assertThat(back.num("$.items[0].kcal")).isEqualTo(6.3)
        assertThat(back.num("$.items[0].proteinG")).isEqualTo(0.3)
        assertThat(back.num("$.items[0].carbsG")).isEqualTo(1.1)
        assertThat(back.num("$.items[0].fatG")).isEqualTo(0.1)
        assertThat(back.num("$.items[0].amount")).isEqualTo(15.0)
    }

    @Test
    fun `two saves of one name at the same moment - one wins, the other is 409 and never a 500`() {
        val a = quick("A")
        val pool = Executors.newFixedThreadPool(2)
        try {
            val ready = CountDownLatch(2)
            val go = CountDownLatch(1)
            val results = (1..2).map {
                pool.submit<Int> {
                    ready.countDown()
                    go.await()
                    saveMeal("Zelfde naam", a).status()
                }
            }
            ready.await()
            go.countDown()
            assertThat(results.map { it.get() }.sorted()).containsExactly(201, 409)
        } finally {
            pool.shutdownNow()
        }
        assertThat(mealRows()).containsExactly("Zelfde naam")
    }

    @Test
    fun `an entry of another user is MEAL_STALE and nothing is written`() {
        val mine = quick("Mijn")
        val other = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('saved-meals-other', 'h', 'USER', now()) RETURNING id", Long::class.java,
            ),
        )
        val theirs = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, created_at, updated_at) VALUES (?, '$TODAY', 'LUNCH', 'QUICK', 'Van een ander', 50, now(), now()) RETURNING id",
                Long::class.java, other,
            ),
        )

        val stale = saveMeal("Gemengd", mine, theirs)

        assertThat(stale.status()).isEqualTo(409)
        assertThat(stale.code()).isEqualTo("MEAL_STALE")
        assertThat(count("food_saved_meal")).isZero()
        assertThat(count("food_saved_meal_item")).isZero()
    }

    @Test
    fun `an entry that cannot be saved is MEAL_STALE`() {
        val ok = quick("Goed")
        val owner = db.ownerId()
        val garmin = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, external_id, created_at, updated_at) VALUES (?, '$TODAY', 'LUNCH', 'GARMIN', 'Garmin', 50, 'g1', now(), now()) RETURNING id",
                Long::class.java, owner,
            ),
        )
        val hidden = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO food_entry (user_id, calendar_date, slot, source, name, kcal, hidden, created_at, updated_at) VALUES (?, '$TODAY', 'LUNCH', 'QUICK', 'Verborgen', 50, true, now(), now()) RETURNING id",
                Long::class.java, owner,
            ),
        )

        listOf(garmin, hidden).forEach { assertThat(saveMeal("Mijn", ok, it).code()).isEqualTo("MEAL_STALE") }
        assertThat(count("food_saved_meal")).isZero()
    }

    @Test
    fun `PUT checks in order - name, 404, parameters, size, name taken`() {
        val bread = plakjes()
        val coffee = quick("Koffie")
        val meal = saveMeal("Een", bread, coffee)
        val id = meal.json<Number>("$.id").toLong()
        val (breadItem, coffeeItem) = meal.json<List<Number>>("$.items[*].id").map { it.toLong() }
        val other = saveMeal("Twee", quick("X"))
        val otherItem = other.json<Number>("$.items[0].id").toLong()
        fun put(body: String, to: Long = id) = put("/api/food/meals/$to", body)

        val badName = put("""{"name":"","items":[{"id":$breadItem}]}""")
        assertThat(badName.status()).isEqualTo(400)
        assertThat(badName.code()).isEqualTo("INVALID_NUTRITION")
        assertThat(badName.json<String>("$.field")).isEqualTo("name")
        val missing = put("""{"name":"Een","items":[{"id":$breadItem}]}""", to = 999999)
        assertThat(missing.status()).isEqualTo(404)
        assertThat(missing.code()).isEqualTo("SAVED_MEAL_NOT_FOUND")
        listOf(
            """{"name":"Een","items":[]}""", """{"name":"Een"}""", """{"name":"Een","items":[{"id":$breadItem},{"id":$breadItem}]}""", """{"name":"Een","items":[{"id":$otherItem}]}""",
            """{"name":"Een","items":[{"id":$breadItem,"amount":50,"count":2}]}""", """{"name":"Een","items":[{"id":$coffeeItem,"amount":2}]}""",
            """{"name":"Een","items":[{"id":$coffeeItem,"count":2}]}""", """{"name":"Een","items":[{"amount":2}]}""", """{"name":"Een","items":[null]}""",
        ).forEach {
            val r = put(it)
            assertThat(r.status()).describedAs(it).isEqualTo(400)
            assertThat(r.code()).describedAs(it).isEqualTo("INVALID_PARAMETER")
        }
        listOf("""{"id":$breadItem,"amount":0}""", """{"id":$breadItem,"amount":-5}""", """{"id":$breadItem,"amount":3001}""", """{"id":$breadItem,"count":101}""").forEach {
            val r = put("""{"name":"Een","items":[$it]}""")
            assertThat(r.status()).describedAs(it).isEqualTo(400)
            assertThat(r.code()).describedAs(it).isEqualTo("INVALID_NUTRITION")
            assertThat(r.json<String>("$.field")).describedAs(it).isEqualTo("amount")
        }
        // The order of the contract on mixed bodies: name, then the 404, then the parameters of ALL items, only then a size.
        val nameBeatsId = put("""{"name":"","items":[{}]}""")
        assertThat(nameBeatsId.code()).describedAs(nameBeatsId.body()).isEqualTo("INVALID_NUTRITION")
        val notFoundBeatsId = put("""{"name":"Een","items":[{}]}""", to = 999999)
        assertThat(notFoundBeatsId.status()).describedAs(notFoundBeatsId.body()).isEqualTo(404)
        val parameterBeatsSize = put("""{"name":"Een","items":[{"id":$breadItem,"amount":0},{"id":424242}]}""")
        assertThat(parameterBeatsSize.status()).isEqualTo(400)
        assertThat(parameterBeatsSize.code()).describedAs(parameterBeatsSize.body()).isEqualTo("INVALID_PARAMETER")
        val absentIdBeatsSize = put("""{"name":"Een","items":[{"id":$breadItem,"amount":0},{"amount":2}]}""")
        assertThat(absentIdBeatsSize.code()).describedAs(absentIdBeatsSize.body()).isEqualTo("INVALID_PARAMETER")
        val taken = put("""{"name":"TWEE","items":[{"id":$breadItem}]}""")
        assertThat(taken.status()).isEqualTo(409)
        assertThat(taken.code()).isEqualTo("SAVED_MEAL_NAME_TAKEN")
        assertThat(count("food_saved_meal_item")).describedAs("nothing of the refused edits was kept").isEqualTo(3L)
        assertThat(mealRows()).containsExactly("Een", "Twee")
    }

    @Test
    fun `an unknown meal answers 404 on PUT, DELETE and log, and nothing is written`() {
        assertThat(delete("/api/food/meals/12345").code()).isEqualTo("SAVED_MEAL_NOT_FOUND")
        assertThat(delete("/api/food/meals/12345").status()).isEqualTo(404)
        val log = logMeal(12345)
        assertThat(log.status()).isEqualTo(404)
        assertThat(log.code()).isEqualTo("SAVED_MEAL_NOT_FOUND")
        assertThat(count("food_entry")).isZero()
    }

    @Test
    fun `the log checks in order - date, slot and portions, meal, nutrition`() {
        val meal = saveMeal("Een", quick("A", kcal = 100)).json<Number>("$.id").toLong()
        val big = entry("""{"date":"$TODAY","slot":"LUNCH","source":"QUICK","name":"Groot","kcal":1900}""")
        val bigMeal = saveMeal("Groot", big).json<Number>("$.id").toLong()

        val badDate = logMeal(meal, date = "2026-13-45")
        assertThat(badDate.status()).isEqualTo(400)
        assertThat(badDate.code()).isEqualTo("INVALID_DATE")
        assertThat(logMeal(999999L, slot = "BRUNCH", date = "nope").code()).describedAs("the date first").isEqualTo("INVALID_DATE")
        listOf(
            """{"mealId":$meal,"slot":"BRUNCH","portions":1}""", """{"mealId":$meal,"portions":1}""", """{"mealId":$meal,"slot":"LUNCH"}""",
            """{"mealId":$meal,"slot":"LUNCH","portions":0}""", """{"mealId":$meal,"slot":"LUNCH","portions":-1}""", """{"mealId":$meal,"slot":"LUNCH","portions":20.5}""",
            """{"mealId":$meal,"slot":"LUNCH","portions":1.005}""", """{"slot":"LUNCH","portions":1}""",
        ).forEach {
            val r = post("/api/food/days/$LATER/meals", it)
            assertThat(r.status()).describedAs(it).isEqualTo(400)
            assertThat(r.code()).describedAs(it).isEqualTo("INVALID_PARAMETER")
        }
        assertThat(logMeal(999999L, portions = "0").code()).describedAs("parameters before the meal").isEqualTo("INVALID_PARAMETER")
        assertThat(logMeal(999999L).code()).isEqualTo("SAVED_MEAL_NOT_FOUND")
        val tooMuch = logMeal(bigMeal, portions = "2")
        assertThat(tooMuch.status()).isEqualTo(400)
        assertThat(tooMuch.code()).isEqualTo("INVALID_NUTRITION")
        assertThat(tooMuch.json<String>("$.field")).isEqualTo("kcal")
        assertThat(db.owner.queryForList("SELECT id FROM food_entry WHERE calendar_date = '$LATER'", Long::class.java)).describedAs("nothing was logged").isEmpty()
        assertThat(logMeal(meal, portions = "20").status()).isEqualTo(201)
        assertThat(logMeal(meal, portions = "0.01").status()).isEqualTo(201)
    }

    @Test
    fun `a saved own product that is gone, and a recipe that is gone, still log with their stored numbers`() {
        val owner = db.ownerId()
        val product = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO food_own_product (user_id, name, unit, kcal_per_100, created_at, updated_at) VALUES (?, 'Granola', 'g', 400, now(), now()) RETURNING id", Long::class.java, owner,
            ),
        )
        val own = entry("""{"date":"$TODAY","slot":"BREAKFAST","source":"OWN","ownProductId":$product,"amount":50,"unit":"g"}""")
        val mealId = saveMeal("Granola", own).json<Number>("$.id").toLong()
        assertThat(db.owner.queryForObject("SELECT own_product_id FROM food_saved_meal_item", Long::class.javaObjectType)).isEqualTo(product)

        db.owner.update("DELETE FROM food_own_product WHERE id = ?", product)

        assertThat(db.owner.queryForObject("SELECT own_product_id FROM food_saved_meal_item", Long::class.javaObjectType)).describedAs("the link is cleared").isNull()
        val logged = logMeal(mealId, "2")
        assertThat(logged.status()).describedAs(logged.body()).isEqualTo(201)
        assertThat(logged.json<String>("$.entries[0].source")).isEqualTo("OWN")
        assertThat(logged.num("$.entries[0].amount")).isEqualTo(100.0)
        assertThat(logged.num("$.entries[0].kcal")).isEqualTo(400.0)
        assertThat(logged.json<Any?>("$.entries[0].ownProductId")).isNull()
    }

    @Test
    fun `alcohol and micros travel through a saved meal onto the logged entries`() {
        val beer = entry(
            """{"date":"$TODAY","slot":"SNACK","source":"ESTIMATE","name":"Pils","amount":330,"unit":"ml","kcal":140,"proteinG":1,"carbsG":10,"fatG":0,"alcoholG":13,"micros":{"vitaminB6":0.2}}""",
        )
        val meal = saveMeal("Biertje", beer)
        assertThat(meal.num("$.items[0].alcoholG")).isEqualTo(13.0)

        val logged = logMeal(meal.json<Number>("$.id").toLong(), "0.5")

        assertThat(logged.num("$.entries[0].alcoholG")).isEqualTo(6.5)
        assertThat(logged.num("$.entries[0].amount")).isEqualTo(165.0)
        assertThat(logged.num("$.entries[0].micros.vitaminB6")).isEqualTo(0.1)
    }
}

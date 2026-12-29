package dev.opencoach.app.web

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.core.energy.BatteryDay
import dev.opencoach.core.energy.BatteryItem
import dev.opencoach.core.energy.StoredBatteryDay
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import java.time.Duration
import java.util.UUID

/**
 * ADR 0034 sections 4, 5 and 9 (batch E4) on real Postgres: own categories (limit, unique name, archive versus delete), moments (create-or-update by
 * id, the date window, exactly one category), the fatigue check, EB5 (every write without the current consent is 409 and stores nothing), the check
 * order (shape 400, consent 409, field 400, not found 404) and that no value reaches a log line. Auth is off here (the owner is the user); isolation
 * between users is in `CrossUserIsolationTest`. The clock stands on 2026-12-05 09:14:03Z, the zone is UTC.
 */
class EnergyLogEndToEndTest : OnboardingWebTestBase() {

    private val d5 = "2026-12-05"
    private val d4 = "2026-12-04"
    private val atMorning = "2026-12-05T08:30:00Z"

    private fun delete(path: String): ResultActionsDsl = mvc.delete(path) {
        header("Origin", ALLOWED_ORIGIN)
        contentType = MediaType.APPLICATION_JSON
    }

    private fun consent() {
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } }
    }

    private fun clean() {
        for (table in listOf("energy_exercise", "energy_battery_answer", "energy_battery_day", "energy_question", "energy_moment", "energy_category", "fatigue_check", "energy_settings")) db.update("DELETE FROM $table")
    }

    private fun seedOldCheck(date: String = d5, level: Int = 2) {
        db.update(
            "INSERT INTO fatigue_check (user_id, calendar_date, level, over_limit, answered_at, updated_at) VALUES (?, ?::date, ?, true, now(), now())",
            owner, date, level,
        )
    }

    @BeforeEach
    fun cleanBefore() = clean()

    @AfterEach
    fun cleanAfter() = clean()

    private fun momentJson(category: String? = "VISIT", own: Long? = null, at: String = atMorning, minutes: Int? = null) =
        """{"category":${category?.let { "\"$it\"" }},"ownCategory":$own,"at":"$at","minutes":$minutes}"""

    private fun createCategory(name: String, icon: String = "WALK"): Long {
        val body = body(post("/api/energy/categories", """{"name":"$name","icon":"$icon"}""").andExpect { status { isCreated() } })
        return checkNotNull(Regex("\"id\":(\\d+)").find(body)).groupValues[1].toLong()
    }

    private fun rowCount(table: String): Int = count(table)

    // ------------------------------------------------------------------------------------------------ moments

    @Test
    fun `putting the same moment twice stores one row`() {
        consent()
        val id = UUID.randomUUID()

        put("/api/energy/moments/$id", momentJson(minutes = 20)).andExpect {
            status { isOk() }
            jsonPath("$.id") { value(id.toString()) }
            jsonPath("$.category") { value("VISIT") }
            jsonPath("$.ownCategory") { value(null) }
            jsonPath("$.at") { value(atMorning) }
            jsonPath("$.minutes") { value(20) }
            jsonPath("$.date") { value(d5) }
        }
        put("/api/energy/moments/$id", momentJson(minutes = 20)).andExpect { status { isOk() } }
        assertThat(rowCount("energy_moment")).isEqualTo(1)

        put("/api/energy/moments/$id", momentJson(category = "NAP", at = "2026-12-04T22:00:00Z", minutes = null)).andExpect {
            status { isOk() }
            jsonPath("$.category") { value("NAP") }
            jsonPath("$.minutes") { value(null) }
            jsonPath("$.date") { value(d4) }
        }
        assertThat(rowCount("energy_moment")).describedAs("an edit is the same row").isEqualTo(1)
        assertThat(db.queryForMap("SELECT category, minutes, local_date::text AS d FROM energy_moment WHERE user_id = ?", owner))
            .containsEntry("category", "NAP").containsEntry("minutes", null).containsEntry("d", d4)
        assertThat(db.queryForObject("SELECT created_at = ?::timestamptz FROM energy_moment WHERE user_id = ?", Boolean::class.java, NOW.toString(), owner)).isTrue()
    }

    @Test
    fun `a moment on an own category and a delete that works also for a moment that is not there`() {
        consent()
        val own = createCategory("Wandelen")
        val id = UUID.randomUUID()

        put("/api/energy/moments/$id", momentJson(category = null, own = own, minutes = 600)).andExpect {
            status { isOk() }
            jsonPath("$.category") { value(null) }
            jsonPath("$.ownCategory") { value(own.toInt()) }
            jsonPath("$.minutes") { value(600) }
        }
        delete("/api/energy/moments/$id").andExpect { status { isNoContent() } }
        delete("/api/energy/moments/$id").andExpect { status { isNoContent() } }
        delete("/api/energy/moments/${UUID.randomUUID()}").andExpect { status { isNoContent() } }
        assertThat(rowCount("energy_moment")).isZero()
    }

    @Test
    fun `a moment is refused with MOMENT_INVALID and its field, and nothing is stored`() {
        consent()
        val own = createCategory("Wandelen")
        val cases = listOf(
            "category" to momentJson(category = "VISIT", own = own),
            "category" to momentJson(category = null, own = null),
            "category" to momentJson(category = "SWIMMING"),
            "ownCategory" to momentJson(category = null, own = 424242),
            "at" to momentJson(at = "2026-12-03T23:59:59Z"),
            "at" to momentJson(at = "2026-12-05T09:19:04Z"),
            "at" to """{"category":"VISIT","ownCategory":null,"minutes":null}""",
            "at" to momentJson(at = "yesterday"),
            "minutes" to momentJson(minutes = 0),
            "minutes" to momentJson(minutes = 601),
            "minutes" to """{"category":"VISIT","ownCategory":null,"at":"$atMorning","minutes":"20"}""",
        )
        for ((field, json) in cases) {
            put("/api/energy/moments/${UUID.randomUUID()}", json).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("MOMENT_INVALID") }
                jsonPath("$.field") { value(field) }
            }
        }
        assertThat(rowCount("energy_moment")).isZero()
        // The edges are in: the start of yesterday and five minutes ahead.
        put("/api/energy/moments/${UUID.randomUUID()}", momentJson(at = "2026-12-04T00:00:00Z")).andExpect { status { isOk() } }
        put("/api/energy/moments/${UUID.randomUUID()}", momentJson(at = "2026-12-05T09:19:03Z")).andExpect { status { isOk() } }
        assertThat(rowCount("energy_moment")).isEqualTo(2)
    }

    @Test
    fun `an archived own category is refused for a new moment`() {
        consent()
        val own = createCategory("Wandelen")
        val used = UUID.randomUUID()
        put("/api/energy/moments/$used", momentJson(category = null, own = own)).andExpect { status { isOk() } }
        delete("/api/energy/categories/$own").andExpect { status { isNoContent() } }

        put("/api/energy/moments/${UUID.randomUUID()}", momentJson(category = null, own = own)).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("MOMENT_INVALID") }
            jsonPath("$.field") { value("ownCategory") }
        }
        put("/api/energy/moments/$used", momentJson(category = null, own = own, minutes = 30)).andExpect {
            status { isOk() }
            jsonPath("$.minutes") { value(30) }
        }
        assertThat(rowCount("energy_moment")).isEqualTo(1)
    }

    // ------------------------------------------------------------------------------------------------ categories

    @Test
    fun `the categories read lists the six fixed ones, the active own ones oldest first and the limit, without consent`() {
        val empty = body(get("/api/energy/categories").andExpect { status { isOk() } })
        assertThat(empty).isEqualTo("""{"fixed":["VISIT","GROCERIES","THERAPY","NAP","REST","SCREEN"],"own":[],"ownMax":5}""")
        consent()
        val first = createCategory("Wandelen")
        val second = createCategory("Boek", "BOOK")
        get("/api/energy/categories").andExpect {
            status { isOk() }
            jsonPath("$.own.length()") { value(2) }
            jsonPath("$.own[0].id") { value(first.toInt()) }
            jsonPath("$.own[0].name") { value("Wandelen") }
            jsonPath("$.own[0].icon") { value("WALK") }
            jsonPath("$.own[1].id") { value(second.toInt()) }
            jsonPath("$.own[1].icon") { value("BOOK") }
        }
    }

    @Test
    fun `the sixth own category is 409 CATEGORY_LIMIT and an archived one frees a place`() {
        consent()
        val ids = (1..5).map { createCategory("Eigen $it") }
        post("/api/energy/categories", """{"name":"Zesde","icon":"STAR"}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("CATEGORY_LIMIT") }
        }
        assertThat(rowCount("energy_category")).isEqualTo(5)

        put("/api/energy/moments/${UUID.randomUUID()}", momentJson(category = null, own = ids[0])).andExpect { status { isOk() } }
        delete("/api/energy/categories/${ids[0]}").andExpect { status { isNoContent() } }
        createCategory("Zesde")
        assertThat(rowCount("energy_category")).describedAs("five active and one archived").isEqualTo(6)
        get("/api/energy/categories").andExpect { jsonPath("$.own.length()") { value(5) } }
    }

    @Test
    fun `own category names are unique per user case-insensitively among active ones`() {
        consent()
        val walk = createCategory("Wandelen")
        post("/api/energy/categories", """{"name":"WANDELEN","icon":"STAR"}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("CATEGORY_EXISTS") }
        }
        post("/api/energy/categories", """{"name":"  wandelen  ","icon":"STAR"}""").andExpect { status { isConflict() } }
        val bike = createCategory("Fietsen", "CAR")
        put("/api/energy/categories/$bike", """{"name":"wandelen","icon":"CAR"}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("CATEGORY_EXISTS") }
        }
        put("/api/energy/categories/$walk", """{"name":"WANDELEN","icon":"HOUSE"}""").andExpect {
            status { isOk() }
            jsonPath("$.name") { value("WANDELEN") }
            jsonPath("$.icon") { value("HOUSE") }
        }
        // An archived name is free again.
        put("/api/energy/moments/${UUID.randomUUID()}", momentJson(category = null, own = walk)).andExpect { status { isOk() } }
        delete("/api/energy/categories/$walk").andExpect { status { isNoContent() } }
        post("/api/energy/categories", """{"name":"wandelen","icon":"WALK"}""").andExpect { status { isCreated() } }
        assertThat(rowCount("energy_category")).isEqualTo(3)
    }

    @Test
    fun `a used own category is archived and an unused one deleted`() {
        consent()
        val used = createCategory("Gebruikt")
        val unused = createCategory("Ongebruikt")
        put("/api/energy/moments/${UUID.randomUUID()}", momentJson(category = null, own = used)).andExpect { status { isOk() } }

        delete("/api/energy/categories/$used").andExpect { status { isNoContent() } }
        delete("/api/energy/categories/$unused").andExpect { status { isNoContent() } }

        assertThat(db.queryForList("SELECT id FROM energy_category WHERE user_id = ? AND archived_at IS NOT NULL", Long::class.java, owner)).containsExactly(used)
        assertThat(db.queryForList("SELECT id FROM energy_category WHERE user_id = ?", Long::class.java, owner)).describedAs("the unused one is gone").containsExactly(used)
        assertThat(rowCount("energy_moment")).describedAs("the old moment keeps its category").isEqualTo(1)
        get("/api/energy/categories").andExpect { jsonPath("$.own") { isEmpty() } }
        delete("/api/energy/categories/$unused").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("CATEGORY_NOT_FOUND") }
        }
    }

    @Test
    fun `a category is created with 201 and edited, names and icons are judged`() {
        consent()
        post("/api/energy/categories", """{"name":"  Wandelen ","icon":"WALK"}""").andExpect {
            status { isCreated() }
            jsonPath("$.name") { value("Wandelen") }
            jsonPath("$.icon") { value("WALK") }
        }
        val bad = listOf(
            "name" to """{"name":"","icon":"WALK"}""",
            "name" to """{"name":"${"a".repeat(25)}","icon":"WALK"}""",
            "name" to """{"name":"line\nbreak","icon":"WALK"}""",
            "name" to """{"name":7,"icon":"WALK"}""",
            "name" to """{"icon":"WALK"}""",
            "icon" to """{"name":"Ok","icon":"SHIP"}""",
            "icon" to """{"name":"Ok"}""",
        )
        for ((field, json) in bad) {
            post("/api/energy/categories", json).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("CATEGORY_INVALID") }
                jsonPath("$.field") { value(field) }
            }
        }
        assertThat(rowCount("energy_category")).isEqualTo(1)
    }

    // ------------------------------------------------------------------------------------------------ the batteries (ADR 0035)

    // 2026-12-06 is group A, so 2026-12-05 (d5, today here) is group C: BODY_STRENGTH BODY_MOVE BODY_LIGHT FEELING_CALM FEELING_JOY FEELING_PATIENT MIND_CLEAR
    // MIND_SWITCH MIND_READ_TV. 2026-12-04 (d4, yesterday) is group B: BODY_STRENGTH BODY_AFTER_BREAK BODY_PAIN FEELING_CALM FEELING_COPE FEELING_NEEDS ...

    @Test
    fun `saving the same answer twice stores one row and the last answer wins`() {
        consent()
        put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":3},"overLimit":true}""").andExpect {
            status { isOk() }
            jsonPath("$.editable") { value(true) }
            jsonPath("$.items.length()") { value(9) }
            jsonPath("$.items[0].key") { value("BODY_STRENGTH") }
            jsonPath("$.items[0].answer") { value(3) }
            jsonPath("$.answered") { value(2) }
            jsonPath("$.updatedAt") { value(NOW.toString()) }
        }
        (clock as MutableClock).now = NOW.plus(Duration.ofHours(3))
        put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":3}}""").andExpect { status { isOk() } }
        put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":1,"BODY_MOVE":4}}""").andExpect {
            status { isOk() }
            jsonPath("$.overLimit") { value(true) }
            jsonPath("$.scores.BODY") { value(63) }
            jsonPath("$.updatedAt") { value(NOW.plus(Duration.ofHours(3)).toString()) }
        }

        assertThat(rowCount("energy_battery_day")).isEqualTo(1)
        assertThat(rowCount("energy_battery_answer")).isEqualTo(2)
        assertThat(db.queryForMap("SELECT answer FROM energy_battery_answer WHERE user_id = ? AND item = 'BODY_STRENGTH'", owner)).containsEntry("answer", 1)
        assertThat(db.queryForObject("SELECT created_at = ?::timestamptz FROM energy_battery_day WHERE user_id = ?", Boolean::class.java, NOW.toString(), owner)).isTrue()
    }

    @Test
    fun `null clears one statement and the last answer with no over-limit answer removes the day`() {
        consent()
        put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":3,"BODY_MOVE":2}}""").andExpect { status { isOk() } }

        put("/api/energy/batteries/$d5", """{"answers":{"BODY_MOVE":null}}""").andExpect {
            status { isOk() }
            jsonPath("$.answered") { value(1) }
        }
        assertThat(rowCount("energy_battery_answer")).isEqualTo(1)
        put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":null}}""").andExpect {
            status { isOk() }
            jsonPath("$.updatedAt") { value(null) }
        }
        assertThat(rowCount("energy_battery_answer")).isZero()
        assertThat(rowCount("energy_battery_day")).describedAs("a day row exists only while it holds an answer").isZero()
    }

    @Test
    fun `a battery save is refused with BATTERY_INVALID and its field, and nothing is stored`() {
        consent()
        val cases = listOf(
            "date" to ("/api/energy/batteries/2026-12-03" to """{"answers":{"BODY_STRENGTH":3}}"""),
            "date" to ("/api/energy/batteries/2026-12-06" to """{"answers":{"BODY_STRENGTH":3}}"""),
            "date" to ("/api/energy/batteries/not-a-date" to """{}"""),
            "item" to ("/api/energy/batteries/$d5" to """{"answers":{"BODY_WALK":3}}"""),
            "item" to ("/api/energy/batteries/$d5" to """{"answers":{"NOPE":3}}"""),
            "item" to ("/api/energy/batteries/$d5" to """{"answers":{"BODY_STRENGTH":3,"BODY_WALK":3}}"""),
            "answer" to ("/api/energy/batteries/$d5" to """{"answers":{"BODY_STRENGTH":5}}"""),
            "answer" to ("/api/energy/batteries/$d5" to """{"answers":{"BODY_STRENGTH":-1}}"""),
            "answer" to ("/api/energy/batteries/$d5" to """{"answers":{"BODY_STRENGTH":"3"}}"""),
            "answer" to ("/api/energy/batteries/$d5" to """{"answers":{"BODY_STRENGTH":2.5}}"""),
            "answer" to ("/api/energy/batteries/$d5" to """{"answers":{"BODY_STRENGTH":3,"BODY_MOVE":9},"overLimit":true}"""),
            "overLimit" to ("/api/energy/batteries/$d5" to """{"answers":{"BODY_STRENGTH":3},"overLimit":"yes"}"""),
            "overLimit" to ("/api/energy/batteries/$d5" to """{"overLimit":1}"""),
        )
        for ((field, call) in cases) {
            put(call.first, call.second).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("BATTERY_INVALID") }
                jsonPath("$.field") { value(field) }
            }
        }
        assertThat(rowCount("energy_battery_day")).isZero()
        assertThat(rowCount("energy_battery_answer")).describedAs("a save is all or nothing").isZero()
    }

    @Test
    fun `yesterday has its own nine statements`() {
        consent()

        put("/api/energy/batteries/$d4", """{"answers":{"BODY_AFTER_BREAK":2}}""").andExpect {
            status { isOk() }
            jsonPath("$.items[1].key") { value("BODY_AFTER_BREAK") }
        }
        put("/api/energy/batteries/$d4", """{"answers":{"BODY_MOVE":2}}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.field") { value("item") }
        }
    }

    @Test
    fun `the old check endpoints answer 410 and change nothing`() {
        // with no consent, with consent, any body, any date: 410 CHECK_RETIRED right after the login, no field, nothing read or written
        seedOldCheck()
        for (round in 1..2) {
            for ((method, path, json) in listOf(
                Triple("PUT", "/api/energy/check/$d5", """{"level":4,"overLimit":true}"""),
                Triple("PUT", "/api/energy/check/$d5", """[1]"""),
                Triple("PUT", "/api/energy/check/not-a-date", """{"level":99}"""),
                Triple("PUT", "/api/energy/check/1999-01-01", """not json at all"""),
                Triple("DELETE", "/api/energy/check/$d5", null),
                Triple("DELETE", "/api/energy/check/$d4", null),
            )) {
                val result = if (method == "PUT") put(path, checkNotNull(json)) else delete(path)
                result.andExpect {
                    status { isGone() }
                    jsonPath("$.code") { value("CHECK_RETIRED") }
                    jsonPath("$.field") { doesNotExist() }
                }
            }
            if (round == 1) consent()
        }

        assertThat(db.queryForMap("SELECT level, over_limit FROM fatigue_check WHERE user_id = ? AND calendar_date = ?::date", owner, d5))
            .containsEntry("level", 2).containsEntry("over_limit", true)
        assertThat(rowCount("fatigue_check")).isEqualTo(1)
        assertThat(rowCount("energy_battery_day")).isZero()
    }

    // ------------------------------------------------------------------------------------------------ EB5 and the check order

    @Test
    fun `every Energie log write without consent is 409 ENERGY_CONSENT_REQUIRED and stores nothing, also before a field is judged`() {
        val own = UUID.randomUUID()
        val writes = listOf(
            "POST" to ("/api/energy/categories" to """{"name":"Wandelen","icon":"WALK"}"""),
            "POST" to ("/api/energy/categories" to """{"name":"","icon":"SHIP"}"""),
            "PUT" to ("/api/energy/categories/1" to """{"name":"Wandelen","icon":"WALK"}"""),
            "PUT" to ("/api/energy/categories/1" to """{"name":7}"""),
            "DELETE" to ("/api/energy/categories/1" to null),
            "PUT" to ("/api/energy/moments/$own" to momentJson()),
            "PUT" to ("/api/energy/moments/$own" to """{"category":"x","ownCategory":3,"at":"never","minutes":-1}"""),
            "DELETE" to ("/api/energy/moments/$own" to null),
            "PUT" to ("/api/energy/batteries/$d5" to """{"answers":{"BODY_STRENGTH":4}}"""),
            "PUT" to ("/api/energy/batteries/1999-01-01" to """{"answers":{"NOPE":99},"overLimit":"x"}"""),
            "PUT" to ("/api/energy/batteries/$d5" to """{}"""),
            "PUT" to ("/api/energy/moments/$own" to """{"category":"VISIT","ownCategory":null,"at":"$atMorning","minutes":null,"question":"$own"}"""),
            "PUT" to ("/api/energy/moments/$own" to """{"category":"VISIT","ownCategory":null,"at":"$atMorning","minutes":null,"question":"x"}"""),
            "DELETE" to ("/api/energy/moments/$own?undo=true" to null),
            "PUT" to ("/api/energy/questions/$own/nothing" to null),
            "DELETE" to ("/api/energy/questions/$own/nothing" to null),
        )
        for ((method, call) in writes) {
            val (path, json) = call
            val result = when (method) {
                "POST" -> post(path, json)
                "PUT" -> put(path, json)
                else -> delete(path)
            }
            result.andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("ENERGY_CONSENT_REQUIRED") }
            }
        }
        for (table in listOf("energy_category", "energy_moment", "fatigue_check", "energy_battery_day", "energy_battery_answer")) assertThat(rowCount(table)).describedAs(table).isZero()

        // An outdated consent is no consent: energie-1 (the check) is outdated now, and so is a version that never existed.
        for (old in listOf("energie-0", "energie-1")) {
            db.update("DELETE FROM energy_settings")
            db.update("INSERT INTO energy_settings (user_id, consent_version, consent_at, updated_at) VALUES (?, ?, now(), now())", owner, old)
            put("/api/energy/moments/$own", momentJson()).andExpect { status { isConflict() } }
            put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":4}}""").andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("ENERGY_CONSENT_REQUIRED") }
            }
            assertThat(rowCount("energy_moment")).isZero()
            assertThat(rowCount("energy_battery_day")).isZero()
        }
    }

    @Test
    fun `the check order is shape 400, consent 409, field 400, not found 404`() {
        // shape 400 first, without a consent
        post("/api/energy/categories", """["x"]""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_PARAMETER") }
        }
        put("/api/energy/moments/not-a-uuid", momentJson()).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_PARAMETER") }
        }
        put("/api/energy/moments/${UUID.randomUUID()}", """[1]""").andExpect { status { isBadRequest() } }
        put("/api/energy/categories/abc", """{"name":"x","icon":"WALK"}""").andExpect { status { isBadRequest() } }
        delete("/api/energy/categories/abc").andExpect { status { isBadRequest() } }
        put("/api/energy/batteries/$d5", """[1]""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_PARAMETER") }
        }
        put("/api/energy/batteries/$d5", """{"answers":[1]}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_PARAMETER") }
        }
        put("/api/energy/batteries/$d5", """{"answers":null}""").andExpect { status { isBadRequest() } }
        // a bad date and a bad field are judged after the consent
        put("/api/energy/batteries/not-a-date", """{"answers":{"NOPE":1}}""").andExpect { status { isConflict() } }

        consent()
        put("/api/energy/batteries/not-a-date", """{"answers":{"NOPE":1}}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("BATTERY_INVALID") }
            jsonPath("$.field") { value("date") }
        }
        // field 400 before 404: an unknown id with a bad body is the 400
        put("/api/energy/categories/424242", """{"name":"","icon":"WALK"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("CATEGORY_INVALID") }
        }
        put("/api/energy/categories/424242", """{"name":"Ok","icon":"WALK"}""").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("CATEGORY_NOT_FOUND") }
        }
        delete("/api/energy/categories/424242").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("CATEGORY_NOT_FOUND") }
        }
    }

    // ------------------------------------------------------------------------------------------------ the wipe and privacy

    @Test
    fun `the wipe takes the categories, moments, battery answers and old checks of the person`() {
        consent()
        val own = createCategory("Wandelen")
        put("/api/energy/moments/${UUID.randomUUID()}", momentJson(category = null, own = own)).andExpect { status { isOk() } }
        seedOldCheck()
        put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":3,"MIND_CLEAR":1},"overLimit":false}""").andExpect { status { isOk() } }
        put("/api/energy/batteries/$d4", """{"answers":{"FEELING_CALM":3}}""").andExpect { status { isOk() } }
        assertThat(rowCount("energy_battery_answer")).isEqualTo(3)

        delete("/api/energy").andExpect { status { isNoContent() } }

        for (table in listOf("energy_category", "energy_moment", "fatigue_check", "energy_battery_day", "energy_battery_answer", "energy_exercise", "energy_settings")) {
            assertThat(rowCount(table)).describedAs(table).isZero()
        }
        put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":3}}""").andExpect { status { isConflict() } }
    }

    /**
     * A holder takes the person's `energy_settings` lock, `first` is submitted and waited for until Postgres shows it blocked on a lock, then `second`
     * likewise; both must still be running before the holder commits (so each really takes the lock). Returns the two statuses, in submit order.
     */
    private fun lockRace(first: () -> Int, second: () -> Int): Pair<Int, Int> {
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        val holder = java.sql.DriverManager.getConnection(postgres.url, postgres.user, postgres.secret)
        fun waiting(): Int = holder.createStatement().use { st ->
            st.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND datname = current_database()").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
        fun awaitWaiting(n: Int) {
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(20)
            while (waiting() < n) {
                check(System.nanoTime() < deadline) { "$n statements never queued on the lock" }
                Thread.sleep(20)
            }
        }
        try {
            holder.autoCommit = true
            holder.createStatement().use { it.execute("BEGIN") }
            holder.createStatement().use { it.executeQuery("SELECT user_id FROM energy_settings WHERE user_id = $owner FOR UPDATE").close() }
            val a = executor.submit<Int> { first() }
            awaitWaiting(1)
            val b = executor.submit<Int> { second() }
            awaitWaiting(2)
            assertThat(a.isDone).describedAs("the first statement is blocked on the lock").isFalse()
            assertThat(b.isDone).describedAs("the second statement is blocked on the lock").isFalse()
            holder.createStatement().use { it.execute("COMMIT") }
            return a.get(30, java.util.concurrent.TimeUnit.SECONDS) to b.get(30, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            holder.close()
            executor.shutdownNow()
        }
    }

    private val everyEnergyTable = listOf(
        "energy_question", "energy_moment", "energy_category", "fatigue_check", "energy_battery_day", "energy_battery_answer", "energy_exercise", "energy_settings",
    )

    private fun assertWiped() {
        for (table in everyEnergyTable) assertThat(rowCount(table)).describedAs(table).isZero()
    }

    private fun wipeCall(): Int = delete("/api/energy").andReturn().response.status
    private fun momentCall(): Int = put("/api/energy/moments/${UUID.randomUUID()}", momentJson()).andReturn().response.status
    private fun batteryCall(): Int = put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":3}}""").andReturn().response.status

    @Test
    fun `a moment write queued on the person's lock cannot survive a wipe that comes after it`() {
        consent()

        val (write, wipe) = lockRace(::momentCall, ::wipeCall)

        assertThat(write).isEqualTo(200)
        assertThat(wipe).isEqualTo(204)
        assertWiped()
    }

    @Test
    fun `a battery save queued on the person's lock cannot survive a wipe that comes after it`() {
        consent()

        val (write, wipe) = lockRace(::batteryCall, ::wipeCall)

        assertThat(write).isEqualTo(200)
        assertThat(wipe).isEqualTo(204)
        assertWiped()
    }

    @Test
    fun `a battery save queued behind a wipe answers 409 and leaves nothing`() {
        consent()

        val (wipe, write) = lockRace(::wipeCall, ::batteryCall)

        assertThat(wipe).isEqualTo(204)
        assertThat(write).describedAs("the consent is read under the lock, after the wipe committed").isEqualTo(409)
        assertWiped()
    }

    @Test
    fun `a moment write queued behind a wipe answers 409 and leaves nothing`() {
        consent()

        val (wipe, write) = lockRace(::wipeCall, ::momentCall)

        assertThat(wipe).isEqualTo(204)
        assertThat(write).isEqualTo(409)
        assertWiped()
    }

    @Test
    fun `a settings save queued behind a wipe answers 409, not 500, and leaves nothing`() {
        consent()

        val (wipe, write) = lockRace(::wipeCall) { put("/api/energy/settings", """{"threshold":30}""").andReturn().response.status }

        assertThat(wipe).isEqualTo(204)
        assertThat(write).describedAs("the consent is read under the lock, after the wipe committed").isEqualTo(409)
        assertWiped()
    }

    @Test
    fun `a category write queued behind a wipe answers 409 and leaves nothing`() {
        consent()

        val (wipe, write) = lockRace(::wipeCall) {
            post("/api/energy/categories", """{"name":"Wandelen","icon":"MUSIC"}""").andReturn().response.status
        }

        assertThat(wipe).isEqualTo(204)
        assertThat(write).isEqualTo(409)
        assertWiped()
    }

    @Test
    fun `no category name, level, answer or minute count is in a log line, not on success and not on a refusal`() {
        val logger = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        // DEBUG for our own code. Not for the root: Spring MVC at DEBUG prints the request body, which is the framework's, off in production (ADR 0034 2.4).
        val ours = LoggerFactory.getLogger("dev.opencoach") as Logger
        val previousOurs = ours.level
        ours.level = Level.DEBUG
        // INFO as in production: a class with `logging.level.org.springframework.web=DEBUG` that ran earlier in this JVM leaves it at DEBUG
        val springWeb = LoggerFactory.getLogger("org.springframework.web") as Logger
        val previousSpringWeb = springWeb.level
        springWeb.level = Level.INFO
        logger.addAppender(appender)
        val id = UUID.randomUUID()
        try {
            ours.debug("canary")
            put("/api/energy/moments/$id", momentJson(minutes = 77)).andExpect { status { isConflict() } }
            consent()
            val own = createCategory("Geheimnaam", "MUSIC")
            post("/api/energy/categories", """{"name":"Geheimnaam","icon":"MUSIC"}""").andExpect { status { isConflict() } }
            post("/api/energy/categories", """{"name":"Geheim\nnaam2","icon":"MUSIC"}""").andExpect { status { isBadRequest() } }
            put("/api/energy/categories/$own", """{"name":"Geheimnaam3","icon":"BOOK"}""").andExpect { status { isOk() } }
            put("/api/energy/moments/$id", momentJson(category = null, own = own, minutes = 77)).andExpect { status { isOk() } }
            put("/api/energy/moments/$id", momentJson(category = null, own = own, minutes = 777)).andExpect { status { isBadRequest() } }
            put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":4,"MIND_CLEAR":3},"overLimit":true}""").andExpect { status { isOk() } }
            put("/api/energy/batteries/$d5", """{"answers":{"BODY_STRENGTH":9},"overLimit":true}""").andExpect { status { isBadRequest() } }
            put("/api/energy/batteries/$d5", """{"answers":{"BODY_WALK":1}}""").andExpect { status { isBadRequest() } }
            get("/api/energy/categories").andExpect { status { isOk() } }
            delete("/api/energy/categories/$own").andExpect { status { isNoContent() } }
            delete("/api/energy/moments/$id").andExpect { status { isNoContent() } }
            delete("/api/energy/check/$d5").andExpect { status { isGone() } }
        } finally {
            logger.detachAppender(appender)
            ours.level = previousOurs
            springWeb.level = previousSpringWeb
        }

        assertThat(appender.list.map { it.formattedMessage }).describedAs("the capture works at DEBUG (canary)").contains("canary")
        assertThat(appender.list.map { it.formattedMessage }.filter { it != "canary" }).describedAs("our code logs nothing on these paths").isEmpty()
        val text = appender.list.joinToString("\n") { "${it.formattedMessage} ${it.throwableProxy?.message.orEmpty()}" }
        assertThat(text).doesNotContain("Geheim", "MUSIC", "overLimit", "VISIT", "level", "minutes")
        assertThat(text).doesNotContainPattern("\\b77\\b").doesNotContainPattern("\\b777\\b")
        assertThat(CategoriesResponse(listOf("VISIT"), listOf(OwnCategoryResponse(1, "Geheimnaam", "MUSIC")), 5).toString()).doesNotContain("Geheimnaam", "MUSIC")
        assertThat(OwnCategoryResponse(1, "Geheimnaam", "MUSIC").toString()).doesNotContain("Geheimnaam", "MUSIC")
        assertThat(EnergyMomentResponse("x", "VISIT", null, NOW, 77, d5, true).toString()).doesNotContain("VISIT", "77", d5, "true")
        val day = BatteryDay.of(java.time.LocalDate.parse(d5), StoredBatteryDay(true, NOW, mapOf(BatteryItem.BODY_STRENGTH to 4)), true)
        assertThat(day.toResponse().toString()).doesNotContain("BODY", "4", "true")
        assertThat(day.toResponse().items.first().toString()).doesNotContain("BODY", "4")
        assertThat(text).doesNotContain("BODY_", "MIND_", "FEELING_")
    }
}

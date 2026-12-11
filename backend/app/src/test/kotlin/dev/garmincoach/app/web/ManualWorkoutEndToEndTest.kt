package dev.garmincoach.app.web

import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.TOKEN_PATH
import dev.garmincoach.app.support.truncateData
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncRunStatus
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.patch
import tools.jackson.databind.json.JsonMapper
import java.time.Instant

/**
 * ADR 0033 sections 5.5 and 9 on real Postgres: `POST/PUT/DELETE/GET /api/workouts/manual` for a person without a key (validation per field and the
 * check order, another user's id, the plan row and occurrence links with their revert on delete), the feeds into the Verloop weeks, and invariant I7
 * (Garmin data stays Garmin's: a sync never touches the manual tables, no write method reaches the Garmin stub). The clock stands on Saturday 2026-12-05.
 */
class ManualWorkoutEndToEndTest : OnboardingWebTestBase() {

    @Autowired lateinit var syncService: SyncService
    @Autowired lateinit var contexts: dev.garmincoach.core.planner.PlannerContexts
    @Autowired lateinit var coachReads: dev.garmincoach.core.planner.CoachReads

    private val mapper = JsonMapper.builder().build()

    @BeforeEach
    fun cleanManualWorld() {
        db.truncateData(listOf("manual_workout", "week_plan", "plan_override", "activity_feel", "coach_proposal"))
        db.execute("DELETE FROM user_onboarding")
        db.execute("DELETE FROM user_functions")
    }

    private fun delete(path: String): ResultActionsDsl = mvc.delete(path) { header("Origin", ALLOWED_ORIGIN) }

    private fun patchStatus(path: String, status: String): ResultActionsDsl = mvc.patch(path) {
        header("Origin", ALLOWED_ORIGIN)
        contentType = MediaType.APPLICATION_JSON
        content = """{"status":"$status"}"""
    }

    private fun run(date: String = "2026-12-05", extra: String = "") =
        """{"date":"$date","kind":"RUN","title":null,"minutes":35,"intensity":"NORMAL","distanceKm":5.2$extra}"""

    private fun created(body: String): Long =
        mapper.readTree(body(post("/api/workouts/manual", body).andExpect { status { isCreated() } })).get("id").asLong()

    private fun count(): Int = count("manual_workout")

    private fun items(node: tools.jackson.databind.JsonNode): List<tools.jackson.databind.JsonNode> = node.values().toList()

    private fun otherUser(): Long {
        db.update("INSERT INTO app_user (username, password_hash, role, created_at) VALUES ('o2c-other', '!', 'USER', now()) ON CONFLICT DO NOTHING")
        return checkNotNull(db.queryForObject("SELECT id FROM app_user WHERE username = 'o2c-other'", Long::class.java))
    }

    // ------------------------------------------------------------------------------------------------ plan data

    /** An ACCEPTED plan of the week of 30 Nov with Thu RUN (101), Fri STRENGTH that was moved (102) and Sat WALK (103). */
    private fun acceptedPlan() {
        val planId = checkNotNull(
            db.queryForObject(
                "INSERT INTO week_plan (user_id, week_start, status, source, created_at, updated_at, accepted_at) " +
                    "VALUES (?, '2026-11-30', 'ACCEPTED', 'FALLBACK', now(), now(), now()) RETURNING id",
                Long::class.java, owner,
            ),
        )
        item(planId, 101, "2026-12-03", "RUN", "PLANNED", moved = false)
        item(planId, 102, "2026-12-04", "STRENGTH", "MOVED", moved = true)
        item(planId, 103, "2026-12-05", "WALK", "PLANNED", moved = false)
    }

    private fun item(planId: Long, id: Long, date: String, kind: String, status: String, moved: Boolean, user: Long = owner) = db.update(
        "INSERT INTO planned_workout (user_id, id, plan_id, plan_date, kind, title, intensity, start_time, minutes, status, moved) " +
            "VALUES (?, ?, ?, ?::date, ?, ?, 'NORMAL', '18:00', 40, ?, ?)",
        user, id, planId, date, kind, kind, status, moved,
    )

    private fun statusOf(id: Long): String = checkNotNull(db.queryForObject("SELECT status FROM planned_workout WHERE id = ?", String::class.java, id))

    private fun extra(date: String): Long = checkNotNull(
        db.queryForObject(
            "INSERT INTO plan_override (user_id, on_date, kind, status, session, created_at) VALUES (?, ?::date, 'EXTRA', 'PLANNED', " +
                "'{\"kind\":\"RUN\",\"title\":\"Rondje\",\"intensity\":\"NORMAL\",\"start\":\"18:00\",\"minutes\":40}'::jsonb, now()) RETURNING id",
            Long::class.java, owner, date,
        ),
    )

    private fun overrideStatus(id: Long): String = checkNotNull(db.queryForObject("SELECT status FROM plan_override WHERE id = ?", String::class.java, id))

    private fun occurrenceNumber(id: Long): Long = -(1_000_000_000_000L + id)

    // ------------------------------------------------------------------------------------------------ the endpoints

    @Test
    fun `POST stores the workout, answers 201 with the ADR shape and GET lists newest first, the contract fixture`() {
        acceptedPlan()
        created("""{"date":"2026-12-04","kind":"STRENGTH","title":"Beenendag","minutes":45,"intensity":"HARD","distanceKm":null,"planItem":null}""")
        post("/api/workouts/manual", run(extra = ""","planItem":103""").replace("RUN", "WALK")).andExpect {
            status { isCreated() }
            jsonPath("$.id") { value(2) }
            jsonPath("$.planItem") { value(103) }
            jsonPath("$.createdAt") { value("2026-12-05T09:14:03Z") }
        }
        created(run())

        val json = body(get("/api/workouts/manual").andExpect { status { isOk() } })

        assertFixture("manual-workouts-list.json", json)
        val rows = items(mapper.readTree(json).get("workouts"))
        assertThat(rows.map { it.get("id").asLong() }).describedAs("newest first: date, then id").containsExactly(3L, 2L, 1L)
        assertThat(rows.first().get("title").isNull).isTrue()
        assertThat(rows.last().get("title").asString()).isEqualTo("Beenendag")
    }

    @Test
    fun `PUT changes the fields and ignores planItem, and an unknown id is 404 MANUAL_WORKOUT_NOT_FOUND`() {
        acceptedPlan()
        val id = created(run("2026-12-03", extra = ""","planItem":101"""))

        put("/api/workouts/manual/$id", """{"date":"2026-12-03","kind":"CYCLING","title":"Fiets","minutes":90,"intensity":"EASY","distanceKm":30.25,"planItem":103}""").andExpect {
            status { isOk() }
            jsonPath("$.kind") { value("CYCLING") }
            jsonPath("$.minutes") { value(90) }
            jsonPath("$.distanceKm") { value(30.25) }
            jsonPath("$.planItem") { value(101) }
        }

        assertThat(statusOf(103)).describedAs("the planItem of an edit is ignored").isEqualTo("PLANNED")
        assertThat(statusOf(101)).describedAs("E27: an edit of the same date keeps the link and the item DONE").isEqualTo("DONE")
        put("/api/workouts/manual/9999", run()).andExpect { status { isNotFound() }; jsonPath("$.code") { value("MANUAL_WORKOUT_NOT_FOUND") } }
        delete("/api/workouts/manual/9999").andExpect { status { isNotFound() }; jsonPath("$.code") { value("MANUAL_WORKOUT_NOT_FOUND") } }
    }

    @Test
    fun `every field is validated and the 400 names it, and nothing is stored`() {
        val cases = listOf(
            "date" to """{"date":"2026-12-06","kind":"RUN","minutes":35,"intensity":"NORMAL"}""",
            "date" to """{"date":"2026-11-03","kind":"RUN","minutes":35,"intensity":"NORMAL"}""",
            "date" to """{"date":"gisteren","kind":"RUN","minutes":35,"intensity":"NORMAL"}""",
            "date" to """{"kind":"RUN","minutes":35,"intensity":"NORMAL"}""",
            "kind" to """{"date":"2026-12-05","kind":"REST","minutes":35,"intensity":"NORMAL"}""",
            "kind" to """{"date":"2026-12-05","minutes":35,"intensity":"NORMAL"}""",
            "minutes" to """{"date":"2026-12-05","kind":"RUN","minutes":0,"intensity":"NORMAL"}""",
            "minutes" to """{"date":"2026-12-05","kind":"RUN","minutes":601,"intensity":"NORMAL"}""",
            "minutes" to """{"date":"2026-12-05","kind":"RUN","minutes":"35","intensity":"NORMAL"}""",
            "minutes" to """{"date":"2026-12-05","kind":"RUN","minutes":35.5,"intensity":"NORMAL"}""",
            "intensity" to """{"date":"2026-12-05","kind":"RUN","minutes":35,"intensity":"REST"}""",
            "intensity" to """{"date":"2026-12-05","kind":"RUN","minutes":35}""",
            "distanceKm" to """{"date":"2026-12-05","kind":"RUN","minutes":35,"intensity":"NORMAL","distanceKm":0.05}""",
            "distanceKm" to """{"date":"2026-12-05","kind":"RUN","minutes":35,"intensity":"NORMAL","distanceKm":300.1}""",
            "distanceKm" to """{"date":"2026-12-05","kind":"STRENGTH","minutes":35,"intensity":"NORMAL","distanceKm":3}""",
            "title" to """{"date":"2026-12-05","kind":"RUN","minutes":35,"intensity":"NORMAL","title":"${"x".repeat(61)}"}""",
            "title" to """{"date":"2026-12-05","kind":"RUN","minutes":35,"intensity":"NORMAL","title":"a\u0007b"}""",
            "planItem" to """{"date":"2026-12-05","kind":"RUN","minutes":35,"intensity":"NORMAL","planItem":424242}""",
            "planItem" to """{"date":"2026-12-05","kind":"RUN","minutes":35,"intensity":"NORMAL","planItem":"x"}""",
        )
        for ((field, body) in cases) {
            post("/api/workouts/manual", body).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("WORKOUT_INVALID") }
                jsonPath("$.field") { value(field) }
            }
        }
        assertThat(count()).isZero()
    }

    @Test
    fun `the limits themselves are accepted and a title is trimmed`() {
        post("/api/workouts/manual", """{"date":"2026-11-04","kind":"SWIM","minutes":1,"intensity":"EASY","distanceKm":0.1,"title":"  Zwemmen "}""")
            .andExpect { status { isCreated() }; jsonPath("$.title") { value("Zwemmen") } }
        post("/api/workouts/manual", """{"date":"2026-12-05","kind":"RUN","minutes":600,"intensity":"HARD","distanceKm":300}""").andExpect { status { isCreated() } }
        assertThat(count()).isEqualTo(2)
    }

    @Test
    fun `a body that is not a JSON object is a 400 before anything else`() {
        post("/api/workouts/manual", "[1]").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_PARAMETER") } }
        post("/api/workouts/manual", "not json").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_FORMAT") } }
        put("/api/workouts/manual/1", "\"x\"").andExpect { status { isBadRequest() } }
        put("/api/workouts/manual/abc", run()).andExpect { status { isBadRequest() } }
        assertThat(count()).isZero()
    }

    // ------------------------------------------------------------------------------------------------ the mode

    @Test
    fun `create and edit are 409 GARMIN_CONNECTED while a key is stored, whatever the body, and delete still works`() {
        val id = created(run())
        storeKey()

        post("/api/workouts/manual", run()).andExpect { status { isConflict() }; jsonPath("$.code") { value("GARMIN_CONNECTED") } }
        post("/api/workouts/manual", """{"kind":"REST"}""").andExpect { status { isConflict() }; jsonPath("$.code") { value("GARMIN_CONNECTED") } }
        put("/api/workouts/manual/$id", run()).andExpect { status { isConflict() }; jsonPath("$.code") { value("GARMIN_CONNECTED") } }
        put("/api/workouts/manual/9999", """{"kind":"REST"}""").andExpect { status { isConflict() } }
        assertThat(count()).isEqualTo(1)

        get("/api/workouts/manual").andExpect { status { isOk() }; jsonPath("$.workouts.length()") { value(1) } }
        delete("/api/workouts/manual/$id").andExpect { status { isNoContent() } }
        assertThat(count()).isZero()
    }

    // ------------------------------------------------------------------------------------------------ another user

    @Test
    fun `another user's workout is 404 for edit and delete and never in the list or in a plan link`() {
        val other = otherUser()
        db.update(
            "INSERT INTO manual_workout (user_id, workout_date, kind, title, minutes, intensity, created_at, updated_at) " +
                "VALUES (?, '2026-12-04', 'RUN', 'B-secret-title', 30, 'EASY', now(), now())",
            other,
        )
        val theirs = checkNotNull(db.queryForObject("SELECT id FROM manual_workout WHERE user_id = ?", Long::class.java, other))

        put("/api/workouts/manual/$theirs", run()).andExpect { status { isNotFound() }; jsonPath("$.code") { value("MANUAL_WORKOUT_NOT_FOUND") } }
        delete("/api/workouts/manual/$theirs").andExpect { status { isNotFound() } }
        val list = body(get("/api/workouts/manual").andExpect { status { isOk() } })

        assertThat(list).doesNotContain("B-secret-title")
        assertThat(count()).describedAs("their row is untouched").isEqualTo(1)
        // and a plan item of theirs is no valid planItem for me
        val planId = checkNotNull(
            db.queryForObject(
                "INSERT INTO week_plan (user_id, week_start, status, source, created_at, updated_at, accepted_at) VALUES (?, '2026-11-30', 'ACCEPTED', 'FALLBACK', now(), now(), now()) RETURNING id",
                Long::class.java, other,
            ),
        )
        item(planId, 201, "2026-12-05", "WALK", "PLANNED", moved = false, user = other)
        post("/api/workouts/manual", run(extra = ""","planItem":201""")).andExpect { status { isBadRequest() }; jsonPath("$.field") { value("planItem") } }
        assertThat(statusOf(201)).isEqualTo("PLANNED")
    }

    @Test
    fun `GET api workouts by id never resolves a manual id`() {
        val id = created(run())

        get("/api/workouts/$id").andExpect { status { isNotFound() }; jsonPath("$.code") { value("WORKOUT_NOT_FOUND") } }
    }

    // ------------------------------------------------------------------------------------------------ the plan row link

    @Test
    fun `entered from a plan row, the workout sets that row DONE by hand and stores the link, and other rows stay`() {
        acceptedPlan()

        created(run("2026-12-03", extra = ""","planItem":101"""))

        assertThat(statusOf(101)).isEqualTo("DONE")
        assertThat(db.queryForObject("SELECT status_manual FROM planned_workout WHERE id = 101", Boolean::class.java)).isTrue()
        assertThat(statusOf(103)).isEqualTo("PLANNED")
        assertThat(db.queryForObject("SELECT plan_item FROM manual_workout", Long::class.java)).isEqualTo(101L)
    }

    @Test
    fun `when the insert fails after the plan row was set DONE, the transaction rolls back and the row stays PLANNED`() {
        acceptedPlan()
        // A constraint only this test adds: the insert of a 37-minute workout fails in the database, after markDone already ran.
        db.execute("ALTER TABLE manual_workout ADD CONSTRAINT o2fix_reject_37 CHECK (minutes <> 37)")
        try {
            post("/api/workouts/manual", run("2026-12-03", extra = ""","planItem":101""").replace("\"minutes\":35", "\"minutes\":37"))
                .andExpect { status { isInternalServerError() } }
        } finally {
            db.execute("ALTER TABLE manual_workout DROP CONSTRAINT o2fix_reject_37")
        }

        assertThat(statusOf(101)).isEqualTo("PLANNED")
        assertThat(db.queryForObject("SELECT status_manual FROM planned_workout WHERE id = 101", Boolean::class.java)).isFalse()
        assertThat(count()).isZero()
        // and the same request without the failure goes through
        created(run("2026-12-03", extra = ""","planItem":101"""))
        assertThat(statusOf(101)).isEqualTo("DONE")
    }

    @Test
    fun `when the insert fails after an occurrence was set DONE, the occurrence stays PLANNED`() {
        val id = extra("2026-12-05")
        db.execute("ALTER TABLE manual_workout ADD CONSTRAINT o2fix_reject_37 CHECK (minutes <> 37)")
        try {
            post("/api/workouts/manual", run("2026-12-05", extra = ""","planItem":${occurrenceNumber(id)}""").replace("\"minutes\":35", "\"minutes\":37"))
                .andExpect { status { isInternalServerError() } }
        } finally {
            db.execute("ALTER TABLE manual_workout DROP CONSTRAINT o2fix_reject_37")
        }

        assertThat(overrideStatus(id)).isEqualTo("PLANNED")
        assertThat(count()).isZero()
    }

    @Test
    fun `a workout without planItem marks nothing DONE, even on a day with a matching item`() {
        acceptedPlan()

        created(run("2026-12-03"))

        assertThat(statusOf(101)).isEqualTo("PLANNED")
    }

    @Test
    fun `a plan item of another date or that is not open is refused as planItem and the item and the table stay unchanged`() {
        acceptedPlan()
        post("/api/workouts/manual", run("2026-12-05", extra = ""","planItem":101""")).andExpect { status { isBadRequest() }; jsonPath("$.field") { value("planItem") } }
        created(run("2026-12-03", extra = ""","planItem":101"""))

        post("/api/workouts/manual", run("2026-12-03", extra = ""","planItem":101""")).andExpect { status { isBadRequest() }; jsonPath("$.field") { value("planItem") } }

        assertThat(count()).isEqualTo(1)
        assertThat(statusOf(101)).isEqualTo("DONE")
    }

    @Test
    fun `a plan item of a draft or an archived plan is refused`() {
        acceptedPlan()
        db.update("UPDATE week_plan SET status = 'ARCHIVED'")

        post("/api/workouts/manual", run("2026-12-03", extra = ""","planItem":101""")).andExpect { status { isBadRequest() }; jsonPath("$.field") { value("planItem") } }

        assertThat(statusOf(101)).isEqualTo("PLANNED")
        assertThat(count()).isZero()
    }

    @Test
    fun `deleting the workout returns a still DONE row to PLANNED, and a moved one to MOVED`() {
        acceptedPlan()
        val a = created(run("2026-12-03", extra = ""","planItem":101"""))
        val b = created(run("2026-12-04", extra = ""","planItem":102"""))
        assertThat(statusOf(101)).isEqualTo("DONE")
        assertThat(statusOf(102)).isEqualTo("DONE")

        delete("/api/workouts/manual/$a").andExpect { status { isNoContent() } }
        delete("/api/workouts/manual/$b").andExpect { status { isNoContent() } }

        assertThat(statusOf(101)).isEqualTo("PLANNED")
        assertThat(statusOf(102)).describedAs("a moved item comes back as MOVED").isEqualTo("MOVED")
        assertThat(count()).isZero()
    }

    @Test
    fun `deleting the workout leaves a row the person re-planned or skipped since alone`() {
        acceptedPlan()
        val a = created(run("2026-12-03", extra = ""","planItem":101"""))
        val b = created(run("2026-12-05", extra = ""","planItem":103"""))
        patchStatus("/api/week/workouts/101", "SKIPPED").andExpect { status { isOk() } }
        patchStatus("/api/week/workouts/103", "PLANNED").andExpect { status { isOk() } }

        delete("/api/workouts/manual/$a").andExpect { status { isNoContent() } }
        delete("/api/workouts/manual/$b").andExpect { status { isNoContent() } }

        assertThat(statusOf(101)).describedAs("skipped stays skipped").isEqualTo("SKIPPED")
        assertThat(statusOf(103)).isEqualTo("PLANNED")
    }

    // ------------------------------------------------------------------------------------------------ editing a linked workout (ADR 0033 E27)

    @Test
    fun `a PUT that changes the date unlinks and returns the plan row to PLANNED, a moved one to MOVED, in the same request`() {
        acceptedPlan()
        val a = created(run("2026-12-03", extra = ""","planItem":101"""))
        val b = created(run("2026-12-04", extra = ""","planItem":102"""))

        put("/api/workouts/manual/$a", run("2026-12-02")).andExpect { status { isOk() }; jsonPath("$.planItem") { value(null) } }
        put("/api/workouts/manual/$b", run("2026-12-05")).andExpect { status { isOk() }; jsonPath("$.planItem") { value(null) } }

        assertThat(statusOf(101)).isEqualTo("PLANNED")
        assertThat(statusOf(102)).isEqualTo("MOVED")
        assertThat(db.queryForList("SELECT plan_item FROM manual_workout", Long::class.java)).containsOnlyNulls()
    }

    @Test
    fun `a PUT that changes the date of an occurrence link returns the occurrence to PLANNED, unless it was re-planned since`() {
        val first = extra("2026-12-05")
        val second = extra("2026-12-04")
        val a = created(run("2026-12-05", extra = ""","planItem":${occurrenceNumber(first)}"""))
        val b = created(run("2026-12-04", extra = ""","planItem":${occurrenceNumber(second)}"""))
        patchStatus("/api/week/occurrences/ov:$second", "SKIPPED").andExpect { status { isOk() } }

        put("/api/workouts/manual/$a", run("2026-12-03")).andExpect { status { isOk() } }
        put("/api/workouts/manual/$b", run("2026-12-03")).andExpect { status { isOk() } }

        assertThat(overrideStatus(first)).isEqualTo("PLANNED")
        assertThat(overrideStatus(second)).describedAs("skipped since: left alone").isEqualTo("SKIPPED")
    }

    @Test
    fun `a PUT that changes only the kind keeps the link and the row DONE`() {
        acceptedPlan()
        val id = created(run("2026-12-03", extra = ""","planItem":101"""))

        put("/api/workouts/manual/$id", run("2026-12-03").replace("RUN", "WALK")).andExpect { status { isOk() }; jsonPath("$.planItem") { value(101) } }

        assertThat(statusOf(101)).isEqualTo("DONE")
    }

    @Test
    fun `deleting a linked workout whose plan is gone still deletes it`() {
        acceptedPlan()
        val id = created(run("2026-12-03", extra = ""","planItem":101"""))
        db.update("DELETE FROM week_plan")

        delete("/api/workouts/manual/$id").andExpect { status { isNoContent() } }

        assertThat(count()).isZero()
    }

    // ------------------------------------------------------------------------------------------------ the occurrence link

    @Test
    fun `entered from an occurrence item, the workout sets that occurrence DONE, and delete returns it to PLANNED unless it was re-planned`() {
        val first = extra("2026-12-05")
        val second = extra("2026-12-04")
        val a = created(run("2026-12-05", extra = ""","planItem":${occurrenceNumber(first)}"""))
        val b = created(run("2026-12-04", extra = ""","planItem":${occurrenceNumber(second)}"""))
        assertThat(overrideStatus(first)).isEqualTo("DONE")
        assertThat(overrideStatus(second)).isEqualTo("DONE")
        patchStatus("/api/week/occurrences/ov:$second", "SKIPPED").andExpect { status { isOk() } }

        delete("/api/workouts/manual/$a").andExpect { status { isNoContent() } }
        delete("/api/workouts/manual/$b").andExpect { status { isNoContent() } }

        assertThat(overrideStatus(first)).isEqualTo("PLANNED")
        assertThat(overrideStatus(second)).describedAs("skipped since: left alone").isEqualTo("SKIPPED")
    }

    @Test
    fun `an occurrence of another date is refused as planItem`() {
        val id = extra("2026-12-05")

        post("/api/workouts/manual", run("2026-12-04", extra = ""","planItem":${occurrenceNumber(id)}""")).andExpect { status { isBadRequest() }; jsonPath("$.field") { value("planItem") } }

        assertThat(overrideStatus(id)).isEqualTo("PLANNED")
    }

    // ------------------------------------------------------------------------------------------------ the feeds

    @Test
    fun `a manual run counts in the Verloop week as one session with its distance and no load, the contract fixture`() {
        created(run("2026-12-04"))
        created("""{"date":"2026-12-05","kind":"STRENGTH","title":"Boven","minutes":45,"intensity":"HARD"}""")

        val json = body(get("/api/status").andExpect { status { isOk() } })

        val week = mapper.readTree(json).get("weeks").last()
        assertThat(week.get("from").asString()).isEqualTo("2026-11-30")
        assertFixture("verloop-week-manual-run.json", week.toString())
        assertThat(json).describedAs("the title is not part of the status").doesNotContain("Boven")
        val sports = items(week.get("sports"))
        assertThat(sports.map { it.get("typeKey").asString() }).containsExactlyInAnyOrder("running", "strength_training")
        val running = sports.first { it.get("typeKey").asString() == "running" }
        assertThat(running.get("sessions").asInt()).isEqualTo(1)
        assertThat(running.get("distanceMeters").asInt()).isEqualTo(5200)
        assertThat(running.get("load").isNull).isTrue()
    }

    @Test
    fun `a manual workout changes neither the training load nor the week verdict`() {
        val before = body(get("/api/status").andExpect { status { isOk() } })

        created(run("2026-12-04"))
        created(run("2026-12-05"))
        val after = body(get("/api/status").andExpect { status { isOk() } })

        val b = mapper.readTree(before)
        val a = mapper.readTree(after)
        assertThat(a.path("verdict").toString()).describedAs("the week verdict and the call").isEqualTo(b.path("verdict").toString())
        assertThat(a.path("performing").toString()).isEqualTo(b.path("performing").toString())
        assertThat(a.path("effectOfTheDay").toString()).isEqualTo(b.path("effectOfTheDay").toString())
        assertThat(items(a.path("weeks")).map { it.path("fitness").toString() }).isEqualTo(items(b.path("weeks")).map { it.path("fitness").toString() })
        assertThat(items(a.path("weeks")).flatMap { w -> items(w.path("sports")).map { it.path("load").toString() } }).allMatch { it == "null" }
    }

    @Test
    fun `the wired coach sees the manual workout in its history and in get_activities, as MANUAL, without the title`() {
        created("""{"date":"2026-12-04","kind":"SWIM","title":"zwem-titel-geheim","minutes":30,"intensity":"EASY","distanceKm":1.2}""")
        val userId = UserId(owner)

        val json = UserScope.run(owner) { contexts.context(userId, java.time.LocalDate.parse("2026-11-30"), dev.garmincoach.core.planner.CoachProfile()).toJson() }
        val rows = UserScope.run(owner) { coachReads.activities(userId, java.time.LocalDate.parse("2026-12-01"), java.time.LocalDate.parse("2026-12-05")) }

        assertThat(json).contains("\"type\":\"lap_swimming\"", "\"source\":\"MANUAL\"", "\"intensity\":\"EASY\"").doesNotContain("zwem-titel-geheim")
        assertThat(rows.single()).containsEntry("source", "MANUAL").containsEntry("kind", "lap_swimming").doesNotContainKeys("id", "load", "title")
    }

    // ------------------------------------------------------------------------------------------------ I7

    @Test
    fun `I7 a sync never writes the manual tables and no write method reaches Garmin, and a manual workout is never sent`() {
        created(run("2026-11-16", extra = "").replace("\"title\":null", "\"title\":\"geheime-eigen-titel\""))
        db.update("INSERT INTO manual_weigh_in (user_id, calendar_date, weight_kg, entered_at) VALUES (?, '2026-11-16', 81.4, now())", owner)
        val workoutsBefore = db.queryForList("SELECT * FROM manual_workout ORDER BY id").toString()
        val weighInsBefore = db.queryForList("SELECT * FROM manual_weigh_in ORDER BY calendar_date").toString()
        val activitiesBefore = count("activity")
        storeKey()
        garmin.resetRequests()
        (clock as dev.garmincoach.app.support.MutableClock).now = Instant.parse("2026-11-17T12:00:30Z")

        val outcome = UserScope.run(owner) { syncService.run(UserId(owner), SyncTrigger.MANUAL) }

        assertThat((outcome as SyncOutcome.Completed).run.status).isEqualTo(SyncRunStatus.SUCCEEDED)
        assertThat(count("activity")).describedAs("the sync really ran and wrote Garmin's own tables").isGreaterThan(activitiesBefore)
        assertThat(db.queryForList("SELECT * FROM manual_workout ORDER BY id").toString()).isEqualTo(workoutsBefore)
        assertThat(db.queryForList("SELECT * FROM manual_weigh_in ORDER BY calendar_date").toString()).isEqualTo(weighInsBefore)
        val sent = garmin.allServeEvents.map { it.request }
        assertThat(sent).isNotEmpty()
        assertThat(sent.filter { it.method.toString() !in setOf("GET", "POST") }).describedAs("no PUT, PATCH or DELETE reaches Garmin").isEmpty()
        assertThat(sent.filter { it.method.toString() == "POST" }.map { it.url }).describedAs("the only POST is the token exchange").allMatch { it.startsWith(TOKEN_PATH) }
        assertThat(sent.joinToString { it.url + it.bodyAsString }).doesNotContain("geheime-eigen-titel").doesNotContain("81.4")
        assertThat(db.queryForObject("SELECT count(*) FROM activity WHERE activity::text LIKE '%geheime-eigen-titel%'", Int::class.java)).isZero()
    }

    @Test
    fun `a manual workout is never an activity row`() {
        created(run())

        assertThat(count("activity")).isZero()
    }
}

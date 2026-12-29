package dev.opencoach.app.web

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.scope.UserScope
import dev.opencoach.core.chat.CoachReads
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.sql.DriverManager
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ADR 0034 section 20 on real Postgres: a question about a moment that stands out is found and stored only when the screen is opened, it is the same one at
 * every read and on every device, an answer is never lost, an undo names what it undoes, the diary follows without a row of its own changing, and a log or a
 * medication "yes" that commits while the read waits for the lock counts. Isolation between users is in `CrossUserIsolationTest`.
 */
class EnergyQuestionsEndToEndTest : EnergyQuestionWebTestBase() {

    @Autowired private lateinit var coachReads: CoachReads

    // ------------------------------------------------------------------------------------------------ finding and handing out

    @Test
    fun `a poll and the read of an older client store nothing, the opened screen stores two questions`() {
        world()

        for (query in listOf("", "?date=$D", "?questions=", "?questions=NEW", "?questions=true")) assertThat(questionsIn(day(query))).describedAs("GET /day$query").isEmpty()
        assertThat(count("energy_question")).isZero()

        val asked = opened()

        assertThat(asked.map { it.copy(id = "") }).containsExactly(
            Question("", "NAP", NAP_START, NAP_END, null, null), Question("", "DOWN", FALL_START, FALL_END, 52, 43),
        )
        assertThat(count("energy_question")).isEqualTo(2)
        assertThat(polled()).describedAs("a poll hands out what is stored").isEqualTo(asked)
        assertThat(day()).contains("\"questions\":[{\"id\":\"${asked[0].id}\",\"kind\":\"NAP\",\"start\":\"$NAP_START\",\"end\":\"$NAP_END\",\"before\":null,\"after\":null},")
    }

    @Test
    fun `opened again it is the same question with the same id and the same levels, also after stronger and newer data came`() {
        world()
        val asked = opened()

        clockAt("2026-12-07T15:40:00Z")
        reportPoint(D, "11:00", 88)
        curve(D, "13:45", "15:30") { if (it <= "13:45") 43 else if (it <= "14:00") 30 else 12 }

        assertThat(opened()).isEqualTo(asked)
        assertThat(polled()).isEqualTo(asked)
        assertThat(count("energy_question")).describedAs("at most two a day, whatever comes").isEqualTo(2)
    }

    @Test
    fun `yesterday is asked about when its page is opened, an older date never`() {
        world(D.minusDays(1), until = "23:45")

        assertThat(opened("&date=2026-12-06").map { it.kind }).containsExactly("NAP", "DOWN")
        assertThat(questionsIn(day("?date=2026-12-06"))).hasSize(2)
        clockAt("2026-12-08T10:00:00Z")
        assertThat(opened("&date=2026-12-06")).isEmpty()
        assertThat(count("energy_question")).isEqualTo(2)
    }

    @Test
    fun `with the switch off nothing is found or handed out, and on again the stored questions are back`() {
        world()
        put("/api/energy/settings", """{"questions":false}""").andExpect { status { isOk() } }
        assertThat(opened()).isEmpty()
        assertThat(count("energy_question")).isZero()

        put("/api/energy/settings", """{"questions":true}""").andExpect { status { isOk() } }
        val asked = opened()
        put("/api/energy/settings", """{"questions":false}""").andExpect { status { isOk() } }
        assertThat(polled()).isEmpty()
        put("/api/energy/settings", """{"questions":true}""").andExpect { status { isOk() } }
        assertThat(polled()).hasSize(2).isEqualTo(asked)
    }

    @Test
    fun `without a consent and without a Garmin nothing is found`() {
        world()
        db.update("DELETE FROM energy_settings")
        assertThat(day("?questions=new")).isEqualTo("""{"date":"2026-12-07","state":"CONSENT_MISSING","consentVersion":"energie-2"}""")
        assertThat(count("energy_question")).isZero()

        consent()
        java.nio.file.Files.delete(KEY_FILE)
        keys.keyChanged(UserId(owner))
        val noGarmin = day("?questions=new")
        assertThat(JsonPath.read<String>(noGarmin, "$.state")).isEqualTo("NO_GARMIN")
        assertThat(questionsIn(noGarmin)).isEmpty()
        assertThat(count("energy_question")).isZero()
    }

    // ------------------------------------------------------------------------------------------------ answers

    @Test
    fun `a second device answers after the first, both activities stay and the question is answered once`() {
        world()
        val fall = opened().of("DOWN")
        val (first, second) = listOf(UUID.randomUUID(), UUID.randomUUID())

        save(first, momentJson(FALL_START, fall.id)).andExpect {
            status { isOk() }
            jsonPath("$.asked") { value(true) }
        }
        assertThat(statusOf(fall.id)).isEqualTo("ANSWERED")
        assertThat(polled().map { it.kind }).containsExactly("NAP")
        save(second, momentJson("2026-12-07T11:05:00Z", fall.id, category = "THERAPY")).andExpect {
            status { isOk() }
            jsonPath("$.asked") { value(true) }
        }

        assertThat(statusOf(fall.id)).isEqualTo("ANSWERED")
        assertThat(JsonPath.read<List<Boolean>>(day(), "$.moments[*].asked")).containsExactly(true, true)
    }

    @Test
    fun `asked stays when a client that does not know the field edits the activity`() {
        world()
        val fall = opened().of("DOWN")
        val id = UUID.randomUUID()
        save(id, momentJson(FALL_START, fall.id)).andExpect { status { isOk() } }

        save(id, momentJson(FALL_START, minutes = 30)).andExpect {
            status { isOk() }
            jsonPath("$.asked") { value(true) }
            jsonPath("$.minutes") { value(30) }
        }
        save(id, """{"category":"NAP","ownCategory":null,"at":"$FALL_START","minutes":30,"question":null}""").andExpect { jsonPath("$.asked") { value(true) } }
        save(UUID.randomUUID(), momentJson("2026-12-07T13:00:00Z")).andExpect { jsonPath("$.asked") { value(false) } }

        assertThat(JsonPath.read<List<Boolean>>(day(), "$.moments[*].asked")).containsExactly(true, false)
        assertThat(statusOf(fall.id)).isEqualTo("ANSWERED")
    }

    @Test
    fun `an undo takes back only its own answer, in either order of the two devices`() {
        for (firstUndone in 0..1) {
            cleanBefore()
            world()
            val fall = opened().of("DOWN")
            val answers = listOf(UUID.randomUUID(), UUID.randomUUID())
            answers.forEach { save(it, momentJson(FALL_START, fall.id)).andExpect { status { isOk() } } }

            delete("/api/energy/moments/${answers[firstUndone]}?undo=true").andExpect { status { isNoContent() } }
            assertThat(statusOf(fall.id)).describedAs("the other device's answer still names it (order $firstUndone)").isEqualTo("ANSWERED")
            assertThat(count("energy_moment")).isEqualTo(1)
            assertThat(polled().map { it.kind }).containsExactly("NAP")

            delete("/api/energy/moments/${answers[1 - firstUndone]}?undo=true").andExpect { status { isNoContent() } }
            assertThat(statusOf(fall.id)).isEqualTo("OPEN")
            assertThat(polled().of("DOWN")).describedAs("the same question is back").isEqualTo(fall)
        }
    }

    @Test
    fun `nothing special on one device and an activity on the other, undone in both orders, never removes the other's answer`() {
        world()
        val fall = opened().of("DOWN")
        val answer = UUID.randomUUID()
        nothing(fall.id)
        assertThat(statusOf(fall.id)).isEqualTo("NOTHING")
        save(answer, momentJson(FALL_START, fall.id)).andExpect { status { isOk() } }
        assertThat(statusOf(fall.id)).describedAs("an activity answers from any status").isEqualTo("ANSWERED")

        // The activity first: back to what the other device had said. Then that one: open again.
        delete("/api/energy/moments/$answer?undo=true").andExpect { status { isNoContent() } }
        assertThat(statusOf(fall.id)).isEqualTo("NOTHING")
        undoNothing(fall.id)
        assertThat(statusOf(fall.id)).isEqualTo("OPEN")

        // The other order: taking "nothing" back leaves the activity's answer, and then the activity's undo opens it.
        nothing(fall.id)
        save(answer, momentJson(FALL_START, fall.id)).andExpect { status { isOk() } }
        undoNothing(fall.id)
        assertThat(statusOf(fall.id)).isEqualTo("ANSWERED")
        assertThat(count("energy_moment")).isEqualTo(1)
        delete("/api/energy/moments/$answer?undo=true").andExpect { status { isNoContent() } }
        assertThat(statusOf(fall.id)).isEqualTo("OPEN")

        // A plain delete later is no undo, and "nothing" on an answered question does nothing.
        save(answer, momentJson(FALL_START, fall.id)).andExpect { status { isOk() } }
        nothing(fall.id)
        assertThat(statusOf(fall.id)).isEqualTo("ANSWERED")
        delete("/api/energy/moments/$answer?undo=1").andExpect { status { isNoContent() } }
        assertThat(statusOf(fall.id)).isEqualTo("ANSWERED")
        assertThat(polled().map { it.kind }).containsExactly("NAP")
    }

    @Test
    fun `after a wipe the answer that was still open on a screen is saved, and so is one to an unknown question`() {
        world()
        val fall = opened().of("DOWN")
        delete("/api/energy").andExpect { status { isNoContent() } }
        assertThat(count("energy_question")).describedAs("the wipe takes the questions").isZero()
        consent()

        for (question in listOf(fall.id, UUID.randomUUID().toString())) {
            save(UUID.randomUUID(), momentJson(FALL_START, question)).andExpect {
                status { isOk() }
                jsonPath("$.asked") { value(true) }
            }
        }

        assertThat(count("energy_moment")).isEqualTo(2)
        assertThat(count("energy_question")).isZero()
        nothing(fall.id)
        undoNothing(fall.id)
        assertThat(count("energy_question")).isZero()
    }

    @Test
    fun `past midnight an answer is saved until two days later, only on the date of its question`() {
        world()
        val fall = opened().of("DOWN")
        clockAt("2026-12-09T00:10:00Z")

        fun refused(json: String) = save(UUID.randomUUID(), json).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("MOMENT_INVALID") }
            jsonPath("$.field") { value("at") }
        }
        refused(momentJson(FALL_START))
        refused(momentJson(FALL_START, UUID.randomUUID().toString()))
        refused(momentJson("2026-12-06T23:30:00Z", fall.id))
        assertThat(statusOf(fall.id)).isEqualTo("OPEN")
        save(UUID.randomUUID(), momentJson(FALL_START, fall.id)).andExpect {
            status { isOk() }
            jsonPath("$.asked") { value(true) }
            jsonPath("$.date") { value("2026-12-07") }
        }
        assertThat(statusOf(fall.id)).isEqualTo("ANSWERED")

        clockAt("2026-12-10T00:10:00Z")
        refused(momentJson(FALL_START, fall.id))
    }

    @Test
    fun `nothing special goes for today and yesterday, its undo until two days later`() {
        world()
        val (nap, fall) = opened()
        clockAt("2026-12-08T23:00:00Z")
        nothing(fall.id)
        assertThat(statusOf(fall.id)).isEqualTo("NOTHING")

        clockAt("2026-12-09T00:10:00Z")
        nothing(nap.id)
        assertThat(statusOf(nap.id)).describedAs("two days ago is too late to put one aside").isEqualTo("OPEN")
        undoNothing(fall.id)
        assertThat(statusOf(fall.id)).isEqualTo("OPEN")

        clockAt("2026-12-08T23:00:00Z")
        nothing(fall.id)
        clockAt("2026-12-10T00:10:00Z")
        undoNothing(fall.id)
        assertThat(statusOf(fall.id)).describedAs("three days ago is too late to undo").isEqualTo("NOTHING")
    }

    @Test
    fun `a bad id is 400 before the consent, then 409, then 204 for an unknown question, and a bad question is judged last`() {
        val unknown = UUID.randomUUID()
        for (id in listOf("abc", "$unknown-1")) {
            for (result in listOf(put("/api/energy/questions/$id/nothing", null), delete("/api/energy/questions/$id/nothing"))) {
                result.andExpect {
                    status { isBadRequest() }
                    jsonPath("$.code") { value("INVALID_PARAMETER") }
                }
            }
        }
        for (result in listOf(put("/api/energy/questions/$unknown/nothing", null), delete("/api/energy/questions/$unknown/nothing"))) {
            result.andExpect {
                status { isConflict() }
                jsonPath("$.code") { value("ENERGY_CONSENT_REQUIRED") }
            }
        }
        consent()
        put("/api/energy/questions/$unknown/nothing", "not json, and not read").andExpect { status { isNoContent() } }
        undoNothing(unknown.toString())
        assertThat(count("energy_question")).isZero()

        fun field(json: String, field: String) = save(UUID.randomUUID(), json).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("MOMENT_INVALID") }
            jsonPath("$.field") { value(field) }
        }
        field("""{"category":"VISIT","ownCategory":null,"at":"$FALL_START","minutes":0,"question":"abc"}""", "minutes")
        for (bad in listOf("\"abc\"", "7", "true", "{}", "\"\"")) field("""{"category":"VISIT","ownCategory":null,"at":"$FALL_START","minutes":10,"question":$bad}""", "question")
        assertThat(count("energy_moment")).isZero()
    }

    // ------------------------------------------------------------------------------------------------ the diary and the coach

    private val napMoment = "NAP-${Instant.parse(NAP_START).epochSecond}"
    private val stressMoment = "STRESS-${Instant.parse("2026-12-07T11:40:00Z").epochSecond}"

    private fun diary(): List<String> = JsonPath.read(body(get("/api/journal").andExpect { status { isOk() } }), "$.moments[*].id")

    private fun diaryRows(): List<String> = listOf("journal_entry", "journal_moment").flatMap { db.queryForList("SELECT to_jsonb(t)::text FROM $it t ORDER BY 1", String::class.java).filterNotNull() }

    @Test
    fun `one answer closes the diary moment too, no diary row changes, and an undo or a wipe lists it again`() {
        world()
        event(D, "STRESS", "11:40", 2700, -6) // 11:40-12:25: five minutes of it lie in the fall
        put("/api/journal/today/SAUNA", null).andExpect { status { isOk() } }
        put("/api/journal/today/ALCOHOL", null).andExpect { status { isOk() } }
        val rows = diaryRows()
        assertThat(rows).describedAs("diary rows that must not change").hasSize(2)
        assertThat(diary()).containsExactlyInAnyOrder(napMoment, stressMoment)

        val (nap, fall) = opened()
        assertThat(diary()).describedAs("an open question closes nothing").containsExactlyInAnyOrder(napMoment, stressMoment)
        nothing(nap.id)
        assertThat(diary()).containsExactly(stressMoment)
        val answer = UUID.randomUUID()
        save(answer, momentJson(FALL_START, fall.id)).andExpect { status { isOk() } }
        assertThat(diary()).describedAs("less than half of the stress moment lies inside the fall").containsExactly(stressMoment)
        delete("/api/energy/moments/$answer?undo=true").andExpect { status { isNoContent() } }
        undoNothing(nap.id)
        assertThat(diary()).containsExactlyInAnyOrder(napMoment, stressMoment)
        save(answer, momentJson(NAP_START, nap.id)).andExpect { status { isOk() } }
        assertThat(diary()).containsExactly(stressMoment)
        put("/api/energy/settings", """{"questions":false}""").andExpect { status { isOk() } }
        assertThat(diary()).describedAs("the switch does not matter: answered is answered").containsExactly(stressMoment)
        delete("/api/energy").andExpect { status { isNoContent() } }
        assertThat(diary()).containsExactlyInAnyOrder(napMoment, stressMoment)

        assertThat(diaryRows()).describedAs("no Energie action touches a diary row").isEqualTo(rows)
    }

    @Test
    fun `a label or a dismiss from a second device still lands on a moment that only Energie closed`() {
        world()
        val nap = opened().of("NAP")
        nothing(nap.id)
        assertThat(diary()).doesNotContain(napMoment)

        put("/api/journal/moments/$napMoment/label", """{"item":"SPORTS_MASSAGE","parts":[]}""").andExpect { status { isOk() } }

        assertThat(db.queryForMap("SELECT status, item FROM journal_moment WHERE user_id = ?", owner)).containsEntry("status", "LABELLED").containsEntry("item", "SPORTS_MASSAGE")
        db.update("DELETE FROM journal_entry")
        db.update("DELETE FROM journal_moment")
        put("/api/journal/moments/$napMoment/dismiss", null).andExpect { status { isOk() } }
        assertThat(db.queryForMap("SELECT status FROM journal_moment WHERE user_id = ?", owner)).containsEntry("status", "DISMISSED")
    }

    @Test
    fun `a diary moment that was acted on is not asked about again, neither a stored question nor a new one`() {
        world()
        val asked = opened()
        put("/api/journal/moments/$napMoment/dismiss", null).andExpect { status { isOk() } }
        assertThat(polled()).containsExactly(asked.of("DOWN"))
        assertThat(statusOf(asked.of("NAP").id)).describedAs("hidden, not answered").isEqualTo("OPEN")

        db.update("DELETE FROM energy_question")
        assertThat(opened().map { it.kind }).containsExactly("DOWN")
    }

    @Test
    fun `what the coach reads is the same before and after questions, answers and nothing special`() {
        world()
        put("/api/journal/today/SAUNA", null).andExpect { status { isOk() } }
        fun coach(): String = UserScope.run(owner) {
            val user = UserId(owner)
            listOf(
                coachReads.journal(user, D.minusDays(2), D), coachReads.checkin(user, D), coachReads.checkinQuestions(user), coachReads.status(user),
                coachReads.activities(user, D.minusDays(2), D), coachReads.foodDay(user, D),
            ).joinToString("\n")
        }
        val before = coach()
        assertThat(before).describedAs("the coach does read the diary").contains("SAUNA")

        val (nap, fall) = opened()
        assertThat(coach()).isEqualTo(before)
        nothing(nap.id)
        save(UUID.randomUUID(), momentJson(FALL_START, fall.id)).andExpect { status { isOk() } }

        assertThat(coach()).isEqualTo(before).doesNotContain(nap.id, fall.id, "energy_question", "NOTHING", "ANSWERED")
    }

    @Test
    fun `nothing of a question or its answer is in a log line, with our own code at DEBUG`() {
        world()
        val lines = logged {
            val (nap, fall) = opened()
            polled()
            nothing(nap.id)
            undoNothing(nap.id)
            val answer = UUID.randomUUID()
            save(answer, momentJson(FALL_START, fall.id)).andExpect { status { isOk() } }
            save(answer, momentJson(FALL_START, "geheim")).andExpect { status { isBadRequest() } }
            delete("/api/energy/moments/$answer?undo=true").andExpect { status { isNoContent() } }
            put("/api/energy/questions/geheim/nothing", null).andExpect { status { isBadRequest() } }
            put("/api/energy/settings", """{"questions":"geheim"}""").andExpect { status { isBadRequest() } }
            diary()
        }

        assertThat(lines.map { it.formattedMessage }).describedAs("our code logs nothing on these paths").isEmpty()
        assertThat(EnergyQuestionResponse("x", "DOWN", NOW, NOW, 52, 43).toString()).isEqualTo("EnergyQuestionResponse(redacted)")
    }

    // ------------------------------------------------------------------------------------------------ races on the Energie write lock

    /**
     * A holder locks the row [held] selects, by default the person's `energy_settings` lock; each call is submitted when Postgres shows the one before it blocked
     * on a lock, so they queue in this order, each in its own transaction. All must still wait when the holder lets go. Returns their answers.
     */
    private fun queued(vararg calls: () -> String, held: String = "SELECT user_id FROM energy_settings WHERE user_id = $owner"): List<String> {
        val executor = Executors.newFixedThreadPool(calls.size)
        val holder = DriverManager.getConnection(postgres.url, postgres.user, postgres.secret)
        fun waiting(): Int = holder.createStatement().use { st ->
            st.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND datname = current_database()").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
        try {
            holder.createStatement().use { it.execute("BEGIN") }
            holder.createStatement().use { it.executeQuery("$held FOR UPDATE").close() }
            val running = calls.mapIndexed { i, call ->
                val future = executor.submit<String> { call() }
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
                while (waiting() < i + 1) {
                    check(System.nanoTime() < deadline) { "call ${i + 1} never queued on the lock" }
                    Thread.sleep(20)
                }
                future
            }
            assertThat(running.map { it.isDone }).describedAs("every call waits for the lock").containsOnly(false)
            holder.createStatement().use { it.execute("COMMIT") }
            return running.map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            holder.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun `a log and a medication yes that commit while the read waits for the lock count, and the answer shows both`() {
        world()

        val (_, _, read) = queued(
            { body(save(UUID.randomUUID(), momentJson("2026-12-07T11:15:00Z", minutes = 30)).andExpect { status { isOk() } }) },
            { body(put("/api/energy/settings", """{"heartRateMedication":true}""").andExpect { status { isOk() } }) },
            { day("?questions=new") },
        )

        assertThat(count("energy_question")).describedAs("the log blocks the fall, the medication the nap").isZero()
        assertThat(questionsIn(read)).isEmpty()
        assertThat(JsonPath.read<List<String>>(read, "$.moments[*].at")).describedAs("the moments of the same read").containsExactly("2026-12-07T11:15:00Z")
        assertThat(JsonPath.read<Boolean>(read, "$.heartRateMedication")).isTrue()
    }

    @Test
    fun `two opened screens at once give one set, and both get it`() {
        world()

        val (first, second) = queued({ day("?questions=new") }, { day("?questions=new") })

        assertThat(count("energy_question")).isEqualTo(2)
        assertThat(questionsIn(first)).hasSize(2).isEqualTo(questionsIn(second)).isEqualTo(polled())
    }

    /**
     * The row of the question is held, not the Energie lock: the first call then has done all its work but the status and has not committed. Without the lock the
     * undo would look for another activity in that state, find none, and reopen a question that the second activity answers.
     */
    @Test
    fun `an undo and a second answer at the same moment leave the question answered by the second, in both orders`() {
        world()
        val fall = opened().of("DOWN")
        val held = "SELECT id FROM energy_question WHERE user_id = $owner AND id = '${fall.id}'"
        fun saved(id: UUID) = body(save(id, momentJson(FALL_START, fall.id)).andExpect { status { isOk() } })
        fun undone(id: UUID) = body(delete("/api/energy/moments/$id?undo=true").andExpect { status { isNoContent() } })

        for (undoFirst in listOf(true, false)) {
            val first = UUID.randomUUID()
            val second = UUID.randomUUID()
            saved(first)

            if (undoFirst) queued({ undone(first) }, { saved(second) }, held = held) else queued({ saved(second) }, { undone(first) }, held = held)

            assertThat(statusOf(fall.id)).describedAs("undo first: $undoFirst").isEqualTo("ANSWERED")
            assertThat(db.queryForList("SELECT id::text FROM energy_moment WHERE user_id = ? AND question = ?::uuid", String::class.java, owner, fall.id))
                .describedAs("undo first: $undoFirst").containsExactly(second.toString())
            undone(second)
            assertThat(statusOf(fall.id)).describedAs("its own undo opens the question again").isEqualTo("OPEN")
        }
    }

    @Test
    fun `a wipe that commits while the read waits leaves nothing behind and the answer is the missing consent`() {
        world()

        val (_, read) = queued({ body(delete("/api/energy").andExpect { status { isNoContent() } }) }, { day("?questions=new") })

        assertThat(read).isEqualTo("""{"date":"2026-12-07","state":"CONSENT_MISSING","consentVersion":"energie-2"}""")
        assertThat(count("energy_question")).isZero()
        assertThat(count("energy_settings")).isZero()
    }
}

package dev.opencoach.app.web

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/**
 * The world of the end-to-end tests of ADR 0034 section 20: the clock stands on 2026-12-07 13:55Z, the zone is UTC, the person has a Garmin, a consent and a
 * fine Garmin line of [D]: 52 until 11:00, falling to 43 at 11:45, and a nap of Garmin 09:00-09:40. So there are two questions: NAP and DOWN.
 */
abstract class EnergyQuestionWebTestBase : OnboardingWebTestBase() {

    protected data class Question(val id: String, val kind: String, val start: String, val end: String, val before: Int?, val after: Int?)

    private val tables = listOf(
        "energy_question", "energy_battery_answer", "energy_battery_day", "energy_moment", "energy_category", "fatigue_check", "energy_settings", "body_battery", "daily_progress",
        "daily_summary", "sleep", "hrv", "journal_moment", "journal_entry", "notification_settings",
    )

    private fun clean() = db.execute("TRUNCATE ${tables.joinToString()} RESTART IDENTITY CASCADE")

    @BeforeEach
    fun cleanBefore() {
        clean()
        clockAt("2026-12-07T13:55:00Z")
        // The person has answered the reminder question (no), so the older day fixture has no `askReminderAt` (ADR 0035 section 11.7).
        put("/api/notifications/day-check", """{"on":false}""").andExpect { status { isOk() } }
    }

    @AfterEach
    fun cleanAfter() = clean()

    protected fun clockAt(text: String) {
        (clock as MutableClock).now = Instant.parse(text)
    }

    // ------------------------------------------------------------------------------------------------ the data

    protected fun utc(date: LocalDate, hhmm: String): OffsetDateTime = Instant.parse("${date}T$hhmm:00Z").atOffset(ZoneOffset.UTC)

    protected fun consent() {
        post("/api/energy/consent", """{"version":"energie-2"}""").andExpect { status { isOk() } }
    }

    /** Garmin's report point; a second write of the same time is newer data. */
    protected fun reportPoint(date: LocalDate, hhmm: String, level: Int) {
        db.update("INSERT INTO body_battery (user_id, calendar_date, raw, synced_at) VALUES (?, ?, '{}', now()) ON CONFLICT DO NOTHING", owner, date)
        db.update("DELETE FROM body_battery_sample WHERE user_id = ? AND ts = ?", owner, utc(date, hhmm))
        db.update("INSERT INTO body_battery_sample (user_id, calendar_date, ts, level) VALUES (?, ?, ?, ?)", owner, date, utc(date, hhmm), level)
    }

    protected fun curve(date: LocalDate, from: String, until: String, level: (String) -> Int) {
        fun minutes(hhmm: String) = hhmm.substringBefore(':').toInt() * 60 + hhmm.substringAfter(':').toInt()
        for (minute in minutes(from)..minutes(until) step 15) {
            val time = "%02d:%02d".format(minute / 60, minute % 60)
            reportPoint(date, time, level(time))
        }
    }

    protected fun event(date: LocalDate, type: String, hhmm: String, seconds: Long, impact: Int) {
        db.update(
            "INSERT INTO body_battery_event (user_id, calendar_date, event_type, start_utc, duration_s, impact) VALUES (?, ?, ?, ?, ?, ?)",
            owner, date, type, utc(date, hhmm), seconds, impact,
        )
    }

    protected fun night(date: LocalDate) {
        db.update(
            "INSERT INTO sleep (user_id, calendar_date, sleep_seconds, awake_sleep_seconds, sleep_end, first_synced_at, raw, synced_at) VALUES (?, ?, 25200, 600, ?, ?, '{}', now())",
            owner, date, utc(date, "06:30"), utc(date, "06:30"),
        )
    }

    /** The day of the class text. */
    protected fun world(date: LocalDate = D, until: String = "13:30") {
        storeKey()
        consent()
        night(date)
        curve(date, "00:00", until) { if (it <= "11:00") 52 else if (it == "11:15") 49 else if (it == "11:30") 46 else 43 }
        event(date, "NAP", "09:00", 2400, 8)
    }

    // ------------------------------------------------------------------------------------------------ the requests

    protected fun delete(path: String): ResultActionsDsl = mvc.delete(path) {
        header("Origin", ALLOWED_ORIGIN)
        contentType = MediaType.APPLICATION_JSON
    }

    protected fun day(query: String = ""): String = body(get("/api/energy/day$query").andExpect { status { isOk() } })

    protected fun questionsIn(day: String): List<Question> = JsonPath.read<List<Map<String, Any?>>>(day, "$.questions").map {
        Question(it["id"] as String, it["kind"] as String, it["start"] as String, it["end"] as String, it["before"] as Int?, it["after"] as Int?)
    }

    /** The screen is opened: `questions=new`. */
    protected fun opened(date: String = ""): List<Question> = questionsIn(day("?questions=new$date"))

    protected fun polled(): List<Question> = questionsIn(day())

    protected fun List<Question>.of(kind: String): Question = single { it.kind == kind }

    protected fun momentJson(at: String, question: String? = null, minutes: Int? = 45, category: String = "VISIT") =
        """{"category":"$category","ownCategory":null,"at":"$at","minutes":$minutes${question?.let { ",\"question\":\"$it\"" }.orEmpty()}}"""

    protected fun save(id: UUID, json: String): ResultActionsDsl = put("/api/energy/moments/$id", json)

    protected fun nothing(id: String): ResultActionsDsl = put("/api/energy/questions/$id/nothing", null).andExpect { status { isNoContent() } }

    protected fun undoNothing(id: String): ResultActionsDsl = delete("/api/energy/questions/$id/nothing").andExpect { status { isNoContent() } }

    protected fun statusOf(id: String): String? =
        db.queryForList("SELECT status FROM energy_question WHERE user_id = ? AND id = ?::uuid", String::class.java, owner, id).singleOrNull()

    /**
     * What our own code logs at DEBUG while [block] runs, a canary first. Spring MVC stays at INFO, its level in production: at DEBUG it prints the body (ADR 0034
     * section 2.4), and a class with `logging.level.org.springframework.web=DEBUG` that ran earlier in this JVM leaves it there.
     */
    protected fun logged(block: () -> Unit): List<ILoggingEvent> {
        val root = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        val ours = LoggerFactory.getLogger("dev.opencoach") as Logger
        val springWeb = LoggerFactory.getLogger("org.springframework.web") as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        val previous = ours.level
        val previousSpringWeb = springWeb.level
        ours.level = Level.DEBUG
        springWeb.level = Level.INFO
        root.addAppender(appender)
        try {
            ours.debug("canary")
            block()
        } finally {
            root.detachAppender(appender)
            ours.level = previous
            springWeb.level = previousSpringWeb
        }
        check(appender.list.any { it.formattedMessage == "canary" }) { "the capture works at DEBUG" }
        return appender.list.filter { it.formattedMessage != "canary" }
    }

    protected companion object {
        val D: LocalDate = LocalDate.parse("2026-12-07")
        const val NAP_START = "2026-12-07T09:00:00Z"
        const val NAP_END = "2026-12-07T09:40:00Z"
        const val FALL_START = "2026-12-07T11:00:00Z"
        const val FALL_END = "2026-12-07T11:45:00Z"
    }
}

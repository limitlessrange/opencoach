package dev.opencoach.app.web

import dev.opencoach.app.support.WebMvcCurrentUser
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.model.UserId
import dev.opencoach.core.owner.*
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.core.journal.FakeClosedQuestions
import dev.opencoach.core.journal.FakeJournalQueries
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.journal.EntrySource
import dev.opencoach.core.journal.JournalItem
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.journal.MomentStatus
import dev.opencoach.core.effect.port.InsightSession
import dev.opencoach.core.journal.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * ADR 0010 section 7 (journal endpoints) with the ADR 0002 section 6 filter active. Today = 2026-11-20, yesterday =
 * 2026-11-19 (UTC). Open moments: RECOVERY 15:10-16:00 yesterday (+12, RELAXED) and STRESS 09:30-10:05 today (-6).
 */
@WebMvcTest(controllers = [JournalController::class], properties = ["garmincoach.sync.zone=UTC"])
@Import(JournalControllerTest.Wiring::class, WebMvcCurrentUser::class)
class JournalControllerTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun journalRepo() = FakeJournalRepository()
        @Bean fun journalQueries() = FakeJournalQueries()
        @Bean fun clock() = MutableClock(Instant.parse("2026-11-20T10:00:00Z"))
        @Bean fun syncProperties() = SyncProperties(zone = ZoneId.of("UTC"))
        @Bean fun journalService(repo: FakeJournalRepository, queries: FakeJournalQueries, clock: Clock) = JournalService(
            repo, queries,
            object : InsightsQueries {
                override fun sessions(userId: UserId): List<InsightSession> = emptyList()
            },
            FakeClosedQuestions(), clock, ZoneId.of("UTC"),
        )
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var repo: FakeJournalRepository
    @Autowired lateinit var queries: FakeJournalQueries
    @Autowired lateinit var clock: MutableClock

    private val today = LocalDate.of(2026, 11, 20)
    private val yesterday = today.minusDays(1)
    private val recoveryStart = Instant.parse("2026-11-19T15:10:00Z")
    private val recoveryId = "RECOVERY-${recoveryStart.epochSecond}"
    private val stressStart = Instant.parse("2026-11-20T09:30:00Z")
    private val stressId = "STRESS-${stressStart.epochSecond}"

    @BeforeEach
    fun reset() {
        clock.now = Instant.parse("2026-11-20T10:00:00Z")
        repo.entries.clear()
        repo.moments.clear()
        queries.events.clear()
        queries.events += StoredBbEvent(yesterday, "RECOVERY", recoveryStart, 3000, 12)
        queries.events += StoredBbEvent(today, "STRESS", stressStart, 2100, -6)
        queries.events += StoredBbEvent(yesterday, "RECOVERY", Instant.parse("2026-11-19T12:00:00Z"), 480, 2) // below threshold
        queries.events += StoredBbEvent(today.minusDays(2), "RECOVERY", Instant.parse("2026-11-18T12:00:00Z"), 3000, 12) // older than yesterday
    }

    private fun write(path: String, body: String?, origin: String? = ALLOWED_ORIGIN) = mvc.put(path) {
        contentType = MediaType.APPLICATION_JSON
        if (body != null) content = body
        if (origin != null) header("Origin", origin)
    }

    private fun remove(path: String) = mvc.delete(path) { header("Origin", ALLOWED_ORIGIN) }

    private fun ResultActionsDsl.problem(status: Int, code: String) = andExpect {
        status { isEqualTo(status) }
        content { contentTypeCompatibleWith("application/problem+json") }
        jsonPath("$.code") { value(code) }
        jsonPath("$.status") { value(status) }
    }

    // --- GET ---

    @Test
    fun `GET is 200 with both days, the entries of those days and the open moments newest first`() {
        write("/api/journal/yesterday/SAUNA", null)
        mvc.get("/api/journal").andExpect {
            status { isOk() }
            jsonPath("$.today.date") { value("2026-11-20") }
            jsonPath("$.today.entries.length()") { value(0) }
            jsonPath("$.yesterday.date") { value("2026-11-19") }
            jsonPath("$.yesterday.entries[0].item") { value("SAUNA") }
            jsonPath("$.moments.length()") { value(2) }
            jsonPath("$.moments[0].id") { value(stressId) }
            jsonPath("$.moments[0].kind") { value("STRESSFUL") }
            jsonPath("$.moments[0].start") { value("2026-11-20T09:30:00") }
            jsonPath("$.moments[0].end") { value("2026-11-20T10:05:00") }
            jsonPath("$.moments[0].durationMinutes") { value(35) }
            jsonPath("$.moments[0].bodyBatteryImpact") { value(-6) }
            jsonPath("$.moments[0].heartRate") { value(null) }
            jsonPath("$.moments[1].id") { value(recoveryId) }
            jsonPath("$.moments[1].labelOptions[0]") { value("SPORTS_MASSAGE") }
        }
    }

    // --- PUT /{day}/{item} ---

    @Test
    fun `PUT today with a time and body parts is 200 with the full journal, parts in catalogue order and duplicates collapsed`() {
        write("/api/journal/today/SPORTS_MASSAGE", """{"time": "15:10", "parts": ["knee-left", "lower-back", "knee-left"]}""").andExpect {
            status { isOk() }
            jsonPath("$.today.entries.length()") { value(1) }
            jsonPath("$.today.entries[0].date") { value("2026-11-20") }
            jsonPath("$.today.entries[0].item") { value("SPORTS_MASSAGE") }
            jsonPath("$.today.entries[0].time") { value("15:10") }
            jsonPath("$.today.entries[0].parts.length()") { value(2) }
            jsonPath("$.today.entries[0].parts[0]") { value("lower-back") }
            jsonPath("$.today.entries[0].parts[1]") { value("knee-left") }
            jsonPath("$.today.entries[0].source") { value("USER") }
            jsonPath("$.today.entries[0].momentId") { value(null) }
            jsonPath("$.today.entries[0].updatedAt") { value("2026-11-20T10:00:00Z") }
            jsonPath("$.moments.length()") { value(2) }
        }
    }

    @Test
    fun `PUT yesterday without a body or with an empty object stores time null and no parts, and a second PUT replaces time and parts`() {
        write("/api/journal/yesterday/SAUNA", null).andExpect {
            status { isOk() }
            jsonPath("$.yesterday.entries[0].item") { value("SAUNA") }
            jsonPath("$.yesterday.entries[0].time") { value(null) }
            jsonPath("$.yesterday.entries[0].parts.length()") { value(0) }
        }
        write("/api/journal/yesterday/SAUNA", """{"time": "18:30", "parts": null}""").andExpect {
            jsonPath("$.yesterday.entries.length()") { value(1) }
            jsonPath("$.yesterday.entries[0].time") { value("18:30") }
        }
        write("/api/journal/yesterday/SAUNA", "{}").andExpect { jsonPath("$.yesterday.entries[0].time") { value(null) } }
        assertThat(repo.entries).hasSize(1)
    }

    @Test
    fun `PUT accepts the boundary times 00 00 and 23 59 and an explicit null time`() {
        write("/api/journal/today/ALCOHOL", """{"time": "00:00"}""").andExpect { jsonPath("$.today.entries[0].time") { value("00:00") } }
        write("/api/journal/today/ALCOHOL", """{"time": "23:59"}""").andExpect { jsonPath("$.today.entries[0].time") { value("23:59") } }
        write("/api/journal/today/ALCOHOL", """{"time": null}""").andExpect { jsonPath("$.today.entries[0].time") { value(null) } }
    }

    @Test
    fun `an unknown day or item is 400 INVALID_JOURNAL_ENTRY with fixed text and nothing is stored`() {
        for (day in listOf("tomorrow", "Today", "2026-11-20", "last-week")) {
            write("/api/journal/$day/SAUNA", null).problem(400, "INVALID_JOURNAL_ENTRY")
                .andExpect { jsonPath("$.detail") { value("day must be today or yesterday") } }
            remove("/api/journal/$day/SAUNA").problem(400, "INVALID_JOURNAL_ENTRY")
        }
        for (item in listOf("SECRET-ITEM", "sauna", "Sauna", "NOPE")) {
            write("/api/journal/today/$item", null).problem(400, "INVALID_JOURNAL_ENTRY")
                .andExpect { jsonPath("$.detail") { value("Unknown journal item") } }
            remove("/api/journal/today/$item").problem(400, "INVALID_JOURNAL_ENTRY")
        }
        assertThat(repo.entries).isEmpty()
    }

    @Test
    fun `malformed JSON, a non-object body and a wrong field type are 400 INVALID_JOURNAL_ENTRY`() {
        for (body in listOf("{", "[1]", "\"x\"", "42", "not json", """{"time": 730}""", """{"time": true}""", """{"parts": "lower-back"}""", """{"parts": {"a": 1}}""")) {
            write("/api/journal/today/SPORTS_MASSAGE", body).problem(400, "INVALID_JOURNAL_ENTRY")
        }
        assertThat(repo.entries).isEmpty()
    }

    @Test
    fun `a time that is not HH mm between 00 00 and 23 59 is 400, including 24 00 and 7 5`() {
        for (time in listOf("24:00", "7:5", "07:5", "7:05", "07:60", "07:30:00", "0730", "", " 07:30", "07:30 ", "ab:cd", "-1:00")) {
            write("/api/journal/today/SAUNA", """{"time": "$time"}""").problem(400, "INVALID_JOURNAL_ENTRY")
                .andExpect { jsonPath("$.detail") { value("time must be HH:mm (00:00 to 23:59) or null") } }
        }
        assertThat(repo.entries).isEmpty()
    }

    @Test
    fun `an unknown, wrongly cased or non-string part id is 400 and is not echoed`() {
        for (part in listOf("\"SECRET-PART\"", "\"Lower-Back\"", "\"lower-back-left\"", "5", "null", "[\"lower-back\"]")) {
            write("/api/journal/today/SPORTS_MASSAGE", """{"parts": [$part]}""").problem(400, "INVALID_JOURNAL_ENTRY")
                .andExpect { jsonPath("$.detail") { value("Unknown body part") } }
        }
        assertThat(repo.entries).isEmpty()
    }

    @Test
    fun `body parts on an item that does not take them are 400, for every non-body-part item`() {
        for (item in JournalItem.entries.filter { !it.bodyParts }) {
            write("/api/journal/today/${item.name}", """{"parts": ["lower-back"]}""").problem(400, "INVALID_JOURNAL_ENTRY")
        }
        write("/api/journal/today/SAUNA", """{"parts": []}""").andExpect { status { isOk() } }
        assertThat(repo.entries.keys.map { it.second }).containsExactly(JournalItem.SAUNA)
    }

    // --- DELETE ---

    @Test
    fun `DELETE removes the entry and is 404 NO_JOURNAL_ENTRY the second time`() {
        write("/api/journal/today/SAUNA", null)
        remove("/api/journal/today/SAUNA").andExpect {
            status { isOk() }
            jsonPath("$.today.entries.length()") { value(0) }
        }
        remove("/api/journal/today/SAUNA").problem(404, "NO_JOURNAL_ENTRY")
        remove("/api/journal/yesterday/ALCOHOL").problem(404, "NO_JOURNAL_ENTRY")
    }

    @Test
    fun `path before existence - an unknown item or day is 400 even though no entry exists, a known one is 404`() {
        remove("/api/journal/today/NOPE").problem(400, "INVALID_JOURNAL_ENTRY")
        remove("/api/journal/someday/SAUNA").problem(400, "INVALID_JOURNAL_ENTRY")
        remove("/api/journal/today/SAUNA").problem(404, "NO_JOURNAL_ENTRY")
    }

    @Test
    fun `DELETE of an entry made by labelling a moment dismisses it and it stays gone`() {
        write("/api/journal/moments/$recoveryId/label", """{"item": "SAUNA"}""")
        remove("/api/journal/yesterday/SAUNA").andExpect {
            status { isOk() }
            jsonPath("$.yesterday.entries.length()") { value(0) }
            jsonPath("$.moments.length()") { value(1) }
            jsonPath("$.moments[0].id") { value(stressId) }
        }
        assertThat(repo.moments.getValue(recoveryId).status).isEqualTo(MomentStatus.DISMISSED)
    }

    // --- moments: label ---

    @Test
    fun `label creates an AUTO_CONFIRMED entry at the moment's local start and the moment is gone`() {
        write("/api/journal/moments/$recoveryId/label", """{"item": "SPORTS_MASSAGE", "parts": ["lower-back"]}""").andExpect {
            status { isOk() }
            jsonPath("$.yesterday.entries[0].item") { value("SPORTS_MASSAGE") }
            jsonPath("$.yesterday.entries[0].time") { value("15:10") }
            jsonPath("$.yesterday.entries[0].parts[0]") { value("lower-back") }
            jsonPath("$.yesterday.entries[0].source") { value("AUTO_CONFIRMED") }
            jsonPath("$.yesterday.entries[0].momentId") { value(recoveryId) }
            jsonPath("$.moments.length()") { value(1) }
            jsonPath("$.moments[0].id") { value(stressId) }
        }
        assertThat(repo.moments.getValue(recoveryId).item).isEqualTo(JournalItem.SPORTS_MASSAGE)
        assertThat(repo.entries.getValue(yesterday to JournalItem.SPORTS_MASSAGE).source).isEqualTo(EntrySource.AUTO_CONFIRMED)
    }

    @Test
    fun `an item outside the moment's label options is 400 and the moment stays open`() {
        write("/api/journal/moments/$recoveryId/label", """{"item": "ALCOHOL"}""").problem(400, "INVALID_JOURNAL_ENTRY")
        write("/api/journal/moments/$stressId/label", """{"item": "SAUNA"}""").problem(400, "INVALID_JOURNAL_ENTRY")
        write("/api/journal/moments/$stressId/label", """{"item": "LATE_CAFFEINE"}""").andExpect { status { isOk() } }
        assertThat(repo.entries.keys.map { it.second }).containsExactly(JournalItem.LATE_CAFFEINE)
        assertThat(repo.moments).hasSize(1)
    }

    @Test
    fun `label with a missing, null, lower-case or non-string item, or parts on a non-body-part item, is 400`() {
        val bodies = listOf(
            "{}", """{"item": null}""", """{"item": "sauna"}""", """{"item": 3}""", """{"item": "SAUNA", "parts": ["lower-back"]}""",
            """{"item": "SPORTS_MASSAGE", "parts": ["nope"]}""", """{"item": "SPORTS_MASSAGE", "parts": "x"}""", "{", "[]",
        )
        for (body in bodies) write("/api/journal/moments/$recoveryId/label", body).problem(400, "INVALID_JOURNAL_ENTRY")
        write("/api/journal/moments/$recoveryId/label", null).problem(400, "INVALID_JOURNAL_ENTRY")
        assertThat(repo.entries).isEmpty()
        assertThat(repo.moments).isEmpty()
    }

    @Test
    fun `label of an unknown, too old, below-threshold or already handled moment is 404 NO_MOMENT and the id is not echoed`() {
        val tooOld = "RECOVERY-${Instant.parse("2026-11-18T12:00:00Z").epochSecond}"
        val small = "RECOVERY-${Instant.parse("2026-11-19T12:00:00Z").epochSecond}"
        for (id in listOf("SECRET-ID", tooOld, small, "RECOVERY-1")) {
            write("/api/journal/moments/$id/label", """{"item": "SAUNA"}""").problem(404, "NO_MOMENT")
                .andExpect { jsonPath("$.detail") { value("No open moment with that id") } }
            write("/api/journal/moments/$id/dismiss", "{}").problem(404, "NO_MOMENT")
        }
        write("/api/journal/moments/$recoveryId/label", """{"item": "SAUNA"}""").andExpect { status { isOk() } }
        write("/api/journal/moments/$recoveryId/label", """{"item": "SAUNA"}""").problem(404, "NO_MOMENT")
        write("/api/journal/moments/$stressId/dismiss", null).andExpect { status { isOk() } }
        write("/api/journal/moments/$stressId/dismiss", null).problem(404, "NO_MOMENT")
        write("/api/journal/moments/$stressId/label", """{"item": "TRAVEL"}""").problem(404, "NO_MOMENT")
    }

    @Test
    fun `path before body - an unknown moment with an invalid body is 404 NO_MOMENT, an open one with that body is 400`() {
        write("/api/journal/moments/nope/label", """{"item": "NOT-AN-ITEM"}""").problem(404, "NO_MOMENT")
        write("/api/journal/moments/nope/label", "{").problem(404, "NO_MOMENT")
        write("/api/journal/moments/nope/dismiss", """{"reason": "WHATEVER"}""").problem(404, "NO_MOMENT")
        write("/api/journal/moments/$recoveryId/label", """{"item": "NOT-AN-ITEM"}""").problem(400, "INVALID_JOURNAL_ENTRY")
        write("/api/journal/moments/$recoveryId/dismiss", """{"reason": "WHATEVER"}""").problem(400, "INVALID_JOURNAL_ENTRY")
    }

    // --- moments: dismiss ---

    @Test
    fun `dismiss with NAP, OTHER, null, an empty object or no body is 200 and the moment is gone and never asked again`() {
        write("/api/journal/moments/$recoveryId/dismiss", """{"reason": "NAP"}""").andExpect {
            status { isOk() }
            jsonPath("$.moments.length()") { value(1) }
            jsonPath("$.yesterday.entries.length()") { value(0) }
        }
        assertThat(repo.moments.getValue(recoveryId).reason?.name).isEqualTo("NAP")
        write("/api/journal/moments/$stressId/dismiss", """{"reason": null}""").andExpect { jsonPath("$.moments.length()") { value(0) } }
        assertThat(repo.moments.getValue(stressId).reason).isNull()
        assertThat(repo.entries).isEmpty()
        mvc.get("/api/journal").andExpect { jsonPath("$.moments.length()") { value(0) } }

        queries.events += StoredBbEvent(today, "NAP", Instant.parse("2026-11-20T08:00:00Z"), 900, 5)
        val napId = "NAP-${Instant.parse("2026-11-20T08:00:00Z").epochSecond}"
        write("/api/journal/moments/$napId/dismiss", "{}").andExpect { status { isOk() } }
        queries.events += StoredBbEvent(today, "NAP", Instant.parse("2026-11-20T07:00:00Z"), 900, 5)
        write("/api/journal/moments/NAP-${Instant.parse("2026-11-20T07:00:00Z").epochSecond}/dismiss", null).andExpect { status { isOk() } }
        assertThat(repo.moments.getValue(napId).reason).isNull()
    }

    @Test
    fun `dismiss with an unknown, lower-case or non-string reason is 400 and the moment stays open`() {
        for (reason in listOf("\"MAYBE\"", "\"nap\"", "1", "true")) {
            write("/api/journal/moments/$recoveryId/dismiss", """{"reason": $reason}""").problem(400, "INVALID_JOURNAL_ENTRY")
        }
        write("/api/journal/moments/$recoveryId/dismiss", "[]").problem(400, "INVALID_JOURNAL_ENTRY")
        assertThat(repo.moments).isEmpty()
    }

    // --- ADR 0002 section 6 ---

    @Test
    fun `ADR 0002 section 6 PUT and DELETE without or from a foreign Origin are 403 and store nothing`() {
        write("/api/journal/today/SAUNA", null).andExpect { status { isOk() } }
        val before = repo.entries.toMap()
        for (origin in listOf(null, "http://evil.example")) {
            write("/api/journal/today/ALCOHOL", null, origin).andExpect { status { isForbidden() } }
            write("/api/journal/moments/$recoveryId/label", """{"item": "SAUNA"}""", origin).andExpect { status { isForbidden() } }
            write("/api/journal/moments/$recoveryId/dismiss", "{}", origin).andExpect { status { isForbidden() } }
            mvc.delete("/api/journal/today/SAUNA") { if (origin != null) header("Origin", origin) }.andExpect { status { isForbidden() } }
        }
        assertThat(repo.entries).isEqualTo(before)
        assertThat(repo.moments).isEmpty()
    }

    @Test
    fun `ADR 0002 section 6 PUT with a body but without a JSON content type is 415 and stores nothing`() {
        mvc.put("/api/journal/today/SAUNA") {
            contentType = MediaType.TEXT_PLAIN
            content = """{"time": "07:30"}"""
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect { status { isUnsupportedMediaType() } }
        mvc.put("/api/journal/moments/$recoveryId/label") {
            contentType = MediaType.TEXT_PLAIN
            content = """{"item": "SAUNA"}"""
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect { status { isUnsupportedMediaType() } }
        assertThat(repo.entries).isEmpty()
        assertThat(repo.moments).isEmpty()
    }
}

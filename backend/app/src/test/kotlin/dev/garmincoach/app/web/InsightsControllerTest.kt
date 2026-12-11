package dev.garmincoach.app.web

import dev.garmincoach.app.support.WebMvcCurrentUser
import dev.garmincoach.core.dashboard.DashboardInputs
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.owner.*
import dev.garmincoach.core.dashboard.DayInputs
import dev.garmincoach.core.insights.InsightsService
import dev.garmincoach.core.journal.FakeJournalQueries
import dev.garmincoach.core.journal.FakeJournalRepository
import dev.garmincoach.core.journal.JournalInsightsService
import dev.garmincoach.core.model.BodyBatterySample
import dev.garmincoach.core.model.DateRange
import dev.garmincoach.core.port.InsightSession
import dev.garmincoach.core.port.InsightsQueries
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** `GET /api/insights` (ADR 0008 section 4): no parameters, no Origin needed (ADR 0002 filter covers state changes), today in the sync zone. */
@WebMvcTest(controllers = [InsightsController::class], properties = ["garmincoach.sync.zone=Pacific/Auckland"])
@Import(InsightsControllerTest.Wiring::class, WebMvcCurrentUser::class)
class InsightsControllerTest {

    @TestConfiguration(proxyBeanMethods = false)
    class Wiring {
        @Bean fun clock(): Clock = Clock.fixed(Instant.parse("2026-11-19T23:30:00Z"), ZoneOffset.UTC)
        private val queries = object : InsightsQueries {
            override fun sessions(userId: UserId): List<InsightSession> = emptyList()
        }
        private val inputs = object : DashboardInputs {
            override fun days(userId: UserId, range: DateRange): List<DayInputs> = emptyList()
            override fun bodyBatterySamples(userId: UserId, from: Instant, to: Instant): List<BodyBatterySample> = emptyList()
            override fun dailyTrainingLoad(userId: UserId, range: DateRange): Map<java.time.LocalDate, Double> = emptyMap()
            override fun firstStoredDay(userId: UserId): java.time.LocalDate? = null
            override fun lastSyncedAt(userId: UserId): Instant? = null
        }

        @Bean fun insightsService(clock: Clock) = InsightsService(queries, inputs, clock, ZoneId.of("Pacific/Auckland"))

        @Bean fun journalRepo() = FakeJournalRepository()

        @Bean fun journalInsightsService(repo: FakeJournalRepository, clock: Clock) =
            JournalInsightsService(repo, FakeJournalQueries(), queries, inputs, clock, ZoneId.of("Pacific/Auckland"))
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var repo: FakeJournalRepository

    @Test
    fun `with no typed activity the document is asOf today in the sync zone, minSessions 5 and no cards`() {
        mvc.get("/api/insights").andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith("application/json") }
            jsonPath("$.asOf") { value("2026-11-20") }
            jsonPath("$.minSessions") { value(5) }
            jsonPath("$.cards.length()") { value(0) }
        }
    }

    @Test
    fun `without journal entries the journal section has minDays 5, a null startedOn and no cards`() {
        mvc.get("/api/insights").andExpect {
            jsonPath("$.journal.minDays") { value(5) }
            jsonPath("$.journal.startedOn") { value(null) }
            jsonPath("$.journal.cards.length()") { value(0) }
        }
    }

    @Test
    fun `a journal entry gives startedOn and a NOT_ENOUGH_DATA card`() {
        repo.entries[java.time.LocalDate.of(2026, 11, 19) to dev.garmincoach.core.journal.JournalItem.SAUNA] =
            dev.garmincoach.core.journal.JournalEntry(
                java.time.LocalDate.of(2026, 11, 19), dev.garmincoach.core.journal.JournalItem.SAUNA, null, emptyList(),
                dev.garmincoach.core.journal.EntrySource.USER, null, Instant.EPOCH, Instant.EPOCH,
            )
        try {
            mvc.get("/api/insights").andExpect {
                jsonPath("$.journal.startedOn") { value("2026-11-19") }
                jsonPath("$.journal.cards[0].id") { value("JOURNAL:SAUNA") }
                jsonPath("$.journal.cards[0].status") { value("NOT_ENOUGH_DATA") }
                jsonPath("$.journal.cards[0].headline") { value(null) }
                jsonPath("$.journal.cards[0].groups.length()") { value(2) }
            }
        } finally {
            repo.entries.clear()
        }
    }
}

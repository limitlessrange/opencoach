package dev.opencoach.app.web

import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.energy.EnergyQuestionFinder
import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergyQuestionRepository
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.journal.port.JournalEntryQueries
import dev.opencoach.core.journal.port.JournalQueries
import dev.opencoach.core.shared.TransactionRunner
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * ADR 0034 section 20.9: the contract fixture of a day with questions, `docs/adr/0034-fixtures/energy-day-questions.json` (`GARMINCOACH_WRITE_FIXTURES=1`
 * writes it, compared STRICT otherwise). The server makes the id of a question at random; here the finder counts, so that the file is stable. Own context (own
 * wiring).
 */
@Import(EnergyQuestionsFixtureTest.FixedIds::class)
class EnergyQuestionsFixtureTest : EnergyQuestionWebTestBase() {

    @TestConfiguration(proxyBeanMethods = false)
    class FixedIds {
        @Bean
        @Primary
        @Suppress("LongParameterList")
        fun countingFinder(
            settings: EnergySettingsRepository,
            questions: EnergyQuestionRepository,
            queries: EnergyQueries,
            journal: JournalEntryQueries,
            journalQueries: JournalQueries,
            sessions: InsightsQueries,
            inputs: DashboardInputs,
            transactions: TransactionRunner,
            sync: SyncProperties,
        ): EnergyQuestionFinder {
            val made = AtomicInteger()
            return EnergyQuestionFinder(settings, questions, queries, journal, journalQueries, sessions, inputs, transactions, sync.zone) {
                UUID.fromString("0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b0%d".format(made.incrementAndGet()))
            }
        }
    }

    @Test
    fun `the opened day with a fall, a nap and an answered moment matches the contract fixture`() {
        world()
        // The two places of the date go to the fall and the nap, so this activity answers a question that is gone (section 20.5), away from both.
        save(UUID.fromString("8f0c5a2e-3d41-4b7a-9c10-5d2e7a6b1f05"), momentJson("2026-12-07T12:30:00Z", "0b7e4c1a-6f52-4d38-8a90-1c3e5d7f9b09", minutes = 30))
            .andExpect { status { isOk() } }

        val json = day("?questions=new")

        assertFixture("energy-day-questions.json", json, Path.of("../../docs/adr/0034-fixtures"))
        assertThat(questionsIn(json).map { it.copy(id = "") }).describedAs("a nap without levels, a fall with them").containsExactly(
            Question("", "NAP", NAP_START, NAP_END, null, null), Question("", "DOWN", FALL_START, FALL_END, 52, 43),
        )
        assertThat(JsonPath.read<List<Boolean>>(json, "$.moments[*].asked")).containsExactly(true)
        assertThat(day()).describedAs("the poll after it").isEqualTo(json)
    }
}

package dev.opencoach.app.web

import ch.qos.logback.classic.Level
import com.jayway.jsonpath.JsonPath
import dev.opencoach.app.persistence.JdbcEnergyQuestionRepository
import dev.opencoach.core.energy.NewQuestion
import dev.opencoach.core.energy.port.EnergyQuestionRepository
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import java.time.Instant
import java.util.UUID

/**
 * ADR 0034 section 20.4: the day never fails because of a question. The repository is a double that writes the row and then fails, so the answer must be the
 * day with the stored questions, the row rolled back, and one WARN with the error's class. Own context (own wiring).
 */
@Import(EnergyQuestionFailureEndToEndTest.FailingInsert::class)
class EnergyQuestionFailureEndToEndTest : EnergyQuestionWebTestBase() {

    @TestConfiguration(proxyBeanMethods = false)
    class FailingInsert {
        @Bean
        @Primary
        fun failingQuestions(real: JdbcEnergyQuestionRepository): EnergyQuestionRepository = object : EnergyQuestionRepository by real {
            override fun insert(userId: UserId, id: UUID, question: NewQuestion, at: Instant) {
                real.insert(userId, id, question, at)
                throw IllegalStateException("secret-${question.kind}-${question.before}")
            }
        }
    }

    @Test
    fun `a failing insert gives the day with the stored questions, stores nothing and writes one WARN with only the class of the error`() {
        world()
        val stored = UUID.randomUUID()
        db.update(
            "INSERT INTO energy_question (user_id, id, local_date, kind, start_at, end_at, status, shown_at, updated_at) VALUES (?, ?, ?, 'NAP', ?, ?, 'OPEN', now(), now())",
            owner, stored, D, utc(D, "09:00"), utc(D, "09:40"),
        )

        var answer = ""
        val lines = logged { answer = day("?questions=new") }

        assertThat(JsonPath.read<String>(answer, "$.state")).isEqualTo("OK")
        assertThat(JsonPath.read<Int>(answer, "$.now.level")).describedAs("the rest of the day is there").isEqualTo(43)
        assertThat(questionsIn(answer)).containsExactly(Question(stored.toString(), "NAP", NAP_START, NAP_END, null, null))
        assertThat(count("energy_question")).describedAs("the row of the failed transaction is rolled back").isEqualTo(1)
        assertThat(lines).singleElement().satisfies({
            assertThat(it.level).isEqualTo(Level.WARN)
            assertThat(it.formattedMessage).contains("IllegalStateException").doesNotContain("secret", "DOWN", "52", stored.toString())
            assertThat(it.throwableProxy).isNull()
        })
    }
}

package dev.opencoach.app.coach

import dev.opencoach.app.coach.model.NotConfiguredLanguageModel
import dev.opencoach.app.integrations.IntegrationsTestClock
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.LanguageModels
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import

/**
 * ADR 0048 R34: the address of the server's environment is not judged by the plain-http rule (refusing it would stop a coach without a
 * word). Nothing is sent: the host is a name that resolves nowhere and no call is made.
 */
@SpringBootTest(
    properties = [
        "garmincoach.coach.provider=openai-compatible",
        "garmincoach.coach.base-url=http://public-model.example/v1/",
        "garmincoach.coach.model=m",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, IntegrationsTestClock::class)
class CoachEnvironmentPlainHttpTest {
    @Autowired lateinit var models: LanguageModels
    @Autowired lateinit var postgres: TestDatabase

    @Test
    fun `an environment address with plain http to a public host still gives a model for the owner, nothing is sent`() {
        assertThat(models.forUser(UserId(postgres.ownerId()))).isNotSameAs(NotConfiguredLanguageModel)
    }
}

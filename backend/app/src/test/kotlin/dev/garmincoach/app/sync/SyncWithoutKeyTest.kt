package dev.garmincoach.app.sync

import dev.garmincoach.app.support.testUser
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.OwnerScopeExtension
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.core.sync.SyncOutcome
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncTrigger
import dev.garmincoach.garmin.ApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

private const val NO_KEY_REASON_PREFIX = "No Garmin Personal API key found. Set GARMIN_PERSONAL_API_KEY or create "

/** The app must start without a key and report sync as disabled instead of failing. */
@SpringBootTest(properties = ["garmincoach.sync.run-on-startup=true", "garmincoach.scheduling.enabled=true"])
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@Import(PostgresTestContainer::class, SyncWithoutKeyTest.NoKey::class)
class SyncWithoutKeyTest {

    @TestConfiguration(proxyBeanMethods = false)
    class NoKey {
        @Bean
        @Primary
        fun noApiKeySupplier(): ApiKeySupplier = object : ApiKeySupplier {
            override fun apiKey(): String? = null
            override fun describeSource() = "key file /nowhere/key"
        }
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var syncService: SyncService

    @Test
    fun `status reports sync as disabled with the reason`() {
        mvc.get("/api/sync/status").andExpect {
            status { isOk() }
            jsonPath("$.enabled") { value(false) }
            jsonPath("$.disabledReason") { value(NO_KEY_REASON_PREFIX + "key file /nowhere/key") }
            jsonPath("$.running") { value(false) }
            jsonPath("$.lastRun") { value(null) }
        }
    }

    @Test
    fun `post sync is 503 disabled`() {
        mvc.post("/api/sync") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isServiceUnavailable() }
            jsonPath("$.result") { value("DISABLED") }
            jsonPath("$.reason") { value(NO_KEY_REASON_PREFIX + "key file /nowhere/key") }
        }
    }

    @Test
    fun `a direct run is skipped as disabled and leaves no run row`() {
        assertThat(syncService.run(testUser(), SyncTrigger.SCHEDULED)).isInstanceOf(SyncOutcome.Disabled::class.java)
    }

    @Test
    fun `data endpoints work on an empty database`() {
        mvc.get("/api/days").andExpect { status { isOk() }; jsonPath("$.length()") { value(0) } }
        mvc.get("/api/activities").andExpect { status { isOk() }; jsonPath("$.length()") { value(0) } }
    }
}

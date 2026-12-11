package dev.garmincoach.app.connection

import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.OwnerScopeExtension
import dev.garmincoach.app.support.TestDatabase
import org.junit.jupiter.api.extension.ExtendWith
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.springframework.jdbc.core.JdbcTemplate
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.nio.file.Files
import java.nio.file.Path

/** ADR 0002 section 1: `GARMIN_PERSONAL_API_KEY` wins, so the UI cannot change it. */
@SpringBootTest(properties = ["garmincoach.sync.run-on-startup=false", "garmincoach.scheduling.enabled=false"])
@AutoConfigureMockMvc
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, EnvironmentManagedKeyTest.EnvironmentKey::class)
class EnvironmentManagedKeyTest {

    @TestConfiguration(proxyBeanMethods = false)
    class EnvironmentKey {
        @Bean
        @Primary
        fun environmentSupplier() = EnvironmentOrFileApiKeySupplier(mapOf("GARMIN_PERSONAL_API_KEY" to "ENV-KEY-1c9e"), keyFile)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    /** Setup and inspection as the database owner: sees every row, whatever the scope (ADR 0019 U4). */
    private val jdbc: JdbcTemplate get() = postgres.owner

    @AfterEach
    fun forgetMetadata() {
        jdbc.update("DELETE FROM garmin_connection")
    }

    @Test
    fun `metadata about an earlier key file, expired and rejected, does not make the environment key EXPIRED or INVALID`() {
        jdbc.update(
            "INSERT INTO garmin_connection (user_id, key_set_at, expires_on, rejected_at, rejected_reason) " +
                "VALUES (?, '2020-01-01T00:00:00Z', '2020-06-01', '2020-02-01T00:00:00Z', 'rejected')",
            postgres.ownerId(),
        )

        mvc.get("/api/garmin/connection").andExpect {
            status { isOk() }
            jsonPath("$.state") { value("CONNECTED") }
            jsonPath("$.source") { value("ENVIRONMENT") }
            jsonPath("$.keySetAt") { value(null) }
            jsonPath("$.expiresOn") { value(null) }
            jsonPath("$.rejectedAt") { value(null) }
        }
    }

    @Test
    fun `the connection reports the environment as the source`() {
        mvc.get("/api/garmin/connection").andExpect {
            status { isOk() }
            jsonPath("$.state") { value("CONNECTED") }
            jsonPath("$.source") { value("ENVIRONMENT") }
            jsonPath("$.managedByEnvironment") { value(true) }
        }
    }

    @Test
    fun `PUT is 409 MANAGED_BY_ENVIRONMENT without calling Garmin or writing a file`() {
        mvc.put("/api/garmin/key") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"apiKey":"TEST-KEY-7f3a91"}"""
            header("Origin", ALLOWED_ORIGIN)
        }.andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("MANAGED_BY_ENVIRONMENT") }
        }

        assertThat(garmin.allServeEvents).isEmpty()
        assertThat(keyFile).doesNotExist()
    }

    @Test
    fun `DELETE is 409 MANAGED_BY_ENVIRONMENT and leaves a key file alone`() {
        Files.createDirectories(keyFile.parent)
        Files.writeString(keyFile, "file-key")

        mvc.delete("/api/garmin/key") { header("Origin", ALLOWED_ORIGIN) }.andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("MANAGED_BY_ENVIRONMENT") }
        }

        assertThat(Files.readString(keyFile)).isEqualTo("file-key")
    }

    companion object {
        private val garmin = loopbackWireMock()
        private val keyDir: Path = Files.createTempDirectory("garmincoach-env-key")
        private val keyFile: Path = keyDir.resolve("garmin").resolve("key")

        @JvmStatic
        @DynamicPropertySource
        fun garminUrl(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.garmin.base-url") { garmin.loopbackUrl }
        }

        @JvmStatic
        @AfterAll
        fun cleanUp() {
            garmin.stop()
            keyDir.toFile().deleteRecursively()
        }
    }
}

package dev.opencoach.app.auth

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.OwnerScopeExtension
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.nio.file.Files
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post

private const val PASSWORD = "correct horse battery"

/** ADR 0049 section 3.2: a server whose secrets key is not usable (a malformed `OPENCOACH_SECRETS_KEY`) cannot start a second step: `503 SECRETS_KEY_MISSING`, nothing stored. */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.secrets.key=this-is-not-a-key",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OwnerScopeExtension::class)
@NoOwnerScope
@Import(PostgresTestContainer::class, SecondFactorKeyMissingTest.TestBeans::class)
class SecondFactorKeyMissingTest {

    /** The key file is a temp file: no real key is ever touched. */
    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), Files.createTempDirectory("garmincoach-sf-key").resolve("garmin").resolve("key"))
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    @Test
    fun `setup without a usable secrets key is 503 SECRETS_KEY_MISSING and stores nothing`() {
        val login = mvc.post("/api/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            content = """{"username":"alex","password":"$PASSWORD","client":"WEB"}"""
        }.andReturn().response
        assertThat(login.status).isEqualTo(204)
        val cookie = login.getHeader("Set-Cookie")!!.substringAfter("gc_session=").substringBefore(';')

        val setup = mvc.post("/api/auth/second-factor/setup") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            cookie(Cookie("gc_session", cookie))
            content = """{"password":"$PASSWORD"}"""
        }.andReturn().response

        assertThat(setup.status).isEqualTo(503)
        assertThat(setup.contentAsString).contains("\"code\":\"SECRETS_KEY_MISSING\"")
        assertThat(postgres.owner.queryForObject("SELECT count(*) FROM second_factor", Long::class.java)).isZero()
    }
}

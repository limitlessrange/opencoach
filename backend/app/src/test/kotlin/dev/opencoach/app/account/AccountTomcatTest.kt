package dev.opencoach.app.account

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.PostgresTestContainer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import tools.jackson.databind.json.JsonMapper
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.SQLException
import java.util.Random

/**
 * ADR 0049 section 1.2 on a REAL Tomcat (MockMvc has no connector, no committed response, no closed connection): an error halfway ends the
 * connection, so the browser reports a failed download instead of keeping half a ZIP that looks whole; before the first byte it is a plain 500. The
 * catch-all of the API's error handler must not write its JSON into the ZIP.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=correct horse battery",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@Import(PostgresTestContainer::class, AccountTomcatTest.Failing::class)
@ExtendWith(OutputCaptureExtension::class)
class AccountTomcatTest {

    /** The data of the export: nothing, then a FIT file of 300 kB that cannot be compressed, then [failAt] throws. */
    class FailingData : OwnData {
        @Volatile var failAt: String = "screenshots"

        override fun <T> snapshot(userId: Long, block: (OwnDataReader) -> T): T {
            if (failAt == "open") throw SQLException("open of SECRET-VALUE")
            return read(block)
        }

        private fun <T> read(block: (OwnDataReader) -> T): T = block(object : OwnDataReader {
            override fun rows(table: OwnTable, each: (String) -> Unit) {
                if (failAt == "rows") throw SQLException("row of SECRET-VALUE")
            }

            override fun fitActivityIds() = listOf(1L)
            override fun fit(activityId: Long): ByteArray = ByteArray(300_000).also { Random(7).nextBytes(it) }
            override fun screenshotIds(): List<String> = if (failAt == "screenshots") throw SQLException("row of SECRET-VALUE") else emptyList()
            override fun screenshot(id: String): ByteArray? = null
        })
    }

    @TestConfiguration(proxyBeanMethods = false)
    class Failing {
        @Bean
        @Primary
        fun failingData() = FailingData()
    }

    @LocalServerPort var port: Int = 0
    @Autowired lateinit var data: FailingData

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper.builder().build()

    private fun cookie(): String {
        val login = http.send(
            HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/auth/login")).header("Content-Type", "application/json").header("Origin", ALLOWED_ORIGIN)
                .POST(HttpRequest.BodyPublishers.ofString("""{"username":"alex","password":"correct horse battery","client":"WEB"}""")).build(),
            HttpResponse.BodyHandlers.discarding(),
        )
        return login.headers().firstValue("Set-Cookie").get().substringBefore(';')
    }

    private fun ticket(cookie: String): String {
        val response = http.send(
            HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/account/export")).header("Content-Type", "application/json").header("Origin", ALLOWED_ORIGIN)
                .header("Cookie", cookie).POST(HttpRequest.BodyPublishers.ofString("""{"password":"correct horse battery"}""")).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertThat(response.statusCode()).describedAs(response.body()).isEqualTo(200)
        return json.readTree(response.body()).get("ticket").asString()
    }

    private fun open(cookie: String, ticket: String): HttpResponse<java.io.InputStream> = http.send(
        HttpRequest.newBuilder(URI("http://127.0.0.1:$port/api/account/export/$ticket")).header("Cookie", cookie).GET().build(),
        HttpResponse.BodyHandlers.ofInputStream(),
    )

    private fun hasEndRecord(bytes: ByteArray) = bytes.indices.any { i ->
        i + 3 < bytes.size && bytes[i] == 'P'.code.toByte() && bytes[i + 1] == 'K'.code.toByte() && bytes[i + 2] == 5.toByte() && bytes[i + 3] == 6.toByte()
    }

    @Test
    fun `an error after bytes went out ends the connection, with no end record and no JSON in the ZIP, and frees the slot`(output: CapturedOutput) {
        data.failAt = "screenshots"
        val cookie = cookie()
        val response = open(cookie, ticket(cookie))
        assertThat(response.statusCode()).describedAs("the status went out with the first bytes").isEqualTo(200)
        val received = ByteArrayOutputStream()
        assertThatThrownBy {
            response.body().use { stream ->
                val buffer = ByteArray(8192)
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    received.write(buffer, 0, n)
                }
            }
        }.describedAs("the browser must see a failed download, not a clean end").isInstanceOf(IOException::class.java)

        val bytes = received.toByteArray()
        assertThat(bytes.size).describedAs("the FIT file went out before the error").isGreaterThan(300_000)
        assertThat(hasEndRecord(bytes)).describedAs("no end record").isFalse()
        assertThat(String(bytes, Charsets.ISO_8859_1)).describedAs("the error handler wrote nothing into the ZIP").doesNotContain("problem+json").doesNotContain("\"status\":500")

        // The slot is free again: a new ticket is not EXPORT_BUSY.
        data.failAt = "never"
        val again = open(cookie, ticket(cookie))
        assertThat(again.statusCode()).isEqualTo(200)
        assertThat(hasEndRecord(again.body().use { it.readAllBytes() })).describedAs("a whole export ends with its end record").isTrue()

        assertThat(output.all).contains("stopped after").doesNotContain("SECRET-VALUE").doesNotContain("Unhandled exception in the API")
    }

    @Test
    fun `an error before the first byte is a plain 500 with no ZIP`() {
        data.failAt = "open"
        val cookie = cookie()
        val response = open(cookie, ticket(cookie))
        val body = response.body().use { it.readAllBytes() }
        assertThat(response.statusCode()).isEqualTo(500)
        assertThat(response.headers().firstValue("Content-Type").get()).startsWith("application/problem+json")
        assertThat(response.headers().firstValue("Content-Disposition")).describedAs("the download headers went with the reset").isEmpty()
        assertThat(String(body)).contains("\"status\":500").doesNotContain("SECRET-VALUE")
    }
}

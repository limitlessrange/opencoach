package dev.opencoach.app.account

import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.LogMessages
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.OwnRowSeeder
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.truncateData
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.head
import org.springframework.test.web.servlet.post
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

private const val PASSWORD = "correct horse battery"

/**
 * ADR 0049 section 1.3 end to end (#45), with auth on, against real Postgres under row-level security: the order of the checks, the password
 * that counts in the login limit, the ticket for one session and one use, the bounds, the ZIP of one person and the delete that leaves nothing.
 * Every test makes its own people (the limits are kept per name and per id, in memory, for the life of the context).
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=alex",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "logging.level.dev.opencoach=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, AccountEndToEndTest.TestBeans::class)
@ExtendWith(OutputCaptureExtension::class)
class AccountEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun movableClock() = clock

        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), ownerKeyFile)
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var service: AuthService
    @Autowired lateinit var tickets: ExportTickets

    private val jdbc: JdbcTemplate get() = postgres.owner
    private val json = JsonMapper.builder().build()
    private val passwordHash: String by lazy { service.hash(PASSWORD) }

    private class Person(val id: Long, val name: String)

    @BeforeEach
    fun reset() {
        clock.now = START
        jdbc.update("DELETE FROM app_user WHERE username <> 'alex'")
        jdbc.update("DELETE FROM auth_session")
        jdbc.update("UPDATE app_user SET password_hash = ?, disabled_at = NULL, must_change_password = false WHERE username = 'alex'", passwordHash)
        jdbc.truncateData(ALL_DATA_TABLES)
        Files.deleteIfExists(ownerKeyFile)
        keyDir.resolve("users").toFile().deleteRecursively()
    }

    // --- helpers ---

    private fun freshIp() = "10.4.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"

    private fun newPerson(prefix: String, role: String = "USER", mustChange: Boolean = false): Person {
        val name = "$prefix${names.incrementAndGet()}"
        val id = checkNotNull(
            jdbc.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at, must_change_password) VALUES (?, ?, ?, ?, ?) RETURNING id",
                Long::class.java, name, passwordHash, role, java.sql.Timestamp.from(START), mustChange,
            ),
        )
        return Person(id, name)
    }

    private fun login(name: String, client: String = "APP", password: String = PASSWORD): MvcResult = mvc.post("/api/auth/login") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = """{"username":"$name","password":"$password","client":"$client"}"""
        with { it.also { r -> r.remoteAddr = freshIp() } }
    }.andReturn()

    private fun token(name: String): String {
        val result = login(name)
        assertThat(result.response.status).describedAs("login $name: ${result.response.contentAsString}").isEqualTo(200)
        return json.readTree(result.response.contentAsString).get("token").asString()
    }

    private fun post(path: String, bearer: String?, body: String): MvcResult = mvc.post(path) {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        bearer?.let { header("Authorization", "Bearer $it") }
        content = body
    }.andReturn()

    private fun getAs(path: String, bearer: String?): MvcResult = mvc.get(path) { bearer?.let { header("Authorization", "Bearer $it") } }.andReturn()

    private fun requestExport(bearer: String?, password: String = PASSWORD, lang: String? = null): MvcResult {
        val language = lang?.let { ""","lang":"$it"""" }.orEmpty()
        return post("/api/account/export", bearer, """{"password":"$password"$language}""")
    }

    private fun requestDelete(bearer: String?, password: String = PASSWORD): MvcResult = post("/api/account/delete", bearer, """{"password":"$password"}""")

    private fun ticketOf(result: MvcResult): String {
        assertThat(result.response.status).describedAs(result.response.contentAsString).isEqualTo(200)
        return json.readTree(result.response.contentAsString).get("ticket").asString()
    }

    private fun download(bearer: String?, ticket: String): MvcResult = getAs("/api/account/export/$ticket", bearer)

    private fun MvcResult.code(): String? = Regex(""""code":"([A-Z_]+)"""").find(response.contentAsString)?.groupValues?.get(1)

    private fun MvcResult.expectProblem(status: Int, code: String) {
        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(status)
        assertThat(code()).isEqualTo(code)
        assertThat(response.contentType).startsWith("application/problem+json")
    }

    private fun state(bearer: String): String = json.readTree(getAs("/api/account", bearer).response.contentAsString).get("delete").asString()

    private fun unzip(result: MvcResult): List<Pair<String, ByteArray>> = ZipInputStream(ByteArrayInputStream(result.response.contentAsByteArray)).use { zip ->
        generateSequence { zip.nextEntry }.map { it.name to zip.readAllBytes() }.toList()
    }

    private fun sessionOf(person: Person): Long = checkNotNull(jdbc.queryForObject("SELECT min(id) FROM auth_session WHERE user_id = ?", Long::class.java, person.id))

    private fun seedKey(person: Person) {
        val dir = keyDir.resolve("users").resolve("${person.id}")
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("connect-personal-api-key"), "key-of-${person.name}")
    }

    private fun seedData(person: Person) = assertThat(OwnRowSeeder(jdbc).seed(person.id)).describedAs("tables that could not be seeded").isEmpty()

    private fun rowsOf(person: Person): Long =
        ALL_DATA_TABLES.sumOf { jdbc.queryForObject("SELECT count(*) FROM $it WHERE user_id = ?", Long::class.java, person.id) ?: 0L }

    // --- the state ---

    @Test
    fun `GET account says what deleting would do, from the same guards as the delete`() {
        val owner = token("alex")
        val anna = newPerson("anna")
        val bert = newPerson("bert", "ADMIN")
        assertThat(state(owner)).describedAs("the owner").isEqualTo("OWNER")
        assertThat(state(token(anna.name))).isEqualTo("ALLOWED")
        assertThat(state(token(bert.name))).describedAs("another enabled admin exists").isEqualTo("ALLOWED")
        assertThat(getAs("/api/account", owner).response.contentAsString).isEqualTo("""{"delete":"OWNER"}""")
        jdbc.update("UPDATE app_user SET disabled_at = now() WHERE username = 'alex'")
        assertThat(state(token(bert.name))).describedAs("the only enabled admin left").isEqualTo("LAST_ADMIN")
    }

    // --- the order of the checks ---

    @Test
    fun `without a session every endpoint answers 401 UNAUTHENTICATED, and a ticket alone opens nothing`() {
        val anna = newPerson("anna")
        val bearer = token(anna.name)
        val ticket = ticketOf(requestExport(bearer))
        getAs("/api/account", null).expectProblem(401, "UNAUTHENTICATED")
        requestExport(null).expectProblem(401, "UNAUTHENTICATED")
        download(null, ticket).expectProblem(401, "UNAUTHENTICATED")
        requestDelete(null).expectProblem(401, "UNAUTHENTICATED")
        assertThat(download(bearer, ticket).response.status).describedAs("the ticket was not used up by the refusal").isEqualTo(200)
    }

    @Test
    fun `a person who has to change the password gets 403 PASSWORD_CHANGE_REQUIRED on all four and nothing happens`() {
        val anna = newPerson("anna", mustChange = true)
        val bearer = token(anna.name)
        getAs("/api/account", bearer).expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        requestExport(bearer).expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        download(bearer, "any").expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        requestDelete(bearer).expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Long::class.java, anna.id)).isEqualTo(1L)
    }

    @Test
    fun `a body over the limit is 413 before the shape and before the password`() {
        val bearer = token(newPerson("anna").name)
        val huge = """{"password":"${"a".repeat(1_000_001)}"}"""
        post("/api/account/export", bearer, huge).expectProblem(413, "BODY_TOO_LARGE")
        post("/api/account/delete", bearer, huge).expectProblem(413, "BODY_TOO_LARGE")
    }

    @Test
    fun `the shape comes before the state and the password, and a wrong shape is not a wrong password`() {
        val anna = newPerson("anna")
        val bearer = token(anna.name)
        val shapes = listOf("{}", """{"password":5}""", """{"password":null}""", """{"password":"x","lang":5}""", "not json", "", "[]")
        repeat(3) {
            for (body in shapes) post("/api/account/export", bearer, body).expectProblem(400, "INVALID_PARAMETER")
        }
        for (body in listOf("{}", """{"password":5}""", "not json", "")) post("/api/account/delete", bearer, body).expectProblem(400, "INVALID_PARAMETER")
        // The owner's delete with a wrong shape is still the shape (400), then with a right shape the state (409).
        val owner = token("alex")
        post("/api/account/delete", owner, "{}").expectProblem(400, "INVALID_PARAMETER")
        requestDelete(owner, "wrong").expectProblem(409, "OWNER_PROTECTED")
        // None of it counted as a wrong password: the right one is not locked out.
        assertThat(requestExport(bearer).response.status).isEqualTo(200)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Long::class.java, anna.id)).isEqualTo(1L)
    }

    @Test
    fun `unknown fields are ignored`() {
        val bearer = token(newPerson("anna").name)
        assertThat(post("/api/account/export", bearer, """{"password":"$PASSWORD","lang":"en","extra":[1,2]}""").response.status).isEqualTo(200)
    }

    // --- the password ---

    @Test
    fun `a wrong password is 401 and counts in the login limit, ten of them lock the person out with Retry-After, a right one gives its attempt back`() {
        val anna = newPerson("anna")
        val bearer = token(anna.name)
        repeat(5) { requestExport(bearer, "wrong-$it").expectProblem(401, "INVALID_CREDENTIALS") }
        repeat(5) { requestDelete(bearer, "wrong-$it").expectProblem(401, "INVALID_CREDENTIALS") }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Long::class.java, anna.id)).describedAs("nothing deleted").isEqualTo(1L)

        val locked = requestExport(bearer)
        locked.expectProblem(429, "TOO_MANY_ATTEMPTS")
        assertThat(locked.response.getHeader("Retry-After")).isEqualTo("3600")
        requestDelete(bearer).expectProblem(429, "TOO_MANY_ATTEMPTS")
        // The same limit as the login's: ten wrong passwords at the account endpoints, and the login of that person waits too.
        login(anna.name).expectProblem(429, "TOO_MANY_ATTEMPTS")

        clock.now = START.plusSeconds(3060)
        val later = requestExport(bearer)
        later.expectProblem(429, "TOO_MANY_ATTEMPTS")
        assertThat(later.response.getHeader("Retry-After")).describedAs("540 seconds are left of the hour").isEqualTo("540")

        clock.now = START.plusSeconds(3601)
        assertThat(requestExport(bearer).response.status).isEqualTo(200)
        repeat(4) { assertThat(requestExport(bearer).response.status).describedAs("a right password costs nothing").isEqualTo(200) }
    }

    @Test
    fun `a wrong password at the login counts for the account endpoints too`() {
        val anna = newPerson("anna")
        val bearer = token(anna.name)
        repeat(10) { login(anna.name, password = "wrong-$it").expectProblem(401, "INVALID_CREDENTIALS") }
        requestExport(bearer).expectProblem(429, "TOO_MANY_ATTEMPTS")
    }

    @Test
    fun `the password comes before EXPORT_LIMIT and EXPORT_BUSY`() {
        val anna = newPerson("anna")
        val bearer = token(anna.name)
        val ticket = ticketOf(requestExport(bearer))
        val own = sessionOf(anna)
        val running = tickets.start(ticket, anna.id, own) as ExportTickets.Start.Started
        requestExport(bearer, "wrong").expectProblem(401, "INVALID_CREDENTIALS")
        requestExport(bearer).expectProblem(409, "EXPORT_BUSY")
        running.slot.close()
        repeat(4) { assertThat(requestExport(bearer).response.status).isEqualTo(200) }
        requestExport(bearer, "wrong").expectProblem(401, "INVALID_CREDENTIALS")
    }

    // --- the export ---

    @Test
    fun `HEAD on a download is 405 and the ticket stays good for the GET`() {
        val anna = newPerson("anna")
        val bearer = token(anna.name)
        val ticket = ticketOf(requestExport(bearer))
        val head = mvc.head("/api/account/export/$ticket") { header("Authorization", "Bearer $bearer") }.andReturn()
        assertThat(head.response.status).isEqualTo(405)
        assertThat(head.response.getHeader("Allow")).isEqualTo("GET")
        assertThat(head.response.contentAsByteArray).isEmpty()
        assertThat(download(bearer, ticket).response.status).describedAs("the HEAD did not use the ticket up").isEqualTo(200)
    }

    @Test
    fun `a refused request for a download never logs the ticket`(output: CapturedOutput) {
        val anna = newPerson("anna")
        val bearer = token(anna.name)
        val ticket = ticketOf(requestExport(bearer))
        val refused = mvc.get("/api/account/export/$ticket") {
            header("Authorization", "Bearer $bearer")
            header("Host", "evil.example")
        }.andReturn()
        assertThat(refused.response.status).isEqualTo(403)
        val log = LogMessages.messages(output.all)
        assertThat(log).contains("Rejected GET /api/account/export: ")
        assertThat(output.all).doesNotContain(ticket)
        assertThat(download(bearer, ticket).response.status).describedAs("the refused request did not use it up").isEqualTo(200)
    }

    @Test
    fun `the export gives a ticket, and the ticket gives the ZIP of the person under row-level security, once`(output: CapturedOutput) {
        val anna = newPerson("anna")
        val bert = newPerson("bert")
        seedData(anna)
        seedData(bert)
        val bearer = token(anna.name)

        val issued = requestExport(bearer, lang = "en")
        assertThat(issued.response.status).isEqualTo(200)
        assertThat(issued.response.getHeader("Cache-Control")).isEqualTo("private, no-store")
        val body = json.readTree(issued.response.contentAsString)
        assertThat(body.propertyNames().toList()).containsExactly("ticket", "expiresAt")
        assertThat(body.get("ticket").asString()).hasSize(43).matches("[A-Za-z0-9_-]+")
        assertThat(body.get("expiresAt").asString()).isEqualTo("2026-03-15T10:01:00Z")
        val ticket = body.get("ticket").asString()

        val zip = download(bearer, ticket)
        assertThat(zip.response.status).isEqualTo(200)
        assertThat(zip.response.contentType).isEqualTo("application/zip")
        assertThat(zip.response.getHeader("Content-Disposition")).isEqualTo("attachment; filename=\"opencoach-2026-03-15.zip\"")
        assertThat(zip.response.getHeader("Cache-Control")).isEqualTo("private, no-store")
        assertThat(zip.response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff")
        val entries = unzip(zip)
        assertThat(entries.map { it.first }.take(2)).containsExactly("README.txt", "account.json")
        assertThat(entries.map { it.first }.filter { it.startsWith("data/") }).isEqualTo(OwnTables.EXPORTED.map { "data/${it.name}.json" })
        assertThat(String(entries.first { it.first == "account.json" }.second)).contains("\"username\":\"${anna.name}\"")
        val everything = entries.joinToString("\n") { String(it.second, Charsets.ISO_8859_1) }
        assertThat(everything).contains("S${anna.id}:activity.").doesNotContain("S${bert.id}:").doesNotContain("FIT${bert.id}").doesNotContain("LEAK")
        for (table in OwnTables.EXPORTED) {
            assertThat(json.readTree(String(entries.first { it.first == "data/${table.name}.json" }.second)).size()).describedAs(table.name).isEqualTo(1)
        }
        assertThat(entries.first { it.first == "fit/1.fit" }.second).isEqualTo("FIT${anna.id}-bytes".toByteArray())

        download(bearer, ticket).expectProblem(404, "EXPORT_TICKET_GONE")

        // The log names the user id and counts, never a name, a ticket, a password or a value of a row.
        val lines = LogMessages.messages(output.all).lines().filter { it.contains("Exported user") || it.contains("Password confirmation") }
        assertThat(lines).anyMatch { it.startsWith("Exported user ${anna.id}: ${OwnTables.EXPORTED.size} tables, 1 FIT files, 1 screenshots, ") }
        assertThat(lines.joinToString("\n")).doesNotContain(anna.name, PASSWORD, ticket, "S${anna.id}:")
        assertThat(LogMessages.messages(output.all)).doesNotContain(ticket).doesNotContain(PASSWORD)
    }

    @Test
    fun `lang decides the name of the README, and a missing or unknown one is Dutch`() {
        val bearer = token(newPerson("anna").name)
        fun names(lang: String?) = unzip(download(bearer, ticketOf(requestExport(bearer, lang = lang)))).map { it.first }.take(2)
        assertThat(names(null)).containsExactly("LEESMIJ.txt", "account.json")
        assertThat(names("fr")).containsExactly("LEESMIJ.txt", "account.json")
        assertThat(names("nl")).containsExactly("LEESMIJ.txt", "account.json")
        assertThat(names("en")).containsExactly("README.txt", "account.json")
    }

    @Test
    fun `a ticket works for the session that asked and no other, and used, expired, unknown and foreign are the same 404`() {
        val anna = newPerson("anna")
        val bert = newPerson("bert")
        val first = token(anna.name)
        val second = token(anna.name)
        val other = token(bert.name)
        val ticket = ticketOf(requestExport(first))

        val answers = mutableListOf<String>()
        fun gone(bearer: String, which: String) = download(bearer, which).also {
            it.expectProblem(404, "EXPORT_TICKET_GONE")
            answers += it.response.contentAsString.replace(which, "<ticket>")
        }
        gone(second, ticket)
        gone(other, ticket)
        gone(first, "q0Zt3m9Yk1p7uVbX2sQeR5wLhN8cJdGfA4iToBzKx6E")
        assertThat(download(first, ticket).response.status).describedAs("the refusals did not use it up").isEqualTo(200)
        gone(first, ticket)
        val late = ticketOf(requestExport(first))
        clock.now = START.plusSeconds(60)
        gone(first, late)
        val inTime = ticketOf(requestExport(first))
        clock.now = START.plusSeconds(119)
        assertThat(download(first, inTime).response.status).describedAs("59 seconds old").isEqualTo(200)
        assertThat(answers.toSet()).describedAs("one and the same answer").hasSize(1)
    }

    @Test
    fun `at most five tickets in 24 hours, then 429 EXPORT_LIMIT with the wait in Retry-After`() {
        val bearer = token(newPerson("anna").name)
        repeat(5) { assertThat(requestExport(bearer).response.status).isEqualTo(200) }
        val sixth = requestExport(bearer)
        sixth.expectProblem(429, "EXPORT_LIMIT")
        assertThat(sixth.response.getHeader("Retry-After")).isEqualTo("86400")
        clock.now = START.plus(Duration.ofHours(12))
        assertThat(requestExport(bearer).response.getHeader("Retry-After")).isEqualTo("43200")
        clock.now = START.plus(Duration.ofHours(24))
        assertThat(requestExport(bearer).response.status).isEqualTo(200)
    }

    @Test
    fun `a download that is busy is 409 EXPORT_BUSY and does not use the ticket up, per person and on the server`() {
        val anna = newPerson("anna")
        val bearer = token(anna.name)
        val waiting = ticketOf(requestExport(bearer))
        val running = tickets.start(ticketOf(requestExport(bearer)), anna.id, sessionOf(anna)) as ExportTickets.Start.Started
        download(bearer, waiting).expectProblem(409, "EXPORT_BUSY")
        running.slot.close()
        assertThat(download(bearer, waiting).response.status).describedAs("the ticket was still there").isEqualTo(200)

        // Two downloads on the server: a third person has to wait.
        val bert = newPerson("bert")
        val carl = newPerson("carl")
        val dora = newPerson("dora")
        val slots = listOf(bert, carl).map { who ->
            val t = token(who.name)
            tickets.start(ticketOf(requestExport(t)), who.id, sessionOf(who)) as ExportTickets.Start.Started
        }
        val doraToken = token(dora.name)
        requestExport(doraToken).expectProblem(409, "EXPORT_BUSY")
        slots.forEach { it.slot.close() }
        assertThat(requestExport(doraToken).response.status).isEqualTo(200)
    }

    // --- the delete ---

    @Test
    fun `deleting your own account leaves no row, session, key file or other data of yours, and none of anyone else's is touched`() {
        val anna = newPerson("anna")
        val bert = newPerson("bert")
        seedData(anna)
        seedData(bert)
        seedKey(anna)
        seedKey(bert)
        val app = token(anna.name)
        val web = login(anna.name, "WEB").response.getHeader("Set-Cookie")!!.substringAfter("gc_session=").substringBefore(';')
        val bertToken = token(bert.name)
        val bertRows = rowsOf(bert)
        assertThat(rowsOf(anna)).isGreaterThan(0)

        val deleted = requestDelete(app)
        assertThat(deleted.response.status).isEqualTo(204)
        assertThat(deleted.response.getHeader("Set-Cookie")).describedAs("a bearer token has no cookie to clear").isNull()

        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Long::class.java, anna.id)).isZero()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_session WHERE user_id = ?", Long::class.java, anna.id)).describedAs("both sessions").isZero()
        assertThat(rowsOf(anna)).describedAs("rows in every data table").isZero()
        assertThat(Files.exists(keyDir.resolve("users").resolve("${anna.id}"))).describedAs("the key directory").isFalse()
        assertThat(rowsOf(bert)).isEqualTo(bertRows)
        assertThat(Files.readString(keyDir.resolve("users").resolve("${bert.id}").resolve("connect-personal-api-key"))).isEqualTo("key-of-${bert.name}")
        assertThat(state(bertToken)).isEqualTo("ALLOWED")

        getAs("/api/account", app).expectProblem(401, "UNAUTHENTICATED")
        mvc.get("/api/account") { cookie(Cookie("gc_session", web)) }.andReturn().expectProblem(401, "UNAUTHENTICATED")
        requestDelete(app).expectProblem(401, "UNAUTHENTICATED")
        login(anna.name).expectProblem(401, "INVALID_CREDENTIALS")
    }

    @Test
    fun `a web session clears its cookie when the account is deleted`() {
        val anna = newPerson("anna")
        val web = login(anna.name, "WEB").response.getHeader("Set-Cookie")!!.substringAfter("gc_session=").substringBefore(';')
        val result = mvc.post("/api/account/delete") {
            contentType = MediaType.APPLICATION_JSON
            header("Origin", ALLOWED_ORIGIN)
            cookie(Cookie("gc_session", web))
            content = """{"password":"$PASSWORD"}"""
        }.andReturn()
        assertThat(result.response.status).isEqualTo(204)
        assertThat(result.response.getHeader("Set-Cookie")).startsWith("gc_session=;").contains("Max-Age=0")
    }

    @Test
    fun `the owner and the last enabled admin are refused with 409 before the password, and it costs no attempt`() {
        val owner = token("alex")
        val bert = newPerson("bert", "ADMIN")
        seedKey(bert)
        repeat(12) { requestDelete(owner, "wrong-$it").expectProblem(409, "OWNER_PROTECTED") }
        requestDelete(owner).expectProblem(409, "OWNER_PROTECTED")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE username = 'alex'", Long::class.java)).isEqualTo(1L)

        val bertToken = token(bert.name)
        jdbc.update("UPDATE app_user SET disabled_at = now() WHERE username = 'alex'")
        repeat(12) { requestDelete(bertToken, "wrong-$it").expectProblem(409, "LAST_ADMIN") }
        requestDelete(bertToken).expectProblem(409, "LAST_ADMIN")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Long::class.java, bert.id)).isEqualTo(1L)
        assertThat(Files.exists(keyDir.resolve("users").resolve("${bert.id}"))).describedAs("the key stays").isTrue()
        // ... and the wrong password counted nothing: with the owner enabled again the right password deletes at once.
        jdbc.update("UPDATE app_user SET disabled_at = NULL WHERE username = 'alex'")
        assertThat(requestDelete(bertToken).response.status).isEqualTo(204)
        assertThat(Files.exists(keyDir.resolve("users").resolve("${bert.id}"))).isFalse()
    }

    @Test
    fun `the log of a delete names the user id and no name or password`(output: CapturedOutput) {
        val anna = newPerson("anna")
        val bearer = token(anna.name)
        requestDelete(bearer, "wrong-password-LEAK").expectProblem(401, "INVALID_CREDENTIALS")
        assertThat(requestDelete(bearer).response.status).isEqualTo(204)
        val lines = LogMessages.messages(output.all).lines().filter { it.contains("Password confirmation") || it.contains("deleted their own account") }
        assertThat(lines).contains("Password confirmation refused: wrong password (user ${anna.id})", "User deleted their own account: user ${anna.id} with all their data")
        assertThat(lines.joinToString("\n")).doesNotContain(anna.name, "LEAK", PASSWORD)
    }

    companion object {
        private val START: Instant = Instant.parse("2026-03-15T10:00:00Z")
        private val ips = AtomicInteger()
        private val names = AtomicInteger()
        private val clock = MutableClock(START)
        private val keyDir: Path = Files.createTempDirectory("garmincoach-account-key")
        private val ownerKeyFile: Path = keyDir.resolve("connect-personal-api-key")
    }
}

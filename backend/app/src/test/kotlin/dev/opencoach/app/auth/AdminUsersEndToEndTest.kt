package dev.opencoach.app.auth

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.DATA_TABLES
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.rowsPerTable
import dev.opencoach.app.support.seedEveryDataTable
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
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
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"
private const val INITIAL = "initial password 1"
private const val OWN = "my own password 22"

/**
 * ADR 0019 section 6, U8 and U9 end to end, with auth on, against real Postgres: user management by an admin, the
 * protections (self, owner, last admin), sessions that end on disable and reset, delete with all data and the key
 * directory, and the password-change gate. The key files live in a temp directory; no test reaches Garmin.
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
        "logging.level.org.springframework.web=DEBUG",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(PostgresTestContainer::class, AdminUsersEndToEndTest.TestBeans::class)
@ExtendWith(OutputCaptureExtension::class)
class AdminUsersEndToEndTest {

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

    private val jdbc: JdbcTemplate get() = postgres.owner
    private val json = JsonMapper.builder().build()
    private val passwordHash: String by lazy { service.hash(PASSWORD) }
    private val ownerId: Long get() = postgres.ownerId()

    @BeforeEach
    fun reset() {
        clock.now = START
        jdbc.update("DELETE FROM app_user WHERE username <> 'alex'")
        jdbc.update("DELETE FROM auth_session")
        jdbc.update("DELETE FROM recovery_code")
        jdbc.update("DELETE FROM second_factor")
        jdbc.update("UPDATE app_user SET password_hash = ?, disabled_at = NULL, must_change_password = false WHERE username = 'alex'", passwordHash)
        // activity_feel (V36, ADR 0031) references activity, so it goes in the same TRUNCATE.
        jdbc.update("TRUNCATE ${(DATA_TABLES + "activity_feel").joinToString()}")
        Files.deleteIfExists(ownerKeyFile)
        keyDir.resolve("users").toFile().deleteRecursively()
    }

    // --- helpers ---

    private fun freshIp() = "10.2.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"

    private fun login(username: String = "alex", password: String = PASSWORD): MvcResult = mvc.post("/api/auth/login") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        content = """{"username":"$username","password":"$password","client":"APP"}"""
        with { it.also { r -> r.remoteAddr = freshIp() } }
    }.andReturn()

    private fun token(username: String = "alex", password: String = PASSWORD): String {
        val result = login(username, password)
        assertThat(result.response.status).describedAs("login $username").isEqualTo(200)
        return json.readTree(result.response.contentAsString).get("token").asString()
    }

    /** A user straight in the database (no change required), for tests that are not about creating one. */
    private fun insertUser(username: String, role: Role = Role.USER): Long = checkNotNull(
        jdbc.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, ?, ?, ?) RETURNING id",
            Long::class.java, username, passwordHash, role.name, java.sql.Timestamp.from(START),
        ),
    )

    private fun getUsers(bearer: String): MvcResult = mvc.get("/api/admin/users") { header("Authorization", "Bearer $bearer") }.andReturn()

    private fun createUser(bearer: String, body: String): MvcResult = mvc.post("/api/admin/users") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        header("Authorization", "Bearer $bearer")
        content = body
    }.andReturn()

    private fun setDisabled(bearer: String, id: Any, body: String): MvcResult = mvc.put("/api/admin/users/$id/disabled") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        header("Authorization", "Bearer $bearer")
        content = body
    }.andReturn()

    private fun deleteUser(bearer: String, id: Any): MvcResult = mvc.delete("/api/admin/users/$id") {
        header("Origin", ALLOWED_ORIGIN)
        header("Authorization", "Bearer $bearer")
    }.andReturn()

    private fun resetPassword(bearer: String, id: Any, body: String): MvcResult = mvc.put("/api/admin/users/$id/password") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        header("Authorization", "Bearer $bearer")
        content = body
    }.andReturn()

    private fun changeOwnPassword(bearer: String, current: String, new: String): MvcResult = mvc.put("/api/auth/password") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        header("Authorization", "Bearer $bearer")
        content = """{"currentPassword":"$current","newPassword":"$new"}"""
        with { it.also { r -> r.remoteAddr = freshIp() } }
    }.andReturn()

    private fun home(bearer: String): MvcResult = mvc.get("/api/home") { header("Authorization", "Bearer $bearer") }.andReturn()

    private fun session(bearer: String): JsonNode =
        json.readTree(mvc.get("/api/auth/session") { header("Authorization", "Bearer $bearer") }.andReturn().response.contentAsString)

    private fun MvcResult.code(): String? = Regex(""""code":"([A-Z_]+)"""").find(response.contentAsString)?.groupValues?.get(1)

    private fun MvcResult.expectProblem(status: Int, code: String) {
        assertThat(response.status).describedAs(response.contentAsString).isEqualTo(status)
        assertThat(code()).isEqualTo(code)
        assertThat(response.contentType).startsWith("application/problem+json")
    }

    private fun usersJson(bearer: String): JsonNode {
        val result = getUsers(bearer)
        assertThat(result.response.status).isEqualTo(200)
        return json.readTree(result.response.contentAsString)
    }

    private fun JsonNode.byName(name: String): JsonNode = values().first { it.get("username").asString() == name }

    /** Seeds one row in every data table for [userId], over the owner connection (no RLS). */
    private fun seedDataOf(userId: Long, activityId: Long) = jdbc.seedEveryDataTable(userId, activityId)

    // --- GET ---

    @Test
    fun `the list holds every user by id with account facts only, a key per user and lastSyncAt from the newest successful run`() {
        val anna = insertUser("anna")
        val bert = insertUser("bert", Role.ADMIN)
        Files.createDirectories(ownerKeyFile.parent)
        Files.writeString(ownerKeyFile, "owner-key-LEAKCHECK")
        Files.createDirectories(keyDir.resolve("users").resolve("$anna"))
        Files.writeString(keyDir.resolve("users").resolve("$anna").resolve("connect-personal-api-key"), "anna-key-LEAKCHECK")
        // anna: a newer PARTIAL beats an older SUCCEEDED; a still newer FAILED and RUNNING run do not count.
        for ((status, started, finished) in listOf(
            Triple("SUCCEEDED", "2026-03-14T07:30:00Z", "2026-03-14T07:35:00Z"),
            Triple("PARTIAL", "2026-03-15T07:30:00Z", "2026-03-15T07:40:00Z"),
            Triple("FAILED", "2026-03-15T09:30:00Z", "2026-03-15T09:31:00Z"),
            Triple("RUNNING", "2026-03-15T09:45:00Z", null),
        )) {
            jdbc.update(
                "INSERT INTO sync_run (user_id, trigger, status, started_at, finished_at) VALUES (?, 'SCHEDULED', ?, ?::timestamptz, ?::timestamptz)",
                anna, status, started, finished,
            )
        }
        // bert only failed: never synced.
        jdbc.update("INSERT INTO sync_run (user_id, trigger, status, started_at, finished_at) VALUES (?, 'MANUAL', 'FAILED', now(), now())", bert)
        jdbc.update("UPDATE app_user SET disabled_at = now(), must_change_password = true WHERE id = ?", bert)

        val result = getUsers(token())
        assertThat(result.response.status).isEqualTo(200)
        val users = json.readTree(result.response.contentAsString)
        assertThat(users.values().map { it.get("id").asLong() }).containsExactly(ownerId, anna, bert)
        assertThat(users.values().map { it.get("username").asString() }).containsExactly("alex", "anna", "bert")
        for (user in users.values()) {
            assertThat(user.propertyNames().toList()).containsExactlyInAnyOrder(
                "id", "username", "role", "createdAt", "disabled", "hasGarminKey", "lastSyncAt", "mustChangePassword", "secondFactor",
            )
        }
        assertThat(users.byName("alex").let { listOf(it.get("role").asString(), it.get("hasGarminKey").asBoolean(), it.get("disabled").asBoolean()) })
            .containsExactly("ADMIN", true, false)
        assertThat(users.byName("alex").get("lastSyncAt").isNull).isTrue()
        users.byName("anna").let {
            assertThat(it.get("role").asString()).isEqualTo("USER")
            assertThat(it.get("hasGarminKey").asBoolean()).isTrue()
            assertThat(it.get("lastSyncAt").asString()).isEqualTo("2026-03-15T07:40:00Z")
            assertThat(it.get("createdAt").asString()).isEqualTo("2026-03-15T10:00:00Z")
            assertThat(it.get("mustChangePassword").asBoolean()).isFalse()
        }
        users.byName("bert").let {
            assertThat(it.get("hasGarminKey").asBoolean()).isFalse()
            assertThat(it.get("lastSyncAt").isNull).describedAs("no successful run").isTrue()
            assertThat(it.get("disabled").asBoolean()).isTrue()
            assertThat(it.get("mustChangePassword").asBoolean()).isTrue()
        }
        assertThat(result.response.contentAsString).doesNotContain("LEAKCHECK").doesNotContain(passwordHash).doesNotContain("\$2a\$")
    }

    @Test
    fun `without a key file the owner has no key, and a user's key elsewhere than their own directory does not count`() {
        val anna = insertUser("anna")
        Files.createDirectories(keyDir.resolve("users"))
        Files.writeString(keyDir.resolve("users").resolve("connect-personal-api-key"), "stray")
        val users = usersJson(token())
        assertThat(users.byName("alex").get("hasGarminKey").asBoolean()).isFalse()
        assertThat(users.byName("anna").get("hasGarminKey").asBoolean()).isFalse()
        assertThat(users.byName("anna").get("id").asLong()).isEqualTo(anna)
        Files.delete(keyDir.resolve("users").resolve("connect-personal-api-key"))
    }

    // --- access ---

    @Test
    fun `a USER gets 403 ADMIN_REQUIRED on every admin endpoint, and no session gets 401`() {
        val anna = insertUser("anna")
        val bert = insertUser("bert")
        val user = token("anna")
        getUsers(user).expectProblem(403, "ADMIN_REQUIRED")
        createUser(user, """{"username":"carl","initialPassword":"$INITIAL","role":"USER"}""").expectProblem(403, "ADMIN_REQUIRED")
        createUser(user, """{"username":""").expectProblem(403, "ADMIN_REQUIRED") // even an unreadable body
        setDisabled(user, bert, """{"disabled":true}""").expectProblem(403, "ADMIN_REQUIRED")
        setDisabled(user, 999_999, """{"disabled":true}""").expectProblem(403, "ADMIN_REQUIRED")
        deleteUser(user, bert).expectProblem(403, "ADMIN_REQUIRED")
        resetPassword(user, bert, """{"initialPassword":"$INITIAL"}""").expectProblem(403, "ADMIN_REQUIRED")
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id IN (?, ?) AND disabled_at IS NULL", Long::class.java, anna, bert)).isEqualTo(2)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE username = 'carl'", Long::class.java)).isZero()

        mvc.get("/api/admin/users").andReturn().expectProblem(401, "UNAUTHENTICATED")
    }

    @Test
    fun `an unknown, non-numeric or other id is 404 USER_NOT_FOUND`() {
        val admin = token()
        for (id in listOf("999999", "0", "-1", "abc")) {
            setDisabled(admin, id, """{"disabled":true}""").expectProblem(404, "USER_NOT_FOUND")
            deleteUser(admin, id).expectProblem(404, "USER_NOT_FOUND")
            resetPassword(admin, id, """{"initialPassword":"$INITIAL"}""").expectProblem(404, "USER_NOT_FOUND")
        }
        // U17 order: USER_NOT_FOUND comes before the shape of the body (a readable body of the wrong shape).
        setDisabled(admin, "999999", """{"disabled":"x"}""").expectProblem(404, "USER_NOT_FOUND")
        setDisabled(admin, "abc", """{"disabled":1}""").expectProblem(404, "USER_NOT_FOUND")
        resetPassword(admin, "999999", """{"initialPassword":1}""").expectProblem(404, "USER_NOT_FOUND")
        // ... and an existing user with that body is the shape error.
        setDisabled(admin, ownerId, """{"disabled":"x"}""").expectProblem(400, "INVALID_USER")
        resetPassword(admin, ownerId, """{"initialPassword":1}""").expectProblem(400, "INVALID_USER")
    }

    @Test
    fun `an unknown id is 404 USER_NOT_FOUND before an unparseable body, which stays 400 INVALID_USER for a known id`() {
        // ADR 0019 U19.4 (Z5): the id is checked before the body, also when the body cannot be read at all.
        val admin = token()
        val anna = insertUser("anna")
        for (body in listOf("""{"disabled":""", "not json", "")) {
            for (id in listOf("999999", "0", "abc")) {
                setDisabled(admin, id, body).expectProblem(404, "USER_NOT_FOUND")
                resetPassword(admin, id, body.replace("disabled", "initialPassword")).expectProblem(404, "USER_NOT_FOUND")
            }
            setDisabled(admin, anna, body).expectProblem(400, "INVALID_USER")
            resetPassword(admin, anna, body.replace("disabled", "initialPassword")).expectProblem(400, "INVALID_USER")
        }
        // The checks before the id keep their place: a non-admin is refused before the id is looked at.
        setDisabled(token("anna"), "999999", "not json").expectProblem(403, "ADMIN_REQUIRED")
        createUser(admin, "not json").expectProblem(400, "INVALID_USER")
        assertThat(jdbc.queryForObject("SELECT disabled_at IS NULL FROM app_user WHERE id = ?", Boolean::class.java, anna)).isTrue()
    }

    // --- POST ---

    @Test
    fun `creating a user normalises the name, answers 201 with the item and requires a password change`() {
        val result = createUser(token(), """{"username":"  New.User_1 ","initialPassword":"$INITIAL","role":"USER"}""")
        assertThat(result.response.status).isEqualTo(201)
        val item = json.readTree(result.response.contentAsString)
        assertThat(item.get("username").asString()).isEqualTo("new.user_1")
        assertThat(item.get("role").asString()).isEqualTo("USER")
        assertThat(item.get("disabled").asBoolean()).isFalse()
        assertThat(item.get("hasGarminKey").asBoolean()).isFalse()
        assertThat(item.get("lastSyncAt").isNull).isTrue()
        assertThat(item.get("mustChangePassword").asBoolean()).isTrue()
        assertThat(item.get("createdAt").asString()).isEqualTo("2026-03-15T10:00:00Z")
        assertThat(item.get("secondFactor").asBoolean()).isFalse()
        assertThat(item.propertyNames().toList()).hasSize(9)
        assertThat(usersJson(token()).values().last().get("id").asLong()).isEqualTo(item.get("id").asLong())

        assertThat(login("new.user_1", INITIAL).response.status).isEqualTo(200)
        val admin = createUser(token(), """{"username":"second-admin","initialPassword":"$INITIAL","role":"ADMIN"}""")
        assertThat(admin.response.status).isEqualTo(201)
        assertThat(json.readTree(admin.response.contentAsString).get("role").asString()).isEqualTo("ADMIN")
    }

    @Test
    fun `creating a user refuses a bad name, a taken name, a bad password and a bad role or shape`() {
        val admin = token()
        insertUser("anna")
        fun create(username: String, password: String = INITIAL, role: String = "\"USER\"") =
            createUser(admin, """{"username":"$username","initialPassword":"$password","role":$role}""")

        for (bad in listOf("ab", "a".repeat(41), "has space", "émile", "slash/name", "")) {
            create(bad).expectProblem(400, "INVALID_USERNAME")
        }
        create("anna").expectProblem(409, "USERNAME_TAKEN")
        create(" ANNA ").expectProblem(409, "USERNAME_TAKEN")
        create("alex").expectProblem(409, "USERNAME_TAKEN")
        create("carl", password = "short").expectProblem(400, "PASSWORD_TOO_SHORT")
        create("carl", password = "x".repeat(73)).expectProblem(400, "PASSWORD_TOO_LONG")
        for (role in listOf("\"admin\"", "\"OWNER\"", "null", "1", "[\"USER\"]")) {
            create("carl", role = role).expectProblem(400, "INVALID_USER")
        }
        for (body in listOf(
            """{"initialPassword":"$INITIAL","role":"USER"}""",
            """{"username":"carl","role":"USER"}""",
            """{"username":123,"initialPassword":"$INITIAL","role":"USER"}""",
            """{"username":"carl","initialPassword":{"a":1},"role":"USER"}""",
            """["carl"]""",
            """{"username":"carl",""",
            "",
        )) {
            createUser(admin, body).expectProblem(400, "INVALID_USER")
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE username = 'carl'", Long::class.java)).isZero()
    }

    // --- PUT disabled ---

    @Test
    fun `disabling ends the user's sessions at once and enabling again lets them log in`() {
        val anna = insertUser("anna")
        val annaToken = token("anna")
        assertThat(home(annaToken).response.status).isEqualTo(200)
        val admin = token()

        assertThat(setDisabled(admin, anna, """{"disabled":true}""").response.status).isEqualTo(204)
        assertThat(home(annaToken).response.status).isEqualTo(401)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_session WHERE user_id = ?", Long::class.java, anna)).isZero()
        assertThat(login("anna").response.status).isEqualTo(401)
        assertThat(usersJson(admin).byName("anna").get("disabled").asBoolean()).isTrue()
        assertThat(setDisabled(admin, anna, """{"disabled":true}""").response.status).describedAs("again").isEqualTo(204)

        assertThat(setDisabled(admin, anna, """{"disabled":false}""").response.status).isEqualTo(204)
        assertThat(usersJson(admin).byName("anna").get("disabled").asBoolean()).isFalse()
        assertThat(home(token("anna")).response.status).isEqualTo(200)
        assertThat(home(admin).response.status).describedAs("the admin's own session is untouched").isEqualTo(200)
    }

    @Test
    fun `the own account and the owner cannot be disabled or deleted`() {
        val bert = insertUser("bert", Role.ADMIN)
        val owner = token()
        setDisabled(owner, ownerId, """{"disabled":true}""").expectProblem(409, "CANNOT_CHANGE_SELF")
        deleteUser(owner, ownerId).expectProblem(409, "CANNOT_CHANGE_SELF")

        val otherAdmin = token("bert")
        setDisabled(otherAdmin, ownerId, """{"disabled":true}""").expectProblem(409, "OWNER_PROTECTED")
        deleteUser(otherAdmin, ownerId).expectProblem(409, "OWNER_PROTECTED")
        setDisabled(otherAdmin, bert, """{"disabled":true}""").expectProblem(409, "CANNOT_CHANGE_SELF")

        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE disabled_at IS NULL", Long::class.java)).isEqualTo(2)
        assertThat(home(owner).response.status).isEqualTo(200)
        assertThat(home(otherAdmin).response.status).isEqualTo(200)
    }

    @Test
    fun `a disabled flag that is not a boolean is 400 INVALID_USER`() {
        val anna = insertUser("anna")
        val admin = token()
        for (body in listOf("""{}""", """{"disabled":"true"}""", """{"disabled":1}""", """{"disabled":null}""", "")) {
            setDisabled(admin, anna, body).expectProblem(400, "INVALID_USER")
        }
        assertThat(jdbc.queryForObject("SELECT disabled_at IS NULL FROM app_user WHERE id = ?", Boolean::class.java, anna)).isTrue()
    }

    // --- DELETE ---

    @Test
    fun `deleting a user removes them, their sessions, ALL their data and their key directory, and nobody else's`() {
        val anna = insertUser("anna")
        val annaToken = token("anna")
        seedDataOf(ownerId, activityId = 1)
        seedDataOf(anna, activityId = 2)
        val annaDir = keyDir.resolve("users").resolve("$anna")
        Files.createDirectories(annaDir)
        Files.writeString(annaDir.resolve("connect-personal-api-key"), "anna-key")
        Files.writeString(annaDir.resolve(".key-left-over.tmp"), "x")
        assertThat(jdbc.rowsPerTable(anna)).isEqualTo(DATA_TABLES.associateWith { listOf(2L, 1L) })

        assertThat(deleteUser(token(), anna).response.status).isEqualTo(204)

        assertThat(jdbc.rowsPerTable(anna)).isEqualTo(DATA_TABLES.associateWith { listOf(1L, 0L) })
        assertThat(jdbc.rowsPerTable(ownerId)).isEqualTo(DATA_TABLES.associateWith { listOf(1L, 1L) })
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Long::class.java, anna)).isZero()
        assertThat(home(annaToken).response.status).isEqualTo(401)
        assertThat(annaDir).doesNotExist()
        assertThat(keyDir.resolve("users")).exists()
        assertThat(usersJson(token()).values().map { it.get("username").asString() }).containsExactly("alex")
        deleteUser(token(), anna).expectProblem(404, "USER_NOT_FOUND")
    }

    // --- PUT password (admin reset) and the gate ---

    @Test
    fun `a password reset ends the user's sessions and forces a change, which the gate enforces until it is done`() {
        val anna = insertUser("anna")
        val old = token("anna")
        assertThat(resetPassword(token(), anna, """{"initialPassword":"$INITIAL"}""").response.status).isEqualTo(204)
        assertThat(home(old).response.status).describedAs("old session ended").isEqualTo(401)
        assertThat(login("anna", PASSWORD).response.status).describedAs("old password").isEqualTo(401)

        val fresh = token("anna", INITIAL)
        home(fresh).expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        assertThat(home(fresh).response.contentAsString)
            .isEqualTo("""{"type":"about:blank","title":"Forbidden","status":403,"code":"PASSWORD_CHANGE_REQUIRED"}""")
        mvc.get("/api/sync/status") { header("Authorization", "Bearer $fresh") }.andReturn().expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        val sessionBefore = session(fresh)
        assertThat(sessionBefore.get("authenticated").asBoolean()).isTrue()
        assertThat(sessionBefore.get("user").get("mustChangePassword").asBoolean()).isTrue()

        changeOwnPassword(fresh, INITIAL, INITIAL).expectProblem(400, "PASSWORD_UNCHANGED")
        home(fresh).expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        assertThat(changeOwnPassword(fresh, INITIAL, OWN).response.status).isEqualTo(204)
        assertThat(home(fresh).response.status).isEqualTo(200)
        assertThat(session(fresh).get("user").get("mustChangePassword").asBoolean()).isFalse()
        assertThat(jdbc.queryForObject("SELECT must_change_password FROM app_user WHERE id = ?", Boolean::class.java, anna)).isFalse()
    }

    // --- the second step (ADR 0049 section 3.5) ---

    private fun giveSecondFactor(userId: Long) {
        jdbc.update(
            "INSERT INTO second_factor (user_id, secret_nonce, secret_ciphertext, created_at, confirmed_at) VALUES (?, decode('000000000000000000000000', 'hex'), decode('00', 'hex'), now(), now())",
            userId,
        )
        for (n in 1..2) jdbc.update("INSERT INTO recovery_code (user_id, code_sha256) VALUES (?, ?)", userId, n.toString().repeat(64))
    }

    private fun rowsOf(userId: Long): Pair<Int, Int> = Pair(
        checkNotNull(jdbc.queryForObject("SELECT count(*) FROM second_factor WHERE user_id = ?", Int::class.java, userId)),
        checkNotNull(jdbc.queryForObject("SELECT count(*) FROM recovery_code WHERE user_id = ?", Int::class.java, userId)),
    )

    private fun resetSecondFactor(bearer: String, id: Any): MvcResult = mvc.delete("/api/admin/users/$id/second-factor") {
        header("Authorization", "Bearer $bearer")
        header("Origin", ALLOWED_ORIGIN)
    }.andReturn()

    @Test
    fun `the list says per person whether the second step is on, and only a confirmed one counts`() {
        val anna = insertUser("anna")
        val bert = insertUser("bert")
        insertUser("carl")
        giveSecondFactor(anna)
        giveSecondFactor(bert)
        jdbc.update("UPDATE second_factor SET confirmed_at = NULL WHERE user_id = ?", bert)
        val list = usersJson(token())
        assertThat(list.byName("anna").get("secondFactor").asBoolean()).isTrue()
        assertThat(list.byName("bert").get("secondFactor").asBoolean()).describedAs("started, not confirmed").isFalse()
        assertThat(list.byName("carl").get("secondFactor").asBoolean()).isFalse()
        assertThat(list.byName("alex").get("secondFactor").asBoolean()).isFalse()
    }

    @Test
    fun `an admin's reset empties both tables of the person, ends all their sessions and leaves the password and everybody else alone`() {
        val anna = insertUser("anna")
        val carl = insertUser("carl")
        val annaToken = token("anna")
        val carlToken = token("carl")
        giveSecondFactor(anna)
        giveSecondFactor(carl)
        val admin = token()

        assertThat(resetSecondFactor(admin, anna).response.status).isEqualTo(204)

        assertThat(rowsOf(anna)).isEqualTo(0 to 0)
        assertThat(rowsOf(carl)).describedAs("another person's step stays").isEqualTo(1 to 2)
        assertThat(home(annaToken).response.status).describedAs("her session ended").isEqualTo(401)
        assertThat(home(carlToken).response.status).isEqualTo(200)
        assertThat(login("anna").response.status).describedAs("the password is the same").isEqualTo(200)
    }

    @Test
    fun `an admin's reset is 204 also when the person had no second step, and still ends the sessions`() {
        val anna = insertUser("anna")
        val annaToken = token("anna")
        assertThat(resetSecondFactor(token(), anna).response.status).isEqualTo(204)
        assertThat(resetSecondFactor(token(), anna).response.status).isEqualTo(204)
        assertThat(home(annaToken).response.status).isEqualTo(401)
    }

    @Test
    fun `an admin cannot reset their own second step, 409 CANNOT_CHANGE_SELF, and nothing changes`() {
        val owner = token()
        giveSecondFactor(ownerId)
        resetSecondFactor(owner, ownerId).expectProblem(409, "CANNOT_CHANGE_SELF")
        assertThat(rowsOf(ownerId)).isEqualTo(1 to 2)
        assertThat(home(owner).response.status).describedAs("the session stays").isEqualTo(200)
    }

    @Test
    fun `the reset of a second step has the checks of the other admin endpoints in their order`() {
        val anna = insertUser("anna")
        val annaToken = token("anna", PASSWORD)
        giveSecondFactor(anna)
        mvc.delete("/api/admin/users/$anna/second-factor") { header("Origin", ALLOWED_ORIGIN) }.andReturn().expectProblem(401, "UNAUTHENTICATED")
        resetSecondFactor(annaToken, anna).expectProblem(403, "ADMIN_REQUIRED")
        val admin = token()
        resetSecondFactor(admin, 987654).expectProblem(404, "USER_NOT_FOUND")
        resetSecondFactor(admin, "abc").expectProblem(404, "USER_NOT_FOUND")
        resetSecondFactor(admin, 0).expectProblem(404, "USER_NOT_FOUND")
        assertThat(rowsOf(anna)).describedAs("nothing of the refused calls changed it").isEqualTo(1 to 2)
    }

    @Test
    fun `a new initial password from an admin leaves the second step on, only the reset takes it off`() {
        val anna = insertUser("anna")
        giveSecondFactor(anna)
        assertThat(resetPassword(token(), anna, """{"initialPassword":"$INITIAL"}""").response.status).isEqualTo(204)
        assertThat(rowsOf(anna)).isEqualTo(1 to 2)
    }

    @Test
    fun `a password reset follows the password rules and changes nothing when refused`() {
        val anna = insertUser("anna")
        val annaToken = token("anna")
        val admin = token()
        resetPassword(admin, anna, """{"initialPassword":"short"}""").expectProblem(400, "PASSWORD_TOO_SHORT")
        resetPassword(admin, anna, """{"initialPassword":"${"x".repeat(73)}"}""").expectProblem(400, "PASSWORD_TOO_LONG")
        resetPassword(admin, anna, """{"initialPassword":12345678901234}""").expectProblem(400, "INVALID_USER")
        resetPassword(admin, anna, """{}""").expectProblem(400, "INVALID_USER")
        assertThat(home(annaToken).response.status).isEqualTo(200)
        assertThat(jdbc.queryForObject("SELECT must_change_password FROM app_user WHERE id = ?", Boolean::class.java, anna)).isFalse()
    }

    @Test
    fun `a created user is held by the gate everywhere but the auth endpoints until they choose their own password`() {
        val admin = token()
        assertThat(createUser(admin, """{"username":"carl","initialPassword":"$INITIAL","role":"ADMIN"}""").response.status).isEqualTo(201)
        val carl = token("carl", INITIAL)
        home(carl).expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        getUsers(carl).expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        assertThat(session(carl).get("user").toString()).isEqualTo("""{"username":"carl","role":"ADMIN","mustChangePassword":true}""")
        assertThat(home(admin).response.status).describedAs("only carl is held").isEqualTo(200)

        assertThat(changeOwnPassword(carl, INITIAL, OWN).response.status).isEqualTo(204)
        assertThat(getUsers(carl).response.status).isEqualTo(200)
        val out = mvc.post("/api/auth/logout") { header("Origin", ALLOWED_ORIGIN); header("Authorization", "Bearer $carl") }.andReturn()
        assertThat(out.response.status).isEqualTo(204)
    }

    @Test
    fun `logout and logout-all stay open while a password change is required`() {
        val anna = insertUser("anna")
        jdbc.update("UPDATE app_user SET must_change_password = true WHERE id = ?", anna)
        val first = token("anna")
        val second = token("anna")
        home(first).expectProblem(403, "PASSWORD_CHANGE_REQUIRED")
        val all = mvc.post("/api/auth/logout-all") { header("Origin", ALLOWED_ORIGIN); header("Authorization", "Bearer $first") }.andReturn()
        assertThat(all.response.status).isEqualTo(204)
        assertThat(home(second).response.status).isEqualTo(401)
    }

    // --- leaks ---

    @Test
    fun `no response or log line carries a password, a hash or a key`(output: CapturedOutput) {
        val admin = token()
        val anna = insertUser("anna")
        val annaDir = keyDir.resolve("users").resolve("$anna")
        Files.createDirectories(annaDir)
        Files.writeString(annaDir.resolve("connect-personal-api-key"), "anna-key-LEAKCHECK-7")
        val leakPassword = "initial-LEAKCHECK-pw-1"
        val responses = listOf(
            createUser(admin, """{"username":"carl","initialPassword":"$leakPassword","role":"USER"}"""),
            createUser(admin, """{"username":"carl","initialPassword":"$leakPassword","role":"USER"}"""),
            createUser(admin, """{"username":"dave","initialPassword":"$leakPassword","role":"nope"}"""),
            createUser(admin, """{"username":"dave","initialPassword":"$leakPassword""""),
            resetPassword(admin, anna, """{"initialPassword":"$leakPassword"}"""),
            resetPassword(admin, anna, """{"initialPassword":"$leakPassword""""),
            getUsers(admin),
        )
        val hashes = jdbc.queryForList("SELECT password_hash FROM app_user", String::class.java)
        val visible = responses.joinToString("\n") { r ->
            r.response.contentAsString + r.response.headerNames.joinToString { n -> r.response.getHeaders(n).joinToString() }
        }
        for (secret in hashes + leakPassword + PASSWORD + "anna-key-LEAKCHECK-7") {
            assertThat(visible).describedAs("responses").doesNotContain(secret)
            assertThat(output.all).describedAs("logs").doesNotContain(secret)
        }
        assertThat(output.all).contains("Admin created user").contains("Admin set a new initial password")
    }

    companion object {
        private val START: Instant = Instant.parse("2026-03-15T10:00:00Z")
        private val ips = AtomicInteger()
        private val clock = MutableClock(START)
        private val keyDir: Path = Files.createTempDirectory("garmincoach-admin-key")
        private val ownerKeyFile: Path = keyDir.resolve("connect-personal-api-key")
    }
}

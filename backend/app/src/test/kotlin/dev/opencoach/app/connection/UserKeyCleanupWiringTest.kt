package dev.opencoach.app.connection

import dev.opencoach.app.auth.AuthException
import dev.opencoach.app.auth.CurrentUser
import dev.opencoach.app.auth.Role
import dev.opencoach.app.auth.UserAdminService
import dev.opencoach.app.persistence.JdbcGarminConnectionRepository
import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.stubToken
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.SyncService
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.web.server.context.WebServerInitializedEvent
import org.springframework.context.ApplicationListener
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate

private const val OWNER_KEY = "TEST-OWNER-KEY-5e1d"
private const val KEY = "TEST-KEY-WIRING-8a2c"

/**
 * ADR 0019 U18 and U19.3/U19.5 (Z4, Z6, Z7) through the production wiring of `SyncConfiguration` and
 * `AuthConfiguration`, against real Postgres and WireMock (the key check), with the keys in a temp directory:
 * the orphan sweep at start and its `findUser` lambda, the admin delete's `forgetUser` + `removeUser` cleanup, the
 * connection service's `userExists` lambda, and a DELETE that lands between the key write and `markKeySet`.
 */
@SpringBootTest(
    // A real web server, so the test sees when it starts accepting requests relative to the sweep.
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "server.address=127.0.0.1",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.garmin.min-request-interval=0ms",
        "garmincoach.garmin.request-timeout=2s",
    ],
)
@Import(PostgresTestContainer::class, UserKeyCleanupWiringTest.TestBeans::class)
@ExtendWith(OutputCaptureExtension::class)
class UserKeyCleanupWiringTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {
        @Bean
        @Primary
        fun tempKeySupplier() = EnvironmentOrFileApiKeySupplier(emptyMap(), ownerKeyFile)

        /** Records, at the moment the web server has started, whether the orphan's directory was still there. */
        @Bean
        fun watchServerStart() = ApplicationListener<WebServerInitializedEvent> {
            orphanAtServerStart = Files.exists(usersDir.resolve("$ORPHAN_AT_START"))
        }

        /** The real repository, with a hook that runs right before `markKeySet` (after the key file was written). */
        @Bean
        @Primary
        fun hookedConnections(real: JdbcGarminConnectionRepository): GarminConnectionRepository =
            object : GarminConnectionRepository by real {
                override fun markKeySet(userId: UserId, at: Instant, expiresOn: LocalDate?) {
                    beforeMarkKeySet()
                    real.markKeySet(userId, at, expiresOn)
                }
            }
    }

    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var keys: UserKeyStore
    @Autowired lateinit var connections: GarminConnectionService
    @Autowired lateinit var admin: UserAdminService
    @Autowired lateinit var sweep: OrphanKeySweep
    @MockitoSpyBean lateinit var sync: SyncService

    private val jdbc: JdbcTemplate get() = postgres.owner

    @BeforeEach
    fun reset() {
        garmin.resetAll()
        garmin.stubToken()
        beforeMarkKeySet = {}
    }

    /** The users (and key directories) a test made, removed after it so the next test starts from the start state. */
    private val made = mutableListOf<Long>()

    @AfterEach
    fun removeUsers() {
        beforeMarkKeySet = {}
        jdbc.update("DELETE FROM app_user WHERE id <> ?", postgres.ownerId())
        made.forEach { keyDirOf(it).toFile().deleteRecursively() }
    }

    private fun insertUser(name: String): Long = checkNotNull(
        jdbc.queryForObject(
            "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, '!', 'USER', now()) RETURNING id",
            Long::class.java,
            name,
        ),
    ).also { made += it }

    private fun keyDirOf(id: Long): Path = UserKeyStore.userKeyFile(ownerKeyFile, id).parent

    private fun writeKeyOf(id: Long) {
        Files.createDirectories(keyDirOf(id))
        Files.writeString(keyDirOf(id).resolve(UserKeyStore.KEY_FILE_NAME), "TEST-KEY-$id")
    }

    @Test
    fun `at start the key directory of a user without a row is removed, the owner's key file and other names are kept`(output: CapturedOutput) {
        assertThat(keyDirOf(ORPHAN_AT_START)).describedAs("swept at start").doesNotExist()
        // U19.3 order (review): swept BEFORE the web server accepted requests, so no user created by a request can
        // ever find an orphan's key in its directory.
        assertThat(orphanAtServerStart).describedAs("orphan directory present when the web server started").isFalse()
        assertThat(ownerKeyFile).hasContent(OWNER_KEY)
        assertThat(usersDir.resolve("backup").resolve("note")).hasContent("keep")

        // The wired sweep asks the database (UserAdminRepository.findUser): a live user's directory stays.
        val live = insertUser("live")
        writeKeyOf(live)
        val orphan = live + 1_000
        made += orphan
        writeKeyOf(orphan)

        assertThat(sweep.run()).containsExactly(orphan)

        assertThat(keyDirOf(live).resolve(UserKeyStore.KEY_FILE_NAME)).hasContent("TEST-KEY-$live")
        assertThat(keyDirOf(orphan)).doesNotExist()
        assertThat(ownerKeyFile).hasContent(OWNER_KEY)
        assertThat(output.all).contains("Removed the key directories of 1 deleted users: [$orphan]")
        assertThat(output.all).doesNotContain("TEST-KEY-$orphan").doesNotContain(OWNER_KEY)
    }

    @Test
    fun `the admin delete runs the wired cleanup, forgetUser and removeUser, for that user only`() {
        val anna = insertUser("anna")
        val bert = insertUser("bert")
        writeKeyOf(anna)
        writeKeyOf(bert)

        admin.delete(CurrentUser(postgres.ownerId(), "owner", Role.ADMIN), anna)

        verify(sync).forgetUser(UserId(anna))
        assertThat(keyDirOf(anna)).doesNotExist()
        assertThat(keyDirOf(bert).resolve(UserKeyStore.KEY_FILE_NAME)).hasContent("TEST-KEY-$bert")
        assertThat(ownerKeyFile).hasContent(OWNER_KEY)
    }

    @Test
    fun `the wired save refuses a user whose row is gone with 401, writes no file and keeps nothing of them in memory`() {
        val carl = insertUser("carl")
        jdbc.update("DELETE FROM app_user WHERE id = ?", carl)

        assertThatThrownBy { UserScope.run(carl) { connections.save(UserId(carl), KEY, null) } }
            .isInstanceOfSatisfying(AuthException::class.java) { assertThat(it.status).isEqualTo(HttpStatus.UNAUTHORIZED) }

        assertThat(keyDirOf(carl)).doesNotExist()
        assertThat(keys.holdsInMemory(UserId(carl))).isFalse()
    }

    @Test
    fun `a DELETE committed between the key write and markKeySet answers 401 and leaves no file`(output: CapturedOutput) {
        val dora = insertUser("dora")
        beforeMarkKeySet = {
            assertThat(keyDirOf(dora).resolve(UserKeyStore.KEY_FILE_NAME)).describedAs("the key was written").hasContent(KEY)
            jdbc.update("DELETE FROM app_user WHERE id = ?", dora)
        }

        assertThatThrownBy { UserScope.run(dora) { connections.save(UserId(dora), KEY, null) } }
            .isInstanceOfSatisfying(AuthException::class.java) { assertThat(it.status).isEqualTo(HttpStatus.UNAUTHORIZED) }

        assertThat(keyDirOf(dora)).doesNotExist()
        assertThat(keys.holdsInMemory(UserId(dora))).isFalse()
        assertThat(jdbc.queryForObject("SELECT count(*) FROM garmin_connection WHERE user_id = ?", Long::class.java, dora)).isZero()
        assertThat(output.all).doesNotContain(KEY)

        // The same save for a user who still exists works, so the 401 above is the deleted row's.
        beforeMarkKeySet = {}
        val emma = insertUser("emma")
        UserScope.run(emma) { connections.save(UserId(emma), KEY, null) }
        assertThat(keyDirOf(emma).resolve(UserKeyStore.KEY_FILE_NAME)).hasContent(KEY)
        assertThat(jdbc.queryForObject("SELECT count(*) FROM garmin_connection WHERE user_id = ?", Long::class.java, emma)).isEqualTo(1L)
    }

    @Test
    fun `when removing the key after that DELETE fails, the answer is still 401 and the sweep removes it at the next start`(output: CapturedOutput) {
        val fay = insertUser("fay")
        val moved = usersDir.resolveSibling("users-moved")
        beforeMarkKeySet = {
            jdbc.update("DELETE FROM app_user WHERE id = ?", fay)
            // The removal refuses a users directory that is a link (UserKeyStore), so it fails here.
            Files.move(usersDir, moved)
            Files.createSymbolicLink(usersDir, moved)
        }
        try {
            assertThatThrownBy { UserScope.run(fay) { connections.save(UserId(fay), KEY, null) } }
                .isInstanceOfSatisfying(AuthException::class.java) { assertThat(it.status).isEqualTo(HttpStatus.UNAUTHORIZED) }
            assertThat(output.all).contains("User $fay was deleted while their key was being saved; removing the key failed")
        } finally {
            Files.delete(usersDir)
            Files.move(moved, usersDir)
        }
        assertThat(keyDirOf(fay).resolve(UserKeyStore.KEY_FILE_NAME)).describedAs("left behind").hasContent(KEY)

        assertThat(sweep.run()).containsExactly(fay)

        assertThat(keyDirOf(fay)).doesNotExist()
        assertThat(output.all).doesNotContain(KEY)
    }

    companion object {
        private val garmin = loopbackWireMock()
        private val keyDir: Path = Files.createTempDirectory("garmincoach-cleanup-key")
        private val ownerKeyFile: Path = keyDir.resolve("garmin").resolve(UserKeyStore.KEY_FILE_NAME)
        private val usersDir: Path = ownerKeyFile.parent.resolve("users")

        /** A user id no test database reaches: its directory is there before the application starts. */
        private const val ORPHAN_AT_START = 424_242L

        @Volatile
        private var beforeMarkKeySet: () -> Unit = {}

        /** Whether the orphan's directory still existed when the web server had started; null = not seen yet. */
        @Volatile
        private var orphanAtServerStart: Boolean? = null

        init {
            Files.createDirectories(ownerKeyFile.parent)
            Files.writeString(ownerKeyFile, OWNER_KEY)
            Files.createDirectories(usersDir.resolve("$ORPHAN_AT_START"))
            Files.writeString(usersDir.resolve("$ORPHAN_AT_START").resolve(UserKeyStore.KEY_FILE_NAME), "TEST-KEY-ORPHAN")
            Files.createDirectories(usersDir.resolve("backup"))
            Files.writeString(usersDir.resolve("backup").resolve("note"), "keep")
        }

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

package dev.garmincoach.app

import dev.garmincoach.app.config.GarminProperties
import dev.garmincoach.app.connection.UserKeyStore
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.core.model.UserId
import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import java.net.InetAddress
import java.net.UnknownHostException
import java.nio.file.Path

/**
 * The guard in backend/build.gradle.kts (`tasks.withType<Test>`): no test JVM reaches the real Garmin API or reads a
 * real key. Names resolve only through backend/gradle/test-hosts, the base URL is a dead loopback port and the key
 * sources point nowhere: the owner's key file AND every other user's (ADR 0019 U5) are under `build/no-garmin-key/`,
 * which the test task wipes before it starts. The same JVM settings apply to every module's tests.
 */
@SpringBootTest(properties = ["garmincoach.sync.enabled=false", "garmincoach.sync.run-on-startup=false", "garmincoach.scheduling.enabled=false"])
@Import(PostgresTestContainer::class)
class TestIsolationTest {
    @Autowired lateinit var garmin: GarminProperties
    @Autowired lateinit var keys: ApiKeySupplier
    @Autowired lateinit var userKeys: UserKeyStore
    @Autowired lateinit var ownerKeyFile: EnvironmentOrFileApiKeySupplier

    private val noKeyDirectory: Path = Path.of("build", "no-garmin-key").toAbsolutePath()

    @Test
    fun `the real Garmin host does not resolve in a test JVM`() {
        assertThatThrownBy { InetAddress.getByName("personal.connectapi.garmin.com") }.isInstanceOf(UnknownHostException::class.java)
        assertThat(InetAddress.getByName("localhost").isLoopbackAddress).isTrue()
    }

    @Test
    fun `an application context with no Garmin overrides points at loopback and has no key`() {
        assertThat(garmin.baseUrl.host).isEqualTo("127.0.0.1")
        assertThat(keys.apiKey()).isNull()
        assertThat(System.getenv("GARMIN_PERSONAL_API_KEY")).isNull()
    }

    @Test
    fun `every user's key file resolves under build no-garmin-key and holds no key`() {
        // Path.startsWith compares names; AssertJ's would resolve the real path of a file that must not exist.
        assertThat(ownerKeyFile.keyFile().toAbsolutePath().startsWith(noKeyDirectory)).isTrue()
        for (id in 1L..3L) {
            val file = UserKeyStore.userKeyFile(ownerKeyFile.keyFile(), id)
            assertThat(file).isEqualTo(noKeyDirectory.resolve("users").resolve("$id").resolve("connect-personal-api-key"))
            assertThat(userKeys.supplier(UserId(id)).apiKey()).describedAs("key of user %s", id).isNull()
        }
    }

    @Test
    fun `the per-user key path takes only a positive id`() {
        listOf(0L, -1L, Long.MIN_VALUE).forEach { id ->
            assertThatThrownBy { UserKeyStore.userKeyFile(ownerKeyFile.keyFile(), id) }.isInstanceOf(IllegalArgumentException::class.java)
        }
    }
}

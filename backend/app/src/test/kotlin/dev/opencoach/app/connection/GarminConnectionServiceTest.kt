package dev.opencoach.app.connection

import dev.opencoach.core.model.UserId
import dev.opencoach.app.auth.AuthException
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import dev.opencoach.app.support.TOKEN_PATH
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.app.support.stubToken
import dev.opencoach.app.support.transactionsWithoutDatabase
import dev.opencoach.garmin.EnvironmentOrFileApiKeySupplier
import dev.opencoach.garmin.GarminClientConfig
import dev.opencoach.garmin.GarminPersonalApiClient
import dev.opencoach.garmin.KeySource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import org.springframework.transaction.IllegalTransactionStateException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

private const val KEY = "TEST-KEY-7f3a91"

/** The owner: these tests are about the owner's key (environment variable or key file). */
private val OWNER = UserId(1)

private class InMemoryConnections : GarminConnectionRepository {
    var metadata = ConnectionMetadata()
    var writes = 0

    override fun find(userId: UserId) = metadata
    override fun markKeySet(userId: UserId, at: Instant, expiresOn: LocalDate?) {
        writes++
        metadata = ConnectionMetadata(keySetAt = at, expiresOn = expiresOn)
    }

    override fun markRejected(userId: UserId, at: Instant, reason: String, callStartedAt: Instant) {
        writes++
        metadata = metadata.copy(rejectedAt = at, rejectedReason = reason)
    }

    override fun markAccepted(userId: UserId, callStartedAt: Instant) {
        writes++
        metadata = metadata.copy(rejectedAt = null, rejectedReason = null)
    }

    override fun clear(userId: UserId) {
        writes++
        metadata = ConnectionMetadata()
    }
}

/** ADR 0002 sections 1-3 and 5 without Spring: real key file, real client against WireMock, fixed clock. */
class GarminConnectionServiceTest {
    @TempDir
    lateinit var dir: Path

    private val connections = InMemoryConnections()
    private val now = Instant.parse("2026-11-18T23:30:00Z")

    private val keyFile get() = dir.resolve("garmin").resolve("key")

    @BeforeEach
    fun reset() = garmin.resetAll()

    private fun tokenCalls() = garmin.findAll(postRequestedFor(urlPathEqualTo(TOKEN_PATH)))

    private fun service(
        env: Map<String, String> = emptyMap(),
        zone: ZoneId = ZoneOffset.UTC,
        timeout: Duration = Duration.ofSeconds(5),
        userExists: (UserId) -> Boolean = { true },
    ): GarminConnectionService {
        val supplier = EnvironmentOrFileApiKeySupplier(env, keyFile)
        val client = GarminPersonalApiClient(
            GarminClientConfig(baseUrl = URI.create(garmin.loopbackUrl), requestTimeout = timeout, minRequestInterval = Duration.ZERO),
            supplier,
        )
        val keys = UserKeyStore(supplier, supplier, keyFile, { OWNER.value }) { client }
        return GarminConnectionService(keys, connections, Clock.fixed(now, ZoneOffset.UTC), zone, userExists)
    }

    @Test
    fun `a user deleted while Garmin checks their key gets nothing written and a 401 (U18)`() {
        garmin.stubToken()

        assertThatThrownBy { service(userExists = { false }).save(OWNER, KEY, null) }
            .isInstanceOfSatisfying(AuthException::class.java) { assertThat(it.code).isEqualTo("UNAUTHENTICATED") }
        assertThat(tokenCalls()).describedAs("the key was checked first").hasSize(1)
        assertThat(keyFile).doesNotExist()
        assertThat(connections.metadata.keySetAt).isNull()
    }

    @Test
    fun `a key is not checked while a database transaction is open, and nothing is written`() {
        garmin.stubToken()

        assertThatThrownBy { transactionsWithoutDatabase().execute { service().save(OWNER, KEY, null) } }.isInstanceOf(IllegalTransactionStateException::class.java)

        assertThat(tokenCalls()).isEmpty()
        assertThat(keyFile).doesNotExist()
    }

    // --- save: validation outcomes (ADR section 2) ---

    @Test
    fun `a key Garmin accepts is saved, trimmed, with metadata, and the state is CONNECTED`() {
        garmin.stubToken()

        val connection = service().save(OWNER, "  $KEY \n", "2027-01-31")

        assertThat(Files.readString(keyFile)).isEqualTo(KEY)
        assertThat(tokenCalls().single().getHeader("Authorization")).isEqualTo("ApiKey $KEY")
        assertThat(connection.state).isEqualTo(ConnectionState.CONNECTED)
        assertThat(connection.source).isEqualTo(KeySource.KEY_FILE)
        assertThat(connection.managedByEnvironment).isFalse()
        assertThat(connection.keySetAt).isEqualTo(now)
        assertThat(connection.expiresOn).isEqualTo(LocalDate.parse("2027-01-31"))
        assertThat(connections.metadata.rejectedAt).isNull()
    }

    @Test
    fun `Garmin 401 and 403 mean KEY_REJECTED and nothing is written`() {
        listOf(401, 403).forEach { status ->
            garmin.resetAll()
            garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(status)))

            assertThatThrownBy { service().save(OWNER, KEY, null) }
                .describedAs("HTTP $status")
                .isInstanceOfSatisfying(ConnectionException::class.java) { assertThat(it.code).isEqualTo(ConnectionErrorCode.KEY_REJECTED) }
                .hasMessageNotContaining(KEY)

            assertThat(keyFile).describedAs("key file after HTTP $status").doesNotExist()
            assertThat(connections.writes).isZero()
        }
    }

    @Test
    fun `Garmin 5xx and 429 mean GARMIN_UNREACHABLE and nothing is written`() {
        listOf(500, 503, 429).forEach { status ->
            garmin.resetAll()
            garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withStatus(status)))

            assertThatThrownBy { service().save(OWNER, KEY, null) }
                .describedAs("HTTP $status")
                .isInstanceOfSatisfying(ConnectionException::class.java) { assertThat(it.code).isEqualTo(ConnectionErrorCode.GARMIN_UNREACHABLE) }
                .hasMessageNotContaining(KEY)

            assertThat(keyFile).describedAs("key file after HTTP $status").doesNotExist()
            assertThat(connections.writes).isZero()
        }
    }

    @Test
    @Timeout(20)
    fun `a Garmin timeout means GARMIN_UNREACHABLE and nothing is written`() {
        garmin.stubFor(post(urlPathEqualTo(TOKEN_PATH)).willReturn(aResponse().withFixedDelay(3_000).withBody("x")))

        assertThatThrownBy { service(timeout = Duration.ofMillis(300)).save(OWNER, KEY, null) }
            .isInstanceOfSatisfying(ConnectionException::class.java) { assertThat(it.code).isEqualTo(ConnectionErrorCode.GARMIN_UNREACHABLE) }

        assertThat(keyFile).doesNotExist()
        assertThat(connections.writes).isZero()
    }

    @Test
    fun `a bad format is INVALID_FORMAT without any network call and without echoing the value`() {
        garmin.stubToken()
        val bad = listOf(
            null, "", "   ", "has space-$KEY", "tab\t$KEY", "ctrl\u0001$KEY", "x".repeat(513),
            "zero\u200Bwidth-$KEY", "caf\u00e9-$KEY", "emoji\uD83D\uDE00-$KEY", "nbsp\u00A0$KEY", "del\u007F$KEY",
        )

        bad.forEach { key ->
            assertThatThrownBy { service().save(OWNER, key, null) }
                .describedAs("key %s", key?.length)
                .isInstanceOfSatisfying(ConnectionException::class.java) { assertThat(it.code).isEqualTo(ConnectionErrorCode.INVALID_FORMAT) }
                .hasMessageNotContaining(KEY)
        }
        assertThatThrownBy { service().save(OWNER, KEY, "next week") }
            .isInstanceOfSatisfying(ConnectionException::class.java) { assertThat(it.code).isEqualTo(ConnectionErrorCode.INVALID_FORMAT) }

        assertThat(garmin.allServeEvents).describedAs("network calls").isEmpty()
        assertThat(keyFile).doesNotExist()
        assertThat(connections.writes).isZero()
    }

    @Test
    fun `a key of 512 characters is accepted`() {
        garmin.stubToken()

        service().save(OWNER, "k".repeat(512), null)

        assertThat(Files.readString(keyFile)).hasSize(512)
    }

    @Test
    fun `saving a new key replaces the old one and clears a rejection`() {
        garmin.stubToken()
        val service = service()
        service.save(OWNER, "old-key", null)
        connections.markRejected(OWNER, now, "Token endpoint was rejected with HTTP 401", now)

        val connection = service.save(OWNER, KEY, null)

        assertThat(Files.readString(keyFile)).isEqualTo(KEY)
        assertThat(connection.state).isEqualTo(ConnectionState.CONNECTED)
        assertThat(connection.rejectedAt).isNull()
        assertThat(connection.rejectedReason).isNull()
    }

    // --- environment-managed keys (ADR section 1) ---

    @Test
    fun `an environment key is reported as ENVIRONMENT and PUT and DELETE are MANAGED_BY_ENVIRONMENT without network`() {
        val service = service(env = mapOf("GARMIN_PERSONAL_API_KEY" to "env-key"))

        val connection = service.connection(OWNER)
        assertThat(connection.source).isEqualTo(KeySource.ENVIRONMENT)
        assertThat(connection.managedByEnvironment).isTrue()
        assertThat(connection.state).isEqualTo(ConnectionState.CONNECTED)

        assertThatThrownBy { service.save(OWNER, KEY, null) }
            .isInstanceOfSatisfying(ConnectionException::class.java) { assertThat(it.code).isEqualTo(ConnectionErrorCode.MANAGED_BY_ENVIRONMENT) }
        assertThatThrownBy { service.delete(OWNER) }
            .isInstanceOfSatisfying(ConnectionException::class.java) { assertThat(it.code).isEqualTo(ConnectionErrorCode.MANAGED_BY_ENVIRONMENT) }

        assertThat(garmin.allServeEvents).isEmpty()
        assertThat(keyFile).doesNotExist()
        assertThat(connections.writes).isZero()
    }

    @Test
    fun `the allowed characters are exactly the printable ASCII range 0x21 to 0x7E`() {
        garmin.stubToken()
        val all = (0x21..0x7E).map { it.toChar() }.joinToString("")

        service().save(OWNER, all, null)

        assertThat(Files.readString(keyFile)).isEqualTo(all)
    }

    // --- environment-managed state ---

    private val longAgo = Instant.parse("2020-01-01T00:00:00Z")

    @Test
    fun `for an environment key the key file metadata and rejections from before this process are ignored`() {
        connections.metadata = ConnectionMetadata(
            keySetAt = longAgo,
            expiresOn = LocalDate.parse("2020-06-01"),
            rejectedAt = longAgo,
            rejectedReason = "Token endpoint was rejected with HTTP 401",
        )

        val connection = service(env = mapOf("GARMIN_PERSONAL_API_KEY" to "env-key")).connection(OWNER)

        assertThat(connection.state).isEqualTo(ConnectionState.CONNECTED)
        assertThat(connection.keySetAt).isNull()
        assertThat(connection.expiresOn).isNull()
        assertThat(connection.daysUntilExpiry).isNull()
        assertThat(connection.rejectedAt).isNull()
        assertThat(connection.rejectedReason).isNull()
    }

    @Test
    fun `for an environment key a rejection recorded while this process runs makes it INVALID`() {
        val service = service(env = mapOf("GARMIN_PERSONAL_API_KEY" to "env-key"))
        connections.markRejected(OWNER, now, "GET /x was rejected with HTTP 401", now)

        val connection = service.connection(OWNER)

        assertThat(connection.state).isEqualTo(ConnectionState.INVALID)
        assertThat(connection.rejectedAt).isEqualTo(now)
        assertThat(connection.rejectedReason).isEqualTo("GET /x was rejected with HTTP 401")
        assertThat(connection.expiresOn).isNull()
    }

    @Test
    fun `for a key file the metadata still counts`() {
        garmin.stubToken()
        service().save(OWNER, KEY, "2020-06-01")

        assertThat(service().connection(OWNER).state).isEqualTo(ConnectionState.EXPIRED)
        assertThat(service().connection(OWNER).keySetAt).isEqualTo(now)
    }

    // --- delete ---

    @Test
    fun `delete removes the key file and the metadata`() {
        garmin.stubToken()
        val service = service()
        service.save(OWNER, KEY, "2027-01-31")

        service.delete(OWNER)

        assertThat(keyFile).doesNotExist()
        assertThat(connections.metadata).isEqualTo(ConnectionMetadata())
        assertThat(service.connection(OWNER).state).isEqualTo(ConnectionState.NOT_CONNECTED)
        assertThat(service.connection(OWNER).source).isNull()
    }

    // --- states (ADR section 5) ---

    @Test
    fun `without a key the state is NOT_CONNECTED`() {
        val connection = service().connection(OWNER)

        assertThat(connection.state).isEqualTo(ConnectionState.NOT_CONNECTED)
        assertThat(connection.source).isNull()
        assertThat(connection.daysUntilExpiry).isNull()
    }

    @Test
    fun `a rejection recorded for the saved key makes the state INVALID`() {
        garmin.stubToken()
        val service = service()
        service.save(OWNER, KEY, null)

        connections.markRejected(OWNER, now, "GET /x was rejected with HTTP 401", now)

        val connection = service.connection(OWNER)
        assertThat(connection.state).isEqualTo(ConnectionState.INVALID)
        assertThat(connection.rejectedAt).isEqualTo(now)
        assertThat(connection.rejectedReason).isEqualTo("GET /x was rejected with HTTP 401")
    }

    @Test
    fun `an expiry date in the past makes the state EXPIRED, today is still valid`() {
        garmin.stubToken()
        val service = service()
        service.save(OWNER, KEY, "2026-11-17")
        assertThat(service.connection(OWNER).state).isEqualTo(ConnectionState.EXPIRED)
        assertThat(service.connection(OWNER).daysUntilExpiry).isEqualTo(-1)

        service.save(OWNER, KEY, "2026-11-18")
        assertThat(service.connection(OWNER).state).isEqualTo(ConnectionState.CONNECTED)
        assertThat(service.connection(OWNER).daysUntilExpiry).isZero()
    }

    @Test
    fun `daysUntilExpiry counts from today in the configured zone, using the injected clock`() {
        garmin.stubToken()
        // 23:30 UTC on the 18th is already the 19th in Amsterdam.
        service(zone = ZoneOffset.UTC).save(OWNER, KEY, "2026-11-26")
        assertThat(service(zone = ZoneOffset.UTC).connection(OWNER).daysUntilExpiry).isEqualTo(8)

        assertThat(service(zone = ZoneId.of("Europe/Amsterdam")).connection(OWNER).daysUntilExpiry).isEqualTo(7)
    }

    @Test
    fun `the zone decides whether a key expiring today has expired`() {
        garmin.stubToken()
        service().save(OWNER, KEY, "2026-11-18")

        assertThat(service(zone = ZoneOffset.UTC).connection(OWNER).state).isEqualTo(ConnectionState.CONNECTED)
        assertThat(service(zone = ZoneId.of("Europe/Amsterdam")).connection(OWNER).state).isEqualTo(ConnectionState.EXPIRED)
    }

    companion object {
        private val garmin = loopbackWireMock()

        @JvmStatic
        @AfterAll
        fun stopServer() = garmin.stop()
    }
}

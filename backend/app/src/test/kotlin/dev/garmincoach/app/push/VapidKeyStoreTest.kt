package dev.garmincoach.app.push

import dev.garmincoach.app.config.UserScopeConfiguration
import dev.garmincoach.app.integrations.SecretsKeyProvider
import dev.garmincoach.app.persistence.JdbcServerSettings
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.annotation.Import
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.nio.file.Files
import java.nio.file.Path
import java.security.interfaces.ECPrivateKey
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

/**
 * ADR 0031 section 4 (rulings L3): the VAPID key pair is made on first use and kept sealed with the secrets key in
 * `server_setting` (the same key after a restart, never replaced), a key file overrides it, and the private key is never
 * stored in clear or logged.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresTestContainer::class, UserScopeConfiguration::class, JdbcServerSettings::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ExtendWith(OutputCaptureExtension::class)
class VapidKeyStoreTest @Autowired constructor(private val settings: JdbcServerSettings, private val postgres: TestDatabase) {
    private val dir: Path = Files.createTempDirectory("vapid")
    private val clock = Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC)
    private val secretsKey = Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })

    private fun store(key: String? = secretsKey, file: Path? = null) = VapidKeyStore(settings, SecretsKeyProvider(key, dir.resolve("secrets.key")), file, clock)

    private fun stored(): Map<String, Any?>? =
        postgres.owner.queryForList("SELECT value, secret FROM server_setting WHERE key = ?", VapidKeyStore.SETTING).singleOrNull()

    @BeforeEach
    fun clean() {
        postgres.owner.update("DELETE FROM server_setting")
    }

    @Test
    fun `the key pair is generated on first use, stored sealed, and the same after a restart`(output: CapturedOutput) {
        val first = checkNotNull(store().keys())
        val private = Base64Url.encode(P256.scalar(first.privateKey))

        val row = checkNotNull(stored())
        assertThat(row["secret"]).isEqualTo(true)
        assertThat(row["value"] as String).startsWith("v1:").doesNotContain(private)
        assertThat(first.publicKey).hasSize(65).startsWith(4.toByte())
        val restarted = checkNotNull(store().keys())
        assertThat(restarted.publicKey).isEqualTo(first.publicKey)
        assertThat(P256.scalar(restarted.privateKey)).isEqualTo(P256.scalar(first.privateKey))
        assertThat(output.all).contains("Generated the VAPID key pair").doesNotContain(private)
    }

    @Test
    fun `a stored key that does not open with the current secrets key makes push unavailable and is never replaced`() {
        checkNotNull(store().keys())
        val before = stored()

        val other = Base64.getEncoder().encodeToString(ByteArray(32) { 9 })
        assertThat(store(other).keys()).isNull()
        assertThat(stored()).isEqualTo(before)
        assertThat(store("not a key").keys()).describedAs("an unusable secrets key").isNull()
    }

    @Test
    fun `a key file overrides the stored key, and an invalid or missing file is unavailable, without the value in the log`(output: CapturedOutput) {
        val pair = P256.generate()
        val d = Base64Url.encode(P256.scalar(pair.private as ECPrivateKey))
        val file = dir.resolve("vapid.key").also { Files.writeString(it, "$d\n") }

        val fromFile = checkNotNull(store(file = file).keys())
        assertThat(fromFile.publicKey).isEqualTo(P256.encode(pair.public as java.security.interfaces.ECPublicKey))
        assertThat(stored()).describedAs("nothing generated or stored").isNull()
        assertThat(store(file = dir.resolve("nope.key")).keys()).isNull()
        val bad = dir.resolve("bad.key").also { Files.writeString(it, "AAAA") }
        assertThat(store(file = bad).keys()).isNull()
        assertThat(output.all).doesNotContain(d)
    }
}

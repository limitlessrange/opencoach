package dev.garmincoach.app.integrations

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.Base64

/** ADR 0021 section 6.1 and R15 item 1: AES-256-GCM and where its key comes from. Key files live under `build/`, never in a real key directory. */
class SecretsTest {
    private val dir: Path = Files.createTempDirectory(Files.createDirectories(Path.of("build", "secrets-test").toAbsolutePath()), "t")
    private val key = ByteArray(32) { it.toByte() }
    private val encoded = Base64.getEncoder().encodeToString(key)

    @Test
    fun `a sealed secret opens again for the same owner and ref`() {
        val cipher = SecretCipher(key)

        val sealed = cipher.seal("https://calendar.example/secret-token.ics", 7, "ref-1")

        assertThat(cipher.open(sealed, 7, "ref-1")).isEqualTo("https://calendar.example/secret-token.ics")
        assertThat(String(sealed.ciphertext)).doesNotContain("calendar.example")
        assertThat(sealed.nonce).hasSize(12)
    }

    @Test
    fun `every value gets its own nonce`() {
        val cipher = SecretCipher(key)

        val a = cipher.seal("same", 1, "r")
        val b = cipher.seal("same", 1, "r")

        assertThat(a.nonce).isNotEqualTo(b.nonce)
        assertThat(a.ciphertext).isNotEqualTo(b.ciphertext)
    }

    @Test
    fun `a ciphertext copied to another user or ref does not open, nor does one under another key or a damaged one`() {
        val cipher = SecretCipher(key)
        val sealed = cipher.seal("secret", 1, "r")

        assertThat(cipher.open(sealed, 2, "r")).isNull()
        assertThat(cipher.open(sealed, 1, "other")).isNull()
        assertThat(SecretCipher(ByteArray(32) { 9 }).open(sealed, 1, "r")).isNull()
        val damaged = SealedSecret(sealed.nonce, sealed.ciphertext.also { it[0] = (it[0] + 1).toByte() })
        assertThat(cipher.open(damaged, 1, "r")).isNull()
    }

    @Test
    fun `the key must be 32 bytes`() {
        assertThatThrownBy { SecretCipher(ByteArray(16)) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `the environment key wins over the key file and no file is written`() {
        val file = dir.resolve("secrets.key")

        val state = SecretsKeyProvider(encoded, file).state()

        assertThat(state).isInstanceOf(SecretsState.Ready::class.java)
        assertThat(Files.exists(file)).isFalse()
        val sealed = (state as SecretsState.Ready).cipher.seal("x", 1, "r")
        assertThat(SecretCipher(key).open(sealed, 1, "r")).isEqualTo("x")
    }

    @Test
    fun `without an environment key a key file is generated on first need, 0600 in a 0700 directory, and reused`() {
        val file = dir.resolve("garmin-key").resolve("secrets.key")

        val first = SecretsKeyProvider(null, file).state()
        val second = SecretsKeyProvider("   ", file).state() // a blank environment value counts as unset

        assertThat(first).isInstanceOf(SecretsState.Ready::class.java)
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------")
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file.parent))).isEqualTo("rwx------")
        assertThat(Base64.getDecoder().decode(Files.readString(file).trim())).hasSize(32)
        val sealed = (first as SecretsState.Ready).cipher.seal("x", 1, "r")
        assertThat((second as SecretsState.Ready).cipher.open(sealed, 1, "r")).describedAs("the same key is read back").isEqualTo("x")
        assertThat(Files.list(file.parent).use { it.toList() }).describedAs("no temp file is left").containsExactly(file)
    }

    @Test
    fun `a set but invalid environment key fails closed and never falls back to the file`() {
        for (bad in listOf("not base64 of 32 bytes", Base64.getEncoder().encodeToString(ByteArray(16)))) {
            val file = dir.resolve("secrets-${bad.length}.key")

            assertThat(SecretsKeyProvider(bad, file).state()).describedAs(bad).isEqualTo(SecretsState.Unavailable(SecretsReason.INVALID_ENV_KEY))
            assertThat(Files.exists(file)).describedAs("no second key is generated").isFalse()
        }
    }

    @Test
    fun `a directory that cannot be created is UNWRITABLE, and the next call tries again`() {
        val blocker = Files.writeString(dir.resolve("blocker"), "a file, not a directory")
        val provider = SecretsKeyProvider(null, blocker.resolve("sub").resolve("secrets.key"))

        assertThat(provider.state()).isEqualTo(SecretsState.Unavailable(SecretsReason.UNWRITABLE))
        // The operator fixes the directory: the failure was not cached.
        Files.delete(blocker)
        assertThat(provider.state()).isInstanceOf(SecretsState.Ready::class.java)
        assertThat(Files.exists(blocker.resolve("sub").resolve("secrets.key"))).isTrue()
    }

    @Test
    fun `an existing key file that is not a key is never overwritten`() {
        val file = Files.writeString(dir.resolve("secrets.key"), "garbage")

        val state = SecretsKeyProvider(null, file).state()

        assertThat(state).isEqualTo(SecretsState.Unavailable(SecretsReason.INVALID_KEY_FILE))
        assertThat(Files.readString(file)).isEqualTo("garbage")
    }
}

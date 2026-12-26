package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** ADR 0050 R2 and R6: a start with a missing or wrong setting fails with a line that names the setting, and holds no value and no file content. */
@org.junit.jupiter.api.Timeout(60)
class SettingsTest {
    @TempDir
    lateinit var dir: Path

    private fun env(key: TestKey = TestKey(dir)) = mapOf(
        "RELAY_APNS_KEY_FILE" to key.file.toString(),
        "RELAY_APNS_KEY_ID" to KEY_ID,
        "RELAY_APNS_TEAM_ID" to TEAM_ID,
        "RELAY_APNS_TOPIC" to TOPIC,
    )

    private fun failure(env: Map<String, String>): SettingsException {
        val thrown = runCatching { RelaySettings.parse(env) }.exceptionOrNull()
        assertThat(thrown).isInstanceOf(SettingsException::class.java)
        return thrown as SettingsException
    }

    @Test
    fun `the four required settings and the defaults`() {
        val settings = RelaySettings.parse(env())

        assertThat(settings.appleOrigin).isEqualTo("https://api.push.apple.com")
        assertThat(settings.bind).isEqualTo("127.0.0.1")
        assertThat(settings.port).isEqualTo(8095)
        assertThat(settings.clientAddressHeader).isNull()
        assertThat(settings.keyId).isEqualTo(KEY_ID)
        assertThat(settings.teamId).isEqualTo(TEAM_ID)
        assertThat(settings.topic).isEqualTo(TOPIC)
    }

    @Test
    fun `each missing setting stops the start with a line naming it`() {
        for (name in listOf("RELAY_APNS_KEY_FILE", "RELAY_APNS_KEY_ID", "RELAY_APNS_TEAM_ID", "RELAY_APNS_TOPIC")) {
            val e = failure(env() - name)
            assertThat(e.setting).isEqualTo(name)
            assertThat(e.message).startsWith(name)
            val blank = failure(env() + (name to "  "))
            assertThat(blank.setting).describedAs("blank $name").isEqualTo(name)
        }
    }

    @Test
    fun `an unreadable key file stops the start, naming the setting and not the path`() {
        val missing = dir.resolve("no-such-folder-12345").resolve("AuthKey.p8")
        val e = failure(env() + ("RELAY_APNS_KEY_FILE" to missing.toString()))

        assertThat(e.setting).isEqualTo("RELAY_APNS_KEY_FILE")
        assertThat(e.message).doesNotContain("no-such-folder-12345")
        val unreadableDir = failure(env() + ("RELAY_APNS_KEY_FILE" to dir.toString()))
        assertThat(unreadableDir.setting).isEqualTo("RELAY_APNS_KEY_FILE")
    }

    @Test
    fun `a file that is no key stops the start and none of its content is in the line`() {
        val marker = "TOPSECRETMARKER9f3a"
        val notAKey = listOf(
            "plain text $marker",
            "-----BEGIN PRIVATE KEY-----\n$marker\n-----END PRIVATE KEY-----\n",
            "-----BEGIN PRIVATE KEY-----\n${java.util.Base64.getEncoder().encodeToString(marker.toByteArray())}\n-----END PRIVATE KEY-----\n",
            "-----BEGIN PUBLIC KEY-----\n$marker\n-----END PUBLIC KEY-----\n",
            "",
        )
        for (content in notAKey) {
            val file = dir.resolve("bad.p8")
            Files.writeString(file, content)
            val e = failure(env() + ("RELAY_APNS_KEY_FILE" to file.toString()))

            assertThat(e.setting).isEqualTo("RELAY_APNS_KEY_FILE")
            assertThat(e.message).doesNotContain(marker).doesNotContain(java.util.Base64.getEncoder().encodeToString(marker.toByteArray())).doesNotContain(file.toString())
            assertThat(e.cause).isNull()
        }
    }

    @Test
    fun `a key of another curve is no key for Apple`() {
        val pair = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp384r1")) }.generateKeyPair()
        val file = dir.resolve("p384.p8")
        Files.writeString(file, "-----BEGIN PRIVATE KEY-----\n" + java.util.Base64.getMimeEncoder().encodeToString(pair.private.encoded) + "\n-----END PRIVATE KEY-----\n")

        assertThat(failure(env() + ("RELAY_APNS_KEY_FILE" to file.toString())).setting).isEqualTo("RELAY_APNS_KEY_FILE")
    }

    @Test
    fun `the Apple host is an https origin, and http only for a loopback host`() {
        val loopbackName = "local" + "host"
        val good = mapOf(
            "https://api.sandbox.push.apple.com" to "https://api.sandbox.push.apple.com",
            "https://api.push.apple.com/" to "https://api.push.apple.com",
            "HTTPS://API.PUSH.APPLE.COM:2197" to "https://api.push.apple.com:2197",
            "http://127.0.0.1:8123" to "http://127.0.0.1:8123",
            "http://$loopbackName:8123" to "http://$loopbackName:8123", // not a test server: the loopback name is only accepted as a setting
        )
        good.forEach { (given, origin) -> assertThat(RelaySettings.parse(env() + ("RELAY_APNS_HOST" to given)).appleOrigin).isEqualTo(origin) }

        for (bad in listOf("http://api.push.apple.com", "http://192.0.2.1", "ftp://api.push.apple.com", "api.push.apple.com", "https://api.push.apple.com/3/device", "https://api.push.apple.com?x=1", "https://user@api.push.apple.com", "https://")) {
            val e = failure(env() + ("RELAY_APNS_HOST" to bad))
            assertThat(e.setting).describedAs(bad).isEqualTo("RELAY_APNS_HOST")
            assertThat(e.message).doesNotContain(bad)
        }
    }

    @Test
    fun `port, bind and the address header have their own checks and defaults`() {
        val settings = RelaySettings.parse(env() + mapOf("RELAY_PORT" to "9000", "RELAY_BIND" to "0.0.0.0", "RELAY_CLIENT_ADDRESS_HEADER" to "CF-Connecting-IP"))
        assertThat(settings.port).isEqualTo(9000)
        assertThat(settings.bind).isEqualTo("0.0.0.0")
        assertThat(settings.clientAddressHeader).isEqualTo("CF-Connecting-IP")
        assertThat(RelaySettings.parse(env() + ("RELAY_CLIENT_ADDRESS_HEADER" to "")).clientAddressHeader).describedAs("empty = the connection").isNull()

        assertThat(failure(env() + ("RELAY_PORT" to "http")).setting).isEqualTo("RELAY_PORT")
        assertThat(failure(env() + ("RELAY_PORT" to "70000")).setting).isEqualTo("RELAY_PORT")
        assertThat(failure(env() + ("RELAY_CLIENT_ADDRESS_HEADER" to "X Bad:Header")).setting).isEqualTo("RELAY_CLIENT_ADDRESS_HEADER")
        assertThat(failure(env() + ("RELAY_APNS_KEY_ID" to "ab\"cd")).setting).describedAs("it goes into a JWT unescaped").isEqualTo("RELAY_APNS_KEY_ID")
        assertThat(failure(env() + ("RELAY_APNS_TEAM_ID" to "a b")).setting).isEqualTo("RELAY_APNS_TEAM_ID")
        assertThat(failure(env() + ("RELAY_APNS_TOPIC" to "a b")).setting).isEqualTo("RELAY_APNS_TOPIC")
    }

    @Test
    fun `the key, the settings and the parsed key have no way to print themselves`() {
        val key = TestKey(dir)
        val settings = RelaySettings.parse(env(key))

        assertThat(settings.toString()).doesNotContain(key.pemBody).doesNotContain(KEY_ID).doesNotContain(key.file.toString())
        assertThat(settings.key.toString()).doesNotContain(key.pemBody).doesNotContain("EC")
        assertThatThrownBy { ProviderTokens("bad id", TEAM_ID, MutableClock()) { it } }.isInstanceOf(IllegalArgumentException::class.java)
    }
}

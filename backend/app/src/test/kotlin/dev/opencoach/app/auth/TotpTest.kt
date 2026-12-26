package dev.opencoach.app.auth

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/** ADR 0049 section 3.1 on the fixtures `totp.json` (RFC 6238 appendix B) and `second-factor.json` (the spelling of a recovery code). */
class TotpTest {

    private val mapper = JsonMapper.builder().build()
    private val totp = mapper.readTree(Files.readString(Path.of("../../docs/adr/0049-fixtures/totp.json")))
    private val factor = mapper.readTree(Files.readString(Path.of("../../docs/adr/0049-fixtures/second-factor.json")))
    private val secret = Totp.fromBase32(totp.get("secretBase32").asString())!!

    @Test
    fun `the codes of RFC 6238 come out for every row, and the step is the second divided by thirty`() {
        for (row in totp.get("codes")) {
            val seconds = row.get("unixSeconds").asLong()
            assertThat(Totp.stepOf(Instant.ofEpochSecond(seconds))).describedAs("step at $seconds").isEqualTo(row.get("step").asLong())
            assertThat(Totp.code(secret, row.get("step").asLong())).describedAs("code at $seconds").isEqualTo(row.get("code").asString())
        }
    }

    @Test
    fun `the step of now, one before and one after are accepted, later than the last used one, and nothing else`() {
        for (row in totp.get("accepted")) {
            val last = row.get("lastUsedStep").let { if (it.isNull) null else it.asLong() }
            val step = Totp.acceptedStep(secret, row.get("code").asString(), Instant.ofEpochSecond(row.get("unixSeconds").asLong()), last)
            assertThat(step != null).describedAs(row.get("why").asString()).isEqualTo(row.get("ok").asBoolean())
        }
    }

    @Test
    fun `base32 is without padding and goes both ways, and the fixture secret is the twenty bytes of the RFC`() {
        assertThat(Totp.base32(secret)).isEqualTo(totp.get("secretBase32").asString())
        assertThat(secret).hasSize(Totp.SECRET_BYTES)
        val fresh = Totp.newSecret()
        assertThat(fresh).hasSize(20)
        assertThat(Totp.base32(fresh)).hasSize(32).doesNotContain("=")
        assertThat(Totp.fromBase32(Totp.base32(fresh))).isEqualTo(fresh)
        assertThat(Totp.fromBase32("not base32 !")).isNull()
    }

    @Test
    fun `a recovery code is read with case, spaces and dashes ignored, O as 0 and I and L as 1`() {
        for (row in factor.get("recoverySpelling")) {
            val read = SecondFactorInput.of(row.get("typed").asString())
            assertThat(read).describedAs(row.get("typed").asString()).isEqualTo(SecondFactorInput.Recovery(row.get("reads").asString()))
        }
    }

    @Test
    fun `one field takes both, six digits are a code, sixteen characters a recovery code, anything else is wrong`() {
        assertThat(SecondFactorInput.of("123 456")).isEqualTo(SecondFactorInput.AppCode("123456"))
        assertThat(SecondFactorInput.of("123-456")).isEqualTo(SecondFactorInput.AppCode("123456"))
        assertThat(SecondFactorInput.of("12345")).isEqualTo(SecondFactorInput.Wrong)
        assertThat(SecondFactorInput.of("1234567")).isEqualTo(SecondFactorInput.Wrong)
        assertThat(SecondFactorInput.of("12345a")).isEqualTo(SecondFactorInput.Wrong)
        assertThat(SecondFactorInput.of("7K2M-9XQ4-T0VB-3HN")).isEqualTo(SecondFactorInput.Wrong)
        assertThat(SecondFactorInput.of("7K2M-9XQ4-T0VB-3HNU")).describedAs("U is not in the alphabet").isEqualTo(SecondFactorInput.Wrong)
        assertThat(SecondFactorInput.of("")).isEqualTo(SecondFactorInput.Wrong)
        assertThat(SecondFactorInput.of(null)).isEqualTo(SecondFactorInput.Wrong)
    }

    @Test
    fun `generated recovery codes are ten, shown with dashes, of the alphabet, and hash the way they are read back`() {
        val codes = RecoveryCodes.generate()
        assertThat(codes).hasSize(10).doesNotHaveDuplicates()
        for (code in codes) {
            assertThat(code).matches("[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){3}")
            val read = SecondFactorInput.of(code) as SecondFactorInput.Recovery
            assertThat(RecoveryCodes.hash(read.normalized)).isEqualTo(RecoveryCodes.hashOfShown(code)).matches("[0-9a-f]{64}")
        }
    }

    @Test
    fun `the classes that hold a code or a secret print nothing of it`() {
        assertThat(SecondFactorInput.AppCode("123456").toString()).doesNotContain("123456")
        assertThat(SecondFactorInput.Recovery("7K2M9XQ4T0VB3HNP").toString()).doesNotContain("7K2M")
        assertThat(SecondFactorSetup("SECRETSECRET", "otpauth://x").toString()).isEqualTo("(redacted)")
    }
}

package dev.garmincoach.app.auth

import dev.garmincoach.app.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.time.Instant

/** ADR 0019 U1: the placeholder owner ('!' as hash) is an unknown user at login, without a bcrypt warning. */
@ExtendWith(OutputCaptureExtension::class)
class PlaceholderLoginTest {
    private val now = Instant.parse("2026-03-15T10:00:00Z")
    private val repo = InMemoryAuthRepository()
    private val service = AuthService(repo, MutableClock(now), LoginThrottle(), cost = 4)

    @Test
    fun `logging in as the placeholder owner fails like an unknown name and logs no bcrypt warning`(output: CapturedOutput) {
        repo.createPlaceholderOwnerIfEmpty(now)
        repo.createUser("alex", service.hash("correct horse battery"), Role.ADMIN, now)

        for (password in listOf("!", "", "correct horse battery")) {
            assertThatThrownBy { service.login("owner", password, ClientType.WEB, null, "1.1.1.1") }
                .isInstanceOfSatisfying(AuthException::class.java) { assertThat(it.code).isEqualTo("INVALID_CREDENTIALS") }
        }
        assertThat(repo.sessions).isEmpty()
        // A real user still logs in (the failures above are about the placeholder, not a broken service).
        service.login("alex", "correct horse battery", ClientType.WEB, null, "1.1.1.2")
        assertThat(repo.sessions).hasSize(1)
        assertThat(output.all).contains("Login failed").doesNotContain("does not look like BCrypt")
    }
}

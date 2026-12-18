package dev.opencoach.app.auth

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put

/**
 * ADR 0019 U8/U9 with auth off (the default): every request acts as the owner, an ADMIN, and still every admin
 * endpoint answers `404 AUTH_DISABLED` (auth off beats the admin check). The password-change gate does nothing.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc
@Import(PostgresTestContainer::class)
class AdminAuthDisabledTest {
    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    private fun MvcResult.code(): String? = Regex(""""code":"([A-Z_]+)"""").find(response.contentAsString)?.groupValues?.get(1)

    @Test
    fun `every admin endpoint answers 404 AUTH_DISABLED although the owner is an admin, and creates or changes nothing`() {
        val owner = postgres.ownerId()
        assertThat(postgres.owner.queryForObject("SELECT role FROM app_user WHERE id = ?", String::class.java, owner)).isEqualTo("ADMIN")
        val results = listOf(
            mvc.get("/api/admin/users").andReturn(),
            mvc.get("/api/admin/security").andReturn(),
            mvc.post("/api/admin/users") {
                contentType = MediaType.APPLICATION_JSON
                header("Origin", ALLOWED_ORIGIN)
                content = """{"username":"anna","initialPassword":"initial password 1","role":"USER"}"""
            }.andReturn(),
            mvc.post("/api/admin/users") {
                contentType = MediaType.APPLICATION_JSON
                header("Origin", ALLOWED_ORIGIN)
                content = """{"username":"""
            }.andReturn(),
            mvc.put("/api/admin/users/$owner/disabled") {
                contentType = MediaType.APPLICATION_JSON
                header("Origin", ALLOWED_ORIGIN)
                content = """{"disabled":true}"""
            }.andReturn(),
            mvc.put("/api/admin/users/$owner/password") {
                contentType = MediaType.APPLICATION_JSON
                header("Origin", ALLOWED_ORIGIN)
                content = """{"initialPassword":"initial password 1"}"""
            }.andReturn(),
            mvc.delete("/api/admin/users/$owner") { header("Origin", ALLOWED_ORIGIN) }.andReturn(),
            mvc.delete("/api/admin/users/999999") { header("Origin", ALLOWED_ORIGIN) }.andReturn(),
        )
        for (result in results) {
            assertThat(result.response.status).describedAs(result.request.requestURI).isEqualTo(404)
            assertThat(result.code()).isEqualTo("AUTH_DISABLED")
        }
        assertThat(postgres.owner.queryForList("SELECT disabled_at, must_change_password FROM app_user"))
            .containsExactly(mapOf("disabled_at" to null, "must_change_password" to false))
    }

    /**
     * With auth off no request has a session, so this only shows the owner's stored flag is never consulted; that the
     * gate itself ignores a must-change session with auth off is proven by PasswordChangeGateTest.
     */
    @Test
    fun `the gate does nothing with auth off, also for an owner whose flag is set`() {
        postgres.owner.update("UPDATE app_user SET must_change_password = true")
        try {
            assertThat(mvc.get("/api/home").andReturn().response.status).isEqualTo(200)
        } finally {
            postgres.owner.update("UPDATE app_user SET must_change_password = false")
        }
    }
}

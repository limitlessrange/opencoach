package dev.garmincoach.app.feedback

import com.jayway.jsonpath.JsonPath
import dev.garmincoach.app.auth.AuthService
import dev.garmincoach.app.auth.AuthenticatedSession
import dev.garmincoach.app.auth.ClientType
import dev.garmincoach.app.auth.CurrentUser
import dev.garmincoach.app.auth.Role
import dev.garmincoach.app.persistence.JdbcFeedbackRepository
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.app.support.ALLOWED_ORIGIN
import dev.garmincoach.app.support.NoOwnerScope
import dev.garmincoach.app.support.PostgresTestContainer
import dev.garmincoach.app.support.TestDatabase
import dev.garmincoach.app.web.AdminFeedbackController
import dev.garmincoach.app.web.SessionRequests
import dev.garmincoach.core.model.UserId
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

private const val PASSWORD = "correct horse battery"
private const val ADMIN = "fb-view-admin"
private const val MEMBER = "fb-view-member"
private val IMAGE = FeedbackImages.plainJpeg()

/**
 * ADR 0032 section 6 and ADR 0019 U20: `GET /api/admin/feedback/{userId}/{id}/screenshot`, the one admin read of another user's row. Admin only, by sender
 * id and the row's random id, in the sender's scope, with the headers of an image that must not be cached or sniffed. No list endpoint.
 */
@SpringBootTest(
    properties = [
        "garmincoach.auth.enabled=true",
        "garmincoach.auth.username=$ADMIN",
        "garmincoach.auth.password=$PASSWORD",
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.enabled=false",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
    ],
)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@NoOwnerScope
@Import(PostgresTestContainer::class)
class FeedbackAdminScreenshotTest {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var db: TestDatabase
    @Autowired lateinit var auth: AuthService
    @Autowired lateinit var repository: JdbcFeedbackRepository
    @Autowired lateinit var controller: AdminFeedbackController

    private var adminId = 0L
    private var memberId = 0L
    private lateinit var adminCookie: String
    private lateinit var memberCookie: String
    private lateinit var memberRow: UUID
    private lateinit var memberTextOnlyRow: UUID
    private lateinit var adminRow: UUID

    private fun insert(user: Long, screenshot: ByteArray?): UUID = UUID.randomUUID().also {
        db.owner.update("INSERT INTO feedback (user_id, id, created_at, screenshot) VALUES (?, ?, now(), ?)", user, it, screenshot)
    }

    @BeforeEach
    fun setUp() {
        db.owner.update("DELETE FROM feedback")
        db.owner.update("DELETE FROM auth_session")
        adminId = db.ownerId()
        db.owner.update("DELETE FROM app_user WHERE id <> ?", adminId)
        memberId = checkNotNull(
            db.owner.queryForObject(
                "INSERT INTO app_user (username, password_hash, role, created_at) VALUES (?, ?, 'USER', now()) RETURNING id",
                Long::class.java, MEMBER, auth.hash(PASSWORD),
            ),
        )
        memberRow = insert(memberId, IMAGE)
        memberTextOnlyRow = insert(memberId, null)
        adminRow = insert(adminId, byteArrayOf(0x55))
        adminCookie = login(ADMIN)
        memberCookie = login(MEMBER)
    }

    private fun login(username: String): String {
        val ip = "10.8.${ips.incrementAndGet() / 250}.${ips.get() % 250 + 1}"
        val result = mvc.perform(
            MockMvcRequestBuilders.post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).header("Origin", ALLOWED_ORIGIN)
                .content("""{"username":"$username","password":"$PASSWORD","client":"WEB"}""").with { it.also { r -> r.remoteAddr = ip } },
        ).andReturn()
        check(result.response.status in 200..299) { "login of $username: ${result.response.status}" }
        return checkNotNull(result.response.getHeader("Set-Cookie")).substringAfter("gc_session=").substringBefore(';')
    }

    private fun read(user: Any, id: Any, cookie: String? = adminCookie): MockHttpServletResponse {
        val request = MockMvcRequestBuilders.get("/api/admin/feedback/$user/$id/screenshot")
        if (cookie != null) request.cookie(Cookie("gc_session", cookie))
        return mvc.perform(request).andReturn().response
    }

    private fun code(response: MockHttpServletResponse): String = JsonPath.read(response.contentAsString, "$.code")

    @Test
    fun `an admin gets the image with no-store and nosniff`() {
        val response = read(memberId, memberRow)

        assertThat(response.status).isEqualTo(200)
        assertThat(response.contentType).isEqualTo("image/jpeg")
        assertThat(response.getHeader("Cache-Control")).isEqualTo("private, no-store")
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff")
        assertThat(response.getHeader("Content-Disposition")).isEqualTo("inline")
        assertThat(response.contentAsByteArray).isEqualTo(IMAGE)
    }

    @Test
    fun `the admin reads their own row too, and the sender id and row id must belong together`() {
        assertThat(read(adminId, adminRow).contentAsByteArray).containsExactly(0x55)
        // The member's row id under the admin's user id: not found (the read is by sender id AND row id, in the sender's scope).
        assertThat(read(adminId, memberRow).status).isEqualTo(404)
        assertThat(read(memberId, adminRow).status).isEqualTo(404)
    }

    @Test
    fun `a non-admin gets 403 ADMIN_REQUIRED, also for their own row`() {
        for (response in listOf(read(memberId, memberRow, memberCookie), read(adminId, adminRow, memberCookie), read(memberId, UUID.randomUUID(), memberCookie))) {
            assertThat(response.status).isEqualTo(403)
            assertThat(code(response)).isEqualTo("ADMIN_REQUIRED")
            assertThat(response.contentType).doesNotContain("image")
        }
    }

    @Test
    fun `no session is 401`() {
        assertThat(read(memberId, memberRow, cookie = null).status).isEqualTo(401)
    }

    @Test
    fun `an unknown user, an unknown id, a row without a screenshot and a purged row are 404 FEEDBACK_SCREENSHOT_NOT_FOUND`() {
        val purged = insert(memberId, IMAGE)
        db.owner.update("DELETE FROM feedback WHERE user_id = ? AND id = ?", memberId, purged)
        val cases = listOf(
            read(memberId + 1000, memberRow),
            read(memberId, UUID.randomUUID()),
            read(memberId, memberTextOnlyRow),
            read(memberId, purged),
            read(0, memberRow),
            read(-5, memberRow),
            read("abc", memberRow),
            read(memberId, "not-a-uuid"),
            read(memberId, "1-1-1-1-1"),
        )

        for (response in cases) {
            assertThat(response.status).isEqualTo(404)
            assertThat(code(response)).isEqualTo("FEEDBACK_SCREENSHOT_NOT_FOUND")
            assertThat(response.contentAsString).doesNotContain(MEMBER)
        }
    }

    @Test
    fun `there is no list endpoint`() {
        for (path in listOf("/api/admin/feedback", "/api/admin/feedback/$memberId", "/api/admin/feedback/$memberId/$memberRow")) {
            val response = mvc.perform(MockMvcRequestBuilders.get(path).cookie(Cookie("gc_session", adminCookie))).andReturn().response
            assertThat(response.status).describedAs(path).isEqualTo(404)
            assertThat(response.contentType.orEmpty()).doesNotContain("image")
        }
    }

    @Test
    fun `after the read the request scope is the admin's again`() {
        val request = MockHttpServletRequest().also {
            SessionRequests.setSession(it, AuthenticatedSession(CurrentUser(adminId, ADMIN, Role.ADMIN), 1L, ClientType.WEB, refreshed = false, mustChangePassword = false))
        }

        UserScope.run(adminId) {
            val response = controller.screenshot(memberId.toString(), memberRow.toString(), request)

            assertThat(response.body).isEqualTo(IMAGE)
            assertThat(UserScope.currentUserId()).describedAs("the scope after the read").isEqualTo(adminId)
            // The request's own reads see the admin's rows again, not the sender's.
            assertThat(repository.lockAndCountSince(UserId(adminId), Instant.EPOCH)).isEqualTo(1)
            assertThat(repository.lockAndCountSince(UserId(memberId), Instant.EPOCH)).describedAs("the member's rows are not visible in the admin's scope").isZero()
        }
        assertThat(UserScope.currentUserId()).isNull()
    }

    companion object {
        private val ips = AtomicInteger()
    }
}

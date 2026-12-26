package dev.opencoach.app.web

import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.truncateData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put

/**
 * ADR 0046 section 2.3 end to end with login OFF (the person is the owner): no row answers off, turning routes off needs the yes (409
 * ROUTES_CONFIRM_REQUIRED, nothing changes) and then removes the stored points and sets the statuses to OFF, turning on sets OFF to PENDING where the
 * file is still stored. The body is checked like the other account bodies.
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
class RoutesEndToEndTest {

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase

    private val owner get() = postgres.ownerId()

    @BeforeEach
    fun clean() {
        postgres.owner.truncateData(ALL_DATA_TABLES)
        // The owner of a database that was migrated before there were people has no row: that is off (the bootstrap state of the tests says on).
        postgres.owner.update("DELETE FROM route_settings")
    }

    private fun put(body: String?) = mvc.put("/api/account/routes") {
        contentType = MediaType.APPLICATION_JSON
        header("Origin", ALLOWED_ORIGIN)
        if (body != null) content = body
    }.andReturn().response

    private fun get() = mvc.get("/api/account/routes").andReturn().response

    private fun activity(id: Long, route: String, withFile: Boolean) {
        postgres.owner.update(
            "INSERT INTO activity (user_id, activity_id, summary_raw, summary_synced_at, file_status, route_status) VALUES (?, ?, '{}', now(), 'DONE', ?)", owner, id, route,
        )
        if (withFile) postgres.owner.update("INSERT INTO activity_file (user_id, activity_id, fit, stored_at) VALUES (?, ?, '\\x01'::bytea, now())", owner, id)
        if (route == "DONE") {
            for (seq in 0..1) {
                postgres.owner.update("INSERT INTO activity_route_point (user_id, activity_id, seq, ts, lat, lon) VALUES (?, ?, ?, now(), 52.0, 5.0)", owner, id, seq)
            }
        }
    }

    private fun status(id: Long) = postgres.owner.queryForObject("SELECT route_status FROM activity WHERE user_id = ? AND activity_id = ?", String::class.java, owner, id)

    private fun points() = postgres.owner.queryForObject("SELECT count(*) FROM activity_route_point WHERE user_id = ?", Int::class.java, owner)

    @Test
    fun `a person without a row is off, and on, off with the yes, on again follow the ADR`() {
        assertThat(get().contentAsString).isEqualTo("""{"on":false}""")
        activity(1, "DONE", withFile = true)
        activity(2, "DONE", withFile = false)
        activity(3, "NONE", withFile = true)

        assertThat(put("""{"on":true}""").contentAsString).isEqualTo("""{"on":true}""")
        assertThat(get().contentAsString).isEqualTo("""{"on":true}""")

        val refused = put("""{"on":false}""")
        assertThat(refused.status).isEqualTo(409)
        assertThat(refused.contentAsString).contains("\"code\":\"ROUTES_CONFIRM_REQUIRED\"")
        assertThat(put("""{"on":false,"confirmed":false}""").status).isEqualTo(409)
        assertThat(get().contentAsString).describedAs("nothing changed").isEqualTo("""{"on":true}""")
        assertThat(points()).isEqualTo(4)

        val off = put("""{"on":false,"confirmed":true}""")
        assertThat(off.status).isEqualTo(200)
        assertThat(off.contentAsString).isEqualTo("""{"on":false}""")
        assertThat(get().contentAsString).isEqualTo("""{"on":false}""")
        assertThat(points()).describedAs("every stored point is gone").isZero()
        assertThat(listOf(1L, 2L, 3L).map { status(it) }).containsExactly("OFF", "OFF", "NONE")

        assertThat(put("""{"on":true}""").status).isEqualTo(200)
        assertThat(listOf(1L, 2L, 3L).map { status(it) }).describedAs("PENDING where the file is").containsExactly("PENDING", "OFF", "NONE")
        assertThat(points()).isZero()

        assertThat(put("""{"on":false,"confirmed":true}""").status).describedAs("off again").isEqualTo(200)
        assertThat(status(1)).isEqualTo("OFF")
    }

    @Test
    fun `a body that is not on true or false, or a confirmed that is not true or false, is a 400 and changes nothing`() {
        for (body in listOf("{}", """{"on":"yes"}""", """{"on":null}""", """{"on":true,"confirmed":"yes"}""", "[]", "true")) {
            assertThat(put(body).status).describedAs(body).isEqualTo(400)
        }
        assertThat(put(null).status).isEqualTo(400)
        assertThat(get().contentAsString).isEqualTo("""{"on":false}""")
    }
}

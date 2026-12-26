package dev.opencoach.app.persistence

import dev.opencoach.app.support.testUser
import dev.opencoach.app.support.PersistenceTest
import dev.opencoach.core.owner.*
import dev.opencoach.app.support.activityFile
import dev.opencoach.app.support.activitySummary
import dev.opencoach.core.model.ActivityFile
import dev.opencoach.core.model.RoutePoint
import dev.opencoach.core.model.RouteStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant

@PersistenceTest
class JdbcRouteTest @Autowired constructor(
    private val repository: JdbcActivityRepository,
    private val queries: JdbcWorkoutQueries,
    private val jdbc: JdbcTemplate,
) {
    private val t0 = Instant.parse("2026-03-10T08:00:00Z")
    private val metre = Math.toDegrees(1.0 / 6_371_000.0)

    /**
     * [count] points 90 m apart going north. The repository stores the points it is given as they are (ADR 0046 section 2.4: the route decoder cut them
     * before it thinned them; the cut itself is proven in `RouteTrimTest`, `RouteEndToEndTest` and `RoutePrivacyStoreTest`).
     */
    private fun route(count: Int, startLat: Double = 52.0, bpmAt: (Int) -> Int? = { 120 }) =
        List(count) { RoutePoint(t0.plusSeconds(it * 45L), startLat + it * 90 * metre, 20.0, bpmAt(it), 2.5) }

    private fun fileWith(id: Long, route: List<RoutePoint>) = activityFile(id, 100).let { ActivityFile(id, it.fitBytes, it.heartRate, route) }

    private fun routeStatus(id: Long) = jdbc.queryForObject("SELECT route_status FROM activity WHERE activity_id = ?", String::class.java, id)
    private fun pointCount(id: Long) = jdbc.queryForObject("SELECT count(*) FROM activity_route_point WHERE activity_id = ?", Int::class.java, id)

    @Test
    fun `new activities start with route PENDING`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        assertThat(routeStatus(1)).isEqualTo("PENDING")
    }

    @Test
    fun `a file with positions stores the route points with the file and the activity has a route`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))

        repository.saveFile(testUser(), fileWith(1, route(12) { if (it == 4) null else 120 }))

        assertThat(routeStatus(1)).isEqualTo("DONE")
        assertThat(queries.routePoints(1).map { it.timestamp }).isEqualTo((0..11).map { t0.plusSeconds(it * 45L) })
        assertThat(queries.routePoints(1).map { it.bpm }).containsExactly(120, 120, 120, 120, null, 120, 120, 120, 120, 120, 120, 120)
        assertThat(queries.routePoints(1)[0].speedMps).isEqualTo(2.5)
        assertThat(queries.activity(1)?.hasRoute).isTrue()
    }

    @Test
    fun `a deleted file (ADR 0046) is no longer pending even when the status is PENDING again, and the route points stay`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        repository.saveFile(testUser(), fileWith(1, route(12)))
        jdbc.update("UPDATE activity SET route_status = 'PENDING' WHERE activity_id = 1")
        assertThat(repository.pendingRouteIds(testUser(), 10)).containsExactly(1L)

        jdbc.update("DELETE FROM activity_file WHERE activity_id = 1")

        assertThat(repository.pendingRouteIds(testUser(), 10)).describedAs("no file, nothing to decode").isEmpty()
        assertThat(repository.fitBytes(testUser(), 1)).isNull()
        assertThat(pointCount(1)).describedAs("the decoded route stays").isEqualTo(12)
    }

    @Test
    fun `a file without positions is NONE, has no points and no route`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))

        repository.saveFile(testUser(), fileWith(1, emptyList()))

        assertThat(routeStatus(1)).isEqualTo("NONE")
        assertThat(pointCount(1)).isZero()
        assertThat(queries.activity(1)?.hasRoute).isFalse()
        // The same count sees points once the activity has a route (ADR 0019 U4).
        repository.saveRoute(testUser(), 1, route(12))
        assertThat(pointCount(1)).isEqualTo(12)
    }

    @Test
    fun `a file that is UNAVAILABLE has no route to wait for`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))

        repository.markFileUnavailable(testUser(), 1, "gone")

        assertThat(routeStatus(1)).isEqualTo("NONE")
    }

    @Test
    fun `a file that is FAILED has no route to wait for, but a retryable failure keeps it PENDING`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))

        repository.recordFileFailure(testUser(), 1, "flaky", maxAttempts = 2)
        assertThat(routeStatus(1)).isEqualTo("PENDING")

        repository.recordFileFailure(testUser(), 1, "flaky", maxAttempts = 2)
        assertThat(routeStatus(1)).isEqualTo("NONE")
    }

    @Test
    fun `re-saving a file replaces the points in one go`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        repository.saveFile(testUser(), fileWith(1, route(12)))

        repository.saveFile(testUser(), fileWith(1, route(10, startLat = 50.0)))

        assertThat(queries.routePoints(1)).hasSize(10)
        assertThat(queries.routePoints(1).map { it.lat }).allSatisfy { assertThat(it).isBetween(50.0, 50.01) }
        repository.saveFile(testUser(), fileWith(1, emptyList()))
        assertThat(pointCount(1)).isZero()
        assertThat(routeStatus(1)).isEqualTo("NONE")
    }

    @Test
    fun `pending route ids are the PENDING routes with a DONE file, newest first, limited`() {
        repository.upsertSummaries(testUser(), 
            listOf(
                activitySummary(1, t0), activitySummary(2, t0.plusSeconds(100)), activitySummary(3, t0.plusSeconds(200)),
                activitySummary(4, t0.plusSeconds(300)), activitySummary(5, t0.plusSeconds(400)),
            ),
        )
        listOf(1L, 2L, 3L, 5L).forEach { repository.saveFile(testUser(), activityFile(it, 100)) }
        listOf(1L, 2L, 3L).forEach { jdbc.update("UPDATE activity SET route_status = 'PENDING' WHERE activity_id = ?", it) }
        repository.markFileUnavailable(testUser(), 4, "x") // PENDING route, file not DONE: skipped

        assertThat(repository.pendingRouteIds(testUser(), 10)).containsExactly(3L, 2L, 1L)
        assertThat(repository.pendingRouteIds(testUser(), 2)).containsExactly(3L, 2L)
        assertThat(repository.fitBytes(testUser(), 1)).containsExactly(1, 2, 3)
    }

    @Test
    fun `saveRoute and markRoute set the status and replace the points`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        repository.saveFile(testUser(), activityFile(1, 100))
        jdbc.update("UPDATE activity SET route_status = 'PENDING'")

        repository.saveRoute(testUser(), 1, route(12))
        assertThat(routeStatus(1)).isEqualTo("DONE")
        assertThat(pointCount(1)).isEqualTo(12)

        repository.markRoute(testUser(), 1, RouteStatus.FAILED)
        assertThat(routeStatus(1)).isEqualTo("FAILED")
        assertThat(pointCount(1)).isZero()
    }

    @Test
    fun `route points go with their activity`() {
        repository.upsertSummaries(testUser(), listOf(activitySummary(1)))
        repository.saveFile(testUser(), fileWith(1, route(12)))
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point", Int::class.java)).isEqualTo(12)

        jdbc.update("DELETE FROM activity WHERE activity_id = 1")

        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_route_point", Int::class.java)).isZero()
    }
}

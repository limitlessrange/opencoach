package dev.garmincoach.app.scheduling

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.integrations.IntegrationsService
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.model.UserId
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private val FIRST = UserId(7)
private val SECOND = UserId(8)

/** The user loop of the integrations timers (ADR 0021 section 6, R21), without a database. */
@Timeout(20)
class IntegrationsSchedulerTest {
    private val executor = Executors.newSingleThreadExecutor()
    private val service = mockk<IntegrationsService>(relaxed = true)
    private val users = FakeSyncUsers(listOf(FIRST, SECOND))
    private val refreshed = CopyOnWriteArrayList<UserId>()

    private class RecordingCoach : CoachTriggerHook {
        val calendar = CopyOnWriteArrayList<UserId>()
        override fun afterCheckin(userId: UserId) = Unit
        override fun afterSync(userId: UserId) = Unit
        override fun afterCalendarRefresh(userId: UserId) { calendar += userId }
    }

    private val coach = RecordingCoach()

    private fun scheduler(authEnabled: Boolean) = IntegrationsScheduler(service, users, AuthProperties(enabled = authEnabled), executor, coach)

    /** Every refresh of [FIRST] and [SECOND] runs [answer] with the user it is for. */
    private fun stubAll(answer: (UserId) -> Unit) {
        for (user in listOf(FIRST, SECOND)) every { service.refreshAllFeeds(user) } answers { answer(user) }
    }

    private fun idle() = executor.submit {}.get(5, TimeUnit.SECONDS)

    @AfterEach
    fun stop() {
        executor.shutdownNow()
    }

    @Test
    fun `with auth on every enabled user is refreshed in their own scope, a user whose refresh throws does not stop the others`() {
        val scopes = ConcurrentHashMap<Long, Long>()
        stubAll { user ->
            scopes[user.value] = UserScope.currentUserId() ?: -1
            refreshed += user
            if (user == FIRST) error("boom")
        }

        scheduler(authEnabled = true).refreshCalendars()
        idle()

        assertThat(refreshed).containsExactly(FIRST, SECOND)
        assertThat(scopes).containsEntry(7L, 7L).containsEntry(8L, 8L)
        assertThat(coach.calendar).describedAs("the coach hears about the user whose refresh worked").containsExactly(SECOND)
        assertThat(UserScope.currentUserId()).isNull()
    }

    @Test
    fun `with auth off only the owner is refreshed`() {
        stubAll { refreshed += it }

        scheduler(authEnabled = false).refreshCalendars()
        idle()

        assertThat(refreshed).containsExactly(FIRST)
    }

    @Test
    fun `a tick that finds the previous one still running is skipped, and the next one runs again`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        stubAll {
            refreshed += it
            started.countDown()
            release.await(10, TimeUnit.SECONDS)
        }
        val scheduler = scheduler(authEnabled = false)

        scheduler.refreshCalendars()
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue()
        scheduler.refreshCalendars() // skipped: busy
        release.countDown()
        idle()
        assertThat(refreshed).containsExactly(FIRST)

        scheduler.refreshCalendars()
        idle()
        assertThat(refreshed).containsExactly(FIRST, FIRST)
    }

    @Test
    fun `an interrupted loop stops before the next user`() {
        stubAll {
            refreshed += it
            Thread.currentThread().interrupt()
        }

        scheduler(authEnabled = true).refreshCalendars()
        idle()

        assertThat(refreshed).containsExactly(FIRST)
    }
}

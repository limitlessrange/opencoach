package dev.garmincoach.app.scheduling

import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.integrations.IntegrationsService
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.model.UserId
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The timers of the integrations (ADR 0021 section 6): every calendar feed every 30 minutes, the Mealie recipes daily.
 * Same pattern as [SyncScheduler]: ONE task on the integrations executor over the users (the enabled users, or only
 * the owner with auth off), one at a time, each inside the [UserScope] of its user. A tick that finds the previous one
 * still running is skipped. A failing user never stops the others.
 */
@Component
class IntegrationsScheduler(
    private val integrations: IntegrationsService,
    private val users: SyncUsers,
    private val auth: AuthProperties,
    @param:Qualifier("integrationsExecutor") private val executor: ExecutorService,
    /** ADR 0021 section 4.3: the coach hears that a user's calendar was refreshed. */
    private val coach: CoachTriggerHook = CoachTriggerHook.NONE,
) {
    private val calendarBusy = AtomicBoolean(false)
    private val recipesBusy = AtomicBoolean(false)

    @Scheduled(
        fixedDelayString = "\${garmincoach.integrations.calendar-refresh-interval:30m}",
        initialDelayString = "\${garmincoach.integrations.calendar-refresh-interval:30m}",
    )
    fun refreshCalendars() = submit(calendarBusy, "calendar") {
        integrations.refreshAllFeeds(it)
        coach.afterCalendarRefresh(it)
    }

    @Scheduled(cron = "\${garmincoach.integrations.recipes-cron:0 0 6 * * *}", zone = "\${garmincoach.sync.zone:}")
    fun refreshRecipes() = submit(recipesBusy, "recipes") { integrations.refreshRecipes(it) }

    private fun submit(busy: AtomicBoolean, name: String, perUser: (UserId) -> Unit) {
        if (!busy.compareAndSet(false, true)) {
            log.info("Skipped {} refresh: the previous one is still running", name)
            return
        }
        try {
            executor.execute {
                try {
                    for (userId in candidates()) {
                        if (Thread.currentThread().isInterrupted) return@execute
                        try {
                            UserScope.run(userId.value) { perUser(userId) }
                        } catch (e: Exception) {
                            log.warn("{} refresh of user {} failed unexpectedly ({})", name, userId.value, e.javaClass.simpleName)
                        }
                    }
                } finally {
                    busy.set(false)
                }
            }
        } catch (_: RejectedExecutionException) {
            busy.set(false)
            log.warn("{} refresh rejected: the application is shutting down", name)
        }
    }

    private fun candidates(): List<UserId> = if (auth.enabled) users.enabledUserIds() else listOfNotNull(users.ownerId())

    private companion object {
        val log = LoggerFactory.getLogger(IntegrationsScheduler::class.java)
    }
}

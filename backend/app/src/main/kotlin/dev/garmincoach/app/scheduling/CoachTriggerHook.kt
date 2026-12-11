package dev.garmincoach.app.scheduling

import dev.garmincoach.core.model.UserId

/**
 * Where the coach hears that something changed for a user (ADR 0021 section 4.3): after a check-in is saved, after a
 * sync run and after a calendar refresh. Implementations must not throw and must not do the work on the caller's thread.
 */
interface CoachTriggerHook {
    fun afterCheckin(userId: UserId)
    fun afterSync(userId: UserId)
    fun afterCalendarRefresh(userId: UserId)

    companion object {
        val NONE: CoachTriggerHook = object : CoachTriggerHook {
            override fun afterCheckin(userId: UserId) = Unit
            override fun afterSync(userId: UserId) = Unit
            override fun afterCalendarRefresh(userId: UserId) = Unit
        }
    }
}

package dev.opencoach.core.onboarding

import dev.opencoach.core.model.UserId

/** Whether the person turned the coach on (the opt-in of ADR 0021 section 0). The coach profile answers it (`profile.ProfileReads`). */
fun interface CoachSwitch {
    fun coachOn(userId: UserId): Boolean
}

package dev.garmincoach.app.scheduling

import dev.garmincoach.core.energy.ConsentState
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.ActiveFunctionsReader
import dev.garmincoach.core.port.EnergySettingsRepository

/**
 * ADR 0034 section 3.5: does [userId] get the 15-minute energy pull? True only with Energie on AND the current consent stored.
 * Asked by the scheduler inside the user's scope, never by core (the full-run plan never reads a switch, ADR 0033 I3).
 */
fun interface EnergyPullGate {
    fun isEnergyUser(userId: UserId): Boolean

    companion object {
        val NEVER = EnergyPullGate { false }
    }
}

/** The gate from the stored switches and consent: Energie on, current consent version. */
class StoredEnergyPullGate(
    private val functions: ActiveFunctionsReader,
    private val settings: EnergySettingsRepository,
) : EnergyPullGate {
    override fun isEnergyUser(userId: UserId): Boolean =
        functions.read(userId).energy && settings.find(userId)?.consent == ConsentState.CURRENT
}

package dev.opencoach.core.energy

import dev.opencoach.core.model.UserId

/** Whether the person has the function Energie on; the wiring fills it with the switches of `onboarding` (ADR 0045 rule 2c). */
fun interface EnergyActive {
    fun isOn(userId: UserId): Boolean
}

/** Switches the function Energie off as the person's own choice, for the wipe of ADR 0034 section 2.3. */
fun interface EnergySwitchOff {
    fun switchOff(userId: UserId)
}

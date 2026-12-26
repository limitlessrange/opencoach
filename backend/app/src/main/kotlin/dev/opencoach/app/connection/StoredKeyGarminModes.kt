package dev.opencoach.app.connection

import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.GarminAnswer
import dev.opencoach.core.onboarding.port.OnboardingRepository

/**
 * ADR 0033 section 1, derived on every call, never stored: CONNECTED when a key is stored ([hasKey] only says whether one exists, it never
 * reads the key; INVALID and EXPIRED keys count), else NONE when the answer is "Nee", else PENDING.
 */
class StoredKeyGarminModes(
    private val hasKey: (UserId) -> Boolean,
    private val onboarding: OnboardingRepository,
) : GarminModes {
    override fun mode(userId: UserId): GarminMode = when {
        hasKey(userId) -> GarminMode.CONNECTED
        onboarding.find(userId)?.garminAnswer == GarminAnswer.NO -> GarminMode.NONE
        else -> GarminMode.PENDING
    }
}

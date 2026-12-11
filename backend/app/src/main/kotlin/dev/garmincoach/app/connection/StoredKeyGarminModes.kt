package dev.garmincoach.app.connection

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.GarminAnswer
import dev.garmincoach.core.onboarding.GarminMode
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.OnboardingRepository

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

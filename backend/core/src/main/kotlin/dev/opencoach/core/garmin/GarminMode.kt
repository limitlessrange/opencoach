package dev.opencoach.core.garmin

import dev.opencoach.core.model.UserId

/**
 * ADR 0033 section 1: how the person's Garmin stands. Derived per request, never stored as such: CONNECTED = a key is stored
 * (INVALID and EXPIRED included), NONE = no key and the answer "Nee", PENDING = no key and the answer "Ja" or none.
 */
enum class GarminMode { CONNECTED, NONE, PENDING }

/** ADR 0033 section 1: the Garmin mode of the user, derived from the stored key and the answer. Read per request. */
fun interface GarminModes {
    fun mode(userId: UserId): GarminMode
}

/** 409 GARMIN_CONNECTED: a key is stored, so the "Heb je een Garmin?" answer (and manual entry, later) is closed. */
class GarminConnectedException : RuntimeException("A Garmin is connected")

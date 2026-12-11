package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.PlannedKind

/**
 * The minutes of a fixed session in the profile form (ADR 0022 F22 amendment 4, D76): 10 up to 120 for every kind, and up to 300 for a
 * run, ride, swim or walk (the server accepts 10-300 for those, 10-120 for the rest). The stepper moves by 5 up to 120 and by 15 from
 * 120 to 300; a kind with a lower ceiling takes the minutes down to it.
 */
object SessionMinutes {
    const val MIN = 10
    const val SHORT_MAX = 120
    const val LONG_MAX = 300
    private const val FINE = 5
    private const val COARSE = 15

    /** Kinds whose sessions can be long enough to need food on the way. */
    val LONG_KINDS: Set<PlannedKind> = setOf(PlannedKind.RUN, PlannedKind.CYCLING, PlannedKind.SWIM, PlannedKind.WALK)

    fun max(kind: PlannedKind): Int = if (kind in LONG_KINDS) LONG_MAX else SHORT_MAX

    /** One step up from [minutes]: +5 below 120, +15 from 120, never past the ceiling of [kind]. */
    fun up(minutes: Int, kind: PlannedKind): Int {
        val next = if (minutes < SHORT_MAX) (minutes + FINE).coerceAtMost(SHORT_MAX) else SHORT_MAX + ((minutes - SHORT_MAX) / COARSE + 1) * COARSE
        return next.coerceAtMost(max(kind))
    }

    /** One step down from [minutes]: -15 above 120 (not below 120), -5 from 120 down, never below 10. */
    fun down(minutes: Int): Int = if (minutes > SHORT_MAX) (minutes - COARSE).coerceAtLeast(SHORT_MAX) else (minutes - FINE).coerceAtLeast(MIN)

    /** [minutes] inside the range of [kind] (a kind change from a long run to basketball). */
    fun clamp(minutes: Int, kind: PlannedKind): Int = minutes.coerceIn(MIN, max(kind))
}

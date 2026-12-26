package dev.opencoach.core.planner

import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.plan.Intensity

/** ADR 0021 section 3.1: the effort of a planned workout and the level of today's call map 1:1 (HARD is GO). */
internal fun Intensity.toCallLevel(): CallLevel = when (this) {
    Intensity.REST -> CallLevel.REST
    Intensity.EASY -> CallLevel.EASY
    Intensity.NORMAL -> CallLevel.NORMAL
    Intensity.HARD -> CallLevel.GO
}

/** The other way round, see [toCallLevel]. */
internal fun CallLevel.toIntensity(): Intensity = when (this) {
    CallLevel.REST -> Intensity.REST
    CallLevel.EASY -> Intensity.EASY
    CallLevel.NORMAL -> Intensity.NORMAL
    CallLevel.GO -> Intensity.HARD
}

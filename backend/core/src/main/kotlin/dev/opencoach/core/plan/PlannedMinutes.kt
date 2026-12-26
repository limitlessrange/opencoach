package dev.opencoach.core.plan

/** How long a planned workout may be (guardrail G9). A fixed session of the person may be longer: `CoachProfile.maxMinutes`. */
object PlannedMinutes {
    const val MIN = 10
    const val MAX = 120
}

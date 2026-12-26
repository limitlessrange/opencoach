package dev.opencoach.core.bodycoach

import dev.opencoach.core.body.BodyKind
import dev.opencoach.core.body.BodySeverity

/** An open body spot (ADR 0016) as the planner and the workout builder see it: [part] is the part id, [mode] decides guardrail G3. */
data class OpenSpot(val part: String, val kind: BodyKind, val severity: BodySeverity, val mode: SuggestionMode)

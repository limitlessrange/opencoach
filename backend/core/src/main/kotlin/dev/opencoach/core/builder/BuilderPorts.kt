package dev.opencoach.core.builder

import dev.opencoach.core.bodycoach.ExerciseLibrary
import dev.opencoach.core.builder.port.BuiltWorkoutQueries
import dev.opencoach.core.builder.port.FocusQueries

/**
 * What the coach chat needs to offer the workout builder's tools (ADR 0026): the person's workouts and focuses, only to read (a tool
 * prepares a card, the tap writes), the library and the one validation.
 */
class BuilderPorts(
    val workouts: BuiltWorkoutQueries,
    val focuses: FocusQueries,
    val validator: WorkoutValidator,
    val library: ExerciseLibrary,
)

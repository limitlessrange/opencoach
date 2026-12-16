package dev.opencoach.core.builder

import dev.opencoach.core.bodycoach.ExerciseLibrary
import dev.opencoach.core.port.FocusRepository
import dev.opencoach.core.port.WorkoutRepository

/** What the coach chat needs to offer the workout builder's tools (ADR 0026): the person's workouts and focuses, the library and the one validation. */
class BuilderPorts(
    val workouts: WorkoutRepository,
    val focuses: FocusRepository,
    val validator: WorkoutValidator,
    val library: ExerciseLibrary,
)

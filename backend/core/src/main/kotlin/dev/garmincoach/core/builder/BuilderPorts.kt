package dev.garmincoach.core.builder

import dev.garmincoach.core.bodycoach.ExerciseLibrary
import dev.garmincoach.core.port.FocusRepository
import dev.garmincoach.core.port.WorkoutRepository

/** What the coach chat needs to offer the workout builder's tools (ADR 0026): the person's workouts and focuses, the library and the one validation. */
class BuilderPorts(
    val workouts: WorkoutRepository,
    val focuses: FocusRepository,
    val validator: WorkoutValidator,
    val library: ExerciseLibrary,
)

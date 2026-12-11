package dev.garmincoach.app.web

import dev.garmincoach.core.bodycoach.HeldAdvice
import dev.garmincoach.core.bodycoach.LibraryExercise
import dev.garmincoach.core.bodycoach.LibrarySource
import dev.garmincoach.core.bodycoach.PartSuggestions
import dev.garmincoach.core.bodycoach.SpotSuggestion
import dev.garmincoach.core.bodycoach.SuggestedExercise
import dev.garmincoach.core.bodycoach.Suggestions
import java.time.LocalDate

/** ADR 0016 section 5. Web-only DTOs: codes and numbers, enums by name, explicit `null`. */
data class SuggestedExerciseResponse(
    val id: String,
    val role: String,
    val name: String,
    val level: String,
    val equipment: String?,
    val primaryMuscles: List<String>,
    val garmin: String?,
    val photo: String,
    val doneToday: Boolean,
)

data class SpotSuggestionResponse(
    val part: String,
    val kind: String,
    val severity: String,
    val since: LocalDate,
    val mode: String,
    val physio: Boolean,
    val recurring: Boolean,
    val exercises: List<SuggestedExerciseResponse>,
)

data class HeldAdviceResponse(
    val adviceId: String,
    val exerciseKey: String,
    val part: String,
    val kind: String,
    val severity: String,
    val stayKg: Double,
)

data class SuggestionsResponse(val date: LocalDate, val spots: List<SpotSuggestionResponse>, val held: List<HeldAdviceResponse>)

data class PartSuggestionsResponse(val part: String, val open: Boolean, val spot: SpotSuggestionResponse?, val held: List<HeldAdviceResponse>)

data class InstructionsResponse(val en: List<String>, val nl: List<String>)

data class ExerciseSourceResponse(val library: String, val commit: String)

data class LibraryExerciseResponse(
    val id: String,
    val name: String,
    val role: String,
    val gentle: Boolean,
    val level: String,
    val equipment: String?,
    val force: String?,
    val mechanic: String?,
    val primaryMuscles: List<String>,
    val secondaryMuscles: List<String>,
    val instructions: InstructionsResponse,
    val photos: List<String>,
    val garmin: String?,
    val source: ExerciseSourceResponse,
)

private fun photoPath(id: String, n: Int) = "/api/exercises/$id/photos/$n"

private fun SuggestedExercise.toResponse() = SuggestedExerciseResponse(
    exercise.id, exercise.role.name, exercise.name, exercise.level, exercise.equipment, exercise.primaryMuscles,
    exercise.garmin, photoPath(exercise.id, 0), doneToday,
)

private fun SpotSuggestion.toResponse() = SpotSuggestionResponse(
    part.id, kind.name, severity.name, since, mode.name, physio, recurring, exercises.map { it.toResponse() },
)

private fun HeldAdvice.toResponse() = HeldAdviceResponse(adviceId, exerciseKey, part.id, kind.name, severity.name, stayKg)

fun Suggestions.toResponse() = SuggestionsResponse(date, spots.map { it.toResponse() }, held.map { it.toResponse() })

fun PartSuggestions.toResponse() = PartSuggestionsResponse(part.id, open, spot?.toResponse(), held.map { it.toResponse() })

fun LibraryExercise.toResponse(source: LibrarySource) = LibraryExerciseResponse(
    id, name, role.name, gentle, level, equipment, force, mechanic, primaryMuscles, secondaryMuscles,
    InstructionsResponse(instructionsEn, instructionsNl), (0 until photos).map { photoPath(id, it) }, garmin,
    ExerciseSourceResponse(source.library, source.commit),
)

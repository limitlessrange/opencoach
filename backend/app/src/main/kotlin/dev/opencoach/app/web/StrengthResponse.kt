package dev.opencoach.app.web

import dev.opencoach.core.strength.Advice
import dev.opencoach.core.strength.AdviceEvidence
import dev.opencoach.core.strength.ExerciseDetail
import dev.opencoach.core.strength.ExerciseSession
import dev.opencoach.core.strength.ExerciseSettings
import dev.opencoach.core.strength.ExerciseSummary
import dev.opencoach.core.strength.StrengthOverview
import java.time.LocalDate

/** ADR 0015 section 5. Web-only DTOs: codes and numbers, enums by name, explicit `null`. */
data class AdviceEvidenceResponse(val sets: Int, val repsPerSet: List<Int>, val weightKg: Double, val repHigh: Int)

data class AdviceResponse(
    val id: String,
    val kind: String,
    val reason: String,
    val exerciseKey: String,
    val category: String,
    val exerciseName: String?,
    val workoutName: String?,
    val sessionDate: LocalDate,
    val activityId: Long,
    val fromKg: Double,
    val toKg: Double,
    val evidence: AdviceEvidenceResponse,
    /** ADR 0016: the spot id that holds the advice back; null unless kind is HOLD. */
    val part: String?,
)

data class StrengthExerciseSummaryResponse(
    val exerciseKey: String,
    val category: String,
    val exerciseName: String?,
    val sessions: Int,
    val lastDate: LocalDate,
    val topKg: Double?,
    val plannedKg: Double?,
    val nextKg: Double?,
    val trend: String,
    val openAdvice: Boolean,
    /** ADR 0015 K15/K16. */
    val pinned: Boolean,
    val e1rmKg: Double?,
    /** The best set of the last 5 sessions, oldest first; `[]` unless pinned. */
    val recent: List<RecentSetResponse>,
)

data class RecentSetResponse(val date: LocalDate, val activityId: Long, val kg: Double?, val reps: Int, val e1rmKg: Double?)

/** ADR 0015 (2026-12-26): [decision] is `DONE` or `DISMISSED`; [advice] has the shape of an open suggestion. */
data class DecidedAdviceResponse(val decision: String, val advice: AdviceResponse)

/** [decided] is never null, `[]` when there is none. */
data class StrengthResponse(val advice: List<AdviceResponse>, val exercises: List<StrengthExerciseSummaryResponse>, val decided: List<DecidedAdviceResponse>)

data class ExerciseSettingsResponse(val repLow: Int, val repHigh: Int, val sets: Int, val stepKg: Double, val source: String)

data class ExerciseSessionResponse(
    val date: LocalDate,
    val activityId: Long,
    val workoutName: String?,
    val topKg: Double?,
    val plannedKg: Double?,
    val volumeKg: Double,
    val sets: Int,
    val reps: Int,
    val repsPerSet: List<Int>,
    val targetReached: Boolean,
    /** ADR 0015 K14: the session's estimated max, information only; null when no set qualifies. */
    val e1rmKg: Double?,
)

data class StrengthExerciseResponse(
    val exerciseKey: String,
    val category: String,
    val exerciseName: String?,
    val from: LocalDate,
    val to: LocalDate,
    val settings: ExerciseSettingsResponse,
    val sessions: List<ExerciseSessionResponse>,
    val advice: List<AdviceResponse>,
    val pinned: Boolean,
)

private fun AdviceEvidence.toResponse() = AdviceEvidenceResponse(sets, repsPerSet, weightKg, repHigh)

private fun Advice.toResponse() = AdviceResponse(
    id, kind.name, reason.name, exerciseKey, category, exerciseName, workoutName, sessionDate, activityId, fromKg, toKg, evidence.toResponse(), part?.id,
)

private fun ExerciseSummary.toResponse() = StrengthExerciseSummaryResponse(
    exerciseKey, category, exerciseName, sessions, lastDate, topKg, plannedKg, nextKg, trend.name, openAdvice, pinned, e1rmKg,
    recent.map { RecentSetResponse(it.date, it.activityId, it.kg, it.reps, it.e1rmKg) },
)

private fun ExerciseSettings.toResponse() = ExerciseSettingsResponse(repLow, repHigh, sets, stepKg, source.name)

private fun ExerciseSession.toResponse() =
    ExerciseSessionResponse(date, activityId, workoutName, topKg, plannedKg, volumeKg, sets, reps, repsPerSet, targetReached, e1rmKg)

fun StrengthOverview.toResponse() = StrengthResponse(
    advice.map { it.toResponse() }, exercises.map { it.toResponse() }, decided.map { DecidedAdviceResponse(it.decision.name, it.advice.toResponse()) },
)

fun ExerciseDetail.toResponse() =
    StrengthExerciseResponse(exerciseKey, category, exerciseName, from, to, settings.toResponse(), sessions.map { it.toResponse() }, advice.map { it.toResponse() }, pinned)

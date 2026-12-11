package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.RecentSet
import dev.garmincoach.mobile.api.StrengthExercise
import dev.garmincoach.mobile.api.StrengthExerciseDetail
import dev.garmincoach.mobile.api.StrengthOverview
import java.io.File

/**
 * The strength scenario of batch5.md (B19) as the app reads it: the ADR 0015 overview and exercise fixtures with two pinned lifts (bench
 * press with five `recent` sets, one 6-rep heavy set; a bodyweight plank with no estimate) before the rest, and `e1rmKg` per session.
 * Derived in code from the verbatim ADR fixtures; the backend's regenerated copies replace them at integration.
 */
object PinFixtures {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    const val BENCH = "BENCH_PRESS.DUMBBELL_BENCH_PRESS"
    const val PLANK = "PLANK"

    private fun read(name: String) = File(fixtures, "$name.json").readText()

    private fun recent(vararg kg: Double?) = kg.mapIndexed { i, k ->
        RecentSet("2026-11-${10 + i * 3}", 24_700_000_000 + i, k, if (k == null) 45 else if (i == kg.size - 1) 6 else 10, k?.let { it * (1 + (if (i == kg.size - 1) 6 else 10) / 30.0) })
    }

    fun overview(pinned: Boolean = true, pinCount: Int = 2): String {
        val o = ApiJson.decodeFromString<StrengthOverview>(read("adr-strength-overview"))
        // The regenerated ADR fixture already has the bench press pinned; "no pins" is that overview with the pins taken off.
        if (!pinned) return ApiJson.encodeToString(StrengthOverview.serializer(), o.copy(exercises = o.exercises.map { it.copy(pinned = false, recent = emptyList()) }))
        val bench = o.exercises.first { it.exerciseKey == BENCH }.copy(pinned = true, e1rmKg = 21.5, recent = recent(16.0, 16.0, 18.0, 18.0, 18.0).map { it.copy(e1rmKg = it.kg?.times(1.33)) })
        val plank = o.exercises.firstOrNull { it.exerciseKey == PLANK }?.copy(pinned = true, e1rmKg = null, recent = recent(null, null, null))
            ?: StrengthExercise(PLANK, "CORE", "PLANK", sessions = 6, lastDate = "2026-11-18", pinned = true, recent = recent(null, null, null))
        val head = listOf(bench, plank).take(pinCount)
        return ApiJson.encodeToString(StrengthOverview.serializer(), o.copy(exercises = head + o.exercises.filter { it.exerciseKey != BENCH && it.exerciseKey != PLANK }))
    }

    /** Seven sessions of which only the OLDEST has an estimate: the page draws the last five, so none of them shows one (R4). */
    fun exerciseOldestEstimateOnly(): String {
        val d = ApiJson.decodeFromString<StrengthExerciseDetail>(read("adr-strength-exercise"))
        val seven = List(7) { d.sessions[it % d.sessions.size] }.mapIndexed { i, s -> s.copy(e1rmKg = if (i == 0) 100.0 else null) }
        return ApiJson.encodeToString(StrengthExerciseDetail.serializer(), d.copy(pinned = false, sessions = seven))
    }

    fun exercise(pinned: Boolean): String {
        val d = ApiJson.decodeFromString<StrengthExerciseDetail>(read("adr-strength-exercise"))
        val withEstimates = d.sessions.map { it.copy(e1rmKg = it.topKg?.let { kg -> Math.round(kg * (1 + (it.repsPerSet.maxOrNull() ?: 8) / 30.0) * 2) / 2.0 }) }
        return ApiJson.encodeToString(StrengthExerciseDetail.serializer(), d.copy(pinned = pinned, sessions = withEstimates))
    }
}

package dev.opencoach.core.manual

import dev.opencoach.core.food.BodyProfile
import dev.opencoach.core.food.port.BodyProfiles
import dev.opencoach.core.model.UserId
import dev.opencoach.core.weight.ManualWeighIn
import dev.opencoach.core.weight.port.ManualWeights
import dev.opencoach.core.workout.ManualWorkout
import dev.opencoach.core.workout.ManualWorkoutDraft
import dev.opencoach.core.workout.port.ManualWorkouts
import java.time.Instant
import java.time.LocalDate

/** In-memory [ManualWeights]: one weigh-in per user and date, like the V47 primary key. */
class FakeManualWeights : ManualWeights {
    val rows = mutableMapOf<Pair<UserId, LocalDate>, ManualWeighIn>()

    override fun upsert(userId: UserId, weigh: ManualWeighIn) {
        rows[userId to weigh.date] = weigh
    }

    override fun delete(userId: UserId, date: LocalDate) {
        rows.remove(userId to date)
    }

    override fun readings(userId: UserId, from: LocalDate, to: LocalDate): List<ManualWeighIn> =
        rows.filterKeys { it.first == userId }.values.filter { it.date in from..to }.sortedBy { it.date }

    override fun latest(userId: UserId, upTo: LocalDate): ManualWeighIn? =
        rows.filterKeys { it.first == userId }.values.filter { !it.date.isAfter(upTo) }.maxByOrNull { it.date }
}

/** In-memory [ManualWorkouts]: ids count up from 1 across users (the identity of V47), every read and write is per user. */
class FakeManualWorkouts : ManualWorkouts {
    val rows = mutableMapOf<Pair<UserId, Long>, ManualWorkout>()
    private var nextId = 1L

    override fun insert(userId: UserId, draft: ManualWorkoutDraft, at: Instant): ManualWorkout {
        val row = of(nextId++, draft, at, at)
        rows[userId to row.id] = row
        return row
    }

    override fun update(userId: UserId, id: Long, draft: ManualWorkoutDraft, at: Instant): ManualWorkout? {
        val old = rows[userId to id] ?: return null
        val row = of(id, draft.copy(planItem = old.planItem), old.createdAt, at)
        rows[userId to id] = row
        return row
    }

    override fun unlink(userId: UserId, id: Long) {
        rows[userId to id]?.let { rows[userId to id] = it.copy(planItem = null) }
    }

    override fun delete(userId: UserId, id: Long): ManualWorkout? = rows.remove(userId to id)

    override fun find(userId: UserId, id: Long): ManualWorkout? = rows[userId to id]

    override fun list(userId: UserId, from: LocalDate, to: LocalDate, limit: Int): List<ManualWorkout> =
        rows.filterKeys { it.first == userId }.values.filter { it.date in from..to }
            .sortedWith(compareByDescending<ManualWorkout> { it.date }.thenByDescending { it.id }).take(limit)

    private fun of(id: Long, d: ManualWorkoutDraft, createdAt: Instant, updatedAt: Instant) =
        ManualWorkout(id, d.date, d.kind, d.title, d.minutes, d.intensity, d.distanceKm, d.planItem, createdAt, updatedAt)
}

/** In-memory [BodyProfiles]: one row per user. */
class FakeBodyProfiles : BodyProfiles {
    val rows = mutableMapOf<UserId, BodyProfile>()

    override fun find(userId: UserId): BodyProfile? = rows[userId]

    override fun save(userId: UserId, profile: BodyProfile) {
        rows[userId] = profile
    }

    override fun delete(userId: UserId) {
        rows.remove(userId)
    }
}

package dev.opencoach.core.strength

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.model.UserId
import dev.opencoach.core.strength.port.StrengthAdviceStateRepository
import dev.opencoach.core.strength.port.StrengthPinRepository
import dev.opencoach.core.strength.port.StrengthQueries
import dev.opencoach.core.strength.port.StrengthSettingsRepository
import java.time.Instant

/** In-memory [StrengthQueries], keyed by user. [stored] is the sessions of [TEST_USER]. */
class FakeStrengthQueries : StrengthQueries {
    private val byUser = mutableMapOf<UserId, MutableList<StrengthActivity>>()

    fun storedOf(userId: UserId): MutableList<StrengthActivity> = byUser.getOrPut(userId) { mutableListOf() }

    val stored: MutableList<StrengthActivity> get() = storedOf(TEST_USER)

    override fun activities(userId: UserId): List<StrengthActivity> = storedOf(userId).toList()
}

/** In-memory [StrengthSettingsRepository], keyed by user. [saved] is the settings of [TEST_USER]. */
class FakeStrengthSettings : StrengthSettingsRepository {
    private val byUser = mutableMapOf<UserId, LinkedHashMap<String, ExerciseSettingValues>>()

    fun savedOf(userId: UserId): LinkedHashMap<String, ExerciseSettingValues> = byUser.getOrPut(userId) { linkedMapOf() }

    val saved: LinkedHashMap<String, ExerciseSettingValues> get() = savedOf(TEST_USER)

    override fun all(userId: UserId): Map<String, ExerciseSettingValues> = savedOf(userId).toMap()
    override fun save(userId: UserId, exerciseKey: String, values: ExerciseSettingValues, at: Instant) {
        savedOf(userId)[exerciseKey] = values
    }
    override fun delete(userId: UserId, exerciseKey: String) {
        savedOf(userId).remove(exerciseKey)
    }
}

/** In-memory [StrengthPinRepository], keyed by user, in pin order. [pinned] is the pins of [TEST_USER]. */
class FakeStrengthPins : StrengthPinRepository {
    private val byUser = mutableMapOf<UserId, MutableList<Pin>>()

    fun pinnedOf(userId: UserId): MutableList<Pin> = byUser.getOrPut(userId) { mutableListOf() }

    val pinned: MutableList<Pin> get() = pinnedOf(TEST_USER)

    override fun pins(userId: UserId): List<Pin> = pinnedOf(userId).toList()
    override fun pin(userId: UserId, exerciseKey: String, at: Instant) {
        if (pinnedOf(userId).none { it.exerciseKey == exerciseKey }) pinnedOf(userId) += Pin(exerciseKey, at)
    }
    override fun unpin(userId: UserId, exerciseKey: String) {
        pinnedOf(userId).removeAll { it.exerciseKey == exerciseKey }
    }
    override fun count(userId: UserId): Int = pinnedOf(userId).size
}

/** In-memory [StrengthAdviceStateRepository], keyed by user. [decided] is the decisions of [TEST_USER]. */
class FakeAdviceStates : StrengthAdviceStateRepository {
    private val byUser = mutableMapOf<UserId, LinkedHashMap<String, AdviceDecision>>()

    fun decidedOf(userId: UserId): LinkedHashMap<String, AdviceDecision> = byUser.getOrPut(userId) { linkedMapOf() }

    val decided: LinkedHashMap<String, AdviceDecision> get() = decidedOf(TEST_USER)

    override fun all(userId: UserId): Map<String, AdviceDecision> = decidedOf(userId).toMap()
    override fun save(userId: UserId, adviceId: String, decision: AdviceDecision, at: Instant) {
        decidedOf(userId)[adviceId] = decision
    }
    override fun delete(userId: UserId, adviceId: String) {
        decidedOf(userId).remove(adviceId)
    }
}

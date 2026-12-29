package dev.opencoach.core.onboarding

import dev.opencoach.core.energy.AccentTheme
import dev.opencoach.core.energy.ColourMode
import dev.opencoach.core.energy.EnergyDefaults
import dev.opencoach.core.energy.StartScreen
import dev.opencoach.core.energy.StoredDisplay
import dev.opencoach.core.energy.StoredEnergySettings
import dev.opencoach.core.energy.port.DisplayRepository
import dev.opencoach.core.energy.port.EnergyDataWipe
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.port.FunctionEvidence
import dev.opencoach.core.onboarding.port.FunctionsRepository
import dev.opencoach.core.onboarding.port.OnboardingRepository
import java.time.Instant
import java.time.LocalDate

/** A [GarminModes] with the mode set per user; users not set get [default]. */
class FakeGarminModes(var default: GarminMode = GarminMode.PENDING) : GarminModes {
    val modes = mutableMapOf<UserId, GarminMode>()
    override fun mode(userId: UserId): GarminMode = modes[userId] ?: default
}

class FakeFunctionsRepository : FunctionsRepository {
    val rows = mutableMapOf<UserId, StoredFunctions>()

    override fun find(userId: UserId): StoredFunctions? = rows[userId]

    override fun insertIfAbsent(userId: UserId, row: StoredFunctions): Boolean {
        if (userId in rows) return false
        rows[userId] = row
        return true
    }

    override fun set(userId: UserId, function: FunctionName, on: Boolean, at: Instant): Boolean {
        val row = rows[userId] ?: return false
        val a = row.active
        rows[userId] = row.copy(
            active = when (function) {
                FunctionName.WEEK -> a.copy(week = on)
                FunctionName.FOOD -> a.copy(food = on)
                FunctionName.WEIGHT -> a.copy(weight = on)
                FunctionName.ENERGY -> a.copy(energy = on)
            },
            weekChosen = row.weekChosen || function == FunctionName.WEEK,
            foodChosen = row.foodChosen || function == FunctionName.FOOD,
            weightChosen = row.weightChosen || function == FunctionName.WEIGHT,
            energyChosen = row.energyChosen || function == FunctionName.ENERGY,
            updatedAt = at,
        )
        return true
    }

    override fun setPlanning(userId: UserId, on: Boolean, at: Instant): Boolean {
        val row = rows[userId] ?: return false
        rows[userId] = row.copy(planningOn = on, planningChosenAt = at, planningPausedAt = if (on) null else row.planningPausedAt, updatedAt = at)
        return true
    }

    /** What happens between the job's read and its pause (an answer on another device). */
    var beforePause: () -> Unit = {}

    override fun pausePlanning(userId: UserId, answeredAt: Instant, at: Instant): Boolean {
        beforePause()
        val row = rows[userId] ?: return false
        if (!row.planningOn || row.planningChosenAt != answeredAt || row.planningPausedAt != null) return false
        rows[userId] = row.copy(planningPausedAt = at, updatedAt = at)
        return true
    }

    override fun reportAsked(userId: UserId, friday: LocalDate): Boolean {
        val row = rows[userId] ?: return false
        if (row.planningAskedOn != null || row.planningChosenAt != null) return false
        rows[userId] = row.copy(planningAskedOn = friday)
        return true
    }
}

class FakeEnergySettingsRepository : EnergySettingsRepository {
    val rows = mutableMapOf<UserId, StoredEnergySettings>()

    override fun find(userId: UserId): StoredEnergySettings? = rows[userId]

    override fun lockWrites(userId: UserId) = Unit

    override fun acceptConsent(userId: UserId, version: String, at: Instant) {
        val row = rows[userId]
        val consentAt = if (row != null && row.consentVersion == version) row.consentAt else at
        rows[userId] = StoredEnergySettings(version, consentAt, row?.heartRateMedication, row?.threshold ?: EnergyDefaults.THRESHOLD, at, row?.questions ?: true, row?.exercises ?: true)
    }

    override fun saveSettings(userId: UserId, heartRateMedication: Boolean?, threshold: Int, questions: Boolean, at: Instant): Boolean {
        val row = rows[userId] ?: return false
        rows[userId] = StoredEnergySettings(row.consentVersion, row.consentAt, heartRateMedication, threshold, at, questions, row.exercises)
        return true
    }

    override fun setExercises(userId: UserId, on: Boolean, at: Instant): Boolean {
        val row = rows[userId] ?: return false
        rows[userId] = StoredEnergySettings(row.consentVersion, row.consentAt, row.heartRateMedication, row.threshold, at, row.questions, on)
        return true
    }
}

class FakeDisplayRepository : DisplayRepository {
    val rows = mutableMapOf<UserId, StoredDisplay>()

    override fun find(userId: UserId): StoredDisplay? = rows[userId]

    override fun save(userId: UserId, largeText: Boolean, startScreen: StartScreen, colourMode: ColourMode, accent: AccentTheme, at: Instant) {
        rows[userId] = StoredDisplay(largeText, startScreen, colourMode, accent, at)
    }

    override fun resetEnergyStartScreen(userId: UserId, at: Instant) {
        val row = rows[userId] ?: return
        if (row.startScreen == StartScreen.ENERGY) rows[userId] = row.copy(startScreen = StartScreen.TODAY, updatedAt = at)
    }
}

/** Stands in for the adapter: removes the user's Energie settings and counts the calls. */
class FakeEnergyDataWipe(private val settings: FakeEnergySettingsRepository) : EnergyDataWipe {
    val wiped = mutableListOf<UserId>()

    override fun deleteAll(userId: UserId) {
        wiped += userId
        settings.rows.remove(userId)
    }
}

class FakeOnboardingRepository : OnboardingRepository {
    val rows = mutableMapOf<UserId, StoredOnboarding>()

    override fun find(userId: UserId): StoredOnboarding? = rows[userId]

    override fun saveStep(userId: UserId, step: OnboardingStep, at: Instant) {
        val row = rows[userId]
        if (row?.completed == true) return
        rows[userId] = (row ?: StoredOnboarding(step, null, null, null, at)).copy(step = step, updatedAt = at)
    }

    override fun saveGarminAnswer(userId: UserId, answer: GarminAnswer, at: Instant) {
        val row = rows[userId] ?: StoredOnboarding(OnboardingStep.WELCOME, null, null, null, at)
        rows[userId] = row.copy(garminAnswer = answer, updatedAt = at)
    }

    override fun finish(userId: UserId, via: CompletedVia, at: Instant) {
        val row = rows[userId] ?: StoredOnboarding(OnboardingStep.COACH, null, null, null, at)
        if (row.completed) return
        rows[userId] = row.copy(step = OnboardingStep.COACH, completedAt = at, completedVia = via, updatedAt = at)
    }
}

/** Evidence set per user; users not set have none and nothing known. */
class FakeFunctionEvidence : FunctionEvidence {
    val food = mutableMapOf<UserId, Evidence>()
    val weight = mutableMapOf<UserId, Evidence>()
    override fun foodDays28(userId: UserId, today: LocalDate): Evidence = food[userId] ?: Evidence(0, false)
    override fun weighIns90(userId: UserId, today: LocalDate): Evidence = weight[userId] ?: Evidence(0, false)
}

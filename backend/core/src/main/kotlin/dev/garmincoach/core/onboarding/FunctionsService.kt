package dev.garmincoach.core.onboarding

import dev.garmincoach.core.energy.ConsentState
import dev.garmincoach.core.energy.EnergyConsent
import dev.garmincoach.core.energy.EnergyConsentRequiredException
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.CoachProfileRepository
import dev.garmincoach.core.port.EnergySettingsRepository
import dev.garmincoach.core.port.FunctionsRepository
import dev.garmincoach.core.port.GarminModes
import dev.garmincoach.core.port.OnboardingRepository
import dev.garmincoach.core.port.TransactionRunner
import java.time.Clock

/** Why a switch shows as it does (ADR 0033 section 3.6); [n] is the count of the codes that carry one. */
enum class WhyCode { NO_KEY, FOOD_DAYS, WEIGH_INS, FOUND, FOOD_NONE, WEIGHT_NONE, WAITING }

data class Why(val code: WhyCode, val n: Int?)

/** One switch of `GET /api/functions`: [why] is null for Weekplan and where no reason applies. */
data class FunctionState(val on: Boolean, val why: Why?)

/**
 * The state `GET /api/functions` shows (ADR 0033 sections 3.4, 3.6, 9; ADR 0034 section 9). [onCount] counts the coach too but not Energie
 * (the app before E11 never reads "5 van 4"); [onCountAll] counts Energie as well. [energy] has no `why` ([FunctionState.why] is null);
 * [energyConsent] is the state of the stored consent.
 */
data class FunctionsView(
    val garmin: GarminMode,
    val garminAnswer: GarminAnswer?,
    val fixed: Boolean,
    val week: FunctionState,
    val food: FunctionState,
    val weight: FunctionState,
    val coachOn: Boolean,
    val onCount: Int,
    val coachSends: List<ConsentPart>,
    val coachOff: List<FunctionName>,
    val energy: FunctionState,
    val energyConsent: ConsentState,
    val onCountAll: Int,
)

/** 409 GARMIN_CONNECTED: a key is stored, so the "Heb je een Garmin?" answer (and manual entry, later) is closed. */
class GarminConnectedException : RuntimeException("A Garmin is connected")

/**
 * The ONLY writer of `user_functions` (ADR 0033 section 3.1, invariant I3): [fix] inserts the defaults once, [set] changes one switch.
 * Nothing else changes a switch: evidence that arrives later changes only the `why` of [view]. Acts as the user it is given (RLS).
 */
class FunctionsService(
    private val functions: FunctionsRepository,
    private val onboarding: OnboardingRepository,
    private val modes: GarminModes,
    private val coachProfiles: CoachProfileRepository,
    private val energySettings: EnergySettingsRepository,
    private val defaults: FunctionDefaults,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    private val reader = ActiveFunctionsReader(functions, defaults)

    /** What the server applies (ruling E17): delegates to the one [ActiveFunctionsReader]. */
    fun active(userId: UserId): ActiveFunctions = reader.read(userId)

    /** Fixes the defaults of this moment (section 3.2); does nothing when the user already has a row. True when this call inserted it. */
    fun fix(userId: UserId): Boolean {
        if (functions.find(userId) != null) return false
        val live = defaults.compute(userId)
        val now = clock.instant()
        return functions.insertIfAbsent(
            userId,
            StoredFunctions(live.active, weekChosen = false, foodChosen = false, weightChosen = false, live.from, fixedAt = now, updatedAt = now),
        )
    }

    /** ADR 0033 section 2.1: the placeholder owner and the environment admin start with everything on (EXISTING), never the live defaults. */
    fun fixExisting(userId: UserId): Boolean {
        val now = clock.instant()
        return functions.insertIfAbsent(
            userId,
            StoredFunctions(ActiveFunctions.ALL_ON, weekChosen = false, foodChosen = false, weightChosen = false, DefaultsFrom.EXISTING, fixedAt = now, updatedAt = now),
        )
    }

    /**
     * Ruling E16: fixes the defaults first, then sets [function], in one transaction. Marks the switch chosen. Switching Energie ON needs the
     * current consent ([EnergyConsentRequiredException], ADR 0034 section 1.1) and then writes nothing at all; switching it off never does.
     */
    fun set(userId: UserId, function: FunctionName, on: Boolean) {
        transactions.run {
            if (function == FunctionName.ENERGY && on && EnergyConsent.state(energySettings.find(userId)?.consentVersion) != ConsentState.CURRENT) {
                throw EnergyConsentRequiredException()
            }
            fix(userId)
            check(functions.set(userId, function, on, clock.instant())) { "no user_functions row after fix" }
        }
    }

    /** Stores the answer to "Heb je een Garmin?". [GarminConnectedException] while a key is stored. */
    fun setGarminAnswer(userId: UserId, answer: GarminAnswer) {
        requireNoKey(userId)
        onboarding.saveGarminAnswer(userId, answer, clock.instant())
    }

    /** The 409 of the answer, callable before the value is validated (check order of ADR 0033 section 9). */
    fun requireNoKey(userId: UserId) {
        if (modes.mode(userId) == GarminMode.CONNECTED) throw GarminConnectedException()
    }

    /** Never writes: the defaults of an unfixed user are computed live (section 3.2). */
    fun view(userId: UserId): FunctionsView {
        val stored = functions.find(userId)
        val live = defaults.compute(userId)
        val active = stored?.active ?: live.active
        val from = stored?.defaultsFrom ?: live.from
        val coachOn = coachProfiles.find(userId)?.enabled ?: false
        val week = FunctionState(active.week, null)
        val food = FunctionState(
            active.food,
            why(active.food, stored?.foodChosen ?: false, live.mode, from, live.food, FOOD_KIND),
        )
        val weight = FunctionState(
            active.weight,
            why(active.weight, stored?.weightChosen ?: false, live.mode, from, live.weight, WEIGHT_KIND),
        )
        return FunctionsView(
            garmin = live.mode,
            garminAnswer = onboarding.find(userId)?.garminAnswer,
            fixed = stored != null,
            week = week,
            food = food,
            weight = weight,
            coachOn = coachOn,
            onCount = listOf(week.on, food.on, weight.on, coachOn).count { it },
            coachSends = CoachConsent.sends(active, live.mode),
            coachOff = CoachConsent.off(active),
            energy = FunctionState(active.energy, null),
            energyConsent = EnergyConsent.state(energySettings.find(userId)?.consentVersion),
            onCountAll = listOf(week.on, food.on, weight.on, coachOn, active.energy).count { it },
        )
    }

    /** ADR 0033 section 3.6: first match. */
    private fun why(on: Boolean, chosen: Boolean, mode: GarminMode, from: DefaultsFrom, evidence: Evidence, kind: Kind): Why? {
        val found = evidence.days >= kind.threshold
        return when {
            chosen -> null
            mode == GarminMode.NONE -> null
            mode == GarminMode.PENDING -> Why(WhyCode.NO_KEY, null)
            on && from == DefaultsFrom.EVIDENCE && found -> Why(kind.onCode, evidence.days)
            on -> null
            found -> Why(WhyCode.FOUND, evidence.days)
            evidence.known -> Why(kind.noneCode, null)
            else -> Why(WhyCode.WAITING, null)
        }
    }

    private class Kind(val threshold: Int, val onCode: WhyCode, val noneCode: WhyCode)

    private companion object {
        val FOOD_KIND = Kind(FunctionDefaults.FOOD_MIN_DAYS, WhyCode.FOOD_DAYS, WhyCode.FOOD_NONE)
        val WEIGHT_KIND = Kind(FunctionDefaults.WEIGH_INS_MIN, WhyCode.WEIGH_INS, WhyCode.WEIGHT_NONE)
    }
}

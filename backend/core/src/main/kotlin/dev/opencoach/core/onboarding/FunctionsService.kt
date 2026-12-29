package dev.opencoach.core.onboarding

import dev.opencoach.core.energy.ConsentState
import dev.opencoach.core.energy.EnergyConsent
import dev.opencoach.core.energy.EnergyConsentRequiredException
import dev.opencoach.core.energy.port.EnergySettingsQueries
import dev.opencoach.core.garmin.GarminConnectedException
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.port.FunctionsRepository
import dev.opencoach.core.onboarding.port.OnboardingRepository
import dev.opencoach.core.shared.TransactionRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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
    val planning: PlanningState,
)

/**
 * The `planning` key of `GET /api/functions` (ADR 0051 section 6.1). [on] is the stored answer, also while Weekplan is off; [chosen] = answered at
 * least once; [ask] = the question comes once on Vandaag (H7); [nextOn] = the date of the next Sunday 18:00 local; [paused] = the answer is yes, but the job
 * stopped sending after three ignored proposals (H20). It is no function: no part of the counts (H3).
 */
data class PlanningState(val on: Boolean, val chosen: Boolean, val ask: Boolean, val nextOn: LocalDate, val paused: Boolean = false)

/**
 * The ONLY writer of `user_functions` (ADR 0033 section 3.1, invariant I3): [fix] inserts the defaults once, [set] changes one switch.
 * Nothing else changes a switch: evidence that arrives later changes only the `why` of [view]. Acts as the user it is given (RLS).
 */
class FunctionsService(
    private val functions: FunctionsRepository,
    private val onboarding: OnboardingRepository,
    private val modes: GarminModes,
    private val coach: CoachSwitch,
    private val energySettings: EnergySettingsQueries,
    private val defaults: FunctionDefaults,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    /** Calendar days of the question (H7) and `nextOn` are local to this zone (`garmincoach.sync.zone`). */
    private val zone: ZoneId,
    /** ADR 0051 H7.6: in demo mode its PUTs are refused, so the question is never asked. */
    private val demo: Boolean,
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

    /**
     * ADR 0051 H4, the one writer of the answer to "Hulp bij plannen": fixes the defaults first (like [set]), then in the same transaction stores
     * the answer and `planning_chosen_at = now`, also when the value stays the same. **On while Weekplan is off** also turns Weekplan on and marks it
     * chosen; off changes nothing else. On also ends a pause ("Weer sturen", H20).
     */
    fun setPlanning(userId: UserId, on: Boolean) {
        transactions.run {
            fix(userId)
            val now = clock.instant()
            val weekOn = functions.find(userId)?.active?.week ?: error("no user_functions row after fix")
            if (on && !weekOn) check(functions.set(userId, FunctionName.WEEK, true, now)) { "no user_functions row after fix" }
            check(functions.setPlanning(userId, on, now)) { "no user_functions row after fix" }
        }
    }

    /**
     * ADR 0051 H20: the Sunday job stops sending. [answeredAt] is the answer it judged by: when the person has answered again meanwhile, that answer wins
     * and nothing changes. True when the pause was set.
     */
    fun pausePlanning(userId: UserId, answeredAt: Instant, at: Instant): Boolean = functions.pausePlanning(userId, answeredAt, at)

    /**
     * ADR 0051 H8: the question was on a screen in the weekend of [friday]. Stores it where [PlanningAsk.reportable] says so; any other call
     * changes nothing (and still succeeds: the caller answers 200).
     */
    fun reportAsked(userId: UserId, friday: LocalDate) {
        transactions.run {
            // Nothing to store: no row is made then (fix would freeze the live defaults, ADR 0033 I3).
            if (onboarding.find(userId)?.completed != true) return@run
            if (!PlanningAsk.reportable(functions.find(userId), friday, clock.instant(), zone)) return@run
            fix(userId)
            functions.reportAsked(userId, friday)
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
        val coachOn = coach.coachOn(userId)
        val week = FunctionState(active.week, null)
        val onboardingRow = onboarding.find(userId)
        val now = clock.instant()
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
            garminAnswer = onboardingRow?.garminAnswer,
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
            planning = PlanningState(
                on = stored?.planningOn ?: false,
                chosen = stored?.planningChosenAt != null,
                ask = PlanningAsk.of(stored, active.week, onboardingRow, now, zone, demo),
                nextOn = PlanningHelp.nextOn(now, zone),
                paused = stored?.planningOn == true && stored.planningPausedAt != null,
            ),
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

package dev.opencoach.mobile.api

import kotlinx.serialization.Serializable

// Mirrors of ADR 0033 section 9 (the no-Garmin v1: modes, manual weight, body data, manual workouts). Same rules as Dto.kt: unknown
// fields ignored, an unknown code decodes to UNKNOWN (the screens then read it as the safe value named on each enum), nullable = the API
// may send null, a default = the field may be absent (an older server). The backend sends codes only; the words are in NoGarminDict.

/**
 * ADR 0033 section 1: the Garmin mode of the person. UNKNOWN (a code this app does not know) and a missing answer read as [CONNECTED]:
 * nothing is hidden or added for them (section 9 compatibility: a non-200 reads the same).
 */
@Serializable(with = GarminMode.S::class)
enum class GarminMode { CONNECTED, PENDING, NONE, UNKNOWN; object S : LenientEnumSerializer<GarminMode>("GarminMode", entries, UNKNOWN) }

/** ADR 0033 section 5.2: what the call was built from. An older server sends none: GARMIN. UNKNOWN reads as GARMIN. */
@Serializable(with = CallBasis.S::class)
enum class CallBasis { GARMIN, CHECKIN, UNKNOWN; object S : LenientEnumSerializer<CallBasis>("CallBasis", entries, UNKNOWN) }

/** ADR 0033 section 5.3: whose reading won the day. UNKNOWN reads as GARMIN (never "zelf ingevoerd"). */
@Serializable(with = WeightSource.S::class)
enum class WeightSource { GARMIN, MANUAL, UNKNOWN; object S : LenientEnumSerializer<WeightSource>("WeightSource", entries, UNKNOWN) }

/** ADR 0033 section 5.4: what the target still needs; null = nothing. UNKNOWN reads as nothing (a missing word is never shown). */
@Serializable(with = TargetNeeds.S::class)
enum class TargetNeeds { BODY, WEIGHT, UNKNOWN; object S : LenientEnumSerializer<TargetNeeds>("TargetNeeds", entries, UNKNOWN) }

@Serializable(with = BodySex.S::class)
enum class BodySex { MALE, FEMALE, UNSAID, UNKNOWN; object S : LenientEnumSerializer<BodySex>("BodySex", entries, UNKNOWN) }

@Serializable(with = BodyActivity.S::class)
enum class BodyActivity { SITTING, STANDING, HEAVY, UNKNOWN; object S : LenientEnumSerializer<BodyActivity>("BodyActivity", entries, UNKNOWN) }

/** One function switch of `GET /api/functions` (ADR 0033 section 9); `why` is the Functies page's (O4). */
@Serializable
data class FunctionWhy(val code: String = "", val n: Int? = null)

@Serializable
data class FunctionSwitch(val on: Boolean = true, val why: FunctionWhy? = null)

@Serializable
data class CoachSwitch(val on: Boolean = false)

/**
 * ADR 0051 section 6.1: the answer to "help with planning", NOT a fifth switch (H3: never in a count). [on] is the stored answer, also while
 * Weekplan is off (clients then hide it); [chosen] = answered at least once; [ask] = the server wants the question on Vandaag now (H7);
 * [nextOn] = the date of the next Sunday 18:00 local strictly after now; [paused] comes with step 2 (a step 1 server does not send it).
 */
@Serializable
data class PlanningView(
    val on: Boolean = false,
    val chosen: Boolean = false,
    val ask: Boolean = false,
    val nextOn: String? = null,
    val paused: Boolean = false,
)

/** `GET /api/functions`: the mode drives O3; the switches and the coach lists are read by O4. */
@Serializable
data class FunctionsView(
    val garmin: GarminMode = GarminMode.CONNECTED,
    /** `YES | NO | null`. */
    val garminAnswer: String? = null,
    val fixed: Boolean = true,
    val week: FunctionSwitch = FunctionSwitch(),
    val food: FunctionSwitch = FunctionSwitch(),
    val weight: FunctionSwitch = FunctionSwitch(),
    val coach: CoachSwitch = CoachSwitch(),
    /** ADR 0034 section 9: the fourth switch; absent (an older server) = off, no consent. */
    val energy: EnergyFunction = EnergyFunction(),
    val onCount: Int = 0,
    /** ADR 0034 section 9: the count with Energie ("{n} van 5"); null (an older server) = the app keeps "{onCount} van 4". */
    val onCountAll: Int? = null,
    val coachSends: List<String> = emptyList(),
    val coachOff: List<String> = emptyList(),
    /** ADR 0051 section 6.1: null = an older server (no question, no row, nothing sent: H11, section 6.1 last line). */
    val planning: PlanningView? = null,
)

/**
 * The wire shape of the functions answer (ADR 0033 E58 contract check): the mode, the three switches and the coach switch must be there, or
 * the answer is an invalid response (a failed write, an all-on read), never a view the server did not send. The rest may be absent.
 */
@Serializable
internal data class FunctionsWire(
    val garmin: GarminMode,
    val garminAnswer: String? = null,
    val fixed: Boolean = true,
    val week: FunctionSwitch,
    val food: FunctionSwitch,
    val weight: FunctionSwitch,
    val coach: CoachSwitch,
    val energy: EnergyFunction = EnergyFunction(),
    val onCount: Int = 0,
    val onCountAll: Int? = null,
    val coachSends: List<String> = emptyList(),
    val coachOff: List<String> = emptyList(),
    val planning: PlanningView? = null,
) {
    fun view() = FunctionsView(garmin, garminAnswer, fixed, week, food, weight, coach, energy, onCount, onCountAll, coachSends, coachOff, planning)
}

/** `PUT /api/functions/planning/asked` (ADR 0051 H8): the Friday of the weekend in which the question was on a screen. */
@Serializable
data class PlanningAskedInput(val friday: String)

/** `PUT /api/functions/{week|food|weight}`. */
@Serializable
data class FunctionOnInput(val on: Boolean)

/** `PUT /api/functions/garmin` (`YES | NO`; the app only sends NO). */
@Serializable
data class GarminAnswerInput(val answer: String)

/** `GET /api/sync/status` `backfill` (ADR 0033 section 4; null when the mode is not CONNECTED). Read by O5; clients render `daysPlanned`, never 180. */
@Serializable
data class Backfill(
    val daysPlanned: Int = 0,
    val daysIn: Int = 0,
    val daysWithData: Int = 0,
    val normalNeeds: Int = 0,
    val complete: Boolean = false,
    val active: Boolean = false,
)

/** `PUT /api/weight/manual/{date}`. */
@Serializable
data class ManualWeightInput(val kg: Double)

/** The body data of `GET/PUT /api/food/body` (ADR 0033 section 5.4); never sent to the coach, never logged. */
@Serializable
data class BodyData(
    val heightCm: Int,
    val birthYear: Int,
    val sex: BodySex = BodySex.UNSAID,
    val activity: BodyActivity = BodyActivity.SITTING,
)

/** `GET /api/food/body` and the answer of the PUT: `{"body": null}` without a row. */
@Serializable
data class BodyResponse(val body: BodyData? = null)

/** One entered workout (ADR 0033 section 5.5). `planItem` is the Week item it ticked off; `createdAt` is a UTC instant. */
@Serializable
data class ManualWorkout(
    val id: Long,
    val date: String,
    val kind: PlannedKind = PlannedKind.OTHER,
    val title: String? = null,
    val minutes: Int = 0,
    val intensity: PlanIntensity = PlanIntensity.NORMAL,
    val distanceKm: Double? = null,
    val planItem: Long? = null,
    val createdAt: String? = null,
)

/** `GET /api/workouts/manual`: the last 365 days, newest first, at most 200. */
@Serializable
data class ManualWorkoutList(val workouts: List<ManualWorkout> = emptyList())

/** The body of the POST and the PUT (`planItem` is only read by the POST). Nulls are sent, as the web does. */
@Serializable
data class ManualWorkoutInput(
    val date: String,
    val kind: PlannedKind,
    val title: String? = null,
    val minutes: Int,
    val intensity: PlanIntensity,
    val distanceKm: Double? = null,
    val planItem: Long? = null,
)

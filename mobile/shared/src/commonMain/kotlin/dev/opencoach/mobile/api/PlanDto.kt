package dev.opencoach.mobile.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

// Mirrors of the REST contract of ADR 0021 section 9 and its Rulings R3-R9 (week planner and coach). Nullability is as
// in the ADR's examples; an unknown code decodes to UNKNOWN and the UI renders nothing for it. The backend sends codes
// only: every word is in i18n/PlanDict.kt (ADR 0021 section 10).

// ---- Closed code sets ----

/** A planned workout's intensity (maps 1:1 onto the call level, ADR 0021 section 3.1); not the older [Intensity] of the journal. */
@Serializable(with = PlanIntensity.S::class)
enum class PlanIntensity { REST, EASY, NORMAL, HARD, UNKNOWN; object S : LenientEnumSerializer<PlanIntensity>("PlanIntensity", entries, UNKNOWN) }

@Serializable(with = PlannedKind.S::class)
enum class PlannedKind {
    STRENGTH, RUN, BASKETBALL, YOGA, CYCLING, WALK, MOBILITY, SWIM, OTHER, UNKNOWN;
    object S : LenientEnumSerializer<PlannedKind>("PlannedKind", entries, UNKNOWN)
}

@Serializable(with = ItemStatus.S::class)
enum class ItemStatus { PLANNED, DONE, SKIPPED, MOVED, UNKNOWN; object S : LenientEnumSerializer<ItemStatus>("ItemStatus", entries, UNKNOWN) }

@Serializable(with = WeekView.S::class)
enum class WeekView { NONE, DRAFT, ACCEPTED, UNKNOWN; object S : LenientEnumSerializer<WeekView>("WeekView", entries, UNKNOWN) }

@Serializable(with = PlanStatus.S::class)
enum class PlanStatus {
    GENERATING, DRAFT, FAILED, ACCEPTED, ARCHIVED, DISCARDED, UNKNOWN;
    object S : LenientEnumSerializer<PlanStatus>("PlanStatus", entries, UNKNOWN)
}

@Serializable(with = PlanSource.S::class)
enum class PlanSource { MODEL, FALLBACK, UNKNOWN; object S : LenientEnumSerializer<PlanSource>("PlanSource", entries, UNKNOWN) }

@Serializable(with = FallbackReason.S::class)
enum class FallbackReason { OFF, NOT_CONFIGURED, FAILED, UNKNOWN; object S : LenientEnumSerializer<FallbackReason>("FallbackReason", entries, UNKNOWN) }

@Serializable(with = MealieSync.S::class)
enum class MealieSync { NONE, PENDING, DONE, FAILED, UNKNOWN; object S : LenientEnumSerializer<MealieSync>("MealieSync", entries, UNKNOWN) }

@Serializable(with = MealSlot.S::class)
enum class MealSlot { BREAKFAST, LUNCH, DINNER, SNACK, UNKNOWN; object S : LenientEnumSerializer<MealSlot>("MealSlot", entries, UNKNOWN) }

@Serializable(with = ProposalStatus.S::class)
enum class ProposalStatus { OPEN, ACCEPTED, DISMISSED, EXPIRED, UNKNOWN; object S : LenientEnumSerializer<ProposalStatus>("ProposalStatus", entries, UNKNOWN) }

@Serializable(with = ProposalTrigger.S::class)
enum class ProposalTrigger { T1, T2, T3, T4, CHAT, USER, UNKNOWN; object S : LenientEnumSerializer<ProposalTrigger>("ProposalTrigger", entries, UNKNOWN) }

@Serializable(with = ChatRole.S::class)
enum class ChatRole { USER, COACH, UNKNOWN; object S : LenientEnumSerializer<ChatRole>("ChatRole", entries, UNKNOWN) }

@Serializable(with = ReplyKind.S::class)
enum class ReplyKind { TEXT, TOOL_LIMIT, UNKNOWN; object S : LenientEnumSerializer<ReplyKind>("ReplyKind", entries, UNKNOWN) }

@Serializable(with = FeedStatus.S::class)
enum class FeedStatus { OK, PENDING, FAILED, UNKNOWN; object S : LenientEnumSerializer<FeedStatus>("FeedStatus", entries, UNKNOWN) }

@Serializable(with = GoalSource.S::class)
enum class GoalSource { GARMIN, PROFILE, UNKNOWN; object S : LenientEnumSerializer<GoalSource>("GoalSource", entries, UNKNOWN) }

// ---- Weight (GET /api/weight) ----

/** ADR 0022 F24.10: why there is no change per week. */
@Serializable(with = NoTrend.S::class)
enum class NoTrend { FEW, SHORT, NOISY, UNKNOWN; object S : LenientEnumSerializer<NoTrend>("NoTrend", entries, UNKNOWN) }

@Serializable
data class WeightPoint(
    val date: String,
    val kg: Double,
    val avg7Kg: Double? = null,
    /** ADR 0033 section 5.3: the day's winning reading; an older server sends none (GARMIN). */
    val source: WeightSource = WeightSource.GARMIN,
)

@Serializable
data class WeightResponse(
    val latestKg: Double? = null,
    val latestDate: String? = null,
    val avg7Kg: Double? = null,
    val changePerWeekKg: Double? = null,
    /** ADR 0022 F24.10: why [changePerWeekKg] is null; null when there is a change, and from an older server. */
    val noTrend: NoTrend? = null,
    val goalKg: Double? = null,
    val goalSource: GoalSource? = null,
    /** ADR 0040 R1: Garmin's own goal whatever the profile holds; null = Garmin has none, and from an older server. */
    val garminGoalKg: Double? = null,
    /**
     * ADR 0048 R35: the distance between [latestKg] and [goalKg] as the screens show them (one decimal, never negative); the app shows it
     * and computes none. Null without one of the two, and from an older server.
     */
    val toGoalKg: Double? = null,
    /** ADR 0048 R35: the server's judgement on the same two numbers (direction included); null exactly when [toGoalKg] is, and from an older server. */
    val goalReached: Boolean? = null,
    val points: List<WeightPoint> = emptyList(),
    /** ADR 0033 section 5.3: true when the mode is not CONNECTED (a weigh-in may be entered by hand). An older server: false. */
    val canEnter: Boolean = false,
    /** ADR 0036 section 5: where the 28-day change sits (fat or lean mass); null = no composition day in 90 days, and from an older server. */
    val composition: WeightComposition? = null,
)

/** ADR 0036 section 5. An unknown code reads as UNKNOWN: the app then draws no composition block. */
@Serializable(with = CompositionVerdict.S::class)
enum class CompositionVerdict {
    GAIN_MOSTLY_LEAN, GAIN_MIXED, GAIN_MOSTLY_FAT, LOSS_MOSTLY_FAT, LOSS_MIXED, LOSS_MOSTLY_LEAN, STEADY, STEADY_FAT_DOWN, STEADY_FAT_UP, UNCLEAR, UNKNOWN;
    object S : LenientEnumSerializer<CompositionVerdict>("CompositionVerdict", entries, UNKNOWN)
}

@Serializable(with = CompositionCourse.S::class)
enum class CompositionCourse { FITS, PARTLY, DIFFERS, UNKNOWN; object S : LenientEnumSerializer<CompositionCourse>("CompositionCourse", entries, UNKNOWN) }

/** ADR 0036 section 5: the latest composition day's fat and muscle, their per-week change and the verdict. Changes are null when UNCLEAR. */
@Serializable
data class WeightComposition(
    val latestDate: String,
    val fatKg: Double,
    val fatPct: Double,
    val muscleKg: Double,
    val fatChangePerWeekKg: Double? = null,
    val muscleChangePerWeekKg: Double? = null,
    val verdict: CompositionVerdict = CompositionVerdict.UNKNOWN,
    val course: CompositionCourse? = null,
    /** ADR 0037 section 3: the latest composition day's body water in percent; absent (an older server) or null = none. */
    val waterPct: Double? = null,
    /** Every composition day in the last 90 days, oldest first; an older server sends none. */
    val points: List<CompositionPoint> = emptyList(),
)

@Serializable
data class CompositionPoint(val date: String, val fatKg: Double, val muscleKg: Double, val waterPct: Double? = null)

// ---- Integrations (GET /api/integrations; status only, never a URL or a token) ----

/** ADR 0023 section 5: a calendar source is an ICS link or a phone (a DEVICE source has no link and no secret). */
@Serializable(with = FeedKind.S::class)
enum class FeedKind { ICS, DEVICE, UNKNOWN; object S : LenientEnumSerializer<FeedKind>("FeedKind", entries, UNKNOWN) }

@Serializable
data class CalendarFeed(
    val id: Long,
    val label: String,
    val status: FeedStatus = FeedStatus.UNKNOWN,
    val errorCode: String? = null,
    val lastFetchedAt: String? = null,
    /** ADR 0023 section 5: absent (an older server) = an ICS feed. */
    val kind: FeedKind = FeedKind.ICS,
    /** DEVICE only: the last push is older than 72 h. */
    val stale: Boolean = false,
    /** DEVICE only: the install that pushes it (the app recognises its own source by this); null for ICS. */
    val installId: String? = null,
)

@Serializable
data class CalendarStatus(val feeds: List<CalendarFeed> = emptyList())

@Serializable
data class MealieConnection(
    val configured: Boolean = false,
    val baseUrl: String? = null,
    val status: FeedStatus? = null,
    val errorCode: String? = null,
    val recipeCount: Int? = null,
    val lastFetchedAt: String? = null,
)

/** `provider` is the adapter id and is never shown (R4); `providerName` is the display name, null = `provider.unknown`. */
@Serializable
data class CoachStatus(
    val provider: String? = null,
    val providerName: String? = null,
    val available: Boolean = false,
    val enabled: Boolean = false,
)

@Serializable
data class IntegrationsResponse(
    val secretsReady: Boolean = false,
    /** Why connections are off: UNWRITABLE, INVALID_KEY_FILE or INVALID_ENV_KEY (R15.1, R22). */
    val secretsReason: String? = null,
    val calendar: CalendarStatus = CalendarStatus(),
    val mealie: MealieConnection = MealieConnection(),
    val coach: CoachStatus = CoachStatus(),
)

// ---- Coach profile (GET/PUT /api/coach/profile) ----

/**
 * A weekday as the profile carries it: `java.time.DayOfWeek` names (ADR 0021 R17). The app also reads a number 1 (Monday)
 * to 7 (Sunday) or a short name, and always writes the full name.
 */
@Serializable(with = Weekday.S::class)
data class Weekday(val iso: Int, /** A value the app does not know (iso is 0): kept as sent so a save never moves the session to another day. */ val raw: String? = null) {
    object S : KSerializer<Weekday> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("dev.opencoach.mobile.api.Weekday", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): Weekday {
            val element = (decoder as? JsonDecoder)?.decodeJsonElement() as? JsonPrimitive ?: return Weekday(0, "")
            element.intOrNull?.let { return if (it in 1..7) Weekday(it) else Weekday(0, element.content) }
            val index = NAMES.indexOfFirst { element.content.uppercase().startsWith(it) }
            return if (index < 0) Weekday(0, element.content) else Weekday(index + 1)
        }
        /** Written as the `java.time.DayOfWeek` name (ADR 0021 R17): MONDAY to SUNDAY; an unknown value goes back as it came. */
        override fun serialize(encoder: Encoder, value: Weekday) = encoder.encodeString(if (value.iso in 1..7) FULL[value.iso - 1] else value.raw.orEmpty())
        private val NAMES = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
        private val FULL = listOf("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY")
    }
}

@Serializable
data class FixedSession(
    val weekday: Weekday,
    val start: String,
    val minutes: Int,
    val kind: PlannedKind = PlannedKind.OTHER,
    val intensity: PlanIntensity = PlanIntensity.NORMAL,
    val title: String? = null,
    /**
     * ADR 0026 section 4: the person's own workout this session plans; null = none. An absent key in a PUT keeps the stored value, so the
     * profile PUT ([OpenCoachApi.putCoachProfile]) leaves a null one out, and a session read with one sends it back unchanged.
     */
    val workoutId: Long? = null,
    /** App-only, never sent or read: a session just added in a form. Its `workoutId` goes out as an explicit null (ruling B9), not left out. */
    @kotlinx.serialization.Transient val fresh: Boolean = false,
)

@Serializable
data class CoachProfile(
    val enabled: Boolean = false,
    val intakeDone: Boolean = false,
    val goalText: String? = null,
    val weightGoalKg: Double? = null,
    val weightGoalDate: String? = null,
    val sessionsPerWeek: Int? = null,
    val fixedSessions: List<FixedSession> = emptyList(),
    val earliest: String = "06:30",
    val latestEnd: String = "21:30",
    val bufferMinutes: Int = 30,
    val mealSlots: List<MealSlot> = listOf(MealSlot.DINNER),
    val dislikes: String? = null,
    val notes: String? = null,
    /** R5: `nl` or `en`; the app also sends it with every draft and chat POST. */
    val language: String? = null,
    /** Read-only (R15.4, R17): when the first-time setup was dismissed. */
    val setupDismissedAt: String? = null,
    /**
     * ADR 0022 section 5 and F23: the pace is a magnitude in kg per week (LOSE 0.25/0.5/0.75, HOLD 0, GAIN 0.25/0.5, not chosen 0);
     * null = not sent (a PUT then keeps the stored value, F5.3).
     */
    val weightPaceKgPerWeek: Double? = null,
    /** ADR 0022 F23: LOSE, HOLD or GAIN; null = not chosen (computed as HOLD). A PUT sends it (an explicit null is allowed) with the pace. */
    val weightDirection: WeightDirection? = null,
    /** ADR 0022 F22: the carb guide switch; a PUT without it keeps the stored value, the app always sends what it read or changed. */
    val carbGuide: Boolean = false,
    /**
     * ADR 0022 F25.1 (design D80): the weigh plan, ISO weekdays 1-7 (Monday = 1), distinct and sorted; empty = no plan. A server without
     * the field reads as no plan; a PUT always sends what was read or changed (an empty list clears the plan).
     */
    val weighDays: List<Int> = emptyList(),
    /** ADR 0022 F15.2, F15.9: read here; the general save leaves it out of the PUT ([OpenCoachApi.putCoachProfile]), only the fixed-meal actions send it. */
    val fixedMeals: List<FixedMeal> = emptyList(),
)

/** One item of a fixed meal (ADR 0022 F15.1); the app copies items (from a logged slot) and, since F28.7, edits their amounts and removes them. */
@Serializable
data class FixedMealItem(
    val name: String,
    val amount: Double = 1.0,
    /** `g`, `ml` or `serving`, kept as sent. */
    val unit: String = "serving",
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    /** ADR 0022 F27: grams of alcohol of this item's amount; absent = null. */
    val alcoholG: Double? = null,
    /** ADR 0041 V15: fibre, vitamins and minerals of this item's amount; the editor keeps them on save (a PUT without them erases them), null = none known. */
    val micros: Map<String, Double>? = null,
    /** ADR 0042 section 5 rows 21-22: the item's NOVA group and source; kept on save (a PUT without it erases it), null = none known. */
    val nova: NovaDto? = null,
)

/** A meal eaten the same way on set weekdays (ADR 0022 F15): planned every such day, logged with one tap. `id` null = the server assigns one. */
@Serializable
data class FixedMeal(
    val id: String? = null,
    val slot: MealSlot = MealSlot.DINNER,
    val name: String = "",
    val weekdays: List<Weekday> = emptyList(),
    val items: List<FixedMealItem> = emptyList(),
    /** F15.9, server-set and read-only (never sent): the date from which the meal is merged into food and week days. */
    val since: String? = null,
    /** F15.9, server-set and read-only (never sent): the ISO date of the day the meal was made from, or null. */
    val madeFrom: String? = null,
)

// ---- The user's own language model (R16; status only in the app, D44) and the first-time setup (R15.4) ----

@Serializable
data class ModelCheck(val ok: Boolean = false, val at: String? = null, val errorCode: String? = null)

/** GET /api/coach/connection. The key is never in it (`apiKeySet` only); the app shows it and never writes it. */
@Serializable
data class CoachConnection(
    val provider: String? = null,
    val baseUrl: String? = null,
    val model: String? = null,
    /** R39: the backup model, null = none. */
    val fallbackModel: String? = null,
    val providerName: String? = null,
    val apiKeySet: Boolean = false,
    val structuredOutput: Boolean = true,
    /** ENV (the owner's server configuration, read-only) or UI. */
    val managedBy: String? = null,
    val lastCheck: ModelCheck? = null,
    /** ADR 0043 section 5: the user's (UI) or ENV price in dollars per million tokens; null = none set. */
    val price: ModelPrice? = null,
    /** ADR 0043 section 5: what the coach costs per month; null only when nothing is linked. */
    val cost: CoachCost? = null,
)

/** ADR 0043: a model's price, dollars per million tokens. */
@Serializable
data class ModelPrice(val inputUsdPerMillion: Double, val outputUsdPerMillion: Double)

/** ADR 0043: MEASURED = the person's own use (over `days`), ESTIMATE = typical use. A code the app does not know is UNKNOWN (no row). */
@Serializable(with = CostBasis.S::class)
enum class CostBasis { MEASURED, ESTIMATE, UNKNOWN; object S : LenientEnumSerializer<CostBasis>("CostBasis", entries, UNKNOWN) }

/** ADR 0043: PRICED has an amount, LOCAL is free, UNKNOWN_PRICE has no amount. A code the app does not know is UNKNOWN (no row). */
@Serializable(with = CostState.S::class)
enum class CostState { PRICED, LOCAL, UNKNOWN_PRICE, UNKNOWN; object S : LenientEnumSerializer<CostState>("CostState", entries, UNKNOWN) }

/** ADR 0043: whose price the amount used. */
@Serializable(with = PriceSource.S::class)
enum class PriceSource { USER, ENV, TABLE, UNKNOWN; object S : LenientEnumSerializer<PriceSource>("PriceSource", entries, UNKNOWN) }

/** ADR 0043 section 5. `days`/`calls` are MEASURED only; `priceSource` and the prices are the MAIN model's, null for LOCAL and UNKNOWN_PRICE. */
@Serializable
data class CoachCost(
    val basis: CostBasis = CostBasis.UNKNOWN,
    val state: CostState = CostState.UNKNOWN,
    val eurPerMonth: Double? = null,
    val days: Int? = null,
    val calls: Int? = null,
    val priceSource: PriceSource? = null,
    val inputUsdPerMillion: Double? = null,
    val outputUsdPerMillion: Double? = null,
    val pricesAsOf: String = "",
    val usdToEur: Double = 0.0,
    /** ADR 0043 section 5 (#225): a price change that is known already. Absent on an older server = null. */
    val nextPrice: CoachNextPrice? = null,
)

/** ADR 0043 section 5: the date the new price applies from and the amount of a month at it. */
@Serializable
data class CoachNextPrice(val from: String, val eurPerMonth: Double)

/** `POST /api/coach/connection/estimate` (ADR 0043 C11): never the key; the price fields null = the built-in price. */
@Serializable
data class CoachEstimateInput(val baseUrl: String, val model: String, val inputUsdPerMillion: Double? = null, val outputUsdPerMillion: Double? = null)

/** The estimate's answer; `cost` null = nothing to show. */
@Serializable
data class CoachEstimateResponse(val cost: CoachCost? = null)

@Serializable
data class SetupStep(val id: String, val done: Boolean = false)

/** GET /api/setup: the steps in order; `show` = not dismissed and any step not done. */
@Serializable
data class SetupResponse(val steps: List<SetupStep> = emptyList(), val show: Boolean = false)

// ---- Week (GET /api/week) ----

@Serializable
data class BusyInterval(val start: String, val end: String, val sport: PlannedKind? = null)

@Serializable
data class PlannedWorkout(
    /** The plan row's id; an item without a plan row has a stable negative id and [occurrenceId] (ADR 0025 A15, A17). */
    val id: Long,
    val kind: PlannedKind = PlannedKind.OTHER,
    val title: String? = null,
    val intensity: PlanIntensity = PlanIntensity.NORMAL,
    val start: String,
    val minutes: Int,
    val why: String? = null,
    val status: ItemStatus = ItemStatus.PLANNED,
    val adjustedBy: List<String> = emptyList(),
    val activityId: Long? = null,
    val fixed: Boolean = false,
    /** R9: set by a manual PATCH; the track is not shown for matched items. */
    val statusManual: Boolean = false,
    /** ADR 0026 section 4: the person's own workout (a fixed session with a `workoutId` plans it); its page opens from the row. */
    val workoutId: Long? = null,
    /** ADR 0025 A15: `fx:<date>:<HH:mm>` (a fixed session without a plan row) or `ov:<id>` (a one-day extra); null for a plan row. Such an item has a negative [id]. */
    val occurrenceId: String? = null,
    /** ADR 0022 F22: food around a long session (null unless the guide is on, the item counts, is not skipped and is a run, ride or swim of 90 min or more). */
    val fuel: Fuel? = null,
)

/** ADR 0022 F22: the grams of food around one long session; a range per hour during it, 60 to 90 (90 = the gut line shows). */
@Serializable
data class Fuel(
    val beforeCarbsG: Double,
    val duringMinGPerHour: Double,
    val duringMaxGPerHour: Double,
    val afterCarbsG: Double,
    val afterProteinG: Double,
)

@Serializable
data class PlannedMeal(
    /** Null for a fixed meal (ADR 0022 F15.5). */
    val id: Long? = null,
    val slot: MealSlot = MealSlot.DINNER,
    val recipeId: String? = null,
    val recipeName: String,
    val servings: Double? = null,
    val kcalPerServing: Double? = null,
    val mealieStatus: MealieSync = MealieSync.NONE,
    /** F15.5: a fixed meal of that weekday; it carries `kcal` (its items' sum) instead of `kcalPerServing`. */
    val fixed: Boolean = false,
    val fixedMealId: String? = null,
    val kcal: Double? = null,
)

@Serializable
data class PlanDay(
    val date: String,
    val busy: List<BusyInterval> = emptyList(),
    val allDayBusy: Boolean = false,
    val workouts: List<PlannedWorkout> = emptyList(),
    val meals: List<PlannedMeal> = emptyList(),
    val checkinEnergy: Int? = null,
    val callLevel: CallLevel? = null,
    /** ADR 0022 F25.2 (design D80): PLANNED or DONE on a weigh day of the current plan, null on any other day (and from a server without the field). Never a weight. */
    val weighIn: WeighInState? = null,
)

/** The weigh-in of a Week day (ADR 0022 F25.2). A code the app does not know is UNKNOWN and reads as planned: the day is a weigh day (null is not). */
@Serializable(with = WeighInState.S::class)
enum class WeighInState { PLANNED, DONE, UNKNOWN; object S : LenientEnumSerializer<WeighInState>("WeighInState", entries, UNKNOWN) }

/** `accepted` / `draft`: one plan. `focus` and `why` are ignored for `source=FALLBACK` (R5). */
@Serializable
data class PlanInfo(
    val id: Long,
    val status: PlanStatus = PlanStatus.UNKNOWN,
    val source: PlanSource = PlanSource.UNKNOWN,
    val focus: String? = null,
    val createdAt: String? = null,
    val mealieSync: MealieSync = MealieSync.NONE,
    val fallbackReason: FallbackReason? = null,
    /** ADR 0051 section 6.3: a message row of the Sunday job points at this plan (also one that does not count). Missing = false (an older server). */
    val sunday: Boolean = false,
)

@Serializable
data class ProposalChange(
    val intensity: PlanIntensity? = null,
    val kind: PlannedKind? = null,
    val start: String? = null,
    val minutes: Int? = null,
    val rest: Boolean = false,
    /** ADR 0021 R44: the new day of a USER move (ISO date); null for every other proposal ("the day stays"). */
    val date: String? = null,
)

/** `POST /api/week/workouts/{id}/move` (R44). */
@Serializable
data class MoveInput(val date: String)

/** R6: the accepted item as it is now. */
@Serializable
data class ProposalWorkout(
    val date: String,
    val start: String,
    val kind: PlannedKind = PlannedKind.OTHER,
    val title: String? = null,
    val intensity: PlanIntensity = PlanIntensity.NORMAL,
    val minutes: Int,
)

@Serializable
data class Proposal(
    val id: Long,
    val workoutId: Long,
    val trigger: ProposalTrigger = ProposalTrigger.UNKNOWN,
    val status: ProposalStatus = ProposalStatus.UNKNOWN,
    val source: PlanSource = PlanSource.UNKNOWN,
    val change: ProposalChange = ProposalChange(),
    val why: String? = null,
    val createdAt: String? = null,
    val workout: ProposalWorkout? = null,
)

@Serializable
data class WeekCoach(val available: Boolean = false, val enabled: Boolean = false, val providerName: String? = null)

@Serializable
data class WeekResponse(
    val week: String,
    val from: String,
    val to: String,
    val view: WeekView = WeekView.NONE,
    val accepted: PlanInfo? = null,
    val draft: PlanInfo? = null,
    val days: List<PlanDay> = emptyList(),
    val proposals: List<Proposal> = emptyList(),
    /** R6: the accepted plan's workouts for today, also when `view=DRAFT`. */
    val acceptedToday: List<PlannedWorkout> = emptyList(),
    val coach: WeekCoach = WeekCoach(),
    /** ADR 0051 section 6.3: the Sunday message (or Monday's, or the pause); null on every other week and moment, and from an older server. */
    val message: WeekMessage? = null,
)

/** ADR 0051 section 6.3: which message. A kind this app does not know (or none) is [UNKNOWN]: nothing is drawn. */
@Serializable(with = MessageKind.S::class)
enum class MessageKind { PROPOSAL, EMPTY, FIXED, PAUSE, UNKNOWN; object S : LenientEnumSerializer<MessageKind>("MessageKind", entries, UNKNOWN) }

/** ADR 0051 section 6.3: where the message stands. A state this app does not know (or none) is [UNKNOWN]: nothing is drawn. */
@Serializable(with = MessageState.S::class)
enum class MessageState { OPEN, TAKEN, SKIPPED, UNKNOWN; object S : LenientEnumSerializer<MessageState>("MessageState", entries, UNKNOWN) }

/** `message` of `GET /api/week` (ADR 0051 section 6.3). [planId] is set for a PROPOSAL, [fixedCount] for FIXED; [madeAt] is an instant. */
@Serializable
data class WeekMessage(
    val kind: MessageKind = MessageKind.UNKNOWN,
    val state: MessageState = MessageState.UNKNOWN,
    val planId: Long? = null,
    val fixedCount: Int? = null,
    val madeAt: String? = null,
)

/** `POST /api/week/plans/{id}/reopen`: the answer the tapped line shows (`TAKEN` or `SKIPPED`), so an old tap never undoes a newer answer. */
@Serializable
data class ReopenInput(val answer: String)

@Serializable
data class DraftInput(val week: String, val language: String? = null)

@Serializable
data class DraftStarted(val planId: Long)

@Serializable
data class WorkoutStatusInput(val status: ItemStatus)

// ---- Coach chat ----

@Serializable
data class ChatMessage(
    val id: Long,
    val role: ChatRole = ChatRole.UNKNOWN,
    val text: String = "",
    val createdAt: String? = null,
    val proposalIds: List<Long> = emptyList(),
    /** R5: TOOL_LIMIT replies are rendered as `chat.toolLimit`, the text is ignored. */
    val kind: ReplyKind = ReplyKind.TEXT,
    /** ADR 0025 §5: the cards this reply prepared and the buttons it carries (empty when none). */
    val actions: List<CoachAction> = emptyList(),
    val links: List<CoachLink> = emptyList(),
    /** ADR 0029 section 5: a USER message that went with a photo; the text then starts with `[foto] ` / `[photo] `. The image is never here. */
    val photo: Boolean = false,
)

@Serializable(with = ActionStatus.S::class)
enum class ActionStatus { OPEN, DONE, DISMISSED, FAILED, UNKNOWN; object S : LenientEnumSerializer<ActionStatus>("ActionStatus", entries, UNKNOWN) }

/**
 * ADR 0025 §5: an action card, every text rendered by the server in the profile's language. [doneText] is the text of the current
 * status (null while OPEN); [refresh] names what the client re-reads after DONE (`food`, `profile`, ...).
 */
@Serializable
data class CoachAction(
    val id: Long,
    val kind: String = "",
    val status: ActionStatus = ActionStatus.UNKNOWN,
    val title: String = "",
    val lines: List<String> = emptyList(),
    val confirmLabel: String = "",
    val dismissLabel: String = "",
    val doneText: String? = null,
    val refresh: List<String> = emptyList(),
)

/** ADR 0025 §3: a navigation button; [route] is the neutral vocabulary (`today`, `food:<date>`, `workout:<id>`, ...), [label] server-rendered. */
@Serializable
data class CoachLink(val route: String, val label: String = "")

/** `POST /api/coach/actions/{id}/accept|dismiss` -> 200. */
@Serializable
data class ActionAnswer(val action: CoachAction)

@Serializable
data class CoachMessages(val messages: List<ChatMessage> = emptyList(), val hasMore: Boolean = false)

@Serializable
data class ChatInput(val text: String, val language: String? = null, val photo: PhotoInput? = null)

/** `POST /api/coach/messages/open` (R37). */
@Serializable
data class OpenInput(val language: String? = null)

/** `POST /api/coach/messages/open` with an intent (ADR 0025 ruling A10: `CHECKIN`); the intake's body has no `intent` field. */
@Serializable
data class OpenIntentInput(val language: String? = null, val intent: String)

/** R37: `reply` is null when the conversation was not opened (not empty, intake done, coach off or a race). */
@Serializable
data class OpenReply(val reply: ChatMessage? = null, val proposals: List<Proposal> = emptyList())

@Serializable
data class ChatReply(val reply: ChatMessage, val proposals: List<Proposal> = emptyList())

package dev.opencoach.mobile.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// The food log and the daily target (ADR 0022 section 7 and rulings F1-F10): mirrors of the REST contract. Nullability
// follows the examples and rulings (macros null = unknown; a QUICK entry may have no name); an unknown code decodes to
// UNKNOWN and the screens render nothing for it. The meal slot is ADR 0021's [MealSlot].

/** `g`, `ml` or `serving` on the wire (lower case, F1.4: a QUICK entry sends `serving`). */
@Serializable(with = FoodUnit.S::class)
enum class FoodUnit(val code: String) {
    G("g"), ML("ml"), SERVING("serving"), UNKNOWN("");

    object S : KSerializer<FoodUnit> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("dev.opencoach.mobile.api.FoodUnit", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): FoodUnit = decoder.decodeString().let { c -> entries.firstOrNull { it.code == c && it != UNKNOWN } ?: UNKNOWN }
        override fun serialize(encoder: Encoder, value: FoodUnit) = encoder.encodeString(value.code)
    }
}

@Serializable(with = FoodSource.S::class)
enum class FoodSource { PLANNED, MEALIE, OFF, ESTIMATE, QUICK, GARMIN, OWN, UNKNOWN; object S : LenientEnumSerializer<FoodSource>("FoodSource", entries, UNKNOWN) }

/** Where a day's intake comes from (ADR 0022 section 1): OpenCoach entries, else Garmin's own totals, else nothing. */
@Serializable(with = IntakeSource.S::class)
enum class IntakeSource { GARMINCOACH, GARMIN, NONE, UNKNOWN; object S : LenientEnumSerializer<IntakeSource>("IntakeSource", entries, UNKNOWN) }

@Serializable(with = TargetSource.S::class)
enum class TargetSource { GARMIN, ADAPTIVE, BODY, NONE, UNKNOWN; object S : LenientEnumSerializer<TargetSource>("TargetSource", entries, UNKNOWN) }

/** ADR 0033 E35 (§9): what set the target's floor. A missing field (an older server) and UNKNOWN read as GARMIN. */
@Serializable(with = FloorBasis.S::class)
enum class FloorBasis { GARMIN, BODY, NONE, UNKNOWN; object S : LenientEnumSerializer<FloorBasis>("FloorBasis", entries, UNKNOWN) }

/** ADR 0022 F23: the weight direction; no value (null) = not chosen. UNKNOWN (a code this app does not know) is read as not chosen. */
@Serializable(with = WeightDirection.S::class)
enum class WeightDirection { LOSE, HOLD, GAIN, UNKNOWN; object S : LenientEnumSerializer<WeightDirection>("WeightDirection", entries, UNKNOWN) }

/** ADR 0022 F23: which cap held the pace back: WEIGHT (a share of the body weight a week) or KCAL (the daily limit). */
@Serializable(with = PaceCap.S::class)
enum class PaceCap { WEIGHT, KCAL, UNKNOWN; object S : LenientEnumSerializer<PaceCap>("PaceCap", entries, UNKNOWN) }

/** ADR 0022 F22: the carb guide of the person's profile; OFFER = not chosen yet but the person trains a lot. UNKNOWN is read as OFF. */
@Serializable(with = CarbGuide.S::class)
enum class CarbGuide { OFF, OFFER, ON, UNKNOWN; object S : LenientEnumSerializer<CarbGuide>("CarbGuide", entries, UNKNOWN) }

/** ADR 0022 F22: what kind of day the carb target is for. */
@Serializable(with = DayClass.S::class)
enum class DayClass { REST, LIGHT, MODERATE, HARD, LONG, UNKNOWN; object S : LenientEnumSerializer<DayClass>("DayClass", entries, UNKNOWN) }

/** ADR 0022 F22: the weight the grams per kilo are of (the goal weight or the weight). */
@Serializable(with = CarbRef.S::class)
enum class CarbRef { GOAL, WEIGHT, UNKNOWN; object S : LenientEnumSerializer<CarbRef>("CarbRef", entries, UNKNOWN) }

/** ADR 0022 F22: why the guide ON has no carb target. */
@Serializable(with = CarbsNone.S::class)
enum class CarbsNone { NO_WEIGHT, NO_ROOM, UNKNOWN; object S : LenientEnumSerializer<CarbsNone>("CarbsNone", entries, UNKNOWN) }

/** ADR 0022 F22: today's carb target in grams, the guide's own figure ([guideG]) and whether the kcal target capped it. */
@Serializable
data class CarbTarget(
    val g: Double,
    val gPerKg: Double = 0.0,
    val guideG: Double = g,
    val capped: Boolean = false,
    val dayClass: DayClass = DayClass.UNKNOWN,
    val refKg: CarbRef = CarbRef.UNKNOWN,
)

/** ADR 0022 F24: how much grip the weigh-ins give the weight slope. */
@Serializable(with = WeightGripState.S::class)
enum class WeightGripState { OK, SPARSE, NOISY, UNKNOWN; object S : LenientEnumSerializer<WeightGripState>("WeightGripState", entries, UNKNOWN) }

/**
 * ADR 0022 F24: the grip state and the number of weigh-in days in the 28-day window. [reason] (ADR 0048 R16): when the state is SPARSE,
 * `FEW` (too few weigh-ins) or `SHORT` (enough weigh-ins over too short a period); null in every other state and from an older server.
 * A string, so a word this app does not know decodes (and reads as no reason).
 */
@Serializable
data class WeightGrip(val state: WeightGripState = WeightGripState.OK, val weighIns: Int = 0, val reason: String? = null)

@Serializable
data class FoodTarget(
    val kcal: Double,
    /** Null when there is neither a goal weight nor a weight (F7.3). */
    val proteinG: Double? = null,
    val source: TargetSource = TargetSource.UNKNOWN,
    val expenditureKcal: Double? = null,
    val deficitKcal: Double? = null,
    /** ADR 0022 F23 (all optional): the direction the target was computed with, null = not chosen (computed as HOLD). */
    val direction: WeightDirection? = null,
    /** The pace magnitude in kg per week the label shows (also when a cap held the kcal back). */
    val paceKgPerWeek: Double? = null,
    /** Kcal added for a GAIN direction, >= 0; at most one of [deficitKcal] and this is non-zero. */
    val surplusKcal: Double = 0.0,
    val paceCap: PaceCap? = null,
    /** ADR 0022 F22: since B5 this is the training add plus the long-day add. */
    val trainingAdjustKcal: Double? = null,
    val floorApplied: Boolean = false,
    /** ADR 0033 E35: what set the floor; null from an older server, which the client reads as GARMIN (`target.floorNote`). */
    val floorBasis: FloorBasis? = null,
    /** ADR 0022 F22 (all optional: an older server sends none of them): minutes of training today, 0 = none. */
    val trainingMinutes: Int = 0,
    /** The long-day add spread over the week, in kcal; 0 = none. */
    val longSpreadKcal: Double = 0.0,
    val carbGuide: CarbGuide = CarbGuide.OFF,
    /** Null unless the guide is ON and a target could be computed ([carbsNone] says why not). */
    val carbs: CarbTarget? = null,
    val carbsNone: CarbsNone? = null,
    /** ADR 0022 F24: null from an older server, read as OK (no line). */
    val weightGrip: WeightGrip? = null,
)

@Serializable
data class FoodTotals(
    val kcal: Double = 0.0, val proteinG: Double? = null, val carbsG: Double? = null, val fatG: Double? = null,
    /** ADR 0022 F27: the sum of the known alcohol grams; null when none is known and for GARMIN or NONE intake. */
    val alcoholG: Double? = null,
)

/**
 * `proteinG` is null when the day has intake but no entry states protein (F8); `carbsG` (ADR 0022 F22) is null without a carb target
 * and when the day has intake that states no carbs, 0 when the day has no intake.
 */
@Serializable
data class FoodRemaining(val kcal: Double = 0.0, val proteinG: Double? = null, val carbsG: Double? = null)

/** ADR 0041 section 6: per 100 g or ml; [micros] = wire id -> amount in the nutrient's own unit (known values only; null = none known). */
@Serializable
data class Per100(
    val kcal: Double? = null, val proteinG: Double? = null, val carbsG: Double? = null, val fatG: Double? = null, val alcoholG: Double? = null,
    val micros: Map<String, Double>? = null,
)

/** ADR 0041 section 6: `GOAL` (reach it) or `MAX` (a ceiling, salt); an unknown code reads as UNKNOWN (shown as a goal, never as an alarm). */
@Serializable(with = MicroKind.S::class)
enum class MicroKind { GOAL, MAX, UNKNOWN; object S : LenientEnumSerializer<MicroKind>("MicroKind", entries, UNKNOWN) }

/**
 * ADR 0041 section 6: one nutrient of the day block. [amount] is the sum of the known values (null when [known] is 0), [percent] the
 * server's whole percent of [reference] (null with the amount). The client never sums (V12).
 */
@Serializable
data class MicroNutrientDto(
    val id: String,
    val unit: String = "",
    val amount: Double? = null,
    val known: Int = 0,
    val reference: Double = 0.0,
    val kind: MicroKind = MicroKind.GOAL,
    val percent: Double? = null,
)

/** ADR 0041 section 6: the day's vitamins and minerals; null on the day for GARMIN or NONE intake and from an older server. */
@Serializable
data class MicroDayDto(val counted: Int = 0, val withAny: Int = 0, val nutrients: List<MicroNutrientDto> = emptyList())

/** ADR 0042 section 6: where a NOVA group came from; an unknown code decodes to UNKNOWN and is shown as no label (the screens treat it as null). */
@Serializable(with = NovaSource.S::class)
enum class NovaSource { OFF, ESTIMATE, USER, UNKNOWN; object S : LenientEnumSerializer<NovaSource>("NovaSource", entries, UNKNOWN) }

/**
 * ADR 0042 section 6: `{group 1..4, source}` of an item (an entry, a recent item, an estimate item), null = unknown. The same shape is the
 * body of a PATCH (`{group}`, `{group: null}` clears) and of the estimate confirm POST (`{group, source}`), hence both are nullable here.
 */
@Serializable
data class NovaDto(val group: Int? = null, val source: NovaSource? = null)

/** ADR 0042 section 6/7: `NONE` (no counted entry knows its group, also a day of only 0 kcal, N13), `PARTIAL` (a lower bound), `FULL`. The server decides; an unknown code reads as NONE. */
@Serializable(with = NovaState.S::class)
enum class NovaState { NONE, PARTIAL, FULL, UNKNOWN; object S : LenientEnumSerializer<NovaState>("NovaState", entries, UNKNOWN) }

/**
 * ADR 0042 section 7: the day's ultra-processed share as the server counted it (the client never sums or compares kcal). [percent] is whole,
 * null when [knownKcal] is 0; [counted] the number of counted entries (N14); [knownPercent] the share of kcal whose group is known.
 */
@Serializable
data class NovaDayDto(
    val state: NovaState = NovaState.NONE,
    val counted: Int = 0,
    val kcal: Double = 0.0,
    val knownKcal: Double = 0.0,
    val upfKcal: Double = 0.0,
    val percent: Int? = null,
    /** N22: absent on a PARTIAL block reads as NONE (unknown is not 0); FULL ignores it. */
    val knownPercent: Int? = null,
)

/** ADR 0030 section 5: ONE portion (`name` of the fixed list) weighs [grams] or holds [ml]; exactly one of the two is set. */
@Serializable
data class FoodPortion(val name: String, val grams: Double? = null, val ml: Double? = null) {
    /** The size of one portion and its unit; null when neither is a positive number. */
    val size: Double? get() = (grams ?: ml)?.takeIf { it > 0 }
    val unit: FoodUnit get() = if (grams != null) FoodUnit.G else FoodUnit.ML
}

/** One word of a portion in both languages. */
@Serializable
data class PortionWord(val nl: String, val en: String)

/** One row of `GET /api/food/portions`. */
@Serializable
data class PortionWords(val name: String, val singular: PortionWord, val plural: PortionWord)

@Serializable
data class PortionList(val portions: List<PortionWords> = emptyList())

/** F5.1: the entry JSON of GET, POST and PATCH. */
@Serializable
data class FoodEntry(
    val id: Long,
    val date: String? = null,
    val slot: MealSlot = MealSlot.UNKNOWN,
    val source: FoodSource = FoodSource.UNKNOWN,
    val name: String? = null,
    val brand: String? = null,
    val amount: Double = 1.0,
    val unit: FoodUnit = FoodUnit.SERVING,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    /** ADR 0022 F27: grams of alcohol for exactly this amount; null = none known (never an "unknown macro"). */
    val alcoholG: Double? = null,
    val productCode: String? = null,
    /** ADR 0022 F28.3: the own product of an OWN entry; null after the product was deleted. */
    val ownProductId: Long? = null,
    /** A Mealie recipe id is text ("r-pasta"), not a number. */
    val recipeId: String? = null,
    val plannedMealId: Long? = null,
    /** ADR 0022 F15.6: set when the entry was logged from a fixed meal; its note is `food.entry.note.FIXED`. */
    val fixedMealId: String? = null,
    val per100: Per100? = null,
    val servingG: Double? = null,
    val servingLabel: String? = null,
    val editable: Boolean = true,
    val hidden: Boolean = false,
    val invalid: Boolean = false,
    /** ADR 0030: the portion the entry counts and how many; `amount` and `unit` stay the grams or ml. */
    val portion: FoodPortion? = null,
    val count: Double? = null,
    /** ADR 0041: fibre, vitamins and minerals of exactly this amount (wire id -> number); null = none known. Read-only in the app. */
    val micros: Map<String, Double>? = null,
    /** ADR 0042: the NOVA group of the item and where it came from; null = unknown. Shown as a chip in the day list, never on a GARMIN row. */
    val nova: NovaDto? = null,
) {
    /** The [PlannedMealItem.key] of the planned or fixed meal this entry was logged from; null for any other entry. */
    val plannedKey: String? get() = fixedMealId?.let { "f:$it" } ?: plannedMealId?.let { "p:$it" }
}

/**
 * A meal of the day's plan: a plan meal (`plannedMealId`) or, since ADR 0022 F15.4, a fixed meal (`plannedMealId` null,
 * `fixedMealId` set; the fixed meal wins over a plan meal of the same slot, the server decides).
 */
@Serializable
data class PlannedMealItem(
    val plannedMealId: Long? = null,
    val fixedMealId: String? = null,
    val slot: MealSlot = MealSlot.UNKNOWN,
    val recipeName: String = "",
    val kcalPerServing: Double? = null,
    val proteinPerServingG: Double? = null,
    val logged: Boolean = false,
    /** ADR 0022 F35: marked "Niet gegeten" for this day (true only while not logged); the server always sends it (F35.3). */
    val skipped: Boolean = false,
) {
    /** One identity for both kinds: the busy and failed sets and the match with a logged entry ([FoodEntry.plannedKey]). */
    val key: String get() = fixedMealId?.let { "f:$it" } ?: "p:$plannedMealId"
    val fixed: Boolean get() = fixedMealId != null
    /** F35.5d: asks "is there a pending planned meal here": not logged and not skipped (the add flow's Gepland list asks only `!logged`). */
    val pending: Boolean get() = !logged && !skipped
}

/**
 * ADR 0022 F23 (D77 section 4): the week in one number, decided by the server (non-null exactly when the line is shown).
 * [kcal] is signed (negative = under the targets), rounded to 10; [countedDays] of the 7 days ending [through] were complete.
 */
@Serializable
data class WeekBalance(val kcal: Int = 0, val countedDays: Int = 0, val through: String = "")

/** GET /api/food. */
@Serializable
data class FoodDay(
    val date: String,
    val target: FoodTarget? = null,
    val totals: FoodTotals = FoodTotals(),
    val remaining: FoodRemaining? = null,
    val intakeSource: IntakeSource = IntakeSource.NONE,
    val incomplete: Boolean = false,
    val entries: List<FoodEntry> = emptyList(),
    val plannedMeals: List<PlannedMealItem> = emptyList(),
    val offAttribution: Boolean = false,
    val weekBalance: WeekBalance? = null,
    /** ADR 0033 section 5.4: what the target still needs (BODY or WEIGHT); null = nothing. An older server sends none. */
    val targetNeeds: TargetNeeds? = null,
    /** ADR 0041 section 6: the day's vitamins and minerals as the server counted them (V12: the client never sums); null = no block. */
    val micros: MicroDayDto? = null,
    /** ADR 0042 section 7: the day's ultra-processed share; null = no block (GARMIN or NONE intake, a stub scenario or an older server). */
    val nova: NovaDayDto? = null,
    /** ADR 0022 F40: the state of the day's log; null for today and later, without an intake, or from an older server. */
    val logStatus: LogStatus? = null,
)

/** An Open Food Facts product (barcode lookup and search). */
@Serializable
data class FoodProduct(
    val code: String,
    val name: String = "",
    val brand: String? = null,
    val per100: Per100 = Per100(),
    val servingG: Double? = null,
    val servingLabel: String? = null,
    val unit: FoodUnit = FoodUnit.G,
    /** ADR 0030: the portion this product usually comes in for the person and how many make the default serving (1 for a remembered portion). */
    val portion: FoodPortion? = null,
    val count: Double? = null,
    /** ADR 0022 F28.3: `OFF` (absent reads as OFF) or `OWN`; an own product's `code` is its barcode, else `own:<id>` (a client key). */
    val source: FoodSource = FoodSource.OFF,
    val ownProductId: Long? = null,
    /** ADR 0042, amendment 2026-12-26: the group of an Open Food Facts product; null for an own product, and from an older server. */
    val nova: NovaDto? = null,
) {
    val own: Boolean get() = source == FoodSource.OWN && ownProductId != null
}

/** ADR 0022 F28.3: `GET /api/food/own-products`. */
@Serializable
data class OwnProducts(val products: List<FoodProduct> = emptyList())

/** ADR 0022 F28.3: the body of POST and PUT `/api/food/own-products`; `per100.kcal` is required, the other values may be null. */
@Serializable
data class OwnProductInput(val name: String, val brand: String? = null, val barcode: String? = null, val unit: FoodUnit = FoodUnit.G, val per100: Per100 = Per100())

@Serializable
data class FoodProducts(val products: List<FoodProduct> = emptyList())

/** F1.1: a recipe of the user's Mealie cache. */
@Serializable
data class FoodRecipe(
    val recipeId: String,
    val name: String = "",
    val kcalPerServing: Double? = null,
    val proteinPerServingG: Double? = null,
    val carbsPerServingG: Double? = null,
    val fatPerServingG: Double? = null,
)

@Serializable
data class FoodRecipes(val recipes: List<FoodRecipe> = emptyList())

/** F1.2: a recently logged item (distinct, newest first). */
@Serializable
data class FoodRecentItem(
    val name: String? = null,
    val brand: String? = null,
    val source: FoodSource = FoodSource.UNKNOWN,
    val productCode: String? = null,
    /** ADR 0022 F28.3: an OWN item's live product (listed only while it exists). */
    val ownProductId: Long? = null,
    /** A Mealie recipe id is text ("r-pasta"), not a number. */
    val recipeId: String? = null,
    val amount: Double = 1.0,
    val unit: FoodUnit = FoodUnit.SERVING,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val alcoholG: Double? = null,
    val per100: Per100? = null,
    val servingG: Double? = null,
    val servingLabel: String? = null,
    val portion: FoodPortion? = null,
    val count: Double? = null,
    /** ADR 0022 F29: the meals this item was logged in; missing = empty (the list stays as the server sent it). */
    val slots: List<MealSlot> = emptyList(),
    /** ADR 0041: for [amount], like [alcoholG]. */
    val micros: Map<String, Double>? = null,
    /** ADR 0042: the item's NOVA group; a recent re-add keeps it (N16). */
    val nova: NovaDto? = null,
)

@Serializable
data class FoodRecent(val items: List<FoodRecentItem> = emptyList())

/** POST /api/food/entries and PATCH /api/food/entries/{id}; unused fields are null (the server ignores client values for PLANNED/MEALIE). */
@Serializable
data class FoodEntryInput(
    val date: String? = null,
    val slot: MealSlot? = null,
    val source: FoodSource? = null,
    val name: String? = null,
    val amount: Double? = null,
    val unit: FoodUnit? = null,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    /** ADR 0022 F27: with `kcal` the five values are sent together (a PATCH with kcal replaces all five; absent = none). */
    val alcoholG: Double? = null,
    val productCode: String? = null,
    /** ADR 0022 F28.3: with `source` OWN, the own product to log (the server computes the nutrition from it). */
    val ownProductId: Long? = null,
    /** A Mealie recipe id is text ("r-pasta"), not a number. */
    val recipeId: String? = null,
    val plannedMealId: Long? = null,
    val servings: Double? = null,
    /** ADR 0022 F15.6: with `source` PLANNED, the fixed meal to log (the server sums its items; client values are ignored). */
    val fixedMealId: String? = null,
    /** ADR 0030: with `source` ESTIMATE or OFF, a count of a portion (the server computes `amount` = count x grams); a PATCH may send `count` alone. */
    val portion: FoodPortion? = null,
    val count: Double? = null,
    /**
     * ADR 0041 V8: sent by the estimate confirm step only (source ESTIMATE), for [amount]; every other POST and every PATCH leaves it null (the server
     * ignores a PATCH body's micros and scales the stored ones itself).
     */
    val micros: Map<String, Double>? = null,
    /**
     * ADR 0042 section 6: the estimate confirm POST sends `{group, source}`; a PATCH sends `{group}` (`{group: null}` clears). Null = not sent. The
     * senders are A1b; the field is here so the ADR's request fixtures decode strictly.
     */
    val nova: NovaDto? = null,
)

/** ADR 0022 F20: `POST /api/food/days/{date}/copy`. */
@Serializable
data class FoodCopyInput(val from: String, val slot: MealSlot)

/** ADR 0022 F20: the 201 answer, the created entries in order. */
@Serializable
data class FoodCopyResponse(val entries: List<FoodEntry> = emptyList())

/** PATCH of a GARMIN item: only `hidden` (ADR 0022 section 7). */
@Serializable
data class FoodHiddenInput(val hidden: Boolean)

@Serializable
data class FoodDayInput(val incomplete: Boolean)

/** ADR 0022 F38: the other statement of `PUT /api/food/days/{date}`; the body holds exactly one of the two keys, never both, also not as null. */
@Serializable
data class FoodDayCompleteInput(val complete: Boolean)

/** ADR 0022 F35: `PUT /api/food/days/{date}/skips` of a plan meal; exactly one id is sent (the other key is absent, not null). */
@Serializable
data class FoodPlannedSkipInput(val plannedMealId: Long, val skipped: Boolean)

/** ADR 0022 F35: the same PUT for a fixed meal. */
@Serializable
data class FoodFixedSkipInput(val fixedMealId: String, val skipped: Boolean)

/** ADR 0029 section 5: `photo {mimeType: "image/jpeg"|"image/png", data: base64}` of `POST /api/food/estimate` and `POST /api/coach/messages`. */
@Serializable
data class PhotoInput(val mimeType: String, val data: String)

/** `POST /api/food/estimate`: `text` may be empty only with a `photo` (ADR 0029 section 5); a null `photo` is left out of the body. */
@Serializable
data class EstimateInput(val text: String, val language: String, val photo: PhotoInput? = null)

/** `POST /api/food/entries/{id}/estimate-macros` body (ADR 0022 F32.2). */
@Serializable
data class MacroEstimateInput(val language: String)

/**
 * The answer of F32.2: the entry's four macros after the fill (a field not in [filled] is the entry's own value, possibly null);
 * [filled] names what the coach supplied (`proteinG`, `carbsG`, `fatG`, `alcoholG`; a name this app does not know is ignored).
 */
@Serializable
data class MacroEstimate(
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val alcoholG: Double? = null,
    val filled: List<String> = emptyList(),
)

/**
 * `POST /api/food/estimate-macros` body (ADR 0022 F34.2): one item of a fixed meal as the editor holds it. Null macros are sent as null
 * (the server reads an absent key as null too); the answer is a [MacroEstimate].
 */
@Serializable
data class ItemMacroEstimateInput(val language: String, val item: FixedMealItem)

/** ADR 0029 section 5: the Open Food Facts product an item came from (a photo of a jar or a pack). */
@Serializable
data class EstimateProduct(val code: String = "", val name: String? = null, val brand: String? = null)

@Serializable
data class EstimateItem(
    val name: String = "",
    val amount: Double = 1.0,
    val unit: FoodUnit = FoodUnit.SERVING,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val alcoholG: Double? = null,
    /** ADR 0029 section 5: set when the item came from Open Food Facts; null for the model's own estimate. */
    val product: EstimateProduct? = null,
    /** ADR 0030: the natural portion of the item and how many (amount = count x grams); both null for a plain item. */
    val portion: FoodPortion? = null,
    val count: Double? = null,
    /** ADR 0041: fibre, vitamins and minerals for exactly [amount] (known values only); null = none known. Unknown ids are kept and never shown. */
    val micros: Map<String, Double>? = null,
    /** ADR 0042: OFF's group for a product item, else the model's (ESTIMATE); null = unknown. */
    val nova: NovaDto? = null,
    /** ADR 0029 P6: what the person can choose instead, whole items for the same amount: products, then the model's own estimate ([product] null). Empty = no choice. */
    val options: List<EstimateItem> = emptyList(),
    /** ADR 0029 P7: a product was named but Open Food Facts gave no answer; absent otherwise and on an older server. */
    val lookupFailed: Boolean = false,
)

/** [assumption]: the model's one clause (at most 160 characters), e.g. "ongeveer 1 bord, ~450 g"; null when it said none. */
@Serializable
data class EstimateResponse(val items: List<EstimateItem> = emptyList(), val dropped: Int = 0, val assumption: String? = null, val droppedNames: List<String> = emptyList())

@Serializable
data class TargetHistoryDay(
    val date: String,
    val intakeKcal: Double? = null,
    val complete: Boolean = false,
    val weightAvg7Kg: Double? = null,
    val expenditureKcal: Double? = null,
    val source: TargetSource = TargetSource.UNKNOWN,
    val targetKcal: Double? = null,
    /** ADR 0022 F22: the day's carb target in grams while the guide is on; null otherwise. */
    val carbTargetG: Double? = null,
    /**
     * ADR 0022 F37 (additive; an older server leaves them out, which reads as null): Garmin's burned kcal of the day, split in resting and
     * active, and the server's difference eaten minus burned (negative = ate less). Whole numbers; the app never computes a difference.
     */
    val burnedKcal: Double? = null,
    val burnedRestingKcal: Double? = null,
    val burnedActiveKcal: Double? = null,
    val balanceKcal: Double? = null,
    /**
     * ADR 0022 F38 (additive): why the day is or is not complete. null (no intake, or an older server that leaves it out) and UNKNOWN (a code
     * this app does not know) give no reason line and no button.
     */
    val logStatus: LogStatus? = null,
)

/** ADR 0022 F38: CONFIRMED (said complete), MARKED (said incomplete), ENOUGH or LOW (the server's guess). */
@Serializable(with = LogStatus.S::class)
enum class LogStatus { CONFIRMED, MARKED, ENOUGH, LOW, UNKNOWN; object S : LenientEnumSerializer<LogStatus>("LogStatus", entries, UNKNOWN) }

/** ADR 0022 F37: one ISO week of the history; [from] is its Monday, [meanBalanceKcal] null under 4 [countedDays]. */
@Serializable
data class TargetHistoryWeek(val from: String, val countedDays: Int = 0, val meanBalanceKcal: Double? = null)

/** [weeks]: oldest first; absent (an older server) or empty = no "Gegeten en verbrand" (ADR 0022 F37). */
@Serializable
data class TargetHistory(val days: List<TargetHistoryDay> = emptyList(), val weeks: List<TargetHistoryWeek> = emptyList())

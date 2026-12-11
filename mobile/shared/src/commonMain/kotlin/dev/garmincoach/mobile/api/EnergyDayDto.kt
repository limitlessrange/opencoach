package dev.garmincoach.mobile.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

// Mirrors of ADR 0034 section 9 "The day", "Log and check" and "Insights" (batch E11b, native parity with the web's E8b and E10). Same rules as
// Dto.kt: unknown fields are ignored, an unknown code decodes to UNKNOWN (each enum names the safe reading), nullable = the API may send null,
// a default = the field may be absent (CONSENT_MISSING sends only date, state and consentVersion; an older server lacks `effect` and
// `firstOwnAt`). The backend sends codes only; the words are in EnergyDict. Health data: the toString of the day is redacted.

/** The first state that matches (section 6.3). UNKNOWN is an invalid answer: the screen says it could not load. */
@Serializable(with = EnergyState.S::class)
enum class EnergyState { CONSENT_MISSING, NO_GARMIN, NO_DATA_YET, OK, UNKNOWN; object S : LenientEnumSerializer<EnergyState>("EnergyState", entries, UNKNOWN) }

/** `BELOW | WITHIN | ABOVE` against the person's own normal. UNKNOWN reads as "no word". */
@Serializable(with = EnergyComparison.S::class)
enum class EnergyComparison { BELOW, WITHIN, ABOVE, UNKNOWN; object S : LenientEnumSerializer<EnergyComparison>("EnergyComparison", entries, UNKNOWN) }

/** The six fixed categories in the grid's order (section 4.3). UNKNOWN: a moment with no category and no own category is left out. */
@Serializable(with = EnergyCategory.S::class)
enum class EnergyCategory { VISIT, GROCERIES, THERAPY, NAP, REST, SCREEN, UNKNOWN; object S : LenientEnumSerializer<EnergyCategory>("EnergyCategory", entries, UNKNOWN) }

/** The twelve pictures of an own category (section 4.4). UNKNOWN draws STAR. */
@Serializable(with = EnergyIcon.S::class)
enum class EnergyIcon { WALK, HOUSE, CAR, PEOPLE, PHONE, BOOK, MUSIC, PLANT, FOOD, SPORT, CALENDAR, STAR, UNKNOWN; object S : LenientEnumSerializer<EnergyIcon>("EnergyIcon", entries, UNKNOWN) }

@Serializable(with = CurveSource.S::class)
enum class CurveSource { GARMIN, MIXED, UNKNOWN; object S : LenientEnumSerializer<CurveSource>("CurveSource", entries, UNKNOWN) }

@Serializable
data class EnergyNow(val level: Int, val at: String, val ageMinutes: Int, val stale: Boolean = false)

@Serializable
data class EnergyUsual(val low: Int? = null, val high: Int? = null, val days: Int = 0, val valid: Boolean = false, val comparison: EnergyComparison? = null)

@Serializable
data class EnergyWake(val level: Int, val usualMean: Double? = null, val days: Int = 0, val comparison: EnergyComparison? = null)

@Serializable
data class EnergyLowest(val level: Int, val at: String)

@Serializable
data class EnergyPoint(val at: String, val level: Int)

/** `firstOwnAt` (D13): the first own sample of the line; null for GARMIN or with no own point; [NOT_SAID] when the server did not send it (an older one). */
@Serializable
data class EnergyCurve(val source: CurveSource? = null, val points: List<EnergyPoint> = emptyList(), val firstOwnAt: String? = NOT_SAID) {
    /** False for an older server: nothing over an hour is connected then. */
    val firstOwnSaid: Boolean get() = firstOwnAt != NOT_SAID

    companion object {
        /** Not an instant: the default of an absent `firstOwnAt` (a present null stays null). */
        const val NOT_SAID = "not-said"
    }
}

/** A moment's effect on the curve (section 10.3): `usualDelta` and `extra` are null without 7 usual days. */
@Serializable
data class EnergyMomentEffect(val before: Int, val after: Int, val delta: Int, val usualDelta: Int? = null, val extra: Int? = null)

/** What the day says about a moment's effect: not known (just logged, an older server), too few readings (null), or the numbers. */
sealed interface MomentEffect {
    data object Unknown : MomentEffect
    data object TooFew : MomentEffect
    data class Known(val effect: EnergyMomentEffect) : MomentEffect
}

/** One logged moment of the day. `effect` absent = [MomentEffect.Unknown]; present null = [MomentEffect.TooFew]. Exactly one of the two categories is set. */
@Serializable
data class EnergyMoment(
    val id: String,
    val category: EnergyCategory? = null,
    val ownCategory: Int? = null,
    val at: String,
    val minutes: Int? = null,
    @SerialName("effect") val effectRaw: JsonElement? = NOT_SAID,
) {
    val effect: MomentEffect
        get() {
            val raw = effectRaw
            return when {
                raw === NOT_SAID -> MomentEffect.Unknown
                raw == null || raw is kotlinx.serialization.json.JsonNull -> MomentEffect.TooFew
                else -> runCatching { MomentEffect.Known(ApiJson.decodeFromJsonElement(EnergyMomentEffect.serializer(), raw)) }.getOrDefault(MomentEffect.Unknown)
            }
        }

    /** A moment the screen can name: a known fixed category or an own one. */
    val valid: Boolean get() = (category != null && category != EnergyCategory.UNKNOWN) || ownCategory != null

    companion object {
        /** The default of an absent `effect` (compared by identity). */
        val NOT_SAID: JsonElement = JsonArray(emptyList())
    }
}

/** The 200 body of a moment's PUT: the moment and the sync-zone date it belongs to. */
@Serializable
data class EnergyMomentSaved(
    val id: String,
    val category: EnergyCategory? = null,
    val ownCategory: Int? = null,
    val at: String,
    val minutes: Int? = null,
    val date: String,
) {
    fun moment(): EnergyMoment = EnergyMoment(id, category, ownCategory, at, minutes)
}

/** The body of a moment's PUT (all four keys always sent, nulls included, as the web does). */
@Serializable
data class EnergyMomentInput(val category: EnergyCategory?, val ownCategory: Int?, val at: String, val minutes: Int?)

@Serializable
data class EnergyOwnCategory(val id: Int, val name: String, val icon: EnergyIcon = EnergyIcon.STAR)

@Serializable
data class EnergyOwnRef(val id: Int, val name: String, val icon: EnergyIcon = EnergyIcon.STAR, val archived: Boolean = false)

/** `GET /api/energy/categories` (needs no consent): the active own categories, oldest first, and the limit. */
@Serializable
data class EnergyCategories(val fixed: List<EnergyCategory> = emptyList(), val own: List<EnergyOwnCategory> = emptyList(), val ownMax: Int = 5)

/** `POST /api/energy/categories`. */
@Serializable
data class EnergyCategoryInput(val name: String, val icon: EnergyIcon)

@Serializable
data class EnergyGarminEvent(val type: String, val start: String, val end: String, val impact: Int? = null)

/** 1 Niet moe ... 5 Uitgeput: higher = more tired. */
@Serializable
data class EnergyCheck(val level: Int, val overLimit: Boolean? = null, val answeredAt: String = "")

/** The three parts of the daily check, in screen order (ADR 0035 section 1.1). UNKNOWN: a `batteries` object with a part like that draws no card. */
@Serializable(with = BatteryPart.S::class)
enum class BatteryPart { BODY, FEELING, MIND, UNKNOWN; object S : LenientEnumSerializer<BatteryPart>("BatteryPart", entries, UNKNOWN) }

/** One statement of the date (ADR 0035 section 5.3): `key` is stable; `answer` 0-4 or null (not answered). The server sends the date's nine in screen order. */
@Serializable
data class BatteryItem(val key: String, val battery: BatteryPart = BatteryPart.UNKNOWN, val anchor: Boolean = false, val answer: Int?)

/** A part's score 0-100 (a self-rating), null with fewer than two answers. */
@Serializable
data class BatteryScores(@SerialName("BODY") val body: Int? = null, @SerialName("FEELING") val feeling: Int? = null, @SerialName("MIND") val mind: Int? = null) {
    fun of(part: BatteryPart): Int? = when (part) {
        BatteryPart.BODY -> body
        BatteryPart.FEELING -> feeling
        BatteryPart.MIND -> mind
        BatteryPart.UNKNOWN -> null
    }
}

/**
 * `batteries` of the day and the 200 body of its PUT (ADR 0035 section 5.3). The client never computes the daily mix: [items] are the date's
 * statements in screen order. Health data: the toString is redacted.
 */
@Serializable
data class Batteries(
    val editable: Boolean,
    val items: List<BatteryItem>,
    val scores: BatteryScores,
    val overLimit: Boolean? = null,
    val answered: Int = 0,
    val total: Int = 10,
    val complete: Boolean,
    val updatedAt: String? = null,
) {
    /** The contract check of the web's `parseBatteries`: items present, every part known, every answer 0-4 or null. */
    val valid: Boolean get() = items.isNotEmpty() && items.all { it.battery != BatteryPart.UNKNOWN && (it.answer == null || it.answer in 0..4) }

    override fun toString(): String = "Batteries(redacted)"
}

/**
 * The day's `batteries`: an object that breaks the contract (or is not an object) reads as null, so the card is not drawn and the rest of the day
 * still shows (the web does the same). An absent key (an older server) is null by the property's default.
 */
object LenientBatteries : KSerializer<Batteries?> {
    private val inner = JsonElement.serializer()
    override val descriptor: SerialDescriptor = inner.descriptor
    override fun deserialize(decoder: Decoder): Batteries? {
        val element = decoder.decodeSerializableValue(inner)
        if (element !is JsonObject) return null
        return runCatching { ApiJson.decodeFromJsonElement(Batteries.serializer(), element) }.getOrNull()?.takeIf { it.valid }
    }
    override fun serialize(encoder: Encoder, value: Batteries?) {
        if (value == null) encoder.encodeSerializableValue(inner, JsonNull) else encoder.encodeSerializableValue(Batteries.serializer(), value)
    }
}

/**
 * The body of `PUT /api/energy/batteries/{date}`: an absent key keeps what is stored. The client sends one key per tap ([answers] with the one
 * statement, or [overLimit]); `null` would clear, which the app never sends.
 */
data class BatteriesWrite(val answers: Map<String, Int>? = null, val overLimit: Boolean? = null)

@Serializable
data class EnergyRows(
    val sleepMinutes: Int? = null,
    val sleep: EnergyComparison? = null,
    val restingHr: Int? = null,
    val restingHrCmp: EnergyComparison? = null,
    val hrv: Int? = null,
    val hrvCmp: EnergyComparison? = null,
    val stressAvg: Int? = null,
    val stress: EnergyComparison? = null,
)

@Serializable(with = OutlookState.S::class)
enum class OutlookState { WAITING, LEARNING, READY, UNKNOWN; object S : LenientEnumSerializer<OutlookState>("OutlookState", entries, UNKNOWN) }

@Serializable(with = OutlookLevel.S::class)
enum class OutlookLevel { LOWER, USUAL, HIGHER, UNKNOWN; object S : LenientEnumSerializer<OutlookLevel>("OutlookLevel", entries, UNKNOWN) }

@Serializable(with = OutlookSignalKey.S::class)
enum class OutlookSignalKey { SLEEP, HRV, RESTING_HR, BODY_BATTERY_AT_WAKE, UNKNOWN; object S : LenientEnumSerializer<OutlookSignalKey>("OutlookSignalKey", entries, UNKNOWN) }

@Serializable
data class OutlookSignal(val key: OutlookSignalKey, val cmp: EnergyComparison? = null, val excluded: Boolean = false)

@Serializable
data class OutlookLikeToday(val days: Int, val lowestMedian: Int, val lowestAtMedian: String)

/** The morning outlook (section 10.1): three words and no score; `level` only when READY. */
@Serializable
data class EnergyOutlook(
    val state: OutlookState,
    val level: OutlookLevel? = null,
    val signals: List<OutlookSignal> = emptyList(),
    val likeToday: OutlookLikeToday? = null,
    val learningDays: Int? = null,
)

/** `GET /api/energy/day`. Health data: never logged. */
@Serializable
data class EnergyDay(
    val date: String,
    val state: EnergyState,
    val consentVersion: String = "",
    val threshold: Int = 25,
    val now: EnergyNow? = null,
    val usual: EnergyUsual? = null,
    val wake: EnergyWake? = null,
    val lowest: EnergyLowest? = null,
    val curve: EnergyCurve = EnergyCurve(),
    val moments: List<EnergyMoment> = emptyList(),
    val ownCategories: List<EnergyOwnRef> = emptyList(),
    val garminEvents: List<EnergyGarminEvent> = emptyList(),
    val check: EnergyCheck? = null,
    val rows: EnergyRows? = null,
    val heartRateMedication: Boolean? = null,
    val greyed: List<String> = emptyList(),
    val outlook: EnergyOutlook? = null,
    /** The daily check of the date (ADR 0035): null = no card (an old day with only the old answer, an older server, a broken object). */
    @Serializable(with = LenientBatteries::class) val batteries: Batteries? = null,
) {
    override fun toString(): String = "EnergyDay(redacted)"
}

// ---- "Wat je ziet in je gegevens" (section 10.2) ----

@Serializable(with = PatternsState.S::class)
enum class PatternsState { OK, CONSENT_MISSING, UNKNOWN; object S : LenientEnumSerializer<PatternsState>("PatternsState", entries, UNKNOWN) }

@Serializable(with = ItemKind.S::class)
enum class ItemKind { CATEGORY, OWN, JOURNAL, GARMIN, UNKNOWN; object S : LenientEnumSerializer<ItemKind>("ItemKind", entries, UNKNOWN) }

@Serializable(with = EnergyMetric.S::class)
enum class EnergyMetric {
    BODY_NEXT, FEELING_NEXT, MIND_NEXT, BB_WAKE_NEXT, OVER_LIMIT_NEXT, FATIGUE_NEXT, LOWEST_SAME, BODY_SAME, FEELING_SAME, MIND_SAME, FATIGUE_SAME, UNKNOWN;
    object S : LenientEnumSerializer<EnergyMetric>("EnergyMetric", entries, UNKNOWN) }

@Serializable(with = CardStrength.S::class)
enum class CardStrength { CLEAR, SMALL, UNKNOWN; object S : LenientEnumSerializer<CardStrength>("CardStrength", entries, UNKNOWN) }

/** What a card, a progress line or a moment effect is about: `code` is the fixed category, the journal item or the Garmin item; `name` the own category's name. */
@Serializable
data class EnergyItem(val kind: ItemKind, val code: String? = null, val ownCategory: Int? = null, val name: String? = null)

@Serializable
data class EnergyHeadline(val metric: EnergyMetric, val delta: Double = 0.0, val effectSd: Double = 0.0, val valence: Valence = Valence.UNKNOWN)

@Serializable
data class EnergyPatternCard(
    val item: EnergyItem,
    val status: String = "",
    val strength: CardStrength = CardStrength.UNKNOWN,
    val headline: EnergyHeadline,
    val sampleSize: Int = 0,
    val withDays: Int = 0,
    val withoutDays: Int = 0,
)

@Serializable
data class EnergyProgress(val item: EnergyItem, val sampleSize: Int = 0)

@Serializable
data class EnergyItemEffect(val item: EnergyItem, val extraMean: Int, val n: Int)

/** `GET /api/energy/patterns`. */
@Serializable
data class EnergyPatterns(
    val state: PatternsState,
    val loggingDays: Int = 0,
    val since: String? = null,
    val cards: List<EnergyPatternCard> = emptyList(),
    val progress: List<EnergyProgress> = emptyList(),
    val momentEffects: List<EnergyItemEffect> = emptyList(),
) {
    override fun toString(): String = "EnergyPatterns(redacted)"
}

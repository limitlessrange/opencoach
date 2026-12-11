package dev.garmincoach.mobile.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.enums.EnumEntries

/**
 * Closed code sets of the REST contract (ADRs 0004-0011). The API may add a code later; an unknown one decodes to
 * `UNKNOWN` instead of failing the whole response, and the UI renders nothing for it (as the web does).
 * Garmin's open sets (typeKey, sleep qualifier, HRV status, training effect label) stay plain strings.
 */
abstract class LenientEnumSerializer<E : Enum<E>>(name: String, private val entries: EnumEntries<E>, private val unknown: E) : KSerializer<E> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("dev.garmincoach.mobile.api.$name", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): E {
        val code = decoder.decodeString()
        return entries.firstOrNull { it.name == code } ?: unknown
    }
    override fun serialize(encoder: Encoder, value: E) = encoder.encodeString(value.name)
}

@Serializable(with = CallLevel.S::class)
enum class CallLevel { GO, NORMAL, EASY, REST, UNKNOWN; object S : LenientEnumSerializer<CallLevel>("CallLevel", entries, UNKNOWN) }

@Serializable(with = CallReasonCode.S::class)
enum class CallReasonCode {
    SIGN_WORSE, COMPLAINT, LOAD_HIGH, ENERGY_LOW, HARD_YESTERDAY, READINESS, ALL_IN_LINE, REST_PAID_OFF, WEEK_CAREFUL, WEEK_FITTER, UNKNOWN;
    object S : LenientEnumSerializer<CallReasonCode>("CallReasonCode", entries, UNKNOWN)
}

@Serializable(with = ReasonEffect.S::class)
enum class ReasonEffect { LIMITS, SUPPORTS, UNKNOWN; object S : LenientEnumSerializer<ReasonEffect>("ReasonEffect", entries, UNKNOWN) }

@Serializable(with = DataStatus.S::class)
enum class DataStatus { OK, INSUFFICIENT_DATA, NOT_ENOUGH_DATA, NOT_YET, UNKNOWN; object S : LenientEnumSerializer<DataStatus>("DataStatus", entries, UNKNOWN) }

@Serializable(with = ReadinessBand.S::class)
enum class ReadinessBand { READY, MODERATE, TAKE_IT_EASY, UNKNOWN; object S : LenientEnumSerializer<ReadinessBand>("ReadinessBand", entries, UNKNOWN) }

@Serializable(with = FactorKey.S::class)
enum class FactorKey { SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD, UNKNOWN; object S : LenientEnumSerializer<FactorKey>("FactorKey", entries, UNKNOWN) }

@Serializable(with = FactorStatus.S::class)
enum class FactorStatus { OK, MISSING, UNKNOWN; object S : LenientEnumSerializer<FactorStatus>("FactorStatus", entries, UNKNOWN) }

@Serializable(with = MissingReason.S::class)
enum class MissingReason { NO_DATA, BASELINE_NOT_READY, NOT_ENOUGH_HISTORY, UNKNOWN; object S : LenientEnumSerializer<MissingReason>("MissingReason", entries, UNKNOWN) }

@Serializable(with = RangeStatus.S::class)
enum class RangeStatus { IN_RANGE, BELOW, ABOVE, WARMING_UP, NO_DATA, UNKNOWN; object S : LenientEnumSerializer<RangeStatus>("RangeStatus", entries, UNKNOWN) }

@Serializable(with = RangeSource.S::class)
enum class RangeSource { SD28, GARMIN_BALANCED, SAFE_RANGE, UNKNOWN; object S : LenientEnumSerializer<RangeSource>("RangeSource", entries, UNKNOWN) }

@Serializable(with = MetricUnit.S::class)
enum class MetricUnit {
    score, ms, bpm, level, ratio, seconds, steps, minutes, UNKNOWN;
    object S : LenientEnumSerializer<MetricUnit>("MetricUnit", entries, UNKNOWN)
}

@Serializable(with = TrendMetric.S::class)
enum class TrendMetric {
    RESTING_HR, HRV, SLEEP_SCORE, SLEEP_DURATION, BODY_BATTERY_AT_WAKE, UNKNOWN;
    object S : LenientEnumSerializer<TrendMetric>("TrendMetric", entries, UNKNOWN)
}

@Serializable(with = TrendDirection.S::class)
enum class TrendDirection { UP, DOWN, STABLE, UNKNOWN; object S : LenientEnumSerializer<TrendDirection>("TrendDirection", entries, UNKNOWN) }

/** EffectMetric plus the journal's same-day metrics (ADR 0010): one enum, the journal uses all seven. */
@Serializable(with = EffectMetric.S::class)
enum class EffectMetric {
    HRV, RESTING_HR, SLEEP_SCORE, SLEEP_DURATION, BODY_BATTERY_AT_WAKE, DAY_STRESS, DAY_RECHARGE, UNKNOWN;
    object S : LenientEnumSerializer<EffectMetric>("EffectMetric", entries, UNKNOWN)
}

@Serializable(with = SignVerdict.S::class)
enum class SignVerdict { BETTER, WORSE, IN_LINE, NO_DATA, UNKNOWN; object S : LenientEnumSerializer<SignVerdict>("SignVerdict", entries, UNKNOWN) }

@Serializable(with = InsightKind.S::class)
enum class InsightKind { TYPE, RECOVERY, TIME_OF_DAY, BACK_TO_BACK, UNKNOWN; object S : LenientEnumSerializer<InsightKind>("InsightKind", entries, UNKNOWN) }

@Serializable(with = InsightStrength.S::class)
enum class InsightStrength { CLEAR, SMALL, UNKNOWN; object S : LenientEnumSerializer<InsightStrength>("InsightStrength", entries, UNKNOWN) }

@Serializable(with = Valence.S::class)
enum class Valence { BETTER, WORSE, UNKNOWN; object S : LenientEnumSerializer<Valence>("Valence", entries, UNKNOWN) }

@Serializable(with = RecoveredBy.S::class)
enum class RecoveredBy { MORNING_1, MORNING_2, NOT_WITHIN_2, UNKNOWN; object S : LenientEnumSerializer<RecoveredBy>("RecoveredBy", entries, UNKNOWN) }

@Serializable(with = InsightGroupKey.S::class)
enum class InsightGroupKey {
    ALL, MORNING_1, MORNING_2, MORNING, EVENING, BACK_TO_BACK, SINGLE, WITH, WITHOUT, UNKNOWN;
    object S : LenientEnumSerializer<InsightGroupKey>("InsightGroupKey", entries, UNKNOWN)
}

@Serializable(with = Agreement.S::class)
enum class Agreement { SAME, YOU_HIGHER, YOU_LOWER, UNKNOWN; object S : LenientEnumSerializer<Agreement>("Agreement", entries, UNKNOWN) }

@Serializable(with = BodyKind.S::class)
enum class BodyKind { STIFF, SORE, PAIN, UNKNOWN; object S : LenientEnumSerializer<BodyKind>("BodyKind", entries, UNKNOWN) }

@Serializable(with = BodySeverity.S::class)
enum class BodySeverity { MILD, MODERATE, BAD, UNKNOWN; object S : LenientEnumSerializer<BodySeverity>("BodySeverity", entries, UNKNOWN) }

/** BodyTrend (BETTER, SAME, WORSE) and BodyAnswer (plus GONE) share one set. */
@Serializable(with = BodyAnswer.S::class)
enum class BodyAnswer { BETTER, SAME, WORSE, GONE, UNKNOWN; object S : LenientEnumSerializer<BodyAnswer>("BodyAnswer", entries, UNKNOWN) }

@Serializable(with = BodyFlag.S::class)
enum class BodyFlag { BAD_PAIN, PERSISTENT, WORSENING, UNKNOWN; object S : LenientEnumSerializer<BodyFlag>("BodyFlag", entries, UNKNOWN) }

@Serializable(with = EntrySource.S::class)
enum class EntrySource { USER, CHECKIN, AUTO, TAGGED, AUTO_CONFIRMED, UNKNOWN; object S : LenientEnumSerializer<EntrySource>("EntrySource", entries, UNKNOWN) }

@Serializable(with = PatternDirection.S::class)
enum class PatternDirection { WORSE, BETTER, NO_PATTERN, UNKNOWN; object S : LenientEnumSerializer<PatternDirection>("PatternDirection", entries, UNKNOWN) }

@Serializable(with = JournalItem.S::class)
enum class JournalItem {
    SPORTS_MASSAGE, SAUNA, STRETCHING, PHYSIO, FOAM_ROLLING, COLD_EXPOSURE,
    ALCOHOL, LATE_CAFFEINE, LATE_MEAL, SCREEN_IN_BED,
    STRESSFUL_DAY, TRAVEL, ILL,
    UNKNOWN;
    object S : LenientEnumSerializer<JournalItem>("JournalItem", entries, UNKNOWN)

    companion object {
        /** Catalogue order (docs/adr/0010-journal-items.json), the order the web shows the chips in. */
        val catalogue: List<JournalItem> = entries.filter { it != UNKNOWN }
    }
}

@Serializable(with = MomentKind.S::class)
enum class MomentKind { RELAXED, STRESSFUL, UNKNOWN; object S : LenientEnumSerializer<MomentKind>("MomentKind", entries, UNKNOWN) }

@Serializable(with = MomentEventType.S::class)
enum class MomentEventType { RECOVERY, NAP, STRESS, UNKNOWN; object S : LenientEnumSerializer<MomentEventType>("MomentEventType", entries, UNKNOWN) }

enum class JournalDayKey(val path: String) { TODAY("today"), YESTERDAY("yesterday") }

enum class DismissReason { NAP, OTHER }

// ---- Strength progression coach (ADR 0015 section 5) ----

@Serializable(with = AdviceKind.S::class)
enum class AdviceKind { UPDATE_WORKOUT, ADD_WEIGHT, HOLD, UNKNOWN; object S : LenientEnumSerializer<AdviceKind>("AdviceKind", entries, UNKNOWN) }

@Serializable(with = AdviceReason.S::class)
enum class AdviceReason { TARGET_REACHED, LIFTED_HEAVIER, PART_PAIN, PART_SORE, WEEK_CAREFUL, UNKNOWN; object S : LenientEnumSerializer<AdviceReason>("AdviceReason", entries, UNKNOWN) }

@Serializable(with = StrengthTrend.S::class)
enum class StrengthTrend { UP, FLAT, DOWN, NOT_ENOUGH, UNKNOWN; object S : LenientEnumSerializer<StrengthTrend>("StrengthTrend", entries, UNKNOWN) }

@Serializable(with = SettingsSource.S::class)
enum class SettingsSource { SAVED, WORKOUT, DEFAULT, UNKNOWN; object S : LenientEnumSerializer<SettingsSource>("SettingsSource", entries, UNKNOWN) }

// ---- Pain-aware coach (ADR 0016 section 5) ----

/** What a spot asks for: STRETCH (rek en beweeg), GENTLE (rustig bewegen), REST (laat rusten). */
@Serializable(with = SuggestionMode.S::class)
enum class SuggestionMode { STRETCH, GENTLE, REST, UNKNOWN; object S : LenientEnumSerializer<SuggestionMode>("SuggestionMode", entries, UNKNOWN) }

/** An exercise's job for the spot: Rekken, Losmaken, Kracht. */
@Serializable(with = ExerciseRole.S::class)
enum class ExerciseRole { STRETCH, MOBILITY, STRENGTH, UNKNOWN; object S : LenientEnumSerializer<ExerciseRole>("ExerciseRole", entries, UNKNOWN) }

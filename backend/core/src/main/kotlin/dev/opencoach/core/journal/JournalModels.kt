package dev.opencoach.core.journal

import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.insights.CardStatus
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.insights.MetricEffect
import dev.opencoach.core.effect.Strength
import dev.opencoach.core.effect.Valence
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class JournalGroup { RECOVERY_CARE, LIFESTYLE, STRESS_MOOD }

/**
 * ADR 0010 section 1: the item catalogue in `docs/adr/0010-journal-items.json` order (= catalogue order of every list
 * in the API). A core test asserts ids, groups and [bodyParts] equal the JSON.
 */
enum class JournalItem(val group: JournalGroup, val bodyParts: Boolean) {
    SPORTS_MASSAGE(JournalGroup.RECOVERY_CARE, true),
    SAUNA(JournalGroup.RECOVERY_CARE, false),
    STRETCHING(JournalGroup.RECOVERY_CARE, true),
    PHYSIO(JournalGroup.RECOVERY_CARE, true),
    FOAM_ROLLING(JournalGroup.RECOVERY_CARE, true),
    COLD_EXPOSURE(JournalGroup.RECOVERY_CARE, false),
    ALCOHOL(JournalGroup.LIFESTYLE, false),
    LATE_CAFFEINE(JournalGroup.LIFESTYLE, false),
    LATE_MEAL(JournalGroup.LIFESTYLE, false),
    SCREEN_IN_BED(JournalGroup.LIFESTYLE, false),
    STRESSFUL_DAY(JournalGroup.STRESS_MOOD, false),
    TRAVEL(JournalGroup.STRESS_MOOD, false),
    ILL(JournalGroup.STRESS_MOOD, false),
}

enum class EntrySource { USER, AUTO_CONFIRMED }

/** One `journal_entry` row (ADR 0010 section 2). [parts] unique, in catalogue order; empty for non-body-part items. */
data class JournalEntry(
    val date: LocalDate,
    val item: JournalItem,
    val time: LocalTime?,
    val parts: List<BodyPart>,
    val source: EntrySource,
    val momentId: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

enum class MomentStatus { LABELLED, DISMISSED }

/** Why a moment was dismissed (`journal_moment.reason`). */
enum class DismissReason { NAP, OTHER }

/** One `journal_moment` row: a moment the user acted on. LABELLED has [item]; DISMISSED may have [reason]. */
data class MomentState(
    val id: String,
    val date: LocalDate,
    val status: MomentStatus,
    val item: JournalItem?,
    val reason: DismissReason?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

enum class MomentKind { RELAXED, STRESSFUL }

/** ADR 0010 section 5, `heartRate` of a moment: [mean] integer bpm, [usual] and [delta] 1 decimal. */
data class HeartRateContext(val mean: Int, val usual: Double, val delta: Double)

/** An OPEN moment (ADR 0010 section 5). [start] and [end] are local to the sync zone. */
data class Moment(
    val id: String,
    val date: LocalDate,
    val kind: MomentKind,
    /** RECOVERY, NAP or STRESS. */
    val eventType: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val durationMinutes: Int,
    val bodyBatteryImpact: Int,
    val heartRate: HeartRateContext?,
    val labelOptions: List<JournalItem>,
)

data class JournalDay(val date: LocalDate, val entries: List<JournalEntry>)

/** `GET /api/journal` (ADR 0010 section 7). [moments] newest first. */
data class Journal(val today: JournalDay, val yesterday: JournalDay, val moments: List<Moment>)

/** `day` path segment of the write endpoints. */
enum class JournalDayRef { TODAY, YESTERDAY }

/** 400 INVALID_JOURNAL_ENTRY (every check of ADR 0010 section 7). */
class InvalidJournalEntryException(message: String) : RuntimeException(message)

/** 404 NO_JOURNAL_ENTRY. */
class NoJournalEntryException(message: String) : RuntimeException(message)

/** 404 NO_MOMENT. */
class NoMomentException(message: String) : RuntimeException(message)

/** ADR 0010 section 3 metrics, in output order: the five next-morning metrics, then two same-day ones. */
enum class JournalMetric(val betterWhenUp: Boolean, val fallbackMargin: Double, val sameDay: Boolean, val effectMetric: EffectMetric?) {
    HRV(EffectMetric.HRV),
    RESTING_HR(EffectMetric.RESTING_HR),
    SLEEP_SCORE(EffectMetric.SLEEP_SCORE),
    SLEEP_DURATION(EffectMetric.SLEEP_DURATION),
    BODY_BATTERY_AT_WAKE(EffectMetric.BODY_BATTERY_AT_WAKE),
    DAY_STRESS(false, 3.0, true, null),
    DAY_RECHARGE(true, 5.0, true, null);

    constructor(m: EffectMetric) : this(m.betterWhenUp, m.fallbackMargin, false, m)
}

enum class JournalGroupKey { WITH, WITHOUT }

/** [delta], [effectSd] rounded to 1 decimal; null with [sameDirection] when [sampleSize] < 5. */
data class JournalMetricEffect(
    val metric: JournalMetric,
    val sampleSize: Int,
    val delta: Double?,
    val effectSd: Double?,
    val sameDirection: Int?,
)

data class JournalEffectGroup(val key: JournalGroupKey, val dayCount: Int, val effects: List<JournalMetricEffect>)

data class JournalHeadline(val metric: JournalMetric, val delta: Double, val effectSd: Double, val valence: Valence?)

/** ADR 0010 section 3. [status] reuses the ADR 0008 `CardStatus`. */
data class JournalCard(
    /** `"JOURNAL:<ITEM>"`. */
    val id: String,
    val item: JournalItem,
    val status: CardStatus,
    val strength: Strength?,
    val sampleSize: Int,
    val alsoWorkoutDays: Int,
    val headline: JournalHeadline?,
    /** Always [WITH, WITHOUT], 7 metrics each. */
    val groups: List<JournalEffectGroup>,
    /** WITH dates, newest first. */
    val days: List<LocalDate>,
    /** As on [dev.opencoach.core.insights.InsightCard]: only on a CLEAR card, when its headline metric falls on fixed weekdays. */
    val fixedDays: Boolean,
)

data class JournalInsights(val minDays: Int, val startedOn: LocalDate?, val cards: List<JournalCard>)

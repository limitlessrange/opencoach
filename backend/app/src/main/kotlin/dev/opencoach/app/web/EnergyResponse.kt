package dev.opencoach.app.web

import dev.opencoach.core.energy.Battery
import dev.opencoach.core.energy.BatteryDay
import dev.opencoach.core.energy.CategoriesView
import dev.opencoach.core.energy.ConsentView
import dev.opencoach.core.energy.DisplayView
import com.fasterxml.jackson.annotation.JsonInclude
import dev.opencoach.core.energy.EnergyDay
import dev.opencoach.core.energy.EnergyInsightRules
import dev.opencoach.core.energy.EnergyItem
import dev.opencoach.core.energy.ItemKind
import dev.opencoach.core.energy.EnergyMoment
import dev.opencoach.core.energy.EnergyPatternsResult
import dev.opencoach.core.energy.EnergySettingsView
import dev.opencoach.core.energy.FatigueCheck
import dev.opencoach.core.energy.MeasuredLinks
import dev.opencoach.core.energy.OwnCategory
import dev.opencoach.core.energy.StartScreen
import org.springframework.http.ResponseCookie
import java.time.Duration
import java.time.Instant

/** ADR 0034 section 9 `GET/PUT /api/display`: [startScreen] is the effective one (TODAY while Energie is off), [storedStartScreen] the stored one. */
data class DisplayResponse(
    val largeText: Boolean,
    val startScreen: String,
    val storedStartScreen: String,
    val colourMode: String,
    val accent: String,
)

fun DisplayView.toResponse() = DisplayResponse(largeText, startScreen.name, storedStartScreen.name, colourMode.name, accent.name)

/** ADR 0034 section 9 `GET/POST /api/energy/consent`. */
data class ConsentResponse(val version: String, val acceptedVersion: String?, val acceptedAt: Instant?)

fun ConsentView.toResponse() = ConsentResponse(version, acceptedVersion, acceptedAt)

/**
 * ADR 0034 section 9 `GET/PUT /api/energy/settings`. Health data (section 2.4): [toString] prints no value, so a log line of this object or an
 * exception message carrying it says nothing.
 */
data class EnergySettingsResponse(val heartRateMedication: Boolean?, val threshold: Int, val questions: Boolean, val exercises: Boolean) {
    override fun toString(): String = "EnergySettingsResponse(redacted)"
}

fun EnergySettingsView.toResponse() = EnergySettingsResponse(heartRateMedication, threshold, questions, exercises)

/** `energy` of `GET /api/functions` (ADR 0034 section 9): the switch, no reason, and the state of the stored consent `NONE | CURRENT | OUTDATED`. */
data class EnergyFunctionResponse(val on: Boolean, val why: WhyResponse?, val consent: String)

/**
 * The `gc-display` cookie (ADR 0034 sections 1.5 and 9), written by every successful `GET/PUT /api/display` and again by the calls that change the
 * effective start screen (`PUT /api/functions/energy`, `DELETE /api/energy`), in the same way as the client-written `gc-fn` (ADR 0033 E57): path `/`,
 * one year, `SameSite=Lax`, readable by the page's script (no `HttpOnly`, it holds nothing secret).
 *
 * **Value:** four characters. Character 1 is the large text (`1` on, `0` off), character 2 the EFFECTIVE start screen (`1` = ENERGY, `0` = TODAY),
 * character 3 the colour mode (`S` system, `D` dark, `L` light), character 4 the accent (`V` volt, `F` flare, `P` pulse). So `10DV` = large text,
 * opens on Vandaag, dark, volt; `00SV` = all defaults. A cookie value cannot hold `;` or `,`. A client treats any other value as `00SV`.
 */
object DisplayCookie {
    const val NAME = "gc-display"

    fun value(view: DisplayView): String =
        (if (view.largeText) "1" else "0") + (if (view.startScreen == StartScreen.ENERGY) "1" else "0") +
            view.colourMode.name.first() + view.accent.name.first()

    /** The `Set-Cookie` header value. */
    fun header(view: DisplayView): String = ResponseCookie.from(NAME, value(view))
        .path("/").maxAge(Duration.ofSeconds(31_536_000)).sameSite("Lax").httpOnly(false).build().toString()
}

/** One own category of `GET/POST/PUT /api/energy/categories` (ADR 0034 section 9). The name is health data (section 2.4): [toString] prints nothing of it. */
data class OwnCategoryResponse(val id: Long, val name: String, val icon: String) {
    override fun toString(): String = "OwnCategoryResponse(redacted)"
}

fun OwnCategory.toResponse() = OwnCategoryResponse(id, name, icon.name)

/** `GET /api/energy/categories`: the fixed categories in grid order, the active own ones oldest first, and the limit. */
data class CategoriesResponse(val fixed: List<String>, val own: List<OwnCategoryResponse>, val ownMax: Int) {
    override fun toString(): String = "CategoriesResponse(redacted)"
}

fun CategoriesView.toResponse() = CategoriesResponse(fixed.map { it.name }, own.map { it.toResponse() }, ownMax)

/** `PUT /api/energy/moments/{uuid}`: [date] is the sync-zone local date of [at]; [asked] = it answers a question (section 20.5). Redacted in [toString]. */
@Suppress("LongParameterList")
data class EnergyMomentResponse(
    val id: String,
    val category: String?,
    val ownCategory: Long?,
    val at: Instant,
    val minutes: Int?,
    val date: String,
    val asked: Boolean,
) {
    override fun toString(): String = "EnergyMomentResponse(redacted)"
}

fun EnergyMoment.toResponse() = EnergyMomentResponse(id.toString(), category?.name, ownCategory, at, minutes, localDate.toString(), asked)

/**
 * `GET /api/energy/day` (ADR 0034 section 9). [CONSENT_MISSING][EnergyDayConsentMissingResponse] carries only `date`, `state` and `consentVersion`; every
 * other state is [EnergyDayFullResponse]. Both are health data (section 2.4): [toString] prints no value.
 */
sealed interface EnergyDayResponse

data class EnergyDayConsentMissingResponse(val date: String, val state: String, val consentVersion: String) : EnergyDayResponse {
    override fun toString(): String = "EnergyDayConsentMissingResponse(redacted)"
}

data class EnergyNowResponse(val level: Int, val at: Instant, val ageMinutes: Long, val stale: Boolean)

data class EnergyUsualResponse(val low: Int?, val high: Int?, val days: Int, val valid: Boolean, val comparison: String?)

data class EnergyWakeResponse(val level: Int, val usualMean: Double?, val days: Int, val comparison: String?)

data class EnergyLowestResponse(val level: Int, val at: Instant)

data class EnergyCurvePointResponse(val at: Instant, val level: Int)

data class EnergyCurveResponse(val source: String?, val firstOwnAt: Instant?, val points: List<EnergyCurvePointResponse>)

/** Section 10.3. Null on the moment without a point on both sides; `usualDelta` and `extra` null without 7 usual days. Health data: redacted in [toString]. */
data class EnergyMomentEffectResponse(val before: Int, val after: Int, val delta: Int, val usualDelta: Int?, val extra: Int?) {
    override fun toString(): String = "EnergyMomentEffectResponse(redacted)"
}

data class EnergyDayMomentResponse(
    val id: String,
    val category: String?,
    val ownCategory: Long?,
    val at: Instant,
    val minutes: Int?,
    val effect: EnergyMomentEffectResponse?,
    /** Section 20.5: it answers a question. */
    val asked: Boolean,
) {
    override fun toString(): String = "EnergyDayMomentResponse(redacted)"
}

/** Section 20.9: one open question. [before] and [after] are there only for kind DOWN and UP. Health data: redacted in [toString]. */
data class EnergyQuestionResponse(val id: String, val kind: String, val start: Instant, val end: Instant, val before: Int?, val after: Int?) {
    override fun toString(): String = "EnergyQuestionResponse(redacted)"
}

/** Section 10.1: [excluded] is present (true) only on a signal medication leaves out. */
data class EnergyOutlookSignalResponse(val key: String, val cmp: String?, @get:JsonInclude(JsonInclude.Include.NON_NULL) val excluded: Boolean?)

data class EnergyLikeTodayResponse(val days: Int, val lowestMedian: Int, val lowestAtMedian: String)

/** Section 10.1 and 9: the morning outlook; three words and no score. Health data: redacted in [toString]. */
data class EnergyOutlookResponse(
    val state: String,
    val level: String?,
    val signals: List<EnergyOutlookSignalResponse>,
    val likeToday: EnergyLikeTodayResponse?,
    val learningDays: Int?,
) {
    override fun toString(): String = "EnergyOutlookResponse(redacted)"
}

private const val MINUTES_PER_HOUR = 60

/** Section 22.4: the time as local `HH:mm`, null = "within the hour". Health data: redacted in [toString]. */
data class EnergyLookAheadResponse(val at: String?) {
    override fun toString(): String = "EnergyLookAheadResponse(redacted)"
}

data class EnergyDayOwnCategoryResponse(val id: Long, val name: String, val icon: String, val archived: Boolean) {
    override fun toString(): String = "EnergyDayOwnCategoryResponse(redacted)"
}

data class EnergyGarminEventResponse(val type: String, val start: Instant, val end: Instant?, val impact: Int?)

data class EnergyDayCheckResponse(val level: Int, val overLimit: Boolean?, val answeredAt: Instant) {
    override fun toString(): String = "EnergyDayCheckResponse(redacted)"
}

data class EnergyRowsResponse(
    val sleepMinutes: Int?,
    val sleep: String?,
    val restingHr: Int?,
    val restingHrCmp: String?,
    val hrv: Int?,
    val hrvCmp: String?,
    val stressAvg: Int?,
    val stress: String?,
)

@Suppress("LongParameterList")
data class EnergyDayFullResponse(
    val date: String,
    val state: String,
    val consentVersion: String,
    val threshold: Int,
    val now: EnergyNowResponse?,
    val usual: EnergyUsualResponse,
    val wake: EnergyWakeResponse?,
    val lowest: EnergyLowestResponse?,
    val curve: EnergyCurveResponse,
    val moments: List<EnergyDayMomentResponse>,
    val ownCategories: List<EnergyDayOwnCategoryResponse>,
    val garminEvents: List<EnergyGarminEventResponse>,
    val check: EnergyDayCheckResponse?,
    val rows: EnergyRowsResponse,
    val heartRateMedication: Boolean?,
    val greyed: List<String>,
    /** Section 10.1; null in the state NO_GARMIN (nothing to compare). */
    val outlook: EnergyOutlookResponse?,
    /** ADR 0034 section 22.4: `{"at":"16:30"}`, `{"at":null}` for within the hour, or null = nothing is said. The core decides; this only formats. */
    val lookAhead: EnergyLookAheadResponse?,
    /** ADR 0035 section 5.3; null on a date with an old check and no battery day, or a past date without one. */
    val batteries: BatteryDayResponse?,
    /** Section 20.9: what is open now, by start, at most two; empty when there is none, for an older date and without a Garmin. */
    val questions: List<EnergyQuestionResponse>,
    /**
     * ADR 0035 section 11.7: "HH:mm" when there is an evening reminder to ask about (today, `batteries` not null, the answer NOT ASKED); **the key is left
     * out** otherwise. The energy core knows nothing of it: [EnergyDayController] adds it. The PUT of the check does not carry it.
     */
    @get:JsonInclude(JsonInclude.Include.NON_NULL) val askReminderAt: String? = null,
) : EnergyDayResponse {
    override fun toString(): String = "EnergyDayFullResponse(redacted)"
}

fun EnergyDay.toResponse(): EnergyDayResponse = when (this) {
    is EnergyDay.ConsentMissing -> EnergyDayConsentMissingResponse(date.toString(), "CONSENT_MISSING", consentVersion)
    is EnergyDay.Full -> EnergyDayFullResponse(
        date = date.toString(),
        state = state.name,
        consentVersion = consentVersion,
        threshold = threshold,
        now = now?.let { EnergyNowResponse(it.level, it.at, it.ageMinutes, it.stale) },
        usual = EnergyUsualResponse(usual.low, usual.high, usual.days, usual.valid, usual.comparison?.name),
        wake = wake?.let { EnergyWakeResponse(it.level, it.usualMean, it.days, it.comparison?.name) },
        lowest = lowest?.let { EnergyLowestResponse(it.level, it.at) },
        curve = EnergyCurveResponse(curveSource?.name, curveFirstOwnAt, curve.map { EnergyCurvePointResponse(it.at, it.level) }),
        moments = moments.map { m ->
            EnergyDayMomentResponse(
                m.id.toString(), m.category?.name, m.ownCategory, m.at, m.minutes,
                momentEffects[m.id]?.let { EnergyMomentEffectResponse(it.before, it.after, it.delta, it.usualDelta, it.extra) },
                m.asked,
            )
        },
        ownCategories = ownCategories.map { EnergyDayOwnCategoryResponse(it.id, it.name, it.icon.name, it.archived) },
        garminEvents = garminEvents.map { e -> EnergyGarminEventResponse(e.type.name, e.start, e.durationSeconds?.let { e.start.plusSeconds(it) }, e.impact) },
        check = check?.let { EnergyDayCheckResponse(it.level, it.overLimit, it.answeredAt) },
        rows = EnergyRowsResponse(
            rows.sleepMinutes, rows.sleep?.name, rows.restingHr, rows.restingHrCmp?.name, rows.hrv, rows.hrvCmp?.name, rows.stressAvg, rows.stress?.name,
        ),
        heartRateMedication = heartRateMedication,
        greyed = greyed.map { it.name },
        outlook = outlook?.let { o ->
            EnergyOutlookResponse(
                state = o.state.name,
                level = o.level?.name,
                signals = o.signals.map { EnergyOutlookSignalResponse(it.key.name, it.cmp?.name, if (it.excluded) true else null) },
                likeToday = o.likeToday?.let { EnergyLikeTodayResponse(it.days, it.lowestMedian, it.lowestAtMedian) },
                learningDays = o.learningDays,
            )
        },
        lookAhead = lookAhead?.let { l -> EnergyLookAheadResponse(l.minute?.let { "%02d:%02d".format(it / MINUTES_PER_HOUR, it % MINUTES_PER_HOUR) }) },
        batteries = batteries?.toResponse(),
        questions = questions.map { EnergyQuestionResponse(it.id.toString(), it.kind.name, it.start, it.end, it.before, it.after) },
    )
}

/** `GET /api/energy/patterns` (ADR 0034 section 9). `CONSENT_MISSING` carries only the state. */
sealed interface EnergyPatternsResponse

data class EnergyPatternsConsentMissingResponse(val state: String) : EnergyPatternsResponse

/** [name] is the own category's name (archived ones too) for kind OWN, null for every other kind (ADR 0034 D15). The name is the person's own text: no [toString]. */
data class EnergyItemResponse(val kind: String, val code: String?, val ownCategory: Long?, val name: String?) {
    override fun toString(): String = "EnergyItemResponse(redacted)"
}

data class EnergyPatternHeadlineResponse(val metric: String, val delta: Double, val effectSd: Double, val valence: String?)

data class EnergyPatternCardResponse(
    val item: EnergyItemResponse,
    val status: String,
    val strength: String,
    val headline: EnergyPatternHeadlineResponse,
    val sampleSize: Int,
    val withDays: Int,
    val withoutDays: Int,
)

data class EnergyPatternProgressResponse(val item: EnergyItemResponse, val sampleSize: Int)

data class EnergyMomentEffectMeanResponse(val item: EnergyItemResponse, val extraMean: Int, val n: Int)

/** ADR 0034 section 19.5: the weeks the page looks at and the logging days inside them. */
data class EnergyPatternsLookbackResponse(val weeks: Int, val loggingDays: Int) {
    override fun toString(): String = "EnergyPatternsLookbackResponse(redacted)"
}

/** An item logged on 5 or more logging days without a card (ADR 0034 section 19.4): the item only, no number. */
data class EnergyPatternUnclearResponse(val item: EnergyItemResponse)

/** ADR 0034 section 21.9: on the days the sentence of [value] names, [part] was filled in [direction]; the days of the two groups that were compared. */
data class EnergyMeasuredCardResponse(val value: String, val part: String, val direction: String, val lowDays: Int, val highDays: Int) {
    override fun toString(): String = "EnergyMeasuredCardResponse(redacted)"
}

/** ADR 0034 section 21.9: the scores against what the watch measured. [excluded] and [unclear] hold value names. */
data class EnergyMeasuredResponse(
    val neededDays: Int,
    val days: Int,
    val excluded: List<String>,
    val cards: List<EnergyMeasuredCardResponse>,
    val unclear: List<String>,
) {
    override fun toString(): String = "EnergyMeasuredResponse(redacted)"
}

/**
 * Health data (section 2.4): [toString] prints no value. [loggingDays] is the count inside the last 56 days (its old meaning); [lookback] holds the count
 * inside the 26 weeks the cards look at (ADR 0034 section 19.5). [measured] is null when the watch measured nothing in those weeks (section 21).
 */
data class EnergyPatternsOkResponse(
    val state: String,
    val loggingDays: Int,
    val since: String?,
    val lookback: EnergyPatternsLookbackResponse,
    val cards: List<EnergyPatternCardResponse>,
    val progress: List<EnergyPatternProgressResponse>,
    val unclear: List<EnergyPatternUnclearResponse>,
    val momentEffects: List<EnergyMomentEffectMeanResponse>,
    val measured: EnergyMeasuredResponse?,
) : EnergyPatternsResponse {
    override fun toString(): String = "EnergyPatternsOkResponse(redacted)"
}

private fun EnergyItem.toResponse(names: Map<Long, String>) =
    EnergyItemResponse(kind.name, code, ownCategory, if (kind == ItemKind.OWN) ownCategory?.let { names[it] } else null)

fun EnergyPatternsResult.toResponse(): EnergyPatternsResponse = when (this) {
    EnergyPatternsResult.ConsentMissing -> EnergyPatternsConsentMissingResponse("CONSENT_MISSING")
    is EnergyPatternsResult.Ok -> EnergyPatternsOkResponse(
        state = "OK",
        loggingDays = patterns.loggingDays,
        since = patterns.since?.toString(),
        lookback = EnergyPatternsLookbackResponse(EnergyInsightRules.PATTERN_WEEKS, patterns.lookbackLoggingDays),
        cards = patterns.cards.map {
            EnergyPatternCardResponse(
                it.item.toResponse(patterns.ownCategoryNames), "OK", it.strength.name,
                EnergyPatternHeadlineResponse(it.headline.metric.name, it.headline.delta, it.headline.effectSd, it.headline.valence?.name),
                it.sampleSize, it.withDays, it.withoutDays,
            )
        },
        progress = patterns.progress.map { EnergyPatternProgressResponse(it.item.toResponse(patterns.ownCategoryNames), it.sampleSize) },
        unclear = patterns.unclear.map { EnergyPatternUnclearResponse(it.toResponse(patterns.ownCategoryNames)) },
        momentEffects = patterns.momentEffects.map { EnergyMomentEffectMeanResponse(it.item.toResponse(patterns.ownCategoryNames), it.extraMean, it.n) },
        measured = patterns.measured?.toResponse(),
    )
}

private fun MeasuredLinks.toResponse() = EnergyMeasuredResponse(
    neededDays = MeasuredLinks.NEEDED_DAYS,
    days = days,
    excluded = excluded.map { it.name },
    cards = cards.map { EnergyMeasuredCardResponse(it.value.name, it.part.name, it.direction.name, it.lowDays, it.highDays) },
    unclear = unclear.map { it.name },
)

/** One of the date's nine statements (ADR 0035 section 5.3). The answer is health data. */
data class BatteryItemResponse(val key: String, val battery: String, val anchor: Boolean, val answer: Int?) {
    override fun toString(): String = "BatteryItemResponse(redacted)"
}

/**
 * The `batteries` object of the day response and the PUT's 200 (ADR 0035 section 5.3). [scores] has all three part keys in order, each nullable (explicit
 * null, the Jackson default). Health data: [toString] prints no value.
 */
data class BatteryDayResponse(
    val editable: Boolean,
    val items: List<BatteryItemResponse>,
    val scores: Map<String, Int?>,
    val overLimit: Boolean?,
    val answered: Int,
    val total: Int,
    val complete: Boolean,
    val updatedAt: Instant?,
    /** ADR 0035 section 12.5: **left out** when there is nothing to show, so every other answer keeps its bytes. */
    @get:JsonInclude(JsonInclude.Include.NON_NULL) val exercise: ExerciseResponse? = null,
) {
    override fun toString(): String = "BatteryDayResponse(redacted)"
}

/** `batteries.exercise` (ADR 0035 section 12.5). Health data: [toString] prints no value. */
data class ExerciseResponse(val part: String, val number: Int, val state: String) {
    override fun toString(): String = "ExerciseResponse(redacted)"
}

fun BatteryDay.toResponse() = BatteryDayResponse(
    editable = editable,
    items = items.map { BatteryItemResponse(it.item.name, it.item.battery.name, it.item.anchor, it.answer) },
    scores = Battery.entries.associate { it.name to scores[it] },
    overLimit = overLimit,
    answered = answered,
    total = total,
    complete = complete,
    updatedAt = updatedAt,
    exercise = exercise?.let { ExerciseResponse(it.part.name, it.number, it.state.name) },
)

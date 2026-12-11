package dev.garmincoach.mobile.i18n

import dev.garmincoach.mobile.api.BodyAnswer
import dev.garmincoach.mobile.api.BodyKind
import dev.garmincoach.mobile.api.BodySeverity
import dev.garmincoach.mobile.api.CallLevel
import dev.garmincoach.mobile.api.EffectMetric
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.InsightGroupKey
import dev.garmincoach.mobile.api.InsightKind
import dev.garmincoach.mobile.api.JournalItem
import dev.garmincoach.mobile.api.MissingReason
import dev.garmincoach.mobile.api.ReadinessBand
import dev.garmincoach.mobile.api.TrendDirection
import dev.garmincoach.mobile.api.TrendMetric

/** The UI language (frontend/lib/i18n/lang.ts): Dutch by default. */
enum class Lang(val code: String, val locale: String) {
    NL("nl", "nl-NL"),
    EN("en", "en-GB");

    val dict: Dict get() = if (this == NL) Nl else En

    companion object {
        fun parse(value: String?): Lang = entries.firstOrNull { it.code == value } ?: NL
    }
}

// The dictionary, ported from frontend/lib/i18n/{nl,en}: the same keys (grouped as there: common, day, home,
// insights, journal, workouts) and the same wording. Only what the app shows so far is ported; add keys here when a
// screen needs them, always in both languages (every constructor argument is required, so a missing one fails to
// compile, as `en: Dict` does in TypeScript).

class Dict(
    val common: CommonDict,
    val day: DayDict,
    val home: HomeDict,
    val insights: InsightsDict,
    val journal: JournalDict,
    val workouts: WorkoutsDict,
    val app: AppDict,
    /** Design v2 words (V2Dict.kt). */
    val v2: V2Dict,
)

class NavDict(val today: String, val days: String, val workouts: String, val insights: String, val journal: String, val settings: String)

class LanguageDict(val title: String, val nl: String, val en: String)

class CommonDict(
    val nav: NavDict,
    val language: LanguageDict,
    val synced: (time: String) -> String,
    val syncedOn: (day: String, time: String) -> String,
)

class CallLineDict(val levels: Map<CallLevel, String>, val insufficient: String)

class CallDict(
    val todaysCall: String,
    val line: CallLineDict,
    val short: Map<CallLevel, String>,
    val shortNone: String,
    val sleepDuration: (size: String?, short: Boolean) -> String,
    val sleepAgainst: (value: String, usual: String) -> String,
    val against: (value: String, usual: String) -> String,
    val hrv: (size: String?, below: Boolean) -> String,
    val restingHr: (size: String?, below: Boolean) -> String,
    val sleepScore: (size: String?, below: Boolean) -> String,
    val bodyBatteryAtWake: (size: String?, below: Boolean) -> String,
    val recoverySign: String,
    val part: String,
    /** kind PAIN/STIFF/SORE; severity "BAD"/"MILD"/"OTHER". */
    val complaintState: (kind: BodyKind, severity: String, still: Boolean) -> String,
    val complaintLead: (part: String, state: String, worse: Boolean) -> String,
    val since: (whenText: String) -> String,
    val sinceToday: String,
    val hardLead: (what: String) -> String,
    val session: String,
    val aerobic: (value: String) -> String,
    val anaerobic: (value: String) -> String,
    val loadHigh: String,
    val loadHighRest: (ratio: String, safe: String) -> String,
    val energyLow: String,
    val energyLowRest: (n: String) -> String,
    val bandWord: Map<ReadinessBand, String>,
    val readiness: (word: String?, score: String?) -> String,
    val readinessEasing: String,
    val allInLine: String,
    val restPaidOff: String,
    val restPaidOffRest: (score: String) -> String,
)

class BandsDict(
    val within: String,
    val lower: String,
    val higher: String,
    val loadWithin: String,
    val loadAbove: String,
    val loadBelow: String,
    val allWithin: String,
    val warmingLine: (nights: Int) -> String,
    val warming: (nights: Int) -> String,
)

class TrendsDict(
    val summary: String,
    val note: String,
    val label: Map<TrendMetric, String>,
    val direction: Map<TrendDirection, String>,
    val numbers: (recent: String, long: String) -> String,
    val notEnough: (n: Int, min: Int) -> String,
)

class ApiErrorsDict(
    val networkError: String,
    val requestFailed: (status: Int) -> String,
    val invalidResponse: String,
    val blocked: String,
)

class DayDict(
    val band: Map<ReadinessBand, String>,
    val bandInstruction: Map<ReadinessBand, String>,
    val factorShort: Map<FactorKey, String>,
    val factorLabel: Map<FactorKey, String>,
    val missing: Map<MissingReason, String>,
    val trends: TrendsDict,
    val rangeName: Map<FactorKey, String>,
    val bands: BandsDict,
    val call: CallDict,
    val api: ApiErrorsDict,
    val unreachable: String,
    val unreachableHint: String,
    /** Garmin's open-set labels (sleep qualifier); unknown values are humanised. */
    val labels: Map<String, String>,
    /** Garmin codes with a fixed name; unknown values are humanised. */
    val codes: Map<String, String>,
)

class MuscleName(val name: String, val plain: String? = null)

class PartsDict(
    val muscles: Map<String, MuscleName>,
    val sideName: (left: Boolean, name: String) -> String,
    val phrase: (label: String) -> String,
    val label: (phrase: String) -> String,
)

class HomeDict(
    val loading: String,
    val loadError: String,
    val retry: String,
    val noDataBefore: String,
    val noDataLink: String,
    val kind: Map<BodyKind, String>,
    val severity: Map<BodySeverity, String>,
    val answer: Map<BodyAnswer, String>,
    val parts: PartsDict,
    val bodyTitle: String,
    val bodyNothing: String,
    val energyLegend: String,
    val lastWorkoutTitle: String,
    val lastWorkoutEmpty: String,
)

class InsightsFindingDict(
    val notEnough: (subject: String, n: Int, min: Int) -> String,
    val typeClear: (type: String, change: String) -> String,
    val typeUnclear: (type: String, metric: String) -> String,
    val recovery1: (type: String) -> String,
    val recovery2: (type: String, metric: String) -> String,
    val recovery3: (type: String) -> String,
    val timeOfDay: (type: String, change: String) -> String,
    val backToBack: (type: String, change: String) -> String,
)

class InsightsJournalDict(
    val sectionTitle: String,
    val compared: String,
    val empty: (min: Int) -> String,
    val noClear: (name: String) -> String,
    val afterNext: (inline: String, change: String) -> String,
    val sameDay: (phrase: String, change: String) -> String,
    val sameDayPhrase: Map<JournalItem, String>,
    val sameDayFallback: (inline: String) -> String,
)

class InsightsDict(
    val pageTitle: String,
    val loading: String,
    val loadError: String,
    val emptyNoSessions: (min: Int) -> String,
    val guardrail: String,
    /** CLEAR, SMALL, NONE. */
    val effectClear: String,
    val effectSmall: String,
    val effectNone: String,
    val kindHeadings: Map<InsightKind, String>,
    val metrics: Map<EffectMetric, String>,
    val points: (size: String) -> String,
    val higher: String,
    val lower: String,
    val longer: String,
    val shorter: String,
    val same: String,
    val change: (label: String, size: String, word: String) -> String,
    val changeSame: (label: String, word: String) -> String,
    val groups: Map<InsightGroupKey, String>,
    val finding: InsightsFindingDict,
    val journal: InsightsJournalDict,
)

class JournalItemName(val name: String, val inline: String)

class JournalDict(
    val pageTitle: String,
    val loading: String,
    val loadError: String,
    val today: String,
    val yesterday: String,
    val groups: Map<String, String>,
    val items: Map<JournalItem, JournalItemName>,
    val idle: String,
    val momentsTitle: String,
    val nap: String,
    val other: String,
)

class WorkoutsDict(
    val pageTitle: String,
    val other: String,
    val loading: String,
    val loadError: String,
    val empty: String,
    /** Long names of Garmin type keys; an unknown key is humanised. */
    val types: Map<String, String>,
    val zoneSeconds: (s: Int) -> String,
    val zoneMinutes: (m: Int) -> String,
    val zoneHours: (h: Int, mm: String) -> String,
    val notFound: String,
    val back: String,
    val detail: WorkoutDetailDict,
    val after: WorkoutAfterDict,
)

class WorkoutDetailDict(
    val loading: String,
    val notFound: String,
    val summary: String,
    val statTime: String,
    val statAvgBpm: String,
    val statMaxBpm: String,
    val statLoad: String,
    val effect: (aerobic: String, anaerobic: String) -> String,
)

class WorkoutAfterDict(
    val title: String,
    val beforeRow: String,
    val morning1: String,
    val morning2: String,
    val appearsAfterSync: String,
    val noCall: String,
)

/** Words the web does not have (app shell, server address). New keys, same tone (glossary-nl.md). */
class AppDict(
    val serverTitle: String,
    val serverLabel: String,
    val serverHint: String,
    val serverSave: String,
    val serverSaved: String,
    val serverInvalid: String,
    val garminKeyTitle: String,
    val syncTitle: String,
    val syncRunning: String,
    val syncLastRun: (status: String, time: String) -> String,
    val syncNever: String,
    val syncDisabled: (reason: String) -> String,
    val previousDay: String,
    val nextDay: String,
    val readiness: String,
)

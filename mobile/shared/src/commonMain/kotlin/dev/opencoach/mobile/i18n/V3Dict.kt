package dev.opencoach.mobile.i18n

import dev.opencoach.mobile.api.AvailabilityUnit
import dev.opencoach.mobile.api.BodyAnswer
import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.HealingState
import dev.opencoach.mobile.api.Intensity
import dev.opencoach.mobile.api.PerformingState
import dev.opencoach.mobile.api.RecoveryMetric
import dev.opencoach.mobile.api.RecoveryState
import dev.opencoach.mobile.api.SleepStressState
import dev.opencoach.mobile.api.SlopeMetric
import dev.opencoach.mobile.api.StressLevel
import dev.opencoach.mobile.api.TrendDirection

// Words of design v3 (docs/design/v3/system.md §9, the final mock). NL is the mock's copy; EN mirrors it. Every
// argument required, so a missing key in one language fails to compile. Templates and codes only, no LLM (§9).
// Non-breaking spaces (U+00A0, written by its code: N24) keep "dag 4", "46 ms" and durations together (§9).

private val NB = Char(0xA0).toString()

class V3Dict(
    // §9.1 state words
    val level: Map<CallLevel, String>,
    val adviceFollows: String,
    val learning: String,
    val performing: Map<PerformingState, String>,
    val recovery: Map<RecoveryState, String>,
    val sleep: Map<SleepStressState, String>,
    val healing: Map<HealingState, String>,
    val notInYet: String,
    val noNight: String,
    val severity: Map<dev.opencoach.mobile.api.BodySeverity, String>,
    val intensity: Map<Intensity, String>,
    val stressLevel: Map<StressLevel, String>,
    /** "lager · gelijk · hoger" per metric family. */
    val direction: (SlopeMetric, TrendDirection) -> String,
    // Labels
    val domainPerforming: String,
    val domainRecovery: String,
    val domainSleep: String,
    /** For speech: "Slaap en stress" (no "&"). */
    val domainSleepSpoken: String,
    val answersHeading: String,
    val readiness: String,
    val readinessFollows: String,
    val stairA11y: (word: String, step: Int) -> String,
    val updated: (time: String) -> String,
    val lastSync: (whenText: String, time: String) -> String,
    val yesterday: String,
    val neverSynced: String,
    // §9.2 verdict
    val recoveringFrom: (weekday: String) -> String,
    val recovering: String,
    val recoveryBehind: String,
    /** ADR 0014 S8c: BEHIND under NORMAL/GO names the first far-off metric (HRV, RESTING_HR, BODY_BATTERY_AT_WAKE). */
    val recoveryBehindFar: Map<RecoveryMetric, String>,
    /** S8c: BEHIND under NORMAL/GO with no far-off metric (all three off). */
    val recoveryBehindAll: String,
    val recovered: String,
    val sleepLead: Map<SleepStressState, String>,
    val buildingLead: String,
    val muchMoreLead: String,
    /** "{lead}, dag {n}: {healing}." where the lead is ADR 0033 §13.1's `nog.lead.body.*` row (E38, on every basis). */
    val bodyLead: (bodyIs: String, day: Int, healing: String) -> String,
    val feelLead: (energy: Int) -> String,
    val nightPendingLead: String,
    val learningLead: String,
    val withinNormal: String,
    val act: Map<CallLevel, String>,
    /** ADR 0025 A19 (`call.normalNoPlan`): the NORMAL verb when today has no planned session. */
    val actNormalNoPlan: String,
    /** S8c: the NORMAL/GO verb under such a BEHIND lead, with and without a planned session today (carries the caution). */
    val actBehindPlanned: String,
    val actBehindNoPlan: String,
    val startEasy: (weekday: String) -> String,
    val doWhatFeelsGood: String,
    val afterSessionLight: String,
    val afterSessionDone: String,
    val eveningLight: String,
    val bedtime: (time: String) -> String,
    val becausePrefix: String,
    /** S9a: spoken after the because line, "Opent Herstel." */
    val becauseOpens: (page: String) -> String,
    val and: String,
    val knownLabel: String,
    // movers
    val moverHrv: String,
    val moverRhr: String,
    val moverBb: String,
    val moverSleepScore: String,
    val moverShortNight: String,
    val moverLoad: String,
    val moverEnergy: String,
    /** "zwaar basketbal" (bold) + " zaterdag". */
    val moverHard: (sport: String) -> String,
    val moverBodyDay: (day: Int) -> String,
    val feelLowerBecause: String,
    /** The because slot after a session: "Vandaag " + "basketbal 1:12, zwaar" + "." (ADR 0014 S31.6). */
    val becauseToday: String,
    // notes
    val feelHigherBold: (energyWord: String) -> String,
    val feelHigherRest: String,
    val restNote: String,
    // fits
    val fitsOk: String,
    val fitsAvoid: String,
    val aWalk: String,
    val whileBody: (part: String, kind: BodyKind) -> String,
    val hardSuchAs: (types: String) -> String,
    val restAvoid: String,
    // evening
    val bbNowBold: (value: String) -> String,
    val bbJargon: String,
    val bbReadyForSleep: String,
    val tonight: String,
    val tonightNeed: (duration: String) -> String,
    val tomorrow: String,
    val tomorrowAround: (time: String?) -> String,
    // pending
    val nightUsuallyAround: String,
    val fetchNow: String,
    val fetching: String,
    val garminConnectHint: String,
    // answers
    val workouts: (n: Int) -> String,
    val weekCompare: Map<PerformingState, String>,
    val fitnessSteady: String,
    val fitnessUp: String,
    val fitnessDown: String,
    val noWorkoutsLine: String,
    val todaySession: String,
    val weekShort: (workouts: String, compare: String) -> String,
    val weekSoFar: (workouts: String, restDays: Int) -> String,
    val learningPerforming: (types: String?, days: Int) -> String,
    val loadJargon: String,
    val hrvJargon: String,
    val bbJargonShort: String,
    val vo2Jargon: String,
    val hrvName: String,
    val rhrName: String,
    val bbName: String,
    val inRange: String,
    val belowRange: String,
    val aboveRange: String,
    val allThreeOutside: String,
    val nightPendingRecovery: String,
    val nightPendingSleep: String,
    val noNightLine: String,
    val learningRecovery: (nights: Int) -> String,
    val shorterThanAsked: (diff: String) -> String,
    val nearlyAsked: (need: String) -> String,
    val enoughAsked: String,
    val stressSoFar: (level: String) -> String,
    val stressToday: (level: String) -> String,
    val bbFell: (from: String, to: String) -> String,
    val sleepAround: (time: String) -> String,
    val sleepDebt: (debt: String) -> String,
    val needTonight: (duration: String) -> String,
    // trend labels
    val sixWeeks: String,
    val nights7: String,
    val nightsN: (n: Int) -> String,
    val need: String,
    val tonightFollows: String,
    val today: String,
    val noNormalYet: String,
    // learning rows
    val learningIntro: String,
    val worksAlready: String,
    val haveOf: (have: Int, need: Int, unit: AvailabilityUnit) -> String,
    // healing
    val dayN: (n: Int) -> String,
    val yesterdayAnswer: Map<BodyAnswer, String>,
    val usuallyGone: (range: String) -> String,
    val nthTime: (n: Int) -> String,
    val andOthers: (n: Int, names: String) -> String,
    // strip
    val questions: (n: Int) -> String,
    val howDoYouFeel: String,
    val spotQuestion: (part: String) -> String,
    /** D81 B17 (P1, P2): the row of the check-in card on Vandaag (BL-265), also without a spot; it opens the body editor at the region picker. */
    val spotNew: String,
    val spotNewSub: String,
    val answer: String,
    val later: String,
    val save: String,
    val change: String,
    val energyQuestion: String,
    val answerWords: List<String>,
    val morePlaces: (n: Int) -> String,
    val countsInAdvice: String,
    val provisional: String,
    val counted: String,
    val feltEnergy: (word: String) -> String,
    val spotAnswered: (part: String, answer: String) -> String,
    val adviceStays: (word: String) -> String,
    val adviceNow: (word: String) -> String,
    val momentRow: String,
    val momentExamples: String,
    // today, rest
    val seenForYou: String,
    val whatWorks: String,
    val door: String,
    val doorPreview: (readiness: String?) -> String,
    val back: (to: String) -> String,
    val spoken: (stair: String, s1: String?, s2: String, p: String, r: String, s: String) -> String,
    val answerSpoken: (domain: String, word: String, core: String) -> String,
    // domain pages
    val domainLede: String,
    val recoveryWhat: String,
    val sleepWhat: String,
    // The words of one screen each, in a class of their own: one constructor takes at most 255 arguments on the JVM (#163).
    // Call sites keep reading `lang.v3.<word>`: the properties below forward.
    private val cijfers: V3Cijfers,
    private val healPage: V3HealPage,
    private val verloop: V3Verloop,
) {
    val cijfersTitle: String get() = cijfers.cijfersTitle
    val cijfersTail: String get() = cijfers.cijfersTail
    val cijfersSub: (date: String) -> String get() = cijfers.cijfersSub
    val ourScore: String get() = cijfers.ourScore
    val outOf100: String get() = cijfers.outOf100
    val thresholds: List<String> get() = cijfers.thresholds
    val capSentence: (score: String, base: String, n: Int, final: String?) -> String get() = cijfers.capSentence
    val capWeek: (score: String, base: String, final: String) -> String get() = cijfers.capWeek
    val againstNormal: String get() = cijfers.againstNormal
    val sourceGarmin: String get() = cijfers.sourceGarmin
    val sourceOurs: String get() = cijfers.sourceOurs
    val sourceLog: String get() = cijfers.sourceLog
    val placeWord: (below: Boolean?, low: String, high: String) -> String get() = cijfers.placeWord
    val spotRowDetail: (healing: String, usual: String?, earlier: Int) -> String get() = cijfers.spotRowDetail
    val sleepNeedLine: (need: String, percent: String?, debt: String?) -> String get() = cijfers.sleepNeedLine
    val sleepScoreName: String get() = cijfers.sleepScoreName
    val sleepName: String get() = cijfers.sleepName
    val stressName: String get() = cijfers.stressName
    val stressNote: (n: Int) -> String get() = cijfers.stressNote
    val load7: String get() = cijfers.load7
    val loadAvgWeek: String get() = cijfers.loadAvgWeek
    val loadNormalWeek: (weeks: Int) -> String get() = cijfers.loadNormalWeek
    val loadUnmeasured: String get() = cijfers.loadUnmeasured
    val intensityMinutes: String get() = cijfers.intensityMinutes
    val intensityOf: (total: String, goal: String?) -> String get() = cijfers.intensityOf
    val loadTakeaway: (PerformingState?) -> String get() = cijfers.loadTakeaway
    val loadWhat: String get() = cijfers.loadWhat
    val loadLegend7: (v: String) -> String get() = cijfers.loadLegend7
    val loadLegendAvg: (v: String) -> String get() = cijfers.loadLegendAvg
    val vo2Takeaway: (value: String, steady: Boolean, up: Boolean) -> String get() = cijfers.vo2Takeaway
    val vo2Text: String get() = cijfers.vo2Text
    val fitnessAge: String get() = cijfers.fitnessAge
    val fitnessAgeValue: (age: String, real: String?) -> String get() = cijfers.fitnessAgeValue
    val methodTitle: String get() = cijfers.methodTitle
    val method: List<Pair<String, String>> get() = cijfers.method
    val methodFoot: String get() = cijfers.methodFoot
    val watZieJe: String get() = cijfers.watZieJe
    val since: (weekday: String, date: String) -> String get() = healPage.since
    val healLede: (day: Int) -> String get() = healPage.healLede
    val healLedeTail: (range: String?) -> String get() = healPage.healLedeTail
    val healReported: (answer: String) -> String get() = healPage.healReported
    val curveTakeaway: (earlier: Int, usual: String?) -> String get() = healPage.curveTakeaway
    val curveWhat: String get() = healPage.curveWhat
    val curveAxis: String get() = healPage.curveAxis
    val severityAxis: List<String> get() = healPage.severityAxis
    val todayQ: String get() = healPage.todayQ
    val usuallyGoneLabel: String get() = healPage.usuallyGoneLabel
    val healQuestion: (part: String) -> String get() = healPage.healQuestion
    val together: String get() = healPage.together
    val fromLog: String get() = healPage.fromLog
    val patternLine: (sport: String, worse: Boolean) -> String get() = healPage.patternLine
    val patternCount: (n: Int, of: Int) -> String get() = healPage.patternCount
    val physio: String get() = healPage.physio
    val reported: String get() = healPage.reported
    val withSession: String get() = healPage.withSession
    val notAnswered: String get() = healPage.notAnswered
    val rest: String get() = healPage.rest
    val earlier: String get() = healPage.earlier
    val earlierCount: (n: Int) -> String get() = healPage.earlierCount
    val earlierCountClosed: (n: Int) -> String get() = healPage.earlierCountClosed
    val days: (n: Int) -> String get() = healPage.days
    val verloopTop: (week: Int) -> String get() = verloop.verloopTop
    val verloopLede: (performing: String?, recovery: String?, shortNights: Int?) -> String get() = verloop.verloopLede
    val slopeTitle: String get() = verloop.slopeTitle
    val slopeSub: String get() = verloop.slopeSub
    val slopeNames: Map<SlopeMetric, Pair<String, String>> get() = verloop.slopeNames
    val slopeNow: String get() = verloop.slopeNow
    val slopeTakeaway: (changed: List<String>, anyStable: Boolean) -> String get() = verloop.slopeTakeaway
    val slopeChange: (SlopeMetric, TrendDirection) -> String get() = verloop.slopeChange
    val slopeWhat: (period: String) -> String get() = verloop.slopeWhat
    val perWeek: String get() = verloop.perWeek
    val perWeekSub: String get() = verloop.perWeekSub
    val thisWeek: String get() = verloop.thisWeek
    val lastWeek: String get() = verloop.lastWeek
    val weekNumber: (n: Int) -> String get() = verloop.weekNumber
    val recoveredMornings: (n: Int, of: Int) -> String get() = verloop.recoveredMornings
    val shortNights: (n: Int) -> String get() = verloop.shortNights
    val verloopSport: (sport: String, n: Int, km: String?, load: String?) -> List<String> get() = verloop.verloopSport
    val verloopMoreSports: (n: Int) -> String get() = verloop.verloopMoreSports
    val perDay: String get() = verloop.perDay
    val perDaySub: String get() = verloop.perDaySub
}

/** The words of Alle cijfers and the method. */
class V3Cijfers(
    // Alle cijfers
    val cijfersTitle: String,
    val cijfersTail: String,
    val cijfersSub: (date: String) -> String,
    val ourScore: String,
    val outOf100: String,
    val thresholds: List<String>,
    val capSentence: (score: String, base: String, n: Int, final: String?) -> String,
    /** ADR 0020 W17: the weekly verdict alone binds the level. */
    val capWeek: (score: String, base: String, final: String) -> String,
    val againstNormal: String,
    val sourceGarmin: String,
    val sourceOurs: String,
    val sourceLog: String,
    val placeWord: (below: Boolean?, low: String, high: String) -> String,
    val spotRowDetail: (healing: String, usual: String?, earlier: Int) -> String,
    val sleepNeedLine: (need: String, percent: String?, debt: String?) -> String,
    val sleepScoreName: String,
    val sleepName: String,
    val stressName: String,
    /** The measurement note under "Stress tot nu toe" (the web's `cijfers.stressNote`): the average is today's so far, over [n] earlier days. */
    val stressNote: (n: Int) -> String,
    val load7: String,
    val loadAvgWeek: String,
    val loadNormalWeek: (weeks: Int) -> String,
    val loadUnmeasured: String,
    val intensityMinutes: String,
    val intensityOf: (total: String, goal: String?) -> String,
    val loadTakeaway: (PerformingState?) -> String,
    val loadWhat: String,
    val loadLegend7: (v: String) -> String,
    val loadLegendAvg: (v: String) -> String,
    val vo2Takeaway: (value: String, steady: Boolean, up: Boolean) -> String,
    val vo2Text: String,
    val fitnessAge: String,
    val fitnessAgeValue: (age: String, real: String?) -> String,
    val methodTitle: String,
    val method: List<Pair<String, String>>,
    val methodFoot: String,
    val watZieJe: String,
)

/** The words of one spot's healing page. */
class V3HealPage(
    // healing page
    val since: (weekday: String, date: String) -> String,
    val healLede: (day: Int) -> String,
    val healLedeTail: (range: String?) -> String,
    val healReported: (answer: String) -> String,
    val curveTakeaway: (earlier: Int, usual: String?) -> String,
    val curveWhat: String,
    val curveAxis: String,
    val severityAxis: List<String>,
    val todayQ: String,
    val usuallyGoneLabel: String,
    val healQuestion: (part: String) -> String,
    val together: String,
    val fromLog: String,
    val patternLine: (sport: String, worse: Boolean) -> String,
    val patternCount: (n: Int, of: Int) -> String,
    val physio: String,
    val reported: String,
    val withSession: String,
    val notAnswered: String,
    val rest: String,
    val earlier: String,
    val earlierCount: (n: Int) -> String,
    /** The earlier-times aside of a spot that is not open: no "usually" (that word explains the open spot's band). */
    val earlierCountClosed: (n: Int) -> String,
    val days: (n: Int) -> String,
)

/** The words of Verloop's head, slopes and week list. */
class V3Verloop(
    // Verloop
    val verloopTop: (week: Int) -> String,
    val verloopLede: (performing: String?, recovery: String?, shortNights: Int?) -> String,
    val slopeTitle: String,
    val slopeSub: String,
    val slopeNames: Map<SlopeMetric, Pair<String, String>>,
    val slopeNow: String,
    val slopeTakeaway: (changed: List<String>, anyStable: Boolean) -> String,
    val slopeChange: (SlopeMetric, TrendDirection) -> String,
    val slopeWhat: (period: String) -> String,
    val perWeek: String,
    val perWeekSub: String,
    val thisWeek: String,
    val lastWeek: String,
    val weekNumber: (n: Int) -> String,
    val recoveredMornings: (n: Int, of: Int) -> String,
    val shortNights: (n: Int) -> String,
    /** D84: the parts of a sport line, "Hardlopen 3 keer" · "21,4 km" · "belasting 312" (km and load only when served). */
    val verloopSport: (sport: String, n: Int, km: String?, load: String?) -> List<String>,
    /** D84: "+2 andere" after the third sport line. */
    val verloopMoreSports: (n: Int) -> String,
    val perDay: String,
    val perDaySub: String,
)

private fun nlHm(minutes: Int): String = "${minutes / 60}${NB}u$NB${(minutes % 60).toString().padStart(2, '0')}"

val NlV3 = V3Dict(
    level = mapOf(CallLevel.REST to "Rustdag", CallLevel.EASY to "Rustige dag", CallLevel.NORMAL to "Gewone dag", CallLevel.GO to "Goed om te gaan"),
    adviceFollows = "Advies volgt",
    learning = "We leren je kennen",
    performing = mapOf(
        PerformingState.BUILDING to "Je bouwt op", PerformingState.HOLDING to "Je houdt vast", PerformingState.LOWER to "Rustiger dan normaal",
        PerformingState.MUCH_MORE to "Veel meer dan normaal", PerformingState.NO_TRAINING to "Nog geen trainingen",
    ),
    recovery = mapOf(RecoveryState.RECOVERED to "Hersteld", RecoveryState.IN_PROGRESS to "Nog bezig", RecoveryState.BEHIND to "Achter"),
    sleep = mapOf(
        SleepStressState.GOOD to "Goed geslapen", SleepStressState.NEARLY_ENOUGH to "Bijna genoeg", SleepStressState.SHORT to "Korte slaap",
        SleepStressState.RESTLESS to "Onrustig", SleepStressState.BUSY to "Druk geweest",
    ),
    healing = mapOf(
        HealingState.NEW to "Nieuw", HealingState.IMPROVING to "Gaat beter", HealingState.ON_TRACK to "Op schema",
        HealingState.SLOWER_THAN_USUAL to "Trager dan normaal", HealingState.NEARLY_GONE to "Bijna weg",
        HealingState.UNCHANGED to "Nog hetzelfde", HealingState.WORSE to "Slechter gemeld",
    ),
    notInYet = "Komt met je slaap",
    noNight = "Geen slaap ontvangen",
    severity = mapOf(
        dev.opencoach.mobile.api.BodySeverity.MILD to "licht", dev.opencoach.mobile.api.BodySeverity.MODERATE to "matig",
        dev.opencoach.mobile.api.BodySeverity.BAD to "ernstig",
    ),
    intensity = mapOf(Intensity.LIGHT to "licht", Intensity.MODERATE to "gemiddeld", Intensity.HARD to "zwaar"),
    stressLevel = mapOf(StressLevel.REST to "heel laag", StressLevel.LOW to "laag", StressLevel.MEDIUM to "gemiddeld", StressLevel.HIGH to "hoog"),
    direction = { m, d ->
        when (m) {
            SlopeMetric.SLEEP_DURATION -> mapOf(TrendDirection.DOWN to "korter", TrendDirection.UP to "langer")
            SlopeMetric.PAIN_DAYS -> mapOf(TrendDirection.DOWN to "minder", TrendDirection.UP to "meer")
            else -> mapOf(TrendDirection.DOWN to "lager", TrendDirection.UP to "hoger")
        }[d] ?: "gelijk"
    },
    domainPerforming = "Presteren",
    domainRecovery = "Herstel",
    domainSleep = "Slaap & stress",
    domainSleepSpoken = "Slaap en stress",
    answersHeading = "Hoe het met je gaat",
    readiness = "Gereedheid",
    readinessFollows = "volgt",
    stairA11y = { word, step -> "Advies: $word, stap $step van 4" },
    updated = { "Bijgewerkt $it" },
    lastSync = { w, t -> "laatste sync $w $t" },
    yesterday = "gisteren",
    neverSynced = "nog niet gesynchroniseerd",
    recoveringFrom = { "Je lijf is nog bezig met $it." },
    recovering = "Je lijf is nog bezig met herstellen.",
    recoveryBehind = "Je herstel loopt achter.",
    recoveryBehindFar = mapOf(
        RecoveryMetric.HRV to "Je HRV ligt vandaag flink onder je normaal.",
        RecoveryMetric.RESTING_HR to "Je rusthartslag ligt vandaag flink boven je normaal.",
        RecoveryMetric.BODY_BATTERY_AT_WAKE to "Je Body Battery ligt vandaag flink onder je normaal.",
    ),
    recoveryBehindAll = "HRV, rusthartslag en Body Battery zijn vandaag alle drie minder goed.",
    recovered = "Je lijf is hersteld.",
    sleepLead = mapOf(
        SleepStressState.SHORT to "Je sliep kort.", SleepStressState.RESTLESS to "Je sliep onrustig.",
        SleepStressState.NEARLY_ENOUGH to "Je sliep bijna genoeg.", SleepStressState.BUSY to "Je had een drukke dag.",
        SleepStressState.GOOD to "Je hebt goed geslapen.",
    ),
    buildingLead = "Je bouwt op: meer dan normaal deze week.",
    muchMoreLead = "Je trainde veel meer dan normaal.",
    bodyLead = { b, day, h -> "$b, dag$NB$day: $h." },
    feelLead = { if (it <= 1) "Je voelt je leeg." else "Je voelt je moe." },
    nightPendingLead = "Je slaap is nog niet binnen.",
    learningLead = "Je normaal is nog niet bekend.",
    withinNormal = "Je cijfers liggen binnen je normaal.",
    act = mapOf(
        CallLevel.GO to "Train vandaag gerust hard.", CallLevel.NORMAL to "Train zoals gepland.",
        CallLevel.EASY to "Beweeg vandaag licht.", CallLevel.REST to "Rust is vandaag je training.",
    ),
    actNormalNoPlan = "Je kunt gewoon trainen.",
    actBehindPlanned = "Train zoals gepland; houd het rustig als het zwaar voelt.",
    actBehindNoPlan = "Je kunt gewoon trainen; houd het rustig als het zwaar voelt.",
    startEasy = { "Begin rustig: $it was zwaar." },
    doWhatFeelsGood = "Doe vandaag wat goed voelt.",
    afterSessionLight = "Je bewoog licht, zoals gevraagd. Rust nu verder.",
    afterSessionDone = "Je hebt vandaag getraind. Genoeg voor vandaag.",
    eveningLight = "Je hield het licht, zoals je lijf vroeg.",
    bedtime = { "Ga rond $it slapen." },
    becausePrefix = "Vooral door ",
    becauseOpens = { "Opent $it." },
    and = " en ",
    knownLabel = "Al bekend",
    moverHrv = "lagere HRV",
    moverRhr = "hogere rusthartslag",
    moverBb = "lagere Body Battery",
    moverSleepScore = "lagere slaapscore",
    moverShortNight = "korte slaap",
    moverLoad = "veel belasting deze week",
    moverEnergy = "weinig energie",
    moverHard = { "zwaar $it" },
    moverBodyDay = { "dag$NB$it" },
    feelLowerBecause = "Je cijfers zien er goed uit, maar je gevoel telt mee. Daarom een stap lager.",
    becauseToday = "Vandaag ",
    feelHigherBold = { "Jij voelt je $it," },
    feelHigherRest = " je cijfers zeggen rustig aan. Allebei tellen: train gerust, maar niet voluit.",
    restNote = "Rust telt mee: daar word je sterker van. Geen reeks om vol te houden.",
    fitsOk = "Past",
    fitsAvoid = "Liever niet",
    aWalk = "een wandeling",
    whileBody = { part, kind ->
        when (kind) {
            BodyKind.PAIN -> "zolang je $part pijn doet"
            BodyKind.SORE -> "zolang je $part spierpijn heeft"
            else -> "zolang je $part stijf is"
        }
    },
    hardSuchAs = { "zware trainingen zoals $it" },
    restAvoid = "trainen met belasting",
    bbNowBold = { "Body Battery $it" },
    bbJargon = " (je energievoorraad, 0–100)",
    bbReadyForSleep = ": je lijf is toe aan slaap",
    tonight = "Slaap",
    tonightNeed = { "Je horloge zegt: $it nodig" },
    tomorrow = "Morgen",
    tomorrowAround = { t -> if (t == null) "Je advies komt met je slaap." else "Je advies komt met je slaap, meestal rond $t." },
    nightUsuallyAround = "Je slaap komt hier meestal binnen rond ",
    fetchNow = "Nu ophalen",
    fetching = "Ophalen…",
    garminConnectHint = "Staat hij nog niet in Garmin Connect? Open die app even.",
    workouts = { if (it == 1) "1 training" else "$it trainingen" },
    weekCompare = mapOf(
        PerformingState.BUILDING to "iets meer dan je normale week", PerformingState.HOLDING to "zoals je normale week",
        PerformingState.LOWER to "minder dan je normale week", PerformingState.MUCH_MORE to "veel meer dan je normale week",
    ),
    fitnessSteady = "Je conditie blijft gelijk.",
    fitnessUp = "Je conditie is gestegen.",
    fitnessDown = "Je conditie is gedaald.",
    noWorkoutsLine = "In 4 weken zag je horloge geen training. Telt mee: alles wat je horloge opneemt, ook wandelen en yoga.",
    todaySession = "Vandaag: ",
    weekShort = { w, c -> "$w deze week, $c." },
    weekSoFar = { w, r -> "Deze week tot nu toe: $w en $r ${if (r == 1) "rustdag" else "rustdagen"}. Rustdagen tellen mee." },
    learningPerforming = { types, days -> (if (types != null) "$types. " else "") + "Belasting (hoe zwaar je trainingen samen waren): over $days dagen kennen we je normale week." },
    loadJargon = " (hoe zwaar je trainingen samen waren)",
    hrvJargon = " (hoe soepel je hart varieert in je slaap)",
    bbJargonShort = " (je energievoorraad, 0–100)",
    vo2Jargon = " (hoe goed je lijf zuurstof gebruikt)",
    hrvName = "HRV",
    rhrName = "Rusthartslag",
    bbName = "Body Battery",
    inRange = ": binnen je normaal.",
    belowRange = ": onder je normaal.",
    aboveRange = ": boven je normaal.",
    allThreeOutside = ": vandaag alle drie minder goed.",
    nightPendingRecovery = "HRV en rusthartslag van je laatste slaap staan nog op je horloge.",
    nightPendingSleep = "Je laatste slaap staat nog op je horloge.",
    noNightLine = "Herstel en slaap slaan we vandaag over; de rest weet je al.",
    learningRecovery = { "Hoe soepel je hart varieert in je slaap. Nog $it ${if (it == 1) "dag" else "dagen"} tot we weten wat normaal is voor jou." },
    shorterThanAsked = { ", $it korter dan je lijf vroeg." },
    nearlyAsked = { ", bijna wat je lijf vroeg ($it)." },
    enoughAsked = ", genoeg voor wat je lijf vroeg.",
    stressSoFar = { " Stress tot nu toe $it." },
    stressToday = { "Stress vandaag $it. " },
    bbFell = { f, t -> " zakte van $f naar $t." },
    sleepAround = { " Slapen rond $it." },
    sleepDebt = { "Laatste 7 dagen samen $it korter geslapen dan nodig." },
    needTonight = { " Volgende slaap: $it nodig." },
    sixWeeks = "6 weken",
    nights7 = "7 dagen",
    nightsN = { "$it ${if (it == 1) "dag" else "dagen"}" },
    need = "- - nodig",
    tonightFollows = "vandaag volgt",
    today = "vandaag",
    noNormalYet = "nog geen normaal",
    learningIntro = "Je cijfers zie je al, nog zonder oordeel. Slaap werkt meteen: je horloge weet hoeveel je nodig hebt.",
    worksAlready = "werkt al",
    haveOf = { h, n, _ -> "$h van $n dagen" },
    dayN = { "dag$NB$it" },
    yesterdayAnswer = mapOf(
        BodyAnswer.BETTER to "Gisteren iets beter.", BodyAnswer.SAME to "Gisteren hetzelfde.", BodyAnswer.WORSE to "Gisteren slechter gemeld.",
    ),
    usuallyGone = { "Bij jou meestal weg na $it dagen." },
    nthTime = { "De ${it}e keer dat we dit volgen." },
    andOthers = { n, names -> "en $n andere: $names" },
    questions = { if (it == 1) "1 vraag voor je" else "$it vragen voor je" },
    howDoYouFeel = "Hoe voel je je?",
    spotQuestion = { "Je $it: beter?" },
    spotNew = "Er doet iets pijn",
    spotNewSub = "Een nieuwe plek, ook stijf of met spierpijn",
    answer = "Antwoorden",
    later = "Later",
    save = "Opslaan",
    change = "Wijzig",
    energyQuestion = "Hoeveel energie heb je?",
    answerWords = listOf("Beter", "Zelfde", "Slechter", "Weg"),
    morePlaces = { "+$it ${if (it == 1) "plek" else "plekken"}" },
    countsInAdvice = "Telt mee in je advies.",
    provisional = "Je antwoord geeft een voorlopig advies.",
    counted = "Meegenomen:",
    feltEnergy = { "je voelt je $it" },
    spotAnswered = { p, a -> "$p $a" },
    adviceStays = { "Je advies blijft $it." },
    adviceNow = { "Je advies is nu $it." },
    momentRow = "Iets dat je dag kleurde?",
    momentExamples = " Sauna, alcohol, laat gegeten …",
    seenForYou = "Bij jou gezien",
    whatWorks = "Wat werkt",
    door = "Alle cijfers en de methode",
    doorPreview = { r -> listOfNotNull(r, "HRV", "rusthartslag", "Body Battery", "belasting", "VO2 max", "slaap", "stress").joinToString(", ") },
    back = { "‹ $it" },
    spoken = { stair, s1, s2, p, r, s -> listOfNotNull("$stair.", s1, s2, "Presteren: $p.", "Herstel: $r.", "Slaap en stress: $s.").joinToString(" ") },
    answerSpoken = { d, w, c -> "$d: $w. $c" },
    cijfers = V3Cijfers(
        cijfersTitle = "Alle cijfers",
        cijfersTail = " en de methode",
        cijfersSub = { "$it, na je laatste slaap. Elk getal met je normaal en waar het vandaan komt." },
        ourScore = "onze score, niet die van Garmin",
        outOf100 = "van 100",
        thresholds = listOf("onder 50 · Rustige dag", "50–74 · Gewone dag", "75+ · Goed om te gaan"),
        capSentence = { score, base, n, final ->
            "$score geeft $base." + if (final != null) " ${if (n == 1) "Eén signaal" else if (n == 2) "Twee signalen" else "$n signalen"} ${if (n == 1) "maakt" else "maken"} het $final." else ""
        },
        capWeek = { score, base, final -> "$score geeft $base. Je weekoordeel maakt het $final." },
        againstNormal = "tegen je normaal, 28 dagen",
        sourceGarmin = "Garmin",
        sourceOurs = "onze berekening",
        sourceLog = "jouw log",
        placeWord = { below, l, h -> "${when (below) { true -> "onder normaal"; false -> "boven normaal"; null -> "binnen normaal" }} · $l–$h" },
        spotRowDetail = { h, u, e -> h + (if (u != null) " · bij jou meestal $u dagen" else "") + (if (e > 0) " ($e keer eerder)" else "") },
        sleepNeedLine = { n, p, d -> "nodig volgens Garmin $n" + (if (p != null) " ($p$NB%)" else "") + (if (d != null) " · 7 dagen −$d" else "") },
        sleepScoreName = "Slaapscore",
        sleepName = "Slaap",
        stressName = "Stress tot nu toe",
        stressNote = { n -> "gemiddeld vandaag · $n eerdere dagen om deze tijd" },
        load7 = "Belasting 7 dagen",
        loadAvgWeek = "Gemiddelde week, 4 weken",
        loadNormalWeek = { "Je normale week ($it weken)" },
        loadUnmeasured = "Trainingen zonder belasting-cijfer",
        intensityMinutes = "Intensiteitsminuten, 7 dagen",
        intensityOf = { t, g -> if (g == null) t else "$t van $g" },
        loadTakeaway = { s ->
            when (s) {
                PerformingState.BUILDING -> "Je laatste 7 dagen liggen boven je normale week."
                PerformingState.MUCH_MORE -> "Je laatste 7 dagen liggen ver boven je normale week."
                PerformingState.LOWER -> "Je laatste 7 dagen liggen onder je normale week."
                PerformingState.NO_TRAINING -> "In 4 weken zag je horloge geen training."
                else -> "Je laatste 7 dagen liggen binnen je normale week."
            }
        },
        loadWhat = "Staafjes zijn trainingen. De dikke lijn telt steeds de laatste 7 dagen op, de stippellijn is je gemiddelde week over 4 weken. Twee lijnen, geen ratio: een ratio voorspelt blessures niet.",
        loadLegend7 = { "7 dagen $it" },
        loadLegendAvg = { "gem. week $it" },
        vo2Takeaway = { v, steady, up -> "VO2 max $v: " + if (steady) "gelijk in 12 weken." else if (up) "hoger dan 12 weken geleden." else "lager dan 12 weken geleden." },
        vo2Text = "Hoe goed je lijf zuurstof gebruikt. Hij beweegt langzaam; pas 1 punt in 12 weken telt.",
        fitnessAge = "Fitnessleeftijd",
        fitnessAgeValue = { a, r -> if (r == null) a else "$a (je bent $r)" },
        methodTitle = "Methode",
        method = listOf(
            "Jouw normaal" to " = je gemiddelde over 28 dagen ± de spreiding. Herstel vanaf 14 dagen, je normale week vanaf 28 dagen. Slaap vanaf de eerste dag (Garmin's slaapbehoefte).",
            "Herstel" to ": Hersteld = HRV, rusthartslag en Body Battery in orde; Nog bezig = één of twee niet; Achter = alle drie niet, of één heel ver buiten je normaal. In orde = niet aan de slechte kant van je normaal en niet duidelijk slechter dan je laatste 7 dagen.",
            "Presteren" to ": je 7 dagen tegen je normale week (middelste helft van je laatste 8 weken). Meer is niet beter: 'veel meer dan normaal' staat altijd naast je advies.",
            "Lichaam" to " = wat jij logt. 'Meestal' is jouw eigen mediaan, pas vanaf 3 eerdere keren.",
        ),
        methodFoot = "Vaste regels, geen AI. Verbanden, geen diagnose. Twijfel je over pijn, vraag een fysio of huisarts.",
        watZieJe = "Wat zie je?",
    ),
    domainLede = "Dezelfde woorden als op Vandaag; hier met de cijfers erachter.",
    recoveryWhat = "Elke stip is een dag; het vlak in dezelfde kleur is jouw normaal over 28 dagen. Vandaag is de grote stip.",
    sleepWhat = "Elke staaf is je slaap van één dag; de stippellijn is wat je lijf volgens Garmin nodig had.",
    healPage = V3HealPage(
        since = { w, d -> "sinds $w $d" },
        healLede = { "Dag$NB$it." },
        healLedeTail = { r -> if (r != null) " Bij jou meestal weg na $r dagen." else " We volgen het mee." },
        healReported = { "Gisteren meldde je $it." },
        curveTakeaway = { e, u ->
            if (u != null) "Het grijze vlak: daar was het de $e keer hiervoor meestal over." else if (e > 0) "De ${e + 1}e keer dat we dit volgen." else "De eerste keer dat we dit volgen."
        },
        curveWhat = "De dikke lijn met rondjes is deze keer, per dag hoe het voelde. Het grijze vlak is wanneer het bij jou meestal over was.",
        curveAxis = "dagen sinds het begin →",
        severityAxis = listOf("weg", "licht", "matig", "ernstig"),
        todayQ = "vandaag?",
        usuallyGoneLabel = "meestal weg",
        healQuestion = { "Hoe is je $it vandaag?" },
        together = "Wat bij jou samenvalt",
        fromLog = "uit je lichaamslog",
        patternLine = { s, w -> if (w) "Na $s meld je vaker 'slechter'." else "Na $s meld je vaker 'beter'." },
        patternCount = { n, of -> "$n van $of keer · een verband, geen bewijs" },
        physio = "Wordt het erger, of is het na 7 dagen niet weg? Vraag dan een fysiotherapeut of je huisarts.",
        reported = "Wat je meldde",
        withSession = "met je training van die dag",
        notAnswered = "Nog niet ingevuld",
        rest = "rust",
        earlier = "Eerdere keren",
        earlierCount = { "$it${NB}keer · daarom${NB}'meestal'" },
        earlierCountClosed = { "$it${NB}keer" },
        days = { if (it == 1) "1 dag" else "$it dagen" },
    ),
    verloop = V3Verloop(
        verloopTop = { "week $it" },
        verloopLede = { p, r, s ->
            val parts = listOfNotNull(p?.lowercase(), r?.let { "herstel ${it.lowercase()}" }, s?.let { if (it == 0) "nooit kort geslapen" else if (it == 1) "1 keer kort geslapen" else "$it keer kort geslapen" })
            if (parts.isEmpty()) "Deze week." else "Deze week: " + parts.joinToString(", ") + "."
        },
        slopeTitle = "Jij nu, en 4 weken geleden",
        slopeSub = "7 dagen gemiddeld",
        slopeNames = mapOf(
            SlopeMetric.RESTING_HR to ("Rusthartslag" to "bpm"), SlopeMetric.HRV to ("HRV" to "ms"), SlopeMetric.VO2_MAX to ("VO2 max" to "Garmin"),
            SlopeMetric.SLEEP_DURATION to ("Slaap" to "per dag"), SlopeMetric.PAIN_DAYS to ("Pijndagen" to "per 4 weken"),
        ),
        slopeNow = "nu",
        slopeTakeaway = { changed, stable ->
            if (changed.isEmpty()) "Alles is gelijk aan 4 weken geleden."
            else "Vergeleken met 4 weken geleden: " + changed.joinToString(" en ") + "." + if (stable) " De rest is gelijk." else ""
        },
        slopeChange = { m, d ->
            when (m) {
                SlopeMetric.RESTING_HR -> "je rusthartslag is " + (if (d == TrendDirection.UP) "hoger" else "lager")
                SlopeMetric.HRV -> "je HRV is " + (if (d == TrendDirection.UP) "hoger" else "lager")
                SlopeMetric.VO2_MAX -> "je VO2 max is " + (if (d == TrendDirection.UP) "hoger" else "lager")
                SlopeMetric.SLEEP_DURATION -> "je slaapt " + (if (d == TrendDirection.UP) "langer" else "korter")
                else -> "je had " + (if (d == TrendDirection.UP) "meer" else "minder") + " pijndagen"
            }
        },
        slopeWhat = { "Links het gemiddelde van $it, rechts van de laatste 7 dagen. Jij tegenover jezelf, nooit tegenover anderen." },
        perWeek = "Per week",
        perWeekSub = "antwoorden en oordeel",
        thisWeek = "Deze week",
        lastWeek = "Vorige week",
        weekNumber = { "Week $it" },
        recoveredMornings = { n, of -> "$n van $of ochtenden hersteld" },
        shortNights = { if (it == 0) "nooit kort geslapen" else if (it == 1) "1 keer kort geslapen" else "$it keer kort geslapen" },
        verloopSport = { sport, n, km, load -> listOfNotNull("$sport $n${NB}keer", km?.let { "$it${NB}km" }, load?.let { "belasting $it" }) },
        verloopMoreSports = { "+$it andere" },
        perDay = "Per dag",
        perDaySub = "sport · gereedheid",
    ),
)

val EnV3 = V3Dict(
    level = mapOf(CallLevel.REST to "Rest day", CallLevel.EASY to "Easy day", CallLevel.NORMAL to "Normal day", CallLevel.GO to "Good to go"),
    adviceFollows = "Advice follows",
    learning = "Getting to know you",
    performing = mapOf(
        PerformingState.BUILDING to "Building up", PerformingState.HOLDING to "Holding steady", PerformingState.LOWER to "Quieter than usual",
        PerformingState.MUCH_MORE to "Much more than usual", PerformingState.NO_TRAINING to "No workouts yet",
    ),
    recovery = mapOf(RecoveryState.RECOVERED to "Recovered", RecoveryState.IN_PROGRESS to "Still recovering", RecoveryState.BEHIND to "Behind"),
    sleep = mapOf(
        SleepStressState.GOOD to "Slept well", SleepStressState.NEARLY_ENOUGH to "Nearly enough", SleepStressState.SHORT to "Short sleep",
        SleepStressState.RESTLESS to "Restless", SleepStressState.BUSY to "Busy day",
    ),
    healing = mapOf(
        HealingState.NEW to "New", HealingState.IMPROVING to "Getting better", HealingState.ON_TRACK to "On track",
        HealingState.SLOWER_THAN_USUAL to "Slower than usual", HealingState.NEARLY_GONE to "Almost gone",
        HealingState.UNCHANGED to "No change yet", HealingState.WORSE to "Reported worse",
    ),
    notInYet = "Comes with your sleep",
    noNight = "No sleep received",
    severity = mapOf(
        dev.opencoach.mobile.api.BodySeverity.MILD to "mild", dev.opencoach.mobile.api.BodySeverity.MODERATE to "moderate",
        dev.opencoach.mobile.api.BodySeverity.BAD to "severe",
    ),
    intensity = mapOf(Intensity.LIGHT to "light", Intensity.MODERATE to "moderate", Intensity.HARD to "hard"),
    stressLevel = mapOf(StressLevel.REST to "very low", StressLevel.LOW to "low", StressLevel.MEDIUM to "medium", StressLevel.HIGH to "high"),
    direction = { m, d ->
        when (m) {
            SlopeMetric.SLEEP_DURATION -> mapOf(TrendDirection.DOWN to "shorter", TrendDirection.UP to "longer")
            SlopeMetric.PAIN_DAYS -> mapOf(TrendDirection.DOWN to "fewer", TrendDirection.UP to "more")
            else -> mapOf(TrendDirection.DOWN to "lower", TrendDirection.UP to "higher")
        }[d] ?: "same"
    },
    domainPerforming = "Performance",
    domainRecovery = "Recovery",
    domainSleep = "Sleep & stress",
    domainSleepSpoken = "Sleep and stress",
    answersHeading = "How you are doing",
    readiness = "Readiness",
    readinessFollows = "follows",
    stairA11y = { word, step -> "Advice: $word, step $step of 4" },
    updated = { "Updated $it" },
    lastSync = { w, t -> "last sync $w $t" },
    yesterday = "yesterday",
    neverSynced = "not synced yet",
    recoveringFrom = { "Your body is still recovering from $it." },
    recovering = "Your body is still recovering.",
    recoveryBehind = "Your recovery is behind.",
    recoveryBehindFar = mapOf(
        RecoveryMetric.HRV to "Your HRV is well below your normal today.",
        RecoveryMetric.RESTING_HR to "Your resting heart rate is well above your normal today.",
        RecoveryMetric.BODY_BATTERY_AT_WAKE to "Your Body Battery is well below your normal today.",
    ),
    recoveryBehindAll = "HRV, resting heart rate and Body Battery are all worse today.",
    recovered = "Your body has recovered.",
    sleepLead = mapOf(
        SleepStressState.SHORT to "Your sleep was short.", SleepStressState.RESTLESS to "You slept restlessly.",
        SleepStressState.NEARLY_ENOUGH to "You slept nearly enough.", SleepStressState.BUSY to "You had a busy day.",
        SleepStressState.GOOD to "You slept well.",
    ),
    buildingLead = "You're building up: more than usual this week.",
    muchMoreLead = "You trained much more than usual.",
    bodyLead = { b, day, h -> "$b, day$NB$day: $h." },
    feelLead = { if (it <= 1) "You feel drained." else "You feel tired." },
    nightPendingLead = "Your sleep isn't in yet.",
    learningLead = "We don't know your normal yet.",
    withinNormal = "Your numbers are within your normal.",
    act = mapOf(
        CallLevel.GO to "Train hard today if you like.", CallLevel.NORMAL to "Train as planned.",
        CallLevel.EASY to "Move lightly today.", CallLevel.REST to "Rest is your training today.",
    ),
    actNormalNoPlan = "You can train as usual.",
    actBehindPlanned = "Train as planned; keep it easy if it feels hard.",
    actBehindNoPlan = "You can train as usual; keep it easy if it feels hard.",
    startEasy = { "Start easy: $it was hard." },
    doWhatFeelsGood = "Do what feels good today.",
    afterSessionLight = "You moved lightly, as asked. Rest from here.",
    afterSessionDone = "You trained today. Enough for today.",
    eveningLight = "You kept it light, as your body asked.",
    bedtime = { "Go to bed around $it." },
    becausePrefix = "Mostly because of ",
    becauseOpens = { "Opens $it." },
    and = " and ",
    knownLabel = "Already known",
    moverHrv = "lower HRV",
    moverRhr = "higher resting heart rate",
    moverBb = "lower Body Battery",
    moverSleepScore = "a lower sleep score",
    moverShortNight = "a short sleep",
    moverLoad = "a lot of load this week",
    moverEnergy = "low energy",
    moverHard = { "hard $it" },
    moverBodyDay = { "day$NB$it" },
    feelLowerBecause = "Your numbers look good, but your feeling counts too. So one step lower.",
    becauseToday = "Today ",
    feelHigherBold = { "You feel $it," },
    feelHigherRest = " your numbers say take it easy. Both count: train if you like, but not all out.",
    restNote = "Rest counts: it's how you get stronger. No streak to keep.",
    fitsOk = "Fits",
    fitsAvoid = "Better not",
    aWalk = "a walk",
    whileBody = { part, kind ->
        when (kind) {
            BodyKind.PAIN -> "while your $part hurts"
            BodyKind.SORE -> "while your $part is sore"
            else -> "while your $part is stiff"
        }
    },
    hardSuchAs = { "hard workouts such as $it" },
    restAvoid = "training with load",
    bbNowBold = { "Body Battery $it" },
    bbJargon = " (your energy reserve, 0–100)",
    bbReadyForSleep = ": your body is ready for sleep",
    tonight = "Sleep",
    tonightNeed = { "Your watch says: $it needed" },
    tomorrow = "Tomorrow",
    tomorrowAround = { t -> if (t == null) "Your advice comes with your sleep." else "Your advice comes with your sleep, usually around $t." },
    nightUsuallyAround = "Your sleep usually arrives here around ",
    fetchNow = "Fetch now",
    fetching = "Fetching…",
    garminConnectHint = "Not in Garmin Connect yet? Open that app.",
    workouts = { if (it == 1) "1 workout" else "$it workouts" },
    weekCompare = mapOf(
        PerformingState.BUILDING to "a bit more than your usual week", PerformingState.HOLDING to "like your usual week",
        PerformingState.LOWER to "less than your usual week", PerformingState.MUCH_MORE to "much more than your usual week",
    ),
    fitnessSteady = "Your fitness is steady.",
    fitnessUp = "Your fitness went up.",
    fitnessDown = "Your fitness went down.",
    noWorkoutsLine = "Your watch saw no workout in 4 weeks. Everything your watch records counts, walks and yoga too.",
    todaySession = "Today: ",
    weekShort = { w, c -> "$w this week, $c." },
    weekSoFar = { w, r -> "This week so far: $w and $r rest ${if (r == 1) "day" else "days"}. Rest days count." },
    learningPerforming = { types, days -> (if (types != null) "$types. " else "") + "Load (how hard your workouts were together): in $days days we know your usual week." },
    loadJargon = " (how hard your workouts were together)",
    hrvJargon = " (how smoothly your heart rate varies in your sleep)",
    bbJargonShort = " (your energy reserve, 0–100)",
    vo2Jargon = " (how well your body uses oxygen)",
    hrvName = "HRV",
    rhrName = "Resting heart rate",
    bbName = "Body Battery",
    inRange = ": within your normal.",
    belowRange = ": below your normal.",
    aboveRange = ": above your normal.",
    allThreeOutside = ": all three worse today.",
    nightPendingRecovery = "The HRV and resting heart rate of your last sleep are still on your watch.",
    nightPendingSleep = "Your last sleep is still on your watch.",
    noNightLine = "We skip recovery and sleep today; the rest you know.",
    learningRecovery = { "How smoothly your heart rate varies in your sleep. $it more ${if (it == 1) "day" else "days"} until we know your normal." },
    shorterThanAsked = { ", $it less than your body asked for." },
    nearlyAsked = { ", nearly what your body asked for ($it)." },
    enoughAsked = ", enough for what your body asked for.",
    stressSoFar = { " Stress so far $it." },
    stressToday = { "Stress today $it. " },
    bbFell = { f, t -> " fell from $f to $t." },
    sleepAround = { " Sleep around $it." },
    sleepDebt = { "Last 7 days together $it less sleep than needed." },
    needTonight = { " Next sleep: $it needed." },
    sixWeeks = "6 weeks",
    nights7 = "7 days",
    nightsN = { "$it ${if (it == 1) "day" else "days"}" },
    need = "- - needed",
    tonightFollows = "today follows",
    today = "today",
    noNormalYet = "no normal yet",
    learningIntro = "You can see your numbers already, without a judgement yet. Sleep works right away: your watch knows how much you need.",
    worksAlready = "works already",
    haveOf = { h, n, _ -> "$h of $n days" },
    dayN = { "day$NB$it" },
    yesterdayAnswer = mapOf(
        BodyAnswer.BETTER to "Slightly better yesterday.", BodyAnswer.SAME to "The same yesterday.", BodyAnswer.WORSE to "Reported worse yesterday.",
    ),
    usuallyGone = { "For you it usually goes after $it days." },
    nthTime = { n -> "The ${ordinalEn(n)} time we track this." },
    andOthers = { n, names -> "and $n more: $names" },
    questions = { if (it == 1) "1 question for you" else "$it questions for you" },
    howDoYouFeel = "How do you feel?",
    spotQuestion = { "Your $it: better?" },
    spotNew = "Something hurts",
    spotNewSub = "A new spot, also when stiff or sore",
    answer = "Answer",
    later = "Later",
    save = "Save",
    change = "Change",
    energyQuestion = "How much energy do you have?",
    answerWords = listOf("Better", "Same", "Worse", "Gone"),
    morePlaces = { "+$it more" },
    countsInAdvice = "Counts in your advice.",
    provisional = "Your answer gives a provisional advice.",
    counted = "Counted:",
    feltEnergy = { "you feel $it" },
    spotAnswered = { p, a -> "$p $a" },
    adviceStays = { "Your advice stays $it." },
    adviceNow = { "Your advice is now $it." },
    momentRow = "Something that coloured your day?",
    momentExamples = " Sauna, alcohol, a late meal …",
    seenForYou = "Seen for you",
    whatWorks = "What works",
    door = "All numbers and the method",
    doorPreview = { r -> listOfNotNull(r, "HRV", "resting heart rate", "Body Battery", "load", "VO2 max", "sleep", "stress").joinToString(", ") },
    back = { "‹ $it" },
    spoken = { stair, s1, s2, p, r, s -> listOfNotNull("$stair.", s1, s2, "Performance: $p.", "Recovery: $r.", "Sleep and stress: $s.").joinToString(" ") },
    answerSpoken = { d, w, c -> "$d: $w. $c" },
    cijfers = V3Cijfers(
        cijfersTitle = "All numbers",
        cijfersTail = " and the method",
        cijfersSub = { "$it, after your last sleep. Every number with your normal and where it comes from." },
        ourScore = "our score, not Garmin's",
        outOf100 = "of 100",
        thresholds = listOf("below 50 · Easy day", "50–74 · Normal day", "75+ · Good to go"),
        capSentence = { score, base, n, final ->
            "$score gives $base." + if (final != null) " ${if (n == 1) "One signal" else if (n == 2) "Two signals" else "$n signals"} ${if (n == 1) "makes" else "make"} it $final." else ""
        },
        capWeek = { score, base, final -> "$score gives $base. Your weekly verdict makes it $final." },
        againstNormal = "against your normal, 28 days",
        sourceGarmin = "Garmin",
        sourceOurs = "our calculation",
        sourceLog = "your log",
        placeWord = { below, l, h -> "${when (below) { true -> "below normal"; false -> "above normal"; null -> "within normal" }} · $l–$h" },
        spotRowDetail = { h, u, e -> h + (if (u != null) " · for you usually $u days" else "") + (if (e > 0) " ($e times before)" else "") },
        sleepNeedLine = { n, p, d -> "needed according to Garmin $n" + (if (p != null) " ($p$NB%)" else "") + (if (d != null) " · 7 days −$d" else "") },
        sleepScoreName = "Sleep score",
        sleepName = "Sleep",
        stressName = "Stress so far",
        stressNote = { n -> "average today · $n earlier days at this time" },
        load7 = "Load 7 days",
        loadAvgWeek = "Average week, 4 weeks",
        loadNormalWeek = { "Your usual week ($it weeks)" },
        loadUnmeasured = "Workouts without a load value",
        intensityMinutes = "Intensity minutes, 7 days",
        intensityOf = { t, g -> if (g == null) t else "$t of $g" },
        loadTakeaway = { s ->
            when (s) {
                PerformingState.BUILDING -> "Your last 7 days are above your usual week."
                PerformingState.MUCH_MORE -> "Your last 7 days are far above your usual week."
                PerformingState.LOWER -> "Your last 7 days are below your usual week."
                PerformingState.NO_TRAINING -> "Your watch saw no workout in 4 weeks."
                else -> "Your last 7 days are within your usual week."
            }
        },
        loadWhat = "Bars are workouts. The thick line adds up the last 7 days, the dotted line is your average week over 4 weeks. Two lines, no ratio: a ratio does not predict injuries.",
        loadLegend7 = { "7 days $it" },
        loadLegendAvg = { "avg. week $it" },
        vo2Takeaway = { v, steady, up -> "VO2 max $v: " + if (steady) "the same for 12 weeks." else if (up) "higher than 12 weeks ago." else "lower than 12 weeks ago." },
        vo2Text = "How well your body uses oxygen. It moves slowly; only 1 point in 12 weeks counts.",
        fitnessAge = "Fitness age",
        fitnessAgeValue = { a, r -> if (r == null) a else "$a (you are $r)" },
        methodTitle = "Method",
        method = listOf(
            "Your normal" to " = your average over 28 days ± the spread. Recovery from 14 days, your usual week from 28 days. Sleep from the first day (Garmin's sleep need).",
            "Recovery" to ": Recovered = HRV, resting heart rate and Body Battery in order; Still recovering = one or two not; Behind = all three not, or one far outside your normal. In order = not on the wrong side of your normal and not clearly worse than your last 7 days.",
            "Performance" to ": your 7 days against your usual week (middle half of your last 8 weeks). More is not better: 'much more than usual' always sits next to your advice.",
            "Body" to " = what you log. 'Usually' is your own median, only from 3 earlier times.",
        ),
        methodFoot = "Fixed rules, no AI. Associations, not a diagnosis. In doubt about pain, ask a physio or your GP.",
        watZieJe = "What am I seeing?",
    ),
    domainLede = "The same words as on Today; here with the numbers behind them.",
    recoveryWhat = "Each dot is a day; the band in the same colour is your normal over 28 days. Today is the big dot.",
    sleepWhat = "Each bar is one day's sleep; the dotted line is what your body needed according to Garmin.",
    healPage = V3HealPage(
        since = { w, d -> "since $w $d" },
        healLede = { "Day$NB$it." },
        healLedeTail = { r -> if (r != null) " For you it usually goes after $r days." else " We keep track." },
        healReported = { "Yesterday you reported $it." },
        curveTakeaway = { e, u ->
            if (u != null) "The grey area: where it was usually over the $e times before." else if (e > 0) "The ${ordinalEn(e + 1)} time we track this." else "The first time we track this."
        },
        curveWhat = "The thick line with circles is this time, how it felt each day. The grey area is when it was usually over for you.",
        curveAxis = "days since it started →",
        severityAxis = listOf("gone", "mild", "moderate", "severe"),
        todayQ = "today?",
        usuallyGoneLabel = "usually gone",
        healQuestion = { "How is your $it today?" },
        together = "What coincides for you",
        fromLog = "from your body log",
        patternLine = { s, w -> if (w) "After $s you report 'worse' more often." else "After $s you report 'better' more often." },
        patternCount = { n, of -> "$n of $of times · an association, not proof" },
        physio = "Getting worse, or not gone after 7 days? Then ask a physiotherapist or your GP.",
        reported = "What you reported",
        withSession = "with that day's workout",
        notAnswered = "Not answered yet",
        rest = "rest",
        earlier = "Earlier times",
        earlierCount = { "$it${NB}times · hence${NB}'usually'" },
        earlierCountClosed = { "$it${NB}times" },
        days = { if (it == 1) "1 day" else "$it days" },
    ),
    verloop = V3Verloop(
        verloopTop = { "week $it" },
        verloopLede = { p, r, s ->
            val parts = listOfNotNull(p?.lowercase(), r?.let { "recovery ${it.lowercase()}" }, s?.let { if (it == 0) "no short sleep" else if (it == 1) "1 short sleep" else "$it short sleeps" })
            if (parts.isEmpty()) "This week." else "This week: " + parts.joinToString(", ") + "."
        },
        slopeTitle = "You now, and 4 weeks ago",
        slopeSub = "7-day average",
        slopeNames = mapOf(
            SlopeMetric.RESTING_HR to ("Resting heart rate" to "bpm"), SlopeMetric.HRV to ("HRV" to "ms"), SlopeMetric.VO2_MAX to ("VO2 max" to "Garmin"),
            SlopeMetric.SLEEP_DURATION to ("Sleep" to "per day"), SlopeMetric.PAIN_DAYS to ("Pain days" to "per 4 weeks"),
        ),
        slopeNow = "now",
        slopeTakeaway = { changed, stable ->
            if (changed.isEmpty()) "Everything is the same as 4 weeks ago."
            else "Compared with 4 weeks ago: " + changed.joinToString(" and ") + "." + if (stable) " The rest is the same." else ""
        },
        slopeChange = { m, d ->
            when (m) {
                SlopeMetric.RESTING_HR -> "your resting heart rate is " + (if (d == TrendDirection.UP) "higher" else "lower")
                SlopeMetric.HRV -> "your HRV is " + (if (d == TrendDirection.UP) "higher" else "lower")
                SlopeMetric.VO2_MAX -> "your VO2 max is " + (if (d == TrendDirection.UP) "higher" else "lower")
                SlopeMetric.SLEEP_DURATION -> "you sleep " + (if (d == TrendDirection.UP) "longer" else "shorter")
                else -> "you had " + (if (d == TrendDirection.UP) "more" else "fewer") + " pain days"
            }
        },
        slopeWhat = { "Left the average of $it, right of the last 7 days. You against yourself, never against others." },
        perWeek = "Per week",
        perWeekSub = "answers and verdict",
        thisWeek = "This week",
        lastWeek = "Last week",
        weekNumber = { "Week $it" },
        recoveredMornings = { n, of -> "$n of $of mornings recovered" },
        shortNights = { if (it == 0) "no short sleep" else if (it == 1) "1 short sleep" else "$it short sleeps" },
        verloopSport = { sport, n, km, load -> listOfNotNull("$sport ${if (n == 1) "once" else "$n${NB}times"}", km?.let { "$it${NB}km" }, load?.let { "load $it" }) },
        verloopMoreSports = { "+$it more" },
        perDay = "Per day",
        perDaySub = "sport · readiness",
    ),
)

private fun ordinalEn(n: Int): String = when {
    n % 100 in 11..13 -> "${n}th"
    n % 10 == 1 -> "${n}st"
    n % 10 == 2 -> "${n}nd"
    n % 10 == 3 -> "${n}rd"
    else -> "${n}th"
}

/** Hours and minutes with no-break spaces: "6 u 12" / "6 h 12" (§9.3). */
fun Lang.hm(minutes: Int): String = if (this == Lang.NL) nlHm(minutes) else "${minutes / 60}${NB}h$NB${(minutes % 60).toString().padStart(2, '0')}"

val Lang.v3: V3Dict get() = if (this == Lang.NL) NlV3 else EnV3

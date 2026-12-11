package dev.garmincoach.mobile.i18n

import dev.garmincoach.mobile.api.CallLevel

// Words of the design v2 app (docs/design/v2/system.md §7, §9 and the final mockups). NL is the mock's copy; EN mirrors
// it in the web's English tone. Same rule as Dict: every argument required, so a missing key fails to compile.

class BandWords(val below: String, val slightlyBelow: String, val within: String, val slightlyAbove: String, val above: String)

class V2Dict(
    val callAdvice: String,
    /** Word scale order: REST, EASY, NORMAL, GO (the call's short words). */
    val wordScale: List<CallLevel>,
    val wordScaleA11y: (word: String, step: Int, of: Int) -> String,
    val why: (score: String?) -> String,
    /** HARD_YESTERDAY in v2 form: "**Basketbal gisteren** was een zware sessie". */
    val hardBold: (type: String) -> String,
    val hardRest: String,
    val lastNight: String,
    val readoutSleep: String,
    val readoutHrv: String,
    val readoutRhr: String,
    val readoutBb: String,
    val unitScore: String,
    val unitAtWake: String,
    val bands: BandWords,
    val watZieJe: String,
    val readoutsExplain: (below: List<String>, above: List<String>, missing: List<String>) -> String,
    /** Shown under "—" when Garmin has not delivered last night's value yet. */
    val notYetIn: String,
    val yourMorning: String,
    val showAll: String,
    val energyQuestion: String,
    /** 1..5. */
    val energyWords: List<String>,
    val sinceShort: (weekday: String) -> String,
    val saveCheckIn: (answers: Int) -> String,
    val saved: String,
    val lastWorkout: String,
    val all: String,
    val yesterdaySuffix: String,
    val avgBpm: (bpm: String) -> String,
    val noRoute: String,
    val morningPending: (date: String) -> String,
    val morningHrv: (size: String, lower: Boolean) -> String,
    val morning2Tomorrow: String,
    val body: String,
    val journalLink: String,
    val spotsMarked: (n: Int) -> String,
    val momentHeader: (yesterday: Boolean) -> String,
    val momentRelaxed: String,
    val momentStressful: String,
    val heartRateClause: (size: String, below: Boolean) -> String,
    val momentQuestion: (name: String, time: String, impact: String, hr: String?) -> String,
    val nap: String,
    val other: String,
    val momentFoot: String,
    val readiness: String,
    val ourScore: String,
    val together: (score: String) -> String,
    val pointsOf: (points: String, max: String) -> String,
    val writtenSum: (score: String, parts: String, exact: String) -> String,
    val rangeLabels: List<String>,
    val yourNormal: (low: String, high: String) -> String,
    val tonight: (value: String) -> String,
    val axisLower: String,
    val axisNone: String,
    val axisHigher: String,
    val normalLabel: String,
    val meanPill: (value: String) -> String,
    val loading: String,
    val errorTitle: String,
    val errorCause: String,
    val retry: String,
    val changeServer: String,
    val stale: (time: String) -> String,
    val warming: (nights: Int) -> String,
    val warmingCount: (have: Int, of: Int) -> String,
    val syncedAt: (time: String) -> String,
    val back: (to: String) -> String,
)

private fun nlList(items: List<String>) = if (items.size <= 1) items.joinToString("") else items.dropLast(1).joinToString(", ") + " en " + items.last()
private fun enList(items: List<String>) = if (items.size <= 1) items.joinToString("") else items.dropLast(1).joinToString(", ") + " and " + items.last()
private fun cap(s: String) = s.replaceFirstChar { it.uppercaseChar() }

val NlV2 = V2Dict(
    callAdvice = "Advies voor vandaag",
    wordScale = listOf(CallLevel.REST, CallLevel.EASY, CallLevel.NORMAL, CallLevel.GO),
    wordScaleA11y = { word, step, of -> "Advies: $word, stap $step van $of" },
    why = { score -> if (score == null) "Waarom: gereedheid en je laatste slaap" else "Waarom: gereedheid $score en je laatste slaap" },
    hardBold = { t -> "$t gisteren" }, hardRest = " was een zware sessie",
    lastNight = "Je laatste slaap · tegen je normaal",
    readoutSleep = "Slaap", readoutHrv = "HRV", readoutRhr = "Rusthartslag", readoutBb = "Body Battery",
    unitScore = "score", unitAtWake = "bij wakker",
    bands = BandWords("onder normaal", "iets onder normaal", "binnen normaal", "iets boven normaal", "boven normaal"),
    watZieJe = "Wat zie je?",
    notYetIn = "nog niet binnen",
    readoutsExplain = { below, above, missing ->
        val base = "Elke lijn is 7 dagen, de stip is vandaag. Het vlak in dezelfde kleur is jouw normaal over 28 dagen."
        val pending = if (missing.isEmpty()) "" else
            " ${cap(nlList(missing))} van vandaag ${if (missing.size == 1) "is" else "zijn"} nog niet binnen van Garmin; dat komt bij een volgende synchronisatie."
        val notice = when {
            below.isEmpty() && above.isEmpty() -> "Vandaag liggen ze allemaal binnen die baan."
            above.isEmpty() -> "${cap(nlList(below))} ${if (below.size == 1) "ligt" else "liggen"} vandaag onder die baan."
            below.isEmpty() -> "${cap(nlList(above))} ${if (above.size == 1) "ligt" else "liggen"} vandaag boven die baan."
            else -> "${cap(nlList(below))} ${if (below.size == 1) "ligt" else "liggen"} vandaag onder die baan, ${nlList(above)} erboven."
        }
        "$base $notice$pending"
    },
    yourMorning = "Jouw ochtend", showAll = "Alles tonen",
    energyQuestion = "Hoeveel energie heb je?",
    energyWords = listOf("Leeg", "Moe", "Oké", "Fris", "Vol"),
    sinceShort = { w -> "sinds $w" },
    saveCheckIn = { n -> "Check-in opslaan ($n ${if (n == 1) "antwoord" else "antwoorden"})" },
    saved = "Opgeslagen.",
    lastWorkout = "Laatste training", all = "Alle", yesterdaySuffix = "(gisteren)",
    avgBpm = { b -> "gem. $b bpm" }, noRoute = "geen route",
    morningPending = { d -> "Je herstel verschijnt hier na de synchronisatie van $d." },
    morningHrv = { size, lower -> "Vanochtend: HRV $size ms ${if (lower) "lager" else "hoger"} dan je 7-daggemiddelde." },
    morning2Tomorrow = "Ochtend 2 volgt morgen.",
    body = "Lichaam", journalLink = "Dagboek",
    spotsMarked = { n -> if (n == 0) "Niets gemarkeerd" else "$n ${if (n == 1) "plek" else "plekken"} gemarkeerd" },
    momentHeader = { y -> "Dagboek · een moment van ${if (y) "gisteren" else "vandaag"}" },
    momentRelaxed = "Erg ontspannen", momentStressful = "Een stressvol moment om",
    heartRateClause = { size, below -> "Je hartslag lag $size bpm ${if (below) "onder" else "boven"} je normaal voor dat tijdstip." },
    momentQuestion = { name, time, impact, hr -> "$name, $time ($impact). ${hr?.let { "$it " } ?: ""}Wat was het?" },
    nap = "Een dutje", other = "Iets anders",
    momentFoot = "Eén tik bewaart het. Later zie je in Wat werkt wat het doet.",
    readiness = "Gereedheid", ourScore = "Onze score, niet die van Garmin",
    together = { s -> "Samen $s van 100" },
    pointsOf = { p, m -> "$p van $m punten" },
    writtenSum = { s, parts, exact -> "$s = $parts ($exact, afgerond)" },
    rangeLabels = listOf("7 d", "4 w", "3 m", "1 j"),
    yourNormal = { l, h -> "jouw normaal $l–$h" },
    tonight = { v -> "vandaag $v" },
    axisLower = "← lager", axisNone = "geen verschil", axisHigher = "hoger →",
    normalLabel = "je normaal", meanPill = { v -> "gem. $v" },
    loading = "Laden",
    errorTitle = "Kan je server niet bereiken",
    errorCause = "Controleer of de server draait en of je op hetzelfde netwerk zit.",
    retry = "Probeer opnieuw", changeServer = "Serveradres aanpassen",
    stale = { t -> "Gegevens van $t." },
    warming = { n -> "Nog ongeveer $n ${if (n == 1) "dag" else "dagen"} tot je normaal bekend is." },
    warmingCount = { h, o -> "$h van $o dagen" },
    syncedAt = { t -> "Gesynchroniseerd om $t" },
    back = { to -> to },
)

val EnV2 = V2Dict(
    callAdvice = "Today's call",
    wordScale = listOf(CallLevel.REST, CallLevel.EASY, CallLevel.NORMAL, CallLevel.GO),
    wordScaleA11y = { word, step, of -> "Call: $word, step $step of $of" },
    why = { score -> if (score == null) "Why: readiness and your last sleep" else "Why: readiness $score and your last sleep" },
    hardBold = { t -> "$t yesterday" }, hardRest = " was a hard session",
    lastNight = "Your last sleep · against your usual",
    readoutSleep = "Sleep", readoutHrv = "HRV", readoutRhr = "Resting HR", readoutBb = "Body Battery",
    unitScore = "score", unitAtWake = "at wake",
    bands = BandWords("below usual", "a bit below usual", "within usual", "a bit above usual", "above usual"),
    watZieJe = "What do you see?",
    notYetIn = "not in yet",
    readoutsExplain = { below, above, missing ->
        val base = "Each line is 7 days, the dot is today. The band in the same colour is your usual over 28 days."
        val pending = if (missing.isEmpty()) "" else
            " Today's ${enList(missing)} ${if (missing.size == 1) "is" else "are"} not in from Garmin yet; it arrives with a later sync."
        val notice = when {
            below.isEmpty() && above.isEmpty() -> "Today they are all inside that band."
            above.isEmpty() -> "${cap(enList(below))} ${if (below.size == 1) "is" else "are"} below that band today."
            below.isEmpty() -> "${cap(enList(above))} ${if (above.size == 1) "is" else "are"} above that band today."
            else -> "${cap(enList(below))} ${if (below.size == 1) "is" else "are"} below that band today, ${enList(above)} above it."
        }
        "$base $notice$pending"
    },
    yourMorning = "Your morning", showAll = "Show all",
    energyQuestion = "How much energy do you have?",
    energyWords = listOf("Empty", "Tired", "OK", "Fresh", "Full"),
    sinceShort = { w -> "since $w" },
    saveCheckIn = { n -> "Save check-in ($n ${if (n == 1) "answer" else "answers"})" },
    saved = "Saved.",
    lastWorkout = "Last workout", all = "All", yesterdaySuffix = "(yesterday)",
    avgBpm = { b -> "avg $b bpm" }, noRoute = "no route",
    morningPending = { d -> "Your recovery appears here after the sync of $d." },
    morningHrv = { size, lower -> "This morning: HRV $size ms ${if (lower) "lower" else "higher"} than your 7-day average." },
    morning2Tomorrow = "Morning 2 follows tomorrow.",
    body = "Body", journalLink = "Journal",
    spotsMarked = { n -> if (n == 0) "Nothing marked" else "$n ${if (n == 1) "spot" else "spots"} marked" },
    momentHeader = { y -> "Journal · a moment from ${if (y) "yesterday" else "today"}" },
    momentRelaxed = "Very relaxed", momentStressful = "A stressful moment at",
    heartRateClause = { size, below -> "Your heart rate was $size bpm ${if (below) "below" else "above"} your usual for that time." },
    momentQuestion = { name, time, impact, hr -> "$name, $time ($impact). ${hr?.let { "$it " } ?: ""}What was it?" },
    nap = "A nap", other = "Something else",
    momentFoot = "One tap saves it. Later, What works shows what it does.",
    readiness = "Readiness", ourScore = "Our score, not Garmin's",
    together = { s -> "Together $s of 100" },
    pointsOf = { p, m -> "$p of $m points" },
    writtenSum = { s, parts, exact -> "$s = $parts ($exact, rounded)" },
    rangeLabels = listOf("7 d", "4 w", "3 m", "1 y"),
    yourNormal = { l, h -> "your usual $l–$h" },
    tonight = { v -> "today $v" },
    axisLower = "← lower", axisNone = "no difference", axisHigher = "higher →",
    normalLabel = "your usual", meanPill = { v -> "avg $v" },
    loading = "Loading",
    errorTitle = "Can't reach your server",
    errorCause = "Check that the server is running and that you are on the same network.",
    retry = "Try again", changeServer = "Change server address",
    stale = { t -> "Data from $t." },
    warming = { n -> "About $n more ${if (n == 1) "day" else "days"} until your usual is known." },
    warmingCount = { h, o -> "$h of $o days" },
    syncedAt = { t -> "Synced at $t" },
    back = { to -> to },
)

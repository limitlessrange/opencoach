package dev.garmincoach.mobile.i18n

import dev.garmincoach.mobile.api.Agreement
import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.api.HistoryRange
import dev.garmincoach.mobile.api.ReadinessBand
import dev.garmincoach.mobile.api.TrendDirection
import dev.garmincoach.mobile.api.TrendMetric

// Words of Dagen (day list + day details, design v2 mock `day`). NL first (glossary docs/design/glossary-nl.md, informal
// "je"), EN mirrors it. Sentences are filled from structured API fields in text/DaysText.kt; nothing here is free text
// from the server. Words that already exist (factor names, energy words, band words, "Wat zie je?") are read from
// Dict / V2Dict, not repeated.

/** Garmin's sleep length prefix in a feedback code (POSITIVE_LONG_AND_DEEP ...). */
enum class SleepLength { LONG_AND, LONG_BUT, SHORT_BUT, SHORT_AND }

interface DaysDict {
    val listSubtitle: String
    val detailSubtitle: String
    val prevDay: String
    val nextDay: String
    val showMoreDays: (days: Int) -> String
    val noScore: String
    val listEmpty: String
    val listEmptySentence: String
    val dayRowA11y: (date: String, score: String?, band: String?) -> String

    // Readiness receipt
    val readinessHeader: String
    val outOf100: String
    /** "50–74" etc., per band. */
    val bandRange: Map<ReadinessBand, String>
    val receiptTakeaway: (score: String, band: String, costly: List<String>, fine: List<String>) -> String
    val noReadiness: String
    val writtenSum: (score: String, parts: String, exact: String?) -> String
    val slotNote: (today: Boolean) -> String
    val loadWithin: String
    val loadAbove: String
    val loadBelow: String
    val arithmetic: (subScore: String, weightPercent: String, points: String) -> String
    val togetherLabel: String
    val ofHundred: String
    val receiptFoot: (low: String, high: String) -> String
    /** A MISSING factor's points: its weight goes to the other factors that day (ADR 0004). */
    val notCounted: String
    /** Warming up without a number of nights from the API. */
    val warmingUnknown: String
    /** The load's warming up, in days (ADR 0004 R6). */
    val warmingDays: (days: Int) -> String
    val warmingDaysCount: (have: Int, of: Int) -> String
    /** The factor in a running sentence: "slaap", "HRV", ... (lower case where Dutch wants it). */
    val factorInText: Map<FactorKey, String>

    // Explained chart
    val chartHeader: (name: String, range: HistoryRange) -> String
    val chartSubject: Map<FactorKey, String>
    /** direction: −1 fell, 0 stayed, +1 rose; clauses: "onder je normaal", "je laagste in 4 weken". */
    val chartTakeaway: (subject: String, direction: Int, today: Boolean, value: String, clauses: List<String>) -> String
    val chartNoValue: (today: Boolean) -> String
    val placeClause: (direction: Int) -> String
    val superlative: (lowest: Boolean, range: HistoryRange) -> String
    val chartWatZieJe1: String
    val chartAllIn: String
    val chartSomeIn: (inBand: Int, of: Int) -> String
    val chartNoBand: String
    val chartToday: (direction: Int, today: Boolean) -> String
    val keyAverage: String
    val keyNight: String
    val keyNormal: String
    val pill: (today: Boolean, date: String, value: String) -> String
    val axisToday: String
    val chartA11y: (name: String, nights: Int, low: String?, high: String?, unitLong: String, last: String?, today: Boolean) -> String
    val unitLong: Map<FactorKey, String>

    // 14 nights
    val nightsHeader: String
    val nightsName: Map<FactorKey, String>
    val nightsTakeaway: (below: List<String>, above: List<String>, within: List<String>, today: Boolean) -> String
    val placeShort: (direction: Int) -> String
    val nightsHint: String

    // Jouw ochtend
    val energyLabel: String
    val measuresLabel: String
    val agreement: Map<Agreement, String>
    val noCheckin: String

    // So far
    val soFarHeader: (time: String) -> String
    val wholeDayHeader: String
    val steps: String
    val stepGoal: (goal: String) -> String
    val stress: String
    val intensity: String
    val intensityGoal: (goal: String) -> String
    val bodyBattery: String
    val chargedDrained: (charged: String?, drained: String?) -> String

    // Trends
    val trendsHeader: String
    val trendSubject: Map<TrendMetric, String>
    val trendSentence: (subject: String, direction: TrendDirection, recent: String, long: String) -> String
    val trendNotEnough: (subject: String, n: Int, min: Int) -> String

    // Sleep
    val sleepHeader: String
    val sleepDuration: String
    val sleepNeed: (need: String) -> String
    val sleepStages: (deep: String, light: String, rem: String, awake: String) -> String
    val sleepFeedbackSentence: (length: SleepLength?, quality: String) -> String
    val sleepQuality: Map<String, String>
    val sleepInsight: Map<String, String>
}

private fun nlList(items: List<String>) = if (items.size <= 1) items.joinToString("") else items.dropLast(1).joinToString(", ") + " en " + items.last()
private fun enList(items: List<String>) = if (items.size <= 1) items.joinToString("") else items.dropLast(1).joinToString(", ") + " and " + items.last()
private fun cap(s: String) = s.replaceFirstChar { it.uppercaseChar() }

object NlDays : DaysDict {
    override val listSubtitle = "Gereedheid per dag"
    override val detailSubtitle = "Gereedheid en je laatste slaap"
    override val prevDay = "Vorige dag"
    override val nextDay = "Volgende dag"
    override val showMoreDays = { n: Int -> "Toon $n dagen" }
    override val noScore = "geen score"
    override val listEmpty = "Nog geen dagen"
    override val listEmptySentence = "Na de eerste synchronisatie staat hier elke dag met zijn gereedheid."
    override val dayRowA11y = { date: String, score: String?, band: String? ->
        if (score == null) "$date, geen score" else "$date, gereedheid $score${band?.let { ", $it" } ?: ""}"
    }

    override val readinessHeader = "Gereedheid · onze score, niet die van Garmin"
    override val outOf100 = "/100"
    override val bandRange = mapOf(ReadinessBand.TAKE_IT_EASY to "< 50", ReadinessBand.MODERATE to "50–74", ReadinessBand.READY to "≥ 75")
    override val receiptTakeaway = { score: String, band: String, costly: List<String>, fine: List<String> ->
        buildString {
            append("$score van 100: ${band.lowercase()}.")
            if (costly.isNotEmpty()) {
                append(" ${cap(nlList(costly))} ${if (costly.size == 1) "kost" else "kosten"} de meeste punten")
                if (fine.isNotEmpty()) append("; je ${nlList(fine)} ${if (fine.size == 1) "is" else "zijn"} in orde")
                append(".")
            }
        }
    }
    override val noReadiness = "Nog geen gereedheid voor deze dag: er ontbreken metingen."
    override val writtenSum = { score: String, parts: String, exact: String? -> "$score = $parts" + (exact?.let { " ($it, afgerond)" } ?: "") }
    override val slotNote = { today: Boolean -> "Elk vak is zo breed als het maximum van die factor; gevuld = de punten van ${if (today) "vandaag" else "die dag"}." }
    override val loadWithin = "binnen veilig bereik"
    override val loadAbove = "boven veilig bereik"
    override val loadBelow = "onder veilig bereik"
    override val arithmetic = { sub: String, w: String, p: String -> "Deelscore $sub × $w = $p punten" }
    override val togetherLabel = "Samen"
    override val ofHundred = "van 100"
    override val receiptFoot = { l: String, h: String -> "Baan = jouw normaal over 28 dagen; belasting: veilig bereik $l–$h. Tik een rij voor de rekensom." }
    override val notCounted = "telt niet mee"
    override val warmingUnknown = "Je normaal wordt nog opgebouwd."
    override val warmingDays = { n: Int -> "Nog ongeveer $n ${if (n == 1) "dag" else "dagen"} tot je belasting bekend is." }
    override val warmingDaysCount = { h: Int, o: Int -> "$h van $o dagen" }
    override val factorInText = mapOf(
        FactorKey.SLEEP to "slaap", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "rusthartslag",
        FactorKey.BODY_BATTERY to "Body Battery", FactorKey.LOAD to "belasting",
    )

    override val chartHeader = { name: String, r: HistoryRange -> "$name · ${r.days} dagen" }
    override val chartSubject = mapOf(
        FactorKey.SLEEP to "Je slaapscore", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "Je rusthartslag",
        FactorKey.BODY_BATTERY to "Je Body Battery bij wakker worden",
    )
    override val chartTakeaway = { subject: String, direction: Int, today: Boolean, value: String, clauses: List<String> ->
        val verb = when { direction < 0 -> "zakte"; direction > 0 -> "steeg"; else -> "bleef" }
        val prep = if (direction == 0) "op" else "naar"
        "$subject $verb ${if (today) "vandaag" else "die dag"} $prep $value" + (if (clauses.isEmpty()) "" else ": ${nlList(clauses)}") + "."
    }
    override val chartNoValue = { today: Boolean -> "Geen meting ${if (today) "vandaag" else "voor die dag"}." }
    override val placeClause = { d: Int -> when { d < 0 -> "onder je normaal"; d > 0 -> "boven je normaal"; else -> "binnen je normaal" } }
    override val superlative = { lowest: Boolean, r: HistoryRange ->
        val window = when (r) { HistoryRange.WEEK -> "7 dagen"; HistoryRange.FOUR_WEEKS -> "4 weken"; HistoryRange.THREE_MONTHS -> "3 maanden"; HistoryRange.YEAR -> "een jaar" }
        "je ${if (lowest) "laagste" else "hoogste"} in $window"
    }
    override val chartWatZieJe1 = "De dikke lijn is je 7-daggemiddelde, de stippen zijn losse dagen."
    override val chartAllIn = "Tot de dag ervoor lag alles in het vlak van je normaal."
    override val chartSomeIn = { k: Int, n: Int -> "Van de $n dagen ervoor lagen er $k in het vlak van je normaal." }
    override val chartNoBand = "Er is nog geen vlak van je normaal: je normaal wordt nog opgebouwd."
    override val chartToday = { d: Int, today: Boolean ->
        val w = if (today) "Vandaag" else "Die dag"
        when { d < 0 -> "$w viel de stip eronder."; d > 0 -> "$w lag de stip erboven."; else -> "$w lag de stip in de baan." }
    }
    override val keyAverage = "7-daggemiddelde"
    override val keyNight = "per dag"
    override val keyNormal = "jouw normaal"
    override val pill = { today: Boolean, date: String, v: String -> if (today) "vandaag $v" else "$date $v" }
    override val axisToday = "vandaag"
    override val chartA11y = { name: String, nights: Int, low: String?, high: String?, unit: String, last: String?, today: Boolean ->
        buildString {
            append("$name, $nights dagen.")
            if (low != null && high != null) append(" Jouw normaal $low tot $high${if (unit.isEmpty()) "" else " $unit"}.")
            if (last != null) append(" ${if (today) "Vandaag" else "Die dag"} $last.")
        }
    }
    override val unitLong = mapOf(FactorKey.SLEEP to "", FactorKey.HRV to "milliseconden", FactorKey.RESTING_HR to "slagen per minuut", FactorKey.BODY_BATTERY to "")

    override val nightsHeader = "Afgelopen 14 dagen, onder elkaar"
    override val nightsName = mapOf(FactorKey.SLEEP to "Slaap", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "Rusthartslag", FactorKey.BODY_BATTERY to "Body Battery bij wakker worden")
    override val nightsTakeaway = { below: List<String>, above: List<String>, within: List<String>, today: Boolean ->
        val w = if (today) "Vandaag" else "Die dag"
        fun verb(items: List<String>) = if (items.size == 1) "lag" else "lagen"
        when {
            below.isEmpty() && above.isEmpty() -> "$w ${verb(within)} ${nlList(within)} binnen je normaal."
            above.isEmpty() -> "$w ${verb(below)} ${nlList(below)} onder je normaal."
            below.isEmpty() -> "$w ${verb(above)} ${nlList(above)} boven je normaal."
            else -> "$w ${verb(below)} ${nlList(below)} onder je normaal, en ${verb(above)} ${nlList(above)} erboven."
        }
    }
    override val placeShort = { d: Int -> when { d < 0 -> "onder"; d > 0 -> "boven"; else -> "binnen" } }
    override val nightsHint = "Tik een rij om die meting in de grafiek hierboven te zien."

    override val energyLabel = "Jouw energie"
    override val measuresLabel = "Wat je metingen zeggen"
    override val agreement = mapOf(
        Agreement.SAME to "Je gevoel en je metingen zeggen hetzelfde.",
        Agreement.YOU_HIGHER to "Je voelt je beter dan je metingen zeggen.",
        Agreement.YOU_LOWER to "Je voelt je slechter dan je metingen zeggen.",
    )
    override val noCheckin = "Geen check-in voor deze dag."

    override val soFarHeader = { t: String -> "Vandaag tot nu toe · $t" }
    override val wholeDayHeader = "De hele dag"
    override val steps = "Stappen"
    override val stepGoal = { g: String -> "doel $g" }
    override val stress = "Stress"
    override val intensity = "Intensiteitsminuten"
    override val intensityGoal = { g: String -> "doel $g per week" }
    override val bodyBattery = "Body Battery"
    override val chargedDrained = { c: String?, d: String? -> listOfNotNull(c?.let { "+$it opgeladen" }, d?.let { "−$it verbruikt" }).joinToString(", ") }

    override val trendsHeader = "Trends in woorden · 30 dagen"
    override val trendSubject = mapOf(
        TrendMetric.RESTING_HR to "Je rusthartslag", TrendMetric.HRV to "Je HRV", TrendMetric.SLEEP_SCORE to "Je slaapscore",
        TrendMetric.SLEEP_DURATION to "Je slaapduur", TrendMetric.BODY_BATTERY_AT_WAKE to "Je Body Battery bij wakker worden",
    )
    override val trendSentence = { s: String, d: TrendDirection, recent: String, long: String ->
        val verb = when (d) { TrendDirection.UP -> "stijgt"; TrendDirection.DOWN -> "daalt"; else -> "is stabiel" }
        "$s $verb: gemiddeld $recent de laatste 30 dagen, tegen $long over 6 maanden."
    }
    override val trendNotEnough = { s: String, n: Int, min: Int -> "$s: nog te weinig gegevens ($n van $min dagen)." }

    override val sleepHeader = "Je slaap"
    override val sleepDuration = "Slaapduur"
    override val sleepNeed = { n: String -> "behoefte $n" }
    override val sleepStages = { deep: String, light: String, rem: String, awake: String -> "diep $deep · licht $light · REM $rem · wakker $awake" }
    override val sleepFeedbackSentence = { length: SleepLength?, q: String ->
        when (length) {
            SleepLength.LONG_AND -> "Lange slaap, $q."
            SleepLength.LONG_BUT -> "Lange slaap, maar $q."
            SleepLength.SHORT_BUT -> "Korte slaap, maar $q."
            SleepLength.SHORT_AND -> "Korte slaap, $q."
            null -> "Je slaap: $q."
        }
    }
    override val sleepQuality = mapOf(
        "HIGHLY_RECOVERING" to "zeer herstellend", "OPTIMAL_STRUCTURE" to "een ideale opbouw", "RECOVERING" to "goed herstellend",
        "DEEP" to "veel diepe slaap", "REFRESHING" to "verfrissend", "CONTINUOUS" to "ononderbroken", "CALM" to "rustig",
        "NOT_RESTORATIVE" to "weinig herstellend", "LIGHT" to "vooral lichte slaap", "NOT_REFRESHING" to "niet verfrissend",
        "DISCONTINUOUS" to "onderbroken", "RESTLESS" to "onrustig", "POOR_QUALITY" to "van matige kwaliteit",
        "POOR_STRUCTURE" to "met een zwakke opbouw", "NOT_ENOUGH_REM" to "te weinig REM", "TOO_MUCH_REM" to "veel REM",
        "NONRECOVERING" to "niet herstellend",
    )
    override val sleepInsight = mapOf(
        "POSITIVE_ACCLIMATIZATION_IN_PROGRESS" to "Je lichaam wende aan een nieuwe omgeving en dat ging goed.",
        "NEGATIVE_ACCLIMATIZATION_IN_PROGRESS" to "Wennen aan een nieuwe omgeving kostte je slaap wat.",
        "POSITIVE_STRESSFUL_DAY" to "Ondanks een drukke dag sliep je goed.",
        "POSITIVE_RESTFUL_DAY" to "Een rustige dag hielp je slaap.",
        "POSITIVE_RESTFUL_EVENING" to "Een rustige avond hielp je slaap.",
        "POSITIVE_EXERCISE" to "Je training hielp je slaap.",
        "POSITIVE_DAILY_ACTIVITY" to "Een actieve dag hielp je slaap.",
        "POSITIVE_LATE_BED_TIME" to "Je ging laat naar bed, maar sliep toch goed.",
        "NEGATIVE_VERY_STRENUOUS_EXERCISE" to "Een zeer zware training woog door op je slaap.",
        "NEGATIVE_LATE_STRENUOUS_EXERCISE" to "Een late, zware training woog door op je slaap.",
        "NEGATIVE_STRENUOUS_EXERCISE" to "Een zware training woog door op je slaap.",
        "NEGATIVE_LATE_EXERCISE" to "Een late training woog door op je slaap.",
        "NEGATIVE_HIGHLY_STRESSFUL_DAY" to "Een zeer stressvolle dag woog door op je slaap.",
        "NEGATIVE_STRESSFUL_DAY" to "Een stressvolle dag woog door op je slaap.",
        "NEGATIVE_INACTIVE_DAY" to "Een inactieve dag woog door op je slaap.",
        "NEGATIVE_LATE_BED_TIME" to "Laat naar bed gaan woog door op je slaap.",
    )
}

object EnDays : DaysDict {
    override val listSubtitle = "Readiness per day"
    override val detailSubtitle = "Readiness and your last sleep"
    override val prevDay = "Previous day"
    override val nextDay = "Next day"
    override val showMoreDays = { n: Int -> "Show $n days" }
    override val noScore = "no score"
    override val listEmpty = "No days yet"
    override val listEmptySentence = "After the first sync, every day shows here with its readiness."
    override val dayRowA11y = { date: String, score: String?, band: String? ->
        if (score == null) "$date, no score" else "$date, readiness $score${band?.let { ", $it" } ?: ""}"
    }

    override val readinessHeader = "Readiness · our score, not Garmin's"
    override val outOf100 = "/100"
    override val bandRange = mapOf(ReadinessBand.TAKE_IT_EASY to "< 50", ReadinessBand.MODERATE to "50–74", ReadinessBand.READY to "≥ 75")
    override val receiptTakeaway = { score: String, band: String, costly: List<String>, fine: List<String> ->
        buildString {
            append("$score of 100: ${band.lowercase()}.")
            if (costly.isNotEmpty()) {
                append(" ${cap(enList(costly))} ${if (costly.size == 1) "costs" else "cost"} the most points")
                if (fine.isNotEmpty()) append("; your ${enList(fine)} ${if (fine.size == 1) "is" else "are"} fine")
                append(".")
            }
        }
    }
    override val noReadiness = "No readiness for this day yet: measurements are missing."
    override val writtenSum = { score: String, parts: String, exact: String? -> "$score = $parts" + (exact?.let { " ($it, rounded)" } ?: "") }
    override val slotNote = { today: Boolean -> "Each slot is as wide as that factor's maximum; filled = ${if (today) "today's" else "that day's"} points." }
    override val loadWithin = "within the safe range"
    override val loadAbove = "above the safe range"
    override val loadBelow = "below the safe range"
    override val arithmetic = { sub: String, w: String, p: String -> "Sub-score $sub × $w = $p points" }
    override val togetherLabel = "Together"
    override val ofHundred = "of 100"
    override val receiptFoot = { l: String, h: String -> "Band = your usual over 28 days; load: safe range $l–$h. Tap a row for the sum." }
    override val notCounted = "not counted"
    override val warmingUnknown = "Your usual is still being built."
    override val warmingDays = { n: Int -> "About $n more ${if (n == 1) "day" else "days"} until your load is known." }
    override val warmingDaysCount = { h: Int, o: Int -> "$h of $o days" }
    override val factorInText = mapOf(
        FactorKey.SLEEP to "sleep", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "resting heart rate",
        FactorKey.BODY_BATTERY to "Body Battery", FactorKey.LOAD to "load",
    )

    override val chartHeader = { name: String, r: HistoryRange -> "$name · ${r.days} days" }
    override val chartSubject = mapOf(
        FactorKey.SLEEP to "Your sleep score", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "Your resting heart rate",
        FactorKey.BODY_BATTERY to "Your Body Battery at wake",
    )
    override val chartTakeaway = { subject: String, direction: Int, today: Boolean, value: String, clauses: List<String> ->
        val verb = when { direction < 0 -> "fell to"; direction > 0 -> "rose to"; else -> "stayed at" }
        "$subject $verb $value ${if (today) "today" else "that day"}" + (if (clauses.isEmpty()) "" else ": ${enList(clauses)}") + "."
    }
    override val chartNoValue = { today: Boolean -> if (today) "No measurement today." else "No measurement for that day." }
    override val placeClause = { d: Int -> when { d < 0 -> "below your usual"; d > 0 -> "above your usual"; else -> "within your usual" } }
    override val superlative = { lowest: Boolean, r: HistoryRange ->
        val window = when (r) { HistoryRange.WEEK -> "7 days"; HistoryRange.FOUR_WEEKS -> "4 weeks"; HistoryRange.THREE_MONTHS -> "3 months"; HistoryRange.YEAR -> "a year" }
        "your ${if (lowest) "lowest" else "highest"} in $window"
    }
    override val chartWatZieJe1 = "The thick line is your 7-day average, the dots are single days."
    override val chartAllIn = "Up to the day before, everything sat in the band of your normal."
    override val chartSomeIn = { k: Int, n: Int -> "Of the $n days before, $k sat in the band of your normal." }
    override val chartNoBand = "There is no band of your normal yet: your usual is still being learned."
    override val chartToday = { d: Int, today: Boolean ->
        val w = if (today) "Today" else "That day"
        when { d < 0 -> "$w the dot fell below it."; d > 0 -> "$w the dot sat above it."; else -> "$w the dot sat inside it." }
    }
    override val keyAverage = "7-day average"
    override val keyNight = "per day"
    override val keyNormal = "your usual"
    override val pill = { today: Boolean, date: String, v: String -> if (today) "today $v" else "$date $v" }
    override val axisToday = "today"
    override val chartA11y = { name: String, nights: Int, low: String?, high: String?, unit: String, last: String?, today: Boolean ->
        buildString {
            append("$name, $nights days.")
            if (low != null && high != null) append(" Your usual $low to $high${if (unit.isEmpty()) "" else " $unit"}.")
            if (last != null) append(" ${if (today) "Today" else "That day"} $last.")
        }
    }
    override val unitLong = mapOf(FactorKey.SLEEP to "", FactorKey.HRV to "milliseconds", FactorKey.RESTING_HR to "beats per minute", FactorKey.BODY_BATTERY to "")

    override val nightsHeader = "Last 14 days, one under the other"
    override val nightsName = mapOf(FactorKey.SLEEP to "Sleep", FactorKey.HRV to "HRV", FactorKey.RESTING_HR to "Resting heart rate", FactorKey.BODY_BATTERY to "Body Battery at wake")
    override val nightsTakeaway = { below: List<String>, above: List<String>, within: List<String>, today: Boolean ->
        val w = if (today) "Today" else "That day"
        when {
            below.isEmpty() && above.isEmpty() -> "$w ${enList(within)} stayed within your usual."
            above.isEmpty() -> "$w ${enList(below)} fell below your usual."
            below.isEmpty() -> "$w ${enList(above)} sat above your usual."
            else -> "$w ${enList(below)} fell below your usual, and ${enList(above)} sat above it."
        }
    }
    override val placeShort = { d: Int -> when { d < 0 -> "below"; d > 0 -> "above"; else -> "within" } }
    override val nightsHint = "Tap a row to see that measurement in the chart above."

    override val energyLabel = "Your energy"
    override val measuresLabel = "What your measurements say"
    override val agreement = mapOf(
        Agreement.SAME to "How you feel and your measurements agree.",
        Agreement.YOU_HIGHER to "You feel better than your measurements say.",
        Agreement.YOU_LOWER to "You feel worse than your measurements say.",
    )
    override val noCheckin = "No check-in for this day."

    override val soFarHeader = { t: String -> "Today so far · $t" }
    override val wholeDayHeader = "The whole day"
    override val steps = "Steps"
    override val stepGoal = { g: String -> "goal $g" }
    override val stress = "Stress"
    override val intensity = "Intensity minutes"
    override val intensityGoal = { g: String -> "goal $g a week" }
    override val bodyBattery = "Body Battery"
    override val chargedDrained = { c: String?, d: String? -> listOfNotNull(c?.let { "+$it charged" }, d?.let { "−$it drained" }).joinToString(", ") }

    override val trendsHeader = "Trends in words · 30 days"
    override val trendSubject = mapOf(
        TrendMetric.RESTING_HR to "Your resting heart rate", TrendMetric.HRV to "Your HRV", TrendMetric.SLEEP_SCORE to "Your sleep score",
        TrendMetric.SLEEP_DURATION to "Your sleep duration", TrendMetric.BODY_BATTERY_AT_WAKE to "Your Body Battery at wake",
    )
    override val trendSentence = { s: String, d: TrendDirection, recent: String, long: String ->
        val verb = when (d) { TrendDirection.UP -> "is rising"; TrendDirection.DOWN -> "is falling"; else -> "is steady" }
        "$s $verb: on average $recent over the last 30 days, against $long over 6 months."
    }
    override val trendNotEnough = { s: String, n: Int, min: Int -> "$s: not enough data yet ($n of $min days)." }

    override val sleepHeader = "Your sleep"
    override val sleepDuration = "Sleep duration"
    override val sleepNeed = { n: String -> "need $n" }
    override val sleepStages = { deep: String, light: String, rem: String, awake: String -> "deep $deep · light $light · REM $rem · awake $awake" }
    override val sleepFeedbackSentence = { length: SleepLength?, q: String ->
        when (length) {
            SleepLength.LONG_AND -> "Long sleep, $q."
            SleepLength.LONG_BUT -> "Long sleep, but $q."
            SleepLength.SHORT_BUT -> "Short sleep, but $q."
            SleepLength.SHORT_AND -> "Short sleep, $q."
            null -> "Your sleep: $q."
        }
    }
    override val sleepQuality = mapOf(
        "HIGHLY_RECOVERING" to "highly recovering", "OPTIMAL_STRUCTURE" to "an ideal structure", "RECOVERING" to "recovering well",
        "DEEP" to "a lot of deep sleep", "REFRESHING" to "refreshing", "CONTINUOUS" to "uninterrupted", "CALM" to "calm",
        "NOT_RESTORATIVE" to "not very restorative", "LIGHT" to "mostly light sleep", "NOT_REFRESHING" to "not refreshing",
        "DISCONTINUOUS" to "interrupted", "RESTLESS" to "restless", "POOR_QUALITY" to "of poor quality",
        "POOR_STRUCTURE" to "with a weak structure", "NOT_ENOUGH_REM" to "too little REM", "TOO_MUCH_REM" to "a lot of REM",
        "NONRECOVERING" to "not recovering",
    )
    override val sleepInsight = mapOf(
        "POSITIVE_ACCLIMATIZATION_IN_PROGRESS" to "Your body was getting used to a new environment, and it went well.",
        "NEGATIVE_ACCLIMATIZATION_IN_PROGRESS" to "Getting used to a new environment cost some sleep.",
        "POSITIVE_STRESSFUL_DAY" to "You slept well despite a busy day.",
        "POSITIVE_RESTFUL_DAY" to "A restful day helped your sleep.",
        "POSITIVE_RESTFUL_EVENING" to "A restful evening helped your sleep.",
        "POSITIVE_EXERCISE" to "Your workout helped your sleep.",
        "POSITIVE_DAILY_ACTIVITY" to "An active day helped your sleep.",
        "POSITIVE_LATE_BED_TIME" to "You went to bed late but still slept well.",
        "NEGATIVE_VERY_STRENUOUS_EXERCISE" to "A very strenuous workout weighed on your sleep.",
        "NEGATIVE_LATE_STRENUOUS_EXERCISE" to "A late, strenuous workout weighed on your sleep.",
        "NEGATIVE_STRENUOUS_EXERCISE" to "A strenuous workout weighed on your sleep.",
        "NEGATIVE_LATE_EXERCISE" to "A late workout weighed on your sleep.",
        "NEGATIVE_HIGHLY_STRESSFUL_DAY" to "A highly stressful day weighed on your sleep.",
        "NEGATIVE_STRESSFUL_DAY" to "A stressful day weighed on your sleep.",
        "NEGATIVE_INACTIVE_DAY" to "An inactive day weighed on your sleep.",
        "NEGATIVE_LATE_BED_TIME" to "Going to bed late weighed on your sleep.",
    )
}

/** The Dagen words of this language. */
val Lang.days: DaysDict get() = if (this == Lang.NL) NlDays else EnDays

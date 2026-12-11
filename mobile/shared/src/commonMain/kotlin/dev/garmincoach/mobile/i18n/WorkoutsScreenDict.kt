package dev.garmincoach.mobile.i18n

// Words of the design v2 Trainingen screens (docs/design/v2/system.md §3 "Training", §8.5 HR chart, §8.7 slope plot,
// §10 states; mock `final/workout.html`). NL is the mock's copy in informal "je" (glossary-nl.md); EN mirrors it.
// Every member is required in both languages, so a missing word fails to compile.

interface WorkoutsScreenDict {
    // ---- List ----
    val title: String
    val subtitle: String
    /** "16–22 nov · 3 trainingen · 3:05". */
    fun weekHeader(range: String, count: Int, total: String): String
    /** D84: "5:45 /km" (a non-breaking space keeps the unit with its number). */
    fun pace(pace: String): String
    /** D84, spoken: "tempo 5:45 per kilometer". */
    fun paceSpoken(pace: String): String
    val loadMore: String
    val loadingMore: String
    val loadMoreFailed: String
    val allLoaded: String
    /** The type filter chip: "Alleen basketbal". */
    fun onlyType(type: String): String
    val showAllTypes: String
    val emptyTitle: String
    val emptySentence: String
    fun emptyType(type: String): String
    val loading: String
    val back: String

    // ---- Detail: header, recap, stats, route ----
    val statDuration: String
    val statAvgHr: String
    val statMax: String
    val statEffect: String
    val aerobic: String
    val noRoute: String
    val routeTitle: String
    /** "1,7 km · ○ start · ● einde · dikker = harder, rood = zone 4–5". */
    fun routeCaption(distance: String?): String
    fun routeA11y(width: String, height: String): String
    /** "Je zwaarste basketbal van de laatste 8: 18 min in zone 4–5, normaal is dat 13." */
    fun recapHardest(type: String, n: Int, minutes: Int, typical: Int): String
    fun recapLightest(type: String, n: Int, minutes: Int, typical: Int): String
    fun recapTypical(type: String, minutes: Int, typical: Int): String
    fun recapMinutes(minutes: Int): String
    /** De ochtend erna lagen alle vier / 2 van de 4 / geen van je metingen buiten je normaal. */
    fun recapMorning(outside: Int, of: Int): String
    fun recapMorningPending(date: String): String

    // ---- Heart rate ----
    val hrSection: String
    fun hrSecondHalf(): String
    fun hrFirstHalf(): String
    val hrSpread: String
    fun hrBelowZone4(max: String): String
    fun hrNoZones(max: String, avg: String): String
    fun maxPill(bpm: String): String
    fun minutes(n: Int): String
    val whatYouSee: String
    val hrExplain: String
    val hrExplainNoZones: String
    fun hrPeak(bpm: String, minute: Int): String
    fun hrA11y(type: String, minutes: Int, max: String, minute: Int): String
    val noHr: String
    val zonesTitle: String
    fun zone(i: Int): String
    /** The zones add up to the whole session: "Samen 0:56." */
    fun zonesTotal(hm: String): String
    /** Only part of the session was in a zone: "40 s in de zones; de rest van de 0:20 lag onder zone 1." */
    fun zonesPartial(inZones: String, duration: String): String
    /** Duration unknown: "40 s in de zones." */
    fun zonesOnly(inZones: String): String
    val zonesNote: String
    val noZones: String

    // ---- The mornings after ----
    val morningsSection: String
    fun colBefore(weekday: String): String
    fun colMorning1(weekday: String): String
    val colMorning2: String
    val metricHrv: String
    val metricRhr: String
    val metricSleep: String
    val metricBb: String
    val slopeKey: String
    val showTable: String
    val hideTable: String
    val tableMetric: String
    val tableBefore: String
    val tableMorning1: String
    val tableDiff: String
    val tableMorning2: String
    val pendingCell: String
    /** "Ochtend 1: alle vier buiten je normaal." */
    fun morningOutside(index: Int, outside: Int, of: Int): String
    fun morningPending(index: Int, date: String): String
    fun bothPending(date: String): String
    fun startingPoint(score: String?, band: String?): String
    fun overlap(type: String, weekday: String): String
    fun slopeA11y(rows: List<String>, pending: Boolean): String

    // ---- Comparison ----
    fun compareSection(type: String): String
    fun allOfType(n: Int): String
    val colSession: String
    val colDuration: String
    val colAvg: String
    val colZ45: String
    val colReadinessAfter: String
    fun zoneMinutesShort(m: Int): String
    fun compareFirst(type: String): String
    fun compareMore(k: Int): String
    fun compareLess(k: Int): String
    fun compareSome(more: Int, k: Int): String
    fun compareReadiness(current: String, typical: String, direction: Int): String

    // ---- States ----
    val notFoundTitle: String
    val notFoundSentence: String
    val detailError: String

    /** "vier" for 4 (two to four in words, as the mock writes "alle vier"). */
    fun count(n: Int): String
}

object WorkoutsScreenNl : WorkoutsScreenDict {
    override val title = "Trainingen"
    override val subtitle = "Nieuwste eerst"
    override fun weekHeader(range: String, count: Int, total: String) = "$range · $count ${if (count == 1) "training" else "trainingen"} · $total"
    override fun pace(pace: String) = "$pace${Char(0xA0)}/km"
    override fun paceSpoken(pace: String) = "tempo $pace per kilometer"
    override val loadMore = "Oudere trainingen laden"
    override val loadingMore = "Laden…"
    override val loadMoreFailed = "Laden lukte niet. Probeer het opnieuw."
    override val allLoaded = "Dit zijn al je trainingen."
    override fun onlyType(type: String) = "Alleen $type"
    override val showAllTypes = "Toon alles"
    override val emptyTitle = "Nog geen trainingen"
    override val emptySentence = "Ze verschijnen hier na de eerste synchronisatie van je horloge."
    override fun emptyType(type: String) = "Nog geen trainingen van het type $type."
    override val loading = "Laden"
    override val back = "Trainingen"

    override val statDuration = "Duur"
    override val statAvgHr = "Gem. hartslag"
    override val statMax = "Max"
    override val statEffect = "Trainingseffect"
    override val aerobic = "aeroob"
    override val noRoute = "Geen route: binnen of zonder gps. Bij een buitentraining staat hier de kaart."
    override val routeTitle = "Route"
    override fun routeCaption(distance: String?) = listOfNotNull(distance, "○ start · ● einde · dikker = harder, rood = zone 4–5").joinToString(" · ")
    override fun routeA11y(width: String, height: String) = "Route, ongeveer $width bij $height meter. Zonder kaart."
    override fun recapHardest(type: String, n: Int, minutes: Int, typical: Int) =
        "De zwaarste keer $type van je laatste $n: $minutes min in zone 4–5, normaal is dat $typical."
    override fun recapLightest(type: String, n: Int, minutes: Int, typical: Int) =
        "De rustigste keer $type van je laatste $n: $minutes min in zone 4–5, normaal is dat $typical."
    override fun recapTypical(type: String, minutes: Int, typical: Int) = "$minutes min in zone 4–5; bij $type is dat normaal $typical."
    override fun recapMinutes(minutes: Int) = "Je zat $minutes min in zone 4–5."
    override fun recapMorning(outside: Int, of: Int) = when {
        outside == 0 -> "De ochtend erna lagen al je metingen binnen je normaal."
        outside == of && of > 1 -> "De ochtend erna lagen alle ${count(of)} je metingen buiten je normaal."
        else -> "De ochtend erna lagen $outside van je $of metingen buiten je normaal."
    }
    override fun recapMorningPending(date: String) = "Hoe je herstelt zie je na het synchroniseren op $date."

    override val hrSection = "Hartslag"
    override fun hrSecondHalf() = "Je ging harder in de tweede helft: daar vielen de meeste minuten in zone 4–5."
    override fun hrFirstHalf() = "Je begon het hardst: de meeste minuten in zone 4–5 vielen in de eerste helft."
    override val hrSpread = "Je minuten in zone 4–5 lagen verspreid over de hele training."
    override fun hrBelowZone4(max: String) = "Je bleef onder zone 4: je hartslag kwam tot $max bpm."
    override fun hrNoZones(max: String, avg: String) = "Je hartslag kwam tot $max bpm, gemiddeld $avg."
    override fun maxPill(bpm: String) = "max $bpm bpm"
    override fun minutes(n: Int) = "$n min"
    override val whatYouSee = "Wat zie je?"
    override val hrExplain = "De lijn is je hartslag tijdens de training. De grijze vlakken zijn zone 4 en 5, de zware minuten."
    override val hrExplainNoZones = "De lijn is je hartslag tijdens de training."
    override fun hrPeak(bpm: String, minute: Int) = "Je hoogste hartslag, $bpm bpm, kwam na $minute minuten."
    override fun hrA11y(type: String, minutes: Int, max: String, minute: Int) =
        "Hartslag tijdens $type, $minutes minuten. Zone 4 en 5 grijs. Hoogste $max na $minute minuten."
    override val noHr = "Bij deze training is geen hartslag opgenomen."
    override val zonesTitle = "Tijd per zone"
    override fun zone(i: Int) = "Zone $i"
    override fun zonesTotal(hm: String) = "Samen $hm."
    override fun zonesPartial(inZones: String, duration: String) = "$inZones in de zones; de rest van de $duration lag onder zone 1."
    override fun zonesOnly(inZones: String) = "$inZones in de zones."
    override val zonesNote = "Zones uit je Garmin-instellingen. Gekleurde balken = zone 4–5."
    override val noZones = "Geen hartslagzones bekend. Stel ze in bij Garmin, dan zie je hier je tijd per zone."

    override val morningsSection = "De ochtenden erna"
    override fun colBefore(weekday: String) = "voor ($weekday)"
    override fun colMorning1(weekday: String) = "ochtend 1 ($weekday)"
    override val colMorning2 = "ochtend 2"
    override val metricHrv = "HRV"
    override val metricRhr = "Rusthartslag"
    override val metricSleep = "Slaap"
    override val metricBb = "Body Battery"
    override val slopeKey = "Het vlak in dezelfde kleur = jouw normaal per meting. Groot teken = ochtend 1. Open rondje = volgt nog."
    override val showTable = "Toon als tabel"
    override val hideTable = "Verberg tabel"
    override val tableMetric = "Meting"
    override val tableBefore = "Voor"
    override val tableMorning1 = "Ochtend 1"
    override val tableDiff = "Verschil"
    override val tableMorning2 = "Ochtend 2"
    override val pendingCell = "volgt"
    override fun morningOutside(index: Int, outside: Int, of: Int) = when {
        outside == 0 -> "Ochtend $index: alles binnen je normaal."
        outside == of && of > 1 -> "Ochtend $index: alle ${count(of)} buiten je normaal."
        else -> "Ochtend $index: $outside van de $of buiten je normaal."
    }
    override fun morningPending(index: Int, date: String) = "Ochtend $index zie je na het synchroniseren op $date."
    override fun bothPending(date: String) = "Je herstel zie je hier na het synchroniseren van je horloge op $date."
    override fun startingPoint(score: String?, band: String?) =
        if (score == null) "Voor de training: geen gereedheid (te weinig gegevens)." else "Voor de training: gereedheid $score${band?.let { ", $it" } ?: ""}."
    override fun overlap(type: String, weekday: String) = "Je deed ook $type op $weekday; dat zit ook in deze ochtenden."
    override fun slopeA11y(rows: List<String>, pending: Boolean) =
        "De ochtenden erna: ${rows.joinToString(". ")}." + if (pending) " Ochtend 2 volgt nog." else ""

    override fun compareSection(type: String) = "Vergeleken met eerdere keren $type"
    override fun allOfType(n: Int) = "Alle $n"
    override val colSession = "Sessie"
    override val colDuration = "Duur"
    override val colAvg = "Gem."
    override val colZ45 = "Z4–5"
    override val colReadinessAfter = "Gereed erna"
    override fun zoneMinutesShort(m: Int) = "$m min"
    override fun compareFirst(type: String) = "Nog geen eerdere keer $type om mee te vergelijken."
    override fun compareMore(k: Int) = if (k == 1) "Meer minuten in zone 4–5 dan de vorige keer." else "Meer minuten in zone 4–5 dan de vorige ${count(k)}."
    override fun compareLess(k: Int) = if (k == 1) "Minder minuten in zone 4–5 dan de vorige keer." else "Minder minuten in zone 4–5 dan de vorige ${count(k)}."
    override fun compareSome(more: Int, k: Int) = "$more van de vorige $k keer had${if (more == 1) "" else "den"} meer minuten in zone 4–5."
    override fun compareReadiness(current: String, typical: String, direction: Int) = when {
        direction < 0 -> "Je gereedheid de ochtend erna was lager dan normaal: $current tegen $typical."
        direction > 0 -> "Je gereedheid de ochtend erna was hoger dan normaal: $current tegen $typical."
        else -> "Je gereedheid de ochtend erna was zoals normaal: $current."
    }

    override val notFoundTitle = "Training niet gevonden"
    override val notFoundSentence = "Deze training bestaat niet (meer). Misschien is hij nog niet gesynchroniseerd."
    override val detailError = "Kan deze training niet laden"

    override fun count(n: Int) = when (n) {
        2 -> "twee"
        3 -> "drie"
        4 -> "vier"
        else -> n.toString()
    }
}

object WorkoutsScreenEn : WorkoutsScreenDict {
    override val title = "Workouts"
    override val subtitle = "Newest first"
    override fun weekHeader(range: String, count: Int, total: String) = "$range · $count ${if (count == 1) "workout" else "workouts"} · $total"
    override fun pace(pace: String) = "$pace${Char(0xA0)}/km"
    override fun paceSpoken(pace: String) = "pace $pace per kilometre"
    override val loadMore = "Load older workouts"
    override val loadingMore = "Loading…"
    override val loadMoreFailed = "Couldn't load them. Try again."
    override val allLoaded = "That's all your workouts."
    override fun onlyType(type: String) = "Only $type"
    override val showAllTypes = "Show all"
    override val emptyTitle = "No workouts yet"
    override val emptySentence = "They appear here after your watch syncs for the first time."
    override fun emptyType(type: String) = "No $type workouts yet."
    override val loading = "Loading"
    override val back = "Workouts"

    override val statDuration = "Duration"
    override val statAvgHr = "Avg heart rate"
    override val statMax = "Max"
    override val statEffect = "Training effect"
    override val aerobic = "aerobic"
    override val noRoute = "No route: indoors or without GPS. An outdoor workout shows its map here."
    override val routeTitle = "Route"
    override fun routeCaption(distance: String?) = listOfNotNull(distance, "○ start · ● finish · thicker = harder, red = zones 4–5").joinToString(" · ")
    override fun routeA11y(width: String, height: String) = "Route, about $width by $height metres. No map."
    override fun recapHardest(type: String, n: Int, minutes: Int, typical: Int) =
        "Your hardest $type session of the last $n: $minutes min in zones 4–5, usually $typical."
    override fun recapLightest(type: String, n: Int, minutes: Int, typical: Int) =
        "Your easiest $type session of the last $n: $minutes min in zones 4–5, usually $typical."
    override fun recapTypical(type: String, minutes: Int, typical: Int) = "$minutes min in zones 4–5; for $type that's usually $typical."
    override fun recapMinutes(minutes: Int) = "You spent $minutes min in zones 4–5."
    override fun recapMorning(outside: Int, of: Int) = when {
        outside == 0 -> "The morning after, all your measurements were within your normal."
        outside == of && of > 1 -> "The morning after, all ${count(of)} of your measurements were outside your normal."
        else -> "The morning after, $outside of your $of measurements were outside your normal."
    }
    override fun recapMorningPending(date: String) = "How you recover shows after your watch syncs on $date."

    override val hrSection = "Heart rate"
    override fun hrSecondHalf() = "You went harder in the second half: most minutes in zones 4–5 came then."
    override fun hrFirstHalf() = "You started hardest: most minutes in zones 4–5 came in the first half."
    override val hrSpread = "Your minutes in zones 4–5 were spread over the whole workout."
    override fun hrBelowZone4(max: String) = "You stayed below zone 4: your heart rate peaked at $max bpm."
    override fun hrNoZones(max: String, avg: String) = "Your heart rate peaked at $max bpm, $avg on average."
    override fun maxPill(bpm: String) = "max $bpm bpm"
    override fun minutes(n: Int) = "$n min"
    override val whatYouSee = "What am I looking at?"
    override val hrExplain = "The line is your heart rate during the workout. The grey areas are zones 4 and 5, the hard minutes."
    override val hrExplainNoZones = "The line is your heart rate during the workout."
    override fun hrPeak(bpm: String, minute: Int) = "Your highest heart rate, $bpm bpm, came after $minute minutes."
    override fun hrA11y(type: String, minutes: Int, max: String, minute: Int) =
        "Heart rate during $type, $minutes minutes. Zones 4 and 5 grey. Highest $max after $minute minutes."
    override val noHr = "No heart rate was recorded for this workout."
    override val zonesTitle = "Time in zones"
    override fun zone(i: Int) = "Zone $i"
    override fun zonesTotal(hm: String) = "Together $hm."
    override fun zonesPartial(inZones: String, duration: String) = "$inZones in the zones; the rest of the $duration was below zone 1."
    override fun zonesOnly(inZones: String) = "$inZones in the zones."
    override val zonesNote = "Zones from your Garmin settings. Coloured bars = zones 4–5."
    override val noZones = "No heart rate zones known. Set them in Garmin to see your time in zones here."

    override val morningsSection = "The mornings after"
    override fun colBefore(weekday: String) = "before ($weekday)"
    override fun colMorning1(weekday: String) = "morning 1 ($weekday)"
    override val colMorning2 = "morning 2"
    override val metricHrv = "HRV"
    override val metricRhr = "Resting HR"
    override val metricSleep = "Sleep"
    override val metricBb = "Body Battery"
    override val slopeKey = "The band in the same colour = your normal per measurement. Big mark = morning 1. Open circle = still to come."
    override val showTable = "Show as table"
    override val hideTable = "Hide table"
    override val tableMetric = "Measure"
    override val tableBefore = "Before"
    override val tableMorning1 = "Morning 1"
    override val tableDiff = "Change"
    override val tableMorning2 = "Morning 2"
    override val pendingCell = "to come"
    override fun morningOutside(index: Int, outside: Int, of: Int) = when {
        outside == 0 -> "Morning $index: everything within your normal."
        outside == of && of > 1 -> "Morning $index: all ${count(of)} outside your normal."
        else -> "Morning $index: $outside of $of outside your normal."
    }
    override fun morningPending(index: Int, date: String) = "Morning $index shows after your watch syncs on $date."
    override fun bothPending(date: String) = "Your recovery appears here after your watch syncs on $date."
    override fun startingPoint(score: String?, band: String?) =
        if (score == null) "Before the workout: no readiness (not enough data)." else "Before the workout: readiness $score${band?.let { ", $it" } ?: ""}."
    override fun overlap(type: String, weekday: String) = "You also did $type on $weekday; that is in these mornings too."
    override fun slopeA11y(rows: List<String>, pending: Boolean) =
        "The mornings after: ${rows.joinToString(". ")}." + if (pending) " Morning 2 is still to come." else ""

    override fun compareSection(type: String) = "Compared with earlier $type"
    override fun allOfType(n: Int) = "All $n"
    override val colSession = "Session"
    override val colDuration = "Time"
    override val colAvg = "Avg"
    override val colZ45 = "Z4–5"
    override val colReadinessAfter = "Ready after"
    override fun zoneMinutesShort(m: Int) = "$m min"
    override fun compareFirst(type: String) = "No earlier $type session to compare with yet."
    override fun compareMore(k: Int) = if (k == 1) "More minutes in zones 4–5 than last time." else "More minutes in zones 4–5 than the previous ${count(k)}."
    override fun compareLess(k: Int) = if (k == 1) "Fewer minutes in zones 4–5 than last time." else "Fewer minutes in zones 4–5 than the previous ${count(k)}."
    override fun compareSome(more: Int, k: Int) = "$more of the previous $k had more minutes in zones 4–5."
    override fun compareReadiness(current: String, typical: String, direction: Int) = when {
        direction < 0 -> "Your readiness the morning after was lower than usual: $current against $typical."
        direction > 0 -> "Your readiness the morning after was higher than usual: $current against $typical."
        else -> "Your readiness the morning after was as usual: $current."
    }

    override val notFoundTitle = "Workout not found"
    override val notFoundSentence = "This workout doesn't exist (any more). Maybe it hasn't synced yet."
    override val detailError = "Can't load this workout"

    override fun count(n: Int) = when (n) {
        2 -> "two"
        3 -> "three"
        4 -> "four"
        else -> n.toString()
    }
}

/** The Trainingen words in [this] language. */
val Lang.workoutsScreen: WorkoutsScreenDict get() = if (this == Lang.EN) WorkoutsScreenEn else WorkoutsScreenNl

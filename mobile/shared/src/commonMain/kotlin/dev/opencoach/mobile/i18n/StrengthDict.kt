package dev.opencoach.mobile.i18n

import dev.opencoach.mobile.api.SettingsSource
import dev.opencoach.mobile.api.StrengthTrend

// Words of Kracht (ADR 0015 section 6): the advice page, the exercises, the progress page and the rep-range sheet.
// NL is informal "je" (docs/design/glossary-nl.md, section "Kracht", same rule as the web's nl/strength.ts): exercise names
// stay English as in Garmin's exercise library, never half translated; a recorded session is a "training", the plan on the
// watch a "workout", a piece of advice a "voorstel"; buttons are infinitives (Opslaan, Annuleren, Negeren). EN mirrors it. Interface + one object per language: a missing word
// fails to compile; the label and map tables are checked by DictTest.

interface StrengthDict {
    // ---- Page ----
    val title: String
    /** Under the title while nothing is known (loading, error, empty); with data the page leads with the lede. */
    val subtitle: String
    /** v4 lede head (760): "2 oefeningen kunnen zwaarder." (same words as the web). */
    fun ledeHead(open: Int): String
    /** v4 lede tail (440, same ink): " Pas 1 workout aan in Garmin Connect."; empty without a workout to edit. */
    fun ledeTail(workouts: Int): String
    val ledeNone: String
    val loading: String
    val adviceHeading: String
    val exercisesHeading: String
    val noAdvice: String
    val emptyTitle: String
    val emptySentence: String

    // ---- Advice row ----
    val done: String
    /** The button of a workout change (#202.3): you change a workout in Garmin Connect, you do not "do" it. */
    val updated: String
    /** Its spoken form, "Aangepast: {workout}". */
    fun updatedFor(workout: String?): String
    val dismiss: String

    // ---- Decided suggestions (ADR 0015, amendment 2026-12-26) ----
    fun decidedToggle(n: Int): String
    fun decidedToggleSpoken(n: Int): String
    val decidedDone: String
    val decidedUpdated: String
    val decidedDismissed: String
    val putBack: String
    fun putBackFor(exercise: String): String
    val notSaved: String
    val retry: String
    /** "Werk ‘Kracht Blok 1 - Dag B’ bij". */
    fun updateWorkout(workout: String?): String
    val addWeight: String
    /** "Dumbbell bench press 18 → 20 kg". */
    fun change(exercise: String, from: String, to: String): String
    /** "3 × 12 gehaald". */
    fun reached(sets: Int, reps: Int): String
    /** "Je tilde 20 kg; je training staat op 18 kg." */
    fun liftedHeavier(lifted: String, planned: String): String
    fun onDate(date: String): String

    // ---- Exercise rows ----
    val bodyweight: String
    fun sessions(n: Int): String
    fun lastOn(date: String): String
    val trend: Map<StrengthTrend, String>
    val adviceOpen: String
    fun kg(value: String): String

    // ---- Pins and the estimated max (ADR 0015 K14-K17, D86) ----
    val pinnedTitle: String
    val pinToggle: String
    val pinLimit: String
    /** "geschat max 92 kg" (a non-breaking space keeps the unit with its number). */
    fun e1rmValue(kg: String): String
    val e1rmExplain: String
    /** "Laatste 5 trainingen: 18 kg × 12, ...". */
    fun recentSpoken(n: Int, list: String): String
    /** K17 `recent.spokenOne`: "Laatste training: 18 kg × 12." for a single recent session. */
    fun recentSpokenOne(list: String): String
    /** The recent line's part of a set without weight: "Eigen gewicht × 12". */
    fun recentSet(kg: String?, reps: Int): String

    // ---- Progress page ----
    val back: String
    val ranges: List<String>
    val rangeNames: List<String>
    val topTitle: String
    val volumeTitle: String
    val plannedKey: String
    /** A chart's period when the first session falls after the range's start (#202.1). */
    fun sinceDate(date: String): String
    /** The key when the planned line lies under the lifted one in every session. */
    val plannedSameKey: String
    fun topTakeaway(from: String, to: String): String
    fun topSteady(kg: String): String
    fun volumeTakeaway(last: String): String
    val tooFewSessions: String
    val sessionsHeading: String
    fun sessionRow(date: String, kg: String, reps: List<Int>): String
    val reachedMark: String

    // ---- Rep range ----
    val settingsHeading: String
    val repsLabel: String
    val setsLabel: String
    val stepLabel: String
    fun repRange(low: Int, high: Int): String
    val source: Map<SettingsSource, String>
    val edit: String
    val sheetTitle: String
    val repLowLabel: String
    val repHighLabel: String
    val save: String
    val cancel: String
    val reset: String
    val resetNote: String
    fun less(what: String): String
    fun more(what: String): String

    // ---- Doors and the Vandaag line ----
    val doorTitle: String
    fun doorOpen(n: Int): String
    val doorNone: String
    /** "Dumbbell bench press 18 → 20 kg en 1 ander voorstel". */
    fun todayPreview(first: String, others: Int): String
    fun todayTitle(n: Int): String

    // ---- Exercise labels: ADR 0015 section 4 keys ----
    /** FIT category (SDK enum name) to a name. */
    val categories: Map<String, String>
    /** FIT exercise name to a name; the more specific of the two wins. */
    val names: Map<String, String>
}

object StrengthNl : StrengthDict {
    override val title = "Kracht"
    override val subtitle = "Wanneer het zwaarder kan, en welke workout op je horloge nog het oude gewicht heeft"
    override fun ledeHead(open: Int) = if (open == 1) "1 oefening kan zwaarder." else "$open oefeningen kunnen zwaarder."
    override fun ledeTail(workouts: Int) = when (workouts) {
        0 -> ""
        1 -> " Pas 1 workout aan in Garmin Connect."
        else -> " Pas $workouts workouts aan in Garmin Connect."
    }
    override val ledeNone = "Je gewichten kloppen met je laatste trainingen."
    override val loading = "Je krachttrainingen lezen…"
    override val adviceHeading = "Voorstellen"
    override val exercisesHeading = "Oefeningen"
    override val noAdvice = "Geen voorstel open: je gewichten kloppen met je laatste trainingen."
    override val emptyTitle = "Nog geen krachttrainingen"
    override val emptySentence = "Zodra een krachttraining met sets binnen is, zie je hier je gewichten en wanneer het zwaarder kan."

    override val done = "Gedaan"
    override val updated = "Aangepast"
    override fun updatedFor(workout: String?) = if (workout == null) updated else "$updated: $workout"
    override fun sinceDate(date: String) = "Sinds $date"
    override val dismiss = "Negeren"
    override fun decidedToggle(n: Int) = "Gedaan of genegeerd ($n)"
    override fun decidedToggleSpoken(n: Int) = "Gedaan of genegeerd, $n"
    override val decidedDone = "Je tikte op Gedaan"
    override val decidedUpdated = "Je tikte op Aangepast"
    override val decidedDismissed = "Je tikte op Negeren"
    override val putBack = "Terugzetten"
    override fun putBackFor(exercise: String) = "Terugzetten: $exercise"
    override val notSaved = "Niet opgeslagen"
    override val retry = "Opnieuw"
    override fun updateWorkout(workout: String?) = if (workout == null) "Werk je workout bij" else "Werk ‘$workout’ bij"
    override val addWeight = "Volgende keer zwaarder"
    override fun change(exercise: String, from: String, to: String) = "$exercise $from → $to kg"
    override fun reached(sets: Int, reps: Int) = "$sets × $reps gehaald"
    override fun liftedHeavier(lifted: String, planned: String) = "Je tilde $lifted kg; je workout staat op $planned kg"
    override fun onDate(date: String) = date

    override val bodyweight = "Eigen gewicht"
    override fun sessions(n: Int) = if (n == 1) "1 training" else "$n trainingen"
    override fun lastOn(date: String) = "laatst $date"
    override val trend = mapOf(
        StrengthTrend.UP to "gaat omhoog",
        StrengthTrend.FLAT to "gelijk",
        StrengthTrend.DOWN to "gaat omlaag",
        StrengthTrend.NOT_ENOUGH to "nog te weinig om te zien",
    )
    override val adviceOpen = "Voorstel open"
    override fun kg(value: String) = "$value kg"
    override val pinnedTitle = "Vastgezet"
    override val pinToggle = "Vastzetten bovenaan Kracht"
    override val pinLimit = "Je kunt 5 oefeningen vastzetten. Maak er eerst een los."
    override fun e1rmValue(kg: String) = "geschat max $kg${Char(0xA0)}kg"
    override val e1rmExplain = "Geschat max: wat je volgens je beste set één keer zou kunnen tillen."
    override fun recentSpoken(n: Int, list: String) = "Laatste $n trainingen: $list."
    override fun recentSpokenOne(list: String) = "Laatste training: $list."
    override fun recentSet(kg: String?, reps: Int) = if (kg == null) "${bodyweight.replace(' ', Char(0xA0))}${Char(0xA0)}× $reps" else "$kg${Char(0xA0)}kg${Char(0xA0)}× $reps"

    override val back = "Kracht"
    override val ranges = listOf("3 m", "6 m", "1 j")
    override val rangeNames = listOf("3 maanden", "6 maanden", "1 jaar")
    override val topTitle = "Zwaarste gewicht"
    override val volumeTitle = "Volume"
    override val plannedKey = "- - in je workout"
    override val plannedSameKey = "- - in je workout: gelijk aan wat je tilde"
    override fun topTakeaway(from: String, to: String) = "Van $from naar $to kg."
    override fun topSteady(kg: String) = "Steeds $kg kg."
    override fun volumeTakeaway(last: String) = "Laatste training: $last kg getild."
    override val tooFewSessions = "Een grafiek verschijnt vanaf 3 trainingen."
    override val sessionsHeading = "Laatste trainingen"
    override fun sessionRow(date: String, kg: String, reps: List<Int>) = "$date · $kg kg × ${reps.joinToString(", ")}"
    override val reachedMark = "doel gehaald"

    override val settingsHeading = "Herhalingen en sets"
    override val repsLabel = "Herhalingen"
    override val setsLabel = "Sets"
    override val stepLabel = "Stap omhoog"
    override fun repRange(low: Int, high: Int) = "$low–$high"
    override val source = mapOf(
        SettingsSource.SAVED to "Door jou ingesteld",
        SettingsSource.WORKOUT to "Uit je Garmin-workout",
        SettingsSource.DEFAULT to "Standaard",
    )
    override val edit = "Aanpassen"
    override val sheetTitle = "Herhalingen en sets"
    override val repLowLabel = "Minimaal"
    override val repHighLabel = "Doel"
    override val save = "Opslaan"
    override val cancel = "Annuleren"
    override val reset = "Terug naar workout of standaard"
    override val resetNote = "Wist je eigen instelling; je Garmin-workout of de standaard geldt weer."
    override fun less(what: String) = "$what minder"
    override fun more(what: String) = "$what meer"

    override val doorTitle = "Kracht"
    override fun doorOpen(n: Int) = if (n == 1) "1 voorstel open" else "$n voorstellen open"
    override val doorNone = "Geen voorstel open"
    override fun todayPreview(first: String, others: Int) = if (others == 0) first else "$first en $others ${if (others == 1) "ander voorstel" else "andere voorstellen"}"
    override fun todayTitle(n: Int) = if (n == 1) "Kracht: 1 voorstel" else "Kracht: $n voorstellen"

    // Exercise names: the same English names as EN (word rule above).
    override val categories get() = StrengthEn.categories
    override val names get() = StrengthEn.names
}

object StrengthEn : StrengthDict {
    override val title = "Strength"
    override val subtitle = "When to go heavier, and which workout on your watch still has the old weight"
    override fun ledeHead(open: Int) = if (open == 1) "1 exercise can go heavier." else "$open exercises can go heavier."
    override fun ledeTail(workouts: Int) = when (workouts) {
        0 -> ""
        1 -> " Edit 1 workout in Garmin Connect."
        else -> " Edit $workouts workouts in Garmin Connect."
    }
    override val ledeNone = "Your weights match your latest sessions."
    override val loading = "Reading your strength sessions…"
    override val adviceHeading = "Suggestions"
    override val exercisesHeading = "Exercises"
    override val noAdvice = "No suggestion open: your weights match your latest sessions."
    override val emptyTitle = "No strength sessions yet"
    override val emptySentence = "Once a strength session with sets has arrived, you see your weights here and when to go heavier."

    override val done = "Done"
    override val updated = "Updated"
    override fun updatedFor(workout: String?) = if (workout == null) updated else "$updated: $workout"
    override fun sinceDate(date: String) = "Since $date"
    override val dismiss = "Dismiss"
    override fun decidedToggle(n: Int) = "Done or dismissed ($n)"
    override fun decidedToggleSpoken(n: Int) = "Done or dismissed, $n"
    override val decidedDone = "You tapped Done"
    override val decidedUpdated = "You tapped Updated"
    override val decidedDismissed = "You tapped Dismiss"
    override val putBack = "Put back"
    override fun putBackFor(exercise: String) = "Put back: $exercise"
    override val notSaved = "Not saved"
    override val retry = "Try again"
    override fun updateWorkout(workout: String?) = if (workout == null) "Update your workout" else "Update ‘$workout’"
    override val addWeight = "Go heavier next time"
    override fun change(exercise: String, from: String, to: String) = "$exercise $from → $to kg"
    override fun reached(sets: Int, reps: Int) = "$sets × $reps reached"
    override fun liftedHeavier(lifted: String, planned: String) = "You lifted $lifted kg; your workout says $planned kg"
    override fun onDate(date: String) = date

    override val bodyweight = "Bodyweight"
    override fun sessions(n: Int) = if (n == 1) "1 session" else "$n sessions"
    override fun lastOn(date: String) = "last $date"
    override val trend = mapOf(
        StrengthTrend.UP to "going up",
        StrengthTrend.FLAT to "steady",
        StrengthTrend.DOWN to "going down",
        StrengthTrend.NOT_ENOUGH to "too early to tell",
    )
    override val adviceOpen = "Suggestion open"
    override fun kg(value: String) = "$value kg"
    override val pinnedTitle = "Pinned"
    override val pinToggle = "Pin to the top of Strength"
    override val pinLimit = "You can pin 5 exercises. Unpin one first."
    override fun e1rmValue(kg: String) = "est. max $kg${Char(0xA0)}kg"
    override val e1rmExplain = "Estimated max: what your best set suggests you could lift once."
    override fun recentSpoken(n: Int, list: String) = "Last $n workouts: $list."
    override fun recentSpokenOne(list: String) = "Last workout: $list."
    override fun recentSet(kg: String?, reps: Int) = if (kg == null) "${bodyweight.replace(' ', Char(0xA0))}${Char(0xA0)}× $reps" else "$kg${Char(0xA0)}kg${Char(0xA0)}× $reps"

    override val back = "Strength"
    override val ranges = listOf("3 m", "6 m", "1 y")
    override val rangeNames = listOf("3 months", "6 months", "1 year")
    override val topTitle = "Top weight"
    override val volumeTitle = "Volume"
    override val plannedKey = "- - in your workout"
    override val plannedSameKey = "- - in your workout: the same as you lifted"
    override fun topTakeaway(from: String, to: String) = "From $from to $to kg."
    override fun topSteady(kg: String) = "Steady at $kg kg."
    override fun volumeTakeaway(last: String) = "Last session: $last kg lifted."
    override val tooFewSessions = "A chart appears from 3 sessions."
    override val sessionsHeading = "Latest sessions"
    override fun sessionRow(date: String, kg: String, reps: List<Int>) = "$date · $kg kg × ${reps.joinToString(", ")}"
    override val reachedMark = "target reached"

    override val settingsHeading = "Reps and sets"
    override val repsLabel = "Reps"
    override val setsLabel = "Sets"
    override val stepLabel = "Step up"
    override fun repRange(low: Int, high: Int) = "$low–$high"
    override val source = mapOf(
        SettingsSource.SAVED to "Set by you",
        SettingsSource.WORKOUT to "From your Garmin workout",
        SettingsSource.DEFAULT to "Default",
    )
    override val edit = "Adjust"
    override val sheetTitle = "Reps and sets"
    override val repLowLabel = "Minimum"
    override val repHighLabel = "Target"
    override val save = "Save"
    override val cancel = "Cancel"
    override val reset = "Back to workout or default"
    override val resetNote = "Removes your own setting; your Garmin workout or the default applies again."
    override fun less(what: String) = "$what fewer"
    override fun more(what: String) = "$what more"

    override val doorTitle = "Strength"
    override fun doorOpen(n: Int) = if (n == 1) "1 suggestion open" else "$n suggestions open"
    override val doorNone = "No suggestion open"
    override fun todayPreview(first: String, others: Int) = if (others == 0) first else "$first and $others other ${if (others == 1) "suggestion" else "suggestions"}"
    override fun todayTitle(n: Int) = if (n == 1) "Strength: 1 suggestion" else "Strength: $n suggestions"

    override val categories = mapOf(
        "BENCH_PRESS" to "Bench press", "SHOULDER_PRESS" to "Shoulder press", "ROW" to "Row", "PULL_UP" to "Pull-up",
        "DEADLIFT" to "Deadlift", "SQUAT" to "Squat", "LUNGE" to "Lunge", "CURL" to "Curl", "TRICEPS_EXTENSION" to "Triceps extension",
        "LATERAL_RAISE" to "Lateral raise", "CALF_RAISE" to "Calf raise", "HIP_RAISE" to "Hip raise", "PLANK" to "Plank", "CRUNCH" to "Crunch",
        "FLYE" to "Flye", "SHRUG" to "Shrug", "PUSH_UP" to "Push-up",
    )
    // The same table as the web's `exerciseNames` (frontend/lib/i18n/nl/strength.ts).
    override val names = mapOf(
        "DUMBBELL_BENCH_PRESS" to "Dumbbell bench press", "INCLINE_DUMBBELL_BENCH_PRESS" to "Incline dumbbell bench press",
        "BARBELL_BENCH_PRESS" to "Barbell bench press", "DUMBBELL_SHOULDER_PRESS" to "Dumbbell shoulder press",
        "OVERHEAD_DUMBBELL_PRESS" to "Overhead dumbbell press", "DUMBBELL_ROW" to "Dumbbell row", "SEATED_CABLE_ROW" to "Seated cable row",
        "PULL_UP_ASSISTED" to "Assisted pull-up", "ROMANIAN_DEADLIFT" to "Romanian deadlift", "GOBLET_SQUAT" to "Goblet squat",
        "BARBELL_BACK_SQUAT" to "Barbell back squat", "WALKING_LUNGE" to "Walking lunge", "DUMBBELL_LUNGE" to "Dumbbell lunge",
        "DUMBBELL_BICEPS_CURL" to "Dumbbell biceps curl", "DUMBBELL_LATERAL_RAISE" to "Dumbbell lateral raise",
    )
}

/** The Kracht words in [this] language. */
val Lang.strength: StrengthDict get() = if (this == Lang.EN) StrengthEn else StrengthNl

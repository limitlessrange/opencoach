package dev.opencoach.mobile.i18n

import dev.opencoach.mobile.api.ExerciseRole
import dev.opencoach.mobile.api.SuggestionMode

// Words of the pain-aware coach (ADR 0016 section 7): the spot page's "Wat helpt", the exercise page, Kracht's
// "Voor je lichaam" and the HOLD advice. NL is informal "je" (docs/design/glossary-nl.md, section "Oefeningen"): roles
// are Rekken / Losmaken / Kracht, the held weight is "gevoelig" (never "geblesseerd" or "pijnlijk"), exercise names stay
// English, the physio line is the only medical sentence and never a diagnosis (ADR 0016 P1). Interface + one object per
// language: a missing word fails to compile; the maps are checked by DictTest.

interface BodyCoachDict {
    // ---- Spot page: "Wat helpt" ----
    val heading: String
    /** Under the heading: where the exercises come from. */
    val headingAside: String
    val modeLine: Map<SuggestionMode, String>
    val physioLine: String
    val roleWord: Map<ExerciseRole, String>
    /** Heads the recurring strength list. */
    val strongerHeading: String
    /** The small mark on a row done today. */
    val doneMark: String
    /** "Romanian deadlift: blijf op 30 kg" (Vandaag's Kracht preview). */
    fun heldLine(exercise: String, kg: String): String
    /** Head of the ONE row on the spot page that names every held weight and opens Kracht. */
    val heldHead: String
    /** One held weight in that row: "Romanian deadlift 30 kg" (no break before "kg"); items are joined with " · ". */
    fun heldItem(exercise: String, kg: String): String
    val noPhoto: String
    fun rowSpoken(name: String, role: String, done: Boolean): String

    // ---- Gedaan (the same words as Kracht) ----
    val done: String
    val doneMarked: String
    val notSaved: String
    val retry: String

    // ---- Exercise page ----
    /** The back link when the page was opened without a spot (with one it is the spot's name, as on the web). */
    val back: String
    val stepsHeading: String
    val musclesHeading: String
    val equipmentHeading: String
    /** Label of the Garmin exercise row ("In Garmin" · "Stretch hamstring"). */
    val garminHeading: String
    /** Photo n of total, for VoiceOver. */
    fun photoOf(n: Int, total: Int, name: String): String
    /**
     * Library equipment value to a word. A null value has NO line: upstream null means "not stated", not "nothing
     * needed" (Hamstring Stretch needs a strap); design review 2026-11-23, amends ADR 0016 P6.
     */
    val equipment: Map<String, String>
    /** Library muscle value to the body map's word, lower case for running text (the line is capitalised). */
    val muscles: Map<String, String>
    /** "Hamstrings · ook kuiten"; [secondary] is empty when the library names none. */
    fun muscleLine(primary: String, secondary: String): String

    // ---- Kracht: "Voor je lichaam" and HOLD ----
    val bodyHeading: String
    /** The note beside [bodyHeading] (the web's `body.sub`, #201.3). */
    val bodySub: String
    /** Line 2 of a "Voor je lichaam" row starts with it ("Rek en beweeg · 3 oefeningen"). */
    val modeWord: Map<SuggestionMode, String>
    /** "3 oefeningen" for line 2; REST has none. */
    fun exerciseCount(n: Int): String
    fun bodyRowSpoken(part: String, mode: String): String
    /** "Blijf op 30 kg: onderrug is gevoelig" (the exercise name is the row's head); without a part just "Blijf op 30 kg". */
    fun holdChange(kg: String, partClause: String?): String
    /** "onderrug is gevoelig" (the part in running text, after the colon). */
    fun sensitive(part: String): String
    /** "Laatst 3 × 12 met 30 kg". */
    fun holdWhy(sets: Int, reps: Int, kg: String?): String
    /** Kracht's lede when the only open advice is held back. */
    val ledeHold: String
}

object BodyCoachNl : BodyCoachDict {
    override val heading = "Wat helpt"
    override val headingAside = "algemene oefeningen"
    override val modeLine = mapOf(
        SuggestionMode.STRETCH to "Rek en beweeg dit gebied",
        SuggestionMode.GENTLE to "Rustig bewegen, niets forceren",
        SuggestionMode.REST to "Laat dit rusten",
    )
    override val physioLine = "Laat het nakijken als het blijft"
    override val roleWord = mapOf(
        ExerciseRole.STRETCH to "Rekken",
        ExerciseRole.MOBILITY to "Losmaken",
        ExerciseRole.STRENGTH to "Kracht",
    )
    override val strongerHeading = "Sterker maken"
    override val doneMark = "gedaan"
    override fun heldLine(exercise: String, kg: String) = "$exercise: blijf op $kg"
    override val heldHead = "Kracht: voor nu niet zwaarder"
    override fun heldItem(exercise: String, kg: String) = "$exercise ${kg.replace(' ', '\u00A0')}"
    override val noPhoto = "Geen foto"
    override fun rowSpoken(name: String, role: String, done: Boolean) = "$name, $role" + if (done) ", gedaan" else ""

    override val done = "Gedaan"
    override val doneMarked = "✓ Gedaan"
    override val notSaved = "Niet opgeslagen"
    override val retry = "Opnieuw"

    override val back = "Vandaag"
    override val stepsHeading = "Zo doe je het"
    override val musclesHeading = "Spieren"
    override val equipmentHeading = "Materiaal"
    override val garminHeading = "In Garmin"
    override fun photoOf(n: Int, total: Int, name: String) = "$name, foto $n van $total"
    override val equipment = mapOf(
        "body only" to "Eigen gewicht", "dumbbell" to "Dumbbell", "barbell" to "Barbell", "kettlebells" to "Kettlebell",
        "cable" to "Kabel", "machine" to "Machine", "bands" to "Band", "exercise ball" to "Fitnessbal", "medicine ball" to "Medicijnbal",
        "foam roll" to "Foamroller", "e-z curl bar" to "Curlstang", "other" to "Zie de stappen",
    )
    // The body map's names (web lib/i18n/nl/home.ts), so "Bovenrug" on a spot meets "bovenrug" here; same table as the web.
    override val muscles = mapOf(
        "abdominals" to "buikspieren", "abductors" to "zijkant heup", "adductors" to "lies", "biceps" to "biceps",
        "calves" to "kuiten", "chest" to "borst", "forearms" to "onderarmen", "glutes" to "billen", "hamstrings" to "hamstrings",
        "lats" to "zijkant rug", "lower back" to "onderrug", "middle back" to "bovenrug", "neck" to "nek",
        "quadriceps" to "quads", "shoulders" to "schouders", "traps" to "bovenkant schouders", "triceps" to "triceps",
    )
    override fun muscleLine(primary: String, secondary: String) = (primary + if (secondary.isEmpty()) "" else " · ook $secondary").replaceFirstChar { it.uppercase() }

    override val bodyHeading = "Voor je lichaam"
    override val bodySub = "plekken die je meldde"
    override val modeWord = mapOf(
        SuggestionMode.STRETCH to "Rek en beweeg",
        SuggestionMode.GENTLE to "Rustig bewegen",
        SuggestionMode.REST to "Laat rusten",
    )
    override fun exerciseCount(n: Int) = if (n == 1) "1 oefening" else "$n oefeningen"
    override fun bodyRowSpoken(part: String, mode: String) = "$part, $mode"
    override fun holdChange(kg: String, partClause: String?) = "Blijf op $kg" + (partClause?.let { ": $it" } ?: "")
    override fun sensitive(part: String) = "$part is gevoelig"
    override fun holdWhy(sets: Int, reps: Int, kg: String?) = "Laatst $sets × $reps" + (kg?.let { " met $it" } ?: "")
    override val ledeHold = "Voor nu geen zwaarder gewicht."
}

object BodyCoachEn : BodyCoachDict {
    override val heading = "What helps"
    override val headingAside = "general exercises"
    override val modeLine = mapOf(
        SuggestionMode.STRETCH to "Stretch and move this area",
        SuggestionMode.GENTLE to "Move gently, don't force it",
        SuggestionMode.REST to "Let this rest",
    )
    override val physioLine = "Have it checked if it stays"
    override val roleWord = mapOf(
        ExerciseRole.STRETCH to "Stretch",
        ExerciseRole.MOBILITY to "Mobility",
        ExerciseRole.STRENGTH to "Strength",
    )
    override val strongerHeading = "Make it stronger"
    override val doneMark = "done"
    override fun heldLine(exercise: String, kg: String) = "$exercise: stay at $kg"
    override val heldHead = "Strength: no heavier for now"
    override fun heldItem(exercise: String, kg: String) = "$exercise ${kg.replace(' ', '\u00A0')}"
    override val noPhoto = "No photo"
    override fun rowSpoken(name: String, role: String, done: Boolean) = "$name, $role" + if (done) ", done" else ""

    override val done = "Done"
    override val doneMarked = "✓ Done"
    override val notSaved = "Not saved"
    override val retry = "Retry"

    override val back = "Today"
    override val stepsHeading = "How to do it"
    override val musclesHeading = "Muscles"
    override val equipmentHeading = "Equipment"
    override val garminHeading = "In Garmin"
    override fun photoOf(n: Int, total: Int, name: String) = "$name, photo $n of $total"
    override val equipment = mapOf(
        "body only" to "Bodyweight", "dumbbell" to "Dumbbell", "barbell" to "Barbell", "kettlebells" to "Kettlebell",
        "cable" to "Cable", "machine" to "Machine", "bands" to "Band", "exercise ball" to "Exercise ball", "medicine ball" to "Medicine ball",
        "foam roll" to "Foam roller", "e-z curl bar" to "Curl bar", "other" to "See the steps",
    )
    override val muscles = mapOf(
        "abdominals" to "abs", "abductors" to "side of the hip", "adductors" to "groin", "biceps" to "biceps",
        "calves" to "calves", "chest" to "chest", "forearms" to "forearms", "glutes" to "glutes", "hamstrings" to "hamstrings",
        "lats" to "side of the back", "lower back" to "lower back", "middle back" to "upper back", "neck" to "neck",
        "quadriceps" to "quads", "shoulders" to "shoulders", "traps" to "top of the shoulders", "triceps" to "triceps",
    )
    override fun muscleLine(primary: String, secondary: String) = (primary + if (secondary.isEmpty()) "" else " · also $secondary").replaceFirstChar { it.uppercase() }

    override val bodyHeading = "For your body"
    override val bodySub = "spots you logged"
    override val modeWord = mapOf(
        SuggestionMode.STRETCH to "Stretch and move",
        SuggestionMode.GENTLE to "Move gently",
        SuggestionMode.REST to "Let it rest",
    )
    override fun exerciseCount(n: Int) = if (n == 1) "1 exercise" else "$n exercises"
    override fun bodyRowSpoken(part: String, mode: String) = "$part, $mode"
    override fun holdChange(kg: String, partClause: String?) = "Stay at $kg" + (partClause?.let { ": $it" } ?: "")
    override fun sensitive(part: String) = "$part is sensitive"
    override fun holdWhy(sets: Int, reps: Int, kg: String?) = "Last time $sets × $reps" + (kg?.let { " at $it" } ?: "")
    override val ledeHold = "No heavier weights for now."
}

/** The pain-aware coach words in [this] language. */
val Lang.body: BodyCoachDict get() = if (this == Lang.EN) BodyCoachEn else BodyCoachNl

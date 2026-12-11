package dev.garmincoach.mobile.i18n

/**
 * The client words of the workout builder: ADR 0026 section 6, the SECOND table ("Client words"), copied verbatim, key by key. `{name}` is a
 * placeholder. `BuilderWordsParityTest` parses the ADR table and fails (never skips) when this file and the ADR differ by one character or
 * one key. The server's card words (the first table) are rendered by the backend and never live here.
 */
class BuilderDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test. */
    operator fun get(key: String): String = words[key] ?: error("missing builder word: $key")
    val keys: Set<String> get() = words.keys

    /** [key] with its `{name}` placeholders filled. */
    fun w(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { acc, (name, value) -> acc.replace("{$name}", value) }
}

val Lang.builder: BuilderDict get() = if (this == Lang.NL) NlBuilder else EnBuilder

val NlBuilder = BuilderDict(
    mapOf(
        "workout.title" to "Workout",
        "workout.list" to "Workouts",
        "workout.empty" to "Nog geen eigen workouts. Vertel de coach wat je wilt verbeteren; samen stellen jullie er een samen.",
        "workout.focus" to "Voor: {topic}",
        "workout.why" to "Waarom",
        "workout.how" to "Zo doe je het",
        "workout.ownStep" to "Uitleg van de coach",
        "workout.rest" to "{seconds} s rust",
        "workout.perSide" to "per kant",
        "workout.done" to "Gedaan",
        "workout.askCoach" to "Vraag de coach om dit aan te passen",
        "workout.askCoachText" to "Kun je mijn workout \"{name}\" aanpassen?",
        "workout.rename" to "Naam wijzigen",
        "workout.remove" to "Workout verwijderen",
        "workout.removeNote" to "Hij verdwijnt ook uit je vaste trainingen.",
        "workout.reorder" to "Volgorde wijzigen",
        "workout.removeStep" to "Oefening verwijderen",
        "workout.edit" to "Bewerken",
        "workout.sets" to "Sets",
        "workout.reps" to "Herhalingen",
        "workout.seconds" to "Seconden",
        "workout.notFound" to "Deze workout bestaat niet (meer).",
        "workout.loadsSpot" to "Belast je {part}. Vraag de coach om een alternatief.",
        "focus.title" to "Focus",
        "focus.active" to "Waar je nu aan werkt",
        "focus.closed" to "Afgerond",
        "focus.review" to "Terugkijken op {date}",
        "focus.close" to "Afsluiten",
        "focus.empty" to "Nog geen focus. Die ontstaat in een gesprek met de coach.",
    ),
)

val EnBuilder = BuilderDict(
    mapOf(
        "workout.title" to "Workout",
        "workout.list" to "Workouts",
        "workout.empty" to "No workouts of your own yet. Tell the coach what you want to improve; together you'll put one together.",
        "workout.focus" to "For: {topic}",
        "workout.why" to "Why",
        "workout.how" to "How to do it",
        "workout.ownStep" to "The coach's description",
        "workout.rest" to "{seconds} s rest",
        "workout.perSide" to "per side",
        "workout.done" to "Done",
        "workout.askCoach" to "Ask the coach to change this",
        "workout.askCoachText" to "Could you change my workout \"{name}\"?",
        "workout.rename" to "Rename",
        "workout.remove" to "Remove workout",
        "workout.removeNote" to "It also leaves your fixed sessions.",
        "workout.reorder" to "Reorder",
        "workout.removeStep" to "Remove exercise",
        "workout.edit" to "Edit",
        "workout.sets" to "Sets",
        "workout.reps" to "Reps",
        "workout.seconds" to "Seconds",
        "workout.notFound" to "This workout doesn't exist (any more).",
        "workout.loadsSpot" to "Loads your {part}. Ask the coach for an alternative.",
        "focus.title" to "Focus",
        "focus.active" to "What you're working on",
        "focus.closed" to "Done",
        "focus.review" to "Look back on {date}",
        "focus.close" to "Close",
        "focus.empty" to "No focus yet. It comes out of a talk with the coach.",
    ),
)

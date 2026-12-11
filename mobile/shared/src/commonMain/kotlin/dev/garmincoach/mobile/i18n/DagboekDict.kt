package dev.garmincoach.mobile.i18n

import dev.garmincoach.mobile.api.BodyFlag
import dev.garmincoach.mobile.api.JournalItem

// Words of the Dagboek tab (journal + Lichaam), design v2 mocks `journal` and `body`. NL is the mock's copy in
// informal "je" (docs/design/glossary-nl.md); the pain/pattern lines are ported from frontend/lib/i18n/{nl,en}/home.ts.
// Interface + one object per language: a missing word fails to compile.

interface DagboekDict {
    // ---- Dagboek ----
    val subtitle: String
    val scopeJournal: String
    val scopeBody: String
    val scopeA11y: String
    val dayA11y: String
    fun dayToday(date: String): String
    fun dayYesterday(date: String): String
    fun logged(time: String?): String
    val loggedState: String
    val notLoggedState: String
    /** "linkerkuit", "linkerkuit en rechterkuit", "linkerkuit en 2 meer". */
    fun partsList(first: String, second: String?, more: Int): String
    /** Short names for chips and the frequency list (mock: "Stretchen", "Koude douche"); the rows use the full name. */
    val short: Map<JournalItem, String>
    fun partsTitle(item: String): String
    val partsHint: String
    val save: String
    val cancel: String
    val freqTitle: String
    fun times(n: Int): String
    val toInsights: String
    fun counted(n: Int, min: Int): String
    fun freqA11y(item: String, n: Int): String
    fun freqNote(min: Int): String
    val freqEmpty: String
    val footnote: String
    val openBody: String

    // ---- Lichaam ----
    val bodySubtitle: String
    val front: String
    val back: String
    fun figureA11y(front: Boolean): String
    val addSpot: String
    val pickRegion: String
    /** ADR 0009 region id -> name ("knees" -> "Knieën"). */
    val regions: Map<String, String>
    fun zoomTitle(region: String, front: Boolean): String
    val wholeBody: String
    val zoomHint: String
    val followTitle: String
    fun followQuestion(part: String): String
    val markedTitle: String
    val markedNone: String
    fun sinceDays(date: String, days: Int?): String
    val sinceToday: String
    fun editTitle(part: String, existing: Boolean): String
    val kindLabel: String
    val severityLabel: String
    val remove: String
    val patternsTitle: String
    val allPatterns: String
    val footer: String
    val patternsEmpty: String
    val flag: Map<BodyFlag, String>
    fun flagNote(part: String, words: String): String
    val noWorkout: String
    fun after(what: String): String
    fun dayAfter(what: String): String
    fun labelAfter(part: String, what: String): String
    val better: String
    val worse: String
    fun rowDirection(part: String, word: String, dayAfter: String): String
    fun rowQuiet(part: String, what: String, worse: Int, n: Int): String
    fun ofN(count: Int, n: Int): String
    fun needData(n: Int): String
    fun closest(head: String, label: String, n: Int, min: Int): String
}

val Lang.dagboek: DagboekDict get() = if (this == Lang.NL) NlDagboek else EnDagboek

object NlDagboek : DagboekDict {
    override val subtitle = "Wat je deed, naast je metingen"
    override val scopeJournal = "Dagboek"
    override val scopeBody = "Lichaam"
    override val scopeA11y = "Dagboek of lichaam"
    override val dayA11y = "Dag"
    override fun dayToday(date: String) = "Vandaag · $date"
    override fun dayYesterday(date: String) = "Gisteren · $date"
    override fun logged(time: String?) = if (time == null) "gelogd" else "gelogd $time"
    override val loggedState = "gelogd"
    override val notLoggedState = "niet gelogd"
    override fun partsList(first: String, second: String?, more: Int) = when {
        second == null -> first
        more == 0 -> "$first en $second"
        else -> "$first, $second en $more meer"
    }
    override val short = mapOf(JournalItem.STRETCHING to "Stretchen", JournalItem.COLD_EXPOSURE to "Koude douche", JournalItem.ILL to "Ziek")
    override fun partsTitle(item: String) = "$item: welke plekken?"
    override val partsHint = "Mag leeg blijven. Kies een gebied en tik de plekken aan."
    override val save = "Opslaan"
    override val cancel = "Annuleren"
    override val freqTitle = "Hoe vaak · laatste 5 weken"
    override fun times(n: Int) = "$n×"
    override val toInsights = "→ Wat werkt"
    override fun counted(n: Int, min: Int) = "$n van $min geteld"
    override fun freqA11y(item: String, n: Int) = "$item: $n keer in 5 weken"
    override fun freqNote(min: Int) = "Elk vakje is één dag, rechts is vandaag. Een dag telt mee zodra de metingen van die dag binnen zijn. Vanaf $min getelde dagen zie je in Wat werkt wat het doet."
    override val freqEmpty = "Nog niets gelogd in de laatste 5 weken."
    override val footnote = "Alleen vandaag en gisteren kun je aanpassen. Tik nog eens om iets te verwijderen."
    override val openBody = "Lichaam openen"

    override val bodySubtitle = "Plekken die je voelt, en hoe ze gaan"
    override val front = "Voorkant"
    override val back = "Achterkant"
    override fun figureA11y(front: Boolean) = "Lichaam, ${if (front) "voorkant" else "achterkant"}. Tik op een gebied om in te zoomen."
    override val addSpot = "Plek toevoegen"
    override val pickRegion = "Kies een gebied, of tik op het lichaam."
    override val regions = mapOf(
        "neck" to "Nek",
        "shoulders" to "Schouders",
        "arms" to "Armen",
        "chest-core" to "Borst en buik",
        "back" to "Rug",
        "hips" to "Heupen en billen",
        "thighs" to "Bovenbenen",
        "knees" to "Knieën",
        "lower-legs" to "Onderbenen",
        "feet" to "Voeten",
    )
    override fun zoomTitle(region: String, front: Boolean) = "$region · ${if (front) "voorkant" else "achterkant"}"
    override val wholeBody = "Hele lichaam"
    override val zoomHint = "Tik op de spier die je voelt."
    override val followTitle = "Vandaag nog te beantwoorden"
    override fun followQuestion(part: String) = "Hoe is je $part vandaag?"
    override val markedTitle = "Gemarkeerd"
    override val markedNone = "Niets gemarkeerd. Dat het goed voelt is ook goed om te weten."
    override fun sinceDays(date: String, days: Int?) = "sinds $date" + if (days != null && days > 1) " ($days dagen)" else ""
    override val sinceToday = "sinds vandaag"
    override fun editTitle(part: String, existing: Boolean) = "$part ${if (existing) "aanpassen" else "markeren"}"
    override val kindLabel = "Soort"
    override val severityLabel = "Ernst"
    override val remove = "Niet meer"
    override val patternsTitle = "Wat je lichaamslog laat zien"
    override val allPatterns = "Alle patronen"
    override val footer = "Een patroon in je eigen gegevens, geen diagnose. Pijn die erg is of blijft: ga naar een fysio of huisarts."
    override val patternsEmpty = "Patronen verschijnen hier zodra je na een paar trainingen hebt aangegeven hoe een lichaamsdeel voelde."
    override val flag = mapOf(
        BodyFlag.BAD_PAIN to "pijnlijk en ernstig",
        BodyFlag.PERSISTENT to "al twee weken of langer aan de gang",
        BodyFlag.WORSENING to "slechter in je laatste drie antwoorden",
    )
    override fun flagNote(part: String, words: String) = "$part is $words. Overweeg een fysio of huisarts."
    override val noWorkout = "een dag zonder training"
    override fun after(what: String) = "na $what"
    override fun dayAfter(what: String) = "de dag na $what"
    override fun labelAfter(part: String, what: String) = "$part na $what"
    override val better = "beter"
    override val worse = "slechter"
    override fun rowDirection(part: String, word: String, dayAfter: String) = "$part: $word $dayAfter"
    override fun rowQuiet(part: String, what: String, worse: Int, n: Int) = "$part na $what: geen duidelijk patroon, $worse van de $n keer slechter"
    override fun ofN(count: Int, n: Int) = "$count van $n"
    override fun needData(n: Int) = if (n == 1) "Nog 1 heeft meer gegevens nodig." else "Nog $n hebben meer gegevens nodig."
    override fun closest(head: String, label: String, n: Int, min: Int) = "$head Dichtstbij: $label, $n van $min."
}

object EnDagboek : DagboekDict {
    override val subtitle = "What you did, next to your numbers"
    override val scopeJournal = "Journal"
    override val scopeBody = "Body"
    override val scopeA11y = "Journal or body"
    override val dayA11y = "Day"
    override fun dayToday(date: String) = "Today · $date"
    override fun dayYesterday(date: String) = "Yesterday · $date"
    override fun logged(time: String?) = if (time == null) "logged" else "logged $time"
    override val loggedState = "logged"
    override val notLoggedState = "not logged"
    override fun partsList(first: String, second: String?, more: Int) = when {
        second == null -> first
        more == 0 -> "$first and $second"
        else -> "$first, $second and $more more"
    }
    override val short = mapOf(JournalItem.STRETCHING to "Stretching", JournalItem.COLD_EXPOSURE to "Cold shower", JournalItem.ILL to "Ill")
    override fun partsTitle(item: String) = "$item: which spots?"
    override val partsHint = "Can stay empty. Choose an area and tap the spots."
    override val save = "Save"
    override val cancel = "Cancel"
    override val freqTitle = "How often · last 5 weeks"
    override fun times(n: Int) = "$n×"
    override val toInsights = "→ What works"
    override fun counted(n: Int, min: Int) = "$n of $min counted"
    override fun freqA11y(item: String, n: Int) = "$item: $n ${if (n == 1) "time" else "times"} in 5 weeks"
    override fun freqNote(min: Int) = "Each square is one day, today on the right. A day counts once its measurements are in. From $min counted days, What works shows what it does."
    override val freqEmpty = "Nothing logged in the last 5 weeks yet."
    override val footnote = "Only today and yesterday can be changed. Tap again to remove something."
    override val openBody = "Open body"

    override val bodySubtitle = "Spots you feel, and how they go"
    override val front = "Front"
    override val back = "Back"
    override fun figureA11y(front: Boolean) = "Body, ${if (front) "front" else "back"}. Tap an area to zoom in."
    override val addSpot = "Add a spot"
    override val pickRegion = "Choose an area, or tap the body."
    override val regions = mapOf(
        "neck" to "Neck",
        "shoulders" to "Shoulders",
        "arms" to "Arms",
        "chest-core" to "Chest and belly",
        "back" to "Back",
        "hips" to "Hips and glutes",
        "thighs" to "Thighs",
        "knees" to "Knees",
        "lower-legs" to "Lower legs",
        "feet" to "Feet",
    )
    override fun zoomTitle(region: String, front: Boolean) = "$region · ${if (front) "front" else "back"}"
    override val wholeBody = "Whole body"
    override val zoomHint = "Tap the muscle you feel."
    override val followTitle = "Still to answer today"
    override fun followQuestion(part: String) = "How is your $part today?"
    override val markedTitle = "Marked"
    override val markedNone = "Nothing marked. Feeling fine is good to know too."
    override fun sinceDays(date: String, days: Int?) = "since $date" + if (days != null && days > 1) " ($days days)" else ""
    override val sinceToday = "since today"
    override fun editTitle(part: String, existing: Boolean) = "${if (existing) "Edit" else "Mark"} ${part.replaceFirstChar { it.lowercaseChar() }}"
    override val kindLabel = "Kind"
    override val severityLabel = "How bad"
    override val remove = "Not any more"
    override val patternsTitle = "What your body log shows"
    override val allPatterns = "All patterns"
    override val footer = "A pattern in your own data, not a diagnosis. Pain that is bad or lasts: see a physio or doctor."
    override val patternsEmpty = "Patterns show up here once you have said how a body part felt after a few workouts."
    override val flag = mapOf(
        BodyFlag.BAD_PAIN to "painful, and rated bad",
        BodyFlag.PERSISTENT to "going on for two weeks or more",
        BodyFlag.WORSENING to "worse in your last three answers",
    )
    override fun flagNote(part: String, words: String) = "$part has been $words. Consider a physio or doctor."
    override val noWorkout = "a day without a workout"
    override fun after(what: String) = "after $what"
    override fun dayAfter(what: String) = "the day after $what"
    override fun labelAfter(part: String, what: String) = "$part after $what"
    override val better = "better"
    override val worse = "worse"
    override fun rowDirection(part: String, word: String, dayAfter: String) = "$part: $word $dayAfter"
    override fun rowQuiet(part: String, what: String, worse: Int, n: Int) = "$part after $what: no clear pattern, worse $worse of $n times"
    override fun ofN(count: Int, n: Int) = "$count of $n"
    override fun needData(n: Int) = if (n == 1) "1 more needs data." else "$n more need data."
    override fun closest(head: String, label: String, n: Int, min: Int) = "$head Closest: $label, $n of $min."
}

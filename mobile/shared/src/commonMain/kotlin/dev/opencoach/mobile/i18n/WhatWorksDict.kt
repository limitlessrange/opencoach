package dev.opencoach.mobile.i18n

import dev.opencoach.mobile.api.RecoveredBy

// Words of "Wat werkt" in design v2 (docs/design/v2/system.md §7 EffectCard, EffectStrip, Valence word, HowToRead,
// ProgressRow; mock final/whatworks.html). NL is informal ("je"), glossary docs/design/glossary-nl.md: "teken van
// belasting / goed teken" are neutral words, never a colour. EN mirrors the web's English tone.

/** The plain kind word of a card (§7 EffectCard: Training / Dagboek / Tijdstip / Herstel / Achter elkaar). */
enum class EffectKind { TRAINING, RECOVERY, TIME_OF_DAY, BACK_TO_BACK, JOURNAL, BODY }

interface WhatWorksDict {
    val title: String
    val subtitle: String
    /** Filter chips: Alles, Trainingen, Dagboek, Tijdstip. */
    val chips: List<String>
    val howTitle: String
    val collapse: String
    val expand: String
    val howMean: String
    val howBand: String
    val howCount: String
    val guardrail: String
    fun clearHeading(n: Int): String
    val notClearHeading: String
    val waitingHeading: String
    val rankingHeading: String
    fun evidenceHeading(name: String): String
    fun kind(kind: EffectKind): String
    val nextMorning: String
    val sameDay: String
    val sizeClear: String
    /** Size and valence of a card that is not clear: one phrase, not two (ADR 0008 amendment 2026-12-28 point 6). */
    val notClearYet: String
    /** The headline of a card that is not clear: the metric, no change in numbers. */
    fun notClearHeadline(metric: String): String
    val valenceBetter: String
    val valenceWorse: String
    fun times(n: Int): String
    fun timesTwo(evening: Int, morning: Int): String
    fun consistency(k: Int, n: Int, word: String): String
    fun ofN(have: Int, of: Int): String
    fun timeOfDay(type: String): String
    fun backToBack(type: String): String
    fun recovery(type: String): String
    fun after(what: String): String
    fun recovered(by: RecoveredBy, metric: String): String?
    fun leftOut(k: Int): String
    /** "Wat zie je?" under the strip in the detail: what the rule and band are, then why it is clear or small. */
    fun stripExplain(clear: Boolean): String

    /** "Wat zie je?" of a not clear card whose mean lies outside the band, so the evidence draws no strip: one sentence instead of the explanation of a strip that is not there (ADR 0008 amendment #337 point 6). */
    val noStripExplain: String
    val tableTitle: String
    val tableNote: String
    fun tableCount(n: Int): String
    val tableTooFew: String
    val openDetail: String
    val back: String
    val emptyTitle: String
    fun emptySentence(min: Int): String
    val filterEmpty: String
    val bodyTitle: String
    val bodyFooter: String
    val bodyNoClear: String
    fun bodyQuiet(n: Int): String
    fun bodyRow(part: String, worse: Boolean, what: String, tagged: Boolean): String
    fun bodyLabel(part: String, what: String): String
    val bodyNoWorkout: String
    val bodyKindWord: String
    fun cardA11y(headline: String, valence: String, count: String, consistency: String?): String
    fun progressA11y(name: String, have: Int, of: Int): String
    /** Units read out in full for VoiceOver (§12: "milliseconden", not "ms"). */
    val spokenUnits: Map<String, String>
}

private fun cap(s: String) = s.replaceFirstChar { it.uppercaseChar() }

object NlWhatWorks : WhatWorksDict {
    override val title = "Wat werkt"
    override val subtitle = "Wat er de ochtend erna met jou gebeurt"
    override val chips = listOf("Alles", "Trainingen", "Dagboek", "Tijdstip")
    override val howTitle = "Zo lees je een kaart"
    override val collapse = "Inklappen"
    override val expand = "Uitklappen"
    override val howMean = "De dikke streep is het gemiddelde verschil, vergeleken met je 7-daggemiddelde."
    override val howBand = "De baan is je normale schommeling. Duidelijk is een verschil dat erbuiten valt én zo vaak gezien is dat toeval onwaarschijnlijk is."
    override val howCount = "\"8 van 9 lager\": zo vaak ging het dezelfde kant op."
    override val guardrail = "Een verband, geen bewijs: andere dingen kunnen meespelen. We tonen een verband pas vanaf 5 keer."
    override fun clearHeading(n: Int) = if (n == 1) "1 duidelijk verband" else "$n duidelijke verbanden"
    override val notClearHeading = "Niet duidelijk"
    override val waitingHeading = "Nog niet genoeg gegevens"
    override val rankingHeading = "Ranglijst · groot effect eerst"
    override fun evidenceHeading(name: String) = "$name · het bewijs"
    override fun kind(kind: EffectKind) = when (kind) {
        EffectKind.TRAINING -> "Training"
        EffectKind.RECOVERY -> "Herstel"
        EffectKind.TIME_OF_DAY -> "Tijdstip"
        EffectKind.BACK_TO_BACK -> "Achter elkaar"
        EffectKind.JOURNAL -> "Dagboek"
        EffectKind.BODY -> "Lichaam"
    }
    override val nextMorning = "de ochtend erna"
    override val sameDay = "die dag"
    override val sizeClear = "duidelijk"
    override val notClearYet = "nog geen duidelijk effect"
    override fun notClearHeadline(metric: String) = "${cap(metric)} niet duidelijk anders"
    override val valenceBetter = "goed teken"
    override val valenceWorse = "teken van belasting"
    override fun times(n: Int) = "$n keer"
    override fun timesTwo(evening: Int, morning: Int) = "$evening en $morning keer"
    override fun consistency(k: Int, n: Int, word: String) = "$k van $n $word"
    override fun ofN(have: Int, of: Int) = "$have van $of"
    override fun timeOfDay(type: String) = "$type 's avonds vs. 's ochtends"
    override fun backToBack(type: String) = "$type twee dagen achter elkaar"
    override fun recovery(type: String) = "Herstel na ${type.lowercase()}"
    override fun after(what: String) = "Na $what"
    override fun recovered(by: RecoveredBy, metric: String) = when (by) {
        RecoveredBy.MORNING_1 -> "Geen duidelijke dip de dag erna."
        RecoveredBy.MORNING_2 -> "${cap(metric)} is na 2 dagen weer normaal."
        RecoveredBy.NOT_WITHIN_2 -> "Twee dagen later nog niet terug op je normaal."
        RecoveredBy.UNKNOWN -> null
    }
    override fun leftOut(k: Int) = if (k == 1) "1 sessie weggelaten: er volgde een andere training voor de ochtend erna." else "$k sessies weggelaten: er volgde een andere training voor de ochtend erna."
    override fun stripExplain(clear: Boolean) =
        "De dikke streep is het gemiddelde verschil. De grijze baan is je normale schommeling. " +
            if (clear) "Het gemiddelde valt buiten die baan, en zo vaak dat toeval onwaarschijnlijk is: daarom duidelijk."
            else "Het verschil valt binnen die baan, of is nog niet vaak genoeg gezien om toeval uit te sluiten."
    override val noStripExplain = "Dit verschil kan ook toeval zijn, of aan de dag van de week liggen."
    override val tableTitle = "Alle metingen"
    override val tableNote = "Verschil met je 7-daggemiddelde, gemiddeld over de keren met gegevens."
    override fun tableCount(n: Int) = "$n×"
    override val tableTooFew = "te weinig"
    override val openDetail = "Bekijk het bewijs"
    override val back = "Wat werkt"
    override val emptyTitle = "Nog geen verbanden"
    override fun emptySentence(min: Int) = "Ze verschijnen zodra een soort training of een dagboekitem ongeveer $min keer is voorgekomen."
    override val filterEmpty = "Hier staat nog niets. Kies een andere groep."
    override val bodyTitle = "Je lichaamslog"
    override val bodyFooter = "Een patroon in je eigen gegevens, geen diagnose. Pijn die erg is of blijft: ga naar een fysio of huisarts."
    override val bodyNoClear = "Nog geen patroon in je lichaamslog met een duidelijke richting."
    override fun bodyQuiet(n: Int) = if (n == 1) "Nog 1 heeft genoeg gegevens en laat geen duidelijk patroon zien." else "Nog $n hebben genoeg gegevens en laten geen duidelijk patroon zien."
    override fun bodyRow(part: String, worse: Boolean, what: String, tagged: Boolean) =
        "$part ${if (worse) "slechter" else "beter"} ${if (tagged) "na" else "de dag na"} $what"
    override fun bodyLabel(part: String, what: String) = "$part na $what"
    override val bodyNoWorkout = "een dag zonder training"
    override val bodyKindWord = "Lichaam"
    override fun cardA11y(headline: String, valence: String, count: String, consistency: String?) =
        listOfNotNull(headline, valence, count, consistency).joinToString(". ") + "."
    override fun progressA11y(name: String, have: Int, of: Int) = "$name: $have van $of keer, nog niet genoeg gegevens."
    override val spokenUnits = mapOf(" ms" to " milliseconden", " bpm" to " slagen per minuut", " min" to " minuten")
}

object EnWhatWorks : WhatWorksDict {
    override val title = "What works"
    override val subtitle = "What happens to you the morning after"
    override val chips = listOf("All", "Workouts", "Journal", "Time of day")
    override val howTitle = "How to read a card"
    override val collapse = "Collapse"
    override val expand = "Expand"
    override val howMean = "The thick rule is the average difference, compared with your 7-day average."
    override val howBand = "The band is your normal swing. Clear is a difference that falls outside it and was seen often enough that chance is unlikely."
    override val howCount = "\"8 of 9 lower\": how often it went the same way."
    override val guardrail = "A link, not proof: other things can play a part. We only show a link from 5 times on."
    override fun clearHeading(n: Int) = if (n == 1) "1 clear link" else "$n clear links"
    override val notClearHeading = "Not clear"
    override val waitingHeading = "Not enough data yet"
    override val rankingHeading = "Ranking · biggest effect first"
    override fun evidenceHeading(name: String) = "$name · the evidence"
    override fun kind(kind: EffectKind) = when (kind) {
        EffectKind.TRAINING -> "Workout"
        EffectKind.RECOVERY -> "Recovery"
        EffectKind.TIME_OF_DAY -> "Time of day"
        EffectKind.BACK_TO_BACK -> "Back to back"
        EffectKind.JOURNAL -> "Journal"
        EffectKind.BODY -> "Body"
    }
    override val nextMorning = "the morning after"
    override val sameDay = "that day"
    override val sizeClear = "clear"
    override val notClearYet = "no clear effect yet"
    override fun notClearHeadline(metric: String) = "${cap(metric)} not clearly different"
    override val valenceBetter = "good sign"
    override val valenceWorse = "sign of strain"
    override fun times(n: Int) = if (n == 1) "1 time" else "$n times"
    override fun timesTwo(evening: Int, morning: Int) = "$evening and $morning times"
    override fun consistency(k: Int, n: Int, word: String) = "$k of $n $word"
    override fun ofN(have: Int, of: Int) = "$have of $of"
    override fun timeOfDay(type: String) = "$type in the evening vs. the morning"
    override fun backToBack(type: String) = "$type two days in a row"
    override fun recovery(type: String) = "Recovery after ${type.lowercase()}"
    override fun after(what: String) = "After $what"
    override fun recovered(by: RecoveredBy, metric: String) = when (by) {
        RecoveredBy.MORNING_1 -> "No clear dip the day after."
        RecoveredBy.MORNING_2 -> "${cap(metric)} is back to normal after 2 days."
        RecoveredBy.NOT_WITHIN_2 -> "Not back to your normal two days later."
        RecoveredBy.UNKNOWN -> null
    }
    override fun leftOut(k: Int) = if (k == 1) "1 session left out: another workout followed before the next morning." else "$k sessions left out: another workout followed before the next morning."
    override fun stripExplain(clear: Boolean) =
        "The thick rule is the average difference. The grey band is your normal swing. " +
            if (clear) "The average falls outside that band, and so often that chance is unlikely: that is why it is clear."
            else "The difference falls inside that band, or has not been seen often enough to rule out chance."
    override val noStripExplain = "This difference may also be chance, or the day of the week."
    override val tableTitle = "All measurements"
    override val tableNote = "Difference from your 7-day average, averaged over the times with data."
    override fun tableCount(n: Int) = "$n×"
    override val tableTooFew = "too few"
    override val openDetail = "See the evidence"
    override val back = "What works"
    override val emptyTitle = "No links yet"
    override fun emptySentence(min: Int) = "They appear once a kind of workout or a journal item has come up about $min times."
    override val filterEmpty = "Nothing here yet. Pick another group."
    override val bodyTitle = "Your body log"
    override val bodyFooter = "A pattern in your own data, not a diagnosis. Pain that is bad or lasts: see a physio or doctor."
    override val bodyNoClear = "No body-log pattern with a clear direction yet."
    override fun bodyQuiet(n: Int) = "$n ${if (n == 1) "more has" else "more have"} enough data and shows no clear pattern."
    override fun bodyRow(part: String, worse: Boolean, what: String, tagged: Boolean) =
        "$part ${if (worse) "worse" else "better"} ${if (tagged) "after" else "the day after"} $what"
    override fun bodyLabel(part: String, what: String) = "$part after $what"
    override val bodyNoWorkout = "a day without a workout"
    override val bodyKindWord = "Body"
    override fun cardA11y(headline: String, valence: String, count: String, consistency: String?) =
        listOfNotNull(headline, valence, count, consistency).joinToString(". ") + "."
    override fun progressA11y(name: String, have: Int, of: Int) = "$name: $have of $of times, not enough data yet."
    override val spokenUnits = mapOf(" ms" to " milliseconds", " bpm" to " beats per minute", " min" to " minutes")
}

/** The Wat werkt words in [lang]. */
val Lang.whatWorks: WhatWorksDict get() = if (this == Lang.NL) NlWhatWorks else EnWhatWorks

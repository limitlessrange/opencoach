package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.NovaDayDto
import dev.opencoach.mobile.api.NovaDto
import dev.opencoach.mobile.api.NovaSource
import dev.opencoach.mobile.api.NovaState
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.nova

/**
 * ADR 0042 (NOVA): every decision the screens make about the NOVA group, as pure functions: which item gets a chip and its words, what the day
 * section says in each state and how far its bar is filled. The server counts the day (section 7): nothing here sums or compares kcal. Neutral
 * for every group (N11): there is no colour, icon or word that depends on the group number; the group only fills `{group}` and `{name}`.
 */
object Nova {
    /** The groups of the classification; a number outside it is unknown (never shown). */
    val GROUPS: IntRange = 1..4

    // ---- the chip of an item (section 8, "Item label") ----

    /**
     * The label of one item: [text] is "NOVA 4" ("± NOVA 4" when the group is the model's estimate), [spoken] the sentence with the group's name
     * ("NOVA-groep 4, Ultrabewerkt, geschat"). Each is one piece: the digit never parts from "NOVA", the "±" never from its word.
     */
    data class Chip(val group: Int, val estimate: Boolean, val text: String, val spoken: String)

    /**
     * The chip of an entry, or null: no `nova`, a group outside 1..4, a source this app does not know (reads as no label, as for any unknown code), and
     * never on a GARMIN row (Garmin entries carry no NOVA group: the server ignores it for them, the app shows none).
     */
    fun chip(nova: NovaDto?, source: FoodSource, lang: Lang): Chip? {
        if (source == FoodSource.GARMIN) return null
        return chipOf(nova, lang)
    }

    /**
     * The chip of a row of "Eerder toegevoegd" (ADR 0042 amendment): a product, a quick entry or an estimate only, never an own product or a
     * recipe, also when a person set their group.
     */
    fun recentChip(nova: NovaDto?, source: FoodSource, lang: Lang): Chip? =
        if (source == FoodSource.OFF || source == FoodSource.QUICK || source == FoodSource.ESTIMATE) chipOf(nova, lang) else null

    /** [chip] for an item that is not an entry row (the estimate list, the editor): the same rule without the GARMIN row check. */
    fun chipOf(nova: NovaDto?, lang: Lang): Chip? {
        val group = nova?.group?.takeIf { it in GROUPS } ?: return null
        val estimate = when (nova.source) {
            NovaSource.OFF, NovaSource.USER -> false
            NovaSource.ESTIMATE -> true
            NovaSource.UNKNOWN, null -> return null
        }
        val words = lang.nova
        val g = group.toString()
        val name = words["food.nova.group.$group"]
        val text = words.fill(if (estimate) "food.nova.chipEstimate" else "food.nova.chip", "group" to g)
        val spoken = words.fill(if (estimate) "food.nova.spokenEstimate" else "food.nova.spoken", "group" to g, "name" to name)
        return Chip(group, estimate, bind(text), spoken)
    }

    /** "NOVA 4" and "± NOVA 4" never break inside: a no-break space after each word that has a partner. */
    private fun bind(text: String): String = text.replace("± ", "±${FoodText.NBSP}").replace("NOVA ", "NOVA${FoodText.NBSP}")

    // ---- what a client sends (section 5 rows 18-22, section 6) ----

    /**
     * The group of [nova] as the editors show it: 1..4, or null when there is none, the group is outside the classification or the source is one this app
     * does not know (UNKNOWN reads as no label, as for the chip).
     */
    fun selected(nova: NovaDto?): Int? {
        val group = nova?.group?.takeIf { it in GROUPS } ?: return null
        return if (nova.source == NovaSource.UNKNOWN) null else group
    }

    /**
     * An item's nova as a POST or a PUT carries it (a recent re-add of an ESTIMATE or QUICK entry, the estimate confirm, a fixed meal item): `{group, source}`
     * as it was read, so the source is kept (N16). UNKNOWN is decoded but never sent: a group without a known source, or outside 1..4, sends null.
     */
    fun sent(nova: NovaDto?): NovaDto? {
        val group = nova?.group?.takeIf { it in GROUPS } ?: return null
        val source = nova.source?.takeIf { it != NovaSource.UNKNOWN } ?: return null
        return NovaDto(group, source)
    }

    /**
     * The `nova` key of a PATCH (section 6): null = leave the key out (the choice is the stored group); `{group: n}` sets it; `{group: null}` clears it
     * ("Onbekend"). Only the group travels; the server stamps the source USER.
     */
    fun patch(stored: NovaDto?, choice: Int?): NovaDto? {
        val now = choice?.takeIf { it in GROUPS }
        return if (now == selected(stored)) null else NovaDto(group = now)
    }

    /** A pick in the fixed meal editor: `{group, USER}`; "Onbekend" (null) sets no group. */
    fun picked(choice: Int?): NovaDto? = choice?.takeIf { it in GROUPS }?.let { NovaDto(it, NovaSource.USER) }

    /** The editors have the control for every entry but a GARMIN one (the server ignores a group on it). */
    fun editable(source: FoodSource): Boolean = source != FoodSource.GARMIN

    // ---- the editor control (section 8, "Entry editor", "Fixed meal editor") ----

    /** One option of the single choice: [group] 1..4 or null for "Onbekend"; [text] is what is drawn, [spoken] what is said (the same, without the middle dot). */
    data class Option(val group: Int?, val text: String, val spoken: String)

    /** The five options in order: 1..4 as "4 · Ultrabewerkt", then "Onbekend". */
    fun options(lang: Lang): List<Option> {
        val words = lang.nova
        return GROUPS.map { g ->
            val name = words["food.nova.group.$g"]
            // The digit and its dot stay with the name (a "4 ·" alone on a line reads as a stray mark at accessibility sizes).
            Option(g, words.fill("food.nova.option", "group" to g.toString(), "name" to name).replace("$g · ", "$g${FoodText.NBSP}·${FoodText.NBSP}"), "$g, $name")
        } + Option(null, words["food.nova.unknown"], words["food.nova.unknown"])
    }

    fun fieldLabel(lang: Lang): String = lang.nova["food.nova.field"]

    /** The option the disclosure row of a fixed meal item shows as its value (N20): the chosen group's text, "Onbekend" for none or a group outside 1..4. */
    fun chosenOption(selected: Int?, lang: Lang): Option {
        val all = options(lang)
        return all.firstOrNull { it.group != null && it.group == selected } ?: all.last()
    }

    /** N19: how many characters of an explain row, up to and including its first colon, carry weight ("1 Onbewerkt of weinig bewerkt:"); 0 = no colon, no weight. */
    fun explainLead(row: String): Int = row.indexOf(':').let { if (it < 0) 0 else it + 1 }

    /** `food.nova.from.<source>` for a stored value that has a group and a known source; null otherwise (nothing to say about where it came from). */
    fun fromLine(stored: NovaDto?, lang: Lang): String? {
        selected(stored) ?: return null
        val source = stored?.source ?: return null
        return lang.nova["food.nova.from.${source.name}"]
    }

    /** The disclosure under the control: toggle, intro and the four group lines (the day section's foot says the same words). */
    data class Explain(val toggle: String, val intro: String, val groups: List<String>)

    fun explain(lang: Lang): Explain {
        val words = lang.nova
        return Explain(words["food.nova.explainToggle"], words["food.nova.explainIntro"], GROUPS.map { words["food.nova.explain.$it"] })
    }

    // ---- the day section (section 8, "Day view") ----

    enum class DayState { NONE, PARTIAL, FULL }

    /**
     * The section of the Eten day. [lines] are its sentences in order: NONE only `none`; PARTIAL `atLeast` (`zeroPartial` when no known kcal is
     * group 4) then `coverage`; FULL `share` (`zeroFull` when the share is 0) then `coverageAll`. [fraction] (0 to 1) is the one bar's fill, the
     * server's percent; null = no bar (NONE, or a share of 0). The bar is decoration: the lines say it. [explain] is the foot's disclosure.
     */
    data class DayView(
        val state: DayState,
        val title: String,
        val lines: List<String>,
        /** The part of `lines[0]` that is the share's number ("24 %", one piece), in the numbers' weight; empty when the line has none. */
        val strong: List<String>,
        val fraction: Float?,
        val explainToggle: String,
        val explainIntro: String,
        val explain: List<String>,
        val source: String,
    )

    /**
     * The section, or null when the server sent no block (GARMIN or NONE intake, a stub scenario without NOVA, an older server). A block with state
     * NONE shows the `none` sentence also when it has kcal 0 (N13: a day of only 0 kcal entries); an unknown state gives null (N17).
     */
    fun dayViewOf(day: FoodDay, lang: Lang): DayView? = dayView(day.nova, lang)

    /** [dayViewOf]'s rules on the block alone. */
    fun dayView(block: NovaDayDto?, lang: Lang): DayView? {
        if (block == null) return null
        val words = lang.nova
        val state = when (block.state) {
            NovaState.FULL -> DayState.FULL
            NovaState.PARTIAL -> DayState.PARTIAL
            NovaState.NONE -> DayState.NONE
            // N17: a state this app does not know says nothing: no section, as for a missing block.
            NovaState.UNKNOWN -> return null
        }
        // A FULL or PARTIAL block the server gave without a percent cannot be said in a number: it reads as NONE rather than as 0 (unknown is not 0).
        val percent = block.percent
        // N22: a PARTIAL block without knownPercent reads as NONE too; FULL does not need it.
        val shown = if (state != DayState.NONE && percent == null) DayState.NONE
        else if (state == DayState.PARTIAL && block.knownPercent == null) DayState.NONE
        else state
        val number = "${percent ?: 0}${FoodText.NBSP}%"
        val (lines, strong) = when (shown) {
            DayState.NONE -> listOf(words["food.nova.none"]) to emptyList()
            DayState.FULL ->
                if (percent == 0) listOf(words["food.nova.zeroFull"], words["food.nova.coverageAll"]) to emptyList()
                else listOf(pct(lang, "food.nova.share", percent), words["food.nova.coverageAll"]) to listOf(number)
            DayState.PARTIAL ->
                if (block.upfKcal <= 0.0) listOf(words["food.nova.zeroPartial"], pct(lang, "food.nova.coverage", block.knownPercent)) to emptyList()
                else listOf(pct(lang, "food.nova.atLeast", percent), pct(lang, "food.nova.coverage", block.knownPercent)) to listOf(number)
        }
        val fraction = if (shown == DayState.NONE || percent == null || percent <= 0) null else Micros.barShare(percent / 100f)
        return DayView(
            shown, words["food.nova.title"], lines, strong, fraction,
            words["food.nova.explainToggle"], words["food.nova.explainIntro"], GROUPS.map { words["food.nova.explain.$it"] }, words["food.nova.source"],
        )
    }

    private fun pct(lang: Lang, key: String, value: Int?): String = FoodText.nb(lang.nova.fill(key, "pct" to (value ?: 0).toString()))
}

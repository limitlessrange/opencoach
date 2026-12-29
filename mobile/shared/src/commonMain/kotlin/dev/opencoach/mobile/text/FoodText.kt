package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.CarbGuide
import dev.opencoach.mobile.api.CarbRef
import dev.opencoach.mobile.api.CarbsNone
import dev.opencoach.mobile.api.CoachProfile
import dev.opencoach.mobile.api.DayClass
import dev.opencoach.mobile.api.FloorBasis
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.api.PaceCap
import dev.opencoach.mobile.api.WeekBalance
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.api.WeightGrip
import dev.opencoach.mobile.api.WeightGripState
import dev.opencoach.mobile.api.FoodDay
import dev.opencoach.mobile.api.FoodEntry
import dev.opencoach.mobile.api.FoodPortion
import dev.opencoach.mobile.api.PortionWords
import dev.opencoach.mobile.api.FoodSource
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.IntakeSource
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.Per100
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.PlannedMealItem
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.api.TargetHistoryDay
import dev.opencoach.mobile.api.FoodTarget
import dev.opencoach.mobile.api.TargetSource
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.DASH
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.format.formatWeekdayShort
import dev.opencoach.mobile.format.isoWeek
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.photo
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.state.message
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The fields an `INVALID_NUTRITION` can name (ADR 0022 F1.3), and the fields of the forms. */
enum class FoodField { NAME, AMOUNT, KCAL, PROTEIN, CARBS, FAT, ALCOHOL, MACROS, BRAND, BARCODE }

/** What a failed write says: a line above the commit, lines under fields, and whether the entry is gone (ENTRY_NOT_FOUND). */
data class WriteIssue(val general: String?, val fields: Map<FoodField, String>, val gone: Boolean = false)

/** What a planned row offers (F35.5), see [FoodText.plannedRowMode]. */
enum class PlannedRowMode { EAT, EAT_SKIP, SKIPPED }

/** One slot of the day page: its title, its total and what is in it (food.md 3.1). */
data class SlotGroup(val slot: MealSlot, val entries: List<FoodEntry>, val planned: List<PlannedMealItem>, val totalKcal: Double?)

/** One "Gisteren ... Ook vandaag" row (D75): the slot and yesterday's copyable entries. */
data class CopyRow(val slot: MealSlot, val entries: List<FoodEntry>) {
    /** The sum of the known kcal; null when no entry knows its kcal (the row then shows a dash, never "0 kcal"). */
    val kcal: Double? get() = entries.mapNotNull { it.kcal }.takeIf { it.isNotEmpty() }?.sum()
}

/** Meter geometry: [fill] and [tick] are fractions of the scale 0 .. max(target, eaten). */
data class Meter(val fill: Float, val tick: Float)

/** One entry row as words: the shared column set is name | amount | kcal, line 2 is [note]. */
data class EntryRow(val entry: FoodEntry, val name: String, val amount: String?, val kcal: String, val note: String?, val spoken: String, val chip: Nova.Chip? = null)

/** One row of the target ledger (food.md 8.1). */
data class LedgerRow(val label: String, val value: String, val note: String?, val rule: Boolean = false, val strong: Boolean = false, val extraNote: String? = null)

/** A week of the history for the hidden list and the spoken text (food.md 9). */
data class WeekSummary(val week: Int, val complete: Int, val meanIntake: Double?, val meanTarget: Double?)

/**
 * The words of the food log and the daily target (ADR 0022 section 10, food.md). Pure functions of the data and the
 * language; the dictionary is `i18n/FoodDict.kt`, the one placeholder filler is [PlanText.fill]. Number + unit and sign +
 * number take a no-break space ([nb]); the minus is U+2212 (it is in the words); `null` macros are omitted, never "0 g".
 */
object FoodText {
    /** U+00A0 written as an escape: it was a plain space in the file, so no number was ever bound to its unit (A16, food.md 11). */
    val NBSP: Char = Char(0xA0) // U+00A0 by its code, never as a raw (invisible) character (N24)
    private val UNIT_GAP = Regex("""(\d) (kcal|kg|g|ml|portie|porties|serving|servings)\b""")
    private val SIGN_GAP = Regex("""([−+]) (?=\d)""")
    /** "kcal per 100 g": the "per" stays with its number (and the number with its unit above), so the unit never wraps alone at a large text size. */
    private val PER_GAP = Regex("""\b(per) (\d)""")

    const val MIN_QUERY = 3
    const val MAX_QUERY = 80
    const val MAX_ESTIMATE_TEXT = 500
    private val BARCODE = Regex("""^\d{6,14}$""")

    /** food.md 11: a number never parts from its unit, a sign never from its number. */
    fun nb(text: String): String =
        PCT_GAP.replace(PER_GAP.replace(SIGN_GAP.replace(UNIT_GAP.replace(text) { "${it.groupValues[1]}$NBSP${it.groupValues[2]}" }) { "${it.groupValues[1]}$NBSP" }) { "${it.groupValues[1]}$NBSP${it.groupValues[2]}" }) { "${it.groupValues[1]}$NBSP%" }

    /** F23: "0,5 %" (the cap note) keeps the percent sign with its number. */
    private val PCT_GAP = Regex("""(\d) %""")

    /** One food word with its placeholders filled and its units bound (visible text). */
    fun w(lang: Lang, key: String, vararg vars: Pair<String, String?>): String = nb(PlanText.fill(lang.food[key], vars.toMap()))

    /**
     * D81 §2: a chart end label as its name and its number ("gem. verbrand 2.560" = "gem. verbrand" + "2.560"), split where the
     * first placeholder starts. The chart draws them on one line when that fits its gutter, else name over number; never truncated.
     */
    fun endLabel(lang: Lang, key: String, vararg vars: Pair<String, String?>): Pair<String, String> {
        val template = lang.food[key]
        val at = template.indexOf('{')
        if (at < 0) return template to ""
        return template.substring(0, at).trim() to nb(PlanText.fill(template.substring(at), vars.toMap()))
    }

    /** Plain text for the spoken strings: no-break spaces read as spaces. */
    fun plain(s: String): String = s.replace(NBSP, ' ')

    // ---- numbers ----

    fun n(v: Double, lang: Lang): String = formatNumber(v.roundToInt().toDouble(), lang)

    /** Up to [maxFraction] decimals, trailing zeros dropped ("1,5", "0,25", "60"). */
    fun trimmed(v: Double, lang: Lang, maxFraction: Int): String {
        val s = formatNumber(v, lang, maxFraction)
        val sep = if (lang == Lang.NL) ',' else '.'
        return if (s.contains(sep)) s.trimEnd('0').trimEnd(sep) else s
    }

    /** A number as text for an input: locale decimal separator, no grouping, at most one decimal. */
    fun field(v: Double?, lang: Lang): String {
        if (v == null) return ""
        val s = trimmed(v, lang, 1)
        return if (lang == Lang.NL) s.replace(".", "") else s.replace(",", "")
    }

    fun pace(kg: Double, lang: Lang): String = trimmed(kg, lang, 2)

    fun codePoints(s: String): Int = s.count { !it.isLowSurrogate() }

    fun capCodePoints(s: String, max: Int): String {
        var count = 0
        val out = StringBuilder()
        for (ch in s) {
            if (!ch.isLowSurrogate()) {
                if (count == max) break
                count++
            }
            out.append(ch)
        }
        return out.toString()
    }

    /** "1,5" or "1.5" -> 1.5; "" -> null; anything else NaN. */
    fun parseDecimal(text: String): Double? {
        val t = text.trim().replace(',', '.')
        if (t.isEmpty()) return null
        return if (Regex("""^\d*\.?\d+$|^\d+\.$""").matches(t)) t.toDoubleOrNull() ?: Double.NaN else Double.NaN
    }

    fun isBarcodeQuery(q: String): Boolean = BARCODE.matches(q.trim())

    // ---- dates and slots ----

    /** "di 1 dec": Intl short weekday + day + short month. */
    fun dateLabel(date: String, lang: Lang): String = "${formatWeekdayShort(date, lang)} ${formatDayShort(date, lang)}"

    fun slotName(slot: MealSlot, lang: Lang): String = if (slot == MealSlot.UNKNOWN) DASH else lang.plan["meal.$slot"]

    fun lowerFirst(s: String): String = s.replaceFirstChar { it.lowercase() }
    fun upperFirst(s: String): String = s.replaceFirstChar { it.uppercase() }

    /** food.md 4.2: before 10:30 Ontbijt, 10:30-15:00 Lunch, 15:00-17:00 Tussendoor, 17:00-21:00 Avondeten, after 21:00 Tussendoor. */
    fun slotByClock(minuteOfDay: Int): MealSlot = when {
        minuteOfDay < 10 * 60 + 30 -> MealSlot.BREAKFAST
        minuteOfDay < 15 * 60 -> MealSlot.LUNCH
        minuteOfDay < 17 * 60 -> MealSlot.SNACK
        minuteOfDay < 21 * 60 -> MealSlot.DINNER
        else -> MealSlot.SNACK
    }

    val SLOTS: List<MealSlot> = listOf(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER, MealSlot.SNACK)

    // ---- amounts and entries ----

    fun kcalText(kcal: Double?, lang: Lang): String = if (kcal == null) DASH else w(lang, "food.kcal", "n" to n(kcal, lang))

    fun amountText(amount: Double, unit: FoodUnit, lang: Lang): String = when (unit) {
        FoodUnit.G -> w(lang, "food.grams", "n" to trimmed(amount, lang, 1))
        FoodUnit.ML -> w(lang, "food.ml", "n" to trimmed(amount, lang, 1))
        else -> nb(if (amount == 1.0) lang.plan["meal.servings.one"] else PlanText.fill(lang.plan["meal.servings.other"], mapOf("n" to trimmed(amount, lang, 1))))
    }

    /** The name of an entry: a nameless QUICK entry is `food.entry.unnamed`. */
    fun entryName(e: FoodEntry, lang: Lang): String = e.name?.takeIf { it.isNotBlank() } ?: lang.food["food.entry.unnamed"]

    /** "4 plakjes" for an item that counts a portion (ADR 0030), else the amount in g, ml or servings. */
    fun amountOrCount(amount: Double, unit: FoodUnit, portion: FoodPortion?, count: Double?, lang: Lang, portions: List<PortionWords> = Portions.FALLBACK): String =
        if (portion != null && count != null && count > 0) Portions.countText(portions, portion.name, count, lang) else amountText(amount, unit, lang)

    /** The macros an entry does not know, as words in the order eiwit, koolhydraten, vet. */
    fun missingMacros(e: FoodEntry, lang: Lang): List<String> = listOfNotNull(
        lang.food["food.macro.protein"].takeIf { e.proteinG == null },
        lang.food["food.macro.carbs"].takeIf { e.carbsG == null },
        lang.food["food.macro.fat"].takeIf { e.fatG == null },
    )

    /** "a", "a en b", "a, b en c": the names joined with `estimate.namesAnd` before the last. */
    fun andList(names: List<String>, lang: Lang, word: String = lang.food["estimate.namesAnd"]): String =
        if (names.size <= 1) names.joinToString("") else names.dropLast(1).joinToString(", ") + " " + word + " " + names.last()

    /** F19.2: line 2's marker of a counted entry with a null macro: `kcalOnly` when none is known, else `unknown`; null when all are known. */
    fun macroNote(e: FoodEntry, lang: Lang): String? {
        val missing = missingMacros(e, lang)
        return when {
            missing.isEmpty() -> null
            missing.size == 3 -> lang.food["food.entry.note.kcalOnly"]
            else -> w(lang, "food.entry.note.unknown", "macros" to andList(missing, lang))
        }
    }

    /** [marker]: the entry counts, so a missing macro is said on its line 2 (F19.2); not-counted, hidden and invalid Garmin items pass false. */
    fun entryRow(e: FoodEntry, lang: Lang, portions: List<PortionWords> = Portions.FALLBACK, marker: Boolean = false): EntryRow {
        val name = entryName(e, lang)
        // F11: a QUICK row shows no amount (1 serving is a placeholder, F1.4).
        val amount = if (e.source == FoodSource.QUICK) null else amountOrCount(e.amount, e.unit, e.portion, e.count, lang, portions)
        val kcal = kcalText(e.kcal, lang)
        val base = if (e.fixedMealId != null) FixedMealText.note(lang) else when (e.source) {
            FoodSource.OFF -> e.brand?.takeIf { it.isNotBlank() }
            FoodSource.ESTIMATE -> lang.food["food.entry.note.ESTIMATE"]
            FoodSource.PLANNED -> lang.food["food.entry.note.PLANNED"]
            FoodSource.MEALIE -> lang.food["food.entry.note.MEALIE"]
            FoodSource.GARMIN -> lang.food[if (e.invalid) "food.garmin.invalidNote" else "food.entry.note.GARMIN"]
            // ADR 0022 F28.6e: the brand is not shown for an own product; its note is the words.
            FoodSource.OWN -> lang.food["food.entry.note.OWN"]
            else -> null
        }
        val macros = if (marker && !e.hidden && !e.invalid) macroNote(e, lang) else null
        val notes = listOfNotNull(base, macros)
        val note = notes.joinToString(" · ").takeIf { it.isNotEmpty() }
        // ADR 0042 section 8: the NOVA chip sits at the end of the note line and is read with the row (its sentence names the group); none on a GARMIN row.
        val chip = Nova.chip(e.nova, e.source, lang)
        val spoken = plain(listOfNotNull(name, amount, kcal).plus(notes).plus(listOfNotNull(chip?.spoken)).joinToString(", ") + ". " + lang.food["food.edit.title"])
        return EntryRow(e, name, amount, kcal, note, spoken, chip)
    }

    // ---- macros per slot (F19.1) ----

    private fun macroPart(key: String, v: Double, lang: Lang) = w(lang, key, "g" to n(v, lang))

    /** ADR 0022 F27.6: "alcohol 19,7 g" (one decimal, unlike the whole-gram macros), only above 0; null otherwise (null alcohol means none). */
    fun alcoholPart(v: Double?, lang: Lang): String? = v?.takeIf { it > 0 && it.isFinite() }?.let { w(lang, "food.part.alcohol", "g" to trimmed(it, lang, 1)) }

    /** The slot's macro parts as words ("eiwit 18 g"), lower case, in the order eiwit, koolhydraten, vet: the raw sums of the counted entries that know the macro, rounded once; a part nobody knows is left out. */
    fun slotMacroParts(entries: List<FoodEntry>, lang: Lang): List<String> {
        val counted = entries.filter(::counted)
        fun sum(pick: (FoodEntry) -> Double?): Double? = counted.mapNotNull(pick).takeIf { it.isNotEmpty() }?.sum()
        return listOfNotNull(
            sum { it.proteinG }?.let { macroPart("food.part.protein", it, lang) },
            sum { it.carbsG }?.let { macroPart("food.part.carbs", it, lang) },
            sum { it.fatG }?.let { macroPart("food.part.fat", it, lang) },
            // F27.6: alcohol only when the counted entries state some above 0; never an "unknown macro".
            sum { it.alcoholG }?.let { alcoholPart(it, lang) },
        )
    }

    /** The parts as lines of their own (accessibility sizes): each starts a line, so each starts with a capital. */
    fun slotMacroLines(g: SlotGroup, lang: Lang): List<String> = slotMacroParts(g.entries, lang).map(::upperFirst)

    /** "Eiwit 18 g · koolhydraten 62 g · vet 9 g"; null when no counted entry of the slot knows a macro (a slot with only a planned meal has no entries). */
    fun slotMacroLine(g: SlotGroup, lang: Lang): String? {
        val parts = slotMacroParts(g.entries, lang)
        if (parts.isEmpty()) return null
        return upperFirst(PlanText.fill(lang.food["food.macros.line"], macroSlots(parts)))
    }

    /** The parts placed in the template's four optional slots in order (the template only chains them with " · "). */
    private fun macroSlots(parts: List<String>): Map<String, String?> =
        mapOf("protein" to parts.getOrNull(0), "carbs" to parts.getOrNull(1), "fat" to parts.getOrNull(2), "alcohol" to parts.getOrNull(3))

    /** What a screen reader says of the macro line: the dots read as commas, the no-break spaces as spaces. */
    fun slotMacroSpoken(g: SlotGroup, lang: Lang): String? = slotMacroParts(g.entries, lang).takeIf { it.isNotEmpty() }?.let { plain(upperFirst(it.joinToString(", "))) }

    // ---- the named unknown macros (F19.3) ----

    /** The counted entries of the page, in page order (slot order, then row order), that miss a macro. */
    private fun entriesMissingMacros(day: FoodDay): List<FoodEntry> =
        slotGroups(day).flatMap { it.entries }.filter { counted(it) && (it.proteinG == null || it.carbsG == null || it.fatG == null) }

    /** The foot line under the day's macro line: which items lack which macros; null when every counted entry knows all three. */
    fun unknownMacrosLine(day: FoodDay, lang: Lang): String? {
        val missing = entriesMissingMacros(day)
        if (missing.isEmpty()) return null
        val names = missing.map { entryName(it, lang) }.distinct()
        val shown = if (names.size <= 3) andList(names, lang)
        else w(lang, "food.macros.namesMore", "names" to names.take(3).joinToString(", "), "n" to (names.size - 3).toString())
        val union = missing.flatMap { missingMacros(it, lang) }.toSet()
        val ordered = listOf("food.macro.protein", "food.macro.carbs", "food.macro.fat").map { lang.food[it] }.filter { it in union }
        // Lead ruling: one / other by the number of UNIQUE names (two entries "Kaas" are one name).
        return if (names.size == 1) w(lang, "food.macros.unknownNamed.one", "name" to shown, "macros" to andList(ordered, lang))
        else w(lang, "food.macros.unknownNamed.other", "names" to shown, "macros" to andList(ordered, lang, lang.food["food.macros.or"]))
    }

    /** F19.2: the recipe editor's preview, the entry's nutrition scaled linearly by [servings] over the saved servings; null for no valid servings or no kcal. */
    fun recipePreview(e: FoodEntry, servings: Double?, lang: Lang): String? {
        if (servings == null || !servings.isFinite() || servings <= 0 || e.amount <= 0) return null
        val f = servings / e.amount
        return preview(e.kcal?.times(f), e.proteinG?.times(f), e.carbsG?.times(f), e.fatG?.times(f), lang, e.alcoholG?.times(f))
    }

    /** The macros of one item as `food.macros.line` ("Eiwit 14 g · koolhydraten 30 g"); unknown parts drop out; null = none known. */
    fun entryMacros(e: FoodEntry, lang: Lang): String? {
        val parts = listOfNotNull(
            e.proteinG?.let { w(lang, "food.part.protein", "g" to n(it, lang)) },
            e.carbsG?.let { w(lang, "food.part.carbs", "g" to n(it, lang)) },
            e.fatG?.let { w(lang, "food.part.fat", "g" to n(it, lang)) },
            e.alcoholG?.let { alcoholPart(it, lang) },
        )
        if (parts.isEmpty()) return null
        return upperFirst(PlanText.fill(lang.food["food.macros.line"], macroSlots(parts)))
    }

    /** Line 2 of a recipe row: "1 portie · 190 kcal", or `food.planned.noKcal` (the same line as a planned meal). */
    fun recipeLine(kcalPerServing: Double?, lang: Lang): String =
        if (kcalPerServing == null) lang.food["food.planned.noKcal"]
        else w(lang, "food.planned.line", "servings" to nb(lang.plan["meal.servings.one"]), "kcal" to kcalText(kcalPerServing, lang))

    /** Line 2 of a planned meal: `food.planned.line` ("1 portie · 420 kcal"), kcal part only when known. */
    fun plannedLine(m: PlannedMealItem, lang: Lang): String =
        w(lang, "food.planned.line", "servings" to nb(lang.plan["meal.servings.one"]), "kcal" to m.kcalPerServing?.let { kcalText(it, lang) })

    /** Line 2 in the add pane: slot first. */
    fun plannedPaneLine(m: PlannedMealItem, lang: Lang): String =
        w(lang, "food.planned.paneLine", "slot" to slotName(m.slot, lang), "servings" to nb(lang.plan["meal.servings.one"]), "kcal" to m.kcalPerServing?.let { kcalText(it, lang) })

    fun plannedSecondLine(m: PlannedMealItem, lang: Lang, pane: Boolean): String =
        if (m.kcalPerServing == null) lang.food["food.planned.noKcal"] else if (pane) plannedPaneLine(m, lang) else plannedLine(m, lang)

    // ---- the day (food.md 2, 3) ----

    private fun counted(e: FoodEntry) = !e.hidden && !e.invalid

    /** The entries the day's total counts (ADR 0022 section 1): OpenCoach entries, else the visible Garmin items. */
    fun countedEntries(day: FoodDay): List<FoodEntry> = when (day.intakeSource) {
        IntakeSource.GARMINCOACH -> day.entries.filter { it.source != FoodSource.GARMIN && counted(it) }
        IntakeSource.GARMIN -> day.entries.filter { it.source == FoodSource.GARMIN && counted(it) }
        else -> emptyList()
    }

    /**
     * F35.5: what a planned row offers. [PlannedRowMode.SKIPPED]: the quiet "Niet gegeten" line with "Terugzetten" (day page only);
     * [PlannedRowMode.EAT_SKIP]: "Gegeten" plus the "Niet gegeten" link and the swipe (day page only); [PlannedRowMode.EAT]: "Gegeten"
     * alone (the add flow's pane lists a skipped meal as a normal row, so it can still be logged from there).
     */
    fun plannedRowMode(meal: PlannedMealItem, pane: Boolean): PlannedRowMode = when {
        pane -> PlannedRowMode.EAT
        meal.skipped && !meal.logged -> PlannedRowMode.SKIPPED
        else -> PlannedRowMode.EAT_SKIP
    }

    /** Slots in fixed order, only where there is an entry or an unlogged planned meal; invalid/hidden Garmin never here. */
    fun slotGroups(day: FoodDay): List<SlotGroup> {
        val shown: (FoodEntry) -> Boolean = { e ->
            if (day.intakeSource == IntakeSource.GARMINCOACH) e.source != FoodSource.GARMIN else e.source != FoodSource.GARMIN || counted(e)
        }
        return SLOTS.map { slot ->
            val entries = day.entries.filter { it.slot == slot && shown(it) }
            val planned = day.plannedMeals.filter { it.slot == slot && !it.logged }
            SlotGroup(slot, entries, planned, if (entries.isEmpty()) null else entries.sumOf { it.kcal ?: 0.0 })
        }.filter { it.entries.isNotEmpty() || it.planned.isNotEmpty() }
    }

    /** The minute of the day from which a slot is offered for "Ook vandaag" (D75: Ontbijt always, Lunch 10:30, Tussendoor 15:00, Avondeten 17:00). */
    fun slotStartMinute(slot: MealSlot): Int = when (slot) {
        MealSlot.BREAKFAST -> 0
        MealSlot.LUNCH -> 10 * 60 + 30
        MealSlot.SNACK -> 15 * 60
        MealSlot.DINNER -> 17 * 60
        MealSlot.UNKNOWN -> Int.MAX_VALUE
    }

    /** D75 section 5: a yesterday's entry that can be copied (never GARMIN, hidden or invalid). */
    fun copyable(e: FoodEntry): Boolean = e.source != FoodSource.GARMIN && !e.hidden && !e.invalid

    /**
     * D75 section 2: the slots of [today] that offer "Ook vandaag": the slot shows no entry, has no unlogged planned or fixed meal,
     * yesterday's slot has a copyable entry and the slot has started by [minuteOfDay]. Slot order; the caller checks that [today] is today.
     */
    fun copyRows(today: FoodDay, yesterday: FoodDay?, minuteOfDay: Int): List<CopyRow> {
        if (yesterday == null) return emptyList()
        return copySlots(today, minuteOfDay).mapNotNull { slot ->
            val entries = yesterday.entries.filter { it.slot == slot && copyable(it) }
            if (entries.isEmpty()) null else CopyRow(slot, entries)
        }
    }

    /** Conditions 1, 2 and 4 of D75 section 2 (what today knows): empty slots without a planned meal that have started. */
    fun copySlots(today: FoodDay, minuteOfDay: Int): List<MealSlot> {
        // F35.5d: a slot with only skipped planned meals is empty for the copy row (the skipped line still shows in the slot).
        val groups = slotGroups(today).filter { g -> g.entries.isNotEmpty() || g.planned.any { it.pending } }.associateBy { it.slot }
        // The server counts every non-hidden, non-invalid entry of the slot whatever its source (a copy then answers 409), so any such entry fills the slot.
        val taken = today.entries.filter { !it.hidden && !it.invalid }.map { it.slot }.toSet()
        return SLOTS.filter { slot -> groups[slot] == null && slot !in taken && minuteOfDay >= slotStartMinute(slot) }
    }

    /** D75 section 2: yesterday's names in row order, a repeated name once; more than 3 become the first 3 and `food.macros.namesMore`. */
    fun copyNames(entries: List<FoodEntry>, lang: Lang): String {
        val names = entries.map { entryName(it, lang) }.distinct()
        return if (names.size <= 3) andList(names, lang)
        else w(lang, "food.macros.namesMore", "names" to names.take(3).joinToString(", "), "n" to (names.size - 3).toString())
    }

    /** Garmin items outside the total (visible while OpenCoach entries count) and the hidden or invalid ones (food.md 7). */
    fun garminGroups(day: FoodDay): Pair<List<FoodEntry>, List<FoodEntry>> {
        val garmin = day.entries.filter { it.source == FoodSource.GARMIN }
        val notCounted = if (day.intakeSource == IntakeSource.GARMINCOACH) garmin.filter(::counted) else emptyList()
        return notCounted to garmin.filter { !counted(it) }
    }

    fun hasUnknownMacros(day: FoodDay): Boolean = countedEntries(day).any { it.proteinG == null || it.carbsG == null || it.fatG == null }

    fun isToday(day: FoodDay, today: String): Boolean = day.date == today

    /** food.md 3.3: the lede per state. */
    fun dayLede(day: FoodDay, isToday: Boolean, lang: Lang): Lede {
        val hasIntake = day.intakeSource != IntakeSource.NONE
        val eaten = n(day.totals.kcal, lang)
        val target = day.target?.kcal
        if (!isToday) {
            val tail = target?.let { w(lang, "food.lede.pastTail", "target" to n(it, lang)) }
            return Lede(if (hasIntake) w(lang, "food.lede.eaten", "kcal" to eaten) else w(lang, "food.lede.nothingPast"), tail)
        }
        if (target == null) return Lede(if (hasIntake) w(lang, "food.lede.eaten", "kcal" to eaten) else w(lang, "food.lede.nothing"), null)
        val remaining = day.remaining
        if (!hasIntake || remaining == null) return Lede(w(lang, "food.lede.start", "kcal" to n(target, lang)), w(lang, "food.lede.startTail"))
        val left = remaining.kcal.roundToInt()
        if (left > 0) return Lede(w(lang, "food.lede.left", "kcal" to n(left.toDouble(), lang)), w(lang, "food.lede.leftTail"))
        val tail = w(lang, "food.lede.eatenTail", "eaten" to eaten)
        return if (left < 0) Lede(w(lang, "food.lede.over", "kcal" to n(-left.toDouble(), lang)), tail) else Lede(w(lang, "food.lede.atTarget"), tail)
    }

    /** The parts of the day's macro line as words (lower case); the protein target alone when nothing is logged. */
    fun dayMacroParts(day: FoodDay, lang: Lang): List<String> {
        val t = day.totals
        val targetProtein = day.target?.proteinG
        // ADR 0022 F22 (D76): with a carb target the carbs part is "koolhydraten 150 van 490 g", with nothing logged "koolhydratendoel 490 g".
        val targetCarbs = day.target?.carbs?.g
        if (day.intakeSource == IntakeSource.NONE) return listOfNotNull(
            targetProtein?.let { w(lang, "food.macros.proteinTarget", "g" to n(it, lang)) },
            targetCarbs?.let { w(lang, "food.macros.carbsTarget", "g" to n(it, lang)) },
        )
        return buildList {
            t.proteinG?.let { add(if (targetProtein != null) w(lang, "food.macros.proteinOfTarget", "g" to n(it, lang), "target" to n(targetProtein, lang)) else w(lang, "food.part.protein", "g" to n(it, lang))) }
            t.carbsG?.let { add(if (targetCarbs != null) w(lang, "food.macros.carbsOfTarget", "g" to n(it, lang), "target" to n(targetCarbs, lang)) else w(lang, "food.part.carbs", "g" to n(it, lang))) }
            t.fatG?.let { add(w(lang, "food.part.fat", "g" to n(it, lang))) }
            // F27.6: the day line shows alcohol when totals.alcoholG is above 0 (null for GARMIN and NONE intake).
            alcoholPart(t.alcoholG, lang)?.let { add(it) }
        }
    }

    /** "Eiwit 96 van 144 g · koolhydraten 150 van 490 g · vet 48 g"; null parts drop out; null = no line. */
    fun macroLine(day: FoodDay, lang: Lang): String? {
        val parts = dayMacroParts(day, lang)
        if (parts.isEmpty()) return null
        // The words' own optional-part template; the parts are placed in order (protein first when present).
        val template = lang.food["food.macros.line"]
        val filled = PlanText.fill(template, macroSlots(parts))
        return upperFirst(filled)
    }

    /**
     * The Vandaag row's parts as words (D76): the app readout puts [kcal] as its value, [protein] as its line and [carbs] as a second
     * line, so nothing is ever split from a string. [carbs] is left out without a carb target, when the day's intake states no carbs,
     * and once the kcal target is used up (carbs live inside the kcal budget: "boven je doel, nog 90 g koolhydraten" would ask for more food).
     */
    data class RowParts(val kcal: String, val protein: String? = null, val carbs: String? = null) {
        val all: List<String> get() = listOfNotNull(kcal, protein, carbs)
    }

    fun rowParts(day: FoodDay, lang: Lang): RowParts {
        val t = day.totals
        val target = day.target
        if (target == null) {
            if (day.intakeSource == IntakeSource.NONE) return RowParts(lang.food["food.row.nothing"])
            return RowParts(w(lang, "food.row.eaten", "kcal" to n(t.kcal, lang)), t.proteinG?.let { w(lang, "food.row.protein", "g" to n(it, lang)) })
        }
        val remaining = day.remaining
        if (day.intakeSource == IntakeSource.NONE || remaining == null) {
            return RowParts(
                w(lang, "food.row.target", "kcal" to n(target.kcal, lang)),
                target.proteinG?.let { w(lang, "food.row.protein", "g" to n(it, lang)) },
                target.carbs?.let { w(lang, "food.row.carbs", "g" to n(it.g, lang)) },
            )
        }
        val left = remaining.kcal.roundToInt()
        val kcal = when {
            left > 0 -> w(lang, "food.row.left", "kcal" to n(left.toDouble(), lang))
            left == 0 -> lang.food["food.row.atTarget"]
            else -> w(lang, "food.row.over", "kcal" to n(-left.toDouble(), lang))
        }
        val rp = remaining.proteinG
        val protein = rp?.let { if (it.roundToInt() > 0) w(lang, "food.row.proteinLeft", "g" to n(it, lang)) else lang.food["food.row.proteinDone"] }
        val carbs = if (left > 0 && target.carbs != null) {
            remaining.carbsG?.let { if (it.roundToInt() > 0) w(lang, "food.row.carbsLeft", "g" to n(it, lang)) else lang.food["food.row.carbsDone"] }
        } else null
        return RowParts(kcal, protein, carbs)
    }

    /** food.md 2: the Vandaag row value (the parts on one line, the words' own `food.row.line`). */
    fun rowValue(day: FoodDay, lang: Lang): String {
        val p = rowParts(day, lang)
        if (p.protein == null && p.carbs == null) return p.kcal
        return nb(PlanText.fill(lang.food["food.row.line"], mapOf("kcal" to p.kcal, "protein" to p.protein, "carbs" to p.carbs)))
    }

    /** What the Vandaag button says: "Eten: Nog 820 kcal, nog 90 g eiwit, nog 210 g koolhydraten" (the parts joined with ", ", D76); a row that cannot be read says so. */
    fun rowSpoken(parts: RowParts?, lang: Lang): String =
        plain("${lang.food["food.title"]}: ${parts?.all?.joinToString(", ") ?: lang.food["food.row.unavailable"]}")

    /** food.md 3.1: scale 0 .. max(target, eaten); null without a target. */
    fun meter(day: FoodDay): Meter? {
        val target = day.target ?: return null
        val scale = max(max(target.kcal, day.totals.kcal), 1.0)
        return Meter(min(1.0, day.totals.kcal / scale).toFloat(), (target.kcal / scale).toFloat())
    }

    fun meterSpoken(day: FoodDay, lang: Lang): String? {
        val target = day.target ?: return null
        return plain(w(lang, "food.meter.spoken", "eaten" to n(day.totals.kcal, lang), "target" to n(target.kcal, lang)))
    }

    fun targetRowValue(day: FoodDay, lang: Lang): String =
        lang.food["food.targetRow.${(day.target?.source ?: TargetSource.NONE).let { if (it == TargetSource.UNKNOWN) TargetSource.NONE else it }}"]

    // ---- the add flow ----

    fun addTitle(date: String, today: String, lang: Lang): String =
        if (date == today) lang.food["food.add.title"] else w(lang, "food.add.titleDay", "date" to dateLabel(date, lang))

    /** The polite line after an add: `food.added` for one item, `estimate.saved.*` for an estimate. */
    fun resultLine(name: String?, count: Int, estimate: Boolean, slot: MealSlot, lang: Lang): String =
        if (estimate) savedLine(count, slot, lang) else addedLine(name ?: lang.food["food.entry.unnamed"], slot, lang)

    fun addedLine(name: String, slot: MealSlot, lang: Lang): String = w(lang, "food.added", "name" to name, "slot" to lowerFirst(slotName(slot, lang)))

    fun perHundred(p: Per100, unit: FoodUnit, lang: Lang): String? =
        p.kcal?.let { w(lang, "food.search.per100", "kcal" to n(it, lang), "unit" to unitWord(unit, lang)) }

    fun unitWord(unit: FoodUnit, lang: Lang): String = lang.food[
        when (unit) { FoodUnit.ML -> "food.unit.ml"; FoodUnit.SERVING -> "food.unit.serving"; else -> "food.unit.g" },
    ]

    /** Line 2 of a search result: `[brand · ]{per100}`, or `food.search.noKcal`. */
    fun resultLine(p: dev.opencoach.mobile.api.FoodProduct, lang: Lang): String {
        val per = perHundred(p.per100, p.unit, lang) ?: lang.food["food.search.noKcal"]
        // The filler's placeholder names are letters only; the word's `{per100}` is read as `{per}`.
        return PlanText.fill(lang.food["food.search.resultLine"].replace("{per100}", "{per}"), mapOf("brand" to p.brand?.takeIf { it.isNotBlank() }, "per" to per))
    }

    /** Line 2 of a recent row: `[brand · ]{amount} · {kcal}`. */
    fun recentLine(i: dev.opencoach.mobile.api.FoodRecentItem, lang: Lang, portions: List<PortionWords> = Portions.FALLBACK): String =
        PlanText.fill(lang.food["food.search.recentLine"], mapOf("brand" to i.brand?.takeIf { it.isNotBlank() }, "amount" to amountOrCount(i.amount, i.unit, i.portion, i.count, lang, portions), "kcal" to kcalText(i.kcal, lang)))

    /** One row of the recent list: the [item], its position in the server's list, and whether the `food.search.recentRest` label stands above it. */
    data class RecentRowSpec(val item: dev.opencoach.mobile.api.FoodRecentItem, val index: Int, val labelBefore: Boolean)

    /**
     * ADR 0022 F29 / D87 (6 and 7 as superseded): items logged in [slot] first, then the rest; both keep the server's order. The label
     * `food.search.recentRest` stands above the first row of the second group when a [slot] is picked and the answer carries meals (at least
     * one item with non-empty slots); with the first group empty it leads the list. No [slot] (or UNKNOWN): the server's order, no label.
     */
    fun mealFirst(items: List<dev.opencoach.mobile.api.FoodRecentItem>, slot: MealSlot?): List<RecentRowSpec> {
        val indexed = items.mapIndexed { i, item -> i to item }
        if (slot == null || slot == MealSlot.UNKNOWN) return indexed.map { (i, item) -> RecentRowSpec(item, i, false) }
        val (first, rest) = indexed.partition { (_, item) -> slot in item.slots }
        val labelled = items.any { it.slots.isNotEmpty() }
        return first.map { (i, item) -> RecentRowSpec(item, i, false) } +
            rest.mapIndexed { n, (i, item) -> RecentRowSpec(item, i, n == 0 && labelled) }
    }

    /** The amount step's live preview: `{kcal}[ · {protein}][ · {carbs}][ · {fat}]`; macros that are unknown drop out. */
    fun preview(kcal: Double?, protein: Double?, carbs: Double?, fat: Double?, lang: Lang, alcohol: Double? = null): String? {
        if (kcal == null) return null
        return nb(PlanText.fill(lang.food["food.amount.preview"], mapOf(
            "kcal" to kcalText(kcal, lang),
            "protein" to protein?.let { w(lang, "food.part.protein", "g" to n(it, lang)) },
            "carbs" to carbs?.let { w(lang, "food.part.carbs", "g" to n(it, lang)) },
            "fat" to fat?.let { w(lang, "food.part.fat", "g" to n(it, lang)) },
            // F27.6: only above 0.
            "alcohol" to alcohol?.let { alcoholPart(it, lang) },
        )))
    }

    /** [preview] of a [Nutrition]. */
    fun preview(n: Nutrition, lang: Lang): String? = preview(n.kcal, n.protein, n.carbs, n.fat, lang, n.alcohol)

    data class Nutrition(val kcal: Double?, val protein: Double?, val carbs: Double?, val fat: Double?, val alcohol: Double? = null)

    /** Nutrition of [amount] of a product: per100 x amount / 100 (servings x servingG). Null where per-100 is unknown. */
    fun productNutrition(per100: Per100, amount: Double, unit: FoodUnit, servingG: Double?): Nutrition {
        val base = if (unit == FoodUnit.SERVING) amount * (servingG ?: 0.0) else amount
        fun scale(v: Double?): Double? = v?.let { it * base / 100.0 }
        return Nutrition(scale(per100.kcal), scale(per100.proteinG), scale(per100.carbsG), scale(per100.fatG), scale(per100.alcoholG))
    }

    /**
     * The amount that keeps the food the same when the unit changes (food.md 4.5, F6 review): portie to g/ml = amount x servingG,
     * g/ml to portie = amount / servingG, one decimal. Between g and ml (or without a serving size) the number stays.
     */
    fun convertAmount(amount: Double, from: FoodUnit, to: FoodUnit, servingG: Double?): Double {
        if (servingG == null || servingG <= 0 || from == to) return amount
        val converted = when {
            from == FoodUnit.SERVING && to != FoodUnit.SERVING -> amount * servingG
            from != FoodUnit.SERVING && to == FoodUnit.SERVING -> amount / servingG
            else -> amount
        }
        return kotlin.math.round(converted * 10) / 10.0
    }

    /** Default amount: the serving when the product has one, else 100 g/ml. */
    fun defaultAmount(servingG: Double?, unit: FoodUnit): Pair<Double, FoodUnit> = if (servingG != null) 1.0 to FoodUnit.SERVING else 100.0 to (if (unit == FoodUnit.ML) FoodUnit.ML else FoodUnit.G)

    fun productUrl(code: String?): String = if (code.isNullOrBlank()) "https://world.openfoodfacts.org" else "https://world.openfoodfacts.org/product/$code"
    const val LICENSE_URL = "https://opendatacommons.org/licenses/odbl/1-0/"

    fun droppedLine(n: Int, lang: Lang): String? = if (n <= 0) null else if (n == 1) lang.food["estimate.dropped.one"] else w(lang, "estimate.dropped.other", "n" to n.toString())

    /** F17.1: the dropped items by name ("wijn" / "wijn, bier en chips"); null without names (the count line stays). */
    fun droppedNamedLine(names: List<String>, lang: Lang): String? = when {
        names.isEmpty() -> null
        names.size == 1 -> w(lang, "estimate.droppedNamed.one", "name" to names[0])
        else -> w(lang, "estimate.droppedNamed.other", "names" to names.dropLast(1).joinToString(", ") + " " + lang.food["estimate.namesAnd"] + " " + names.last())
    }

    fun savedLine(n: Int, slot: MealSlot, lang: Lang): String =
        if (n == 1) w(lang, "estimate.saved.one", "slot" to lowerFirst(slotName(slot, lang))) else w(lang, "estimate.saved.other", "n" to n.toString(), "slot" to lowerFirst(slotName(slot, lang)))

    fun addCountLong(n: Int, lang: Lang): String = if (n == 1) lang.food["estimate.add.one"] else w(lang, "estimate.add.other", "n" to n.toString())

    fun estimateItemLine(i: dev.opencoach.mobile.api.EstimateItem, lang: Lang): String {
        val amount = amountText(i.amount, i.unit, lang)
        val protein = i.proteinG?.let { w(lang, "food.part.protein", "g" to n(it, lang)) }
        // ADR 0029: an item that came from Open Food Facts says so (the person adjusts the amount).
        val source = if (i.product != null) lang.photo["estimate.fromProduct"] else null
        // ADR 0022 F27.6: the alcohol of a drink, only above 0.
        return listOfNotNull(amount, protein, alcoholPart(i.alcoholG, lang), source).joinToString(" · ")
    }

    /** "Calvé · 669 kcal per 100 g" (ADR 0029 P6): the brand and the kcal per 100 g or ml of an estimated item; an item in servings says its own kcal. */
    fun estimatePerHundredLine(i: dev.opencoach.mobile.api.EstimateItem, lang: Lang): String {
        val kcal = i.kcal
        val per = if (kcal == null || i.unit == FoodUnit.SERVING || i.amount <= 0) kcalText(kcal, lang)
        else w(lang, "food.search.per100", "kcal" to n(kcal * 100 / i.amount, lang), "unit" to unitWord(i.unit, lang))
        return PlanText.fill(lang.food["food.search.resultLine"].replace("{per100}", "{per}"), mapOf("brand" to i.product?.brand?.takeIf { it.isNotBlank() }, "per" to per))
    }

    /** ADR 0029 P6: there are products to choose from and the person has not answered yet ([chosen]). */
    fun estimateUnsure(i: dev.opencoach.mobile.api.EstimateItem, chosen: Boolean): Boolean = i.product == null && !chosen && i.options.any { it.product != null }

    /** ADR 0029 P7: the item's line says Open Food Facts gave no answer; it reads in the doubt's style. */
    fun estimateLookupFailed(i: dev.opencoach.mobile.api.EstimateItem): Boolean = i.product == null && i.lookupFailed && i.options.none { it.product != null }

    /**
     * The product line of an estimated item (ADR 0029 P6): which product it is, that there are products to choose from, or (when the person chose
     * it) that it is the coach's own estimate; null = an item without a product or a choice.
     */
    fun estimateProductLine(i: dev.opencoach.mobile.api.EstimateItem, lang: Lang, chosen: Boolean = false): String? {
        val found = i.options.count { it.product != null }
        return when {
            i.product != null -> estimatePerHundredLine(i, lang)
            // ADR 0029 P7: "could not look" is not "no product"; it says so where the doubt stands.
            found == 0 -> if (i.lookupFailed) lang.photo["estimate.lookupFailed"] else null
            estimateUnsure(i, chosen) -> lang.photo[if (found == 1) "estimate.unsure.one" else "estimate.unsure.other"]
            else -> "${lang.food["estimate.confirmHeading"]} · ${estimatePerHundredLine(i, lang)}"
        }
    }

    fun estimateItemSpoken(i: dev.opencoach.mobile.api.EstimateItem, lang: Lang, portions: List<PortionWords> = Portions.FALLBACK, productLine: String? = null): String {
        // ADR 0030: "kalkoenfilet, 4 plakjes, 40 g, 44 kcal, ..."
        val counted = if (i.portion != null && i.count != null && i.count > 0) "${Portions.countText(portions, i.portion.name, i.count, lang)}, " else ""
        return plain("${i.name}, $counted${amountText(i.amount, i.unit, lang)}, ${kcalText(i.kcal, lang)}, ${alcoholPart(i.alcoholG, lang)?.let { "$it, " }.orEmpty()}${if (i.product != null) lang.photo["estimate.fromProduct"] else lang.food["food.entry.note.ESTIMATE"]}${productLine?.let { ", $it" }.orEmpty()}${Nova.chipOf(i.nova, lang)?.let { ", ${it.spoken}" }.orEmpty()}")
    }

    /** The coach's text of a USER message that went with a photo, without the `[foto] ` / `[photo] ` marker (ADR 0029 section 4); other text unchanged. */
    fun withoutPhotoMarker(text: String): String {
        for (marker in listOf("[foto]", "[photo]")) if (text.startsWith(marker)) return text.removePrefix(marker).trim()
        return text
    }

    // ---- S1 limits, checked before a POST (the server stays the authority) ----

    /** S1 (ADR 0022 section 2): the fields that fail. Control characters count as a bad name. */
    fun validate(name: String, amount: Double?, unit: FoodUnit, kcal: Double?, protein: Double?, carbs: Double?, fat: Double?, alcohol: Double? = null): Set<FoodField> {
        val bad = linkedSetOf<FoodField>()
        if (codePoints(name) > 120 || name.any { it.code < 0x20 || it.code == 0x7f }) bad += FoodField.NAME
        val limit = if (unit == FoodUnit.SERVING) 20.0 else 3000.0
        if (amount == null || !amount.isFinite() || amount <= 0 || amount > limit) bad += FoodField.AMOUNT
        if (kcal == null || !kcal.isFinite() || kcal < 0 || kcal > 3000) bad += FoodField.KCAL
        listOf(FoodField.PROTEIN to protein, FoodField.CARBS to carbs, FoodField.FAT to fat).forEach { (f, v) -> if (v != null && (!v.isFinite() || v < 0)) bad += f }
        // F27.2: alcohol is finite and not negative, and 7 x alcohol does not exceed kcal plus the tolerance.
        if (alcohol != null) {
            if (!alcohol.isFinite() || alcohol < 0) bad += FoodField.ALCOHOL
            else if (kcal != null && kcal.isFinite() && 7 * alcohol > kcal + max(20.0, 0.15 * kcal)) bad += FoodField.ALCOHOL
        }
        if (FoodField.KCAL !in bad && kcal != null && protein != null && carbs != null && fat != null && FoodField.PROTEIN !in bad && FoodField.CARBS !in bad && FoodField.FAT !in bad) {
            if (abs(4 * protein + 4 * carbs + 9 * fat + 7 * (alcohol?.takeIf { FoodField.ALCOHOL !in bad } ?: 0.0) - kcal) > max(20.0, 0.15 * kcal)) bad += FoodField.MACROS
        }
        return bad
    }

    /** The server's `field` value (F1.3, or the `proteinG` style) as a form field. */
    fun fieldOf(code: String?): FoodField? = when (code?.removeSuffix("G")?.lowercase()) {
        "name" -> FoodField.NAME
        "amount" -> FoodField.AMOUNT
        "kcal" -> FoodField.KCAL
        "protein" -> FoodField.PROTEIN
        "carbs" -> FoodField.CARBS
        "fat" -> FoodField.FAT
        "alcohol" -> FoodField.ALCOHOL
        "macros" -> FoodField.MACROS
        "brand" -> FoodField.BRAND
        "barcode" -> FoodField.BARCODE
        else -> null
    }

    // ---- own products (ADR 0022 F28) ----

    /** A text without its control characters, trimmed: what an own product's name and brand are sent as. */
    fun stripControl(s: String): String = s.filter { it.code >= 0x20 && it.code != 0x7f }.trim()

    /** F28.2 mirrored before a POST or PUT (the server stays the authority); the fields that fail. Per 100, so the amount is 100. */
    fun validateOwn(name: String, brand: String, barcode: String, unit: FoodUnit, kcal: Double?, protein: Double?, carbs: Double?, fat: Double?, alcohol: Double?): Set<FoodField> {
        val bad = linkedSetOf<FoodField>()
        // Control characters are stripped (as the server does), never refused with the length line.
        val clean = stripControl(name)
        if (clean.isEmpty() || codePoints(clean) > 120) bad += FoodField.NAME
        val b = stripControl(brand)
        if (codePoints(b) > 120) bad += FoodField.BRAND
        val code = barcode.trim()
        if (code.isNotEmpty() && !(code.length in 6..14 && code.all { it in '0'..'9' })) bad += FoodField.BARCODE
        if (kcal == null || !kcal.isFinite() || kcal < 0 || kcal > 900) bad += FoodField.KCAL
        listOf(FoodField.PROTEIN to protein, FoodField.CARBS to carbs, FoodField.FAT to fat, FoodField.ALCOHOL to alcohol).forEach { (f, v) ->
            if (v != null && (!v.isFinite() || v < 0 || v > 100)) bad += f
        }
        if (FoodField.KCAL !in bad && FoodField.PROTEIN !in bad && FoodField.CARBS !in bad && FoodField.FAT !in bad && FoodField.ALCOHOL !in bad) {
            // S1 on (amount 100, kcal, macros, alcohol) with the energy balance and the alcohol bound.
            bad += validate(clean.ifEmpty { "x" }, 100.0, if (unit == FoodUnit.ML) FoodUnit.ML else FoodUnit.G, kcal, protein, carbs, fat, alcohol) - FoodField.NAME - FoodField.AMOUNT - FoodField.KCAL
        }
        return bad
    }

    /** The word key of a line under a field of the own-product form (F28.6c): the per-100 limits, not the per-item ones. */
    fun ownFieldErrorKey(field: FoodField): String = when (field) {
        FoodField.KCAL -> "error.INVALID_NUTRITION.kcalPer100"
        FoodField.PROTEIN, FoodField.CARBS, FoodField.FAT, FoodField.ALCOHOL -> "error.INVALID_NUTRITION.macroPer100"
        FoodField.MACROS -> "error.INVALID_NUTRITION.macros"
        FoodField.NAME, FoodField.BRAND -> "error.INVALID_NUTRITION.name"
        FoodField.BARCODE -> "error.INVALID_NUTRITION.barcode"
        FoodField.AMOUNT -> "error.INVALID_NUTRITION.amount"
    }

    /** A failed own-product write as word keys; `gone` = 404 (the list is read again). */
    fun ownWriteIssue(e: ApiException): WriteIssue = when {
        e.status == 400 && e.code == "INVALID_NUTRITION" ->
            fieldOf(e.field)?.let { WriteIssue(null, mapOf(it to ownFieldErrorKey(it))) } ?: WriteIssue("error.INVALID_NUTRITION", emptyMap())
        e.code == "BARCODE_TAKEN" -> WriteIssue(null, mapOf(FoodField.BARCODE to "error.BARCODE_TAKEN"))
        e.code == "OWN_PRODUCT_LIMIT" -> WriteIssue("error.OWN_PRODUCT_LIMIT", emptyMap())
        e.code == "OWN_PRODUCT_NOT_FOUND" -> WriteIssue("error.OWN_PRODUCT_NOT_FOUND", emptyMap(), gone = true)
        else -> WriteIssue("food.saveFailed", emptyMap())
    }

    /** Lower case without the accents of the Latin letters: what "Crème" and "creme" share (F28.6a). */
    fun fold(s: String): String = buildString { s.lowercase().forEach { ch -> append(FOLD[ch] ?: ch) } }

    /** One letter per group, so the table cannot drift out of step (a paired from/to string did: ž, ý and ù mapped wrong). */
    private val FOLD: Map<Char, Char> = buildMap {
        listOf("aàáâãäåā", "cçćč", "eèéêëēėę", "iìíîïīį", "lł", "nñń", "oòóôõöøōœ", "sšś", "uùúûüū", "yýÿ", "zžźż").forEach { group ->
            group.drop(1).forEach { put(it, group[0]) }
        }
    }

    /** F28.6a: the own products whose name or brand contains [query] (at least 2 code points after trimming), at most [OWN_MAX]; none under 2. Pure, so no request per keystroke. */
    fun ownMatches(products: List<dev.opencoach.mobile.api.FoodProduct>, query: String): List<dev.opencoach.mobile.api.FoodProduct> {
        val q = query.trim()
        if (codePoints(q) < OWN_MIN_QUERY) return emptyList()
        val needle = fold(q)
        return products.filter { fold(it.name).contains(needle) || it.brand?.let { b -> fold(b).contains(needle) } == true }.take(OWN_MAX)
    }

    const val OWN_MAX = 5
    const val OWN_MIN_QUERY = 2

    /** The word key of an INVALID_NUTRITION line under a field (food.md 11). */
    fun fieldErrorKey(field: FoodField, unit: FoodUnit): String = when (field) {
        FoodField.KCAL -> "error.INVALID_NUTRITION.kcal"
        FoodField.PROTEIN, FoodField.CARBS, FoodField.FAT -> "error.INVALID_NUTRITION.macro"
        FoodField.ALCOHOL -> "error.INVALID_NUTRITION.alcohol"
        FoodField.MACROS -> "error.INVALID_NUTRITION.macros"
        FoodField.AMOUNT -> if (unit == FoodUnit.SERVING) "error.INVALID_NUTRITION.amountServing" else "error.INVALID_NUTRITION.amount"
        FoodField.NAME, FoodField.BRAND -> "error.INVALID_NUTRITION.name"
        FoodField.BARCODE -> "error.INVALID_NUTRITION.barcode"
    }

    fun validationLines(bad: Set<FoodField>, unit: FoodUnit): Map<FoodField, String> = bad.associateWith { fieldErrorKey(it, unit) }

    /** A failed POST or PATCH as word keys (food.md 11); anything else is `food.saveFailed`. */
    fun writeIssue(e: ApiException, unit: FoodUnit): WriteIssue = when {
        e.status == 400 && e.code == "INVALID_NUTRITION" ->
            fieldOf(e.field)?.let { WriteIssue(null, mapOf(it to fieldErrorKey(it, unit))) } ?: WriteIssue("error.INVALID_NUTRITION", emptyMap())
        e.code == "INVALID_SOURCE" -> WriteIssue("error.INVALID_SOURCE", emptyMap())
        e.code == "ENTRY_NOT_FOUND" -> WriteIssue("error.ENTRY_NOT_FOUND", emptyMap(), gone = true)
        else -> WriteIssue("food.saveFailed", emptyMap())
    }

    /** The sentence of a failed search or barcode lookup; an unknown failure is the app's shared one. */
    fun searchProblem(e: ApiException, lang: Lang): String = when (e.code) {
        "PRODUCT_NOT_FOUND", "FOOD_RATE_LIMIT", "FOOD_SOURCE_UNAVAILABLE", "QUERY_TOO_SHORT" -> lang.food["error.${e.code}"]
        else -> if (e.kind == ApiException.Kind.NETWORK) e.message(lang) else lang.food["error.FOOD_SOURCE_UNAVAILABLE"]
    }

    /** The sentence of a failed estimate; a 502 from a proxy gets the ESTIMATE_FAILED words (food.md 13). */
    fun estimateProblem(e: ApiException, lang: Lang): String = when (e.code) {
        "COACH_DISABLED", "COACH_UNAVAILABLE", "ESTIMATE_DAILY_LIMIT", "ESTIMATE_FAILED" -> lang.food["error.${e.code}"]
        // ADR 0029 section 5: the photo cannot be used (400) or the model cannot read photos (422).
        "PHOTO_INVALID" -> lang.photo["photo.invalid"]
        "PHOTO_UNSUPPORTED" -> lang.photo["photo.unsupported"]
        // R39.4: the model and its backup were busy or too slow (the words live with the coach's).
        "MODEL_BUSY" -> lang.plan["error.MODEL_BUSY"]
        else -> if (e.kind == ApiException.Kind.NETWORK) e.message(lang) else lang.food["error.ESTIMATE_FAILED"]
    }

    /**
     * ADR 0022 F32.5: the words of a refused "Laat de coach schatten" in the editor's error line. (a) ESTIMATE_FAILED, a network error, a timeout, a
     * 5xx and any code not named below say `food.entry.estimateFailed` (never `error.ESTIMATE_FAILED`: "beschrijf het anders" cannot be done in
     * the editor); (b) MODEL_BUSY says `error.MODEL_BUSY`; (c) the codes of [MACRO_CODES] their own `error.*` row; (e) a 404 without a code is
     * silent: null. (d) ENTRY_NOT_FOUND never gets here: the form takes the editor's gone path.
     */
    fun macroEstimateProblem(e: ApiException, lang: Lang): String? = when {
        e.status == 404 && e.code == null -> null
        e.code == "MODEL_BUSY" -> lang.plan["error.MODEL_BUSY"]
        e.code in MACRO_CODES -> lang.food["error.${e.code}"]
        else -> lang.food["food.entry.estimateFailed"]
    }

    private val MACRO_CODES = setOf("COACH_DISABLED", "COACH_UNAVAILABLE", "ESTIMATE_DAILY_LIMIT", "MACROS_NOT_ESTIMATED", "MACROS_KNOWN")

    /** F32.5 (a), (b): ESTIMATE_FAILED, MODEL_BUSY, a network or timeout failure and any unknown code keep the link for a retry; (c), (d), (e) remove it. */
    fun macroEstimateKeepsLink(e: ApiException): Boolean = when {
        e.status == 404 && e.code == null -> false
        e.code == "ENTRY_NOT_FOUND" -> false
        e.code in MACRO_CODES -> false
        else -> true
    }

    // ---- the target page (food.md 8, 9) ----

    /** What the floor added to expenditure - deficit + surplus + training (food.md 8.1, F23). */
    fun floorExtra(t: FoodTarget): Double = t.kcal - ((t.expenditureKcal ?: 0.0) - (t.deficitKcal ?: 0.0) - t.longSpreadKcal + t.surplusKcal + (t.trainingAdjustKcal ?: 0.0))

    // ---- the weight direction (ADR 0022 F23, D77) ----

    /** The direction as the screens read it: UNKNOWN (a code this app does not know) is "not chosen", like null. */
    fun directionOf(d: WeightDirection?): WeightDirection? = d?.takeIf { it != WeightDirection.UNKNOWN }

    /** The target's direction; a server without F23 sends none, so a deficit means LOSE (never "not chosen" with a deficit on the card). */
    fun targetDirection(t: FoodTarget): WeightDirection? =
        directionOf(t.direction) ?: if ((t.deficitKcal ?: 0.0) > 0.0) WeightDirection.LOSE else null

    /** The profile's direction; a server without F23 sends none, so a pace above 0 means LOSE. */
    fun profileDirection(p: CoachProfile): WeightDirection? =
        directionOf(p.weightDirection) ?: if ((p.weightPaceKgPerWeek ?: 0.0) > 0.0) WeightDirection.LOSE else null

    /** The paces (kg per week) a direction offers; HOLD and "not chosen" have none to choose. */
    fun paces(d: WeightDirection?): List<Double> = when (directionOf(d)) {
        WeightDirection.LOSE -> listOf(0.25, 0.5, 0.75)
        WeightDirection.GAIN -> listOf(0.25, 0.5)
        else -> emptyList()
    }

    /** What a direction's pace starts at when the person switches to it (D77 section 2.3: visible before Opslaan). */
    fun defaultPace(d: WeightDirection): Double = when (d) {
        WeightDirection.LOSE -> 0.5
        WeightDirection.GAIN -> 0.25
        else -> 0.0
    }

    /**
     * The profile after the person tapped [d], as the server and the web do it: the pace stays when the new direction offers it, HOLD is 0,
     * otherwise the direction's default; the direction already chosen keeps its pace.
     */
    fun withDirection(p: CoachProfile, d: WeightDirection): CoachProfile {
        val pace = p.weightPaceKgPerWeek
        val kept = when {
            profileDirection(p) == d -> pace ?: defaultPace(d)
            d == WeightDirection.HOLD -> 0.0
            pace != null && pace in paces(d) -> pace
            else -> defaultPace(d)
        }
        return p.copy(weightDirection = d, weightPaceKgPerWeek = kept)
    }

    /** The read value of a direction and its pace: "Aankomen, 0,25 kg per week", "Gewicht houden", "Nog niet gekozen". */
    fun directionValue(direction: WeightDirection?, pace: Double?, lang: Lang): String = when (directionOf(direction)) {
        WeightDirection.LOSE -> w(lang, "profile.direction.LOSE", "kg" to pace(pace ?: 0.0, lang))
        WeightDirection.GAIN -> w(lang, "profile.direction.GAIN", "kg" to pace(pace ?: 0.0, lang))
        WeightDirection.HOLD -> lang.food["profile.direction.HOLD"]
        else -> lang.food["profile.direction.unset"]
    }

    /** The profile's read value; null while the profile has not loaded. */
    fun profileDirectionValue(p: CoachProfile?, lang: Lang): String? = p?.let { directionValue(profileDirection(it), it.weightPaceKgPerWeek, lang) }

    /**
     * ADR 0033 E51: with Eten off the pace row shows the direction only ("Afvallen", "Houden", "Aankomen" or "Nog niet gekozen"): the pace
     * speaks of the dagdoel, which is off.
     */
    fun profileDirectionOnly(p: CoachProfile, lang: Lang): String =
        directionOf(profileDirection(p))?.let { lang.food["profile.direction.short.$it"] } ?: lang.food["profile.direction.unset"]

    /** The target's read value (the door on Dagdoel): the direction and pace the target was computed with. */
    fun targetDirectionValue(t: FoodTarget, lang: Lang): String = directionValue(targetDirection(t), t.paceKgPerWeek, lang)

    /** The spoken pace option "0,25 kg per week" (the segment shows the number only, D77 section 5). */
    fun paceSpoken(kg: Double, lang: Lang): String = plain(w(lang, "profile.pace.spoken", "kg" to pace(kg, lang)))

    /**
     * The saved goal weight is on the reached side of the 7-day weight (D77 section 1): the profile note `profile.goalReached` shows. Needs
     * the average (or latest weight) and the goal; LOSE is reached at or under the goal, GAIN at or over it, HOLD never.
     */
    fun goalReached(direction: WeightDirection?, goalKg: Double?, weightKg: Double?): Boolean {
        if (goalKg == null || weightKg == null) return false
        return when (directionOf(direction)) {
            WeightDirection.LOSE -> weightKg <= goalKg
            WeightDirection.GAIN -> weightKg >= goalKg
            else -> false
        }
    }

    /** The goal-reached sentence of the settings form; null when it does not apply. */
    fun goalReachedNote(direction: WeightDirection?, goalKg: Double?, weightKg: Double?, lang: Lang): String? =
        if (goalReached(direction, goalKg, weightKg)) w(lang, "profile.goalReached", "goal" to trimmed(goalKg ?: 0.0, lang, 1)) else null

    /** The note of the direction control: LOSE's `profile.paceNote`, then `.HOLD`, `.GAIN`; null while nothing is chosen. */
    fun paceNote(direction: WeightDirection?, lang: Lang): String? = when (directionOf(direction)) {
        WeightDirection.LOSE -> lang.food["profile.paceNote"]
        WeightDirection.HOLD -> lang.food["profile.paceNote.HOLD"]
        WeightDirection.GAIN -> lang.food["profile.paceNote.GAIN"]
        else -> null
    }

    /** The how-line under the lede: the direction's own sentence; HOLD, not chosen and a reached goal share HOLD's (D77 section 3). */
    fun howLine(t: FoodTarget, lang: Lang): String = lang.food[when {
        goalReachedTarget(t) -> "target.how.HOLD"
        targetDirection(t) == WeightDirection.LOSE -> "target.how"
        targetDirection(t) == WeightDirection.GAIN -> "target.how.GAIN"
        else -> "target.how.HOLD"
    }]

    /** LOSE or GAIN with neither a deficit nor a surplus: the goal weight is reached (F23, brief). */
    fun goalReachedTarget(t: FoodTarget): Boolean {
        val d = targetDirection(t)
        return (d == WeightDirection.LOSE || d == WeightDirection.GAIN) && (t.deficitKcal ?: 0.0) == 0.0 && t.surplusKcal == 0.0
    }

    /** The doctor line under the door: with a deficit `target.medical`, with a surplus `target.medical.GAIN`, else none (never both). */
    fun medicalKey(t: FoodTarget): String? = when {
        (t.deficitKcal ?: 0.0) > 0.0 -> "target.medical"
        t.surplusKcal > 0.0 -> "target.medical.GAIN"
        else -> null
    }

    /** The cap note under the energy row: the pace was held back by a share of the body weight or by the daily kcal limit. */
    private fun capNote(t: FoodTarget, lang: Lang): String? = when (t.paceCap) {
        PaceCap.WEIGHT -> w(lang, "target.paceCap.WEIGHT", "pct" to if (targetDirection(t) == WeightDirection.GAIN) trimmed(0.5, lang, 1) else "1")
        PaceCap.KCAL -> w(lang, "target.paceCap.KCAL", "kcal" to n(if (targetDirection(t) == WeightDirection.GAIN) 500.0 else 1000.0, lang))
        else -> null
    }

    /**
     * D77 section 4: the one sentence under the Eten meter, null when the server sent no [week]. `|kcal| < 100` is even, below zero under
     * (with the absolute value), above over; fewer than 7 counted days add `food.week.days`; one sentence, one full stop.
     */
    fun weekLine(week: WeekBalance?, lang: Lang): String? {
        week ?: return null
        val key = when {
            abs(week.kcal) < 100 -> "food.week.even"
            week.kcal < 0 -> "food.week.under"
            else -> "food.week.over"
        }
        val head = w(lang, key, "kcal" to n(abs(week.kcal).toDouble(), lang))
        val tail = if (week.countedDays < 7) " " + w(lang, "food.week.days", "n" to week.countedDays.toString()) else ""
        return "$head$tail."
    }

    fun signed(v: Double, lang: Lang): String = when {
        v > 0 -> w(lang, "target.plus", "n" to n(v, lang))
        v < 0 -> w(lang, "target.minus", "n" to n(-v, lang))
        else -> w(lang, "food.kcal", "n" to "0")
    }

    /**
     * The ledger rows in their fixed order; [goalWeight] picks the protein note. The energy row comes from the target (F23, D77 section 3):
     * its direction and pace, so a past day shows the direction it was computed with and nothing waits for the profile.
     */
    fun ledger(t: FoodTarget, goalWeight: Boolean, lang: Lang, profilePace: Double? = null): List<LedgerRow> {
        val rows = mutableListOf<LedgerRow>()
        val direction = targetDirection(t)
        // A server without F23 sends no pace on the target: the profile's pace is the one the deficit was computed with.
        val kgPerWeek = t.paceKgPerWeek ?: profilePace ?: 0.0
        val expenditureNote = when (t.source) {
            TargetSource.GARMIN -> lang.food["target.expenditure.GARMIN"]
            TargetSource.ADAPTIVE -> lang.food["target.expenditure.ADAPTIVE"]
            // ADR 0022 F30 (ADR 0033): estimated from height, age, weight and how the person moves.
            TargetSource.BODY -> lang.food["target.expenditure.BODY"]
            else -> null
        }
        rows += LedgerRow(lang.food["target.expenditure"], w(lang, "food.kcal", "n" to n(t.expenditureKcal ?: 0.0, lang)), expenditureNote)
        val deficit = t.deficitKcal ?: 0.0
        val zero = w(lang, "food.kcal", "n" to "0")
        rows += when {
            goalReachedTarget(t) -> LedgerRow(lang.food["target.goalReached"], zero, null)
            direction == WeightDirection.LOSE -> LedgerRow(w(lang, "target.deficit", "kg" to pace(kgPerWeek, lang)), signed(-deficit, lang), capNote(t, lang))
            direction == WeightDirection.GAIN -> LedgerRow(w(lang, "target.surplus", "kg" to pace(kgPerWeek, lang)), signed(t.surplusKcal, lang), capNote(t, lang))
            direction == WeightDirection.HOLD -> LedgerRow(lang.food["target.deficit.hold"], zero, null)
            else -> LedgerRow(lang.food["target.deficit.hold"], zero, lang.food["target.direction.unset"])
        }
        val training = t.trainingAdjustKcal ?: 0.0
        // F22: the minutes of training behind the row when there are some ("90 min, gepland of gedaan"), else the old note.
        val trainingNote = if (t.trainingMinutes > 0) w(lang, "target.training.minutes", "n" to t.trainingMinutes.toString()) else lang.food[if (training > 0) "target.training.note" else "target.training.none"]
        rows += LedgerRow(lang.food["target.training"], if (training == 0.0) w(lang, "food.kcal", "n" to "0") else signed(training, lang), trainingNote)
        // F22: the long session's extra calories are taken back over the rest of the week (week-neutral), before the rule.
        if (t.longSpreadKcal > 0) rows += LedgerRow(lang.food["target.spread"], signed(-t.longSpreadKcal, lang), lang.food["target.spread.note"])
        if (t.floorApplied) rows += LedgerRow(lang.food["target.floor"], signed(floorExtra(t), lang), lang.food["target.floorRowNote"])
        rows += LedgerRow(lang.food["target.sum"], w(lang, "food.kcal", "n" to n(t.kcal, lang)), lang.food["target.rounded"], rule = true, strong = true)
        t.proteinG?.let { rows += LedgerRow(lang.food["target.protein"], w(lang, "food.grams", "n" to n(it, lang)), lang.food[if (goalWeight) "target.proteinNote.goal" else "target.proteinNote.weight"]) }
        carbRow(t, lang)?.let { rows += it }
        return rows.map { it.copy(note = it.note?.let(::nb), extraNote = it.extraNote?.let(::nb)) }
    }

    /**
     * F22 (D76): the carb row after Eiwit. With a target: grams, the note "7 g per kilo van je gewicht op een dag met een lange training",
     * and when the kcal target capped it a second foot line with the guide's own grams. The guide ON without a target: an empty value and
     * the note says why (NO_WEIGHT, NO_ROOM). Null with the guide off or offered (the offer is a door, [carbOffer]).
     */
    fun carbRow(t: FoodTarget, lang: Lang): LedgerRow? {
        val c = t.carbs
        if (c != null) {
            val day = if (c.dayClass == DayClass.UNKNOWN) null else lang.food["target.day.${c.dayClass}"]
            val note = day?.let { w(lang, if (c.refKg == CarbRef.GOAL) "target.carbsNote.goal" else "target.carbsNote.weight", "n" to trimmed(c.gPerKg, lang, 1), "day" to it) }
            val capped = if (c.capped) w(lang, "target.carbsCapped", "g" to n(c.guideG, lang)) else null
            return LedgerRow(lang.food["target.carbs"], w(lang, "food.grams", "n" to n(c.g, lang)), note, extraNote = capped)
        }
        if (t.carbGuide != CarbGuide.ON) return null
        val why = when (t.carbsNone) {
            CarbsNone.NO_WEIGHT -> "target.carbsNoWeight"
            CarbsNone.NO_ROOM -> "target.carbsNoRoom"
            else -> return null
        }
        return LedgerRow(lang.food["target.carbs"], "", lang.food[why])
    }

    /** F22 (D76): the doctor line under the Dagdoel panel, whenever amounts of carbs are shown (a carb target exists). */
    fun carbMedical(t: FoodTarget, lang: Lang): String? = if (t.carbs != null) lang.food["carbs.medical"] else null

    /** F22 (D76): the offer door after "Tempo aanpassen", only while the guide is OFFER. */
    fun carbOffer(t: FoodTarget): Boolean = t.carbGuide == CarbGuide.OFFER

    /** The Week fuel block (D76): [title], [lines] (before, during, the gut line at 90 g an hour, after) and the one [foot] paragraph (the note, then the doctor line). */
    data class FuelBlock(val title: String, val lines: List<String>, val foot: String) {
        val spoken: String get() = plain((listOf(title) + lines + foot).joinToString(". "))
    }

    /**
     * F22 (D76): the block after the adjusted line of a long session; null when the item has no `fuel`, is SKIPPED, or is on a past day
     * (there is nothing left to eat around). Every block has content, so the expanded row is never empty (D50).
     */
    fun fuelBlock(item: PlannedWorkout, pastDay: Boolean, lang: Lang): FuelBlock? {
        val f = item.fuel ?: return null
        if (item.status == ItemStatus.SKIPPED || pastDay) return null
        val lines = listOfNotNull(
            w(lang, "fuel.before", "g" to n(f.beforeCarbsG, lang)),
            w(lang, "fuel.during", "min" to n(f.duringMinGPerHour, lang), "max" to n(f.duringMaxGPerHour, lang)),
            nb(lang.food["fuel.during.gut"]).takeIf { f.duringMaxGPerHour.roundToInt() == 90 },
            w(lang, "fuel.after", "carbs" to n(f.afterCarbsG, lang), "protein" to n(f.afterProteinG, lang)),
        )
        return FuelBlock(lang.food["fuel.title"], lines, "${lang.food["fuel.note"]} ${lang.food["carbs.medical"]}")
    }

    fun ledgerSpoken(r: LedgerRow): String =
        plain("${r.label}${if (r.value.isNotEmpty()) ": ${r.value}" else ""}${listOfNotNull(r.note, r.extraNote).joinToString("") { ", $it" }}")

    /** Complete days within the 28 days that end on the newest history day. */
    fun completeDays28(days: List<TargetHistoryDay>): Int {
        val newest = days.lastOrNull()?.let { CalendarDate.parse(it.date) } ?: return 0
        val from = newest.plusDays(-27).toString()
        return days.count { it.complete && it.date >= from }
    }

    /** The word key of the grip line, null when there is none to show (F24). */
    fun gripKey(target: FoodTarget?): String? = target?.weightGrip.let { grip -> gripKey(grip) }

    private fun gripKey(grip: WeightGrip?): String? = when (grip?.state) {
        // ADR 0048 R16: `SHORT` says "weighing too short a time"; `FEW`, no reason and a word this app does not know keep today's sentence.
        WeightGripState.SPARSE -> if (grip.reason == "SHORT") "target.grip.SPARSE.SHORT" else "target.grip.SPARSE"
        WeightGripState.NOISY -> "target.grip.NOISY"
        else -> null
    }

    /**
     * The "Zo leert het" paragraphs for a target in a source state (food.md 8.3). [mode] is the Garmin mode: for NONE and PENDING
     * (ADR 0033 E35) the weight line names Gewicht instead of Garmin Connect; null = not known yet (loading or failed, o3-fixes-2 C9),
     * and then the lines that depend on it (the weight line, a floor line that may name Garmin) wait.
     */
    fun learnLines(target: FoodTarget?, history: List<TargetHistoryDay>?, lang: Lang, mode: GarminMode? = GarminMode.CONNECTED): List<String> {
        val n = history?.let { completeDays28(it) } ?: 0
        val lines = mutableListOf<String>()
        val source = target?.source ?: TargetSource.NONE
        val noGrip = gripKey(target) != null
        when (source) {
            // ADR 0022 F24.8: a kept estimate (grip not OK) says so instead of claiming a daily adjustment.
            TargetSource.ADAPTIVE -> lines += if (noGrip) lang.food["target.learn.KEPT"] else w(lang, "target.learn.ADAPTIVE", "n" to n.toString())
            TargetSource.BODY -> lines += w(lang, "target.learn.BODY", "n" to n.toString())
            else -> lines += w(lang, "target.learn.GARMIN", "n" to n.toString())
        }
        lines += lang.food["target.learn.complete"]
        // F24.8: the weight line follows the grip (null or an older server = OK), no longer the avg7 ends of food.md 8.3.
        if (noGrip && mode != null) lines += lang.food[if (mode == GarminMode.CONNECTED) "target.learn.weight" else "target.learn.weight.manual"]
        // ADR 0022 F24: one line under the weight line when the weigh-ins give no grip; nothing for OK, UNKNOWN or an older server.
        gripKey(target)?.let { lines += lang.food[it] }
        // F6 review (food.md 8.3): the last line whenever a target exists (floor applied or not); not in the NONE state.
        target?.let { floorNoteKey(it, mode) }?.let { lines += lang.food[it] }
        return lines.map(::nb)
    }

    /**
     * ADR 0033 E35, E48: the floor line follows `target.floorBasis`. Null basis (a stored day, or an older server) or a code this app does
     * not know: `target.floorNote` while the mode is CONNECTED, no floor note otherwise (which floor applied is unknown). [mode] null =
     * not known yet (o3-fixes-2 C9): only a line that names no Garmin is said.
     */
    fun floorNoteKey(target: FoodTarget, mode: GarminMode? = GarminMode.CONNECTED): String? = when (target.floorBasis) {
        FloorBasis.BODY -> "target.floorNote.BODY"
        FloorBasis.NONE -> "target.floorNote.NONE"
        else -> if (mode == GarminMode.CONNECTED) "target.floorNote" else null
    }

    // ---- the history chart (food.md 9) ----

    /**
     * ADR 0033 E42, E47: the chart days for a mode that is not CONNECTED ([mode] null = not known yet, o3-fixes-2 C9, treated the same):
     * Garmin's burned calories (source GARMIN) are not drawn; BODY, ADAPTIVE and a source this app cannot place stay (as the web).
     * With CONNECTED nothing changes.
     */
    fun chartExpenditure(days: List<TargetHistoryDay>, mode: GarminMode?): List<TargetHistoryDay> {
        if (mode == GarminMode.CONNECTED) return days
        return days.map { if (it.source == TargetSource.GARMIN) it.copy(expenditureKcal = null) else it }
    }

    /** The key entry and end label of the expenditure line: the BODY rows of ADR 0022 §10 (E44) when the newest drawn day is BODY, else the existing ones. */
    data class ExpenditureWords(val keyKey: String, val endKey: String)

    fun expenditureWords(days: List<TargetHistoryDay>): ExpenditureWords =
        if (days.lastOrNull { it.expenditureKcal != null }?.source == TargetSource.BODY) ExpenditureWords("target.history.keyExpenditure.BODY", "target.history.expenditure.BODY")
        else ExpenditureWords("target.history.keyExpenditure", "target.history.expenditure")

    /** The target is the estimate rounded to 10 kcal, so a line within half that step of it (inclusive) is "the same" (web: TARGET_ROUNDING / 2). */
    private const val FLAT_TOLERANCE_KCAL = 5.0

    /**
     * E44: without a Garmin (mode not CONNECTED, null = not known yet) an expenditure line within 5 kcal of the target on every drawn day
     * (any source: no deficit, surplus or adjustment) says nothing the target does not: neither the line nor its key entry is drawn.
     * With CONNECTED nothing is hidden.
     */
    fun hideFlatExpenditure(days: List<TargetHistoryDay>, mode: GarminMode?): List<TargetHistoryDay> {
        if (mode == GarminMode.CONNECTED) return days
        val drawn = days.filter { it.expenditureKcal != null }
        if (drawn.isEmpty()) return days
        val flat = drawn.all { d -> d.targetKcal?.let { t -> d.expenditureKcal?.let { e -> abs(t - e) <= FLAT_TOLERANCE_KCAL } } == true }
        return if (flat) days.map { it.copy(expenditureKcal = null) } else days
    }

    /** The days of plot 1 and 2: today (the newest, still running) is not plotted. */
    fun chartDays(days: List<TargetHistoryDay>, today: String?): List<TargetHistoryDay> = if (today == null) days else days.filter { it.date < today }

    private fun isoWeekKey(date: String): String {
        val d = CalendarDate.parse(date) ?: return date
        val thursday = d.plusDays((4 - d.isoDayOfWeek).toLong())
        return "${thursday.year}-${isoWeek(date)}"
    }

    /** The (up to) 8 ISO weeks of the history: mean intake over complete days, mean target, complete days. */
    fun weekSummaries(days: List<TargetHistoryDay>, weeks: Int = 8): List<WeekSummary> {
        val groups = linkedMapOf<String, MutableList<TargetHistoryDay>>()
        days.forEach { groups.getOrPut(isoWeekKey(it.date)) { mutableListOf() } += it }
        return groups.values.toList().takeLast(weeks).map { g ->
            val done = g.filter { it.complete && it.intakeKcal != null }
            val targets = (if (done.isNotEmpty()) done else g).mapNotNull { it.targetKcal }
            WeekSummary(isoWeek(g.first().date) ?: 0, done.size, done.mapNotNull { it.intakeKcal }.average().takeIf { done.isNotEmpty() }, targets.average().takeIf { targets.isNotEmpty() })
        }
    }

    fun weekSpoken(s: WeekSummary, lang: Lang): String =
        plain(if (s.complete == 0 || s.meanIntake == null) w(lang, "target.history.weekSpokenNone", "n" to s.week.toString())
        else w(lang, "target.history.weekSpoken", "n" to s.week.toString(), "intake" to n(s.meanIntake, lang), "complete" to s.complete.toString(), "target" to (s.meanTarget?.let { n(it, lang) } ?: DASH)))

    /** The y-domain of plot 1: union of complete intakes, targets and expenditure, +- 12 % (system.md rule 5). Null when there is nothing to scale. */
    fun intakeDomain(days: List<TargetHistoryDay>): Pair<Double, Double>? {
        val values = days.flatMap { d -> listOfNotNull(d.intakeKcal.takeIf { d.complete }, d.targetKcal, d.expenditureKcal) }
        if (values.isEmpty()) return null
        val lo = values.min()
        val hi = values.max()
        val pad = max((hi - lo) * 0.12, 20.0)
        return (lo - pad) to (hi + pad)
    }

    /** Some day has a target or an expenditure: the dots of plot 1 have something to be read against. */
    fun hasReference(days: List<TargetHistoryDay>): Boolean = days.any { it.targetKcal != null || it.expenditureKcal != null }

    fun completeCount(days: List<TargetHistoryDay>): Int = days.count { it.complete && it.intakeKcal != null }
    /** food.md 9: under 3 complete days the line `target.history.few` shows (also while the weight plot still draws below it); plot 1 is then absent. */
    fun showsFewLine(days: List<TargetHistoryDay>): Boolean = completeCount(days) < 3

    fun weightPoints(days: List<TargetHistoryDay>): Int = days.count { it.weightAvg7Kg != null }
}

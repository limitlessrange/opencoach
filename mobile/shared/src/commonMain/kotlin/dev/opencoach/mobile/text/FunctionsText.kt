package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.FunctionSwitch
import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.GarminMode
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.notify
import dev.opencoach.mobile.i18n.onboarding
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.state.ActiveFunctions
import dev.opencoach.mobile.state.FunctionKey
import dev.opencoach.mobile.state.FunctionsResult

/**
 * Words and rules of Instellingen › Functies and of the consent card's composed lists (ADR 0033 sections 3.4-3.6 and 12, design D93). The words
 * are only [dev.opencoach.mobile.i18n.OnboardingDict]'s (plus ADR 0021's `optin.*` rows); this object decides which one a code takes. A code
 * this app does not know has no word of its own: the line is left out, never a code on screen.
 */
object FunctionsText {
    /** The function's name: `fn.week`, `fn.food`, `fn.weight`. */
    fun name(fn: FunctionKey, lang: Lang): String = if (fn == FunctionKey.ENERGY) lang.energy["fn.energy"] else lang.onboarding["fn.${fn.path}"]

    /** The consequence line (D93 "Switch row anatomy"): `.on` (or `.on.noGarmin` for mode other than CONNECTED; Weekplan has none) or `.off`. */
    fun consequence(fn: FunctionKey, on: Boolean, mode: GarminMode, lang: Lang): String {
        // ADR 0034 section 12.1: Energie's two lines are the same whatever the Garmin mode (the curve says "no Garmin" on its own screen).
        if (fn == FunctionKey.ENERGY) return lang.energy[if (on) "fn.energy.on" else "fn.energy.off"]
        val base = "fn.${fn.path}"
        val key = when {
            !on -> "$base.off"
            fn != FunctionKey.WEEK && mode != GarminMode.CONNECTED && lang.onboarding.has("$base.on.noGarmin") -> "$base.on.noGarmin"
            else -> "$base.on"
        }
        return lang.onboarding[key]
    }

    /** The reason line of a row (ADR 0033 section 3.6), or null when `why` is null, has no count it needs or is a code this app does not know. */
    fun reason(fn: FunctionKey, why: dev.opencoach.mobile.api.FunctionWhy?, lang: Lang): String? {
        why ?: return null
        val w = lang.onboarding
        val n = why.n
        return when (why.code) {
            "FOOD_DAYS" -> n?.let { w.fill("fn.why.FOOD_DAYS", "n" to it.toString()) }
            "WEIGH_INS" -> n?.let { if (it == 1) w["fn.why.WEIGH_INS.one"] else w.fill("fn.why.WEIGH_INS", "n" to it.toString()) }
            "FOOD_NONE" -> w["fn.why.FOOD_NONE"]
            "WEIGHT_NONE" -> w["fn.why.WEIGHT_NONE"]
            "WAITING" -> w["fn.why.WAITING"]
            "NO_KEY" -> w["fn.why.NO_KEY"]
            "FOUND" -> when (fn) {
                FunctionKey.FOOD -> n?.let { w.fill("fn.why.FOUND.food", "n" to it.toString()) }
                FunctionKey.WEIGHT -> n?.let { if (it == 1) w["fn.why.FOUND.weight.one"] else w.fill("fn.why.FOUND.weight", "n" to it.toString()) }
                FunctionKey.WEEK, FunctionKey.ENERGY -> null
            }
            else -> null
        }
    }

    /** The switch of [fn] in [view]. */
    fun switch(view: FunctionsView, fn: FunctionKey): FunctionSwitch = when (fn) {
        FunctionKey.WEEK -> view.week
        FunctionKey.FOOD -> view.food
        FunctionKey.WEIGHT -> view.weight
        FunctionKey.ENERGY -> FunctionSwitch(view.energy.on, view.energy.why)
    }

    /**
     * The line under a saved or failed row. [sixTabs]: on a phone-width window Energie on makes Week leave the tab bar, and the line says where
     * it went (`fn.done.energy.onSixTabs`, ADR 0034 section 12.1).
     */
    fun result(r: FunctionsResult, lang: Lang, sixTabs: Boolean = false, plain: Boolean = false): String = when (r) {
        is FunctionsResult.Done ->
            if (r.fn == FunctionKey.ENERGY) lang.energy[if (!r.on) "fn.done.energy.off" else if (sixTabs) "fn.done.energy.onSixTabs" else "fn.done.energy.on"]
            else lang.onboarding["fn.done.${r.fn.path}.${if (r.on) "on" else "off"}"]
        is FunctionsResult.Failed -> if (r.refused) lang.forms["err.DEMO_READ_ONLY"] else lang.onboarding["fn.saveFailed"]
        FunctionsResult.AnswerFailed -> lang.onboarding["fn.saveFailed"]
        FunctionsResult.AnswerRefused -> lang.forms["err.DEMO_READ_ONLY"]
        FunctionsResult.GarminConnected -> lang.onboarding["fn.error.GARMIN_CONNECTED"]
        FunctionsResult.ConsentRequired -> ""
        is FunctionsResult.PlanningDone -> PlanningRules.switchLine(r.line, lang, plain)
        is FunctionsResult.PlanningFailed -> if (r.refused) lang.forms["err.DEMO_READ_ONLY"] else lang.onboarding["fn.saveFailed"]
    }

    /** True for the results that carry the retry verb. */
    fun retryable(r: FunctionsResult): Boolean =
        (r is FunctionsResult.Failed && !r.refused) || (r is FunctionsResult.PlanningFailed && !r.refused) || r == FunctionsResult.AnswerFailed

    /**
     * The root row's value: "3 van 5 aan" (`{n}` = `onCountAll`, Energie included, ADR 0034 section 9); an older server sends no `onCountAll`, then
     * "3 van 4 aan" from `onCount` (the coach included) as before. Null until the switches are known.
     */
    fun rootValue(view: FunctionsView?, lang: Lang): String? = view?.let {
        val all = it.onCountAll
        if (all != null) lang.energy.fill("settings.functions.valueAll", "n" to all.toString())
        else lang.onboarding.fill("settings.functions.value", "n" to it.onCount.toString())
    }

    /** True when switching Energie on makes six tabs at a phone width (Eten and Week are on): Week leaves the tab bar. */
    fun energyMakesSixTabs(active: dev.opencoach.mobile.state.ActiveFunctions, compact: Boolean): Boolean = compact && active.food && active.week

    /** The coach row's value: `fn.coach.on` / `fn.coach.off`. */
    fun coachValue(view: FunctionsView, lang: Lang): String = lang.onboarding[if (view.coach.on) "fn.coach.on" else "fn.coach.off"]

    // ---- the consent card (section 3.4) ----

    /** Joins [parts] with ", " and the last with " {list.and} " (NL "en", EN "and"); one part stands alone, two read "a en b". */
    fun joinList(parts: List<String>, lang: Lang): String = when (parts.size) {
        0 -> ""
        1 -> parts[0]
        else -> parts.dropLast(1).joinToString(", ") + " " + lang.onboarding["list.and"] + " " + parts.last()
    }

    /**
     * What goes to the model, composed from `coachSends` (the server decides which of the twelve parts; a code this app has no word for is
     * left out). With all twelve it equals `optin.sends` exactly (ADR 0021 §10; `OnboardingWordsParityTest`). Null = nothing known (not read yet, a
     * failed read, an empty list): the card then says `optin.sends`, which is the same text.
     */
    fun sends(view: FunctionsView?, lang: Lang): String? {
        val codes = view?.coachSends.orEmpty()
        // E60: a code this app has no word for must never be left out of a privacy card: the full ADR 0021 text (which names everything) stands in.
        if (codes.isEmpty() || codes.any { !lang.onboarding.has("optin.part.$it") }) return null
        // E54: GOALS directly before the last part reads "je doelen, wat je over jezelf schreef", so no "en" stands twice in a row.
        val parts = codes.mapIndexed { i, code ->
            lang.onboarding[if (code == "GOALS" && i == codes.size - 2) "optin.part.GOALS.beforeLast" else "optin.part.$code"]
        }
        return joinList(parts, lang)
    }

    // ---- Meldingen with kinds hidden (ADR 0033 E52) ----

    /**
     * The footnotes under Soorten when `hidden` holds something, a paragraph each in this order: `fn.notify.hidden` when a function is off
     * (`weighIn` or `week`), `fn.notify.hidden.garmin` when there is no key (`workout` or `garmin`). Empty when nothing of the two is hidden.
     */
    fun notifyHiddenNotes(hidden: List<String>, lang: Lang): List<String> = buildList {
        if ("weighIn" in hidden || "week" in hidden) add(lang.onboarding["fn.notify.hidden"])
        if ("workout" in hidden || "garmin" in hidden) add(lang.onboarding["fn.notify.hidden.garmin"])
    }

    /**
     * The Details toggle's line, composed from the kinds that are not hidden (`notify.type.T1` "Training binnengekomen" and `notify.type.T5`
     * "Je week"): with both it equals `notify.details.sub` exactly. Null with neither: the toggle is not drawn (it would change nothing).
     */
    fun notifyDetails(hidden: List<String>, lang: Lang): String? {
        val kinds = buildList {
            if ("workout" !in hidden) add(lang.notify["notify.type.T1"])
            if ("week" !in hidden) add(lang.notify["notify.type.T5"])
        }
        if (kinds.isEmpty()) return null
        return lang.onboarding.fill("fn.notify.details", "list" to joinList(kinds, lang))
    }

    // ---- coach texts with Weekplan off (ADR 0033 E50 and section 12.5) ----

    /**
     * The coach text [key] (an ADR 0021 `plan` row) while Weekplan is on; while it is off, the section 12.5 row `<key>NoPlan` (`optin.lead`
     * becomes `optin.leadNoPlan`, and so on). Only Weekplan decides: Eten and Gewicht do not touch these sentences.
     */
    fun weekText(weekOn: Boolean, key: String, lang: Lang, vararg vars: Pair<String, String?>): String {
        val template = if (weekOn) lang.plan[key] else lang.onboarding["${key}NoPlan"]
        return PlanText.fill(template, vars.toMap())
    }

    /** The empty chat's sentence (ADR 0033 section 12.5, 2026-12-24): it names only parts that are on; Weekplan and Gewicht decide. */
    fun chatEmpty(on: ActiveFunctions, lang: Lang): String = when {
        on.week && on.weight -> lang.plan["chat.empty"]
        on.week -> lang.onboarding["chat.empty.noWeight"]
        on.weight -> lang.onboarding["chat.empty.noWeek"]
        else -> lang.onboarding["chat.empty.training"]
    }

    /** What the coach will ask first (ADR 0033 section 12.5, 2026-12-24): the fixed sessions and times are Weekplan's (E51), what you eat is Eten's. */
    fun chatIntro(on: ActiveFunctions, lang: Lang): String = when {
        on.week && on.food -> lang.plan["chat.intro.body"]
        on.week -> lang.onboarding["chat.intro.body.noFood"]
        on.food -> lang.onboarding["chat.intro.body.noWeek"]
        else -> lang.onboarding["chat.intro.body.goals"]
    }

    /** The "Staat uit" line: `optin.offList` (`optin.offList.one` for exactly one) with the function names joined the same way; null when nothing is off. */
    fun offList(view: FunctionsView?, lang: Lang): String? {
        val names = view?.coachOff.orEmpty().mapNotNull { code -> FunctionKey.ofCode(code)?.let { name(it, lang) } }
        if (names.isEmpty()) return null
        return lang.onboarding.fill(if (names.size == 1) "optin.offList.one" else "optin.offList", "list" to joinList(names, lang))
    }

    /** The card's last line: `optin.offNoPlan` with Weekplan off (the original promises a week plan without the coach), else `optin.off`. */
    fun offNote(view: FunctionsView?, lang: Lang): String =
        if (view != null && !view.week.on) lang.onboarding["optin.offNoPlan"] else lang.plan["optin.off"]
}

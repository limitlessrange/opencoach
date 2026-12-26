package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.ChatsPreview
import dev.opencoach.mobile.api.HistoryPreview
import dev.opencoach.mobile.api.Retention
import dev.opencoach.mobile.format.formatDayMonthYear
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.retention

/** The two choices of "Hoe lang bewaren". */
enum class RetentionGroup { HISTORY, CHATS }

/** What a tap on a choice does, judged against what the server holds. */
enum class RetentionTap {
    /** The choice it already is. */
    NOTHING,

    /** Longer or "Alles bewaren": saved at once, no question. */
    SAVE_NOW,

    /** Shorter: the preview first, then the card. */
    ASK_FIRST,
}

/** What the card's verb may do (ADR 0049 section 2.6, "Confirm"). */
sealed interface RetentionConfirm {
    /** The card's own group still holds what it did when the card opened: send that group's [value] alone with `confirmed: true`. */
    class Send(val group: RetentionGroup, val value: Int) : RetentionConfirm

    /** The server now holds something else for the card's group: its numbers are old, nothing is confirmed, the tap is judged anew. */
    data object Again : RetentionConfirm
}

/** The pure decisions and sentences of ADR 0049 section 2 (#46), in the web twin's `lib/retention.ts` order. */
object RetentionText {
    /** The choices of each group, longest first (null = "Alles bewaren"). */
    fun choices(group: RetentionGroup): List<Int?> = when (group) {
        RetentionGroup.HISTORY -> listOf(null, 60, 24, 12)
        RetentionGroup.CHATS -> listOf(null, 12, 3)
    }

    fun valueOf(r: Retention, group: RetentionGroup): Int? = if (group == RetentionGroup.HISTORY) r.history else r.chats

    /** A period became shorter: from "everything" (null) or from a larger number. Longer, equal and "everything" are not. */
    fun isShorter(stored: Int?, next: Int?): Boolean = next != null && (stored == null || next < stored)

    fun tap(stored: Retention, group: RetentionGroup, value: Int?): RetentionTap {
        val now = valueOf(stored, group)
        return when {
            value == now -> RetentionTap.NOTHING
            isShorter(now, value) -> RetentionTap.ASK_FIRST
            else -> RetentionTap.SAVE_NOW
        }
    }

    /**
     * The verb of a card: [cardBase] is what the server held when the card opened, [fresh] what it holds now (read just before sending). The PUT
     * carries only the card's own group, so the other group can never be confirmed along; the numbers on the card are only right while the card's own
     * group is what it was.
     */
    fun confirm(cardBase: Retention, fresh: Retention, group: RetentionGroup, value: Int): RetentionConfirm =
        if (valueOf(cardBase, group) == valueOf(fresh, group)) RetentionConfirm.Send(group, value) else RetentionConfirm.Again

    fun choiceLabel(value: Int?, lang: Lang): String = if (value == null) lang.retention["keep.value.all"] else lang.retention["keep.value.$value"]

    /** The row's value in Gegevens: none while loading or failed, "Alles bewaren" when both are off, else "Aangepast". */
    fun rowValue(r: Retention?, lang: Lang): String? = when {
        r == null -> null
        r.history == null && r.chats == null -> lang.retention["keep.value.all"]
        else -> lang.retention["keep.value.set"]
    }

    private fun counted(n: Int, one: String, other: String) = "$n ${if (n == 1) one else other}"

    private class Units(val day: String, val days: String, val workout: String, val workouts: String, val message: String, val messages: String)

    private fun units(lang: Lang) =
        if (lang == Lang.NL) Units("dag", "dagen", "training", "trainingen", "bericht", "berichten") else Units("day", "days", "workout", "workouts", "message", "messages")

    /** The card's sentence for history. Every number 0 reads `keep.confirm.historyNone`; with 1 the singular word stands. */
    fun historyConsequence(p: HistoryPreview, lang: Lang): String {
        val w = lang.retention
        val date = formatDayMonthYear(p.keepFrom, lang)
        if (p.days == 0 && p.workouts == 0) return w["keep.confirm.historyNone"].replace("{date}", date)
        val u = units(lang)
        return w["keep.confirm.history"].replace("{date}", date)
            .replace("{days} ${u.days}", counted(p.days, u.day, u.days))
            .replace("{workouts} ${u.workouts}", counted(p.workouts, u.workout, u.workouts))
    }

    /** The card's sentence for chats; `{messages}` is the number with its word. */
    fun chatsConsequence(p: ChatsPreview, lang: Lang): String {
        val w = lang.retention
        val date = formatDayMonthYear(p.keepFrom, lang)
        if (p.messages == 0) return w["keep.confirm.chatsNone"].replace("{date}", date)
        val u = units(lang)
        return w["keep.confirm.chats"].replace("{date}", date).replace("{messages}", counted(p.messages, u.message, u.messages))
    }
}

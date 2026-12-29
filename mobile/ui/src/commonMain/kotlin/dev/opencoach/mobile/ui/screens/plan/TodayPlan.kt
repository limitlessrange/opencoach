package dev.opencoach.mobile.ui.screens.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.PlanStatus
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.state.PlanStore
import dev.opencoach.mobile.state.WeekSlot
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.components.DoorItem

// What Week puts on Vandaag (redesign R12–R13, docs/redesign.md §4.4): one proposal card in the prompt slot (priority 3) and the
// Sunday draft door (priority 4). The Gepland row became Vandaag's plan block (`screens/today/TodayParts.kt`). All of it is silent
// while the week is loading, failed to load, or has nothing open.

/**
 * The prompt slot's proposal (priority 3, A6): ONE card for today or tomorrow (a T3 proposal is caused by the energy answer, so it only
 * takes the slot once the check-in has collapsed), then "Nog 1 voorstel in je week ›", which switches to the Week root (R4). Null when
 * there is no open proposal near today. A decided card stays as its result line for the visit.
 */
@Composable
fun todayProposal(plan: PlanStore, onOpenWeek: () -> Unit, onOpenCoach: () -> Unit, modifier: Modifier = Modifier): (@Composable () -> Unit)? {
    val lang = LocalLang.current
    val state by plan.thisWeek.state.collectAsState()
    val results by plan.results.collectAsState()
    val week = (state as? LoadState.Data)?.value ?: return null
    // The same rule the week message's flow asks: what stands here keeps Monday's message out (H10).
    val near = PlanText.nearProposal(week, plan.todayDate(), results.keys) ?: return null
    val rest = PlanText.shownProposals(week, results.keys).size - 1
    return {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProposalCard(near, PlanText.oldWorkout(near, week.days), showDay = true, plan = plan, onAsk = if (PlanText.coachOn(week)) onOpenCoach else null, fallbackPlan = week.accepted?.source == dev.opencoach.mobile.api.PlanSource.FALLBACK)
            if (rest > 0) dev.opencoach.mobile.ui.components.GcButton(PlanText.moreProposals(rest, lang), onOpenWeek, chevron = true)
        }
    }
}

/** "Je weekvoorstel staat klaar · 7 – 13 dec ›": the lead door while a draft waits (this week's first, else next week's). */
@Composable
fun draftDoor(plan: PlanStore, onOpen: (String) -> Unit): DoorItem? {
    val lang = LocalLang.current
    val thisState by plan.thisWeek.state.collectAsState()
    val nextState by plan.nextWeek.state.collectAsState()
    // ADR 0051 H21: the Sunday draft is the message's (it has no door here, also not after help is switched off); look at the other week.
    fun waiting(w: WeekResponse?) = w != null && w.view == WeekView.DRAFT && w.draft?.status == PlanStatus.DRAFT && !dev.opencoach.mobile.text.WeekMessageRules.draftIsSundays(w)
    val thisWeek = (thisState as? LoadState.Data)?.value
    val nextWeek = (nextState as? LoadState.Data)?.value
    val (slot, w) = when {
        waiting(thisWeek) -> WeekSlot.THIS to thisWeek
        waiting(nextWeek) -> WeekSlot.NEXT to nextWeek
        else -> return null
    }
    val range = w?.let { PlanText.range(it, lang) }
    // Redesign R4: the draft door pushes the week (`week:next` / `week:this`) in the current stack; it no longer switches tab.
    // Design pass S4: the card's verb names where it goes ("Volgende week" / "Deze week", the Week root's own switch words), so it is
    // never a second "Je week" beside the plan block's "Je week ›", which switches to the Week root instead.
    return DoorItem(lang.plan["today.draftDoor"], range, action = lang.plan[if (slot == WeekSlot.NEXT) "week.next" else "week.this"]) {
        plan.select(slot)
        onOpen(if (slot == WeekSlot.NEXT) "week:next" else "week:this")
    }
}

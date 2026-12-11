package dev.garmincoach.mobile.ui.screens.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.PlanStatus
import dev.garmincoach.mobile.api.ProposalStatus
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.api.WeekView
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.PlanStore
import dev.garmincoach.mobile.state.WeekSlot
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.components.DoorItem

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
    val today = plan.todayDate()
    val tomorrow = CalendarDate.parse(today)?.plusDays(1)?.toString()
    val open = week.proposals.filter { it.status == ProposalStatus.OPEN || it.id in results }
    val near = open.firstOrNull { p -> PlanText.oldWorkout(p, week.days)?.date.let { it == today || it == tomorrow } } ?: return null
    val rest = open.size - 1
    return {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProposalCard(near, PlanText.oldWorkout(near, week.days), showDay = true, plan = plan, onAsk = if (PlanText.coachOn(week)) onOpenCoach else null, fallbackPlan = week.accepted?.source == dev.garmincoach.mobile.api.PlanSource.FALLBACK)
            if (rest > 0) dev.garmincoach.mobile.ui.components.GcButton(PlanText.moreProposals(rest, lang), onOpenWeek, chevron = true)
        }
    }
}

/** "Je weekvoorstel staat klaar · 7 – 13 dec ›": the lead door while a draft waits (this week's first, else next week's). */
@Composable
fun draftDoor(plan: PlanStore, onOpen: (String) -> Unit): DoorItem? {
    val lang = LocalLang.current
    val thisState by plan.thisWeek.state.collectAsState()
    val nextState by plan.nextWeek.state.collectAsState()
    fun waiting(w: WeekResponse?) = w != null && w.view == WeekView.DRAFT && w.draft?.status == PlanStatus.DRAFT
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

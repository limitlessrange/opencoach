package dev.opencoach.mobile.ui.screens.days

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.state.BodyStore
import dev.opencoach.mobile.state.DagboekStore
import dev.opencoach.mobile.state.JournalStore
import dev.opencoach.mobile.state.StrengthStore
import dev.opencoach.mobile.state.TodayStore
import dev.opencoach.mobile.state.WorkoutPager
import dev.opencoach.mobile.state.WorkoutsStore
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.NativeTitle
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.screens.journal.JournalScreen
import dev.opencoach.mobile.ui.screens.journal.LocalJournalEmbedded
import dev.opencoach.mobile.ui.screens.journal.LocalJournalScroll
import dev.opencoach.mobile.ui.screens.workouts.WorkoutsScreen
import dev.opencoach.mobile.ui.theme.Gc

/** The three segments of the Verloop root (ADR 0024 §4.2, §4.4): today's Verloop root, today's Trainingen root and today's Dagboek root. */
enum class VerloopSegment { OVERVIEW, WORKOUTS, DAGBOEK }

/**
 * What the Verloop root remembers for the session (ADR 0024 §4.2, §4.4): the chosen segment and one scroll position per segment. It lives
 * in [PageHolders] (not in a composition), so leaving a segment, a pushed page or a recreated view controller never resets it.
 * [dagboekArg] is what the Dagboek segment starts with: "" = the journal, "body" = Lichaam, "body:add" = Lichaam with the region chips open.
 */
class VerloopHolder(initialScroll: Int = 0, initialSegment: VerloopSegment = VerloopSegment.OVERVIEW, initialDagboekArg: String = "") {
    var segment by mutableStateOf(initialSegment)
    val overviewScroll = ScrollState(initialScroll)
    val workoutsScroll = ScrollState(initialScroll)
    val dagboekScroll = ScrollState(initialScroll)
    var dagboekArg by mutableStateOf(initialDagboekArg)
        private set
    /** Counts the doors that asked for a start (a new door re-reads the scope it names; choosing the segment by hand does not). */
    var dagboekRequest by mutableIntStateOf(0)
        private set

    /** Every Dagboek door (the check-in's link, Vandaag's doors, ⌘J, the coach's `journal` link): Verloop › Dagboek, starting at [arg]. */
    fun showDagboek(arg: String = "") {
        dagboekArg = arg
        dagboekRequest += 1
        segment = VerloopSegment.DAGBOEK
    }

    companion object {
        /** The `journal` door arguments that are Dagboek's roots; anything else (a body region) is a page pushed on top. */
        fun isDagboekRoot(arg: String): Boolean = arg.isEmpty() || arg == "body" || arg == "body:add"
    }
}

/**
 * Verloop (ADR 0024 §4.2, §4.4): `GcSegmented` Overzicht | Trainingen | Dagboek at the top; Overzicht is the former Verloop root,
 * Trainingen the former Trainingen root (Kracht row, filters, list, Voor je lichaam) and Dagboek the Dagboek root (journal and body log),
 * each with its own scroll position ([holder]).
 */
@Composable
fun VerloopRoot(
    holder: VerloopHolder,
    today: TodayStore,
    workouts: WorkoutsStore,
    pager: WorkoutPager,
    strength: StrengthStore,
    api: OpenCoachApi,
    regular: Boolean,
    onSettings: () -> Unit,
    onOpenDay: (String) -> Unit,
    onOpenInsights: () -> Unit,
    onOpenStrength: () -> Unit,
    /** The Dagboek segment's stores and doors (§4.4): the journal, its extras, the body log, and the door keys it opens (`journal:body:<region>` pushes). */
    journal: JournalStore,
    dagboek: DagboekStore,
    body: BodyStore,
    onOpen: (String) -> Unit,
) {
    val lang = LocalLang.current
    // The two segments that are not Dagboek have the tab's title; Dagboek's page sets its own (Dagboek / Lichaam).
    NativeTitle(if (holder.segment == VerloopSegment.DAGBOEK) null else lang.dict.common.nav.days)
    Column(Modifier.fillMaxSize()) {
        // The same switch style as the Dagboek scope; at most 420 pt on a wide window (560 with three segments), never a full-width bar there.
        GcSegmented(
            listOf(lang.redesign["verloop.overview"], lang.dict.common.nav.workouts, lang.dict.common.nav.journal),
            holder.segment.ordinal,
            { holder.segment = VerloopSegment.entries[it] },
            Modifier.widthIn(max = if (regular) 560.dp else 1100.dp).fillMaxWidth().padding(horizontal = Gc.spacing.gutter, vertical = Gc.spacing.s8),
            a11yLabel = lang.dict.common.nav.days,
            // Owner, 2026-12-25: the choices that do not fit beside each other stand under each other, left (as "Hoe zwaar was het?").
            startWhenStacked = true,
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (holder.segment) {
                VerloopSegment.OVERVIEW -> VerloopScreen(today, api, regular, onSettings = onSettings, onOpenDay = onOpenDay, onOpenInsights = onOpenInsights, scroll = holder.overviewScroll)
                VerloopSegment.WORKOUTS -> WorkoutsScreen(workouts, api, strength, onOpenStrength = onOpenStrength, held = pager, heldScroll = holder.workoutsScroll)
                VerloopSegment.DAGBOEK -> key(holder.dagboekRequest) {
                    val start = holder.dagboekArg
                    CompositionLocalProvider(LocalJournalScroll provides holder.dagboekScroll, LocalJournalEmbedded provides true) {
                        JournalScreen(
                            journal, api, startOnBody = start.startsWith("body"), onSettings = onSettings, onOpen = onOpen, heldExtras = dagboek, heldBody = body,
                            bodyArg = if (start.startsWith("body")) start.removePrefix("body").removePrefix(":") else null,
                        )
                    }
                }
            }
        }
    }
}

package dev.garmincoach.mobile.ui.screens.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.body.BodyMap
import dev.garmincoach.mobile.body.BodyView
import dev.garmincoach.mobile.i18n.dagboek
import dev.garmincoach.mobile.i18n.v3
import dev.garmincoach.mobile.state.BodyStore
import dev.garmincoach.mobile.state.LoadState
import dev.garmincoach.mobile.state.SpotAddForm
import dev.garmincoach.mobile.text.BodyParts
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.components.Chip
import dev.garmincoach.mobile.ui.components.ChipFlow
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.components.SectionHeader
import dev.garmincoach.mobile.ui.components.Segmented
import dev.garmincoach.mobile.ui.screens.settings.FormPage
import dev.garmincoach.mobile.ui.theme.Gc

/** Test tags of the "Er doet iets pijn" sheet. */
object SpotAddTags {
    const val REGIONS = "spot-add-regions"
    const val ZOOM = "spot-add-zoom"
    const val EDITOR = "spot-add-editor"
}

/**
 * "Er doet iets pijn" (D81 B17): the body editor opened from Vandaag's last spot row as a contextual form sheet (shell route `spot-add`),
 * at the region picker and dated today (the server's /api/body/today). A region zooms in (its part chips), a part opens the kind and the
 * severity; the bar's Opslaan saves the rating and the sheet closes back to Vandaag, which reads its spots again. One page: the zoom is
 * a state of the sheet, not a push.
 */
@Composable
fun SpotAddPage(body: BodyStore, onBack: () -> Unit) {
    val lang = LocalLang.current
    val t = lang.dagboek
    val h = lang.dict.home
    val c = Gc.colors
    val scope = rememberCoroutineScope()
    val form = remember(body) { SpotAddForm(scope, body) }
    val draft by form.draft.collectAsState()
    val state by body.home.state.collectAsState()
    LaunchedEffect(body) { if (body.home.state.value !is LoadState.Data) body.home.reload() }
    val home = (state as? LoadState.Data)?.value
    val marks = home?.let(::marks).orEmpty()
    FormPage(lang.v3.spotNew, form, onBack) {
        val zoom = draft.region?.let { BodyMap.zoomRegion(it) }
        Panel {
            if (zoom == null) {
                // The whole body, front and back (stacked at an accessibility size), as on Lichaam: a tap zooms into that region.
                val stacked = Gc.a11y.accessibilitySize
                val figures: @Composable (Modifier) -> Unit = { m ->
                    listOf(BodyView.FRONT, BodyView.BACK).forEach { view ->
                        Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
                            BodyFigure(
                                view, WholeBody, marks, null, t.figureA11y(view == BodyView.FRONT),
                                if (stacked) Modifier.fillMaxWidth().height(400.dp) else Modifier.fillMaxWidth().aspectRatio(BodyMap.VIEW_W / BodyMap.VIEW_H),
                            ) { x, y ->
                                BodyMap.nearest(view, x, y, slop = 10f)?.let { p -> BodyMap.zoomRegionFor(p, view)?.let { form.set(draft.pickRegion(it.key)) } }
                            }
                            Text(if (view == BodyView.FRONT) t.front else t.back, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s8))
                        }
                    }
                }
                if (stacked) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gc.spacing.s16)) { figures(Modifier.fillMaxWidth()) }
                else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8)) { figures(Modifier.weight(1f)) }
                Text(t.pickRegion, style = Gc.type.footnote, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s12, bottom = Gc.spacing.s8))
                ChipFlow(Modifier.testTag(SpotAddTags.REGIONS)) {
                    BodyMap.regions.forEach { r ->
                        val region = BodyMap.zoomRegions.firstOrNull { it.region == r && it.view == BodyView.FRONT } ?: BodyMap.zoomRegions.firstOrNull { it.region == r }
                        if (region != null) Chip(t.regions[r] ?: r) { form.set(draft.pickRegion(region.key)) }
                    }
                }
            } else {
                androidx.compose.foundation.layout.Column(Modifier.testTag(SpotAddTags.ZOOM)) {
                    Zoomed(
                        zoom, marks, draft.part,
                        onZoom = { region -> form.set(draft.pickRegion(region?.key)) },
                        onPart = { part -> form.set(draft.copy(part = part)) },
                        drawBack = true,
                    )
                }
            }
        }
        val part = draft.part
        if (part != null) {
            val label = BodyParts.label(part, lang)
            val open = home?.body?.open?.any { it.part == part } == true
            SectionHeader(t.editTitle(label, open))
            Panel(Modifier.testTag(SpotAddTags.EDITOR)) {
                Text(t.kindLabel, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.padding(bottom = 6.dp))
                Segmented(KINDS.map { upper(h.kind[it] ?: "") }, KINDS.indexOf(draft.kind).takeIf { it >= 0 }, { form.set(draft.copy(kind = KINDS[it])) }, a11yLabel = t.kindLabel)
                Text(t.severityLabel, style = Gc.type.footnoteStrong, color = c.ink2, modifier = Modifier.padding(top = Gc.spacing.s16, bottom = 6.dp))
                Segmented(SEVERITIES.map { upper(h.severity[it] ?: "") }, SEVERITIES.indexOf(draft.severity).takeIf { it >= 0 }, { form.set(draft.copy(severity = SEVERITIES[it])) }, a11yLabel = t.severityLabel)
            }
        }
    }
}

private fun upper(s: String) = s.replaceFirstChar { it.uppercaseChar() }

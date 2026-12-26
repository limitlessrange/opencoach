package dev.opencoach.mobile.ui.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.atFirstLine
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import dev.opencoach.mobile.state.SECURITY_GUIDE_BACKUP_URL
import dev.opencoach.mobile.state.SECURITY_GUIDE_DISK_URL
import dev.opencoach.mobile.state.SECURITY_GUIDE_HTTPS_URL
import dev.opencoach.mobile.state.SECURITY_GUIDE_LOGIN_ROLE_URL
import dev.opencoach.mobile.state.SECURITY_GUIDE_VERSION_URL
import dev.opencoach.mobile.text.SecurityGuide
import dev.opencoach.mobile.ui.LocalNativeNav
import dev.opencoach.mobile.ui.components.gcClickable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.SecurityState
import dev.opencoach.mobile.format.deviceToday
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.security
import dev.opencoach.mobile.i18n.v4
import dev.opencoach.mobile.state.AdminStore
import dev.opencoach.mobile.state.LoadState
import dev.opencoach.mobile.text.SecurityText
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.Page
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListNote
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.components.LocalListInset
import dev.opencoach.mobile.ui.components.SkeletonPanels
import dev.opencoach.mobile.ui.theme.Gc

/** Test tags of the Veiligheid page (ADR 0046 section 5). The rows are [ROW] plus the item's name, their sentences [NOTE] plus it. */
object SecurityTags {
    const val ROOT = "security-page"
    const val INTRO = "security-intro"
    /** The overview line under the intro, and a guide link ([GUIDE] plus the guide's name). */
    const val SUMMARY = "security-summary"
    const val GUIDE = "security-guide-"
    const val ROW = "security-row-"
    const val NOTE = "security-note-"
    /** The state line (mark and word) under an item's title; the version has none. */
    const val STATE = "security-state-"
    /** The round mark of a state line, and the out-arrow of a guide link (a position test finds them; both are decorative). */
    const val MARK = "security-mark-"
    const val GUIDE_OUT = "security-guide-out-"
    const val ERROR = "security-error"
    /** The loading bands (until the first answer). */
    const val LOADING = "security-loading"
}

/**
 * A guide under a text (ADR 0046 section 5): a whole row, 44 pt at least, the words underlined, then the mark for a page that opens
 * elsewhere (the same as the Garmin hint and Perplexity's key link). Reads `LocalListInset`, so it lines up with the text above it.
 */
@Composable
private fun GuideLink(guide: SecurityGuide, words: String, open: (SecurityGuide) -> Unit) {
    dev.opencoach.mobile.ui.components.DisclosureRow(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag(SecurityTags.GUIDE + guide.name)
            .gcClickable(role = Role.Button) { open(guide) }.padding(horizontal = LocalListInset.current),
    ) {
        // At an accessibility size the words fill the row, so the arrow stands at the right edge, at the first line; the usual size is untouched.
        val ax = Gc.a11y.accessibilitySize
        Text(words, style = Gc.type.footnote, color = Gc.colors.ink, fontWeight = FontWeight(600), textDecoration = TextDecoration.Underline, modifier = Modifier.weight(1f, fill = ax))
        Box(Modifier.padding(start = 4.dp).then(if (ax) Modifier.atFirstLine(Gc.type.footnote, 16.dp) else Modifier).testTag(SecurityTags.GUIDE_OUT + guide.name)) { ExternalMark() }
    }
}

/**
 * The state line (web `StateMark` + `.sec-state`): a mark and the word, larger than the body text. OK = tick in a ring; ACT = filled ink
 * disc with "!" and a heavier word; UNKNOWN (and UNRECOGNISED) = dashed ring with "?"; NOT_AVAILABLE = ring with a dash. Ink tokens only;
 * the mark is decorative (cleared from accessibility), the word carries the meaning.
 */
@Composable
private fun StateLine(state: SecurityState?, word: String, modifier: Modifier = Modifier, markTag: String? = null) {
    val style = Gc.type.title3
    val markSize = with(LocalDensity.current) { (1.25f * style.fontSize.toPx()).toDp() }
    Row(
        modifier.fillMaxWidth().padding(horizontal = LocalListInset.current).padding(bottom = Gc.spacing.s8).semantics(mergeDescendants = true) {},
        verticalAlignment = dev.opencoach.mobile.ui.components.markAlignment(),
        horizontalArrangement = Arrangement.spacedBy(Gc.spacing.s8),
    ) {
        StateMark(state, Modifier.atFirstLine(style, markSize).size(markSize).then(if (markTag != null) Modifier.testTag(markTag) else Modifier))
        // The round is 1.25 of the font size, taller than a line: it cannot stand higher than the row's top, so at an accessibility size the word goes down
        // by the difference and its FIRST line is centred on the round, instead of the round being 2 to 3 pt below the line (#323 part B).
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val density = LocalDensity.current
        val down = if (!Gc.a11y.accessibilitySize) 0.dp else remember(style, density, markSize) {
            with(density) { maxOf(0.dp, (markSize - measurer.measure("0", style).size.height.toDp()) / 2) }
        }
        Text(word, style = style.copy(fontWeight = FontWeight(if (state == SecurityState.ACT) 760 else 650)), color = Gc.colors.ink, modifier = Modifier.padding(top = down))
    }
}

@Composable
private fun StateMark(state: SecurityState?, modifier: Modifier) {
    val ink = Gc.colors.ink
    val ink2 = Gc.colors.ink2
    val surface = Gc.colors.surface
    Canvas(modifier.clearAndSetSemantics { }) {
        val k = size.width / 20f
        fun p(x: Float, y: Float) = Offset(x * k, y * k)
        val round = Stroke(1.9f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val center = p(10f, 10f)
        when (state) {
            SecurityState.OK -> {
                drawCircle(ink2, 8.75f * k, center, style = Stroke(1.5f * k))
                drawPath(Path().apply { moveTo(6f * k, 10.4f * k); lineTo(8.6f * k, 13f * k); lineTo(14f * k, 7.6f * k) }, ink, style = round)
            }
            SecurityState.ACT -> {
                drawCircle(ink, 9.5f * k, center)
                drawLine(surface, p(10f, 5.2f), p(10f, 11.2f), strokeWidth = 2.4f * k, cap = StrokeCap.Round)
                drawCircle(surface, 1.25f * k, p(10f, 14.6f))
            }
            SecurityState.NOT_AVAILABLE -> {
                drawCircle(ink2, 8.75f * k, center, style = Stroke(1.5f * k))
                drawLine(ink, p(6.5f, 10f), p(13.5f, 10f), strokeWidth = 1.9f * k, cap = StrokeCap.Round)
            }
            else -> {
                drawCircle(ink2, 8.75f * k, center, style = Stroke(1.5f * k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * k, 2.5f * k))))
                // The question mark: an arc over a stem, then the dot.
                drawPath(
                    Path().apply {
                        moveTo(7.7f * k, 7.9f * k)
                        arcTo(Rect(p(7.7f, 5.5f), p(12.5f, 10.3f)), 180f, 200f, false)
                        lineTo(10f * k, 11.6f * k)
                        lineTo(10f * k, 12.1f * k)
                    },
                    ink, style = round,
                )
                drawCircle(ink, 1.1f * k, p(10f, 14.6f))
            }
        }
    }
}

/**
 * Beheer > Veiligheid (ADR 0046 sections 1.5 and 5): the intro, then five read-only items in a fixed order, each with a state badge
 * (none for the version) and its sentence. [serverUrl] is the address the app talks to (the Verbinding item). A failed read shows the
 * usual load error with a retry; a 403 shows `err.ADMIN_REQUIRED`. Never sends the user to a browser.
 */
@Composable
internal fun SecurityPage(admin: AdminStore, serverUrl: String, back: () -> Unit) {
    val lang = LocalLang.current
    val w = lang.security
    val state by admin.security.state.collectAsState()
    val today = remember { deviceToday() }
    val native = LocalNativeNav.current
    val uri = LocalUriHandler.current
    // One navigate call per guide, each with its own constant: SafariLinksLintTest reads them against the shell's `ExternalPages.hosts`.
    val openGuide: (SecurityGuide) -> Unit = { g ->
        if (native == null) uri.openUri(g.url)
        else when (g) {
            SecurityGuide.DISK -> native.navigate("safari", SECURITY_GUIDE_DISK_URL)
            SecurityGuide.HTTPS -> native.navigate("safari", SECURITY_GUIDE_HTTPS_URL)
            SecurityGuide.LOGIN_ROLE -> native.navigate("safari", SECURITY_GUIDE_LOGIN_ROLE_URL)
            SecurityGuide.BACKUP -> native.navigate("safari", SECURITY_GUIDE_BACKUP_URL)
            SecurityGuide.VERSION -> native.navigate("safari", SECURITY_GUIDE_VERSION_URL)
        }
    }
    LaunchedEffect(admin) { admin.security.reload() }
    Column(Modifier.fillMaxSize().testTag(SecurityTags.ROOT)) {
        SubBar(w["security.title"], back)
        Page(maxWidth = 580.dp) {
            when (val s = state) {
                is LoadState.Error ->
                    if (SecurityText.forbidden(s.error)) {
                        Text(lang.forms["err.ADMIN_REQUIRED"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.testTag(SecurityTags.ERROR).semantics { liveRegion = LiveRegionMode.Assertive })
                    } else {
                        Text(lang.plan["settings.loadError"], style = Gc.type.subhead, color = Gc.colors.ink, modifier = Modifier.testTag(SecurityTags.ERROR).semantics { liveRegion = LiveRegionMode.Assertive })
                        GcButton(lang.v4.retry, { admin.security.reload() }, kind = ActionKind.Secondary)
                    }
                is LoadState.Data -> {
                    GroupNote(w["security.intro"], modifier = Modifier.testTag(SecurityTags.INTRO))
                    // The intro and its disk guide, then the overview line, then the items (ADR 0046 section 5).
                    GcListSection { GuideLink(SecurityGuide.DISK, w[SecurityGuide.DISK.wordKey], openGuide) }
                    GroupNote(SecurityText.summary(SecurityText.verdict(s.value, serverUrl), lang), modifier = Modifier.testTag(SecurityTags.SUMMARY))
                    SecurityText.rows(s.value, serverUrl, lang, today).forEach { row ->
                        // Web parity (security.css): the state line under the title, an ACT card ringed in 2 px ink (drawn inside, nothing shifts).
                        val ring = if (SecurityText.ringed(row.state)) Modifier.border(2.dp, Gc.colors.ink, MaterialTheme.shapes.medium) else Modifier
                        // Flat sections (accessibility sizes) get the same inner room for every state, so the ring never touches the text.
                        val room = if (Gc.a11y.accessibilitySize) Modifier.padding(8.dp) else Modifier
                        GcListSection(ring.then(room)) {
                            GcListItem(row.title, modifier = Modifier.testTag(SecurityTags.ROW + row.item.name))
                            row.badge?.let { StateLine(row.state, it, Modifier.testTag(SecurityTags.STATE + row.item.name), markTag = SecurityTags.MARK + row.item.name) }
                            GcListNote(row.text, testTag = SecurityTags.NOTE + row.item.name)
                            row.guide?.let { GuideLink(it, w[it.wordKey], openGuide) }
                        }
                    }
                }
                // The other settings pages' loading state (Functies, Meldingen): static bands in the final layout, announced with the title.
                LoadState.Loading -> Box(Modifier.testTag(SecurityTags.LOADING)) { SkeletonPanels(w["security.title"], listOf(100, 120, 120, 120, 100)) }
            }
        }
    }
}

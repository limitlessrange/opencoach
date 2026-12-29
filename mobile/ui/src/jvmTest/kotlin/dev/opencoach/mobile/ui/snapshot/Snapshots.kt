package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.ui.App
import dev.opencoach.mobile.ui.screens.plan.PINNED_BAR_TAG
import dev.opencoach.mobile.ui.theme.PlatformA11y
import dev.opencoach.mobile.ui.theme.TextStyleKey
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.Surface
import java.io.File

/** One rendering: a window size in points, light or dark, and whether the text is at AX3. */
data class Variant(
    val name: String, val width: Int, val height: Int, val dark: Boolean = false, val ax3: Boolean = false, val ax5: Boolean = false, val large: Boolean = false,
    /** The largest normal Dynamic Type size (xxxLarge, below the accessibility sizes). */
    val xxxl: Boolean = false,
)

/**
 * The largest normal Dynamic Type size, xxxLarge, from Apple's table (body 17 to 23, subheadline 15 to 21, footnote 13 to 19, caption1 12 to 18,
 * caption2 11 to 17, largeTitle 34 to 40, title1 28 to 34, title2 22 to 28): not an accessibility size, so the layouts do not reflow.
 */
val XxxLarge = PlatformA11y(
    scale = { key ->
        when (key) {
            TextStyleKey.LargeTitle -> 40f / 34f
            TextStyleKey.Title1 -> 34f / 28f
            TextStyleKey.Title2 -> 28f / 22f
            TextStyleKey.Headline, TextStyleKey.Body -> 23f / 17f
            TextStyleKey.Subheadline -> 21f / 15f
            TextStyleKey.Footnote -> 19f / 13f
            TextStyleKey.Caption1 -> 18f / 12f
            TextStyleKey.Caption2 -> 17f / 11f
        }
    },
)

/**
 * The JVM snapshot harness: renders the real [App] (shell + screen, theme, Archivo fonts) with Skia on this machine,
 * no simulator and no Kotlin/Native link. Data comes from the stub fixtures of :shared (`gc.fixtures`, set by the
 * `snapshots` task) or, with `-Dgc.server=http://localhost:<port>`, live from a running stub stack.
 * Output: build/snapshots/<screen>/<variant>.png. Never real data: fixtures are stub captures, the server must be a stub.
 */
object Snapshots {
    /** iPhone 17 width (393 pt), iPad landscape (1180 × 820, the mock's size); "long" shows the whole page. */
    val DEFAULT: List<Variant> = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-long-light", 393, 2600),
        Variant("iphone-long-dark", 393, 2600, dark = true),
        Variant("iphone-long-ax3", 393, 4200, ax3 = true),
        Variant("ipad-light", 1180, 820),
        Variant("ipad-dark", 1180, 820, dark = true),
        Variant("ipad-long-light", 1180, 1500),
    )

    /** Points to pixels; 2 keeps the PNGs readable and small (the simulator renders at 3). */
    private const val SCALE = 2f

    /** The clock of the shots (ADR 0022 food.md 4.2: the slot default of today follows it): 12:00, so the default slot is Lunch. */
    private const val NOON = 12 * 60

    private val server: String? = System.getProperty("gc.server")?.takeIf { it.isNotBlank() }
    private val lang: String = System.getProperty("gc.lang") ?: "nl"
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")

    /**
     * Renders [tab] (a start tab key: today, days, workouts, insights, journal, settings, gallery) in every variant and
     * returns the written files.
     */
    /** Design v3 shots: the phone fold (393 × 852), whole pages on iPhone and iPad, light and dark. */
    val V3: List<Variant> = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-long-light", 393, 2400),
        Variant("iphone-long-dark", 393, 2400, dark = true),
        Variant("ipad-long-light", 1180, 1300),
        Variant("ipad-long-dark", 1180, 1300, dark = true),
    )

    /**
     * [status] names the /api/status fixture (a stub scenario: status, status-wait, status-evening, ...); [detail] is a
     * sub-page to open (`-initialDetail`: cijfers, presteren, herstel, slaap, heal:<part>); [lang] overrides gc.lang.
     */
    /** #90: while true, [render] draws under the native shell's seam with the domain switcher in the page. Set by [underShellSwitcher]. */
    @Volatile private var nativeShellSwitcher = false

    fun <T> underShellSwitcher(body: () -> T): T {
        nativeShellSwitcher = true
        try { return body() } finally { nativeShellSwitcher = false }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    internal fun render(
screen: String,
        tab: String,
        variants: List<Variant> = DEFAULT,
        status: String = "adr-t4-morning-healing",
        detail: String? = null,
        lang: String = this.lang,
        week: String? = null,
        /** A login state to start in (the login and checking screens); null = the app. */
        auth: dev.opencoach.mobile.state.AuthState? = null,
        /** ADR 0021: `path` -> JSON overrides of the week, weight, integrations, coach profile and message fixtures. */
        routes: Map<String, String> = emptyMap(),
        /** The date "today" means to the week screens (the fixture week 2026-W49 has its Tuesday as today). */
        today: String = "2026-12-01",
        /** Ask the session once (`GET /api/auth/session`, a `routes` override) so Account and the admin pages know the user. Needs `auth = AuthState.Ready`. */
        session: Boolean = false,
        /** ADR 0022: a scanner for the add flow (the JVM has none, so the scan button is hidden without one). */
        scanner: dev.opencoach.mobile.scan.BarcodeScanner? = null,
        /** ADR 0029: a camera and library for the photo buttons (a fake); null = none (only the library button, which does nothing). */
        photos: dev.opencoach.mobile.photo.PhotoPicker? = null,
        /** Capture only once this holds (a store answered); null = the default (the Eten day page waits for its day). Fails after 10 s. */
        ready: ((dev.opencoach.mobile.ui.AppHost) -> Boolean)? = null,
        /** ADR 0023: the phone's calendars (a fake); null = none (the section is not drawn). */
        deviceCalendars: dev.opencoach.mobile.calendar.DeviceCalendars? = null,
        /** ADR 0023: preferences to start with (the install id and the unticked set of a source that is ON). */
        prefs: Map<String, String> = emptyMap(),
        /** The device clock in minutes of the day (default 12:00); D75's copy row depends on it (07:40 = 460). */
        minute: Int = NOON,
        /** Runs on the host before the first frame (a sheet that reads a store once when it opens, e.g. the Gedaan entry); null = none. */
        prepare: ((dev.opencoach.mobile.ui.AppHost) -> Unit)? = null,
        /** Capture only once a node with this test tag is in the scene's semantics (a flow that must be on screen, not the tab behind it). Fails after 10 s. */
        onScreenTag: String? = null,
        /** ADR 0044 D10: no server stored (a fresh install): the login's server field is empty and shows its placeholder. */
        noServer: Boolean = false,
        /** `path` -> a gate: every answer of that path waits until the gate is completed (see [fixtureClient]; e.g. the demo's session read). */
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(),
        /** The server address the app stores (default `http://fixtures`; an https one is a connection the Veiligheid page counts as in order). */
        serverUrl: String? = null,
        /** Press Tab this many times before the shot (#217: the keyboard moves the focus, the part in focus shows its ring); 0 = none. */
        tabs: Int = 0,
        /** Press Tab until the selected tab of the bar has the focus, however many stops the page has (#295); fails after 80. */
        focusSelectedTab: Boolean = false,
        /** Scroll every page to its end before the shot. */
        toEnd: Boolean = false,
        /** Looks at the scene of the shot (after [toEnd]). */
        inspect: ((SnapshotScene) -> Unit)? = null,
    ): List<File> = variants.also { fresh(File(outDir, screen)) }.map { v ->
        // A day page whose scene never drew its answered store (seen about once in five runs of the AX food shots: the store says Data,
        // the composition still shows the skeleton for 10 s) is rendered again in a fresh scene, at most three times; never written.
        var attempt = 0
        var file: File? = null
        while (file == null) {
            attempt++
            file = try {
                renderOnce(screen, tab, v, status, detail, lang, week, auth, routes, today, session, scanner, ready, deviceCalendars, prefs, photos, minute, prepare, onScreenTag, noServer, gates, serverUrl, tabs, focusSelectedTab, toEnd, inspect)
            } catch (e: NotDrawn) {
                if (attempt >= 3) throw IllegalStateException(e.message, e)
                null
            }
        }
        file
    }

    private class NotDrawn(message: String) : Exception(message)

    private val cleared = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * The first time a run draws into [dir], the pictures (and overlap lists) an earlier run left there are deleted, all of them, before the first
     * is drawn: a test that fails leaves no old picture behind to be judged as today's (#331). Every renderer of pictures calls it.
     */
    internal fun fresh(dir: File) {
        if (!cleared.add(dir.absolutePath)) return
        dir.listFiles()?.filter { it.isFile && (it.name.endsWith(".png") || it.name.endsWith(".overlaps.txt")) }?.forEach { it.delete() }
    }

    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    private fun renderOnce(
        screen: String, tab: String, v: Variant, status: String, detail: String?, lang: String, week: String?,
        auth: dev.opencoach.mobile.state.AuthState?, routes: Map<String, String>, today: String, session: Boolean,
        scanner: dev.opencoach.mobile.scan.BarcodeScanner?, ready: ((dev.opencoach.mobile.ui.AppHost) -> Boolean)?,
        deviceCalendars: dev.opencoach.mobile.calendar.DeviceCalendars? = null, prefs: Map<String, String> = emptyMap(),
        photos: dev.opencoach.mobile.photo.PhotoPicker? = null, minute: Int = NOON,
        prepare: ((dev.opencoach.mobile.ui.AppHost) -> Unit)? = null, onScreenTag: String? = null, noServer: Boolean = false,
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(), serverUrl: String? = null, tabs: Int = 0,
        focusSelectedTab: Boolean = false, toEnd: Boolean = false, inspect: ((SnapshotScene) -> Unit)? = null,
    ): File {
        // Screenshot runs: no entrance motion (design v4 D17).
        dev.opencoach.mobile.ui.screens.today.EntranceMemory.enabled = false
        val settings = AppSettings(
            InMemoryStore(
                (if (noServer) emptyMap() else mapOf(AppSettings.SERVER_URL to (server ?: serverUrl ?: "http://fixtures"))) + mapOf(AppSettings.INITIAL_TAB to tab, AppSettings.LANG to lang) +
                    (detail?.let { mapOf(AppSettings.INITIAL_DETAIL to it) } ?: emptyMap()) + prefs,
            ),
        )
        val api = server?.let { OpenCoachApi(it, HttpClient(CIO)) } ?: OpenCoachApi("http://fixtures", fixtureClient(status, week = week, routes = routes, gates = gates))
        // Design pass S10: a page whose data must be on screen is captured once its store has answered (not judged by PNG bytes, which
        // let `food-fix/ax-day` through as its loading skeleton). The Eten day page waits for its day by default.
        val dayPage = (detail ?: tab).substringBefore('!').substringBefore(':') == "food" && (detail != null || tab == "food")
        val waitFor: ((dev.opencoach.mobile.ui.AppHost) -> Boolean)? = ready ?: if (dayPage) ({ h -> h.stores.food.day.state.value !is dev.opencoach.mobile.state.LoadState.Loading }) else if (onScreenTag != null) ({ _ -> true }) else null
        // A host outside the composition when the shot needs a login state, a scanner or a store to wait for.
        // Its stores run on Default, not Unconfined, when it is only there to be waited on (an Unconfined loader resumes on Ktor's thread).
        val dispatcher = if (auth == null && scanner == null) kotlinx.coroutines.Dispatchers.Default else kotlinx.coroutines.Dispatchers.Unconfined
        val host = if (auth != null || scanner != null || waitFor != null || deviceCalendars != null || photos != null || prepare != null) dev.opencoach.mobile.ui.AppHost(settings, { api }, kotlinx.coroutines.CoroutineScope(dispatcher), initialAuth = auth, todayDate = { today }, minuteOfDay = { minute })
            // Snapshots show the final state of the login's entry animation (docs/design/brand/login.md): it has "already played".
            .also { h -> h.authIntro.finish() }
            .also { h -> scanner?.let { s -> h.scanner.target = s }; photos?.let { p -> h.photos.target = p }; deviceCalendars?.let { d -> h.deviceCalendars.target = d }; if (session) h.auth.start(); prepare?.invoke(h) } else null
        val scene = SnapshotScene((v.width * SCALE).toInt(), (v.height * SCALE).toInt(), Density(SCALE)) {
            // #90: the shell seam the UI tests use: under the native shell, with the domain switcher in the page (the page draws its own, no Compose back sign).
            androidx.compose.runtime.CompositionLocalProvider(
                *(if (nativeShellSwitcher) arrayOf(
                    dev.opencoach.mobile.ui.LocalNativeNav provides dev.opencoach.mobile.ui.NativeNav({ _, _ -> }, {}),
                    dev.opencoach.mobile.ui.LocalDomainSwitcherInPage provides true,
                ) else emptyArray()),
            ) {
                App(settings, apiFor = { api }, host = host, darkOverride = v.dark, a11yOverride = if (v.ax5) PlatformA11y.Ax5 else if (v.ax3) PlatformA11y.Ax3 else if (v.xxxl) XxxLarge else null, todayDate = { today }, minuteOfDay = { minute }, largeTextOverride = if (v.large) true else null)
            }
        }
        try {
            // Let the loaders answer and the fonts load: render frames until the time is up.
            val settleMs = if (server != null) 4000L else (System.getProperty("gc.settle")?.toLongOrNull() ?: 1500L)
            val start = System.nanoTime()
            while ((System.nanoTime() - start) / 1_000_000 < settleMs) {
                scene.render(System.nanoTime() - start)
                Thread.sleep(50)
            }
            if (host != null && waitFor != null) {
                // The store has answered AND the screen drew it (no loading skeleton left in the composition's semantics).
                val done = { waitFor(host) && !(dayPage && skeletonOnScreen(scene)) && (onScreenTag == null || tagOnScreen(scene, onScreenTag)) }
                val extra = System.nanoTime()
                while (!done() && (System.nanoTime() - extra) / 1_000_000 < 10_000) {
                    scene.render(System.nanoTime() - start)
                    Thread.sleep(50)
                }
                if (!done()) throw NotDrawn("$screen/${v.name}: the store never answered or the screen still shows its loading skeleton")
                // Frames for another 600 ms: the answered state is composed, laid out and drawn (a tall AX frame takes long to render).
                val answered = System.nanoTime()
                while ((System.nanoTime() - answered) / 1_000_000 < 600) { scene.render(System.nanoTime() - start); Thread.sleep(50) }
            }
            fun pressTab() {
                scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Tab, androidx.compose.ui.input.key.KeyEventType.KeyDown))
                scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Tab, androidx.compose.ui.input.key.KeyEventType.KeyUp))
                repeat(4) { scene.render(System.nanoTime() - start); Thread.sleep(50) }
            }
            repeat(tabs) { pressTab() }
            if (focusSelectedTab) {
                var stops = 0
                while (!selectedTabInFocus(scene)) {
                    check(stops++ < 80) { "$screen/${v.name}: the keyboard never reached the selected tab" }
                    pressTab()
                }
            }
            if (toEnd) {
                scene.semanticsOwners.forEach { scrollToEnd(it.unmergedRootSemanticsNode) }
                repeat(12) { scene.render(System.nanoTime() - start); Thread.sleep(50) }
            }
            inspect?.invoke(scene)
            val image = scene.render(System.nanoTime() - start)
            val png = image.encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed for $screen/${v.name}")
            // Retro 032 addendum: texts drawn on top of each other go to <shot>.overlaps.txt next to the PNG (none: no file).
            val overlaps = File(outDir, "$screen/${v.name}.overlaps.txt")
            val found = textOverlaps(scene)
            if (found.isEmpty()) overlaps.delete() else overlaps.apply { parentFile.mkdirs(); writeText(found.joinToString("\n", postfix = "\n")) }
            val written = File(outDir, "$screen/${v.name}.png").apply { parentFile.mkdirs(); writeBytes(png) }
            // #234: a screen is a phone's 852 points, an iPad's 820.
            val screenHigh = ((if (v.width >= 700) 820 else 852) * SCALE).toInt()
            SnapshotParts.write(written.parentFile, v.name, image, screenHigh, (SnapshotParts.OVERLAP * SCALE).toInt())
            return written
        } finally {
            scene.close()
        }
    }

    private fun scrollToEnd(n: androidx.compose.ui.semantics.SemanticsNode) {
        if (n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange) != null) {
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.ScrollBy)?.action?.invoke(0f, 1_000_000f)
        }
        n.children.forEach(::scrollToEnd)
    }

    /**
     * Pairs of drawn text lines that overlap by at least 4 dp both ways (the owner's pending-night hero, 2026-12-09). A line's box is
     * its laid-out glyph extent (not the text node's box, which a centred label fills far wider), clipped to the node's visible
     * bounds. Left out: the dock's tab labels (the page scrolls under the floating dock by design), text under a later full-screen
     * node (a flow such as the energy check-in covers the page in the same owner) and the part of a page's text that lies under a later pinned
     * bar at the bottom or the top ([PINNED_BAR_TAG], #158). One line per pair: "A" [l,t,r,b dp] x "B" [...].
     */
    internal fun textOverlaps(scene: SnapshotScene): List<String> {
        // Per semantics owner: a sheet or popup has its own owner and its own coordinates, so texts are compared within one owner only.
        data class Box(val l: Float, val t: Float, val r: Float, val b: Float)
        data class T(val text: String, val order: Int, val lines: List<Box>, val bar: Int?)
        data class Bar(val order: Int, val top: Float, val bottom: Float, val atTop: Boolean)
        return scene.semanticsOwners.flatMap { owner ->
        val root = owner.unmergedRootSemanticsNode
        val rootArea = root.boundsInRoot.width * root.boundsInRoot.height
        val texts = mutableListOf<T>()
        // Full-screen nodes (≥ 90 % of the owner) by drawing order (pre-order: a node after a text is never its ancestor).
        val covers = mutableListOf<Int>()
        val bars = mutableListOf<Bar>()
        var order = 0
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode, inTab: Boolean, inBar: Int?) {
            val here = order++
            val bounds = n.boundsInRoot
            val pinned = n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) == PINNED_BAR_TAG
            if (pinned) bars += Bar(here, bounds.top / SCALE, bounds.bottom / SCALE, atTop = bounds.center.y < root.boundsInRoot.center.y)
            val bar = if (pinned) here else inBar
            if (rootArea > 0f && n !== root && bounds.width * bounds.height >= 0.9f * rootArea) covers += here
            val tab = inTab || n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Tab
            val text = n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString(" ") { it.text }?.replace('\n', ' ')?.trim()
            if (!tab && !text.isNullOrEmpty() && bounds.width > 0f && bounds.height > 0f) {
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                val at = n.positionInRoot
                val lines = layouts.firstOrNull()?.let { layout ->
                    (0 until layout.lineCount).map { i ->
                        Box(at.x + layout.getLineLeft(i), at.y + layout.getLineTop(i), at.x + layout.getLineRight(i), at.y + layout.getLineBottom(i))
                    }
                } ?: listOf(Box(bounds.left, bounds.top, bounds.right, bounds.bottom))
                val visible = lines.mapNotNull { b ->
                    Box(maxOf(b.l, bounds.left), maxOf(b.t, bounds.top), minOf(b.r, bounds.right), minOf(b.b, bounds.bottom))
                        .takeIf { it.r > it.l && it.b > it.t }
                        ?.let { Box(it.l / SCALE, it.t / SCALE, it.r / SCALE, it.b / SCALE) }
                }
                if (visible.isNotEmpty()) texts += T(text, here, visible, bar)
            }
            n.children.forEach { walk(it, tab, bar) }
        }
        walk(root, false, null)
        // A text is hidden when a full-screen node is drawn after it; a page's line ends where a pinned bar drawn after it begins.
        val shown = texts.filter { t -> covers.none { it > t.order } }.map { t ->
            val over = bars.filter { it.order > t.order && it.order != t.bar }
            if (over.isEmpty()) t else t.copy(lines = t.lines.mapNotNull { line ->
                over.fold(line) { l, b -> if (b.atTop) l.copy(t = maxOf(l.t, b.bottom)) else l.copy(b = minOf(l.b, b.top)) }.takeIf { it.b > it.t }
            })
        }
        fun box(b: Box) = "[%.0f,%.0f,%.0f,%.0f]".format(b.l, b.t, b.r, b.b)
        val out = mutableListOf<String>()
        for (i in shown.indices) for (j in i + 1 until shown.size) {
            val a = shown[i]; val b = shown[j]
            val hit = a.lines.firstNotNullOfOrNull { la ->
                b.lines.firstOrNull { lb -> minOf(la.r, lb.r) - maxOf(la.l, lb.l) >= 4f && minOf(la.b, lb.b) - maxOf(la.t, lb.t) >= 4f }?.let { la to it }
            }
            if (hit != null) out += "\"${a.text.take(60)}\" ${box(hit.first)} x \"${b.text.take(60)}\" ${box(hit.second)}"
        }
        out
        }
    }

    /** True while a node with this test tag is in the scene's semantics tree (merged or not). */
    private fun tagOnScreen(scene: SnapshotScene, tag: String): Boolean {
        fun has(n: androidx.compose.ui.semantics.SemanticsNode): Boolean =
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) == tag || n.children.any(::has)
        return scene.semanticsOwners.any { has(it.unmergedRootSemanticsNode) }
    }

    /** True while the selected tab of the bar has the keyboard focus. */
    private fun selectedTabInFocus(scene: SnapshotScene): Boolean {
        fun has(n: androidx.compose.ui.semantics.SemanticsNode): Boolean =
            (n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Tab &&
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Selected) == true &&
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true) || n.children.any(::has)
        return scene.semanticsOwners.any { has(it.unmergedRootSemanticsNode) }
    }

    /** True while the Eten day page's loading skeleton is in the scene's semantics tree. */
    private fun skeletonOnScreen(scene: SnapshotScene): Boolean {
        fun has(n: androidx.compose.ui.semantics.SemanticsNode): Boolean =
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) == dev.opencoach.mobile.ui.screens.food.FOOD_DAY_SKELETON || n.children.any(::has)
        return scene.semanticsOwners.any { has(it.unmergedRootSemanticsNode) }
    }

    /** `GET /api/body/suggestions/{part}` cut from the ADR 0016 list fixture: the part's spot (or none) and its held weights. */
    private fun partSuggestions(part: String): String {
        val root = Json.parseToJsonElement(File(fixtures, "adr-body-suggestions.json").readText()).jsonObject
        fun isPart(e: JsonElement) = e.jsonObject["part"]?.jsonPrimitive?.content == part
        val spot = root.getValue("spots").jsonArray.firstOrNull(::isPart)
        val held = root.getValue("held").jsonArray.filter(::isPart)
        return JsonObject(
            mapOf("part" to JsonPrimitive(part), "open" to JsonPrimitive(spot != null), "spot" to (spot ?: JsonNull), "held" to JsonArray(held)),
        ).toString()
    }

    /** A plain stand-in for an exercise photo (a stick figure, two frames): never a real picture. */
    private fun syntheticPhoto(frame: Int): ByteArray {
        val surface = Surface.makeRasterN32Premul(400, 300)
        val canvas = surface.canvas
        canvas.clear(0xFFE4E1DC.toInt())
        val ink = Paint().apply { color = 0xFF4A4640.toInt(); isAntiAlias = true; strokeWidth = 9f; strokeCap = PaintStrokeCap.ROUND }
        val lean = if (frame == 0) 0f else 70f
        canvas.drawCircle(190f + lean, 70f + lean / 3, 26f, ink)
        canvas.drawLine(190f + lean, 96f + lean / 3, 190f, 190f, ink)
        canvas.drawLine(190f, 190f, 130f, 260f, ink)
        canvas.drawLine(190f, 190f, 250f, 260f, ink)
        canvas.drawLine(190f + lean / 2, 130f + lean / 6, 140f + lean, 170f + lean / 2, ink)
        return surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed for the stand-in photo")
    }

    /** Serves the stub fixtures by path; a write answers with the matching GET fixture. */
    /**
     * ADR 0020: the story fixture [status] with `performing.week` and `weeks[].fitness` taken from the ADR 0020 fixture
     * [weekFixture] (D27: the fold test copies the early-watch week into the `status` story).
     */
    internal fun withWeek(status: String, weekFixture: String): String {
        val base = Json.parseToJsonElement(status).jsonObject
        val donor = Json.parseToJsonElement(File(fixtures, "$weekFixture.json").readText()).jsonObject
        val performing = base.getValue("performing").jsonObject + ("week" to donor.getValue("performing").jsonObject.getValue("week"))
        val donorWeeks = donor.getValue("weeks").jsonArray
        val weeks = base["weeks"]?.jsonArray?.let { own ->
            JsonArray(own.mapIndexed { i, w ->
                val fitness = donorWeeks.getOrNull(donorWeeks.size - own.size + i)?.jsonObject?.get("fitness") ?: JsonNull
                JsonObject(w.jsonObject + ("fitness" to fitness))
            })
        }
        return JsonObject(base + ("performing" to JsonObject(performing)) + (weeks?.let { mapOf("weeks" to it) } ?: emptyMap())).toString()
    }

    internal fun fixtureClient(
        status: String,
        strength: String = "adr-strength-overview",
        spotEpisodes: Boolean = false,
        week: String? = null,
        seen: MutableList<String>? = null,
        /** ADR 0021: `path` (GET) -> JSON that replaces the plan fixture of that path. */
        routes: Map<String, String> = emptyMap(),
        /** Every write as `METHOD path body` (the JSON the app sent), for the tests that check a payload. */
        writes: MutableList<String>? = null,
        /**
         * `path` -> a gate: EVERY request to that path waits until the gate is completed, the first GET too. `path?query` holds only that GET, and
         * `METHOD path` one write AFTER it was noted in [writes], so a test can wait until it left and then let the server answer; `HANG` never does.
         */
        gates: Map<String, kotlinx.coroutines.CompletableDeferred<Unit>> = emptyMap(),
    ): HttpClient = HttpClient(MockEngine { req ->
        val path = req.url.encodedPath
        gates[path]?.await()
        if (req.method == HttpMethod.Get) gates["$path?${req.url.encodedQuery}"]?.await()
        seen?.let { synchronized(it) { it += path } }
        if (req.method != HttpMethod.Get) {
            writes?.let { synchronized(it) { it += "${req.method.value} $path ${(req.body as? io.ktor.http.content.TextContent)?.text.orEmpty()}" } }
            gates["${req.method.value} $path"]?.await()
        }
        val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
        // A POST a test gives an answer for (`routes["POST <path>"]`, e.g. the model list of ADR 0021 R34); a status prefix "NNN " sets the status.
        if (req.method == HttpMethod.Post && path == "/api/food/estimate" && routes["POST $path"] == null) {
            return@MockEngine respond(File(fixtures, "food-estimate.json").readText(), HttpStatusCode.OK, jsonHeaders)
        }
        // Any write a test names (`routes["PUT /api/coach/profile"]`), POST included.
        if (req.method != HttpMethod.Get) {
            routes["${req.method.value} $path"]?.let { raw ->
                if (raw == "HANG") kotlinx.coroutines.awaitCancellation()
                // "NETWORK": the write never reaches the server (ADR 0033 O4: a switch that fails on the network).
                if (raw == "NETWORK") throw IllegalStateException("offline")
                val code = Regex("^(\\d{3}) ").find(raw)
                return@MockEngine respond(raw.removePrefix(code?.value.orEmpty()), HttpStatusCode.fromValue(code?.groupValues?.get(1)?.toInt() ?: 200), jsonHeaders)
            }
        }
        // ADR 0021 week planner and coach: the plan fixtures (synthetic), or the state a test asks for.
        if (req.method == HttpMethod.Get) {
            val planFixture = when (path) {
                "/api/week" -> "plan-week-accepted"
                "/api/weight" -> "plan-weight"
                "/api/integrations" -> "plan-integrations"
                "/api/coach/profile" -> "plan-profile"
                "/api/coach/messages" -> "plan-messages"
                "/api/coach/connection" -> "plan-connection"
                // ADR 0026: the workout builder (the contract's own example: the answer of GET one, the list, the focus list).
                "/api/workouts/templates" -> "adr26-workout-templates"
                "/api/workouts/templates/1" -> "adr26-workout-template"
                "/api/coach/focus" -> "adr26-coach-focus"
                "/api/setup" -> "plan-setup"
                // ADR 0031: Instellingen › Meldingen (the contract's shape: two devices, one on).
                "/api/notifications/settings" -> "notify-settings"
                "/api/notifications/devices" -> "notify-devices"
                // ADR 0033 (A13): the switches of a person with everything on (the contract's own example); a test or shot that wants another state routes it.
                "/api/functions" -> "adr33-functions-all-on"
                // ADR 0022: the food screens (a day other than today is the "yesterday" fixture; the 8-digit code ending 102 has no calories).
                "/api/food" -> if (req.url.parameters["date"] != null) "food-past" else "food-day"
                "/api/food/target/history" -> "food-history"
                // ADR 0022 F28: the person's own products (three, one with alcohol).
                "/api/food/own-products" -> "own-products"
                "/api/food/recent" -> "food-recent"
                "/api/food/portions" -> "food-portions"
                "/api/food/recipes" -> "food-recipes"
                "/api/food/products" -> "food-products"
                else -> if (path.startsWith("/api/food/products/barcode/")) (if (path.endsWith("102")) "food-barcode-nokcal" else "food-barcode") else null
            }
            val text = routes["$path?${req.url.encodedQuery}"] ?: routes[path] ?: planFixture?.let { File(fixtures, "$it.json").readText() }
            // "HANG": a GET that never answers (the product step's loading state).
            if (text == "HANG") kotlinx.coroutines.awaitCancellation()
            if (text != null) {
                // A `routes` value "NNN {json}" answers with that status (an error code of the food flow).
                val code = Regex("^(\\d{3}) ").find(text)
                return@MockEngine respond(text.removePrefix(code?.value.orEmpty()), HttpStatusCode.fromValue(code?.groupValues?.get(1)?.toInt() ?: 200), jsonHeaders)
            }
        }
        // ADR 0016: photos are synthetic pictures, the spot and exercise answers are cut from the ADR fixtures.
        if (path.startsWith("/api/exercises/") && path.contains("/photos/")) {
            return@MockEngine respond(syntheticPhoto(path.substringAfterLast('/').toIntOrNull() ?: 0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
        }
        if (path.startsWith("/api/body/suggestions/") || (path.endsWith("/done") && path.startsWith("/api/exercises/"))) {
            val part = if (path.endsWith("/done")) req.url.parameters["part"] ?: "lower-back" else path.substringAfterLast('/')
            return@MockEngine respond(partSuggestions(part), HttpStatusCode.OK, jsonHeaders)
        }
        if (path.startsWith("/api/exercises/")) {
            return@MockEngine respond(File(fixtures, "adr-body-exercise.json").readText(), HttpStatusCode.OK, jsonHeaders)
        }
        if (path == "/api/body/suggestions") {
            return@MockEngine respond(File(fixtures, "adr-body-suggestions.json").readText(), HttpStatusCode.OK, jsonHeaders)
        }
        if (spotEpisodes && path.startsWith("/api/healing/")) {
            val part = path.substringAfterLast('/')
            return@MockEngine respond(File(fixtures, "adr-healing-gastrocnemius-right.json").readText().replace("gastrocnemius-right", part), HttpStatusCode.OK, jsonHeaders)
        }
        val name = when {
            path == "/api/status" -> status
            path == "/api/healing/gastrocnemius-right" -> "adr-healing-gastrocnemius-right"
            path.startsWith("/api/healing/") -> "adr-healing-no-episode"
            path == "/api/home" -> "home"
            path == "/api/dashboard" -> if (req.url.parameters["date"] == null) "dashboard" else "dashboard-past"
            path == "/api/insights" -> "insights"
            path.startsWith("/api/journal") -> "journal"
            path.startsWith("/api/checkin") -> "checkin"
            path.startsWith("/api/body") -> "body-put"
            path == "/api/strength" || path.startsWith("/api/strength/advice/") -> strength
            path.startsWith("/api/strength/exercises/") -> "adr-strength-exercise"
            path == "/api/workouts" -> "workouts"
            path.startsWith("/api/workouts/") -> "workout-detail"
            path == "/api/sync/status" -> "sync-status"
            path == "/api/garmin/connection" -> "garmin-connection"
            path == "/api/history" -> "history-${req.url.parameters["days"]}".takeIf { File(fixtures, "$it.json").exists() } ?: "history-adr"
            else -> null
        }
        val file = name?.let { File(fixtures, "$it.json") }?.takeIf { it.exists() }
        if (file == null || (req.method != HttpMethod.Get && name == "checkin")) {
            respond("""{"code":"NOT_IN_FIXTURES"}""", HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json"))
        } else {
            val text = file.readText().let { if (week != null && path == "/api/status") withWeek(it, week) else it }
            respond(text, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
    })
}

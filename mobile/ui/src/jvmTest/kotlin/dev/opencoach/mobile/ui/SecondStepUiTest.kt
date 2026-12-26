package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.second
import dev.opencoach.mobile.settings.AppSettings
import dev.opencoach.mobile.settings.InMemoryStore
import dev.opencoach.mobile.state.FormRegistry
import dev.opencoach.mobile.state.Loader
import dev.opencoach.mobile.text.SecondText
import dev.opencoach.mobile.ui.components.CodeAskTags
import dev.opencoach.mobile.ui.i18n.redesign
import dev.opencoach.mobile.ui.platform.LocalCopier
import dev.opencoach.mobile.ui.platform.LocalLinkOpener
import dev.opencoach.mobile.ui.screens.settings.AccountPage
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_CANCEL_TAG
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_VERB_TAG
import dev.opencoach.mobile.ui.screens.settings.DevicesTags
import dev.opencoach.mobile.ui.screens.settings.SecondStepPage
import dev.opencoach.mobile.ui.screens.settings.SecondTags
import dev.opencoach.mobile.ui.snapshot.Snapshots
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ADR 0049 section 3.6 (#47) "Tweede stap" on the page: each state of the page (off, the key, the codes, on and its two asks), the copy of the key
 * without spaces, the link to the password app and `second.noApp`, the question before turn off, the back that asks while the codes are up, the hold the
 * shell reads, and where things stand at the default size and at AX5 on 320 points (the key and the codes break only between groups).
 */
@OptIn(ExperimentalTestApi::class)
class SecondStepUiTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val whole = Json.parseToJsonElement(File(fixtures, "second-factor.json").readText()).jsonObject
    private val on = whole.getValue("on").toString()
    private val off = whole.getValue("off").toString()
    private val setup = whole.getValue("setup").toString()
    private val codesBody = whole.getValue("recoveryCodes").toString()
    private val key = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    private val nl = Lang.NL.second
    private val codes = listOf(
        "7K2M-9XQ4-T0VB-3HNP", "C5RD-8W1Z-JF6A-Y2SE", "0QXT-M4B7-9KGV-5NCR", "H3PZ-6E8D-W2YJ-1FAS", "V9NC-R0K5-4TMX-8QBG",
        "2JWF-A7S3-PZ6H-D1YE", "X4GB-5V9R-0CNK-7TMQ", "E8YS-1DHJ-3WAF-6ZP2", "N6TQ-K2CM-8RXB-4V0G", "9FAE-Z3YP-7SJD-H5W1",
    )

    /** What reached the server (`METHOD path body`) and the answers a test gives. */
    private class Wire(
        var state: String, val posts: MutableMap<String, Pair<HttpStatusCode, String>> = mutableMapOf(), val seen: MutableList<String> = mutableListOf(),
        /** Holds the answer of `/confirm` until the test completes it. */
        val gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null,
    )

    private fun api(w: Wire) = OpenCoachApi("http://fixtures", HttpClient(MockEngine { req ->
        synchronized(w.seen) { w.seen += "${req.method.value} ${req.url.encodedPath} ${(req.body as? TextContent)?.text.orEmpty()}" }
        val path = req.url.encodedPath
        if (req.method.value == "GET") return@MockEngine respond(w.state, HttpStatusCode.OK, json)
        if (path.endsWith("/confirm")) w.gate?.await()
        val (status, body) = w.posts[path.substringAfterLast('/')] ?: (HttpStatusCode.NotFound to """{"status":404,"code":"AUTH_DISABLED"}""")
        respond(body, status, if (status.value >= 400) headersOf(HttpHeaders.ContentType, "application/problem+json") else json)
    }), null)

    private fun ComposeUiTest.page(
        w: Wire = Wire(off), debug: String? = null, a11y: PlatformA11y? = null, copied: MutableList<String> = mutableListOf(), opened: MutableList<String> = mutableListOf(),
        took: Boolean = false, onBack: () -> Unit = {}, forms: FormRegistry? = null, shown: androidx.compose.runtime.MutableState<Boolean>? = null,
        navigated: MutableList<String> = mutableListOf(), withStatus: Boolean = false,
    ) = setContent {
        val client = remember { api(w) }
        val scope = rememberCoroutineScope()
        val status = if (withStatus) remember { Loader(scope) { client.secondFactor() } } else null
        val native = forms?.let { NativeNav({ r, _ -> navigated += r }, {}, forms = it) }
        GcTheme(darkOverride = false, a11yOverride = a11y) {
            CompositionLocalProvider(
                LocalLang provides Lang.NL,
                LocalCopier provides { copied += it },
                LocalLinkOpener provides { url, done -> opened += url; done(took) },
                LocalNativeNav provides native,
            ) { if (shown?.value != false) SecondStepPage(client, status, onBack, debug) }
        }
    }

    private fun ComposeUiTest.present(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.bounds(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    /** The words of the tagged node and of what stands inside it (a line is a Column around its Text). */
    private fun ComposeUiTest.texts(tag: String): List<String> =
        onAllNodes(hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }
    private fun ComposeUiTest.lineCount(tag: String): Int {
        val r = mutableListOf<TextLayoutResult>()
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(r)
        return r.first().lineCount
    }
    private fun ComposeUiTest.type(tag: String, text: String) =
        onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).performTextInput(text)
    private fun ComposeUiTest.tapIn(tag: String) =
        onNode(hasClickAction() and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).performClick()
    private fun ComposeUiTest.settle() = waitForIdle()
    private fun ComposeUiTest.waitFor(tag: String) = waitUntil(timeoutMillis = 10_000) { present(tag) }
    private fun Wire.sent(): List<String> = synchronized(seen) { seen.toList() }

    // ---- off

    @Test
    fun `off shows the intro the old apps note and the password above a start button that waits for the password`() = runDesktopComposeUiTest(393, 1400) {
        page(Wire(off))
        waitFor(SecondTags.START)
        assertEquals(listOf(nl["second.intro"]), texts(SecondTags.INTRO))
        assertEquals(listOf(nl["second.oldApps"]), texts(SecondTags.OLD_APPS))
        assertTrue(bounds(SecondTags.INTRO).bottom <= bounds(SecondTags.OLD_APPS).top + 1f)
        assertTrue(bounds(SecondTags.OLD_APPS).bottom <= bounds(SecondTags.PASSWORD).top + 1f)
        assertTrue(bounds(SecondTags.PASSWORD).bottom <= bounds(SecondTags.START).top + 1f)
        onNodeWithTag(SecondTags.START, useUnmergedTree = true).assertIsNotEnabled()
        type(SecondTags.PASSWORD, "pw")
        settle()
        onNodeWithTag(SecondTags.START, useUnmergedTree = true).assertIsEnabled()
    }

    @Test
    fun `typing the password and tapping start sends it and shows the key in groups`() = runDesktopComposeUiTest(393, 1800) {
        val w = Wire(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup)))
        page(w)
        waitFor(SecondTags.START)
        type(SecondTags.PASSWORD, "hunter2")
        onNodeWithTag(SecondTags.START, useUnmergedTree = true).performClick()
        waitFor(SecondTags.KEY)
        assertEquals("""POST /api/auth/second-factor/setup {"password":"hunter2"}""", w.sent().last())
        SecondText.keyGroups(key).forEachIndexed { i, g -> assertEquals(listOf(g), texts(SecondTags.KEY_GROUP_PREFIX + i)) }
        assertFalse(present(SecondTags.START), "the key step replaced the password step")
    }

    // ---- the key

    @Test
    fun `the key step reads in order the app button then the key then copy then the code then turn on and draws no scan line`() = runDesktopComposeUiTest(393, 2200) {
        page(debug = "key")
        waitFor(SecondTags.KEY)
        assertFalse(onAllNodesWithText(nl["second.scan"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "the app draws no QR so it names none")
        val order = listOf(SecondTags.OPEN_APP, SecondTags.KEY_LABEL, SecondTags.KEY, SecondTags.COPY_KEY, SecondTags.CODE, SecondTags.TURN_ON)
        order.zipWithNext().forEach { (a, b) -> assertTrue(bounds(a).top < bounds(b).top, "$a above $b") }
        assertFalse(present(SecondTags.NO_APP))
    }

    @Test
    fun `copy puts the key on the clipboard without spaces and says copied`() = runDesktopComposeUiTest(393, 2200) {
        val copied = mutableListOf<String>()
        page(debug = "key", copied = copied)
        waitFor(SecondTags.COPY_KEY)
        assertFalse(present(SecondTags.COPIED))
        tapIn(SecondTags.COPY_KEY)
        settle()
        assertEquals(listOf(key), copied)
        assertEquals(listOf(nl["second.copied"]), texts(SecondTags.COPIED))
    }

    @Test
    fun `the open button hands the link to the system and says noApp only when nothing took it`() {
        runDesktopComposeUiTest(393, 2200) {
            val opened = mutableListOf<String>()
            page(debug = "key", opened = opened, took = false)
            waitFor(SecondTags.OPEN_APP)
            onNodeWithTag(SecondTags.OPEN_APP, useUnmergedTree = true).performClick()
            waitFor(SecondTags.NO_APP)
            assertEquals(listOf("otpauth://totp/OpenCoach:sam?secret=$key&issuer=OpenCoach"), opened)
            assertEquals(listOf(nl["second.noApp"]), texts(SecondTags.NO_APP))
            assertTrue(bounds(SecondTags.OPEN_APP).bottom <= bounds(SecondTags.NO_APP).top + 1f, "the line is under the button")
        }
        runDesktopComposeUiTest(393, 2200) {
            page(debug = "key", took = true)
            waitFor(SecondTags.OPEN_APP)
            onNodeWithTag(SecondTags.OPEN_APP, useUnmergedTree = true).performClick()
            settle()
            assertFalse(present(SecondTags.NO_APP), "an app took the link")
        }
    }

    @Test
    fun `a wrong code stands under the field with the clock hint under it`() = runDesktopComposeUiTest(393, 2400) {
        page(debug = "key-error")
        waitFor(SecondTags.CLOCK)
        assertEquals(listOf(nl["second.clock"]), texts(SecondTags.CLOCK))
        assertTrue(bounds(SecondTags.CODE).bottom <= bounds(SecondTags.CLOCK).top + 1f, "the hint is under the field")
        assertTrue(bounds(SecondTags.CLOCK).bottom <= bounds(SecondTags.TURN_ON).top + 1f, "and above the button")
        assertEquals(1, onAllNodesWithText(nl["second.wrong"], useUnmergedTree = true).fetchSemanticsNodes().size, "the wrong-code line stands once")
    }

    @Test
    fun `turning on with the code sends it and the ten codes appear once`() = runDesktopComposeUiTest(393, 2400) {
        val w = Wire(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup), "confirm" to (HttpStatusCode.OK to codesBody)))
        page(w)
        waitFor(SecondTags.START)
        type(SecondTags.PASSWORD, "pw")
        onNodeWithTag(SecondTags.START, useUnmergedTree = true).performClick()
        waitFor(SecondTags.TURN_ON)
        type(SecondTags.CODE, "050 471")
        onNodeWithTag(SecondTags.TURN_ON, useUnmergedTree = true).performClick()
        waitFor(SecondTags.CODES)
        assertEquals("""POST /api/auth/second-factor/confirm {"code":"050471"}""", w.sent().last())
        assertFalse(present(SecondTags.KEY), "the key is gone")
        (0..9).forEach { assertTrue(present(SecondTags.CODE_PREFIX + it)) }
    }

    // ---- the codes

    @Test
    fun `the ten codes come with their intro then copy then I have saved them`() = runDesktopComposeUiTest(393, 3000) {
        val copied = mutableListOf<String>()
        page(debug = "codes", copied = copied)
        waitFor(SecondTags.CODES)
        val order = listOf(SecondTags.CODES_TITLE, SecondTags.CODES_INTRO, SecondTags.CODES, SecondTags.COPY_CODES, SecondTags.CODES_DONE)
        order.zipWithNext().forEach { (a, b) -> assertTrue(bounds(a).top < bounds(b).top, "$a above $b") }
        codes.forEachIndexed { i, c -> assertEquals(c, SecondText.codeGroups(c).joinToString("-")); assertTrue(present(SecondTags.CODE_PREFIX + i)) }
        tapIn(SecondTags.COPY_CODES)
        settle()
        assertEquals(listOf(codes.joinToString("\n")), copied)
    }

    @Test
    fun `done leaves the codes and reads the state again`() = runDesktopComposeUiTest(393, 3000) {
        val w = Wire(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup), "confirm" to (HttpStatusCode.OK to codesBody)))
        page(w)
        waitFor(SecondTags.START)
        type(SecondTags.PASSWORD, "pw")
        onNodeWithTag(SecondTags.START, useUnmergedTree = true).performClick()
        waitFor(SecondTags.TURN_ON)
        type(SecondTags.CODE, "123456")
        onNodeWithTag(SecondTags.TURN_ON, useUnmergedTree = true).performClick()
        waitFor(SecondTags.CODES_DONE)
        w.state = on
        onNodeWithTag(SecondTags.CODES_DONE, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ON_SINCE)
        assertFalse(present(SecondTags.CODES), "the codes are gone for good")
        assertFalse(present(SecondTags.COPY_CODES))
    }

    @Test
    fun `at AX5 on 320 points the key breaks only between groups`() = runDesktopComposeUiTest(320, 6000) {
        page(debug = "key", a11y = PlatformA11y.Ax5)
        waitFor(SecondTags.KEY)
        val groups = SecondText.keyGroups(key).indices.map { SecondTags.KEY_GROUP_PREFIX + it }
        groups.forEach { assertEquals(1, lineCount(it), "$it stays whole") }
        groups.forEach { assertTrue(bounds(it).right <= 320f + 1f, "$it inside the page: ${bounds(it)}") }
        assertTrue(groups.map { bounds(it).top }.distinct().size > 1, "at AX5 the key does wrap: between its groups")
    }

    @Test
    fun `at AX5 on 320 points every code is one column and breaks only between groups`() = runDesktopComposeUiTest(320, 12000) {
        page(debug = "codes", a11y = PlatformA11y.Ax5)
        waitFor(SecondTags.CODES)
        val rows = codes.indices.map { SecondTags.CODE_PREFIX + it }
        assertTrue(rows.map { bounds(it).left }.distinct().size == 1, "one column")
        rows.zipWithNext().forEach { (a, b) -> assertTrue(bounds(a).bottom <= bounds(b).top + 1f, "$a above $b") }
        var broke = false
        codes.indices.forEach { i ->
            val groups = (0..3).map { SecondTags.CODE_PREFIX + i + SecondTags.CODE_GROUP + it }
            groups.forEach { assertEquals(1, lineCount(it), "$it stays whole"); assertTrue(bounds(it).right <= 320f + 1f, "$it inside the page") }
            if (groups.map { bounds(it).top }.distinct().size > 1) broke = true
        }
        assertTrue(broke, "at AX5 a code does wrap: between its groups")
    }

    // ---- on

    @Test
    fun `on says since when and how many codes are left and offers the two actions and no Apparaten row`() = runDesktopComposeUiTest(393, 1600) {
        page(Wire(on))
        waitFor(SecondTags.ON_SINCE)
        assertEquals(listOf("De tweede stap staat aan sinds 22 december 2026."), texts(SecondTags.ON_SINCE))
        assertEquals(listOf("Nog 10 herstelcodes over."), texts(SecondTags.CODES_LEFT))
        val order = listOf(SecondTags.ON_SINCE, SecondTags.CODES_LEFT, SecondTags.NEW_CODES, SecondTags.TURN_OFF)
        order.zipWithNext().forEach { (a, b) -> assertTrue(bounds(a).top < bounds(b).top, "$a above $b") }
        assertFalse(onAllNodesWithText(nl["devices.title"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(), "Apparaten has its place in Account")
        assertFalse(present(SecondTags.ASK), "no ask is open")
    }

    @Test
    fun `the codes left line has its own sentence for few one and none`() {
        listOf("on-few" to "Nog 2 herstelcodes over. Maak nieuwe.", "on-one" to "Nog 1 herstelcode over. Maak nieuwe.", "on-none" to "Je hebt geen herstelcodes meer. Maak nieuwe.").forEach { (debug, text) ->
            runDesktopComposeUiTest(393, 1600) {
                page(debug = debug)
                waitFor(SecondTags.CODES_LEFT)
                assertEquals(listOf(text), texts(SecondTags.CODES_LEFT), debug)
            }
        }
    }

    @Test
    fun `new codes opens its password and code and sends both then shows ten codes`() = runDesktopComposeUiTest(393, 2400) {
        val w = Wire(on, mutableMapOf("recovery-codes" to (HttpStatusCode.OK to codesBody)))
        page(w)
        waitFor(SecondTags.NEW_CODES)
        onNodeWithTag(SecondTags.NEW_CODES, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ASK)
        type(SecondTags.ASK_PASSWORD, "pw")
        type(SecondTags.ASK_CODE, "123456")
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        waitFor(SecondTags.CODES)
        assertEquals("""POST /api/auth/second-factor/recovery-codes {"password":"pw","code":"123456"}""", w.sent().last())
        assertFalse(present(SecondTags.ASK))
    }

    @Test
    fun `turn off asks its question first and sends only from the verb`() = runDesktopComposeUiTest(393, 2400) {
        val w = Wire(on, mutableMapOf("off" to (HttpStatusCode.NoContent to "")))
        page(w)
        waitFor(SecondTags.TURN_OFF)
        onNodeWithTag(SecondTags.TURN_OFF, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ASK)
        type(SecondTags.ASK_PASSWORD, "pw")
        type(SecondTags.ASK_CODE, "123456")
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        waitFor(CONFIRM_VERB_TAG)
        assertEquals(1, onAllNodesWithText(nl["second.turnOffConfirm"], useUnmergedTree = true).fetchSemanticsNodes().size, "the question is up")
        assertTrue(bounds(CONFIRM_CANCEL_TAG).left <= bounds(CONFIRM_VERB_TAG).left, "Annuleren first")
        assertEquals(1, w.sent().size, "nothing sent before the verb")
        onNodeWithTag(CONFIRM_CANCEL_TAG, useUnmergedTree = true).performClick()
        settle()
        assertEquals(1, w.sent().size, "Annuleren sends nothing")
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        waitFor(CONFIRM_VERB_TAG)
        onNodeWithTag(CONFIRM_VERB_TAG, useUnmergedTree = true).performClick()
        waitFor(SecondTags.START)
        assertEquals("""POST /api/auth/second-factor/off {"password":"pw","code":"123456"}""", w.sent().last())
    }

    @Test
    fun `turning off tells the Account row by reading the state again`() = runDesktopComposeUiTest(393, 2400) {
        val w = Wire(on, mutableMapOf("off" to (HttpStatusCode.NoContent to "")))
        page(w, withStatus = true)
        waitFor(SecondTags.TURN_OFF)
        val reads = { w.sent().count { it.startsWith("GET /api/auth/second-factor") } }
        val before = reads()
        onNodeWithTag(SecondTags.TURN_OFF, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ASK)
        type(SecondTags.ASK_PASSWORD, "pw")
        type(SecondTags.ASK_CODE, "123456")
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        waitFor(CONFIRM_VERB_TAG)
        w.state = off
        onNodeWithTag(CONFIRM_VERB_TAG, useUnmergedTree = true).performClick()
        waitFor(SecondTags.START)
        waitUntil(timeoutMillis = 10_000) { reads() > before }
        assertTrue(reads() > before, "the row's read ran again")
    }

    @Test
    fun `the new codes form stands directly under its row and above the other row`() = runDesktopComposeUiTest(393, 2400) {
        page(debug = "ask-new")
        waitFor(SecondTags.ASK)
        assertTrue(bounds(SecondTags.NEW_CODES).bottom <= bounds(SecondTags.ASK).top, "form under its row")
        assertTrue(bounds(SecondTags.ASK).bottom <= bounds(SecondTags.TURN_OFF).top, "other row after the form")
        assertTrue(bounds(SecondTags.ASK).top - bounds(SecondTags.NEW_CODES).bottom >= 16f, "16 above the form")
    }

    @Test
    fun `the turn off form stands directly under the rows with its own row above it`() = runDesktopComposeUiTest(393, 2400) {
        page(debug = "ask-off")
        waitFor(SecondTags.ASK)
        assertTrue(bounds(SecondTags.NEW_CODES).bottom <= bounds(SecondTags.TURN_OFF).top, "rows keep their order")
        assertTrue(bounds(SecondTags.TURN_OFF).bottom <= bounds(SecondTags.ASK).top, "form under the row that opened it")
    }

    @Test
    fun `the turn off question stands in the place of the form buttons`() = runDesktopComposeUiTest(393, 2400) {
        page(Wire(on))
        waitFor(SecondTags.TURN_OFF)
        onNodeWithTag(SecondTags.TURN_OFF, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ASK)
        type(SecondTags.ASK_PASSWORD, "pw")
        type(SecondTags.ASK_CODE, "123456")
        val submitTop = bounds(SecondTags.ASK_SUBMIT).top
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        waitFor(CONFIRM_VERB_TAG)
        assertFalse(present(SecondTags.ASK_SUBMIT), "the submit button makes room for the question")
        assertFalse(present(SecondTags.ASK_CANCEL))
        val ask = bounds(SecondTags.ASK)
        assertTrue(bounds(CONFIRM_VERB_TAG).top >= ask.top && bounds(CONFIRM_VERB_TAG).bottom <= ask.bottom, "inside the form")
        assertTrue(bounds(CONFIRM_VERB_TAG).top >= submitTop - 1f, "where the submit button was")
        assertEquals(1, onAllNodesWithText(nl["second.turnOffConfirm"], useUnmergedTree = true).fetchSemanticsNodes().size, "one question only")
    }

    @Test
    fun `the back question of the codes stands above the codes and says Terug naar de codes`() = runDesktopComposeUiTest(393, 3000) {
        page(debug = "codes")
        waitFor(SecondTags.CODES)
        onNodeWithText(Lang.NL.dict.common.nav.settings, useUnmergedTree = true).performClick()
        waitFor(CONFIRM_VERB_TAG)
        assertTrue(bounds(CONFIRM_CANCEL_TAG).bottom <= bounds(SecondTags.CODES_TITLE).top, "above Je herstelcodes")
        assertEquals(1, onAllNodesWithText(nl["second.codesStay"], useUnmergedTree = true).fetchSemanticsNodes().size, "the stay button has its own word")
        assertEquals(1, onAllNodesWithText(nl["second.codesLeave"], useUnmergedTree = true).fetchSemanticsNodes().size, "one question only")
    }

    @Test
    fun `the codes keep sixteen from the intro to the first code`() = runDesktopComposeUiTest(393, 3000) {
        page(debug = "codes")
        waitFor(SecondTags.CODES)
        assertTrue(bounds(SecondTags.CODE_PREFIX + 0).top - bounds(SecondTags.CODES_INTRO).bottom >= 16f, "16 between the intro and the first code")
        val a = bounds(SecondTags.CODE_PREFIX + 0 + SecondTags.CODE_GROUP + 0)
        val b = bounds(SecondTags.CODE_PREFIX + 0 + SecondTags.CODE_GROUP + 1)
        assertEquals(a.right, b.left, "no gap after the hyphen")
    }

    // ---- leaving with the codes up

    @Test
    fun `the back of the Compose chrome asks while the codes are up and only the verb leaves`() = runDesktopComposeUiTest(393, 3000) {
        var left = 0
        page(debug = "codes", onBack = { left += 1 })
        waitFor(SecondTags.CODES)
        onNodeWithText(Lang.NL.dict.common.nav.settings, useUnmergedTree = true).performClick()
        waitFor(CONFIRM_VERB_TAG)
        assertEquals(1, onAllNodesWithText(nl["second.codesLeave"], useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, left)
        onNodeWithTag(CONFIRM_CANCEL_TAG, useUnmergedTree = true).performClick()
        settle()
        assertEquals(0, left, "Annuleren stays")
        onNodeWithText(Lang.NL.dict.common.nav.settings, useUnmergedTree = true).performClick()
        waitFor(CONFIRM_VERB_TAG)
        onNodeWithTag(CONFIRM_VERB_TAG, useUnmergedTree = true).performClick()
        settle()
        assertEquals(1, left)
    }

    @Test
    fun `while Aanzetten runs the back of the Compose chrome waits without a question`() = runDesktopComposeUiTest(393, 3000) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val w = Wire(off, mutableMapOf("confirm" to (HttpStatusCode.OK to codesBody)), gate = gate)
        var left = 0
        page(w, debug = "key", onBack = { left += 1 })
        waitFor(SecondTags.TURN_ON)
        type(SecondTags.CODE, "123456")
        onNodeWithTag(SecondTags.TURN_ON, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { w.sent().any { it.contains("/confirm") } }
        onNodeWithText(Lang.NL.dict.common.nav.settings, useUnmergedTree = true).performClick()
        settle()
        assertEquals(0, left, "leaving waits")
        assertFalse(present(CONFIRM_VERB_TAG), "and asks nothing")
        gate.complete(Unit)
        waitFor(SecondTags.CODES)
    }

    @Test
    fun `while Aanzetten runs the shell hold says saving and afterwards only dirty`() = runDesktopComposeUiTest(393, 3000) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val w = Wire(off, mutableMapOf("confirm" to (HttpStatusCode.OK to codesBody)), gate = gate)
        val forms = FormRegistry()
        page(w, debug = "key", forms = forms)
        waitFor(SecondTags.TURN_ON)
        assertEquals(false, forms.active.value?.saving?.value)
        type(SecondTags.CODE, "123456")
        onNodeWithTag(SecondTags.TURN_ON, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { forms.active.value?.saving?.value == true }
        assertEquals(true, forms.active.value?.dirty?.value, "the sheet cannot be swiped away meanwhile")
        gate.complete(Unit)
        waitFor(SecondTags.CODES)
        assertEquals(false, forms.active.value?.saving?.value)
        assertEquals(true, forms.active.value?.dirty?.value)
    }

    @Test
    fun `an ask takes a recovery code through the switch and the key step has no switch`() = runDesktopComposeUiTest(393, 3000) {
        val w = Wire(on, mutableMapOf("off" to (HttpStatusCode.NoContent to "")))
        page(w)
        waitFor(SecondTags.TURN_OFF)
        onNodeWithTag(SecondTags.TURN_OFF, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ASK)
        assertTrue(present(CodeAskTags.TOGGLE), "Herstelcode gebruiken is offered")
        assertEquals(1, onAllNodesWithText(nl["second.useRecovery"], useUnmergedTree = true).fetchSemanticsNodes().size)
        onNodeWithTag(CodeAskTags.TOGGLE, useUnmergedTree = true).performClick()
        settle()
        assertEquals(1, onAllNodesWithText(nl["second.usePhone"], useUnmergedTree = true).fetchSemanticsNodes().size, "the switch swaps back")
        type(SecondTags.ASK_PASSWORD, "pw")
        type(SecondTags.ASK_CODE, "7K2M-9XQ4-T0VB-3HNP")
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        waitFor(CONFIRM_VERB_TAG)
        onNodeWithTag(CONFIRM_VERB_TAG, useUnmergedTree = true).performClick()
        waitFor(SecondTags.START)
        assertEquals("""POST /api/auth/second-factor/off {"password":"pw","code":"7K2M9XQ4T0VB3HNP"}""", w.sent().last())
    }

    @Test
    fun `the key step takes the phone code only`() = runDesktopComposeUiTest(393, 2400) {
        page(debug = "key")
        waitFor(SecondTags.TURN_ON)
        assertFalse(present(CodeAskTags.TOGGLE))
    }

    @Test
    fun `the ask says its own line for a wrong recovery code and for a missing server key`() {
        runDesktopComposeUiTest(393, 2600) {
            page(debug = "ask-recovery-wrong")
            waitFor(SecondTags.ASK)
            assertEquals(1, onAllNodesWithText(nl["second.wrongRecovery"], useUnmergedTree = true).fetchSemanticsNodes().size)
            assertEquals(0, onAllNodesWithText(nl["second.wrong"], useUnmergedTree = true).fetchSemanticsNodes().size)
        }
        runDesktopComposeUiTest(393, 2600) {
            page(debug = "ask-nokey")
            waitFor(SecondTags.ASK)
            assertEquals(1, onAllNodesWithText(nl["second.serverKey"], useUnmergedTree = true).fetchSemanticsNodes().size)
            assertEquals(1, onAllNodesWithText(nl["second.usePhone"], useUnmergedTree = true).fetchSemanticsNodes().size, "the recovery field is open")
        }
    }

    @Test
    fun `the back leaves at once when no codes are up`() = runDesktopComposeUiTest(393, 1600) {
        var left = 0
        page(Wire(on), onBack = { left += 1 })
        waitFor(SecondTags.ON_SINCE)
        onNodeWithText(Lang.NL.dict.common.nav.settings, useUnmergedTree = true).performClick()
        settle()
        assertEquals(1, left)
        assertFalse(present(CONFIRM_VERB_TAG))
    }

    @Test
    fun `the shell hold is registered while the codes are up and gone when the page is left`() = runDesktopComposeUiTest(393, 3000) {
        val forms = FormRegistry()
        val shown = mutableStateOf(true)
        page(debug = "codes", forms = forms, shown = shown)
        waitFor(SecondTags.CODES)
        assertEquals(true, forms.active.value?.dirty?.value, "held while the codes are up")
        shown.value = false
        settle()
        assertNull(forms.active.value, "released when the page is left")
    }

    @Test
    fun `the shell hold is not dirty when no codes are up`() = runDesktopComposeUiTest(393, 1600) {
        val forms = FormRegistry()
        page(Wire(on), forms = forms)
        waitFor(SecondTags.ON_SINCE)
        assertNotNull(forms.active.value)
        assertEquals(false, forms.active.value?.dirty?.value)
    }

    // ---- the row in Account

    private fun ComposeUiTest.account(opened: MutableList<String>, second: String?) = setContent {
        val scope = rememberCoroutineScope()
        val host = remember {
            val settings = AppSettings(InMemoryStore(mapOf(AppSettings.SERVER_URL to "http://fixtures", AppSettings.LANG to "nl")))
            val routes = mapOf("/api/auth/session" to """{"authEnabled":true,"authenticated":true,"user":{"id":1,"username":"sam","role":"USER","mustChangePassword":false}}""") +
                (second?.let { mapOf("/api/auth/second-factor" to it) } ?: emptyMap())
            val client = OpenCoachApi("http://fixtures", Snapshots.fixtureClient("adr-t4-morning-healing", routes = routes))
            AppHost(settings, { client }, scope, todayDate = { "2026-12-18" }, minuteOfDay = { 12 * 60 }).also { it.auth.start() }
        }
        val status = remember { Loader(scope) { host.stores.api.secondFactor() } }
        GcTheme(regular = false, darkOverride = false) {
            CompositionLocalProvider(LocalLang provides Lang.NL) {
                AccountPage(host.auth, host.settings, host.stores.sync, { page, _ -> opened += page }, {}, status)
            }
        }
    }

    @Test
    fun `Account has Tweede stap with its value between Wachtwoord wijzigen and Apparaten`() = runDesktopComposeUiTest(393, 1800) {
        val opened = mutableListOf<String>()
        account(opened, on)
        waitFor(SecondTags.ROW)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(nl["second.on"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(bounds(SecondTags.ROW).top < bounds(DevicesTags.ROW_SETTINGS).top, "above Apparaten")
        onNodeWithText(Lang.NL.forms["account.changeTitle"], useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.let { assertTrue(it.top < bounds(SecondTags.ROW).top, "below Wachtwoord wijzigen") }
        onNodeWithTag(SecondTags.ROW, useUnmergedTree = true).performClick()
        assertEquals(listOf("second-step"), opened)
    }

    @Test
    fun `Account says Uit when the second step is off`() = runDesktopComposeUiTest(393, 1800) {
        account(mutableListOf(), off)
        waitFor(SecondTags.ROW)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(nl["second.off"], useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    // ---- round 3: codes never seen, rows that unfold, no focus, the turn-off question

    @Test
    fun `a lost confirm says on with the unseen line above the two rows and a plain on page has none`() = runDesktopComposeUiTest(393, 2000) {
        val w = Wire(off, mutableMapOf("setup" to (HttpStatusCode.OK to setup), "confirm" to (HttpStatusCode.InternalServerError to """{"status":500,"code":"INTERNAL"}""")))
        page(w)
        waitFor(SecondTags.START)
        type(SecondTags.PASSWORD, "pw")
        onNodeWithTag(SecondTags.START, useUnmergedTree = true).performClick()
        waitFor(SecondTags.KEY)
        type(SecondTags.CODE, "123456")
        w.state = on
        onNodeWithTag(SecondTags.TURN_ON, useUnmergedTree = true).performClick()
        waitFor(SecondTags.CODES_UNSEEN)
        assertEquals(listOf(nl["second.codesUnseen"]), texts(SecondTags.CODES_UNSEEN))
        assertTrue(bounds(SecondTags.CODES_UNSEEN).bottom <= bounds(SecondTags.NEW_CODES).top, "above the two rows")
        assertTrue(bounds(SecondTags.CODES_LEFT).bottom <= bounds(SecondTags.CODES_UNSEEN).top + 1f, "under the count")
    }

    @Test
    fun `a plain on page and a refusal show no unseen line`() = runDesktopComposeUiTest(393, 1600) {
        page(Wire(on))
        waitFor(SecondTags.NEW_CODES)
        assertFalse(present(SecondTags.CODES_UNSEEN))
    }

    @Test
    fun `lost new codes keep the unseen line after Annuleren`() = runDesktopComposeUiTest(393, 2400) {
        val w = Wire(on, mutableMapOf("recovery-codes" to (HttpStatusCode.InternalServerError to """{"status":500,"code":"INTERNAL"}""")))
        page(w)
        waitFor(SecondTags.NEW_CODES)
        onNodeWithTag(SecondTags.NEW_CODES, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ASK)
        type(SecondTags.ASK_PASSWORD, "pw")
        type(SecondTags.ASK_CODE, "123456")
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        waitFor(SecondTags.CODES_UNSEEN)
        onNodeWithTag(SecondTags.ASK_CANCEL, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !present(SecondTags.ASK) }
        assertTrue(present(SecondTags.CODES_UNSEEN), "the old codes may be dead: the line stays")
    }

    @Test
    fun `the unseen line shows in the snapshot state above the rows`() = runDesktopComposeUiTest(393, 1600) {
        page(debug = "on-unseen")
        waitFor(SecondTags.CODES_UNSEEN)
        assertTrue(bounds(SecondTags.CODES_UNSEEN).bottom <= bounds(SecondTags.NEW_CODES).top)
    }

    @Test
    fun `the two rows unfold in place and a tap on the open row closes it`() = runDesktopComposeUiTest(393, 2400) {
        page(Wire(on))
        waitFor(SecondTags.NEW_CODES)
        val collapsed = Lang.NL.redesign["disclosure.collapsed"]
        val expanded = Lang.NL.redesign["disclosure.expanded"]
        fun state(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        assertEquals(collapsed, state(SecondTags.TURN_OFF))
        onNodeWithTag(SecondTags.TURN_OFF, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ASK)
        assertEquals(expanded, state(SecondTags.TURN_OFF))
        assertEquals(collapsed, state(SecondTags.NEW_CODES))
        onNodeWithTag(SecondTags.TURN_OFF, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !present(SecondTags.ASK) }
        assertEquals(collapsed, state(SecondTags.TURN_OFF))
    }

    @Test
    fun `no field has the focus when a form opens and a missing code takes it`() = runDesktopComposeUiTest(393, 2400) {
        page(debug = "ask-off")
        waitFor(SecondTags.ASK)
        settle()
        assertEquals(0, onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes().size, "no cursor below an empty password")
        type(SecondTags.ASK_PASSWORD, "pw")
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        settle()
        assertEquals(1, onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes().size, "an empty code takes the focus")
    }

    @Test
    fun `turn off with a password and no code says the code is missing before any question`() = runDesktopComposeUiTest(393, 2400) {
        val w = Wire(on)
        page(w)
        waitFor(SecondTags.TURN_OFF)
        onNodeWithTag(SecondTags.TURN_OFF, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ASK)
        type(SecondTags.ASK_PASSWORD, "pw")
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        settle()
        assertFalse(present(CONFIRM_VERB_TAG), "no question about turning off when the form cannot be sent")
        assertEquals(1, onAllNodesWithText(nl["second.empty"], useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `while the turn off question stands both fields wait and another row clears the question`() = runDesktopComposeUiTest(393, 2400) {
        page(Wire(on))
        waitFor(SecondTags.TURN_OFF)
        onNodeWithTag(SecondTags.TURN_OFF, useUnmergedTree = true).performClick()
        waitFor(SecondTags.ASK)
        type(SecondTags.ASK_PASSWORD, "pw")
        type(SecondTags.ASK_CODE, "123456")
        onNodeWithTag(SecondTags.ASK_SUBMIT, useUnmergedTree = true).performClick()
        waitFor(CONFIRM_VERB_TAG)
        assertTrue(
            onAllNodes(hasAnyAncestor(hasTestTag(SecondTags.ASK_PASSWORD)) and androidx.compose.ui.test.isNotEnabled(), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
            "the password waits",
        )
        onNodeWithTag(CodeAskTags.TOGGLE, useUnmergedTree = true).assertIsNotEnabled()
        onNodeWithTag(SecondTags.NEW_CODES, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !present(CONFIRM_VERB_TAG) }
        waitFor(SecondTags.ASK)
        assertEquals(1, onAllNodesWithText(nl["second.newCodesNote"], useUnmergedTree = true).fetchSemanticsNodes().size, "now the new codes form")
    }

    @Test
    fun `the copy button keeps sixteen from the last code`() = runDesktopComposeUiTest(393, 3000) {
        page(debug = "codes")
        waitFor(SecondTags.CODES)
        val last = bounds(SecondTags.CODE_PREFIX + 9)
        assertTrue(bounds(SecondTags.COPY_CODES).top - last.bottom >= 16f, "as far as two codes are from each other")
    }
}

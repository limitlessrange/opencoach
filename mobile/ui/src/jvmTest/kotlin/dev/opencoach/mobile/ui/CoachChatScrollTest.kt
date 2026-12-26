package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.ChatMessage
import dev.opencoach.mobile.api.ChatReply
import dev.opencoach.mobile.api.ChatRole
import dev.opencoach.mobile.api.CoachMessages
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.ui.screens.plan.CoachChatScreen
import dev.opencoach.mobile.ui.theme.GcTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #209: where the coach's transcript stands when something in it changes. The words of the messages are synthetic. */
@OptIn(ExperimentalTestApi::class)
class CoachChatScrollTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")

    /** The week (with proposal 7, under the newest message) is held back until this is completed. */
    private val week = CompletableDeferred<Unit>()

    /** The coach's answer to what is sent, held back until it is completed with the reply's words. */
    private val answer = CompletableDeferred<String>()

    /** The newest message on the server; the chat opens on message [first] up to this one. */
    private var newest = 20L
    private var first = 11L

    /** The page before those, held back until [olderPage] is completed. */
    private var older = 1L..10L
    private var olderPage = CompletableDeferred(Unit)

    /** The room the keyboard takes. */
    private var keyboard by mutableStateOf(0.dp)
    private lateinit var stores: AppStores

    private fun messages(ids: LongRange, hasMore: Boolean) = ApiJson.encodeToString(
        CoachMessages.serializer(),
        CoachMessages(
            ids.map { i -> ChatMessage(i, if (i % 2 == 0L) ChatRole.COACH else ChatRole.USER, "Bericht $i. " + "Morgen kun je weer gewoon trainen. ".repeat(3), "2026-12-01T06:00:00Z", if (i == newest) listOf(7L) else emptyList()) },
            hasMore,
        ),
    )

    private fun chat(body: DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, 852) {
        setContent {
            val scope = rememberCoroutineScope()
            stores = remember {
                val client = HttpClient(MockEngine { req ->
                    val json = headersOf(HttpHeaders.ContentType, "application/json")
                    val body = when (req.url.encodedPath) {
                        "/api/coach/messages" -> when {
                            req.method == HttpMethod.Post -> ApiJson.encodeToString(ChatReply.serializer(), ChatReply(ChatMessage(40, ChatRole.COACH, answer.await(), "2026-12-01T06:05:00Z")))
                            req.url.parameters["before"] == null -> messages(first..newest, newest > 0)
                            else -> messages(older, false).also { olderPage.await() }
                        }
                        // the check-in's question never comes: the coach stays busy opening
                        "/api/coach/messages/open" -> awaitCancellation()
                        "/api/week" -> fixture("plan-week-accepted").also { week.await() }
                        "/api/coach/profile" -> fixture("plan-profile")
                        "/api/integrations" -> fixture("plan-integrations")
                        else -> return@MockEngine respond("""{"code":"NOT_IN_FIXTURES"}""", HttpStatusCode.NotFound, json)
                    }
                    respond(body, HttpStatusCode.OK, json)
                })
                AppStores(scope, OpenCoachApi("http://fixtures", client), { "2026-12-01" }, { "nl" })
            }
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    Box(Modifier.padding(bottom = keyboard)) { CoachChatScreen(stores.chat, stores.plan, stores.coach, onBack = null, onOpenSettings = {}) }
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { if (newest > 0) shows("Bericht $newest.") else stores.chat.state.value.run { loaded && !opening } }
        waitForIdle()
        body()
    }

    private fun fixture(name: String) = File(fixtures, "$name.json").readText()

    private fun DesktopComposeUiTest.shows(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.node(text: String) = onNodeWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNode()

    private fun DesktopComposeUiTest.top(text: String) = node(text).positionInRoot.y

    /** The node with [text] stands whole above the composer's field. */
    private fun DesktopComposeUiTest.assertWhole(text: String) {
        val it = node(text)
        val field = onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        val bottom = it.positionInRoot.y + it.size.height
        assertTrue(bottom <= field.top, "\"$text\" ends above the composer: $bottom, ${field.top}")
        assertTrue(it.boundsInRoot.height >= it.size.height - 1f, "and is not cut: ${it.boundsInRoot.height} of ${it.size.height}")
    }

    /** A little up: the newest message stays partly in view, so what is added to it is really laid out below what you read. */
    private fun DesktopComposeUiTest.scrollUpALittle() {
        val end = top("Bericht 18.")
        onRoot().performTouchInput { swipeDown(startY = 300f, endY = 370f, durationMillis = 1_000) }
        waitForIdle()
        assertTrue(top("Bericht 18.") > end + 20f, "scrolled up: $end, ${top("Bericht 18.")}")
    }

    private fun DesktopComposeUiTest.scrollToTheEnd() = repeat(6) {
        onRoot().performTouchInput { swipeUp(startY = 500f, endY = 150f, durationMillis = 200) }
        waitForIdle()
    }

    /** The Coach tab was selected again, and the server has [until] as its newest message by now. */
    private fun DesktopComposeUiTest.refreshed(from: Long, until: Long) {
        first = from
        newest = until
        stores.chat.refresh()
        waitUntil(timeoutMillis = 10_000) { stores.chat.state.value.messages.last().id == until }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.scrollToTheTop() = repeat(12) {
        if (!shows(EARLIER)) onRoot().performTouchInput { swipeDown(startY = 200f, endY = 650f, durationMillis = 200) }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.loadEarlier() {
        scrollToTheTop()
        onNodeWithText(EARLIER, useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { !shows(EARLIER) }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.send() {
        onNode(hasSetTextAction()).performTextInput(QUESTION)
        waitForIdle()
        onNodeWithText(Lang.NL.plan["chat.send"], useUnmergedTree = true).performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.cardArrives() {
        assertTrue(!shows(CARD_END), "the week is not there yet")
        week.complete(Unit)
        waitUntil(timeoutMillis = 10_000) { shows(CARD_END) }
        waitForIdle()
    }

    @Test
    fun `a proposal card that arrives after its message is shown whole`() = chat {
        cardArrives()
        assertWhole(CARD_END)
    }

    @Test
    fun `a card that arrives while you read further up moves nothing`() = chat {
        scrollUpALittle()
        val before = top("Bericht 18.")
        cardArrives()
        assertEquals(before, top("Bericht 18."), 1f, "the message you read stays where it was")
    }

    @Test
    fun `the newest message stays above the keyboard and what you read further up stays too`() = chat {
        keyboard = 250.dp
        waitForIdle()
        assertWhole("Bericht 20.")
        keyboard = 0.dp
        waitForIdle()
        scrollUpALittle()
        val before = top("Bericht 18.")
        keyboard = 250.dp
        waitForIdle()
        assertEquals(before, top("Bericht 18."), 1f, "the message you read stays where it was")
    }

    @Test
    fun `a message that arrives under your finger leaves the list to it and a later card is still followed`() = chat {
        // upwards at the end: the list cannot go further, so it still stands at its end while the finger holds it
        onRoot().performTouchInput { down(Offset(200f, 500f)); repeat(3) { moveBy(Offset(0f, -40f)) } }
        waitForIdle()
        refreshed(from = 11, until = 22)
        onRoot().performTouchInput { up() }
        waitForIdle()
        scrollToTheEnd()
        assertWhole("Bericht 22.")
        cardArrives()
        assertWhole(CARD_END)
    }

    @Test
    fun `earlier messages come above the one you were at`() = chat {
        loadEarlier()
        assertTrue(shows("Bericht 11."), "the first message of before is still in view")
        assertTrue(!shows("Bericht 20."), "not thrown to the end")
        assertTrue(top("Bericht 11.") < 200f, "at the top of the transcript: ${top("Bericht 11.")}")
        onRoot().performTouchInput { swipeDown(startY = 300f, endY = 500f, durationMillis = 400) }
        waitForIdle()
        assertTrue(shows("Bericht 10."), "with the older ones above it")
    }

    @Test
    fun `an earlier page that arrives while the list still glides does not throw you to the end`() {
        first = 31
        newest = 60
        older = 1L..30L
        olderPage = CompletableDeferred()
        chat {
            scrollToTheTop()
            onNodeWithText(EARLIER, useUnmergedTree = true).performClick()
            waitForIdle()
            mainClock.autoAdvance = false
            onRoot().performTouchInput { swipeUp(startY = 500f, endY = 350f, durationMillis = 60) }
            repeat(3) { mainClock.advanceTimeByFrame() }
            olderPage.complete(Unit)
            var glided = 0
            while (stores.chat.state.value.messages.size < 60 && glided++ < 500) { Thread.sleep(2); if (glided % 20 == 0) mainClock.advanceTimeByFrame() }
            assertEquals(60, stores.chat.state.value.messages.size, "the page is in")
            repeat(120) { mainClock.advanceTimeByFrame() }
            mainClock.autoAdvance = true
            waitForIdle()
            assertTrue(!shows("Bericht 60."), "not thrown to the end")
            assertTrue((31..40).any { shows("Bericht $it.") }, "still about where you were")
        }
    }

    @Test
    fun `new messages in a full page are followed from the end and leave you alone further up`() {
        first = 11
        newest = 40
        chat {
            refreshed(from = 13, until = 42)
            assertWhole("Bericht 42.")
            onRoot().performTouchInput { swipeDown(startY = 200f, endY = 500f, durationMillis = 1_000) }
            waitForIdle()
            val before = top("Bericht 38.")
            refreshed(from = 15, until = 44)
            assertEquals(before, top("Bericht 38."), 1f, "the message you read stays where it was")
        }
    }

    @Test
    fun `what you send is in view also after an earlier page of one message`() {
        older = 10L..10L
        chat {
            loadEarlier()
            assertTrue(top("Bericht 11.") < 200f, "the message you were at is at the top: ${top("Bericht 11.")}")
            scrollToTheEnd()
            send()
            assertWhole(QUESTION)
        }
    }

    @Test
    fun `a reply is shown whole`() = chat {
        send()
        answer.complete("Kort antwoord. " + "Ja, dat kan. ".repeat(12))
        waitUntil(timeoutMillis = 10_000) { shows("Kort antwoord.") }
        waitForIdle()
        assertWhole("Kort antwoord.")
    }

    @Test
    fun `what you send from further up is in view also while the coach is still opening the check-in`() = chat {
        stores.chat.openCheckin()
        waitUntil(timeoutMillis = 10_000) { shows(Lang.NL.plan["chat.typing"]) }
        waitForIdle()
        scrollUpALittle()
        send()
        assertWhole(QUESTION)
    }

    @Test
    fun `a reply higher than the transcript starts at its first line`() = chat { assertATallReplyStartsAtItsFirstLine() }

    @Test
    fun `the very first reply does so too`() {
        first = 1
        newest = 0
        chat { assertATallReplyStartsAtItsFirstLine() }
    }

    private fun DesktopComposeUiTest.assertATallReplyStartsAtItsFirstLine() {
        send()
        answer.complete("Lang antwoord. " + "Eerst een rustige week, daarna bouwen we op. ".repeat(40))
        waitUntil(timeoutMillis = 10_000) { shows("Lang antwoord.") }
        waitForIdle()
        val reply = node("Lang antwoord.")
        assertTrue(reply.size.height > 852, "the reply is higher than the screen: ${reply.size.height}")
        assertTrue(reply.positionInRoot.y in 0f..150f, "its first line is at the top: ${reply.positionInRoot.y}")
    }

    private companion object {
        /** The last button of the card. */
        val CARD_END = Lang.NL.plan["proposal.keep"]
        val EARLIER = Lang.NL.plan["chat.earlier"]
        const val QUESTION = "Kan ik morgen lopen?"
    }
}

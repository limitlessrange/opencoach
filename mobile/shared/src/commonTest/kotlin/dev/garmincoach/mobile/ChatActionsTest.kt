package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ActionStatus
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.CoachMessages
import dev.garmincoach.mobile.state.ChatStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0025 §5: action cards and links on coach messages, accept/dismiss, and the refresh after DONE. The JSON is the ADR's shape. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatActionsTest {
    private fun card(id: Int, kind: String, status: String, refresh: String, doneText: String?) = """
        {"id":$id,"kind":"$kind","status":"$status","title":"Eten loggen · ontbijt, vandaag",
         "lines":["Havermout · 60 g · 220 kcal","Samen 220 kcal, 8 g eiwit"],"confirmLabel":"Toevoegen","dismissLabel":"Niet nu",
         "doneText":${if (doneText == null) "null" else "\"$doneText\""},"refresh":[$refresh]}"""

    private fun page(cardJson: String) = """
        {"messages":[
          {"id":1,"role":"USER","text":"Ik at havermout","createdAt":"2026-11-30T07:00:00Z","proposalIds":[],"actions":[],"links":[]},
          {"id":2,"role":"COACH","text":"Ik heb het klaargezet.","createdAt":"2026-11-30T07:00:05Z","proposalIds":[],
           "actions":[$cardJson],"links":[{"route":"food:2026-11-30","label":"Open Eten"}]}
        ],"hasMore":false}"""

    private val open = card(7, "FOOD_LOG", "OPEN", "\"food\"", null)
    private val done = card(7, "FOOD_LOG", "DONE", "\"food\"", "Toegevoegd bij ontbijt.")
    private val dismissed = card(7, "FOOD_LOG", "DISMISSED", "\"food\"", "Niet gedaan.")
    private val failedCard = card(7, "FOOD_LOG", "FAILED", "\"food\"", "Dit lukte niet meer; er is niets veranderd.")

    private class Harness(val server: PlanServer, val chat: ChatStore, val refreshed: MutableList<String>)

    private fun TestScope.harness(accept: (String) -> Answer, messages: () -> String = { page(open) }): Harness {
        val server = PlanServer { m, path, _, _ ->
            when {
                path == "/api/coach/messages" && m == "GET" -> Answer(body = messages())
                path.startsWith("/api/coach/actions/") -> accept(path)
                else -> Answer(404, problem("NOT_FOUND"))
            }
        }
        val refreshed = mutableListOf<String>()
        val chat = ChatStore(this, server.api(this), today = { "2026-11-30" }, language = { "nl" }, onRefresh = { refreshed += it })
        return Harness(server, chat, refreshed)
    }

    private fun Harness.cardNow() = chat.state.value.messages.single { it.id == 2L }.actions.single()

    @Test
    fun `actions and links parse from the ADR JSON and an unknown status is UNKNOWN`() {
        val parsed = ApiJson.decodeFromString(CoachMessages.serializer(), page(open)).messages.last()
        val a = parsed.actions.single()
        assertEquals(ActionStatus.OPEN, a.status)
        assertEquals("Toevoegen", a.confirmLabel)
        assertEquals("Niet nu", a.dismissLabel)
        assertNull(a.doneText)
        assertEquals(listOf("food"), a.refresh)
        assertEquals(2, a.lines.size)
        assertEquals("food:2026-11-30", parsed.links.single().route)
        assertEquals("Open Eten", parsed.links.single().label)
        val odd = ApiJson.decodeFromString(CoachMessages.serializer(), page(card(8, "X", "SOMETHING_NEW", "", null))).messages.last()
        assertEquals(ActionStatus.UNKNOWN, odd.actions.single().status)
        // A message without the fields (an older server) has none.
        val old = ApiJson.decodeFromString(CoachMessages.serializer(), """{"messages":[{"id":1,"role":"COACH","text":"Hoi"}]}""").messages.single()
        assertTrue(old.actions.isEmpty() && old.links.isEmpty())
    }

    @Test
    fun `accepting a card marks it done once and re-reads what refresh names`() = runTest {
        val h = harness({ Answer(body = """{"action":$done}""") })
        h.chat.open()
        advanceUntilIdle()
        h.chat.acceptAction(7)
        h.chat.acceptAction(7)
        assertTrue(7L in h.chat.state.value.actionBusy)
        advanceUntilIdle()
        assertEquals(ActionStatus.DONE, h.cardNow().status)
        assertEquals("Toegevoegd bij ontbijt.", h.cardNow().doneText)
        assertTrue(h.chat.state.value.actionBusy.isEmpty())
        assertEquals(listOf("food"), h.refreshed)
        assertEquals(1, h.server.count("POST /api/coach/actions/7/accept"))
        assertEquals("app://garmincoach", h.server.seen.single { it.path.endsWith("/accept") }.origin)
        // A card that is DONE takes no second accept.
        h.chat.acceptAction(7)
        advanceUntilIdle()
        assertEquals(1, h.server.count("POST /api/coach/actions/7/accept"))
        assertEquals(listOf("food"), h.refreshed)
    }

    @Test
    fun `dismissing a card shows its text and re-reads nothing`() = runTest {
        val h = harness({ Answer(body = """{"action":$dismissed}""") })
        h.chat.open()
        advanceUntilIdle()
        h.chat.dismissAction(7)
        advanceUntilIdle()
        assertEquals(ActionStatus.DISMISSED, h.cardNow().status)
        assertEquals("Niet gedaan.", h.cardNow().doneText)
        assertEquals(1, h.server.count("POST /api/coach/actions/7/dismiss"))
        assertTrue(h.refreshed.isEmpty())
    }

    @Test
    fun `a 409 closed card re-reads the conversation and shows the server's card`() = runTest {
        var served = open
        val h = harness({ served = dismissed; Answer(409, problem("ACTION_CLOSED")) }, messages = { page(served) })
        h.chat.open()
        advanceUntilIdle()
        h.chat.acceptAction(7)
        advanceUntilIdle()
        assertEquals(ActionStatus.DISMISSED, h.cardNow().status)
        assertTrue(h.chat.state.value.actionFailed.isEmpty())
        assertTrue(h.chat.state.value.actionBusy.isEmpty())
        assertTrue(h.refreshed.isEmpty())
        assertEquals(2, h.server.count("GET /api/coach/messages"))
    }

    @Test
    fun `a 422 invalid card is re-read as FAILED with its text`() = runTest {
        var served = open
        val h = harness({ served = failedCard; Answer(422, problem("ACTION_INVALID")) }, messages = { page(served) })
        h.chat.open()
        advanceUntilIdle()
        h.chat.acceptAction(7)
        advanceUntilIdle()
        assertEquals(ActionStatus.FAILED, h.cardNow().status)
        assertEquals("Dit lukte niet meer; er is niets veranderd.", h.cardNow().doneText)
        assertTrue(h.refreshed.isEmpty())
    }

    @Test
    fun `another error keeps the card open marks it failed and the retry works`() = runTest {
        var fail = true
        val h = harness({ if (fail) Answer(500, problem("BOOM")) else Answer(body = """{"action":$done}""") })
        h.chat.open()
        advanceUntilIdle()
        h.chat.acceptAction(7)
        advanceUntilIdle()
        assertEquals(ActionStatus.OPEN, h.cardNow().status)
        assertTrue(7L in h.chat.state.value.actionFailed)
        assertTrue(h.chat.state.value.actionBusy.isEmpty())
        fail = false
        h.chat.acceptAction(7)
        advanceUntilIdle()
        assertEquals(ActionStatus.DONE, h.cardNow().status)
        assertTrue(h.chat.state.value.actionFailed.isEmpty())
        assertEquals(listOf("food"), h.refreshed)
    }

    @Test
    fun `the app stores re-read the food day and the profile after a DONE card`() = runTest {
        for ((kind, refresh, expectedPrefix) in listOf(Triple("FOOD_LOG", "food", "GET /api/food"), Triple("PROFILE", "profile", "GET /api/coach/profile"))) {
            val doneJson = card(7, kind, "DONE", "\"$refresh\"", "Klaar.")
            val server = PlanServer { m, path, _, _ ->
                when {
                    path == "/api/coach/messages" && m == "GET" -> Answer(body = page(card(7, kind, "OPEN", "\"$refresh\"", null)))
                    path.endsWith("/accept") -> Answer(body = """{"action":$doneJson}""")
                    else -> Answer(404, problem("NOT_FOUND"))
                }
            }
            val stores = dev.garmincoach.mobile.state.AppStores(this, server.api(this), todayDate = { "2026-11-30" })
            stores.chat.open()
            advanceUntilIdle()
            val before = server.count(expectedPrefix)
            stores.chat.acceptAction(7)
            advanceUntilIdle()
            assertTrue(server.count(expectedPrefix) > before, "$refresh: $expectedPrefix was read again")
        }
    }

    @Test
    fun `a profile card refreshes the profile and a card without refresh refreshes nothing`() = runTest {
        val profileDone = card(7, "PROFILE", "DONE", "\"profile\"", "Opgeslagen in je profiel.")
        val h = harness({ Answer(body = """{"action":$profileDone}""") }, messages = { page(card(7, "PROFILE", "OPEN", "\"profile\"", null)) })
        h.chat.open()
        advanceUntilIdle()
        h.chat.acceptAction(7)
        advanceUntilIdle()
        assertEquals(listOf("profile"), h.refreshed)
        val plain = card(7, "X", "DONE", "", "Klaar.")
        val h2 = harness({ Answer(body = """{"action":$plain}""") }, messages = { page(card(7, "X", "OPEN", "", null)) })
        h2.chat.open()
        advanceUntilIdle()
        h2.chat.acceptAction(7)
        advanceUntilIdle()
        assertTrue(h2.refreshed.isEmpty())
    }
}

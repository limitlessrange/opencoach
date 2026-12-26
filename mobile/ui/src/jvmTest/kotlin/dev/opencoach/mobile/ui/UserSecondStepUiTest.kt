package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.AdminStore
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_CANCEL_TAG
import dev.opencoach.mobile.ui.screens.settings.CONFIRM_VERB_TAG
import dev.opencoach.mobile.ui.screens.settings.UserPage
import dev.opencoach.mobile.ui.screens.settings.UsersTags
import dev.opencoach.mobile.ui.theme.GcTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0049 section 3.6 (#47) Gebruikers: the badge `second.adminOn` and the action `second.adminReset` of a person with the second step on, the question first. */
@OptIn(ExperimentalTestApi::class)
class UserSecondStepUiTest {
    private val users = """[{"id":2,"username":"ada","role":"USER","secondFactor":true},{"id":3,"username":"bob","role":"USER","secondFactor":false}]"""

    private fun ComposeUiTest.page(seen: MutableList<String>, id: Long) {
        val api = OpenCoachApi("http://fixtures", HttpClient(MockEngine { req ->
            synchronized(seen) { seen += "${req.method.value} ${req.url.encodedPath}" }
            if (req.method == HttpMethod.Get) respond(users, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) else respond("", HttpStatusCode.NoContent)
        }), null)
        val admin = AdminStore(CoroutineScope(Dispatchers.Default), api)
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.NL) { UserPage(admin, null, id, { _, _ -> }, {}) } } }
    }

    private fun ComposeUiTest.present(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a person with the second step on shows the badge and the reset`() = runDesktopComposeUiTest(393, 900) {
        page(mutableListOf(), 2)
        waitUntil(timeoutMillis = 10_000) { present(UsersTags.SECOND_ON) }
        assertTrue(present(UsersTags.SECOND_RESET))
        // A row in the facts list ("Tweede stap" = "Aan"), not a grey line above the actions that reads as their title.
        val words = onAllNodes(hasTestTag(UsersTags.SECOND_ON) or hasAnyAncestor(hasTestTag(UsersTags.SECOND_ON)), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }
        assertTrue(words.containsAll(listOf("Tweede stap", "Aan")), words.toString())
        assertEquals(0, onAllNodesWithText("Tweede stap aan", useUnmergedTree = true).fetchSemanticsNodes().size, "no grey line")
        val top = onNodeWithTag(UsersTags.SECOND_ON, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top < onNodeWithTag(UsersTags.SECOND_RESET, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top, "facts above the actions")
    }

    @Test
    fun `a person without the second step has neither`() = runDesktopComposeUiTest(393, 900) {
        val seen = mutableListOf<String>()
        page(seen, 3)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("bob").fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertFalse(present(UsersTags.SECOND_ON))
        assertFalse(present(UsersTags.SECOND_RESET))
    }

    @Test
    fun `the reset asks first and deletes only from the verb`() = runDesktopComposeUiTest(393, 900) {
        val seen = mutableListOf<String>()
        page(seen, 2)
        waitUntil(timeoutMillis = 10_000) { present(UsersTags.SECOND_RESET) }
        onNodeWithTag(UsersTags.SECOND_RESET).performClick()
        waitForIdle()
        assertTrue(present(CONFIRM_CANCEL_TAG) && present(CONFIRM_VERB_TAG), "the question is up")
        assertEquals(listOf("GET /api/admin/users"), synchronized(seen) { seen.toList() }, "nothing deleted before the verb")
        onNodeWithTag(CONFIRM_VERB_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { synchronized(seen) { seen.any { it.startsWith("DELETE") } } }
        assertEquals("DELETE /api/admin/users/2/second-factor", synchronized(seen) { seen.first { it.startsWith("DELETE") } })
    }
}

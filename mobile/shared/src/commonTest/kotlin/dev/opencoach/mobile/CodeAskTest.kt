package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.state.CodeAnswer
import dev.opencoach.mobile.state.CodeAsk
import dev.opencoach.mobile.state.CodeAskTable
import dev.opencoach.mobile.state.CodeProblem
import dev.opencoach.mobile.state.DeleteFlow
import dev.opencoach.mobile.state.ExportFlow
import dev.opencoach.mobile.state.ExportPhase
import dev.opencoach.mobile.state.PasswordForm
import dev.opencoach.mobile.i18n.Lang
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ADR 0049 sections 3.3 and 3.6: the code under the password of the three "password again" forms, shown only once the server asks. */
@OptIn(ExperimentalCoroutinesApi::class)
class CodeAskTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val problem = headersOf(HttpHeaders.ContentType, "application/problem+json")
    private val ticket = """{"ticket":"q0Zt3m9Yk1p7uVbX2sQeR5wLhN8cJdGfA4iToBzKx6E","expiresAt":"2026-12-22T19:31:00Z"}"""

    private fun run(block: suspend (CoroutineScope) -> Unit) = runTest { block(CoroutineScope(UnconfinedTestDispatcher(testScheduler))) }

    private fun MockRequestHandleScope.refuse(status: HttpStatusCode, code: String): HttpResponseData =
        respond("{\"status\":${status.value},\"code\":\"$code\"}", status, problem)

    /** The server of the three forms: [answers] gives the answer to the n-th request that carries a password (0, 1, ...). */
    private class Script(val answers: List<(MockRequestHandleScope) -> HttpResponseData>) {
        var n = 0
        fun next(scope: MockRequestHandleScope): HttpResponseData = answers[minOf(n++, answers.size - 1)](scope)
    }

    /** The mock engine answers on another thread: wait in real time for [what]. */
    private suspend fun until(what: String, test: () -> Boolean) {
        try {
            withContext(Dispatchers.Default) { withTimeout(10_000) { while (!test()) delay(5) } }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("timed out waiting for $what", e)
        }
    }

    // ---- the table

    @Test
    fun `only the three answers about the second step are read`() {
        fun read(status: Int, code: String?) = CodeAskTable.read(ApiException(ApiException.Kind.HTTP, status, code))
        assertEquals(CodeAnswer.ASK, read(401, "SECOND_FACTOR_REQUIRED"))
        assertEquals(CodeAnswer.WRONG, read(401, "SECOND_FACTOR_INVALID"))
        assertEquals(CodeAnswer.KEY_MISSING, read(503, "SECRETS_KEY_MISSING"))
        assertEquals(CodeAnswer.NONE, read(401, "INVALID_CREDENTIALS"))
        assertEquals(CodeAnswer.NONE, read(500, "SECOND_FACTOR_REQUIRED"))
        assertEquals(CodeAnswer.NONE, read(401, null))
    }

    @Test
    fun `the field is closed and sends nothing until asked`() {
        val ask = CodeAsk()
        assertFalse(ask.asked.value)
        assertNull(ask.payload())
        assertFalse(ask.blocksSend())
        ask.setCode("123 456")
        assertNull(ask.payload(), "a code typed before the server asked is not sent")
    }

    @Test
    fun `asked an empty code blocks the send with its own line and a typed code is normalized`() {
        val ask = CodeAsk()
        assertTrue(ask.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_REQUIRED")))
        val focus = ask.focus.value
        assertTrue(ask.blocksSend())
        assertEquals(CodeProblem.EMPTY, ask.problem.value)
        assertTrue(ask.focus.value > focus, "the field takes the focus")
        ask.setCode("123 456")
        assertNull(ask.problem.value, "typing removes the line")
        assertFalse(ask.blocksSend())
        assertEquals("123456", ask.payload())
    }

    @Test
    fun `the other code type empties the field and moves the focus`() {
        val ask = CodeAsk()
        ask.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_REQUIRED"))
        ask.setCode("123456")
        val focus = ask.focus.value
        ask.toggleRecovery()
        assertTrue(ask.recovery.value)
        assertEquals("", ask.code.value)
        assertTrue(ask.focus.value > focus)
    }

    // ---- Je gegevens downloaden

    @Test
    fun `a download first sends no code then asks keeps the password and sends the code once typed`() = run { scope ->
        val script = Script(listOf({ it.refuse(HttpStatusCode.Unauthorized, "SECOND_FACTOR_REQUIRED") }, { it.respond(ticket, HttpStatusCode.OK, json) }))
        val h = OwnDataHarness(scope) { if (it.method == HttpMethod.Post) script.next(this) else respond(ByteArray(30) { 1 }, HttpStatusCode.OK) }
        val flow = ExportFlow(scope, h.api, { Lang.NL }) { MemoryExportFile() }
        flow.setPassword("a-long-password")
        flow.submit()
        until("the first answer") { flow.ask.asked.value && flow.phase.value == ExportPhase.Idle }
        assertFalse(h.bodies[0].contains("code"), "the first body has no code field")
        assertTrue(flow.ask.asked.value)
        assertEquals("a-long-password", flow.password.value, "the attempt was given back: the password stays")
        assertNull(flow.error.value, "the field is the answer, no other line")
        flow.ask.setCode("123 456")
        flow.submit()
        until("the second request") { h.bodies.size >= 2 && !flow.ask.asked.value }
        assertEquals("""{"password":"a-long-password","lang":"nl","code":"123456"}""", h.bodies[1])
        assertFalse(flow.ask.asked.value, "a good answer closes the field")
        assertEquals("", flow.password.value)
    }

    @Test
    fun `a wrong code on a download keeps the password and empties the field with its line`() = run { scope ->
        val h = OwnDataHarness(scope) { refuse(HttpStatusCode.Unauthorized, "SECOND_FACTOR_INVALID") }
        val flow = ExportFlow(scope, h.api, { Lang.NL }) { MemoryExportFile() }
        flow.ask.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_REQUIRED"))
        flow.setPassword("a-long-password")
        flow.ask.setCode("000000")
        flow.submit()
        until("the answer") { flow.ask.problem.value != null }
        assertEquals(CodeProblem.WRONG, flow.ask.problem.value)
        assertEquals("", flow.ask.code.value)
        assertEquals("a-long-password", flow.password.value)
        assertNull(flow.error.value)
    }

    @Test
    fun `leaving the download page closes the field and forgets the code`() = run { scope ->
        val h = OwnDataHarness(scope) { refuse(HttpStatusCode.Unauthorized, "SECOND_FACTOR_REQUIRED") }
        val flow = ExportFlow(scope, h.api, { Lang.NL }) { MemoryExportFile() }
        flow.ask.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_REQUIRED"))
        flow.ask.setCode("123456")
        flow.leave()
        assertFalse(flow.ask.asked.value)
        assertEquals("", flow.ask.code.value)
    }

    @Test
    fun `an empty code once asked sends no download request`() = run { scope ->
        val h = OwnDataHarness(scope) { respond(ticket, HttpStatusCode.OK, json) }
        val flow = ExportFlow(scope, h.api, { Lang.NL }) { MemoryExportFile() }
        flow.ask.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_REQUIRED"))
        flow.setPassword("a-long-password")
        flow.submit()
        assertEquals(0, h.requests.size)
        assertEquals(CodeProblem.EMPTY, flow.ask.problem.value)
    }

    // ---- Account verwijderen

    @Test
    fun `a delete asks for the code keeps the password then sends it and closes the field`() = run { scope ->
        val script = Script(listOf({ it.refuse(HttpStatusCode.Unauthorized, "SECOND_FACTOR_REQUIRED") }, { it.respond("", HttpStatusCode.NoContent) }))
        val h = OwnDataHarness(scope) { script.next(this) }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.setPassword("a-long-password")
        flow.confirm().join()
        assertEquals("""{"password":"a-long-password"}""", h.bodies[0])
        assertTrue(flow.ask.asked.value)
        assertEquals("a-long-password", flow.password.value)
        assertNull(flow.error.value)
        assertEquals("tok", h.tokens.get(), "a refusal about the code clears nothing")
        flow.ask.setCode("654321")
        flow.confirm().join()
        assertEquals("""{"password":"a-long-password","code":"654321"}""", h.bodies[1])
        assertFalse(flow.ask.asked.value)
        assertEquals("", flow.password.value)
    }

    @Test
    fun `a server that cannot check the code says so in the field`() = run { scope ->
        val h = OwnDataHarness(scope) { refuse(HttpStatusCode.ServiceUnavailable, "SECRETS_KEY_MISSING") }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.ask.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_REQUIRED"))
        flow.setPassword("a-long-password")
        flow.ask.setCode("123456")
        flow.confirm().join()
        assertEquals(CodeProblem.KEY_MISSING, flow.ask.problem.value)
        assertTrue(flow.ask.asked.value)
        assertNull(flow.error.value)
        assertTrue(flow.ask.recovery.value, "the line says to use a recovery code: the field is the recovery field")
    }

    @Test
    fun `a missing server key opens the recovery field and a person already there stays`() {
        val missing = ApiException(ApiException.Kind.HTTP, 503, "SECRETS_KEY_MISSING")
        val ask = CodeAsk()
        assertTrue(ask.answered(missing))
        assertTrue(ask.recovery.value)
        assertEquals(CodeProblem.KEY_MISSING, ask.problem.value)
        ask.setCode("7K2M-9XQ4-T0VB-3HNP")
        assertTrue(ask.answered(missing))
        assertTrue(ask.recovery.value, "answered twice does not toggle back")
        val wrong = CodeAsk()
        wrong.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_INVALID"))
        assertFalse(wrong.recovery.value, "a wrong phone code stays the phone field")
    }

    @Test
    fun `opening the field takes no focus and reset puts the focus back to none`() {
        val ask = CodeAsk()
        ask.open()
        assertEquals(0, ask.focus.value)
        ask.toggleRecovery()
        assertTrue(ask.focus.value > 0)
        ask.reset()
        assertEquals(0, ask.focus.value)
        ask.open()
        assertEquals(0, ask.focus.value, "the second opening too")
    }

    @Test
    fun `a wrong password while the field is open clears the password and says so`() = run { scope ->
        val h = OwnDataHarness(scope) { refuse(HttpStatusCode.Unauthorized, "INVALID_CREDENTIALS") }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.ask.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_REQUIRED"))
        flow.setPassword("nope")
        flow.ask.setCode("123456")
        flow.confirm().join()
        assertEquals("", flow.password.value)
        assertEquals("", flow.ask.code.value, "the code is gone after every attempt")
        assertTrue(flow.error.value != null)
    }

    @Test
    fun `leaving the delete page closes the field`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("", HttpStatusCode.NoContent) }
        val flow = DeleteFlow(scope, h.api, h.auth)
        flow.ask.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_REQUIRED"))
        flow.leave()
        assertFalse(flow.ask.asked.value)
    }

    // ---- Wachtwoord wijzigen

    private fun PasswordForm.fill() { setCurrent("old-password-1"); setNew("a-long-new-password"); setRepeat("a-long-new-password") }

    @Test
    fun `a password change asks for the code keeps the three passwords then sends it`() = run { scope ->
        val script = Script(listOf({ it.refuse(HttpStatusCode.Unauthorized, "SECOND_FACTOR_REQUIRED") }, { it.respond("", HttpStatusCode.NoContent) }))
        val h = OwnDataHarness(scope) { script.next(this) }
        var changed = 0
        val form = PasswordForm(scope, h.api, initial = false) { changed++ }
        form.fill()
        form.save {}
        until("the first answer") { h.bodies.size == 1 && !form.saving.value }
        assertFalse(h.bodies[0].contains("code"), "the first body has no code field")
        assertTrue(form.ask.asked.value)
        assertEquals("old-password-1", form.current.value)
        assertEquals("a-long-new-password", form.new.value)
        assertEquals("a-long-new-password", form.repeat.value)
        assertNull(form.errorAt(dev.opencoach.mobile.state.Slot.TOP))
        form.ask.setCode("123 456")
        form.save {}
        until("the second answer") { h.bodies.size == 2 && !form.saving.value }
        assertTrue(h.bodies[1].endsWith(""","code":"123456"}"""), "the code is sent normalized once asked")
        assertEquals(1, changed)
        assertFalse(form.ask.asked.value)
        assertEquals("", form.current.value + form.new.value + form.repeat.value)
    }

    @Test
    fun `a password change with the field open and nothing typed sends nothing`() = run { scope ->
        val h = OwnDataHarness(scope) { respond("", HttpStatusCode.NoContent) }
        val form = PasswordForm(scope, h.api, initial = false) { }
        form.ask.answered(ApiException(ApiException.Kind.HTTP, 401, "SECOND_FACTOR_REQUIRED"))
        form.fill()
        form.save {}
        assertEquals(0, h.requests.size)
        assertEquals(CodeProblem.EMPTY, form.ask.problem.value)
    }

    @Test
    fun `the forced first password asks no code and never opens the field`() = run { scope ->
        val h = OwnDataHarness(scope) { refuse(HttpStatusCode.Unauthorized, "SECOND_FACTOR_REQUIRED") }
        val form = PasswordForm(scope, h.api, initial = true) { }
        form.fill()
        form.save {}
        until("the answer") { h.bodies.size == 1 && !form.saving.value }
        assertFalse(form.ask.asked.value)
        assertFalse(h.bodies[0].contains("code"))
    }

    @Test
    fun `the request bodies never print the code or the password`() {
        val shown = listOf(
            dev.opencoach.mobile.api.PasswordInputWithCode("old-password-1", "a-long-new-password", "123456").toString(),
            dev.opencoach.mobile.api.ExportRequestWithCode("old-password-1", "nl", "123456").toString(),
            dev.opencoach.mobile.api.DeleteRequestWithCode("old-password-1", "123456").toString(),
        ).joinToString(" ")
        assertFalse(shown.contains("123456") || shown.contains("password-1") || shown.contains("new-password"), shown)
    }
}

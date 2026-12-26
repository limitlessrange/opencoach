package dev.opencoach.mobile

import dev.opencoach.mobile.api.AccountState
import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.DeleteState
import dev.opencoach.mobile.export.ExportName
import dev.opencoach.mobile.export.ZipEnd
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.forms
import dev.opencoach.mobile.i18n.ownData
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.AccountText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0049 section 1.3 and the fixture `account.json`: every refusal says its one word; the account states decode; the zip end and the file name. */
class AccountTextTest {
    private val fixture = Json.parseToJsonElement(Fixtures.account).jsonObject

    private fun refusals(): List<JsonObject> = fixture.getValue("refusals").jsonArray.map { it.jsonObject }

    private fun wordOf(key: String, lang: Lang, minutes: Int): String = when (key) {
        "demo.readOnly" -> lang.forms["err.DEMO_READ_ONLY"]
        "account.tooMany" -> lang.ownData.fill("account.tooMany", "n" to minutes.toString())
        else -> lang.ownData[key]
    }

    @Test
    fun `every refusal of the fixture says its word in both languages`() {
        val rows = refusals()
        assertEquals(10, rows.size)
        for (row in rows) {
            val status = row.getValue("status").jsonPrimitive.int
            val code = row["code"]?.jsonPrimitive?.takeIf { it.isString }?.content
            val retry = row["retryAfter"]?.jsonPrimitive?.longOrNull
            val e = ApiException(ApiException.Kind.HTTP, status, code, retryAfterSeconds = retry)
            val minutes = retry?.let { AccountText.minutes(it) } ?: 0
            for (lang in listOf(Lang.NL, Lang.EN)) {
                assertEquals(
                    wordOf(row.getValue("word").jsonPrimitive.content, lang, minutes),
                    AccountText.message(AccountText.of(e), lang), "$status $code in ${lang.code}",
                )
            }
        }
    }

    @Test
    fun `a 429 reads its code before its status`() {
        val password = AccountText.of(ApiException(ApiException.Kind.HTTP, 429, "TOO_MANY_ATTEMPTS", retryAfterSeconds = 540))
        val limit = AccountText.of(ApiException(ApiException.Kind.HTTP, 429, "EXPORT_LIMIT", retryAfterSeconds = 43200))
        assertEquals(AccountProblem.TOO_MANY, password.problem)
        assertEquals(9, password.minutes)
        assertEquals(AccountProblem.EXPORT_LIMIT, limit.problem)
    }

    @Test
    fun `a 409 reads its code before its status`() {
        assertEquals(AccountProblem.EXPORT_BUSY, AccountText.of(ApiException(ApiException.Kind.HTTP, 409, "EXPORT_BUSY")).problem)
        assertEquals(AccountProblem.OWNER, AccountText.of(ApiException(ApiException.Kind.HTTP, 409, "OWNER_PROTECTED")).problem)
        assertEquals(AccountProblem.LAST_ADMIN, AccountText.of(ApiException(ApiException.Kind.HTTP, 409, "LAST_ADMIN")).problem)
    }

    @Test
    fun `a 404 without a code is an older server and a 404 with the ticket code is a failed download`() {
        assertEquals(AccountProblem.OLD_SERVER, AccountText.of(ApiException(ApiException.Kind.HTTP, 404)).problem)
        assertEquals(AccountProblem.DOWNLOAD_FAILED, AccountText.of(ApiException(ApiException.Kind.HTTP, 404, "EXPORT_TICKET_GONE")).problem)
    }

    @Test
    fun `no answer and a 502 are unreachable and a body that ended early is a failed download`() {
        assertEquals(AccountProblem.UNREACHABLE, AccountText.of(ApiException(ApiException.Kind.NETWORK)).problem)
        assertEquals(AccountProblem.UNREACHABLE, AccountText.of(ApiException(ApiException.Kind.HTTP, 502)).problem)
        assertEquals(AccountProblem.DOWNLOAD_FAILED, AccountText.forDownload(ApiException(ApiException.Kind.INVALID_RESPONSE, 200)).problem)
        assertEquals(AccountProblem.FAILED, AccountText.of(ApiException(ApiException.Kind.INVALID_RESPONSE, 200)).problem, "Tweede stap and Apparaten never say export.failed")
        assertEquals(AccountProblem.WRONG_PASSWORD, AccountText.forDownload(ApiException(ApiException.Kind.HTTP, 401, "INVALID_CREDENTIALS")).problem)
    }

    @Test
    fun `a password limit without Retry-After is the generic failure and not zero minutes`() {
        assertEquals(AccountProblem.FAILED, AccountText.of(ApiException(ApiException.Kind.HTTP, 429, "TOO_MANY_ATTEMPTS")).problem)
    }

    @Test
    fun `minutes round up and a single minute has its own sentence`() {
        assertEquals(1, AccountText.minutes(1))
        assertEquals(1, AccountText.minutes(60))
        assertEquals(2, AccountText.minutes(61))
        assertEquals(9, AccountText.minutes(540))
        val one = AccountText.of(ApiException(ApiException.Kind.HTTP, 429, "TOO_MANY_ATTEMPTS", retryAfterSeconds = 30))
        assertEquals(Lang.NL.ownData["account.tooManyOne"], AccountText.message(one, Lang.NL))
    }

    @Test
    fun `the account states of the fixture decode and an unknown one is UNKNOWN`() {
        val account = fixture.getValue("account").jsonObject
        assertEquals(DeleteState.ALLOWED, ApiJson.decodeFromString(AccountState.serializer(), account.getValue("allowed").toString()).delete)
        assertEquals(DeleteState.OWNER, ApiJson.decodeFromString(AccountState.serializer(), account.getValue("owner").toString()).delete)
        assertEquals(DeleteState.LAST_ADMIN, ApiJson.decodeFromString(AccountState.serializer(), account.getValue("lastAdmin").toString()).delete)
        assertEquals(DeleteState.UNKNOWN, ApiJson.decodeFromString(AccountState.serializer(), """{"delete":"SOMEONE_ELSE"}""").delete)
    }

    @Test
    fun `a request never prints its password`() {
        val request = dev.opencoach.mobile.api.ExportRequest("a-long-password", "nl")
        assertFalse(request.toString().contains("a-long-password"))
        assertFalse(dev.opencoach.mobile.api.DeleteRequest("a-long-password").toString().contains("a-long-password"))
    }

    @Test
    fun `the ticket of the fixture decodes`() {
        val ticket = ApiJson.decodeFromString(dev.opencoach.mobile.api.ExportTicket.serializer(), fixture.getValue("exportTicket").toString())
        assertEquals("q0Zt3m9Yk1p7uVbX2sQeR5wLhN8cJdGfA4iToBzKx6E", ticket.ticket)
        assertTrue(fixture.getValue("exportTicket").jsonObject.getValue("expiresAt").jsonPrimitive.content.endsWith("Z"))
    }

    @Test
    fun `a file name comes from Content-Disposition and anything unsafe is cut`() {
        assertEquals("opencoach-2026-12-22.zip", ExportName.from("attachment; filename=\"opencoach-2026-12-22.zip\""))
        assertEquals(ExportName.FALLBACK, ExportName.from(null))
        assertEquals(ExportName.FALLBACK, ExportName.from("attachment"))
        assertEquals(ExportName.FALLBACK, ExportName.from("attachment; filename=\"x.exe\""))
        val sneaky = ExportName.from("attachment; filename=\"../../etc/passwd.zip\"")
        assertFalse(sneaky.contains('/'), sneaky)
        assertFalse(sneaky.startsWith("."), sneaky)
    }

    @Test
    fun `a body is a whole zip only when it ends with the end record`() {
        val record = ByteArray(22).also { it[0] = 0x50; it[1] = 0x4B; it[2] = 0x05; it[3] = 0x06 }
        val whole = ZipEnd().also { it.push(ByteArray(100) { 1 }, 100); it.push(record, 22) }
        assertTrue(whole.isComplete())
        assertEquals(122L, whole.bytesSeen)
        val early = ZipEnd().also { it.push(ByteArray(100) { 1 }, 100) }
        assertFalse(early.isComplete())
        assertFalse(ZipEnd().isComplete())
    }

    @Test
    fun `the end record is found when it arrives in small pieces`() {
        val record = ByteArray(22).also { it[0] = 0x50; it[1] = 0x4B; it[2] = 0x05; it[3] = 0x06 }
        val end = ZipEnd()
        end.push(ByteArray(30) { 7 }, 30)
        for (i in record.indices step 5) end.push(record.copyOfRange(i, minOf(i + 5, 22)), minOf(5, 22 - i))
        assertTrue(end.isComplete())
    }
}

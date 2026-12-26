package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.AccountProblem
import dev.opencoach.mobile.text.SecondError
import dev.opencoach.mobile.text.SecondProblem
import dev.opencoach.mobile.text.SecondText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0049 section 3.6 and 3.7 (#47): the sentences and shapes of "Tweede stap" (key groups, codes left, the refusals of `second-factor.json`). */
class SecondTextTest {
    private val key = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test
    fun `the key is shown in groups of four and copied without spaces`() {
        assertEquals(listOf("GEZD", "GNBV", "GY3T", "QOJQ", "GEZD", "GNBV", "GY3T", "QOJQ"), SecondText.keyGroups(key))
        assertEquals(key, SecondText.keyToCopy("GEZD GNBV GY3T QOJQ GEZD GNBV GY3T QOJQ"))
        assertEquals(listOf("ABCD", "EF"), SecondText.keyGroups("ABCDEF"), "the last group may be shorter")
    }

    @Test
    fun `a recovery code is four groups and ten codes copy one per line`() {
        assertEquals(listOf("7K2M", "9XQ4", "T0VB", "3HNP"), SecondText.codeGroups("7K2M-9XQ4-T0VB-3HNP"))
        assertEquals("7K2M-9XQ4-T0VB-3HNP\nC5RD-8W1Z-JF6A-Y2SE", SecondText.codesToCopy(listOf("7K2M-9XQ4-T0VB-3HNP", "C5RD-8W1Z-JF6A-Y2SE")))
    }

    @Test
    fun `the codes left read as the ADR says for ten four three two one and none`() {
        assertEquals("Nog 10 herstelcodes over.", SecondText.codesLeft(10, Lang.NL))
        assertEquals("Nog 4 herstelcodes over.", SecondText.codesLeft(4, Lang.NL))
        assertEquals("Nog 3 herstelcodes over. Maak nieuwe.", SecondText.codesLeft(3, Lang.NL))
        assertEquals("Nog 2 herstelcodes over. Maak nieuwe.", SecondText.codesLeft(2, Lang.NL))
        assertEquals("Nog 1 herstelcode over. Maak nieuwe.", SecondText.codesLeft(1, Lang.NL))
        assertEquals("Je hebt geen herstelcodes meer. Maak nieuwe.", SecondText.codesLeft(0, Lang.NL))
        assertEquals("1 recovery code left. Make new ones.", SecondText.codesLeft(1, Lang.EN))
        assertEquals("You have no recovery codes left. Make new ones.", SecondText.codesLeft(0, Lang.EN))
    }

    @Test
    fun `on since names the day and a missing day says only on`() {
        assertEquals("De tweede stap staat aan sinds 22 december 2026.", SecondText.onSince("2026-12-22T12:00:00Z", Lang.NL))
        assertEquals("Aan", SecondText.onSince(null, Lang.NL))
    }

    private fun http(status: Int, code: String?) = ApiException(ApiException.Kind.HTTP, status, code)

    @Test
    fun `only the otpauth link is opened and the clipboard keeps a secret two minutes`() {
        assertTrue(SecondText.isOtpAuth("otpauth://totp/OpenCoach:sam?secret=ABC"))
        assertTrue(SecondText.isOtpAuth("OTPAUTH://totp/x"))
        assertFalse(SecondText.isOtpAuth("https://evil.example/otpauth://"))
        assertFalse(SecondText.isOtpAuth("tel:112"))
        assertFalse(SecondText.isOtpAuth(""))
        assertEquals(120, SecondText.CLIPBOARD_SECONDS)
    }

    @Test
    fun `every refusal of the fixture has its word`() {
        assertEquals(SecondProblem.WRONG, SecondText.of(http(401, "SECOND_FACTOR_INVALID")).problem)
        assertEquals(SecondProblem.EXPIRED, SecondText.of(http(409, "SECOND_FACTOR_NOT_STARTED")).problem)
        assertEquals(SecondProblem.NO_KEY, SecondText.of(http(503, "SECRETS_KEY_MISSING"), atSetup = true).problem)
        assertEquals(SecondProblem.ACCOUNT, SecondText.of(http(503, "SECRETS_KEY_MISSING")).problem, "only setup has the no-key word")
        assertEquals(AccountProblem.WRONG_PASSWORD, SecondText.of(http(401, "INVALID_CREDENTIALS")).account?.problem)
        assertEquals("Deze code klopt niet of is al gebruikt. Wacht op de volgende code en probeer het opnieuw.", SecondText.message(SecondError(SecondProblem.WRONG), Lang.NL))
        assertEquals("Vul de code in.", SecondText.message(SecondError(SecondProblem.EMPTY), Lang.NL))
        assertEquals("Dat duurde te lang. Begin opnieuw.", SecondText.message(SecondError(SecondProblem.EXPIRED), Lang.NL))
        assertEquals("This server cannot store secrets. Ask the admin to look into it.", SecondText.message(SecondError(SecondProblem.NO_KEY), Lang.EN))
    }
}

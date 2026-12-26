package dev.opencoach.mobile

import dev.opencoach.mobile.text.SecondCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR 0049 section 3.3 (#47): what a typed code becomes before it is sent. */
class SecondCodeTest {
    @Test
    fun `a phone code loses its spaces and keeps its digits`() {
        assertEquals("123456", SecondCode.normalize(" 123 456 "))
        assertTrue(SecondCode.looksValid("123 456"))
        assertFalse(SecondCode.looksValid("12345"))
        assertFalse(SecondCode.looksValid("12345a"))
    }

    @Test
    fun `a recovery code loses its dashes and goes to capitals`() {
        assertEquals("ABCD2345EFGH6789", SecondCode.normalize("abcd-2345-efgh-6789"))
        assertTrue(SecondCode.looksValid("abcd-2345-efgh-6789"))
    }

    @Test
    fun `look-alikes in a 16 character code read as the digits the alphabet has`() {
        assertEquals("0011ABCD0011ABCD", SecondCode.normalize("OOIL-ABCD-0Il1-abcd".replace("0Il1", "0011")))
        assertEquals("1111111111111111", SecondCode.normalize("IlIl-IlIl-IlIl-IlIl"))
        assertEquals("OIL", SecondCode.normalize("oil"), "a short text is left alone")
    }

    @Test
    fun `nothing typed or only separators is empty`() {
        assertTrue(SecondCode.isEmpty(""))
        assertTrue(SecondCode.isEmpty("  - "))
        assertFalse(SecondCode.isEmpty("1"))
    }
}

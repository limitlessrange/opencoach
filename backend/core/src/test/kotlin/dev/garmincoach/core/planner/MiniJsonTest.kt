package dev.garmincoach.core.planner

import dev.garmincoach.core.json.MiniJson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** The JSON reader and writer of core (no JSON library there): strict where model output is untrusted. */
class MiniJsonTest {

    private fun fails(text: String) = assertThat(runCatching { MiniJson.parse(text) }.exceptionOrNull()).describedAs(text).isInstanceOf(MiniJson.ParseException::class.java)

    @Test
    fun `values round trip, escapes included`() {
        val text = MiniJson.write(mapOf("a" to listOf(1, 2.5, null, true), "s" to "quote \" slash \\ line\nend \u0001", "n" to mapOf<String, Any?>()))
        val back = MiniJson.parse(text) as Map<*, *>
        assertThat(back["a"]).isEqualTo(listOf(BigDecimal("1"), BigDecimal("2.5"), null, true))
        assertThat(back["s"]).isEqualTo("quote \" slash \\ line\nend \u0001")
    }

    @Test
    fun `a code fence or prose around the object is tolerated, an array is not an object`() {
        assertThat(MiniJson.parseObjectLeniently("```json\n{\"x\": 1}\n```")).containsEntry("x", BigDecimal.ONE)
        assertThat(MiniJson.parseObjectLeniently("Sure! {\"x\": 1} Enjoy")).isNotNull()
        assertThat(MiniJson.parseObjectLeniently("[1]")).isNull()
    }

    @Test
    fun `broken input is refused`() {
        for (bad in listOf("", "{", "[1,]", "{\"a\":}", "{'a':1}", "nul", "\"abc", "{\"a\":1} x", "[".repeat(100))) fails(bad)
    }

    @Test
    fun `unicode escapes need exactly four hex digits, no sign`() {
        assertThat(MiniJson.parse("\"\\u0041\\u00e9\"")).isEqualTo("Aé")
        for (bad in listOf("\"\\u+041\"", "\"\\u-001\"", "\"\\u00\"", "\"\\u00zz\"", "\"\\u 041\"")) fails(bad)
    }

    @Test
    fun `numbers follow RFC 8259`() {
        assertThat(MiniJson.parse("[0, -1, 1.5e3, 10, 0.5]")).isEqualTo(listOf("0", "-1", "1.5e3", "10", "0.5").map { BigDecimal(it) })
        for (bad in listOf("1.", "01", "-", ".5", "1e", "+1", "--1", "1.2.3")) fails(bad)
    }

    @Test
    fun `an unpaired surrogate is refused and a pair is kept`() {
        assertThat(MiniJson.parse("\"\\ud83d\\ude00\"")).isEqualTo("\uD83D\uDE00")
        fails("\"\\ud83d\"")
        fails("\"\\ude00\"")
        fails("\"\\ud83dx\"")
    }
}

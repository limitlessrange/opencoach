package dev.opencoach.app.coach.cost

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.math.BigDecimal
import java.time.LocalDate

/** ADR 0043 section 4 and C4, C5: the price table, the matching of a model id and the LOCAL check. */
class ModelPricesTest {
    private val today = LocalDate.of(2026, 12, 13)

    private fun price(model: String, on: LocalDate = today): Pair<String, String>? =
        ModelPrices.lookup(model, on)?.let { it.inputUsdPerMillion.toPlainString() to it.outputUsdPerMillion.toPlainString() }

    @ParameterizedTest
    @CsvSource(
        "gemini-3.5-flash-lite, 0.30, 2.50",
        "gemini-3.1-flash-lite, 0.25, 1.50",
        "gemini-2.5-flash-lite, 0.10, 0.40",
        "gemini-3.1-pro, 2.00, 12.00",
        "gpt-5.4, 2.50, 15",
        "gpt-4o-mini, 0.15, 0.60",
        "claude-sonnet-4-6, 3, 15",
        "claude-haiku-4-5, 1, 5",
        "claude-opus-5, 5, 25",
    )
    fun `a table id is priced exactly`(model: String, input: String, output: String) {
        assertThat(price(model)).isEqualTo(input to output)
    }

    @ParameterizedTest
    @CsvSource(
        "models/gemini-3.5-flash-lite, 0.30",
        "~gemini-3.5-flash-lite, 0.30",
        "google/gemini-3.5-flash-lite, 0.30",
        "openai/gpt-4o-mini, 0.15",
        "anthropic/claude-sonnet-4.6, 3",
        "  Gemini-3.5-Flash-Lite  , 0.30",
        "models/google/gemini-3.5-flash-lite, 0.30",
    )
    fun `models prefix, tilde, one vendor segment, case and spaces are normalised away`(model: String, input: String) {
        assertThat(price(model)?.first).isEqualTo(input)
    }

    @Test
    fun `only one vendor segment is stripped`() {
        assertThat(price("google/openai/gpt-4o-mini")).isNull()
        assertThat(price("  Models/Google/Gemini-3.5-Flash-Lite \n")).describedAs("spaces and case").isEqualTo("0.30" to "2.50")
    }

    @Test
    fun `a dot becomes a dash for claude ids only, Gemini and GPT ids keep their dots`() {
        assertThat(ModelPrices.normalise("anthropic/claude-sonnet-4.6")).isEqualTo("claude-sonnet-4-6")
        assertThat(ModelPrices.normalise("claude-haiku-4.5")).isEqualTo("claude-haiku-4-5")
        assertThat(ModelPrices.normalise("gemini-3.5-flash-lite")).isEqualTo("gemini-3.5-flash-lite")
        assertThat(ModelPrices.normalise("openai/gpt-5.4-mini")).isEqualTo("gpt-5.4-mini")
        assertThat(price("gemini-3-5-flash-lite")).describedAs("Gemini with dashes is another id").isNull()
        assertThat(price("gpt-5-4")).isNull()
    }

    @Test
    fun `a dated or preview suffix matches the key, and nothing else does`() {
        assertThat(price("claude-haiku-4-5-20251001")).isEqualTo("1" to "5")
        assertThat(price("anthropic/claude-haiku-4.5-20251001")).isEqualTo("1" to "5")
        assertThat(price("gpt-4o-mini-2024-07-18")).isEqualTo("0.15" to "0.60")
        assertThat(price("gemini-3-flash-preview")).isEqualTo("0.50" to "3.00")
        assertThat(price("gemini-3-flash-preview-09-2025")).isEqualTo("0.50" to "3.00")
        assertThat(price("gemini-3.1-pro-preview")).isEqualTo("2.00" to "12.00")
        assertThat(price("gemini-3.5-flash-lite-latest")).isEqualTo("0.30" to "2.50")
        assertThat(price("gemini-3.5-flash-lite-exp")).isEqualTo("0.30" to "2.50")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "gemini-2.5-flash", // not on the page: not in the table (and not a prefix match of -flash-lite)
            "gemini-2.5-pro", "gemini-2.0-flash", "gemini-3.5-flash", "gemini-3.5-flash-lite-big",
            "gpt-5.4-pro", "gpt-5.4-turbo", "gpt-4o-audio-preview", "gpt-4", "gpt-5",
            "claude-opus-5-fast", "claude-sonnet-4", "claude-opus-4", "claude-mythos-5", "claude-sonnet-5-5-fast",
            "claude-sonnet-5-6", "claude-opus-5-6", "claude-sonnet-4-6-1", "claude-haiku-4-5-2025", // C16: a claude- version number is no suffix, only an 8-digit date is
            "llama3.1:8b", "sonar", "", "  ", "google/",
        ],
    )
    fun `an id that is not a key plus version-only parts is unknown`(model: String) {
        assertThat(price(model)).describedAs(model).isNull()
    }

    @Test
    fun `a longer key is never swallowed by a shorter one`() {
        assertThat(price("gemini-3.5-flash-lite")).isEqualTo("0.30" to "2.50")
        assertThat(price("gemini-2.5-flash-lite")).isEqualTo("0.10" to "0.40")
        assertThat(price("gpt-5.4-mini")).describedAs("not gpt-5.4").isEqualTo("0.75" to "4.50")
        assertThat(price("gpt-5.4-nano")).isEqualTo("0.20" to "1.25")
        assertThat(price("gpt-4.1-mini")).isEqualTo("0.40" to "1.60")
        assertThat(price("gpt-4o-mini")).describedAs("not gpt-4o").isEqualTo("0.15" to "0.60")
        assertThat(price("claude-opus-5-5")).describedAs("not claude-opus-5 plus the part 5").isEqualTo("4" to "20")
        assertThat(price("claude-sonnet-5-5")).isEqualTo("2" to "10")
        assertThat(price("claude-fable-5-2")).describedAs("not claude-fable-5 plus the part 2").isEqualTo("8" to "40")
        assertThat(price("claude-fable-5-1")).isEqualTo("10" to "50")
        assertThat(price("claude-fable-5")).isEqualTo("10" to "50")
        assertThat(price("claude-opus-5-5-20270101")).isEqualTo("4" to "20")
        assertThat(price("claude-opus-5-20270101")).isEqualTo("5" to "25")
    }

    @Test
    fun `the 2027 rows win from 2027-01-01 by the date given`() {
        assertThat(price("gemini-3.8-flash", LocalDate.of(2026, 12, 31))).isEqualTo("0.75" to "3.75")
        assertThat(price("gemini-3.8-flash", LocalDate.of(2027, 1, 1))).isEqualTo("1.50" to "7.50")
        assertThat(price("gemini-3.6-flash", LocalDate.of(2026, 12, 31))).isEqualTo("0.75" to "3.75")
        assertThat(price("gemini-3.6-flash-preview", LocalDate.of(2027, 6, 1))).isEqualTo("1.50" to "7.50")
        assertThat(price("gemini-3.5-flash-lite", LocalDate.of(2027, 6, 1))).describedAs("a row without a from date does not change").isEqualTo("0.30" to "2.50")
    }

    @Test
    fun `the models Perplexity hosts are priced, with and without its prefix (C19)`() {
        assertThat(price("perplexity/glm-5.3-flash")).isEqualTo("0.15" to "0.50")
        assertThat(price("perplexity/glm-5.3")).isEqualTo("1.40" to "4.40")
        assertThat(price("glm-5.3-flash")).isEqualTo("0.15" to "0.50")
    }

    @Test
    fun `a row carries its cached-input price, by date too, and a row without one says so (C19)`() {
        fun cached(model: String, on: LocalDate = today) = ModelPrices.lookup(model, on)?.cachedInputUsdPerMillion?.toPlainString()

        assertThat(cached("google/gemini-3.5-flash-lite")).isEqualTo("0.03")
        assertThat(cached("gemini-3.8-flash", LocalDate.of(2026, 12, 31))).isEqualTo("0.075")
        assertThat(cached("gemini-3.8-flash", LocalDate.of(2027, 1, 1))).isEqualTo("0.15")
        assertThat(cached("perplexity/glm-5.3-flash")).isEqualTo("0.03")
        assertThat(cached("claude-sonnet-5-5")).isNull()
    }

    @Test
    fun `the prices-as-of date and the exchange rate are the ones of the ADR`() {
        assertThat(ModelPrices.PRICES_AS_OF).isEqualTo(LocalDate.of(2026, 12, 13))
        assertThat(ModelPrices.USD_TO_EUR).isEqualByComparingTo(BigDecimal("0.9242"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "http://localhost:11434/v1/", "http://LOCALHOST/v1/", "http://127.0.0.1:1234/v1/", "http://127.5.5.5/", "http://[::1]:8080/v1/",
            "http://192.168.1.20:8000/v1/", "http://10.0.0.5/v1/", "http://172.16.4.4/v1/", "http://169.254.1.1/v1/", "http://[fe80::1]/v1/", "http://[fd12:3456::1]/v1/",
            "http://[fc00::1]/v1/", "http://host.docker.internal:11434/v1/", "http://ollama:11434/v1/", "http://nas.local/v1/", "http://box.lan/v1/",
            "http://gpu.internal/v1/", "http://router.home.arpa/v1/", "http://100.64.0.1/v1/", "http://100.100.100.100/v1/", "http://100.127.255.255/v1/",
        ],
    )
    fun `a local address is local`(url: String) {
        assertThat(ModelPrices.isLocal(url)).describedAs(url).isTrue()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://generativelanguage.googleapis.com/v1beta/openai/", "https://api.openai.com/v1/", "http://8.8.8.8/v1/", "http://172.32.0.1/", "http://[2001:db8::1]/",
            "http://localhost.evil.com/v1/", "https://local.example.com/", "https://api.perplexity.ai/", "http://999.1.1.1/", "http://[fe00::1]/",
            "http://100.63.255.255/v1/", "http://100.128.0.1/v1/", "http://101.64.0.1/v1/",
            "http://134744072/v1/", "http://0x08080808/v1/", "http://2130706433/v1/",
            "not a url", "", "http:///x",
        ],
    )
    fun `a public host, an unparsable address and a lookalike are not local`(url: String) {
        assertThat(ModelPrices.isLocal(url)).describedAs(url).isFalse()
    }

    @Test
    fun `no base address is not local`() {
        assertThat(ModelPrices.isLocal(null)).isFalse()
    }
}

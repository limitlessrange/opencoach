package dev.garmincoach.app.coach.cost

import java.math.BigDecimal
import java.net.InetAddress
import java.net.URI
import java.time.LocalDate

/** USD per million tokens (ADR 0043 section 4). [cachedInputUsdPerMillion] (C19): input the provider read from its prompt cache; null = the normal input price. */
data class Price(val inputUsdPerMillion: BigDecimal, val outputUsdPerMillion: BigDecimal, val cachedInputUsdPerMillion: BigDecimal? = null)

/**
 * ADR 0043 section 4 (C4, C5): the built-in price table, the model id matching and the LOCAL check. Standard tier, base prompt rates, USD per
 * million tokens. A changed or new row needs its provider's source URL and the date it was read in the same change; [PRICES_AS_OF] is the oldest
 * date on which all rows were read.
 *
 * Cached-input prices and the `glm` rows (C19, read 2026-12-15): the Google page below and `https://docs.perplexity.ai/docs/orchestrator/models`.
 * Other sources (all read 2026-12-13): Google `https://aistudio.google.com/docs/pricing` (output includes thinking tokens); OpenAI
 * `https://developers.openai.com/api/docs/pricing` (Standard tier, up to 272K input); Anthropic `https://platform.claude.com/docs/en/about-claude/pricing`
 * and the API ids from `https://platform.claude.com/docs/en/about-claude/models/overview`; OpenRouter ids `https://openrouter.ai/anthropic`.
 */
object ModelPrices {
    val PRICES_AS_OF: LocalDate = LocalDate.of(2026, 12, 13)

    /** ECB reference rate of 2026-12-11: 1 EUR = 1.0820 USD. */
    val USD_TO_EUR: BigDecimal = BigDecimal("0.9242")

    /** A price that applies from [from] on (null = always); the row with the latest `from` on or before the day wins. */
    private class Row(val key: String, input: String, output: String, val from: LocalDate? = null, cached: String? = null) {
        val price = Price(BigDecimal(input), BigDecimal(output), cached?.let(::BigDecimal))
    }

    private val FROM_2027 = LocalDate.of(2027, 1, 1)

    private val TABLE: List<Row> = listOf(
        // Google (source: aistudio.google.com/docs/pricing; ids on the page carry `-preview` for some, matched by the suffix rule)
        Row("gemini-3.8-flash", "0.75", "3.75", cached = "0.075"), Row("gemini-3.8-flash", "1.50", "7.50", FROM_2027, cached = "0.15"),
        Row("gemini-3.6-flash", "0.75", "3.75", cached = "0.075"), Row("gemini-3.6-flash", "1.50", "7.50", FROM_2027, cached = "0.15"),
        Row("gemini-3.5-flash-lite", "0.30", "2.50", cached = "0.03"),
        Row("gemini-3.1-flash-lite", "0.25", "1.50", cached = "0.025"),
        Row("gemini-3-flash", "0.50", "3.00"),
        Row("gemini-3.1-pro", "2.00", "12.00"), // up to 200k input
        Row("gemini-2.5-flash-lite", "0.10", "0.40", cached = "0.01"),
        Row("gemini-4-hydrogen", "1.50", "7.50", cached = "0.075"),
        // Hosted by Perplexity (source: docs.perplexity.ai/docs/orchestrator/models)
        Row("glm-5.3", "1.40", "4.40", cached = "0.26"),
        Row("glm-5.3-flash", "0.15", "0.50", cached = "0.03"), // free through 2026-12-15
        // OpenAI (source: developers.openai.com/api/docs/pricing; no -pro, chat-latest, codex or search models)
        Row("gpt-6.3-astra", "8", "40"), Row("gpt-6.2-astra", "8", "40"), Row("gpt-6-astra", "10", "50"),
        Row("gpt-6.2-sol", "2", "10"), Row("gpt-6.1-sol", "2", "10"), Row("gpt-6-sol", "2", "10"),
        Row("gpt-6.1-terra", "1", "5"), Row("gpt-6-luna", "0.10", "0.50", cached = "0.01"),
        Row("gpt-5.6-sol", "5", "30"), Row("gpt-5.6-terra", "2", "12"), Row("gpt-5.6-luna", "0.20", "1.20", cached = "0.02"),
        Row("gpt-5.5", "5", "30"), Row("gpt-5.4", "2.50", "15"),
        Row("gpt-5.4-mini", "0.75", "4.50", cached = "0.075"), Row("gpt-5.4-nano", "0.20", "1.25", cached = "0.02"),
        Row("gpt-5.2", "1.75", "14"), Row("gpt-5.1", "1.25", "10"),
        Row("gpt-4.1", "2", "8"), Row("gpt-4.1-mini", "0.40", "1.60"), Row("gpt-4o", "2.50", "10"), Row("gpt-4o-mini", "0.15", "0.60"),
        // Anthropic (sources: platform.claude.com pricing and models overview; ids after normalising `.` to `-`; no Mythos, retired or fast models)
        Row("claude-fable-5-2", "8", "40"), Row("claude-fable-5-1", "10", "50"), Row("claude-fable-5", "10", "50"),
        Row("claude-opus-5-5", "4", "20"), Row("claude-opus-5", "5", "25"),
        Row("claude-opus-4-8", "5", "25"), Row("claude-opus-4-7", "5", "25"), Row("claude-opus-4-6", "5", "25"), Row("claude-opus-4-5", "5", "25"),
        Row("claude-sonnet-5-5", "2", "10"), Row("claude-sonnet-5", "2", "10"), Row("claude-sonnet-4-6", "3", "15"),
        Row("claude-haiku-5-5", "0.10", "0.50"), // prompts up to 100k; the coach's are far below
        Row("claude-haiku-4-5", "1", "5"),
    )

    private val SUFFIX_WORDS = setOf("preview", "latest", "exp")

    /** The id as the table knows it (C4): trimmed, lowercase, no `models/`, no `~`, ONE leading `<vendor>/`; `.` becomes `-` for `claude-` ids only. */
    fun normalise(model: String): String {
        var id = model.trim().lowercase().removePrefix("models/").removePrefix("~")
        id = id.substringAfter('/', id) // one vendor segment: `google/`, `openai/`, `anthropic/`
        return if (id.startsWith("claude-")) id.replace('.', '-') else id
    }

    /**
     * The table price of [model] on [on], or null. A key matches when the normalised id equals it or is the key followed only by `-` parts that are
     * `preview`, `latest`, `exp` or digits. Where several keys match (`claude-sonnet-5-5` also looks like `claude-sonnet-5` plus the part `5`) the
     * longest key wins.
     */
    fun lookup(model: String, on: LocalDate): Price? {
        val id = normalise(model)
        val key = TABLE.map { it.key }.distinct().filter { matches(id, it) }.maxByOrNull { it.length } ?: return null
        return TABLE.filter { it.key == key && (it.from == null || !it.from.isAfter(on)) }.maxWith(compareBy { it.from ?: LocalDate.MIN }).price
    }

    private fun matches(id: String, key: String): Boolean {
        if (id == key) return true
        if (!id.startsWith("$key-")) return false
        val anthropic = key.startsWith("claude-") // C16: there a version number is no suffix, only an 8-digit date is
        return id.substring(key.length + 1).split('-').all {
            it in SUFFIX_WORDS || (it.isNotEmpty() && it.all(Char::isDigit) && (!anthropic || it.length == DATE_DIGITS))
        }
    }

    private const val DATE_DIGITS = 8

    /**
     * LOCAL (C5): the base host is `localhost`, an IP literal that is loopback, site-local, link-local or unique-local (fc00::/7),
     * `host.docker.internal`, a name without a dot, or ends in `.local`, `.lan`, `.internal` or `.home.arpa`. No DNS lookup; an unparsable
     * address is not local.
     */
    fun isLocal(baseUrl: String?): Boolean {
        val host = try {
            baseUrl?.trim()?.let { URI(it).host }
        } catch (_: java.net.URISyntaxException) {
            null
        }?.lowercase()?.removeSurrounding("[", "]")?.trimEnd('.') ?: return false
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "host.docker.internal" || !host.contains('.') && !host.contains(':')) return true
        if (IPV4.matches(host) || host.contains(':')) return literalIsLocal(host)
        return LOCAL_SUFFIXES.any { host.endsWith(it) }
    }

    private fun literalIsLocal(host: String): Boolean {
        val address = try {
            InetAddress.getByName(host) // an IP literal: parsed, never resolved
        } catch (_: java.net.UnknownHostException) {
            return false
        }
        val uniqueLocal = address.address.size == IPV6_BYTES && (address.address[0].toInt() and UNIQUE_LOCAL_MASK) == UNIQUE_LOCAL_PREFIX
        return address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress || uniqueLocal
    }

    private val IPV4 = Regex("""(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}""")
    private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".internal", ".home.arpa")
    private const val IPV6_BYTES = 16
    private const val UNIQUE_LOCAL_MASK = 0xfe
    private const val UNIQUE_LOCAL_PREFIX = 0xfc
}

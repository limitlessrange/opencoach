package dev.garmincoach.garmin.buildtools

import java.net.URI

/**
 * Build-time only (ADR 0039 phase 3, P1): finds Garmin's Personal API spec inside the public developer docs site.
 * The Swagger page loads a content-hashed Gatsby bundle that holds the spec as a `JSON.parse('...')` string literal.
 * Nothing is executed: the literal is read and unescaped as a JavaScript string by plain code.
 *
 * JDK only. The same source is compiled by `buildSrc` (the Gradle task) and by the `garmin-client` test source set
 * (its unit tests), so it must not use Jackson: the caller says which literal is the spec.
 */
object SpecExtractor {
    private val scriptSrc = Regex(
        """<script[^>]*\ssrc="([^"]*component---src-pages-gc-developer-program-personal-swagger-docs-js-[A-Za-z0-9]+\.js)"""",
    )
    private const val JSON_PARSE = "JSON.parse('"

    /** The URL of the swagger page's component script, resolved against [pageUrl]. */
    fun scriptUrl(html: String, pageUrl: URI): URI {
        val src = scriptSrc.find(html)?.groupValues?.get(1)
            ?: throw SpecExtractionException(
                "No component---src-pages-gc-developer-program-personal-swagger-docs-js-*.js script in the Swagger page " +
                    "($pageUrl): Garmin changed its docs site, adapt SpecExtractor.",
            )
        val resolved = pageUrl.resolve(src)
        if (resolved.scheme != "https" || !resolved.host.equals(pageUrl.host, ignoreCase = true)) {
            throw SpecExtractionException("The swagger script $resolved is not https on the docs page's host (${pageUrl.host}): refusing to fetch it.")
        }
        return resolved
    }

    /** Every `JSON.parse('...')` string literal in [js], unescaped, in order of appearance. */
    fun jsonParseLiterals(js: String): List<String> {
        val literals = mutableListOf<String>()
        var from = 0
        while (true) {
            val start = js.indexOf(JSON_PARSE, from)
            if (start < 0) return literals
            val bodyStart = start + JSON_PARSE.length
            val end = endOfLiteral(js, bodyStart) ?: return literals
            literals += unescapeJsString(js.substring(bodyStart, end))
            from = end + 1
        }
    }

    /** The first literal of [js] that [isSpec] accepts; a clear error when there is none. */
    fun extractSpec(js: String, isSpec: (String) -> Boolean): String =
        jsonParseLiterals(js).firstOrNull(isSpec)
            ?: throw SpecExtractionException(
                "No JSON.parse('...') literal in the script is the Garmin Personal API spec: " +
                    "Garmin changed its docs site, adapt SpecExtractor.",
            )

    /** Index of the closing, unescaped single quote at or after [from]; null when the literal never ends. */
    private fun endOfLiteral(js: String, from: Int): Int? {
        var i = from
        while (i < js.length) {
            when (js[i]) {
                '\\' -> i += 2
                '\'' -> return i
                else -> i++
            }
        }
        return null
    }

    /** The value of a JavaScript string literal body (between the quotes), as the JS engine would read it. */
    fun unescapeJsString(body: String): String {
        val out = StringBuilder(body.length)
        var i = 0
        while (i < body.length) {
            val c = body[i]
            if (c != '\\' || i + 1 >= body.length) {
                out.append(c)
                i++
                continue
            }
            val next = body[i + 1]
            i += 2
            when (next) {
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'v' -> out.append('\u000B')
                '0' -> out.append('\u0000')
                'x' -> {
                    out.append(hex(body, i, 2).toChar())
                    i += 2
                }
                'u' -> if (i < body.length && body[i] == '{') {
                    val close = body.indexOf('}', i)
                    if (close < 0) throw SpecExtractionException("Unterminated \\u{...} escape in the script")
                    out.appendCodePoint(body.substring(i + 1, close).toInt(16))
                    i = close + 1
                } else {
                    out.append(hex(body, i, 4).toChar())
                    i += 4
                }
                '\n' -> Unit // line continuation
                '\r' -> if (i < body.length && body[i] == '\n') i++
                else -> out.append(next) // \' \" \\ \/ and every other escaped character stand for themselves
            }
        }
        return out.toString()
    }

    private fun hex(body: String, from: Int, length: Int): Int {
        if (from + length > body.length) throw SpecExtractionException("Truncated hex escape in the script")
        return body.substring(from, from + length).toIntOrNull(16)
            ?: throw SpecExtractionException("Invalid hex escape in the script: ${body.substring(from, from + length)}")
    }
}

class SpecExtractionException(message: String) : RuntimeException(message)

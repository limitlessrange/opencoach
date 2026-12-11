package dev.garmincoach.core.json

import java.math.BigDecimal

/**
 * A small JSON reader and writer for the planner: the context goes to the model as text and the model's reply comes
 * back as text (ADR 0021 section 1), and core carries no JSON library. Values read are `Map<String, Any?>`,
 * `List<Any?>`, `String`, `BigDecimal`, `Boolean` or null. Strict RFC 8259 for numbers and `\u` escapes, with two
 * stricter rules of its own: an unpaired surrogate in a string and a nesting depth over 40 are refused.
 */
object MiniJson {
    class ParseException(message: String) : RuntimeException(message)

    private const val MAX_DEPTH = 40
    private val HEX = ('0'..'9') + ('a'..'f') + ('A'..'F')
    private val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

    private fun hasLoneSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                Character.isHighSurrogate(c) -> if (i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) i++ else return true
                Character.isLowSurrogate(c) -> return true
            }
            i++
        }
        return false
    }

    fun parse(text: String): Any? {
        val p = Reader(text)
        p.skip()
        val value = p.value(0)
        p.skip()
        if (!p.atEnd()) throw ParseException("unexpected text after the JSON value")
        return value
    }

    /** The JSON object in [text], tolerating a code fence or prose around it (models do that). Null when there is none. */
    fun parseObjectLeniently(text: String): Map<String, Any?>? {
        val trimmed = text.trim()
        val candidates = listOfNotNull(trimmed, trimmed.indexOf('{').takeIf { it >= 0 }?.let { s -> trimmed.lastIndexOf('}').takeIf { it > s }?.let { trimmed.substring(s, it + 1) } })
        for (c in candidates) {
            val parsed = try { parse(c) } catch (_: ParseException) { null }
            @Suppress("UNCHECKED_CAST")
            if (parsed is Map<*, *>) return parsed as Map<String, Any?>
        }
        return null
    }

    fun quote(s: String): String {
        val out = StringBuilder(s.length + 2).append('"')
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> out.append(c)
            }
        }
        return out.append('"').toString()
    }

    /** Writes [value] (null, Boolean, Number, String, Map, Iterable, Enum, anything else by `toString`). */
    fun write(value: Any?): String = StringBuilder().also { write(it, value) }.toString()

    private fun write(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Boolean -> out.append(value)
            is Int, is Long -> out.append(value)
            is Double -> out.append(if (value.isNaN() || value.isInfinite()) "null" else BigDecimal.valueOf(value).stripTrailingZeros().toPlainString())
            is Number -> out.append(value)
            is String -> out.append(quote(value))
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) out.append(',')
                    first = false
                    out.append(quote(k.toString())).append(':')
                    write(out, v)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (v in value) {
                    if (!first) out.append(',')
                    first = false
                    write(out, v)
                }
                out.append(']')
            }
            else -> out.append(quote(value.toString()))
        }
    }

    private class Reader(private val s: String) {
        private var i = 0

        fun atEnd() = i >= s.length

        fun skip() {
            while (i < s.length && s[i].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) i++
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw ParseException("nested too deeply")
            if (atEnd()) throw ParseException("unexpected end")
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw ParseException("unexpected character")
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) throw ParseException("unexpected token")
            i += word.length
            return v
        }

        private fun obj(depth: Int): Map<String, Any?> {
            i++
            val map = LinkedHashMap<String, Any?>()
            skip()
            if (peek() == '}') { i++; return map }
            while (true) {
                skip()
                if (peek() != '"') throw ParseException("expected a key")
                val k = str()
                skip()
                if (peek() != ':') throw ParseException("expected ':'")
                i++
                skip()
                map[k] = value(depth + 1)
                skip()
                when (peek()) {
                    ',' -> i++
                    '}' -> { i++; return map }
                    else -> throw ParseException("expected ',' or '}'")
                }
            }
        }

        private fun arr(depth: Int): List<Any?> {
            i++
            val list = ArrayList<Any?>()
            skip()
            if (peek() == ']') { i++; return list }
            while (true) {
                skip()
                list += value(depth + 1)
                skip()
                when (peek()) {
                    ',' -> i++
                    ']' -> { i++; return list }
                    else -> throw ParseException("expected ',' or ']'")
                }
            }
        }

        private fun str(): String {
            i++
            val out = StringBuilder()
            while (true) {
                if (atEnd()) throw ParseException("unterminated string")
                val c = s[i++]
                when {
                    c == '"' -> return out.toString().also { if (hasLoneSurrogate(it)) throw ParseException("unpaired surrogate") }
                    c == '\\' -> {
                        if (atEnd()) throw ParseException("unterminated string")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000c')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > s.length || !s.substring(i, i + 4).all { it in HEX }) throw ParseException("bad escape")
                                out.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> throw ParseException("bad escape")
                        }
                    }
                    c < ' ' -> throw ParseException("control character in string")
                    else -> out.append(c)
                }
            }
        }

        private fun num(): BigDecimal {
            val start = i
            while (!atEnd() && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val text = s.substring(start, i)
            if (!NUMBER.matches(text)) throw ParseException("bad number")
            return text.toBigDecimalOrNull() ?: throw ParseException("bad number")
        }

        private fun peek(): Char = if (atEnd()) throw ParseException("unexpected end") else s[i]
    }
}

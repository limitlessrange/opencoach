package dev.garmincoach.garmin

import tools.jackson.databind.JsonNode

/**
 * Renders the structure of a JSON record: field names and JSON types only, never a value. Used for the WARN line when
 * a record cannot be mapped (see `agent-os/standards/global/secrets.md`: health data stays out of logs).
 *
 * `{a:"x",b:{c:1},d:[1,null]}` -> `a:string, b:object{c:number}, d:[number|null]`
 */
internal object JsonShape {
    private const val MAX_DEPTH = 8
    private const val TRUNCATED = "...(truncated)"

    fun render(node: JsonNode): String =
        if (node.isObject) fields(node, 0, ", ") else type(node, 0)

    /** Limits [line] to [max] code points, then appends a marker. */
    fun cap(line: String, max: Int): String =
        if (line.codePointCount(0, line.length) <= max) line else line.substring(0, line.offsetByCodePoints(0, max)) + TRUNCATED

    private fun fields(node: JsonNode, depth: Int, separator: String): String =
        node.properties().joinToString(separator) { (name, value) -> "${printable(name)}:${type(value, depth)}" }

    /** Field names come from the response: control characters (line breaks!) are escaped. */
    private fun printable(name: String): String =
        name.map { if (it.isISOControl()) "\\u%04x".format(it.code) else it.toString() }.joinToString("")

    private fun type(node: JsonNode, depth: Int): String = when {
        node.isObject -> if (depth >= MAX_DEPTH) "object" else "object{${fields(node, depth + 1, ",")}}"
        node.isArray -> "[" + (if (depth >= MAX_DEPTH) "" else node.toList().map { type(it, depth + 1) }.distinct().joinToString("|")) + "]"
        node.isString -> "string"
        node.isNumber -> "number"
        node.isBoolean -> "boolean"
        node.isNull -> "null"
        else -> "other"
    }
}

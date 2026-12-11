package dev.garmincoach.garmin.buildtools

import java.io.File
import java.security.MessageDigest

/**
 * The JSON of the build tools, injected so that this source stays JDK only (buildSrc passes Jackson 2, the unit tests
 * Jackson 3). A tree is `Map<String, Any?>` (insertion ordered), `List<Any?>`, `String`, `Number`, `Boolean` or null.
 */
interface JsonCodec {
    fun parse(text: String): Any?
    fun write(tree: Any?): String
}

/** SHA-256 (hex) of the canonical form of a JSON document: keys sorted at every level, compact. */
fun canonicalSha256(json: String, codec: JsonCodec): String =
    MessageDigest.getInstance("SHA-256").digest(codec.write(sortedKeys(codec.parse(json))).toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

private fun sortedKeys(node: Any?): Any? = when (node) {
    is Map<*, *> -> node.entries.sortedBy { it.key.toString() }.associateTo(LinkedHashMap()) { it.key.toString() to sortedKeys(it.value) }
    is List<*> -> node.map(::sortedKeys)
    else -> node
}

/**
 * Makes sure [output] holds Garmin's spec as pinned by [expectedSha256] (ADR 0039 phase 3 P1). An existing output that
 * matches the pin is kept and [fetch] is never called (offline builds). Otherwise the fetched spec must match the pin:
 * on a mismatch the output is removed, the fetched text is kept in [rejected] for a diff, and the build fails.
 */
fun ensureSpecMatchesPin(expectedSha256: String, output: File, rejected: File, codec: JsonCodec, fetch: () -> String): Boolean {
    if (output.isFile && runCatching { canonicalSha256(output.readText(), codec) }.getOrNull() == expectedSha256) return false
    val spec = fetch()
    val actual = canonicalSha256(spec, codec)
    output.parentFile.mkdirs()
    if (actual != expectedSha256) {
        output.delete()
        rejected.writeText(spec)
        throw SpecPinMismatchException(
            "Garmin published a new spec: diff it, then update the pin. Pin $expectedSha256, published $actual. " +
                "The published spec is in $rejected.",
        )
    }
    rejected.delete()
    output.writeText(spec)
    return true
}

class SpecPinMismatchException(message: String) : RuntimeException(message)

/**
 * The flattened, names-only text of a spec (`build/garmin/personal-api-schemas.txt`): operations (path order of the
 * spec) with description, parameters and 2xx responses, then the schemas reachable from those responses through `$ref`
 * and array items (not through `allOf` or map values), as `name: type` lines. `$ref` properties print the schema
 * name, `allOf` ones `?`.
 */
object SpecFlattener {
    fun flatten(spec: Any?, sourceLabel: String): String {
        val lines = mutableListOf(
            "# Flattened view of Garmin's official Personal API OpenAPI spec (v${str(at(spec, "info", "version"))}), generated from",
            "# $sourceLabel. Names only.",
            "",
        )
        val schemas = obj(at(spec, "components", "schemas"))
        val reachable = linkedSetOf<String>()
        fun visit(name: String) {
            if (!reachable.add(name)) return
            obj(at(schemas[name], "properties")).values.forEach { refs(it).forEach(::visit) }
        }
        for ((path, operations) in obj(at(spec, "paths"))) {
            for ((method, op) in obj(operations)) {
                lines += "## ${method.uppercase()} $path"
                lines += str(at(op, "description"))
                lines += "params: " + params(at(op, "parameters"))
                for ((code, response) in obj(at(op, "responses"))) {
                    if (!code.startsWith("2")) continue
                    for ((contentType, content) in obj(at(response, "content"))) {
                        val schema = at(content, "schema")
                        lines += "  -> $code $contentType " + if (obj(content).containsKey("schema")) type(schema) else ""
                        refs(schema).forEach(::visit)
                    }
                }
                lines += ""
            }
        }
        reachable.forEachIndexed { index, name ->
            if (index > 0) lines += ""
            lines += "### $name"
            obj(at(schemas[name], "properties")).forEach { (property, p) -> lines += "  $property: ${type(p)}" }
        }
        return lines.joinToString("\n") + "\n"
    }

    private fun obj(node: Any?): Map<String, Any?> =
        (node as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()

    private fun at(node: Any?, vararg keys: String): Any? = keys.fold(node) { current, key -> (current as? Map<*, *>)?.get(key) }

    private fun str(node: Any?): String = node?.toString() ?: ""

    private fun ref(node: Any?) = str(at(node, "\$ref")).substringAfterLast('/')

    private fun has(node: Any?, key: String) = obj(node).containsKey(key)

    private fun refs(node: Any?): List<String> = when {
        has(node, "\$ref") -> listOf(ref(node))
        str(at(node, "type")) == "array" -> refs(at(node, "items"))
        else -> emptyList()
    }

    private fun type(node: Any?): String {
        if (has(node, "\$ref")) return ref(node)
        if (has(node, "allOf") || !has(node, "type")) return "?"
        val type = str(at(node, "type"))
        if (type == "array") return "[" + type(at(node, "items")) + "]"
        if (type == "object" && has(node, "additionalProperties")) return "map<" + type(at(node, "additionalProperties")) + ">"
        val format = at(node, "format")?.let { "($it)" } ?: ""
        // The format is a Python list repr cut at 120 characters: that is what the committed file always had.
        val enum = (at(node, "enum") as? List<*>)?.let { " enum" + it.joinToString(", ", "[", "]") { v -> "'$v'" }.take(120) } ?: ""
        return type + format + enum
    }

    private fun params(parameters: Any?): String = (parameters as? List<*>).orEmpty().joinToString(", ", "[", "]") { p ->
        val required = if (has(p, "required")) str(at(p, "required")) else "null"
        val schemaType = at(p, "schema", "type")?.let { quote(it.toString()) } ?: "null"
        listOf(quote(str(at(p, "name"))), quote(str(at(p, "in"))), required, schemaType, quote(str(at(p, "description")).take(80)))
            .joinToString(", ", "[", "]")
    }

    /** A JSON string as Python's json.dumps wrote it (ASCII only), which is what the format was made with. */
    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c == '\b' -> append("\\b")
            c == '\u000C' -> append("\\f")
            c.code < 0x20 || c.code > 0x7f -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }
}

package dev.garmincoach.garmin.contract

import com.atlassian.oai.validator.OpenApiInteractionValidator
import com.atlassian.oai.validator.model.Request
import com.atlassian.oai.validator.model.SimpleResponse
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

/**
 * A Garmin OpenAPI spec (upstream or effective) with its response validator and the strict field walk. Shared by
 * `FixtureContractTest` (fixtures) and the stub's contract test (every response it serves), so both judge by the same rules:
 *
 * 1. `swagger-request-validator` validates structure and types (a string where an integer belongs, ...).
 * 2. A strict field-name walk ([unknownFields]) fails on any property the schema does not declare. The library alone
 *    cannot do this: Garmin's schemas do not set `additionalProperties: false`, so a misspelled field passes it.
 */
class ContractSpec(path: String, private val localDateTimes: Boolean) {
    val spec: JsonNode = json.readTree(java.io.File(path))
    val validator: OpenApiInteractionValidator =
        OpenApiInteractionValidator.createFor(json.writeValueAsString(relaxKnownSpecDefects(json.readTree(java.io.File(path))))).build()

    fun responseSchema(specPath: String): JsonNode =
        spec.at("/paths").get(specPath).at("/get/responses/200/content/application~1json/schema")

    /**
     * Validator errors and unknown property paths of [body], a 200 response of the operation [specPath] requested as
     * [requestPath] (the path with its parameters filled in). Empty = conforms.
     */
    fun violations(body: String, specPath: String, requestPath: String): List<String> {
        val report = validator.validateResponse(requestPath, Request.Method.GET, response(json.writeValueAsString(withoutNulls(json.readTree(body)))))
        return report.messages.map { m -> "${m.context.flatMap { it.pointers }.map { p -> p.instance }.orElse("")} ${m.message}" } +
            unknownFields(json.readTree(body), responseSchema(specPath), "$")
    }

    /**
     * Garmin's schemas are not `nullable`, yet an optional (not `required`) field that is `null` means "absent":
     * ADR 0003 treats it as no deviation. The validator would reject the literal null, so it is shown absent.
     * (One-liner: null literal == absent property, as optional fields are generated nullable.)
     */
    private fun withoutNulls(node: JsonNode): JsonNode {
        if (node is ObjectNode) {
            node.properties().filter { it.value.isNull }.map { it.key }.forEach { node.remove(it) }
        }
        node.forEach { withoutNulls(it) }
        return node
    }

    /** Property paths present in [node] but not declared by [schema], following `$ref` and `allOf`. */
    fun unknownFields(node: JsonNode, schema: JsonNode, path: String): List<String> {
        val resolved = resolve(schema)
        return when {
            node.isArray -> node.toList().flatMapIndexed { i, item ->
                unknownFields(item, resolved.path("items"), "$path[$i]")
            }
            node.isObject -> {
                val declared = declaredProperties(resolved)
                val additional = resolved.path("additionalProperties")
                node.properties().flatMap { (name, value) ->
                    when {
                        name in declared -> unknownFields(value, declared.getValue(name), "$path.$name")
                        additional.isObject -> unknownFields(value, additional, "$path.$name")
                        declared.isEmpty() || additional.isBoolean -> emptyList() // free-form object
                        else -> listOf("$path.$name")
                    }
                }
            }
            else -> emptyList()
        }
    }

    private fun declaredProperties(schema: JsonNode): Map<String, JsonNode> {
        val resolved = resolve(schema)
        val own = resolved.path("properties").properties().associate { it.key to it.value }
        val inherited = resolved.path("allOf").toList().flatMap { declaredProperties(it).entries }.associate { it.key to it.value }
        return inherited + own
    }

    private fun resolve(schema: JsonNode): JsonNode {
        var current = schema
        while (current.has("\$ref")) {
            current = spec.at("/components/schemas/" + current.path("\$ref").asString().substringAfterLast('/'))
        }
        return current
    }

    /**
     * Garmin's spec has defects that would reject every real response, so the *validator's* copy of the spec
     * (never the walk's) is relaxed:
     * - example values were pasted into `pattern` (`"2022-08-10"`, `"2022-08-10T09:47:59\.031"`): such a pattern
     *   matches only that literal date, so it is dropped;
     * - rows of `bodyBatteryValuesArray` / `heartRateValues` are declared `array<array<object>>` although the
     *   cells are plain numbers: the cell type is dropped;
     * - D1 (effective spec only): `format: date-time` requires an offset, Garmin sends none, so it is replaced by
     *   a pattern for a local date-time. This mirrors the generator's `DateTime=LocalDateTime` type mapping.
     */
    private fun relaxKnownSpecDefects(node: JsonNode): JsonNode {
        if (node is ObjectNode) {
            if (node.path("pattern").asString("").startsWith("2022-08-10")) node.remove("pattern")
            if (localDateTimes && node.path("type").asString("") == "string" && node.path("format").asString("") == "date-time") {
                node.remove("format")
                node.put("pattern", LOCAL_DATE_TIME)
            }
            val row = node.path("items")
            if (node.path("type").asString("") == "array" && row.path("type").asString("") == "array" &&
                row.path("items").path("type").asString("") == "object" && !row.path("items").has("properties")
            ) {
                (row as ObjectNode).replace("items", json.createObjectNode())
            }
        }
        node.forEach { relaxKnownSpecDefects(it) }
        return node
    }

    companion object {
        private const val LOCAL_DATE_TIME = "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?$"
        private val json = JsonMapper.builder().build()

        /** Loads a spec from the file named by the system property [property] (set by Gradle for every test task). */
        fun fromProperty(property: String, localDateTimes: Boolean): ContractSpec =
            ContractSpec(requireNotNull(System.getProperty(property)) { "$property is not set: run via Gradle" }, localDateTimes)

        /** The upstream spec exactly as Garmin publishes it (date-times with an offset). */
        fun upstream(): ContractSpec = fromProperty("garmin.spec.upstream", localDateTimes = false)

        /** Upstream + the deviations of ADR 0003 (D1: date-times without an offset). */
        fun effective(): ContractSpec = fromProperty("garmin.spec.effective", localDateTimes = true)

        /** A 200 JSON response around [body], as the validator wants it. */
        fun response(body: String) = SimpleResponse.Builder.ok().withContentType("application/json").withBody(body).build()
    }
}

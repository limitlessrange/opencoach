package dev.garmincoach.garmin.buildtools

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tools.jackson.databind.json.JsonMapper
import java.io.File

/** The pin check, the canonical hash and the flattened text of the build tools (ADR 0039 phase 3 P1). */
class SpecToolsTest {
    private val mapper = JsonMapper.builder().build()
    private val codec = object : JsonCodec {
        override fun parse(text: String): Any? = mapper.readValue(text, Any::class.java)
        override fun write(tree: Any?): String = mapper.writeValueAsString(tree)
    }

    @TempDir
    lateinit var dir: File

    private val spec = """{"info":{"title":"T"},"paths":{},"n":1}"""

    @Test
    fun `a spec that differs from the pin fails with both hashes and leaves no output file`() {
        val output = File(dir, "out/upstream.json")
        val rejected = File(dir, "out/upstream.rejected.json")
        output.parentFile.mkdirs()
        output.writeText("""{"stale":true}""")
        val pin = canonicalSha256("""{"something":"else"}""", codec)
        val published = canonicalSha256(spec, codec)

        assertThatThrownBy { ensureSpecMatchesPin(pin, output, rejected, codec) { spec } }
            .isInstanceOf(SpecPinMismatchException::class.java)
            .hasMessageContaining("Garmin published a new spec: diff it, then update the pin")
            .hasMessageContaining(pin)
            .hasMessageContaining(published)
        assertThat(output).doesNotExist()
        assertThat(rejected).hasContent(spec)
    }

    @Test
    fun `a file that already matches the pin makes no download`() {
        val output = File(dir, "upstream.json").also { it.writeText(spec) }
        var downloads = 0

        val fetched = ensureSpecMatchesPin(canonicalSha256(spec, codec), output, File(dir, "r.json"), codec) {
            downloads++
            error("must not be called")
        }

        assertThat(fetched).isFalse()
        assertThat(downloads).isZero()
        assertThat(output).hasContent(spec)
    }

    @Test
    fun `a missing file is fetched and written when it matches the pin`() {
        val output = File(dir, "build/upstream.json")

        val fetched = ensureSpecMatchesPin(canonicalSha256(spec, codec), output, File(dir, "build/r.json"), codec) { spec }

        assertThat(fetched).isTrue()
        assertThat(output).hasContent(spec)
    }

    @Test
    fun `key order and whitespace do not change the canonical hash, content does`() {
        val a = """{"b":[{"y":1,"x":2}],"a":{"d":"é","c":null}}"""
        val b = "{ \"a\" : { \"c\" : null,\n \"d\" : \"é\" },\n  \"b\" : [ { \"x\" : 2, \"y\" : 1 } ] }"

        assertThat(canonicalSha256(a, codec)).isEqualTo(canonicalSha256(b, codec))
        assertThat(canonicalSha256(a, codec)).isNotEqualTo(canonicalSha256(a.replace("\"x\":2", "\"x\":3"), codec))
        assertThat(canonicalSha256("""{"l":[1,2]}""", codec)).isNotEqualTo(canonicalSha256("""{"l":[2,1]}""", codec))
    }

    @Test
    fun `flattens a small spec to the exact text`() {
        val values = (0..14).joinToString(",") { "\"VALUE_$it\"" }
        val json = """
            {"info":{"version":"1.0.0"},
             "paths":{"/things/{id}":{"get":{"description":"One thing",
               "parameters":[{"name":"id","in":"path","required":true,"schema":{"type":"integer"},"description":"The id"}],
               "responses":{"200":{"content":{"application/json":{"schema":{"type":"array","items":{"${'$'}ref":"#/components/schemas/Thing"}}}}},
                            "404":{"description":"none"}}}}},
             "components":{"schemas":{
               "Thing":{"properties":{"id":{"type":"integer","format":"int64"},
                                      "owner":{"allOf":[{"${'$'}ref":"#/components/schemas/Owner"}]},
                                      "kind":{"type":"string","enum":[$values]}}},
               "Owner":{"properties":{"name":{"type":"string"}}}}}}
        """.trimIndent()

        val text = SpecFlattener.flatten(codec.parse(json), "a test label")

        assertThat(text).isEqualTo(
            """
            # Flattened view of Garmin's official Personal API OpenAPI spec (v1.0.0), generated from
            # a test label. Names only.

            ## GET /things/{id}
            One thing
            params: [["id", "path", true, "integer", "The id"]]
              -> 200 application/json [Thing]

            ### Thing
              id: integer(int64)
              owner: ?
              kind: string enum['VALUE_0', 'VALUE_1', 'VALUE_2', 'VALUE_3', 'VALUE_4', 'VALUE_5', 'VALUE_6', 'VALUE_7', 'VALUE_8', 'VALUE_9', 'VALUE_10
            """.trimIndent() + "\n",
        )
    }
}

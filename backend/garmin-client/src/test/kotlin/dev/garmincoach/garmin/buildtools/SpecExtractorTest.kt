package dev.garmincoach.garmin.buildtools

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.net.URI

/** Synthetic page and bundle only: Garmin's real bundle is never committed (ADR 0039 phase 3 P1). */
class SpecExtractorTest {
    private val page = URI.create("https://docs.example/gc/swagger-docs/")

    private fun isSpec(literal: String) =
        runCatching { JsonMapper.builder().build().readTree(literal).path("info").path("title").asString() == "Garmin Connect Personal API" }
            .getOrDefault(false)

    @Test
    fun `finds the swagger component script among the other scripts and resolves it against the page`() {
        val html = """
            <html><head>
            <script src="/polyfill-1.js" nomodule=""></script>
            <script src="/component---src-pages-gc-developer-program-personal-swagger-docs-js-5144a0610f73be36e38c.js" async=""></script>
            <script src="/component---src-pages-other-js-aaaa.js" async=""></script>
            </head></html>
        """.trimIndent()

        assertThat(SpecExtractor.scriptUrl(html, page))
            .isEqualTo(URI.create("https://docs.example/component---src-pages-gc-developer-program-personal-swagger-docs-js-5144a0610f73be36e38c.js"))
    }

    @Test
    fun `a page without the swagger script is a clear error`() {
        assertThatThrownBy { SpecExtractor.scriptUrl("""<script src="/app-1.js"></script>""", page) }
            .isInstanceOf(SpecExtractionException::class.java)
            .hasMessageContaining("swagger-docs-js")
    }

    @Test
    fun `a script on another host or without https is refused`() {
        val other = """<script src="https://cdn.example.net/component---src-pages-gc-developer-program-personal-swagger-docs-js-abc123.js"></script>"""
        val plain = """<script src="http://docs.example/component---src-pages-gc-developer-program-personal-swagger-docs-js-abc123.js"></script>"""

        assertThatThrownBy { SpecExtractor.scriptUrl(other, page) }
            .isInstanceOf(SpecExtractionException::class.java).hasMessageContaining("cdn.example.net")
        assertThatThrownBy { SpecExtractor.scriptUrl(plain, page) }.isInstanceOf(SpecExtractionException::class.java)
    }

    @Test
    fun `unescapes the JavaScript string escapes`() {
        assertThat(SpecExtractor.unescapeJsString("it\\'s")).isEqualTo("it's")
        assertThat(SpecExtractor.unescapeJsString("a\\\\b")).isEqualTo("a\\b")
        assertThat(SpecExtractor.unescapeJsString("one\\ntwo")).isEqualTo("one\ntwo")
        assertThat(SpecExtractor.unescapeJsString("caf\\u00e9")).isEqualTo("café")
        assertThat(SpecExtractor.unescapeJsString("\\u{1F600}")).isEqualTo(String(Character.toChars(0x1F600)))
        assertThat(SpecExtractor.unescapeJsString("\\x41\\\"\\/")).isEqualTo("A\"/")
    }

    @Test
    fun `an escaped backslash before n is a backslash and an n, not a newline`() {
        // JS source `\\n` is the two characters backslash, n: exactly the JSON escape for a newline.
        assertThat(SpecExtractor.unescapeJsString("a\\\\nb")).isEqualTo("a\\nb")
    }

    @Test
    fun `picks the literal that is the Garmin spec among several`() {
        val spec = """{"openapi":"3.0.1","info":{"title":"Garmin Connect Personal API"},"note":"it's"}"""
        val js = """
            var a=JSON.parse(JSON.stringify(e));
            var b=JSON.parse('{"AElig":"\\u00c6","AMP":"&"}');
            var c=JSON.parse('${spec.replace("'", "\\'")}');
            var d=JSON.parse('{"info":{"title":"Another API"}}');
        """.trimIndent()

        assertThat(SpecExtractor.jsonParseLiterals(js)).hasSize(3)
        assertThat(SpecExtractor.extractSpec(js, ::isSpec)).isEqualTo(spec)
    }

    @Test
    fun `a bundle without the spec is a clear error`() {
        val js = """var b=JSON.parse('{"AElig":"x"}');var c=JSON.parse(t.data);"""

        assertThatThrownBy { SpecExtractor.extractSpec(js, ::isSpec) }
            .isInstanceOf(SpecExtractionException::class.java)
            .hasMessageContaining("Garmin Personal API spec")
    }
}

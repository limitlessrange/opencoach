package dev.opencoach.app

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.streams.asSequence

/**
 * Build-time guard for the rule in agent-os/standards/testing/test-levels.md: test HTTP servers go through the
 * loopback helper (bound to 127.0.0.1, addressed as http://127.0.0.1:port), never dynamicPort()/baseUrl() directly and
 * never localhost (retro 005: a wildcard bind can be hijacked by another process on 127.0.0.1). Gradle runs tests with
 * the module directory as the working directory.
 *
 * Keep in sync with the same guard in
 * garmin-client/src/test/kotlin/dev/opencoach/garmin/SourceHygieneTest.kt and
 * garmin-stub/src/test/kotlin/dev/opencoach/stub/SourceHygieneTest.kt
 * (no shared test-support module; each copy has its own allowlists). Allowlists match the path relative to the module root, never the bare file name.
 */
@Tag("guard")
class SourceHygieneTest {
    /** In the [paths] files only, a line matching [line] may also match the rule's pattern. [why] says what the line is. */
    private class LineAllowance(val why: String, val line: Regex, val paths: Set<String>)

    private class Rule(
        val name: String,
        val pattern: Regex,
        val allowedPaths: Set<String>,
        val lineAllowances: List<LineAllowance> = emptyList(),
    ) {
        fun allows(path: String, line: String) =
            path in allowedPaths || lineAllowances.any { path in it.paths && it.line.containsMatchIn(line) }
    }

    private val self = "SourceHygieneTest.kt"
    private val helper = "src/test/kotlin/dev/opencoach/app/support/LoopbackWireMock.kt"

    private val securityTestPaths = setOf(
        "src/test/kotlin/dev/opencoach/app/web/ApiSecurityFilterTest.kt",
        "src/test/kotlin/dev/opencoach/app/support/WebTestSupport.kt",
    )
    private val connectionTestPath = "src/test/kotlin/dev/opencoach/app/coach/CoachConnectionEndToEndTest.kt"

    private val originAllowance = LineAllowance("Origin-header values", Regex("origin", RegexOption.IGNORE_CASE), securityTestPaths)

    // ADR 0043's local-model fixture (`connection-local.json`: Ollama on localhost): a stored base URL that is costed, never called.
    private val llamaAllowance = LineAllowance("ADR 0043 local model, costed never called", Regex(""""llama3\.1:8b""""), setOf(connectionTestPath))

    private val rules = listOf(
        Rule("dynamicPort() outside the loopback helper", Regex("""\bdynamicPort\(\)"""), setOf(helper)),
        Rule(".baseUrl() on a server: use loopbackUrl", Regex("""\.baseUrl\(\)"""), setOf(helper)),
        Rule("WireMock server/config outside the loopback helper (use loopbackWireMock())", Regex("""WireMockServer\(|WireMockExtension|@WireMockTest|wireMockConfig\(|WireMockConfiguration|\boptions\(\)|\.port\(0\)|bindAddress\("""), setOf(helper)),
        Rule(
            "localhost as a URL host: use 127.0.0.1 (only Origin-header values in the security tests)",
            Regex("""//localhost\b"""),
            // ADR 0043 C5: the cost tests pass `localhost` base URLs as INPUT to the local-server check; no server is addressed.
            setOf(
                "src/test/kotlin/dev/opencoach/app/coach/cost/ModelPricesTest.kt",
                "src/test/kotlin/dev/opencoach/app/coach/cost/CoachCostServiceTest.kt",
            ),
            listOf(originAllowance, llamaAllowance),
        ),
    )

    @Test
    fun `each line allowance covers only its own files`() {
        val localhost = rules.single { it.name.startsWith("localhost as a URL host") }
        val origin = """.header("Origin", "http://localhost:3000")"""
        val llama = """"model": "llama3.1:8b", "baseUrl": "http://localhost:11434/v1/""""

        assertThat(localhost.allows("src/test/kotlin/dev/opencoach/app/web/ApiSecurityFilterTest.kt", origin)).isTrue()
        assertThat(localhost.allows("src/test/kotlin/dev/opencoach/app/support/WebTestSupport.kt", origin)).isTrue()
        assertThat(localhost.allows(connectionTestPath, llama)).isTrue()
        assertThat(localhost.allows("src/test/kotlin/dev/opencoach/app/web/ApiSecurityFilterTest.kt", llama)).describedAs("llama line in a security test").isFalse()
        assertThat(localhost.allows("src/test/kotlin/dev/opencoach/app/support/WebTestSupport.kt", llama)).describedAs("llama line in WebTestSupport").isFalse()
        assertThat(localhost.allows(connectionTestPath, origin)).describedAs("Origin line in the connection test").isFalse()
    }

    // Matched over the whole file: the annotation may span lines.
    private val conditionalHavingValue = Regex("""ConditionalOnProperty\s*\((?:[^()]|\([^()]*\))*?\bhavingValue\b""")

    // Written with their numbers: a raw one here would break the rule itself.
    private val invisibleChars = listOf(Char(0xA0) to "a raw U+00A0 (write Char(0xA0))", Char(0xAD) to "a raw U+00AD (write Char(0xAD))")

    // Issue #139: one raw U+00A0 each, still to be replaced. No file is added here.
    private val rawCharsPending = setOf(
        "core/src/test/kotlin/dev/opencoach/core/chat/CoachChatServiceTest.kt",
        "core/src/test/kotlin/dev/opencoach/core/coach/CoachActionWordsTest.kt",
    )

    /** A flag is read as its typed property: `havingValue` compares strings, and the binder also reads 1/yes/on as true. */
    @Test
    fun `no main code gates a bean on a string-matched property value`() {
        val main = Path.of("src/main/kotlin")
        val files = kotlinFiles(main)
        assertThat(files).isNotEmpty()

        val violations = files.filter { conditionalHavingValue.containsMatchIn(Files.readString(it)) }.map { it.toString() }

        assertThat(violations).describedAs("@ConditionalOnProperty with havingValue (secrets.md)").isEmpty()
    }

    @Test
    fun `no Kotlin source of any backend module holds a raw no-break space or soft hyphen`() {
        val backend = Path.of("").toAbsolutePath().parent
        val modules = listOf("app", "core", "garmin-client", "garmin-stub", "push-relay")
        val roots = modules.map { backend.resolve("$it/src") }
        assertThat(roots).allMatch(Files::isDirectory)

        val violations = roots.flatMap(::kotlinFiles).flatMap { file ->
            Files.readAllLines(file).withIndex().flatMap { (index, line) ->
                invisibleChars.filter { it.first in line }.map { backend.relativize(file).joinToString("/") to "${index + 1}: ${it.second}" }
            }
        }

        assertThat(violations.filter { it.first !in rawCharsPending }).isEmpty()
        assertThat(violations.map { it.first }.toSet()).describedAs("a cleaned file leaves rawCharsPending").containsAll(rawCharsPending)
    }

    private fun kotlinFiles(root: Path): List<Path> =
        Files.walk(root).use { paths -> paths.asSequence().filter { it.toString().endsWith(".kt") }.toList() }

    @Test
    fun `test HTTP servers are loopback-bound and addressed by the literal loopback address`() {
        val moduleDir = Path.of("").toAbsolutePath()
        val roots = listOf("src/test/kotlin", "src/testFixtures/kotlin").map(moduleDir::resolve).filter(Files::isDirectory)
        assertThat(roots).describedAs("source roots under $moduleDir (tests must run with the module as working dir)").isNotEmpty()

        val violations = roots.flatMap { root ->
            Files.walk(root).use { paths ->
                paths.asSequence().filter { it.toString().endsWith(".kt") && it.fileName.toString() != self }.toList()
            }
        }.flatMap { file ->
            Files.readAllLines(file).withIndex().flatMap { (index, line) ->
                val code = line.trim()
                if (code.startsWith("//") || code.startsWith("*") || code.startsWith("/*")) return@flatMap emptyList()
                val path = moduleDir.relativize(file).joinToString("/")
                rules.filter { it.pattern.containsMatchIn(line) && !it.allows(path, line) }
                    .map { "$path:${index + 1}: ${it.name}: $code" }
            }
        }

        assertThat(violations).describedAs("loopback hygiene violations").isEmpty()
    }
}

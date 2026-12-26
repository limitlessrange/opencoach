package dev.opencoach.relay

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.streams.asSequence

/**
 * Build-time guard for the rule in agent-os/standards/testing/test-levels.md: test HTTP servers are bound to 127.0.0.1 and addressed as
 * http://127.0.0.1:port, never localhost (retro 005: a wildcard bind can be hijacked by another process on 127.0.0.1). Gradle runs tests with
 * the module directory as the working directory.
 *
 * Keep in sync with the same guard in garmin-stub/src/test/kotlin/dev/opencoach/stub/SourceHygieneTest.kt (no shared test-support module;
 * each copy has its own allowlists). `RelayServer` takes the place of the stub's `StubServer`.
 */
class SourceHygieneTest {
    private class Rule(val name: String, val pattern: Regex)

    private val self = "SourceHygieneTest.kt"

    private val rules = listOf(
        Rule("dynamicPort() outside the loopback helper", Regex("""\bdynamicPort\(\)""")),
        Rule(".baseUrl() on a server: use the loopback literal", Regex("""\.baseUrl\(\)""")),
        Rule("localhost as a URL host: use 127.0.0.1", Regex("""//localhost\b""")),
        // Server binds must name the loopback literal; the harness passes "127.0.0.1" and port 0.
        Rule("server bind that is not the 127.0.0.1 literal", Regex("""(RelayServer|HttpServer\.create|ServerSocket|InetSocketAddress)\((?!.*"127\.0\.0\.1")""")),
    )

    @Test
    fun `test HTTP servers are loopback-bound and addressed by the literal loopback address`() {
        val moduleDir = Path.of("").toAbsolutePath()
        val roots = listOf("src/test/kotlin").map(moduleDir::resolve).filter(Files::isDirectory)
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
                rules.filter { it.pattern.containsMatchIn(line) }.map { "$path:${index + 1}: ${it.name}: $code" }
            }
        }

        assertThat(violations).describedAs("loopback hygiene violations").isEmpty()
    }

    @Test
    fun `the relay's main code uses only the JDK, never Spring, a database, Jackson or the other modules`() {
        val main = Path.of("").toAbsolutePath().resolve("src/main/kotlin")
        val imports = Files.walk(main).use { paths ->
            paths.asSequence().filter { it.toString().endsWith(".kt") }.flatMap { Files.readAllLines(it).asSequence() }
                .filter { it.startsWith("import ") }.map { it.removePrefix("import ").substringBefore(" as ") }.toList()
        }
        assertThat(imports).isNotEmpty()
        assertThat(imports.filterNot { it.startsWith("java.") || it.startsWith("kotlin.") || it.startsWith("com.sun.net.httpserver.") })
            .describedAs("imports that are not the JDK or the Kotlin library").isEmpty()
    }
}

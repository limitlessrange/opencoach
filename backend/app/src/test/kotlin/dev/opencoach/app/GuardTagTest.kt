package dev.opencoach.app

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText

/**
 * #290: a test class that judges the WHOLE tree (every class through ArchUnit, every main source file or migration read as text, every
 * route of the handler mappings) carries the JUnit tag `guard`, so that `./gradlew :core:guardTest :app:guardTest` runs all the guards of the
 * tree in one task. This test finds such a class by what it does and fails one without the tag, naming it. A class that matches by accident
 * goes in [EXCEPTIONS] with the reason; the list can only shrink: an entry whose class is gone, is tagged now or no longer matches fails too.
 * A tag on a single test method counts (a class that walks the routes in one test among others).
 */
@Tag("guard")
class GuardTagTest {

    @Test
    fun `every test class of core and app that judges the whole tree carries the guard tag`() {
        val files = testSources()
        assertThat(files.keys).describedAs("test sources found (the working directory is a module)").contains("GuardTagTest", "CoreArchitectureTest", "AppArchitectureTest")

        assertThat(problems(files, EXCEPTIONS)).isEmpty()
    }

    @Test
    fun `a class that uses ArchUnit, walks sources or migrations or reads the handler mappings without the tag is named`() {
        for (looks in listOf("ClassFileImporter().importPackages(X)", "Files.walk(root)", "root.walkTopDown()", "RequestMappingHandlerMapping", """Path.of("src/main/resources/db/migration")""")) {
            val found = problems(mapOf("SomeTest" to "@Test fun a() { $looks }"), emptyMap())

            assertThat(found).describedAs(looks).hasSize(1)
            assertThat(found.single()).describedAs(looks).contains("SomeTest")
        }
    }

    @Test
    fun `a class with the tag on the class or on a method, a class that does not look at the tree and a helper without tests need nothing`() {
        val looks = """ClassFileImporter() @Test"""
        assertThat(problems(mapOf("A" to """@Tag("guard") class A { $looks }"""), emptyMap())).isEmpty()
        assertThat(problems(mapOf("B" to """class B { @Test @Tag("guard") fun x() { RequestMappingHandlerMapping } }"""), emptyMap())).isEmpty()
        assertThat(problems(mapOf("C" to "class C { @Test fun x() { assertThat(1) } }"), emptyMap())).isEmpty()
        assertThat(problems(mapOf("D" to "object D { val i = ClassFileImporter() }"), emptyMap())).isEmpty()
    }

    @Test
    fun `an exception that is stale is named - gone, tagged now, or no longer looking at the tree`() {
        val reason = mapOf("E" to "why", "F" to "why", "G" to "why")
        val found = problems(
            mapOf(
                "F" to """@Tag("guard") class F { @Test fun x() { Files.walk(p) } }""",
                "G" to "class G { @Test fun x() { assertThat(1) } }",
            ),
            reason,
        )

        assertThat(found).hasSize(3)
        assertThat(found.single { it.startsWith("E ") }).contains("no longer exists")
        assertThat(found.single { it.startsWith("F ") }).contains("carries the tag")
        assertThat(found.single { it.startsWith("G ") }).contains("no longer looks at the tree")
    }

    @Test
    fun `an exception that is still needed is not a problem`() {
        assertThat(problems(mapOf("H" to "class H { @Test fun x() { Files.walk(p) } }"), mapOf("H" to "walks a folder of photos"))).isEmpty()
    }

    private companion object {
        /** What it means to look at the whole tree. */
        val LOOKS_AT_THE_TREE = listOf("ClassFileImporter", "RequestMappingHandlerMapping", "db/migration", "Files.walk", "walkTopDown")

        /** The class name (file name) -> why it matches without being a guard. Only ever shrinks. */
        val EXCEPTIONS: Map<String, String> = mapOf(
            "ExerciseLibraryParityTest" to "walks the exercise library's photo folder in the resources and compares it with the table; it does not judge the source tree",
        )

        val backendRoot: Path = generateSequence(Path.of("").toAbsolutePath()) { it.parent }
            .first { Files.exists(it.resolve("settings.gradle.kts")) && Files.isDirectory(it.resolve("app")) }

        /** File name without `.kt` -> its text, for every Kotlin file under the test sources of core and app. */
        fun testSources(): Map<String, String> = listOf("core", "app").map { backendRoot.resolve("$it/src/test/kotlin") }.filter(Files::isDirectory).flatMap { root ->
            Files.walk(root).use { paths -> paths.filter { it.isRegularFile() && it.extension == "kt" }.toList() }
        }.associate { it.nameWithoutExtension to it.readText() }

        fun isTestClass(text: String) = "@Test" in text || "@ParameterizedTest" in text

        fun looksAtTheTree(text: String) = isTestClass(text) && LOOKS_AT_THE_TREE.any { it in text }

        fun tagged(text: String) = """@Tag("guard")""" in text

        fun problems(files: Map<String, String>, exceptions: Map<String, String>): List<String> {
            val untagged = files.filter { (name, text) -> looksAtTheTree(text) && !tagged(text) && name !in exceptions }
                .map { (name, _) -> "$name judges the whole tree but has no @Tag(\"guard\"): add it, or list the class in GuardTagTest.EXCEPTIONS with a reason" }
            val stale = exceptions.keys.mapNotNull { name ->
                val text = files[name]
                when {
                    text == null -> "$name is in GuardTagTest.EXCEPTIONS but no longer exists: remove the entry"
                    tagged(text) -> "$name is in GuardTagTest.EXCEPTIONS but carries the tag now: remove the entry"
                    !looksAtTheTree(text) -> "$name is in GuardTagTest.EXCEPTIONS but no longer looks at the tree: remove the entry"
                    else -> null
                }
            }
            return untagged + stale
        }
    }
}

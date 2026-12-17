package dev.opencoach.core.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The rules of agent-os/standards/global/module-boundaries.md for `core`, read from the compiled classes. */
class CoreArchitectureTest {

    @Test
    fun `the rules look at the classes of core`() {
        assertThat(core.size).describedAs("classes read from $ROOT").isGreaterThan(500)
        assertThat(PackageCycles.dependencies(core, ROOT).keys).contains("coach", "food", "planner", "port", "sync")
    }

    @Test
    fun `core knows no framework, database, JSON library, HTTP client or adapter`() {
        noClasses().should().dependOnClassesThat().resideInAnyPackage(
            "org.springframework..", "jakarta..", "java.sql..", "javax.sql..", "java.net.http..",
            "tools.jackson..", "com.fasterxml..", "dev.opencoach.app..", "dev.opencoach.garmin..",
        ).check(core)
    }

    @Test
    fun `core takes the time from the injected clock`() {
        TIME_COMES_FROM_THE_INJECTED_CLOCK.check(core)
    }

    @Test
    fun `no new dependency joins the package cycles of core`() {
        val cyclic = PackageCycles.cyclic(PackageCycles.dependencies(core, ROOT))
        val problem = Ratchet.problem(
            cyclic, Ratchet.baseline("architecture/core-package-cycles.txt"),
            "Each line is a dependency between packages of $ROOT that closes a cycle: turn it around with a port, or move the shared type down.",
        )
        assertThat(problem).isNull()
    }

    @Test
    fun `nothing new goes into the old port package`() {
        val types = core.filter { it.packageName == "$ROOT.port" }.map { it.name.removePrefix("$ROOT.port.").substringBefore('$').removeSuffix("Kt") }.toSet()
        val problem = Ratchet.problem(
            types, Ratchet.baseline("architecture/core-port-types.txt"),
            "A port and its records go into the package of their feature, $ROOT.<feature>.port (ADR 0045).",
        )
        assertThat(problem).isNull()
    }

    @Test
    fun `a port that writes is used by its own feature only`() {
        // The language model of `coach.port` stores nothing; the planner and the food estimate use it on purpose (ADR 0021).
        val shared = setOf("LanguageModel", "LanguageModels", "ModelMessage").map { "$ROOT.coach.port.$it" }
        assertThat(core.map { it.name }).describedAs("every exception still exists").containsAll(shared)
        val writing = core.filter { it.isInterface && feature(it) != null && it.packageName == "$ROOT.${feature(it)}.port" }
            .filterNot { it.simpleName.endsWith("Queries") || it.name in shared }.toSet()
        assertThat(writing.map { it.simpleName }).describedAs("ports that write, in a feature").contains("ManualWeights", "JournalRepository")
        val strangers = core.flatMap { type ->
            type.directDependenciesFromSelf.map { it.targetClass }.filter { it in writing && feature(it) != feature(type) }.map { "${type.name} -> ${it.simpleName}" }
        }.toSet()
        assertThat(strangers).describedAs("Use the service of the feature that owns the port, or its *Queries (ADR 0045 section 2)").isEmpty()
    }

    /** `weight` for a class in `core.weight` or `core.weight.port`; null for one in `core` itself. */
    private fun feature(type: JavaClass): String? = type.packageName.removePrefix(ROOT).removePrefix(".").substringBefore('.').ifEmpty { null }

    private companion object {
        const val ROOT = "dev.opencoach.core"
        val core: JavaClasses = ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .withImportOption(ImportOption.DoNotIncludeGradleTestFixtures())
            .importPackages(ROOT)
    }
}

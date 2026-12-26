package dev.opencoach.core.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/** The rules of agent-os/standards/global/module-boundaries.md for `core`, read from the compiled classes. */
@Tag("guard")
class CoreArchitectureTest {

    @Test
    fun `the rules look at the classes of core`() {
        assertThat(core.size).describedAs("classes read from $ROOT").isGreaterThan(500)
        assertThat(PackageCycles.dependencies(core, ROOT).keys).contains("coach", "food", "planner", "profile", "sync")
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
    fun `core makes no system clock`() {
        noSystemClockOutside().check(core)
    }

    @Test
    fun `the packages of core have no cycle`() {
        assertThat(PackageCycles.cyclic(PackageCycles.dependencies(core, ROOT)))
            .describedAs(
                "Each line is a dependency between packages of $ROOT that closes a cycle: move the shared type down, or let the feature ask " +
                    "for it with a fun interface of its own that `config` fills (ADR 0045 section 2)",
            ).isEmpty()
    }

    @Test
    fun `the old port package stays empty`() {
        val types = core.filter { it.packageName == "$ROOT.port" }.map { it.simpleName }
        assertThat(types).describedAs("A port and its records go into the package of their feature, $ROOT.<feature>.port (ADR 0045)").isEmpty()
    }

    @Test
    fun `a port that writes is used by its own feature only`() {
        val writing = core.filter { it.isInterface && feature(it) != null && it.packageName == "$ROOT.${feature(it)}.port" }
            .filterNot { it.simpleName.endsWith("Queries") }.toSet()
        assertThat(writing.map { it.simpleName }).describedAs("ports that write, in a feature").contains("ManualWeights", "JournalRepository")
        val strangers = core.flatMap { type ->
            type.directDependenciesFromSelf.map { it.targetClass }.filter { it in writing && feature(it) != feature(type) }.map { "${type.name} -> ${it.simpleName}" }
        }.toSet()
        assertThat(strangers).describedAs("Use the service of the feature that owns the port, or its *Queries (ADR 0045 section 2)").isEmpty()
    }

    @Test
    fun `a feature that measures uses no feature that brings others together`() {
        val measuring = listOf("weight", "workout", "food", "body", "strength", "energy", "effect", "recovery")
        val together = listOf("planner", "profile", "coach", "chat", "home", "notify", "status", "insights")
        assertThat(PackageCycles.dependencies(core, ROOT).keys).containsAll(measuring + together)
        noClasses().that().resideInAnyPackage(*measuring.map { "$ROOT.$it.." }.toTypedArray())
            .should().dependOnClassesThat().resideInAnyPackage(*together.map { "$ROOT.$it.." }.toTypedArray())
            .because("what both need moves down, or the feature asks for it with a fun interface of its own (ADR 0045 section 2, rule 3)")
            .check(core)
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

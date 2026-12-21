package dev.opencoach.app.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import dev.opencoach.core.architecture.PackageCycles
import dev.opencoach.core.architecture.Ratchet
import dev.opencoach.core.architecture.TIME_COMES_FROM_THE_INJECTED_CLOCK
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * The rules of agent-os/standards/global/module-boundaries.md for the adapters in `app`, read from the compiled classes.
 * A rule with a list of known violations is a [Ratchet]: the list only gets shorter.
 */
class AppArchitectureTest {

    @Test
    fun `the rules look at the classes of app`() {
        assertThat(app.size).describedAs("classes read from $ROOT").isGreaterThan(500)
        assertThat(controllers().size).describedAs("controllers").isGreaterThan(30)
        assertThat(transactionalClasses()).describedAs("classes with @Transactional").hasSizeGreaterThan(10)
        assertThat(usersOf { it.packageName.startsWith("org.springframework.jdbc") }).describedAs("classes with SQL").hasSizeGreaterThan(30)
    }

    @Test
    fun `no new dependency joins the package cycles of app`() = onlyKnown(
        PackageCycles.cyclic(PackageCycles.dependencies(app, ROOT)),
        Ratchet.baseline("architecture/app-package-cycles.txt"),
        "Each line is a dependency between packages of $ROOT that closes a cycle: turn it around with an interface, or move the shared type.",
    )

    @Test
    fun `app takes the time from the injected clock`() {
        TIME_COMES_FROM_THE_INJECTED_CLOCK.check(app)
    }

    @Test
    fun `only the garmin adapter sees Garmin's DTOs and FIT files`() {
        noClasses().that().resideOutsideOfPackage("$ROOT.garmin..")
            .should().dependOnClassesThat().resideInAnyPackage("dev.opencoach.garmin.model..", "dev.opencoach.garmin.fit..")
            .check(app)
    }

    @Test
    fun `SQL is in persistence only`() = onlyKnown(
        usersOf { it.packageName.startsWith("org.springframework.jdbc") || it.packageName == "java.sql" }
            .filterNot { it.startsWith("persistence.") || it.startsWith("config.") }.toSet(),
        known = setOf("connection.JdbcGarminConnectionRepository"),
        fix = "Move the statement to a repository in $ROOT.persistence, behind a port.",
    )

    @Test
    fun `a repository class is wired in config and used through its interface`() = onlyKnown(
        usersOf { it.packageName == "$ROOT.persistence" && it.simpleName.startsWith("Jdbc") }
            .filterNot { it.startsWith("persistence.") || it.startsWith("config.") }.toSet(),
        known = setOf(
            "coach.CoachConnectionService", "coach.MealieDefaultService", "coach.SetupService", "integrations.IntegrationsService", "push.VapidKeyStore",
        ),
        fix = "Depend on an interface next to the user of it, as auth.AuthRepository does.",
    )

    @Test
    fun `a controller calls a service or a read port, not a port that writes`() = onlyKnown(
        controllers().filter { controller ->
            controller.directDependenciesFromSelf.map { it.targetClass }
                .any { CORE_PORTS.matches(it.packageName) && it.isInterface && !it.simpleName.endsWith("Queries") }
        }.map(::shortName).toSet(),
        known = setOf("web.WorkoutController"),
        fix = "Put the write behind a service in core.",
    )

    @Test
    fun `a controller answers with web DTOs, never with a core type`() {
        // The type itself and its type arguments (a List of it); not the fields of the web DTO.
        fun answersFrom(packageName: String): Set<String> = controllers().flatMap { controller ->
            controller.methods.filter { AnnotatedElementUtils.hasAnnotation(it.reflect(), RequestMapping::class.java) }
                .filter { method -> method.returnType.allInvolvedRawTypes.any { it.packageName.startsWith(packageName) } }
                .map { "${shortName(controller)}.${it.name}" }
        }.toSet()
        assertThat(answersFrom("$ROOT.web")).describedAs("answers seen, also inside a List").contains("web.HomeController.home", "web.DataController.days")
        onlyKnown(answersFrom("dev.opencoach.core"), known = emptySet(), fix = "Map it to a response class in $ROOT.web.")
    }

    @Test
    fun `a transaction is opened in persistence or in a class named Transactions`() = onlyKnown(
        (
            transactionalClasses() +
                usersOf { it.packageName == "org.springframework.transaction.support" && it.simpleName in setOf("TransactionTemplate", "TransactionOperations") }
            ).filterNot { it.startsWith("persistence.") || it.startsWith("config.") || it.substringBefore('$').endsWith("Transactions") }.toSet(),
        known = emptySet(),
        fix = "Keep the transaction short and visible: a repository method, or a small class <Something>Transactions.",
    )

    @Test
    fun `a class that opens a transaction makes no HTTP call`() {
        // Through other classes of app too. An interface of core ends the search: what is behind it is for the review.
        val noHttp = { classes: String ->
            noClasses().that().haveNameMatching(classes).should().transitivelyDependOnClassesThat(
                object : DescribedPredicate<JavaClass>("make HTTP calls") {
                    override fun test(type: JavaClass) = type.packageName.startsWith("java.net.http") || type.simpleName == "GarminPersonalApiClient"
                },
            )
        }
        assertThat(noHttp(".*\\.MealieClient").evaluate(app).hasViolation()).describedAs("MealieClient, which calls through OutboundHttp, is seen").isTrue()
        noHttp("${Regex.escape("$ROOT.persistence.")}.*|.*Transactions").check(app)
    }

    @Test
    fun `every door to a system outside refuses inside a transaction, and there is no other door`() {
        // What the rule above cannot see, a call behind a port of core, is refused while it runs (OutsideCalls).
        val doors = setOf("integrations.OutboundHttp", "garmin.GarminClientDataSource", "connection.GarminConnectionService")
        // These two make and keep the Garmin client and ask it nothing.
        val keepers = setOf("config.SyncConfiguration", "connection.UserKeyStore")
        val callers = usersOf { type ->
            type.simpleName == "GarminPersonalApiClient" || OUTSIDE_PACKAGES.any { type.packageName.startsWith(it) } || type.name in OUTSIDE_TYPES
        }
        assertThat(callers).describedAs("classes that can call a system outside").isEqualTo(doors + keepers)
        assertThat(usersOf { it.name == "$ROOT.outbound.OutsideCalls" }).describedAs("classes that refuse inside a transaction").containsAll(doors + "coach.model.FakeLanguageModel")
    }

    private fun onlyKnown(actual: Set<String>, known: Set<String>, fix: String) {
        assertThat(Ratchet.problem(actual, known, fix)).isNull()
    }

    private fun controllers(): List<JavaClass> = app.filter { it.isAnnotatedWith(RestController::class.java) }

    private fun transactionalClasses(): Set<String> = app.filter { type ->
        (listOf(type) + type.methods).any { it.isAnnotatedWith(Transactional::class.java) || it.isMetaAnnotatedWith(Transactional::class.java) }
    }.map(::shortName).toSet()

    /** The outermost classes that use a type for which [used] holds; a nested class or lambda counts as its outer class. */
    private fun usersOf(used: (JavaClass) -> Boolean): Set<String> =
        app.filter { type -> type.directDependenciesFromSelf.any { used(it.targetClass.baseComponentType) } }.map(::shortName).toSet()

    /** `web.HomeController` for `dev.opencoach.app.web.HomeController`, without nested classes and the `Kt` of a file. */
    private fun shortName(type: JavaClass): String = type.name.removePrefix("$ROOT.").substringBefore('$').removeSuffix("Kt")

    private companion object {
        const val ROOT = "dev.opencoach.app"

        /** The old `core.port` and the `port` of each feature (ADR 0045). */
        val CORE_PORTS = Regex("""dev\.opencoach\.core\.(\w+\.)?port""")

        val OUTSIDE_PACKAGES = setOf(
            "java.net.http", "javax.net", "org.apache.hc", "org.springframework.http.client", "org.springframework.web.client",
            "org.springframework.web.reactive.function.client", "org.springframework.mail", "jakarta.mail",
        )
        val OUTSIDE_TYPES = setOf("URL", "URLConnection", "HttpURLConnection", "Socket", "DatagramSocket").map { "java.net.$it" }.toSet() +
            setOf("SocketChannel", "AsynchronousSocketChannel", "DatagramChannel").map { "java.nio.channels.$it" }
        val app: JavaClasses = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages(ROOT)
    }
}

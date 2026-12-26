import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.spring) apply false
    alias(libs.plugins.spring.boot) apply false
}

subprojects {
    apply(plugin = "org.jetbrains.kotlin.jvm")
    group = "dev.opencoach"

    val libs = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")

    extensions.configure<KotlinJvmProjectExtension> {
        jvmToolchain(25)
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_25)
            freeCompilerArgs.add("-Xjsr305=strict")
            allWarningsAsErrors.set(true)
        }
    }

    dependencies {
        "implementation"(platform(libs.findLibrary("spring-boot-bom").get()))
        "testImplementation"(platform(libs.findLibrary("spring-boot-bom").get()))
        "testImplementation"(libs.findLibrary("junit-jupiter").get())
        "testImplementation"(libs.findLibrary("assertj").get())
        "testImplementation"(libs.findLibrary("mockk").get())
        "testRuntimeOnly"(libs.findLibrary("junit-launcher").get())
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        // Compile outputs come from the build cache (gradle.properties); test results never do, so a test task that
        // runs is a test that ran (agent-os/standards/process/verification.md).
        outputs.cacheIf { false }
        // Guard: no test JVM may reach the real Garmin API or read a real key (proved by TestIsolationTest in :app).
        // Name resolution is limited to loopback, the Garmin base URL points at a dead loopback port and the key
        // sources point nowhere. Tests that need a Garmin stand-in override the base URL (WireMock on 127.0.0.1).
        systemProperty("jdk.net.hosts.file", rootProject.file("gradle/test-hosts").absolutePath)
        systemProperty("garmincoach.garmin.base-url", "http://127.0.0.1:9")
        // Same for Open Food Facts (ADR 0022): a context with no override points at a dead loopback port.
        systemProperty("garmincoach.food.off-base-url", "http://127.0.0.1:9")
        systemProperty("garmincoach.food.off-search-url", "http://127.0.0.1:9")
        environment.remove("GARMIN_PERSONAL_API_KEY")
        val noKeyDirectory = layout.buildDirectory.dir("no-garmin-key").get().asFile
        environment("GARMIN_PERSONAL_API_KEY_FILE", noKeyDirectory.resolve("absent").absolutePath)
        // ADR 0019 U5: the other users' key files live under this directory too (users/<id>/...). Nothing may be left
        // there from an earlier run, so every test JVM starts without any key.
        doFirst { noKeyDirectory.deleteRecursively() }
        testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }

    // The heavy fidelity gates (stub scenarios, seed scenarios, determinism; JUnit tag "scenario") run in their own
    // task `scenarioTest`, so CI can run them in a parallel job. `test` excludes them; `check` (so `build`) runs both:
    // the same tests gate as before, in two tasks. scenarioTest is never up to date (like `test --rerun`). Registered
    // after the block above so that its useJUnitPlatform() does not reset the tag filter.
    val testSources = extensions.getByType<SourceSetContainer>().named("test").get()
    val scenarioTest = tasks.register<Test>("scenarioTest") {
        group = "verification"
        description = "Runs the tests tagged 'scenario' (the heavy stub/seed scenario gates); `test` excludes them."
        testClassesDirs = testSources.output.classesDirs
        classpath = testSources.runtimeClasspath
        useJUnitPlatform { includeTags("scenario") }
        outputs.upToDateWhen { false }
        shouldRunAfter(tasks.named("test"))
    }
    tasks.named<Test>("test") { useJUnitPlatform { excludeTags("scenario") } }
    tasks.named("check") { dependsOn(scenarioTest) }

    // `guardTest` (core and app only, #290): the tests that judge the WHOLE tree (every class, migration, table, route or
    // main source file; JUnit tag "guard") in one task, for a builder's last run. The guards stay in `test` (and `scenarioTest` for a
    // class that keeps both tags): this task is a second way to run them, so it is NOT part of `check`. Never up to date, never cached.
    // `GuardTagTest` fails a test class that looks at the whole tree without the tag.
    if (name == "core" || name == "app") {
        tasks.register<Test>("guardTest") {
            group = "verification"
            description = "Runs the tests tagged 'guard' (the tests that judge the whole source tree, all migrations, tables and routes)."
            testClassesDirs = testSources.output.classesDirs
            classpath = testSources.runtimeClasspath
            useJUnitPlatform { includeTags("guard") }
            outputs.upToDateWhen { false }
            shouldRunAfter(tasks.named("test"))
        }
    }
}

// Compose Multiplatform screens and the theme (ADR 0012 section 1). The iOS framework GarminCoachKit, linked by
// iosApp/, is built here; the JVM target keeps the UI compiling in fast builds and allows a desktop preview later.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

composeCompiler {
    // The DTOs of :shared are immutable but compiled without the Compose compiler: tell it (see compose-stability.conf).
    if (!providers.gradleProperty("composeNoStabilityConf").isPresent) {
        stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
    }
    // `./gradlew :mobile-ui:compileKotlinJvm -PcomposeReports` writes the compiler's stability reports to ui/build/compose-reports.
    if (providers.gradleProperty("composeReports").isPresent) {
        reportsDestination.set(layout.buildDirectory.dir("compose-reports"))
        metricsDestination.set(layout.buildDirectory.dir("compose-reports"))
    }
}

compose.resources {
    packageOfResClass = "dev.garmincoach.mobile.ui.res"
}

kotlin {
    jvmToolchain(libs.versions.jvm.get().toInt())
    jvm()
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "GarminCoachKit"
            isStatic = true
        }
    }

    compilerOptions {
        allWarningsAsErrors.set(true)
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
            // `@Preview` for the component previews (R21): the stable annotation of Compose Multiplatform 1.12, read by the IDE only.
            implementation(libs.compose.ui.tooling.preview)
            // The bundled Archivo static instances (composeResources/font, made by fonts/make-fonts.sh).
            implementation(libs.compose.components.resources)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            // The snapshot harness: Skia for this machine (ImageComposeScene), fixtures served by a mock engine,
            // or a live stub server through CIO.
            implementation(compose.desktop.currentOs)
            // The fold rule test (design v3 §3.1) measures node bounds with the Compose UI test API.
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(libs.ktor.client.mock)
            implementation(libs.ktor.client.cio)
        }
        jvmMain.dependencies {
            implementation(libs.kotlinx.coroutines.swing)
        }
    }
}

// Compose UI 1.12.2 depends on both the JetBrains re-publications (org.jetbrains.androidx.lifecycle 2.9.6, savedstate
// 1.3.6, navigationevent 1.1.0, compose annotation-/collection-internal 1.10.0) and Google's own multiplatform androidx
// artifacts (lifecycle 2.11.0, savedstate 1.4.0, navigationevent 1.1.1, annotation 1.9.1, collection 1.5.0). Both carry
// the same klib unique_name, which the KLIB loader warns about. Resolve every duplicate to the androidx artifact Compose
// already uses, so exactly one klib per unique_name remains.
val androidxFor = mapOf(
    "org.jetbrains.androidx.lifecycle" to ("androidx.lifecycle" to "2.11.0"),
    "org.jetbrains.androidx.savedstate" to ("androidx.savedstate" to "1.4.0"),
    "org.jetbrains.androidx.navigationevent" to ("androidx.navigationevent" to "1.1.1"),
    "org.jetbrains.compose.annotation-internal" to ("androidx.annotation" to "1.9.1"),
    "org.jetbrains.compose.collection-internal" to ("androidx.collection" to "1.5.0"),
)
configurations.configureEach {
    resolutionStrategy.eachDependency {
        androidxFor[requested.group]?.let { (group, version) ->
            useTarget("$group:${requested.name}:$version")
            because("one klib per unique_name: Compose 1.12.2 already resolves the androidx artifact")
        }
    }
}

// ---- JVM snapshot harness (no simulator, no Kotlin/Native link) ----
// `./gradlew :mobile-ui:snapshots` renders the screens to build/snapshots/<screen>/*.png from the stub fixtures in
// :shared; `-Dgc.server=http://localhost:18381` renders against a running stub stack instead. `--tests '*Today*'`
// limits it to one screen. The snapshot tests are kept out of the normal jvmTest (and so out of `build`).
// The Compose desktop tests start AWT; on macOS that made every test JVM a Dock app that bounced and took the focus
// (user, 2026-12-02). As a background "UI element" it gets no Dock icon and never activates; rendering is unchanged.
tasks.withType<Test>().configureEach {
    systemProperty("apple.awt.UIElement", "true")
}
val jvmTestTask = tasks.named<Test>("jvmTest")
jvmTestTask.configure {
    exclude("**/*SnapshotTest*")
    // ADR 0024 sections 6 and 4.3: the source of the redesign words (RedesignWordsParityTest).
    systemProperty("gc.adr24", rootProject.file("../docs/adr/0024-app-redesign.md").absolutePath)
}
tasks.register<Test>("snapshots") {
    description = "Renders the screens to PNG on the JVM (iPhone 393x852, iPad 1180x820, light/dark, AX3)."
    group = "verification"
    testClassesDirs = jvmTestTask.get().testClassesDirs
    classpath = jvmTestTask.get().classpath
    include("**/*SnapshotTest*")
    // 1g let GC pauses eat the settle time of later states (a food page shot as its loading skeleton); 3g does not.
    maxHeapSize = "3g"
    outputs.upToDateWhen { false }
    systemProperty("gc.fixtures", project(":shared").file("src/commonTest/fixtures").absolutePath)
    systemProperty("gc.out", layout.buildDirectory.dir("snapshots").get().asFile.absolutePath)
    // Design v3 shots are also copied next to the mock's shots for review (V3SnapshotTest).
    systemProperty("gc.shots", rootProject.file("../docs/design/v3/app-shots").absolutePath)
    // Design v4 shots (V4SnapshotTest), next to the v4 mock's shots.
    systemProperty("gc.shots.v4", rootProject.file("../docs/design/v4/app-shots").absolutePath)
    providers.systemProperty("gc.server").orNull?.let { systemProperty("gc.server", it) }
    providers.systemProperty("gc.lang").orNull?.let { systemProperty("gc.lang", it) }
    // Milliseconds each shot renders frames before it is taken (default 1500): a loaded machine may need more.
    providers.systemProperty("gc.settle").orNull?.let { systemProperty("gc.settle", it) }
}

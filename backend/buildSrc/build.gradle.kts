// Build-time tasks of :garmin-client (ADR 0039 phase 3): fetch + pin Garmin's published spec, flatten it to text.
// Not part of any runtime classpath. The extractor lives with the garmin-client sources (src/buildTools) so that its
// unit tests run under :garmin-client:test; it is compiled here too.
plugins {
    `kotlin-dsl`
}

repositories { mavenCentral() }

dependencies {
    // Jackson 2 (com.fasterxml), as the zjsonpatch classpath of garmin-client/build.gradle.kts already is.
    implementation("com.fasterxml.jackson.core:jackson-databind:2.22.1")
}

kotlin.sourceSets.named("main") { kotlin.srcDir("../garmin-client/src/buildTools/kotlin") }

import com.fasterxml.jackson.databind.ObjectMapper
import com.flipkart.zjsonpatch.JsonPatch

// Typed client for the Garmin Connect Personal API + FIT decoding. Framework-free (JDK HttpClient + Jackson 3).
// The Garmin DTOs are generated at build time from the official OpenAPI spec (ADR 0003).

buildscript {
    repositories { mavenCentral() }
    dependencies {
        // Applies the RFC 6902 deviations patch to the upstream spec. Build-time only: not on any runtime classpath.
        // (The buildscript block cannot read the version catalog.)
        classpath("com.flipkart.zjsonpatch:zjsonpatch:0.4.16")
    }
}

plugins {
    alias(libs.plugins.openapi.generator)
    `java-test-fixtures`
}

val openApiDir = layout.projectDirectory.dir("src/main/openapi")
// Garmin may not be asked to let us republish its spec (ADR 0039 phase 3 P1): it is fetched from Garmin's public
// developer docs site (never the API host, no key), checked against the SHA-256 pin, and not committed.
val fetchGarminSpec = tasks.register<FetchGarminSpec>("fetchGarminSpec") {
    pageUrl.set("https://developer.garmin.com/gc-developer-program/personal/swagger-docs/")
    pin.set(openApiDir.file("garmin-personal-api.sha256"))
    output.set(layout.buildDirectory.file("openapi/garmin-personal-api.upstream.json"))
}
val upstreamSpec = fetchGarminSpec.flatMap { it.output }
tasks.register<FlattenGarminSpec>("flattenGarminSpec") {
    spec.set(upstreamSpec)
    sourceLabel.set("the spec fetched by :garmin-client:fetchGarminSpec (upstream, deviations NOT applied)")
    output.set(layout.buildDirectory.file("garmin/personal-api-schemas.txt"))
}
val deviationsPatch = openApiDir.file("garmin-personal-api.deviations.json")
val effectiveSpec = layout.buildDirectory.file("openapi/garmin-personal-api.effective.json")
val generatedDir = layout.buildDirectory.dir("generated/openapi")

// Known deviations of real Garmin data from the spec: D2-D4 (field/response specific) are the JSON Patch applied here.
// D1 (spec-wide) is the `typeMappings` entry of `openApiGenerate` below. See ADR 0003.
val applyGarminSpecDeviations = tasks.register("applyGarminSpecDeviations") {
    inputs.files(upstreamSpec, deviationsPatch)
    outputs.file(effectiveSpec)
    doLast {
        val mapper = ObjectMapper()
        val patched = JsonPatch.apply(mapper.readTree(deviationsPatch.asFile), mapper.readTree(upstreamSpec.get().asFile))
        effectiveSpec.get().asFile.apply { parentFile.mkdirs() }.writeText(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(patched))
    }
}

openApiGenerate {
    generatorName.set("kotlin")
    inputSpec.set(effectiveSpec)
    outputDir.set(generatedDir)
    modelPackage.set("dev.garmincoach.garmin.model")
    packageName.set("dev.garmincoach.garmin")
    // Models only: no API client, no supporting files.
    globalProperties.set(mapOf("models" to "", "modelDocs" to "false", "modelTests" to "false"))
    configOptions.set(mapOf("serializationLibrary" to "jackson", "dateLibrary" to "java8"))
    // D1: Garmin sends date-times without an offset.
    typeMappings.set(mapOf("DateTime" to "LocalDateTime"))
    // The spec's `LocalTime` schema would be emitted as the invalid `class java.time.LocalTime` (generator naming only).
    // Its `UUID` schema clashes the same way, but a name mapping also renames the `format: uuid` strings, so that one
    // is renamed in the patch file instead.
    modelNameMappings.set(mapOf("LocalTime" to "ConnectLocalTime"))
}
tasks.named("openApiGenerate") {
    dependsOn(applyGarminSpecDeviations)
    doFirst { delete(generatedDir) } // the generator never removes files of models that no longer exist
}

kotlin.sourceSets.named("main") { kotlin.srcDir(generatedDir.map { it.dir("src/main/kotlin") }) }
// The spec extractor of the fetch task (src/buildTools, compiled by buildSrc) is unit-tested here.
kotlin.sourceSets.named("test") { kotlin.srcDir("src/buildTools/kotlin") }
tasks.named("compileKotlin") { dependsOn("openApiGenerate") }

tasks.withType<Test>().configureEach {
    dependsOn(applyGarminSpecDeviations)
    inputs.file(effectiveSpec)
    systemProperty("garmin.spec.upstream", upstreamSpec.get().asFile.absolutePath)
    systemProperty("garmin.spec.effective", effectiveSpec.get().asFile.absolutePath)
}

dependencies {
    api(libs.jackson.databind)
    api(libs.jackson.annotations) // used by the generated models
    implementation(libs.jackson.kotlin)
    implementation(libs.slf4j.api)
    implementation(libs.garmin.fit)

    // The spec validator + strict field walk (`ContractSpec`), shared with the stub's contract test.
    testFixturesImplementation(platform(libs.spring.boot.bom))
    testFixturesApi(libs.swagger.request.validator)
    testFixturesApi(libs.jackson.databind)

    testImplementation(libs.wiremock)
    testRuntimeOnly(libs.slf4j.simple)
}

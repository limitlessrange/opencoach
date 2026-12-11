// Synthetic Garmin Personal API for local development, integration checks and design (ADR 0006).
// Plain JDK HttpServer, no Spring. It borrows the GENERATED models, Jackson and the FIT SDK from `garmin-client`; it
// must never depend on `core` or `app`, and `garmin-client` must never depend on it.

plugins {
    application
}

application {
    mainClass.set("dev.garmincoach.stub.MainKt")
}

dependencies {
    implementation(project(":garmin-client"))
    implementation(libs.jackson.databind)
    implementation(libs.jackson.annotations)
    implementation(libs.jackson.kotlin)
    implementation(libs.garmin.fit)

    // The spec validator + strict field walk shared with FixtureContractTest.
    testImplementation(testFixtures(project(":garmin-client")))
}

// The contract test validates against the same upstream and effective specs as FixtureContractTest.
val clientProject = project(":garmin-client")
tasks.withType<Test>().configureEach {
    dependsOn(clientProject.tasks.named("applyGarminSpecDeviations"), clientProject.tasks.named("fetchGarminSpec"))
    // Fetched, not committed (ADR 0039 phase 3 P1): see :garmin-client:fetchGarminSpec.
    val upstream = clientProject.layout.buildDirectory.file("openapi/garmin-personal-api.upstream.json")
    val effective = clientProject.layout.buildDirectory.file("openapi/garmin-personal-api.effective.json")
    inputs.file(upstream)
    inputs.file(effective)
    systemProperty("garmin.spec.upstream", upstream.get().asFile.absolutePath)
    systemProperty("garmin.spec.effective", effective.get().asFile.absolutePath)
}

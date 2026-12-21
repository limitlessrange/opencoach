// Pure domain + application layer. No Spring, no HTTP, no SQL. Only the Kotlin stdlib and SLF4J.
// testFixtures: in-memory port fakes and the architecture helpers, shared by the core and app tests.
plugins {
    `java-test-fixtures`
}

dependencies {
    implementation(libs.slf4j.api)

    // Test only: loads the shared parity file docs/adr/0009-verdict-cases.json.
    testImplementation(libs.jackson.databind)
    testFixturesApi(libs.archunit)
}

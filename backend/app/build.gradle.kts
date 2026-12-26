plugins {
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
}

dependencies {
    implementation(project(":core"))
    implementation(project(":garmin-client"))

    constraints {   // newer than Spring Boot's: see `tomcat` in libs.versions.toml
        implementation(libs.tomcat.core)
        implementation(libs.tomcat.el)
        implementation(libs.tomcat.websocket)
    }
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation(libs.jackson.kotlin)
    implementation(libs.ical4j)
    // ADR 0018: BCrypt only; deliberately not spring-boot-starter-security.
    implementation("org.springframework.security:spring-security-crypto")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    // ADR 0019 U19.1: compile-time for PGConnection.alterUserPassword (the login role's password as a SCRAM verifier).
    implementation("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-jdbc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.wiremock)
    testImplementation(libs.garmin.fit)
    // ADR 0009 section 9: the seed scenarios run against a stub-synced database (the stub is started in-process).
    testImplementation(project(":garmin-stub"))
}

// The Spring/Testcontainers tests are the slowest suite: two JVMs share the classes. Each JVM has its own context cache
// and its own Postgres container (src/test/.../support/PostgresTestContainer.kt), so a class is as isolated as before.
// The context cache holds many Spring contexts per JVM; Gradle's default test heap (512m) ran out on CI after backlog
// batch 5 (OutOfMemoryError in a context load, then the job hung until its 40-minute timeout). 1.5g per fork (two forks
// fit a 16 GB runner), and a JVM that does run out exits at once, so the build fails fast instead of hanging.
// The CI runner on the home server is capped at 3 GB for everything (ADR 0017 D2): there the workflow passes a smaller
// heap (-Pgc.testHeap), a smaller Spring context cache (-Pgc.testContextCache, Spring's default is 32), smaller Hikari
// pools (-Pgc.testDbPool, default 10) and the test Postgres on disk instead of tmpfs (-Pgc.testPgTmpfs=false), trading
// some speed for memory. Locally nothing changes.
tasks.withType<Test>().configureEach {
    maxParallelForks = if (Runtime.getRuntime().availableProcessors() >= 4) 2 else 1
    maxHeapSize = providers.gradleProperty("gc.testHeap").getOrElse("1536m")
    providers.gradleProperty("gc.testContextCache").orNull?.let { systemProperty("spring.test.context.cache.maxSize", it) }
    providers.gradleProperty("gc.testDbPool").orNull?.let { systemProperty("spring.datasource.hikari.maximum-pool-size", it) }
    providers.gradleProperty("gc.testPgTmpfs").orNull?.let { systemProperty("gc.test.pgTmpfs", it) }
    jvmArgs("-XX:+ExitOnOutOfMemoryError")
    // junit-platform.properties gives every test 3 minutes; the scenario tests sync a whole stub database first and
    // take longer on CI, so they get 15 (a system property overrides the properties file).
    if (name == "scenarioTest" || name == "guardTest") systemProperty("junit.jupiter.execution.timeout.default", "15 m")
}

// The app version (ADR 0022 ruling F6.4): in the jar manifest (Implementation-Version) and in META-INF/build-info.properties,
// which the Open Food Facts User-Agent reads. Release builds may pass -PappVersion=<x>.
version = (findProperty("appVersion") as String?) ?: "0.1.0"

springBoot {
    buildInfo()
}

tasks.bootJar {
    archiveFileName.set("garmincoach.jar")
    manifest {
        attributes("Implementation-Version" to project.version.toString())
    }
}

tasks.withType<Test>().configureEach {
    systemProperty("garmincoach.expected-app-version", project.version.toString())
}

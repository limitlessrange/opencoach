// REST client, DTO mirrors, state holders, i18n NL/EN and formatting (ADR 0012 section 1). NO Compose here.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(libs.versions.jvm.get().toInt())
    jvm()
    iosArm64()
    iosSimulatorArm64()

    compilerOptions {
        allWarningsAsErrors.set(true)
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.json)
        }
        commonTest {
            // The stub fixtures as Kotlin constants: common tests cannot read files on iOS.
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.ktor.client.mock)
            }
        }
        jvmMain.dependencies { implementation(libs.ktor.client.cio) }
        iosMain.dependencies { implementation(libs.ktor.client.darwin) }
    }
}

/** Turns the JSON files in src/commonTest/fixtures (captured from the STUB backend, never real data) into `Fixtures.kt`. */
abstract class GenerateFixtures : DefaultTask() {
    @get:InputDirectory abstract val source: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val files = source.get().asFile.listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.name }
        val body = files.joinToString("\n") { f ->
            val name = f.nameWithoutExtension.split('-').mapIndexed { i, w -> if (i == 0) w else w.replaceFirstChar(Char::uppercase) }.joinToString("")
            val text = f.readText().replace("$", "\${'$'}")
            "    const val $name: String = \"\"\"$text\"\"\""
        }
        val out = output.get().asFile.resolve("dev/opencoach/mobile/Fixtures.kt")
        out.parentFile.mkdirs()
        out.writeText("// Generated from src/commonTest/fixtures by :shared:generateFixtures. Do not edit.\npackage dev.opencoach.mobile\n\nobject Fixtures {\n$body\n}\n")
    }
}

val generateFixtures = tasks.register<GenerateFixtures>("generateFixtures") {
    source.set(layout.projectDirectory.dir("src/commonTest/fixtures"))
    output.set(layout.buildDirectory.dir("generated/fixtures"))
}

// The fixtures as Kotlin constants: common tests cannot read files on iOS.
kotlin.sourceSets.getByName("commonTest").kotlin.srcDir(generateFixtures.flatMap { it.output })

// The ADR 0020 section 7 words table is read by the parity test (WeekWordsParityTest); it fails when the file is missing.
tasks.named<Test>("jvmTest") {
    systemProperty("gc.adr20", rootProject.file("../docs/adr/0020-fitter-or-careful.md").absolutePath)
    // The ADR 0019 words table (app.* rows) is read by AppWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr19", rootProject.file("../docs/adr/0019-multi-user-data.md").absolutePath)
    // The ADR 0021 section 10 words table (week planner and coach) is read by PlanWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr21", rootProject.file("../docs/adr/0021-week-planner-coach.md").absolutePath)
    // The ADR 0022 section 10 words table (food log and daily target) is read by FoodWordsParityTest; it fails when the file is missing.
    // `-Pgc.adr22=<path>` points it at another checkout of the ADR (the F15 ruling may be on a branch not merged here yet).
    systemProperty("gc.adr22", (findProperty("gc.adr22") as String?) ?: rootProject.file("../docs/adr/0022-food-log-and-target.md").absolutePath)
    // The ADR 0029 section 6 words (food from a photo) are read by PhotoWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr29", rootProject.file("../docs/adr/0029-food-from-a-photo.md").absolutePath)
    // The ADR 0041 section 8 words (vitamins and minerals) are read by MicrosWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr41", rootProject.file("../docs/adr/0041-vitamins-and-minerals.md").absolutePath)
    // The ADR 0042 section 8 words (NOVA group, ultra-processed share) are read by NovaWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr42", rootProject.file("../docs/adr/0042-nova-processing.md").absolutePath)
    // The ADR 0043 section 6 words (the coach's cost per month) are read by CostWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr43", rootProject.file("../docs/adr/0043-coach-cost-estimate.md").absolutePath)
    // The ADR 0046 section 5 words (the Veiligheid page) are read by SecurityWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr46", rootProject.file("../docs/adr/0046-less-data-to-leak.md").absolutePath)
    // The ADR 0049 section 1.5 words (download and delete your data) are read by OwnDataWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr49", rootProject.file("../docs/adr/0049-own-data-and-second-step.md").absolutePath)
    // The ADR 0051 section 9.1 words (help with planning, step 1) are read by PlanningWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr51", rootProject.file("../docs/adr/0051-help-with-planning.md").absolutePath)
    // The ADR 0032 section 8.1 words (feedback as a GitHub issue) are read by FeedbackWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr32", rootProject.file("../docs/adr/0032-feedback-to-github.md").absolutePath)
    // The ADR 0033 section 13 words (without a Garmin) are read by NoGarminWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr33", rootProject.file("../docs/adr/0033-onboarding-and-functions.md").absolutePath)
    // The ADR 0034 section 12 words (Energie) are read by EnergyWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr34", rootProject.file("../docs/adr/0034-energy-balance.md").absolutePath)
    // The ADR 0035 section 7 words (Lichaam, Gevoel, Hoofd) are read by BatteriesWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr35", rootProject.file("../docs/adr/0035-three-batteries.md").absolutePath)
    // The ADR 0036 section 8 words (Vet en spieren) are read by CompositionWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr36", rootProject.file("../docs/adr/0036-body-composition-weight.md").absolutePath)
    // The ADR 0044 section 5.2 words (the demo) are read by DemoWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr44", rootProject.file("../docs/adr/0044-beta-and-launch.md").absolutePath)
    // The ADR 0023 section 8 words (calendars on the phone) are read by DeviceCalendarWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr23", rootProject.file("../docs/adr/0023-device-calendars.md").absolutePath)
    // The ADR 0027 section 8 words (the daily coach note) are read by CoachNoteWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr27", rootProject.file("../docs/adr/0027-daily-coach-note.md").absolutePath)
    // The ADR 0026 section 6 client words (workout builder) are read by BuilderWordsParityTest; it fails when the file is missing.
    // `-Pgc.adr26=<path>` points it at another checkout until the ADR is on this branch (branch coach/workout-builder).
    systemProperty("gc.adr26", (findProperty("gc.adr26") as String?) ?: rootProject.file("../docs/adr/0026-coach-consults-and-workout-builder.md").absolutePath)
    // The D79 word tables 6.1 and 6.2 (Meldingen, the feel block; ADR 0031 section 10) are read by NotifyWordsParityTest; it fails when the file is missing.
    systemProperty("gc.notify", rootProject.file("../docs/design/v4/notifications.md").absolutePath)
    // The words of "In deze app" (ADR 0050 A2, section 8 of the app-notifications design) are read by the same test; it fails when the file is missing.
    systemProperty("gc.notifyApp", rootProject.file("../docs/design/ux/2026-12-23-app-notifications.md").absolutePath)
    // Every url a push can carry (ADR 0050 A6) is read from the backend's PushWords.kt by PushUrlsDriftTest, so a new url is noticed here; it fails when the file is missing.
    systemProperty("gc.pushwords", rootProject.file("../backend/core/src/main/kotlin/dev/opencoach/core/notify/PushWords.kt").absolutePath)
    // The D80 word table 6 (weigh days; ADR 0022 F25) is read by WeighWordsParityTest; it fails when the file is missing.
    systemProperty("gc.weigh", rootProject.file("../docs/design/v4/weigh-days.md").absolutePath)
    // The client rules of ADR 0014 S29-S32 (the sign on a planned session, the headline, the reason line, the 7-day clause) are read from their
    // case file by TodayLineCasesTest, every case in NL and EN; it fails when the file is missing.
    systemProperty("gc.todayline", rootProject.file("../docs/adr/0014-today-line-cases.json").absolutePath)
    // The fixture server's food answers (tools/fixtures/_base) are decoded by WebFoodFixturesTest; it fails when the folder is missing.
    systemProperty("gc.toolfixtures", rootProject.file("../tools/fixtures").absolutePath)
    // The web dictionaries (settings, auth, admin, day) are read by FormWordsParityTest; it fails when the folder is missing.
    systemProperty("gc.webi18n", rootProject.file("../frontend/lib/i18n").absolutePath)
    // The words of "Wat helpt" (ADR 0016 section 7) are read by SoreSpotWordsParityTest; it fails when the file is missing.
    systemProperty("gc.adr16", rootProject.file("../docs/adr/0016-pain-aware-coach.md").absolutePath)
}

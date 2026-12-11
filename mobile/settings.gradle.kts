// The native iPhone/iPad client (ADR 0012). A build of its own: it shares no module with backend/; the REST
// contract is the boundary, exactly as for the web frontend.
rootProject.name = "garmincoach-mobile"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":shared", ":mobile-ui")
// The UI module lives in ui/ but is named mobile-ui: a module called "ui" would get the klib unique_name
// "ui_commonMain", the same as Compose's own ui library, and the KLIB loader warns about the clash.
project(":mobile-ui").projectDir = file("ui")

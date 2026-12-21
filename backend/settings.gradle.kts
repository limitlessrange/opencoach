rootProject.name = "garmincoach"

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

include("garmin-client", "garmin-stub", "core", "app")

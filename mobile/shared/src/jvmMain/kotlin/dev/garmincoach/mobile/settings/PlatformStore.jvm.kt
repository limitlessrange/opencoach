package dev.garmincoach.mobile.settings

/** The JVM target exists for fast tests and a desktop preview; its settings live only in memory. */
actual fun platformStore(): KeyValueStore = InMemoryStore(
    listOfNotNull(System.getenv("GARMINCOACH_SERVER_URL")?.let { AppSettings.SERVER_URL to it }).toMap(),
)

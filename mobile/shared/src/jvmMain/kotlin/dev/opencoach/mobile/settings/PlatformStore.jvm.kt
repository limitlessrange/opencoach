package dev.opencoach.mobile.settings

/** The JVM is only tests, snapshots and a preview: all of them pass the debug arguments through the store. */
actual val platformDebugArguments: Boolean = true

/** The JVM target exists for fast tests and a desktop preview; its settings live only in memory. */
actual fun platformStore(): KeyValueStore = InMemoryStore(
    listOfNotNull(System.getenv("GARMINCOACH_SERVER_URL")?.let { AppSettings.SERVER_URL to it }).toMap(),
)

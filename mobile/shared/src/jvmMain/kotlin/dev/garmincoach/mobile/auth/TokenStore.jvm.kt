package dev.garmincoach.mobile.auth

/** The JVM target exists for fast tests and a desktop preview; its token lives only in memory. */
actual fun platformTokenStore(): TokenStore = InMemoryTokenStore()

actual fun deviceLabel(): String = "JVM"

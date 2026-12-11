package dev.garmincoach.mobile

/**
 * What the shell tells the shared code about the build (ADR 0032 section 2): [version] is `CFBundleShortVersionString (CFBundleVersion)`,
 * e.g. `0.1.0 (1)`, set once at start by the iOS shell. `"test"` under the JVM tests and snapshots.
 */
object AppInfo {
    var version: String = "test"
}

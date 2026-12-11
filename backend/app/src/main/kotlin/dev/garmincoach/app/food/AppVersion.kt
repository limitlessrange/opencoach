package dev.garmincoach.app.food

import java.io.InputStream
import java.util.Properties

/** The app's version (Gradle project version, ADR 0022 ruling F6.4) and the Open Food Facts User-Agent built from it. */
object AppVersion {
    const val BUILD_INFO = "META-INF/build-info.properties"

    /** The version the build wrote into [BUILD_INFO], else the jar manifest's `Implementation-Version`, else `dev`. */
    val current: String by lazy {
        AppVersion::class.java.classLoader.getResourceAsStream(BUILD_INFO)?.use(::versionOf)
            ?: AppVersion::class.java.`package`?.implementationVersion
            ?: "dev"
    }

    const val BUILD_SHA_ENV = "OPENCOACH_BUILD_SHA"

    /** The name older images set (ADR 0039 phase 2 R4); read as a fallback, never warned about. */
    const val OLD_BUILD_SHA_ENV = "GARMINCOACH_BUILD_SHA"

    /** The git commit the image was built from (ADR 0032 section 10: env [BUILD_SHA_ENV]), null when unset or blank. */
    val buildSha: String? by lazy { buildShaFrom(System.getenv()) }

    /** [BUILD_SHA_ENV] when non-blank, else [OLD_BUILD_SHA_ENV]. */
    fun buildShaFrom(env: Map<String, String?>): String? = shaOf(env[BUILD_SHA_ENV]) ?: shaOf(env[OLD_BUILD_SHA_ENV])

    fun shaOf(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

    /** The issue's Server line (ADR 0032 section 5): `<version>` or `<version> <first 7 characters of the sha>`. */
    fun serverVersion(version: String = current, sha: String? = buildSha): String = shaOf(sha)?.let { "$version ${it.take(SHA_SHOWN)}" } ?: version

    private const val SHA_SHOWN = 7

    fun versionOf(stream: InputStream): String? = Properties().apply { load(stream) }.getProperty("build.version")?.trim()?.takeIf { it.isNotEmpty() }

    /** `OpenCoach/<version> (<contact>)`; a blank contact or one with control characters is `self-hosted`. */
    fun userAgent(version: String, contact: String?): String {
        val shown = contact?.trim()?.takeIf { it.isNotEmpty() && it.none(Char::isISOControl) } ?: "self-hosted"
        return "OpenCoach/$version ($shown)"
    }
}

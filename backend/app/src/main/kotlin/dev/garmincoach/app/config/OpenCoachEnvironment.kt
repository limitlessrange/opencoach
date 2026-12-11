package dev.garmincoach.app.config

import dev.garmincoach.app.food.AppVersion
import org.apache.commons.logging.Log
import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.boot.logging.DeferredLogFactory
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource

/**
 * ADR 0039 phase 2 (rulings R1): the documented environment names are `OPENCOACH_*`; the `garmincoach.*` property keys
 * stay. Every non-blank `OPENCOACH_<REST>` is copied to `GARMINCOACH_<REST>` in a source placed before
 * `systemEnvironment`, so every reader (relaxed binding, `${garmincoach.*}` placeholders, `Binder.get(environment)`)
 * works unchanged and the new name wins. A blank new name counts as unset (compose passes empty strings). Old names
 * keep working; one WARN line lists them (names only, never values: `agent-os/standards/global/secrets.md`).
 */
class OpenCoachEnvironment(logFactory: DeferredLogFactory) : EnvironmentPostProcessor {
    private val log: Log = logFactory.getLog(OpenCoachEnvironment::class.java)

    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        val system = environment.propertySources.get(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME) as? MapPropertySource ?: return
        val values: Map<String, String> = system.propertyNames
            .mapNotNull { name -> (system.getProperty(name) as? String)?.takeIf { it.isNotBlank() }?.let { name to it } }
            .toMap()

        val aliases = values.filterKeys { it.startsWith(NEW) }.mapKeys { OLD + it.key.removePrefix(NEW) }
        if (aliases.isNotEmpty()) {
            environment.propertySources.addBefore(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                SystemEnvironmentPropertySource(ALIAS_SOURCE, aliases),
            )
        }

        val old = values.keys.filter { it.startsWith(OLD) && it != AppVersion.OLD_BUILD_SHA_ENV }.sorted()
        if (old.isEmpty()) return
        val shadowed = old.filter { it in aliases }
        val tail = if (shadowed.isEmpty()) "" else "; ignored because the OPENCOACH_ name is set: ${shadowed.joinToString(", ")}"
        log.warn("Old environment names in use: ${old.joinToString(", ")} (rename them to OPENCOACH_*; they still work)$tail")
    }

    companion object {
        const val ALIAS_SOURCE = "opencoachAliases-systemEnvironment"
        private const val NEW = "OPENCOACH_"
        private const val OLD = "GARMINCOACH_"
    }
}

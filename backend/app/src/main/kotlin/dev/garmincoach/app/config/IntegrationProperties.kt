package dev.garmincoach.app.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.nio.file.Path
import java.time.Duration

/**
 * `garmincoach.secrets.*` (ADR 0021 section 6.1, R15 item 1). [key] is env `OPENCOACH_SECRETS_KEY` (base64, 32
 * bytes) and wins. [keyFile] overrides where the generated key lives; the default is `secrets.key` next to the owner's
 * Garmin key file. The toString hides the key.
 */
@ConfigurationProperties("garmincoach.secrets")
data class SecretsProperties(val key: String? = null, val keyFile: Path? = null) {
    override fun toString() = "SecretsProperties(***)"
}

/** `garmincoach.mealie.url` (env `OPENCOACH_MEALIE_URL`): the household Mealie, the default of every user's PUT (ADR 0021 section 6.3). */
@ConfigurationProperties("garmincoach.mealie")
data class MealieProperties(val url: String? = null)

/** `garmincoach.integrations.*`: outbound fetch limits (ADR 0021 section 6.1) and the horizon of the busy intervals. */
@ConfigurationProperties("garmincoach.integrations")
data class IntegrationProperties(
    val fetchTimeout: Duration = Duration.ofSeconds(15),
    val maxBodyBytes: Long = 5L * 1024 * 1024,
    /** ICS feeds are https only; this admits http for the stub stack and tests (a real calendar link is never http). */
    val allowInsecureFeeds: Boolean = false,
    val horizonDays: Long = 21,
)

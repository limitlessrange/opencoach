package dev.opencoach.app.settings

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI
import java.time.Duration

/**
 * `garmincoach.feedback.*` (ADR 0032 section 4). [githubToken] (env `OPENCOACH_FEEDBACK_GITHUB_TOKEN`) is a secret like the database
 * password: never in a client, a response, a log line, an exception message, the database or [toString]. Feedback is on only when the token
 * is not blank and [githubRepo] is `owner/name`; [status] says which, and why not.
 */
@ConfigurationProperties("garmincoach.feedback")
class FeedbackProperties(
    val githubToken: String? = null,
    val githubRepo: String? = null,
    /** The base of the screenshot link; unset = screenshots off, text feedback still works. */
    val publicUrl: String? = null,
    /** `http` only for a loopback host (the tests point it at WireMock). */
    val apiUrl: URI = URI.create("https://api.github.com"),
    val dailyLimit: Int = 5,
    val timeout: Duration = Duration.ofSeconds(10),
    val label: String = "feedback",
    val retentionCron: String = "0 40 3 * * *",
) {
    init {
        require(dailyLimit in 1..MAX_DAILY_LIMIT) { "garmincoach.feedback.daily-limit must be 1..$MAX_DAILY_LIMIT" }
        require(!timeout.isNegative && !timeout.isZero) { "garmincoach.feedback.timeout must be positive" }
        require(label.isNotBlank()) { "garmincoach.feedback.label must not be blank" }
        val scheme = apiUrl.scheme
        require(apiUrl.host != null && (scheme == "https" || (scheme == "http" && apiUrl.host in LOOPBACK_HOSTS))) {
            "garmincoach.feedback.api-url must be https (http only for a loopback host)"
        }
    }

    /** The token, trimmed; null when unset or blank (compose passes an empty value when the owner has not set it). */
    val token: String? get() = githubToken?.trim()?.takeIf { it.isNotEmpty() }

    /** The repo as `owner/name`, or null when unset or not matching [REPO]. */
    val repo: String? get() = githubRepo?.trim()?.takeIf { REPO.matches(it) }

    /**
     * The screenshot link's base without a trailing slash, or null when unset, blank or not an absolute https URL with a host (screenshots are
     * then off, [status] says why; a link in an issue must never point at a relative or http address).
     */
    val publicBase: String?
        get() {
            val base = publicUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
            val uri = try {
                URI(base)
            } catch (_: java.net.URISyntaxException) {
                return null
            }
            return base.takeIf { uri.scheme == "https" && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null }
        }

    fun status(): Status = when {
        token == null -> Status.Off("OPENCOACH_FEEDBACK_GITHUB_TOKEN is not set")
        repo == null -> Status.Off(if (githubRepo.isNullOrBlank()) "OPENCOACH_FEEDBACK_GITHUB_REPO is not set" else "OPENCOACH_FEEDBACK_GITHUB_REPO is not owner/name")
        else -> Status.On(
            checkNotNull(repo),
            if (publicBase == null && !publicUrl.isNullOrBlank()) "screenshots off: OPENCOACH_FEEDBACK_PUBLIC_URL is not an absolute https URL" else null,
        )
    }

    // Never the token, not even its length.
    override fun toString() = "FeedbackProperties(githubToken=${if (token == null) "unset" else "<redacted>"}, githubRepo=$repo, publicUrl=$publicBase, apiUrl=$apiUrl, dailyLimit=$dailyLimit)"

    sealed interface Status {
        /** The one INFO line at start (ADR 0032 section 4). */
        val line: String

        data class On(val repo: String, val note: String? = null) : Status {
            override val line get() = "Feedback to GitHub: on ($repo)" + (note?.let { "; $it" } ?: "")
        }

        data class Off(val reason: String) : Status {
            override val line get() = "Feedback to GitHub: off ($reason)"
        }
    }

    companion object {
        const val MAX_DAILY_LIMIT = 100
        /** `owner/name`; a name of dots only (`.`, `..`) is a path segment, not a repository. */
        val REPO = Regex("^[A-Za-z0-9-]+/(?!\\.+$)[A-Za-z0-9._-]+$")
        private val LOOPBACK_HOSTS = setOf("127.0.0.1", "localhost", "[::1]", "::1")
    }
}

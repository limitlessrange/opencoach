package dev.opencoach.app.feedback

import dev.opencoach.app.integrations.OutboundException
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.core.feedback.port.IssueResult
import dev.opencoach.core.feedback.port.IssueTracker
import org.slf4j.LoggerFactory
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.Duration

/**
 * `IssueTracker` over the GitHub REST API (ADR 0032 section 4): `POST {apiUrl}/repos/{repo}/issues` through [OutboundHttp] (one deadline, no
 * redirects, link-local refused), ONE attempt (a POST that timed out may have created the issue, a retry could duplicate it). `201` with a
 * numeric `number` is [IssueResult.Created]; everything else is [IssueResult.Failed]. GitHub's JSON stays here.
 *
 * [token] is a secret: it goes into one header and nowhere else. The log lines carry the status only, never the token, the text, the
 * username or the user id; an [OutboundException] has fixed text and is not logged with its cause.
 */
class GitHubIssueClient(
    private val http: OutboundHttp,
    private val mapper: JsonMapper,
    apiUrl: URI,
    private val repo: String,
    private val token: String,
    private val userAgent: String,
    private val timeout: Duration = Duration.ofSeconds(10),
) : IssueTracker {

    private val endpoint: URI = URI.create("${apiUrl.toString().trimEnd('/')}/repos/$repo/issues")

    // The token must not leak through a debugger or a stray "$client".
    override fun toString() = "GitHubIssueClient($repo)"

    override fun create(title: String, body: String, labels: List<String>): IssueResult {
        val payload = mapper.writeValueAsString(mapOf("title" to title, "body" to body, "labels" to labels))
        val reply = try {
            http.send(
                "POST",
                endpoint,
                mapOf(
                    "Authorization" to "Bearer $token",
                    "Accept" to "application/vnd.github+json",
                    "X-GitHub-Api-Version" to API_VERSION,
                    "User-Agent" to userAgent,
                    "Content-Type" to "application/json",
                ),
                payload,
                timeout,
            )
        } catch (_: OutboundException) {
            log.warn("Feedback to GitHub failed: unreachable")
            return IssueResult.Failed(null)
        }
        if (reply.status != CREATED) return failed(reply.status)
        val number = try {
            mapper.readTree(reply.body).get("number")
        } catch (_: RuntimeException) {
            null
        }
        if (number == null || !number.isIntegralNumber || !number.canConvertToInt() || number.asInt() < 1) return failed(reply.status)
        return IssueResult.Created(number.asInt())
    }

    private fun failed(status: Int): IssueResult {
        log.warn("Feedback to GitHub failed: status {}", status)
        if (status in HINT_STATUSES) log.warn("Feedback to GitHub: check OPENCOACH_FEEDBACK_GITHUB_TOKEN (expired, or no Issues access to {})", repo)
        return IssueResult.Failed(status)
    }

    private companion object {
        val log = LoggerFactory.getLogger(GitHubIssueClient::class.java)
        const val CREATED = 201
        const val API_VERSION = "2022-11-28"
        val HINT_STATUSES = setOf(401, 403, 404)
    }
}

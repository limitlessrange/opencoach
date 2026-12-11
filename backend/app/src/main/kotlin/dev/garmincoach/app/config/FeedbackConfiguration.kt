package dev.garmincoach.app.config

import dev.garmincoach.app.feedback.GitHubIssueClient
import dev.garmincoach.app.food.AppVersion
import dev.garmincoach.app.integrations.OutboundHttp
import dev.garmincoach.core.feedback.FeedbackService
import dev.garmincoach.core.feedback.FeedbackSettings
import dev.garmincoach.core.port.FeedbackRepository
import dev.garmincoach.core.port.IssueResult
import dev.garmincoach.core.port.IssueTracker
import dev.garmincoach.core.port.TransactionRunner
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

/** Wires feedback as a GitHub issue (ADR 0032): the service, the GitHub adapter (only when on) and the one start line. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FeedbackProperties::class)
class FeedbackConfiguration {

    /** One INFO line at start: on or off with the reason, never the token. Off: a tracker that is never called (the service refuses first). */
    @Bean
    fun issueTracker(properties: FeedbackProperties, mapper: JsonMapper): IssueTracker {
        val status = properties.status()
        log.info(status.line)
        val repo = (status as? FeedbackProperties.Status.On)?.repo ?: return IssueTracker { _, _, _ -> IssueResult.Failed(null) }
        return GitHubIssueClient(
            http = OutboundHttp(properties.timeout, MAX_REPLY_BYTES),
            mapper = mapper,
            apiUrl = properties.apiUrl,
            repo = repo,
            token = checkNotNull(properties.token),
            userAgent = AppVersion.userAgent(AppVersion.current, null),
            timeout = properties.timeout,
        )
    }

    @Bean
    fun feedbackService(
        repository: FeedbackRepository,
        tracker: IssueTracker,
        transactions: TransactionRunner,
        clock: Clock,
        properties: FeedbackProperties,
    ) = FeedbackService(
        repository, tracker, transactions, clock,
        FeedbackSettings(
            available = properties.status() is FeedbackProperties.Status.On,
            publicUrl = properties.publicBase,
            dailyLimit = properties.dailyLimit,
            label = properties.label,
        ),
    )

    private companion object {
        val log = LoggerFactory.getLogger(FeedbackConfiguration::class.java)
        const val MAX_REPLY_BYTES = 1L * 1024 * 1024
    }
}

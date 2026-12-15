package dev.garmincoach.app.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.scheduling.support.CronExpression

/**
 * `garmincoach.demo.*` (ADR 0044 section 5.1, D1/D5): the public demo server's mode. [enabled] (env `OPENCOACH_DEMO_ENABLED`) is off by
 * default; every demo bean reads it (D15) and does nothing while it is off. [restartCron] runs in the zone of `garmincoach.sync.zone`.
 */
@ConfigurationProperties("garmincoach.demo")
class DemoProperties(
    val enabled: Boolean = false,
    val restartCron: String = "0 30 4 * * *",
) {
    init {
        require(CronExpression.isValidExpression(restartCron)) { "garmincoach.demo.restart-cron is not a valid cron expression" }
    }
}

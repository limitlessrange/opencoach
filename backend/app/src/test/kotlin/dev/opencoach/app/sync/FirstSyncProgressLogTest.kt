package dev.opencoach.app.sync

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.model.UserId
import dev.opencoach.core.sync.FirstSyncProgress
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** ADR 0049 section 2.4: a retention choice that cannot be read does not stop the strip, but it is said in the log (class name only, no detail). */
class FirstSyncProgressLogTest {

    @Test
    fun `a failed read of the retention choice plans as usual and leaves one warning with the class name only`() {
        val logger = LoggerFactory.getLogger(FirstSyncProgress::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        try {
            val progress = FirstSyncProgress(
                modes = { GarminMode.CONNECTED },
                sleepDays = { _, _, _ -> 0 },
                daysPlanned = 180,
                clock = Clock.fixed(Instant.parse("2026-12-05T09:00:00Z"), ZoneOffset.UTC),
                zone = ZoneOffset.UTC,
                historyKeepFrom = { _, _ -> error("LEAK-detail of the read") },
                firstSync = { false },
            )

            assertThat(checkNotNull(progress.of(UserId(1), emptyList())).daysPlanned).isEqualTo(180)

            val lines = appender.list.map { it.level.toString() + " " + it.formattedMessage }
            assertThat(lines).hasSize(1)
            assertThat(lines.single()).startsWith("WARN").contains("IllegalStateException").doesNotContain("LEAK")
        } finally {
            logger.detachAppender(appender)
        }
    }
}

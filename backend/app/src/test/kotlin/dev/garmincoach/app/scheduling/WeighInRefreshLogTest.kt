package dev.garmincoach.app.scheduling

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.GarminDataSources
import dev.garmincoach.core.port.WeighInRefresh
import dev.garmincoach.core.sync.SyncAvailability
import dev.garmincoach.core.sync.SyncService
import dev.garmincoach.core.sync.SyncSettings
import io.mockk.confirmVerified
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/**
 * ADR 0031 A8.4: a weigh-in refresh for a user without a Garmin key makes no Garmin call and is logged as what it is (the user's
 * sync reason), never as "Garmin did not answer".
 */
class WeighInRefreshLogTest {

    @Test
    fun `a user without a key is logged as such and Garmin is not asked`() {
        val sources = mockk<GarminDataSources>()
        val service = SyncService(
            sources, mockk(), mockk(), mockk(), mockk(), mockk(),
            { SyncAvailability.Disabled(UserSyncAvailability.NO_KEY_NON_OWNER) },
            SyncSettings(zone = ZoneOffset.UTC),
            Clock.fixed(Instant.parse("2026-12-02T08:00:00Z"), ZoneOffset.UTC),
        )
        val logger = LoggerFactory.getLogger(SyncService::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        val outcome = try {
            service.refreshWeightToday(UserId(7))
        } finally {
            logger.detachAppender(appender)
        }

        assertThat(outcome).isEqualTo(WeighInRefresh.FAILED)
        confirmVerified(sources)
        val lines = appender.list.map { it.formattedMessage }
        assertThat(lines).singleElement().asString()
            .contains("weigh-ins of user", "not refreshed", UserSyncAvailability.NO_KEY_NON_OWNER)
            .doesNotContain("did not answer", "rate")
    }
}

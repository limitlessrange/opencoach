package dev.opencoach.app.config

import dev.opencoach.app.account.AccountExporter
import dev.opencoach.app.account.ExportTickets
import dev.opencoach.app.account.FirstDayKept
import dev.opencoach.app.account.OwnData
import dev.opencoach.app.account.OwnRetention
import dev.opencoach.app.account.OwnRoutes
import dev.opencoach.app.account.OwnRoutesStore
import dev.opencoach.app.account.OwnRetentionStore
import dev.opencoach.app.auth.SessionTokens
import dev.opencoach.app.food.AppVersion
import dev.opencoach.app.settings.SyncProperties
import dev.opencoach.core.sync.port.HistoryKeepFrom
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires the export of one's own data (ADR 0049, #45): the ZIP writer and the one-use tickets, which live in memory for the life of the server. */
@Configuration(proxyBeanMethods = false)
class AccountConfiguration {

    @Bean
    fun accountExporter(data: OwnData, clock: Clock, sync: SyncProperties) = AccountExporter(data, clock, sync.zone, AppVersion.current)

    @Bean
    fun ownRetention(store: OwnRetentionStore, clock: Clock, sync: SyncProperties) = OwnRetention(store, clock, sync.zone)

    @Bean
    fun ownRoutes(store: OwnRoutesStore, clock: Clock) = OwnRoutes(store, clock)

    /** The first day the person keeps, for the sync (ADR 0049 section 2.4): no row or no choice is null, and the sync fetches as it always did. */
    @Bean
    fun historyKeepFrom(store: OwnRetentionStore) = HistoryKeepFrom { userId, today ->
        store.read(userId.value)?.choice?.history?.let { FirstDayKept.of(today, it) }
    }

    @Bean
    fun exportTickets(clock: Clock) = ExportTickets(clock, SessionTokens::generate, SessionTokens::sha256Hex)
}

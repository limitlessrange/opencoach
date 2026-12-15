package dev.garmincoach.app.config

import dev.garmincoach.app.auth.AuthBootstrap
import dev.garmincoach.app.auth.AuthProperties
import dev.garmincoach.app.auth.AuthRepository
import dev.garmincoach.app.auth.AuthService
import dev.garmincoach.app.auth.LoginThrottle
import dev.garmincoach.app.auth.UserAdminRepository
import dev.garmincoach.app.auth.UserAdminService
import dev.garmincoach.app.connection.UserKeyStore
import dev.garmincoach.app.web.AuthFilter
import dev.garmincoach.app.web.PasswordChangeGate
import dev.garmincoach.app.web.SessionCookies
import dev.garmincoach.app.web.UserScopeFilter
import dev.garmincoach.app.persistence.UserScope
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.onboarding.OnboardingService
import dev.garmincoach.core.sync.SyncService
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires login and sessions (ADR 0018). The filter and the bootstrap are always there and no-op unless [AuthProperties.enabled]. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthProperties::class)
class AuthConfiguration {

    @Bean
    fun loginThrottle(demo: DemoProperties) = LoginThrottle(usernameLimited = !demo.enabled)

    @Bean
    fun authService(repository: AuthRepository, clock: Clock, throttle: LoginThrottle) = AuthService(repository, clock, throttle)

    @Bean
    fun sessionCookies(properties: AuthProperties) = SessionCookies(properties)

    @Bean
    fun authFilter(properties: AuthProperties, service: AuthService, cookies: SessionCookies) = AuthFilter(properties, service, cookies)

    @Bean
    fun authBootstrap(repository: AuthRepository, properties: AuthProperties, service: AuthService, clock: Clock, onboarding: OnboardingService) =
        // ADR 0033 section 2.1: the rows are RLS-scoped, so the bootstrap acts as the user it just created.
        AuthBootstrap(repository, properties, service, clock) { userId -> UserScope.run(userId) { onboarding.markExisting(UserId(userId)) } }

    /** ADR 0019 U2/U14: always registered, like [AuthFilter]; reads the same typed flag. */
    @Bean
    fun userScopeFilter(properties: AuthProperties, repository: AuthRepository) = UserScopeFilter(properties, repository)

    /** ADR 0019 U9/U14: always registered, like [AuthFilter]; reads the same typed flag. */
    @Bean
    fun passwordChangeGate(properties: AuthProperties) = PasswordChangeGate(properties)

    /**
     * ADR 0019 U5/U8: key presence and cleanup go through the one [UserKeyStore] (one path builder for `users/<id>`).
     * Deleting a user drops their key directory and Garmin client, and the sync's in-memory state of that user.
     */
    @Bean
    fun userAdminService(
        repository: UserAdminRepository,
        users: AuthRepository,
        service: AuthService,
        keys: UserKeyStore,
        sync: SyncService,
        clock: Clock,
    ) = UserAdminService(
        repository = repository,
        auth = users,
        passwords = service,
        keys = { userId -> keys.hasKey(UserId(userId)) },
        keyCleanup = { userId ->
            // forgetUser cannot fail: first, so a failing key removal never leaves the sync state behind.
            sync.forgetUser(UserId(userId))
            keys.removeUser(UserId(userId))
        },
        clock = clock,
    )
}

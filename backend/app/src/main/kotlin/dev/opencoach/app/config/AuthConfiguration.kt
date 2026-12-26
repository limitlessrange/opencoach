package dev.opencoach.app.config

import dev.opencoach.app.account.OwnRoutes
import dev.opencoach.app.auth.AuthBootstrap
import dev.opencoach.app.auth.AuthProperties
import dev.opencoach.app.auth.AuthRepository
import dev.opencoach.app.auth.AuthService
import dev.opencoach.app.auth.LoginThrottle
import dev.opencoach.app.auth.SecondFactorRepository
import dev.opencoach.app.auth.SecondFactorService
import dev.opencoach.app.auth.SecondFactorVault
import dev.opencoach.app.integrations.SecretsKeyProvider
import dev.opencoach.app.auth.UserAdminRepository
import dev.opencoach.app.auth.UserAdminService
import dev.opencoach.app.connection.UserKeyStore
import dev.opencoach.app.settings.DemoProperties
import dev.opencoach.app.settings.RoutesProperties
import dev.opencoach.app.web.AuthFilter
import dev.opencoach.app.web.PasswordChangeGate
import dev.opencoach.app.web.SessionCookies
import dev.opencoach.app.web.UserScopeFilter
import dev.opencoach.app.scope.UserScope
import dev.opencoach.core.model.UserId
import dev.opencoach.core.onboarding.OnboardingService
import dev.opencoach.core.sync.SyncService
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires login and sessions (ADR 0018). The filter and the bootstrap are always there and no-op unless [AuthProperties.enabled]. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthProperties::class, RoutesProperties::class, DemoProperties::class)
class AuthConfiguration {

    @Bean
    fun loginThrottle(demo: DemoProperties) = LoginThrottle(usernameLimited = !demo.enabled)

    @Bean
    fun secondFactorVault(secrets: SecretsKeyProvider): SecondFactorVault = SecretsSecondFactorVault(secrets)

    @Bean
    fun secondFactorService(repository: SecondFactorRepository, vault: SecondFactorVault, clock: Clock, throttle: LoginThrottle) =
        SecondFactorService(repository, vault, clock, throttle)

    @Bean
    fun authService(repository: AuthRepository, clock: Clock, throttle: LoginThrottle, secondFactor: SecondFactorService) =
        AuthService(repository, clock, throttle, secondFactor = secondFactor)

    @Bean
    fun sessionCookies(properties: AuthProperties) = SessionCookies(properties)

    @Bean
    fun authFilter(properties: AuthProperties, service: AuthService, cookies: SessionCookies) = AuthFilter(properties, service, cookies)

    @Bean
    fun authBootstrap(
        repository: AuthRepository,
        properties: AuthProperties,
        service: AuthService,
        clock: Clock,
        onboarding: OnboardingService,
        ownRoutes: OwnRoutes,
        routes: RoutesProperties,
        demo: DemoProperties,
    ) =
        // ADR 0033 section 2.1: the rows are RLS-scoped, so the bootstrap acts as the user it just created.
        AuthBootstrap(repository, properties, service, clock) { userId ->
            UserScope.run(userId) {
                onboarding.markExisting(UserId(userId))
                // ADR 0046 section 2.3: routes are opt in, except where nobody could ever opt in (the demo) or the stack is synthetic (the stub).
                if (routes.bootstrapUserOn || demo.enabled) ownRoutes.startOn(userId)
            }
        }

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
        secondFactor: SecondFactorService,
    ) = UserAdminService(
        secondFactor = secondFactor,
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

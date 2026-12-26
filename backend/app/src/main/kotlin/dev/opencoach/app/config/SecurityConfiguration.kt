package dev.opencoach.app.config

import dev.opencoach.app.auth.Role
import dev.opencoach.app.auth.SecondFactorService
import dev.opencoach.app.auth.UserAdminRepository
import dev.opencoach.app.food.AppVersion
import dev.opencoach.app.persistence.JdbcLoginRolePrivileges
import dev.opencoach.app.persistence.JdbcServerSettings
import dev.opencoach.app.security.ActiveAdminCount
import dev.opencoach.app.security.AdminsWithoutSecondFactor
import dev.opencoach.app.security.BackupNote
import dev.opencoach.app.security.LoginRoleCheck
import dev.opencoach.app.security.SecurityStatusService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Clock

/** The Veiligheid page's read model (ADR 0046 section 1.5). Always registered, like the controller. */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    fun securityStatusService(jdbc: JdbcTemplate, settings: JdbcServerSettings, users: UserAdminRepository, secondFactor: SecondFactorService, clock: Clock) =
        SecurityStatusService(
            loginRole = LoginRoleCheck(JdbcLoginRolePrivileges(jdbc)),
            backupNote = BackupNote { settings.get(SecurityStatusService.BACKUP_KEY) },
            admins = ActiveAdminCount { users.listUsers().count { it.role == Role.ADMIN && it.disabledAt == null } },
            adminsWithoutSecondFactor = AdminsWithoutSecondFactor {
                val active = users.listUsers().filter { it.role == Role.ADMIN && it.disabledAt == null }.map { it.id }
                active.size - secondFactor.withSecondFactor(active).size
            },
            clock = clock,
            version = AppVersion::serverVersion,
        )
}

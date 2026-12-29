package dev.opencoach.app.config

import dev.opencoach.app.settings.SchedulingProperties
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.context.annotation.Condition
import org.springframework.context.annotation.ConditionContext
import org.springframework.context.annotation.Conditional
import org.springframework.context.annotation.Configuration
import org.springframework.core.type.AnnotatedTypeMetadata
import org.springframework.scheduling.annotation.EnableScheduling

/** Turns on `@Scheduled`. Tests disable it with `garmincoach.scheduling.enabled=false` to control timing themselves. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Conditional(SchedulingEnabled::class)
class SchedulingConfiguration

/**
 * Reads the typed [SchedulingProperties.enabled], so `1`, `yes` and `on` mean what they mean to the binder (agent-os/standards/global/secrets.md).
 * A condition runs before the properties bean exists, so it binds the same prefix itself. Unset: on.
 */
class SchedulingEnabled : Condition {
    override fun matches(context: ConditionContext, metadata: AnnotatedTypeMetadata): Boolean =
        Binder.get(context.environment).bind("garmincoach.scheduling", SchedulingProperties::class.java).orElseGet { SchedulingProperties() }.enabled
}

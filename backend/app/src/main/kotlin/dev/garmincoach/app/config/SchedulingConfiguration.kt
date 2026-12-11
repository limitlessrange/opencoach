package dev.garmincoach.app.config

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling

/** Turns on `@Scheduled`. Tests disable it with `garmincoach.scheduling.enabled=false` to control timing themselves. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = ["garmincoach.scheduling.enabled"], havingValue = "true", matchIfMissing = true)
class SchedulingConfiguration

package dev.garmincoach.garmin

import java.net.URI
import java.time.Duration

data class GarminClientConfig(
    val baseUrl: URI = URI.create("https://personal.connectapi.garmin.com"),
    val requestTimeout: Duration = Duration.ofSeconds(30),
    val tokenRenewBefore: Duration = Duration.ofHours(1),
    val maxRateLimitRetries: Int = 3,
    val initialBackoff: Duration = Duration.ofSeconds(2),
    val maxBackoff: Duration = Duration.ofSeconds(60),
    val minRequestInterval: Duration = Duration.ofMillis(250),
)

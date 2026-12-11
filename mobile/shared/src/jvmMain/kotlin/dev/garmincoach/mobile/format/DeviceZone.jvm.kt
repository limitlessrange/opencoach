package dev.garmincoach.mobile.format

import java.time.Instant
import java.time.ZoneId

actual fun deviceUtcOffsetSeconds(epochSeconds: Long): Int =
    ZoneId.systemDefault().rules.getOffset(Instant.ofEpochSecond(epochSeconds)).totalSeconds

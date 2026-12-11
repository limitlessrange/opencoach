package dev.garmincoach.app.support

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A [Clock] a test can move (follow-up flows across days). Zone views share the same moving instant. */
class MutableClock(var now: Instant, private val zone: ZoneId = ZoneOffset.UTC) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun instant(): Instant = now
    override fun withZone(zone: ZoneId): Clock {
        val source = this
        return object : Clock() {
            override fun getZone(): ZoneId = zone
            override fun withZone(zone: ZoneId): Clock = source.withZone(zone)
            override fun instant(): Instant = source.instant()
        }
    }
}

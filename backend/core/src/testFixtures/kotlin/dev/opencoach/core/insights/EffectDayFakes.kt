package dev.opencoach.core.insights

import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.insights.port.EffectDay
import dev.opencoach.core.insights.port.EffectDayQueries
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId

/** The effect-day port on top of in-memory [DashboardInputs]: every read goes through `inputs.days`, so its counters still count. */
fun DashboardInputs.effectDays(): EffectDayQueries = object : EffectDayQueries {
    override fun days(userId: UserId, range: DateRange): List<EffectDay> =
        this@effectDays.days(userId, range).map {
            EffectDay(it.date, it.hrvLastNight, it.restingHeartRate, it.sleepScore, it.sleepSeconds, it.sleepEnd, it.stressAvg)
        }
}

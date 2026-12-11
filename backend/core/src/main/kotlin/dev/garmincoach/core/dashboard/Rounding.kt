package dev.garmincoach.core.dashboard

import java.math.BigDecimal
import java.math.RoundingMode

/** The one rounding rule of ADR 0004 R1: HALF_UP, through BigDecimal so 0.25 is a tie and not a binary artefact. */
internal object Rounding {
    fun round(value: BigDecimal, scale: Int): BigDecimal = value.setScale(scale, RoundingMode.HALF_UP)

    fun round(value: Double, scale: Int): Double = round(BigDecimal.valueOf(value), scale).toDouble()

    fun roundToInt(value: BigDecimal): Int = round(value, 0).intValueExact()
}

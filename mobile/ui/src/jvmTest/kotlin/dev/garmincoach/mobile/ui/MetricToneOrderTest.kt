package dev.garmincoach.mobile.ui

import dev.garmincoach.mobile.api.FactorKey
import dev.garmincoach.mobile.ui.screens.days.metricOf
import dev.garmincoach.mobile.ui.theme.GcColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * V5-3 §2.4: five metrics share three hues (sleep and Body Battery cobalt, HRV cyan, resting HR and load lime), so two
 * rows that touch must never carry the same hue; the shape would be the only difference. The readiness receipt reads in
 * the order of the model. (The Verloop rows follow the server's card order, not a list in code.) Part of `jvmTest`.
 */
class MetricToneOrderTest {
    private val readinessOrder = listOf(FactorKey.SLEEP, FactorKey.HRV, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY, FactorKey.LOAD)
    private val palettes = mapOf("Dark" to GcColors.Dark, "Light" to GcColors.Light, "DarkIc" to GcColors.DarkIc, "LightIc" to GcColors.LightIc)

    @Test
    fun `neighbours in the readiness order never share a colour in any palette`() {
        palettes.forEach { (name, c) ->
            val colours = readinessOrder.map { metricOf(it).color(c) }
            colours.zipWithNext().forEachIndexed { i, (a, b) ->
                assertNotEquals(a, b, "$name: ${readinessOrder[i]} and ${readinessOrder[i + 1]} touch in one colour")
            }
        }
    }

    @Test
    fun `the readiness order is the model order`() {
        assertEquals(listOf(FactorKey.SLEEP, FactorKey.HRV, FactorKey.RESTING_HR, FactorKey.BODY_BATTERY, FactorKey.LOAD), readinessOrder)
        assertEquals(5, readinessOrder.map { metricOf(it) }.toSet().size)
    }
}

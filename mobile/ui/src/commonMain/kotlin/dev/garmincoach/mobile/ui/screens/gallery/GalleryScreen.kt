package dev.garmincoach.mobile.ui.screens.gallery

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.Page
import dev.garmincoach.mobile.ui.components.BandRow
import dev.garmincoach.mobile.ui.components.BandStrip
import dev.garmincoach.mobile.ui.components.ChartPoint
import dev.garmincoach.mobile.ui.components.EffectStrip
import dev.garmincoach.mobile.ui.components.EmptyState
import dev.garmincoach.mobile.ui.components.ErrorState
import dev.garmincoach.mobile.ui.components.ExplainedChart
import dev.garmincoach.mobile.ui.components.LargeTitle
import dev.garmincoach.mobile.ui.components.Metric
import dev.garmincoach.mobile.ui.components.Panel
import dev.garmincoach.mobile.ui.components.SectionHeader
import dev.garmincoach.mobile.ui.components.SlotBar
import dev.garmincoach.mobile.ui.components.SlotPart
import dev.garmincoach.mobile.ui.components.SquareState
import dev.garmincoach.mobile.ui.components.StaleBanner
import dev.garmincoach.mobile.ui.components.TrendSquares
import dev.garmincoach.mobile.ui.components.WarmingUp
import dev.garmincoach.mobile.ui.theme.Gc

/**
 * The component library on one page, with the design mock's invented numbers (system.md header: readiness 66,
 * HRV 58 → 46). A debug start tab (`-initialTab gallery`) for screenshots and for the screen builders; no API data.
 */
@Composable
fun GalleryScreen() {
    val v2 = LocalLang.current.dict.v2
    var range by remember { mutableStateOf(1) }
    Page {
        LargeTitle("Components", "design v2 library, mock data")

        SectionHeader("ExplainedChart")
        Panel {
            val hrv = listOf(61, 58, 63, 60, 57, 62, 59, 64, 61, 58, 60, 62, 59, 57, 61, 63, 60, 58, 62, 59, 61, 60, 57, 59, 62, 58, 58, 46)
            ExplainedChart(
                metric = Metric.HRV, ranges = v2.rangeLabels, selectedRange = range, onRange = { range = it },
                takeaway = "HRV vandaag 46 ms: je laagste in 4 weken, onder je normaal.",
                points = hrv.map { ChartPoint(it.toDouble()) }, low = 52.0, high = 71.0,
                normalLabel = v2.yourNormal("52", "71"), todayPill = v2.tonight("46 ms"),
                a11y = "HRV, 28 dagen. Jouw normaal 52 tot 71 milliseconden. Vandaag 46, je laagste in 4 weken.",
                watZieJeTitle = v2.watZieJe,
                watZieJe = "De stippen zijn je dagen, de lijn het 7-daggemiddelde. Het vlak in dezelfde kleur is jouw normaal. Vandaag ligt eronder.",
            )
        }

        SectionHeader("SlotBar · ReadinessReceipt")
        Panel {
            SlotBar(
                parts = listOf(
                    SlotPart(Metric.SLEEP, "slaap", 19.2, 30.0, "19,2"),
                    SlotPart(Metric.HRV, "HRV", 16.4, 25.0, "16,4"),
                    SlotPart(Metric.RHR, "rusthartslag", 12.4, 20.0, "12,4"),
                    SlotPart(Metric.BB, "Body Battery", 7.8, 15.0, "7,8"),
                    SlotPart(Metric.LOAD, "belasting", 10.0, 10.0, "10"),
                ),
                writtenSum = v2.writtenSum("66", "slaap 19,2 + HRV 16,4 + rusthartslag 12,4 + Body Battery 7,8 + belasting 10", "65,8"),
                together = v2.together("66"),
            )
        }

        SectionHeader("BandRow")
        Panel {
            BandRow(
                Metric.HRV, "HRV", "46", "ms",
                strip = { BandStrip(Metric.HRV, 46.0, 52.0, 71.0, 35.0, 85.0) },
                word = v2.bands.below, arrow = -1, points = v2.pointsOf("16,4", "25"),
            )
            BandRow(
                Metric.RHR, "Rusthartslag", "55", "bpm",
                strip = { BandStrip(Metric.RHR, 55.0, 48.7, 54.3, 40.0, 65.0) },
                word = v2.bands.slightlyAbove, arrow = 1, points = v2.pointsOf("12,4", "20"),
            )
        }

        SectionHeader("EffectStrip")
        Panel {
            Text("● HRV 7,4 ms lager de ochtend erna", style = Gc.type.takeaway, color = Gc.colors.ink, modifier = Modifier.padding(bottom = 8.dp))
            EffectStrip(
                Metric.HRV, sessions = listOf(-12.0, -9.5, -8.0, -7.6, -7.0, -6.2, -5.1, -4.0, 1.5), mean = -7.4, halfBand = 3.0,
                meanPill = v2.meanPill("−7,4 ms"), normalLabel = v2.normalLabel,
                axisLower = v2.axisLower, axisNone = v2.axisNone, axisHigher = v2.axisHigher,
                a11y = "HRV 7,4 milliseconden lager de ochtend erna, 8 van 9 lager, 9 keer.",
            )
            Text("duidelijk · teken van belasting · 9 keer · 8 van 9 lager", style = Gc.type.footnote, color = Gc.colors.ink2, modifier = Modifier.padding(top = 8.dp))
        }

        SectionHeader("TrendSquares")
        Panel {
            TrendSquares(
                listOf(SquareState.MARKED, SquareState.MARKED, SquareState.SAME, SquareState.SAME, SquareState.BETTER, SquareState.NONE, SquareState.BETTER),
                a11y = "7 dagen: 2 gemarkeerd, 2 hetzelfde, 2 beter, 1 zonder antwoord",
            )
        }

        SectionHeader("States")
        StaleBanner(v2.stale("07:12"))
        Panel { WarmingUp(v2.warming(6), v2.warmingCount(22, 28), 22, 28) }
        EmptyState("Nog geen trainingen", "Ze verschijnen hier na een synchronisatie.")
        ErrorState(v2.errorTitle, v2.errorCause, v2.retry, {}, v2.changeServer, {})
    }
}

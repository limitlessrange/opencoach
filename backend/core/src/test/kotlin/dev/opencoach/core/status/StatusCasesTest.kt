package dev.opencoach.core.status

import dev.opencoach.core.body.BodyAnswer
import dev.opencoach.core.body.BodySeverity
import dev.opencoach.core.body.HealingRules
import dev.opencoach.core.body.Usual
import dev.opencoach.core.call.Call
import dev.opencoach.core.call.CallLevel
import dev.opencoach.core.call.CallReason
import dev.opencoach.core.call.CallStatus
import dev.opencoach.core.dashboard.RangeStatus
import dev.opencoach.core.workout.TrainingEffect
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalTime

/** ADR 0014 section 8: every case of `docs/adr/0014-status-cases.json` against the rule objects. */
class StatusCasesTest {
    private val cases: JsonNode = ObjectMapper().readTree(Files.readString(Path.of("../../docs/adr/0014-status-cases.json")))

    private fun JsonNode.textOrNull(): String? = if (this.isNull || this.isMissingNode) null else asString()
    private fun JsonNode.intOrNull(): Int? = if (this.isNull || this.isMissingNode) null else asInt()
    private fun JsonNode.doubleOrNull(): Double? = if (this.isNull || this.isMissingNode) null else asDouble()

    private fun section(name: String, test: (JsonNode) -> Unit): List<DynamicTest> {
        val list = cases[name].toList()
        assertThat(list).describedAs(name).isNotEmpty()
        return list.mapIndexed { i, c -> DynamicTest.dynamicTest("$name $i ${c.path("why")?.asString() ?: c.toString()}") { test(c) } }
    }

    @TestFactory
    fun performingWord() = section("performingWord") { c ->
        val normal = NormalWeek(c.path("low").asDouble(), 0.0, c.path("high").asDouble(), 8)
        assertThat(PerformingRules.word(c.path("current").asDouble(), normal).name).isEqualTo(c.path("expected").asString())
    }

    @TestFactory
    fun normalWeek() = section("normalWeek") { c ->
        val e = c.path("expected")
        assertThat(PerformingRules.normalWeek(c.path("loads").toList().map { it.asDouble() }))
            .isEqualTo(NormalWeek(e["low"].asDouble(), e["median"].asDouble(), e["high"].asDouble(), e["weeks"].asInt()))
    }

    @TestFactory
    fun sleepMorning() = section("sleepMorning") { c ->
        val seconds = c.path("sleepSeconds").asInt()
        val signDelta = { name: String, worse: Double -> when (c[name].asString()) { "WORSE" -> worse; "NO_DATA" -> null; else -> 0.0 } }
        val sampleDays = c.path("durationSampleDays").intOrNull()
        val duration = if (sampleDays != null) {
            m(seconds, delta = signDelta("durationSign", -5000.0), mean28 = null, valid = false)
        } else {
            m(seconds, delta = signDelta("durationSign", -5000.0), mean28 = c.path("durationMean").doubleOrNull(), sd28 = c.path("durationSd").doubleOrNull())
        }.let { if (sampleDays != null) it.copy(baseline28d = it.baseline28d.copy(sampleDays = sampleDays)) else it }
        val d = statusDashboard(
            sleepDuration = duration,
            sleepScore = m(75, delta = signDelta("scoreSign", -15.0)),
            needMinutes = c.path("needMinutes").intOrNull(),
            sleepRange = range(RangeStatus.valueOf(c.path("sleepRange").asString())),
        )
        val morning = SleepStressRules.morning(d)
        assertThat(morning.state?.name).isEqualTo(c.path("expected").textOrNull())
        assertThat(morning.learningHave).isEqualTo(c.path("learningHave").intOrNull())
    }

    @TestFactory
    fun stressLevel() = section("stressLevel") { c ->
        assertThat(SleepStressRules.stressLevel(c.path("value").asInt()).name).isEqualTo(c.path("expected").asString())
    }

    @TestFactory
    fun healingState() = section("healingState") { c ->
        val usual = c.path("usual").takeUnless { it.isNull }?.let { Usual(it["low"].asInt(), it["median"].asInt(), it["high"].asInt(), 3) }
        val state = HealingRules.state(c.path("answers").toList().map { BodyAnswer.valueOf(it.asString()) }, BodySeverity.valueOf(c.path("severity").asString()), c.path("day").asInt(), usual)
        assertThat(state.name).isEqualTo(c.path("expected").asString())
    }

    @TestFactory
    fun intensity() = section("intensity") { c ->
        assertThat(TrainingEffect.intensity(c.path("aerobic").doubleOrNull(), c.path("anaerobic").doubleOrNull()).name).isEqualTo(c.path("expected").asString())
    }

    @TestFactory
    fun disagreement() = section("disagreement") { c ->
        val level = c.path("level").textOrNull()?.let { CallLevel.valueOf(it) }
        val energy = c.path("energy").intOrNull()
        val reasons = c.path("energyLowCap").textOrNull()?.let { listOf(CallReason.EnergyLow(energy ?: 1, CallLevel.valueOf(it))) }.orEmpty()
        val call = Call(if (level == null) CallStatus.INSUFFICIENT_DATA else CallStatus.OK, level, reasons, emptyList())
        assertThat(DisagreementRule.of(energy, call)?.name).isEqualTo(c.path("expected").textOrNull())
    }

    @TestFactory
    fun phase() = section("phase") { c ->
        assertThat(PhaseRule.of(LocalTime.parse(c.path("time").asString()), c.path("sessionEnded").asBoolean()).name).isEqualTo(c.path("expected").asString())
    }

    @TestFactory
    fun night() = section("night") { c ->
        assertThat(NightArrival.status(c.path("sleepIn").asBoolean(), LocalTime.parse(c.path("time").asString())).name).isEqualTo(c.path("expected").asString())
    }

    @TestFactory
    fun bedtime() = section("bedtime") { c ->
        assertThat(Bedtime.around(LocalTime.parse(c.path("usualWake").asString()), c.path("needMinutes").asInt())).isEqualTo(LocalTime.parse(c.path("expected").asString()))
    }
}

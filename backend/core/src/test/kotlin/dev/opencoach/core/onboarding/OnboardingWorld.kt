package dev.opencoach.core.onboarding

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.energy.DisplayService
import dev.opencoach.core.energy.EnergySettingsService
import dev.opencoach.core.energy.EnergyWipeService
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.FakeProfiles
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** The services of ADR 0033 over the in-memory fakes, with a fixed clock; shared by the service tests of task A. */
class OnboardingWorld(
    now: Instant = Instant.parse("2026-12-05T09:14:03Z"),
    demo: Boolean = false,
    /** The zone of the calendar days (`garmincoach.sync.zone`); ADR 0051 H7 counts local days. */
    val zone: ZoneId = ZoneId.of("UTC"),
    val clock: Clock = Clock.fixed(now, ZoneOffset.UTC),
) {
    val functions = FakeFunctionsRepository()
    val onboardingRepo = FakeOnboardingRepository()
    val modes = FakeGarminModes(default = GarminMode.PENDING)
    val evidence = FakeFunctionEvidence()
    val profiles = FakeProfiles()
    val defaults = FunctionDefaults(modes, evidence, clock, zone)
    val energySettingsRepo = FakeEnergySettingsRepository()
    val displayRepo = FakeDisplayRepository()
    val energyWipeRepo = FakeEnergyDataWipe(energySettingsRepo)
    val functionsService = FunctionsService(functions, onboardingRepo, modes, profiles, energySettingsRepo, defaults, DirectTransactions, clock, zone, demo)
    val onboarding = OnboardingService(onboardingRepo, functionsService, DirectTransactions, clock)
    val reader = ActiveFunctionsReader(functions, defaults)
    val energySettings = EnergySettingsService(energySettingsRepo, DirectTransactions, clock)
    val display = DisplayService(displayRepo, { reader.read(it).energy }, DirectTransactions, clock)
    val energyWipe = EnergyWipeService(energyWipeRepo, { functionsService.set(it, FunctionName.ENERGY, false) }, display, DirectTransactions)

    fun mode(mode: GarminMode, user: UserId = TEST_USER) {
        modes.modes[user] = mode
    }

    fun evidence(foodDays: Int, foodKnown: Boolean, weighIns: Int, weightKnown: Boolean, user: UserId = TEST_USER) {
        evidence.food[user] = Evidence(foodDays, foodKnown)
        evidence.weight[user] = Evidence(weighIns, weightKnown)
    }
}

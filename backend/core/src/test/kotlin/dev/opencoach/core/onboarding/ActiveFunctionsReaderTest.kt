package dev.opencoach.core.onboarding

import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

/** ADR 0033 ruling E17: the stored row, else the live section 3.2 defaults; a read never writes. */
class ActiveFunctionsReaderTest {
    private val world = OnboardingWorld()
    private val repository = world.functions
    private val reader = world.reader
    private val at = Instant.parse("2026-12-01T10:00:00Z")

    private fun row(active: ActiveFunctions) =
        StoredFunctions(active, false, false, false, DefaultsFrom.PLAIN, at, at)

    @Test
    fun `a user without a row and without a key reads the plain defaults, not everything on`() {
        world.mode(GarminMode.PENDING, UserId(1))

        assertThat(reader.read(UserId(1))).isEqualTo(ActiveFunctions(week = true, food = false, weight = false))
    }

    @Test
    fun `a connected user without a row reads the live evidence defaults, computed on every call`() {
        world.mode(GarminMode.CONNECTED, UserId(1))
        world.evidence(foodDays = 7, foodKnown = true, weighIns = 0, weightKnown = true, user = UserId(1))
        assertThat(reader.read(UserId(1))).isEqualTo(ActiveFunctions(week = true, food = true, weight = false))

        world.evidence(foodDays = 6, foodKnown = true, weighIns = 1, weightKnown = true, user = UserId(1))
        assertThat(reader.read(UserId(1))).isEqualTo(ActiveFunctions(week = true, food = false, weight = true))
    }

    @Test
    fun `reading never writes a row`() {
        world.mode(GarminMode.CONNECTED, UserId(1))
        world.evidence(foodDays = 20, foodKnown = true, weighIns = 5, weightKnown = true, user = UserId(1))

        reader.read(UserId(1))

        assertThat(repository.rows).isEmpty()
    }

    @Test
    fun `a fixed row is read as stored whatever the evidence says now`() {
        world.mode(GarminMode.CONNECTED, UserId(1))
        world.evidence(foodDays = 20, foodKnown = true, weighIns = 5, weightKnown = true, user = UserId(1))
        repository.rows[UserId(1)] = row(ActiveFunctions(week = true, food = false, weight = false))

        assertThat(reader.read(UserId(1))).isEqualTo(ActiveFunctions(week = true, food = false, weight = false))
    }

    @Test
    fun `a switch changed through the repository is read at once and another user is untouched`() {
        repository.rows[UserId(1)] = row(ActiveFunctions.ALL_ON)
        repository.rows[UserId(2)] = row(ActiveFunctions.ALL_ON)

        repository.set(UserId(1), FunctionName.WEIGHT, false, at)

        assertThat(reader.read(UserId(1)).weight).isFalse()
        assertThat(reader.read(UserId(2))).isEqualTo(ActiveFunctions.ALL_ON)
    }
}

package dev.opencoach.core.notify

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0033 section 3.3 and section 9: which types a person's functions and key hold, and the `hidden` list of the settings response. */
class NotificationScopeTest {
    @Test
    fun `all on with a key hides nothing`() {
        assertThat(NotificationScope.ALL.hidden()).isEmpty()
        assertThat(PushType.entries).allMatch { NotificationScope.ALL.allows(it) }
    }

    @Test
    fun `Weekplan off holds T5, Gewicht off holds T2, no key holds T1 and T4, in the order of the response's types`() {
        assertThat(NotificationScope(week = false, weight = true, garmin = true, energy = true).hidden()).containsExactly("week")
        assertThat(NotificationScope(week = true, weight = false, garmin = true, energy = true).hidden()).containsExactly("weighIn")
        assertThat(NotificationScope(week = true, weight = true, garmin = false, energy = true).hidden()).containsExactly("workout", "garmin")
        assertThat(NotificationScope(week = false, weight = false, garmin = false, energy = true).hidden()).containsExactly("workout", "weighIn", "garmin", "week")
    }

    @Test
    fun `energyLow is hidden and T6 held while Energie is off or the consent is not current, last in the order of the response`() {
        val off = NotificationScope(week = true, weight = true, garmin = true, energy = false)

        assertThat(off.hidden()).containsExactly("energyLow", "dayCheck")
        assertThat(off.allows(PushType.ENERGY_LOW)).isFalse()
        assertThat(NotificationScope(week = false, weight = false, garmin = false, energy = false).hidden())
            .containsExactly("workout", "weighIn", "garmin", "week", "energyLow", "dayCheck")
        assertThat(PushType.entries.first()).describedAs("T6 goes first").isEqualTo(PushType.ENERGY_LOW)
        assertThat(PushType.ENERGY_LOW.wire).isEqualTo("energyLow")
    }

    @Test
    fun `the body check (Even checken) is never held`() {
        assertThat(NotificationScope(week = false, weight = false, garmin = false, energy = false).allows(PushType.BODY_CHECK)).isTrue()
    }
}

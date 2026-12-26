package dev.opencoach.mobile

import dev.opencoach.mobile.text.SwitcherPlace
import kotlin.test.Test
import kotlin.test.assertEquals

class DomainSwitcherTest {
    @Test
    fun withoutTheNativeShellTheComposeBarHoldsBackAndSwitcher() {
        assertEquals(SwitcherPlace.OWN_BAR, SwitcherPlace.of(nativeShell = false, inPage = false))
        assertEquals(SwitcherPlace.OWN_BAR, SwitcherPlace.of(nativeShell = false, inPage = true))
    }

    @Test
    fun underTheNativeShellExactlyOneSwitcherStands() {
        assertEquals(SwitcherPlace.IN_PAGE, SwitcherPlace.of(nativeShell = true, inPage = true))
        assertEquals(SwitcherPlace.NATIVE_BAR, SwitcherPlace.of(nativeShell = true, inPage = false))
    }
}

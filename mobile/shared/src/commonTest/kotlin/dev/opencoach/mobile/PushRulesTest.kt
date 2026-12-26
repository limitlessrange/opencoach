package dev.opencoach.mobile

import dev.opencoach.mobile.api.ApiJson
import dev.opencoach.mobile.api.NotificationDevice
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.push.PushBlock
import dev.opencoach.mobile.push.PushButton
import dev.opencoach.mobile.push.PushFailure
import dev.opencoach.mobile.push.PushInputs
import dev.opencoach.mobile.push.PushPermission
import dev.opencoach.mobile.push.PushPhase
import dev.opencoach.mobile.push.PushRules
import dev.opencoach.mobile.push.PushText
import dev.opencoach.mobile.push.RelayState
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The nine states of "In deze app" (ADR 0050 A2, design section 2) as a pure function, their words, and the list rules of section 5. */
class PushRulesTest {
    private val devices = ApiJson.decodeFromString(ListSerializer(NotificationDevice.serializer()), Fixtures.notifyDevices)
    private val on = devices[0]
    private val off = devices[1]

    private fun inputs(
        supported: Boolean = true, demo: Boolean = false, relay: RelayState = RelayState.AVAILABLE, permission: PushPermission? = PushPermission.ALLOWED,
        phase: PushPhase = PushPhase.IDLE, failure: PushFailure? = null, on: Boolean = false, wasOn: Boolean = false, row: NotificationDevice? = null, justOn: Boolean = false,
    ) = PushInputs(supported, demo, relay, permission, phase, failure, on, wasOn, row, justOn)

    // ---- the states, in the order of the brief ----

    @Test
    fun `busy wins over everything`() =
        assertEquals(PushBlock.BUSY, PushRules.block(inputs(supported = false, demo = true, relay = RelayState.NOT_SERVER, permission = PushPermission.REFUSED, phase = PushPhase.BUSY)))

    @Test
    fun `a build without push is state two`() = assertEquals(PushBlock.NOT_BUILD, PushRules.block(inputs(supported = false, demo = true)))

    @Test
    fun `a demo is state three before the server and iOS`() =
        assertEquals(PushBlock.DEMO, PushRules.block(inputs(demo = true, relay = RelayState.NOT_SERVER, permission = PushPermission.REFUSED)))

    @Test
    fun `a server that cannot is state four before iOS`() =
        assertEquals(PushBlock.NOT_SERVER, PushRules.block(inputs(relay = RelayState.NOT_SERVER, permission = PushPermission.REFUSED, on = true, row = on)))

    @Test
    fun `iOS refusing is state five also when it was on before`() =
        assertEquals(PushBlock.REFUSED, PushRules.block(inputs(permission = PushPermission.REFUSED, on = true, row = on, wasOn = true)))

    @Test
    fun `a failed attempt is state six and says unreachable only when it was`() {
        assertEquals(PushBlock.FAILED, PushRules.block(inputs(phase = PushPhase.FAILED, failure = PushFailure.GENERIC)))
        assertEquals(PushBlock.FAILED_UNREACHABLE, PushRules.block(inputs(phase = PushPhase.FAILED, failure = PushFailure.UNREACHABLE)))
    }

    @Test
    fun `a row that is off in the list is state seven`() =
        assertEquals(PushBlock.IN_LIST_OFF, PushRules.block(inputs(on = true, row = off)))

    @Test
    fun `off says intro when it was never on and ended when it was`() {
        assertEquals(PushBlock.OFF_NEVER, PushRules.block(inputs()))
        assertEquals(PushBlock.OFF_ENDED, PushRules.block(inputs(wasOn = true)))
    }

    @Test
    fun `on without proof in the list is off`() {
        assertEquals(PushBlock.OFF_NEVER, PushRules.block(inputs(on = true, row = null)))
        assertEquals(PushBlock.OFF_NEVER, PushRules.block(inputs(on = false, row = on)))
    }

    @Test
    fun `on with the row and the test accepted is state nine with the sent sentence only in its visit`() {
        assertEquals(PushBlock.ON, PushRules.block(inputs(on = true, row = on)))
        assertEquals(PushBlock.ON_SENT, PushRules.block(inputs(on = true, row = on, justOn = true)))
    }

    @Test
    fun `the buttons follow the states`() {
        assertEquals(PushButton.ENABLE, PushBlock.BUSY.button)
        assertEquals(PushButton.ENABLE, PushBlock.FAILED.button)
        assertEquals(PushButton.ENABLE, PushBlock.FAILED_UNREACHABLE.button)
        assertEquals(PushButton.ENABLE, PushBlock.IN_LIST_OFF.button)
        assertEquals(PushButton.ENABLE, PushBlock.OFF_NEVER.button)
        assertEquals(PushButton.ENABLE, PushBlock.OFF_ENDED.button)
        assertEquals(PushButton.TO_SETTINGS, PushBlock.REFUSED.button)
        listOf(PushBlock.NOT_BUILD, PushBlock.DEMO, PushBlock.NOT_SERVER, PushBlock.ON, PushBlock.ON_SENT).forEach { assertEquals(PushButton.NONE, it.button, "$it") }
    }

    // ---- the words ----

    @Test
    fun `every state has its sentence in both languages`() {
        for (lang in Lang.entries) for (b in PushBlock.entries) {
            assertTrue(PushText.sentence(b, 2, false, "iPhone", lang).isNotBlank(), "$b $lang")
        }
        assertEquals("Meldingen staan aan in deze app. Er is een testmelding verstuurd. Zie je na een minuut niets? Kijk dan of Niet storen aanstaat.", PushText.sentence(PushBlock.ON_SENT, 2, false, "iPhone", Lang.NL))
        assertEquals("Hooguit 3 per dag en nooit in je stille uren. Welke je krijgt, kies je hieronder bij Soorten.", PushText.sentence(PushBlock.OFF_NEVER, 3, false, "iPhone", Lang.NL))
        assertEquals("Je iPad houdt meldingen van deze app tegen. Zet ‘Sta meldingen toe’ aan en kom hier terug.", PushText.sentence(PushBlock.REFUSED, 2, false, "iPad", Lang.NL))
        assertEquals("Open iPad Settings", PushText.button(PushBlock.REFUSED, "iPad", Lang.EN))
        assertNull(PushText.button(PushBlock.ON, "iPhone", Lang.NL))
    }

    @Test
    fun `the slot of off busy and failed keeps room for the other two and the others take their own`() {
        val reserved = PushText.reserved(PushBlock.BUSY, 2, false, "iPhone", Lang.NL)
        assertEquals(3, reserved?.size)
        assertEquals(PushText.sentence(PushBlock.OFF_NEVER, 2, false, "iPhone", Lang.NL), reserved?.first())
        assertEquals(PushText.sentence(PushBlock.OFF_ENDED, 2, true, "iPhone", Lang.NL), PushText.reserved(PushBlock.FAILED, 2, true, "iPhone", Lang.NL)?.first())
        assertEquals(reserved, PushText.reserved(PushBlock.IN_LIST_OFF, 2, false, "iPhone", Lang.NL), "its button goes to busy as well")
        listOf(PushBlock.NOT_BUILD, PushBlock.DEMO, PushBlock.NOT_SERVER, PushBlock.REFUSED, PushBlock.ON, PushBlock.ON_SENT)
            .forEach { assertNull(PushText.reserved(it, 2, false, "iPhone", Lang.NL), "$it") }
    }

    @Test
    fun `the Energie door shows in every state but on and busy and only once known`() {
        for (b in PushBlock.entries) {
            val expected = b != PushBlock.ON && b != PushBlock.ON_SENT && b != PushBlock.BUSY
            assertEquals(expected, PushText.energyDoor(b, known = true), "$b")
            assertFalse(PushText.energyDoor(b, known = false), "$b not known")
        }
    }

    // ---- the list ----

    @Test
    fun `this phone's row goes first and off while iOS refuses`() {
        val list = PushRules.devicesFor(devices, "12", refused = false)
        assertEquals(listOf("12", "11"), list.map { it.id })
        val refused = PushRules.devicesFor(devices, "11", refused = true)
        assertEquals(listOf("11", "12"), refused.map { it.id })
        assertFalse(refused.first().enabled, "Uit while iOS blocks")
        assertTrue(devices[0].enabled, "the list as it came is not changed")
    }

    @Test
    fun `without this phone's row the list is as it came`() {
        assertEquals(devices, PushRules.devicesFor(devices, null, refused = true))
        assertEquals(devices, PushRules.devicesFor(devices, "99", refused = true))
    }

    @Test
    fun `twice asks only when this row is on and a web row of the same device is on`() {
        val app = on.copy(id = "13", label = "iPhone · app")
        assertTrue(PushRules.twice(devices + app, "13", "iPhone"), "iPhone beginscherm and iPhone app are both on")
        assertFalse(PushRules.twice(devices + app.copy(enabled = false), "13", "iPhone"), "this row is off")
        assertFalse(PushRules.twice(listOf(off, app), "13", "iPhone"), "the web row is off")
        assertFalse(PushRules.twice(devices + app, "13", "iPad"), "another kind of device")
        assertFalse(PushRules.twice(listOf(app), "13", "iPhone"), "nothing else")
        assertFalse(PushRules.twice(devices + app, null, "iPhone"), "no id")
    }

    @Test
    fun `twice is not asked for a second iPhone app or a Mac row`() {
        val app = on.copy(id = "13", label = "iPhone · app")
        val otherApp = on.copy(id = "14", label = "iPhone · app")
        val mac = off.copy(enabled = true)
        assertEquals("Mac · Safari", mac.label, "the row of the contract's own fixture, turned on")
        assertFalse(PushRules.twice(listOf(app, otherApp), "13", "iPhone"), "another iPhone's app is no beginscherm row of this one")
        assertFalse(PushRules.twice(listOf(app, mac), "13", "iPhone"), "a Mac is never this phone")
        assertTrue(PushRules.twice(listOf(app, mac, on), "13", "iPhone"), "but the beginscherm row beside them still is")
    }

    @Test
    fun `the status line speaks unless an attempt is busy or its list read is still out`() {
        assertTrue(PushRules.statusSpoken(PushPhase.IDLE, listPending = false))
        assertTrue(PushRules.statusSpoken(PushPhase.FAILED, listPending = false))
        assertFalse(PushRules.statusSpoken(PushPhase.BUSY, listPending = false))
        assertFalse(PushRules.statusSpoken(PushPhase.IDLE, listPending = true))
        assertFalse(PushRules.statusSpoken(PushPhase.FAILED, listPending = true))
    }

    @Test
    fun `the label and the endpoint`() {
        assertEquals("iPhone · app", PushRules.label("iPhone", Lang.NL))
        assertEquals("iPad · app", PushRules.label("iPad", Lang.EN))
        assertEquals("https://push.opencoach.nl/v1/push/aa11", PushRules.endpoint("https://push.opencoach.nl/", "aa11"))
    }

    @Test
    fun `this phone's supporting line adds the failing line on a second line`() {
        assertEquals("Dit apparaat", PushRules.thisPhoneSupporting(false, Lang.NL))
        assertTrue(PushRules.thisPhoneSupporting(true, Lang.NL).contains("\n"))
        assertFalse(PushRules.thisPhoneSupporting(false, Lang.NL).contains("\n"))
    }
}

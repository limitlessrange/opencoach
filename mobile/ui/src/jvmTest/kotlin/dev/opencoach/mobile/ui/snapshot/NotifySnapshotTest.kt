package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.FakeDevicePush
import dev.opencoach.mobile.ui.screens.settings.EnergyTags
import dev.opencoach.mobile.ui.screens.settings.NotifyTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * ADR 0031 / design D79 in the app: Instellingen › Meldingen (root row, page, a device, T2's picker, the load error, a failed save, a pause,
 * English) and the feel block on the workout detail (A asks, B saved with a note, C change, read-only after day 7). iPhone light and dark,
 * long, AX3 and AX5. The JVM renders the Compose chrome; synthetic data only.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*NotifySnapshot*'`; PNGs in ui/build/snapshots/notify/<state>/.
 */
class NotifySnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private fun read(name: String) = File(fixtures, "$name.json").readText()
    private val settings = read("notify-settings")
    private val feel = read("workout-detail-feel")
    private val noFeel = read("workout-detail")
    private val walk = "99002077900"

    private val phone = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("iphone-long-light", 393, 3000),
        Variant("iphone-long-dark", 393, 3000, dark = true),
        Variant("iphone-long-ax3", 393, 6500, ax3 = true),
        Variant("iphone-long-ax5", 393, 9500, ax5 = true),
    )
    private val short = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true), Variant("iphone-ax5", 393, 3200, ax5 = true))

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }.toString())

    private fun page(state: String, detail: String, v: List<Variant>, routes: Map<String, String> = emptyMap(), lang: String = "nl") =
        check(Snapshots.render("notify/$state", "settings", v, detail = detail, auth = AuthState.Ready, routes = routes, lang = lang))

    @Test fun `the Instellingen root with the Meldingen row`() = check(Snapshots.render("notify/root", "settings", short, auth = AuthState.Ready))
    @Test fun `the page`() = page("page", "notifications", phone)
    @Test fun `the page in English`() = page("page-en", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), lang = "en")
    // ADR 0033 E52 (fix round A12): the rows a function hides, the paragraph under Soorten and the Details line composed from what is left.
    @Test fun `the page with Weekplan off and no weigh row`() = page("page-hidden", "notifications", listOf(Variant("iphone-long-light", 393, 3000), Variant("iphone-long-ax5", 393, 9500, ax5 = true)), mapOf("/api/notifications/settings" to read("adr33-notifications-hidden"), "/api/functions" to read("adr33-functions-off")))
    @Test fun `the page without a Garmin key`() = page("page-hidden-none", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/settings" to read("adr33-notifications-hidden-none")))
    @Test fun `the page with both detail kinds hidden`() = page("page-hidden-both", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/settings" to read("adr33-notifications-hidden").replace("\"hidden\" : [ \"weighIn\", \"week\", \"energyLow\", \"dayCheck\" ]", "\"hidden\" : [ \"workout\", \"week\", \"garmin\", \"energyLow\", \"dayCheck\" ]").also { assertNotEquals(read("adr33-notifications-hidden"), it, "the replace found the fixture's list") }))
    @Test fun `the page with everything off`() = page("page-off", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/settings" to settings.replace("\"enabled\": true", "\"enabled\": false")))
    @Test fun `the page in a pause`() = page("page-paused", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/settings" to settings.replace("\"pausedUntil\": null", "\"pausedUntil\": \"2099-12-09T06:00:00Z\"")))
    @Test fun `the page without devices`() = page("page-nodevices", "notifications", listOf(Variant("iphone-long-light", 393, 3000)), mapOf("/api/notifications/devices" to "[]"))
    @Test fun `the page after a failed save`() = page("page-notsaved", "notifications!notsaved", listOf(Variant("iphone-long-light", 393, 3000)))
    @Test fun `the page when the read failed`() = page("page-error", "notifications", short, mapOf("/api/notifications/settings" to "500 {\"code\":\"BOOM\"}"))
    @Test fun `a device that is on`() = page("device-on", "notifications-device:11", short + Variant("ipad-light", 1180, 820) + Variant("ipad-portrait-light", 834, 1180))
    @Test fun `a device that is off and failing`() = page("device-off", "notifications-device:12", short)
    @Test fun `the weigh picker`() = page("weigh", "notifications-weigh", short)

    // ---- ADR 0050 A2, design 2026-12-23 section 9: "In deze app" in every state ----

    private val devices = read("notify-devices")
    private fun appRow(enabled: Boolean = true) =
        """{"id":"13","label":"iPhone · app","enabled":$enabled,"createdAt":"2026-12-02T12:05:00Z","lastSuccessAt":null,"lastFailureAt":null}"""
    private fun withApp(enabled: Boolean = true) = devices.trimEnd().dropLast(1) + "," + appRow(enabled) + "]"
    private fun onlyApp(enabled: Boolean = true) = "[" + appRow(enabled) + "]"
    private val accepted = mapOf(
        "POST /api/notifications/devices" to "201 ${appRow()}",
        "POST /api/notifications/devices/13/test" to """{"ok":true,"status":201,"reason":null}""",
    )
    private val relayOn = mapOf("/api/notifications/app-push" to """{"relay":"https://push.opencoach.nl"}""")
    private val onHere = mapOf("push.on" to "1", "push.deviceId" to "13", "push.token" to "aa11", "push.wasOn" to "1")
    private val ax5 = Variant("iphone-long-ax5", 393, 9500, ax5 = true)
    private val first = Variant("iphone-light", 393, 852)
    private val both = listOf(first, Variant("iphone-dark", 393, 852, dark = true))
    private val tall = listOf(Variant("iphone-long-light", 393, 3000), Variant("iphone-long-dark", 393, 3000, dark = true))

    private fun push(
        state: String, v: List<Variant>, phone: () -> FakeDevicePush, routes: Map<String, String> = emptyMap(), prefs: Map<String, String> = emptyMap(),
        lang: String = "nl", detail: String = "notifications", session: Boolean = false, tab: String = "settings", tag: String = NotifyTags.APP_BLOCK,
        ready: (dev.opencoach.mobile.ui.AppHost) -> Boolean = { h -> h.stores.push.known() && h.stores.notifications.devices.state.value is dev.opencoach.mobile.state.LoadState.Data },
        act: (dev.opencoach.mobile.ui.AppHost) -> Unit = {},
    ) = check(
        Snapshots.render(
            "notify/app-$state", tab, v, detail = detail, auth = AuthState.Ready, routes = relayOn + routes, prefs = prefs, lang = lang, session = session,
            ready = ready, prepare = { h -> h.devicePush.target = phone(); act(h) }, onScreenTag = tag,
        ),
    )

    private fun allowed() = FakeDevicePush(permission = dev.opencoach.mobile.push.PushPermission.ALLOWED)
    private fun refused() = FakeDevicePush(permission = dev.opencoach.mobile.push.PushPermission.REFUSED)

    @Test fun `app block off and never on`() = push("off", both, ::allowed)
    @Test fun `app block with everything off draws none`() = push(
        "all-off", listOf(Variant("iphone-long-light", 393, 3000)), ::allowed, mapOf("/api/notifications/settings" to settings.replace("\"enabled\": true", "\"enabled\": false")), tag = NotifyTags.ALL_OFF,
    )
    @Test fun `app block off and never on long`() = push("off-long", tall + ax5, ::allowed)
    @Test fun `app block busy`() = push(
        "busy", listOf(first), { FakeDevicePush(holdAsk = true) }, accepted,
        ready = { h -> h.stores.push.known() && h.stores.push.state.value.phase == dev.opencoach.mobile.push.PushPhase.BUSY }, act = { h -> h.stores.push.turnOn() },
    )
    @Test fun `app block failed`() = push(
        "failed", listOf(first), { FakeDevicePush(token = null) }, accepted,
        ready = { h -> h.stores.push.state.value.phase == dev.opencoach.mobile.push.PushPhase.FAILED }, act = { h -> h.stores.push.turnOn() },
    )
    /** The tap comes after the page is open (opening the page ends an earlier visit's "test sent"), so it is made a moment after the first frame. */
    private fun tapLater(h: dev.opencoach.mobile.ui.AppHost) { kotlin.concurrent.thread(isDaemon = true) { Thread.sleep(1_500); h.stores.push.turnOn() } }
    private val sent: (dev.opencoach.mobile.ui.AppHost) -> Boolean =
        { h -> h.stores.push.state.value.justOn && h.stores.notifications.devices.state.value is dev.opencoach.mobile.state.LoadState.Data }

    @Test fun `app block on just turned on with the web app on the same phone`() = push(
        "on-just", tall + ax5, ::allowed, accepted + mapOf("/api/notifications/devices" to withApp()), ready = sent, act = ::tapLater,
    )
    @Test fun `app block on just turned on in English`() = push(
        "on-just-en", listOf(Variant("iphone-long-light", 393, 3000)), ::allowed, accepted + mapOf("/api/notifications/devices" to withApp()), lang = "en",
        ready = sent, act = ::tapLater,
    )
    @Test fun `app block on later`() = push("on", tall, ::allowed, mapOf("/api/notifications/devices" to withApp()), onHere)
    @Test fun `app block in the list but off`() = push("in-list-off", listOf(first), ::allowed, mapOf("/api/notifications/devices" to withApp(enabled = false)), onHere)
    @Test fun `app block refused`() = push(
        "refused", listOf(first, Variant("iphone-ax5", 393, 3200, ax5 = true)), ::refused,
        mapOf("/api/notifications/devices" to withApp()), onHere,
    )
    @Test fun `app block refused on an iPad in English`() = push(
        "refused-ipad-en", listOf(Variant("ipad-dark", 820, 1180, dark = true)), { FakeDevicePush(deviceLabel = "iPad", permission = dev.opencoach.mobile.push.PushPermission.REFUSED) },
        mapOf("/api/notifications/devices" to withApp()), onHere, lang = "en",
    )
    @Test fun `app block ended`() = push("ended", listOf(Variant("iphone-ax5", 393, 3200, ax5 = true)), ::allowed, prefs = mapOf("push.wasOn" to "1"))
    @Test fun `app block not on this server`() = push("not-server", listOf(first), ::allowed, mapOf("/api/notifications/app-push" to """{"relay":null}"""))
    @Test fun `app block not in this build`() = push("not-build", listOf(first), { FakeDevicePush(supported = false) })
    @Test fun `app block on a demo`() = push(
        "demo", listOf(first), ::allowed,
        mapOf("/api/auth/session" to """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN"},"demo":{"username":"demo","password":"Vr1jdag-Demo-2026"}}"""),
        session = true,
        ready = { h -> h.auth.demoServer.value && h.stores.push.known() && h.stores.notifications.devices.state.value is dev.opencoach.mobile.state.LoadState.Data },
    )
    @Test fun `this phone's page with the confirm open`() = push("device-confirm", listOf(first), ::allowed, mapOf("/api/notifications/devices" to withApp()), onHere, detail = "notifications-device:13!confirm", tag = "confirm-verb")
    @Test fun `this phone's page while iOS refuses`() = push("device-refused", listOf(first), ::refused, mapOf("/api/notifications/devices" to onlyApp()), onHere, detail = "notifications-device:13", tag = NotifyTags.APP_BLOCKED)
    @Test fun `Energie with the door`() = push("energy-off", both, ::allowed, energyRoutes, detail = "energy", tag = NotifyTags.ENERGY_DOOR)
    @Test fun `Energie without the door while on here`() = push("energy-on", listOf(first), ::allowed, energyRoutes + mapOf("/api/notifications/devices" to withApp()), onHere, detail = "energy", tag = EnergyTags.PUSH)
    @Test fun `Account with the note while on here`() = push(
        "account", listOf(first), ::allowed, mapOf("/api/auth/session" to """{"authEnabled":true,"authenticated":true,"user":{"username":"alex","role":"ADMIN"}}""", "/api/notifications/devices" to withApp()),
        onHere, detail = "account", session = true, tag = NotifyTags.APP_LOGOUT_NOTE, ready = { h -> h.auth.canLogOut.value },
    )

    private val energyRoutes: Map<String, String>
        get() = mapOf(
            "/api/functions" to read("adr33-functions-all-on").replace("\"energy\" : {\n    \"on\" : false,\n    \"why\" : null,\n    \"consent\" : \"NONE\"\n  }", "\"energy\" : {\n    \"on\" : true,\n    \"why\" : null,\n    \"consent\" : \"CURRENT\"\n  }"),
            "/api/energy/consent" to read("adr35-energy-consent-current"), "/api/energy/settings" to """{"heartRateMedication":null,"threshold":25}""",
        )

    /** The t4 status with every open spot answered today: no due spot, so the feel states below show the block alone (D82 has its own shots). */
    private val noDueSpot = read("adr-t4-morning-healing").replace("\"answeredToday\" : false", "\"answeredToday\" : true")

    private fun workout(state: String, today: String, detail: String, v: List<Variant>, lang: String = "nl", dueSpot: Boolean = false) =
        check(
            Snapshots.render(
                "notify/feel-$state", "workouts", v, detail = walk, lang = lang, today = today,
                routes = mapOf("/api/workouts/$walk" to detail) + if (dueSpot) emptyMap() else mapOf("/api/status" to noDueSpot),
            ),
        )

    private val feelNoNote = feel.replace("\"note\":\"Zware benen na de rust.\"", "\"note\":null")

    @Test fun `the feel block asks`() = workout("ask", "2026-11-24", noFeel, short)
    @Test fun `the feel block asks in English`() = workout("ask-en", "2026-11-24", noFeel, listOf(Variant("iphone-light", 393, 852)), "en")
    @Test fun `the feel block shows a saved answer with its note`() = workout("saved", "2026-11-24", feel, short)
    @Test fun `the feel block shows a saved answer without a note`() = workout("saved-nonote", "2026-11-24", feelNoNote, listOf(Variant("iphone-light", 393, 852)))
    @Test fun `the feel block is read only after day 7`() = workout("readonly", "2026-11-30", feel, listOf(Variant("iphone-light", 393, 852)))
    @Test fun `no block after day 7 without an answer`() = workout("none", "2026-11-30", noFeel, listOf(Variant("iphone-light", 393, 852)))

    // D82 (notifications.md 3.1): the lower back (since 2026-11-21) is due on the walk of the status date 2026-11-22.
    private val spotShots = listOf(Variant("iphone-light", 393, 852), Variant("iphone-ax5", 393, 3600, ax5 = true))
    @Test fun `the feel block asks with a due spot under it`() = workout("ask-spot", "2026-11-22", noFeel, spotShots, dueSpot = true)
    @Test fun `the feel block shows a saved answer with a due spot under it`() = workout("saved-spot", "2026-11-22", feel, spotShots, dueSpot = true)
}

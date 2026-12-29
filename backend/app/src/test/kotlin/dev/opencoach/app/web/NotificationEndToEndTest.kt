package dev.opencoach.app.web

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching
import dev.opencoach.app.persistence.AdvisoryLock
import dev.opencoach.app.push.Base64Url
import dev.opencoach.app.push.P256
import dev.opencoach.app.scheduling.NotificationRunner
import dev.opencoach.app.support.ALLOWED_ORIGIN
import dev.opencoach.app.support.MutableClock
import dev.opencoach.app.support.NoOwnerScope
import dev.opencoach.app.support.PostgresTestContainer
import dev.opencoach.app.support.TestDatabase
import dev.opencoach.app.support.loopbackUrl
import dev.opencoach.app.support.loopbackWireMock
import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.security.interfaces.ECPublicKey
import java.time.Clock
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ADR 0031 end to end on real Postgres with a WireMock push service (never a real one): the REST of section 6 through the
 * unchanged `/api` filter, the feel on the workout detail, and the evaluation of section 2 (one push per run of the planner,
 * the ledger only after a push service accepted, 404/410 delete, 503 keeps, the per-user lock). Auth off: the owner.
 */
@SpringBootTest(
    properties = [
        "garmincoach.sync.zone=UTC",
        "garmincoach.sync.run-on-startup=false",
        "garmincoach.scheduling.enabled=false",
        "garmincoach.push.allow-insecure-endpoints=true",
        // A3.2: the WireMock push service on loopback is allowed only through the configured extra hosts.
        "garmincoach.push.extra-hosts=127.0.0.1",
        // ADR 0050: a relay that is never called here (another host than the WireMock push service, whose host is the browsers' path).
        "garmincoach.push.relay=https://relay.test.invalid",
    ],
)
@AutoConfigureMockMvc
@NoOwnerScope
@Import(PostgresTestContainer::class, NotificationEndToEndTest.TestConfig::class)
class NotificationEndToEndTest {

    @TestConfiguration(proxyBeanMethods = false)
    class TestConfig {
        @Bean
        @Primary
        fun movingClock(): Clock = MutableClock(NOW)

        /** The owner has a Garmin connection unless a test says otherwise (ADR 0033: T1 and T4 are held without one). */
        @Bean
        @Primary
        fun testModes(): TestModes = TestModes()
    }

    class TestModes : dev.opencoach.core.garmin.GarminModes {
        @Volatile var mode = dev.opencoach.core.garmin.GarminMode.CONNECTED
        override fun mode(userId: UserId) = mode
    }

    @Autowired lateinit var mvc: MockMvc
    @Autowired lateinit var postgres: TestDatabase
    @Autowired lateinit var clock: Clock
    @Autowired lateinit var runner: NotificationRunner
    @Autowired lateinit var testModes: TestModes

    private val db: JdbcTemplate get() = postgres.owner
    private val owner get() = postgres.ownerId()
    private val browserKey = Base64Url.encode(P256.encode(P256.generate().public as ECPublicKey))
    private val auth = Base64Url.encode(ByteArray(16) { 5 })

    @BeforeEach
    fun reset() {
        (clock as MutableClock).now = NOW
        db.execute("TRUNCATE notification_settings, push_subscription, notification_sent, activity_feel, activity, sync_run, garmin_connection, coach_profile, weight_entry CASCADE")
        push.resetAll()
        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(201)))
        // 2 December 2026, 10:00 UTC: a run that ended at 09:30 (today) and one of 20 November (outside the feel window).
        activity(7, "2026-12-02T09:00:00Z", 1800.0)
        activity(8, "2026-11-20T09:00:00Z", 1800.0)
    }

    private fun activity(id: Long, start: String, seconds: Double) = db.update(
        """
        INSERT INTO activity (user_id, activity_id, name, type_key, start_time, start_time_local, duration_seconds, distance_meters, summary_raw, summary_synced_at)
        VALUES (?, ?, 'Run', 'running', CAST(? AS timestamptz), CAST(? AS timestamptz)::timestamp, ?, 5200, '{}', now())
        """.trimIndent(),
        owner, id, start, start, seconds,
    )

    private fun send(method: String, path: String, body: String?): ResultActionsDsl {
        val build: org.springframework.test.web.servlet.MockHttpServletRequestDsl.() -> Unit = {
            header("Origin", ALLOWED_ORIGIN)
            if (body != null) {
                contentType = MediaType.APPLICATION_JSON
                content = body
            }
        }
        return when (method) {
            "PUT" -> mvc.put(path, dsl = build)
            "POST" -> mvc.post(path, dsl = build)
            "PATCH" -> mvc.patch(path, dsl = build)
            else -> mvc.delete(path, dsl = build)
        }
    }

    private fun subscribe(name: String, label: String = "iPhone · beginscherm"): Long {
        val json = send("POST", "/api/notifications/devices", """{"endpoint":"${push.loopbackUrl}/push/$name","keys":{"p256dh":"$browserKey","auth":"$auth"},"label":"$label","language":"nl"}""")
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        return Regex("\"id\":(\\d+)").find(json)?.groupValues?.get(1)?.toLong() ?: error("no id in $json")
    }

    private fun ledger(): List<String> = db.queryForList("SELECT type || ':' || subject FROM notification_sent WHERE user_id = ? ORDER BY 1", String::class.java, owner).filterNotNull()

    @Test
    fun `ADR 0050 P5 P6 a server without logins stores a relay device with no session, and tells the app where the relay is`() {
        val address = "https://relay.test.invalid/v1/push/${"0123456789abcdef".repeat(4)}"
        val json = send("POST", "/api/notifications/devices", """{"endpoint":"$address","keys":{"p256dh":"$browserKey","auth":"$auth"},"label":"iPhone","language":"nl"}""")
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        assertThat(json).doesNotContain("relay.test.invalid")
        assertThat(db.queryForList("SELECT endpoint || ':' || coalesce(session_id::text, 'none') FROM push_subscription", String::class.java)).containsExactly("$address:none")
        mvc.get("/api/notifications/devices").andExpect { status { isOk() }; content { string(org.hamcrest.Matchers.containsString("\"label\":\"iPhone\"")) } }
        mvc.get("/api/notifications/app-push").andExpect { status { isOk() }; content { string("""{"relay":"https://relay.test.invalid"}""") } }
    }

    // ------------------------------------------------------------------------------------------------ settings

    @Test
    fun `settings are the defaults without a row, a PUT stores and returns the effective settings, weighIn follows the cadence`() {
        mvc.get("/api/notifications/settings").andExpect {
            status { isOk() }
            content {
                json(
                    """{"enabled":true,"types":{"workout":true,"weighIn":false,"bodyCheck":true,"garmin":true,"week":false,"energyLow":true,"dayCheck":false},"weighCadence":"OFF",
                       "quietFrom":"21:30","quietTo":"07:00","dailyCap":2,"details":false,"pausedUntil":null,"language":"nl",
                       "suggestedWeighCadence":"BIWEEKLY","weighDays":[],"hidden":["energyLow","dayCheck"],"dayCheckAt":"20:00","reachesDevice":false}""",
                    compareMode = JsonCompareMode.STRICT,
                )
            }
        }
        val body = """{"enabled":true,"types":{"workout":false,"weighIn":false,"bodyCheck":true,"garmin":true,"week":true},"weighCadence":"BIWEEKLY",
            "quietFrom":"22:15","quietTo":"06:45","dailyCap":3,"details":true,"pausedUntil":"2026-12-03T06:00:00Z","language":"en"}"""
        // A3.5: the PUT's pausedUntil is ignored; only POST /pause changes a pause.
        // ADR 0034 section 7.1: an older client that does not send types.energyLow keeps the stored (here the default) value.
        val expected = """{"enabled":true,"types":{"workout":false,"weighIn":true,"bodyCheck":true,"garmin":true,"week":true,"energyLow":true,"dayCheck":false},"weighCadence":"BIWEEKLY",
            "quietFrom":"22:15","quietTo":"06:45","dailyCap":3,"details":true,"pausedUntil":null,"language":"en",
            "suggestedWeighCadence":"BIWEEKLY","weighDays":[],"hidden":["energyLow","dayCheck"],"dayCheckAt":"20:00","reachesDevice":false}"""
        send("PUT", "/api/notifications/settings", body).andExpect { status { isOk() }; content { json(expected, compareMode = JsonCompareMode.STRICT) } }
        mvc.get("/api/notifications/settings").andExpect { content { json(expected, compareMode = JsonCompareMode.STRICT) } }
    }

    @Test
    fun `ADR 0033 without a Garmin key the settings hide workout and garmin, a push of a held type is not sent, and with the key it is`() {
        val modes = testModes
        modes.mode = dev.opencoach.core.garmin.GarminMode.PENDING
        try {
            val hidden = com.jayway.jsonpath.JsonPath.read<List<String>>(mvc.get("/api/notifications/settings").andReturn().response.contentAsString, "$.hidden")
            assertThat(hidden).containsExactly("workout", "garmin", "energyLow", "dayCheck")
            subscribe("held")
            assertThat(runner.evaluate(UserId(owner))).describedAs("T1 is held without a key").isNull()
            assertThat(ledger()).isEmpty()
            push.verify(0, postRequestedFor(urlPathEqualTo("/push/held")))
        } finally {
            modes.mode = dev.opencoach.core.garmin.GarminMode.CONNECTED
        }
        assertThat(com.jayway.jsonpath.JsonPath.read<List<String>>(mvc.get("/api/notifications/settings").andReturn().response.contentAsString, "$.hidden"))
            .describedAs("only T6 and T7 are hidden, Energie is off").containsExactly("energyLow", "dayCheck")
    }

    private fun hidden(): List<String> =
        com.jayway.jsonpath.JsonPath.read(mvc.get("/api/notifications/settings").andReturn().response.contentAsString, "$.hidden")

    @Test
    fun `energyLow is hidden while Energie is off or the consent is not current, and shown with both`() {
        assertThat(hidden()).describedAs("Energie is off").containsExactly("energyLow", "dayCheck")

        db.update("INSERT INTO energy_settings (user_id, consent_version, consent_at, threshold, updated_at) VALUES (?, 'energie-2', now(), 25, now())", owner)
        db.update("UPDATE user_functions SET energy_on = true WHERE user_id = ?", owner)
        try {
            assertThat(hidden()).describedAs("Energie on with the current consent").isEmpty()
            db.update("UPDATE energy_settings SET consent_version = 'energie-0' WHERE user_id = ?", owner)
            assertThat(hidden()).describedAs("the consent is out of date").containsExactly("energyLow", "dayCheck")
        } finally {
            db.update("DELETE FROM energy_settings WHERE user_id = ?", owner)
            db.update("UPDATE user_functions SET energy_on = false WHERE user_id = ?", owner)
        }
    }

    @Test
    fun `a PUT with types energyLow is stored and a GET returns it, also while it is hidden, and the settings row keeps it`() {
        fun body(energyLow: String) = """{"enabled":true,"types":{"workout":true,"weighIn":false,"bodyCheck":true,"garmin":true,"week":false$energyLow},"weighCadence":"OFF",
            "quietFrom":"21:30","quietTo":"07:00","dailyCap":2,"details":false,"language":"nl"}"""

        send("PUT", "/api/notifications/settings", body(""","energyLow":false""")).andExpect {
            status { isOk() }
            jsonPath("$.types.energyLow") { value(false) }
        }
        mvc.get("/api/notifications/settings").andExpect { jsonPath("$.types.energyLow") { value(false) } }
        assertThat(db.queryForObject("SELECT type_energy_low FROM notification_settings WHERE user_id = ?", Boolean::class.java, owner)).isFalse()

        // An older client's body without the key leaves the stored switch alone.
        send("PUT", "/api/notifications/settings", body("")).andExpect { jsonPath("$.types.energyLow") { value(false) } }
        send("PUT", "/api/notifications/settings", body(""","energyLow":true""")).andExpect { jsonPath("$.types.energyLow") { value(true) } }
        mvc.get("/api/notifications/settings").andExpect { jsonPath("$.types.energyLow") { value(true) } }
    }

    private fun dayCheckColumn(): List<Boolean?> =
        db.queryForList("SELECT type_day_check FROM notification_settings WHERE user_id = ?", Boolean::class.javaObjectType, owner)

    private fun settingsBody(types: String) = """{"enabled":true,"types":{"workout":true,"weighIn":false,"bodyCheck":true,"garmin":true,"week":false$types},"weighCadence":"OFF",
        "quietFrom":"21:30","quietTo":"07:00","dailyCap":2,"details":false,"language":"nl"}"""

    @Test
    fun `the day-check yes works without a settings row, writes only its column and shows dayCheckAt and reachesDevice`() {
        assertThat(dayCheckColumn()).describedAs("no settings row yet").isEmpty()

        send("PUT", "/api/notifications/day-check", """{"on":true}""").andExpect {
            status { isOk() }
            jsonPath("$.types.dayCheck") { value(true) }
            jsonPath("$.dayCheckAt") { value("20:00") }
            jsonPath("$.reachesDevice") { value(false) }
            jsonPath("$.quietFrom") { value("21:30") }
            jsonPath("$.dailyCap") { value(2) }
        }
        assertThat(dayCheckColumn()).containsExactly(true)
        assertThat(db.queryForList("SELECT daily_cap FROM notification_settings WHERE user_id = ?", Int::class.javaObjectType, owner))
            .describedAs("the other columns stay unset, the defaults show").singleElement().isNull()

        subscribe("reach")
        mvc.get("/api/notifications/settings").andExpect { jsonPath("$.reachesDevice") { value(true) } }

        send("PUT", "/api/notifications/day-check", """{"on":false}""").andExpect { jsonPath("$.types.dayCheck") { value(false) } }
        assertThat(dayCheckColumn()).describedAs("a no is stored as false, not NULL").containsExactly(false)
    }

    @Test
    fun `the day-check PUT refuses a body that is not an object, and an on that is not a boolean, without a row written`() {
        send("PUT", "/api/notifications/day-check", """[true]""").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_PARAMETER") } }
        for (bad in listOf("{}", """{"on":null}""", """{"on":"true"}""", """{"on":1}""")) {
            send("PUT", "/api/notifications/day-check", bad).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_NOTIFICATION_SETTINGS") }
                jsonPath("$.field") { value("on") }
            }
        }
        assertThat(dayCheckColumn()).isEmpty()
    }

    @Test
    fun `a settings PUT without dayCheck and one with dayCheck false on a question never answered both leave it NULL`() {
        send("PUT", "/api/notifications/settings", settingsBody("")).andExpect { status { isOk() }; jsonPath("$.types.dayCheck") { value(false) } }
        assertThat(dayCheckColumn()).describedAs("an old client's PUT leaves the question open").singleElement().isNull()

        send("PUT", "/api/notifications/settings", settingsBody(""","dayCheck":false""")).andExpect { status { isOk() }; jsonPath("$.types.dayCheck") { value(false) } }
        assertThat(dayCheckColumn()).describedAs("the Meldingen page sends the false it read, that is no answer").singleElement().isNull()

        send("PUT", "/api/notifications/settings", settingsBody(""","dayCheck":true""")).andExpect { jsonPath("$.types.dayCheck") { value(true) } }
        assertThat(dayCheckColumn()).containsExactly(true)
        send("PUT", "/api/notifications/settings", settingsBody("")).andExpect { jsonPath("$.types.dayCheck") { value(true) } }
        assertThat(dayCheckColumn()).describedAs("absent means unchanged").containsExactly(true)
        send("PUT", "/api/notifications/settings", settingsBody(""","dayCheck":false""")).andExpect { jsonPath("$.types.dayCheck") { value(false) } }
        assertThat(dayCheckColumn()).describedAs("a false on a stored true is a real no").containsExactly(false)
    }

    @Test
    fun `a yes given in the same moment as a settings PUT that does not send dayCheck is never written over (the upsert decides)`() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            repeat(15) { round ->
                db.update("DELETE FROM notification_settings")
                val calls = listOf(
                    Callable { send("PUT", "/api/notifications/settings", settingsBody("")).andReturn().response.status },
                    Callable { send("PUT", "/api/notifications/day-check", """{"on":true}""").andReturn().response.status },
                )
                assertThat(pool.invokeAll(calls).map { it.get(30, TimeUnit.SECONDS) }).describedAs("round $round").containsOnly(200)
                assertThat(dayCheckColumn()).describedAs("round $round: the yes survives whichever write came last").containsExactly(true)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `energyLow absent in a settings PUT keeps the stored switch, sent it is written`() {
        send("PUT", "/api/notifications/settings", settingsBody(""","energyLow":false""")).andExpect { status { isOk() }; jsonPath("$.types.energyLow") { value(false) } }
        send("PUT", "/api/notifications/settings", settingsBody("")).andExpect { status { isOk() }; jsonPath("$.types.energyLow") { value(false) } }
        send("PUT", "/api/notifications/settings", settingsBody(""","energyLow":true""")).andExpect { status { isOk() }; jsonPath("$.types.energyLow") { value(true) } }
        send("PUT", "/api/notifications/settings", settingsBody("")).andExpect { status { isOk() }; jsonPath("$.types.energyLow") { value(true) } }
    }

    @Test
    fun `A6 the settings echo the profile's weigh days read-only, and an older client's weighDay or weighDays in a PUT is ignored`() {
        db.update(
            "INSERT INTO coach_profile (user_id, weigh_days, updated_at) VALUES (?, CAST(? AS smallint[]), now())",
            owner, "{5,1,3}",
        )
        val shown = mvc.get("/api/notifications/settings").andReturn().response.contentAsString
        assertThat(shown).describedAs(shown).contains("\"weighDays\":[1,3,5]")
        val old = """{"enabled":true,"types":{"workout":true,"weighIn":true,"bodyCheck":true,"garmin":true,"week":false},"weighCadence":"WEEKLY",
            "weighDay":8,"weighDays":[2],"quietFrom":"21:30","quietTo":"07:00","dailyCap":2,"details":false,"pausedUntil":null,"language":"nl"}"""
        val json = send("PUT", "/api/notifications/settings", old).andExpect {
            status { isOk() }
            jsonPath("$.weighCadence") { value("WEEKLY") }
        }.andReturn().response.contentAsString
        assertThat(json).describedAs(json).contains("\"weighDays\":[1,3,5]")
        assertThat(json).describedAs("F25.3: weighDay is retired, not null-filled").doesNotContain("\"weighDay\"")
        assertThat(db.queryForObject("SELECT weigh_days::text FROM coach_profile WHERE user_id = ?", String::class.java, owner)).isEqualTo("{5,1,3}")
    }

    @Test
    fun `A3_5 a stale settings screen that PUTs pausedUntil null does not lift a pause, and a PUT never sets one`() {
        send("POST", "/api/notifications/pause", """{"until":"7d"}""").andExpect { jsonPath("$.pausedUntil") { value("2026-12-09T10:00:00Z") } }
        val stale = """{"enabled":true,"types":{"workout":true,"weighIn":false,"bodyCheck":true,"garmin":true,"week":false},"weighCadence":"OFF",
            "quietFrom":"21:30","quietTo":"07:00","dailyCap":3,"details":false,"pausedUntil":null,"language":"nl"}"""
        send("PUT", "/api/notifications/settings", stale).andExpect {
            status { isOk() }
            jsonPath("$.dailyCap") { value(3) }
            jsonPath("$.pausedUntil") { value("2026-12-09T10:00:00Z") }
        }
        send("POST", "/api/notifications/pause", """{"until":null}""")
        send("PUT", "/api/notifications/settings", stale.replace("\"pausedUntil\":null", "\"pausedUntil\":\"2026-12-31T00:00:00Z\""))
            .andExpect { jsonPath("$.pausedUntil") { value(null) } }
        send("PUT", "/api/notifications/settings", stale.replace("\"pausedUntil\":null", "\"pausedUntil\":\"not-an-instant\"")).andExpect { status { isOk() } }
    }

    @Test
    fun `a bad settings value is 400 with its field and never echoes the value`() {
        val good = """{"enabled":true,"types":{"workout":true,"bodyCheck":true,"garmin":true,"week":false},"weighCadence":"WEEKLY",
            "quietFrom":"21:30","quietTo":"07:00","dailyCap":2,"details":false,"pausedUntil":null,"language":"nl"}"""
        val cases = mapOf(
            good.replace("\"dailyCap\":2", "\"dailyCap\":4") to "dailyCap",
            good.replace("\"21:30\"", "\"9:30pm-xyz\"") to "quietFrom",
            good.replace("\"WEEKLY\"", "\"DAILY-xyz\"") to "weighCadence",
            good.replace("\"language\":\"nl\"", "\"language\":\"de-xyz\"") to "language",
            good.replace("\"details\":false,", "") to "details",
        )
        for ((body, field) in cases) {
            val response = send("PUT", "/api/notifications/settings", body).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_NOTIFICATION_SETTINGS") }
                jsonPath("$.field") { value(field) }
            }.andReturn().response.contentAsString
            assertThat(response).doesNotContain("xyz")
        }
        send("PUT", "/api/notifications/settings", good).andExpect { status { isOk() } }
    }

    @Test
    fun `pause morning ends at the next end of quiet hours, 7d a week later, null ends it, anything else is 400`() {
        send("POST", "/api/notifications/pause", """{"until":"morning"}""").andExpect { status { isOk() }; jsonPath("$.pausedUntil") { value("2026-12-03T07:00:00Z") } }
        send("POST", "/api/notifications/pause", """{"until":"7d"}""").andExpect { jsonPath("$.pausedUntil") { value("2026-12-09T10:00:00Z") } }
        send("POST", "/api/notifications/pause", """{"until":null}""").andExpect { jsonPath("$.pausedUntil") { value(null) } }
        send("POST", "/api/notifications/pause", """{"until":"forever"}""").andExpect { status { isBadRequest() }; jsonPath("$.field") { value("until") } }
    }

    // ------------------------------------------------------------------------------------------------ devices and VAPID

    @Test
    fun `the VAPID public key is one uncompressed P-256 point, the same on every call`() {
        val key = mvc.get("/api/notifications/vapid-key").andExpect { status { isOk() } }.andReturn().response.contentAsString
        val publicKey = Regex("\"publicKey\":\"([A-Za-z0-9_-]+)\"").find(key)?.groupValues?.get(1)
        assertThat(publicKey?.let(Base64Url::decode)?.let(P256::publicKey)).isNotNull()
        assertThat(mvc.get("/api/notifications/vapid-key").andReturn().response.contentAsString).isEqualTo(key)
    }

    @Test
    fun `subscribe, list, update and delete a device, which never shows its endpoint or keys`() {
        val id = subscribe("phone")
        assertThat(subscribe("phone", label = "iPhone")).describedAs("the same endpoint again").isEqualTo(id)
        val list = mvc.get("/api/notifications/devices").andExpect {
            status { isOk() }
            jsonPath("$.length()") { value(1) }
            jsonPath("$[0].id") { value(id) }
            jsonPath("$[0].label") { value("iPhone") }
            jsonPath("$[0].enabled") { value(true) }
            jsonPath("$[0].createdAt") { value("2026-12-02T10:00:00Z") }
            jsonPath("$[0].lastSuccessAt") { value(null) }
        }.andReturn().response.contentAsString
        assertThat(list).doesNotContain("push/phone", browserKey, auth, "endpoint", "p256dh")
        assertThat(db.queryForObject("SELECT origin FROM push_subscription WHERE id = ?", String::class.java, id)).isEqualTo(ALLOWED_ORIGIN)

        send("PATCH", "/api/notifications/devices/$id", """{"enabled":false,"label":"Mac"}""").andExpect {
            status { isOk() }
            jsonPath("$.enabled") { value(false) }
            jsonPath("$.label") { value("Mac") }
        }
        send("DELETE", "/api/notifications/devices/$id", null).andExpect { status { isNoContent() } }
        send("DELETE", "/api/notifications/devices/$id", null).andExpect { status { isNotFound() }; jsonPath("$.code") { value("DEVICE_NOT_FOUND") } }
        send("PATCH", "/api/notifications/devices/abc", """{"enabled":true}""").andExpect { status { isBadRequest() } }
    }

    @Test
    fun `a subscription that cannot be pushed to is 400 without the endpoint in the answer`() {
        val bad = send("POST", "/api/notifications/devices", """{"endpoint":"ftp://push.example/secret-path","keys":{"p256dh":"$browserKey","auth":"$auth"},"label":"x"}""")
            .andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_SUBSCRIPTION") }; jsonPath("$.field") { value("subscription") } }
            .andReturn().response.contentAsString
        assertThat(bad).doesNotContain("secret-path", browserKey)
        send("POST", "/api/notifications/devices", """{"endpoint":"${push.loopbackUrl}/push/x","keys":{"p256dh":"AAAA","auth":"$auth"},"label":"x"}""")
            .andExpect { status { isBadRequest() } }
        send("POST", "/api/notifications/devices", """{"endpoint":"${push.loopbackUrl}/push/x","label":"x"}""").andExpect { jsonPath("$.field") { value("keys") } }
        // A3.2: only push-service hosts (and the configured 127.0.0.1 of this test).
        for (endpoint in listOf("https://10.0.0.5/push", "https://postgres:5432/x", "https://backend:8080/api/sync", "https://push.example/x", "https://[::1]:3000/x")) {
            send("POST", "/api/notifications/devices", """{"endpoint":"$endpoint","keys":{"p256dh":"$browserKey","auth":"$auth"},"label":"x"}""")
                .andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_SUBSCRIPTION") } }
        }
        assertThat(db.queryForObject("SELECT count(*) FROM push_subscription", Long::class.java)).isZero()
    }

    @Test
    fun `A3_8 the endpoint and keys are stored trimmed, and the hook of the sync scheduler is the notification runner`(@Autowired scheduler: dev.opencoach.app.scheduling.SyncScheduler) {
        val json = send("POST", "/api/notifications/devices", """{"endpoint":" ${push.loopbackUrl}/push/t ","keys":{"p256dh":" $browserKey\n","auth":"\t$auth "},"label":"x"}""")
            .andExpect { status { isOk() } }.andReturn().response.contentAsString
        val id = Regex("\"id\":(\\d+)").find(json)?.groupValues?.get(1)?.toLong()
        assertThat(db.queryForList("SELECT endpoint || '|' || p256dh || '|' || auth FROM push_subscription WHERE id = ?", String::class.java, id))
            .containsExactly("${push.loopbackUrl}/push/t|$browserKey|$auth")

        assertThat(scheduler.notificationHook).isSameAs(runner)
    }

    @Test
    fun `the test push goes out now, also in quiet hours and a pause, writes no ledger row, and a 410 deletes the device`() {
        val id = subscribe("test")
        send("POST", "/api/notifications/pause", """{"until":"7d"}""")
        (clock as MutableClock).now = Instant.parse("2026-12-02T23:00:00Z")

        send("POST", "/api/notifications/devices/$id/test", null).andExpect {
            status { isOk() }
            content { json("""{"ok":true,"status":201,"reason":null}""", compareMode = JsonCompareMode.STRICT) }
        }
        push.verify(1, postRequestedFor(urlPathEqualTo("/push/test")).withHeader("TTL", com.github.tomakehurst.wiremock.client.WireMock.equalTo("43200")).withoutHeader("Topic"))
        assertThat(ledger()).isEmpty()
        assertThat(db.queryForObject("SELECT last_success_at FROM push_subscription WHERE id = ?", java.time.OffsetDateTime::class.java, id)?.toInstant())
            .isEqualTo(Instant.parse("2026-12-02T23:00:00Z"))

        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(410)))
        send("POST", "/api/notifications/devices/$id/test", null).andExpect { content { json("""{"ok":false,"status":410,"reason":"GONE"}""", compareMode = JsonCompareMode.STRICT) } }
        mvc.get("/api/notifications/devices").andExpect { jsonPath("$.length()") { value(0) } }
        send("POST", "/api/notifications/devices/$id/test", null).andExpect { status { isNotFound() } }
    }

    @Test
    fun `a mutation without the allowed Origin is refused by the unchanged api filter`() {
        mvc.post("/api/notifications/devices") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"endpoint":"${push.loopbackUrl}/push/x","keys":{"p256dh":"$browserKey","auth":"$auth"},"label":"x"}"""
            header("Origin", "https://evil.example")
        }.andExpect { status { isForbidden() } }
        mvc.put("/api/workouts/7/feel") { content = """{"feel":"GOOD"}""" ; contentType = MediaType.TEXT_PLAIN; header("Origin", ALLOWED_ORIGIN) }
            .andExpect { status { isUnsupportedMediaType() } }
        assertThat(db.queryForObject("SELECT count(*) FROM push_subscription", Long::class.java)).isZero()
    }

    // ------------------------------------------------------------------------------------------------ feel

    @Test
    fun `the feel is stored, shown on the workout detail, changed, deleted, and refused outside the 7-day window`() {
        send("PUT", "/api/workouts/7/feel", """{"feel":"HARD","note":"Zware benen"}""").andExpect {
            status { isOk() }
            content { json("""{"feel":"HARD","note":"Zware benen","updatedAt":"2026-12-02T10:00:00Z"}""", compareMode = JsonCompareMode.STRICT) }
        }
        mvc.get("/api/workouts/7").andExpect { jsonPath("$.feel.feel") { value("HARD") }; jsonPath("$.feel.note") { value("Zware benen") } }
        // A3.4: no note key (the service worker's action) keeps the note; a null or "" note clears it.
        send("PUT", "/api/workouts/7/feel", """{"feel":"GOOD"}""").andExpect { jsonPath("$.feel") { value("GOOD") }; jsonPath("$.note") { value("Zware benen") } }
        send("PUT", "/api/workouts/7/feel", """{"feel":"GOOD","note":null}""").andExpect { jsonPath("$.note") { value(null) } }
        send("PUT", "/api/workouts/7/feel", """{"feel":"HARD","note":"weer"}""").andExpect { jsonPath("$.note") { value("weer") } }
        send("PUT", "/api/workouts/7/feel", """{"feel":"HARD","note":""}""").andExpect { jsonPath("$.note") { value(null) } }
        send("PUT", "/api/workouts/7/feel", """{"feel":"MEH"}""").andExpect { status { isBadRequest() }; jsonPath("$.code") { value("INVALID_FEEL") }; jsonPath("$.field") { value("feel") } }
        send("PUT", "/api/workouts/7/feel", """{"feel":"GOOD","note":"${"x".repeat(201)}"}""").andExpect { jsonPath("$.field") { value("note") } }
        send("PUT", "/api/workouts/424242/feel", """{"feel":"GOOD"}""").andExpect { status { isNotFound() }; jsonPath("$.code") { value("WORKOUT_NOT_FOUND") } }
        send("PUT", "/api/workouts/8/feel", """{"feel":"GOOD"}""").andExpect { status { isConflict() }; jsonPath("$.code") { value("FEEL_CLOSED") } }
        send("DELETE", "/api/workouts/8/feel", null).andExpect { status { isConflict() } }

        send("DELETE", "/api/workouts/7/feel", null).andExpect { status { isNoContent() } }
        mvc.get("/api/workouts/7").andExpect { jsonPath("$.feel") { value(null) } }
    }

    // ------------------------------------------------------------------------------------------------ the evaluation

    private fun subscribedAt(name: String, at: String): Long {
        (clock as MutableClock).now = Instant.parse(at)
        return subscribe(name).also { (clock as MutableClock).now = NOW }
    }

    @Test
    fun `a new workout is pushed once to every enabled device, the ledger row follows, and the next evaluation sends nothing`() {
        subscribedAt("one", "2026-12-01T12:00:00Z")
        subscribedAt("two", "2026-12-01T12:00:00Z")

        val push1 = runner.evaluate(UserId(owner))

        assertThat(push1?.subjects).containsExactly("7")
        push.verify(1, postRequestedFor(urlPathEqualTo("/push/one")).withHeader("TTL", com.github.tomakehurst.wiremock.client.WireMock.equalTo("43200")))
        push.verify(1, postRequestedFor(urlPathEqualTo("/push/two")).withoutHeader("Topic"))
        assertThat(ledger()).containsExactly("WORKOUT:7")
        (clock as MutableClock).now = NOW.plusSeconds(7200)
        assertThat(runner.evaluate(UserId(owner))).isNull()
        assertThat(push.allServeEvents).hasSize(2)
    }

    @Test
    fun `ADR 0050 P5 the evaluation sends nothing to a phone whose login session has expired, and the push goes on to the other devices`() {
        db.update("DELETE FROM auth_session WHERE user_id = ?", owner)
        val session = checkNotNull(
            db.queryForObject(
                "INSERT INTO auth_session (user_id, token_sha256, client, created_at, last_used_at, expires_at) VALUES (?, repeat('e', 64), 'APP', ?, ?, ?) RETURNING id",
                Long::class.java, owner, java.sql.Timestamp.from(NOW.minusSeconds(86_400)), java.sql.Timestamp.from(NOW.minusSeconds(86_400)), java.sql.Timestamp.from(NOW.minusSeconds(1)),
            ),
        )
        val phone = "https://relay.test.invalid/v1/push/${"0123456789abcdef".repeat(4)}"
        db.update(
            "INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, label, created_at, session_id) VALUES (?, ?, ?, ?, 'iPhone', ?, ?)",
            owner, phone, browserKey, auth, java.sql.Timestamp.from(Instant.parse("2026-12-01T12:00:00Z")), session,
        )

        assertThat(runner.evaluate(UserId(owner))).describedAs("the only device is a phone that is logged out").isNull()
        assertThat(ledger()).describedAs("nothing was claimed or kept").isEmpty()
        assertThat(db.queryForMap("SELECT last_success_at, last_failure_at FROM push_subscription WHERE endpoint = ?", phone))
            .describedAs("no send was even tried at the phone").containsEntry("last_success_at", null).containsEntry("last_failure_at", null)

        subscribedAt("browser", "2026-12-01T12:00:00Z")
        assertThat(runner.evaluate(UserId(owner))?.subjects).containsExactly("7")
        push.verify(1, postRequestedFor(urlPathEqualTo("/push/browser")))
        assertThat(push.allServeEvents).hasSize(1)
        assertThat(db.queryForMap("SELECT last_success_at, last_failure_at FROM push_subscription WHERE endpoint = ?", phone))
            .describedAs("still untouched: no send, so no success and no failure").containsEntry("last_success_at", null).containsEntry("last_failure_at", null)
    }

    @Test
    fun `a first sync never notifies, the workouts ended before the first subscription`() {
        subscribedAt("late", "2026-12-02T09:45:00Z")
        assertThat(runner.evaluate(UserId(owner))).isNull()
        assertThat(push.allServeEvents).isEmpty()
    }

    @Test
    fun `a 503 keeps the device and writes no ledger row, the next tick does not resend, 30 minutes later it retries, and a 404 deletes it`() {
        subscribedAt("flaky", "2026-12-01T12:00:00Z")
        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(503)))
        assertThat(runner.evaluate(UserId(owner))).isNull()
        assertThat(ledger()).isEmpty()
        assertThat(db.queryForObject("SELECT count(*) FROM push_subscription WHERE last_failure_at IS NOT NULL AND enabled", Long::class.java)).isEqualTo(1)

        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(201)))
        (clock as MutableClock).now = NOW.plusSeconds(5 * 60)
        assertThat(runner.evaluate(UserId(owner))).describedAs("A3.3: the next tick skips the resting device").isNull()
        assertThat(push.allServeEvents).hasSize(1)
        (clock as MutableClock).now = NOW.plusSeconds(30 * 60)
        assertThat(runner.evaluate(UserId(owner))?.subjects).containsExactly("7")

        db.update("DELETE FROM notification_sent") // the workout is due again
        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(404)))
        (clock as MutableClock).now = NOW.plusSeconds(30 * 60 + 3700)
        assertThat(runner.evaluate(UserId(owner))).isNull()
        assertThat(db.queryForObject("SELECT count(*) FROM push_subscription", Long::class.java)).isZero()
    }

    @Test
    fun `A3_3 a 403 turns the device off, the next ticks send nothing to it, and turning it on again retries at once`() {
        val id = subscribedAt("revoked", "2026-12-01T12:00:00Z")
        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(403)))
        assertThat(runner.evaluate(UserId(owner))).isNull()
        mvc.get("/api/notifications/devices").andExpect {
            jsonPath("$[0].enabled") { value(false) }
            jsonPath("$[0].lastFailureAt") { value("2026-12-02T10:00:00Z") }
        }

        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(201)))
        for (minutes in listOf(5L, 35L, 120L)) {
            (clock as MutableClock).now = NOW.plusSeconds(minutes * 60)
            assertThat(runner.evaluate(UserId(owner))).isNull()
        }
        assertThat(push.allServeEvents).describedAs("no resend to a device that is off").hasSize(1)

        send("PATCH", "/api/notifications/devices/$id", """{"enabled":true}""").andExpect { jsonPath("$.enabled") { value(true) }; jsonPath("$.lastFailureAt") { value(null) } }
        assertThat(runner.evaluate(UserId(owner))?.subjects).containsExactly("7")
    }

    @Test
    fun `A3_2 a stored device whose host is not allowed is never sent to and is turned off`() {
        subscribedAt("ok", "2026-12-01T12:00:00Z")
        db.update(
            "INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, label, created_at) VALUES (?, 'https://10.0.0.5/push', ?, ?, 'old', '2026-12-01T12:00:00Z')",
            owner, browserKey, auth,
        )
        assertThat(runner.evaluate(UserId(owner))?.subjects).containsExactly("7")
        assertThat(push.allServeEvents).hasSize(1)
        assertThat(db.queryForObject("SELECT enabled FROM push_subscription WHERE label = 'old'", Boolean::class.java)).isFalse()
    }

    @Test
    fun `A13 while the push service answers the claim is committed and the user's lock is free`() {
        subscribedAt("slow", "2026-12-01T12:00:00Z")
        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(201).withFixedDelay(3000)))
        val pool = Executors.newSingleThreadExecutor()
        try {
            val evaluation = pool.submit(Callable { runner.evaluate(UserId(owner)) })
            while (ledger().isEmpty() && !evaluation.isDone) Thread.sleep(20)
            // One statement: the lock goes with its own transaction.
            val free = db.queryForObject("SELECT pg_try_advisory_xact_lock(?)", Boolean::class.java, AdvisoryLock.NOTIFICATIONS.key(owner))
            assertThat(evaluation.isDone).describedAs("still sending").isFalse()
            assertThat(ledger()).containsExactly("WORKOUT:7")
            assertThat(free).isTrue()
            assertThat(evaluation.get(30, TimeUnit.SECONDS)?.subjects).containsExactly("7")
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `two evaluations at the same moment send one push, the second finds the claim`() {
        subscribedAt("slow", "2026-12-01T12:00:00Z")
        push.stubFor(post(urlPathMatching("/push/.*")).willReturn(aResponse().withStatus(201).withFixedDelay(700)))
        val pool = Executors.newFixedThreadPool(2)
        try {
            val results = pool.invokeAll(List(2) { Callable { runner.evaluate(UserId(owner)) } }).map { it.get(30, TimeUnit.SECONDS) }
            assertThat(results.filterNotNull()).hasSize(1)
        } finally {
            pool.shutdownNow()
        }
        assertThat(push.allServeEvents).hasSize(1)
        assertThat(ledger()).containsExactly("WORKOUT:7")
    }

    companion object {
        private val NOW: Instant = Instant.parse("2026-12-02T10:00:00Z")
        private val push = loopbackWireMock()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("garmincoach.push.subject") { "mailto:push@example.org" }
        }

        @JvmStatic
        @AfterAll
        fun stop() {
            push.stop()
        }
    }
}

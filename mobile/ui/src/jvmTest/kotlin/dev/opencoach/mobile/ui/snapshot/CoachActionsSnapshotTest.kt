package dev.opencoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.OpenCoachApi
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.state.AppStores
import dev.opencoach.mobile.ui.LocalBottomClearance
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.LocalRegular
import dev.opencoach.mobile.ui.screens.plan.CoachChatScreen
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0025 §7: the coach's action card under a reply, with its link buttons, in every state: open, busy, a failed request, done,
 * dismissed and failed on the server. PNGs in ui/build/snapshots/coach-action-<state>/. The JSON is the ADR's shape (synthetic).
 */
class CoachActionsSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")
    private val variants = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("ipad-light", 1180, 820),
    )

    private fun card(status: String, doneText: String?) = """
        {"id":7,"kind":"FOOD_LOG","status":"$status","title":"Eten loggen · ontbijt, vandaag",
         "lines":["Havermout · 60 g · 220 kcal","Banaan · 1 stuk · 90 kcal","Samen 310 kcal, 9 g eiwit"],"confirmLabel":"Toevoegen","dismissLabel":"Niet nu",
         "doneText":${if (doneText == null) "null" else "\"$doneText\""},"refresh":["food"]}"""

    private fun messages(status: String, doneText: String?) = """
        {"messages":[
          {"id":1,"role":"USER","text":"Ik at havermout met een banaan","createdAt":"2026-12-01T07:00:00Z","proposalIds":[],"actions":[],"links":[]},
          {"id":2,"role":"COACH","text":"Ik heb het voor je klaargezet. Tik op Toevoegen om het te loggen.","createdAt":"2026-12-01T07:00:05Z","proposalIds":[],
           "actions":[${card(status, doneText)}],"links":[{"route":"food:2026-12-01","label":"Open Eten"},{"route":"week","label":"Bekijk je week"}]}
        ],"hasMore":false}"""

    private fun api(status: String, doneText: String?, post: suspend () -> Pair<HttpStatusCode, String>): OpenCoachApi = OpenCoachApi(
        "http://fixtures",
        HttpClient(MockEngine { req ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            if (req.method == HttpMethod.Post) {
                val (code, body) = post()
                respond(body, code, json)
            } else {
                when (req.url.encodedPath) {
                    "/api/coach/messages" -> respond(messages(status, doneText), HttpStatusCode.OK, json)
                    "/api/coach/profile" -> respond(File(fixtures, "plan-profile.json").readText(), HttpStatusCode.OK, json)
                    "/api/integrations" -> respond(File(fixtures, "plan-integrations.json").readText(), HttpStatusCode.OK, json)
                    "/api/week" -> respond(File(fixtures, "plan-week-accepted.json").readText(), HttpStatusCode.OK, json)
                    else -> respond("""{"code":"NOT_IN_FIXTURES"}""", HttpStatusCode.NotFound, json)
                }
            }
        }),
    )

    @OptIn(ExperimentalComposeUiApi::class)
    private fun render(state: String, api: OpenCoachApi, tap: Boolean = false, shown: List<Variant> = variants): List<File> = shown.map { v ->
        Snapshots.fresh(File(outDir, "coach-action-$state"))
        val scene = SnapshotScene((v.width * 2f).toInt(), (v.height * 2f).toInt(), Density(2f)) {
            val regular = v.width >= 700
            val scope = rememberCoroutineScope()
            val stores = remember { AppStores(scope, api, { "2026-12-01" }, { "nl" }) }
            LaunchedEffect(stores) {
                stores.chat.open()
                if (tap) { delay(300); stores.chat.acceptAction(7) }
            }
            GcTheme(regular = regular, darkOverride = v.dark, a11yOverride = if (v.ax5) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalRegular provides regular, LocalBottomClearance provides 16.dp) {
                    Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { CoachChatScreen(stores.chat, stores.plan, stores.coach, onBack = null, onOpenSettings = {}) }
                }
            }
        }
        try {
            val start = System.nanoTime()
            while ((System.nanoTime() - start) / 1_000_000 < 2500L) {
                scene.render(System.nanoTime() - start)
                Thread.sleep(50)
            }
            val png = scene.render(System.nanoTime() - start).encodeToData(EncodedImageFormat.PNG)?.bytes ?: error("PNG encoding failed")
            File(outDir, "coach-action-$state/${v.name}.png").apply { parentFile.mkdirs(); writeBytes(png) }
        } finally {
            scene.close()
        }
    }

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    private val noPost: suspend () -> Pair<HttpStatusCode, String> = { HttpStatusCode.NotFound to "{}" }

    @Test
    fun `an open food card with its link buttons`() = check(render("open", api("OPEN", null, noPost)))

    @Test
    fun `an open card while the accept runs shows the spinner`() =
        check(render("busy", api("OPEN", null) { delay(120_000); HttpStatusCode.OK to "{}" }, tap = true))

    @Test
    fun `an open card after a failed accept shows the save error line`() =
        check(render("error", api("OPEN", null) { HttpStatusCode.InternalServerError to """{"code":"BOOM"}""" }, tap = true))

    @Test
    fun `a done card shows the check line and no buttons`() =
        check(render("done", api("DONE", "Toegevoegd bij ontbijt.", noPost)))

    /** #323: the typed "✓ " of the done line is the drawn tick at the largest text size, on the line's first line (it wraps there). */
    @Test
    fun `a done card at the largest text size shows its drawn check on the first line`() =
        check(render("done", api("DONE", "Toegevoegd bij ontbijt.", noPost), shown = listOf(Variant("393-ax5", 393, 2600, ax5 = true))))

    /** #331: the card a person acts on, open, busy and failed, at the largest text size on the narrowest phone. */
    @Test
    fun `the open, busy and failed card at the largest text size`() {
        val narrow = listOf(Variant("320-ax5", 320, 4200, ax5 = true))
        check(
            render("open", api("OPEN", null, noPost), shown = narrow) +
                render("busy", api("OPEN", null) { delay(120_000); HttpStatusCode.OK to "{}" }, tap = true, shown = narrow) +
                render("error", api("OPEN", null) { HttpStatusCode.InternalServerError to """{"code":"BOOM"}""" }, tap = true, shown = narrow) +
                render("failed", api("FAILED", "Dit lukte niet meer; er is niets veranderd.", noPost), shown = narrow),
        )
    }

    @Test
    fun `a dismissed card shows its text and no buttons`() =
        check(render("dismissed", api("DISMISSED", "Niet gedaan.", noPost)))

    @Test
    fun `a card that failed on the server shows its text and no buttons`() =
        check(render("failed", api("FAILED", "Dit lukte niet meer; er is niets veranderd.", noPost)))
}

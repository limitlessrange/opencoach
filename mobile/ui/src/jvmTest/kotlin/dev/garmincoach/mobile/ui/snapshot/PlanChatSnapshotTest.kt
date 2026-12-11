package dev.garmincoach.mobile.ui.snapshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.ChatMessage
import dev.garmincoach.mobile.api.ChatReply
import dev.garmincoach.mobile.api.ChatRole
import dev.garmincoach.mobile.api.GarminCoachApi
import dev.garmincoach.mobile.api.ReplyKind
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.state.AppStores
import dev.garmincoach.mobile.ui.LocalBottomClearance
import dev.garmincoach.mobile.ui.LocalLang
import dev.garmincoach.mobile.ui.LocalRegular
import dev.garmincoach.mobile.ui.screens.plan.CoachChatScreen
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcTheme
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
 * The chat states that need a turn (ADR 0021 R8, week-coach.md 8.2): the typing line, "De coach gaf geen antwoord." with
 * "Opnieuw", the daily limit under your message, and a tool-limit reply. A mock server answers the POST; the screen is
 * the real [CoachChatScreen] on the real stores. PNGs in ui/build/snapshots/plan-chat-<state>/.
 */
class PlanChatSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val outDir = File(System.getProperty("gc.out") ?: "build/snapshots")
    private val variants = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("ipad-light", 1180, 820),
    )

    private fun api(post: suspend () -> Pair<HttpStatusCode, String>): GarminCoachApi = GarminCoachApi(
        "http://fixtures",
        HttpClient(MockEngine { req ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            if (req.method == HttpMethod.Post) {
                val (status, body) = post()
                respond(body, status, json)
            } else {
                val name = when (req.url.encodedPath) {
                    "/api/coach/messages" -> "plan-messages"
                    "/api/coach/profile" -> "plan-profile"
                    "/api/integrations" -> "plan-integrations"
                    "/api/week" -> "plan-week-accepted"
                    else -> null
                }
                if (name == null) respond("""{"code":"NOT_IN_FIXTURES"}""", HttpStatusCode.NotFound, json)
                else respond(File(fixtures, "$name.json").readText(), HttpStatusCode.OK, json)
            }
        }),
    )

    @OptIn(ExperimentalComposeUiApi::class)
    private fun render(state: String, api: GarminCoachApi): List<File> = variants.map { v ->
        val scene = ImageComposeScene((v.width * 2f).toInt(), (v.height * 2f).toInt(), Density(2f)) {
            val regular = v.width >= 700
            val scope = rememberCoroutineScope()
            val stores = remember { AppStores(scope, api, { "2026-12-01" }, { "nl" }) }
            LaunchedEffect(stores) {
                stores.chat.open()
                stores.chat.send("Kan kracht van woensdag naar de avond?")
            }
            GcTheme(regular = regular, darkOverride = v.dark) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalRegular provides regular, LocalBottomClearance provides 16.dp) {
                    Box(Modifier.fillMaxSize().background(Gc.colors.bg)) { CoachChatScreen(stores.chat, stores.plan, stores.coach, onBack = {}, onOpenSettings = {}) }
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
            File(outDir, "plan-chat-$state/${v.name}.png").apply { parentFile.mkdirs(); writeBytes(png) }
        } finally {
            scene.close()
        }
    }

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    @Test
    fun `chat while the coach is thinking shows the typing line`() = check(render("typing", api { delay(120_000); HttpStatusCode.OK to "{}" }))

    @Test
    fun `chat after a turn that failed shows the failed line and Opnieuw`() = check(render("failed", api { HttpStatusCode.BadGateway to """{"code":"COACH_FAILED"}""" }))

    @Test
    fun `chat after a busy model shows the busy line and Opnieuw`() = check(render("busy", api { HttpStatusCode.ServiceUnavailable to """{"code":"MODEL_BUSY"}""" }))

    @Test
    fun `chat after the daily limit shows the limit under your message and no composer`() =
        check(render("limit", api { HttpStatusCode.TooManyRequests to """{"code":"COACH_DAILY_LIMIT"}""" }))

    @Test
    fun `chat with a tool limit reply says the tool limit words`() = check(
        render(
            "tool-limit",
            api { HttpStatusCode.OK to ApiJson.encodeToString(ChatReply.serializer(), ChatReply(ChatMessage(9, ChatRole.COACH, "Server text that is never shown", "2026-12-01T10:00:00Z", kind = ReplyKind.TOOL_LIMIT))) },
        ),
    )
}

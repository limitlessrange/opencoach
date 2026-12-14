package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.state.AuthState
import dev.garmincoach.mobile.ui.screens.settings.CostTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0043 section 7: Instellingen > Coach > Taalmodel with the Kosten row in each state (MEASURED over 1 day and over 18 days, ESTIMATE,
 * UNKNOWN_PRICE, LOCAL, a server-managed ENV link) and the link form with the price group and a live estimate. The contract fixtures
 * of `docs/adr/0043-fixtures` (copied into `shared/src/commonTest/fixtures`), synthetic. A snapshot proves only that the state renders;
 * the decisions are `CostTextTest`, `ModelCostEstimateTest` and `CostUiTest`. Run with `./gradlew :mobile-ui:snapshots --tests '*CostSnapshot*'`;
 * PNGs in ui/build/snapshots/cost/<state>/.
 */
class CostSnapshotTest {
    private val variants = listOf(
        Variant("iphone-light", 393, 1300),
        Variant("iphone-dark", 393, 1300, dark = true),
        Variant("iphone-ax5-light", 393, 3200, ax5 = true),
    )
    private val formVariants = listOf(
        Variant("iphone-light", 393, 1700),
        Variant("iphone-dark", 393, 1700, dark = true),
        Variant("iphone-ax5-light", 393, 5200, ax5 = true),
    )

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"USER","mustChangePassword":false}}"""
    private fun fixture(name: String) = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures", "adr43-$name.json").readText()

    private fun shoot(name: String, detail: String, connection: String, vs: List<Variant> = variants, lang: String = "nl", extra: Map<String, String> = emptyMap(), onScreenTag: String? = null): List<File> =
        Snapshots.render(
            "cost/$name", "settings", vs, detail = detail, lang = lang, auth = AuthState.Ready, session = true, onScreenTag = onScreenTag,
            routes = mapOf("/api/auth/session" to session, "/api/coach/connection" to connection) + extra,
        )

    @Test
    fun `the Kosten row renders in each state`() {
        val env = fixture("connection-estimate").replace("\"managedBy\": \"UI\"", "\"managedBy\": \"ENV\"").replace("\"USER\"", "\"ENV\"")
        val files = listOf(
            shoot("measured-18-days", "coach", fixture("connection-measured"), onScreenTag = CostTags.ROW),
            shoot("measured-1-day", "coach", fixture("connection-measured-first-day"), onScreenTag = CostTags.ROW),
            shoot("estimate-user-price", "coach", fixture("connection-estimate"), onScreenTag = CostTags.ROW),
            shoot("unknown-price", "coach", fixture("connection-unknown-price"), onScreenTag = CostTags.ROW),
            shoot("local", "coach", fixture("connection-local"), onScreenTag = CostTags.ROW),
            shoot("env", "coach", env, onScreenTag = CostTags.ROW),
            shoot("measured-18-days-en", "coach", fixture("connection-measured"), lang = "en", onScreenTag = CostTags.ROW),
        ).flatten()
        check(files)
    }

    @Test
    fun `the link form renders the price group with a live estimate and with a price error`() {
        val answer = mapOf("POST /api/coach/connection/estimate" to fixture("estimate-response"))
        // The server answers a live estimate with the price in the form: for the saved USER price that is the cost of `connection-estimate` (€ 1,47).
        val userCost = checkNotNull(Regex("\"cost\":\\s*(\\{.*\\})\\s*\\}\\s*$", RegexOption.DOT_MATCHES_ALL).find(fixture("connection-estimate"))).groupValues[1]
        val userPriceAnswer = mapOf("POST /api/coach/connection/estimate" to """{"cost":$userCost}""")
        val files = listOf(
            shoot("form-estimate", "coach/coach-model!estimate", fixture("connection-measured"), formVariants, extra = answer, onScreenTag = CostTags.ESTIMATE_AMOUNT),
            shoot("form-estimate-en", "coach/coach-model!estimate", fixture("connection-measured"), formVariants.take(1), lang = "en", extra = answer, onScreenTag = CostTags.ESTIMATE_AMOUNT),
            shoot("form-user-price", "coach/coach-model", fixture("connection-estimate"), formVariants.take(2), extra = userPriceAnswer, onScreenTag = CostTags.ESTIMATE_AMOUNT),
            shoot("form-price-error", "coach/coach-model!priceerror", fixture("connection-measured"), formVariants.take(2), onScreenTag = CostTags.PRICE_ERROR),
        ).flatten()
        check(files)
    }

    private fun check(files: List<File>) {
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.filter { it.length() <= 5_000 }.map { "${it.parentFile.name}/${it.name}" }}")
    }
}

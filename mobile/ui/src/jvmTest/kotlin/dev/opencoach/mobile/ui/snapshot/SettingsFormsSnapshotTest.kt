package dev.opencoach.mobile.ui.snapshot

import dev.opencoach.mobile.state.AuthState
import dev.opencoach.mobile.ui.screens.settings.SecurityTags
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0021 R32 (week-coach.md sections 14 and 16): every settings form page empty, with an inline field error and while
 * saving; Koppelingen in each state; the Coach page linked and not linked; Instellingen with no key, a key and an ENV key;
 * Aan de slag as ADMIN; Account and Gebruikers. iPhone 393 and iPad 820 x 1180 portrait, light and dark. Synthetic data only
 * (the ADR 0021 / 0019 / 0002 contract shapes). Run with `./gradlew :mobile-ui:snapshots --tests '*SettingsForms*'`;
 * PNGs in ui/build/snapshots/settings-forms/<state>/.
 */
class SettingsFormsSnapshotTest {
    private val variants = listOf(
        Variant("iphone-light", 393, 852),
        Variant("iphone-dark", 393, 852, dark = true),
        Variant("ipad-light", 820, 1180),
        Variant("ipad-dark", 820, 1180, dark = true),
    )
    private val tall = listOf(
        Variant("iphone-light", 393, 1500),
        Variant("iphone-dark", 393, 1500, dark = true),
        Variant("ipad-light", 820, 1500),
        Variant("ipad-dark", 820, 1500, dark = true),
    )

    private val session = """{"authEnabled":true,"authenticated":true,"user":{"username":"demo","role":"ADMIN","mustChangePassword":false}}"""
    private val keyNone = """{"state":"NOT_CONNECTED","source":null,"managedByEnvironment":false,"keySetAt":null,"expiresOn":null,"daysUntilExpiry":null,"rejectedAt":null,"rejectedReason":null}"""
    private val keySet = """{"state":"CONNECTED","source":"KEY_FILE","managedByEnvironment":false,"keySetAt":"2026-11-01T08:00:00Z","expiresOn":"2027-02-12","daysUntilExpiry":73,"rejectedAt":null,"rejectedReason":null}"""
    private val keyEnv = """{"state":"CONNECTED","source":"ENVIRONMENT","managedByEnvironment":true,"keySetAt":null,"expiresOn":null,"daysUntilExpiry":null,"rejectedAt":null,"rejectedReason":null}"""
    private val keyInvalid = """{"state":"INVALID","source":"KEY_FILE","managedByEnvironment":false,"keySetAt":"2026-11-01T08:00:00Z","expiresOn":null,"daysUntilExpiry":null,"rejectedAt":"2026-12-01T07:00:00Z","rejectedReason":"Garmin answered 401."}"""
    private val integrationsOk = """{"secretsReady":true,"calendar":{"feeds":[{"id":3,"label":"Werk","status":"OK","errorCode":null,"lastFetchedAt":"2026-12-01T09:30:00Z"}]},"mealie":{"configured":true,"baseUrl":"http://mealie:9000","status":"OK","errorCode":null,"recipeCount":124,"lastFetchedAt":"2026-12-01T06:00:00Z"},"coach":{"provider":"openai-compatible","providerName":"Google Gemini","available":true,"enabled":true}}"""
    private val integrationsNone = """{"secretsReady":true,"calendar":{"feeds":[]},"mealie":{"configured":false,"baseUrl":"http://mealie:9000","status":null,"errorCode":null,"recipeCount":null,"lastFetchedAt":null},"coach":{"provider":"none","providerName":null,"available":false,"enabled":false}}"""
    private val integrationsSecrets = """{"secretsReady":false,"secretsReason":"UNWRITABLE","calendar":{"feeds":[]},"mealie":{"configured":false,"baseUrl":null,"status":null,"errorCode":null,"recipeCount":null,"lastFetchedAt":null},"coach":{"provider":"openai-compatible","providerName":"Google Gemini","available":true,"enabled":false}}"""
    private val modelNone = """{"provider":"none","baseUrl":null,"model":null,"providerName":null,"apiKeySet":false,"structuredOutput":false,"managedBy":null,"lastCheck":null}"""
    private val modelEnv = """{"provider":"openai-compatible","baseUrl":"https://generativelanguage.googleapis.com/v1beta/openai/","model":"gemini-2.5-flash","providerName":"Google Gemini","apiKeySet":true,"structuredOutput":true,"managedBy":"ENV","lastCheck":{"ok":true,"at":"2026-12-01T09:30:00Z","errorCode":null}}"""
    private val setupAdmin = """{"steps":[{"id":"GARMIN_KEY","done":true},{"id":"COACH_MODEL","done":false},{"id":"MEALIE_SERVER","done":false},{"id":"MEALIE_TOKEN","done":false},{"id":"CALENDAR","done":false},{"id":"COACH_ON","done":false}],"show":true}"""
    private val adminSetup = """{"mealie":{"defaultUrl":"http://mealie:9000","managedBy":"UI"}}"""
    private val adminSetupEnv = """{"mealie":{"defaultUrl":"http://mealie:9000","managedBy":"ENV"}}"""
    private val users = """[
      {"id":1,"username":"demo","role":"ADMIN","createdAt":"2026-11-01T08:00:00Z","disabled":false,"hasGarminKey":true,"lastSyncAt":"2026-12-01T09:30:00Z","mustChangePassword":false},
      {"id":2,"username":"kim","role":"USER","createdAt":"2026-11-20T08:00:00Z","disabled":false,"hasGarminKey":false,"lastSyncAt":null,"mustChangePassword":true},
      {"id":3,"username":"lou","role":"USER","createdAt":"2026-11-21T08:00:00Z","disabled":true,"hasGarminKey":true,"lastSyncAt":"2026-11-28T09:30:00Z","mustChangePassword":false}]"""

    private fun shoot(name: String, detail: String?, routes: Map<String, String> = emptyMap(), vs: List<Variant> = variants, lang: String = "nl"): List<File> =
        Snapshots.render(
            "settings-forms/$name", "settings", vs, detail = detail, lang = lang, auth = AuthState.Ready, session = true,
            routes = mapOf("/api/auth/session" to session, "/api/admin/users" to users, "/api/admin/setup" to adminSetup, "/api/garmin/connection" to keySet) + routes,
        )

    // #88: the hint under the key field ends with "↗"; at 375 AX5 no line starts with it (the sign is bound to the last word of the link).
    @Test
    fun `88 the Garmin key hint at 375 AX5`() = check(
        shoot("garmin-key-88-ax5-375", "garmin-key", mapOf("/api/garmin/connection" to keyNone), listOf(Variant("ax5-375", 375, 3200, ax5 = true))),
    )

    @Test
    fun `the Garmin key form renders empty with an error and while saving`() {
        val files = listOf(
            shoot("garmin-key-empty", "garmin-key", mapOf("/api/garmin/connection" to keyNone)),
            shoot("garmin-key-error", "garmin-key!error", mapOf("/api/garmin/connection" to keyNone)),
            shoot("garmin-key-saving", "garmin-key!saving"),
            shoot("garmin-key-invalid", "garmin-key", mapOf("/api/garmin/connection" to keyInvalid)),
            shoot("garmin-key-en", "garmin-key!error", lang = "en"),
        ).flatten()
        check(files)
    }

    @Test
    fun `Instellingen renders with no key a key and an ENV key and with Account`() {
        val files = listOf(
            shoot("root-no-key", null, mapOf("/api/garmin/connection" to keyNone), tall),
            shoot("root-key", null, vs = tall),
            shoot("root-env-key", null, mapOf("/api/garmin/connection" to keyEnv), tall),
            shoot("root-key-en", null, vs = tall, lang = "en"),
        ).flatten()
        check(files)
    }

    @Test
    fun `Koppelingen renders ok with a failed feed not configured with secrets missing and as admin`() {
        // Step-B review: Koppelingen is split; the feed states live on Agenda's, the Mealie states on the Mealie page.
        val files = listOf(
            shoot("links-failed-feed", "calendars", vs = tall),
            shoot("links-ok", "mealie", mapOf("/api/integrations" to integrationsOk), tall),
            shoot("links-not-configured", "mealie", mapOf("/api/integrations" to integrationsNone), tall),
            shoot("links-secrets-missing", "mealie", mapOf("/api/integrations" to integrationsSecrets), tall),
            shoot("links-server-env", "mealie", mapOf("/api/integrations" to integrationsOk, "/api/admin/setup" to adminSetupEnv), tall),
        ).flatten()
        check(files)
    }

    @Test
    fun `the Koppelingen forms render empty with an error and while saving`() {
        val files = listOf(
            shoot("feed-empty", "links-feed"),
            shoot("feed-error", "links-feed!error"),
            shoot("feed-saving", "links-feed!saving"),
            shoot("mealie-empty", "links-mealie", mapOf("/api/integrations" to integrationsNone)),
            shoot("mealie-error", "links-mealie!error", mapOf("/api/integrations" to integrationsOk)),
            shoot("mealie-saving", "links-mealie!saving"),
            shoot("mealie-server", "mealie-server"),
        ).flatten()
        check(files)
    }

    /** #331: every variant of Koppelingen at the largest text size on the narrowest phone. */
    @Test
    fun `the Koppelingen variants at the largest text size`() {
        val narrow = listOf(Variant("320-ax5", 320, 5200, ax5 = true))
        val files = listOf(
            shoot("links-failed-feed", "calendars", vs = narrow),
            shoot("links-ok", "mealie", mapOf("/api/integrations" to integrationsOk), narrow),
            shoot("links-not-configured", "mealie", mapOf("/api/integrations" to integrationsNone), narrow),
            shoot("links-secrets-missing", "mealie", mapOf("/api/integrations" to integrationsSecrets), narrow),
            shoot("links-server-env", "mealie", mapOf("/api/integrations" to integrationsOk, "/api/admin/setup" to adminSetupEnv), narrow),
            shoot("feed-empty", "links-feed", vs = narrow),
            shoot("feed-error", "links-feed!error", vs = narrow),
            shoot("feed-saving", "links-feed!saving", vs = narrow),
            shoot("mealie-empty", "links-mealie", mapOf("/api/integrations" to integrationsNone), narrow),
            shoot("mealie-error", "links-mealie!error", mapOf("/api/integrations" to integrationsOk), narrow),
            shoot("mealie-saving", "links-mealie!saving", vs = narrow),
            shoot("mealie-server", "mealie-server", vs = narrow),
        ).flatten()
        check(files)
    }

    @Test
    fun `the Coach page and the model form render linked and not linked`() {
        val files = listOf(
            shoot("coach-linked", "coach", vs = tall),
            shoot("coach-not-linked", "coach", mapOf("/api/coach/connection" to modelNone, "/api/integrations" to integrationsNone), tall),
            shoot("coach-env", "coach", mapOf("/api/coach/connection" to modelEnv), tall),
            shoot("model-form-new", "coach/coach-model", mapOf("/api/coach/connection" to modelNone, "/api/integrations" to integrationsNone)),
            shoot("model-form-linked", "coach/coach-model"),
            shoot("model-form-error", "coach/coach-model!error"),
            shoot("model-form-saving", "coach/coach-model!saving"),
            // ADR 0021 R48: Perplexity selected (no Adres or Naam row, the key words and link), also asking for the key, and in English.
            shoot("model-form-perplexity", "coach/coach-model!perplexity", mapOf("/api/coach/connection" to modelNone, "/api/integrations" to integrationsNone)),
            shoot("model-form-perplexity-keyneeded", "coach/coach-model!perplexitykeyneeded", mapOf("/api/coach/connection" to modelNone, "/api/integrations" to integrationsNone)),
            shoot("model-form-perplexity-en", "coach/coach-model!perplexity", mapOf("/api/coach/connection" to modelNone, "/api/integrations" to integrationsNone), lang = "en"),
        ).flatten()
        check(files)
    }

    private val modelsPost = "POST /api/coach/connection/models"
    private val modelList = """{"models":["gemini-2.5-flash","gemini-2.5-flash-lite","gemini-2.5-pro","gemma-3-27b-it"]}"""

    @Test
    fun `the model form renders the Model row key first picked other and without models and the list page renders`() {
        val files = listOf(
            // ADR 0021 R34: Model as a chevron row (value or "Kies een model"), not tappable until there is a key.
            shoot("model-row-keyfirst", "coach/coach-model", mapOf("/api/coach/connection" to modelNone, "/api/integrations" to integrationsNone)),
            shoot("model-row-picked", "coach/coach-model!picked"),
            shoot("model-row-other", "coach/coach-model!other"),
            shoot("model-row-nomodels", "coach/coach-model!nomodels", mapOf(modelsPost to "502 {\"code\":\"COACH_UNREACHABLE\"}")),
            // D66: loading in place in the field, and a long id wrapping inside the box (the label never shrinks).
            shoot("model-row-loading", "coach/coach-model!loading", mapOf(modelsPost to "HANG")),
            shoot("model-row-longid", "coach/coach-model!longid"),
            shoot("model-row-picked-en","coach/coach-model!picked", lang = "en"),
            shoot("model-list", "coach/coach-model/coach-model-pick!demo", mapOf(modelsPost to modelList)),
            shoot("model-list-loading", "coach/coach-model/coach-model-pick!demo", mapOf(modelsPost to "HANG")),
            shoot("model-list-en", "coach/coach-model/coach-model-pick!demo", mapOf(modelsPost to modelList), lang = "en"),
            // ADR 0021 R39.5: the Reservemodel row (value, "Geen", free text) and its list with "Geen" first.
            shoot("model-row-fallback", "coach/coach-model!fallback"),
            shoot("model-row-fallback-none", "coach/coach-model"),
            shoot("model-row-fallback-other", "coach/coach-model!fallbackother", mapOf(modelsPost to modelList)),
            shoot("model-row-fallback-en", "coach/coach-model!fallback", lang = "en"),
            shoot("model-list-fallback", "coach/coach-model/coach-model-pick!demo-fallback", mapOf(modelsPost to modelList)),
        ).flatten()
        check(files)
    }

    @Test
    fun `Aan de slag renders as admin with open steps and every step pushes its form`() {
        val files = listOf(
            shoot("setup-admin", "setup", mapOf("/api/setup" to setupAdmin), tall),
            shoot("setup-admin-en", "setup", mapOf("/api/setup" to setupAdmin), tall, lang = "en"),
        ).flatten()
        check(files)
    }

    @Test
    fun `Account and Gebruikers render`() {
        val files = listOf(
            shoot("password-empty", "password"),
            shoot("password-error", "password!error"),
            shoot("password-saving", "password!saving"),
            shoot("users", "users", vs = tall),
            shoot("user-kim", "user:2", vs = tall),
            shoot("user-self", "user:1", vs = tall),
            shoot("user-add-empty", "users-add"),
            shoot("user-add-error", "users-add!error"),
            shoot("user-password", "user-password:2"),
        ).flatten()
        check(files)
    }

    /** ADR 0046 section 5: Veiligheid with Actie nodig (Verbinding on an http address, Back-up), Onbekend (a backup never reported) and Nog niet in OpenCoach. */
    @Test
    fun `Veiligheid renders with an item that needs action and an unknown one and one not available`() {
        val act = """{"loginRole":{"state":"OK"},"backup":{"state":"ACT","lastAt":"2026-12-14T02:15:04Z"},"secondFactor":{"state":"NOT_AVAILABLE","admins":2},"version":"0.1.0 461a6a8"}"""
        val unknown = """{"loginRole":{"state":"UNKNOWN"},"backup":{"state":"UNKNOWN","lastAt":null},"secondFactor":{"state":"NOT_AVAILABLE","admins":1},"version":"0.1.0 461a6a8"}"""
        val ax5 = listOf(Variant("iphone-ax5", 393, 5200, ax5 = true))
        fun security(name: String, body: String, vs: List<Variant> = tall, lang: String = "nl") = Snapshots.render(
            "settings-forms/$name", "settings", vs, detail = "security", lang = lang, auth = AuthState.Ready, session = true,
            onScreenTag = SecurityTags.ROOT,
            routes = mapOf("/api/auth/session" to session, "/api/admin/security" to body),
        )
        val files = listOf(
            security("security-act", act),
            security("security-unknown", unknown),
            security("security-en", act, lang = "en"),
            security("security-ax5", act, ax5),
        ).flatten()
        check(files)
    }

    /** ADR 0046 section 5: Veiligheid with every item in order on an https address: the line "Alles wat hier staat, is in orde." and only the version guide. */
    @Test
    fun `Veiligheid renders with everything in order`() {
        val ok = """{"loginRole":{"state":"OK"},"backup":{"state":"OK","lastAt":"2026-12-14T02:15:04Z"},"secondFactor":{"state":"NOT_AVAILABLE","admins":2},"version":"0.1.0 461a6a8"}"""
        val ax5 = listOf(Variant("iphone-ax5", 393, 5200, ax5 = true))
        fun security(name: String, vs: List<Variant>) = Snapshots.render(
            "settings-forms/$name", "settings", vs, detail = "security", auth = AuthState.Ready, session = true,
            onScreenTag = SecurityTags.ROOT, serverUrl = "https://coach.example.org",
            routes = mapOf("/api/auth/session" to session, "/api/admin/security" to ok),
        )
        check(listOf(security("security-ok", tall), security("security-ok-ax5", ax5)).flatten())
    }

    /** ADR 0046 section 5: Beheer on the settings page with the Veiligheid row and its value (Actie nodig on an http address, In orde on https), default size and AX5. */
    @Test
    fun `Beheer renders the Veiligheid row with its value`() {
        val ok = """{"loginRole":{"state":"OK"},"backup":{"state":"OK","lastAt":"2026-12-14T02:15:04Z"},"secondFactor":{"state":"NOT_AVAILABLE","admins":2},"version":"0.1.0 461a6a8"}"""
        val act = """{"loginRole":{"state":"OK"},"backup":{"state":"ACT","lastAt":"2026-12-14T02:15:04Z"},"secondFactor":{"state":"NOT_AVAILABLE","admins":2},"version":"0.1.0 461a6a8"}"""
        val ax5 = listOf(Variant("iphone-ax5", 393, 6400, ax5 = true))
        val def = listOf(Variant("iphone-light", 393, 1800), Variant("iphone-dark", 393, 1800, dark = true))
        fun root(name: String, vs: List<Variant>, body: String, url: String?) = Snapshots.render(
            "settings-forms/$name", "settings", vs, auth = AuthState.Ready, session = true, serverUrl = url,
            routes = mapOf("/api/auth/session" to session, "/api/admin/security" to body),
        )
        check(
            listOf(
                root("beheer-act", def, act, null), root("beheer-ok", def, ok, "https://coach.example.org"), root("beheer-act-ax5", ax5, act, null),
            ).flatten(),
        )
    }

    /**
     * Rows (every second one) above the tab bar, right of any sidebar, that hold a pixel other than the page background.
     * A page that failed to load shows only the bars and has none: a file size cannot tell (the bars alone are > 5 kB).
     */
    private fun contentRows(file: File): Int {
        val img = javax.imageio.ImageIO.read(file)
        val bg = img.getRGB(img.width - 3, img.height / 3)
        var rows = 0
        for (y in 0 until (img.height * 0.85).toInt() step 2) {
            for (x in (img.width * 0.4).toInt() until img.width - 4 step 3) if (img.getRGB(x, y) != bg) { rows++; break }
        }
        return rows
    }

    private fun check(files: List<File>) {
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.filter { it.length() <= 5_000 }.map { "${it.parentFile.name}/${it.name}" }}")
        val blank = files.filter { contentRows(it) < 30 }
        assertTrue(blank.isEmpty(), "near-blank snapshots (the page did not load): ${blank.map { "${it.parentFile.name}/${it.name}" }}")
    }
}

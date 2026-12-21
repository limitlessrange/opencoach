package dev.opencoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The product images of the public site (`site/`, ADR 0044 amendment 2026-12-15): Vandaag, Coach and Week on an iPhone, light
 * and dark, Dutch and English. Synthetic fixtures only (ADR 0006), never a live server:
 * `./gradlew :mobile-ui:snapshots --tests '*SiteShots*'`; PNGs in ui/build/snapshots/site/<screen>-<lang>/{light,dark}.png.
 * `site/README.md` says how they become `site/assets/shots/`.
 *
 * The height is an iPhone's 852 pt minus the status bar (59) and the home indicator (21), which the site draws in CSS.
 */
class SiteShotsSnapshotTest {
    private val phone = listOf(Variant("light", 393, 772), Variant("dark", 393, 772, dark = true))
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")

    /** A short chat, so the coach's whole proposal card is in view above the composer. */
    private fun messages(question: String, answer: String, today: String) = """
        { "messages": [
            { "id": 3, "role": "USER", "text": "$question", "createdAt": "2026-11-30T20:10:00Z", "proposalIds": [] },
            { "id": 4, "role": "COACH", "text": "$answer", "createdAt": "2026-11-30T20:10:20Z", "proposalIds": [] },
            { "id": 5, "role": "COACH", "text": "$today", "createdAt": "2026-12-01T06:40:10Z", "proposalIds": [7] }
          ], "hasMore": false }
    """.trimIndent()

    private val dutch = mapOf(
        "/api/coach/messages" to messages(
            "Kan kracht van woensdag naar de avond?",
            "Woensdagavond ben je tot 20:00 bezet. Zal ik 20:30 voorstellen?",
            "Je had vanochtend weinig energie. Daarom een rustiger basketbaltraining.",
        ),
    )

    /** The words a person or the coach wrote in the week fixture, in English (the app's own words follow `lang`). */
    private val weekWords = listOf(
        "Twee keer kracht, basketbal op dinsdag, vrijdag rustig." to "Strength twice, basketball on Tuesday, an easy Friday.",
        "Je gaf vandaag aan weinig energie te hebben. Een gewone training houdt je op koers." to "You said you are low on energy today. A normal session keeps you on track.",
        "Je vaste training. Je herstel was gisteren goed." to "Your regular session. Your recovery was good yesterday.",
        "Een gewone krachtdag, ruim voor je werk." to "A normal strength day, well before work.",
        "Kracht bovenlichaam" to "Upper body strength",
        "Kracht onderlichaam" to "Lower body strength",
        "Pasta met spinazie" to "Pasta with spinach",
        "Kip uit de oven" to "Oven-baked chicken",
        "\"Basketbal\"" to "\"Basketball\"",
    )
    private val english = mapOf(
        "/api/coach/messages" to messages(
            "Can Wednesday's strength move to the evening?",
            "You are busy until 20:00 on Wednesday. Shall I suggest 20:30?",
            "You were low on energy this morning. So here is a lighter basketball session.",
        ),
        "/api/week" to weekWords.fold(File(fixtures, "plan-week-accepted.json").readText()) { json, (nl, en) ->
            check(nl in json) { "plan-week-accepted.json no longer says $nl" }
            json.replace(nl, en)
        },
    )

    private fun shoot(screen: String, status: String = "adr-t4-morning-healing") {
        // Snapshots can photograph a live server; these images are published, so never here.
        check(System.getProperty("gc.server").isNullOrBlank()) { "the site's images come from the fixtures only: run without -Dgc.server" }
        for ((lang, routes) in listOf("nl" to dutch, "en" to english)) {
            val files = Snapshots.render("site/$screen-$lang", screen, phone, status = status, lang = lang, routes = routes)
            assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
        }
    }

    /** `status-good`: the "Goed om te gaan" hero, the volt state the site leads with. */
    @Test fun `vandaag in Dutch and English`() = shoot("today", status = "status-good")
    @Test fun `coach in Dutch and English`() = shoot("coach")
    @Test fun `week in Dutch and English`() = shoot("week")
}

package dev.opencoach.mobile.ui.snapshot

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0027 §6: Vandaag with the coach's note above the verdict (READY, the contract's morning example): iPhone light and dark, English,
 * iPad, the longest note (320 characters) and AX5. The JVM renders the Compose chrome; synthetic data only.
 * Run with `./gradlew :mobile-ui:snapshots --tests '*CoachNoteSnapshot*'`; PNGs in ui/build/snapshots/coach-note/<state>/.
 */
class CoachNoteSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val ready = File(fixtures, "adr27-coach-note-ready.json").readText()
    private val readyEn = ready.replace(
        "Je herstel is goed en vanavond staat basketbal op het plan. Eet rond de middag wat extra koolhydraten, dan heb je er energie voor.",
        "Your recovery is good and basketball is on tonight's plan. Eat some extra carbohydrates around noon, so you have the energy for it.",
    )
    private val longest = ready.replace(
        "Je herstel is goed en vanavond staat basketbal op het plan. Eet rond de middag wat extra koolhydraten, dan heb je er energie voor.",
        "Je herstel is goed en je hartslag in rust ligt onder je gemiddelde, dus vandaag kan het gewoon doorgaan. Vanavond staat basketbal op het plan: eet rond de middag wat extra koolhydraten en drink ruim voordat je gaat. Let op je linkerkuit, die was gisteren nog wat stug en je bouwt het beste rustig op.",
    )

    private fun check(files: List<File>) = assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.parentFile.name}/${it.name}=${it.length()}" }}")

    private fun shoot(state: String, note: String, lang: String, variants: List<Variant>) =
        check(Snapshots.render("coach-note/$state", "today", variants, status = "status", lang = lang, routes = mapOf("/api/coach/note" to note)))

    @Test
    fun `Vandaag with the note in light and dark`() = shoot("nl", ready, "nl", listOf(Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true)))

    @Test
    fun `Vandaag with the note in English`() = shoot("en", readyEn, "en", listOf(Variant("iphone-light", 393, 1100)))

    @Test
    fun `Vandaag with the note on iPad`() = shoot("ipad", ready, "nl", listOf(Variant("ipad-light", 1180, 820)))

    /** N8: the note asks how a workout went; the two answers stand under it, stacked at AX5. */
    private val asks = File(fixtures, "adr27-coach-note-feel-ask.json").readText()

    @Test
    fun `Vandaag with a note that asks how the workout went`() = shoot(
        "feel-ask", asks, "nl",
        listOf(
            Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true), Variant("iphone-small", 320, 1400),
            Variant("ipad-light", 1180, 820), Variant("iphone-long-ax5", 393, 5200, ax5 = true),
        ),
    )

    @Test
    fun `Vandaag after the answer, and after a save that failed`() {
        val id = 99002077900L
        val path = "/api/workouts/$id/feel"
        for ((state, answer) in listOf("feel-saved" to """{"feel":"HARD","updatedAt":"2026-12-01T09:00:00Z"}""", "feel-not-saved" to "500 {\"code\":\"BOOM\"}")) {
            check(
                Snapshots.render(
                    "coach-note/$state", "today", listOf(Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true), Variant("iphone-long-ax3", 393, 3400, ax3 = true), Variant("iphone-long-ax5", 393, 5200, ax5 = true)),
                    status = "status", lang = "nl", routes = mapOf("/api/coach/note" to asks, "PUT $path" to answer),
                    // The tap comes after the note is read: a note that is read later and still asks would bring the buttons back.
                    ready = { h ->
                        val today = h.stores.today
                        val answer = today.noteFeel.answers.value[id]
                        val note = today.note.state.value
                        if (answer == null && note is dev.opencoach.mobile.state.LoadState.Data && !note.refreshing) today.noteFeel.save(id, dev.opencoach.mobile.api.Feel.HARD)
                        answer != null && answer.saving == null
                    },
                    onScreenTag = if (state == "feel-saved") "today.note.saved" else "today.note.notSaved",
                ),
            )
        }
    }

    @Test
    fun `Vandaag with the longest note`() = shoot("longest", longest, "nl", listOf(Variant("iphone-light", 393, 1200), Variant("iphone-long-ax5", 393, 5200, ax5 = true)))
}

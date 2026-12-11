package dev.garmincoach.core.coach

import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** ADR 0025 A10.6 (a): the server copies of the check-in and body-log words equal the ADR table, key for key and word for word. */
class CheckinWordsTest {
    private val adr: Path = listOf("../../docs/adr/0025-coach-as-hub.md", "docs/adr/0025-coach-as-hub.md").map(Path::of).first(Files::exists)

    /** The `checkin.*` and `body.*` rows of the ADR: key -> (NL, EN). */
    private fun table(): Map<String, Pair<String, String>> = Files.readAllLines(adr)
        .filter { it.startsWith("| checkin.") || it.startsWith("| body.") }
        .associate { line ->
            val cells = line.trim().removePrefix("|").removeSuffix("|").split(" | ").map { it.trim() }
            assertThat(cells).describedAs(line).hasSize(3)
            cells[0] to (cells[1] to cells[2])
        }

    @Test
    fun `the energy, answer, kind and severity words equal the ADR table of A10 6, NL and EN`() {
        val adrTable = table()
        val server = buildMap {
            CheckinWords.ENERGY.forEachIndexed { i, e -> put("checkin.energy.${i + 1}", e.nl to e.en) }
            CheckinWords.ANSWER.forEach { (k, e) -> put("checkin.answer.${k.name}", e.nl to e.en) }
            CheckinWords.KIND.forEach { (k, e) -> put("body.kind.${k.name}", e.nl to e.en) }
            CheckinWords.SEVERITY.forEach { (k, e) -> put("body.severity.${k.name}", e.nl to e.en) }
        }

        assertThat(adrTable).describedAs("the table was found and parsed").hasSize(15)
        assertThat(server).isEqualTo(adrTable)
        assertThat(CheckinWords.ANSWER.keys).containsExactlyInAnyOrder(*BodyAnswer.entries.toTypedArray())
        assertThat(CheckinWords.KIND.keys).containsExactlyInAnyOrder(*BodyKind.entries.toTypedArray())
        assertThat(CheckinWords.SEVERITY.keys).containsExactlyInAnyOrder(*BodySeverity.entries.toTypedArray())
    }

    @Test
    fun `a part with its side is worded like the clients' sideName`() {
        assertThat(CheckinWords.part(BodyPart.KNEE_LEFT, "nl")).isEqualTo("Linkerknie")
        assertThat(CheckinWords.part(BodyPart.FRONT_DELTOID_RIGHT, "nl")).isEqualTo("Rechter voorste schouder")
        assertThat(CheckinWords.part(BodyPart.IT_BAND_LEFT, "nl")).isEqualTo("Linker IT-band")
        assertThat(CheckinWords.part(BodyPart.KNEE_LEFT, "en")).isEqualTo("Left knee")
        assertThat(CheckinWords.part(BodyPart.HAMSTRING_OUTER_RIGHT, "en")).isEqualTo("Right outer hamstring")
        assertThat(CheckinWords.part(BodyPart.LOWER_BACK, "nl")).isEqualTo("Onderrug")
        assertThat(CheckinWords.part(BodyPart.ABS, "en")).isEqualTo("Abs")
    }
}

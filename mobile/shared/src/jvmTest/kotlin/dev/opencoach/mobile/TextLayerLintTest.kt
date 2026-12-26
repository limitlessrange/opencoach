package dev.opencoach.mobile

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #77 (ADR 0048, p1-app-rulings bundle H): every screen draws its text through the app's own `Text` (ui/components/Text.kt),
 * which keeps a word at large text from being cut without a sign and glues a trailing sign to the word before it. A file that
 * imports or calls Material's `Text` would skip that layer, so no file under `ui/src/commonMain` names it but the layer itself.
 */
class TextLayerLintTest {
    private val ui = File("../ui/src/commonMain").canonicalFile
    private val layer = "components/Text.kt"

    private fun sources(): List<File> = ui.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `no screen or component outside the text layer uses the Material Text`() {
        val files = sources()
        assertTrue(files.any { it.path.endsWith(layer) } && files.size > 100, "the scan reaches the layer and the screens (${files.size} files from $ui)")
        val found = files.filterNot { it.path.endsWith(layer) }.flatMap { f ->
            f.readLines().withIndex()
                .filter { (_, line) -> Regex("""androidx\.compose\.material3\.Text\b""").containsMatchIn(line) }
                .map { (i, _) -> "${f.relativeTo(ui)}:${i + 1}" }
        }
        assertTrue(found.isEmpty(), "import dev.opencoach.mobile.ui.components.Text instead: $found")
    }
}

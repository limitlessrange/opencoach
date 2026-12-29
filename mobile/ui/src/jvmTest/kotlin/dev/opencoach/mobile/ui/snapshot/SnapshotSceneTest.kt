package dev.opencoach.mobile.ui.snapshot

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.screens.plan.PINNED_BAR_TAG
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The tooling of the pictures itself (#331, #158): these run in `jvmTest`, unlike the pictures. */
class SnapshotSceneTest {
    private fun frames(scene: SnapshotScene, n: Int = 5) = repeat(n) { scene.render(it * 50_000_000L); Thread.sleep(20) }

    @Test
    fun `a coroutine of the scene that throws fails the run`() {
        val scene = SnapshotScene(100, 100, Density(1f)) { LaunchedEffect(Unit) { error("boom in an effect") } }
        try {
            val e = assertFailsWith<AssertionError> { frames(scene) }
            assertTrue("boom in an effect" in e.message.orEmpty(), e.message)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `work woken from another thread runs on the thread that draws`() {
        val answer = CompletableDeferred<Unit>()
        var ran: Thread? = null
        val scene = SnapshotScene(100, 100, Density(1f)) { LaunchedEffect(Unit) { answer.await(); ran = Thread.currentThread() } }
        try {
            frames(scene, 2)
            thread { answer.complete(Unit) }.join()
            assertEquals(null, ran, "nothing runs inside the call that woke it")
            frames(scene, 2)
            assertEquals(Thread.currentThread(), ran)
        } finally {
            scene.close()
        }
    }

    private fun overlapsOf(content: @androidx.compose.runtime.Composable () -> Unit): List<String> {
        val scene = SnapshotScene(600, 600, Density(2f), content)
        try {
            frames(scene, 3)
            return Snapshots.textOverlaps(scene)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `two texts drawn on top of each other are found`() {
        val found = overlapsOf { Box(Modifier.fillMaxSize()) { BasicText("Onder elkaar"); BasicText("Boven elkaar") } }
        assertTrue(found.single().contains("Onder elkaar"), found.toString())
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun `a page's text under a pinned bar is left out, an overlap inside the bar or above it is not`() {
        fun page(pinned: Modifier, inBar: Boolean = false, above: Boolean = false, top: Boolean = false) = overlapsOf {
            Box(Modifier.fillMaxSize()) {
                BasicText("Van de pagina", Modifier.offset(y = if (top) 10.dp else 260.dp))
                if (above) Box { BasicText("Los een"); BasicText("Los twee") }
                Column(Modifier.align(if (top) Alignment.TopStart else Alignment.BottomStart).fillMaxWidth().height(60.dp).then(pinned)) {
                    Box(Modifier.offset(y = if (top) 10.dp else 20.dp)) {
                        BasicText("Van de balk")
                        if (inBar) BasicText("Ook balk")
                    }
                }
            }
        }
        val tagged = Modifier.testTag(PINNED_BAR_TAG)
        assertEquals(1, page(Modifier).size, "without the tag the two are an overlap: the page is under the bar")
        assertEquals(emptyList(), page(tagged))
        assertEquals(emptyList(), page(tagged, top = true))
        val inside = page(tagged, inBar = true)
        assertTrue(inside.single().let { "Van de balk" in it && "Ook balk" in it }, inside.toString())
        val free = page(tagged, above = true)
        assertTrue(free.single().let { "Los een" in it && "Los twee" in it }, free.toString())
    }

    @Test
    fun `the first draw into a folder empties it of old pictures, a second leaves the new ones`() {
        val dir = File(System.getProperty("java.io.tmpdir"), "gc-fresh-${System.nanoTime()}").apply { mkdirs() }
        try {
            val old = File(dir, "iphone.png").apply { writeText("old") }
            val list = File(dir, "iphone.overlaps.txt").apply { writeText("old") }
            val other = File(dir, "notes.md").apply { writeText("kept") }
            Snapshots.fresh(dir)
            assertFalse(old.exists() || list.exists())
            assertTrue(other.exists())
            val drawn = File(dir, "iphone.png").apply { writeText("new") }
            Snapshots.fresh(dir)
            assertTrue(drawn.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}

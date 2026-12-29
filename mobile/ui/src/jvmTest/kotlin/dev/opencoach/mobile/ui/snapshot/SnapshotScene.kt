package dev.opencoach.mobile.ui.snapshot

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import org.jetbrains.skia.Image
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext

/**
 * The [ImageComposeScene] of the pictures (#331). Its default dispatcher, Unconfined, runs a coroutine inside whatever woke it: inside a layout pass
 * (the chat's scroll to its end then asked for a layout during a layout, and the list was never composed again) or on the thread of the answer that
 * arrived (a second thread composing while this one draws). Here the scene's work waits in a queue that the test's own thread empties between two
 * frames, as the main thread of the app does. A coroutine of the scene that throws fails the next [render] instead of only printing to stderr.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal class SnapshotScene(width: Int, height: Int, density: Density, content: @Composable () -> Unit) {
    private val queue = ConcurrentLinkedQueue<Runnable>()
    private val failures = ConcurrentLinkedQueue<Throwable>()
    private val dispatcher = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue += block
        }
    }
    private val scene = ImageComposeScene(width, height, density, coroutineContext = dispatcher + CoroutineExceptionHandler { _, e -> failures += e }, content = content)

    val semanticsOwners get() = scene.semanticsOwners

    fun sendKeyEvent(event: KeyEvent): Boolean = scene.sendKeyEvent(event)

    /** Runs the waiting work, then draws one frame. */
    fun render(nanoTime: Long = 0): Image {
        runPending()
        val image = scene.render(nanoTime)
        failIfThrown()
        return image
    }

    fun close() {
        scene.close()
        runPending()
    }

    fun failIfThrown() {
        failures.peek()?.let { throw AssertionError("a coroutine of the scene threw: $it", it) }
    }

    /** What is waiting, and what that adds, up to a bound: a coroutine that yields for ever must not keep the frame from being drawn. */
    private fun runPending() {
        repeat(MAX_PER_FRAME) { (queue.poll() ?: return).run() }
    }

    private companion object {
        const val MAX_PER_FRAME = 10_000
    }
}

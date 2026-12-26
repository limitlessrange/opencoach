package dev.opencoach.core.chat

import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** ADR 0048 R6: the places of the turns under way, counted together with the stored messages. */
class TurnsUnderWayTest {
    private val me = UserId(1)
    private val other = UserId(2)

    @Test
    fun `places are given while stored plus under way is below the limit, and the count of stored is read when asked`() {
        val turns = TurnsUnderWay()
        var stored = 1
        val a = turns.take(me, 3) { stored }
        val b = turns.take(me, 3) { stored }

        assertThat(a).isNotNull()
        assertThat(b).isNotNull()
        assertThat(turns.take(me, 3) { stored }).describedAs("1 stored + 2 under way").isNull()

        stored = 0
        assertThat(turns.take(me, 3) { stored }).describedAs("the count is read again each time").isNotNull()
    }

    @Test
    fun `a closed place is free again, and closing it twice frees one`() {
        val turns = TurnsUnderWay()
        val first = checkNotNull(turns.take(me, 2) { 0 })
        val second = checkNotNull(turns.take(me, 2) { 0 })
        assertThat(turns.take(me, 2) { 0 }).isNull()

        first.close()
        first.close()

        assertThat(turns.take(me, 2) { 0 }).describedAs("one place back, not two").isNotNull()
        assertThat(turns.take(me, 2) { 0 }).isNull()
        second.close()
    }

    @Test
    fun `a slow count of one person holds up nobody else`() {
        val turns = TurnsUnderWay()
        val counting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val slow = pool.submit<TurnsUnderWay.Place?> { turns.take(me, 5) { counting.countDown(); release.await(20, TimeUnit.SECONDS); 0 } }
            assertThat(counting.await(20, TimeUnit.SECONDS)).describedAs("the slow count is under way").isTrue()

            val fast = pool.submit<TurnsUnderWay.Place?> { turns.take(other, 5) { 0 } }
            assertThat(fast.get(5, TimeUnit.SECONDS)).describedAs("another person's turn starts meanwhile").isNotNull()

            release.countDown()
            assertThat(slow.get(20, TimeUnit.SECONDS)).isNotNull()
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test
    fun `the places of one person are not those of another`() {
        val turns = TurnsUnderWay()
        checkNotNull(turns.take(me, 1) { 0 })

        assertThat(turns.take(me, 1) { 0 }).isNull()
        assertThat(turns.take(other, 1) { 0 }).isNotNull()
    }
}

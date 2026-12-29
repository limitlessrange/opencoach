package dev.opencoach.core.journal

import java.time.Duration
import java.time.Instant

/**
 * ADR 0034 section 20.6: when a diary moment and an Energie question are **the same moment**. It lives here, in `core/journal`, because the diary's
 * list uses it too and `core/journal` may not import `core/energy` (energy imports journal).
 */
object SameMoment {
    /**
     * True when at least half of the diary moment, by its own times, lies inside the question (both ends included). A diary moment without a length is
     * inside when its instant lies inside the question. Times only: nothing else of either side is read.
     */
    fun of(diaryStart: Instant, diaryEnd: Instant, questionStart: Instant, questionEnd: Instant): Boolean {
        val length = Duration.between(diaryStart, diaryEnd)
        if (length.isNegative || length.isZero) return !diaryStart.isBefore(questionStart) && !diaryStart.isAfter(questionEnd)
        val from = maxOf(diaryStart, questionStart)
        val to = minOf(diaryEnd, questionEnd)
        if (to.isBefore(from)) return false
        return Duration.between(from, to).toMillis() * 2 >= length.toMillis()
    }
}

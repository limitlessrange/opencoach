package dev.opencoach.core.energy

import dev.opencoach.core.energy.port.EnergyQuestionRepository
import dev.opencoach.core.model.UserId
import dev.opencoach.core.shared.TransactionRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * ADR 0034 section 20.5: "niets bijzonders" for a question, and taking that back. Under the Energie write lock, then the consent (409). An unknown question,
 * another person's, one that is too old or one with another status changes nothing and is no error. An activity that answers a question is an ordinary
 * moment: [EnergyMomentService]. Acts as the user it is given (RLS). Nothing here logs a value (section 2.4).
 */
class EnergyQuestionService(
    private val settings: EnergySettingsService,
    private val questions: EnergyQuestionRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /** Only an OPEN question of today or yesterday becomes NOTHING. */
    fun nothing(userId: UserId, id: UUID) = change(userId, id, NOTHING_DAYS) { stored, now ->
        if (stored.question.status == QuestionStatus.OPEN) questions.setStatus(userId, id, QuestionStatus.NOTHING, now, now)
    }

    /** Forgets that somebody said "nothing" (up to two days ago) and reopens the question only when it is NOTHING: the activity of another device stays its answer. */
    fun undoNothing(userId: UserId, id: UUID) = change(userId, id, EnergyLogRules.LATE_ANSWER_DAYS) { stored, now ->
        if (stored.nothingAt != null) {
            val status = if (stored.question.status == QuestionStatus.NOTHING) QuestionStatus.OPEN else stored.question.status
            questions.setStatus(userId, id, status, null, now)
        }
    }

    private fun change(userId: UserId, id: UUID, daysBack: Long, apply: (AnsweredQuestion, Instant) -> Unit) = transactions.run {
        questions.lockWrites(userId)
        settings.requireConsent(userId)
        val now = clock.instant()
        val stored = questions.find(userId, id)
        if (stored != null && !stored.question.date.isBefore(LocalDate.ofInstant(now, zone).minusDays(daysBack))) apply(stored, now)
    }

    private companion object {
        const val NOTHING_DAYS = 1L
    }
}

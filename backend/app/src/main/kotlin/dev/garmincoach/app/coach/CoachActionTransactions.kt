package dev.garmincoach.app.coach

import dev.garmincoach.core.coach.ActionOutcome
import dev.garmincoach.core.coach.CoachActionService
import dev.garmincoach.core.model.UserId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * ADR 0025 section 2: a tap runs in ONE transaction that starts with the row lock of the card, so a second tap waits and
 * finds it closed, and a FOOD_LOG card writes all its entries or none. The outcome is returned, never thrown, so that a FAILED
 * card is committed (nothing else changed then).
 */
@Service
class CoachActionTransactions(private val service: CoachActionService) {
    @Transactional
    fun accept(userId: UserId, id: Long): ActionOutcome = service.accept(userId, id)

    @Transactional
    fun dismiss(userId: UserId, id: Long): ActionOutcome = service.dismiss(userId, id)
}

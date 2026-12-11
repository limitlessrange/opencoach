package dev.garmincoach.app.food

import dev.garmincoach.core.food.FoodEntry
import dev.garmincoach.core.food.FoodService
import dev.garmincoach.core.food.FoodSlot
import dev.garmincoach.core.model.UserId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate

/** ADR 0022 F20.1: the copy of a meal is ONE transaction, so it writes all its entries or none (an exception rolls it back). */
@Service
class FoodCopyTransactions(private val food: FoodService) {
    @Transactional
    fun copy(userId: UserId, date: LocalDate, from: LocalDate, slot: FoodSlot): List<FoodEntry> = food.copySlot(userId, date, from, slot)
}

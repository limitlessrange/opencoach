package dev.garmincoach.app.food

import dev.garmincoach.core.food.EntryCommand
import dev.garmincoach.core.food.FoodEntry
import dev.garmincoach.core.food.FoodService
import dev.garmincoach.core.model.UserId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** ADR 0022 F21.1: a fixed meal logs one entry per item in ONE transaction, so it writes all its entries or none (an exception rolls it back). */
@Service
class FoodAddTransactions(private val food: FoodService) {
    @Transactional
    fun add(userId: UserId, command: EntryCommand): List<FoodEntry> = food.addAll(userId, command)
}

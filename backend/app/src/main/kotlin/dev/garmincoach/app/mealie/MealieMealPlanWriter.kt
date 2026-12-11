package dev.garmincoach.app.mealie

import dev.garmincoach.app.integrations.IntegrationsService
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.MealPlanWriter
import dev.garmincoach.core.port.MealSlot
import dev.garmincoach.core.port.MealieWriteException
import java.time.LocalDate

/** The [MealPlanWriter] of ADR 0021 section 6.3, for the user's own Mealie (address and token of that user only). */
class MealieMealPlanWriter(private val integrations: IntegrationsService, private val client: MealieClient) : MealPlanWriter {

    override fun createEntry(userId: UserId, date: LocalDate, slot: MealSlot, recipeId: String): String {
        val (base, token) = credentials(userId)
        return client.createEntry(base, token, date, slot, recipeId)
    }

    override fun deleteEntry(userId: UserId, entryId: String) {
        val (base, token) = credentials(userId)
        client.deleteEntry(base, token, entryId)
    }

    private fun credentials(userId: UserId) =
        integrations.mealieCredentials(userId) ?: throw MealieWriteException(MealieWriteException.Reason.NOT_CONFIGURED)
}

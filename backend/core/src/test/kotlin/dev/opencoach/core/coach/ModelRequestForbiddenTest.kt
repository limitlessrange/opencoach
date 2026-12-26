package dev.opencoach.core.coach

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** ADR 0048 R4: the one list keeps every word the four privacy tests forbade before it, and has no word twice or blank. */
class ModelRequestForbiddenTest {
    @Test
    fun `the list holds every word the four tests had in their own lists`() {
        val hubToolsTest = listOf(
            "\"typeKey\"", "\"trainingLoad\"", "\"activityId\"", "summary_raw", "first_synced_at", "firstSyncedAt", "garminOnlyField", "alcohol_g", "alcohol_per_100",
            "heightCm", "birthYear", "height_cm", "birth_year", "body_profile", "\"sex\"", "\"activity\"",
            "87.3", "286.45", "86.9", "85.7", "84.6", "Geheime-Duinloop-Q7", "Verborgen-Bospad-K3", "Te-Lange-Titel-Z9", "Rustdag-Titel-M4", "Nul-Minuten-W2", "Onbekend-Id-P8", "Lijst-Titel-J5",
        )
        val dataMinimisation = listOf("\"typeKey\"", "\"trainingLoad\"", "\"activityId\"", "summary_raw", "first_synced_at", "firstSyncedAt", "garminOnlyField", "alcohol_g", "alcohol_per_100")
        val bodyDataPrivacy = listOf("heightCm", "birthYear", "height_cm", "birth_year", "body_profile", "\"sex\"", "\"activity\"")
        val manualEntriesValues = listOf("87.3", "286.45", "86.9", "85.7", "84.6")
        val manualEntriesTitles = listOf("Geheime-Duinloop-Q7", "Verborgen-Bospad-K3", "Te-Lange-Titel-Z9", "Rustdag-Titel-M4", "Nul-Minuten-W2", "Onbekend-Id-P8", "Lijst-Titel-J5")

        assertThat(ModelRequestForbidden.ALL).containsAll(hubToolsTest)
        assertThat(ModelRequestForbidden.FIELD_NAMES).containsAll(dataMinimisation)
        assertThat(ModelRequestForbidden.BODY_FIELDS).containsAll(bodyDataPrivacy)
        assertThat(ModelRequestForbidden.MANUAL_WEIGHTS).containsAll(manualEntriesValues)
        assertThat(ModelRequestForbidden.MANUAL_TITLES).containsAll(manualEntriesTitles)
    }

    @Test
    fun `no word is blank or listed twice`() {
        assertThat(ModelRequestForbidden.ALL).doesNotHaveDuplicates().allSatisfy { assertThat(it).isNotBlank() }
    }
}

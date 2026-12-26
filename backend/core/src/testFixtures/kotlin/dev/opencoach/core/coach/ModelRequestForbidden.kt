package dev.opencoach.core.coach

/**
 * ADR 0048 R4: the field names and values that may be in no model request, in one list. `HubToolsTest` (core) and the privacy end-to-end tests
 * of `app` (`DataMinimisationEndToEndTest`, `BodyDataPrivacyEndToEndTest`, `ManualEntriesLogPrivacyEndToEndTest`) read it; each of those keeps its own
 * sentinels (the values it plants itself) locally. A word added here is checked everywhere at once; a word is never removed to make a test pass.
 *
 * The values are the ones `ManualEntriesLogPrivacyEndToEndTest` sends as a manual weigh-in and a manual workout title: it sends exactly these words.
 */
object ModelRequestForbidden {
    /** Raw Garmin and alcohol field names (ADR 0022 section 0, ADR 0037): keys of stored rows, never in a model request. */
    val GARMIN_AND_ALCOHOL_FIELDS: List<String> = listOf(
        "\"typeKey\"", "\"trainingLoad\"", "\"activityId\"", "summary_raw", "first_synced_at", "firstSyncedAt", "garminOnlyField", "alcohol_g", "alcohol_per_100",
    )

    /** The body profile (ADR 0033 section 7): the model gets no body field at all. */
    val BODY_FIELDS: List<String> = listOf("heightCm", "birthYear", "height_cm", "birth_year", "body_profile", "\"sex\"", "\"activity\"")

    /** Every field name. */
    val FIELD_NAMES: List<String> = GARMIN_AND_ALCOHOL_FIELDS + BODY_FIELDS

    /** The kg of the manual weigh-ins the end-to-end test saves and refuses. */
    val MANUAL_WEIGHTS: List<String> = listOf("87.3", "286.45", "86.9", "85.7", "84.6")

    /** The titles of the manual workouts the end-to-end test creates, edits and refuses. */
    val MANUAL_TITLES: List<String> = listOf(
        "Geheime-Duinloop-Q7", "Verborgen-Bospad-K3", "Te-Lange-Titel-Z9", "Rustdag-Titel-M4", "Nul-Minuten-W2", "Onbekend-Id-P8", "Lijst-Titel-J5",
    )

    /** Field names and values together. */
    val ALL: List<String> = FIELD_NAMES + MANUAL_WEIGHTS + MANUAL_TITLES
}

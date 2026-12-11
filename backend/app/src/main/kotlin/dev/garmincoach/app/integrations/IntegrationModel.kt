package dev.garmincoach.app.integrations

import java.time.Instant

/** `status` of a feed or the Mealie connection (ADR 0021 section 9). */
enum class LinkStatus { OK, PENDING, FAILED }

/** Where a calendar source gets its busy times from (ADR 0023): a secret ICS link, or the phone pushing them. */
enum class FeedKind { ICS, DEVICE }

/**
 * A calendar source as stored: an ICS URL is only in `integration_secret`, behind [secretRef] (null for a DEVICE).
 * [installId] is set for a DEVICE only.
 */
data class FeedRow(
    val id: Long,
    val label: String,
    val secretRef: String?,
    val status: LinkStatus,
    val errorCode: String?,
    /** The last SUCCESSFUL fetch (ICS) or the last push (DEVICE). */
    val lastFetchedAt: Instant?,
    val kind: FeedKind = FeedKind.ICS,
    val installId: java.util.UUID? = null,
)

/** The Mealie connection as stored: [baseUrl] is not a secret, the token is behind [secretRef]. */
data class MealieRow(
    val baseUrl: String,
    val secretRef: String,
    val status: LinkStatus,
    val recipeCount: Int?,
    val lastFetchedAt: Instant?,
    val errorCode: String?,
)

/** One fetched recipe with the untouched JSON of its list entry. */
data class RecipeRow(
    val recipeId: String,
    val slug: String?,
    val name: String,
    val tags: List<String>,
    val kcalPerServing: Double?,
    val rawJson: String,
    val proteinPerServingG: Double? = null,
    val carbsPerServingG: Double? = null,
    val fatPerServingG: Double? = null,
)

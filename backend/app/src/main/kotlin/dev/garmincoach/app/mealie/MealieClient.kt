package dev.garmincoach.app.mealie

import dev.garmincoach.app.integrations.HttpReply
import dev.garmincoach.app.integrations.OutboundException
import dev.garmincoach.app.integrations.OutboundHttp
import dev.garmincoach.app.integrations.RecipeRow
import dev.garmincoach.core.port.MealSlot
import dev.garmincoach.core.port.MealieWriteException
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.LocalDate

/** The result of checking the token with `GET /api/users/self`. */
enum class MealieCheck { OK, TOKEN_REJECTED, UNREACHABLE }

/** The result of fetching the recipes: all of them, or a values-free [errorCode] (`UNREACHABLE | TOO_LARGE | HTTP_<status> | NOT_MEALIE`). */
sealed interface RecipesResult {
    data class Fetched(val recipes: List<RecipeRow>) : RecipesResult
    data class Failed(val errorCode: String) : RecipesResult
}

/**
 * The Mealie v2 API (ADR 0021 section 6.3) over [OutboundHttp] and Jackson. The token only ever travels in the
 * `Authorization` header; nothing here puts a URL or a token in an exception or a log line.
 */
class MealieClient(private val http: OutboundHttp, private val mapper: JsonMapper) {

    fun validate(base: URI, token: String): MealieCheck {
        val reply = try {
            http.send("GET", url(base, "/api/users/self"), auth(token))
        } catch (_: OutboundException) {
            return MealieCheck.UNREACHABLE
        }
        return when {
            // Mealie answers its user as a JSON object: an HTML catch-all page with a 200 is not Mealie.
            reply.status in 200..299 -> if (parse(reply)?.isObject == true) MealieCheck.OK else MealieCheck.UNREACHABLE
            reply.status == 401 || reply.status == 403 -> MealieCheck.TOKEN_REJECTED
            else -> MealieCheck.UNREACHABLE // 5xx, a 404 from something that is not Mealie, a redirect
        }
    }

    /** All recipes, `perPage=100` at a time. */
    fun recipes(base: URI, token: String): RecipesResult {
        val all = LinkedHashMap<String, RecipeRow>()
        for (page in 1..MAX_PAGES) {
            val reply = try {
                http.send("GET", url(base, "/api/recipes?page=$page&perPage=$PER_PAGE"), auth(token))
            } catch (e: OutboundException) {
                return RecipesResult.Failed(
                    when (e.kind) {
                        OutboundException.Kind.TOO_LARGE -> "TOO_LARGE"
                        OutboundException.Kind.INTERRUPTED -> INTERRUPTED // not a failure of Mealie: the caller records nothing
                        else -> "UNREACHABLE"
                    },
                )
            }
            if (reply.status !in 200..299) return RecipesResult.Failed("HTTP_${reply.status}")
            val root = parse(reply) ?: return RecipesResult.Failed("NOT_MEALIE")
            val items = root.path("items")
            if (!items.isArray) return RecipesResult.Failed("NOT_MEALIE")
            items.forEach { item -> row(item)?.let { all.putIfAbsent(it.recipeId, it) } }
            val totalPages = root.path("total_pages").takeIf { it.isNumber }?.asInt()
            val last = if (totalPages != null) page >= totalPages else items.size() < PER_PAGE
            if (last || items.size() == 0) return RecipesResult.Fetched(all.values.toList())
        }
        return RecipesResult.Fetched(all.values.toList())
    }

    /**
     * `POST /api/households/mealplans`; returns Mealie's id of the new entry. Known gap: a POST that times out after
     * Mealie already created the entry leaves an entry we have no id for (it cannot be deleted by us), and a retry
     * (ADR 0021 R7) then creates a second one.
     */
    fun createEntry(base: URI, token: String, date: LocalDate, slot: MealSlot, recipeId: String): String {
        val body = mapper.writeValueAsString(mapOf("date" to date.toString(), "entryType" to entryType(slot), "recipeId" to recipeId))
        val reply = write("POST", url(base, "/api/households/mealplans"), token, body)
        val id = parse(reply)?.path("id")?.takeIf { it.isNumber || it.isString }?.asString()?.takeIf { SAFE_ID.matches(it) }
        return id ?: throw MealieWriteException(MealieWriteException.Reason.FAILED)
    }

    /** `DELETE /api/households/mealplans/{id}`. An entry that is already gone (404) is fine. */
    fun deleteEntry(base: URI, token: String, entryId: String) {
        if (!SAFE_ID.matches(entryId)) throw MealieWriteException(MealieWriteException.Reason.FAILED)
        val reply = try {
            http.send("DELETE", url(base, "/api/households/mealplans/$entryId"), auth(token))
        } catch (_: OutboundException) {
            throw MealieWriteException(MealieWriteException.Reason.UNREACHABLE)
        }
        if (reply.status != 404) check(reply)
    }

    private fun write(method: String, uri: URI, token: String, body: String): HttpReply {
        val reply = try {
            http.send(method, uri, auth(token) + ("Content-Type" to "application/json"), body)
        } catch (_: OutboundException) {
            throw MealieWriteException(MealieWriteException.Reason.UNREACHABLE)
        }
        check(reply)
        return reply
    }

    private fun check(reply: HttpReply) {
        when {
            reply.status in 200..299 -> Unit
            reply.status == 401 || reply.status == 403 -> throw MealieWriteException(MealieWriteException.Reason.TOKEN_REJECTED)
            reply.status >= 500 -> throw MealieWriteException(MealieWriteException.Reason.UNREACHABLE)
            else -> throw MealieWriteException(MealieWriteException.Reason.FAILED)
        }
    }

    private fun row(item: JsonNode): RecipeRow? {
        val id = item.path("id").takeIf { it.isString || it.isNumber }?.asString()?.takeIf { it.isNotBlank() } ?: return null
        val name = item.path("name").takeIf { it.isString }?.asString()?.takeIf { it.isNotBlank() } ?: return null
        val tags = item.path("tags").takeIf { it.isArray }?.mapNotNull { it.path("name").takeIf(JsonNode::isString)?.asString() }.orEmpty()
        return RecipeRow(
            recipeId = id,
            slug = item.path("slug").takeIf { it.isString }?.asString(),
            name = name,
            tags = tags,
            kcalPerServing = calories(item.path("nutrition").path("calories")),
            rawJson = mapper.writeValueAsString(item),
            proteinPerServingG = calories(item.path("nutrition").path("proteinContent")),
            carbsPerServingG = calories(item.path("nutrition").path("carbohydrateContent")),
            fatPerServingG = calories(item.path("nutrition").path("fatContent")),
        )
    }

    /**
     * `nutrition.calories` (and, the same way, `proteinContent`, `carbohydrateContent`, `fatContent`) when numeric (a number,
     * or Mealie's usual numeric string); anything else is no number. Range checks are S1's, at the entry.
     */
    private fun calories(node: JsonNode): Double? = when {
        node.isNumber -> node.asDouble()
        node.isString -> node.asString().trim().toDoubleOrNull()
        else -> null
    }?.takeIf { it.isFinite() }

    private fun parse(reply: HttpReply): JsonNode? = try {
        mapper.readTree(reply.body)
    } catch (_: JacksonException) {
        null
    }

    private fun auth(token: String) = mapOf("Authorization" to "Bearer $token", "Accept" to "application/json")

    private fun url(base: URI, path: String): URI = URI.create(base.toString().trimEnd('/') + path)

    private fun entryType(slot: MealSlot) = when (slot) {
        MealSlot.BREAKFAST -> "breakfast"
        MealSlot.LUNCH -> "lunch"
        MealSlot.DINNER -> "dinner"
        MealSlot.SNACK -> "snack"
    }

    companion object {
        /** `RecipesResult.Failed.errorCode` for an interrupted fetch: never stored. */
        const val INTERRUPTED = "INTERRUPTED"
        private const val PER_PAGE = 100
        private const val MAX_PAGES = 100
        private val SAFE_ID = Regex("[A-Za-z0-9_-]{1,64}")
    }
}

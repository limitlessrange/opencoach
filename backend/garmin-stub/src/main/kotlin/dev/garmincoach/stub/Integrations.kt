package dev.garmincoach.stub

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** What the stub's non-Garmin routes answer; [StubServer] turns it into its own reply. */
internal class IntegrationReply(val status: Int, val contentType: String, val body: ByteArray)

/**
 * The stand-ins for the user's Mealie (`/mealie/api/...`) and an ICS calendar feed (`/calendar/{name}.ics`), for the
 * stub stack only (ADR 0021 section 12). They are NOT part of the Garmin contract tests and carry no Garmin data:
 * the Mealie recipes are fixed Dutch dishes, the calendar is a work week relative to "today". Mealie takes any
 * non-empty `Bearer` token; the meal plan is kept in memory (POST adds, DELETE removes).
 */
internal class Integrations(private val zone: ZoneId) {
    private val plan = ConcurrentHashMap<Int, Map<String, Any?>>()
    private val nextId = AtomicInteger(1)

    /** Null when [path] is none of the stub's integration routes. */
    fun handle(method: String, path: String, query: Map<String, String>, authorization: String?, body: ByteArray, now: Instant): IntegrationReply? = when {
        path.startsWith("/mealie/") -> mealie(method, path.removePrefix("/mealie"), query, authorization, body)
        path.startsWith("/calendar/") && path.endsWith(".ics") && path.removePrefix("/calendar/").removeSuffix(".ics").matches(NAME) ->
            if (method == "GET") IntegrationReply(200, "text/calendar; charset=utf-8", calendar(now).toByteArray()) else error(405, "Method not allowed")
        else -> null
    }

    // ------------------------------------------------------------------------------------------------------ Mealie

    private fun mealie(method: String, path: String, query: Map<String, String>, authorization: String?, body: ByteArray): IntegrationReply {
        if (authorization.orEmpty().removePrefix("Bearer ").isBlank() || authorization?.startsWith("Bearer ") != true) return error(401, "Unauthorized")
        return when {
            path == "/api/users/self" && method == "GET" -> ok(mapOf("id" to "11111111-1111-4111-8111-111111111111", "username" to "stub", "admin" to false))
            path == "/api/recipes" && method == "GET" -> recipes(query)
            path == "/api/households/mealplans" && method == "GET" -> ok(mapOf("items" to plan.entries.sortedBy { it.key }.map { it.value }))
            path == "/api/households/mealplans" && method == "POST" -> createEntry(body)
            path.startsWith("/api/households/mealplans/") && method == "DELETE" -> deleteEntry(path.substringAfterLast('/'))
            path in KNOWN_PATHS || path.startsWith("/api/households/mealplans/") -> error(405, "Method not allowed")
            else -> error(404, "Not found")
        }
    }

    private fun recipes(query: Map<String, String>): IntegrationReply {
        val page = query["page"]?.toIntOrNull()?.takeIf { it >= 1 } ?: 1
        val perPage = query["perPage"]?.toIntOrNull()?.takeIf { it in 1..MAX_PER_PAGE } ?: DEFAULT_PER_PAGE
        val items = RECIPES.drop((page - 1) * perPage).take(perPage).map(::recipe)
        return ok(
            mapOf(
                "page" to page, "per_page" to perPage, "total" to RECIPES.size,
                "total_pages" to (RECIPES.size + perPage - 1) / perPage, "items" to items,
            ),
        )
    }

    private fun recipe(r: StubRecipe): Map<String, Any?> = mapOf(
        "id" to r.id,
        "slug" to r.slug,
        "name" to r.name,
        "tags" to r.tags.map { mapOf("name" to it, "slug" to it.lowercase()) },
        // Mealie keeps calories as a string; half of the recipes carry a number, the others none.
        // ADR 0022: the macros come as strings too; 20 % of the energy is protein, 30 % fat, the rest carbohydrate (4/4/9 kcal per g).
        "nutrition" to r.calories?.let { kcal ->
            val protein = Math.round(kcal * 0.2 / 4)
            val fat = Math.round(kcal * 0.3 / 9)
            val carbs = Math.round((kcal - 4 * protein - 9 * fat) / 4.0)
            mapOf("calories" to kcal.toString(), "proteinContent" to protein.toString(), "carbohydrateContent" to carbs.toString(), "fatContent" to fat.toString())
        },
    )

    private fun createEntry(body: ByteArray): IntegrationReply {
        val text = String(body, Charsets.UTF_8)
        fun field(name: String) = Regex("\"$name\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
        val date = field("date")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return error(422, "Invalid date")
        val entryType = field("entryType")?.takeIf { it in ENTRY_TYPES } ?: return error(422, "Invalid entryType")
        val recipeId = field("recipeId")?.takeIf { id -> RECIPES.any { it.id == id } } ?: return error(422, "Unknown recipe")
        val id = nextId.getAndIncrement()
        val entry = mapOf("id" to id, "date" to date.toString(), "entryType" to entryType, "recipeId" to recipeId, "title" to "")
        plan[id] = entry
        return ok(entry)
    }

    private fun deleteEntry(id: String): IntegrationReply {
        val key = id.toIntOrNull() ?: return error(404, "Not found")
        return plan.remove(key)?.let { ok(it) } ?: error(404, "Not found")
    }

    // -------------------------------------------------------------------------------------------------- calendar

    /**
     * A work week (the Monday to Friday of the week of [now], repeating weekly) in the stub's zone: a recurring day
     * with one excluded Wednesday, an appointment in another time zone, a cancelled event, a transparent one and an
     * all-day OPAQUE day. Titles are Dutch and exist only here: GarminCoach never stores them.
     */
    private fun calendar(now: Instant): String {
        val monday = now.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val wednesday = monday.plusDays(2)
        val tuesday = monday.plusDays(1)
        val thursday = monday.plusDays(3)
        val saturday = monday.plusDays(5)
        fun local(date: LocalDate, hour: Int, minute: Int = 0) = date.atTime(hour, minute).format(LOCAL_BASIC)
        val stamp = now.atZone(java.time.ZoneOffset.UTC).format(UTC_BASIC)
        val lines = buildList {
            add("BEGIN:VCALENDAR")
            add("VERSION:2.0")
            add("PRODID:-//GarminCoach//Stub calendar//NL")
            add("CALSCALE:GREGORIAN")
            // Work: Monday to Friday 09:00-17:30 every week, except the Wednesday of the first week (a day off).
            addAll(event("stub-work", stamp, "DTSTART;TZID=${zone.id}:${local(monday, 9)}", "DTEND;TZID=${zone.id}:${local(monday, 17, 30)}", "SUMMARY:Werk",
                "RRULE:FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", "EXDATE;TZID=${zone.id}:${local(wednesday, 9)}", "TRANSP:OPAQUE"))
            // One appointment in another time zone: 15:00-16:00 in New York on Tuesday.
            addAll(event("stub-call-ny", stamp, "DTSTART;TZID=America/New_York:${local(tuesday, 15)}", "DTEND;TZID=America/New_York:${local(tuesday, 16)}",
                "SUMMARY:Overleg met New York"))
            // Cancelled: must not block.
            addAll(event("stub-cancelled", stamp, "DTSTART;TZID=${zone.id}:${local(thursday, 19)}", "DTEND;TZID=${zone.id}:${local(thursday, 20)}",
                "SUMMARY:Afgezegd etentje", "STATUS:CANCELLED"))
            // Transparent ("free"): must not block.
            addAll(event("stub-free", stamp, "DTSTART;TZID=${zone.id}:${local(wednesday, 12)}", "DTEND;TZID=${zone.id}:${local(wednesday, 13)}",
                "SUMMARY:Lunchwandeling", "TRANSP:TRANSPARENT"))
            // An all-day OPAQUE day: blocks the whole day.
            addAll(event("stub-allday", stamp, "DTSTART;VALUE=DATE:${saturday.format(DATE_BASIC)}", "DTEND;VALUE=DATE:${saturday.plusDays(1).format(DATE_BASIC)}",
                "SUMMARY:Verjaardagsfeest", "TRANSP:OPAQUE"))
            // An all-day event without TRANSP: a holiday, must not block.
            addAll(event("stub-holiday", stamp, "DTSTART;VALUE=DATE:${monday.plusDays(6).format(DATE_BASIC)}", "DTEND;VALUE=DATE:${monday.plusDays(7).format(DATE_BASIC)}",
                "SUMMARY:Feestdag"))
            add("END:VCALENDAR")
        }
        return lines.joinToString("\r\n", postfix = "\r\n")
    }

    private fun event(uid: String, stamp: String, vararg properties: String): List<String> =
        listOf("BEGIN:VEVENT", "UID:$uid@stub.garmincoach", "DTSTAMP:$stamp") + properties.toList() + "END:VEVENT"

    // ------------------------------------------------------------------------------------------------------ plumbing

    private fun ok(body: Any) = IntegrationReply(200, JSON, Json.bytes(body))

    private fun error(status: Int, message: String) = IntegrationReply(status, JSON, Json.bytes(mapOf("detail" to message)))

    private class StubRecipe(val name: String, val tags: List<String>, val calories: Int?) {
        val slug: String = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val id: String = java.util.UUID.nameUUIDFromBytes("stub-recipe:$slug".toByteArray()).toString()
    }

    private companion object {
        const val JSON = "application/json"
        const val MAX_PER_PAGE = 100
        const val DEFAULT_PER_PAGE = 50
        val NAME = Regex("[A-Za-z0-9_-]{1,64}")
        val ENTRY_TYPES = setOf("breakfast", "lunch", "dinner", "side", "snack")
        val KNOWN_PATHS = setOf("/api/users/self", "/api/recipes", "/api/households/mealplans")
        val LOCAL_BASIC: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
        val UTC_BASIC: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
        val DATE_BASIC: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")

        /** Twenty Dutch dishes; every other one has a calorie number. */
        val RECIPES: List<StubRecipe> = listOf(
            StubRecipe("Linzensoep", listOf("soep", "vegetarisch"), 320), StubRecipe("Stamppot boerenkool", listOf("stamppot", "winter"), null),
            StubRecipe("Pasta pesto met kip", listOf("pasta", "kip"), 610), StubRecipe("Bruine bonensoep", listOf("soep"), null),
            StubRecipe("Zalm met broccoli en rijst", listOf("vis", "snel"), 540), StubRecipe("Hutspot met rookworst", listOf("stamppot", "winter"), null),
            StubRecipe("Kipcurry met rijst", listOf("kip", "curry"), 650), StubRecipe("Erwtensoep", listOf("soep", "winter"), null),
            StubRecipe("Gado-gado", listOf("vegetarisch", "snel"), 480), StubRecipe("Macaroni met ham en kaas", listOf("pasta"), null),
            StubRecipe("Shakshuka", listOf("vegetarisch", "ei"), 390), StubRecipe("Spaghetti bolognese", listOf("pasta", "gehakt"), null),
            StubRecipe("Roerbak met kip en groenten", listOf("kip", "snel"), 520), StubRecipe("Zuurkool met spekjes", listOf("stamppot", "winter"), null),
            StubRecipe("Pannenkoeken", listOf("zoet"), 430), StubRecipe("Visstoof met aardappelen", listOf("vis"), null),
            StubRecipe("Falafel met hummus", listOf("vegetarisch"), 560), StubRecipe("Boerenomelet", listOf("ei", "snel"), null),
            StubRecipe("Tomatensoep met balletjes", listOf("soep", "gehakt"), 350), StubRecipe("Havermout met fruit", listOf("ontbijt", "snel"), null),
        )
    }
}

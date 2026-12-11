package dev.garmincoach.stub

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** ADR 0021 section 12: the stub's Mealie and ICS routes. They are not Garmin routes and not part of the contract tests. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubIntegrationsTest {
    private val stub = StubHarness()
    private val http = HttpClient.newHttpClient()
    private val mapper = JsonMapper.builder().build()

    @AfterAll
    fun stop() {
        http.close()
        stub.close()
    }

    private fun call(method: String, path: String, body: String? = null, bearer: String? = "any-token"): Reply {
        val builder = HttpRequest.newBuilder(URI.create(stub.baseUrl + path))
            .method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body))
        if (bearer != null) builder.header("Authorization", "Bearer $bearer")
        val response = http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
        return Reply(response.statusCode(), response.body())
    }

    @Test
    fun `mealie answers users self for any bearer token and 401 without one`() {
        assertThat(call("GET", "/mealie/api/users/self").status).isEqualTo(200)
        assertThat(call("GET", "/mealie/api/users/self", bearer = null).status).isEqualTo(401)
    }

    @Test
    fun `mealie lists about twenty Dutch recipes, paged, and half carry a numeric calorie value`() {
        val first = mapper.readTree(call("GET", "/mealie/api/recipes?page=1&perPage=8").text)
        val second = mapper.readTree(call("GET", "/mealie/api/recipes?page=3&perPage=8").text)

        assertThat(first.path("total").asInt()).isEqualTo(20)
        assertThat(first.path("total_pages").asInt()).isEqualTo(3)
        assertThat(first.path("items").size()).isEqualTo(8)
        assertThat(second.path("items").size()).isEqualTo(4)
        val all = mapper.readTree(call("GET", "/mealie/api/recipes?page=1&perPage=100").text).path("items")
        assertThat(all.size()).isEqualTo(20)
        val withCalories = all.count { it.path("nutrition").path("calories").asString().toDoubleOrNull() != null }
        assertThat(withCalories).isEqualTo(10)
        val ids: List<String> = all.toList().map { it.path("id").asString() }
        assertThat(ids.toSet()).hasSize(20)
        assertThat(all.first().path("tags").isArray).isTrue()
    }

    @Test
    fun `the meal plan keeps entries in memory, POST adds and DELETE removes`() {
        val recipeId = mapper.readTree(call("GET", "/mealie/api/recipes?page=1&perPage=1").text).path("items").first().path("id").asString()

        val created = call("POST", "/mealie/api/households/mealplans", """{"date":"2026-12-01","entryType":"dinner","recipeId":"$recipeId"}""")
        assertThat(created.status).isEqualTo(200)
        val id = mapper.readTree(created.text).path("id").asInt()
        assertThat(call("GET", "/mealie/api/households/mealplans").text).contains("\"id\":$id")

        assertThat(call("DELETE", "/mealie/api/households/mealplans/$id").status).isEqualTo(200)
        assertThat(call("GET", "/mealie/api/households/mealplans").text).doesNotContain("\"id\":$id")
        assertThat(call("DELETE", "/mealie/api/households/mealplans/$id").status).isEqualTo(404)
    }

    @Test
    fun `a meal plan entry needs a known recipe, a date and an entry type`() {
        assertThat(call("POST", "/mealie/api/households/mealplans", """{"date":"2026-12-01","entryType":"dinner","recipeId":"nope"}""").status).isEqualTo(422)
        assertThat(call("POST", "/mealie/api/households/mealplans", """{"date":"x","entryType":"dinner","recipeId":"nope"}""").status).isEqualTo(422)
        assertThat(call("POST", "/mealie/api/households/mealplans", "{}").status).isEqualTo(422)
    }

    @Test
    fun `the calendar is a work week with a weekly rule, an excluded day, one TZID event, a cancelled, a transparent and an all-day opaque event`() {
        val ics = call("GET", "/calendar/work.ics", bearer = null)

        assertThat(ics.status).isEqualTo(200)
        assertThat(ics.text).startsWith("BEGIN:VCALENDAR").contains(
            "RRULE:FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", "EXDATE;TZID=Europe/Amsterdam:", "DTSTART;TZID=America/New_York:",
            "STATUS:CANCELLED", "TRANSP:TRANSPARENT", "DTSTART;VALUE=DATE:", "TRANSP:OPAQUE",
        )
        assertThat(call("GET", "/calendar/not%20a%20name.ics", bearer = null).status).isEqualTo(404)
    }
}

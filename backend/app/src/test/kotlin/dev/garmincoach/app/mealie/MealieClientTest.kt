package dev.garmincoach.app.mealie

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.delete
import com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import dev.garmincoach.app.integrations.OutboundHttp
import dev.garmincoach.app.support.CLOSED_LOOPBACK_URL
import dev.garmincoach.app.support.loopbackUrl
import dev.garmincoach.app.support.loopbackWireMock
import dev.garmincoach.core.port.MealSlot
import dev.garmincoach.core.port.MealieWriteException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.time.Duration
import java.time.LocalDate

/** ADR 0021 section 6.3 against WireMock: validate, paging, calories, meal plan POST/DELETE and the failure table. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MealieClientTest {
    private val server: WireMockServer = loopbackWireMock()
    private val client = MealieClient(OutboundHttp(timeout = Duration.ofMillis(800)), JsonMapper.builder().build())
    private val base: URI get() = URI.create(server.loopbackUrl)
    private val token = "mealie-token-SECRET-123"

    @AfterAll
    fun stop() = server.stop()

    @BeforeEach
    fun reset() = server.resetAll()

    private fun recipePage(page: Int, perPage: Int, total: Int, totalPages: Int?, vararg items: String): String =
        """{"page":$page,"per_page":$perPage,"total":$total,${totalPages?.let { "\"total_pages\":$it," }.orEmpty()}"items":[${items.joinToString(",")}]}"""

    private fun recipe(id: String, name: String, nutrition: String = "null", tags: String = "[]") =
        """{"id":"$id","slug":"${name.lowercase()}","name":"$name","tags":$tags,"nutrition":$nutrition,"rating":4}"""

    // --- validate ---

    @Test
    fun `validate sends the token as a bearer and accepts a 200`() {
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withBody("{}")))

        assertThat(client.validate(base, token)).isEqualTo(MealieCheck.OK)
        server.verify(getRequestedFor(urlPathEqualTo("/api/users/self")).withHeader("Authorization", equalTo("Bearer $token")))
    }

    @Test
    fun `validate maps 401 and 403 to a rejected token and everything else to unreachable`() {
        fun check(status: Int): MealieCheck {
            server.resetAll()
            server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withStatus(status)))
            return client.validate(base, token)
        }

        assertThat(check(401)).isEqualTo(MealieCheck.TOKEN_REJECTED)
        assertThat(check(403)).isEqualTo(MealieCheck.TOKEN_REJECTED)
        assertThat(check(500)).isEqualTo(MealieCheck.UNREACHABLE)
        assertThat(check(503)).isEqualTo(MealieCheck.UNREACHABLE)
        assertThat(check(404)).isEqualTo(MealieCheck.UNREACHABLE)
        assertThat(check(302)).isEqualTo(MealieCheck.UNREACHABLE)
    }

    @Test
    fun `validate on a timeout or a closed port is unreachable`() {
        server.stubFor(get(urlPathEqualTo("/api/users/self")).willReturn(aResponse().withFixedDelay(5000)))

        assertThat(client.validate(base, token)).isEqualTo(MealieCheck.UNREACHABLE)
        assertThat(client.validate(URI.create(CLOSED_LOOPBACK_URL), token)).isEqualTo(MealieCheck.UNREACHABLE)
    }

    @Test
    fun `a base URL with a path prefix is kept`() {
        server.stubFor(get(urlPathEqualTo("/mealie/api/users/self")).willReturn(aResponse().withBody("{}")))

        assertThat(client.validate(URI.create(server.loopbackUrl + "/mealie/"), token)).isEqualTo(MealieCheck.OK)
    }

    // --- recipes ---

    @Test
    fun `recipes are fetched page by page until the last page`() {
        server.stubFor(get(urlPathEqualTo("/api/recipes")).withQueryParam("page", equalTo("1")).withQueryParam("perPage", equalTo("100"))
            .willReturn(aResponse().withBody(recipePage(1, 100, 3, 2, recipe("a", "Linzensoep"), recipe("b", "Hutspot")))))
        server.stubFor(get(urlPathEqualTo("/api/recipes")).withQueryParam("page", equalTo("2"))
            .willReturn(aResponse().withBody(recipePage(2, 100, 3, 2, recipe("c", "Erwtensoep")))))

        val result = client.recipes(base, token) as RecipesResult.Fetched

        assertThat(result.recipes.map { it.name }).containsExactly("Linzensoep", "Hutspot", "Erwtensoep")
        server.verify(2, getRequestedFor(urlPathEqualTo("/api/recipes")).withHeader("Authorization", equalTo("Bearer $token")))
    }

    @Test
    fun `without total_pages a short page is the last one`() {
        server.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withBody(recipePage(1, 100, 1, null, recipe("a", "Linzensoep")))))

        assertThat((client.recipes(base, token) as RecipesResult.Fetched).recipes).hasSize(1)
        server.verify(1, getRequestedFor(urlPathEqualTo("/api/recipes")))
    }

    @Test
    fun `calories are read when numeric, as a number or as Mealie's numeric string, else null`() {
        server.stubFor(
            get(urlPathEqualTo("/api/recipes")).willReturn(
                aResponse().withBody(
                    recipePage(
                        1, 100, 6, 1,
                        recipe("1", "AsString", """{"calories":"450"}"""),
                        recipe("2", "AsNumber", """{"calories":380.5}"""),
                        recipe("3", "Text", """{"calories":"veel"}"""),
                        recipe("4", "Null", """{"calories":null}"""),
                        recipe("5", "NoNutrition"),
                        recipe("6", "Empty", "{}"),
                    ),
                ),
            ),
        )

        val byName = (client.recipes(base, token) as RecipesResult.Fetched).recipes.associateBy { it.name }

        assertThat(byName.getValue("AsString").kcalPerServing).isEqualTo(450.0)
        assertThat(byName.getValue("AsNumber").kcalPerServing).isEqualTo(380.5)
        assertThat(listOf("Text", "Null", "NoNutrition", "Empty").map { byName.getValue(it).kcalPerServing }).containsOnlyNulls()
    }

    @Test
    fun `protein, carbohydrate and fat per serving are read like calories, each on its own, else null (ADR 0022 section 4)`() {
        server.stubFor(
            get(urlPathEqualTo("/api/recipes")).willReturn(
                aResponse().withBody(
                    recipePage(
                        1, 100, 5, 1,
                        recipe("1", "Strings", """{"calories":"420","proteinContent":"22","carbohydrateContent":"55,5","fatContent":" 10 "}"""),
                        recipe("2", "Numbers", """{"calories":300,"proteinContent":18.5,"carbohydrateContent":30,"fatContent":9}"""),
                        recipe("3", "Mixed", """{"calories":"250","proteinContent":"veel","carbohydrateContent":null,"fatContent":12}"""),
                        recipe("4", "OnlyCalories", """{"calories":"100"}"""),
                        recipe("5", "NoNutrition"),
                    ),
                ),
            ),
        )

        val byName = (client.recipes(base, token) as RecipesResult.Fetched).recipes.associateBy { it.name }

        fun macros(name: String) = byName.getValue(name).let { listOf(it.proteinPerServingG, it.carbsPerServingG, it.fatPerServingG) }
        // Mealie's strings are plain numbers: a decimal comma is not one, so that value is unknown rather than guessed.
        assertThat(macros("Strings")).containsExactly(22.0, null, 10.0)
        assertThat(macros("Numbers")).containsExactly(18.5, 30.0, 9.0)
        assertThat(macros("Mixed")).containsExactly(null, null, 12.0)
        assertThat(macros("OnlyCalories")).containsOnlyNulls()
        assertThat(macros("NoNutrition")).containsOnlyNulls()
        assertThat(byName.getValue("Strings").kcalPerServing).isEqualTo(420.0)
    }

    @Test
    fun `tags, slug and the untouched raw JSON are kept, entries without an id or name are skipped`() {
        server.stubFor(
            get(urlPathEqualTo("/api/recipes")).willReturn(
                aResponse().withBody(
                    recipePage(
                        1, 100, 3, 1,
                        recipe("a", "Linzensoep", tags = """[{"name":"soep"},{"name":"vegetarisch"},{"slug":"no-name"}]"""),
                        """{"name":"no id"}""",
                        """{"id":"x"}""",
                    ),
                ),
            ),
        )

        val recipes = (client.recipes(base, token) as RecipesResult.Fetched).recipes

        assertThat(recipes).hasSize(1)
        assertThat(recipes.single().tags).containsExactly("soep", "vegetarisch")
        assertThat(recipes.single().slug).isEqualTo("linzensoep")
        assertThat(recipes.single().rawJson).contains("\"rating\":4", "\"id\":\"a\"")
    }

    @Test
    fun `a failing recipe fetch reports a code and no values`() {
        fun code(stub: () -> Unit): String {
            server.resetAll()
            stub()
            return (client.recipes(base, token) as RecipesResult.Failed).errorCode
        }

        assertThat(code { server.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withStatus(401))) }).isEqualTo("HTTP_401")
        assertThat(code { server.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withStatus(503))) }).isEqualTo("HTTP_503")
        assertThat(code { server.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withBody("<html>not mealie</html>"))) }).isEqualTo("NOT_MEALIE")
        assertThat(code { server.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withBody("""{"detail":"x"}"""))) }).isEqualTo("NOT_MEALIE")
        assertThat(code { server.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withFixedDelay(5000))) }).isEqualTo("UNREACHABLE")
    }

    @Test
    fun `a failure on a later page fails the whole fetch, so a partial list never replaces the cache`() {
        server.stubFor(get(urlPathEqualTo("/api/recipes")).withQueryParam("page", equalTo("1"))
            .willReturn(aResponse().withBody(recipePage(1, 100, 200, 2, recipe("a", "Linzensoep")))))
        server.stubFor(get(urlPathEqualTo("/api/recipes")).withQueryParam("page", equalTo("2")).willReturn(aResponse().withStatus(500)))

        assertThat(client.recipes(base, token)).isEqualTo(RecipesResult.Failed("HTTP_500"))
    }

    // --- meal plan ---

    @Test
    fun `an entry is created with the date, entry type and recipe, and Mealie's id comes back`() {
        server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withBody("""{"id":42,"date":"2026-12-01"}""")))

        val id = client.createEntry(base, token, LocalDate.parse("2026-12-01"), MealSlot.DINNER, "recipe-1")

        assertThat(id).isEqualTo("42")
        server.verify(
            postRequestedFor(urlPathEqualTo("/api/households/mealplans"))
                .withHeader("Authorization", equalTo("Bearer $token"))
                .withRequestBody(equalToJson("""{"date":"2026-12-01","entryType":"dinner","recipeId":"recipe-1"}""")),
        )
    }

    @Test
    fun `every slot has its entry type`() {
        server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withBody("""{"id":"abc-1"}""")))

        MealSlot.entries.forEach { client.createEntry(base, token, LocalDate.parse("2026-12-01"), it, "r") }

        val types = server.findAll(postRequestedFor(urlPathEqualTo("/api/households/mealplans"))).map { Regex("\"entryType\":\"(\\w+)\"").find(it.bodyAsString)?.groupValues?.get(1) }
        assertThat(types).containsExactly("breakfast", "lunch", "dinner", "snack")
    }

    @Test
    fun `an entry is deleted by its id, and one that is already gone is fine`() {
        server.stubFor(delete(urlPathEqualTo("/api/households/mealplans/42")).willReturn(aResponse().withBody("{}")))
        server.stubFor(delete(urlPathEqualTo("/api/households/mealplans/43")).willReturn(aResponse().withStatus(404)))

        client.deleteEntry(base, token, "42")
        client.deleteEntry(base, token, "43")

        server.verify(deleteRequestedFor(urlPathEqualTo("/api/households/mealplans/42")).withHeader("Authorization", equalTo("Bearer $token")))
    }

    @Test
    fun `a meal plan id that is not a plain id is never put in a URL`() {
        assertThatThrownBy { client.deleteEntry(base, token, "../../users/self") }.isInstanceOf(MealieWriteException::class.java)
        assertThat(server.allServeEvents).isEmpty()
    }

    @Test
    fun `meal plan writes map failures to a reason without values`() {
        fun reason(status: Int): MealieWriteException.Reason {
            server.resetAll()
            server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withStatus(status).withBody("""{"detail":"$token"}""")))
            val e = catchWrite { client.createEntry(base, token, LocalDate.parse("2026-12-01"), MealSlot.LUNCH, "r") }
            assertThat(e.message).doesNotContain(token)
            return e.reason
        }

        assertThat(reason(401)).isEqualTo(MealieWriteException.Reason.TOKEN_REJECTED)
        assertThat(reason(403)).isEqualTo(MealieWriteException.Reason.TOKEN_REJECTED)
        assertThat(reason(500)).isEqualTo(MealieWriteException.Reason.UNREACHABLE)
        assertThat(reason(422)).isEqualTo(MealieWriteException.Reason.FAILED)
    }

    @Test
    fun `a created entry without an id, a timeout and a closed port fail the write`() {
        server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withBody("{}")))
        assertThat(catchWrite { client.createEntry(base, token, LocalDate.parse("2026-12-01"), MealSlot.DINNER, "r") }.reason)
            .isEqualTo(MealieWriteException.Reason.FAILED)

        server.resetAll()
        server.stubFor(post(urlPathEqualTo("/api/households/mealplans")).willReturn(aResponse().withFixedDelay(5000)))
        assertThat(catchWrite { client.createEntry(base, token, LocalDate.parse("2026-12-01"), MealSlot.DINNER, "r") }.reason)
            .isEqualTo(MealieWriteException.Reason.UNREACHABLE)

        assertThat(catchWrite { client.createEntry(URI.create(CLOSED_LOOPBACK_URL), token, LocalDate.parse("2026-12-01"), MealSlot.DINNER, "r") }.reason)
            .isEqualTo(MealieWriteException.Reason.UNREACHABLE)
    }

    private fun catchWrite(block: () -> Any?): MealieWriteException = try {
        block()
        error("expected a MealieWriteException")
    } catch (e: MealieWriteException) {
        e
    }
}

package dev.opencoach.app.food

import dev.opencoach.app.integrations.HttpReply
import dev.opencoach.app.integrations.OutboundException
import dev.opencoach.app.integrations.OutboundHttp
import dev.opencoach.core.food.FoodProduct
import dev.opencoach.core.food.FoodSourceException
import dev.opencoach.core.food.FoodSourceException.Kind
import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.NutritionValidator
import dev.opencoach.core.food.Per100
import dev.opencoach.core.model.RawJson
import dev.opencoach.core.food.port.FoodProductSource
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.roundToLong

/**
 * Open Food Facts over [OutboundHttp] (ADR 0022 section 4, 10 s): the v3 product read and the search-a-licious search.
 * What leaves the server is the barcode or the search text and the generic User-Agent, nothing of a user (section 0); no
 * OFF writes. The server-wide buckets refuse BEFORE a call is made ([FoodSourceException.Kind.RATE_LIMITED]); OFF's own 429
 * is the same answer. A 5xx, a timeout, a network error or an answer that is not OFF's is [Kind.UNAVAILABLE].
 */
class OpenFoodFactsClient(
    private val http: OutboundHttp,
    private val mapper: JsonMapper,
    private val productUrl: URI,
    private val searchUrl: URI,
    private val userAgent: String,
    private val productBucket: TokenBucket,
    private val searchBucket: TokenBucket,
) : FoodProductSource {

    override fun product(code: String): FoodProduct {
        if (!BARCODE.matches(code)) throw FoodSourceException(Kind.NOT_FOUND)
        if (!productBucket.tryAcquire()) throw FoodSourceException(Kind.RATE_LIMITED)
        val reply = fetch(productUrl, "/api/v3/product/$code.json?fields=$PRODUCT_FIELDS")
        val root = parse(reply)
        // A miss is `product_not_found` in the body (errors[].message.id or result.id), on a 404 or a 200. A 404 without it
        // (wrong base URL, a proxy's page) says nothing about the barcode: unavailable, so the stale fallback applies (ruling F6.3).
        if (notFound(root)) throw FoodSourceException(Kind.NOT_FOUND)
        if (reply.status == 404) throw FoodSourceException(Kind.UNAVAILABLE)
        if (root.path("status").takeIf { it.isString }?.asString() != "success") throw FoodSourceException(Kind.UNAVAILABLE)
        return toProduct(root.path("product"), code) ?: throw FoodSourceException(Kind.UNAVAILABLE)
    }

    override fun search(query: String): List<FoodProduct> {
        if (!searchBucket.tryAcquire()) throw FoodSourceException(Kind.RATE_LIMITED)
        val q = URLEncoder.encode(query, StandardCharsets.UTF_8)
        val reply = fetch(searchUrl, "/search?q=$q&langs=nl,en&page_size=$PAGE_SIZE&fields=$PRODUCT_FIELDS")
        if (reply.status == 404) throw FoodSourceException(Kind.UNAVAILABLE)
        val hits = parse(reply).path("hits")
        if (!hits.isArray) throw FoodSourceException(Kind.UNAVAILABLE)
        return hits.mapNotNull { hit -> toProduct(hit, null) }.distinctBy { it.code }.take(PAGE_SIZE)
    }

    private fun fetch(base: URI, pathAndQuery: String): HttpReply {
        val uri = URI.create(base.toString().trimEnd('/') + pathAndQuery)
        val reply = try {
            // A redirect keeps the configured scheme: https never drops to http.
            http.get(uri, mapOf("User-Agent" to userAgent, "Accept" to "application/json")) { it == base.scheme }
        } catch (_: OutboundException) {
            throw FoodSourceException(Kind.UNAVAILABLE)
        }
        return when {
            reply.status == 404 -> reply // the caller decides: a product miss, or an unavailable search
            reply.status == 429 -> throw FoodSourceException(Kind.RATE_LIMITED)
            reply.status !in 200..299 -> throw FoodSourceException(Kind.UNAVAILABLE)
            else -> reply
        }
    }

    private fun parse(reply: HttpReply): JsonNode {
        return try {
            mapper.readTree(reply.body).takeIf { it.isObject } ?: throw FoodSourceException(Kind.UNAVAILABLE)
        } catch (_: JacksonException) {
            throw FoodSourceException(Kind.UNAVAILABLE)
        }
    }

    private fun notFound(root: JsonNode): Boolean {
        if (root.path("result").path("id").takeIf { it.isString }?.asString() == NOT_FOUND_ID) return true
        val errors = root.path("errors")
        return errors.isArray && errors.any { it.path("message").path("id").takeIf(JsonNode::isString)?.asString() == NOT_FOUND_ID }
    }

    /** A product node (v3 `product` or a search hit) to a [FoodProduct]; null when it has no usable barcode. */
    private fun toProduct(node: JsonNode, expectedCode: String?): FoodProduct? {
        if (!node.isObject) return null
        val code = node.path("code").takeIf { it.isString || it.isNumber }?.asString()?.trim() ?: expectedCode ?: return null
        if (!BARCODE.matches(code) || (expectedCode != null && code != expectedCode)) return null
        val servingLabel = text(node.path("serving_size"))?.let(::clean)?.take(MAX_LABEL)?.takeIf { it.isNotEmpty() }
        val nutriments = node.path("nutriments")
        val raw = RawJson(mapper.writeValueAsString(node))
        val brands = brands(node.path("brands"))
        return FoodProduct(
            code = code,
            name = listOf("product_name_nl", "product_name_en", "product_name").firstNotNullOfOrNull { text(node.path(it)) }
                ?.let(::clean)?.takeIf { it.isNotEmpty() } ?: code,
            brand = brands.firstOrNull(),
            per100 = Per100(
                kcal = number(nutriments.path("energy-kcal_100g")),
                proteinG = number(nutriments.path("proteins_100g")),
                carbsG = number(nutriments.path("carbohydrates_100g")),
                fatG = number(nutriments.path("fat_100g")),
                alcoholG = alcoholGrams(nutriments.path("alcohol_100g")),
                micros = OffMicros.fromNutrimentsJson(nutriments.takeIf { it.isObject }?.let(mapper::writeValueAsString)), // ADR 0041: the same mapper the cached-row read uses
            ),
            servingG = number(node.path("serving_quantity"))?.takeIf { it > 0.0 },
            servingLabel = servingLabel,
            unit = if (servingLabel != null && VOLUME.containsMatchIn(servingLabel)) FoodUnit.MILLILITRE else FoodUnit.GRAM,
            raw = raw,
            novaGroup = novaGroup(node.path("nova_group")), // ADR 0042: the same mapping the cached-row read uses
            otherBrands = brands.drop(1),
        )
    }

    /** OFF's `nova_group` as [OffNova] reads it: a JSON number or a string; absent or anything else is unknown. */
    private fun novaGroup(node: JsonNode): Int? = OffNova.group(
        when {
            node.isNumber -> node.decimalValue()
            node.isString -> node.asString()
            else -> null
        },
    )

    /**
     * ADR 0022 F27.3: OFF's `alcohol_100g` is in % vol, not grams. A JSON number above 0 and up to 100 becomes grams per 100
     * (x 0.789, ethanol g/ml, one decimal); a string, 0, more than 100 or nothing is unknown.
     */
    private fun alcoholGrams(node: JsonNode): Double? {
        if (!node.isNumber) return null
        val percent = node.asDouble()
        if (!percent.isFinite() || percent <= 0.0 || percent > MAX_PERCENT) return null
        return (percent * ETHANOL_G_PER_ML * TENTH).roundToLong() / TENTH
    }

    private fun text(node: JsonNode): String? = node.takeIf { it.isString }?.asString()?.trim()?.takeIf { it.isNotEmpty() }

    /** `brands` is a comma separated string (v3) or a list of tags (search-a-licious, see [OffBrand]): the readable ones, the first is THE brand. */
    private fun brands(node: JsonNode): List<String> = when {
        node.isString -> node.asString().split(',')
        node.isArray -> node.mapNotNull { tag -> tag.takeIf { it.isString }?.asString() }
        else -> emptyList()
    }.take(MAX_BRANDS).mapNotNull { text -> OffBrand.readable(text)?.let(::clean)?.take(MAX_BRAND)?.takeIf { it.isNotEmpty() } }

    /** A number, or OFF's numeric string; a negative or non-finite one is unknown. */
    private fun number(node: JsonNode): Double? = when {
        node.isNumber -> node.asDouble()
        node.isString -> node.asString().trim().replace(',', '.').toDoubleOrNull()
        else -> null
    }?.takeIf { it.isFinite() && it >= 0.0 }

    /** A name for display: no control characters, at most the S1 name length. */
    private fun clean(text: String): String {
        val noControl = text.filterNot { it.isISOControl() }.trim()
        return if (noControl.codePointCount(0, noControl.length) <= NutritionValidator.MAX_NAME_CODE_POINTS) noControl
        else noControl.substring(0, noControl.offsetByCodePoints(0, NutritionValidator.MAX_NAME_CODE_POINTS))
    }

    companion object {
        private const val ETHANOL_G_PER_ML = 0.789
        private const val MAX_PERCENT = 100.0
        private const val TENTH = 10.0
        const val PRODUCT_FIELDS = "code,product_name,product_name_nl,product_name_en,brands,serving_size,serving_quantity,nutriments,nova_group"
        private const val PAGE_SIZE = 20
        private const val NOT_FOUND_ID = "product_not_found"
        private const val MAX_LABEL = 80
        private const val MAX_BRAND = 80
        private const val MAX_BRANDS = 5
        private val BARCODE = Regex("[0-9]{6,14}")
        private val VOLUME = Regex("""\d\s*(ml|cl|dl|l)\b""", RegexOption.IGNORE_CASE)
    }
}

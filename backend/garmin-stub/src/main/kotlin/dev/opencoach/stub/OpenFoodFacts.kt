package dev.opencoach.stub

/**
 * The stand-in for Open Food Facts on the stub stack (ADR 0022 section 9): `/off/api/v3/product/{code}.json` (the v3 product
 * read) and `/off-search/search` (search-a-licious). Like [Integrations] it is NOT part of the Garmin contract: fixed Dutch
 * products with per-100 values, one without calories, one liquid, and a miss as OFF answers it (`product_not_found`). It sees
 * only a barcode or a query, as the real service would.
 */
internal object OpenFoodFacts {
    private const val JSON = "application/json"
    private val PRODUCT_PATH = Regex("/off/api/v3/product/([^/]+?)(?:\\.json)?")

    private class Product(
        val code: String,
        val name: String,
        val brand: String,
        val kcal: Double?,
        val protein: Double?,
        val carbs: Double?,
        val fat: Double?,
        val servingSize: String?,
        val servingG: Double?,
        /** OFF's `alcohol_100g` is in % vol (ADR 0022 F27.3), so a beer of 5 % is written as 5.0. */
        val alcoholPercentVol: Double? = null,
        /** ADR 0041: further `nutriments` keys as OFF writes them, `<key>_100g` in GRAMS per 100 (vitamins and minerals, `salt`, `sodium`, `fiber`). */
        val micros: Map<String, Double> = emptyMap(),
        /** ADR 0042: OFF's `nova_group` (an integer 1..4); null = OFF has none and the key is left out, as OFF does. */
        val nova: Int? = null,
    )

    /** Fixed barcodes made up for the stub (they are not real products). Values are per 100 g, or per 100 ml for the liquid ones. */
    private val PRODUCTS = listOf(
        Product("8710000000011", "Volkoren brood", "Bakkerij Stub", 247.0, 10.0, 41.0, 3.5, "1 snee (35 g)", 35.0, nova = 3),
        // ADR 0041: the milk lists micro nutriments (grams per 100 ml, as OFF stores them: 0.12 g calcium = 120 mg, 4.0E-7 g B12 = 0.4 ug;
        // salt is absent and `sodium` present, so the clients see salt derived as sodium x 2.5 = 0.1 g).
        Product(
            "8710000000028", "Halfvolle melk", "Zuivel Stub", 46.0, 3.5, 4.8, 1.5, "1 glas (200 ml)", 200.0,
            micros = mapOf("calcium" to 0.12, "vitamin-b12" to 0.0000004, "vitamin-b2" to 0.00017, "potassium" to 0.15, "sodium" to 0.04),
            nova = 1,
        ),
        // ADR 0042: every stub product but the bar has a `nova_group` (the stub stack shows groups 1, 3 and 4 and, for the bar, none).
        Product("8710000000035", "Griekse yoghurt", "Zuivel Stub", 97.0, 9.0, 4.0, 5.0, "1 bakje (150 g)", 150.0, nova = 1),
        Product("8710000000042", "Pindakaas", "Notenmakers Stub", 612.0, 25.0, 12.0, 50.0, "1 eetlepel (15 g)", 15.0, nova = 4),
        Product("8710000000059", "Havermout", "Graanmolen Stub", 372.0, 13.5, 60.0, 7.0, "1 portie (40 g)", 40.0, nova = 1),
        Product("8710000000066", "Appel", "Fruitkraam Stub", 52.0, 0.3, 11.4, 0.2, "1 appel (150 g)", 150.0, nova = 1),
        Product("8710000000073", "Mysterieuze reep", "Snoepfabriek Stub", null, null, null, null, null, null),
        Product("8710000000080", "Pilsener", "Brouwerij Stub", 43.0, 0.5, 3.6, 0.0, "1 flesje (300 ml)", 300.0, 5.0, nova = 3),
    )

    fun handle(method: String, path: String, query: Map<String, String>): IntegrationReply? = when {
        path.startsWith("/off/") -> if (method == "GET") product(path) else IntegrationReply(405, JSON, Json.bytes(mapOf("detail" to "Method not allowed")))
        path == "/off-search/search" -> if (method == "GET") search(query) else IntegrationReply(405, JSON, Json.bytes(mapOf("detail" to "Method not allowed")))
        path.startsWith("/off-search/") -> IntegrationReply(404, JSON, Json.bytes(mapOf("detail" to "Not found")))
        else -> null
    }

    private fun product(path: String): IntegrationReply {
        val code = PRODUCT_PATH.matchEntire(path)?.groupValues?.get(1) ?: return IntegrationReply(404, JSON, Json.bytes(mapOf("detail" to "Not found")))
        val found = PRODUCTS.firstOrNull { it.code == code }
            ?: return IntegrationReply(
                404, JSON,
                Json.bytes(
                    mapOf(
                        "code" to code, "status" to "failure", "result" to mapOf("id" to "product_not_found", "name" to "Product not found"),
                        "errors" to listOf(mapOf("message" to mapOf("id" to "product_not_found"), "field" to mapOf("id" to "code"), "impact" to mapOf("id" to "failure"))),
                    ),
                ),
            )
        return IntegrationReply(
            200, JSON,
            Json.bytes(mapOf("code" to code, "status" to "success", "result" to mapOf("id" to "product_found", "name" to "Product found"), "product" to node(found, brandsAsList = false))),
        )
    }

    private fun search(query: Map<String, String>): IntegrationReply {
        val q = query["q"].orEmpty().trim()
        if (q.isEmpty()) return IntegrationReply(422, JSON, Json.bytes(mapOf("detail" to "q is required")))
        val pageSize = query["page_size"]?.toIntOrNull()?.coerceIn(1, MAX_PAGE) ?: DEFAULT_PAGE
        val hits = PRODUCTS.filter { it.name.contains(q, ignoreCase = true) || it.brand.contains(q, ignoreCase = true) }.take(pageSize)
        return IntegrationReply(200, JSON, Json.bytes(mapOf("hits" to hits.map { node(it, brandsAsList = true) }, "count" to hits.size, "page" to 1, "page_size" to pageSize)))
    }

    /** One product as OFF sends it; a null value is left out, as OFF does for what nobody entered. */
    private fun node(p: Product, brandsAsList: Boolean): Map<String, Any?> {
        val nutriments = buildMap<String, Any> {
            p.kcal?.let { put("energy-kcal_100g", it) }
            p.protein?.let { put("proteins_100g", it) }
            p.carbs?.let { put("carbohydrates_100g", it) }
            p.fat?.let { put("fat_100g", it) }
            p.alcoholPercentVol?.let { put("alcohol_100g", it) }
            p.micros.forEach { (key, grams) -> put("${key}_100g", grams) }
        }
        return buildMap {
            put("code", p.code)
            put("product_name", p.name)
            put("product_name_nl", p.name)
            put("brands", if (brandsAsList) listOf("xx:${p.brand}") else p.brand) // the search gives brands as tags (observed 2026-12-16)
            p.servingSize?.let { put("serving_size", it) }
            p.servingG?.let { put("serving_quantity", it) }
            put("nutriments", nutriments)
            p.nova?.let { put("nova_group", it) }
        }
    }

    private const val DEFAULT_PAGE = 20
    private const val MAX_PAGE = 50
}

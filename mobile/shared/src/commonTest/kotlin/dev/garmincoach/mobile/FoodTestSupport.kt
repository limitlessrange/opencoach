package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.scan.BarcodeScanner
import dev.garmincoach.mobile.scan.CameraAccess
import dev.garmincoach.mobile.scan.ScanResult
import dev.garmincoach.mobile.state.FoodEnv
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

fun foodDay(json: String = Fixtures.foodDay): FoodDay = ApiJson.decodeFromString(FoodDay.serializer(), json)

fun TestScope.foodEnv(server: PlanServer, lang: Lang = Lang.NL, minute: Int = 12 * 60, today: String = "2026-12-01") =
    FoodEnv(this, server.api(this), { lang }, { minute }, { today })

/** A fake scanner: [next] is what the next scan ends with; calls are counted. */
class FakeScanner(
    override val supported: Boolean = true,
    var access: CameraAccess = CameraAccess.AUTHORIZED,
    var next: ScanResult = ScanResult.Cancelled,
) : BarcodeScanner {
    var scans = 0
    var settingsOpened = 0
    override fun access(): CameraAccess = access
    override fun scan(onResult: (ScanResult) -> Unit) { scans++; onResult(next) }
    override fun openSettings() { settingsOpened++ }
}

/** A fake food backend: GETs of the fixtures, writes answered 201/200/204, each overridable by `Method /path`. */
class FoodBackend(val overrides: MutableMap<String, Answer> = mutableMapOf(), var day: String = Fixtures.foodDay) {
    val server = PlanServer { method, path, _, _ ->
        overrides["$method $path"] ?: when {
            method == "GET" && path == "/api/food" -> Answer(body = day)
            method == "GET" && path == "/api/food/recent" -> Answer(body = Fixtures.foodRecent)
            method == "GET" && path == "/api/food/own-products" -> Answer(body = """{"products":[]}""")
            method == "GET" && path == "/api/food/portions" -> Answer(body = Fixtures.foodPortions)
            method == "GET" && path == "/api/food/recipes" -> Answer(body = Fixtures.foodRecipes)
            method == "GET" && path == "/api/food/products" -> Answer(body = Fixtures.foodProducts)
            method == "GET" && path.startsWith("/api/food/products/barcode/") -> Answer(body = Fixtures.foodBarcode)
            method == "GET" && path == "/api/food/target/history" -> Answer(body = Fixtures.foodHistory)
            method == "POST" && path == "/api/food/estimate" -> Answer(body = Fixtures.foodEstimate)
            method == "POST" && path == "/api/food/entries" -> Answer(201, """{"id":99,"slot":"LUNCH","source":"QUICK","name":"x","amount":1,"unit":"serving","kcal":1}""")
            method == "PATCH" && path.startsWith("/api/food/entries/") -> Answer(body = """{"id":24,"slot":"LUNCH","source":"OFF","name":"x","amount":1,"unit":"g","kcal":1}""")
            method == "DELETE" || method == "PUT" -> Answer(204, "")
            else -> Answer(404, problem("NOT_IN_TEST"))
        }
    }
    fun posts() = server.seen.filter { it.method == "POST" && it.path == "/api/food/entries" }
}

/** The JSON body of a recorded write as an object. */
fun Seen.obj(): JsonObject = Json.parseToJsonElement(requireNotNull(body) { "no body in $this" }) as JsonObject

fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
fun JsonObject.num(key: String): Double? = str(key)?.toDoubleOrNull()

fun invalid(field: String?) = Answer(400, if (field == null) problem("INVALID_NUTRITION") else """{"code":"INVALID_NUTRITION","field":"$field"}""")

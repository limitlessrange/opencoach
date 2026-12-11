package dev.garmincoach.mobile

import dev.garmincoach.mobile.api.EstimateResponse
import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.FoodEntry
import dev.garmincoach.mobile.api.FoodProduct
import dev.garmincoach.mobile.api.FoodProducts
import dev.garmincoach.mobile.api.FoodRecent
import dev.garmincoach.mobile.api.FoodRecipes
import dev.garmincoach.mobile.api.FoodSource
import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.IntakeSource
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.api.PortionList
import dev.garmincoach.mobile.api.TargetHistory
import dev.garmincoach.mobile.api.TargetSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The fixture server's food answers (`tools/fixtures`, the files the web client and the simulator run on) decode with the app's DTOs
 * under strict rules: no key the DTOs lack and no code that decodes to UNKNOWN. `_base` and every `food-*` scenario are read, with
 * `$extends` / `$merge` resolved like `tools/fixture-server.mjs` does; wrapped errors (`$status`) are checked for their code. Fails
 * (never skips) when the folder is missing.
 */
class WebFoodFixturesTest {
    private val strict = Json { ignoreUnknownKeys = false }

    private val root: File by lazy {
        val dir = System.getProperty("gc.toolfixtures") ?: fail("system property gc.toolfixtures is not set")
        File(dir).also { if (!it.isDirectory) fail("fixture folder not found: $it") }
    }

    /** The file as the server would answer it: `$extends` target with the top-level keys of `$merge` replaced. */
    private fun resolved(file: File, chain: List<File> = emptyList()): JsonObject {
        if (file in chain) fail("\$extends cycle at $file")
        val obj = strict.parseToJsonElement(file.readText()) as JsonObject
        val base = obj["\$extends"] ?: return obj
        val target = File(root, (base as kotlinx.serialization.json.JsonPrimitive).content)
        val merge = obj["\$merge"] as? JsonObject ?: JsonObject(emptyMap())
        return JsonObject(resolved(target, chain + file) + merge)
    }

    private fun foodFiles(): List<File> = buildList {
        add(File(root, "_base"))
        root.listFiles { f -> f.isDirectory && f.name.startsWith("food-") }.orEmpty().sortedBy { it.name }.forEach { add(it) }
    }.flatMap { dir -> dir.listFiles { f -> f.name.endsWith(".json") && (f.name.contains("food")) }.orEmpty().toList() }

    private fun check(name: String, body: JsonObject) {
        val text = body.toString()
        when {
            name.startsWith("GET_food_target_history") -> strict.decodeFromString(TargetHistory.serializer(), text).days.forEach {
                assertNotEquals(TargetSource.UNKNOWN, it.source, name)
            }
            name.startsWith("GET_food_products_barcode") -> assertNotEquals(FoodUnit.UNKNOWN, strict.decodeFromString(FoodProduct.serializer(), text).unit, name)
            name.startsWith("GET_food_products") -> strict.decodeFromString(FoodProducts.serializer(), text).products.forEach {
                assertNotEquals(FoodUnit.UNKNOWN, it.unit, "$name ${it.code}")
            }
            name.startsWith("GET_food_own-products") -> strict.decodeFromString(dev.garmincoach.mobile.api.OwnProducts.serializer(), text).products.forEach {
                assertNotEquals(FoodUnit.UNKNOWN, it.unit, "$name ${it.code}")
                assertEquals(FoodSource.OWN, it.source, "$name ${it.code}")
            }
            name.startsWith("GET_food_recent") -> strict.decodeFromString(FoodRecent.serializer(), text).items.forEach {
                assertNotEquals(FoodSource.UNKNOWN, it.source, name)
                assertNotEquals(FoodUnit.UNKNOWN, it.unit, name)
            }
            name.startsWith("GET_food_recipes") -> strict.decodeFromString(FoodRecipes.serializer(), text)
            name.startsWith("GET_food_portions") -> assertTrue(strict.decodeFromString(PortionList.serializer(), text).portions.isNotEmpty(), name)
            name.startsWith("GET_food") -> {
                val day = strict.decodeFromString(FoodDay.serializer(), text)
                assertNotEquals(IntakeSource.UNKNOWN, day.intakeSource, name)
                day.target?.let { assertNotEquals(TargetSource.UNKNOWN, it.source, name) }
                day.entries.forEach { e -> checkEntry(name, e) }
            }
            name.startsWith("POST_food_estimate") -> strict.decodeFromString(EstimateResponse.serializer(), text).items.forEach {
                assertNotEquals(FoodUnit.UNKNOWN, it.unit, name)
            }
            name.startsWith("POST_food_entries") || name.startsWith("PATCH_food_entries") -> checkEntry(name, strict.decodeFromString(FoodEntry.serializer(), text))
            else -> Unit
        }
    }

    private fun checkEntry(name: String, e: FoodEntry) {
        assertNotEquals(FoodSource.UNKNOWN, e.source, "$name entry ${e.id}")
        assertNotEquals(MealSlot.UNKNOWN, e.slot, "$name entry ${e.id}")
        assertNotEquals(FoodUnit.UNKNOWN, e.unit, "$name entry ${e.id}")
    }

    @Test
    fun `every food answer of the fixture server decodes strictly with no unknown code`() {
        val files = foodFiles()
        assertTrue(files.size > 25, "only ${files.size} food fixtures found")
        var errors = 0
        var decoded = 0
        files.forEach { f ->
            val body = resolved(f)
            val wrapped = body["\$status"]
            if (wrapped != null) {
                // An error answer: its body names a code (the app reads `code`, and `field` for INVALID_NUTRITION).
                val status = (wrapped as kotlinx.serialization.json.JsonPrimitive).content.toInt()
                val payload = body["\$body"] as? JsonObject ?: fail("${f.parentFile.name}/${f.name}: no \$body")
                if (status >= 400) {
                    errors++
                    assertTrue(payload["code"] != null, "${f.parentFile.name}/${f.name}: an error answer without a code")
                } else {
                    decoded++
                    check(f.name, payload)
                }
            } else {
                decoded++
                check(f.name, body)
            }
        }
        assertTrue(errors >= 8, "the error scenarios were not read ($errors)")
        assertTrue(decoded > 15, "too few answers decoded ($decoded)")
    }

    @Test
    fun `the write fixtures are entries the app can read back`() {
        val created = resolved(File(root, "_base/POST_food_entries.json"))
        assertEquals("201", (created["\$status"] as kotlinx.serialization.json.JsonPrimitive).content)
        val entry = strict.decodeFromString(FoodEntry.serializer(), (created["\$body"] as JsonObject).toString())
        assertEquals(FoodSource.QUICK, entry.source)
        val patched = strict.decodeFromString(FoodEntry.serializer(), resolved(File(root, "_base/PATCH_food_entries_N.json")).toString())
        assertEquals(FoodSource.OFF, patched.source)
        assertTrue(patched.per100 != null)
    }
}

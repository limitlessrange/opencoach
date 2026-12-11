package dev.garmincoach.app.persistence

import dev.garmincoach.core.bodycoach.ExerciseLibrary
import dev.garmincoach.core.bodycoach.ExerciseRole
import dev.garmincoach.core.bodycoach.LibraryExercise
import dev.garmincoach.core.bodycoach.LibrarySource
import dev.garmincoach.core.bodycoach.Mappings
import dev.garmincoach.core.port.ExerciseLibrarySource
import org.springframework.core.io.ClassPathResource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * ADR 0016 section 1: the curated exercise set, its mapping tables and the photos, read from the classpath
 * (`library/exercise-set.json`, `library/mappings.json`, `library/photos/<id>/<n>.jpg`). The JSON is parsed ONCE at
 * startup and strictly: a missing field or a wrong type fails the start, never a request. Immutable data; the runtime
 * never calls the network (P3).
 */
class ClasspathExerciseLibrary(json: JsonMapper) : ExerciseLibrarySource {
    private val library: ExerciseLibrary = readLibrary(read(json, SET))
    private val mappings: Mappings = readMappings(read(json, MAPPINGS))

    override fun library(): ExerciseLibrary = library

    override fun mappings(): Mappings = mappings

    override fun photo(exerciseId: String, n: Int): ByteArray? {
        val exercise = library.find(exerciseId) ?: return null
        val resource = ClassPathResource("library/photos/${exercise.id}/$n.jpg")
        return if (resource.exists()) resource.inputStream.use { it.readAllBytes() } else null
    }

    private fun read(json: JsonMapper, path: String): JsonNode =
        ClassPathResource(path).inputStream.use { json.readTree(it) }

    private fun readLibrary(root: JsonNode): ExerciseLibrary {
        val source = root.obj("source")
        return ExerciseLibrary(
            LibrarySource(source.str("library"), source.str("commit")),
            root.arr("exercises").map { e ->
                val instructions = e.obj("instructions")
                LibraryExercise(
                    id = e.str("id"),
                    name = e.str("name"),
                    role = ExerciseRole.valueOf(e.str("role")),
                    gentle = e.bool("gentle"),
                    rank = e.int("rank"),
                    level = e.str("level"),
                    equipment = e.strOrNull("equipment"),
                    force = e.strOrNull("force"),
                    mechanic = e.strOrNull("mechanic"),
                    primaryMuscles = e.strings("primaryMuscles"),
                    secondaryMuscles = e.strings("secondaryMuscles"),
                    instructionsEn = instructions.strings("en"),
                    instructionsNl = instructions.strings("nl"),
                    photos = e.int("photos"),
                    garmin = e.strOrNull("garmin"),
                    avoidParts = e.strings("avoidParts"),
                )
            },
        )
    }

    private fun readMappings(root: JsonNode) = Mappings(
        partMuscles = root.table("partMuscles"),
        jointParts = root.strings("jointParts").toSet(),
        garminCategoryMuscles = root.table("garminCategoryMuscles"),
        garminNameMuscles = root.table("garminNameMuscles"),
    )

    private fun JsonNode.field(name: String): JsonNode = get(name) ?: error("library JSON: missing field $name")

    private fun JsonNode.obj(name: String): JsonNode = field(name).also { check(it.isObject) { "library JSON: $name must be an object" } }

    private fun JsonNode.arr(name: String): List<JsonNode> {
        val node = field(name)
        check(node.isArray) { "library JSON: $name must be an array" }
        return node.values().toList()
    }

    private fun JsonNode.str(name: String): String {
        val node = field(name)
        check(node.isString) { "library JSON: $name must be a string" }
        return node.stringValue()
    }

    private fun JsonNode.strOrNull(name: String): String? = if (field(name).isNull) null else str(name)

    private fun JsonNode.bool(name: String): Boolean {
        val node = field(name)
        check(node.isBoolean) { "library JSON: $name must be a boolean" }
        return node.booleanValue()
    }

    private fun JsonNode.int(name: String): Int {
        val node = field(name)
        check(node.isIntegralNumber && node.canConvertToInt()) { "library JSON: $name must be an integer" }
        return node.intValue()
    }

    private fun JsonNode.strings(name: String): List<String> = arr(name).map {
        check(it.isString) { "library JSON: $name must hold strings only" }
        it.stringValue()
    }

    private fun JsonNode.table(name: String): Map<String, List<String>> =
        obj(name).properties().associate { (key, value) ->
            check(value.isArray && value.values().all { it.isString }) { "library JSON: $name.$key must be an array of strings" }
            key to value.values().map { it.stringValue() }
        }

    private companion object {
        const val SET = "library/exercise-set.json"
        const val MAPPINGS = "library/mappings.json"
    }
}

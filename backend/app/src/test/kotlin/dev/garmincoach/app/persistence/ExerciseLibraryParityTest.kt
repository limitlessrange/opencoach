package dev.garmincoach.app.persistence

import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.bodycoach.ExerciseRole
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/**
 * ADR 0016 section 1: the bundled classpath copies are the ADR data, byte for the parsed JSON; every referenced photo
 * exists. Photos are checked by presence and count, never by hash (P4: `sips` is not byte-reproducible).
 */
class ExerciseLibraryParityTest {
    private val json = JsonMapper.builder().build()
    private val docs = Path.of("../../docs/adr")
    private val resources = Path.of("src/main/resources/library")
    private val library = ClasspathExerciseLibrary(json)

    @Test
    fun `the classpath exercise set equals docs adr 0016-exercise-set json`() {
        val onClasspath = json.readTree(javaClass.getResourceAsStream("/library/exercise-set.json")?.use { it.readAllBytes() })
        val inDocs = json.readTree(Files.readString(docs.resolve("0016-exercise-set.json")))

        assertThat(onClasspath).isEqualTo(inDocs)
    }

    @Test
    fun `the backend mapping copy equals docs adr 0016-mappings json`() {
        val onClasspath = json.readTree(javaClass.getResourceAsStream("/library/mappings.json")?.use { it.readAllBytes() })
        val inDocs = json.readTree(Files.readString(docs.resolve("0016-mappings.json")))

        assertThat(onClasspath).isEqualTo(inDocs)
    }

    @Test
    fun `the loaded library has the curated numbers of ADR 0016 P4`() {
        val set = library.library()

        // ADR 0026 section 2: 131 exercises of ADR 0016 plus 24 for the workout builder (12 PLYOMETRIC), at most 220 in all.
        assertThat(set.exercises).hasSize(155)
        assertThat(set.exercises.size).isLessThanOrEqualTo(220)
        assertThat(set.exercises.groupingBy { it.role }.eachCount()).isEqualTo(
            mapOf(ExerciseRole.STRETCH to 55, ExerciseRole.MOBILITY to 19, ExerciseRole.STRENGTH to 68, ExerciseRole.PLYOMETRIC to 13),
        )
        assertThat(set.exercises.count { it.gentle }).isEqualTo(43)
        assertThat(set.exercises.count { it.garmin != null }).isEqualTo(64)
        assertThat(set.exercises.count { it.avoidParts.isNotEmpty() }).isEqualTo(45)
        assertThat(set.exercises.sumOf { it.photos }).isEqualTo(310)
        assertThat(set.source.library).isEqualTo("free-exercise-db")
        assertThat(set.source.commit).isEqualTo("f00c92c7dcf1216a928a52c3706c7ce8e2f71ed5")
        assertThat(set.exercises.map { it.id }).doesNotHaveDuplicates()
    }

    @Test
    fun `every referenced photo exists and there is no photo nobody references`() {
        val exercises = library.library().exercises
        val missing = exercises.flatMap { e -> (0 until e.photos).map { e.id to it } }
            .filter { (id, n) -> javaClass.getResource("/library/photos/$id/$n.jpg") == null }
        val onDisk = Files.walk(resources.resolve("photos")).use { stream -> stream.filter { it.isRegularFile() }.toList() }

        assertThat(missing).isEmpty()
        assertThat(onDisk).hasSize(exercises.sumOf { it.photos })
        assertThat(onDisk.map { it.extension }.toSet()).containsExactly("jpg")
        assertThat(onDisk.all { it.parent.name in exercises.map { e -> e.id } }).isTrue()
        assertThat(resources.resolve("photos").exists()).isTrue()
    }

    @Test
    fun `the photos stay inside the budget of ADR 0016 of 15 MB`() {
        val bytes = Files.walk(resources.resolve("photos")).use { stream -> stream.filter { it.isRegularFile() }.mapToLong { Files.size(it) }.sum() }

        assertThat(bytes).isLessThanOrEqualTo(15L * 1024 * 1024)
    }

    @Test
    fun `the tables are consistent, every part is mapped and every muscle is a known one`() {
        val mappings = library.mappings()
        val muscles = json.readTree(Files.readString(docs.resolve("0016-mappings.json"))).get("muscles").values().map { it.stringValue("") }.toSet()
        val bases = BodyPart.entries.map { it.id.removeSuffix("-left").removeSuffix("-right") }.toSet()

        assertThat(bases).hasSize(37)
        assertThat(mappings.partMuscles.keys).isEqualTo(bases)
        assertThat(mappings.jointParts).isSubsetOf(bases)
        assertThat((mappings.partMuscles.values + mappings.garminCategoryMuscles.values + mappings.garminNameMuscles.values).flatten()).isSubsetOf(muscles)
        for (e in library.library().exercises) {
            assertThat(e.avoidParts).`as`("avoidParts of ${e.id}").isSubsetOf(bases)
            assertThat(e.primaryMuscles + e.secondaryMuscles).`as`("muscles of ${e.id}").isSubsetOf(muscles)
            assertThat(e.instructionsEn).`as`("en steps of ${e.id}").isNotEmpty()
            assertThat(e.instructionsNl).`as`("nl steps of ${e.id}").hasSameSizeAs(e.instructionsEn)
            if (e.role != ExerciseRole.STRENGTH) assertThat(e.garmin ?: "WARM_UP.").`as`("garmin of ${e.id}").startsWith("WARM_UP.")
        }
    }
}

package dev.opencoach.app.persistence

import dev.opencoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.relativeTo

/**
 * #294: every database advisory lock base is an entry of [AdvisoryLock]. The bases differ and lie a billion apart (a key is `base + user id`, so
 * two namespaces never meet), their VALUES are the ones an older server holds on the same database (a rolling update), and no other main source
 * file holds a lock base of its own.
 */
@Tag("guard")
class AdvisoryLockTest {

    @Test
    fun `the bases differ and lie at least a billion apart`() {
        val bases = AdvisoryLock.entries.map { it.base }.sorted()

        assertThat(bases).doesNotHaveDuplicates()
        assertThat(bases.zipWithNext { a, b -> b - a }).allSatisfy { assertThat(it).isGreaterThanOrEqualTo(1_000_000_000L) }
    }

    @Test
    fun `the values are the ones the servers before the enum use`() {
        assertThat(AdvisoryLock.entries.associate { it.name to it.base }).isEqualTo(
            mapOf(
                "CALENDAR_FEEDS" to 21_000_000_000L, "MEALIE" to 22_000_000_000L, "MODEL_CONNECTION" to 23_000_000_000L, "DEVICE_CALENDARS" to 24_000_000_000L,
                "COACH_OPENING" to 25_000_000_000L, "DAILY_NOTE" to 27_000_000_000L, "FOOD_COPY" to 28_000_000_000L, "NOTIFICATIONS" to 29_000_000_000L,
                "FEEDBACK" to 30_000_000_000L, "SAVED_MEALS" to 31_000_000_000L, "JOURNAL" to 32_000_000_000L, "FIRST_USER" to 33_000_000_000L,
                "RETENTION" to 34_000_000_000L,
            ),
        )
    }

    @Test
    fun `the key of a user is the base plus the user id, for a number and for a UserId`() {
        assertThat(AdvisoryLock.JOURNAL.key(7L)).isEqualTo(32_000_000_007L)
        assertThat(AdvisoryLock.JOURNAL.key(UserId(7))).isEqualTo(32_000_000_007L)
        assertThat(AdvisoryLock.entries.map { it.key(42L) }).doesNotHaveDuplicates()
    }

    @Test
    fun `no main source outside AdvisoryLock holds a lock base of its own`() {
        val files = mainKotlinFiles()
        val locking = files.filter { file -> file.readLines().any { LOCKS.containsMatchIn(it) } }
        assertThat(locking.map { it.name }).describedAs("files that take an advisory lock").contains("JdbcJournalRepository.kt", "JdbcAuthRepository.kt", "JdbcOwnRetention.kt")

        val own = locking.filter { it.name != "AdvisoryLock.kt" }.flatMap { file ->
            file.readLines().withIndex().filter { (_, line) -> !isComment(line) && BASE_LITERAL.containsMatchIn(line) }
                .map { (index, line) -> "${file.relativeTo(backendRoot)}:${index + 1}: ${line.trim()}" }
        }

        assertThat(own).describedAs("a number of a billion or more next to an advisory lock: make it an entry of AdvisoryLock").isEmpty()
        val withoutTheEnum = locking.filter { it.name != "AdvisoryLock.kt" && it.readLines().none { line -> "AdvisoryLock." in line } }
        assertThat(withoutTheEnum.map { it.name }).describedAs("files that take an advisory lock without the enum").isEmpty()
    }

    @Test
    fun `the check for a base of its own sees one`() {
        assertThat(BASE_LITERAL.containsMatchIn("""const val LOCK_BASE = 35_000_000_000L""")).isTrue()
        assertThat(BASE_LITERAL.containsMatchIn("""mapOf("lock" to 35e9.toLong() + userId.value)""")).isTrue()
        assertThat(BASE_LITERAL.containsMatchIn("""const val ACTIVITY_BATCH = 200""")).isFalse()
        assertThat(LOCKS.containsMatchIn("""SELECT pg_try_advisory_xact_lock(:lock)""")).isTrue()
    }

    private companion object {
        val LOCKS = Regex("""pg_(try_)?advisory""")

        /** A number of ten digits or more (with the underscores of Kotlin), or a power-of-ten form such as `35e9`. */
        val BASE_LITERAL = Regex("""(?<![\w.])(\d[\d_]{9,}|\d+(\.\d+)?[eE]\d+)[lL]?(?![\w])""")

        fun isComment(line: String) = line.trim().let { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }

        val backendRoot: Path = generateSequence(Path.of("").toAbsolutePath()) { it.parent }
            .first { Files.exists(it.resolve("settings.gradle.kts")) && Files.isDirectory(it.resolve("app")) }

        fun mainKotlinFiles(): List<Path> = Files.walk(backendRoot.resolve("app/src/main/kotlin")).use { paths ->
            paths.filter { it.isRegularFile() && it.extension == "kt" }.toList()
        }
    }
}

package dev.opencoach.app.config

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/**
 * ADR 0046 §1.4 against the real `backend/start.sh`, the image's entrypoint, with a `java` that only writes down how it was
 * called: the database step has the owner's password, the server after it does not.
 */
class StartScriptTest {
    private val script: Path = Path.of("../start.sh").toAbsolutePath()

    private class Call(val arguments: String, val env: Map<String, String>)

    private class Result(val exit: Int, val calls: List<Call>)

    /** Runs the script as a container would, with [env] as its whole environment; the first `java` ends with [migrateExit]. */
    private fun start(dir: Path, env: Map<String, String>, migrateExit: Int = 0, vararg arguments: String): Result {
        val out = Files.createDirectories(dir.resolve("out"))
        val java = Files.createDirectories(dir.resolve("bin")).resolve("java")
        Files.writeString(
            java,
            """
            #!/bin/sh
            n=1; while [ -e "$out/${'$'}n" ]; do n=${'$'}((n + 1)); done
            { echo "${'$'}*"; env; } > "$out/${'$'}n"
            [ "${'$'}n" = 1 ] && exit $migrateExit
            exit 0
            """.trimIndent(),
        )
        Files.setPosixFilePermissions(java, PosixFilePermissions.fromString("rwxr-xr-x"))
        val process = ProcessBuilder(listOf("sh", script.toString()) + arguments).redirectErrorStream(true)
        process.environment().run {
            clear()
            putAll(env)
            put("PATH", "${java.parent}:/usr/bin:/bin")
        }
        val exit = process.start().waitFor()
        val calls = generateSequence(1) { it + 1 }.map { out.resolve("$it") }.takeWhile { Files.exists(it) }.map { file ->
            val lines = Files.readAllLines(file)
            Call(lines.first(), lines.drop(1).filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') })
        }.toList()
        return Result(exit, calls)
    }

    private val server = mapOf(
        "POSTGRES_PASSWORD" to OWNER_SECRET,
        "SPRING_DATASOURCE_URL" to "jdbc:postgresql://postgres:5432/garmincoach",
        "SPRING_DATASOURCE_USERNAME" to "garmincoach",
        "SPRING_DATASOURCE_PASSWORD" to OWNER_SECRET,
    )

    @Test
    fun `the database step gets the owner's password and the server after it does not`(@TempDir dir: Path) {
        val result = start(dir, server, arguments = arrayOf("--some.setting=1"))

        assertThat(result.exit).isZero()
        val (migrate, serve) = result.calls.also { assertThat(it).hasSize(2) }
        assertThat(migrate.arguments).endsWith("-jar /app/application.jar migrate --some.setting=1")
        assertThat(migrate.env).containsEntry("SPRING_DATASOURCE_PASSWORD", OWNER_SECRET).doesNotContainKey("SPRING_FLYWAY_ENABLED")

        assertThat(serve.arguments).endsWith("-jar /app/application.jar --some.setting=1")
        assertThat(serve.env.values).noneMatch { OWNER_SECRET in it }
        assertThat(serve.env).containsEntry("SPRING_FLYWAY_ENABLED", "false").containsEntry("SPRING_DATASOURCE_URL", server["SPRING_DATASOURCE_URL"])
    }

    @Test
    fun `without a login role in the settings both steps get the same one, with a new password at every start`(@TempDir dir: Path) {
        val first = start(dir.resolve("a"), server + ("OPENCOACH_DB_APP_USERNAME" to "")).calls
        val second = start(dir.resolve("b"), server).calls

        val passwords = listOf(first, second).map { calls ->
            assertThat(calls.map { it.env["OPENCOACH_DB_APP_USERNAME"] }).containsExactly("opencoach_login", "opencoach_login")
            calls.map { it.env["OPENCOACH_DB_APP_PASSWORD"] }.distinct().single()
        }
        assertThat(passwords).doesNotHaveDuplicates().allMatch { it != null && Regex("[0-9a-f]{48}").matches(it) }
    }

    @Test
    fun `a login role the host chose is kept, under the new and the old name`(@TempDir dir: Path) {
        for (prefix in listOf("OPENCOACH", "GARMINCOACH")) {
            val own = mapOf("${prefix}_DB_APP_USERNAME" to "my_role", "${prefix}_DB_APP_PASSWORD" to "my-Secret")
            for (call in start(dir.resolve(prefix), server + own).calls) {
                assertThat(call.env.filterKeys { "_DB_APP_" in it }).describedAs(prefix).isEqualTo(own)
            }
        }
    }

    @Test
    fun `when the database step fails the server does not start`(@TempDir dir: Path) {
        val result = start(dir, server, migrateExit = 3)

        assertThat(result.exit).isEqualTo(3)
        assertThat(result.calls).hasSize(1)
    }

    private companion object {
        const val OWNER_SECRET = "owner-Secret-1"
    }
}

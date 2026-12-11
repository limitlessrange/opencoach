package dev.garmincoach.garmin

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class EnvironmentOrFileApiKeySupplierTest {
    @TempDir
    lateinit var dir: Path

    private fun keyFile(name: String, content: String, permissions: String = "rw-------"): Path =
        Files.writeString(dir.resolve(name), content).also {
            Files.setPosixFilePermissions(it, PosixFilePermissions.fromString(permissions))
        }

    private val missingDefault get() = dir.resolve("absent")

    @Test
    fun `environment variable wins and is trimmed`() {
        val file = keyFile("k", "from-file")
        val supplier = EnvironmentOrFileApiKeySupplier(
            mapOf("GARMIN_PERSONAL_API_KEY" to "  from-env \n", "GARMIN_PERSONAL_API_KEY_FILE" to file.toString()),
            missingDefault,
        )
        assertThat(supplier.apiKey()).isEqualTo("from-env")
        assertThat(supplier.describeSource()).isEqualTo("environment variable GARMIN_PERSONAL_API_KEY")
    }

    @Test
    fun `file named by the environment is used next`() {
        val file = keyFile("k", "from-file\n")
        val supplier = EnvironmentOrFileApiKeySupplier(mapOf("GARMIN_PERSONAL_API_KEY_FILE" to file.toString()), missingDefault)
        assertThat(supplier.apiKey()).isEqualTo("from-file")
        assertThat(supplier.describeSource()).isEqualTo("key file $file")
    }

    @Test
    fun `default file is the last resort`() {
        val supplier = EnvironmentOrFileApiKeySupplier(emptyMap(), keyFile("default", "default-key"))
        assertThat(supplier.apiKey()).isEqualTo("default-key")
    }

    @Test
    fun `blank values and missing files mean no key`() {
        assertThat(EnvironmentOrFileApiKeySupplier(emptyMap(), missingDefault).apiKey()).isNull()
        assertThat(EnvironmentOrFileApiKeySupplier(emptyMap(), keyFile("blank", " \n")).apiKey()).isNull()
        assertThat(EnvironmentOrFileApiKeySupplier(mapOf("GARMIN_PERSONAL_API_KEY" to "  "), missingDefault).apiKey()).isNull()
    }

    @Test
    fun `key is resolved on every call`() {
        val file = keyFile("k", "one")
        val supplier = EnvironmentOrFileApiKeySupplier(emptyMap(), file)
        assertThat(supplier.apiKey()).isEqualTo("one")
        Files.writeString(file, "two")
        assertThat(supplier.apiKey()).isEqualTo("two")
        Files.delete(file)
        assertThat(supplier.apiKey()).isNull()
    }

    @Test
    fun `group-readable file still works`() {
        val supplier = EnvironmentOrFileApiKeySupplier(emptyMap(), keyFile("open", "open-key", "rw-r--r--"))
        assertThat(supplier.apiKey()).isEqualTo("open-key")
    }

    @Test
    fun `the group-readable warning is logged once per file, not on every call`() {
        val file = keyFile("warn", "k", "rw-r--r--")
        val warned = mutableListOf<Path>()
        val supplier = EnvironmentOrFileApiKeySupplier(emptyMap(), file, warned::add)

        repeat(5) { supplier.apiKey() }

        assertThat(warned).containsExactly(file)
    }
}

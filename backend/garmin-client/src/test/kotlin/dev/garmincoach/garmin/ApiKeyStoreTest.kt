package dev.garmincoach.garmin

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.PosixFilePermissions

class ApiKeyStoreTest {
    @TempDir
    lateinit var root: Path

    private fun perms(path: Path) = PosixFilePermissions.toString(Files.getPosixFilePermissions(path))

    private fun filesIn(dir: Path): List<Path> = Files.list(dir).use { it.toList() }

    private fun store(
        env: Map<String, String> = emptyMap(),
        file: Path = root.resolve("garmin").resolve("key"),
        createTempFile: (Path, Array<FileAttribute<*>>) -> Path = { d, a -> Files.createTempFile(d, ".key-", ".tmp", *a) },
        afterTempCreated: (Path) -> Unit = {},
        atomicMove: (Path, Path) -> Unit = { s, t -> Files.move(s, t, StandardCopyOption.ATOMIC_MOVE) },
        syncDirectory: ((Path) -> Unit)? = null,
    ): EnvironmentOrFileApiKeySupplier = if (syncDirectory == null) {
        EnvironmentOrFileApiKeySupplier(env, file, createTempFile = createTempFile, afterTempCreated = afterTempCreated, atomicMove = atomicMove)
    } else {
        EnvironmentOrFileApiKeySupplier(
            env, file, createTempFile = createTempFile, afterTempCreated = afterTempCreated, atomicMove = atomicMove, syncDirectory = syncDirectory,
        )
    }

    @Test
    fun `the parent directory is fsynced after the atomic move`() {
        val file = root.resolve("garmin").resolve("key")
        val events = mutableListOf<String>()
        val supplier = store(
            file = file,
            atomicMove = { s, t -> events += "move"; Files.move(s, t, StandardCopyOption.ATOMIC_MOVE) },
            syncDirectory = { events += "sync ${it.fileName}" },
        )

        supplier.store("KEY-1")

        assertThat(events).containsExactly("move", "sync garmin")
    }

    @Test
    fun `a directory that cannot be fsynced does not fail the store`() {
        val file = root.resolve("garmin").resolve("key")
        listOf<Exception>(IOException("no"), UnsupportedOperationException("no")).forEach { failure ->
            store(file = file, syncDirectory = { throw failure }).store("KEY-1")

            assertThat(Files.readString(file)).isEqualTo("KEY-1")
        }
    }

    @Test
    fun `the default directory fsync works on a real directory`() {
        val file = root.resolve("garmin").resolve("key")

        store(file = file).store("KEY-1")

        assertThat(Files.readString(file)).isEqualTo("KEY-1")
        assertThat(filesIn(file.parent)).containsExactly(file)
    }

    @Test
    fun `store writes the key with file mode 0600 in a directory created 0700`() {
        val file = root.resolve("a").resolve("b").resolve("key")
        val supplier = store(file = file)

        supplier.store("KEY-1")

        assertThat(Files.readString(file)).isEqualTo("KEY-1")
        assertThat(perms(file)).isEqualTo("rw-------")
        assertThat(perms(file.parent)).isEqualTo("rwx------")
        assertThat(supplier.apiKey()).isEqualTo("KEY-1")
        assertThat(supplier.source()).isEqualTo(KeySource.KEY_FILE)
        assertThat(filesIn(file.parent)).describedAs("no temp file left behind").containsExactly(file)
    }

    @Test
    fun `the temp file is created 0600 from the start, before any key byte is written`() {
        val seen = mutableListOf<String>()
        val supplier = store(afterTempCreated = { temp ->
            seen += perms(temp)
            assertThat(Files.size(temp)).describedAs("hook runs before the key is written").isZero()
        })

        supplier.store("KEY-1")

        assertThat(seen).containsExactly("rw-------")
    }

    @Test
    fun `the temp file is created with the 0600 attribute itself, not chmodded afterwards`() {
        val requested = mutableListOf<FileAttribute<*>>()
        val supplier = store(createTempFile = { dir, attributes ->
            requested += attributes
            Files.createTempFile(dir, ".key-", ".tmp", *attributes)
        })

        supplier.store("KEY-1")

        assertThat(requested.map { it.name() }).containsExactly("posix:permissions")
        assertThat(requested.single().value()).isEqualTo(PosixFilePermissions.fromString("rw-------"))
    }

    @Test
    fun `an existing key file with loose permissions is replaced by a 0600 file`() {
        val file = root.resolve("garmin").resolve("key")
        Files.createDirectories(file.parent)
        Files.writeString(file, "OLD")
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"))

        store(file = file).store("NEW")

        assertThat(Files.readString(file)).isEqualTo("NEW")
        assertThat(perms(file)).isEqualTo("rw-------")
    }

    @Test
    fun `a failed move leaves the old key intact and removes the temp file`() {
        val file = root.resolve("garmin").resolve("key")
        store(file = file).store("OLD")
        val failing = store(file = file, atomicMove = { _, _ -> throw IOException("disk on fire") })

        assertThatThrownBy { failing.store("NEW") }.isInstanceOf(IOException::class.java)

        assertThat(Files.readString(file)).isEqualTo("OLD")
        assertThat(filesIn(file.parent)).containsExactly(file)
    }

    @Test
    fun `the target still holds the old key until the atomic move`() {
        val file = root.resolve("garmin").resolve("key")
        store(file = file).store("OLD")
        var targetDuringMove: String? = null
        val supplier = store(file = file, atomicMove = { s, t ->
            targetDuringMove = Files.readString(t)
            assertThat(Files.readString(s)).isEqualTo("NEW")
            Files.move(s, t, StandardCopyOption.ATOMIC_MOVE)
        })

        supplier.store("NEW")

        assertThat(targetDuringMove).isEqualTo("OLD")
        assertThat(Files.readString(file)).isEqualTo("NEW")
    }

    @Test
    fun `remove deletes the key file and is idempotent`() {
        val file = root.resolve("garmin").resolve("key")
        val supplier = store(file = file)
        supplier.store("KEY-1")

        supplier.remove()
        supplier.remove()

        assertThat(file).doesNotExist()
        assertThat(supplier.apiKey()).isNull()
        assertThat(supplier.source()).isNull()
    }

    @Test
    fun `an environment key wins, reports ENVIRONMENT and refuses store and remove`() {
        val file = root.resolve("garmin").resolve("key")
        val supplier = store(env = mapOf("GARMIN_PERSONAL_API_KEY" to "ENV-KEY"), file = file)

        assertThat(supplier.source()).isEqualTo(KeySource.ENVIRONMENT)
        assertThatThrownBy { supplier.store("NEW") }.isInstanceOf(IllegalStateException::class.java)
        assertThatThrownBy { supplier.remove() }.isInstanceOf(IllegalStateException::class.java)
        assertThat(file).doesNotExist()
    }

    @Test
    fun `store uses the file named by GARMIN_PERSONAL_API_KEY_FILE`() {
        val file = root.resolve("custom").resolve("k")
        val supplier = EnvironmentOrFileApiKeySupplier(mapOf("GARMIN_PERSONAL_API_KEY_FILE" to file.toString()), root.resolve("unused"))

        supplier.store("KEY-2")

        assertThat(Files.readString(file)).isEqualTo("KEY-2")
        assertThat(root.resolve("unused")).doesNotExist()
    }

    @Test
    fun `without a key the source is null`() {
        assertThat(store().source()).isNull()
    }
}

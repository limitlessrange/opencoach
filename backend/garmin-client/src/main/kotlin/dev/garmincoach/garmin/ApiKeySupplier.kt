package dev.garmincoach.garmin

import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.ConcurrentHashMap

fun interface ApiKeySupplier {
    /** The current API key, or null when none is configured. Never cached by callers. */
    fun apiKey(): String?

    /** Human-readable origin of the key, for status messages. Never contains the key. */
    fun describeSource(): String = "the configured key source"
}

/** Where the key in use comes from. */
enum class KeySource { ENVIRONMENT, KEY_FILE }

/** Writes and removes the key. The key is write-only: nothing here returns it. */
interface ApiKeyStore {
    /** Where the current key comes from, or null when there is none. */
    fun source(): KeySource?

    /** Atomically replaces the stored key. Fails when the key is managed by the environment. */
    fun store(key: String)

    /** Deletes the stored key (no error when there is none). Fails when the key is managed by the environment. */
    fun remove()
}

/**
 * Resolves the key from `GARMIN_PERSONAL_API_KEY`, else from the file named by `GARMIN_PERSONAL_API_KEY_FILE`,
 * else from [defaultKeyFile]. Resolved on every call. A blank environment variable counts as unset.
 */
class EnvironmentOrFileApiKeySupplier(
    private val env: Map<String, String> = System.getenv(),
    private val defaultKeyFile: Path = Path.of(System.getProperty("user.home"), ".config", "garmin", "connect-personal-api-key"),
    /** Called at most once per key file that is readable by group or others. */
    private val onInsecurePermissions: (Path) -> Unit = {
        log.warn("API key file {} is readable by group or others; restrict it with chmod 600", it)
    },
    /** Test seam: creates the temp file in a directory with the given creation attributes. */
    private val createTempFile: (Path, Array<FileAttribute<*>>) -> Path = { directory, attributes ->
        Files.createTempFile(directory, ".key-", ".tmp", *attributes)
    },
    /** Test seam: called right after the temp file exists and before the key is written to it. */
    private val afterTempCreated: (Path) -> Unit = {},
    /** Test seam: moves the temp file over the target. */
    private val atomicMove: (Path, Path) -> Unit = { source, target ->
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
    },
    /** Test seam: fsyncs the directory so the rename survives a power loss. [store] treats a failure as non-fatal. */
    private val syncDirectory: (Path) -> Unit = { directory ->
        FileChannel.open(directory, StandardOpenOption.READ).use { it.force(true) }
    },
) : ApiKeySupplier, ApiKeyStore {
    /** Files already warned about: the key is resolved on every sync/status call, the warning should appear once. */
    private val warnedFiles: MutableSet<Path> = ConcurrentHashMap.newKeySet()

    override fun apiKey(): String? {
        env[KEY_VARIABLE]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return readKeyFile(keyFile())
    }

    override fun describeSource(): String =
        if (env[KEY_VARIABLE].isNullOrBlank()) "key file ${keyFile()}" else "environment variable $KEY_VARIABLE"

    override fun source(): KeySource? = when {
        isEnvironmentManaged() -> KeySource.ENVIRONMENT
        readKeyFile(keyFile()) != null -> KeySource.KEY_FILE
        else -> null
    }

    /**
     * Writes [key] to [keyFile]: a temp file in the same directory, created 0600 from the start, fsynced, then moved
     * over the target atomically. A failure leaves the previous key untouched. Needs a POSIX file system, so that
     * the key is never stored with unknown permissions.
     */
    override fun store(key: String) {
        check(!isEnvironmentManaged()) { "The key is managed by the environment variable $KEY_VARIABLE" }
        val target = keyFile().toAbsolutePath()
        val directory = checkNotNull(target.parent) { "Key file has no parent directory" }
        if (!directory.fileSystem.supportedFileAttributeViews().contains("posix")) {
            throw IOException("File system does not support POSIX permissions; refusing to store the key")
        }
        Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(DIRECTORY_PERMISSIONS))
        val temp = createTempFile(directory, arrayOf(PosixFilePermissions.asFileAttribute(FILE_PERMISSIONS)))
        try {
            afterTempCreated(temp)
            FileChannel.open(temp, StandardOpenOption.WRITE).use { channel ->
                val bytes = ByteBuffer.wrap(key.toByteArray(Charsets.UTF_8))
                while (bytes.hasRemaining()) channel.write(bytes)
                channel.force(true)
            }
            atomicMove(temp, target)
            syncDirectoryBestEffort(directory)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    /** Opening a directory for fsync is not supported everywhere (e.g. Windows); the rename itself has succeeded. */
    private fun syncDirectoryBestEffort(directory: Path) {
        try {
            syncDirectory(directory)
        } catch (_: IOException) {
            // best effort
        } catch (_: UnsupportedOperationException) {
            // best effort
        }
    }

    override fun remove() {
        check(!isEnvironmentManaged()) { "The key is managed by the environment variable $KEY_VARIABLE" }
        Files.deleteIfExists(keyFile())
    }

    private fun isEnvironmentManaged() = !env[KEY_VARIABLE].isNullOrBlank()

    /** The key file consulted when the environment variable is unset. */
    fun keyFile(): Path = env[FILE_VARIABLE]?.takeIf { it.isNotBlank() }?.let { Path.of(it) } ?: defaultKeyFile

    private fun readKeyFile(file: Path): String? {
        if (!Files.isRegularFile(file)) return null
        warnIfReadableByOthers(file)
        return try {
            Files.readString(file).trim().takeIf { it.isNotEmpty() }
        } catch (e: IOException) {
            log.warn("Cannot read API key file {}: {}", file, e.javaClass.simpleName)
            null
        }
    }

    private fun warnIfReadableByOthers(file: Path) {
        val permissions = try {
            Files.getPosixFilePermissions(file)
        } catch (_: UnsupportedOperationException) {
            return
        } catch (_: IOException) {
            return
        }
        if ((PosixFilePermission.GROUP_READ in permissions || PosixFilePermission.OTHERS_READ in permissions) &&
            warnedFiles.add(file)
        ) {
            onInsecurePermissions(file)
        }
    }

    companion object {
        const val KEY_VARIABLE = "GARMIN_PERSONAL_API_KEY"
        const val FILE_VARIABLE = "GARMIN_PERSONAL_API_KEY_FILE"
        private val FILE_PERMISSIONS = PosixFilePermissions.fromString("rw-------")
        private val DIRECTORY_PERMISSIONS = PosixFilePermissions.fromString("rwx------")
        private val log = LoggerFactory.getLogger(EnvironmentOrFileApiKeySupplier::class.java)
    }
}

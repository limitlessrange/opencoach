package dev.garmincoach.app.integrations

import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A value sealed with AES-256-GCM. */
class SealedSecret(val nonce: ByteArray, val ciphertext: ByteArray)

/**
 * AES-256-GCM with a random 96-bit nonce per value (ADR 0021 section 6.1). The additional authenticated data names the
 * owner (`user_id` and the secret's ref), so a ciphertext copied onto another row does not decrypt. Never logs or
 * returns a plaintext; failures carry a fixed message.
 */
class SecretCipher(key: ByteArray) {
    private val keySpec: SecretKeySpec

    init {
        require(key.size == KEY_BYTES) { "The secrets key is $KEY_BYTES bytes" }
        keySpec = SecretKeySpec(key.copyOf(), "AES")
    }

    fun seal(plain: String, userId: Long, ref: String): SealedSecret {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad(userId, ref))
        return SealedSecret(nonce, cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** Null when the value does not authenticate (another key, another owner, or damaged): the caller treats it as gone. */
    fun open(sealed: SealedSecret, userId: Long, ref: String): String? = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, sealed.nonce))
        cipher.updateAAD(aad(userId, ref))
        String(cipher.doFinal(sealed.ciphertext), Charsets.UTF_8)
    } catch (_: GeneralSecurityException) {
        null
    }

    private fun aad(userId: Long, ref: String) = "$userId:$ref".toByteArray(Charsets.UTF_8)

    companion object {
        const val KEY_BYTES = 32
        const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private val random = SecureRandom()
    }
}

/**
 * Why the secrets are not usable: the directory cannot be written, an existing `secrets.key` is not a key, or a set
 * `OPENCOACH_SECRETS_KEY` is not a key (fail closed: it never falls back to the file, which would orphan every secret
 * saved under the environment key).
 */
enum class SecretsReason { UNWRITABLE, INVALID_KEY_FILE, INVALID_ENV_KEY }

/** The outcome of resolving the secrets key: a [SecretCipher], or the [reason] there is none. */
sealed interface SecretsState {
    data class Ready(val cipher: SecretCipher) : SecretsState
    data class Unavailable(val reason: SecretsReason) : SecretsState
}

/**
 * Where the AES key comes from (ADR 0021 R15 item 1): `OPENCOACH_SECRETS_KEY` (base64, 32 bytes) wins; else the file
 * [keyFile] (`secrets.key` next to the owner's Garmin key file), generated on first need: 32 random bytes, base64, a
 * temp file created 0600 in the same directory (0700), fsynced and hard-linked into place (an atomic move where links
 * are unsupported), so that a second process can never replace a key the first one already used. A set but malformed
 * environment value is [SecretsReason.INVALID_ENV_KEY] (WARN, never the value; no fallback to the file); a malformed
 * existing file is never overwritten (it may still decrypt the stored secrets).
 *
 * A successful resolution is kept; a failure is retried on the next call (an operator may fix the directory).
 */
class SecretsKeyProvider(private val environmentKey: String?, private val keyFile: Path) {
    @Volatile private var resolved: SecretsState.Ready? = null

    fun state(): SecretsState {
        resolved?.let { return it }
        return synchronized(this) { resolved ?: resolve().also { if (it is SecretsState.Ready) resolved = it } }
    }

    private fun resolve(): SecretsState {
        environmentKey?.trim()?.takeIf { it.isNotEmpty() }?.let { value ->
            decode(value)?.let { return SecretsState.Ready(SecretCipher(it)) }
            log.warn("OPENCOACH_SECRETS_KEY is set but is not base64 of {} bytes; secrets stay off until it is fixed", SecretCipher.KEY_BYTES)
            return SecretsState.Unavailable(SecretsReason.INVALID_ENV_KEY)
        }
        return fromFile()
    }

    private fun fromFile(): SecretsState {
        val file = keyFile.toAbsolutePath()
        if (Files.exists(file)) return readFile(file)
        return try {
            generate(file)
            readFile(file)
        } catch (e: FileAlreadyExistsException) {
            readFile(file) // another process generated it first
        } catch (e: IOException) {
            log.warn("Cannot create the secrets key file: {}", e.javaClass.simpleName)
            SecretsState.Unavailable(SecretsReason.UNWRITABLE)
        } catch (e: UnsupportedOperationException) {
            log.warn("Cannot create the secrets key file: no POSIX permissions on this file system")
            SecretsState.Unavailable(SecretsReason.UNWRITABLE)
        }
    }

    private fun readFile(file: Path): SecretsState {
        val text = try {
            Files.readString(file).trim()
        } catch (e: IOException) {
            log.warn("Cannot read the secrets key file: {}", e.javaClass.simpleName)
            return SecretsState.Unavailable(SecretsReason.INVALID_KEY_FILE)
        }
        val key = decode(text)
        if (key == null) {
            log.warn("The secrets key file does not hold a base64 key of {} bytes; it is left as it is", SecretCipher.KEY_BYTES)
            return SecretsState.Unavailable(SecretsReason.INVALID_KEY_FILE)
        }
        return SecretsState.Ready(SecretCipher(key))
    }

    private fun generate(file: Path) {
        val directory = checkNotNull(file.parent) { "Secrets key file has no parent directory" }
        if (!directory.fileSystem.supportedFileAttributeViews().contains("posix")) throw UnsupportedOperationException()
        Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
        val temp = Files.createTempFile(directory, ".secrets-", ".tmp", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        try {
            val key = ByteArray(SecretCipher.KEY_BYTES).also(SecureRandom()::nextBytes)
            FileChannel.open(temp, StandardOpenOption.WRITE).use { channel ->
                val bytes = ByteBuffer.wrap(Base64.getEncoder().encode(key))
                while (bytes.hasRemaining()) channel.write(bytes)
                channel.force(true)
            }
            try {
                Files.createLink(file, temp) // fails when the file exists: an existing key is never replaced
            } catch (_: UnsupportedOperationException) {
                moveIfAbsent(temp, file)
            }
            syncDirectory(directory)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    /** Best effort: makes the new directory entry durable. */
    private fun syncDirectory(directory: Path) {
        try {
            FileChannel.open(directory, StandardOpenOption.READ).use { it.force(true) }
        } catch (_: IOException) {
            // not supported on this file system
        }
    }

    private fun moveIfAbsent(temp: Path, file: Path) {
        if (Files.exists(file)) throw FileAlreadyExistsException(file.toString())
        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun decode(text: String): ByteArray? = try {
        Base64.getDecoder().decode(text).takeIf { it.size == SecretCipher.KEY_BYTES }
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        val log = LoggerFactory.getLogger(SecretsKeyProvider::class.java)
    }
}

package dev.garmincoach.app.connection

import dev.garmincoach.core.model.UserId
import dev.garmincoach.garmin.ApiKeyStore
import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import dev.garmincoach.garmin.GarminPersonalApiClient
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * Every user's Garmin key, and the one client that uses it (ADR 0019 section 3 and U5). The key itself never leaves
 * the key sources: nothing here returns it.
 *
 * - The owner (the user with the lowest id, U1) keeps the existing sources: `GARMIN_PERSONAL_API_KEY` (it wins), else
 *   the key file of ADR 0002 ([ownerSupplier], [ownerStore]).
 * - Every other user: `<parent of the owner's key file>/users/<id>/connect-personal-api-key` ([userKeyFile]), read and
 *   written by the same [EnvironmentOrFileApiKeySupplier] with an EMPTY environment, so the environment variable never
 *   applies to them and the single atomic 0600/0700 writer stays the single writer.
 * - One [GarminPersonalApiClient] per user, so each user has an own token cache and pacer and a key is only ever used
 *   for its own user's calls. [keyChanged] drops it when that user's key is saved or deleted; [removeUser] when the
 *   user is deleted.
 */
class UserKeyStore(
    private val ownerSupplier: ApiKeySupplier,
    private val ownerStore: ApiKeyStore,
    private val ownerKeyFile: Path,
    /** The owner's id (lowest `app_user.id`), or null while there is no user. Asked on every call: never cached. */
    private val ownerId: () -> Long?,
    private val newClient: (ApiKeySupplier) -> GarminPersonalApiClient,
) {
    private val userSources = ConcurrentHashMap<Long, EnvironmentOrFileApiKeySupplier>()
    private val clients = ConcurrentHashMap<Long, GarminPersonalApiClient>()

    /** Makes a key write and a user's removal mutually exclusive (ADR 0019 U18), see [storeKey]. */
    private val writeLock = Any()

    /** True for the owner, whose key may come from the environment and whose messages may name server paths. */
    fun isOwner(userId: UserId): Boolean = ownerId() == userId.value

    /** Where [userId]'s key is read from. Resolved on every call (a key saved later is picked up). */
    fun supplier(userId: UserId): ApiKeySupplier = if (isOwner(userId)) ownerSupplier else userSource(userId)

    /** Where [userId]'s key is written (the one writer of ADR 0002). */
    fun store(userId: UserId): ApiKeyStore = if (isOwner(userId)) ownerStore else userSource(userId)

    /**
     * Whether a key source exists for [userId] (ADR 0019 U8 `hasGarminKey`): for the owner the environment variable or
     * the key file, for any other user only their own key file. Never reads the key out.
     */
    fun hasKey(userId: UserId): Boolean = store(userId).source() != null

    /** [userId]'s own client: created on first use, with [userId]'s key source, its own token cache and pacer. */
    fun client(userId: UserId): GarminPersonalApiClient = clients.computeIfAbsent(userId.value) { newClient(supplier(userId)) }

    /**
     * [userId]'s key was saved or deleted: drops that user's client (and its cached token), so the next call uses the
     * new key. A run that still holds the old client gets no token from the old key either.
     */
    fun keyChanged(userId: UserId) {
        clients.remove(userId.value)?.invalidateToken()
    }

    /**
     * For the admin's DELETE of a user (ADR 0019 section 6 and U5): drops the user's client and deletes their key file
     * and their `users/<id>` directory. Idempotent; safe to call before or after the user's row is deleted. Never for
     * the owner (U8 OWNER_PROTECTED): the owner's environment key and key file are never removed here.
     */
    fun removeUser(userId: UserId): Unit = synchronized(writeLock) { removeUserLocked(userId) }

    /**
     * ADR 0019 U19.3: removes every `users/<id>` key directory whose user no longer exists (an admin DELETE whose key
     * cleanup failed, a database restored without that user), each through the same locked removal as [removeUser]
     * and with the existence check under that lock, so a concurrent key save is never undone. Only directory names
     * that are a user id as [userKeyFile] writes it are looked at: anything else under `users/`, and the owner's key
     * file next to `users/`, is never touched. A failure is logged per id and the sweep goes on. Logs ids only.
     * Returns the ids whose directory was removed.
     */
    fun sweepOrphans(userExists: (Long) -> Boolean): List<Long> {
        val root = usersRoot(ownerKeyFile)
        if (Files.isSymbolicLink(root)) {
            log.warn("The users key directory is a symbolic link: not sweeping through it")
            return emptyList()
        }
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        val ids = Files.list(root).use { entries ->
            entries.toList().mapNotNull { entry ->
                val name = entry.fileName.toString()
                val directory = Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(entry)
                name.toLongOrNull()?.takeIf { directory && it > 0 && it.toString() == name }
            }
        }
        val removed = ids.sorted().filter { id ->
            try {
                synchronized(writeLock) {
                    if (userExists(id)) {
                        false
                    } else {
                        removeUserLocked(UserId(id))
                        true
                    }
                }
            } catch (e: Exception) {
                // The lookup itself may have failed: the user is not known to be deleted.
                log.error("Could not sweep the key directory of user {}: {}", id, e.javaClass.simpleName)
                false
            }
        }
        if (removed.isNotEmpty()) log.info("Removed the key directories of {} deleted users: {}", removed.size, removed)
        return removed
    }

    private fun removeUserLocked(userId: UserId) {
        require(!isOwner(userId)) { "The owner's key is never removed with a user" }
        forget(userId)
        val directory = userKeyFile(ownerKeyFile, userId.value).parent
        // A linked `users` directory would make the walk below delete files wherever the link points.
        check(!Files.isSymbolicLink(directory.parent)) { "The users key directory is a symbolic link: not removing through it" }
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return
        // Only this user's own directory: the key file and any temp file a failed write left behind. Without
        // FOLLOW_LINKS a link (also the directory itself) is deleted as a link, never followed.
        Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder<Path>()).forEach { Files.deleteIfExists(it) } }
        log.info("Removed the Garmin key of user {}", userId)
    }

    /**
     * Writes [userId]'s key only if [stillExists] holds at that moment, under the same lock as [removeUser] (ADR 0019
     * U18). The admin's DELETE removes the row before it calls [removeUser], so a save that was already past the
     * AuthFilter either writes first (and the removal deletes the file) or sees the user gone and writes nothing.
     * Returns false when the user is gone; the key source and client that the refused save created for that user are
     * dropped again then (U19.5), so a deleted user leaves nothing behind in memory either.
     */
    fun storeKey(userId: UserId, key: String, stillExists: () -> Boolean): Boolean = synchronized(writeLock) {
        if (stillExists()) {
            store(userId).store(key)
            true
        } else {
            forget(userId)
            false
        }
    }

    /** Drops [userId]'s client (and its token) and key source from memory; touches no file. */
    private fun forget(userId: UserId) {
        keyChanged(userId)
        userSources.remove(userId.value)
    }

    /** Whether this store holds anything in memory for [userId] (a key source or a client). For tests of U19.5. */
    internal fun holdsInMemory(userId: UserId): Boolean = userSources.containsKey(userId.value) || clients.containsKey(userId.value)

    private fun userSource(userId: UserId): EnvironmentOrFileApiKeySupplier = userSources.computeIfAbsent(userId.value) { id ->
        EnvironmentOrFileApiKeySupplier(
            env = emptyMap(),
            defaultKeyFile = userKeyFile(ownerKeyFile, id),
            // Logged without the path (U5: nothing about a non-owner's key mentions server paths).
            onInsecurePermissions = { log.warn("The Garmin key file of user {} is readable by group or others; restrict it with chmod 600", id) },
        )
    }

    companion object {
        const val KEY_FILE_NAME = "connect-personal-api-key"
        private val log = LoggerFactory.getLogger(UserKeyStore::class.java)

        /**
         * `<parent of [ownerKeyFile]>/users/<userId>/connect-personal-api-key`. Takes only a positive Long, so a user id
         * can never name another path.
         */
        fun userKeyFile(ownerKeyFile: Path, userId: Long): Path {
            require(userId > 0) { "A user id is positive" }
            return usersRoot(ownerKeyFile).resolve(userId.toString()).resolve(KEY_FILE_NAME)
        }

        /** `<parent of [ownerKeyFile]>/users`: the directory that holds one directory per non-owner user. */
        private fun usersRoot(ownerKeyFile: Path): Path {
            val parent = checkNotNull(ownerKeyFile.toAbsolutePath().parent) { "The key file has no parent directory" }
            return parent.resolve("users")
        }
    }
}

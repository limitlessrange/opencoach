package dev.garmincoach.app.connection

import dev.garmincoach.core.model.UserId
import dev.garmincoach.garmin.ApiKeySupplier
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import dev.garmincoach.garmin.GarminClientConfig
import dev.garmincoach.garmin.GarminPersonalApiClient
import dev.garmincoach.garmin.KeySource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

private const val ENV_KEY = "ENV-KEY-1c9e"
private const val KEY_B = "TEST-KEY-B-2d4f"

/** ADR 0019 U5: where each user's key lives, who may use the environment, and one client per user. Temp dir only. */
class UserKeyStoreTest {
    @TempDir
    lateinit var dir: Path

    private val owner = UserId(1)
    private val b = UserId(2)
    private val c = UserId(3)
    private val ownerKeyFile get() = dir.resolve("garmin").resolve("connect-personal-api-key")

    /** Which supplier each client was created with, in creation order. */
    private val created = mutableListOf<ApiKeySupplier>()

    private fun store(env: Map<String, String> = emptyMap()): UserKeyStore {
        val ownerSource = EnvironmentOrFileApiKeySupplier(env, ownerKeyFile)
        return UserKeyStore(ownerSource, ownerSource, ownerKeyFile, { owner.value }) { supplier ->
            created += supplier
            GarminPersonalApiClient(GarminClientConfig(baseUrl = URI.create("http://127.0.0.1:9")), supplier)
        }
    }

    @Test
    @Timeout(20)
    fun `a removal waits for a key write in flight and deletes the file after it, a write after the removal writes nothing (U18)`() {
        val keys = store()
        val file = UserKeyStore.userKeyFile(ownerKeyFile, b.value)
        val checking = CountDownLatch(1)
        val release = CountDownLatch(1)

        Executors.newVirtualThreadPerTaskExecutor().use { threads ->
            // The save has checked that the user exists and holds the lock while it writes.
            val write = threads.submit<Boolean> { keys.storeKey(b, KEY_B) { checking.countDown(); release.await(); true } }
            assertThat(checking.await(5, TimeUnit.SECONDS)).isTrue()
            val removal = threads.submit { keys.removeUser(b) }

            assertThatThrownBy { removal.get(300, TimeUnit.MILLISECONDS) }
                .describedAs("the removal waits for the write").isInstanceOf(TimeoutException::class.java)
            release.countDown()
            assertThat(write.get(5, TimeUnit.SECONDS)).isTrue()
            removal.get(5, TimeUnit.SECONDS)
        }
        assertThat(file).describedAs("the removal ran after the write").doesNotExist()

        // The row is gone now: a save that comes later writes nothing.
        assertThat(keys.storeKey(b, KEY_B) { false }).isFalse()
        assertThat(file).doesNotExist()
    }

    @Test
    fun `a non-owner's key is written to users-id under the owner's key directory, 0600 in a 0700 directory`() {
        val keys = store()

        keys.store(b).store(KEY_B)

        val file = dir.resolve("garmin").resolve("users").resolve("2").resolve("connect-personal-api-key")
        assertThat(file).hasContent(KEY_B)
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------")
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file.parent))).isEqualTo("rwx------")
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file.parent.parent))).isEqualTo("rwx------")
        assertThat(keys.supplier(b).apiKey()).isEqualTo(KEY_B)
        assertThat(keys.supplier(c).apiKey()).isNull()
        assertThat(keys.supplier(owner).apiKey()).describedAs("the owner's key file is another file").isNull()
        assertThat(ownerKeyFile).doesNotExist()
    }

    @Test
    fun `the environment variable is the owner's key only, and never makes another user's key environment-managed`() {
        val keys = store(env = mapOf(EnvironmentOrFileApiKeySupplier.KEY_VARIABLE to ENV_KEY))

        assertThat(keys.supplier(owner).apiKey()).isEqualTo(ENV_KEY)
        assertThat(keys.store(owner).source()).isEqualTo(KeySource.ENVIRONMENT)
        assertThat(keys.supplier(b).apiKey()).isNull()
        assertThat(keys.store(b).source()).isNull()

        keys.store(b).store(KEY_B)

        assertThat(keys.store(b).source()).isEqualTo(KeySource.KEY_FILE)
        assertThat(keys.supplier(b).apiKey()).isEqualTo(KEY_B)
        assertThat(keys.supplier(owner).apiKey()).isEqualTo(ENV_KEY)
    }

    @Test
    fun `each user gets one own client with their own key source, and keyChanged drops only that user's client`() {
        val keys = store()

        val clientB = keys.client(b)
        val clientC = keys.client(c)

        assertThat(keys.client(b)).isSameAs(clientB)
        assertThat(clientC).isNotSameAs(clientB)
        assertThat(created).hasSize(2)

        keys.keyChanged(b)

        assertThat(keys.client(b)).isNotSameAs(clientB)
        assertThat(keys.client(c)).isSameAs(clientC)
        assertThat(created).hasSize(3)
    }

    @Test
    fun `removeUser deletes the user's key file and directory, drops the client, and leaves the others alone`() {
        val keys = store()
        keys.store(owner).store("OWNER-KEY")
        keys.store(b).store(KEY_B)
        keys.store(c).store("TEST-KEY-C")
        val clientB = keys.client(b)
        val userDirectory = dir.resolve("garmin").resolve("users").resolve("2")
        Files.writeString(userDirectory.resolve(".key-left-over.tmp"), "x") // a temp file a failed write left behind

        keys.removeUser(b)

        assertThat(userDirectory).doesNotExist()
        assertThat(keys.supplier(b).apiKey()).isNull()
        assertThat(keys.client(b)).isNotSameAs(clientB)
        assertThat(keys.supplier(c).apiKey()).isEqualTo("TEST-KEY-C")
        assertThat(keys.supplier(owner).apiKey()).isEqualTo("OWNER-KEY")
        keys.removeUser(b) // idempotent
    }

    @Test
    fun `a user's key file is users slash id next to the owner's key file, for a positive id only`() {
        assertThat(UserKeyStore.userKeyFile(ownerKeyFile, 3))
            .isEqualTo(dir.resolve("garmin").resolve("users").resolve("3").resolve("connect-personal-api-key"))
        for (id in listOf(0L, -1L, Long.MIN_VALUE)) {
            assertThatThrownBy { UserKeyStore.userKeyFile(ownerKeyFile, id) }.isInstanceOf(IllegalArgumentException::class.java)
        }
    }

    @Test
    fun `the owner has a key from the environment or the key file, any other user only from their own file`() {
        assertThat(store().hasKey(owner)).isFalse()
        assertThat(store(mapOf(EnvironmentOrFileApiKeySupplier.KEY_VARIABLE to ENV_KEY)).hasKey(owner)).isTrue()
        assertThat(store(mapOf(EnvironmentOrFileApiKeySupplier.KEY_VARIABLE to ENV_KEY)).hasKey(b)).describedAs("env is the owner's").isFalse()

        Files.createDirectories(ownerKeyFile.parent)
        Files.writeString(ownerKeyFile, "owner-key")
        assertThat(store().hasKey(owner)).isTrue()
        assertThat(store().hasKey(b)).isFalse()

        val fileB = UserKeyStore.userKeyFile(ownerKeyFile, b.value)
        Files.createDirectories(fileB.parent)
        Files.writeString(fileB, "  ")
        assertThat(store().hasKey(b)).describedAs("blank is no key").isFalse()
        Files.writeString(fileB, KEY_B)
        assertThat(store().hasKey(b)).isTrue()
        assertThat(store().hasKey(c)).isFalse()
    }

    @Test
    fun `removeUser never follows a link out of the user's directory and is fine when the directory is absent`() {
        val keys = store()
        val five = UserId(5)
        keys.removeUser(five)

        val elsewhere = Files.createDirectories(dir.resolve("elsewhere"))
        Files.writeString(elsewhere.resolve("keep"), "keep")
        val fileFive = UserKeyStore.userKeyFile(ownerKeyFile, five.value)
        Files.createDirectories(fileFive.parent)
        Files.writeString(fileFive, "user-key")
        Files.createSymbolicLink(fileFive.parent.resolve("link"), elsewhere)
        val fileSix = UserKeyStore.userKeyFile(ownerKeyFile, 6)
        Files.createDirectories(fileSix.parent)
        Files.writeString(fileSix, "other-key")

        keys.removeUser(five)

        assertThat(fileFive.parent).doesNotExist()
        assertThat(elsewhere.resolve("keep")).exists()
        assertThat(fileSix).exists()
    }

    @Test
    fun `removeUser of a user whose directory is itself a link removes the link only`() {
        val keys = store()
        val elsewhere = Files.createDirectories(dir.resolve("elsewhere"))
        Files.writeString(elsewhere.resolve("keep"), "keep")
        val directory = UserKeyStore.userKeyFile(ownerKeyFile, 7).parent
        Files.createDirectories(directory.parent)
        Files.createSymbolicLink(directory, elsewhere)

        keys.removeUser(UserId(7))

        assertThat(directory).doesNotExist()
        assertThat(elsewhere.resolve("keep")).hasContent("keep")
    }

    @Test
    fun `removeUser refuses to delete through a users directory that is itself a link`() {
        val keys = store()
        val elsewhere = Files.createDirectories(dir.resolve("elsewhere").resolve("8"))
        Files.writeString(elsewhere.resolve("connect-personal-api-key"), "not-ours")
        Files.createDirectories(ownerKeyFile.parent)
        Files.createSymbolicLink(ownerKeyFile.parent.resolve("users"), elsewhere.parent)

        assertThatThrownBy { keys.removeUser(UserId(8)) }.isInstanceOf(IllegalStateException::class.java)

        assertThat(elsewhere.resolve("connect-personal-api-key")).hasContent("not-ours")
    }

    @Test
    fun `removeUser refuses the owner, whose key and key file are never removed with a user`() {
        val keys = store()
        keys.store(owner).store("OWNER-KEY")

        assertThatThrownBy { keys.removeUser(owner) }.isInstanceOf(IllegalArgumentException::class.java)

        assertThat(ownerKeyFile).hasContent("OWNER-KEY")
    }

    // ----------------------------------------------------------------------------------- U19.3 orphan sweep (Z4)

    @Test
    fun `the sweep removes the key directories of users without a row, and keeps the owner's key, live users and other names`() {
        val keys = store()
        keys.store(owner).store("OWNER-KEY")
        keys.store(b).store(KEY_B)
        keys.store(UserId(7)).store("TEST-KEY-7")
        keys.store(UserId(9)).store("TEST-KEY-9")
        val users = ownerKeyFile.parent.resolve("users")
        Files.writeString(users.resolve("9").resolve(".key-left-over.tmp"), "x")
        val notAnId = Files.createDirectories(users.resolve("backup"))
        Files.writeString(notAnId.resolve("connect-personal-api-key"), "keep")
        val padded = Files.createDirectories(users.resolve("007"))
        Files.writeString(padded.resolve("connect-personal-api-key"), "keep")
        Files.writeString(users.resolve("3"), "a file, not a directory")
        val asked = mutableListOf<Long>()
        val client9 = keys.client(UserId(9))

        val removed = keys.sweepOrphans { id -> asked += id; id == owner.value || id == b.value }

        assertThat(removed).containsExactly(7L, 9L)
        assertThat(asked).describedAs("only directories named by a canonical positive id are looked up").containsExactly(2L, 7L, 9L)
        assertThat(users.resolve("7")).doesNotExist()
        assertThat(users.resolve("9")).doesNotExist()
        assertThat(users.resolve("3")).hasContent("a file, not a directory")
        assertThat(keys.client(UserId(9))).describedAs("the orphan's client is dropped too").isNotSameAs(client9)
        assertThat(ownerKeyFile).hasContent("OWNER-KEY")
        assertThat(keys.supplier(b).apiKey()).isEqualTo(KEY_B)
        assertThat(notAnId.resolve("connect-personal-api-key")).hasContent("keep")
        assertThat(padded.resolve("connect-personal-api-key")).hasContent("keep")
        assertThat(keys.sweepOrphans { id -> id == owner.value || id == b.value }).describedAs("a second sweep").isEmpty()
    }

    @Test
    fun `the sweep never touches the owner's key file, also when no user exists at all, and is fine without a users directory`() {
        val ownerSource = EnvironmentOrFileApiKeySupplier(emptyMap(), ownerKeyFile)
        val keys = UserKeyStore(ownerSource, ownerSource, ownerKeyFile, { null }) { supplier ->
            GarminPersonalApiClient(GarminClientConfig(baseUrl = URI.create("http://127.0.0.1:9")), supplier)
        }
        assertThat(keys.sweepOrphans { false }).describedAs("no users directory yet").isEmpty()
        ownerSource.store("OWNER-KEY") // the owner's own file (with no user row, nobody is the owner yet)
        Files.createDirectories(ownerKeyFile.parent.resolve("users").resolve("1"))

        assertThat(keys.sweepOrphans { false }).containsExactly(1L)

        assertThat(ownerKeyFile).hasContent("OWNER-KEY")
        assertThat(ownerKeyFile.parent.resolve("users")).isEmptyDirectory()
    }

    @Test
    fun `the sweep refuses a users directory that is a link, and goes on after a failing lookup`() {
        val keys = store()
        val elsewhere = Files.createDirectories(dir.resolve("elsewhere").resolve("8"))
        Files.writeString(elsewhere.resolve("connect-personal-api-key"), "not-ours")
        Files.createDirectories(ownerKeyFile.parent)
        val link = Files.createSymbolicLink(ownerKeyFile.parent.resolve("users"), elsewhere.parent)

        assertThat(keys.sweepOrphans { false }).isEmpty()
        assertThat(elsewhere.resolve("connect-personal-api-key")).hasContent("not-ours")

        Files.delete(link)
        Files.createDirectories(ownerKeyFile.parent.resolve("users").resolve("4"))
        Files.createDirectories(ownerKeyFile.parent.resolve("users").resolve("5"))
        assertThat(keys.sweepOrphans { id -> check(id != 4L) { "database down" }; false }).containsExactly(5L)
        assertThat(ownerKeyFile.parent.resolve("users").resolve("4")).exists()
    }

    // ----------------------------------------------------------------------------------- U19.5 refused save (Z7)

    @Test
    fun `a save refused for a deleted user drops the key source and client that the save created, and writes nothing`() {
        val keys = store()
        keys.client(b) // the save's key check creates the client first
        assertThat(keys.store(b).source()).isNull() // ... and the environment check the key source
        assertThat(keys.holdsInMemory(b)).isTrue()

        assertThat(keys.storeKey(b, KEY_B) { false }).isFalse()

        assertThat(keys.holdsInMemory(b)).describedAs("nothing of the deleted user stays in memory").isFalse()
        assertThat(UserKeyStore.userKeyFile(ownerKeyFile, b.value)).doesNotExist()
    }
}

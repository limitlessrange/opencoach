package dev.garmincoach.app.scheduling

import dev.garmincoach.app.config.SyncProperties
import dev.garmincoach.app.connection.UserKeyStore
import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.sync.SyncAvailability
import dev.garmincoach.garmin.EnvironmentOrFileApiKeySupplier
import dev.garmincoach.garmin.GarminClientConfig
import dev.garmincoach.garmin.GarminPersonalApiClient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.URI
import java.nio.file.Path

/** ADR 0019 U5/U6: whose sync may run, and what a user without a key is told. */
class UserSyncAvailabilityTest {
    @TempDir
    lateinit var dir: Path

    private val owner = UserId(1)
    private val b = UserId(2)
    private val users = FakeSyncUsers(listOf(owner, b))
    private val ownerKeyFile get() = dir.resolve("garmin").resolve("connect-personal-api-key")

    private fun availability(enabled: Boolean = true): UserSyncAvailability {
        val ownerSource = EnvironmentOrFileApiKeySupplier(emptyMap(), ownerKeyFile)
        val keys = UserKeyStore(ownerSource, ownerSource, ownerKeyFile, { users.ownerId()?.value }) {
            GarminPersonalApiClient(GarminClientConfig(baseUrl = URI.create("http://127.0.0.1:9")), it)
        }
        return UserSyncAvailability(SyncProperties(enabled = enabled), users, keys)
    }

    @Test
    fun `a non-owner without a key is told to enter one in Settings, with no environment variable or server path`() {
        val reason = (availability().check(b) as SyncAvailability.Disabled).reason

        assertThat(reason).isEqualTo("No Garmin key yet: enter yours in Settings.")
        assertThat(reason).doesNotContain(EnvironmentOrFileApiKeySupplier.KEY_VARIABLE).doesNotContain(dir.toString()).doesNotContain("/")
    }

    @Test
    fun `the owner without a key is told about the environment variable and the key file, as before`() {
        val reason = (availability().check(owner) as SyncAvailability.Disabled).reason

        assertThat(reason).isEqualTo(
            "No Garmin Personal API key found. Set GARMIN_PERSONAL_API_KEY or create key file $ownerKeyFile",
        )
    }

    @Test
    fun `a user with their own key file is enabled, independent of the other users`() {
        val availability = availability()
        UserKeyStore.userKeyFile(ownerKeyFile, b.value).also {
            it.parent.toFile().mkdirs()
            it.toFile().writeText("TEST-KEY-B")
        }

        assertThat(availability.check(b)).isEqualTo(SyncAvailability.Enabled)
        assertThat(availability.check(owner)).isInstanceOf(SyncAvailability.Disabled::class.java)
    }

    @Test
    fun `a disabled or deleted user is not available, whatever their key`() {
        val availability = availability()
        UserKeyStore.userKeyFile(ownerKeyFile, b.value).also {
            it.parent.toFile().mkdirs()
            it.toFile().writeText("TEST-KEY-B")
        }
        users.enabled = listOf(owner)
        users.disabled = listOf(b)

        assertThat(availability.check(b)).isEqualTo(SyncAvailability.Disabled(UserSyncAvailability.USER_UNAVAILABLE))
        assertThat(availability.check(UserId(99))).isEqualTo(SyncAvailability.Disabled(UserSyncAvailability.USER_UNAVAILABLE))
    }

    @Test
    fun `sync switched off by configuration wins`() {
        assertThat(availability(enabled = false).check(b))
            .isEqualTo(SyncAvailability.Disabled("Sync is disabled by configuration (garmincoach.sync.enabled=false)"))
    }
}

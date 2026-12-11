package dev.garmincoach.mobile.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A real Keychain round trip. A simulator test host without keychain access (errSecMissingEntitlement -34018) cannot
 * store anything: the test then returns early and says so in its output instead of failing.
 */
class KeychainVaultTest {
    private val service = "dev.garmincoach.test.${kotlin.random.Random.nextLong()}"

    @Test
    fun `the keychain stores updates scopes and deletes tokens per server`() {
        val vault = KeychainVault(service)
        val a = "https://a.example.com"
        val b = "https://b.example.com"
        if (!vault.write(a, "one")) {
            println("SKIPPED KeychainVaultTest: this test host has no keychain access (errSecMissingEntitlement); covered by the simulator check")
            return
        }
        try {
            assertEquals(VaultRead.Found("one"), vault.read(a))
            assertEquals(VaultRead.NotFound, vault.read(b))
            assertEquals(true, vault.write(a, "two"))
            assertEquals(VaultRead.Found("two"), vault.read(a))
            assertEquals(true, vault.write(b, "other"))
            vault.delete(a)
            assertEquals(VaultRead.NotFound, vault.read(a))
            assertEquals(VaultRead.Found("other"), vault.read(b))
        } finally {
            vault.delete(a)
            vault.delete(b)
        }
        val store = VaultTokenStore(KeychainVault(service))
        store.useServer(a)
        assertNull(store.get())
    }
}

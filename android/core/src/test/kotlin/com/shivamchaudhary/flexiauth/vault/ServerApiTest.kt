package com.shivamchaudhary.flexiauth.vault

import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Runs against a real sync server when FLEXIVAULT_TEST_SERVER is set (scripts/test-native-server.mjs). */
class ServerApiTest {
    private val url = System.getenv("FLEXIVAULT_TEST_SERVER")
    @Before fun needsServer() = assumeTrue(!url.isNullOrEmpty())

    @Test fun twoDevicesSyncThroughTheServer() = runBlocking {
        val api = ServerApi(url)
        assertTrue(api.serverInfo().registrationOpen)
        val email = "${UUID.randomUUID()}@example.com"
        val salt = VaultCrypto.createKdfSalt()
        val keys = VaultCrypto.deriveKeys("master password", salt, 50_000)
        val first = api.register(email, keys.authHash, salt, 50_000)

        val prelogin = api.prelogin(email)
        val again = VaultCrypto.deriveKeys("master password", prelogin.kdfSalt, prelogin.kdfIterations)
        val second = api.login(email, again.authHash)
        val wrong = VaultCrypto.deriveKeys("other", salt, 50_000).authHash
        assertEquals("invalid_credentials",
            assertThrows(ApiException::class.java) { api.login(email, wrong) }.code)

        fun item(id: String, at: Long) = VaultItem(id = id, type = "login", name = "Zoë $id", password = "p", updatedAt = at)
        val a = VaultSync.sync(api.remote(first.token), keys.encryptionKey, 0, listOf(item("device-a", 1000)), true)
        // A stale push from the other device must surface the conflict, not overwrite.
        val conflict = assertThrows(RevisionMismatch::class.java) { api.putVault(second.token, 0, emptyList()) }
        assertEquals(1000L, conflict.current.items.single().updatedAt)
        val b = VaultSync.sync(api.remote(second.token), again.encryptionKey, 0, listOf(item("device-b", 2000)), true)
        assertEquals(listOf("device-b", "device-a"), b.items.map { it.id })
        val pulled = VaultSync.sync(api.remote(first.token), keys.encryptionKey, a.revision, a.items, false)
        assertEquals(setOf("device-a", "device-b"), pulled.items.map { it.id }.toSet())

        val secret = OtpAuth.parse(api.setupTotp(first.token))
        api.enableTotp(first.token, Otp.totp(secret))
        assertEquals("totp_required",
            assertThrows(ApiException::class.java) { api.login(email, keys.authHash) }.code)
        assertTrue(api.login(email, keys.authHash, Otp.totp(secret)).totpEnabled)
    }
}

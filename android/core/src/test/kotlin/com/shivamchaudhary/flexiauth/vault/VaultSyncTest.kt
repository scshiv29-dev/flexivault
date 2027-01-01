package com.shivamchaudhary.flexiauth.vault

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultSyncTest {
    private val key = ByteArray(32) { it.toByte() }
    private fun item(id: String, at: Long) = VaultItem(id = id, type = "login", name = id, updatedAt = at)
    private fun row(item: VaultItem) = StoredItem(item.id, VaultCrypto.encryptItem(key, item), item.updatedAt)

    private class FakeRemote(var vault: RemoteVault, var beforePut: FakeRemote.() -> Unit = {}) : VaultRemote {
        override suspend fun get() = vault
        override suspend fun put(baseRevision: Long, items: List<StoredItem>): Long {
            beforePut()
            if (baseRevision != vault.revision) throw RevisionMismatch(vault)
            vault = RemoteVault(baseRevision + 1, items)
            return vault.revision
        }
    }

    @Test fun cleanVaultTakesRemoteAsIs() = runBlocking {
        val remote = FakeRemote(RemoteVault(4, listOf(row(item("remote", 1)))))
        val result = VaultSync.sync(remote, key, 3, listOf(item("stale", 9)), dirty = false)
        assertEquals(listOf("remote"), result.items.map { it.id })
        assertEquals(4L, result.revision)
    }

    @Test fun conflictMergesAndRetries() = runBlocking {
        var raced = false
        val remote = FakeRemote(RemoteVault(1, emptyList())) {
            if (!raced) { raced = true; vault = RemoteVault(2, listOf(row(item("other-device", 5)))) }
        }
        val result = VaultSync.sync(remote, key, 1, listOf(item("mine", 6)), dirty = true)
        assertTrue(result.pushed)
        assertEquals(listOf("mine", "other-device"), remote.vault.items.map { it.id })
    }

    @Test fun wrongKeyNeverPushes() {
        val remote = FakeRemote(RemoteVault(1, listOf(row(item("a", 1)))))
        assertThrows(VaultDecryptException::class.java) {
            runBlocking { VaultSync.sync(remote, ByteArray(32), 1, listOf(item("b", 2)), dirty = true) }
        }
        assertEquals(1L, remote.vault.revision)
    }
}

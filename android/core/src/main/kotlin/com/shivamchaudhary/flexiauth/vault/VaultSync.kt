package com.shivamchaudhary.flexiauth.vault

data class StoredItem(val id: String, val data: String, val updatedAt: Long)
data class RemoteVault(val revision: Long, val items: List<StoredItem>)

class VaultDecryptException :
    Exception("This vault was encrypted with a different master password")

/** Thrown by [VaultRemote.put] when another device wrote first. */
class RevisionMismatch(val current: RemoteVault) : Exception("Vault changed on another device")
class SyncConflictException : Exception("Could not sync because the vault kept changing. Try again.")

interface VaultRemote {
    suspend fun get(): RemoteVault
    /** Returns the new revision. */
    suspend fun put(baseRevision: Long, items: List<StoredItem>): Long
}

data class SyncResult(val items: List<VaultItem>, val revision: Long, val pushed: Boolean)

/** Last-write-wins sync; mirrors lib/vault/sync.ts. */
object VaultSync {
    private const val ATTEMPTS = 4

    fun merge(local: List<VaultItem>, remote: List<VaultItem>): List<VaultItem> {
        val byId = LinkedHashMap<String, VaultItem>()
        for (item in local) byId[item.id] = item
        for (item in remote) {
            val existing = byId[item.id]
            if (existing == null || item.updatedAt > existing.updatedAt) byId[item.id] = item
        }
        return byId.values.sortedByDescending { it.updatedAt }
    }

    suspend fun sync(
        remote: VaultRemote,
        key: ByteArray,
        revision: Long,
        items: List<VaultItem>,
        dirty: Boolean,
    ): SyncResult {
        var server = remote.get()
        val remoteItems = decryptAll(key, server.items)
        if (!dirty && server.revision >= revision) return SyncResult(remoteItems, server.revision, false)

        var merged = merge(items, remoteItems)
        repeat(ATTEMPTS) {
            val rows = merged.map { StoredItem(it.id, VaultCrypto.encryptItem(key, it), it.updatedAt) }
            try {
                return SyncResult(merged, remote.put(server.revision, rows), true)
            } catch (conflict: RevisionMismatch) {
                server = conflict.current
                merged = merge(merged, decryptAll(key, server.items))
            }
        }
        throw SyncConflictException()
    }

    private fun decryptAll(key: ByteArray, rows: List<StoredItem>): List<VaultItem> = rows.map {
        try {
            VaultCrypto.decryptItem(key, it.data)
        } catch (_: Exception) {
            throw VaultDecryptException()
        }
    }
}

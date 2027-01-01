package com.shivamchaudhary.flexiauth.vault

import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Keys of the `vault_meta` table, shared with the React Native app. */
object Meta {
    const val KDF_SALT = "vault.kdfSalt"
    const val KDF_ITERATIONS = "vault.kdfIterations"
    const val KEY_CHECK = "vault.keyCheck"
    const val CREATED_AT = "vault.createdAt"
    const val LEGACY_IMPORTED = "vault.legacyImported"
    const val DIRTY = "vault.dirty"
    const val LAST_SYNCED_AT = "vault.lastSyncedAt"
    const val SERVER_URL = "server.url"
    const val SERVER_EMAIL = "server.email"
    const val SERVER_REVISION = "server.revision"
    const val SERVER_TOTP = "server.totpEnabled"
    const val AUTO_LOCK = "settings.autoLockMinutes"
    const val BIOMETRICS = "settings.biometricsEnabled"
    const val AUTOFILL = "settings.autofillEnabled"
    const val THEME = "settings.themeMode"
}

data class LegacyEntry(val secret: String, val issuer: String, val label: String, val digits: Int, val period: Int)

/** The on-device database. Every call blocks; item and metadata writes in one call are atomic. */
interface VaultStore {
    fun meta(): Map<String, String>
    fun items(): List<StoredItem>
    fun save(items: List<StoredItem> = emptyList(), meta: Map<String, String> = emptyMap())
    fun replaceAll(items: List<StoredItem>, meta: Map<String, String> = emptyMap())
    fun wipe()
    /** Codes saved by the authenticator app that preceded the vault. */
    fun legacyEntries(): List<LegacyEntry>
}

/** Small Keystore-protected values. Reads return null when a value is missing or unreadable. */
interface SecretStore {
    fun get(name: String): String?
    fun set(name: String, value: String?)

    companion object {
        const val TOKEN = "flexivault.token"
        const val BIOMETRIC_KEY = "flexivault.biometric_key"
    }
}

/** The autofill service and passkey provider, which run without the vault key. */
interface DeviceServices {
    fun lockAutofill()
    fun writeAutofill(payload: String)
    fun clearAutofill()
    /** Lets the locked-form overlay unlock with biometrics; null removes it. */
    fun setAutofillKey(key: ByteArray?)
    fun pendingSaves(): String
    /** Null clears the whole queue, including rows that cannot be read. */
    fun clearPendingSaves(ids: Set<String>?)
    fun pendingPasskeys(): String
    fun clearPendingPasskeys(credentialIds: Set<String>)
    fun syncPasskeys(payload: String)
    fun clearPasskeys()
}

class VaultException(val code: String, message: String) : Exception(message)

enum class VaultStatus { Loading, Onboarding, Locked, Unlocked }
enum class SyncStatus { Idle, Syncing, Success, Error }

data class VaultSettings(
    val autoLockMinutes: Int = 5, val biometrics: Boolean = false, val autofill: Boolean = false, val theme: String = "system",
)

data class ServerSession(
    val url: String, val email: String, val token: String, val revision: Long, val totpEnabled: Boolean,
) {
    override fun toString() = "ServerSession($url)"
}

data class VaultState(
    val status: VaultStatus = VaultStatus.Loading,
    /** Live items only, favourites first. Empty whenever the vault is locked. */
    val items: List<VaultItem> = emptyList(),
    val settings: VaultSettings = VaultSettings(),
    val session: ServerSession? = null,
    val syncStatus: SyncStatus = SyncStatus.Idle,
    val syncError: String? = null,
    val lastSyncedAt: Long = 0,
    val legacyCount: Int = 0,
) {
    override fun toString() = "VaultState($status, ${items.size} items)"
}

enum class ConnectMode { SignedIn, Created, Replaced }

data class ConnectInput(
    val url: String, val email: String, val password: String, val totpCode: String? = null, val inviteCode: String? = null,
    val createIfMissing: Boolean = false, val replaceLocal: Boolean = false,
    /** First sign-in on a device that has no vault yet. */
    val fresh: Boolean = false,
)

/**
 * Owns the vault key and decrypted items. Mirrors lib/state/vault-provider.tsx.
 *
 * State is confined to [scope]'s single-threaded dispatcher, and blocking work
 * runs on [io]. Changes to items go through [writes], so a row, its dirty flag
 * and the in-memory copy always move together and a sync cannot overwrite an
 * edit that is halfway through being saved. Public calls run in [scope], so
 * closing the screen that started one cannot interrupt it.
 */
class VaultRepository(
    private val store: VaultStore,
    private val secrets: SecretStore,
    private val device: DeviceServices,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    /** Monotonic milliseconds that keep counting while the device sleeps. */
    private val uptime: () -> Long,
    private val now: () -> Long = System::currentTimeMillis,
    private val syncDelayMs: Long = 1500,
    private val mirrorDelayMs: Long = 300,
) {
    private val mutableState = MutableStateFlow(VaultState())
    val state: StateFlow<VaultState> = mutableState.asStateFlow()

    private val writes = Mutex()
    private var key: ByteArray? = null
    /** Includes tombstones, which [VaultState.items] leaves out. */
    private var all: List<VaultItem> = emptyList()
    private var dirty = false
    private var mutation = 0L
    private var legacy: List<LegacyEntry> = emptyList()
    private var backgroundedAt: Long? = null
    private var syncTimer: Job? = null
    private var mirrorTimer: Job? = null
    private var syncing: Deferred<Unit>? = null
    private var syncingAs: Pair<String, ByteArray>? = null

    private suspend fun <T> owned(block: suspend () -> T): T = scope.async { block() }.await()
    private suspend fun <T> blocking(block: () -> T): T = withContext(io) { block() }
    private suspend fun optional(block: () -> Unit) {
        // Autofill and passkeys must never stop the vault itself from working.
        try { blocking(block) } catch (_: Exception) { }
    }

    // ---- Opening and locking ----

    suspend fun load() = owned {
        optional(device::lockAutofill)
        val meta = blocking(store::meta)
        val token = blocking { secrets.get(SecretStore.TOKEN) }
        val url = meta[Meta.SERVER_URL].orEmpty()
        val email = meta[Meta.SERVER_EMAIL].orEmpty()
        val exists = !meta[Meta.KDF_SALT].isNullOrEmpty()
        if (!exists) legacy = blocking(store::legacyEntries)
        mutableState.value = VaultState(
            status = if (exists) VaultStatus.Locked else VaultStatus.Onboarding,
            settings = VaultSettings(
                autoLockMinutes = meta[Meta.AUTO_LOCK]?.toIntOrNull() ?: 5,
                biometrics = meta[Meta.BIOMETRICS] == "1",
                autofill = meta[Meta.AUTOFILL] == "1",
                theme = meta[Meta.THEME]?.takeIf { it == "light" || it == "dark" } ?: "system",
            ),
            session = if (url.isEmpty() || email.isEmpty() || token == null) null else ServerSession(url, email, token,
                meta[Meta.SERVER_REVISION]?.toLongOrNull() ?: 0, meta[Meta.SERVER_TOTP] == "1"),
            lastSyncedAt = meta[Meta.LAST_SYNCED_AT]?.toLongOrNull() ?: 0,
            legacyCount = legacy.size,
        )
        if (!mutableState.value.settings.autofill) optional(device::clearAutofill)
    }

    suspend fun createVault(password: String) = owned {
        if (password.length < 10) {
            throw VaultException("weak_master_password", "Use at least 10 characters for your master password.")
        }
        val salt = VaultCrypto.createKdfSalt()
        val derived = blocking { VaultCrypto.deriveKeys(password, salt) }
        writes.withLock {
            // A double tap must not replace the vault the first tap just made.
            if (!blocking(store::meta)[Meta.KDF_SALT].isNullOrEmpty()) {
                throw VaultException("vault_exists", "A vault already exists on this device.")
            }
            install(derived.encryptionKey, salt, VaultCrypto.KDF_ITERATIONS, now(), legacyItems(), dirty = false)
        }
    }

    suspend fun unlock(password: String) = owned {
        open(deriveLocal(password, "That master password is incorrect.").encryptionKey)
    }

    /** [prompt] shows the system biometric dialog and returns whether it succeeded. */
    suspend fun unlockWithBiometrics(prompt: suspend (String) -> Boolean) = owned {
        val stored = blocking { secrets.get(SecretStore.BIOMETRIC_KEY) }
            ?: throw VaultException("biometric_unavailable", "Biometric unlock is not set up on this device.")
        if (!prompt("Unlock FlexiVault")) throw VaultException("biometric_cancelled", "Biometric unlock was cancelled.")
        val candidate = VaultCrypto.decodeBase64(stored)
        val check = blocking(store::meta)[Meta.KEY_CHECK]
        if (!check.isNullOrEmpty() && VaultCrypto.keyCheck(candidate) != check) {
            throw VaultException("key_mismatch", "The saved biometric key no longer matches this vault.")
        }
        open(candidate)
    }

    private suspend fun open(candidate: ByteArray) {
        writes.withLock {
            val (meta, items) = blocking { store.meta() to decrypt(candidate, store.items()) }
            key = candidate
            dirty = meta[Meta.DIRTY] == "1"
            opened(items)
        }
        scheduleSync(700)
    }

    private fun opened(items: List<VaultItem>) {
        backgroundedAt = null
        mutableState.update { it.copy(status = VaultStatus.Unlocked) }
        commit(items)
        scope.launch { importQueued() }
    }

    fun lock() {
        if (mutableState.value.status != VaultStatus.Unlocked) return
        forget()
        mutableState.update { it.copy(status = VaultStatus.Locked, items = emptyList(), syncStatus = SyncStatus.Idle) }
        // Session state only, so this is safe on the calling thread.
        try { device.lockAutofill() } catch (_: Exception) { }
    }

    private fun forget() {
        syncTimer?.cancel()
        mirrorTimer?.cancel()
        // Work in progress compares key identity, so drop the reference and leave
        // the bytes: wiping them could corrupt a row being encrypted right now.
        key = null
        all = emptyList()
    }

    fun onBackground() {
        backgroundedAt = uptime()
    }

    fun onForeground() {
        val since = backgroundedAt
        backgroundedAt = null
        if (mutableState.value.status != VaultStatus.Unlocked) return
        val minutes = mutableState.value.settings.autoLockMinutes
        if (since != null && minutes > 0 && uptime() - since >= minutes * 60_000L) {
            lock()
        } else {
            // The save overlay can queue a login while the app is in the background.
            scope.launch { importQueued() }
        }
    }

    // ---- Items ----

    suspend fun add(draft: VaultItem): VaultItem = owned {
        lateinit var created: VaultItem
        mutate { at ->
            created = draft.copy(id = newId(), createdAt = at, updatedAt = at, deletedAt = null)
            listOf(created)
        }
        created
    }

    /** Null from [change] leaves the item alone; so does an item deleted in the meantime. */
    suspend fun update(id: String, change: (VaultItem) -> VaultItem?) = owned {
        mutate { at ->
            listOfNotNull(all.find { it.id == id && it.deletedAt == null }?.let(change)
                ?.copy(id = id, updatedAt = at))
        }
    }

    suspend fun delete(id: String) = owned {
        mutate { at -> all.filter { it.id == id && it.deletedAt == null }.map { it.copy(deletedAt = at, updatedAt = at) } }
    }

    suspend fun toggleFavorite(id: String) = update(id) { it.copy(favorite = !it.favorite) }

    suspend fun import(drafts: List<VaultItem>) = owned {
        mutate { at ->
            drafts.mapIndexed { index, draft ->
                draft.copy(id = newId(), createdAt = at + index, updatedAt = at + index, deletedAt = null)
            }
        }
    }

    suspend fun renameGroup(from: String, to: String) = owned {
        val target = Presentation.normaliseGroupName(to)
        if (target.isEmpty()) throw VaultException("invalid_input", "Enter a group name.")
        if (target.length > 80) throw VaultException("invalid_input", "Group names are limited to 80 characters.")
        moveGroup(from, target)
    }

    suspend fun deleteGroup(name: String) = owned { moveGroup(name, null) }

    private suspend fun moveGroup(from: String, to: String?) {
        val source = from.trim()
        if (source.isEmpty() || source == to) return
        mutate { at ->
            all.filter { it.deletedAt == null && it.folder?.trim() == source }
                .mapIndexed { index, item -> item.copy(folder = to, updatedAt = at + index) }
        }
    }

    /** Saves the returned items, replacing any with the same ID. */
    private suspend fun mutate(change: (at: Long) -> List<VaultItem>) {
        writes.withLock {
            val current = requireKey()
            val changed = change(now())
            if (changed.isEmpty()) return
            blocking { store.save(encrypt(current, changed), mapOf(Meta.DIRTY to "1")) }
            // Locked while saving: the row is safely on disk and marked for sync.
            if (key !== current) return
            dirty = true
            mutation++
            val ids = changed.mapTo(HashSet()) { it.id }
            commit(changed + all.filterNot { it.id in ids })
        }
        scheduleSync(syncDelayMs)
    }

    private fun commit(items: List<VaultItem>) {
        all = Presentation.sort(items)
        mutableState.update { it.copy(items = all.filter { item -> item.deletedAt == null }) }
        scheduleMirror()
    }

    private fun requireKey() = key ?: throw VaultException("locked", "Unlock your vault first.")

    // ---- Autofill and passkeys ----

    /** Brings in logins and passkeys saved by the system services. IDs are stable, so a retry is harmless. */
    private suspend fun importQueued() {
        try {
            val saves = PendingSave.parse(blocking(device::pendingSaves), now())
            if (saves.isNotEmpty()) {
                mutate { at -> saves.map { save -> save.mergeInto(all.find { it.id == save.itemId }, at) } }
                blocking { device.clearPendingSaves(saves.mapTo(HashSet()) { it.itemId }) }
            }
            val passkeys = Passkeys.parsePending(blocking(device::pendingPasskeys), now())
            if (passkeys.isNotEmpty()) {
                mutate { at ->
                    val merged = LinkedHashMap<String, VaultItem>()
                    for (passkey in passkeys) {
                        val existing = merged[passkey.itemId] ?: all.find { it.id == passkey.itemId }
                        merged[passkey.itemId] = passkey.mergeInto(existing, at)
                    }
                    merged.values.toList()
                }
                blocking { device.clearPendingPasskeys(passkeys.mapTo(HashSet()) { it.credentialId }) }
            }
        } catch (_: Exception) {
            // Still queued; tried again on the next unlock or return to the app.
        }
    }

    /** Copies the unlocked vault to the services, once per burst of changes. */
    private fun scheduleMirror() {
        mirrorTimer?.cancel()
        mirrorTimer = scope.launch {
            delay(mirrorDelayMs)
            mirror()
        }
    }

    private suspend fun mirror() {
        val current = key ?: return
        val items = all
        val settings = mutableState.value.settings
        if (settings.autofill) {
            optional { device.writeAutofill(Autofill.payload(items)) }
            if (settings.biometrics) optional { device.setAutofillKey(current) }
        }
        optional { device.syncPasskeys(Passkeys.syncPayload(items, now())) }
        // Locked while writing: the cache may have been marked unlocked again.
        if (key !== current) optional(device::lockAutofill)
    }

    // ---- Sync ----

    private fun scheduleSync(delayMs: Long) {
        if (mutableState.value.session == null || key == null) return
        syncTimer?.cancel()
        syncTimer = scope.launch {
            delay(delayMs)
            // Detach before syncing: a later edit cancels the timer, not the upload.
            scope.launch { try { syncNow() } catch (_: Exception) { } }
        }
    }

    suspend fun syncNow() = owned {
        // A sync for an earlier session or unlock discards its result, so it cannot stand in for this one.
        while (true) {
            val running = syncing?.takeIf { it.isActive } ?: break
            val (token, runningKey) = syncingAs ?: break
            if (token == mutableState.value.session?.token && runningKey === key) return@owned running.await()
            running.join()
        }
        val session = requireSession()
        val current = key ?: throw VaultException("locked", "Unlock your vault to sync.")
        syncingAs = session.token to current
        scope.async { runSync(session, current) }.also { syncing = it }.await()
    }

    private suspend fun runSync(session: ServerSession, current: ByteArray) {
        val mutationAtStart = mutation
        val items = all
        val wasDirty = dirty
        mutableState.update { it.copy(syncStatus = SyncStatus.Syncing, syncError = null) }
        try {
            val result = withContext(io) {
                VaultSync.sync(ServerApi(session.url).remote(session.token), current, session.revision, items, wasDirty)
            }
            val edited = writes.withLock {
                // Locked, disconnected or reset meanwhile. The vault is still marked
                // dirty, so the next unlock or connection syncs it again.
                if (key !== current || mutableState.value.session?.token != session.token) return
                val edited = mutation != mutationAtStart
                val next = if (edited) VaultSync.merge(result.items, all) else result.items
                val at = now()
                blocking {
                    store.replaceAll(encrypt(current, next), mapOf(
                        Meta.SERVER_REVISION to result.revision.toString(),
                        Meta.DIRTY to if (edited) "1" else "0",
                        Meta.LAST_SYNCED_AT to at.toString(),
                    ))
                }
                mutableState.update {
                    val active = it.session
                    it.copy(lastSyncedAt = at,
                        session = if (active?.token == session.token) active.copy(revision = result.revision) else active)
                }
                dirty = edited
                if (key !== current) return
                commit(next)
                mutableState.update { it.copy(syncStatus = SyncStatus.Success) }
                edited
            }
            if (edited) scheduleSync(syncDelayMs)
        } catch (error: Exception) {
            if (key === current && mutableState.value.session?.token == session.token) {
                val message = if (error is ApiException && error.code == "unauthorized") {
                    "Sync session expired. Reconnect your server in Settings."
                } else {
                    error.message ?: "Sync failed. We will retry automatically."
                }
                mutableState.update { it.copy(syncStatus = SyncStatus.Error, syncError = message) }
            }
            throw error
        }
    }

    // ---- Server ----

    suspend fun connect(input: ConnectInput): ConnectMode = owned {
        val api = ServerApi(input.url)
        val email = input.email.trim().lowercase()
        if (email.isEmpty()) throw VaultException("invalid_input", "Enter your account email.")
        val prelogin = try {
            blocking { api.prelogin(email) }
        } catch (error: ApiException) {
            if (error.code == "account_not_found") null else throw error
        }
        val mismatch = "That master password does not match this vault."

        if (prelogin == null) {
            if (!input.createIfMissing || input.fresh) {
                throw VaultException("account_not_found", "No account exists for this email on that server.")
            }
            val derived = deriveLocal(input.password, mismatch)
            val meta = blocking(store::meta)
            val account = blocking {
                api.register(email, derived.authHash, meta.getValue(Meta.KDF_SALT), iterations(meta),
                    input.inviteCode?.trim()?.ifEmpty { null })
            }
            writes.withLock {
                saveSession(api, email, account.token, account.revision, account.totpEnabled, mapOf(Meta.DIRTY to "1"))
                dirty = true
            }
            trySync()
            return@owned ConnectMode.Created
        }

        val derived = blocking { VaultCrypto.deriveKeys(input.password, prelogin.kdfSalt, prelogin.kdfIterations) }
        val account = blocking { api.login(email, derived.authHash, input.totpCode?.trim()?.ifEmpty { null }) }
        val meta = blocking(store::meta)
        val localSalt = meta[Meta.KDF_SALT].orEmpty()

        if (!input.fresh && localSalt.isEmpty()) throw VaultException("no_vault", "Create your vault first.")
        if (input.fresh && localSalt.isNotEmpty()) {
            throw VaultException("vault_exists", "A vault already exists on this device.")
        }
        if (input.fresh || localSalt != prelogin.kdfSalt) {
            if (!input.fresh && !input.replaceLocal) {
                throw VaultException("salt_mismatch", "This device's vault uses a different master password. " +
                    "You can replace it with the server copy.")
            }
            val (remote, items) = blocking {
                val remote = api.getVault(account.token)
                remote to decrypt(derived.encryptionKey, remote.items)
            }
            writes.withLock {
                val imported = if (input.fresh) legacyItems() else emptyList()
                // The old biometric key opens the vault being replaced, not this one.
                if (!input.fresh) clearBiometrics()
                install(derived.encryptionKey, prelogin.kdfSalt, prelogin.kdfIterations, account.createdAt,
                    items + imported, dirty = imported.isNotEmpty(), extraMeta = mapOf(Meta.LAST_SYNCED_AT to now().toString()))
                saveSession(api, email, account.token, remote.revision, account.totpEnabled)
                mutableState.update { it.copy(syncStatus = SyncStatus.Success, syncError = null, lastSyncedAt = now()) }
            }
            if (dirty) trySync()
            return@owned if (input.fresh) ConnectMode.SignedIn else ConnectMode.Replaced
        }

        val check = meta[Meta.KEY_CHECK]
        if (!check.isNullOrEmpty() && VaultCrypto.keyCheck(derived.encryptionKey) != check) {
            throw VaultException("invalid_password", mismatch)
        }
        // A different server or account has its own revision history, so its copy
        // must be merged with this vault rather than taken over it.
        val previous = mutableState.value.session
        val sameAccount = previous != null && previous.url == api.baseUrl && previous.email == email
        writes.withLock {
            val revision = if (sameAccount) previous!!.revision else account.revision
            if (!sameAccount) dirty = true
            saveSession(api, email, account.token, revision, account.totpEnabled,
                if (sameAccount) emptyMap() else mapOf(Meta.DIRTY to "1"))
        }
        trySync()
        ConnectMode.SignedIn
    }

    private suspend fun trySync() {
        // The account is connected either way; a failed sync shows in the state and retries later.
        try { syncNow() } catch (_: Exception) { }
    }

    private suspend fun saveSession(
        api: ServerApi, email: String, token: String, revision: Long, totp: Boolean, extraMeta: Map<String, String> = emptyMap(),
    ) {
        blocking {
            secrets.set(SecretStore.TOKEN, token)
            store.save(meta = extraMeta + mapOf(Meta.SERVER_URL to api.baseUrl, Meta.SERVER_EMAIL to email,
                Meta.SERVER_REVISION to revision.toString(), Meta.SERVER_TOTP to flag(totp)))
        }
        mutableState.update { it.copy(session = ServerSession(api.baseUrl, email, token, revision, totp)) }
    }

    suspend fun disconnect() = owned {
        writes.withLock {
            syncTimer?.cancel()
            mutableState.update { it.copy(session = null, syncStatus = SyncStatus.Idle, syncError = null) }
            blocking {
                secrets.set(SecretStore.TOKEN, null)
                store.save(meta = mapOf(Meta.SERVER_URL to "", Meta.SERVER_EMAIL to "", Meta.SERVER_REVISION to "0",
                    Meta.SERVER_TOTP to "0"))
            }
        }
    }

    suspend fun serverInfo(url: String): ServerInfo = blocking { ServerApi(url).serverInfo() }

    /** Returns the otpauth:// link to add to an authenticator. */
    suspend fun setupServerTotp(): String = owned {
        val session = requireSession()
        blocking { ServerApi(session.url).setupTotp(session.token) }
    }

    suspend fun setServerTotp(enabled: Boolean, code: String) = owned {
        val session = requireSession()
        blocking {
            val api = ServerApi(session.url)
            if (enabled) api.enableTotp(session.token, code) else api.disableTotp(session.token, code)
            store.save(meta = mapOf(Meta.SERVER_TOTP to flag(enabled)))
        }
        mutableState.update { it.copy(session = it.session?.copy(totpEnabled = enabled)) }
    }

    private fun requireSession() =
        mutableState.value.session ?: throw VaultException("not_connected", "Connect a sync server first.")

    // ---- Settings ----

    suspend fun setAutoLockMinutes(minutes: Int) = owned { setting(Meta.AUTO_LOCK, minutes.toString()) { it.copy(autoLockMinutes = minutes) } }

    suspend fun setTheme(theme: String) = owned { setting(Meta.THEME, theme) { it.copy(theme = theme) } }

    suspend fun setAutofill(enabled: Boolean) = owned {
        setting(Meta.AUTOFILL, flag(enabled)) { it.copy(autofill = enabled) }
        if (enabled) mirror() else blocking(device::clearAutofill)
    }

    suspend fun enableBiometrics(password: String, prompt: suspend (String) -> Boolean) = owned {
        val derived = deriveLocal(password, "That master password is incorrect.")
        if (!prompt("Enable biometric unlock")) throw VaultException("biometric_cancelled", "Biometric setup was cancelled.")
        val saved = VaultCrypto.encodeBase64(derived.encryptionKey)
        blocking {
            secrets.set(SecretStore.BIOMETRIC_KEY, saved)
            if (secrets.get(SecretStore.BIOMETRIC_KEY) != saved) {
                throw VaultException("biometric_unavailable", "This device could not store the biometric key.")
            }
        }
        setting(Meta.BIOMETRICS, "1") { it.copy(biometrics = true) }
        optional { device.setAutofillKey(derived.encryptionKey) }
    }

    suspend fun disableBiometrics() = owned { clearBiometrics() }

    private suspend fun clearBiometrics() {
        blocking { secrets.set(SecretStore.BIOMETRIC_KEY, null) }
        optional { device.setAutofillKey(null) }
        setting(Meta.BIOMETRICS, "0") { it.copy(biometrics = false) }
    }

    private suspend fun setting(name: String, value: String, change: (VaultSettings) -> VaultSettings) {
        blocking { store.save(meta = mapOf(name to value)) }
        mutableState.update { it.copy(settings = change(it.settings)) }
    }

    // ---- Backup and reset ----

    /** Ciphertext and key-derivation settings only; useless without the master password. */
    suspend fun exportBackup(): String = owned {
        blocking {
            val meta = store.meta()
            val salt = meta[Meta.KDF_SALT] ?: throw VaultException("no_vault", "No vault exists on this device.")
            val rows = JSONArray(store.items().map {
                JSONObject().put("id", it.id).put("data", it.data).put("updatedAt", it.updatedAt)
            })
            JSONObject().put("format", "flexivault-backup").put("version", 1)
                .put("exportedAt", Instant.ofEpochMilli(now()).toString())
                .put("kdfSalt", salt).put("kdfIterations", iterations(meta))
                .put("keyCheck", meta[Meta.KEY_CHECK] ?: JSONObject.NULL).put("items", rows).toString(2)
        }
    }

    suspend fun reset() = owned {
        writes.withLock {
            // Stop before wiping the vault if the queue, which holds passwords, cannot be cleared.
            blocking { device.clearPendingSaves(null) }
            forget()
            dirty = false
            mutableState.update { it.copy(items = emptyList()) }
            blocking {
                store.wipe()
                secrets.set(SecretStore.TOKEN, null)
                secrets.set(SecretStore.BIOMETRIC_KEY, null)
            }
            optional { device.setAutofillKey(null) }
            optional { device.clearAutofill() }
            optional { device.clearPasskeys() }
            legacy = blocking(store::legacyEntries)
            mutableState.value = VaultState(status = VaultStatus.Onboarding, legacyCount = legacy.size)
        }
    }

    // ---- Helpers ----

    /** Replaces everything on this device. Call while holding [writes]. */
    private suspend fun install(
        newKey: ByteArray, salt: String, iterations: Int, createdAt: Long, items: List<VaultItem>, dirty: Boolean,
        extraMeta: Map<String, String> = emptyMap(),
    ) {
        blocking {
            store.replaceAll(encrypt(newKey, items), extraMeta + mapOf(
                Meta.KDF_SALT to salt, Meta.KDF_ITERATIONS to iterations.toString(),
                Meta.KEY_CHECK to VaultCrypto.keyCheck(newKey), Meta.CREATED_AT to createdAt.toString(),
                Meta.LEGACY_IMPORTED to "1", Meta.DIRTY to flag(dirty),
            ))
        }
        key = newKey
        this.dirty = dirty
        opened(items)
    }

    private suspend fun deriveLocal(password: String, mismatch: String): DerivedKeys = blocking {
        val meta = store.meta()
        val salt = meta[Meta.KDF_SALT]?.ifEmpty { null } ?: throw VaultException("no_vault", "No vault exists on this device.")
        val derived = VaultCrypto.deriveKeys(password, salt, iterations(meta))
        val check = meta[Meta.KEY_CHECK]
        if (!check.isNullOrEmpty() && VaultCrypto.keyCheck(derived.encryptionKey) != check) {
            throw VaultException("invalid_password", mismatch)
        }
        derived
    }

    private fun legacyItems(): List<VaultItem> = legacy.mapNotNull { entry ->
        val secret = try {
            // The old app stored secrets as JSON byte arrays.
            val bytes = JSONArray(entry.secret)
            Otp.encodeBase32(ByteArray(bytes.length()) { bytes.getInt(it).toByte() })
        } catch (_: JSONException) {
            Otp.normaliseBase32(entry.secret)
        }
        if (!Otp.isValidBase32(secret)) return@mapNotNull null
        val issuer = entry.issuer.trim()
        val label = entry.label.trim()
        VaultItem(id = newId(), type = "totp",
            name = listOf(issuer, label).filter(String::isNotEmpty).joinToString(" · ").ifEmpty { "Authenticator" },
            username = label, notes = "",
            totp = TotpConfig(secret, digits = entry.digits.takeIf { it > 0 } ?: 6, period = entry.period.takeIf { it > 0 } ?: 30,
                issuer = issuer, label = label),
            createdAt = now(), updatedAt = now())
    }

    private fun encrypt(key: ByteArray, items: List<VaultItem>) =
        items.map { StoredItem(it.id, VaultCrypto.encryptItem(key, it), it.updatedAt) }

    private fun decrypt(key: ByteArray, rows: List<StoredItem>) = rows.map {
        try { VaultCrypto.decryptItem(key, it.data) } catch (_: Exception) { throw VaultDecryptException() }
    }

    private fun iterations(meta: Map<String, String>) =
        meta[Meta.KDF_ITERATIONS]?.toIntOrNull() ?: VaultCrypto.KDF_ITERATIONS

    private fun flag(value: Boolean) = if (value) "1" else "0"
    private fun newId() = UUID.randomUUID().toString()
}

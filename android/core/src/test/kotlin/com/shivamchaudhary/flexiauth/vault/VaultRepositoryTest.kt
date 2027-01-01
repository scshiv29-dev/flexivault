package com.shivamchaudhary.flexiauth.vault

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

class VaultRepositoryTest {
    private class FakeStore(val legacy: List<LegacyEntry> = emptyList()) : VaultStore {
        val meta = LinkedHashMap<String, String>()
        val rows = LinkedHashMap<String, StoredItem>()
        /** Runs inside a write, before it lands. */
        @Volatile var onWrite: () -> Unit = {}
        override fun meta() = synchronized(this) { meta.toMap() }
        override fun items() = synchronized(this) { rows.values.toList() }
        override fun save(items: List<StoredItem>, meta: Map<String, String>) {
            onWrite()
            synchronized(this) { items.forEach { rows[it.id] = it }; this.meta += meta }
        }
        override fun replaceAll(items: List<StoredItem>, meta: Map<String, String>) {
            onWrite()
            synchronized(this) { rows.clear(); items.forEach { rows[it.id] = it }; this.meta += meta }
        }
        override fun wipe() = synchronized(this) { rows.clear(); meta.clear() }
        override fun legacyEntries() = legacy
    }

    private class FakeSecrets : SecretStore {
        val values = HashMap<String, String>()
        override fun get(name: String) = values[name]
        override fun set(name: String, value: String?) { if (value == null) values.remove(name) else values[name] = value }
    }

    private class FakeDevice : DeviceServices {
        @Volatile var unlocked = false
        @Volatile var autofill: String? = null
        @Volatile var wrappedKey: ByteArray? = null
        @Volatile var saves = "{}"
        @Volatile var passkeys = "{}"
        @Volatile var synced: String? = null
        @Volatile var queueBroken = false
        override fun lockAutofill() { unlocked = false }
        override fun writeAutofill(payload: String) { autofill = payload; unlocked = true }
        override fun clearAutofill() { autofill = null; unlocked = false }
        override fun setAutofillKey(key: ByteArray?) { wrappedKey = key }
        override fun pendingSaves() = saves
        override fun clearPendingSaves(ids: Set<String>?) { check(!queueBroken); saves = "{}" }
        override fun pendingPasskeys() = passkeys
        override fun clearPendingPasskeys(credentialIds: Set<String>) { passkeys = "{}" }
        override fun syncPasskeys(payload: String) { synced = payload }
        override fun clearPasskeys() { synced = null }
    }

    /** Just enough of the sync endpoint to pause a request halfway. */
    private class FakeServer {
        @Volatile var vault = RemoteVault(1, emptyList())
        @Volatile var beforeReply: () -> Unit = {}
        private val pool = Executors.newCachedThreadPool()
        private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = pool
            createContext("/api/sync") { exchange ->
                val reply = JSONObject()
                if (exchange.requestMethod == "PUT") {
                    val rows = JSONObject(exchange.requestBody.readBytes().toString(Charsets.UTF_8)).getJSONArray("items")
                    vault = RemoteVault(vault.revision + 1, rows.map { row ->
                        (row as JSONObject).let { StoredItem(it.getString("id"), it.getString("data"), it.getLong("updatedAt")) }
                    })
                }
                reply.put("revision", vault.revision).put("items", JSONArray(vault.items.map {
                    JSONObject().put("id", it.id).put("data", it.data).put("updatedAt", it.updatedAt)
                }))
                beforeReply()
                val bytes = reply.toString().toByteArray()
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            start()
        }
        val url = "http://127.0.0.1:${http.address.port}"
        fun stop() { http.stop(0); pool.shutdownNow() }
    }

    private val store = FakeStore()
    private val secrets = FakeSecrets()
    private val device = FakeDevice()
    private val executor = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
    private var uptime = 0L
    private var server: FakeServer? = null
    private val password = "correct horse battery"
    private val login = VaultItem(id = "", type = "login", name = "Site", username = "me", password = "secret",
        urls = listOf("https://site.example"))

    private fun repository(store: VaultStore = this.store, syncDelayMs: Long = 60_000) = VaultRepository(store, secrets,
        device, scope, Dispatchers.IO, { uptime }, syncDelayMs = syncDelayMs, mirrorDelayMs = 1)

    @After fun close() { scope.cancel(); executor.shutdownNow(); server?.stop() }

    private suspend fun eventually(what: String, check: () -> Boolean) = try {
        withTimeout(10_000) { while (!check()) delay(5) }
    } catch (_: Exception) { fail("Timed out: $what") }

    private suspend fun failure(block: suspend () -> Unit): Throwable {
        try { block() } catch (error: Exception) { return error }
        throw AssertionError("Expected a failure")
    }
    private suspend fun code(block: suspend () -> Unit) = (failure(block) as VaultException).code

    /** An unlocked vault already connected to a fake server. */
    private suspend fun connected(): VaultRepository {
        val fake = FakeServer().also { server = it }
        repository().apply { load(); createVault(password) }
        store.save(meta = mapOf(Meta.SERVER_URL to fake.url, Meta.SERVER_EMAIL to "a@b.example", Meta.SERVER_REVISION to "1"))
        secrets.set(SecretStore.TOKEN, "token")
        return repository().apply { load(); unlock(password) }
    }

    @Test fun vaultSurvivesRestartAndNeedsTheRightPassword() = runBlocking {
        val first = repository()
        first.load()
        assertEquals(VaultStatus.Onboarding, first.state.value.status)
        assertEquals("weak_master_password", code { first.createVault("short") })
        first.createVault(password)
        val id = first.add(login).id
        first.toggleFavorite(id)
        assertEquals("vault_exists", code { first.createVault(password) })

        val again = repository()
        again.load()
        assertEquals(VaultStatus.Locked, again.state.value.status)
        assertEquals("invalid_password", code { again.unlock("wrong password") })
        assertTrue(again.state.value.items.isEmpty())
        again.unlock(password)
        assertEquals(listOf(id to true), again.state.value.items.map { it.id to it.favorite })
        assertFalse(store.rows.getValue(id).data.contains("secret"))
    }

    @Test fun editsAreStoredAndDeletesLeaveTombstones() = runBlocking {
        val vault = repository().apply { load(); createVault(password) }
        val a = vault.add(login.copy(folder = "Work"))
        val b = vault.add(login.copy(name = "B", folder = " Work "))
        vault.renameGroup("Work", "  Home   stuff ")
        assertEquals(setOf("Home stuff"), vault.state.value.items.map { it.folder }.toSet())
        vault.deleteGroup("Home stuff")
        assertTrue(vault.state.value.items.all { it.folder == null })
        vault.delete(a.id)
        vault.update(a.id) { it.copy(name = "resurrected") }
        assertEquals(listOf(b.id), vault.state.value.items.map { it.id })
        val key = VaultCrypto.decodeBase64(secretKey(vault))
        val tombstone = VaultCrypto.decryptItem(key, store.rows.getValue(a.id).data)
        assertTrue(tombstone.deletedAt != null && tombstone.name == "Site")
        assertEquals("1", store.meta[Meta.DIRTY])
        vault.import(listOf(login, login, login))
        assertEquals(4, vault.state.value.items.map { it.id }.toSet().size)
    }

    private suspend fun secretKey(vault: VaultRepository): String {
        vault.enableBiometrics(password) { true }
        return secrets.values.getValue(SecretStore.BIOMETRIC_KEY)
    }

    @Test fun simultaneousEditsAllLand() = runBlocking {
        val vault = repository().apply { load(); createVault(password) }
        (1..40).map { n -> async(Dispatchers.Default) { vault.add(login.copy(name = "n$n")) } }.awaitAll()
        assertEquals(40, vault.state.value.items.size)
        assertEquals(40, store.rows.size)
    }

    @Test fun backgroundTimeLocksTheVault() = runBlocking {
        val vault = repository().apply { load(); createVault(password); add(login) }
        vault.setAutofill(true)
        assertTrue(device.unlocked)
        vault.onBackground(); uptime += 5 * 60_000 - 1; vault.onForeground()
        assertEquals(VaultStatus.Unlocked, vault.state.value.status)
        vault.onBackground(); uptime += 5 * 60_000; vault.onForeground()
        assertEquals(VaultStatus.Locked, vault.state.value.status)
        assertTrue(vault.state.value.items.isEmpty())
        assertFalse(device.unlocked)
        assertEquals("locked", code { vault.add(login) })

        vault.unlock(password)
        vault.setAutoLockMinutes(0)
        vault.onBackground(); uptime += 1_000_000_000; vault.onForeground()
        assertEquals(VaultStatus.Unlocked, vault.state.value.status)
    }

    @Test fun lockWhileSavingKeepsTheEditButShowsNothing() = runBlocking {
        val vault = repository().apply { load(); createVault(password) }
        store.onWrite = { store.onWrite = {}; runBlocking(scope.coroutineContext) { vault.lock() } }
        vault.add(login)
        assertEquals(VaultStatus.Locked, vault.state.value.status)
        assertTrue(vault.state.value.items.isEmpty())
        assertEquals("1", store.meta[Meta.DIRTY])
        vault.unlock(password)
        assertEquals("Site", vault.state.value.items.single().name)
    }

    @Test fun queuedSavesAndPasskeysImportOnUnlock() = runBlocking {
        val vault = repository().apply { load(); createVault(password) }
        val id = vault.add(login.copy(notes = "keep")).id
        vault.lock()
        device.saves = """{"version":1,"saves":[{"itemId":"$id","name":"Site","password":"changed","hosts":["new.example"]},
            {"itemId":"brand-new-1","name":"New","username":"u","password":"p"}]}"""
        val part = "A".repeat(43)
        device.passkeys = """{"version":1,"credentials":[{"credentialId":"c1","vaultItemId":"$id","rpId":"site.example",
            "userHandle":"dQ","privateKey":"$part","publicKeyX":"$part","publicKeyY":"$part"}]}"""
        vault.unlock(password)
        eventually("queue import") { device.saves == "{}" && device.passkeys == "{}" }
        val items = vault.state.value.items.associateBy { it.id }
        assertEquals(setOf(id, "brand-new-1"), items.keys)
        assertEquals(Triple("changed", "keep", "c1"),
            items.getValue(id).let { Triple(it.password, it.notes, it.passkey?.getString("credentialId")) })
        eventually("passkey mirror") { device.synced?.contains("\"c1\"") == true }
        vault.delete(id)
        eventually("passkey removal") { device.synced?.contains("deletedVaultItemIds\":[\"$id") == true }
        assertEquals("1", store.meta[Meta.DIRTY])
    }

    @Test fun biometricsRoundTrip() = runBlocking {
        val vault = repository().apply { load(); createVault(password); add(login) }
        assertEquals("invalid_password", code { vault.enableBiometrics("not the password") { true } })
        assertEquals("biometric_cancelled", code { vault.enableBiometrics(password) { false } })
        assertNull(secrets.values[SecretStore.BIOMETRIC_KEY])
        vault.enableBiometrics(password) { true }
        vault.lock()
        assertEquals("biometric_cancelled", code { vault.unlockWithBiometrics { false } })
        vault.unlockWithBiometrics { true }
        assertEquals(1, vault.state.value.items.size)
        vault.disableBiometrics()
        vault.lock()
        // What an upgrade looks like when the old key cannot be read.
        assertEquals("biometric_unavailable", code { vault.unlockWithBiometrics { true } })
        vault.unlock(password)
    }

    @Test fun editDuringASyncIsKeptAndStaysDirty() = runBlocking {
        val vault = connected()
        val a = vault.add(login)
        val reached = CountDownLatch(1)
        val resume = CountDownLatch(1)
        server!!.beforeReply = { server!!.beforeReply = {}; reached.countDown(); resume.await(10, TimeUnit.SECONDS) }
        val sync = async { vault.syncNow() }
        assertTrue(reached.await(10, TimeUnit.SECONDS) || sync.isActive)
        eventually("request in flight") { reached.count == 0L }
        val b = vault.add(login.copy(name = "during"))
        vault.update(a.id) { it.copy(password = "newer") }
        resume.countDown()
        sync.await()
        assertEquals(setOf(a.id, b.id), vault.state.value.items.map { it.id }.toSet())
        assertEquals(setOf(a.id, b.id), store.rows.keys)
        assertEquals("newer", vault.state.value.items.first { it.id == a.id }.password)
        assertEquals("1", store.meta[Meta.DIRTY])
        vault.syncNow()
        assertEquals("0", store.meta[Meta.DIRTY])
        assertEquals(2, server!!.vault.items.size)
        assertEquals(SyncStatus.Success, vault.state.value.syncStatus)
    }

    @Test fun lockDuringASyncPublishesNothing() = runBlocking {
        val vault = connected()
        vault.add(login)
        val reached = CountDownLatch(1)
        val resume = CountDownLatch(1)
        server!!.beforeReply = { server!!.beforeReply = {}; reached.countDown(); resume.await(10, TimeUnit.SECONDS) }
        val sync = async { vault.syncNow() }
        eventually("request in flight") { reached.count == 0L }
        runBlocking(scope.coroutineContext) { vault.lock() }
        resume.countDown()
        sync.await()
        assertTrue(vault.state.value.items.isEmpty())
        assertEquals(VaultStatus.Locked, vault.state.value.status)
        assertEquals("1", store.meta[Meta.DIRTY])
        vault.unlock(password)
        vault.syncNow()
        assertEquals("0", store.meta[Meta.DIRTY])
        assertEquals(1, vault.state.value.items.size)
    }

    @Test fun disconnectDuringASyncDoesNotReconnect() = runBlocking {
        val vault = connected()
        vault.add(login)
        val reached = CountDownLatch(1)
        val resume = CountDownLatch(1)
        server!!.beforeReply = { server!!.beforeReply = {}; reached.countDown(); resume.await(10, TimeUnit.SECONDS) }
        val sync = async { vault.syncNow() }
        eventually("request in flight") { reached.count == 0L }
        vault.disconnect()
        resume.countDown()
        sync.await()
        assertNull(vault.state.value.session)
        assertEquals("0", store.meta[Meta.SERVER_REVISION])
        assertEquals("", store.meta[Meta.SERVER_URL])
        assertEquals(1, vault.state.value.items.size)
        assertEquals("not_connected", code { vault.syncNow() })
    }

    @Test fun editsSyncOnTheirOwn() = runBlocking {
        connected()
        val vault = repository(syncDelayMs = 20).apply { load(); unlock(password) }
        vault.add(login)
        eventually("automatic sync") { server!!.vault.items.size == 1 }
    }

    @Test fun oldAuthenticatorCodesMoveIntoANewVault() = runBlocking {
        val bytes = Otp.decodeBase32("JBSWY3DPEHPK3PXP").joinToString(",", "[", "]") { (it.toInt() and 255).toString() }
        val old = FakeStore(listOf(LegacyEntry(bytes, "Acme", "bob", 0, 0), LegacyEntry("jbsw y3dp ehpk3pxp", "", "", 8, 60),
            LegacyEntry("not a secret!", "x", "x", 6, 30)))
        val vault = repository(old)
        vault.load()
        assertEquals(3, vault.state.value.legacyCount)
        vault.createVault(password)
        val items = vault.state.value.items.associateBy { it.name }
        assertEquals(setOf("Acme · bob", "Authenticator"), items.keys)
        assertEquals(TotpConfig("JBSWY3DPEHPK3PXP", digits = 6, period = 30, issuer = "Acme", label = "bob"),
            items.getValue("Acme · bob").totp)
        assertEquals(60, items.getValue("Authenticator").totp?.period)
    }

    @Test fun backupHoldsOnlyCiphertext() = runBlocking {
        val vault = repository().apply { load(); createVault(password); add(login) }
        val text = vault.exportBackup()
        val backup = JSONObject(text)
        assertEquals("flexivault-backup", backup.getString("format"))
        assertFalse("secret" in text || "site.example" in text)
        val key = VaultCrypto.deriveKeys(password, backup.getString("kdfSalt"), backup.getInt("kdfIterations")).encryptionKey
        assertEquals(backup.getString("keyCheck"), VaultCrypto.keyCheck(key))
        val row = backup.getJSONArray("items").getJSONObject(0)
        assertEquals("secret", VaultCrypto.decryptItem(key, row.getString("data")).password)
    }

    @Test fun resetStopsIfTheQueueCannotBeCleared() = runBlocking {
        val vault = repository().apply { load(); createVault(password); add(login); enableBiometrics(password) { true } }
        device.queueBroken = true
        failure { vault.reset() }
        assertEquals(1, store.rows.size)
        assertEquals(VaultStatus.Unlocked, vault.state.value.status)
        device.queueBroken = false
        vault.reset()
        assertEquals(VaultStatus.Onboarding, vault.state.value.status)
        assertTrue(store.rows.isEmpty() && store.meta.isEmpty() && secrets.values.isEmpty())
        assertNull(device.wrappedKey)
    }

    @Test fun twoPhonesShareAVaultThroughARealServer() = runBlocking {
        val url = System.getenv("FLEXIVAULT_TEST_SERVER").orEmpty()
        assumeTrue(url.isNotEmpty())
        val email = "${UUID.randomUUID()}@example.com"
        fun phone() = VaultRepository(FakeStore(), FakeSecrets(), FakeDevice(), scope, Dispatchers.IO, { uptime }, syncDelayMs = 60_000)

        val first = phone().apply { load(); createVault(password); add(login) }
        val input = ConnectInput(url, " ${email.uppercase()} ", password)
        assertEquals("account_not_found", code { first.connect(input) })
        assertEquals(ConnectMode.Created, first.connect(input.copy(createIfMissing = true)))
        assertEquals(SyncStatus.Success, first.state.value.syncStatus)

        val second = phone().apply { load() }
        assertEquals("invalid_credentials",
            (failure { second.connect(input.copy(fresh = true, password = "wrong password")) } as ApiException).code)
        assertEquals(ConnectMode.SignedIn, second.connect(input.copy(fresh = true)))
        assertEquals("Site", second.state.value.items.single().name)
        second.add(login.copy(name = "From second"))
        second.syncNow()
        first.syncNow()
        assertEquals(setOf("Site", "From second"), first.state.value.items.map { it.name }.toSet())

        val secret = OtpAuth.parse(first.setupServerTotp())
        first.setServerTotp(true, Otp.totp(secret))
        assertTrue(first.state.value.session!!.totpEnabled)

        // A phone with its own vault only loses it after an explicit yes.
        val third = phone().apply { load(); createVault("another password"); add(login.copy(name = "Local only")) }
        assertEquals("totp_required", (failure { third.connect(input) } as ApiException).code)
        val coded = input.copy(totpCode = Otp.totp(secret))
        assertEquals("salt_mismatch", code { third.connect(coded) })
        assertEquals("Local only", third.state.value.items.single().name)

        // Signing back in to the same account merges what changed while signed out.
        second.disconnect()
        second.add(login.copy(name = "Offline"))
        first.add(login.copy(name = "Meanwhile"))
        first.syncNow()
        assertEquals(ConnectMode.SignedIn, second.connect(coded))
        assertEquals(setOf("Site", "From second", "Offline", "Meanwhile"), second.state.value.items.map { it.name }.toSet())
    }
}

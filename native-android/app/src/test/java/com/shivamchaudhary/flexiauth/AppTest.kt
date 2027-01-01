package com.shivamchaudhary.flexiauth

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.view.View
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.shivamchaudhary.flexiauth.data.SqliteVaultStore
import com.shivamchaudhary.flexiauth.ui.Route
import com.shivamchaudhary.flexiauth.vault.CardDetails
import com.shivamchaudhary.flexiauth.vault.IdentityDetails
import com.shivamchaudhary.flexiauth.vault.Meta
import com.shivamchaudhary.flexiauth.vault.SecretStore
import com.shivamchaudhary.flexiauth.vault.SyncStatus
import com.shivamchaudhary.flexiauth.vault.TotpConfig
import com.shivamchaudhary.flexiauth.vault.VaultItem
import com.shivamchaudhary.flexiauth.vault.VaultStatus
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

class TestApp : FlexiVaultApp() {
    val values = HashMap<String, String>()
    override fun secrets() = object : SecretStore {
        override fun get(name: String) = values[name]
        override fun set(name: String, value: String?) { if (value == null) values.remove(name) else values[name] = value }
    }
}

/** Runs the real activity, repository and database. Pictures land in app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, qualifiers = "w411dp-h891dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Context>() as TestApp
    private val vault get() = app.vault
    private lateinit var scenario: ActivityScenario<MainActivity>
    private var server: ServerSocket? = null

    @After fun close() { server?.close(); if (::scenario.isInitialized) scenario.close() }

    // ---- Helpers ----

    private fun launch(until: VaultStatus) {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        status(until)
    }
    private fun status(wanted: VaultStatus) { waitFor("$wanted") { vault.state.value.status == wanted }; rule.waitForIdle() }
    private fun waitFor(what: String, condition: () -> Boolean) = rule.waitUntil(what, 15_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        condition()
    }
    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true, ignoreCase = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitText(text: String) = waitFor("\"$text\"") { shows(text) }
    private fun button(label: String) = rule.onAllNodes((hasText(label) or hasContentDescription(label)) and hasClickAction() and !hasSetTextAction())
    private fun click(label: String) {
        val node = button(label).onLast()
        try { node.performScrollTo() } catch (_: AssertionError) { }
        node.performClick()
        rule.waitForIdle()
    }
    private fun type(field: String, value: String) {
        val node = rule.onAllNodes(hasContentDescription(field) and hasSetTextAction()).onLast()
        try { node.performScrollTo() } catch (_: AssertionError) { }
        node.performTextReplacement(value)
    }
    private fun run(block: suspend () -> Unit) {
        var result: Result<Unit>? = null
        CoroutineScope(Dispatchers.Main).launch { result = runCatching { block() } }
        waitFor("work") { result != null }
        result!!.getOrThrow()
        rule.waitForIdle()
    }
    private fun show(route: Route) { scenario.onActivity { it.ui.home(); it.ui.toast = null; if (route != Route.Tabs) it.ui.push(route) }; rule.waitForIdle() }
    private fun route(): Route { lateinit var found: Route; scenario.onActivity { found = it.ui.stack.last().route }; return found }

    private fun picture(name: String) {
        rule.waitForIdle()
        scenario.onActivity { activity ->
            val root = activity.window.decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            root.draw(canvas)
            ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { it.window!!.decorView.draw(canvas) }
            val dark = vault.state.value.settings.theme == "dark"
            val file = File("build/screens/${if (dark) "dark" else "light"}-$name.png").apply { parentFile!!.mkdirs() }
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue("$name is blank", (0 until image.height step 7).map { image.getPixel(image.width / 3, it) }.toSet().size > 2)
        }
    }

    /** Accepts any sync and answers with the next revision. */
    private fun startServer(): String {
        val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1")).also { server = it }
        val revision = AtomicLong(41)
        thread(isDaemon = true) {
            while (!socket.isClosed) try {
                socket.accept().use { client ->
                    val input = client.getInputStream()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) { val next = input.read(); if (next < 0) break; head.append(next.toChar()) }
                    var left = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                    while (left > 0) { val size = input.read(ByteArray(minOf(left, 8192))); if (size < 0) break; left -= size }
                    val body = when {
                        "/api/2fa/setup" in head -> """{"otpauthUrl":"otpauth://totp/FlexiVault:ada@example.com?secret=JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP&issuer=FlexiVault"}"""
                        head.startsWith("PUT") -> """{"revision":${revision.incrementAndGet()}}"""
                        else -> """{"revision":${revision.get()},"items":[]}"""
                    }.toByteArray()
                    client.getOutputStream().run {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body); flush()
                    }
                }
            } catch (_: java.io.IOException) { }
        }
        return "http://127.0.0.1:${socket.localPort}"
    }

    private val samples = listOf(
        VaultItem("", "login", "GitHub", username = "ada@example.com", password = "x9!Kd#02mQpLw8Zr@tYv", urls = listOf("https://github.com/login", "https://gist.github.com"),
            totp = TotpConfig("JBSWY3DPEHPK3PXP", issuer = "GitHub", label = "ada"), folder = "Work", favorite = true, notes = "Recovery codes are in the safe."),
        VaultItem("", "login", "Acme Mail with an unusually long name that must not push icons away", username = "ada.lovelace.with.a.long.address@mail.example.com", password = "password1", folder = "Work"),
        VaultItem("", "login", "Bookshop", username = "ada", password = "password1", urls = listOf("https://books.example")),
        VaultItem("", "totp", "AWS · root", username = "root", totp = TotpConfig("GEZDGNBVGY3TQOJQ", digits = 8, issuer = "AWS", label = "root")),
        VaultItem("", "card", "Travel card", card = CardDetails("4242424242424242", "Ada Lovelace", "08 / 29", "123", "Visa"), folder = "Banking"),
        VaultItem("", "identity", "Passport", identity = IdentityDetails("Ada Lovelace", "ada@example.com", "+44 20 7946 0000", "12 St James's Square\nLondon", null, "X1234567")),
        VaultItem("", "note", "Wi-Fi", notes = "Guest network: lovelace\nPassword on the fridge."),
    )

    // ---- Behaviour ----

    @Test fun aNewUserCanCreateAVaultAndManageALogin() {
        launch(VaultStatus.Onboarding)
        click("Create your vault")
        type("MASTER PASSWORD", "short"); type("CONFIRM PASSWORD", "short")
        click("Create encrypted vault")
        assertTrue(shows("Use at least 10 characters"))
        type("MASTER PASSWORD", PASSWORD); type("CONFIRM PASSWORD", PASSWORD + "x")
        click("Create encrypted vault")
        assertTrue(shows("do not match"))
        type("CONFIRM PASSWORD", PASSWORD)
        click("Create encrypted vault")
        status(VaultStatus.Unlocked)
        waitText("A clean slate")

        click("Add to vault")
        click("New Login")
        button("Add to vault").onLast().assertIsNotEnabled()
        type("NAME", "GitHub"); type("USERNAME OR EMAIL", "ada"); type("WEBSITE", "github.com")
        click("Generate password")
        click("Add to vault")
        waitText("Credentials")
        val made = vault.state.value.items.single()
        assertEquals(listOf("GitHub", "ada", listOf("github.com"), 20), listOf(made.name, made.username, made.urls, made.password!!.length))
        assertFalse(shows(made.password!!))
        click("Show Password")
        assertTrue(shows(made.password!!))

        click("Edit item")
        type("NAME", "GitHub work"); type("GROUP (OPTIONAL)", "Work")
        click("Save changes")
        waitFor("the edit") { route() is Route.Item }
        assertEquals("Work", vault.state.value.items.single().folder)
        assertEquals(made.password, vault.state.value.items.single().password)

        click("Delete item")
        click("Delete everywhere")
        waitFor("the delete") { route() == Route.Tabs }
        assertTrue(vault.state.value.items.isEmpty())
        // The deletion is kept as a record, so it can sync to other devices.
        assertEquals(1, SqliteVaultStore(app).items().size)
    }

    @Test fun lockingHidesEverythingAndNeedsThePassword() {
        launch(VaultStatus.Onboarding)
        run { vault.createVault(PASSWORD); vault.add(samples[0]) }
        status(VaultStatus.Unlocked)
        show(Route.Item(vault.state.value.items[0].id))
        assertTrue(shows("ada@example.com"))
        scenario.onActivity { vault.lock() }
        status(VaultStatus.Locked)
        assertTrue(shows("Welcome back."))
        assertFalse(shows("GitHub"))
        type("MASTER PASSWORD", "wrong password")
        click("Unlock vault")
        waitText("incorrect")
        type("MASTER PASSWORD", PASSWORD)
        click("Unlock vault")
        status(VaultStatus.Unlocked)
        assertEquals(Route.Tabs, route())
    }

    @Test fun editingKeepsWhatTheFormDoesNotShow() {
        launch(VaultStatus.Onboarding)
        val passkey = """{"rpId":"github.com","credentialId":"abcd1234","createdAt":1700000000000}"""
        run { vault.createVault(PASSWORD); vault.add(samples[0].copy(extras = mapOf("passkey" to passkey, "future" to "[1,2]"))) }
        show(Route.Edit(vault.state.value.items[0].id))
        type("USERNAME OR EMAIL", "grace")
        click("Save changes")
        waitFor("the edit") { vault.state.value.items[0].username == "grace" }
        val item = vault.state.value.items[0]
        assertEquals(samples[0].urls, item.urls)
        assertEquals(samples[0].totp, item.totp)
        assertEquals("github.com", item.passkey!!.getString("rpId"))
        assertEquals("[1,2]", item.extras["future"])
    }

    @Test fun aConnectLinkWaitsForUnlockAndFillsTheForm() {
        launch(VaultStatus.Onboarding)
        run { vault.createVault(PASSWORD) }
        scenario.onActivity { vault.lock() }
        val link = "flexivault://connect?server=https%3A%2F%2Fvault.example.com&email=ada%40example.com&invite=abc"
        scenario.onActivity { it.onNewIntentForTest(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
        status(VaultStatus.Locked)
        assertTrue(shows("Welcome back."))
        run { vault.unlock(PASSWORD) }
        waitFor("the server screen") { route() is Route.Server }
        rule.waitForIdle()
        for (text in listOf("https://vault.example.com", "ada@example.com", "abc")) {
            assertTrue(text, rule.onAllNodes(SemanticsMatcher("has $text") { it.config.getOrNull(SemanticsProperties.EditableText)?.text == text }).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test fun pastedExportsAndCodesAreImported() {
        launch(VaultStatus.Onboarding)
        run { vault.createVault(PASSWORD) }
        show(Route.Import)
        click("Paste CSV or JSON")
        type("PASTE EXPORT", "name,url,username,password\nShop,https://shop.example,ada,secret-1\nBank,https://bank.example,ada,secret-2")
        click("Preview import")
        waitText("2 items found")
        type("GROUP OVERRIDE (OPTIONAL)", "Moved")
        click("Import 2 items")
        waitFor("the import") { vault.state.value.items.size == 2 }
        assertEquals(setOf("Moved"), vault.state.value.items.map { it.folder }.toSet())

        show(Route.Scan)
        click("Paste link")
        type("OTPAUTH LINK", "https://example.com")
        click("Import")
        waitText("not an authenticator code")
        type("OTPAUTH LINK", "otpauth://totp/GitHub:ada?secret=JBSWY3DPEHPK3PXP&issuer=GitHub")
        click("Import")
        waitText("Add this authenticator?")
        click("Add to vault")
        waitFor("the code") { vault.state.value.items.any { it.type == "totp" } }
    }

    // ---- Pictures ----

    @Test fun drawsEveryScreenInLight() = draw("light")
    @Test fun drawsEveryScreenInDark() = draw("dark")

    @Test @Config(qualifiers = "w340dp-h1500dp-hdpi", fontScale = 1.5f) fun staysUsableWithLargeTextOnASmallPhone() {
        launch(VaultStatus.Onboarding)
        picture("40-large-welcome")
        run { vault.createVault(PASSWORD); samples.forEach { vault.add(it) } }
        picture("41-large-vault")
        show(Route.Item(vault.state.value.items[0].id)); picture("42-large-item")
        show(Route.Groups("Work")); picture("43-large-group")
        scenario.onActivity { it.ui.home(3) }; picture("44-large-settings")
        show(Route.Scan); picture("45-large-scan")
    }

    private fun draw(theme: String) {
        val store = SqliteVaultStore(app)
        store.save(meta = mapOf(Meta.THEME to theme))
        launch(VaultStatus.Onboarding)
        RuntimeEnvironment.setQualifiers("+h1000dp")
        picture("01-welcome")
        scenario.onActivity { it.ui.push(Route.CreateVault) }; rule.waitForIdle()
        type("MASTER PASSWORD", "correct horse"); picture("02-create")
        scenario.onActivity { it.ui.replace(Route.Connect()) }; picture("03-connect")
        run { vault.createVault(PASSWORD); samples.forEach { vault.add(it) } }
        status(VaultStatus.Unlocked)
        // As if this phone had signed in to a server.
        store.save(meta = mapOf(Meta.SERVER_URL to startServer(), Meta.SERVER_EMAIL to "ada@example.com", Meta.SERVER_REVISION to "41"))
        app.values[SecretStore.TOKEN] = "token"
        run { vault.load() }
        picture("04-unlock")
        run { vault.unlock(PASSWORD) }
        waitFor("sync") { vault.state.value.syncStatus == SyncStatus.Success }
        picture("05-vault")
        val ids = vault.state.value.items.associate { it.name to it.id }
        for ((tab, name) in listOf(1 to "06-codes", 2 to "07-security", 3 to "08-settings")) {
            scenario.onActivity { it.ui.toast = null; it.ui.home(tab) }
            picture(name)
        }
        val routes = listOf("09-new" to Route.NewItem(), "10-login" to Route.Item(ids.getValue("GitHub")), "11-card" to Route.Item(ids.getValue("Travel card")),
            "12-identity" to Route.Item(ids.getValue("Passport")), "13-edit" to Route.Edit(ids.getValue("GitHub")), "14-scan" to Route.Scan,
            "15-groups" to Route.Groups(), "16-group" to Route.Groups("Work"), "17-import" to Route.Import, "18-server" to Route.Server(), "19-twofactor" to Route.TwoFactor)
        for ((name, route) in routes) { show(route); picture(name) }
        click("Set up two-factor"); waitText("Finish setup"); picture("20-twofactor-setup")
        show(Route.Server()); click("Show QR code"); picture("21-share")
        show(Route.Edit()); click("Password options"); click("Generate again"); picture("22-generator")
        show(Route.Scan); click("Enter key"); type("SECRET KEY", "JBSWY3DPEHPK3PXP"); picture("23-key")
        // The whole of the longest pages.
        RuntimeEnvironment.setQualifiers("+h2400dp")
        scenario.onActivity { it.ui.home(3) }; picture("30-settings-full")
        scenario.onActivity { it.ui.home(2) }; picture("31-security-full")
        show(Route.Edit(ids.getValue("GitHub"))); picture("32-edit-full")
        show(Route.Server()); picture("33-server-full")
    }

    private companion object { const val PASSWORD = "correct horse battery" }
}

private fun MainActivity.onNewIntentForTest(intent: Intent) =
    MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).apply { isAccessible = true }.invoke(this, intent)

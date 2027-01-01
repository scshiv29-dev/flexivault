package com.shivamchaudhary.flexiauth.ui

import android.app.AlertDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivamchaudhary.flexiauth.vault.ApiException
import com.shivamchaudhary.flexiauth.vault.ConnectInput
import com.shivamchaudhary.flexiauth.vault.ConnectLink
import com.shivamchaudhary.flexiauth.vault.Passwords
import com.shivamchaudhary.flexiauth.vault.VaultException

@Composable
private fun AuthShell(onBack: (() -> Unit)? = null, footer: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(palette.gradientTop, palette.background)))) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(palette.accent, 160.dp.toPx(), Offset(size.width - 30.dp.toPx(), 60.dp.toPx()), alpha = if (palette.isDark) .08f else .06f)
            drawCircle(palette.info, 140.dp.toPx(), Offset(0f, size.height - 180.dp.toPx()), alpha = if (palette.isDark) .07f else .05f)
        }
        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            val viewport = maxHeight
            Column(Modifier.fillMaxSize().enter().verticalScroll(rememberScrollState()).heightIn(min = viewport).height(IntrinsicSize.Max)
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 42.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    if (onBack != null) LinkButton("← Back", color = palette.textMuted, onClick = onBack) else Brand()
                    Pill("Encrypted")
                }
                content()
                if (footer != null) {
                    Spacer(Modifier.weight(1f))
                    Column(Modifier.fillMaxWidth().padding(top = 28.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally, footer)
                }
            }
        }
    }
}

@Composable
fun Brand() = Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
    BrandMark(30.dp)
    AppText("FlexiVault", Type.H3)
}

@Composable
fun Dot(size: Dp = 5.dp, color: androidx.compose.ui.graphics.Color = LocalPalette.current.accent) = Box(Modifier.size(size).background(color, CircleShape))

@Composable
private fun Pill(text: String, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Row(modifier.background(palette.accentFaint, CircleShape).border(1.dp, palette.border, CircleShape).padding(10.dp, 5.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Dot()
        AppText(text, Type.Caption, color = palette.accent, size = 9.sp)
    }
}

@Composable
fun WelcomeScreen() {
    val ui = LocalUi.current
    val palette = LocalPalette.current
    val legacy = LocalVaultState.current.legacyCount
    AuthShell(footer = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon("lock", 12.dp, palette.textFaint)
            AppText("Zero-knowledge · AES-256-GCM · Self-hostable", Type.Small, size = 11.sp)
        }
        AppText("Designed for the paranoid", Type.Small, size = 11.sp)
    }) {
        Pill("Private by default", Modifier.padding(bottom = 18.dp))
        AppText("Every password.\nEvery code.\nOne quiet place.", Type.Display, size = 48.sp, lineHeight = 50.sp)
        AppText("FlexiVault keeps logins, cards, notes and two-factor codes encrypted on your device, and syncs through a server you control.",
            modifier = Modifier.padding(top = 16.dp).widthIn(max = 330.dp), lineHeight = 23.sp)
        Column(Modifier.padding(top = 30.dp), Arrangement.spacedBy(10.dp)) {
            Feature("key", "Passwords and passphrases", "A generator that makes long, unique secrets the default.")
            Feature("hash", "Authenticator built in", "TOTP codes live beside the logins they protect.")
            Feature("server", "Your server, your rules", "Sync through a self-hosted server. We never see the keys.")
        }
        if (legacy > 0) Callout("Codes from the previous app will be imported automatically when you create your vault.",
            title = "${count(legacy, "authenticator")} found", modifier = Modifier.padding(top = 16.dp))
        Column(Modifier.padding(top = 26.dp), Arrangement.spacedBy(10.dp)) {
            Button("Create your vault", icon = "arrow-right") { ui.push(Route.CreateVault) }
            Button("Sign in to a server", tone = Tone.Secondary, icon = "cloud") { ui.push(Route.Connect()) }
        }
    }
}

@Composable
private fun Feature(icon: String, title: String, body: String) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().background(palette.card, shape).border(1.dp, palette.border, shape).padding(13.dp),
        Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        IconTile(icon, title, 40.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            AppText(title, Type.Strong, size = 14.sp)
            AppText(body, Type.Small, size = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
fun CreateVaultScreen() {
    val ui = LocalUi.current
    val legacy = LocalVaultState.current.legacyCount
    val focus = LocalFocusManager.current
    val work = rememberAppWork()
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    fun submit() {
        work.error = when {
            password.length < 10 -> "Use at least 10 characters. Longer is stronger."
            password != confirm -> "The two passwords do not match."
            else -> null
        }
        if (work.error != null) return
        focus.clearFocus()
        work.run { ui.vault.createVault(password) }
    }
    AuthShell(onBack = { ui.back() }) {
        AppText("Create your\nvault.", Type.Display, size = 42.sp, lineHeight = 44.sp)
        AppText("One master password protects everything. It is stretched locally with 210,000 PBKDF2 rounds and never leaves this device.",
            Type.Small, Modifier.padding(top = 12.dp).widthIn(max = 330.dp))
        Column(Modifier.padding(top = 26.dp), Arrangement.spacedBy(16.dp)) {
            Field("MASTER PASSWORD", password, { password = it; work.error = null }, placeholder = "At least 10 characters", secure = true,
                autoFocus = true, hint = "Tip: four random words beat one clever word.".takeIf { password.isEmpty() })
            if (password.isNotEmpty()) StrengthBar(remember(password) { Passwords.strength(password) })
            Field("CONFIRM PASSWORD", confirm, { confirm = it; work.error = null }, placeholder = "Type it again", secure = true,
                error = "Passwords do not match yet.".takeIf { confirm.isNotEmpty() && confirm != password }, onDone = ::submit)
        }
        if (legacy > 0) Callout("${count(legacy, "existing authenticator")} will be moved into this vault.", title = "Import ready",
            modifier = Modifier.padding(top = 18.dp))
        Callout("If you forget this password, the vault cannot be recovered, not by us and not by your server.", Notice.Warning,
            "There is no reset", Modifier.padding(top = 18.dp))
        work.error?.let { Callout(it, Notice.Danger, modifier = Modifier.padding(top = 14.dp)) }
        Column(Modifier.padding(top = 22.dp), Arrangement.spacedBy(10.dp)) {
            Button("Create encrypted vault", icon = "shield", loading = work.busy, enabled = password.isNotEmpty() && confirm.isNotEmpty(), onClick = ::submit)
            Button("Use a different path", tone = Tone.Ghost) { ui.back() }
        }
    }
}

@Composable
fun ConnectScreen(link: ConnectLink?) {
    val ui = LocalUi.current
    val palette = LocalPalette.current
    val focus = LocalFocusManager.current
    val work = rememberAppWork()
    val testing = rememberWork()
    var url by remember { mutableStateOf(link?.server.orEmpty()) }
    var email by remember { mutableStateOf(link?.email.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var needsCode by remember { mutableStateOf(false) }
    var notFound by remember { mutableStateOf(false) }
    var serverName by remember { mutableStateOf<String?>(null) }
    fun edited() { work.error = null; notFound = false }
    val scan = rememberConnectScanner({ work.error = it }) {
        url = it.server
        it.email?.let { address -> email = address }
        serverName = null
        edited()
        ui.say(if (it.email != null) "Server and email filled in" else "Server address filled in", Flavor.Good)
    }
    fun submit() {
        focus.clearFocus()
        notFound = false
        work.run({ caught ->
            if (caught is ApiException && (caught.code == "totp_required" || caught.code == "invalid_totp")) needsCode = true
            notFound = caught is VaultException && caught.code == "account_not_found"
            work.error = if (notFound) "No account for this email on that server yet. Create a vault on this phone first, " +
                "then join the server from Settings → Server." else caught.reason
        }) {
            ui.vault.connect(ConnectInput(url, email, password, code, fresh = true))
            ui.say("Vault downloaded and unlocked", Flavor.Good)
        }
    }
    AuthShell(onBack = { ui.back() }) {
        AppText("Connect your\nvault.", Type.Display, size = 42.sp, lineHeight = 44.sp)
        AppText("Sign in to a FlexiVault server to pull down the encrypted vault you already own. The master password unlocks it locally.",
            Type.Small, Modifier.padding(top = 12.dp).widthIn(max = 330.dp))
        Button("Scan QR code", Modifier.padding(top = 20.dp).fillMaxWidth(), Tone.Soft, "maximize") { focus.clearFocus(); scan() }
        Column(Modifier.padding(top = 18.dp), Arrangement.spacedBy(16.dp)) {
            Field("SERVER URL", url, { url = it; serverName = null; edited() }, placeholder = "https://vault.example.com", icon = "server", keys = Keys.Url,
                hint = serverName?.let { "Reached $it. Ready when you are." } ?: "Or scan the QR code on your server's /connect page.",
                right = { TestLink(testing.busy, url.isNotBlank()) {
                    focus.clearFocus()
                    testing.run({ serverName = null; work.error = it.reason }) {
                        work.error = null
                        val info = ui.vault.serverInfo(url)
                        serverName = info.name
                        ui.say("Connected to ${info.name}", Flavor.Good)
                    }
                } })
            Field("EMAIL", email, { email = it; edited() }, placeholder = "you@example.com", icon = "mail", keys = Keys.Email)
            Field("MASTER PASSWORD", password, { password = it; edited() }, placeholder = "The password that encrypts your vault", secure = true,
                onDone = if (needsCode) null else ::submit)
            if (needsCode) Field("TWO-FACTOR CODE", code, { code = it.filter(Char::isDigit); edited() }, placeholder = "6-digit code", icon = "hash",
                keys = Keys.Number, maxLength = 6, mono = true, autoFocus = true, onDone = ::submit)
        }
        val error = work.error
        if (error != null) Callout(error, if (notFound) Notice.Warning else Notice.Danger, modifier = Modifier.padding(top = 16.dp))
        else Callout("Your password is stretched on-device. The server receives only a verifier and opaque AES-GCM blobs.",
            title = "Zero-knowledge sync", modifier = Modifier.padding(top = 16.dp))
        Column(Modifier.padding(top = 22.dp), Arrangement.spacedBy(10.dp)) {
            Button("Sign in and sync", icon = "download-cloud", loading = work.busy,
                enabled = url.isNotBlank() && email.isNotBlank() && password.isNotEmpty(), onClick = ::submit)
            Button("Create a local vault instead", tone = Tone.Ghost) { ui.replace(Route.CreateVault) }
        }
        Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
            LinkButton("Need to run your own server?") { ui.say("See server/README.md for one-command hosting") }
        }
    }
}

@Composable
fun TestLink(busy: Boolean, enabled: Boolean, onClick: () -> Unit) =
    AppText(if (busy) "Testing…" else "Test", Type.Label, Modifier.press(enabled && !busy, onClick = onClick).padding(vertical = 10.dp),
        LocalPalette.current.accent.copy(alpha = if (busy || !enabled) .5f else 1f))

@Composable
fun UnlockScreen() {
    val ui = LocalUi.current
    val state = LocalVaultState.current
    val palette = LocalPalette.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val work = rememberAppWork()
    val biometric = rememberAppWork()
    val resetting = rememberAppWork()
    var password by remember { mutableStateOf("") }
    var help by remember { mutableStateOf(false) }
    val biometrics = state.settings.biometrics && remember { ui.host.biometricsAvailable() }
    fun submit() {
        if (password.isEmpty()) return
        focus.clearFocus()
        work.run({ work.error = it.reason; password = "" }) {
            ui.vault.unlock(password)
            ui.say("Vault unlocked", Flavor.Good)
        }
    }
    AuthShell(footer = { AppText("AES-256-GCM · PBKDF2 · keys stay on this device", Type.Small, size = 11.sp) }) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BrandMark(58.dp)
            AppText("Welcome back.", Type.Display, Modifier.padding(top = 18.dp), size = 43.sp)
            val session = state.session
            AppText(if (session != null) "Unlock the vault for ${session.email}" else "Unlock your vault to pick up where you left off.",
                Type.Small, Modifier.padding(top = 7.dp).widthIn(max = 300.dp), align = TextAlign.Center)
            if (session != null) {
                Row(Modifier.padding(top = 12.dp).background(palette.cardAlt, CircleShape).border(1.dp, palette.border, CircleShape).padding(10.dp, 5.dp),
                    Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Dot()
                    AppText("${serverHost(session.url)} · sync on", Type.Small, size = 11.sp)
                }
            }
        }
        Column(Modifier.padding(top = 30.dp), Arrangement.spacedBy(14.dp)) {
            Field("MASTER PASSWORD", password, { password = it; work.error = null }, placeholder = "Enter your master password", secure = true,
                autoFocus = !biometrics, error = work.error ?: biometric.error, onDone = ::submit)
            Button("Unlock vault", icon = "unlock", loading = work.busy, enabled = password.isNotEmpty(), onClick = ::submit)
            if (biometrics) Button("Use fingerprint or face", tone = Tone.Secondary, icon = "smile", loading = biometric.busy) {
                biometric.run({ if ((it as? VaultException)?.code != "biometric_cancelled") biometric.error = it.reason }) {
                    ui.vault.unlockWithBiometrics(ui.host::authenticate)
                    ui.say("Welcome back", Flavor.Good)
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.Center) {
            LinkButton("Forgot your master password?", color = palette.textMuted) { help = true }
        }
    }
    Sheet(help, { help = false }, "No recovery, by design",
        "The vault is encrypted with a key derived from your master password. Nobody can reset it for you.") {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Callout("Sign in on another device with the same master password to get your items back. The server only stores ciphertext.",
                title = "If you sync to a server")
            Callout("The only option is to erase this device's vault and start over. Server copies remain encrypted and unreadable without the password.",
                Notice.Danger, "If the password is gone")
            resetting.error?.let { Callout(it, Notice.Danger) }
            Button("Reset this device", tone = Tone.Danger, icon = "trash-2", loading = resetting.busy) {
                AlertDialog.Builder(context).setTitle("Erase this vault?")
                    .setMessage("All items on this device will be permanently deleted. Synced copies on your server are not affected.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Erase") { _, _ ->
                        resetting.run {
                            ui.vault.reset()
                            ui.say("Device vault erased", Flavor.Bad)
                        }
                    }.show()
            }
        }
    }
}

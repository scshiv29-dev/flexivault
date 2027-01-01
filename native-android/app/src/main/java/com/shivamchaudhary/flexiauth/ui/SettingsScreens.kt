package com.shivamchaudhary.flexiauth.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivamchaudhary.flexiauth.data.AndroidServices
import com.shivamchaudhary.flexiauth.data.QrCodes
import com.shivamchaudhary.flexiauth.vault.ApiException
import com.shivamchaudhary.flexiauth.vault.ConnectInput
import com.shivamchaudhary.flexiauth.vault.ConnectLink
import com.shivamchaudhary.flexiauth.vault.ConnectMode
import com.shivamchaudhary.flexiauth.vault.OtpAuth
import com.shivamchaudhary.flexiauth.vault.Passwords
import com.shivamchaudhary.flexiauth.vault.SecurityReport
import com.shivamchaudhary.flexiauth.vault.ServerInfo
import com.shivamchaudhary.flexiauth.vault.SyncStatus
import com.shivamchaudhary.flexiauth.vault.VaultException
import com.shivamchaudhary.flexiauth.vault.VaultItem

// Security report, settings and the sync server.

@Composable
fun SecurityScreen() {
    val ui = LocalUi.current
    val palette = LocalPalette.current
    val items = LocalVaultState.current.items
    val report = remember(items) { SecurityReport.analyse(items) }
    ListScreen {
        item {
            PageHeader("Security", "Audit", "A quiet check of what needs attention")
            val shape = RoundedCornerShape(26.dp)
            Column(Modifier.background(Brush.linearGradient(listOf(palette.auditTop, palette.card)), shape).border(1.dp, palette.border, shape).padding(18.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    ScoreRing(report.score, 112.dp, "Health")
                    Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
                        AppText(if (report.score >= 80) "In good shape" else if (report.score >= 55) "Room to improve" else "Action needed", Type.Caption, color = palette.accent)
                        AppText(report.label, Type.H1, size = 24.sp)
                        AppText("${count(report.totalLogins, "login")} checked against weak, reused and stale passwords.", Type.Small, size = 12.5.sp, lineHeight = 18.sp)
                    }
                }
                Divider(modifier = Modifier.padding(top = 18.dp, bottom = 14.dp))
                Row {
                    for ((label, value) in listOf("Weak" to report.weak.size, "Reused" to report.reused.size, "No 2FA" to report.missing2fa.size)) {
                        Column(Modifier.weight(1f)) {
                            AppText("$value", Type.Display, color = if (value == 0) palette.accent else palette.text, size = 26.sp, lineHeight = 30.sp)
                            AppText(label, Type.Caption, size = 9.sp)
                        }
                    }
                }
            }
            if (report.totalLogins == 0) {
                EmptyState("shield", "Nothing to audit yet", "Add a login and FlexiVault will check it for weak, reused and stale passwords.", "Add a login") { ui.push(Route.Edit()) }
            } else {
                SectionHeader("What to fix first")
                val suggestions = report.suggestions
                Card(padding = 0.dp, vertical = 4.dp) {
                    Rows(14.dp, suggestions.map { text -> {
                        Row(Modifier.padding(14.dp, 12.dp), Arrangement.spacedBy(11.dp)) {
                            Icon(if (suggestions.size == 1) "check-circle" else "arrow-up-right", 15.dp, palette.accent, Modifier.offset(y = 2.dp))
                            AppText(text, Type.Small, Modifier.weight(1f))
                        }
                    } })
                }
            }
        }
        fun section(key: String, title: String, rows: List<VaultItem>, right: @Composable (VaultItem) -> Unit) {
            if (rows.isEmpty()) return
            item(key) { SectionHeader(title) }
            items(rows.size, { "$key-${rows[it].id}" }) { index -> ItemRow(rows[index], { ui.push(Route.Item(rows[index].id)) }) { right(rows[index]) } }
        }
        section("weak", "Weak passwords · ${report.weak.size}", report.weak) {
            AppText(Passwords.strength(it.password.orEmpty()).label, Type.Caption, Modifier.background(palette.dangerSoft, CircleShape).padding(8.dp, 4.dp), palette.danger, 9.sp)
        }
        if (report.reused.isNotEmpty()) {
            item("reused") { SectionHeader("Reused passwords · ${report.reused.size}") }
            items(report.reused.size) { index ->
                val group = report.reused[index]
                Card(Modifier.padding(bottom = 9.dp), padding = 13.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTile("repeat", group[0].id, 38.dp)
                        Column(Modifier.weight(1f)) {
                            AppText("One password, ${group.size} accounts", Type.Strong, size = 14.sp)
                            AppText(group.joinToString(" · ") { it.name }, Type.Small, size = 12.sp, maxLines = 4)
                        }
                    }
                }
            }
        }
        section("2fa", "Missing two-factor · ${report.missing2fa.size}", report.missing2fa.take(6)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                AppText("Add", Type.Label, color = palette.accent, size = 11.sp)
                Icon("plus", 12.dp, palette.accent)
            }
        }
        section("stale", "Older than a year · ${report.stale.size}", report.stale.take(5)) { AppText("Rotate", Type.Caption, color = palette.warning) }
        if (report.totalLogins > 0) item("end") {
            AppText("Audit runs locally. Your passwords are never uploaded or analysed elsewhere.", Type.Small, Modifier.padding(top = 18.dp).fillMaxWidth(), size = 11.sp, align = TextAlign.Center)
        }
    }
}

// ---- Settings ----

@Composable
private fun SettingRow(
    icon: String, title: String, subtitle: String? = null, danger: Boolean = false, checked: Boolean? = null, enabled: Boolean = true,
    onClick: (() -> Unit)? = null, right: (@Composable () -> Unit)? = null,
) {
    val palette = LocalPalette.current
    val touch = if (onClick == null) Modifier else Modifier.press(enabled, if (checked != null) Role.Switch else Role.Button, onClick = onClick)
    Row((if (checked != null) touch.checked(checked) else touch).fillMaxWidth().heightIn(min = 58.dp).padding(12.dp, 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        IconTile(icon, title, 36.dp, palette.dangerSoft.takeIf { danger }, palette.danger.takeIf { danger })
        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
            AppText(title, Type.Strong, color = if (danger) palette.danger else Color.Unspecified, size = 14.sp)
            if (subtitle != null) AppText(subtitle, Type.Small, size = 12.sp, lineHeight = 17.sp)
        }
        when {
            right != null -> right()
            checked != null -> Toggle(checked, Modifier.dimmed(!enabled))
            onClick != null -> Icon("chevron-right", 17.dp, palette.textFaint)
        }
    }
}

private val AUTO_LOCK = listOf(1 to "After 1 minute", 5 to "After 5 minutes", 15 to "After 15 minutes", 30 to "After 30 minutes", 0 to "Never")

@Composable
fun SettingsScreen() {
    val ui = LocalUi.current
    val state = LocalVaultState.current
    val palette = LocalPalette.current
    val context = LocalContext.current
    val session = state.session
    val settings = state.settings
    val work = rememberAppWork()
    val syncing = rememberAppWork()
    val biometric = rememberAppWork()
    var sheet by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf("") }
    var armed by remember { mutableStateOf(false) }
    var biometrics by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(false) }
    val autofill = AndroidServices.autofillAvailable
    val passkeys = AndroidServices.passkeysAvailable
    // These change in Android settings, so look again whenever the user comes back.
    LifecycleResumeEffect(Unit) {
        biometrics = ui.host.biometricsAvailable()
        selected = AndroidServices.autofillSelected(context)
        onPauseOrDispose { }
    }
    fun attempt(block: suspend () -> Unit) = work.run({ ui.say(it.reason, Flavor.Bad) }, block)
    fun enableBiometrics() = biometric.run {
        ui.vault.enableBiometrics(password, ui.host::authenticate)
        sheet = null
        password = ""
        ui.say("Biometric unlock enabled", Flavor.Good)
    }

    Screen(130.dp) {
        PageHeader("Settings", "Preferences", "${count(state.items.size, "item")} on this device")

        SectionHeader("Account & sync")
        Card(padding = 0.dp, vertical = 2.dp) {
            Row(Modifier.padding(13.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                IconTile(if (session != null) "cloud" else "hard-drive", session?.url ?: "local", 46.dp)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    AppText(session?.let { serverHost(it.url) } ?: "Local-only vault", Type.Strong, maxLines = 1)
                    AppText(session?.email ?: "Nothing leaves this device", Type.Small, size = 12.sp, maxLines = 1)
                    if (session != null) Row(Modifier.padding(top = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                        Dot(color = if (state.syncStatus == SyncStatus.Error) palette.danger else palette.accent)
                        AppText(when {
                            state.syncStatus == SyncStatus.Syncing -> "Syncing…"
                            state.syncStatus == SyncStatus.Error -> "Needs attention"
                            state.lastSyncedAt > 0 -> "Synced ${relativeTime(state.lastSyncedAt)}"
                            else -> "Not synced yet"
                        }, Type.Small, size = 11.sp)
                    }
                }
                if (session != null) Button("Sync", Modifier, Tone.Soft, "refresh-cw", syncing.busy, small = true) {
                    syncing.run({ ui.say(it.reason, Flavor.Bad) }) { ui.vault.syncNow(); ui.say("Vault synced", Flavor.Good) }
                } else Button("Connect", Modifier, Tone.Soft, small = true) { ui.push(Route.Server()) }
            }
            state.syncError?.let { Callout(it, Notice.Danger, modifier = Modifier.padding(13.dp, 0.dp, 13.dp, 12.dp)) }
            Divider(60.dp)
            if (session != null) Rows(60.dp, listOf(
                { SettingRow("shield", "Server two-factor", "Protect server sign-in with a TOTP code", onClick = { ui.push(Route.TwoFactor) }) {
                    AppText(if (session.totpEnabled) "On" else "Off", Type.Label, color = if (session.totpEnabled) palette.accent else palette.textMuted)
                    Icon("chevron-right", 17.dp, palette.textFaint)
                } },
                { SettingRow("settings", "Manage server connection", session.url, onClick = { ui.push(Route.Server()) }) },
                { SettingRow("cloud-off", "Disconnect server", "Keep the encrypted vault on this device", onClick = { sheet = "disconnect" }) },
            )) else SettingRow("server", "Sync with a self-hosted server", "End-to-end encrypted, revision-based sync", onClick = { ui.push(Route.Server()) })
        }
        if (session == null) Callout("The FlexiVault server is one Node process with zero dependencies. Run it on a Pi, a VPS, or behind Tailscale.",
            title = "Host it yourself", modifier = Modifier.padding(top = 12.dp))

        SectionHeader("Security")
        Card(padding = 0.dp, vertical = 2.dp) {
            Rows(60.dp, buildList {
                add { SettingRow("clock", "Auto-lock", if (settings.autoLockMinutes == 0) "Never" else "After ${settings.autoLockMinutes} min", onClick = { sheet = "autolock" }) }
                add { SettingRow("smile", "Biometric unlock", if (biometrics) "Unlock with your face or fingerprint" else "No biometrics enrolled on this device",
                    checked = settings.biometrics, enabled = (biometrics || settings.biometrics) && !work.busy, onClick = {
                        if (settings.biometrics) attempt { ui.vault.disableBiometrics(); ui.say("Biometric unlock disabled") }
                        else { password = ""; biometric.error = null; sheet = "biometrics" }
                    }) }
                add { SettingRow("smartphone", "System autofill", if (!autofill) "Requires Android 8 or newer"
                    else if (selected) "Fill logins in apps and browsers after a device check" else "Cache logins, then choose FlexiVault in Android settings",
                    checked = settings.autofill, enabled = autofill && !work.busy, onClick = { attempt {
                        val next = !settings.autofill
                        ui.vault.setAutofill(next)
                        ui.say(if (!next) "System autofill disabled" else if (selected) "System autofill enabled" else "Autofill cache ready. Choose FlexiVault in Android settings.",
                            if (next) Flavor.Good else Flavor.Plain)
                    } }) }
                if (autofill) add { SettingRow("settings", "Android autofill settings", if (selected) "FlexiVault is the selected autofill service" else "Choose FlexiVault as your autofill service",
                    onClick = { attempt { AndroidServices.openAutofillSettings(context) } }) }
                add { SettingRow("key", "Android passkeys", if (passkeys) "Create and use passkeys in apps and Chrome" else "Requires Android 14 or newer",
                    onClick = if (passkeys) ({ attempt { AndroidServices.openPasskeySettings(context) } }) else null) }
                add { SettingRow("lock", "Master password", "No recovery by design · PBKDF2 210,000 rounds") }
                add { SettingRow("lock", "Lock now", onClick = { ui.vault.lock(); ui.say("Vault locked") }) }
            })
        }
        if (passkeys) Callout("Choose FlexiVault as your passkey provider in Android settings. Creating or using a passkey asks for your fingerprint, face, or screen lock. Passkeys sync as encrypted vault items.",
            title = "Passkeys stay in your encrypted vault", modifier = Modifier.padding(top = 10.dp))
        if (autofill && settings.autofill) {
            Callout(if (selected) "Android shows the biometric or screen-lock prompt over the app being filled, then fills the form. Native apps match by app name; add an Android package to a login for an exact match."
                else "Choose FlexiVault in Android autofill settings. The device prompt appears over the app being filled, then fills the form.",
                if (selected) Notice.Success else Notice.Warning, if (selected) "Autofill is ready" else "Finish autofill setup", Modifier.padding(top = 10.dp))
            if (selected) Callout("Open Chrome → Settings → Autofill and passwords → Autofill services and pick “Autofill using another service”. Restart Chrome after changing it. Other browsers use the Android picker directly.",
                title = "Using Chrome?", modifier = Modifier.padding(top = 10.dp))
        }

        SectionHeader("Appearance")
        Card(padding = 12.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((key, label, icon) in listOf(Triple("system", "System", "smartphone"), Triple("light", "Light", "sun"), Triple("dark", "Dark", "moon"))) {
                    val on = settings.theme == key
                    val ink = if (on) palette.accent else palette.textMuted
                    val shape = RoundedCornerShape(14.dp)
                    Column(Modifier.weight(1f).press(role = Role.RadioButton, dim = .7f) { attempt { ui.vault.setTheme(key) } }.chosen(on).heightIn(min = 62.dp)
                        .background(if (on) palette.accentSoft else palette.cardAlt, shape).border(1.dp, if (on) palette.accent else Color.Transparent, shape).padding(8.dp),
                        Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                        Icon(icon, 16.dp, ink)
                        AppText(label, Type.Label, color = ink)
                    }
                }
            }
        }

        SectionHeader("Vault data")
        Card(padding = 0.dp, vertical = 2.dp) {
            Rows(60.dp, listOf(
                { SettingRow("upload-cloud", "Import passwords", "CSV or JSON from another password manager", onClick = { ui.push(Route.Import) }) },
                { SettingRow("folder", "Groups", "Organize items into encrypted folders", onClick = { ui.push(Route.Groups()) }) },
                { SettingRow("download", "Copy encrypted backup", "JSON of ciphertext, KDF salt and iterations", onClick = { attempt {
                    val backup = ui.vault.exportBackup()
                    // Android limits what one app can hand to another, so a large vault may not fit.
                    try { context.copy(backup) } catch (_: RuntimeException) { throw IllegalStateException("This vault is too large for the clipboard. Sync it to a server instead.") }
                    ui.say("Encrypted backup copied to clipboard", Flavor.Good)
                    if (backup.length < 40_000) context.startActivity(Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, backup), "FlexiVault encrypted backup"))
                } }) },
                { SettingRow("terminal", "Self-host command", "docker compose up -d", onClick = { context.copy("docker compose up -d", false); ui.say("Command copied", Flavor.Good) }) },
                { SettingRow("trash-2", "Reset this device", "Erase the local vault and all keys", danger = true, onClick = { armed = false; sheet = "reset" }) },
            ))
        }

        SectionHeader("About")
        Card(padding = 0.dp, vertical = 2.dp) {
            val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
            Rows(60.dp, listOf(listOf("shield", "Encryption", "AES-256-GCM"), listOf("hash", "Key derivation", "PBKDF2 · 210k"), listOf("cloud", "Sync", "Self-hosted"), listOf("info", "Version", version))
                .map { (icon, title, value) -> { SettingRow(icon, title) { AppText(value, Type.Small) } } })
        }
        AppText("FlexiVault · keys stay with you", Type.Small, Modifier.padding(top = 20.dp).fillMaxWidth(), size = 11.sp, align = TextAlign.Center)
        AppText("Passphrase word list: EFF, CC BY 3.0 US", Type.Small, Modifier.padding(top = 2.dp).fillMaxWidth(), size = 11.sp, align = TextAlign.Center)
    }

    Sheet(sheet == "autolock", { sheet = null }, "Auto-lock", "Lock the vault after the app has been in the background.") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((minutes, label) in AUTO_LOCK) OptionRow(label, settings.autoLockMinutes == minutes) { attempt { ui.vault.setAutoLockMinutes(minutes); sheet = null } }
        }
    }
    Sheet(sheet == "biometrics", { sheet = null; password = "" }, "Enable biometric unlock", "Confirm your master password. The derived key is stored in the Android Keystore.", footer = {
        Button("Enable fingerprint or face", icon = "smile", loading = biometric.busy, enabled = password.isNotEmpty()) { enableBiometrics() }
    }) {
        Field("MASTER PASSWORD", password, { password = it; biometric.error = null }, placeholder = "Confirm your master password", secure = true, autoFocus = true,
            error = biometric.error, onDone = { if (password.isNotEmpty()) enableBiometrics() })
    }
    DisconnectSheet(sheet == "disconnect", { sheet = null }) { }
    Sheet(sheet == "reset", { sheet = null }, "Reset this device?", "This permanently erases the local vault and its encryption keys.", footer = {
        Button(if (armed) "Erase everything on this device" else "Reset this device", tone = Tone.Danger, icon = "trash-2", loading = work.busy) {
            if (!armed) armed = true else attempt { ui.vault.reset(); ui.say("Device vault erased", Flavor.Bad) }
        }
        Button("Cancel", tone = Tone.Ghost) { sheet = null }
    }) {
        Callout("There is no cloud copy we can restore. If you sync, the server copy stays encrypted and untouched.", Notice.Danger, "This cannot be undone")
        if (armed) Callout("${count(state.items.size, "item")} will be deleted from this device.", Notice.Warning, "Tap once more to confirm", Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun DisconnectSheet(open: Boolean, onClose: () -> Unit, onDone: () -> Unit) {
    val ui = LocalUi.current
    val work = rememberAppWork()
    Sheet(open, onClose, "Disconnect this server?", "The encrypted vault stays on this device. Nothing is deleted from your server.", footer = {
        Button("Disconnect", tone = Tone.Danger, icon = "cloud-off", loading = work.busy) {
            work.run({ ui.say(it.reason, Flavor.Bad) }) { ui.vault.disconnect(); onClose(); ui.say("Server disconnected"); onDone() }
        }
        Button("Keep connected", tone = Tone.Ghost, onClick = onClose)
    }) { Callout("Automatic sync stops immediately. You can reconnect later with the same account and master password.", Notice.Warning) }
}

// ---- Sync server ----

@Composable
private fun Facts(facts: List<Triple<String, String, String>>) {
    val palette = LocalPalette.current
    Card(padding = 0.dp, vertical = 2.dp) {
        Rows(59.dp, facts.map { (icon, title, body) -> {
            Row(Modifier.padding(13.dp), Arrangement.spacedBy(12.dp)) {
                IconTile(icon, title, 34.dp, palette.accentFaint, palette.accent)
                Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
                    AppText(title, Type.Strong, size = 13.5.sp)
                    AppText(body, Type.Small, size = 12.sp)
                }
            }
        } })
    }
}

@Composable
private fun QrCode(text: String) {
    val matrix = remember(text) { QrCodes.encode(text) }
    // Always dark on light: many scanners cannot read an inverted code.
    Canvas(Modifier.size(240.dp).background(Color.White, RoundedCornerShape(14.dp)).padding(6.dp)) {
        val cell = size.width / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + .5f, cell + .5f))
        }
    }
}

@Composable
fun ServerScreen(link: ConnectLink?) {
    val ui = LocalUi.current
    val leave = LocalLeave.current
    val state = LocalVaultState.current
    val palette = LocalPalette.current
    val focus = LocalFocusManager.current
    val session = state.session
    val work = rememberAppWork()
    val syncing = rememberAppWork()
    val testing = rememberWork()
    var url by remember { mutableStateOf(link?.server ?: session?.url.orEmpty()) }
    var email by remember { mutableStateOf(link?.email ?: if (link == null) session?.email.orEmpty() else "") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf(link?.invite.orEmpty()) }
    var needsCode by remember { mutableStateOf(false) }
    var needsInvite by remember { mutableStateOf(link?.invite != null) }
    var mismatch by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<ServerInfo?>(null) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var mine by remember { mutableStateOf(true) }
    fun edited() { work.error = null; mismatch = false }
    val scan = rememberConnectScanner({ edited(); work.error = it }) {
        edited()
        url = it.server
        email = it.email.orEmpty()
        it.invite?.let { found -> invite = found; needsInvite = true }
        info = null
        ui.say("Server details filled in", Flavor.Good)
    }
    fun submit(replace: Boolean = false) {
        focus.clearFocus()
        mismatch = false
        sheet = null
        work.run({ caught ->
            if (caught is ApiException) {
                if (caught.code == "totp_required" || caught.code == "invalid_totp") needsCode = true
                if (caught.code == "invite_required" || caught.code == "invalid_invite") needsInvite = true
            }
            mismatch = (caught as? VaultException)?.code == "salt_mismatch"
            work.error = caught.reason
        }) {
            val mode = ui.vault.connect(ConnectInput(url, email, password, code, invite, createIfMissing = session == null && !replace, replaceLocal = replace))
            leave()
            ui.say(when (mode) {
                ConnectMode.Created -> "Account created and vault uploaded"
                ConnectMode.Replaced -> "Device vault replaced with server copy"
                ConnectMode.SignedIn -> "Server connected"
            }, Flavor.Good)
        }
    }

    Screen {
        PageHeader(if (session != null) "Server connection" else "Connect a server", "Sync",
            if (session != null) "Reconnect, switch accounts, or manage this device's copy." else "Add end-to-end encrypted sync without changing your master password.", { ui.back() })
        if (session == null) Callout("Your vault is encrypted on this device. Connecting uploads ciphertext only — the server never sees your master password or item contents.", title = "Local-only right now")
        else {
            Card(tone = CardTone.Accent, padding = 15.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile("cloud", session.url, 44.dp, palette.card, palette.accent)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                        AppText(serverHost(session.url), Type.Strong, maxLines = 1)
                        AppText(session.email, Type.Small, size = 12.sp, maxLines = 1)
                    }
                    Icon("check-circle", 18.dp, palette.accent)
                }
                Divider(modifier = Modifier.padding(top = 15.dp, bottom = 13.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    @Composable
                    fun fact(label: String, value: String, modifier: Modifier, color: Color = Color.Unspecified) = Column(modifier) {
                        AppText(label, Type.Caption, size = 9.5.sp)
                        AppText(value, Type.Strong, color = color, size = 14.sp, maxLines = 1)
                    }
                    fact("Revision", "${session.revision}", Modifier.weight(1f))
                    fact("Server 2FA", if (session.totpEnabled) "Enabled" else "Off", Modifier.weight(1f), if (session.totpEnabled) palette.accent else Color.Unspecified)
                    fact("Last sync", relativeTime(state.lastSyncedAt).replaceFirstChar(Char::uppercase), Modifier.weight(1.4f))
                }
                ButtonRow(Modifier.padding(top = 15.dp)) {
                    Button("Sync now", Modifier.weight(1f), Tone.Secondary, "refresh-cw", syncing.busy, small = true) {
                        syncing.run({ ui.say(it.reason, Flavor.Bad) }) { ui.vault.syncNow(); ui.say("Vault synced", Flavor.Good) }
                    }
                    Button("Disconnect", Modifier.weight(1f), Tone.Secondary, "cloud-off", small = true) { sheet = "disconnect" }
                }
            }
            ButtonRow(Modifier.padding(top = 10.dp)) {
                Button("Show QR code", Modifier.weight(1f), Tone.Secondary, "maximize", small = true) { mine = true; sheet = "share" }
                Button("Two-factor", Modifier.weight(1f), Tone.Secondary, "shield", small = true) { ui.push(Route.TwoFactor) }
            }
        }

        SectionHeader(if (session != null) "Use another account" else "Server details")
        Button("Scan QR code", tone = Tone.Soft, icon = "maximize") { focus.clearFocus(); scan() }
        Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(16.dp)) {
            Field("SERVER URL", url, { url = it; info = null; edited() }, placeholder = "https://vault.example.com", icon = "server", keys = Keys.Url,
                hint = info?.let { "${it.name}${it.version?.let { version -> " · v$version" }.orEmpty()} · registration ${if (it.registrationOpen) "open" else if (it.inviteRequired) "by invite" else "closed"}" }
                    ?: "http:// is assumed for local addresses.",
                right = { TestLink(testing.busy, url.isNotBlank()) {
                    focus.clearFocus()
                    edited()
                    testing.run({ info = null; work.error = it.reason }) {
                        val found = ui.vault.serverInfo(url)
                        info = found
                        if (found.inviteRequired) needsInvite = true
                        if (found.inviteRequired) ui.say("Server found — new accounts need an invite code")
                        else if (!found.registrationOpen) ui.say("Server found — registration is closed")
                        else ui.say("Connected to ${found.name}", Flavor.Good)
                    }
                } })
            Field("EMAIL", email, { email = it; edited() }, placeholder = "you@example.com", icon = "mail", keys = Keys.Email)
            Field("MASTER PASSWORD", password, { password = it; edited() }, secure = true,
                placeholder = if (session != null) "Confirm the password for this vault" else "The password that encrypts your vault",
                hint = if (session != null) "Used on-device to derive the login verifier and unlock the server copy."
                    else "If the server has no account for this email, one is created with this vault's password.",
                onDone = if (needsCode || (needsInvite && session == null)) null else ({ submit() }))
            if (needsInvite && session == null) Field("INVITE CODE", invite, { invite = it; edited() }, placeholder = "From the server owner", icon = "key",
                hint = "Only needed the first time, to create your account on this server.")
            if (needsCode) Field("SERVER TWO-FACTOR CODE", code, { code = it.filter(Char::isDigit); edited() }, placeholder = "6-digit code", icon = "shield", keys = Keys.Number,
                maxLength = 6, mono = true, autoFocus = true, onDone = { submit() })
        }
        work.error?.let { Callout(it, if (mismatch) Notice.Warning else Notice.Danger, "Different vault on the server".takeIf { mismatch }, Modifier.padding(top = 16.dp)) }
        if (mismatch) Card(Modifier.padding(top = 10.dp), CardTone.Alt, 14.dp) {
            AppText("Replace this device's vault?", Type.Strong, size = 14.sp)
            AppText("The server copy was encrypted with a different master password. Replacing downloads that vault and discards this device's local items.", Type.Small, Modifier.padding(top = 3.dp))
            Button("Review replacement", Modifier.padding(top = 12.dp).fillMaxWidth(), Tone.Danger, "alert-triangle", small = true) { armed = false; sheet = "replace" }
        }
        Column(Modifier.padding(top = 22.dp), Arrangement.spacedBy(10.dp)) {
            Button(if (session != null) "Reconnect and sync" else if (info?.registrationOpen == false) "Sign in to server" else "Connect and sync", icon = "cloud", loading = work.busy,
                enabled = url.isNotBlank() && email.isNotBlank() && password.isNotEmpty()) { submit() }
            Button("Cancel", tone = Tone.Ghost) { ui.back() }
        }
        SectionHeader("How sync works")
        Facts(listOf(
            Triple("lock", "Zero-knowledge", "The server stores verifiers and ciphertext only."),
            Triple("git-merge", "Revision based", "Writes carry the last seen revision to avoid clobbering."),
            Triple("clock", "Merge by time", "Items resolve by updatedAt, deletions sync as tombstones."),
        ))
    }

    Sheet(sheet == "replace", { sheet = null }, "Replace this device's vault?", "This downloads the server vault and erases the local copy on this device.", footer = {
        Button(if (armed) "Replace and download now" else "I understand, continue", tone = Tone.Danger, icon = "download") { if (armed) submit(true) else armed = true }
        Button("Keep local vault", tone = Tone.Ghost) { sheet = null }
    }) {
        Callout("Anything that exists only on this device will be gone. If it is already synced to another account, it stays there.", Notice.Danger, "Local items will be discarded")
        if (armed) Callout("Tap the red button again to replace the local encrypted vault.", Notice.Warning, "Second confirmation", Modifier.padding(top = 12.dp))
    }
    if (session != null) Sheet(sheet == "share", { sheet = null }, "Connect another phone", "Scan this from FlexiVault on the other phone: Sign in to a server → Scan QR code.", footer = {
        Button("Done", tone = Tone.Ghost) { sheet = null }
    }) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            ChipRow(listOf(Chip("me", "My account", "user"), Chip("other", "Someone else", "user-plus")), if (mine) "me" else "other") { mine = it == "me" }
            QrCode(ConnectLink(session.url, session.email.takeIf { mine }).build())
            AppText(serverHost(session.url) + if (mine) " · ${session.email}" else "", Type.Small, align = TextAlign.Center)
            Callout(if (mine) "The code fills in the server and your email. Your master password is never in it — type it on the other phone."
                else "The code fills in only the server address. The other person signs in with their own email and master password, or creates a new account.")
        }
    }
    DisconnectSheet(sheet == "disconnect", { sheet = null }, leave)
}

@Composable
fun TwoFactorScreen() {
    val ui = LocalUi.current
    val leave = LocalLeave.current
    val palette = LocalPalette.current
    val focus = LocalFocusManager.current
    val copy = rememberCopy()
    val session = LocalVaultState.current.session
    val starting = rememberWork()
    val work = rememberAppWork()
    var link by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    val enabled = session?.totpEnabled == true
    fun begin() = starting.run { work.error = null; link = ui.vault.setupServerTotp(); code = "" }
    fun submit(on: Boolean) {
        if (code.length != 6) return
        focus.clearFocus()
        work.run {
            ui.vault.setServerTotp(on, code)
            leave()
            ui.say(if (on) "Server two-factor enabled" else "Server two-factor disabled", if (on) Flavor.Good else Flavor.Bad)
        }
    }

    Screen {
        PageHeader("Two-factor", "Server security", session?.let { "${serverHost(it.url)} · ${it.email}" } ?: "Protect sign-in to your sync account.", { ui.back() })
        if (session == null) {
            Callout("Server two-factor protects the account used to sync this vault. Connect a server first.", Notice.Warning, "No server connected")
            Button("Connect a server", Modifier.padding(top = 16.dp).fillMaxWidth(), icon = "server") { ui.replace(Route.Server()) }
            return@Screen
        }
        Card(tone = if (enabled) CardTone.Accent else CardTone.Card, padding = 15.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(if (enabled) "shield" else "shield-off", "", 44.dp, if (enabled) palette.card else palette.cardAlt, if (enabled) palette.accent else palette.textMuted)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    AppText(if (enabled) "Two-factor is on" else "Two-factor is off", Type.Strong)
                    AppText(if (enabled) "Sign-ins need a 6-digit code from your authenticator." else "Anyone with your password can download the encrypted vault.", Type.Small, size = 12.sp)
                }
                AppText(if (enabled) "On" else "Off", Type.Caption, Modifier.background(if (enabled) palette.accent else palette.cardStrong, CircleShape).padding(8.dp, 4.dp),
                    if (enabled) palette.accentInk else palette.textMuted, 9.sp)
            }
        }
        @Composable
        fun CodeField(label: String, icon: String, on: Boolean) {
            Field(label, code, { code = it.filter(Char::isDigit); work.error = null }, Modifier.padding(top = 14.dp), "123456", icon = icon, keys = Keys.Number, maxLength = 6,
                mono = true, onDone = { submit(on) })
            work.error?.let { Callout(it, Notice.Danger, modifier = Modifier.padding(top = 12.dp)) }
        }
        val setup = link
        when {
            enabled -> {
                SectionHeader("Disable two-factor")
                Card(padding = 15.dp) {
                    AppText("Enter a current code from your authenticator to remove the requirement from future server sign-ins.", Type.Small)
                    CodeField("AUTHENTICATOR CODE", "hash", false)
                    Button("Disable two-factor", Modifier.padding(top = 14.dp).fillMaxWidth(), Tone.Danger, "shield-off", work.busy, code.length == 6) { submit(false) }
                }
                Callout("If you lose the authenticator and two-factor stays enabled, you may be locked out of syncing this server account. Your local vault still unlocks with the master password.",
                    Notice.Warning, "Keep a recovery path", Modifier.padding(top = 14.dp))
            }
            setup != null -> {
                val secret = remember(setup) { OtpAuth.parse(setup).secret }
                SectionHeader("Finish setup")
                Card(padding = 15.dp) {
                    Step(1, "Add the key to your authenticator", "Choose “enter a setup key” and paste this secret. Time-based, SHA-1, 6 digits, 30 seconds.")
                    val shape = RoundedCornerShape(13.dp)
                    Row(Modifier.padding(top = 12.dp).press(label = "Copy setup key", dim = .7f) { copy("Setup key", secret) }.fillMaxWidth().background(palette.cardAlt, shape)
                        .border(1.dp, palette.border, shape).padding(14.dp, 13.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        AppText(secret.chunked(4).joinToString(" "), Type.Code, Modifier.weight(1f), size = 17.sp, lineHeight = 25.sp)
                        Icon("copy", 15.dp, palette.textMuted)
                    }
                    LinkButton("Copy otpauth:// link", "link") { copy("otpauth link", setup) }
                    Divider(modifier = Modifier.padding(vertical = 16.dp))
                    Step(2, "Enter the code it generates", "This proves the authenticator has the right secret before we switch two-factor on.")
                    CodeField("6-DIGIT CODE", "shield", true)
                    Button("Enable two-factor", Modifier.padding(top = 14.dp).fillMaxWidth(), icon = "check", loading = work.busy, enabled = code.length == 6) { submit(true) }
                    Button("Start over", Modifier.padding(top = 4.dp).fillMaxWidth(), Tone.Ghost, enabled = !starting.busy) { begin() }
                }
                Callout("The server stores this TOTP secret encrypted with its own key, separate from your vault key. Your vault items remain end-to-end encrypted.",
                    title = "Encrypted server-side", modifier = Modifier.padding(top = 14.dp))
            }
            else -> {
                SectionHeader("How it fits together")
                Facts(listOf(
                    Triple("lock", "Two layers", "Vault contents are end-to-end encrypted. Server 2FA adds a second gate to account sign-in."),
                    Triple("smartphone", "Standard TOTP", "Works with any authenticator app — 6 digits, 30 seconds, SHA-1."),
                    Triple("key", "No password change", "Your master password is untouched. Only new server sign-ins need the code."),
                ))
                starting.error?.let { Callout(it, Notice.Danger, modifier = Modifier.padding(top = 14.dp)) }
                Button("Set up two-factor", Modifier.padding(top = 18.dp).fillMaxWidth(), icon = "shield", loading = starting.busy) { begin() }
            }
        }
    }
}

@Composable
private fun Step(number: Int, title: String, body: String) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    StepNumber(number, number == 1)
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
        AppText(title, Type.Strong, size = 14.sp)
        AppText(body, Type.Small, size = 12.sp)
    }
}

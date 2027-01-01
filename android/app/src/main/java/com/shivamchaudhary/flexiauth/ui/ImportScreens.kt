package com.shivamchaudhary.flexiauth.ui

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivamchaudhary.flexiauth.data.QrCodes
import com.shivamchaudhary.flexiauth.vault.ImportPreview
import com.shivamchaudhary.flexiauth.vault.Importer
import com.shivamchaudhary.flexiauth.vault.Otp
import com.shivamchaudhary.flexiauth.vault.OtpAuth
import com.shivamchaudhary.flexiauth.vault.TotpConfig
import com.shivamchaudhary.flexiauth.vault.VaultItem
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Bringing codes and passwords in.

internal fun parseCodes(text: String): List<TotpConfig> = when {
    OtpAuth.isOtpAuthUrl(text) -> listOf(OtpAuth.parse(text))
    OtpAuth.isMigrationUrl(text) -> OtpAuth.parseMigration(text).also { require(it.isNotEmpty()) { "That migration code contained no TOTP accounts." } }
    else -> throw IllegalArgumentException("That is not an authenticator code. It should start with otpauth:// or otpauth-migration://.")
}

private fun TotpConfig.title() = listOfNotNull(issuer, label).filter(String::isNotEmpty).joinToString(" · ").ifEmpty { "Authenticator" }
private fun TotpConfig.toItem() = VaultItem(id = "", type = "totp", name = title(), username = label, totp = this)

@Composable
fun ScanScreen() {
    val ui = LocalUi.current
    val leave = LocalLeave.current
    val palette = LocalPalette.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val reading = rememberWork()
    val saving = rememberAppWork()
    var mode by remember { mutableStateOf("camera") }
    var found by remember { mutableStateOf<List<TotpConfig>>(emptyList()) }
    var pasted by remember { mutableStateOf("") }
    val form = remember { TotpForm() }
    fun clear() { reading.error = null; saving.error = null }
    fun read(text: String) { clear(); try { found = parseCodes(text) } catch (caught: Exception) { reading.error = caught.reason } }
    val scan = rememberQrScanner("Scan an authenticator QR code", ::read)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) reading.run {
            val text = withContext(Dispatchers.IO) { QrCodes.decode(context.contentResolver, uri) }
            read(requireNotNull(text?.ifBlank { null }) { "No QR code was found in that image." })
        }
    }
    fun save(codes: List<TotpConfig>) {
        focus.clearFocus()
        saving.run {
            if (codes.size == 1) ui.vault.add(codes[0].toItem()) else ui.vault.import(codes.map { it.toItem() })
            leave()
            ui.say(if (codes.size == 1) "Authenticator added" else "${codes.size} authenticators imported", Flavor.Good)
        }
    }

    Screen {
        PageHeader("Add a code", "Scan", "Scan or upload an otpauth QR code, or enter the secret by hand.", { ui.back() })
        ChipRow(listOf(Chip("camera", "Scan QR", "camera"), Chip("manual", "Enter key", "edit-3"), Chip("paste", "Paste link", "clipboard")), mode) { mode = it; clear() }
        Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(16.dp)) {
            when (mode) {
                "camera" -> {
                    Card(vertical = 28.dp) {
                        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                            Box(Modifier.size(64.dp).background(palette.accentFaint, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                                Icon("maximize", 26.dp, palette.accent)
                            }
                            AppText("Scan an authenticator QR code", Type.H3, align = TextAlign.Center)
                            AppText("Use the camera or pick a screenshot from your gallery. Everything is decoded on this device and nothing is uploaded.",
                                Type.Small, Modifier.widthIn(max = 300.dp), align = TextAlign.Center)
                            ButtonRow {
                                Button("Camera", Modifier.weight(1f), icon = "camera") { clear(); scan() }
                                Button("Image", Modifier.weight(1f), Tone.Secondary, "image", loading = reading.busy) { clear(); pick.launch("image/*") }
                            }
                        }
                    }
                    reading.error?.let { Callout(it, Notice.Danger) }
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        LinkButton("Import from Google Authenticator", "download") { mode = "paste"; clear() }
                        AppText("In Google Authenticator choose Transfer accounts → Export accounts, then scan the QR code or paste the migration link here.",
                            Type.Small, Modifier.widthIn(max = 300.dp), size = 11.5.sp, align = TextAlign.Center)
                    }
                }
                "manual" -> {
                    Callout("The service shows a setup key like JBSW Y3DP EHPK 3PXP. Spaces and dashes are ignored.")
                    TotpFields(form, autoFocus = true, onEdit = ::clear)
                    val now = rememberNow()
                    val preview = try { Otp.totp(form.build(), now) } catch (_: Exception) { null }
                    if (preview != null) Card(tone = CardTone.Accent, vertical = 14.dp) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Column {
                                AppText("Live preview", Type.Caption, color = palette.accent)
                                AppText(Otp.format(preview), Type.Code, size = 25.sp, lineHeight = 32.sp)
                            }
                            Icon("check-circle", 20.dp, palette.accent)
                        }
                    }
                    saving.error?.let { Callout(it, Notice.Danger) }
                    Button("Add authenticator", icon = "plus", loading = saving.busy, enabled = form.secret.isNotBlank()) {
                        try { save(listOf(form.build())) } catch (caught: IllegalArgumentException) { saving.error = caught.reason }
                    }
                }
                else -> {
                    Callout("Useful when the code was sent to you as text. Migration links from Google Authenticator work too.", title = "Paste an otpauth link")
                    Field("OTPAUTH LINK", pasted, { pasted = it; clear() }, placeholder = "otpauth://totp/GitHub:you?secret=…", icon = "link", multiline = true)
                    ButtonRow {
                        Button("Paste", Modifier.weight(1f), Tone.Secondary, "clipboard") {
                            val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                            val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context).toString() else ""
                            clear()
                            if (text.isNotBlank()) pasted = text else reading.error = "The clipboard is empty."
                        }
                        Button("Import", Modifier.weight(1f), icon = "download", enabled = pasted.isNotBlank()) { focus.clearFocus(); read(pasted) }
                    }
                    reading.error?.let { Callout(it, Notice.Danger) }
                }
            }
        }
        SectionHeader("Security note")
        Callout("The authenticator secret is encrypted with your vault key before storage. Only ciphertext is ever synced.", Notice.Success, "Secrets never leave the device")
    }
    val many = found.size > 1
    Sheet(found.isNotEmpty(), { found = emptyList() }, if (many) "Import ${found.size} authenticators?" else "Add this authenticator?",
        "Review before saving to your encrypted vault.", footer = {
        saving.error?.let { Callout(it, Notice.Danger) }
        Button(if (many) "Import all ${found.size}" else "Add to vault", icon = "download", loading = saving.busy) { save(found) }
        Button("Cancel", tone = Tone.Ghost) { found = emptyList() }
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (code in found.take(12)) Card(tone = CardTone.Alt, padding = 13.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile("hash", "", 34.dp, palette.accentFaint, palette.accent)
                    Column(Modifier.weight(1f)) {
                        AppText(code.title(), Type.Strong, size = 14.sp, maxLines = 1)
                        AppText("${code.algorithm} · ${code.digits} digits · ${code.period}s", Type.Small, size = 11.5.sp)
                    }
                    Icon("check", 16.dp, palette.accent)
                }
            }
            if (found.size > 12) AppText("and ${found.size - 12} more…", Type.Small, Modifier.fillMaxWidth(), align = TextAlign.Center)
        }
    }
}

// ---- Import from another password manager ----

private const val MAX_ITEMS = 5000
private const val MAX_FILE_BYTES = 32 * 1024 * 1024
private val FORMATS = mapOf(
    "bitwarden-csv" to "Bitwarden CSV", "1password-csv" to "1Password CSV", "chrome-csv" to "Chrome / Edge / Brave CSV",
    "lastpass-csv" to "LastPass CSV", "protonpass-csv" to "Proton Pass CSV", "dashlane-csv" to "Dashlane CSV",
    "keepass-csv" to "KeePassXC CSV", "generic-csv" to "Generic CSV", "bitwarden-json" to "Bitwarden JSON", "generic-json" to "Generic JSON",
)
private val TYPES = mapOf("login" to "Login", "note" to "Secure note", "card" to "Card", "identity" to "Identity", "totp" to "Authenticator")

private fun readFile(context: Context, uri: Uri): Pair<String, String> {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "import.csv"
    val bytes = ByteArrayOutputStream()
    requireNotNull(context.contentResolver.openInputStream(uri)) { "That file could not be read." }.use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            bytes.write(buffer, 0, size)
            require(bytes.size() <= MAX_FILE_BYTES) { "That file is too large to import." }
        }
    }
    return name to bytes.toString("UTF-8")
}

private suspend fun preview(name: String, text: String): ImportPreview = withContext(Dispatchers.Default) {
    Importer.import(name, text).also { require(it.totalRows > 0) { "The file has a header but no rows to import." } }
}

@Composable
fun ImportScreen() {
    val ui = LocalUi.current
    val leave = LocalLeave.current
    val palette = LocalPalette.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val saved = LocalVaultState.current.items.size
    val reading = rememberWork()
    val saving = rememberAppWork()
    var source by remember { mutableStateOf<String?>(null) }
    var pasting by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ImportPreview?>(null) }
    fun reset() { source = null; result = null; reading.error = null; saving.error = null }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) reading.run({ reset(); reading.error = it.reason }) {
            val (name, content) = withContext(Dispatchers.IO) { readFile(context, uri) }
            result = preview(name, content)
            source = name
            pasting = false
            text = ""
        }
    }

    Screen {
        PageHeader("Import passwords", "Move in",
            "Bring logins, notes, cards and authenticator secrets from another password manager. Everything is encrypted on this device before it is saved.", { ui.back() })
        Callout("CSV exports and Bitwarden JSON are supported. Password-protected or encrypted backups cannot be read here; export plain CSV/JSON from the other app, import it, then delete the export file.",
            title = "Use an unencrypted export")
        SectionHeader("Choose a source")
        Card(padding = 14.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile("upload", "", 40.dp, palette.accentFaint, palette.accent)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    AppText("CSV or JSON file", Type.Strong, size = 14.sp)
                    AppText("Bitwarden, 1Password, Chrome, Edge, Brave, LastPass, Dashlane, Proton Pass, KeePassXC and generic exports.", Type.Small, size = 12.sp)
                }
            }
            Button(source?.let { "Selected: $it" } ?: "Choose file", Modifier.padding(top = 10.dp).fillMaxWidth(), Tone.Secondary, "folder", reading.busy, small = true) {
                pick.launch(arrayOf("text/*", "application/json", "application/csv", "application/vnd.ms-excel", "application/octet-stream"))
            }
            Button("Paste CSV or JSON", Modifier.padding(top = 6.dp).fillMaxWidth(), Tone.Ghost, "clipboard", small = true) { pasting = !pasting }
        }
        if (pasting) {
            Field("PASTE EXPORT", text, { text = it; reset() }, Modifier.padding(top = 14.dp), "name,url,username,password\nExample,https://example.com,me,secret",
                multiline = true, minHeight = 178.dp, hint = "The header row is used to detect the format.")
            Button("Preview import", Modifier.padding(top = 10.dp).fillMaxWidth(), Tone.Secondary, "eye", reading.busy, text.isNotBlank(), true) {
                focus.clearFocus()
                reset()
                reading.run {
                    val content = text.trim()
                    val name = if (content.startsWith("{") || content.startsWith("[")) "pasted.json" else "pasted.csv"
                    result = preview(name, content)
                    source = name
                }
            }
        }
        reading.error?.let { Callout(it, Notice.Danger, modifier = Modifier.padding(top = 14.dp)) }

        result?.let { import ->
            val drafts = import.drafts
            val space = maxOf(0, MAX_ITEMS - saved)
            SectionHeader("Preview")
            Card(padding = 15.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                        AppText("${count(drafts.size, "item")} found", Type.Strong)
                        AppText(listOfNotNull(FORMATS[import.format], source).joinToString(" · "), Type.Small, size = 12.sp)
                    }
                    Box(Modifier.size(30.dp).background(palette.accentSoft, CircleShape), contentAlignment = Alignment.Center) { Icon("check", 14.dp, palette.accent) }
                }
                if (import.skipped > 0) AppText("${count(import.skipped, "row")} could not be read and will be skipped.", Type.Small, Modifier.padding(top = 12.dp), palette.warning)
                if (import.warnings.isNotEmpty()) Callout((import.warnings.take(3) + listOfNotNull("…and ${import.warnings.size - 3} more.".takeIf { import.warnings.size > 3 })).joinToString("\n"),
                    Notice.Warning, count(import.warnings.size, "warning"), Modifier.padding(top = 12.dp))
                for (draft in drafts.take(6)) {
                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTile(com.shivamchaudhary.flexiauth.vault.Presentation.icon(draft), "", 30.dp, palette.cardAlt, palette.accent)
                        Column(Modifier.weight(1f)) {
                            AppText(draft.name, Type.Strong, size = 13.5.sp, maxLines = 1)
                            AppText("${TYPES[draft.type]} · ${com.shivamchaudhary.flexiauth.vault.Presentation.subtitle(draft)}", Type.Small, size = 11.5.sp, maxLines = 1)
                        }
                        draft.folder?.let { AppText(it, Type.Caption, Modifier.widthIn(max = 90.dp), maxLines = 1) }
                    }
                }
                if (drafts.size > 6) AppText("…and ${drafts.size - 6} more.", Type.Small, Modifier.padding(top = 8.dp), size = 12.sp)
            }
            SectionHeader("Organize")
            Field("GROUP OVERRIDE (OPTIONAL)", group, { group = it }, placeholder = "e.g. Imported from Bitwarden", icon = "folder", keys = Keys.Words,
                hint = "Leave empty to keep the folders from the export. Set a group to put every imported item in one place.")
            if (drafts.size > space) Callout("This import would exceed the %,d item limit (%,d already saved, %,d spaces left). Import a smaller file or split the export."
                .format(MAX_ITEMS, saved, space), Notice.Warning, modifier = Modifier.padding(top = 14.dp))
            saving.error?.let { Callout(it, Notice.Danger, modifier = Modifier.padding(top = 14.dp)) }
            Column(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
                Button(if (drafts.isEmpty()) "Nothing to import" else "Import ${count(drafts.size, "item")}", icon = "download", loading = saving.busy,
                    enabled = drafts.size in 1..space) {
                    focus.clearFocus()
                    saving.run {
                        val folder = group.trim()
                        ui.vault.import(if (folder.isEmpty()) drafts else drafts.map { it.copy(folder = folder) })
                        leave()
                        ui.tab = 0
                        ui.say("${count(drafts.size, "item")} imported", Flavor.Good)
                    }
                }
                Button("Choose a different file", tone = Tone.Ghost) { reset(); text = ""; pasting = false }
            }
        }
        SectionHeader("How it works")
        Card(padding = 15.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                listOf("Export your vault from the other password manager as CSV or JSON.",
                    "Pick the file here. Nothing is uploaded: parsing happens on this device.",
                    "Groups become folders, logins keep their usernames, passwords and URLs, and valid TOTP secrets become live codes.",
                    "Delete the export file after importing; it contains plaintext secrets.").forEachIndexed { index, line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StepNumber(index + 1)
                        AppText(line, Type.Small, Modifier.weight(1f), size = 12.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun StepNumber(number: Int, strong: Boolean = false) {
    val palette = LocalPalette.current
    Box(Modifier.size(22.dp).background(if (strong) palette.accent else palette.cardAlt, CircleShape), contentAlignment = Alignment.Center) {
        AppText("$number", Type.Caption, color = if (strong) palette.accentInk else palette.accent, size = 10.sp, lineHeight = 12.sp)
    }
}

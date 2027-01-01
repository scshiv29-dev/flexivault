package com.shivamchaudhary.flexiauth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivamchaudhary.flexiauth.vault.Autofill
import com.shivamchaudhary.flexiauth.vault.CardDetails
import com.shivamchaudhary.flexiauth.vault.IdentityDetails
import com.shivamchaudhary.flexiauth.vault.Otp
import com.shivamchaudhary.flexiauth.vault.PasswordOptions
import com.shivamchaudhary.flexiauth.vault.Passwords
import com.shivamchaudhary.flexiauth.vault.Presentation
import com.shivamchaudhary.flexiauth.vault.TotpConfig
import com.shivamchaudhary.flexiauth.vault.VaultItem

// Creating and organising items.

private class Kind(val type: String, val icon: String, val title: String, val body: String, val eyebrow: String)

private val KINDS = listOf(
    Kind("login", "key", "Login", "Website, username, password and an optional authenticator.", "New login"),
    Kind("totp", "hash", "Authenticator", "Scan a QR code or enter a secret key for 6-digit codes.", "New authenticator"),
    Kind("note", "file-text", "Secure note", "Free-form encrypted text for anything that isn't a login.", "New note"),
    Kind("card", "credit-card", "Card", "Card number, holder, expiry and security code.", "New card"),
    Kind("identity", "user", "Identity", "Name, address, contact details and passport number.", "New identity"),
)

@Composable
fun NewItemScreen(group: String) {
    val ui = LocalUi.current
    val palette = LocalPalette.current
    Screen {
        PageHeader("What are you saving?", "New item", "Everything is encrypted on this device before it is stored.", { ui.back() })
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (kind in KINDS) {
                val main = kind.type == "login"
                Card(Modifier.press(label = "New ${kind.title}", dim = .7f) {
                    ui.replace(if (kind.type == "totp") Route.Scan else Route.Edit(type = kind.type, group = group))
                }, if (main) CardTone.Accent else CardTone.Card, 15.dp, 14.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(46.dp).background(if (main) palette.accent else palette.cardAlt, RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                            Icon(kind.icon, 20.dp, if (main) palette.accentInk else palette.text)
                        }
                        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                            AppText(kind.title, Type.H3)
                            AppText(kind.body, Type.Small, size = 12.5.sp)
                        }
                        Icon("arrow-right", 17.dp, if (main) palette.accent else palette.textFaint)
                    }
                }
            }
        }
        Button("Cancel", Modifier.padding(top = 14.dp).fillMaxWidth(), Tone.Ghost) { ui.back() }
    }
}

/** The authenticator fields, shared by the edit and scan screens. */
class TotpForm(from: TotpConfig? = null) {
    var secret by mutableStateOf(from?.secret.orEmpty())
    var issuer by mutableStateOf(from?.issuer.orEmpty())
    var label by mutableStateOf(from?.label.orEmpty())
    var algorithm by mutableStateOf(from?.algorithm ?: "SHA1")
    var digits by mutableStateOf("${from?.digits ?: 6}")
    var period by mutableStateOf("${from?.period ?: 30}")

    fun build(): TotpConfig {
        val clean = Otp.normaliseBase32(secret)
        require(clean.isNotEmpty()) { "Paste the secret key from the service's 2FA setup." }
        require(Otp.isValidBase32(clean)) { "That key is not valid base32. Check for missing characters." }
        try { Otp.decodeBase32(clean) } catch (_: Exception) { throw IllegalArgumentException("That key could not be decoded.") }
        return TotpConfig(clean, algorithm, digits.toIntOrNull()?.takeIf { it == 7 || it == 8 } ?: 6,
            (period.toIntOrNull() ?: 30).coerceIn(10, 300), issuer.trim().ifEmpty { null }, label.trim().ifEmpty { null })
    }
}

@Composable
fun TotpFields(form: TotpForm, autoFocus: Boolean = false, onEdit: () -> Unit) {
    Field("SECRET KEY", form.secret, { form.secret = it; onEdit() }, placeholder = "JBSWY3DPEHPK3PXP", icon = "hash", mono = true,
        keys = Keys.Capitals, autoFocus = autoFocus, hint = "Spaces and dashes are ignored.")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Field("SERVICE / ISSUER", form.issuer, { form.issuer = it }, Modifier.weight(1f), "GitHub", keys = Keys.Words)
        Field("ACCOUNT", form.label, { form.label = it }, Modifier.weight(1f), "you@example.com", keys = Keys.Email)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Field("DIGITS", form.digits, { form.digits = it.filter(Char::isDigit) }, Modifier.weight(1f), keys = Keys.Number, maxLength = 1, mono = true)
        Field("PERIOD (SECONDS)", form.period, { form.period = it.filter(Char::isDigit) }, Modifier.weight(1f), keys = Keys.Number, maxLength = 3, mono = true)
    }
    Column {
        AppText("ALGORITHM", Type.Label, Modifier.padding(start = 2.dp, bottom = 7.dp))
        ChipRow(listOf(Chip("SHA1", "SHA-1"), Chip("SHA256", "SHA-256"), Chip("SHA512", "SHA-512")), form.algorithm) { form.algorithm = it }
    }
}

private val PACKAGE_SEPARATOR = Regex("[\\s,;]+")
private fun String.orNull() = trim().ifEmpty { null }

@Composable
fun EditScreen(route: Route.Edit) {
    val ui = LocalUi.current
    val leave = LocalLeave.current
    val palette = LocalPalette.current
    val focus = LocalFocusManager.current
    val items = LocalVaultState.current.items
    val here = remember { ui.stack.last() }
    // The form starts from the item as it was when opened. Saving applies the
    // form to the newest copy, so fields this screen does not show survive.
    val existing = remember { items.find { it.id == route.id } }
    if (route.id != null && existing == null) return MissingItem("It may have been deleted on another device and synced over.")
    val type = existing?.type ?: route.type
    val kind = KINDS.find { it.type == type } ?: KINDS[0]
    val login = type == "login"
    val groups = remember(items) { Presentation.groups(items).map { it.name } }
    val work = rememberAppWork()

    @Composable fun text(value: String?) = remember { mutableStateOf(value.orEmpty()) }
    var name by text(existing?.name)
    var folder by text(existing?.folder ?: route.group)
    var favorite by remember { mutableStateOf(existing?.favorite ?: false) }
    var notes by text(existing?.notes)
    var url by text(existing?.urls?.firstOrNull())
    var packages by text(existing?.androidPackages?.joinToString(", "))
    var username by text(existing?.username)
    var password by text(existing?.password)
    var number by text(existing?.card?.number)
    var holder by text(existing?.card?.holder)
    var expiry by text(existing?.card?.expiry)
    var cvv by text(existing?.card?.cvv)
    var brand by text(existing?.card?.brand)
    var fullName by text(existing?.identity?.fullName)
    var email by text(existing?.identity?.email)
    var phone by text(existing?.identity?.phone)
    var address by text(existing?.identity?.address)
    var company by text(existing?.identity?.company)
    var passport by text(existing?.identity?.passport)
    val totp = remember { TotpForm(existing?.totp) }
    var withTotp by remember { mutableStateOf(type == "totp" || !existing?.totp?.secret.isNullOrEmpty()) }
    var generator by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(PasswordOptions()) }
    val edited = { work.error = null }

    /** Checks the form first, so nothing is half applied. */
    fun change(): (VaultItem) -> VaultItem {
        require(name.isNotBlank()) { "Give this item a name so you can find it later." }
        val code = if (type == "totp" || (login && withTotp)) totp.build() else null
        val apps = packages.split(PACKAGE_SEPARATOR).filter(String::isNotEmpty).distinct()
        if (login) {
            apps.find { !Autofill.isPackageName(it) }?.let {
                throw IllegalArgumentException("\"$it\" is not a valid Android package name. Use a value like com.example.app.")
            }
            require(apps.size <= Autofill.MAX_PACKAGES) { "Use at most ${Autofill.MAX_PACKAGES} Android package names." }
        }
        val form = listOf(number, holder, expiry, cvv, brand).map { it.orNull() }
        val person = listOf(fullName, email, phone, address, company, passport).map { it.orNull() }
        val title = name.trim(); val site = url.trim(); val note = notes.orNull(); val group = folder.orNull(); val star = favorite
        val user = username.orNull(); val secret = password.ifEmpty { null }
        return { item ->
            val base = item.copy(name = title, folder = group, favorite = star, notes = note)
            val urls = listOfNotNull(site.ifEmpty { null }) + item.urls.drop(1)
            when (type) {
                "login" -> base.copy(username = user, password = secret, androidPackages = apps, urls = urls, totp = code)
                "totp" -> base.copy(username = code?.label, totp = code)
                "card" -> base.copy(urls = urls, card = CardDetails(form[0], form[1], form[2], form[3], form[4]))
                "identity" -> base.copy(identity = IdentityDetails(person[0], person[1], person[2], person[3], person[4], person[5]))
                else -> base
            }
        }
    }
    fun save() {
        focus.clearFocus()
        work.run {
            val change = change()
            if (existing != null) {
                ui.vault.update(existing.id, change)
                leave()
                ui.say("Changes saved", Flavor.Good)
            } else {
                val created = ui.vault.add(change(VaultItem(id = "", type = type, name = "")))
                if (ui.stack.last() === here) ui.replace(Route.Item(created.id))
                ui.say("Added to your vault", Flavor.Good)
            }
        }
    }
    fun generate() {
        password = Passwords.generate(options)
        edited()
    }

    Screen {
        PageHeader(if (existing != null) "Edit item" else kind.title, if (existing != null) kind.title else kind.eyebrow,
            if (login) "Saved encrypted on-device and synced as ciphertext." else "Encrypted before it touches the disk.", { ui.back() }) {
            IconButton("star", if (favorite) "Remove from favorites" else "Add to favorites", color = if (favorite) palette.warning else palette.textMuted,
                background = if (favorite) palette.warningSoft else palette.cardAlt) { favorite = !favorite }
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Field("NAME", name, { name = it; edited() }, keys = Keys.Words, autoFocus = existing == null, placeholder = when (type) {
                "login", "totp" -> "e.g. GitHub"; "card" -> "e.g. Travel card"; "identity" -> "e.g. Passport"; else -> "e.g. Personal notes" })
            when (type) {
                "login" -> {
                    Field("USERNAME OR EMAIL", username, { username = it }, placeholder = "you@example.com", keys = Keys.Email)
                    Column {
                        Field("PASSWORD", password, { password = it }, placeholder = "Leave blank or generate one", secure = true,
                            right = { SmallIcon("zap", "Generate password", 18.dp, palette.accent) { generate() } })
                        if (password.isNotEmpty()) StrengthBar(remember(password) { Passwords.strength(password) }, Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp))
                        Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(16.dp)) {
                            LinkButton("Password options", "sliders") { focus.clearFocus(); generator = true }
                            if (password.isNotEmpty()) LinkButton("Clear", color = palette.textMuted) { password = "" }
                        }
                    }
                    Field("WEBSITE", url, { url = it }, placeholder = "https://example.com", icon = "globe", keys = Keys.Url,
                        hint = existing?.urls?.drop(1)?.takeIf { it.isNotEmpty() }?.let { "${count(it.size, "more website")} saved with this login." })
                    Field("ANDROID APP PACKAGE (OPTIONAL)", packages, { packages = it; edited() }, placeholder = "com.example.app", icon = "smartphone",
                        hint = "Optional. FlexiVault matches native apps by app name automatically. Add a package like com.example.app for an exact match. " +
                            "Find it after id= in the app's Play Store URL.")
                    SectionHeader("Two-factor authentication", top = 8.dp)
                    Card(Modifier.press(role = Role.Switch, dim = .7f) { withTotp = !withTotp }.checked(withTotp), padding = 15.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                                AppText("Add an authenticator", Type.Strong, size = 14.sp)
                                AppText("Generate 6-digit codes next to this login.", Type.Small, size = 12.5.sp)
                            }
                            Toggle(withTotp)
                        }
                    }
                }
                "card" -> {
                    Field("CARD NUMBER", number, { number = it }, placeholder = "4242 4242 4242 4242", icon = "credit-card", keys = Keys.Number, mono = true, maxLength = 23)
                    Field("CARDHOLDER", holder, { holder = it }, placeholder = "Name on the card", keys = Keys.Words)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Field("EXPIRY", expiry, { expiry = it }, Modifier.weight(1f), "MM / YY", maxLength = 7, mono = true)
                        Field("CVV", cvv, { cvv = it }, Modifier.weight(1f), "123", secure = true, keys = Keys.Number, maxLength = 4, mono = true)
                    }
                    Field("BRAND", brand, { brand = it }, placeholder = "Visa, Mastercard…", keys = Keys.Words)
                    Field("BILLING WEBSITE (OPTIONAL)", url, { url = it }, placeholder = "https://example.com", icon = "globe", keys = Keys.Url)
                }
                "identity" -> {
                    Field("FULL NAME", fullName, { fullName = it }, placeholder = "Ada Lovelace", icon = "user", keys = Keys.Words)
                    Field("EMAIL", email, { email = it }, placeholder = "ada@example.com", icon = "mail", keys = Keys.Email)
                    Field("PHONE", phone, { phone = it }, placeholder = "+1 555 0100", icon = "phone", keys = Keys.Phone)
                    Field("ADDRESS", address, { address = it }, placeholder = "Street, city, country", icon = "map-pin", multiline = true, keys = Keys.Words)
                    Field("COMPANY", company, { company = it }, placeholder = "Optional", icon = "briefcase", keys = Keys.Words)
                    Field("PASSPORT / ID NUMBER", passport, { passport = it }, placeholder = "Optional", icon = "credit-card", mono = true)
                }
            }
            if (type == "totp" || (login && withTotp)) {
                if (login) Callout("Paste the secret from the service's 2FA setup page, or scan its QR code from the Codes tab.")
                TotpFields(totp, onEdit = edited)
            }
            if (type == "note") Field("NOTE", notes, { notes = it }, placeholder = "Write anything. It stays encrypted.", multiline = true, minHeight = 218.dp, keys = Keys.Sentences)
            else Field("NOTES (OPTIONAL)", notes, { notes = it }, placeholder = "Recovery codes, context, reminders…", multiline = true, keys = Keys.Sentences)
            Field("GROUP (OPTIONAL)", folder, { folder = it }, placeholder = "e.g. Work, Banking, Family", icon = "folder", keys = Keys.Words,
                hint = "Groups are encrypted with the item and sync with your vault.")
            if (groups.isNotEmpty()) Column {
                AppText("EXISTING GROUPS", Type.Label, Modifier.padding(start = 2.dp, bottom = 7.dp))
                ChipRow(listOf(Chip("", "No group")) + groups.map { Chip(it, it) }, folder) { folder = it }
            }
        }
        work.error?.let { Callout(it, Notice.Danger, modifier = Modifier.padding(top = 16.dp)) }
        Column(Modifier.padding(top = 22.dp), Arrangement.spacedBy(10.dp)) {
            Button(if (existing != null) "Save changes" else "Add to vault", icon = if (existing != null) "check" else "plus", loading = work.busy,
                enabled = name.isNotBlank(), onClick = ::save)
            Button("Cancel", tone = Tone.Ghost) { ui.back() }
        }
    }
    Sheet(generator, { generator = false }, "Password generator", "Generated on-device with the platform CSPRNG.", footer = {
        // Keeps the password on screen; the current app replaces it with a new one here.
        Button("Use this password", icon = "check", enabled = password.isNotEmpty()) { generator = false }
        Button("Generate again", tone = Tone.Secondary, icon = "refresh-cw") { generate() }
    }) {
        Card(tone = CardTone.Alt, padding = 14.dp) { Selectable { AppText(password.ifEmpty { "Press generate to preview" }, Type.Code, lineHeight = 23.sp) } }
        AppText("LENGTH", Type.Label, Modifier.padding(top = 16.dp, bottom = 7.dp))
        ChipRow(listOf(12, 16, 20, 24, 32).map { Chip("$it", "$it") }, "${options.length}") { options = options.copy(length = it.toInt()); generate() }
        Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
            @Composable
            fun option(label: String, on: Boolean, next: PasswordOptions) =
                OptionRow(label, on, if (on) "check-circle" else "circle") { options = next; generate() }
            option("Uppercase letters", options.uppercase, options.copy(uppercase = !options.uppercase))
            option("Numbers", options.numbers, options.copy(numbers = !options.numbers))
            option("Symbols", options.symbols, options.copy(symbols = !options.symbols))
            option("Exclude look-alike characters", options.excludeAmbiguous, options.copy(excludeAmbiguous = !options.excludeAmbiguous))
        }
    }
}

// ---- Groups ----

@Composable
fun GroupsScreen(selected: String?) {
    val ui = LocalUi.current
    val leave = LocalLeave.current
    val items = LocalVaultState.current.items
    val groups = remember(items) { Presentation.groups(items) }
    val work = rememberAppWork()
    var sheet by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    fun open(name: String) { work.error = null; draft = if (name == "rename") selected.orEmpty() else ""; sheet = name }
    fun checked(): String? {
        val name = Presentation.normaliseGroupName(draft)
        work.error = if (name.isEmpty()) "Give the group a name." else if (name.length > 80) "Group names are limited to 80 characters." else null
        return name.takeIf { work.error == null }
    }
    fun create() { checked()?.let { sheet = null; ui.push(Route.NewItem(it)) } }
    val here = remember { ui.stack.last() }
    fun rename() {
        val name = checked() ?: return
        work.run {
            ui.vault.renameGroup(selected!!, name)
            sheet = null
            if (ui.stack.last() === here) ui.replace(Route.Groups(name))
            ui.say("Group renamed", Flavor.Good)
        }
    }

    if (selected != null) {
        val members = groups.find { it.name == selected }?.items.orEmpty()
        ListScreen {
            item {
                PageHeader(selected, "Group", "${count(members.size, "item")} in this group.", { ui.back() })
                ButtonRow(Modifier.padding(bottom = 12.dp)) {
                    Button("Add", Modifier.weight(1f), icon = "plus", small = true) { ui.push(Route.NewItem(selected)) }
                    Button("Rename", Modifier.weight(1.25f), Tone.Secondary, "edit-2", enabled = members.isNotEmpty(), small = true) { open("rename") }
                    Button("Delete", Modifier.weight(1.15f), Tone.Danger, "trash-2", enabled = members.isNotEmpty(), small = true) { open("delete") }
                }
            }
            items(members.size, { members[it].id }) { index -> ItemRow(members[index], { ui.push(Route.Item(members[index].id)) }) }
        }
        Sheet(sheet == "rename", { sheet = null }, "Rename group", "Items in this group move with it. Other groups are untouched.", footer = {
            Button("Save name", icon = "check", loading = work.busy, enabled = draft.isNotBlank(), onClick = ::rename)
        }) { Field("GROUP NAME", draft, { draft = it; work.error = null }, icon = "folder", keys = Keys.Words, autoFocus = true, error = work.error, onDone = ::rename) }
        Sheet(sheet == "delete", { sheet = null }, "Delete this group?",
            "The group label is removed from every item, but no item is deleted. Items move to No group.", footer = {
            Button("Delete group", tone = Tone.Danger, icon = "trash-2", loading = work.busy) {
                work.run {
                    ui.vault.deleteGroup(selected)
                    sheet = null
                    leave()
                    ui.say("Group removed; items were kept", Flavor.Good)
                }
            }
        }) {
            Callout("“$selected” has ${count(members.size, "item")}. They will stay in your vault.", Notice.Warning)
            work.error?.let { Callout(it, Notice.Danger, modifier = Modifier.padding(top = 10.dp)) }
        }
        return
    }

    Screen {
        PageHeader("Groups", "Organize", "Group related logins, notes and cards. Groups are encrypted with the items inside them and sync across devices.", { ui.back() })
        if (groups.isEmpty()) {
            EmptyState("folder", "No groups yet", "Create a group, then add the first item to it. The group appears as soon as an item is saved.", "Create a group") { open("create") }
        } else {
            Card(padding = 0.dp, vertical = 2.dp) {
                Rows(62.dp, groups.map { group -> {
                    Row(Modifier.press(label = "Open ${group.name} group") { ui.push(Route.Groups(group.name)) }.fillMaxWidth().padding(12.dp, 10.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        IconTile("folder", group.name, 38.dp)
                        Column(Modifier.weight(1f)) {
                            AppText(group.name, Type.Strong, size = 14.sp, maxLines = 1)
                            AppText(count(group.items.size, "item"), Type.Small, size = 12.sp)
                        }
                        Icon("chevron-right", 17.dp, LocalPalette.current.textFaint)
                    }
                } })
            }
            Button("New group", Modifier.padding(top = 18.dp).fillMaxWidth(), icon = "folder-plus") { open("create") }
        }
    }
    Sheet(sheet == "create", { sheet = null }, "New group",
        "Name the group, then choose what to add. Groups live inside encrypted items, so a group appears once it has its first item.", footer = {
        Button("Create and add item", icon = "arrow-right", enabled = draft.isNotBlank(), onClick = ::create)
    }) { Field("GROUP NAME", draft, { draft = it; work.error = null }, placeholder = "e.g. Work, Banking, Family", icon = "folder", keys = Keys.Words,
        autoFocus = true, error = work.error, onDone = ::create) }
}

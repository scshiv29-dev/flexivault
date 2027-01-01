package com.shivamchaudhary.flexiauth.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivamchaudhary.flexiauth.vault.Otp
import com.shivamchaudhary.flexiauth.vault.Presentation
import com.shivamchaudhary.flexiauth.vault.SecurityReport
import com.shivamchaudhary.flexiauth.vault.SyncStatus
import com.shivamchaudhary.flexiauth.vault.VaultItem

@Composable
fun ItemRow(item: VaultItem, onClick: () -> Unit, right: (@Composable () -> Unit)? = null) {
    val palette = LocalPalette.current
    Row(Modifier.press(onClick = onClick).fillMaxWidth().padding(4.dp, 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        IconTile(Presentation.icon(item), item.name.ifEmpty { item.id }, 44.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppText(item.name.ifEmpty { "Untitled" }, Type.Strong, Modifier.weight(1f, fill = false), maxLines = 1)
                if (item.favorite) Icon("star", 11.dp, palette.warning)
            }
            AppText(Presentation.subtitle(item), Type.Small, size = 12.5.sp, maxLines = 1)
        }
        if (right != null) right() else Icon("chevron-right", 17.dp, palette.textFaint)
    }
}

// ---- Vault ----

internal val LIST_PADDING = PaddingValues(start = 22.dp, end = 22.dp, bottom = 130.dp)

@Composable
fun VaultScreen() {
    val ui = LocalUi.current
    val state = LocalVaultState.current
    val palette = LocalPalette.current
    val items = state.items
    val groups = remember(items) { Presentation.groups(items) }
    val group = ui.group.takeIf { name -> groups.any { it.name == name } }.orEmpty()
    val filtered = remember(items, ui.category, ui.query, group) {
        Presentation.filter(items, ui.category, ui.query).filter { group.isEmpty() || it.folder?.trim() == group }
    }
    val sections = remember(filtered) { Presentation.alphabetical(filtered) }
    val searching = ui.query.isNotBlank()
    val pinned = if (!searching && ui.category == "all" && group.isEmpty()) items.filter { it.favorite } else emptyList()

    PullToSync {
        LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), LIST_PADDING) {
            item("header") { VaultHeader(groups.map { Chip(it.name, it.name, count = it.items.size) }, group) }
            if (items.isEmpty()) {
                item("empty") {
                    EmptyState("shield", "A clean slate", "Add a login, a secure note, or your first authenticator. Everything is encrypted before it touches the disk.",
                        "Add your first item") { ui.push(Route.NewItem()) }
                }
            } else if (filtered.isEmpty()) {
                item("empty") {
                    if (searching) EmptyState("search", "Nothing matches", "Try a different name, username or website.", "Clear search", true) { ui.query = "" }
                    else EmptyState("search", "Nothing here yet", "Add an item to this category, or switch filters.", "Add an item", true) { ui.push(Route.NewItem(group)) }
                }
            }
            if (pinned.isNotEmpty()) {
                item("pinned") { SectionHeader("Pinned", "View all".takeIf { pinned.size > 4 }) { ui.category = "favorites" } }
                items(pinned.take(4), { "pin-${it.id}" }, { "item" }) { item ->
                    ItemRow(item, { ui.push(Route.Item(item.id)) }) { Icon("star", 15.dp, palette.warning) }
                }
            }
            if (searching && filtered.isNotEmpty()) item("results") { SectionHeader(count(filtered.size, "result")) }
            for ((letter, group) in sections) {
                if (!searching) item("letter-$letter") {
                    Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 3.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                        AppText("$letter", Type.Caption, color = palette.accent)
                        Divider(modifier = Modifier.weight(1f))
                        AppText("${group.size}", Type.Caption, color = palette.textFaint)
                    }
                }
                items(group, { it.id }, { "item" }) { item ->
                    ItemRow(item, { ui.push(Route.Item(item.id)) }, if (item.totp?.secret.isNullOrEmpty() || item.type == "totp") null else ({ TwoFactorBadge() }))
                }
            }
        }
    }
}

@Composable
private fun TwoFactorBadge() {
    val palette = LocalPalette.current
    Row(Modifier.heightIn(min = 24.dp).background(palette.accentFaint, CircleShape).border(1.dp, palette.border, CircleShape).padding(horizontal = 7.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Icon("hash", 11.dp, palette.accent)
        AppText("2FA", Type.Caption, color = palette.accent, size = 9.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VaultHeader(groups: List<Chip>, group: String) = Column {
    val ui = LocalUi.current
    val state = LocalVaultState.current
    val palette = LocalPalette.current
    val items = state.items
    val session = state.session
    val sync = rememberAppWork()
    val failed = state.syncStatus == SyncStatus.Error
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Brand()
        Box(Modifier.press(label = "Open settings") { ui.tab = 3 }.size(42.dp).background(palette.cardAlt, CircleShape).border(1.dp, palette.borderStrong, CircleShape),
            contentAlignment = Alignment.Center) {
            AppText((session?.email?.firstOrNull() ?: 'F').uppercase(), Type.Strong, size = 14.sp)
            Box(Modifier.align(Alignment.BottomEnd).size(10.dp).background(palette.background, CircleShape).padding(2.dp)
                .background(if (session != null) palette.accent else palette.warning, CircleShape))
        }
    }
    AppText(greeting(), Type.Caption, Modifier.padding(top = 20.dp), palette.accent)
    AppText("Your vault.", Type.Display)
    AppText("${count(items.size, "item")} · end-to-end encrypted${session?.let { " · ${serverHost(it.url)}" }.orEmpty()}", Type.Small, Modifier.padding(top = 4.dp))

    val codes = items.count { !it.totp?.secret.isNullOrEmpty() }
    FlowRow(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        StatusPill(when {
            session == null -> "cloud-off"
            state.syncStatus == SyncStatus.Syncing -> "refresh-cw"
            failed -> "alert-circle"
            else -> "check-circle"
        }, when {
            session == null -> "Local only"
            state.syncStatus == SyncStatus.Syncing -> "Syncing…"
            failed -> "Sync needs attention"
            state.lastSyncedAt > 0 -> "Synced ${relativeTime(state.lastSyncedAt)}"
            else -> "Ready to sync"
        }, if (failed) palette.danger else if (session != null) palette.accent else palette.textMuted, failed) {
            if (session == null) ui.push(Route.Server()) else sync.run { ui.vault.syncNow() }
        }
        StatusPill("hash", "${count(codes, "code")} live", palette.accent, false) { ui.tab = 1 }
    }
    state.syncError?.let { Callout(it, Notice.Danger, modifier = Modifier.padding(top = 12.dp)) }

    val report = remember(items) { SecurityReport.analyse(items) }
    Card(Modifier.padding(top = 16.dp).press(label = "Open security report", dim = .85f) { ui.tab = 2 }, CardTone.Accent, 15.dp, 14.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            ScoreRing(report.score, 58.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                AppText("Vault health", Type.Strong)
                AppText("${report.label} · ${report.weak.size} weak · ${report.reused.size} reused", Type.Small, size = 12.5.sp)
            }
            Icon("arrow-up-right", 17.dp, palette.accent)
        }
    }
    Box(Modifier.padding(top = 18.dp, bottom = 12.dp)) { SearchBar(ui.query) { ui.query = it } }
    ChipRow(listOf(
        Chip("all", "All", count = items.size),
        Chip("favorites", "Favorites", "star", items.count { it.favorite }),
        Chip("logins", "Logins", count = items.count { it.type == "login" }),
        Chip("codes", "2FA", "hash", codes),
        Chip("cards", "Cards", count = items.count { it.type == "card" }),
        Chip("notes", "Notes", count = items.count { it.type == "note" || it.type == "identity" }),
    ), ui.category) { ui.category = it }
    if (groups.isNotEmpty()) {
        SectionHeader("Groups", "Manage") { ui.push(Route.Groups()) }
        ChipRow(listOf(Chip("", "All groups", count = items.size)) + groups, group) { ui.group = it }
    }
}

@Composable
private fun StatusPill(icon: String, label: String, color: Color, failed: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.press(onClick = onClick).heightIn(min = 34.dp).background(if (failed) palette.dangerSoft else palette.card, CircleShape)
        .border(1.dp, if (failed) Color.Transparent else palette.border, CircleShape).padding(horizontal = 12.dp),
        Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        Icon(icon, 13.dp, color)
        AppText(label, Type.Label, color = if (failed) palette.danger else palette.textMuted)
    }
}

/** Pull down at the top of the list to sync. */
@Composable
private fun PullToSync(content: @Composable () -> Unit) {
    val ui = LocalUi.current
    val palette = LocalPalette.current
    val connected = LocalVaultState.current.session != null
    val work = rememberAppWork()
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    var pulled by remember { mutableFloatStateOf(0f) }
    val connection = remember(connected) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pulled <= 0 || available.y >= 0) return Offset.Zero
                val used = maxOf(available.y, -pulled)
                pulled += used
                return Offset(0f, used)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!connected || source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
                pulled = minOf(pulled + available.y / 2, threshold * 1.3f)
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                val sync = pulled >= threshold
                pulled = 0f
                // A failure is shown by the sync status on this screen.
                if (sync) work.run { ui.vault.syncNow() }
                return Velocity.Zero
            }
        }
    }
    Box(Modifier.fillMaxSize().background(palette.background).statusBarsPadding().imePadding().enter().nestedScroll(connection)) {
        content()
        if (pulled > 0 || work.busy) {
            val shown = if (work.busy) threshold else pulled
            Box(Modifier.align(Alignment.TopCenter).graphicsLayer { translationY = shown - size.height; alpha = (shown / threshold).coerceAtMost(1f) }
                .size(40.dp).background(palette.card, CircleShape).border(1.dp, palette.border, CircleShape), contentAlignment = Alignment.Center) {
                if (work.busy) Spinner(palette.accent) else Icon("refresh-cw", 17.dp, palette.accent)
            }
        }
    }
}

// ---- Codes ----

@Composable
fun CodesScreen() {
    val ui = LocalUi.current
    val palette = LocalPalette.current
    val items = LocalVaultState.current.items
    var query by remember { mutableStateOf("") }
    val codes = remember(items) { items.filter { !it.totp?.secret.isNullOrEmpty() } }
    val filtered = remember(codes, query) { Presentation.filter(codes, "all", query) }
    ListScreen {
        item("header") {
            PageHeader("Codes", "Authenticator", if (codes.isEmpty()) "Two-factor codes, beside your logins" else "${count(codes.size, "code")} refreshing on one clock") {
                IconButton("maximize", "Scan a QR code", color = palette.accent, background = palette.accentSoft) { ui.push(Route.Scan) }
            }
            if (codes.isNotEmpty()) Box(Modifier.padding(bottom = 16.dp)) { SearchBar(query, "Search codes") { query = it } }
        }
        if (codes.isEmpty()) item("empty") {
            EmptyState("hash", "No authenticators yet", "Scan the QR code from a website's security settings, or paste the setup key by hand.", "Scan a QR code") { ui.push(Route.Scan) }
        } else if (filtered.isEmpty()) item("empty") {
            EmptyState("search", "No matching codes", "Try the issuer name or account email.", "Clear search", true) { query = "" }
        }
        items(filtered, { it.id }) { item ->
            Box(Modifier.padding(bottom = 10.dp)) { TotpCard(item) { ui.push(Route.Item(item.id)) } }
        }
        if (codes.isNotEmpty()) item("footer") {
            Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                Button("Add another authenticator", tone = Tone.Secondary, icon = "plus") { ui.push(Route.Scan) }
                AppText("Codes are generated on this device. The secret never leaves the vault.", Type.Small, size = 11.sp)
            }
        }
    }
}

@Composable
fun TotpCard(item: VaultItem, onOpen: () -> Unit) {
    val palette = LocalPalette.current
    val copy = rememberCopy()
    val totp = item.totp ?: return
    val period = if (totp.period > 0) totp.period else 30
    val now = rememberNow()
    val step = now / 1000 / period
    val code = remember(totp, step) { try { Otp.totp(totp.copy(period = period), step * period * 1000) } catch (_: Exception) { null } }
    Card(padding = 15.dp) {
        if (code == null) {
            AppText("This authenticator has an invalid secret.", Type.Small, color = palette.danger)
            return@Card
        }
        val remaining = Otp.secondsRemaining(period, now).toInt()
        val urgent = remaining <= 5
        val color = if (urgent) palette.danger else palette.accent
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(Presentation.icon(item), item.name.ifEmpty { item.id }, 42.dp)
            Column(Modifier.weight(1f).press(onClick = onOpen)) {
                AppText(item.name, Type.Strong, maxLines = 1)
                AppText(listOf(totp.issuer, totp.label, item.username).firstOrNull { !it.isNullOrEmpty() } ?: "Authenticator", Type.Small, size = 12.sp, maxLines = 1)
            }
            ProgressRing(42.dp, 3.5.dp, remaining.toFloat() / period, color) {
                AppText("$remaining", Type.Code, color = if (urgent) palette.danger else palette.textMuted, size = 12.sp, lineHeight = 16.sp)
            }
        }
        Row(Modifier.padding(top = 13.dp).press(label = "Copy code", dim = .7f) { copy("Code", code) }.fillMaxWidth().background(palette.cardAlt, RoundedCornerShape(14.dp))
            .padding(15.dp, 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            AppText(Otp.format(code), Type.Code, color = if (urgent) palette.danger else palette.text, size = 27.sp, lineHeight = 34.sp,
                override = TextStyle(letterSpacing = 2.2.sp))
            Icon("copy", 15.dp, palette.textMuted)
        }
        Box(Modifier.padding(top = 11.dp).fillMaxWidth().height(3.dp).background(palette.cardStrong, CircleShape)) {
            Box(Modifier.fillMaxWidth(remaining.toFloat() / period).height(3.dp).background(color, CircleShape))
        }
    }
}

// ---- One item ----

@Composable
fun InfoRow(icon: String, label: String, value: String, mono: Boolean = false, onCopy: (() -> Unit)? = null, onClick: (() -> Unit)? = null,
            trailing: (@Composable () -> Unit)? = null) {
    val palette = LocalPalette.current
    Row((if (onClick != null) Modifier.press(onClick = onClick) else Modifier).fillMaxWidth().heightIn(min = 58.dp).padding(13.dp, 8.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(29.dp, 20.dp), contentAlignment = Alignment.Center) { Icon(icon, 15.dp, palette.textFaint) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
            AppText(label, Type.Caption, size = 9.5.sp)
            val text = @Composable { AppText(value, if (mono) Type.Code else Type.Strong, size = if (mono) 13.sp else 14.sp, lineHeight = 20.sp, maxLines = if (mono) 6 else 3) }
            if (onClick == null) Selectable(text) else text()
        }
        if (trailing != null) trailing()
        if (onCopy != null) SmallIcon("copy", "Copy $label", 14.dp, palette.textFaint, onCopy)
    }
}

/** Rows separated by dividers. */
@Composable
fun Rows(inset: androidx.compose.ui.unit.Dp, rows: List<@Composable () -> Unit>) = rows.forEachIndexed { index, row ->
    if (index > 0) Divider(inset)
    row()
}

private val SCHEME = Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE)

@Composable
fun MissingItem(body: String) {
    val ui = LocalUi.current
    Screen {
        PageHeader("Not found", onBack = { ui.back() })
        Callout(body, Notice.Warning, "This item is gone")
        Button("Back to vault", Modifier.padding(top = 16.dp).fillMaxWidth(), Tone.Secondary) { ui.home() }
    }
}

@Composable
fun ItemScreen(id: String) {
    val ui = LocalUi.current
    val leave = LocalLeave.current
    val palette = LocalPalette.current
    val context = LocalContext.current
    val copy = rememberCopy()
    val work = rememberAppWork()
    val current = LocalVaultState.current.items.find { it.id == id }
    var last by remember { mutableStateOf(current) }
    if (current != null) last = current
    // Keep showing a deleted item until this screen has closed.
    val item = current ?: last.takeIf { work.busy } ?: return MissingItem("It may have been deleted here or on another synced device.")
    var revealed by remember { mutableStateOf(emptySet<String>()) }
    var deleting by remember { mutableStateOf(false) }

    @Composable
    fun Secret(icon: String, label: String, value: String, hidden: String) {
        val shown = label in revealed
        InfoRow(icon, label, if (shown) value else hidden, mono = true, onCopy = { copy(label, value) }) {
            SmallIcon(if (shown) "eye-off" else "eye", if (shown) "Hide $label" else "Show $label") { revealed = if (shown) revealed - label else revealed + label }
        }
    }

    Screen {
        PageHeader(item.name.ifEmpty { "Untitled" }, Presentation.typeLabel(item),
            listOfNotNull(item.folder, "Updated ${relativeTime(item.updatedAt)}").joinToString(" · "), { ui.back() }) {
            IconButton("star", if (item.favorite) "Unfavorite" else "Favorite", 38.dp, color = if (item.favorite) palette.warning else palette.textMuted,
                background = if (item.favorite) palette.warningSoft else palette.cardAlt) { work.run({ ui.say(it.reason, Flavor.Bad) }) { ui.vault.toggleFavorite(id) } }
            IconButton("edit-3", "Edit item", 38.dp, 17.dp, palette.accent, palette.accentSoft) { ui.push(Route.Edit(id)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(Presentation.icon(item), item.name.ifEmpty { item.id }, 50.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                AppText(item.name.ifEmpty { "Untitled" }, Type.Strong, maxLines = 1)
                AppText(listOfNotNull(item.folder, Presentation.typeLabel(item)).joinToString(" · "), Type.Small, size = 12.5.sp, maxLines = 1)
            }
        }
        if (item.type == "login") {
            val rows = buildList<@Composable () -> Unit> {
                item.username?.ifEmpty { null }?.let { value -> add { InfoRow("user", "Username", value, onCopy = { copy("Username", value) }) } }
                item.password?.ifEmpty { null }?.let { value -> add { Secret("lock", "Password", value, "••••••••••••") } }
                for (url in item.urls.filter(String::isNotBlank)) add {
                    InfoRow("globe", "Website", url.replace(Regex("^https?://"), ""), onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(if (SCHEME.containsMatchIn(url)) url else "https://$url")))
                        } catch (_: Exception) {
                            ui.say("Could not open that link", Flavor.Bad)
                        }
                    }) { Icon("external-link", 15.dp, palette.textMuted) }
                }
            }
            if (rows.isNotEmpty()) {
                SectionHeader("Credentials")
                Card(padding = 0.dp, vertical = 2.dp) { Rows(52.dp, rows) }
            }
        }
        item.passkey?.let { passkey ->
            SectionHeader("Passkey")
            Card(padding = 0.dp, vertical = 2.dp) {
                Rows(52.dp, buildList {
                    add { InfoRow("key", "Relying party", passkey.optString("rpId")) }
                    add { InfoRow("shield", "Credential ID", Presentation.lastFour(passkey.optString("credentialId")), mono = true) }
                    add { InfoRow("clock", "Created", formatDate(passkey.optLong("createdAt"))) }
                    passkey.optLong("lastUsedAt").takeIf { it > 0 }?.let { used -> add { InfoRow("activity", "Last used", formatDate(used)) } }
                })
            }
            Callout("Android offers this passkey in apps and privileged browsers. FlexiVault asks for your fingerprint, face, or screen lock before signing.",
                title = "Sign in with a passkey", modifier = Modifier.padding(top = 10.dp))
        }
        if (!item.totp?.secret.isNullOrEmpty()) Box(Modifier.padding(top = 20.dp)) { TotpCard(item) { ui.push(Route.Edit(id)) } }
        if (item.type == "card") {
            val card = item.card
            SectionHeader("Card details")
            Card(padding = 0.dp, vertical = 2.dp) {
                Rows(52.dp, buildList {
                    card?.number?.ifEmpty { null }?.let { value -> add { Secret("credit-card", "Card number", value, if (value.length <= 4) value else "•••• •••• " + Presentation.lastFour(value)) } }
                    card?.holder?.ifEmpty { null }?.let { value -> add { InfoRow("user", "Cardholder", value, onCopy = { copy("Cardholder", value) }) } }
                    card?.expiry?.ifEmpty { null }?.let { value -> add { InfoRow("calendar", "Expiry", value) } }
                    card?.cvv?.ifEmpty { null }?.let { value -> add { Secret("shield", "Security code", value, "•••") } }
                    card?.brand?.ifEmpty { null }?.let { value -> add { InfoRow("tag", "Brand", value) } }
                    if (isEmpty()) add { AppText("No card details saved yet.", Type.Small, Modifier.padding(14.dp)) }
                })
            }
        }
        if (item.type == "identity") {
            val identity = item.identity
            SectionHeader("Identity")
            val details = listOf(Triple("user", "Full name", identity?.fullName), Triple("mail", "Email", identity?.email), Triple("phone", "Phone", identity?.phone),
                Triple("map-pin", "Address", identity?.address), Triple("briefcase", "Company", identity?.company), Triple("credit-card", "Passport / ID", identity?.passport))
                .filterNot { it.third.isNullOrEmpty() }
            Card(padding = 0.dp, vertical = 2.dp) {
                if (details.isEmpty()) AppText("No identity details saved yet.", Type.Small, Modifier.padding(14.dp))
                details.forEachIndexed { index, (icon, label, value) ->
                    if (index > 0) Divider(52.dp)
                    InfoRow(icon, label, value!!, onCopy = { copy(label, value) })
                }
            }
        }
        item.notes?.takeIf(String::isNotBlank)?.let {
            SectionHeader("Notes")
            Card { Selectable { AppText(it, size = 14.sp, lineHeight = 21.sp) } }
        }
        SectionHeader("About")
        Card(padding = 0.dp, vertical = 2.dp) {
            Rows(52.dp, listOf(
                { InfoRow("clock", "Created", formatDate(item.createdAt)) },
                { InfoRow("refresh-cw", "Last updated", formatDate(item.updatedAt)) },
                { InfoRow("hash", "Item ID", Presentation.lastFour(item.id), mono = true) },
            ))
        }
        Column(Modifier.padding(top = 24.dp), Arrangement.spacedBy(10.dp)) {
            Button("Edit item", tone = Tone.Secondary, icon = "edit-3") { ui.push(Route.Edit(id)) }
            Button("Delete item", tone = Tone.Danger, icon = "trash-2") { deleting = true }
        }
    }
    Sheet(deleting, { deleting = false }, "Delete this item?", "A tombstone syncs the deletion to your other devices.", footer = {
        Button("Delete everywhere", tone = Tone.Danger, icon = "trash-2", loading = work.busy) {
            work.run({ ui.say(it.reason, Flavor.Bad) }) {
                ui.vault.delete(id)
                leave()
                ui.say("Item deleted", Flavor.Bad)
            }
        }
        Button("Keep item", tone = Tone.Ghost) { deleting = false }
    }) {
        Callout("There is no undo. If a server is connected, the ciphertext is deleted from the synced vault as well.", Notice.Danger,
            "“${item.name.ifEmpty { "Untitled" }}” will be removed")
    }
}

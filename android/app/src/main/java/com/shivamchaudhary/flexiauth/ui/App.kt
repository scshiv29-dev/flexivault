package com.shivamchaudhary.flexiauth.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivamchaudhary.flexiauth.vault.ConnectLink
import com.shivamchaudhary.flexiauth.vault.VaultRepository
import com.shivamchaudhary.flexiauth.vault.VaultState
import com.shivamchaudhary.flexiauth.vault.VaultStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

sealed interface Route {
    data object Welcome : Route
    data object CreateVault : Route
    data class Connect(val link: ConnectLink? = null) : Route
    data object Unlock : Route
    data object Tabs : Route
    data class NewItem(val group: String = "") : Route
    data class Item(val id: String) : Route
    data class Edit(val id: String? = null, val type: String = "login", val group: String = "") : Route
    data object Scan : Route
    data class Groups(val name: String? = null) : Route
    data object Import : Route
    data class Server(val link: ConnectLink? = null) : Route
    data object TwoFactor : Route
}

private val AUTH_ROUTES = setOf(Route.Welcome::class, Route.CreateVault::class, Route.Connect::class)

private fun home(status: VaultStatus): Route = when (status) {
    VaultStatus.Unlocked -> Route.Tabs
    VaultStatus.Locked -> Route.Unlock
    else -> Route.Welcome
}

private fun Route.allowed(status: VaultStatus) = when (status) {
    VaultStatus.Onboarding -> this::class in AUTH_ROUTES
    VaultStatus.Locked -> this == Route.Unlock
    VaultStatus.Unlocked -> this::class !in AUTH_ROUTES && this != Route.Unlock
    VaultStatus.Loading -> false
}

/** What the activity does for the screens. */
interface Host {
    /** False when no fingerprint or face is enrolled. */
    fun biometricsAvailable(): Boolean
    suspend fun authenticate(title: String): Boolean
}

class Entry(val route: Route) { val key = next++; private companion object { var next = 0 } }

enum class Flavor { Plain, Good, Bad }
class ToastMessage(val text: String, val flavor: Flavor)

/** Screen state that outlives a single screen. In memory only, and dropped on lock. */
class AppUi(val vault: VaultRepository, val host: Host, val scope: CoroutineScope) {
    val stack = mutableStateListOf(Entry(Route.Welcome))
    var tab by mutableIntStateOf(0)
    var link by mutableStateOf<ConnectLink?>(null)
    var toast by mutableStateOf<ToastMessage?>(null)
    var query by mutableStateOf("")
    var category by mutableStateOf("all")
    var group by mutableStateOf("")

    fun push(route: Route) { if (stack.last().route != route) stack.add(Entry(route)) }
    fun replace(route: Route) { stack[stack.lastIndex] = Entry(route) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = 0 }
    fun home(tab: Int = 0) { while (stack.size > 1) stack.removeAt(stack.lastIndex); this.tab = tab }
    fun reset(route: Route) {
        stack.clear(); stack.add(Entry(route))
        tab = 0; query = ""; category = "all"; group = ""
    }
    fun say(text: String, flavor: Flavor = Flavor.Plain) { toast = ToastMessage(text, flavor) }
}

val LocalUi = staticCompositionLocalOf<AppUi> { error("No AppUi") }
val LocalVaultState = compositionLocalOf { VaultState() }

/** Closes the current screen, and does nothing if the user has already left it. */
val LocalLeave = staticCompositionLocalOf<() -> Unit> { { } }

/** Work that finishes even if the screen closes; its result still reaches the user as a message. */
@Composable
fun rememberAppWork(): Work { val ui = LocalUi.current; return remember { Work(ui.scope) } }

@Composable
fun FlexiVaultUi(ui: AppUi) {
    val state by ui.vault.state.collectAsState()
    val dark = when (state.settings.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalPalette provides if (dark) DarkPalette else LightPalette, LocalUi provides ui, LocalVaultState provides state) {
        Box(Modifier.fillMaxSize().background(LocalPalette.current.background)) {
            if (state.status == VaultStatus.Loading) Boot() else Routes(ui, state.status)
            Toasts(ui)
        }
    }
}

@Composable
private fun Routes(ui: AppUi, status: VaultStatus) {
    LaunchedEffect(status, ui.link) {
        if (!ui.stack.first().route.allowed(status)) ui.reset(home(status))
        val link = ui.link
        // A connect link opened while locked waits for the vault to be unlocked.
        if (link != null && status != VaultStatus.Locked) {
            ui.link = null
            ui.push(if (status == VaultStatus.Unlocked) Route.Server(link) else Route.Connect(link))
        }
    }
    BackHandler(ui.stack.size > 1 || (status == VaultStatus.Unlocked && ui.tab != 0)) { ui.back() }

    // Never draw a screen of the previous state, not even for one frame.
    val entry = ui.stack.last().takeIf { it.route.allowed(status) } ?: remember(status) { Entry(home(status)) }
    val holder = rememberSaveableStateHolder()
    val leave = remember(entry) { { if (ui.stack.last() === entry) ui.back() } }
    key(entry.key) {
        holder.SaveableStateProvider(entry.key) {
            CompositionLocalProvider(LocalLeave provides leave) { Show(entry.route, ui) }
        }
    }
}

@Composable
private fun Show(route: Route, ui: AppUi) = when (route) {
    Route.Welcome -> WelcomeScreen()
    Route.CreateVault -> CreateVaultScreen()
    is Route.Connect -> ConnectScreen(route.link)
    Route.Unlock -> UnlockScreen()
    Route.Tabs -> TabsScreen(ui)
    is Route.NewItem -> NewItemScreen(route.group)
    is Route.Item -> ItemScreen(route.id)
    is Route.Edit -> EditScreen(route)
    Route.Scan -> ScanScreen()
    is Route.Groups -> GroupsScreen(route.name)
    Route.Import -> ImportScreen()
    is Route.Server -> ServerScreen(route.link)
    Route.TwoFactor -> TwoFactorScreen()
}

@Composable
private fun Boot() {
    val ui = LocalUi.current
    val work = rememberWork()
    LaunchedEffect(Unit) { work.run { ui.vault.load() } }
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        BrandMark(72.dp)
        work.error?.let {
            Callout("$it Nothing was deleted.", Notice.Danger, "Your vault could not be opened", Modifier.padding(vertical = 24.dp))
            Button("Try again", onClick = { work.run { ui.vault.load() } })
        }
    }
}

@Composable
private fun BoxScope.Toasts(ui: AppUi) {
    val palette = LocalPalette.current
    val view = LocalView.current
    val current = ui.toast
    var shown by remember { mutableStateOf(current) }
    if (current != null) shown = current
    LaunchedEffect(current) {
        if (current != null) {
            view.tap(current.flavor != Flavor.Bad)
            delay(2100)
            ui.toast = null
        }
    }
    AnimatedVisibility(current != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp, 0.dp, 24.dp, 94.dp),
        enter = fadeIn() + slideInVertically { it / 3 }, exit = fadeOut() + slideOutVertically { it / 4 }) {
        val toast = shown ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(14.dp)
        Row(Modifier.shadow(8.dp, shape).background(palette.cardStrong, shape).border(1.dp, palette.borderStrong, shape)
            .padding(16.dp, 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            Icon(when (toast.flavor) { Flavor.Good -> "check-circle"; Flavor.Bad -> "alert-circle"; Flavor.Plain -> "check" }, 16.dp,
                if (toast.flavor == Flavor.Bad) palette.danger else palette.accent)
            AppText(toast.text, Type.Strong, size = 14.sp)
        }
    }
}

// ---- Tabs ----

private val TABS = listOf("Vault" to "grid", "Codes" to "hash", "Security" to "shield", "Settings" to "sliders")

@Composable
private fun TabsScreen(ui: AppUi) = Box(Modifier.fillMaxSize()) {
    val holder = rememberSaveableStateHolder()
    holder.SaveableStateProvider(ui.tab) {
        when (ui.tab) { 0 -> VaultScreen(); 1 -> CodesScreen(); 2 -> SecurityScreen(); else -> SettingsScreen() }
    }
    val palette = LocalPalette.current
    val view = LocalView.current
    val shape = RoundedCornerShape(24.dp)
    Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
        .shadow(8.dp, shape).background(palette.background, shape).background(palette.tabBar, shape).border(1.dp, palette.border, shape)
        .fillMaxWidth().height(68.dp).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun Tab(index: Int) {
            val (label, icon) = TABS[index]
            val on = ui.tab == index
            Column(Modifier.weight(1f).press(role = Role.Tab, label = label) { ui.tab = index }.semantics { selected = on }
                .height(48.dp).background(if (on) palette.accentFaint else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(16.dp)),
                Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(icon, 19.dp, if (on) palette.accent else palette.textFaint)
                Box(Modifier.size(3.dp).background(if (on) palette.accent else androidx.compose.ui.graphics.Color.Transparent, CircleShape))
            }
        }
        Tab(0); Tab(1)
        Box(Modifier.size(66.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.press(label = "Add to vault", dim = .85f) { view.tap(); ui.push(Route.NewItem()) }
                .size(54.dp).background(palette.accent, CircleShape), contentAlignment = Alignment.Center) {
                Icon("plus", 24.dp, palette.accentInk)
            }
        }
        Tab(2); Tab(3)
    }
}

// ---- Small platform helpers ----

fun View.tap(good: Boolean = true) {
    performHapticFeedback(if (good) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.LONG_PRESS)
}

/** Copies text, and asks Android 13+ not to show it in the clipboard preview. */
fun Context.copy(text: String, sensitive: Boolean = true) {
    val clip = ClipData.newPlainText("FlexiVault", text)
    if (sensitive) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(if (android.os.Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
    }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

@Composable
fun rememberCopy(): (label: String, value: String) -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val ui = LocalUi.current
    return remember {
        { label, value ->
            try {
                context.copy(value)
                ui.say("$label copied", Flavor.Good)
            } catch (_: Exception) {
                ui.say("Could not copy", Flavor.Bad)
            }
        }
    }
}

/** The current second, shared by every countdown on a screen. */
@Composable
fun rememberNow(): Long = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(1000 - System.currentTimeMillis() % 1000)
        value = System.currentTimeMillis()
    }
}.value

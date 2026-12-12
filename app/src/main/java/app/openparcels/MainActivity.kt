package app.openparcels

import android.os.Bundle
import androidx.core.content.edit
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    /** The language chosen in Settings (or the system's), for every Android version. */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(Language.wrap(newBase))
    }

    /** The live stream runs only while the app is on screen; push and the hourly sync cover the rest. */
    override fun onStart() {
        super.onStart()
        val app = App.of(this)
        if (app.signedIn.value) app.live.start()
    }

    override fun onStop() {
        App.of(this).live.stop()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = App.of(this)
        setContent {
            OpenParcelsTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val signedIn by app.signedIn.collectAsStateWithLifecycle()
                    // Signing in or out while on screen opens or closes the live stream too.
                    LaunchedEffect(signedIn) {
                        if (!signedIn) app.live.stop()
                        else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) app.live.start()
                    }
                    AnimatedContent(signedIn, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "auth") { inside ->
                        if (inside) Shell(app) else SignInScreen(app)
                    }
                }
            }
        }
    }
}

enum class Tab(val label: Int, val icon: ImageVector, val inBar: Boolean) {
    PARCELS(R.string.w_shell_nav_parcels, Icons.AutoMirrored.Filled.List, true),
    ORDERS(R.string.w_shell_nav_orders, Icons.Filled.ShoppingCart, true),
    MAP(R.string.w_shell_nav_map, Icons.Filled.LocationOn, true),
    CALENDAR(R.string.w_shell_nav_calendar, Icons.Filled.DateRange, true),
    RETURNS(R.string.w_shell_nav_returns, Icons.Filled.Refresh, false),
    INTEGRATIONS(R.string.w_shell_nav_integrations, Icons.Filled.Build, false),
    ADMIN(R.string.w_shell_nav_admin, Icons.Filled.Lock, false),
    SETTINGS(R.string.w_shell_nav_settings, Icons.Filled.Settings, false),
    MORE(R.string.tab_more, Icons.Filled.Menu, true),
}

private val tabListSaver = androidx.compose.runtime.saveable.listSaver<List<Tab>, String>(
    save = { list -> list.map { it.name } },
    restore = { names -> names.map { Tab.valueOf(it) } },
)

/** Every page, for the rail on tablets (MORE is the phone's overflow). */
val RAIL_TABS = Tab.entries.filter { it != Tab.MORE }

/** Bottom bar on phones (with "More"), a rail with every page on tablets. */
@Composable
fun Shell(app: App) {
    var tab by rememberSaveable { mutableStateOf(Tab.PARCELS) }
    // Back walks the pages visited; a detail opened from another page returns to it when closed.
    var history by rememberSaveable(stateSaver = tabListSaver) { mutableStateOf(emptyList<Tab>()) }
    var parcelFrom by rememberSaveable { mutableStateOf<Tab?>(null) }
    var orderFrom by rememberSaveable { mutableStateOf<Tab?>(null) }
    val go: (Tab) -> Unit = { t ->
        if (t != tab) {
            history = (history - t) + tab
            tab = t
        }
    }
    val back: () -> Unit = {
        tab = history.last()
        history = history.dropLast(1)
    }
    androidx.activity.compose.BackHandler(history.isNotEmpty()) { back() }
    var parcelId by rememberSaveable { mutableStateOf<String?>(null) }
    var orderId by rememberSaveable { mutableStateOf<String?>(null) }
    val online by app.online.online.collectAsStateWithLifecycle()
    val sync by app.repo.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val notice by app.repo.notice.collectAsStateWithLifecycle()
    LaunchedEffect(notice) {
        val n = notice ?: return@LaunchedEffect
        app.repo.noticeShown()
        snackbar.showSnackbar(context.getString(n))
    }
    val carriersJson by app.repo.carriers.collectAsStateWithLifecycle(null)
    val book = remember(carriersJson) {
        val list = carriersJson?.let { runCatching { ApiJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(CarrierInfo.serializer()), it) }.getOrNull() }
        if (list == null) CarrierBook.EMPTY else CarrierBook(list.associateBy { it.id }, app.tokens.current()?.server)
    }
    val openParcel: (String) -> Unit = { parcelId = it; if (tab != Tab.PARCELS) parcelFrom = tab; go(Tab.PARCELS) }
    val openOrder: (String) -> Unit = { orderId = it; if (tab != Tab.ORDERS) orderFrom = tab; go(Tab.ORDERS) }
    val selectParcel: (String?) -> Unit = { id ->
        parcelId = id
        if (id == null && parcelFrom != null && history.isNotEmpty()) { parcelFrom = null; back() }
    }
    val selectOrder: (String?) -> Unit = { id ->
        orderId = id
        if (id == null && orderFrom != null && history.isNotEmpty()) { orderFrom = null; back() }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalCarriers provides book, LocalServer provides app.tokens.current()?.server) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val twoPane = maxWidth >= 840.dp
        val content: @Composable (Modifier) -> Unit = { mod ->
            Column(mod) {
                ConnectionBanner(online, sync is SyncState.Failed && online)
                AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { current ->
                    when (current) {
                        Tab.PARCELS -> ParcelsPane(app, twoPane, parcelId, selectParcel, openOrder)
                        Tab.ORDERS -> OrdersPane(app, twoPane, orderId, selectOrder, openParcel)
                        Tab.MAP -> MapScreen(app, openParcel)
                        Tab.CALENDAR -> CalendarScreen(app, openParcel, openOrder)
                        Tab.RETURNS -> ReturnsScreen(app, openOrder, openParcel)
                        Tab.INTEGRATIONS -> IntegrationsScreen(app)
                        Tab.ADMIN -> AdminScreen(app)
                        Tab.SETTINGS -> SettingsScreen(app)
                        Tab.MORE -> MoreScreen(RAIL_TABS.filter { !it.inBar }) { go(it) }
                    }
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())) {
                    RAIL_TABS.forEach { t ->
                        NavigationRailItem(
                            selected = tab == t, onClick = { go(t) },
                            icon = { Icon(t.icon, null) }, label = { Text(stringResource(t.label)) },
                        )
                    }
                }
                content(Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing).imePadding())
            }
        } else {
            Scaffold(bottomBar = {
                NavigationBar {
                    Tab.entries.filter { it.inBar }.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t || (t == Tab.MORE && !tab.inBar), onClick = { go(t) },
                            icon = { Icon(t.icon, null) }, label = { Text(stringResource(t.label), maxLines = 1) },
                        )
                    }
                }
            }) { padding -> content(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 80.dp))
    }
    }
}

/** The phone's overflow: the pages that do not fit the bottom bar. */
@Composable
fun MoreScreen(tabs: List<Tab>, onPick: (Tab) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        tabs.forEach { t ->
            androidx.compose.material3.ListItem(
                headlineContent = { Text(stringResource(t.label)) },
                leadingContent = { Icon(t.icon, null) },
                modifier = Modifier.clickable { onPick(t) },
            )
        }
    }
}

/** The app's own language choice: the system's, English or German (the UI's translations). */
object Language {
    val CHOICES = listOf<String?>(null, "en", "de")

    fun chosen(context: android.content.Context): String? = App.prefs(context).getString("language", null)

    fun choose(activity: android.app.Activity, tag: String?) {
        App.prefs(activity).edit { if (tag == null) remove("language") else putString("language", tag) }
        activity.recreate()
    }

    fun wrap(base: android.content.Context): android.content.Context {
        val tag = chosen(base) ?: return base
        val locale = java.util.Locale.forLanguageTag(tag)
        // Dates, numbers and money are formatted with the default locale: it follows the choice too.
        java.util.Locale.setDefault(locale)
        val config = android.content.res.Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}

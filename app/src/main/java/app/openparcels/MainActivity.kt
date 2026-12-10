package app.openparcels

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = App.of(this)
        setContent {
            OpenParcelsTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val signedIn by app.signedIn.collectAsStateWithLifecycle()
                    AnimatedContent(signedIn, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "auth") { inside ->
                        if (inside) Shell(app) else SignInScreen(app)
                    }
                }
            }
        }
    }
}

enum class Tab(val label: Int, val icon: ImageVector) {
    PARCELS(R.string.tab_parcels, Icons.AutoMirrored.Filled.List),
    ORDERS(R.string.tab_orders, Icons.Filled.ShoppingCart),
    SETTINGS(R.string.tab_settings, Icons.Filled.Settings),
}

/** Bottom bar on phones, a rail on tablets; parcels and orders show list and detail side by side when wide. */
@Composable
fun Shell(app: App) {
    var tab by rememberSaveable { mutableStateOf(Tab.PARCELS) }
    var parcelId by rememberSaveable { mutableStateOf<String?>(null) }
    var orderId by rememberSaveable { mutableStateOf<String?>(null) }
    val online by app.online.online.collectAsStateWithLifecycle()
    val sync by app.repo.state.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(Unit) { app.repo.notices.collect { snackbar.showSnackbar(context.getString(it)) } }
    val carriersJson by app.repo.carriers.collectAsStateWithLifecycle(null)
    val book = remember(carriersJson) {
        val list = carriersJson?.let { runCatching { ApiJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(CarrierInfo.serializer()), it) }.getOrNull() }
        if (list == null) CarrierBook.EMPTY else CarrierBook(list.associateBy { it.id }, app.tokens.current()?.server)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalCarriers provides book) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val twoPane = maxWidth >= 840.dp
        val content: @Composable (Modifier) -> Unit = { mod ->
            Column(mod) {
                ConnectionBanner(online, sync is SyncState.Failed && online)
                AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { current ->
                    when (current) {
                        Tab.PARCELS -> ParcelsPane(app, twoPane, parcelId, { parcelId = it }, { orderId = it; tab = Tab.ORDERS })
                        Tab.ORDERS -> OrdersPane(app, twoPane, orderId, { orderId = it }, { parcelId = it; tab = Tab.PARCELS })
                        Tab.SETTINGS -> SettingsScreen(app)
                    }
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                    Tab.entries.forEach { t ->
                        NavigationRailItem(
                            selected = tab == t, onClick = { tab = t },
                            icon = { Icon(t.icon, null) }, label = { Text(stringResource(t.label)) },
                        )
                    }
                }
                content(Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing))
            }
        } else {
            Scaffold(bottomBar = {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t, onClick = { tab = t },
                            icon = { Icon(t.icon, null) }, label = { Text(stringResource(t.label)) },
                        )
                    }
                }
            }) { padding -> content(Modifier.padding(padding)) }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 80.dp))
    }
    }
}

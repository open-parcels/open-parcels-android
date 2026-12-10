package app.openparcels

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** Integrations as the web groups them: sources, notifications, carrier plugins and themes. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun IntegrationsScreen(app: App) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(R.string.w_shell_nav_sources, R.string.w_shell_nav_notifications, R.string.w_shell_nav_carrierPlugins, R.string.w_shell_nav_themes)
    Column(Modifier.fillMaxSize()) {
        PageTitle(stringResource(R.string.w_shell_nav_integrations))
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp) {
            tabs.forEachIndexed { i, l -> Tab(tab == i, { tab = i }, text = { Text(stringResource(l)) }) }
        }
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 900.dp).fillMaxWidth().padding(16.dp)) {
                when (tab) {
                    0 -> ConnectionsTab(app)
                    1 -> ConsumersTab(app)
                    2 -> ProvidersTab(app, themesOnly = false)
                    else -> ProvidersTab(app, themesOnly = true)
                }
            }
        }
    }
}

package app.openparcels

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.util.Locale

/** The live map: active parcels at their last place, live couriers, home; and the list beside it. */
@Composable
fun MapScreen(app: App, onParcel: (String) -> Unit) {
    val parcels by remember { app.db.dao().parcels().map { rows -> rows.map { it.parcel() }.filter { it.active } }.flowOn(Dispatchers.Default) }.collectAsStateWithLifecycle(emptyList())
    val layersJson by app.repo.mapLayers.collectAsStateWithLifecycle(null)
    val settingsJson by app.repo.settings.collectAsStateWithLifecycle(null)
    val layers = remember(layersJson) { layersJson?.let { runCatching { ApiJson.decodeFromString(MapLayers.serializer(), it) }.getOrNull() } }
    val home = remember(settingsJson) { settingsJson?.let { runCatching { ApiJson.decodeFromString(AppSettings.serializer(), it) }.getOrNull()?.home } }
    val bases = layers?.layers.orEmpty().filter { it.kind == "base" }
    val overlays = layers?.layers.orEmpty().filter { it.kind == "overlay" }
    val (base, overlay) = chosenStyle(layers)
    val c = MaterialTheme.colorScheme
    val placed = parcels.filter { it.location != null }
    val couriers = parcels.filter { it.live?.latitude != null && it.live.longitude != null && it.live.state != "ended" }
    val markers = buildList {
        val mapColors = LocalMapColors.current
        home?.let { add(MapMarker(it.latitude, it.longitude, mapColors?.home ?: c.secondary, Icons.Filled.Home, stringResource(R.string.w_map_home))) }
        placed.forEach { p ->
            val loc = p.location ?: return@forEach
            add(MapMarker(loc.latitude, loc.longitude, parcelLook(p.status).content, transportIcon(p.transport), p.title) { onParcel(p.id) })
        }
        couriers.forEach { p ->
            val live = p.live ?: return@forEach
            add(MapMarker(live.latitude ?: return@forEach, live.longitude ?: return@forEach, mapColors?.courier ?: c.primary, Icons.Filled.Person, p.title) { onParcel(p.id) })
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val map: @Composable (Modifier) -> Unit = { mod ->
            Column(mod) {
                PageTitle(stringResource(R.string.w_map_title))
                Text(
                    icuString(R.string.w_map_summary, "pins" to placed.size, "couriers" to couriers.size),
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp),
                )
                if (bases.size + overlays.size > 0) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        bases.forEach { l -> FilterChip(l.id == base?.id, { MapPrefs.setBase(app, l.id) }, { Text(l.label) }) }
                        // Overlays switch on and off, as the web's checkboxes do.
                        overlays.forEach { l ->
                            FilterChip(l.id == overlay?.id, { MapPrefs.setOverlay(app, if (l.id == overlay?.id) null else l.id) }, { Text(l.label) })
                        }
                        val recenter by MapPrefs.recenter.collectAsStateWithLifecycle()
                        FilterChip(recenter, { MapPrefs.setRecenter(app, !recenter) }, { Text(stringResource(R.string.w_map_recenter)) })
                    }
                }
                TileMap(
                    tileBase = base?.let { app.api.tileBase(it.id) },
                    markers = markers,
                    maxZoom = base?.maxZoom ?: 18,
                    attribution = listOfNotNull(base?.attribution, overlay?.attribution).joinToString(" · ") { plainText(it) }.ifEmpty { null },
                    overlay = overlay?.let { app.api.tileBase(it.id)?.let { url -> url to it.maxZoom } },
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(8.dp),
                )
            }
        }
        val list: @Composable (Modifier) -> Unit = { mod ->
            LazyColumn(mod) {
                item { Text(stringResource(R.string.w_map_inTransit), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp)) }
                if (parcels.isEmpty()) item { Text(stringResource(R.string.w_map_noneInTransit), modifier = Modifier.padding(horizontal = 16.dp)) }
                items(parcels, key = { it.id }) { p ->
                    Row(Modifier.fillMaxWidth().clickable { onParcel(p.id) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ParcelPicture(app, p, Modifier.size(40.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(p.location?.name, p.live?.stopsAway?.let { stopsAway(it) }, p.live?.speedKmh?.let { formatSpeed(it, Locale.getDefault()) }, p.location?.homeKm?.let { stringResource(R.string.w_map_away, formatDistance(it, Locale.getDefault())) }).joinToString(" · ").ifEmpty { LocalCarriers.current.name(p.carrier) },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusChip(parcelLook(p.status))
                    }
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                map(Modifier.weight(1f).fillMaxHeight())
                VerticalDivider()
                list(Modifier.width(360.dp).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                map(Modifier.fillMaxWidth().weight(1.3f))
                list(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

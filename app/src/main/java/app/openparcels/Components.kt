package app.openparcels

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

data class StatusLook(@param:StringRes val label: Int, val icon: ImageVector, val container: Color, val content: Color)

@Composable
fun parcelLook(status: String): StatusLook {
    val c = MaterialTheme.colorScheme
    val s = LocalStatusColors.current
    return when (status) {
        "registered" -> StatusLook(R.string.ps_registered, Icons.Filled.Info, c.secondaryContainer, c.onSecondaryContainer)
        "in_transit" -> StatusLook(R.string.ps_in_transit, Icons.AutoMirrored.Filled.Send, c.primaryContainer, c.onPrimaryContainer)
        "out_for_delivery" -> StatusLook(R.string.ps_out_for_delivery, Icons.Filled.Home, s.soon, s.onSoon)
        "at_pickup_point" -> StatusLook(R.string.ps_at_pickup_point, Icons.Filled.Place, c.tertiaryContainer, c.onTertiaryContainer)
        "delivered" -> StatusLook(R.string.ps_delivered, Icons.Filled.CheckCircle, s.good, s.onGood)
        "returning" -> StatusLook(R.string.ps_returning, Icons.Filled.Refresh, c.tertiaryContainer, c.onTertiaryContainer)
        "problem" -> StatusLook(R.string.ps_problem, Icons.Filled.Warning, c.errorContainer, c.onErrorContainer)
        else -> StatusLook(R.string.ps_unknown, Icons.Filled.Info, c.surfaceVariant, c.onSurfaceVariant)
    }
}

@Composable
fun orderLook(status: String): StatusLook {
    val c = MaterialTheme.colorScheme
    val s = LocalStatusColors.current
    return when (status) {
        "ordered" -> StatusLook(R.string.os_ordered, Icons.Filled.ShoppingCart, c.secondaryContainer, c.onSecondaryContainer)
        "partly_shipped" -> StatusLook(R.string.os_partly_shipped, Icons.AutoMirrored.Filled.Send, c.primaryContainer, c.onPrimaryContainer)
        "shipped" -> StatusLook(R.string.os_shipped, Icons.AutoMirrored.Filled.Send, c.primaryContainer, c.onPrimaryContainer)
        "partly_delivered" -> StatusLook(R.string.os_partly_delivered, Icons.Filled.Check, s.soon, s.onSoon)
        "delivered" -> StatusLook(R.string.os_delivered, Icons.Filled.CheckCircle, s.good, s.onGood)
        "problem" -> StatusLook(R.string.os_problem, Icons.Filled.Warning, c.errorContainer, c.onErrorContainer)
        "cancelled" -> StatusLook(R.string.os_cancelled, Icons.Filled.Warning, c.surfaceVariant, c.onSurfaceVariant)
        else -> StatusLook(R.string.os_refunded, Icons.Filled.Refresh, c.surfaceVariant, c.onSurfaceVariant)
    }
}

/** A coloured chip with icon; colour changes animate when a sync changes the status. */
@Composable
fun StatusChip(look: StatusLook, modifier: Modifier = Modifier, labelText: String? = null) {
    val bg by animateColorAsState(look.container, tween(500), label = "chip")
    val fg by animateColorAsState(look.content, tween(500), label = "chipText")
    Row(
        modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(look.icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(labelText ?: stringResource(look.label), color = fg, style = MaterialTheme.typography.labelMedium)
    }
}

/** Four dots joined by a line: registered, on its way, out for delivery, delivered. */
@Composable
fun JourneyIndicator(status: String, modifier: Modifier = Modifier) {
    val step = journeyStep(status)
    val progress by animateFloatAsState(if (step < 0) 0f else step / 3f, tween(800), label = "journey")
    val c = MaterialTheme.colorScheme
    val active = if (status == "problem") c.error else c.primary
    val labels = listOf(R.string.step_registered, R.string.step_in_transit, R.string.step_out_for_delivery, R.string.step_delivered)
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(16.dp), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.surfaceVariant))
            Box(Modifier.fillMaxWidth(progress).padding(horizontal = 8.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(active))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                repeat(4) { i ->
                    val reached = i <= step
                    val dot by animateColorAsState(if (reached) active else c.surfaceVariant, tween(600), label = "dot$i")
                    Box(Modifier.size(16.dp).clip(CircleShape).background(dot), contentAlignment = Alignment.Center) {
                        if (reached) Icon(Icons.Filled.Check, null, tint = c.onPrimary, modifier = Modifier.size(11.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            labels.forEachIndexed { i, label ->
                Text(
                    stringResource(label),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (i <= step) c.onSurface else c.onSurfaceVariant,
                    fontWeight = if (i == step) FontWeight.Bold else FontWeight.Normal,
                    textAlign = when (i) { 0 -> TextAlign.Start; 3 -> TextAlign.End; else -> TextAlign.Center },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** The server's picture of a parcel or order (from the disk cache offline); an icon when none. */
@Composable
fun Picture(url: String?, fallback: ImageVector, modifier: Modifier = Modifier) {
    var failed by remember(url) { mutableStateOf(url == null) }
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box(contentAlignment = Alignment.Center) {
            if (failed) {
                Icon(fallback, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxSize(0.45f))
            } else {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholder = rememberVectorPainter(fallback),
                    onError = { failed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** A shimmering grey block for loading placeholders. */
@Composable
fun Shimmer(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-600f, 1400f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "x")
    val base = MaterialTheme.colorScheme.surfaceVariant
    val shine = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(
            Brush.linearGradient(listOf(base, shine, base), start = androidx.compose.ui.geometry.Offset(x, 0f),
                end = androidx.compose.ui.geometry.Offset(x + 400f, 200f)),
        ),
    )
}

@Composable
fun SkeletonRow() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Shimmer(Modifier.size(64.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Shimmer(Modifier.fillMaxWidth(0.7f).height(18.dp))
            Spacer(Modifier.height(8.dp))
            Shimmer(Modifier.fillMaxWidth(0.4f).height(14.dp))
            Spacer(Modifier.height(8.dp))
            Shimmer(Modifier.width(110.dp).height(22.dp))
        }
    }
}

/** A friendly, scrollable empty state (so it also fits short screens). */
@Composable
fun EmptyState(icon: ImageVector, title: String, hint: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(112.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(56.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (hint.isNotBlank()) Spacer(Modifier.height(6.dp))
        if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** "Reconnecting…" while offline, a quiet note when the server did not answer or app and server do not match. */
@Composable
fun ConnectionBanner(online: Boolean, sync: SyncState) {
    val text = when {
        !online -> R.string.reconnecting
        sync is SyncState.Failed && sync.outdated == Outdated.APP -> R.string.sync_app_outdated
        sync is SyncState.Failed && sync.outdated == Outdated.SERVER -> R.string.sync_server_outdated
        sync is SyncState.Failed -> R.string.sync_failed
        else -> null
    }
    AnimatedVisibility(text != null, enter = expandVertically(), exit = shrinkVertically()) {
        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Refresh, null, tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(text ?: R.string.reconnecting),
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
fun expectedText(e: Expected?): String? = when (e) {
    null -> null
    Expected.Today -> stringResource(R.string.expected_today)
    Expected.Tomorrow -> stringResource(R.string.expected_tomorrow)
    is Expected.On -> stringResource(R.string.expected_on, e.day)
    is Expected.Between -> stringResource(R.string.expected_between, e.from, e.to)
}

/** A parcel box, drawn in Compose (the core icon set has none). */
val ParcelIcon: ImageVector by lazy {
    ImageVector.Builder("Parcel", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = androidx.compose.ui.graphics.SolidColor(Color.Black)) {
            moveTo(12f, 2f); lineTo(21f, 6.5f); lineTo(21f, 17.5f); lineTo(12f, 22f); lineTo(3f, 17.5f); lineTo(3f, 6.5f); close()
        }
        path(fill = androidx.compose.ui.graphics.SolidColor(Color.White), fillAlpha = 0.45f) {
            moveTo(12f, 12f); lineTo(21f, 7.5f); lineTo(21f, 17.5f); lineTo(12f, 22f); close()
        }
        path(fill = androidx.compose.ui.graphics.SolidColor(Color.White), fillAlpha = 0.7f) {
            moveTo(7.5f, 4.3f); lineTo(16.5f, 8.8f); lineTo(16.5f, 11f); lineTo(15f, 11.8f); lineTo(15f, 9.6f); lineTo(6f, 5.1f); close()
        }
    }.build()
}

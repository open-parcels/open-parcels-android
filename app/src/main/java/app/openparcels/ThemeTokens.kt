package app.openparcels

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A web theme as the app wears it (`GET /api/v1/themes`, docs/themes.md on the server): the same
 * design tokens the web UI's CSS variables hold, read into Material 3 colours, shapes and the map's
 * colours. Fonts are the theme's bundled files, fetched once (see [AppTheme]).
 */
@Immutable
data class ThemeLook(
    val light: Map<String, String>?,
    val dark: Map<String, String>?,
    /** `radius` (`16px`): the corners of cards and dialogs. */
    val radiusDp: Float?,
) {
    /** The variant for [dark]; a theme with one variant fixes the look, as on the web. */
    fun variant(dark: Boolean): Map<String, String>? = if (dark) this.dark ?: light else light ?: this.dark

    /** True when the theme has only one variant: it decides light or dark, not the device. */
    fun fixedDark(): Boolean? = when {
        light != null && dark != null -> null
        dark != null -> true
        light != null -> false
        else -> null
    }

    companion object {
        fun of(theme: JsonObject): ThemeLook = ThemeLook(
            light = tokensOf(theme["light"]),
            dark = tokensOf(theme["dark"]),
            radiusDp = theme.obj("tokens").str("radius")?.removeSuffix("px")?.trim()?.toFloatOrNull(),
        )

        private fun tokensOf(variant: kotlinx.serialization.json.JsonElement?): Map<String, String>? =
            (variant as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content } }?.toMap()
    }
}

/** The map's colours, from the theme's `map-*` tokens (the web's route, home and parcel colours). */
@Immutable
data class MapColors(
    val route: Color,
    val home: Color,
    val parcel: Color,
    val courier: Color,
    /** `map-truck`, `map-plane` … by transport, as the web colours its icons. */
    val transport: Map<String, Color> = emptyMap(),
)

/** The default theme's map colours (`tokens.css`), for when no theme is chosen. */
val DefaultMapColors = MapColors(
    route = Color(0xFFA78BFA),
    home = Color(0xFF10B981),
    parcel = Color(0xFF818CF8),
    courier = Color(0xFFF59E0B),
    transport = mapOf(
        "truck" to Color(0xFFEA580C),
        "van" to Color(0xFFF59E0B),
        "plane" to Color(0xFF60A5FA),
        "ship" to Color(0xFF3B82F6),
        "train" to Color(0xFFA855F7),
    ),
)

/** The colour of a parcel's icon: its transport's token, else the parcel colour. */
fun MapColors.forTransport(transport: String?): Color = transport.let { this.transport[it] } ?: parcel

val LocalMapColors = staticCompositionLocalOf { DefaultMapColors }

private val RGBA = Regex("""rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)\s*(?:,\s*([\d.]+)\s*)?\)""")

/** A CSS colour: `#rgb`, `#rrggbb`, `#rrggbbaa`, `rgb()` or `rgba()`; anything else is null. */
fun cssColor(value: String?): Color? {
    val v = value?.trim() ?: return null
    RGBA.matchEntire(v)?.let { m ->
        val (r, g, b) = m.destructured
        val a = m.groupValues[4].toFloatOrNull() ?: 1f
        return Color(r.toFloat() / 255f, g.toFloat() / 255f, b.toFloat() / 255f, a.coerceIn(0f, 1f))
    }
    return AppTheme.parseCss(v)
}

private fun readable(on: Color): Color = if (on.luminance() > 0.5f) Color.Black else Color.White

/**
 * The Material scheme the theme's tokens describe, over [base] for anything a token leaves out.
 * See-through tokens (`rgba(…)`) are laid over the background, as the web draws them.
 */
fun themedScheme(base: ColorScheme, t: Map<String, String>): ColorScheme {
    fun c(name: String): Color? = cssColor(t[name])
    val bg = c("bg") ?: base.background
    fun solid(name: String): Color? = c(name)?.compositeOver(bg)
    val panel = solid("panel-solid") ?: base.surfaceContainer
    val text = solid("text") ?: base.onSurface
    val muted = solid("muted") ?: base.onSurfaceVariant
    val accent = solid("accent") ?: base.primary
    val danger = solid("danger") ?: base.error
    return base.copy(
        primary = accent,
        onPrimary = solid("accent-text") ?: readable(accent),
        primaryContainer = c("accent-soft")?.compositeOver(panel) ?: accent.copy(alpha = 0.25f).compositeOver(panel),
        onPrimaryContainer = text,
        secondary = solid("violet") ?: base.secondary,
        secondaryContainer = (c("tint-strong") ?: c("accent-soft"))?.compositeOver(panel) ?: base.secondaryContainer,
        onSecondaryContainer = text,
        tertiary = solid("info") ?: base.tertiary,
        background = bg,
        onBackground = text,
        surface = bg,
        onSurface = text,
        surfaceVariant = panel,
        onSurfaceVariant = muted,
        surfaceContainerLowest = bg,
        surfaceContainerLow = c("tint")?.compositeOver(bg) ?: panel,
        surfaceContainer = panel,
        surfaceContainerHigh = c("tint")?.compositeOver(panel) ?: panel,
        surfaceContainerHighest = c("tint-strong")?.compositeOver(panel) ?: panel,
        outline = muted,
        outlineVariant = c("panel-border")?.compositeOver(bg) ?: base.outlineVariant,
        error = danger,
        onError = readable(danger),
        inverseSurface = text,
        inverseOnSurface = bg,
        inversePrimary = solid("accent-hover") ?: base.inversePrimary,
    )
}

/** Parcel states' "good" and "soon" colours from `ok` and `warn`, as tints like the web's chips. */
fun themedStatus(base: StatusColors, t: Map<String, String>, scheme: ColorScheme): StatusColors {
    val ok = cssColor(t["ok"])?.compositeOver(scheme.background)
    val warn = cssColor(t["warn"])?.compositeOver(scheme.background)
    return StatusColors(
        good = ok?.copy(alpha = 0.25f)?.compositeOver(scheme.surface) ?: base.good,
        onGood = ok ?: base.onGood,
        soon = warn?.copy(alpha = 0.25f)?.compositeOver(scheme.surface) ?: base.soon,
        onSoon = warn ?: base.onSoon,
    )
}

fun themedMapColors(t: Map<String, String>, scheme: ColorScheme): MapColors = MapColors(
    route = cssColor(t["map-route"]) ?: scheme.primary,
    home = cssColor(t["map-home"]) ?: scheme.secondary,
    parcel = cssColor(t["map-parcel"]) ?: scheme.tertiary,
    courier = cssColor(t["map-van"]) ?: scheme.primary,
    transport = listOf("truck", "van", "plane", "ship", "train", "heli", "bike")
        .mapNotNull { name -> cssColor(t["map-$name"])?.let { name to it } }.toMap(),
)

/** Material shapes with the theme's corner radius for the larger surfaces. */
fun themedShapes(base: Shapes, radiusDp: Float): Shapes = base.copy(
    small = RoundedCornerShape((radiusDp / 2).dp),
    medium = RoundedCornerShape((radiusDp * 0.75f).dp),
    large = RoundedCornerShape(radiusDp.dp),
    extraLarge = RoundedCornerShape((radiusDp * 1.5f).dp),
)

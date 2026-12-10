package app.openparcels

import android.os.Build
import androidx.core.content.edit
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Indigo with an amber accent, for Android 11 (no Material You).
private val Light = lightColorScheme(
    primary = Color(0xFF4F46E5), onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E0FF), onPrimaryContainer = Color(0xFF14106B),
    secondary = Color(0xFF5C5D72), secondaryContainer = Color(0xFFE1E0F9),
    tertiary = Color(0xFF8A5100), tertiaryContainer = Color(0xFFFFDCBE),
    background = Color(0xFFFBF8FF), surface = Color(0xFFFBF8FF),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFC0C1FF), onPrimary = Color(0xFF231F94),
    primaryContainer = Color(0xFF3B34C9), onPrimaryContainer = Color(0xFFE0E0FF),
    secondary = Color(0xFFC5C4DD), secondaryContainer = Color(0xFF444559),
    tertiary = Color(0xFFFFB86F), tertiaryContainer = Color(0xFF693C00),
    background = Color(0xFF131318), surface = Color(0xFF131318),
)

/** Colours for parcel states that mean the same thing in every scheme. */
@Immutable
data class StatusColors(val good: Color, val onGood: Color, val soon: Color, val onSoon: Color)

val LocalStatusColors = staticCompositionLocalOf {
    StatusColors(Color(0xFFC8F0C8), Color(0xFF0B3D0B), Color(0xFFFFE08A), Color(0xFF3D2E00))
}

/**
 * The web theme chosen in the app (Integrations → Themes): its accent colours replace the
 * primary colours; none means Material You (Android 12+) or the built-in scheme.
 */
object AppTheme {
    private val accents = kotlinx.coroutines.flow.MutableStateFlow<Pair<Color?, Color?>?>(null)
    val state: kotlinx.coroutines.flow.StateFlow<Pair<Color?, Color?>?> = accents

    private fun prefs(context: android.content.Context) = App.prefs(context)

    fun chosen(context: android.content.Context): String? = prefs(context).getString("theme", null)

    fun load(context: android.content.Context) {
        val p = prefs(context)
        if (p.getString("theme", null) == null) return
        accents.value = parseCss(p.getString("theme_light", null)) to parseCss(p.getString("theme_dark", null))
    }

    fun choose(context: android.content.Context, id: String?, light: String?, dark: String?) {
        prefs(context).edit { putString("theme", id); putString("theme_light", light); putString("theme_dark", dark) }
        accents.value = if (id == null) null else parseCss(light) to parseCss(dark)
    }

    /** `#rgb`, `#rrggbb` or `#rrggbbaa`; anything else (a CSS function) is ignored. */
    fun parseCss(value: String?): Color? {
        val hex = value?.trim()?.removePrefix("#") ?: return null
        val full = when (hex.length) {
            3 -> hex.map { "$it$it" }.joinToString("") + "ff"
            6 -> hex + "ff"
            8 -> hex
            else -> return null
        }
        val v = full.toLongOrNull(16) ?: return null
        return Color(((v and 0xff) shl 24 or (v shr 8)).toInt())
    }
}

@Composable
fun OpenParcelsTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val base = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val accent by AppTheme.state.collectAsState()
    val chosen = accent?.let { if (dark) it.second ?: it.first else it.first }
    val scheme = if (chosen == null) base else base.copy(
        primary = chosen,
        onPrimary = if (chosen.luminance() > 0.5f) Color.Black else Color.White,
        primaryContainer = chosen.copy(alpha = 0.25f).compositeOver(base.surface),
        onPrimaryContainer = base.onSurface,
    )
    val status = if (dark) {
        StatusColors(Color(0xFF1E4D20), Color(0xFFB8F0B4), Color(0xFF5A4300), Color(0xFFFFE08A))
    } else {
        StatusColors(Color(0xFFC8F0C8), Color(0xFF0B3D0B), Color(0xFFFFE08A), Color(0xFF3D2E00))
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalStatusColors provides status) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

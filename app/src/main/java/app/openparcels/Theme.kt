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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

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
 * The web theme chosen in the app (Integrations → Themes): its design tokens (the web UI's CSS
 * variables) colour the app, set its corners and, when the theme bundles them, its fonts; none
 * means Material You (Android 12+) or the built-in scheme.
 */
object AppTheme {
    private val chosenLook = kotlinx.coroutines.flow.MutableStateFlow<ThemeLook?>(null)
    val state: kotlinx.coroutines.flow.StateFlow<ThemeLook?> = chosenLook
    private val chosenFonts = kotlinx.coroutines.flow.MutableStateFlow<androidx.compose.ui.text.font.FontFamily?>(null)
    val fonts: kotlinx.coroutines.flow.StateFlow<androidx.compose.ui.text.font.FontFamily?> = chosenFonts

    private fun prefs(context: android.content.Context) = App.prefs(context)

    fun chosen(context: android.content.Context): String? = prefs(context).getString("theme", null)

    fun load(context: android.content.Context) {
        val p = prefs(context)
        val id = p.getString("theme", null) ?: return
        val json = p.getString("theme_json", null)
        chosenLook.value = if (json != null) {
            runCatching { ThemeLook.of(ApiJson.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject) }.getOrNull()
        } else {
            // Chosen before the app read whole themes: only the accents were kept.
            ThemeLook(
                p.getString("theme_light", null)?.let { mapOf("accent" to it) },
                p.getString("theme_dark", null)?.let { mapOf("accent" to it) },
                null,
            )
        }
        chosenFonts.value = ThemeFonts.cached(context, id)
    }

    /** Wears [theme] (one entry of `GET /api/v1/themes`), or the system look for null. */
    fun choose(app: App, theme: kotlinx.serialization.json.JsonObject?) {
        val id = theme?.str("id")
        prefs(app).edit {
            putString("theme", id)
            putString("theme_json", theme?.toString())
            remove("theme_light")
            remove("theme_dark")
        }
        chosenLook.value = theme?.let { ThemeLook.of(it) }
        chosenFonts.value = null
        if (theme != null && id != null) {
            app.scope.launch { chosenFonts.value = ThemeFonts.fetch(app, id, theme) }
        }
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
    val look by AppTheme.state.collectAsState()
    val fonts by AppTheme.fonts.collectAsState()
    // A theme with one variant decides light or dark, as on the web.
    val dark = look?.fixedDark() ?: isSystemInDarkTheme()
    val context = LocalContext.current
    val base = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val baseStatus = if (dark) {
        StatusColors(Color(0xFF1E4D20), Color(0xFFB8F0B4), Color(0xFF5A4300), Color(0xFFFFE08A))
    } else {
        StatusColors(Color(0xFFC8F0C8), Color(0xFF0B3D0B), Color(0xFFFFE08A), Color(0xFF3D2E00))
    }
    val tokens = look?.variant(dark)
    val scheme = if (tokens == null) base else themedScheme(base, tokens)
    val status = if (tokens == null) baseStatus else themedStatus(baseStatus, tokens, scheme)
    val mapColors = tokens?.let { themedMapColors(it, scheme) }
    val shapes = look?.radiusDp?.let { themedShapes(androidx.compose.material3.Shapes(), it) } ?: androidx.compose.material3.Shapes()
    val typography = fonts?.let { withFont(androidx.compose.material3.Typography(), it) } ?: androidx.compose.material3.Typography()
    androidx.compose.runtime.CompositionLocalProvider(LocalStatusColors provides status, LocalMapColors provides (mapColors ?: DefaultMapColors)) {
        MaterialTheme(colorScheme = scheme, shapes = shapes, typography = typography, content = content)
    }
}

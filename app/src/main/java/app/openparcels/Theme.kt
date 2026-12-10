package app.openparcels

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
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

@Composable
fun OpenParcelsTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val status = if (dark) {
        StatusColors(Color(0xFF1E4D20), Color(0xFFB8F0B4), Color(0xFF5A4300), Color(0xFFFFE08A))
    } else {
        StatusColors(Color(0xFFC8F0C8), Color(0xFF0B3D0B), Color(0xFFFFE08A), Color(0xFF3D2E00))
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalStatusColors provides status) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

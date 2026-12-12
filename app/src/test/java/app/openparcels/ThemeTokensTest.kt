package app.openparcels

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThemeTokensTest {
    @Test
    fun readsCssColours() {
        assertEquals(Color(0xFF2563EB), cssColor("#2563eb"))
        assertEquals(Color(0xFF112233), cssColor("#123"))
        assertEquals(Color(59f / 255, 130f / 255, 246f / 255, 0.15f), cssColor("rgba(59, 130, 246, 0.15)"))
        assertEquals(Color(1f, 0f, 0f, 1f), cssColor("rgb(255,0,0)"))
        assertNull(cssColor("color-mix(in srgb, red, blue)"))
    }

    @Test
    fun theTokensColourTheScheme() {
        val tokens = mapOf("bg" to "#0f172a", "text" to "#f8fafc", "accent" to "#2563eb", "danger" to "#f87171", "muted" to "#94a3b8")
        val scheme = themedScheme(darkColorScheme(), tokens)
        assertEquals(Color(0xFF0F172A), scheme.background)
        assertEquals(Color(0xFFF8FAFC), scheme.onSurface)
        assertEquals(Color(0xFF2563EB), scheme.primary)
        assertEquals(Color(0xFFF87171), scheme.error)
        assertEquals(Color(0xFF94A3B8), scheme.onSurfaceVariant)
    }

    @Test
    fun aThemeWithOneVariantFixesTheMode() {
        val theme = ApiJson.parseToJsonElement("""{"id":"paper","tokens":{"radius":"12px"},"light":{"bg":"#ffffff"},"dark":null}""") as JsonObject
        val look = ThemeLook.of(theme)
        assertEquals(false, look.fixedDark())
        assertEquals("#ffffff", look.variant(dark = true)?.get("bg"))
        assertEquals(12f, look.radiusDp)
    }
}

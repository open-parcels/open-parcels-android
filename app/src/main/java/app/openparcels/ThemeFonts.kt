package app.openparcels

import android.content.Context
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * A theme's bundled fonts (`fonts` of `GET /api/v1/themes`): fetched once into the app's files,
 * so the theme's typeface also shows offline. A theme without files keeps the system font: the
 * names in its `font` token are the web's fallbacks, not files the app could load.
 */
object ThemeFonts {
    private const val INDEX = "fonts.json"

    private fun dir(context: Context, id: String): File = File(context.filesDir, "themes/" + id.replace(Regex("[^A-Za-z0-9_.-]"), "_"))

    /** The fonts kept for theme [id] earlier, or null when there are none. */
    fun cached(context: Context, id: String): FontFamily? {
        val folder = dir(context, id)
        val index = File(folder, INDEX).takeIf { it.isFile } ?: return null
        val entries = runCatching { ApiJson.parseToJsonElement(index.readText()) as JsonArray }.getOrNull() ?: return null
        val fonts = entries.mapNotNull { e ->
            val file = File(folder, e.str("file") ?: return@mapNotNull null).takeIf { it.isFile } ?: return@mapNotNull null
            Font(file, weightOf(e.str("weight")), if (e.str("style") == "italic") FontStyle.Italic else FontStyle.Normal)
        }
        return fonts.takeIf { it.isNotEmpty() }?.let { FontFamily(it) }
    }

    /** Fetches theme [id]'s font files and returns them, or null when it has none or none arrive. */
    suspend fun fetch(app: App, id: String, theme: JsonObject): FontFamily? = withContext(Dispatchers.IO) {
        val listed = (theme["fonts"] as? JsonArray).orEmpty()
        if (listed.isEmpty()) return@withContext null
        val folder = dir(app, id).apply { deleteRecursively(); mkdirs() }
        val kept = listed.mapIndexedNotNull { i, f ->
            val url = app.api.absolute(f.str("url")) ?: return@mapIndexedNotNull null
            val name = "font-$i"
            try {
                app.api.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    val body = r.body
                    if (!r.isSuccessful || body == null) return@mapIndexedNotNull null
                    File(folder, name).outputStream().use { out -> body.byteStream().copyTo(out) }
                }
                buildJsonObject {
                    put("file", name)
                    put("weight", f.str("weight").orEmpty())
                    put("style", f.str("style").orEmpty())
                }
            } catch (_: IOException) {
                null
            }
        }
        File(folder, INDEX).writeText(buildJsonArray { kept.forEach { add(it) } }.toString())
        cached(app, id)
    }

    /** CSS `font-weight`: `400`, `bold`, or a range `100 900` (its first value). */
    private fun weightOf(css: String?): FontWeight {
        val first = css?.trim()?.split(Regex("\\s+"))?.firstOrNull()
        return when (first) {
            "bold" -> FontWeight.Bold
            null, "", "normal" -> FontWeight.Normal
            else -> first.toIntOrNull()?.coerceIn(1, 1000)?.let { FontWeight(it) } ?: FontWeight.Normal
        }
    }
}

/** Material's type scale with [family] for every style. */
fun withFont(base: Typography, family: FontFamily): Typography {
    fun TextStyle.f() = copy(fontFamily = family)
    return base.copy(
        displayLarge = base.displayLarge.f(), displayMedium = base.displayMedium.f(), displaySmall = base.displaySmall.f(),
        headlineLarge = base.headlineLarge.f(), headlineMedium = base.headlineMedium.f(), headlineSmall = base.headlineSmall.f(),
        titleLarge = base.titleLarge.f(), titleMedium = base.titleMedium.f(), titleSmall = base.titleSmall.f(),
        bodyLarge = base.bodyLarge.f(), bodyMedium = base.bodyMedium.f(), bodySmall = base.bodySmall.f(),
        labelLarge = base.labelLarge.f(), labelMedium = base.labelMedium.f(), labelSmall = base.labelSmall.f(),
    )
}

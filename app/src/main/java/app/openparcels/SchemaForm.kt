package app.openparcels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * The small part of JSON Schema that carrier, consumer and inbox forms use (as the web's
 * schema.ts): objects of strings, numbers, booleans, enums, string lists and nested objects.
 */
data class Field(val name: String, val schema: JsonObject, val required: Boolean)

/** `["string","null"]` and `anyOf: [X, {type: null}]` both mean "X, optional". */
fun unwrapSchema(schema: JsonObject): JsonObject {
    val variants = (schema["anyOf"] ?: schema["oneOf"]) as? JsonArray
    if (variants != null) {
        val real = variants.filterIsInstance<JsonObject>().filter { it.str("type") != "null" }
        if (real.size == 1) return JsonObject(real[0] + listOfNotNull(schema["description"]?.let { "description" to it }))
        val consts = variants.filterIsInstance<JsonObject>().mapNotNull { it["const"] }
        if (consts.size == variants.size) return JsonObject(schema + mapOf("type" to JsonPrimitive("string"), "enum" to JsonArray(consts)))
    }
    val type = schema["type"]
    if (type is JsonArray) {
        val first = type.mapNotNull { (it as? JsonPrimitive)?.content }.firstOrNull { it != "null" } ?: "string"
        return JsonObject(schema + ("type" to JsonPrimitive(first)))
    }
    return schema
}

fun fieldsOf(schema: JsonElement?): List<Field> {
    val root = (schema as? JsonObject)?.let { unwrapSchema(it) } ?: return emptyList()
    val required = root.arr("required").mapNotNull { (it as? JsonPrimitive)?.content }.toSet()
    return root.obj("properties")?.map { (name, s) -> Field(name, unwrapSchema(s as JsonObject), name in required) }.orEmpty()
}

private val SECRET_WORDS = setOf("pass", "passwd", "password", "passphrase", "passcode", "secret", "token", "key", "apikey", "pin", "otp")
private val SECRET_CODE_WORDS = setOf("access", "auth", "security", "verification", "pin", "otp")

/** As the web: `apiKey`, `pinCode` are masked; `postalCode`, `keyword` are not. */
fun isSecretField(name: String): Boolean {
    val words = name.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").lowercase().split(Regex("[\\s_-]+"))
    return words.withIndex().any { (i, w) -> w in SECRET_WORDS || (w == "code" && i > 0 && words[i - 1] in SECRET_CODE_WORDS) }
}

/** The form's values as the JSON the server expects; empty optional fields are left out. */
fun formJson(fields: List<Field>, values: Map<String, String>): JsonObject = buildJsonObject {
    for (f in fields) {
        val raw = values[f.name] ?: continue
        val type = if (f.schema["enum"] != null) "enum" else f.schema.str("type") ?: "string"
        when (type) {
            "boolean" -> put(f.name, JsonPrimitive(raw == "true"))
            "number", "integer" -> parseNumber(raw)?.let {
                put(f.name, if (type == "integer") JsonPrimitive(it.toLong()) else JsonPrimitive(it))
            }
            "array" -> put(f.name, JsonArray(raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { JsonPrimitive(it) }))
            "object" -> runCatching { ApiJson.parseToJsonElement(raw) }.getOrNull()?.let { put(f.name, it) }
            else -> if (raw.isNotEmpty() || f.required) put(f.name, JsonPrimitive(raw))
        }
    }
}

/** Starting values from [current] (a stored config) or the schema's defaults. */
fun initialValues(fields: List<Field>, current: JsonElement?): Map<String, String> = fields.associate { f ->
    val v = (current as? JsonObject)?.get(f.name) ?: f.schema["default"]
    f.name to when (v) {
        null, JsonNull -> ""
        is JsonArray -> v.joinToString("\n") { (it as? JsonPrimitive)?.content ?: it.toString() }
        is JsonPrimitive -> v.content
        else -> v.toString()
    }
}

@Composable
fun SchemaForm(fields: List<Field>, values: SnapshotStateMap<String, String>, enabled: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (f in fields) {
            val label = (f.schema.str("title") ?: readableId(f.name)) + if (f.required) " *" else ""
            val help = f.schema.str("description")
            val enum = (f.schema["enum"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
            when {
                enum != null -> Column {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        enum.forEach { option ->
                            FilterChip(values[f.name] == option, { values[f.name] = option }, { Text(enumTitle(f.schema, option)) }, enabled = enabled)
                        }
                    }
                }
                f.schema.str("type") == "boolean" -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(label, modifier = Modifier.weight(1f))
                    Switch(values[f.name] == "true", { values[f.name] = it.toString() }, enabled = enabled)
                }
                else -> {
                    val type = f.schema.str("type")
                    val secret = f.schema.str("format") == "password" || isSecretField(f.name)
                    OutlinedTextField(
                        values[f.name].orEmpty(), { values[f.name] = it },
                        label = { Text(label) },
                        singleLine = type != "array" && type != "object",
                        minLines = if (type == "array" || type == "object") 3 else 1,
                        enabled = enabled,
                        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = when {
                                secret -> KeyboardType.Password
                                type == "number" || type == "integer" -> KeyboardType.Number
                                f.schema.str("format") == "email" -> KeyboardType.Email
                                f.schema.str("format") == "uri" -> KeyboardType.Uri
                                else -> KeyboardType.Text
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (help != null) Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
        }
    }
}

/** "3,5" and "3.5" both: phones in many languages type a decimal comma. */
fun parseNumber(raw: String): Double? = raw.trim().replace(',', '.').toDoubleOrNull()

/** An enum option's own title (`anyOf` constants with `title`), else its value made readable. */
fun enumTitle(schema: JsonObject, option: String): String {
    val variants = (schema["anyOf"] ?: schema["oneOf"]) as? JsonArray
    val titled = variants?.filterIsInstance<JsonObject>()?.firstOrNull { (it["const"] as? JsonPrimitive)?.content == option }?.str("title")
    return titled ?: readableId(option)
}

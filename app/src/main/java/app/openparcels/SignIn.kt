package app.openparcels

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

/**
 * Signing a connection in, as the web's SignInDialog: choose a flow; credentials and API keys
 * are a form (PUT …/secret), interactive flows go step by step through the server's attempt.
 * Pages the carrier shows open in a WebView that hands the final address back by itself.
 */
@Composable
fun SignInDialog(app: App, id: String, label: String, inbox: Boolean, entry: JsonElement?, onDone: () -> Unit) {
    val flowsRemote = if (inbox) null else rememberRemote(app, "flows:$id", "api/v1/connections/$id/sign-in/flows")
    val flows = flowsRemote?.data.list()
    var flow by remember { mutableStateOf<JsonElement?>(null) }
    var step by remember { mutableStateOf<JsonElement?>(null) }
    var attempt by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var done by remember { mutableStateOf(false) }
    val secrets = remember { mutableStateMapOf<String, String>() }
    val scope = rememberCoroutineScope()

    fun handle(answer: JsonElement) {
        if (answer.str("status") == "done") {
            done = true
            step = null
        } else {
            attempt = answer.str("attempt_id")
            step = answer.obj("step")
        }
    }

    fun call(block: suspend () -> JsonElement?) {
        busy = true
        error = null
        scope.launch {
            try {
                block()?.let { handle(it) }
            } catch (e: HttpException) {
                error = e.code to e.serverMessage
            } catch (_: IOException) {
                error = "offline" to null
            } finally {
                busy = false
            }
        }
    }

    fun answer(input: Map<String, String>) = call {
        val body = buildJsonObject { put("input", JsonObject(input.mapValues { JsonPrimitive(it.value) })) }
        app.api.write("POST", "api/v1/connections/$id/sign-in/attempts/$attempt/continue", body.toString())
    }

    // The inbox and single-form carriers: the secret schema straight away.
    val secretSchema = if (inbox) entry.obj("secret_schema") else flow?.obj("secret_schema") ?: entry.obj("secret_schema")
    val flowType = if (inbox) "credentials" else flow?.str("type")

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.w_connections_signInTitle, label)) },
        text = {
            Column(Modifier.heightIn(max = 600.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    done -> Text(stringResource(R.string.w_connections_signedIn))
                    step != null -> StepView(step!!, busy, ::answer, onPoll = {
                        try {
                            app.api.write("POST", "api/v1/connections/$id/sign-in/attempts/$attempt/poll").let { handle(it) }
                            error = null
                            null
                        } catch (e: IOException) {
                            // "Too soon" only moves the next try; everything else is shown.
                            if (!(e is HttpException && e.code == POLL_TOO_SOON)) error = if (e is HttpException) e.code to e.serverMessage else "offline" to null
                            e
                        }
                    }, onStop = {
                        attempt = null
                        step = null
                    })
                    !inbox && flow == null -> {
                        Text(stringResource(R.string.w_connections_signInMethod), style = MaterialTheme.typography.labelLarge)
                        if (flows.isEmpty()) Text(stringResource(R.string.w_connections_noSignIn))
                        flows.forEach { f ->
                            Text(
                                f.str("label").orEmpty(), color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    flow = f
                                    secrets.clear(); secrets.putAll(initialValues(fieldsOf(f.obj("secret_schema")), null))
                                }.padding(vertical = 8.dp),
                            )
                        }
                    }
                    flowType == "none" -> Text(stringResource(R.string.w_connections_noSignIn))
                    flowType == "interactive" -> FilledTonalButton({
                        call {
                            app.api.write("POST", "api/v1/connections/$id/sign-in/attempts", buildJsonObject { flow?.str("id")?.let { put("flow", JsonPrimitive(it)) } }.toString())
                        }
                    }, enabled = !busy) { Text(stringResource(R.string.w_connections_startFlow, flow?.str("label").orEmpty())) }
                    else -> SchemaForm(fieldsOf(secretSchema), secrets)
                }
                if (busy) CircularProgressIndicator()
                error?.let { (code, message) -> Text(errorText(code, message), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (!done && step == null && (inbox || (flow != null && flowType != "interactive" && flowType != "none"))) {
                TextButton({
                    val fields = fieldsOf(secretSchema)
                    call {
                        val body = buildJsonObject { put("secret", formJson(fields, secrets)) }
                        app.api.write("PUT", "api/v1/connections/$id/secret", body.toString())
                        buildJsonObject { put("status", JsonPrimitive("done")) }
                    }
                }, enabled = !busy) { Text(stringResource(R.string.w_connections_saveSignIn)) }
            }
        },
        dismissButton = {
            TextButton({
                val a = attempt
                if (a != null && !done) scope.launch { runCatching { app.api.write("DELETE", "api/v1/connections/$id/sign-in/attempts/$a") } }
                onDone()
            }) { Text(stringResource(if (done) R.string.w_connections_close else R.string.w_connections_cancelSignIn)) }
        },
    )
}

private const val POLL_TOO_SOON = "sign_in_poll_too_soon"

/**
 * When to ask about an approval again after a poll, as the web does: at the step's interval, at the
 * server's `Retry-After` when it says "too soon" or asks for a captcha wait, twice the interval while
 * sign-in is unavailable or the network is gone. Null: the attempt is over (any other refusal).
 */
fun nextPollDelayMs(error: IOException?, intervalMs: Long): Long? = when {
    error == null -> intervalMs
    error !is HttpException -> intervalMs * 2
    error.code == POLL_TOO_SOON -> error.retryAfterSeconds?.times(1000) ?: intervalMs
    error.code == "sign_in_captcha" -> error.retryAfterSeconds?.times(1000) ?: (intervalMs * 2)
    error.code == "sign_in_unavailable" -> intervalMs * 2
    else -> null
}

/** Only an https page may ask for a carrier password (the web opens https only, too). */
fun isSignInPage(url: String?): Boolean = url?.toHttpUrlOrNull()?.isHttps == true

@Composable
private fun StepView(
    step: JsonElement,
    busy: Boolean,
    onAnswer: (Map<String, String>) -> Unit,
    onPoll: suspend () -> IOException?,
    onStop: () -> Unit,
) {
    step.str("message")?.let { Text(it) }
    when (step.str("kind")) {
        "form" -> {
            val values = remember(step) { mutableStateMapOf<String, String>() }
            step.arr("fields").forEach { f ->
                val name = f.str("name") ?: return@forEach
                OutlinedTextField(
                    values[name].orEmpty(), { values[name] = it },
                    label = { Text(f.str("label").orEmpty()) }, singleLine = true,
                    visualTransformation = if (f.str("type") == "password") PasswordVisualTransformation() else VisualTransformation.None,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            FilledTonalButton({ onAnswer(values.toMap()) }, enabled = !busy) { Text(stringResource(R.string.w_connections_continue)) }
        }
        "open_url" -> OpenUrlStep(step, busy, onAnswer)
        "email_link", "otp_code" -> {
            var code by remember(step) { mutableStateOf("") }
            Text(
                if (step.str("kind") == "otp_code") stringResource(R.string.w_connections_otpIntro, step.str("destination").orEmpty())
                else stringResource(R.string.w_connections_emailLinkIntro, step.str("destination").orEmpty()),
            )
            OutlinedTextField(
                code, { code = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(if (step.str("kind") == "otp_code") R.string.w_connections_code else R.string.w_connections_emailLinkLabel)) },
            )
            FilledTonalButton({ onAnswer(mapOf("code" to code.trim())) }, enabled = !busy && code.isNotBlank()) { Text(stringResource(R.string.w_connections_continue)) }
        }
        "choose_method" -> {
            Text(stringResource(R.string.w_connections_howToSignIn))
            step.arr("options").forEach { o ->
                OutlinedButton({ onAnswer(mapOf("choice" to o.str("id").orEmpty())) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(o.str("label").orEmpty()) }
            }
        }
        "await_approval" -> {
            Text(stringResource(R.string.w_connections_waitingApproval))
            val interval = ((step.num("poll_interval_seconds") ?: 5.0) * 1000).toLong()
            LaunchedEffect(step) {
                var wait = interval
                while (true) {
                    delay(wait)
                    wait = nextPollDelayMs(onPoll(), interval) ?: break
                }
                onStop()
            }
        }
    }
}

/** The carrier's page in a WebView; reaching `redirect_prefix` answers the step by itself. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OpenUrlStep(step: JsonElement, busy: Boolean, onAnswer: (Map<String, String>) -> Unit) {
    val url = step.str("url") ?: return
    if (!isSignInPage(url)) {
        Text(stringResource(R.string.sign_in_page_not_https), color = MaterialTheme.colorScheme.error)
        return
    }
    val prefix = step.str("redirect_prefix")
    val context = LocalContext.current
    // Shown above the page: which site asks for the carrier password.
    var host by remember(step) { mutableStateOf(url.toHttpUrlOrNull()?.host.orEmpty()) }
    var pasted by remember(step) { mutableStateOf("") }
    var sent by remember(step) { mutableStateOf(false) }
    Text(stringResource(R.string.w_connections_signInWithCode))
    Text(stringResource(R.string.sign_in_page_host, host), style = MaterialTheme.typography.labelLarge)
    var view by remember { mutableStateOf<WebView?>(null) }
    // The carrier page's session must not outlive the dialog.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            view?.apply { stopLoading(); destroy() }
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
        }
    }
    AndroidView(
        factory = { ctx ->
            WebView(ctx).also { view = it }.apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val target = request.url.toString()
                        if (prefix != null && target.startsWith(prefix) && !sent) {
                            sent = true
                            onAnswer(mapOf("pasted" to target))
                            return true
                        }
                        // Never leave https inside the dialog.
                        return !isSignInPage(target)
                    }

                    override fun onPageStarted(view: WebView, address: String?, favicon: Bitmap?) {
                        address?.toHttpUrlOrNull()?.host?.let { host = it }
                    }
                }
                loadUrl(url)
            }
        },
        modifier = Modifier.fillMaxWidth().height(420.dp),
    )
    TextButton({ openUrl(context, url) }) { Text(stringResource(R.string.w_connections_openSignInPage)) }
    Text(stringResource(R.string.w_connections_pasteBelow), style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(pasted, { pasted = it }, label = { Text(stringResource(R.string.w_connections_finalAddress)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    FilledTonalButton({ onAnswer(mapOf("pasted" to pasted.trim())) }, enabled = !busy && pasted.isNotBlank()) { Text(stringResource(R.string.w_connections_continue)) }
}

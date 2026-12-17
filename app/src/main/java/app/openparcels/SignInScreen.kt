package app.openparcels

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * What went wrong at sign-in: one of the app's texts (with [args] for its placeholders), or a server
 * error code with its message.
 */
data class SignInError(val res: Int?, val code: String? = null, val message: String? = null, val args: List<String> = emptyList())

fun signInError(e: IOException): SignInError = when {
    e is ServerOutdatedException -> SignInError(R.string.error_server_outdated, args = listOf(e.version, REQUIRED_SERVER_VERSION))
    e is HttpException && e.code == "wrong_password" -> SignInError(R.string.error_password)
    e is HttpException && e.status == 429 -> SignInError(R.string.error_too_many)
    e is HttpException -> SignInError(null, e.code, e.serverMessage)
    else -> SignInError(R.string.error_unreachable)
}

private const val PROBE_PAUSE_MS = 800L

@Composable
fun SignInScreen(app: App) {
    val context = LocalContext.current
    var server by rememberSaveable { mutableStateOf(App.prefs(context).getString(App.KEY_SERVER, null) ?: "") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var reader by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<SignInError?>(null) }
    val scope = rememberCoroutineScope()
    var openForReading by remember { mutableStateOf(false) }
    // Asked once the address is complete ("Next" or leaving the field), never per keystroke.
    var probe by remember { mutableStateOf(0) }
    LaunchedEffect(server) {
        openForReading = false
        // Also asked once typing pauses: closing the keyboard keeps focus, so "Next"/blur may never fire.
        delay(PROBE_PAUSE_MS)
        if (normalizeServer(server) != null) probe++
    }
    LaunchedEffect(probe) {
        if (probe == 0) return@LaunchedEffect
        val url = normalizeServer(server) ?: return@LaunchedEffect
        openForReading = try {
            Api.Logins.session(app.api.http, url).openForReading
        } catch (_: IOException) {
            false
        }
    }

    /** Signs in with the password or API token, or reads anonymously; only a current server is accepted. */
    fun submit(anonymous: Boolean = false) {
        val url = normalizeServer(server)
        if (url == null) {
            error = SignInError(R.string.error_server)
            return
        }
        if (!cleartextAllowed(url)) {
            error = SignInError(R.string.error_http_public)
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                val credentials = when {
                    anonymous -> anonymousCredentials(url.toString())
                    isApiToken(password) -> {
                        val session = Api.Logins.sessionWith(app.api.http, url, password.trim())
                        if (!session.authenticated) {
                            error = SignInError(R.string.error_token)
                            return@launch
                        }
                        apiTokenCredentials(url.toString(), password, session.role)
                    }
                    else -> Api.Logins.create(app.api.http, url, password, "Android · ${Build.MODEL}", if (reader) "reader" else null)
                        .toCredentials(url.toString())
                }
                val version = Api.Logins.version(app.api.http, url, credentials.accessToken)
                if (serverOlderThan(version)) {
                    // The new login must not stay behind on a server the app cannot use.
                    if (!credentials.anonymous && !credentials.apiToken) {
                        runCatching { Api.Logins.logout(app.api.http, credentials.server, credentials.refreshToken) }
                    }
                    throw ServerOutdatedException(version)
                }
                app.onSignedIn(credentials)
                password = ""
            } catch (e: IOException) {
                error = signInError(e)
            } finally {
                busy = false
            }
        }
    }

    Box(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            Icon(Icons.Filled.ShoppingCart, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(72.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.sign_in_title), style = MaterialTheme.typography.bodyLarge)
            var hadFocus by remember { mutableStateOf(false) }
            OutlinedTextField(
                server, { server = it },
                label = { Text(stringResource(R.string.server_url)) },
                placeholder = { Text(stringResource(R.string.server_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onNext = {
                    probe++
                    defaultKeyboardAction(ImeAction.Next)
                }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { f ->
                    if (hadFocus && !f.isFocused) probe++
                    hadFocus = f.isFocused
                },
            )
            normalizeServer(server)?.takeIf { it.scheme == "http" }?.let { url ->
                Text(
                    stringResource(if (cleartextAllowed(url)) R.string.http_warning else R.string.error_http_public),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedTextField(
                password, { password = it },
                label = { Text(stringResource(R.string.password)) },
                leadingIcon = { Icon(Icons.Filled.Lock, null) },
                trailingIcon = {
                    TextButton({ showPassword = !showPassword }) {
                        Text(stringResource(if (showPassword) R.string.hide_password else R.string.show_password))
                    }
                },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (!busy) submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.reader_only), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.reader_only_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(reader, { reader = it })
            }
            val ended by app.loginEnded.collectAsStateWithLifecycle()
            if (ended != LoginEnd.NONE && error == null) {
                val message = if (ended == LoginEnd.PASSWORD_NOW_NEEDED) R.string.password_now_needed else R.string.login_ended
                Text(stringResource(message), color = MaterialTheme.colorScheme.error)
            }
            val unsent by app.repo.pending.collectAsStateWithLifecycle(emptyList())
            if (unsent.isNotEmpty()) {
                Text(pluralStringResource(R.plurals.sign_in_unsent, unsent.size, unsent.size), style = MaterialTheme.typography.bodyMedium)
            }
            AnimatedVisibility(error != null) {
                val e = error ?: SignInError(R.string.error_unreachable)
                Text(
                    if (e.res != null) stringResource(e.res, *e.args.toTypedArray()) else errorText(e.code.orEmpty(), e.message),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button({ submit() }, enabled = !busy && server.isNotBlank() && password.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("  " + stringResource(R.string.signing_in))
                } else {
                    Text(stringResource(R.string.sign_in))
                }
            }
            AnimatedVisibility(openForReading) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        { submit(anonymous = true) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text(stringResource(R.string.continue_anonymous)) }
                    Text(stringResource(R.string.anonymous_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

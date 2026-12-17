package me.jagajaga.persist.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.Type

/**
 * The sign-in, asked in the app's own form: whatever the server's login
 * page would have asked (see [SignIn]), and nothing it would not.
 */
@Composable
fun DesktopLoginScreen(baseUrl: String, cookies: CookieStore, onLoggedIn: () -> Unit) {
    val signIn = remember(baseUrl) { SignIn(baseUrl, cookies) }
    var step by remember { mutableStateOf<SignIn.Step?>(null) }
    var busy by remember { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(baseUrl, attempt) {
        busy = true
        step = signIn.start()
        busy = false
    }
    LaunchedEffect(step) { if (step == SignIn.Step.Done) onLoggedIn() }
    fun run(block: suspend () -> SignIn.Step) {
        if (busy) return
        busy = true
        scope.launch {
            step = runCatching { block() }.getOrElse { SignIn.Step.Failed(it.message ?: "Couldn't sign in") }
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(Palette.page).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Sign in", style = Type.title.copy(fontWeight = FontWeight.SemiBold))
            Text(baseUrl, style = Type.small)
            when (val s = step) {
                null, SignIn.Step.Done -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Palette.accent, strokeWidth = 2.dp)
                    Text("Opening the server…", style = Type.small)
                }
                is SignIn.Step.Password -> PasswordForm(s.portal.host, s.error, busy) { user, pass, remember ->
                    run { signIn.password(s, user, pass, remember) }
                }
                is SignIn.Step.SecondFactor -> SecondFactorForm(s, busy, onCode = { code -> run { signIn.code(s, code) } }, onPush = { run { signIn.push(s) } })
                is SignIn.Step.CodeServerPassword -> CodeServerForm(s.error, busy) { pass -> run { signIn.codeServer(s, pass) } }
                is SignIn.Step.Failed -> {
                    Text(s.message, style = Type.body.copy(color = Palette.error))
                    OutlinedButton(onClick = { attempt++ }) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun PasswordForm(host: String, error: String?, busy: Boolean, onSubmit: (String, String, Boolean) -> Unit) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(true) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val submit = { if (user.isNotBlank() && pass.isNotEmpty()) onSubmit(user.trim(), pass, keep) }
    Text("Your login at $host", style = Type.small)
    OutlinedTextField(
        value = user, onValueChange = { user = it }, label = { Text("Username") }, singleLine = true, enabled = !busy,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    OutlinedTextField(
        value = pass, onValueChange = { pass = it }, label = { Text("Password") }, singleLine = true, enabled = !busy,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { submit() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(keep, onCheckedChange = { keep = it }, colors = CheckboxDefaults.colors(checkedColor = Palette.button, checkmarkColor = Palette.onButton, uncheckedColor = Palette.muted))
        Text("Remember me", style = Type.body)
    }
    error?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
    SubmitButton("Sign in", busy, enabled = user.isNotBlank() && pass.isNotEmpty(), onClick = submit)
}

@Composable
private fun SecondFactorForm(step: SignIn.Step.SecondFactor, busy: Boolean, onCode: (String) -> Unit, onPush: () -> Unit) {
    var code by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    if ("totp" in step.methods) {
        Text("The one-time code from your authenticator app", style = Type.small)
        OutlinedTextField(
            value = code, onValueChange = { code = it.filter(Char::isDigit).take(8) }, label = { Text("Code") }, singleLine = true, enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (code.length >= 6) onCode(code) }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        step.error?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
        SubmitButton("Verify", busy, enabled = code.length >= 6) { onCode(code) }
    }
    if ("mobile_push" in step.methods) {
        if ("totp" !in step.methods) step.error?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
        OutlinedButton(enabled = !busy, onClick = onPush) { Text("Send a push to my phone") }
    }
    if (step.methods == setOf("webauthn")) {
        Text(
            "This account only has a security key as its second factor, which the Mac app can't use yet. " +
                "Add a one-time password (TOTP) to it in the sign-in portal, then sign in here with that.",
            style = Type.small.copy(color = Palette.warnText),
        )
    }
}

@Composable
private fun CodeServerForm(error: String?, busy: Boolean, onSubmit: (String) -> Unit) {
    var pass by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Text("code-server's password", style = Type.small)
    OutlinedTextField(
        value = pass, onValueChange = { pass = it }, label = { Text("Password") }, singleLine = true, enabled = !busy,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { if (pass.isNotEmpty()) onSubmit(pass) }),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    error?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
    SubmitButton("Sign in", busy, enabled = pass.isNotEmpty()) { onSubmit(pass) }
}

@Composable
private fun SubmitButton(label: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Palette.onButton, strokeWidth = 2.dp)
            Text("Signing in…", modifier = Modifier.padding(start = 8.dp))
        } else {
            Text(label)
        }
    }
}

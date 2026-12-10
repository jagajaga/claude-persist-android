package me.jagajaga.persist.ui.chat

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.jagajaga.persist.data.AccountInfo
import me.jagajaga.persist.data.SessionInfo
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.Type

/**
 * What the model pill opens, as in the editor panel: model, effort, account,
 * and signing in to another. Plus the permission mode, which the panel keeps
 * on a toggle beside the pill.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionsSheet(store: Store, session: SessionInfo, onDismiss: () -> Unit) {
    val models by store.models.collectAsState()
    val accounts by store.accounts.collectAsState()
    val sessions by store.sessions.collectAsState()
    val gemini by store.gemini.collectAsState()
    val geminiModels by store.geminiModels.collectAsState()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var switchTo by remember { mutableStateOf<AccountInfo?>(null) }
    var signingIn by remember { mutableStateOf(false) }
    // An account whose login failed or lapsed: tapping it signs it in again rather than switching to a dead login.
    var signInAgain by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { store.refreshOptions() }

    fun act(block: suspend () -> Unit) {
        scope.launch { runCatching { block() }.onFailure { error = it.message ?: "failed" } }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Palette.surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp).navigationBarsPadding(),
        ) {
            error?.let { Text(it, style = Type.small.copy(color = Palette.error), modifier = Modifier.padding(horizontal = 20.dp)) }

            val shown = Engines.sections(session, gemini, geminiModels)
            val onGemini = Engines.isGemini(session)
            if (shown.engine) {
                // Which runs this chat's turns; the one taking over is told what happened meanwhile.
                Section("Engine")
                for (choice in Engines.engineChoices(gemini)) {
                    val current = if (onGemini) Engines.GEMINI else Engines.CLAUDE
                    Choice(choice.label, selected = choice.value == current, note = choice.note, warn = choice.warn, noteError = choice.empty) {
                        if (choice.value != current && !choice.warn) act { store.setSessionEngine(session.id, choice.value) }
                    }
                }
            }

            Section("Model")
            if (if (onGemini) geminiModels.isEmpty() else models.isEmpty()) Text("Loading…", style = Type.small, modifier = Modifier.padding(horizontal = 20.dp))
            val modelChoices = if (onGemini) Engines.geminiModelChoices(geminiModels, session.model, session.activeModel)
            else Options.modelChoices(models, session.model, session.activeModel)
            for ((value, label) in modelChoices) {
                Choice(label, selected = value == (session.model ?: "")) {
                    act { store.setSessionOptions(session.id, model = value) }
                }
            }

            if (shown.effort) {
                Section("Effort")
                val effortChoices = if (onGemini) Engines.geminiEffortChoices(session, geminiModels)
                else Options.effortChoices(models, session.model, session.effort)
                for (level in effortChoices) {
                    Choice(level.ifEmpty { "default" }, selected = level == (session.effort ?: "")) {
                        act { store.setSessionOptions(session.id, effort = level) }
                    }
                }
            }

            Section("Permissions")
            val level = me.jagajaga.persist.data.PermissionLevel.of(session)
            for (choice in me.jagajaga.persist.data.PermissionLevel.entries) {
                Choice(choice.label, selected = level == choice, note = choice.explain) {
                    act {
                        when (choice) {
                            me.jagajaga.persist.data.PermissionLevel.Ask -> store.setPermissionMode(session.id, "default")
                            me.jagajaga.persist.data.PermissionLevel.Bypass ->
                                if (level == me.jagajaga.persist.data.PermissionLevel.SuperBypass) store.setAutoApprove(session.id, false)
                                else store.setPermissionMode(session.id, "bypassPermissions")
                            me.jagajaga.persist.data.PermissionLevel.SuperBypass -> store.setAutoApprove(session.id, true)
                        }
                    }
                }
            }

            // Each chat runs on an account of its own: a limit on one moves only the chats on it.
            // A Gemini chat runs on the server's one Google sign-in, shown in Settings.
            if (shown.account) {
                val perChat = session.account != null
                Section(if (perChat) "Account for this chat" else "Account")
                val now = System.currentTimeMillis()
                val mine = Options.chatAccount(session, accounts)
                for (account in accounts) {
                    Choice(
                        Options.accountLabel(account) + if (perChat && account.active) " · default" else "",
                        selected = account == mine,
                        note = Options.usage(account, now),
                        warn = !account.signedIn || account.loginExpired,
                    ) {
                        when {
                            !account.signedIn || account.loginExpired -> signInAgain = if (account.configDir == null) "default" else account.name
                            account != mine || (perChat && !account.active) -> switchTo = account
                        }
                    }
                }
                val signedInAlready = accounts.any { it.signedIn }
                Choice(if (signedInAlready) "Log in to another account…" else "Sign in to Claude…", selected = false) { signingIn = true }
            }
        }
    }

    switchTo?.let { target ->
        val busy = sessions.count { it.working }
        val everyChat = if (busy > 0) "Every chat moves to it, and becomes the default for new chats. $busy chat${if (busy == 1) " is" else "s are"} working and will stop mid-turn."
        else "Every chat moves to it, and it becomes the default for new chats."
        if (session.account == null) {
            // A server where every chat shares one account.
            AlertDialog(
                onDismissRequest = { switchTo = null },
                title = { Text("Switch to ${target.name}?") },
                text = { Text(everyChat, style = Type.body) },
                confirmButton = { TextButton(onClick = { act { store.setAccount(target.configDir) }; switchTo = null }) { Text("Switch") } },
                dismissButton = { TextButton(onClick = { switchTo = null }) { Text("Cancel") } },
            )
        } else {
            AlertDialog(
                onDismissRequest = { switchTo = null },
                title = { Text("Use ${target.name}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (session.working) "This chat goes on with ${target.name}. What it is doing now carries on there." else "This chat goes on with ${target.name}. Other chats stay where they are.",
                            style = Type.body,
                        )
                        Text("Or for every chat: $everyChat", style = Type.small)
                    }
                },
                confirmButton = {
                    Row {
                        TextButton(onClick = { act { store.setAccount(target.configDir) }; switchTo = null }) { Text("Every chat") }
                        if (target != Options.chatAccount(session, accounts)) {
                            TextButton(onClick = { act { store.setSessionAccount(session.id, target.configDir) }; switchTo = null }) { Text("This chat") }
                        }
                    }
                },
                dismissButton = { TextButton(onClick = { switchTo = null }) { Text("Cancel") } },
            )
        }
    }

    if (signingIn) SignInDialog(store, onDone = { signingIn = false })
    signInAgain?.let { name -> SignInDialog(store, account = name, onDone = { signInAgain = null; scope.launch { store.refreshOptions() } }) }
}

/**
 * Start a sign-in on the server, open its page here, paste the code back.
 * With [account] given (a login that failed, an expired account tapped), it
 * signs that one in again; otherwise it asks which. With [forToken], the same
 * steps run `claude setup-token` for [account] instead and end by showing the
 * long-lived token, to copy for a bot; nothing is signed in or switched.
 */
@Composable
internal fun SignInDialog(store: Store, onDone: () -> Unit, account: String? = null, forToken: Boolean = false) {
    var token by remember { mutableStateOf<String?>(null) }
    token?.let { issued ->
        TokenShown(account ?: "default", issued, onDone)
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    // The panel's two choices: the account Claude Code itself uses here, or a new named one.
    var useDefault by remember { mutableStateOf(true) }
    var code by remember { mutableStateOf("") }
    var loginId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDone,
        title = {
            Text(
                when {
                    loginId != null -> "Paste the code"
                    forToken -> "Token for ${account ?: "default"}"
                    account == null || account == "default" -> "Sign in to Claude"
                    else -> "Sign in to $account"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (loginId == null && forToken) {
                    Text("Makes a long-lived (1 year) token for this account, for a bot or another program. A page opens to sign in; then paste the code it shows here. The account in use doesn't change.", style = Type.small)
                } else if (loginId == null && account != null) {
                    Text("A page opens to sign in. Then paste the code it shows here. Running chats keep going.", style = Type.small)
                } else if (loginId == null) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { useDefault = true }) {
                        androidx.compose.material3.RadioButton(selected = useDefault, onClick = { useDefault = true })
                        Column {
                            Text("Default account", style = Type.body)
                            Text("The one Claude Code itself uses on the server", style = Type.tiny)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { useDefault = false }) {
                        androidx.compose.material3.RadioButton(selected = !useDefault, onClick = { useDefault = false })
                        Column {
                            Text("New named account", style = Type.body)
                            Text("A separate login under ~/.claude-accounts", style = Type.tiny)
                        }
                    }
                    if (!useDefault) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it.lowercase() },
                            label = { Text("Name, e.g. work") },
                            singleLine = true,
                            isError = name.isNotEmpty() && !Regex("^[a-z0-9-]+$").matches(name) || name == "default",
                        )
                    }
                } else {
                    Text("Sign in on the page that opened, then paste the code it shows.", style = Type.small)
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Code") }, singleLine = true)
                }
                message?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
            }
        },
        confirmButton = {
            val nameOk = account != null || useDefault || (Regex("^[a-z0-9-]+$").matches(name) && name != "default")
            TextButton(enabled = !busy && (loginId != null || nameOk), onClick = {
                busy = true
                message = null
                scope.launch {
                    runCatching {
                        val id = loginId
                        if (id == null) {
                            val started = store.startLogin(account ?: if (useDefault) "default" else name.trim(), if (forToken) "token" else "login")
                            loginId = started.loginId
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(started.url)))
                        } else {
                            val result = store.submitLoginCode(id, code)
                            when {
                                result.ok && result.token != null -> token = result.token
                                result.ok -> onDone()
                                else -> message = result.error ?: "That didn't work"
                            }
                        }
                    }.onFailure { message = it.message }
                    busy = false
                }
            }) { Text(if (loginId == null) "Open sign-in page" else if (forToken) "Make token" else "Sign in") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

/**
 * Sign Antigravity in with Google, the same steps as [SignInDialog]: the
 * server starts it, its page opens here, the code (or the address the page
 * lands on) is pasted back.
 */
@Composable
internal fun GeminiSignInDialog(store: Store, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var loginId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (loginId == null) "Sign in to Gemini" else "Paste the code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (loginId == null) {
                    Text("A Google page opens to sign Antigravity in on the server. Then paste the code it shows here. Claude chats keep going.", style = Type.small)
                } else {
                    Text("Sign in on the page that opened, then paste the code it shows, or the address it landed on.", style = Type.small)
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Code") }, singleLine = true)
                }
                message?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && (loginId == null || code.isNotBlank()), onClick = {
                busy = true
                message = null
                scope.launch {
                    runCatching {
                        val id = loginId
                        if (id == null) {
                            val started = store.startGeminiLogin()
                            loginId = started.loginId
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(started.url)))
                        } else {
                            val status = store.finishGeminiLogin(id, code.trim())
                            if (status.signedIn) onDone() else message = "That didn't sign in. Try the code again."
                        }
                    }.onFailure { message = it.message ?: "That didn't work" }
                    busy = false
                }
            }) { Text(if (loginId == null) "Open sign-in page" else "Sign in") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

/** The token, shown once: selectable, with Copy. The server keeps no copy. */
@Composable
private fun TokenShown(account: String, token: String, onDone: () -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Token for $account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Valid for a year. Shown only now; the server keeps no copy. Treat it like a password.", style = Type.small)
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(token, style = Type.code, modifier = Modifier.background(Palette.codeBg, RoundedCornerShape(8.dp)).padding(10.dp))
                }
                if (copied) Text("Copied", style = Type.small.copy(color = Palette.ok))
            }
        },
        confirmButton = { TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(token)); copied = true }) { Text("Copy") } },
        dismissButton = { TextButton(onClick = onDone) { Text("Done") } },
    )
}

@Composable
private fun Section(title: String) {
    Text(
        title.uppercase(),
        style = Type.tiny.copy(fontWeight = FontWeight.SemiBold),
        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp),
    )
}

@Composable
private fun Choice(label: String, selected: Boolean, note: String? = null, warn: Boolean = false, noteError: Boolean = false, onClick: () -> Unit) {
    // The label keeps most of the row: a long note wraps within its own share
    // instead of squeezing the label to a letter a line (or to nothing).
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val noteMax = maxWidth * NOTE_SHARE
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (selected) Palette.accentSoft else Palette.surface)
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (selected) "✓" else "", style = Type.body.copy(color = Palette.accent), modifier = Modifier.width(22.dp))
            Text(label, style = Type.body.copy(color = if (warn) Palette.warn else Palette.text), modifier = Modifier.weight(1f))
            note?.let {
                Spacer(Modifier.width(12.dp))
                Text(
                    it,
                    style = Type.tiny.copy(color = if (noteError) Palette.error else Type.tiny.color, textAlign = TextAlign.End),
                    modifier = Modifier.widthIn(max = noteMax),
                )
            }
        }
    }
}

/** At most this much of a choice row goes to its note. */
private const val NOTE_SHARE = 0.42f

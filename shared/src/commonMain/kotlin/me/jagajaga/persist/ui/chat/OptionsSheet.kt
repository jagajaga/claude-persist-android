package me.jagajaga.persist.ui.chat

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
import me.jagajaga.persist.ui.AlertDialog
import me.jagajaga.persist.ui.Form
import me.jagajaga.persist.ui.hoverFill
import androidx.compose.material3.ExperimentalMaterial3Api
import me.jagajaga.persist.ui.Sheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import me.jagajaga.persist.ui.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.jagajaga.persist.data.AccountInfo
import me.jagajaga.persist.data.CodexAccountInfo
import me.jagajaga.persist.data.CodexLogin
import me.jagajaga.persist.data.GeminiAccountInfo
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
    val geminiAccounts by store.geminiAccounts.collectAsState()
    val codex by store.codex.collectAsState()
    val codexModels by store.codexModels.collectAsState()
    val codexAccounts by store.codexAccounts.collectAsState()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var switchTo by remember { mutableStateOf<AccountInfo?>(null) }
    var switchGeminiTo by remember { mutableStateOf<GeminiAccountInfo?>(null) }
    var signingIn by remember { mutableStateOf(false) }
    var signingInGemini by remember { mutableStateOf(false) }
    // An account whose login failed or lapsed: tapping it signs it in again rather than switching to a dead login.
    var signInAgain by remember { mutableStateOf<String?>(null) }
    var signInGeminiAgain by remember { mutableStateOf<String?>(null) }
    var switchCodexTo by remember { mutableStateOf<CodexAccountInfo?>(null) }
    var signingInCodex by remember { mutableStateOf(false) }
    var signInCodexAgain by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { store.refreshOptions() }

    fun act(block: suspend () -> Unit) {
        scope.launch { runCatching { block() }.onFailure { error = it.message ?: "failed" } }
    }

    Sheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp).navigationBarsPadding(),
        ) {
            error?.let { Text(it, style = Type.small.copy(color = Palette.error), modifier = Modifier.padding(horizontal = 20.dp)) }

            val shown = Engines.sections(session, gemini, geminiModels, geminiAccounts, codex, codexModels, codexAccounts)
            val current = Engines.of(session)
            // A Gemini or Codex chat picks from its engine's own models; null for Claude.
            val engineModels = when (current) {
                Engines.GEMINI -> geminiModels
                Engines.CODEX -> codexModels
                else -> null
            }
            if (shown.engine) {
                // Which runs this chat's turns; the one taking over is told what happened meanwhile.
                Section("Engine")
                for (choice in Engines.engineChoices(gemini, geminiAccounts, session, codex, codexAccounts)) {
                    Choice(choice.label, selected = choice.value == current, note = choice.note, warn = choice.warn, noteError = choice.empty) {
                        if (choice.value != current && !choice.warn) act { store.setSessionEngine(session.id, choice.value) }
                    }
                }
            }

            Section("Model")
            if ((engineModels ?: models).isEmpty()) Text("Loading…", style = Type.small, modifier = Modifier.padding(horizontal = 20.dp))
            val modelChoices = if (engineModels != null) Engines.modelChoices(engineModels, session.model, session.activeModel)
            else Options.modelChoices(models, session.model, session.activeModel)
            for ((value, label) in modelChoices) {
                Choice(label, selected = value == (session.model ?: "")) {
                    act { store.setSessionOptions(session.id, model = value) }
                }
            }

            if (shown.effort) {
                Section("Effort")
                val effortChoices = if (engineModels != null) Engines.effortChoices(session, engineModels)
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
            // A Gemini chat runs on a Google account of its own the same way (below).
            if (shown.account) {
                val perChat = session.account != null
                Section(if (perChat) "Account for this chat" else "Account")
                val now = System.currentTimeMillis()
                val mine = Options.chatAccount(session, accounts)
                for (account in accounts) {
                    Choice(
                        Options.accountLabel(account) + Options.defaultMark(account.name, account.active, perChat),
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

            if (shown.geminiAccount) {
                val perChat = session.geminiAccount != null
                Section(if (perChat) "Account for this chat" else "Account")
                val now = System.currentTimeMillis()
                val mine = Engines.chatGeminiAccount(session, geminiAccounts)
                for (account in geminiAccounts) {
                    val dead = !account.signedIn || account.loginExpired
                    Choice(
                        Engines.geminiAccountLabel(account) + Options.defaultMark(account.name, account.active, perChat),
                        selected = account == mine,
                        detail = Engines.geminiAccountEmail(account),
                        note = Engines.geminiAccountUsage(account, now),
                        warn = dead,
                        noteError = Engines.geminiAccountExhausted(account),
                    ) {
                        when {
                            dead -> signInGeminiAgain = if (account.configDir == null) "default" else account.name
                            account != mine || (perChat && !account.active) -> switchGeminiTo = account
                        }
                    }
                }
                val signedInAlready = geminiAccounts.any { it.signedIn }
                Choice(if (signedInAlready) "Log in to another Google account…" else "Sign in to Gemini…", selected = false) { signingInGemini = true }
            }

            if (shown.codexAccount) {
                val perChat = session.codexAccount != null
                Section(if (perChat) "Account for this chat" else "Account")
                val now = System.currentTimeMillis()
                val mine = Engines.chatCodexAccount(session, codexAccounts)
                for (account in codexAccounts) {
                    val dead = !account.signedIn || account.loginExpired
                    Choice(
                        Engines.codexAccountLabel(account) + Options.defaultMark(account.name, account.active, perChat),
                        selected = account == mine,
                        detail = Engines.codexAccountDetail(account),
                        note = Engines.codexAccountUsage(account, now),
                        warn = dead,
                        noteError = Engines.codexAccountExhausted(account),
                    ) {
                        when {
                            dead -> signInCodexAgain = if (account.configDir == null) "default" else account.name
                            account != mine || (perChat && !account.active) -> switchCodexTo = account
                        }
                    }
                }
                val signedInAlready = codexAccounts.any { it.signedIn }
                Choice(if (signedInAlready) "Log in to another ChatGPT account…" else "Sign in to Codex…", selected = false) { signingInCodex = true }
            }
        }
    }

    switchTo?.let { target ->
        AccountSwitchDialog(
            targetName = target.name,
            perChat = session.account != null,
            isCurrentChatAccount = target == Options.chatAccount(session, accounts),
            sessionWorking = session.working,
            busyCount = sessions.count { it.working && Engines.of(it) == Engines.CLAUDE },
            onSwitchAll = { act { store.setAccount(target.configDir) }; switchTo = null },
            onSwitchThisChat = { act { store.setSessionAccount(session.id, target.configDir) }; switchTo = null },
            onDismiss = { switchTo = null },
        )
    }

    switchGeminiTo?.let { target ->
        AccountSwitchDialog(
            targetName = target.name,
            perChat = session.geminiAccount != null,
            isCurrentChatAccount = target == Engines.chatGeminiAccount(session, geminiAccounts),
            sessionWorking = session.working,
            busyCount = sessions.count { it.working && Engines.isGemini(it) },
            onSwitchAll = { act { store.setGeminiAccount(target.configDir) }; switchGeminiTo = null },
            onSwitchThisChat = { act { store.setSessionGeminiAccount(session.id, target.configDir) }; switchGeminiTo = null },
            onDismiss = { switchGeminiTo = null },
        )
    }

    switchCodexTo?.let { target ->
        AccountSwitchDialog(
            targetName = target.name,
            perChat = session.codexAccount != null,
            isCurrentChatAccount = target == Engines.chatCodexAccount(session, codexAccounts),
            sessionWorking = session.working,
            busyCount = sessions.count { it.working && Engines.isCodex(it) },
            onSwitchAll = { act { store.setCodexAccount(target.configDir) }; switchCodexTo = null },
            onSwitchThisChat = { act { store.setSessionCodexAccount(session.id, target.configDir) }; switchCodexTo = null },
            onDismiss = { switchCodexTo = null },
        )
    }

    if (signingIn) SignInDialog(store, onDone = { signingIn = false })
    signInAgain?.let { name -> SignInDialog(store, account = name, onDone = { signInAgain = null; scope.launch { store.refreshOptions() } }) }
    if (signingInGemini) GeminiSignInDialog(store, onDone = { signingInGemini = false })
    signInGeminiAgain?.let { name -> GeminiSignInDialog(store, account = name, onDone = { signInGeminiAgain = null; scope.launch { store.refreshGemini() } }) }
    if (signingInCodex) CodexSignInDialog(store, onDone = { signingInCodex = false; scope.launch { store.refreshCodex() } })
    signInCodexAgain?.let { name -> CodexSignInDialog(store, account = name, onDone = { signInCodexAgain = null; scope.launch { store.refreshCodex() } }) }
}

@Composable
internal fun AccountSwitchDialog(
    targetName: String,
    perChat: Boolean,
    isCurrentChatAccount: Boolean,
    sessionWorking: Boolean,
    busyCount: Int,
    onSwitchAll: () -> Unit,
    onSwitchThisChat: () -> Unit,
    onDismiss: () -> Unit,
) {
    val everyChat = if (busyCount > 0) "Every chat moves to it, and becomes the default for new chats. $busyCount chat${if (busyCount == 1) " is" else "s are"} working and will stop mid-turn."
    else "Every chat moves to it, and it becomes the default for new chats."
    if (!perChat) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Switch to $targetName?") },
            text = { Text(everyChat, style = Type.body) },
            confirmButton = { TextButton(onClick = onSwitchAll) { Text("Switch") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Use $targetName") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (sessionWorking) "This chat goes on with $targetName. What it is doing now carries on there."
                        else "This chat goes on with $targetName. Other chats stay where they are.",
                        style = Type.body,
                    )
                    Text("Or for every chat: $everyChat", style = Type.small)
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = onSwitchAll) { Text("Every chat") }
                    if (!isCurrentChatAccount) {
                        TextButton(onClick = onSwitchThisChat) { Text("This chat") }
                    }
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )
    }
}

private val ACCOUNT_NAME_PATTERN = Regex("^[a-z0-9-]+$")

@Composable
private fun AccountTargetPicker(
    defaultSubtitle: String,
    namedSubtitle: String,
    useDefault: Boolean,
    onUseDefault: (Boolean) -> Unit,
    name: String,
    onNameChange: (String) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onUseDefault(true) }) {
        androidx.compose.material3.RadioButton(selected = useDefault, onClick = { onUseDefault(true) })
        Column {
            Text("Default account", style = Type.body)
            Text(defaultSubtitle, style = Type.tiny)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onUseDefault(false) }) {
        androidx.compose.material3.RadioButton(selected = !useDefault, onClick = { onUseDefault(false) })
        Column {
            Text("New named account", style = Type.body)
            Text(namedSubtitle, style = Type.tiny)
        }
    }
    if (!useDefault) {
        OutlinedTextField(
            value = name,
            onValueChange = { onNameChange(it.lowercase()) },
            label = { Text("Name, e.g. work") },
            singleLine = true,
            isError = name.isNotEmpty() && !ACCOUNT_NAME_PATTERN.matches(name) || name == "default",
        )
    }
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
    val platform = me.jagajaga.persist.platform.LocalContainer.current.platform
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
                    AccountTargetPicker(
                        defaultSubtitle = "The one Claude Code itself uses on the server",
                        namedSubtitle = "A separate login under ~/.claude-accounts",
                        useDefault = useDefault,
                        onUseDefault = { useDefault = it },
                        name = name,
                        onNameChange = { name = it },
                    )
                } else {
                    Text("Sign in on the page that opened, then paste the code it shows.", style = Type.small)
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Code") }, singleLine = true)
                }
                message?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
            }
        },
        confirmButton = {
            val nameOk = account != null || useDefault || (ACCOUNT_NAME_PATTERN.matches(name) && name != "default")
            TextButton(enabled = !busy && (loginId != null || nameOk), onClick = {
                busy = true
                message = null
                scope.launch {
                    runCatching {
                        val id = loginId
                        if (id == null) {
                            val started = store.startLogin(account ?: if (useDefault) "default" else name.trim(), if (forToken) "token" else "login")
                            loginId = started.loginId
                            platform.openInBrowser(started.url)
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
 * server starts it (for [account], or asking default vs new named account), its
 * page opens here, and the code (or the address the page lands on) is pasted back.
 */
@Composable
internal fun GeminiSignInDialog(store: Store, onDone: () -> Unit, account: String? = null) {
    val platform = me.jagajaga.persist.platform.LocalContainer.current.platform
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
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
                    account == null || account == "default" -> "Sign in to Gemini"
                    else -> "Sign in to Gemini ($account)"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (loginId == null && account != null) {
                    Text("A Google page opens to sign Antigravity in on the server. Then paste the code it shows here. Running chats keep going.", style = Type.small)
                } else if (loginId == null) {
                    AccountTargetPicker(
                        defaultSubtitle = "The Google login Antigravity uses in ~/.gemini",
                        namedSubtitle = "A separate Google login under ~/.gemini-accounts",
                        useDefault = useDefault,
                        onUseDefault = { useDefault = it },
                        name = name,
                        onNameChange = { name = it },
                    )
                } else {
                    Text("Sign in on the page that opened, then paste the code it shows, or the address it landed on.", style = Type.small)
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Code") }, singleLine = true)
                }
                message?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
            }
        },
        confirmButton = {
            val nameOk = account != null || useDefault || (ACCOUNT_NAME_PATTERN.matches(name) && name != "default")
            TextButton(enabled = !busy && (if (loginId == null) nameOk else code.isNotBlank()), onClick = {
                busy = true
                message = null
                scope.launch {
                    runCatching {
                        val id = loginId
                        if (id == null) {
                            val target = account ?: if (useDefault) "default" else name.trim()
                            val started = store.startGeminiLogin(target)
                            loginId = started.loginId
                            platform.openInBrowser(started.url)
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

/**
 * Sign Codex in with ChatGPT by device code. The server starts it (for
 * [account], or asking default vs new named account) and answers a page and a
 * short code; the code is shown big, to type on whatever device has ChatGPT
 * signed in, with Copy and a way to open the page here. There is nothing to
 * paste back: it is done when the server's accounts show the account signed
 * in, and Cancel tells the server to stop waiting.
 */
@Composable
fun CodexSignInDialog(store: Store, onDone: () -> Unit, account: String? = null) {
    val platform = me.jagajaga.persist.platform.LocalContainer.current.platform
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val accounts by store.codexAccounts.collectAsState()
    var name by remember { mutableStateOf("") }
    var useDefault by remember { mutableStateOf(true) }
    var login by remember { mutableStateOf<CodexLogin?>(null) }
    // Which account the code is for, and the accounts as they were when it was asked for.
    var target by remember { mutableStateOf<String?>(null) }
    var before by remember { mutableStateOf<List<CodexAccountInfo>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    fun start(forAccount: String) {
        busy = true
        message = null
        before = accounts
        scope.launch {
            runCatching { store.startCodexLogin(forAccount) }
                .onSuccess { target = forAccount; login = it }
                .onFailure { message = it.message ?: "Couldn't start the sign-in" }
            busy = false
        }
    }
    fun finish() {
        if (finished) return
        finished = true
        onDone()
    }
    fun cancel() {
        if (finished) return
        login?.let { store.cancelCodexLogin(it.loginId) }
        finish()
    }

    // An account given (a lapsed login tapped): its code at once, no question first.
    LaunchedEffect(Unit) { if (account != null) start(account) }
    val shown = login
    LaunchedEffect(shown, accounts) {
        if (shown != null && Engines.codexLoginDone(target, before, accounts)) finish()
    }
    // The push says when it is done; a look now and then covers one that went astray.
    LaunchedEffect(shown) {
        if (shown == null) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(CODEX_LOGIN_POLL_MS)
            store.refreshCodexAccounts()
        }
    }

    AlertDialog(
        onDismissRequest = ::cancel,
        title = {
            Text(
                when {
                    account == null || account == "default" -> "Sign in to Codex"
                    else -> "Sign in to Codex ($account)"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    shown != null -> {
                        Text("Open the page and enter this code there, signed in to ChatGPT. This closes by itself once you are in.", style = Type.small)
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(
                                shown.userCode,
                                style = Type.code.copy(
                                    fontSize = androidx.compose.ui.unit.TextUnit(28f, androidx.compose.ui.unit.TextUnitType.Sp),
                                    lineHeight = androidx.compose.ui.unit.TextUnit(36f, androidx.compose.ui.unit.TextUnitType.Sp),
                                    letterSpacing = androidx.compose.ui.unit.TextUnit(2f, androidx.compose.ui.unit.TextUnitType.Sp),
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Palette.codeBg, RoundedCornerShape(8.dp))
                                    .padding(vertical = 12.dp, horizontal = 10.dp)
                                    .testTag("codex-user-code"),
                            )
                        }
                        Text(shown.url, style = Type.tiny.copy(color = Palette.muted), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            me.jagajaga.persist.ui.OutlinedButton(onClick = {
                                clipboard.setText(androidx.compose.ui.text.AnnotatedString(shown.userCode))
                                copied = true
                            }) { Text(if (copied) "Copied" else "Copy code") }
                            me.jagajaga.persist.ui.Button(onClick = { platform.openInBrowser(shown.url) }) { Text("Open page") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.CircularProgressIndicator(
                                Modifier.size(14.dp),
                                color = Palette.accent,
                                strokeWidth = 2.dp,
                            )
                            Text("Waiting for the sign-in…", style = Type.small)
                        }
                    }
                    account != null -> {
                        if (busy) Text("Asking the server for a code…", style = Type.small)
                        else if (message != null) Text("No code came back. Try again, or Cancel.", style = Type.small)
                    }
                    else -> AccountTargetPicker(
                        defaultSubtitle = "The ChatGPT login Codex uses in ~/.codex",
                        namedSubtitle = "A separate ChatGPT login under ~/.codex-accounts",
                        useDefault = useDefault,
                        onUseDefault = { useDefault = it },
                        name = name,
                        onNameChange = { name = it },
                    )
                }
                message?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
            }
        },
        confirmButton = {
            if (shown == null) {
                val nameOk = account != null || useDefault || (ACCOUNT_NAME_PATTERN.matches(name) && name != "default")
                TextButton(enabled = !busy && nameOk, onClick = { start(account ?: if (useDefault) "default" else name.trim()) }) {
                    Text(if (account != null && message != null) "Try again" else "Get a code")
                }
            }
        },
        dismissButton = { TextButton(onClick = ::cancel) { Text("Cancel") } },
    )
}

/** How often a sign-in in progress looks at the accounts itself, in case their push is missed. */
private const val CODEX_LOGIN_POLL_MS = 5_000L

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
private fun Choice(
    label: String,
    selected: Boolean,
    note: String? = null,
    warn: Boolean = false,
    noteError: Boolean = false,
    /** A second line under the label (an account's email): one line, cut short with "…" rather than wrapped. */
    detail: String? = null,
    onClick: () -> Unit,
) {
    // The label keeps most of the row: a long note wraps within its own share
    // instead of squeezing the label to a letter a line (or to nothing).
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val noteMax = maxWidth * NOTE_SHARE
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (selected) Palette.accentSoft else Palette.surface)
                .hoverFill(!selected)
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = if (Form.desktop) 5.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (selected) "✓" else "", style = Type.body.copy(color = Palette.accent), modifier = Modifier.width(22.dp))
            if (detail == null) {
                Text(label, style = Type.body.copy(color = if (warn) Palette.warn else Palette.text), modifier = Modifier.weight(1f))
            } else {
                Column(Modifier.weight(1f)) {
                    Text(label, style = Type.body.copy(color = if (warn) Palette.warn else Palette.text))
                    Text(detail, style = Type.small.copy(color = Palette.muted), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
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

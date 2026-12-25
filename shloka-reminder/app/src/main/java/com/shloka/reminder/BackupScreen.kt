package com.shloka.reminder

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val NEW_TOKEN_PAGE =
    "https://github.com/settings/personal-access-tokens/new?name=Shloka+Reminder&contents=write"

@Composable
fun BackupScreen(padding: PaddingValues) {
    val context = LocalContext.current
    val sync = remember { Sync.get(context) }
    val status by sync.status.collectAsStateWithLifecycle()
    var changing by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section("GitHub") {
            if (status.repo == null || changing) ConnectForm(
                sync, status.repo,
                onConnected = { changing = false },
                onCancel = if (changing) ({ changing = false }) else null,
            )
            else Connected(sync, status, onChange = { changing = true })
        }
        FileSection()
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Card(
    Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow),
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectForm(
    sync: Sync, currentRepo: String?, onConnected: () -> Unit, onCancel: (() -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    var repoText by rememberSaveable { mutableStateOf(currentRepo.orEmpty()) }
    var signIn by rememberSaveable { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val repo = GitHub.parseRepo(repoText)
    val ready = repo != null && job == null

    fun attempt(getToken: suspend () -> String) {
        error = null
        job = scope.launch {
            try {
                val token = getToken()
                withContext(Dispatchers.IO) { sync.connect(repo!!, token) }
                onConnected()
            } catch (e: SyncException) {
                error = e.message
            } finally {
                job = null
            }
        }
    }

    Text("Saves your shlokas and reminders to your own repository after every change.")
    OutlinedTextField(
        repoText, { repoText = it; error = null }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Repository") }, enabled = job == null,
        isError = repoText.isNotBlank() && repo == null,
        supportingText = {
            Text(
                if (repoText.isNotBlank() && repo == null) "Use a GitHub address, or owner/name"
                else "https://github.com/you/my-shlokas"
            )
        },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!signIn, { signIn = false; error = null }, { Text("Access token") }, enabled = job == null)
        FilterChip(signIn, { signIn = true; error = null }, { Text("GitHub sign-in") }, enabled = job == null)
    }
    val showError: @Composable () -> Unit = {
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    if (signIn) SignInPart(sync, ready, job != null, showError, ::attempt) { job?.cancel() }
    else TokenPart(ready, job != null, showError, ::attempt)
    if (onCancel != null) TextButton({ job?.cancel(); onCancel() }) { Text("Cancel") }
}

@Composable
private fun TokenPart(
    ready: Boolean, busy: Boolean, showError: @Composable () -> Unit, attempt: (suspend () -> String) -> Unit,
) {
    val context = LocalContext.current
    // Deliberately not saveable: the token must not end up in Android's saved screen state.
    var token by remember { mutableStateOf("") }
    OutlinedTextField(
        token, { token = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Token") }, enabled = !busy,
        supportingText = { Text("Kept encrypted on this phone") },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
    )
    showError()
    Button(
        { attempt { token.trim() } }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
        enabled = ready && token.isNotBlank(),
    ) { Text(if (busy) "Connecting…" else "Connect and back up") }

    Text("Where do I get a token?", style = MaterialTheme.typography.titleMedium)
    Text(
        "1. Open the token page and sign in to GitHub.\n" +
            "2. Choose how long the token should last.\n" +
            "3. Under Repository access, choose Only select repositories and pick this one.\n" +
            "4. Under Permissions, set Contents to Read and write.\n" +
            "5. Generate the token, copy it and paste it above."
    )
    OutlinedButton({ context.open(NEW_TOKEN_PAGE) }) { Text("Open token page") }
}

@Composable
private fun SignInPart(
    sync: Sync, ready: Boolean, busy: Boolean, showError: @Composable () -> Unit,
    attempt: (suspend () -> String) -> Unit, onStop: () -> Unit,
) {
    val context = LocalContext.current
    var clientId by rememberSaveable { mutableStateOf(sync.clientId) }
    var code by remember { mutableStateOf<DeviceLogin.Code?>(null) }
    OutlinedTextField(
        clientId, { clientId = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Client ID") }, enabled = !busy,
        supportingText = { Text("From your app's page on GitHub. Not the client secret.") },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
    )
    showError()
    val shown = code
    if (busy && shown != null) {
        Text("Enter this code on GitHub:")
        SelectionContainer {
            Text(shown.userCode, style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Monospace)
        }
        Button(
            {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("GitHub code", shown.userCode))
                context.open(shown.page)
            },
            Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text("Copy code and open GitHub") }
        Text("Approve it there, then come back. The backup starts by itself.")
        TextButton(onStop) { Text("Stop signing in") }
    } else Button(
        {
            val id = clientId.trim()
            attempt {
                try {
                    val login = DeviceLogin(id)
                    val new = withContext(Dispatchers.IO) { login.start() }
                    sync.clientId = id
                    code = new
                    login.await(new)
                } finally {
                    code = null
                }
            }
        },
        Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = ready && clientId.isNotBlank(),
    ) { Text(if (busy) "Connecting…" else "Sign in with GitHub") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Connected(sync: Sync, status: SyncStatus, onChange: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val warning = MaterialTheme.colorScheme.error

    Text(status.repo.orEmpty(), style = MaterialTheme.typography.titleMedium)
    Text(
        when {
            status.running -> "Backing up…"
            status.lastSync == 0L -> "Not backed up yet"
            else -> "Last backed up " + DateUtils.getRelativeTimeSpanString(
                status.lastSync, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
            )
        }
    )
    status.error?.let { Text(it, color = warning) }
    if (status.isPublic) Text("This repository is public, so anyone can read your notes. You can make it private in its settings on GitHub.", color = warning)
    status.tokenExpires?.let { date ->
        val soon = runCatching { LocalDate.parse(date) < LocalDate.now().plusDays(14) }.getOrDefault(false)
        Text(
            if (soon) "The token expires on $date. Create a new one to keep backing up." else "Token expires on $date",
            color = if (soon) warning else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Button(
        { scope.launch(Dispatchers.IO) { sync.run() } },
        Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !status.running,
    ) { Text("Back up now") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ context.open("https://github.com/${status.repo}") }) { Text("Open on GitHub") }
        TextButton(onChange) { Text("Change sign-in") }
        TextButton({ scope.launch(Dispatchers.IO) { sync.disconnect() } }) { Text("Disconnect") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun inBackground(work: () -> String) {
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    work()
                } catch (e: SyncException) {
                    e.message
                } catch (e: IOException) {
                    "That file could not be opened."
                } catch (e: SecurityException) {
                    "That file could not be opened."
                }
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) inBackground { saveTo(context, uri) }
    }
    val restore = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) inBackground { restoreFrom(context, uri) }
    }
    Section("File") {
        Text("Save a copy to this phone or Google Drive. Restoring adds what is missing and never deletes.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ save.launch("shlokas-${LocalDate.now()}.json") }) { Text("Save to file") }
            OutlinedButton({ restore.launch(arrayOf("*/*")) }) { Text("Restore from file") }
        }
    }
}

internal fun saveTo(context: Context, uri: Uri): String {
    val data = Store.get(context).data.value.forBackup()
    val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
    out.use { it.write(Store.encode(data, indent = 2).encodeToByteArray()) }
    return "Saved ${data.shlokas.size} shlokas."
}

internal fun restoreFrom(context: Context, uri: Uri): String {
    val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
    val file = decodeBackup(input.use { it.readBytes().decodeToString() }, "That file")
    val before = Store.get(context).data.value
    Sync.apply(context) { Merge.addMissing(it, file) }
    val after = Store.get(context).data.value
    return "Added ${after.shlokas.size - before.shlokas.size} shlokas and " +
        "${after.reminders.size - before.reminders.size} reminders."
}

private fun Context.open(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
}

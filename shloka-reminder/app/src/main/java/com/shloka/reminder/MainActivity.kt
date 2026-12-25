package com.shloka.reminder

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ShlokaTheme { App() } }
    }

    override fun onStart() {
        super.onStart()
        Sync.get(this).request()
    }
}

/** Screens are plain strings ("view:<id>") so they survive rotation. */
@Composable
fun App() {
    val context = LocalContext.current
    val store = remember { Store.get(context) }
    val data by store.data.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf("shlokas") }
    var screen by rememberSaveable { mutableStateOf("home") }
    val name = screen.substringBefore(':')
    val id = screen.substringAfter(':', "")
    val home = { screen = "home" }
    // Keeps the filter, search and scroll position while a shloka is open.
    val homeState = rememberSaveableStateHolder()
    val shloka = data.shlokas.find { it.id == id }

    BackHandler(screen != "home") { screen = if (name == "edit") "view:$id" else "home" }

    Surface(Modifier.fillMaxSize()) {
        when {
            name == "add" -> AddScreen(
                existing = data.shlokas,
                onBack = home,
                onType = { screen = "type" },
                onSave = { new ->
                    store.update { it.copy(shlokas = it.shlokas + new) }
                    // Start the list afresh, so a filter or search can't hide what was just added.
                    homeState.removeState("home")
                    home()
                },
            )
            name == "type" -> EditScreen(
                shloka = null, onBack = home,
                onSave = { new ->
                    store.update { it.copy(shlokas = it.shlokas + new) }
                    // Start the list afresh, so a filter or search can't hide what was just added.
                    homeState.removeState("home")
                    home()
                },
            )
            name == "view" && shloka != null -> ViewScreen(
                shloka = shloka, onBack = home,
                onEdit = { screen = "edit:$id" },
                onDelete = {
                    home()
                    store.update { d -> d.copy(shlokas = d.shlokas.filter { it.id != id }) }
                },
            )
            name == "edit" && shloka != null -> EditScreen(
                shloka = shloka, onBack = { screen = "view:$id" },
                onSave = { new ->
                    store.update { d -> d.copy(shlokas = d.shlokas.map { if (it.id == id) new else it }) }
                    screen = "view:$id"
                },
            )
            name == "reminder" -> ReminderScreen(
                reminder = data.reminders.find { it.id == id },
                shlokas = data.ordered, onBack = home,
                onSave = { new ->
                    store.update { d -> d.copy(reminders = d.reminders.filter { it.id != new.id } + new) }
                    Alarms.schedule(context, new)
                    home()
                },
                onDelete = { old ->
                    Alarms.cancel(context, old)
                    store.update { d -> d.copy(reminders = d.reminders.filter { it.id != old.id }) }
                    home()
                },
            )
            else -> homeState.SaveableStateProvider("home") {
                HomeScreen(
                    data = data, tab = tab, onTab = { tab = it }, open = { screen = it },
                    onSort = { sort -> store.update { it.copy(sort = sort) } },
                    onToggle = { reminder ->
                        store.update { d -> d.copy(reminders = d.reminders.map { if (it.id == reminder.id) reminder else it }) }
                        Alarms.schedule(context, reminder)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    data: AppData, tab: String, onTab: (String) -> Unit,
    open: (String) -> Unit, onSort: (Sort) -> Unit, onToggle: (Reminder) -> Unit,
) {
    val onShlokas = tab == "shlokas"
    val onBackup = tab == "backup"
    Scaffold(
        topBar = {
            TopAppBar(
                { Text(if (onShlokas) "My shlokas" else if (onBackup) "Backup" else "Reminders") },
                actions = { if (onShlokas) SortMenu(data.sort, onSort) },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    onShlokas, { onTab("shlokas") },
                    icon = { Icon(Icons.AutoMirrored.Filled.List, null) }, label = { Text("Shlokas") },
                )
                NavigationBarItem(
                    tab == "reminders", { onTab("reminders") },
                    icon = { Icon(Icons.Default.Notifications, null) }, label = { Text("Reminders") },
                )
                NavigationBarItem(
                    onBackup, { onTab("backup") },
                    icon = { Icon(painterResource(R.drawable.ic_cloud), null) }, label = { Text("Backup") },
                )
            }
        },
        floatingActionButton = {
            if (!onBackup) ExtendedFloatingActionButton(
                text = { Text(if (onShlokas) "Add shloka" else "Add reminder") },
                icon = { Icon(Icons.Default.Add, null) },
                onClick = { open(if (onShlokas) "add" else "reminder") },
            )
        },
    ) { padding ->
        if (onShlokas) ShlokaList(data.ordered, padding) { open("view:${it.id}") }
        else if (onBackup) BackupScreen(padding)
        else ReminderList(data, padding, onOpen = { open("reminder:${it.id}") }, onToggle = onToggle)
    }
}

/** Leaves room under a list for the floating button. */
fun listPadding(inner: PaddingValues) = PaddingValues(
    start = 16.dp, end = 16.dp,
    top = inner.calculateTopPadding() + 8.dp, bottom = inner.calculateBottomPadding() + 96.dp,
)

@Composable
private fun SortMenu(sort: Sort, onSort: (Sort) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("Sort") }
    DropdownMenu(open, { open = false }) {
        Sort.entries.forEach { option ->
            DropdownMenuItem(
                text = { Text(option.title) },
                onClick = { open = false; onSort(option) },
                leadingIcon = { if (option == sort) Icon(Icons.Default.Check, "Selected") },
            )
        }
    }
}

@Composable
private fun ShlokaList(all: List<Shloka>, padding: PaddingValues, onOpen: (Shloka) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf<Book?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val search = remember(all) { ShlokaSearch(all) }
    val found = remember(search, query) { search.find(query) }
    val books = all.groupBy { it.book }
    // "Other" is only offered while something is in it.
    val filter = chosen.takeIf { it != Book.OTHER || it in books }
    val shown = found.filter { filter == null || it.book == filter }.groupBy { it.book }
    BackHandler(query.isNotEmpty()) { query = "" }

    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("Search shlokas") }, singleLine = true, shape = CircleShape,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Default.Close, "Clear search") }
            },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        )
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = listPadding(PaddingValues(bottom = padding.calculateBottomPadding())),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "books") {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(filter == null, { chosen = null }, { Text("All") })
                    Book.entries.filter { it != Book.OTHER || it in books }.forEach { book ->
                        FilterChip(filter == book, { chosen = book }, { Text(book.title) })
                    }
                }
            }
            if (shown.isEmpty()) item(key = "empty") {
                Column {
                    Text(
                        when {
                            query.isNotBlank() && filter != null -> "Nothing found in ${filter.title}."
                            query.isNotBlank() -> "Nothing found. Try fewer words, or a reference like BG 2.12."
                            filter != null -> "No ${filter.title} shlokas yet."
                            else -> "No shlokas yet. Add one to get started."
                        }
                    )
                    if (query.isNotBlank() && filter != null && found.isNotEmpty()) {
                        TextButton({ chosen = null }) { Text("Search all books") }
                    }
                }
            }
            shown.forEach { (book, shlokas) ->
                item(key = book.name) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp).semantics(true) { heading() }) {
                        Text(book.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${shlokas.size}", style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(shlokas, key = { it.id }) { ShlokaCard(it) { onOpen(it) } }
            }
        }
    }
}

@Composable
private fun ShlokaCard(shloka: Shloka, onClick: () -> Unit) {
    Card(
        onClick, Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                shloka.reference, style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            val firstLine = shloka.sanskrit.ifEmpty { shloka.transliteration }.lineSequence().first()
            if (firstLine.isNotEmpty()) Text(
                firstLine, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = SanskritStyle.copy(
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize,
                    lineHeight = MaterialTheme.typography.headlineSmall.lineHeight,
                ),
            )
            if (shloka.translation.isNotEmpty()) Text(
                shloka.translation, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(
    title: String, onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    bottom: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                { Text(title) }, actions = { actions() },
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
            )
            bottom()
        }
    }
}

@Composable
fun SaveButton(text: String, enabled: Boolean, onClick: () -> Unit) = Button(
    onClick, Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp), enabled = enabled,
) { Text(text) }

@Composable
fun NoteBlock(note: String) = Surface(
    Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.secondaryContainer,
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("My note", style = MaterialTheme.typography.labelLarge)
        Text(note, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ViewScreen(shloka: Shloka, onBack: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    var confirming by remember { mutableStateOf(false) }
    SubScreen(shloka.reference, onBack, actions = {
        IconButton(onEdit) { Icon(Icons.Default.Edit, "Edit") }
        IconButton({ confirming = true }) { Icon(Icons.Default.Delete, "Delete") }
    }) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if (shloka.sanskrit.isNotEmpty()) Text(shloka.sanskrit, style = SanskritStyle)
                if (shloka.transliteration.isNotEmpty()) Text(
                    shloka.transliteration, style = TransliterationStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (shloka.translation.isNotEmpty()) Text(shloka.translation, style = TranslationStyle)
                if (shloka.note.isNotEmpty()) NoteBlock(shloka.note)
            }
        }
        if (shloka.link.isNotEmpty()) OutlinedButton({
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, shloka.link.toUri())) }
        }) { Text("Open in Vedabase") }
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text("Delete ${shloka.reference}?") },
        text = { Text("It will be removed from your collection and your reminders.") },
        confirmButton = { TextButton(onDelete) { Text("Delete") } },
        dismissButton = { TextButton({ confirming = false }) { Text("Keep") } },
    )
}

@Composable
private fun AddScreen(
    existing: List<Shloka>, onBack: () -> Unit, onType: () -> Unit, onSave: (List<Shloka>) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    // One entry for each paragraph moved to the note, holding the key of its shloka.
    var moved by rememberSaveable { mutableStateOf(listOf<String>()) }
    val found = remember(text, moved) {
        ShlokaParser.parse(text).distinctBy { it.key }.map { parsed ->
            (1..moved.count { it == parsed.key }).fold(parsed) { it, _ -> it.moveLastParagraphToNote() }
        }
    }
    val known = remember(existing) { existing.map { it.key }.toSet() }
    val (old, new) = found.partition { it.key in known }

    SubScreen("Add shlokas", onBack, bottom = {
        SaveButton(
            if (new.size > 1) "Save ${new.size} shlokas" else "Save shloka", new.isNotEmpty(),
        ) { onSave(new) }
    }) {
        Text("Paste one shloka or many. Start each with its reference, like BG 2.12. Write Note: before your own thoughts.")
        OutlinedTextField(
            text, { text = it; moved = emptyList() }, Modifier.fillMaxWidth().heightIn(min = 160.dp),
            label = { Text("Shloka text") }, maxLines = 12,
        )
        if (text.isBlank()) TextButton(onType) { Text("Fill in the parts one by one instead") }
        else if (found.isEmpty()) Text(
            "No shloka found yet. Put the reference, like BG 2.12, on its own line above the verse.",
            color = MaterialTheme.colorScheme.error,
        )
        if (old.isNotEmpty()) Text(
            "Already saved, will be skipped: " + old.joinToString { it.reference },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        new.forEach { shloka ->
            Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(8.dp)) {
                    Text(
                        shloka.reference, style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Part("Book", shloka.book.title)
                    Part("Sanskrit", shloka.sanskrit)
                    Part("Transliteration", shloka.transliteration)
                    Part("Translation", shloka.translation, maxLines = Int.MAX_VALUE)
                    if ("\n\n" in shloka.translation) TextButton({ moved = moved + shloka.key }) {
                        Text("Move last paragraph to my note")
                    }
                    if (shloka.note.isNotEmpty()) Part("My note", shloka.note, maxLines = Int.MAX_VALUE)
                    if (shloka.key in moved) TextButton({ moved = moved - shloka.key }) {
                        Text("Move back to translation")
                    }
                }
            }
        }
    }
}

@Composable
private fun Part(label: String, text: String, maxLines: Int = 4) = Column {
    Text(
        label, style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(text.ifEmpty { "Not found" }, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun EditScreen(shloka: Shloka?, onBack: () -> Unit, onSave: (Shloka) -> Unit) {
    var reference by rememberSaveable { mutableStateOf(shloka?.reference.orEmpty()) }
    var sanskrit by rememberSaveable { mutableStateOf(shloka?.sanskrit.orEmpty()) }
    var transliteration by rememberSaveable { mutableStateOf(shloka?.transliteration.orEmpty()) }
    var translation by rememberSaveable { mutableStateOf(shloka?.translation.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(shloka?.note.orEmpty()) }
    var link by rememberSaveable { mutableStateOf(shloka?.link.orEmpty()) }
    val complete = reference.isNotBlank() &&
        (sanskrit.isNotBlank() || transliteration.isNotBlank() || translation.isNotBlank())

    SubScreen(if (shloka == null) "New shloka" else "Edit shloka", onBack, bottom = {
        SaveButton("Save shloka", complete) {
            onSave(
                (shloka ?: Shloka("")).copy(
                    reference = reference.trim(), sanskrit = sanskrit.trim(),
                    transliteration = transliteration.trim(), translation = translation.trim(),
                    note = note.trim(), link = link.trim(),
                )
            )
        }
    }) {
        val wide = Modifier.fillMaxWidth()
        OutlinedTextField(reference, { reference = it }, wide, label = { Text("Reference, like BG 2.12") }, singleLine = true)
        OutlinedTextField(sanskrit, { sanskrit = it }, wide, label = { Text("Sanskrit") }, minLines = 2)
        OutlinedTextField(transliteration, { transliteration = it }, wide, label = { Text("Transliteration") }, minLines = 2)
        OutlinedTextField(translation, { translation = it }, wide, label = { Text("Translation") }, minLines = 3)
        OutlinedTextField(note, { note = it }, wide, label = { Text("My note (optional)") }, minLines = 2)
        OutlinedTextField(link, { link = it }, wide, label = { Text("Vedabase link (optional)") }, singleLine = true)
    }
}

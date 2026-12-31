package io.openworkspace.android.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.openworkspace.android.WorkspaceModel
import io.openworkspace.android.data.Area
import io.openworkspace.android.personal.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val personalTabs = listOf(Area.Home, Area.Tasks, Area.Calendar, Area.Drive)
private val fieldShape = RoundedCornerShape(17.dp)

@Composable private fun Status(p: PersonalModel) {
    if (p.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    p.info?.let { line ->
        Text(line, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(vertical = 6.dp),
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable private fun ConfirmPersonal(title: String, body: String, action: String, cancel: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, title = { Text(title) }, text = { Text(body, maxLines = 4) },
        confirmButton = { TextButton(onClick = confirm) { Text(action) } },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } })
}

@Composable internal fun PersonalScreen(p: PersonalModel, team: WorkspaceModel) {
    var studio by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<CloudFile?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null && p.signedIn) p.upload(uri)
    }
    val save = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { p.save(it) }
    fun pickerFail() { p.info = "No file picker is available." }
    BackHandler(studio || account || !p.signedIn || p.section != Area.Home) {
        when {
            studio -> studio = false
            account -> account = false
            !p.signedIn -> p.close()
            else -> p.navigate(Area.Home)
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        when {
            studio -> StyleStudio(team, personalTabs) { studio = false }
            !p.signedIn -> PersonalLogin(p) { studio = true }
            p.draft != null -> PersonalEditor(p, requireNotNull(p.draft))
            account -> Column(Modifier.widthIn(max = 570.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Tool("Back") { account = false }
                Text("Personal settings", style = MaterialTheme.typography.headlineLarge)
                Panel(Modifier.fillMaxWidth()) {
                    Text("Your project", style = MaterialTheme.typography.titleMedium)
                    Text(p.address.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                    Action("Style Studio") { studio = true }
                    TextButton(onClick = { confirmLogout = true }, enabled = !p.busy) { Text("Sign out") }
                }
                Status(p)
            }
            else -> DockHost(true, personalTabs, p.section, { if (it != p.section) p.navigate(it) }) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    PersonalList(p, settings = { account = true },
                        upload = { runCatching { pick.launch(arrayOf("*/*")) }.onFailure { pickerFail() } },
                        download = {
                            p.download = it
                            runCatching { save.launch(it.name) }.onFailure { p.download = null; pickerFail() }
                        }, delete = { remove = it })
                }
            }
        }
    }
    remove?.let { file ->
        ConfirmPersonal("Delete this file?", file.name, "Delete", { remove = null }) {
            remove = null
            p.delete(file)
        }
    }
    if (confirmLogout) ConfirmPersonal("Sign out?", "The saved project stays on this device.", "Sign out", { confirmLogout = false }) {
        confirmLogout = false
        account = false
        p.logout()
    }
}

@Composable private fun PersonalLogin(p: PersonalModel, style: () -> Unit) {
    val picker = rememberLauncherForActivityResult(OpenDocument()) { it?.let(p::connect) }
    val keyboard = LocalSoftwareKeyboardController.current
    var email by remember(p.address) { mutableStateOf("") }
    var password by remember(p.address) { mutableStateOf("") }
    var byCode by remember(p.address) { mutableStateOf(true) }
    val ready = !p.busy && email.contains('@') && if (byCode) {
        password.trim().let { it.matches(Regex("[0-9]{6,10}")) || it.startsWith("https://") }
    } else password.isNotEmpty()
    fun submit() {
        if (!ready) return
        keyboard?.hide()
        p.login(email, password, byCode)
        password = ""
    }
    Column(Modifier.widthIn(max = 560.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Tool("Back", "Team sign-in", p::close)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = style) { Text("Style Studio") }
        }
        Mark()
        Text("Personal space", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
        Text("Keep your notes, tasks and files in your own Supabase project.", style = MaterialTheme.typography.bodyLarge)
        Panel(Modifier.fillMaxWidth(), 20) {
            if (p.address == null) {
                Text("Connect a project", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text("Choose your private project file, then sign in with the account you created in Supabase Auth.",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(18.dp))
                Action("Choose project file", !p.busy) {
                    runCatching { picker.launch(arrayOf("*/*")) }.onFailure { p.info = "No file picker is available." }
                }
                if (p.info != null) TextButton(onClick = p::forget, enabled = !p.busy) { Text("Clear saved connection") }
            } else {
                Text("Check your project before signing in", style = MaterialTheme.typography.titleSmall)
                Text(p.address.orEmpty(), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(email, { email = it.take(254) }, Modifier.fillMaxWidth(), label = { Text("Email") },
                    shape = fieldShape, enabled = !p.busy, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
                if (byCode) {
                    TextButton(onClick = { keyboard?.hide(); password = ""; p.requestCode(email) }, enabled = !p.busy && email.contains('@')) {
                        Text("Send sign-in email")
                    }
                    Text("Enter the code or press and hold the button in your email. Copy its link without opening it, then paste it below.",
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(password, { password = it.take(if (byCode) 4097 else 512) }, Modifier.fillMaxWidth(), label = { Text(if (byCode) "Email code or link" else "Password") },
                    shape = fieldShape, enabled = !p.busy, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }))
                Spacer(Modifier.height(16.dp))
                Action("Sign in", ready, ::submit)
                TextButton(onClick = { byCode = !byCode; password = ""; p.info = null }, enabled = !p.busy) {
                    Text(if (byCode) "Use password" else "Use email code or link")
                }
                TextButton(onClick = p::forget, enabled = !p.busy) { Text("Forget project") }
            }
        }
        Status(p)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Glyph("Lock", Modifier.size(16.dp))
            Text("The app never saves your password.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable private fun PersonalList(p: PersonalModel, settings: () -> Unit, upload: () -> Unit,
    download: (CloudFile) -> Unit, delete: (CloudFile) -> Unit) {
    val area = p.section
    val drive = area == Area.Drive
    val today = LocalDate.now()
    val keyboard = LocalSoftwareKeyboardController.current
    val state = remember(area, p.page, p.query, p.notes, p.starred) { LazyListState() }
    var term by remember(area, p.query) { mutableStateOf(p.query) }
    val count = if (drive) p.files.size else p.entries.size
    val title = when (area) {
        Area.Home -> "My space"
        Area.Calendar -> "Upcoming"
        Area.Drive -> "My files"
        else -> "Tasks"
    }
    LazyColumn(Modifier.widthIn(max = 680.dp).fillMaxSize(), state = state,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = DockSpace.current + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(today.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())).uppercase(Locale.getDefault()),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontFamily = Mono, letterSpacing = 1.sp)
                Tool("Refresh") { p.refresh() }
                Tool("Settings", "Personal settings") { if (!p.busy) settings() }
            }
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(14.dp))
            if (drive) {
                Action("Upload a file", !p.busy, upload)
                Spacer(Modifier.height(8.dp))
                Text("Private files up to 10 MiB each", style = MaterialTheme.typography.bodySmall)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (area == Area.Home) Box(Modifier.weight(1f)) {
                        Action("New note", !p.busy) { p.info = null; p.draft = Entry() }
                    }
                    OutlinedButton(enabled = !p.busy, modifier = Modifier.weight(1f).heightIn(min = 52.dp), onClick = {
                        p.info = null
                        p.draft = Entry(task = true, due = if (area == Area.Calendar) today.toString() else "")
                    }) { Text("New task") }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(term, { term = it.take(90) }, Modifier.fillMaxWidth(), singleLine = true,
                    shape = fieldShape, label = { Text(if (area == Area.Home) "Search notes and tasks" else "Search tasks") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); p.filter(term) }),
                    trailingIcon = { Tool("Search") { keyboard?.hide(); p.filter(term) } })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (area == Area.Home) FilterChip(p.notes, { p.filter(onlyNotes = !p.notes) }, { Text("Notes") }, enabled = !p.busy)
                    FilterChip(p.starred, { p.filter(onlyStars = !p.starred) }, { Text("Starred") }, enabled = !p.busy)
                    if (term.isNotEmpty() || p.query.isNotEmpty()) TextButton(onClick = { term = ""; p.filter("") }, enabled = !p.busy) { Text("Clear") }
                }
            }
            Status(p)
        }
        if (p.loaded && count == 0) item {
            Panel(Modifier.fillMaxWidth()) {
                Text(when {
                    p.page > 0 || p.query.isNotEmpty() || p.notes || p.starred -> "Nothing matches this view."
                    drive -> "Upload a file to see it here."
                    area == Area.Calendar -> "No open tasks with a due date."
                    area == Area.Tasks -> "Add your first task."
                    else -> "Write your first note or add a task."
                }, style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (drive) items(p.files.take(PAGE), key = { it.key }) { file ->
            Panel(Modifier.fillMaxWidth()) {
                Text(file.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current, file.bytes),
                    style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({ download(file) }, enabled = !p.busy) { Text("Save a copy") }
                    TextButton({ delete(file) }, enabled = !p.busy) { Text("Delete") }
                }
            }
        } else items(p.entries.take(PAGE), key = { it.id.toString() }) { item ->
            Panel(Modifier.fillMaxWidth(), 16, { if (!p.busy) { p.info = null; p.draft = item } }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val label = when {
                            !item.task -> "NOTE"
                            item.done -> "COMPLETED"
                            item.due.isEmpty() -> "TASK"
                            item.due == today.toString() -> "DUE TODAY"
                            item.due < today.toString() -> "OVERDUE   " + item.due
                            else -> "DUE   " + item.due
                        }
                        Text((if (item.starred) "★  " else "") + label, style = MaterialTheme.typography.labelSmall,
                            fontFamily = Mono, letterSpacing = 1.sp)
                        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (item.body.isNotBlank()) Text(item.body, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (item.task) Checkbox(item.done, { p.update(item.copy(done = it)) },
                        modifier = Modifier.semantics { contentDescription = "Complete " + item.title }, enabled = !p.busy)
                }
            }
        }
        if (p.page > 0 || count > PAGE) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ p.refresh(p.page - 1) }, enabled = p.page > 0 && !p.busy) { Text("Previous") }
                TextButton({ p.refresh(p.page + 1) }, enabled = count > PAGE && !p.busy) { Text("Next") }
            }
        }
    }
}

@Composable private fun PersonalEditor(p: PersonalModel, item: Entry) {
    var confirm by remember { mutableStateOf("") }
    val original = remember(item.id) { item }
    fun close() {
        if (!p.busy) {
            if (original == item) p.draft = null else confirm = "Discard"
        }
    }
    BackHandler { close() }
    Column(Modifier.widthIn(max = 680.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tool("Back", "Close editor", ::close)
            Text(if (item.task) "Task" else "Note", style = MaterialTheme.typography.headlineMedium)
        }
        OutlinedTextField(item.title, { p.draft = item.copy(title = it.take(180)) }, Modifier.fillMaxWidth(),
            label = { Text("Title") }, enabled = !p.busy, singleLine = true, shape = fieldShape)
        OutlinedTextField(item.body, { p.draft = item.copy(body = it.take(32000)) }, Modifier.fillMaxWidth(),
            label = { Text(if (item.task) "Details" else "Write a note") }, enabled = !p.busy, minLines = 5, maxLines = 15, shape = fieldShape)
        if (item.task) OutlinedTextField(item.due, { p.draft = item.copy(due = it.take(10)) }, Modifier.fillMaxWidth(),
            label = { Text("Due date (YYYY-MM-DD)") }, enabled = !p.busy, singleLine = true, shape = fieldShape,
            isError = !item.dateValid)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(item.starred, { p.draft = item.copy(starred = !item.starred) }, { Text("Starred") }, enabled = !p.busy)
            if (item.task) FilterChip(item.done, { p.draft = item.copy(done = !item.done) }, { Text("Completed") }, enabled = !p.busy)
        }
        Status(p)
        Action("Save", item.valid && !p.busy) { p.update(item) }
        if (item.revision > 0) TextButton(onClick = { confirm = "Delete" }, enabled = !p.busy) { Text("Delete") }
    }
    if (confirm.isNotEmpty()) ConfirmPersonal("$confirm this " + (if (item.task) "task?" else "note?"),
        if (confirm == "Delete") "This permanently removes the saved item." else "Your unsaved changes will be lost.",
        confirm, { confirm = "" }) {
        if (confirm == "Delete") p.update(item, true) else p.draft = null
        confirm = ""
    }
}

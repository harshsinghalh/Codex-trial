package io.openworkspace.android.ui

import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.openworkspace.android.*
import io.openworkspace.android.data.*
import io.openworkspace.android.editor.Editor
import io.openworkspace.android.live.Push

@Composable fun Root(m: WorkspaceModel, personal: io.openworkspace.android.personal.PersonalModel) {
    val context = LocalContext.current
    val view = LocalView.current
    var studio by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val look = activeLook(m.look)
    val light = look.sky == Sky.Light
    LaunchedEffect(m.page.area) { if (m.page.area != Area.Settings) studio = false }
    SideEffect {
        val window = (context as? android.app.Activity)?.window
        if (window != null) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = light
            controller.isAppearanceLightNavigationBars = light
        }
    }
    val browser = m.browser
    LaunchedEffect(browser) {
        if (browser != null) {
            m.browser = null
            try {
                CustomTabsIntent.Builder().build().launchUrl(context, browser.toUri())
            } catch (_: Exception) {
                m.waiting = false
                m.warning = "Install a browser to sign in."
            }
        }
    }
    val transfer = m.app.transfers
    val completed by transfer.finished.collectAsStateWithLifecycle()
    LaunchedEffect(completed) {
        if (completed > 0 && m.profile != null) {
            m.notice = "Upload complete."
            m.refresh(true)
        }
    }
    val choose = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null && m.profile != null)m.upload(uri) }
    val save = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { m.save(it) }
    val position = remember(m.page) { LazyListState() }
    val privateMode = personal.open && m.repo == null && !m.waiting
    val scene = if (privateMode) !look.homeOnly || personal.section == Area.Home else m.editor == null && !studio && (m.page.area == Area.Home || !look.homeOnly)
    WorkspaceTheme(look, scene) {
        val editor = m.editor
        if (privateMode) {
            PersonalScreen(personal, m)
        } else if (editor != null) {
            Editor(editor, m::close)
        } else if (studio && m.page.area == Area.Settings) {
            BackHandler { studio = false }
            StyleStudio(m) { studio = false }
        } else {
            BackHandler(m.canGoBack || m.waiting || m.checked != null && m.profile == null) {
                when {
                    m.busy -> Unit
                    m.canGoBack -> m.back()
                    m.waiting -> m.cancelAuth()
                    m.repo != null -> m.confirmLogout = true
                    else -> m.checked = null
                }
            }
            val showingPanel = m.selected != null || m.prompt != null || m.confirmLogout
            BackHandler(showingPanel) { m.dismissPanel() }
            if (!showingPanel) BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth >= 700.dp && m.profile != null
                Row(Modifier.fillMaxSize()) {
                    val tabs = look.destinations(m.profile?.apps.orEmpty())
                    val current = when (m.page.area) {
                        Area.TaskLists -> Area.Tasks
                        Area.Messages -> Area.Chat
                        Area.Letters, Area.Thread -> Area.Mail
                        Area.Access, Area.Directory, Area.Drives, Area.Versions, Area.Linked -> Area.Drive
                        else -> m.page.area
                    }
                    val navigate: (Area) -> Unit = { m.go(Page(it), true) }
                    if (wide) Rail(tabs, current, navigate)
                    Box(Modifier.weight(1f)) {
                        DockHost(m.profile != null && !wide, tabs, current, navigate) {
                            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                                Header(m)
                                Box(Modifier.weight(1f).widthIn(max = if (wide)850.dp else 570.dp).fillMaxWidth()) {
                                    when {
                                        m.page.area == Area.Settings -> Settings(m) { studio = true }
                                        m.profile == null -> Connect(m, personal::show)
                                        else -> Content(m, wide, position) {
                                            runCatching { choose.launch(arrayOf("*/*")) }.onFailure { m.warning = "No file picker is available." }
                                        }
                                    }
                                    if (m.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }
            m.selected?.let { row ->
                Details(m, row) {
                    m.selected = null
                    m.download = row
                    runCatching { save.launch(row.title.substringAfterLast('/')) }.onFailure {
                        m.download = null
                        m.warning = "No file picker is available."
                    }
                }
            }
            m.prompt?.let { EditDialog(m, it) }
            if (m.confirmLogout) {
                WorkspacePanel(
                    onDismissRequest = m::dismissPanel,
                    title = { Text("Remove workspace?") },
                    text = { Text("This signs you out, cancels any pending upload and removes access on this device. Server files stay in place.") },
                    confirmButton = { TextButton(enabled = !m.busy, onClick = m::logout) { Text("Remove and sign out") } },
                    dismissButton = { TextButton(onClick = m::dismissPanel) { Text("Keep workspace") } }
                )
            }
        }
    }
}

@Composable private fun Header(m: WorkspaceModel) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (m.canGoBack)6.dp else 22.dp, end = 10.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (m.canGoBack)Tool("Back", "Go back", m::back)
        Column(Modifier.weight(1f)) {
            Text(m.profile?.name ?: "Open Workspace", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (m.profile != null)Text(m.status, style = MaterialTheme.typography.bodySmall)
        }
        if (m.page.area != Area.Settings) {
            if (m.profile == null) {
                val dark = LocalLook.current.sky != Sky.Light
                Tool(if (dark)"Light" else "Night", "Toggle dark theme") { m.appearance(m.look.copy(sky = if (dark)Sky.Light else Sky.Black, follow = false)) }
            } else {
                if (m.page.area != Area.Apps)Tool("Refresh") { m.refresh() }
                if (Op.Notices in m.ops)Tool("Inbox", "Notifications") { m.go(Page(Area.Inbox)) }
            }
            Tool("Settings") { m.go(Page(Area.Settings)) }
        }
    }
}

@Composable private fun Feedback(m: WorkspaceModel) {
    val line = m.warning ?: m.notice ?: return
    Panel(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, 14) {
        Text(line, color = if (m.warning != null)MaterialTheme.colorScheme.error else LocalContentColor.current, style = MaterialTheme.typography.bodyMedium)
        if (m.warning != null && m.profile != null && m.page.area != Area.Settings)TextButton(onClick = { m.refresh() }) { Text("Refresh") }
    }
}

@Composable private fun Connect(m: WorkspaceModel, personal: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    if (m.repo != null && m.busy) {
        Column(Modifier.fillMaxWidth().padding(26.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Mark()
            Text("Opening workspace…", style = MaterialTheme.typography.headlineLarge)
            Text(m.address)
        }
        return
    }
    val title = when {
        m.broken -> "Local access unavailable"
        m.waiting -> "Finish signing in"
        m.repo != null -> "Open your workspace"
        m.checked != null -> "Workspace found"
        else -> "Connect to your\nworkspace"
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 22.dp)) {
        val compact = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (!compact)Mark()
        Spacer(Modifier.height(22.dp))
        Text(title, style = MaterialTheme.typography.headlineLarge.copy(fontSize = if (compact)30.sp else 39.sp, lineHeight = if (compact)36.sp else 44.sp), modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(14.dp))
        Text(
            when {
                m.broken -> "Remove the local sign-in record, then reconnect."
                m.waiting -> "Return here after you approve access in your browser."
                m.repo != null -> "Check your connection and retry, or remove this workspace."
                m.checked != null -> "Make sure this address belongs to your team before signing in."
                else -> "Enter the address your team uses to open Open Workspace in a browser."
            },
            style = MaterialTheme.typography.bodyMedium
        )
        if (m.checked == null && m.repo == null && !m.waiting && !m.broken) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(personal, Modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = !m.busy) {
                Glyph("Lock", Modifier.size(18.dp))
                Spacer(Modifier.width(9.dp))
                Text("Open personal space")
            }
        }
        Spacer(Modifier.height(18.dp))
        Panel(Modifier.fillMaxWidth(), 20) {
            when {
                m.broken -> Action("Remove local access") { m.confirmLogout = true }
                m.waiting -> Action("Cancel sign-in", !m.busy) { m.cancelAuth() }
                else -> {
                    if (m.checked == null) {
                        Text("Workspace address", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            m.address, {
                                m.address = it.take(512)
                                m.warning = null
                            },
                            Modifier.fillMaxWidth().semantics { contentDescription = "Workspace address" }, singleLine = true, enabled = !m.busy, shape = RoundedCornerShape(15.dp),
                            leadingIcon = { Glyph("Server", Modifier.size(20.dp)) }, placeholder = { Text("https://team.example.com", style = MaterialTheme.typography.bodyMedium) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                            keyboardActions = KeyboardActions(onDone = {
                                keyboard?.hide()
                                m.connect()
                            })
                        )
                    } else {
                        Text(m.address, fontFamily = if (m.look.system)FontFamily.Default else Mono, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(7.dp))
                    Action(
                        if (m.repo != null) {
                            "Retry"
                        } else if (m.checked != null) {
                            "Sign in with browser"
                        } else {
                            "Check workspace"
                        },
                        !m.busy
                    ) {
                        keyboard?.hide()
                        m.connect()
                    }
                    if (m.checked != null) {
                        TextButton(onClick = { if (m.repo != null)m.confirmLogout = true else m.checked = null }, enabled = !m.busy) {
                            Text(if (m.repo != null)"Remove workspace" else "Use another address")
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Feedback(m)
        Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph("Lock", Modifier.size(16.dp))
            Text("You’ll sign in through your browser.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable private fun Settings(m: WorkspaceModel, customize: () -> Unit) {
    val look = m.look
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineLarge)
        Panel(Modifier.fillMaxWidth(), pad = 14, onTap = customize) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Style studio", style = MaterialTheme.typography.titleMedium)
                    Text("Color, navigation and effects", style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy((-5).dp)) {
                    listOf(Accent.Sakura, Accent.Ocean, Accent.Citron).forEach {
                        Box(Modifier.size(18.dp).background(Color(it.rgb or 0xff000000.toInt()), CircleShape).border(1.dp, Color.White, CircleShape))
                    }
                }
                Glyph("Next", Modifier.size(22.dp))
            }
        }
        Feedback(m)
        if (m.repo != null) {
            Panel(Modifier.fillMaxWidth()) {
                Text(m.profile?.name ?: "Workspace", style = MaterialTheme.typography.titleMedium)
                Text(m.address, style = MaterialTheme.typography.bodyMedium)
                m.profile?.role?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                TextButton(onClick = { m.confirmLogout = true }) { Text("Sign out or switch workspace") }
            }
        }
        if (m.profile != null && m.ops.containsAll(listOf(Op.RegisterDevice, Op.UnregisterDevice))) {
            Panel(Modifier.fillMaxWidth()) {
                Text("Notifications", style = MaterialTheme.typography.titleMedium)
                if (!Push.configured(m.app)) {
                    Text("In-app notifications only. Push requires Firebase configuration for this build.")
                } else {
                    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
                        if (granted)m.togglePush(true) else m.warning = "Permission declined. Notifications remain in your inbox."
                    }
                    Text("Your workspace controls background previews. Use Android settings to hide sensitive content.")
                    SwitchRow("Push notifications", m.pushEnabled) { on ->
                        if (on && android.os.Build.VERSION.SDK_INT >= 33) {
                            permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            m.togglePush(on)
                        }
                    }
                }
            }
        }
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        Panel(Modifier.fillMaxWidth(), 12) {
            Sky.entries.forEach { sky ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { m.appearance(look.copy(sky = sky, follow = false)) }.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        Modifier.size(29.dp).background(listOf(Color(0xffbddbff), Color(0xff423577), Color.Black)[sky.ordinal], CircleShape)
                            .border(1.dp, Color.White.copy(alpha = .7f), CircleShape)
                    )
                    Text(sky.title, Modifier.weight(1f))
                    RadioButton(selected = !look.follow && look.sky == sky, onClick = { m.appearance(look.copy(sky = sky, follow = false)) })
                }
            }
            HorizontalDivider()
            SwitchRow("Use device theme", look.follow) { m.appearance(look.copy(follow = it)) }
            SwitchRow("Reduce transparency", look.solid) { m.appearance(look.copy(solid = it)) }
            SwitchRow("Higher contrast", look.contrast) { m.appearance(look.copy(contrast = it)) }
            SwitchRow("System font", look.system) { m.appearance(look.copy(system = it)) }
        }
        Text("Button motion", style = MaterialTheme.typography.titleMedium)
        Panel(Modifier.fillMaxWidth()) {
            Motion.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { mode ->
                        FilterChip(
                            selected = look.motion == mode,
                            onClick = { m.appearance(look.copy(motion = mode)) },
                            label = { Text(mode.name) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }
        Text(
            "Open Workspace  ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (look.system)FontFamily.Default else Mono
        )
        Spacer(Modifier.height(DockSpace.current))
    }
}

@Composable internal fun SwitchRow(name: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, change, Modifier.semantics { contentDescription = name })
    }
}

@Composable private fun Rail(tabs: List<Area>, current: Area, navigate: (Area) -> Unit) {
    val style = LocalLook.current
    val surface = MaterialTheme.colorScheme.surface.copy(alpha = if (style.dock == Dock.Solid) 1f else .82f)
    NavigationRail(containerColor = surface, modifier = Modifier.verticalScroll(rememberScrollState())) {
        tabs.forEach { area ->
            NavigationRailItem(
                selected = area == current || current !in tabs && area == Area.Apps,
                onClick = { navigate(area) },
                icon = { Glyph(area.name, Modifier.semantics { contentDescription = area.title }) },
                label = if (style.labels) { { Text(area.title, Modifier.widthIn(max = 96.dp), maxLines = 2, overflow = TextOverflow.Ellipsis) } } else null
            )
        }
    }
}

@Composable private fun Content(m: WorkspaceModel, wide: Boolean, list: LazyListState, pick: () -> Unit) {
    val p = m.page
    val area = p.area
    val ops = m.ops
    val transfer = m.app.transfers
    val upload by transfer.ready.collectAsStateWithLifecycle()
    val progress by transfer.label.collectAsStateWithLifecycle()
    val choices = m.profile?.apps.orEmpty()
    val home = area == Area.Home
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(18.dp,18.dp,18.dp,18.dp + DockSpace.current), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(if (home)"Your workspace" else p.name, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() }) }
        item { Feedback(m) }
        if (upload) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text(progress)
                    Row {
                        TextButton({ m.transfer(false) }, enabled = !m.busy) { Text("Resume") }
                        TextButton({ m.transfer(true) }, enabled = !m.busy) { Text("Cancel") }
                    }
                }
            }
        }
        if (home || area == Area.Apps) {
            val apps = if (home)choices.filter { it in listOf(Area.Drive, Area.Tasks, Area.Chat, Area.Search) } else choices
            if (apps.isEmpty() && !home)item { Text("No supported modules are enabled for your account.") }
            val columns = if (wide)3 else 2
            items(apps.chunked(columns)) { group ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    group.forEach { a ->
                        Panel(Modifier.weight(1f).fillMaxHeight(), 14, { m.go(Page(a)) }) {
                            Badge(a.name, a.ordinal)
                            Text(a.title, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (home && Op.Files in ops)item { Text("Recent files", style = MaterialTheme.typography.titleMedium) }
        }
        if (m.status == "Reconnecting" && m.data.items.isNotEmpty())item { Text("Reconnecting. These results may be out of date.") }
        if (area == Area.Drive) item { DriveChoices(m) }
        val create = creation(area, p.id)
        if (create != null && create.op in ops)item { Action(create.title, !m.busy) { m.action(create) } }
        if ((area == Area.Messages && p.extra == null && Op.FindMessages in ops) || area in listOf(Area.Drive, Area.Search, Area.People, Area.Letters, Area.Directory)) {
            item {
                var q by remember(p) { mutableStateOf(p.query) }
                val keyboard = LocalSoftwareKeyboardController.current
                fun search() {
                    keyboard?.hide()
                    m.go(p.copy(query = q.trim()))
                }
                OutlinedTextField(
                    q, { q = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = {
                        Text(
                            when (area) {
                                Area.Drive -> "Search all files"
                                Area.Directory -> "Find a person"
                                else -> "Search"
                            }
                        )
                    }, trailingIcon = { Tool("Search") { search() } }, shape = RoundedCornerShape(18.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() })
                )
            }
        }
        if (area == Area.Drive && p.filter == FileFilter.All && p.query.isBlank() && (p.id == null || p.writable)) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (Op.Folder in ops)OutlinedButton(onClick = { m.action(Prompt(Op.Folder, "New folder", p.id)) }) { Text("New folder") }
                    if (Op.CreateDoc in ops)OutlinedButton(onClick = { m.action(Prompt(Op.CreateDoc, "New document", p.id, "doc")) }) { Text("Create") }
                    if (ops.containsAll(listOf(Op.Upload, Op.UploadStatus, Op.CancelUpload)))OutlinedButton(onClick = pick, enabled = !upload && !m.busy) { Text("Upload") }
                }
            }
        }
        if (area == Area.TaskLists && Op.CreateList in ops) item {
            Action("Create list", !m.busy) { m.action(Prompt(Op.CreateList, "New task list")) }
        }
        if (area == Area.Tasks) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (Op.TaskLists in ops) OutlinedButton({ m.go(Page(Area.TaskLists)) }) { Text("Lists") }
                    TaskView.entries.forEach { filter ->
                        FilterChip(selected = filter == p.taskView,
                            onClick = { m.go(p.copy(taskView = filter)) },
                            label = { Text(filter.label) }, enabled = !m.busy)
                    }
                }
            }
            if (Op.AddTask in ops && (p.id == null || p.writable)) item {
                Action("Add task", !m.busy) { m.action(Prompt(Op.AddTask, "Add task", p.id)) }
            }
        }
        if (area == Area.Messages && p.writable && Op.Send in ops)item { Action("Write a message", !m.busy) { m.action(Prompt(Op.Send, if (p.extra == null)"New message" else "Reply in thread", p.id, p.extra)) } }
        if (area == Area.Access && p.writable && ops.containsAll(listOf(Op.Directory, Op.Grant))) {
            item {
                Action("Share with a person", !m.busy) { m.go(Page(Area.Directory, p.id, extra = p.extra)) }
            }
        }
        m.data.note?.let { note -> item { Text(note, style = MaterialTheme.typography.bodyMedium) } }
        if (m.data.items.isEmpty() && !m.busy && m.warning == null && area != Area.Apps && (!home || Op.Files in ops)) {
            item {
                Text(
                    if (area in listOf(Area.Directory, Area.Search) && p.query.isBlank()) {
                        "Enter a search term."
                    } else if (p.query.isNotEmpty()) {
                        "No results for this search."
                    } else {
                        "Nothing to show here yet."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        items(m.data.items, key = { "row-" + it.id }) { row ->
            Panel(Modifier.fillMaxWidth(), 14, { m.select(row) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val icon = when {
                        row.type in listOf("folder", "project") -> "Drive"
                        row.role != null -> "File"
                        else -> area.name
                    }
                    if (area == Area.TaskLists && row.role == "manage" && row.version != null && Op.RenameList in ops)
                        TextButton({ m.action(Prompt(Op.RenameList, "Rename list", row.id, value = row.title, version = row.version)) },
                            enabled = !m.busy, modifier = Modifier.semantics { contentDescription = "Rename " + row.title }) { Text("Rename") }
                    if (row.type in listOf("folder", "project") && row.role != null)
                        TextButton({ m.selected = row }, enabled = !m.busy, modifier = Modifier.semantics { contentDescription = "Options for " + row.title }) { Text("Options") }
                    Badge(icon, if (row.role != null)if (icon == "File")0 else 1 else area.ordinal)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(row.title, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (row.detail.isNotEmpty())Text(row.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (row.type == "unread")Text("Unread", style = MaterialTheme.typography.labelMedium)
                        row.body?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = if (area == Area.Messages)10 else 3, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
        if (m.data.cursor != null)item { Action(if (area == Area.Messages)"Older messages" else "Load more", !m.busy, onClick = m::more) }
    }
}

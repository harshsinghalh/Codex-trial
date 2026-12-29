// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.LocalHulyDensityMode
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.hulyFocusRing
import io.huly.android.core.designsystem.monoId
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.match
import io.huly.android.core.navigation.AdaptivePanes
import io.huly.android.feature.calendartime.WorkspaceCalendar
import io.huly.android.feature.calendartime.WorkspaceTimer
import io.huly.android.feature.chunter.Conversation
import io.huly.android.feature.chunter.Rooms
import io.huly.android.feature.crmhr.Applicants
import io.huly.android.feature.crmhr.PeopleOperations
import io.huly.android.feature.crmhr.displayName
import io.huly.android.feature.documents.DocumentScreen
import io.huly.android.feature.documents.Library
import io.huly.android.feature.drive.DriveBrowser
import io.huly.android.feature.drive.FileHistory
import io.huly.android.feature.drive.ShareSheet
import io.huly.android.feature.inbox.ConflictReview
import io.huly.android.feature.inbox.Inbox
import io.huly.android.feature.love.CallOverlay
import io.huly.android.feature.love.OfficeDesk
import io.huly.android.feature.love.VirtualOffice
import io.huly.android.feature.love.rememberOfficeDesk
import io.huly.android.feature.tracker.IssuePane
import io.huly.android.feature.tracker.Tracker
import kotlinx.coroutines.launch

@Composable
internal fun WorkspaceBrowser(
    target: Target,
    options: Options,
    notice: String?,
    change: (Options) -> Unit,
    leave: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val workspace = remember(target) { Workspace(context, target) }
    var revision by remember { mutableStateOf(0) }
    val routes = rememberRoutes(target)
    val work = rememberOperations()
    val section = routes.section
    val latest by workspace.page.collectAsStateWithLifecycle()
    val page = latest.forSection(section)
    val selected = page.selectedItem(routes, workspace.resources.collaboration, work)
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val client = workspace.resources.collaboration
    val desk = rememberOfficeDesk(target.profile, target.space, client, page.status == "Active")
    ShareSheet(target.profile, target.space, client)
    routes.Search(workspace, work, leave)
    routes.OpenTarget(workspace, work, page)
    BindSession(workspace, routes, revision)
    BackHandler { if (routes.id != null) routes.choose(null) else leave() }
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet {
                Sidebar(target, options, change, notice, page, workspace::inviteUser, leave) {
                    routes.show(it)
                    scope.launch { drawer.close() }
                }
            }
        },
    ) {
        Column(Modifier.fillMaxSize().commandShortcut(routes)) {
            work.Feedback()
            WorkspaceHeader(target, page, { routes.palette = true }, { scope.launch { drawer.open() } }) {
                workspace.page.value = page.copy(error = null, status = "Reconnecting")
                revision++
            }
            page.ReviewQueue(client, work)
            WorkspaceTimer(target.profile, target.space, client, selected, routes.timer) {
                routes.timer = it
            }
            AdaptivePanes(
                selected = selected != null,
                onBack = { routes.choose(null) },
                navigation = { width ->
                    Destinations(section, width, { routes.show(it) }, { routes.palette = true }) {
                        scope.launch { drawer.open() }
                    }
                },
                list = { Sections(routes, workspace, work, page, desk) },
                detail = { ActiveItem(selected, page, workspace, routes, work) },
                inspector = { Properties(selected) },
            )
        }
    }
    CallOverlay(target.profile, target.space, desk)
}

@Composable
private fun Page.ReviewQueue(
    client: Collaboration,
    work: Operations,
) {
    conflict?.let { blocked ->
        ConflictReview(blocked, status == "Active", work.busy) { transaction ->
            work.run("Could not resolve this edit. Reconnect and review the queue again.") {
                client.discardConflict(transaction)
            }
        }
    }
}

private fun Modifier.commandShortcut(routes: Routes): Modifier =
    onPreviewKeyEvent {
        val command = it.type == KeyEventType.KeyDown && (it.isCtrlPressed || it.isMetaPressed) && it.key == Key.K
        if (command) routes.palette = true
        command
    }

@Composable
private fun Sections(
    routes: Routes,
    workspace: Workspace,
    work: Operations,
    page: Page,
    desk: OfficeDesk,
) {
    val section = routes.section
    val client = workspace.resources.collaboration
    val focus = remember { FocusRequester() }
    var search by rememberSaveable(section) { mutableStateOf("") }
    when (section) {
        Domain.Documents -> Library(page.rows, workspace.resources, focus, routes::choose)
        Domain.Issues ->
            Tracker(page.rows, routes.issues, { next ->
                if (next.project != routes.issues.project && routes.fetched == null) routes.choose(null)
                routes.issues = next
            }, client, routes.create, { routes.create = false }, routes::choose)
        Domain.Messages, Domain.Direct -> Rooms(section == Domain.Direct, page.rows, client, routes::choose)
        Domain.Office ->
            VirtualOffice(
                workspace.target.profile,
                workspace.target.space,
                client,
                page.status == "Active",
                desk,
            ) { routes.resolve(it, workspace, work) }
        Domain.Hr -> PeopleOperations(client) { routes.resolve(it, workspace, work) }
        Domain.Recruit -> Applicants(client) { routes.resolve(it, workspace, work) }
        Domain.Calendar -> WorkspaceCalendar(client, workspace.target.space.id)
        Domain.Drive -> DriveBrowser(workspace.target.profile, workspace.target.space, client, routes::openFile)
        Domain.Inbox -> Inbox(page.rows, client) { routes.resolve(it, workspace, work) }
        else -> Records(section, page, search, { search = it }, focus, routes.id, routes::choose)
    }
}

@Composable
private fun ActiveItem(
    item: Record?,
    page: Page,
    workspace: Workspace,
    routes: Routes,
    work: Operations,
) {
    val section = routes.section
    val choose = routes::choose
    val openRelated = { request: io.huly.android.core.enginebridge.Query -> routes.resolve(request, workspace, work) }
    val client = workspace.resources.collaboration
    if (item != null && item.type in setOf(Domain.Documents.kind, Domain.Issues.kind)) {
        val editor = workspace.editor
        DisposableEffect(editor, item.id) {
            editor.select(item)
            onDispose { editor.select(null) }
        }
        val frame by editor.state.collectAsStateWithLifecycle()
        if (item.type == Domain.Documents.kind) {
            DocumentScreen(
                item,
                page.rows,
                workspace.resources,
                frame,
                editor::submit,
                choose,
                client::watch,
                openRelated,
            )
        } else {
            IssuePane(item, page.rows, client, frame, editor::submit, choose, openRelated) { routes.timer = true }
        }
    } else if (item != null && item.type in setOf(Domain.Messages.kind, Domain.Direct.kind, CHAT, THREAD)) {
        Conversation(item, client) { choose(null) }
    } else if (item != null && item.type == "drive:class:File") {
        FileHistory(item, workspace.target.profile, workspace.target.space, client) { choose(null) }
    } else {
        Detail(item, section, client, openRelated) { choose(null) }
    }
}

@Composable
private fun WorkspaceHeader(
    target: Target,
    page: Page,
    search: () -> Unit,
    menu: () -> Unit,
    retry: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = menu) { Text("Menu") }
        Text(
            target.space.title,
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge,
        )
        TextButton(onClick = search) { Text("Search") }
        Text(page.status, Modifier.padding(8.dp), style = monoId)
    }
    page.error?.let { message ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f).padding(10.dp), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = retry) { Text("Retry") }
        }
    }
}

@Composable
private fun Records(
    section: Domain,
    page: Page,
    search: String,
    edit: (String) -> Unit,
    focus: FocusRequester,
    selected: String?,
    onOpen: (String) -> Unit,
) {
    val mode = LocalHulyDensityMode.current
    val visible =
        remember(page.rows, search) {
            page.rows.filter {
                it.displayName().contains(search, true) || it.title.contains(search, true) ||
                    it.id.contains(search, true)
            }
        }
    Column(
        Modifier.fillMaxSize().padding(horizontal = mode.marginSize),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(section.label, style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            search,
            edit,
            Modifier.fillMaxWidth().focusRequester(focus),
            label = { Text("Filter loaded items") },
            singleLine = true,
        )
        if (visible.isEmpty()) Text(if (search.isBlank()) "No items in the local cache." else "No matches.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(visible, key = { it.id }, contentType = { it.type }) { item ->
                RecordRow(item, item.id == selected) { onOpen(item.id) }
            }
        }
    }
}

@Composable
private fun RecordRow(
    item: Record,
    selected: Boolean,
    onOpen: () -> Unit,
) {
    val palette = LocalHulyColors.current
    val mode = LocalHulyDensityMode.current
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().heightIn(min = mode.rowHeight).hulyFocusRing(),
        color = if (selected) palette.accentSubtle else palette.surface2,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(mode.cardPadding)) {
            Text(
                item.displayName(),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(item.id, style = monoId, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BindSession(
    workspace: Workspace,
    routes: Routes,
    revision: Int,
) {
    LaunchedEffect(revision, workspace) { workspace.run() }
    LaunchedEffect(workspace, routes.section, routes.issues) {
        workspace.query.value = routes.section.page(workspace.target.profile.account, routes.issues)
    }
    LifecycleStartEffect(workspace) {
        workspace.visible.value = true
        onStopOrDispose { workspace.visible.value = false }
    }
}

private fun Page.forSection(section: Domain): Page =
    if (domain == section.kind) this else copy(rows = kotlinx.collections.immutable.persistentListOf())

@Composable
private fun Page.selectedItem(
    routes: Routes,
    client: Collaboration,
    work: Operations,
): Record? {
    val id = routes.id
    val visible = rows.firstOrNull { it.id == id }
    if (id == null || visible != null || routes.section != Domain.Issues) return visible ?: routes.fetched
    val issue =
        work.rows("selected.$id", "Could not load the selected issue") {
            client.watch(match(Domain.Issues.kind, "_id", id))
        }
    return issue.firstOrNull { it.id == id } ?: routes.fetched
}

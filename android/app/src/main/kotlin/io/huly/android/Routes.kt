// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.match
import io.huly.android.feature.command.Palette
import io.huly.android.feature.command.QuickAction
import io.huly.android.feature.inbox.notificationTarget
import io.huly.android.feature.tracker.IssueWindow

internal const val CHAT = "chunter:class:ChatMessage"
internal const val THREAD = "chunter:class:ThreadMessage"

@Stable
internal class Routes(
    initial: Domain = Domain.Issues,
    item: String? = null,
    window: IssueWindow = IssueWindow(),
) {
    var section by mutableStateOf(initial)
        private set
    var id by mutableStateOf(item)
        private set
    var issues by mutableStateOf(window)
    var timer by mutableStateOf(false)
    var palette by mutableStateOf(false)
    var create by mutableStateOf(false)
    var fetched by mutableStateOf<Record?>(null)
        private set
    private var source by mutableStateOf<Domain?>(null)

    fun openFile(record: Record) {
        fetched = record
        id = record.id
    }

    fun show(domain: Domain) {
        section = domain
        source = null
        create = false
        choose(null)
    }

    fun choose(value: String?) {
        if (value == null) {
            source?.let { section = it }
            source = null
        }
        id = value
        fetched = null
    }

    fun resolve(
        request: Query,
        workspace: Workspace,
        work: Operations,
    ) {
        work.run("Could not open this item. Check access and connection.") {
            val found = workspace.resources.query(request).first()
            val row =
                if (request.type == Domain.Inbox.kind) {
                    val item = found.notificationTarget(workspace.target.profile.account)
                    show(Domain.Inbox)
                    if (item == null) return@run
                    workspace.resources.query(item).first()
                } else {
                    found
                }
            val destination = Domain.entries.find { it.kind == row.type }
            val previous = section
            if (destination != null) section = destination
            if (destination == Domain.Issues) {
                row.attr("space").takeIf { it.isNotBlank() && it != issues.project }?.let { issues = IssueWindow(it) }
            }
            if (previous != section)source = previous
            fetched = row
            id = row.id
        }
    }

    fun quick(
        action: QuickAction,
        workspace: Workspace,
        leave: () -> Unit,
    ) {
        palette = false
        when (action) {
            QuickAction.Timer -> timer = true
            QuickAction.Channels -> show(Domain.Messages)
            QuickAction.Inbox -> show(Domain.Inbox)
            QuickAction.Issue -> {
                show(Domain.Issues)
                create = true
            }
            QuickAction.Switch -> leave()
            QuickAction.Offline -> workspace.toggleOffline()
        }
    }
}

private const val LEGACY_FIELDS = 4

private val restoreRoutes =
    listSaver<Routes, String>(
        save = { listOf(it.section.name, it.id.orEmpty(), it.issues.snapshot()) },
        restore = {
            val window =
                if (it.size ==
                    LEGACY_FIELDS
                ) {
                    IssueWindow(it[2], it.last().toInt())
                } else {
                    IssueWindow.restore(it[2])
                }
            Routes(Domain.valueOf(it.first()), it[1].ifEmpty { null }, window)
        },
    )

@Composable
internal fun rememberRoutes(target: Target) = rememberSaveable(target, saver = restoreRoutes) { Routes() }

@Composable
internal fun Routes.Search(
    workspace: Workspace,
    work: Operations,
    leave: () -> Unit,
) {
    if (palette) {
        val offline by workspace.offlineMode.collectAsStateWithLifecycle()
        Palette(workspace.resources.collaboration, { palette = false }, { hit ->
            palette = false
            resolve(match(hit.type, "_id", hit.id), workspace, work)
        }, { quick(it, workspace, leave) }, offline)
    }
}

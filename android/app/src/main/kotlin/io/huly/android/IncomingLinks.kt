// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.huly.android.core.designsystem.Operations
import io.huly.android.feature.drive.HomeAction
import io.huly.android.feature.drive.homeAction
import io.huly.android.feature.drive.homeRecord
import io.huly.android.feature.inbox.workspaceLink

@Composable
private fun incoming(): Intent? = LocalActivity.current?.intent?.takeIf { it.action == Intent.ACTION_VIEW }

@Composable
internal fun OpenWorkspaceLink(
    model: AccountModel,
    busy: Boolean,
    target: Target?,
) {
    val raw = incoming()?.dataString
    val home = LocalActivity.current?.intent?.homeAction()
    var attempted by rememberSaveable { mutableStateOf(false) }
    val eligible = !busy && target == null && !attempted
    LaunchedEffect(raw, home, eligible) {
        if (eligible && (raw != null || home != null)) {
            attempted = true
            if (raw != null) model.followLink(raw) else model.followWidget()
        }
    }
}

@Composable
internal fun Routes.OpenTarget(
    workspace: Workspace,
    work: Operations,
    page: Page,
) {
    val intent = incoming()
    val raw = intent?.dataString
    val ready = page.status in setOf("Active", "Offline") || page.error != null
    OpenHome(workspace, work, ready)
    LaunchedEffect(workspace, raw, ready) {
        if (ready && raw != null) {
            val target = workspace.target
            val link = workspaceLink(raw, target.profile.front)
            if (link != null && link.belongsTo(target.space.id, target.space.slug)) {
                intent.data = null
                resolve(link.query, workspace, work)
            } else {
                work.failed("This link belongs to another workspace or is unsupported.")
            }
        }
    }
}

@Composable
private fun Routes.OpenHome(
    workspace: Workspace,
    work: Operations,
    ready: Boolean,
) {
    val intent = LocalActivity.current?.intent ?: return
    val home = intent.homeAction() ?: return
    LaunchedEffect(workspace, home, ready) {
        if (ready) {
            val request = intent.homeRecord()
            // Consume the route only after the app lock and workspace chooser.
            intent.action = Intent.ACTION_MAIN
            when (home) {
                HomeAction.Capture -> {
                    show(Domain.Issues)
                    create = true
                }
                HomeAction.Unread -> show(Domain.Inbox)
                HomeAction.Assigned -> show(Domain.Issues)
                HomeAction.Schedule -> show(Domain.Calendar)
            }
            if (request != null) resolve(request, workspace, work)
        }
    }
}

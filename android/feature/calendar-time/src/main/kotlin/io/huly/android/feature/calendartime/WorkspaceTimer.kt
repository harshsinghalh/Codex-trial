// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Membership
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.membership
import io.huly.android.core.work.FocusSession
import io.huly.android.core.work.TimeTarget
import io.huly.android.core.work.TimerOwner
import io.huly.android.core.work.discardFocus
import io.huly.android.core.work.focusChanges
import io.huly.android.core.work.pauseFocus
import io.huly.android.core.work.queueFocus
import io.huly.android.core.work.startFocus
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach

private suspend fun Collaboration.issue(
    owner: TimerOwner,
    id: String,
    user: Membership,
): Record {
    require(account == owner.account && user.account == account && !user.readOnly && actor() == user.primary)
    return data.query(match(TRACKER_ISSUE, "_id", id)).single()
}

private suspend fun Collaboration.newTarget(
    owner: TimerOwner,
    id: String,
    user: Membership,
): TimeTarget {
    val row = issue(owner, id, user)
    val employee = data.query(match("contact:class:Person", "personUuid", account)).firstOrNull()
    val label = row.attr("identifier").ifBlank { row.title.ifBlank { row.id } }
    return TimeTarget(owner, id, row.attr("space"), label, user.primary, employee?.id).also { it.validate(user, row) }
}

private suspend fun Context.submitTime(
    owner: TimerOwner,
    client: Collaboration,
    user: Membership,
    session: FocusSession,
    text: String,
) {
    val row = client.issue(owner, session.target.issue, user)
    session.target.validate(user, row)
    queueFocus(session, text) { prepared -> client.data.write(prepared.change(owner, row, user)) }
}

@Composable
fun WorkspaceTimer(
    profile: Profile,
    space: Space,
    client: Collaboration,
    selected: Record?,
    show: Boolean,
    visibility: (Boolean) -> Unit,
) {
    key(profile, space, client) {
        val owner = remember { TimerOwner(profile.id, space.id, profile.account) }
        val context = LocalContext.current.applicationContext
        val work = rememberOperations()
        var loaded by remember { mutableStateOf(false) }
        val sessions =
            remember {
                context
                    .focusChanges(owner)
                    .onEach { loaded = true }
                    .catch { work.failed("Could not open the saved timer. Reopen this workspace to retry.") }
            }
        val clock by sessions.collectAsStateWithLifecycle(null)
        if (show) {
            val close = { if (!work.busy) visibility(false) }
            Dialog(onDismissRequest = close) {
                Surface(shape = MaterialTheme.shapes.large) {
                    Column(Modifier.padding(16.dp)) {
                        work.Feedback()
                        if (loaded) {
                            TimerDialog(owner, client, clock, selected, work) { visibility(false) }
                        } else {
                            Text("Opening timer…")
                        }
                        TextButton(onClick = close, enabled = !work.busy) { Text("Close") }
                    }
                }
            }
        } else {
            work.Feedback()
            clock?.let { session ->
                TextButton(onClick = { visibility(true) }, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        (if (session.running) "Running" else "Paused") + " · " + session.target.label,
                        Modifier.weight(1f),
                        maxLines = 1,
                    )
                    Elapsed(session)
                }
            }
        }
    }
}

@Composable
private fun TimerDialog(
    owner: TimerOwner,
    client: Collaboration,
    session: FocusSession?,
    selected: Record?,
    work: Operations,
    close: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val members = remember(client) { client.membership().catch { work.failed("Could not verify your role") } }
    val user by members.collectAsStateWithLifecycle(null)
    val writable =
        user?.let {
            !it.readOnly && owner.account == it.account && (session == null || session.target.actor == it.primary)
        } == true
    if (user == null) Text("Checking workspace access…")
    if (user != null && !writable) Text("You need write access with the original account to track time.")
    if (session == null) {
        TimerPicker(selected, client, work, writable) { id ->
            work.run("Could not start. Check issue access and pause any other running timer.") {
                context.startFocus(client.newTarget(owner, id, requireNotNull(user)), null)
                close()
            }
        }
    } else {
        TimerPanel(session, writable, work.busy, pause = {
            work.run("Could not pause the timer") { context.pauseFocus(session) }
        }, resume = { note ->
            work.run("Could not resume. Check the issue and pause any other running timer.") {
                val account = requireNotNull(user)
                val row = client.issue(owner, session.target.issue, account)
                session.target.validate(account, row)
                context.startFocus(session.target, session, note)
                close()
            }
        }, discard = {
            work.run("Could not remove the timer") {
                context.discardFocus(session)
                close()
            }
        }, save = { note ->
            work.run("Could not log time. Check access to this issue and retry.") {
                context.submitTime(owner, client, requireNotNull(user), session, note)
                close()
            }
        })
    }
}

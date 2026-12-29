// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.monoId
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

internal fun PersistentList<Space>.matching(query: String): PersistentList<Space> {
    val term = query.trim()
    if (term.isEmpty()) return this
    return filter { it.title.contains(term, true) || it.slug.contains(term, true) }.toPersistentList()
}

@Composable
internal fun Workspaces(
    profile: Profile,
    state: Access,
    actions: AccountActions,
    compact: Boolean,
) {
    var query by remember(profile) { mutableStateOf("") }
    val matches = remember(state.spaces, query) { state.spaces.matching(query) }
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AccountHeader(compact, state, actions)
                Title(stringResource(R.string.auth_spaces))
                Text(profile.label, style = MaterialTheme.typography.titleMedium)
                Text(profile.front, style = monoId.addressStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                WorkspaceActions(profile, state, actions)
                if (state.spaces.isNotEmpty() || query.isNotEmpty()) {
                    WorkspaceFilter(query) { query = it }
                }
                if (state.refresh != null) Status(R.string.auth_loading)
            }
        }
        if (matches.isEmpty() && state.refresh == null) {
            item(key = "empty") {
                val message =
                    when {
                        state.spaces.isNotEmpty() -> R.string.auth_no_matches
                        state.message != null -> R.string.auth_no_cache
                        else -> R.string.auth_none
                    }
                Status(message)
            }
        }
        items(matches, key = { "space." + it.id }) { space ->
            val detail = listOf(space.slug, space.mode).filter { it.isNotBlank() }.joinToString(" · ")
            AccountRow(space.title, detail, !state.busy) { actions.open(profile, space) }
        }
    }
}

@Composable
private fun Status(message: Int) {
    Text(
        stringResource(message),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun WorkspaceFilter(
    query: String,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        query,
        change,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.auth_search)) },
        singleLine = true,
        trailingIcon = {
            if (query.isNotEmpty()) {
                AccountLink(onClick = { change("") }) { Text(stringResource(R.string.auth_clear)) }
            }
        },
    )
}

@Composable
private fun WorkspaceActions(
    profile: Profile,
    state: Access,
    actions: AccountActions,
) {
    var create by remember(profile) { mutableStateOf(false) }
    var confirm by remember(profile) { mutableStateOf(false) }
    var title by remember(profile) { mutableStateOf("") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        AccountLink(onClick = { create = !create }, enabled = !state.busy) {
            Text(stringResource(if (create) R.string.auth_cancel else R.string.auth_new))
        }
        AccountLink(onClick = { actions.use(profile) }, enabled = !state.busy && state.refresh == null) {
            Text(stringResource(R.string.auth_retry))
        }
        AccountLink(onClick = { confirm = true }, enabled = !state.busy) {
            Text(stringResource(R.string.auth_logout))
        }
    }
    if (create) {
        OutlinedTextField(
            title,
            { title = it },
            label = { Text(stringResource(R.string.auth_name)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy,
            singleLine = true,
        )
        AccountButton(
            enabled = !state.busy && title.isNotBlank(),
            onClick = {
                actions.create(title.trim())
                title = ""
                create = false
            },
        ) { Text(stringResource(R.string.auth_create)) }
    }
    if (confirm) {
        SignOut(profile, { confirm = false }) {
            confirm = false
            actions.forget(profile)
        }
    }
}

@Composable
private fun SignOut(
    profile: Profile,
    cancel: () -> Unit,
    confirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(R.string.auth_logout_prompt, profile.label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(profile.front, style = monoId.addressStyle())
                Text(stringResource(R.string.auth_logout_detail))
            }
        },
        confirmButton = { AccountLink(onClick = confirm) { Text(stringResource(R.string.auth_logout)) } },
        dismissButton = { AccountLink(onClick = cancel) { Text(stringResource(R.string.auth_cancel)) } },
    )
}

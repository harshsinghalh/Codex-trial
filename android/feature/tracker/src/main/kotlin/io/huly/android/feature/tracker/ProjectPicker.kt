// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Operations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import io.huly.android.core.enginebridge.membership
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.flow.catch

private const val PICKER_PAGE = 200
private const val SEARCH_THRESHOLD = 8

@Composable
internal fun projectCatalog(
    project: Record,
    client: Collaboration,
    work: Operations,
): Catalog {
    val users = remember(client) { client.membership().catch { work.failed("Could not verify membership") } }
    val user by users.collectAsStateWithLifecycle(null)
    return Catalog(
        project,
        user?.takeIf { it.account == client.account },
        ProjectField.Component.options(project.id, client, work),
        ProjectField.Milestone.options(project.id, client, work),
    )
}

@Composable
private fun ProjectField.options(
    project: String,
    client: Collaboration,
    work: Operations,
): Options {
    var limit by rememberSaveable(project) { mutableIntStateOf(PICKER_PAGE) }
    val rows =
        work.rows("$type.$project.$limit", "Could not load $label choices") {
            client.watch(query(project, limit))
        }
    val entries = remember(rows, project, limit) { choices(rows.take(limit), project) }
    return Options(entries, if (rows.size > limit) ({ limit += PICKER_PAGE }) else null)
}

@Composable
internal fun PickField(
    label: String,
    choices: Options,
    value: String?,
    enabled: Boolean = true,
    select: (String?) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val current = choices.label(value)
    TextButton(enabled = enabled, onClick = { expanded = true }) {
        Text(if (current.isEmpty()) label else "$label · $current")
    }
    if (expanded && enabled) {
        ChoiceDialog(label, choices, value, { expanded = false }) {
            expanded = false
            select(it)
        }
    }
}

@Composable
private fun ChoiceDialog(
    label: String,
    choices: Options,
    value: String?,
    close: () -> Unit,
    select: (String?) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    val visible = remember(choices.items, search) { choices.items.filter { it.label.contains(search, true) } }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(label) },
        text = {
            Column {
                if (choices.items.size > SEARCH_THRESHOLD || search.isNotEmpty()) {
                    OutlinedTextField(search, { search = it }, label = { Text("Find option") }, singleLine = true)
                }
                LazyColumn {
                    items(visible, key = { entry -> entry.id?.let { "id.$it" } ?: "any" }, contentType = { "option" }) {
                        val modifier = Modifier.fillMaxWidth().semantics { selected = it.id == value }
                        TextButton(modifier = modifier, onClick = { select(it.id) }) {
                            Text(it.label + (it.detail?.let { stage -> " · $stage" } ?: ""))
                        }
                    }
                    choices.more?.let { more ->
                        item(key = "more", contentType = "more") {
                            TextButton(onClick = more) { Text("Load more choices") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
internal fun Assignments(
    rows: PersistentList<Record>,
    catalog: Catalog,
    work: Operations,
    client: Collaboration,
    done: () -> Unit = {},
) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        ProjectField.entries.forEach { field ->
            val value = rows.map { it.attr(field.field) }.distinct().singleOrNull()
            val label = if (value == null) field.label + " · Mixed" else field.label
            PickField(label, catalog.options(field).withEmpty(false), value, catalog.writable && !work.busy) { id ->
                work.run("Could not update " + field.label.lowercase()) {
                    val edits = catalog.assign(rows, field, requireNotNull(id))
                    when (edits.size) {
                        0 -> Unit
                        1 -> client.data.write(edits.single())
                        else -> client.commit(edits)
                    }
                    done()
                }
            }
        }
    }
}

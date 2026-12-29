// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.crmhr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.huly.android.core.designsystem.Feedback
import io.huly.android.core.designsystem.rememberOperations
import io.huly.android.core.designsystem.rows
import io.huly.android.core.enginebridge.Change
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.match
import io.huly.android.core.enginebridge.membership
import io.huly.android.core.enginebridge.schema
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray

@Composable
fun Inspector(
    item: Record,
    client: Collaboration,
    content: @Composable (Record, Boolean) -> Unit = { _, _ -> },
    fallback: @Composable () -> Unit,
) {
    val work = rememberOperations()
    val live =
        work.rows("inspector." + item.id, "Could not refresh record") {
            client.watch(match(item.type, "_id", item.id))
        }
    val record = live.singleOrNull() ?: item
    val account = remember(client) { client.membership().catch { work.failed("Account details unavailable") } }
    val user by account.collectAsStateWithLifecycle(null)
    val schema =
        remember(client, record) {
            client
                .schema(record)
                .map { json ->
                    Fields(attributes(record, json), JSONArray(json).length() > 0, true)
                }.flowOn(Dispatchers.Default)
                .catch { work.failed("Could not load workspace fields") }
        }
    val state by schema.collectAsStateWithLifecycle(Fields())
    var selected by remember(item.id) { mutableStateOf<Attribute?>(null) }
    work.Feedback()
    content(record, user?.readOnly == false)
    if (state.ready && !state.known) {
        fallback()
    } else {
        FieldList(state.fields, user?.readOnly == false) { selected = it }
    }
    val active = selected
    if (active != null && user?.readOnly == false) {
        val available = state.fields.firstOrNull { it.identity == active.identity }
        FieldEditor(
            active,
            record,
            active != available,
            work.busy,
            { selected = null },
            { work.Feedback() },
        ) { change ->
            work.run("Save failed. Reopen this field and check your access.") {
                val fresh = client.data.query(match(item.type, "_id", item.id)).single()
                require(fresh.json == record.json)
                client.data.write(change)
                selected = null
            }
        }
    }
}

private data class Fields(
    val fields: PersistentList<Attribute> = persistentListOf(),
    val known: Boolean = false,
    val ready: Boolean = false,
)

@Composable
internal fun FieldList(
    fields: PersistentList<Attribute>,
    writable: Boolean,
    edit: (Attribute) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        fields.forEachIndexed { index, field ->
            key(field.identity) {
                if (field.mixin != null && fields.getOrNull(index - 1)?.mixin != field.mixin) {
                    Text(displayLabel(field.mixin.substringAfterLast(':')), style = MaterialTheme.typography.titleLarge)
                }
                HorizontalDivider(Modifier.padding(top = 6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(field.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (writable && field.editable) {
                        TextButton(onClick = { edit(field) }) { Text("Edit " + field.label) }
                    }
                }
                SelectionContainer { Text(field.value.ifEmpty { "Not set" }) }
            }
        }
    }
}

@Composable
internal fun FieldEditor(
    field: Attribute,
    item: Record,
    stale: Boolean,
    busy: Boolean,
    close: () -> Unit,
    feedback: @Composable () -> Unit,
    submit: (Change) -> Unit,
) {
    var value by remember(field) { mutableStateOf(field.value) }
    val change =
        remember(field, value, item) {
            try {
                field.update(item, value)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    val valid = change != null && !stale && value != field.value && !busy
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text("Edit " + field.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                feedback()
                FieldInput(field, value, change == null) { value = it }
                if (stale) {
                    Text(
                        "The field changed elsewhere. Close and reopen it.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = { Button(enabled = valid, onClick = { change?.let(submit) }) { Text("Save") } },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun FieldInput(
    field: Attribute,
    value: String,
    invalid: Boolean,
    update: (String) -> Unit,
) {
    if (field.type == "TypeBoolean") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(field.label, Modifier.weight(1f))
            Switch(value == "true", { update(it.toString()) })
        }
    } else {
        val helper =
            when (field.type) {
                "TypeNumber" -> "Enter a number within the field limits"
                "TypeDate", "TypeTimestamp" -> "Use UTC, for example 2026-12-20T08:00:00Z"
                else -> if (field.required) "Required" else "Optional"
            }
        OutlinedTextField(
            value,
            update,
            label = { Text(field.label) },
            isError = invalid,
            supportingText = { Text(helper) },
        )
    }
}

// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.enginebridge.WorkspaceData
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private const val SEARCH_PAUSE = 230L
private const val SEARCH_LIMIT = 120

@Immutable
internal data class ResourcePage(
    val rows: PersistentList<ResourceItem> = persistentListOf(),
    val more: Boolean = false,
    val failed: Boolean = false,
    val loading: Boolean = false,
)

internal fun Resource.pages(
    term: String,
    limit: Int,
    watch: EditorWatch,
) = flow {
    if (term.isNotBlank()) delay(SEARCH_PAUSE)
    emitAll(watch(query(term, limit)))
}.map { rows ->
    val found = rows.take(limit).mapNotNull { item(it) }.distinctBy { it.file ?: it.id }
    ResourcePage(found.toPersistentList(), rows.size > limit)
}.flowOn(Dispatchers.Default)

@Composable
internal fun ResourcePicker(
    request: PickRequest,
    watch: EditorWatch,
    cancel: () -> Unit,
    media: WorkspaceData?,
    connected: Boolean,
    choose: (ResourceItem) -> Unit,
) {
    val device = if (media != null && request.kind.media) rememberDeviceImage(media, connected, choose) else null
    if (device?.reviewing == true) return
    var term by remember(request) { mutableStateOf("") }
    var limit by remember(term) { mutableIntStateOf(PAGE_SIZE) }
    var attempt by remember { mutableIntStateOf(0) }
    var page by remember(request, term) { mutableStateOf(ResourcePage(loading = true)) }
    LaunchedEffect(term, request, limit, attempt) {
        page = page.copy(loading = true, failed = false)
        request.kind
            .pages(term, limit, watch)
            .catch { page = page.copy(loading = false, failed = true) }
            .collect { page = it }
    }
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(menuLabels().title(request.kind)) },
        text = {
            Column {
                OutlinedTextField(
                    value = term,
                    onValueChange = { if (it.length <= SEARCH_LIMIT) term = it },
                    label = { Text(stringResource(R.string.editor_search)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                key(term) { ResultList(page, choose, { limit += PAGE_SIZE }, { attempt++ }) }
            }
        },
        dismissButton = {
            if (device !=
                null
            ) {
                TextButton(onClick = device.launch) { Text(stringResource(R.string.editor_device_image)) }
            }
        },
        confirmButton = { TextButton(onClick = cancel) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

@Composable
private fun ResultList(
    page: ResourcePage,
    choose: (ResourceItem) -> Unit,
    more: () -> Unit,
    retry: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
        if (page.failed) {
            item {
                Text(stringResource(R.string.editor_failure))
                TextButton(onClick = retry) { Text(stringResource(R.string.editor_retry)) }
            }
        }
        items(page.rows, key = { it.id }) { item ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { choose(item) }
                    .padding(vertical = 12.dp),
            ) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                item.subtitle?.let {
                    val value = if (item.file == null) it else stringResource(R.string.editor_version, it.toInt())
                    Text(value, color = LocalHulyColors.current.textSecondary)
                }
            }
        }
        when {
            page.loading -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            page.more -> item { TextButton(onClick = more) { Text(stringResource(R.string.editor_load_more)) } }
            page.rows.isEmpty() && !page.failed ->
                item {
                    Text(stringResource(R.string.editor_empty), Modifier.padding(vertical = 16.dp))
                }
        }
    }
}

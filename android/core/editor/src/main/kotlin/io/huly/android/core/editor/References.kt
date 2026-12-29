// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.enginebridge.Block
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.attr
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private const val ISSUE_STATUS = "tracker:class:IssueStatus"
private const val LINK_BATCH = 100
private const val SETTLE_MS = 80L
private val supported = setOf(Resource.Issue.type, Resource.Document.type, Resource.Person.type, ISSUE_STATUS)

@Immutable
internal data class Link(
    val type: String,
    val id: String,
) {
    fun query() = Query(type, JSONObject().put("_id", id).toString(), """{"limit":1}""")
}

// Register just the references composed in the viewport. Repeated links share
// a subscription. No request is made for a type supplied by arbitrary markup.
@Stable
internal class LinkBook {
    private val visible = mutableStateMapOf<Link, Int>()
    private val rows = mutableStateMapOf<Link, Record>()

    fun attach(link: Link) {
        if (link.type in supported && link.id.isNotBlank()) visible[link] = (visible[link] ?: 0) + 1
    }

    fun detach(link: Link) {
        val count = visible[link] ?: return
        if (count == 1) {
            visible.remove(link)
            rows.remove(link)
        } else {
            visible[link] = count - 1
        }
    }

    fun row(link: Link): Record? = rows[link]

    suspend fun observe(watch: EditorWatch) =
        coroutineScope {
            // A status becoming visible must not restart the issue subscription.
            supported.forEach { type ->
                launch {
                    snapshotFlow { visible.keys.filter { it.type == type }.toSet() }.collectLatest { links ->
                        delay(SETTLE_MS)
                        coroutineScope {
                            links.chunked(LINK_BATCH).forEach { batch -> launch { follow(type, batch, watch) } }
                        }
                    }
                }
            }
        }

    private suspend fun follow(
        type: String,
        group: List<Link>,
        watch: EditorWatch,
    ) {
        val values = JSONArray(group.map { it.id })
        val filter = JSONObject().put("_id", JSONObject().put("\$in", values))
        val query = Query(type, filter.toString(), JSONObject().put("limit", group.size).toString())
        flow { emitAll(watch(query)) }.catch { emit(persistentListOf()) }.collect { result ->
            val records = result.filter { it.type == type }.associateBy { it.id }
            for (link in group) {
                val record = records[link.id]
                if (record == null || link !in visible) rows.remove(link) else rows[link] = record
            }
        }
    }
}

@Composable
private fun LinkBook.observeRow(link: Link): Record? {
    DisposableEffect(this, link) {
        attach(link)
        onDispose { detach(link) }
    }
    return row(link)
}

@Composable
internal fun Entity(
    node: Block,
    editor: Controls,
) {
    val link = remember(node) { Link(node.attr("objectclass"), node.attr("id")) }
    val record = editor.book.observeRow(link)
    val statusId = if (link.type == Resource.Issue.type) record?.attr("status").orEmpty() else ""
    val status = editor.book.observeRow(Link(ISSUE_STATUS, statusId))
    val label = record?.title ?: node.attr("label").ifBlank { link.id }
    var inspect by remember(link) { mutableStateOf(false) }
    val palette = LocalHulyColors.current
    Surface(
        onClick = { inspect = true },
        enabled = link.id.isNotBlank(),
        color = palette.accentSubtle,
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (link.type == Resource.Person.type || node.kind == "mention") {
                Initial(label)
                Text("@$label", maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                if (link.type == Resource.Issue.type) IssueTag(record, status)
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (inspect) {
        ReferenceDetails(link, label, status, { inspect = false }) {
            inspect = false
            editor.open(it)
        }
    }
}

@Composable
private fun Initial(label: String) {
    val palette = LocalHulyColors.current
    Box(Modifier.size(20.dp).background(palette.accentPrimary, CircleShape), contentAlignment = Alignment.Center) {
        val initial = if (label.isEmpty()) "@" else label.substring(0, label.offsetByCodePoints(0, 1))
        Text(initial.uppercase(), style = MaterialTheme.typography.labelSmall, color = palette.accentOnPrimary)
    }
}

@Composable
private fun IssueTag(
    issue: Record?,
    status: Record?,
) {
    val palette = LocalHulyColors.current
    val tint =
        when (status?.attr("category")) {
            "task:statusCategory:ToDo" -> palette.statusTodo
            "task:statusCategory:Active" -> palette.statusInProgress
            "task:statusCategory:Won" -> palette.statusDone
            "task:statusCategory:Lost" -> palette.statusCanceled
            else -> palette.statusBacklog
        }
    Box(Modifier.size(8.dp).background(tint, CircleShape))
    issue?.attr("identifier")?.takeIf { it.isNotBlank() }?.let {
        Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ReferenceDetails(
    link: Link,
    title: String,
    status: Record?,
    close: () -> Unit,
    open: (Query) -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                status?.let { Text(it.title) }
                Text(link.id, style = MaterialTheme.typography.bodySmall)
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.editor_close)) } },
        confirmButton = {
            if (link.type in supported && link.type != ISSUE_STATUS) {
                TextButton(onClick = { open(link.query()) }) { Text(stringResource(R.string.editor_open)) }
            }
        },
    )
}

// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.command

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

@Immutable
internal sealed interface Choice {
    val key: String
    val title: String

    @Immutable
    data class Shortcut(
        val command: QuickAction,
        override val title: String = command.title,
    ) : Choice {
        override val key = "action." + command.name
    }

    @Immutable
    data class Hit(
        val record: Record,
    ) : Choice {
        override val key = "record." + record.id
        override val title = record.title.ifBlank { record.id }
    }

    fun invoke(
        open: (Record) -> Unit,
        action: (QuickAction) -> Unit,
    ) {
        when (this) {
            is Hit -> open(record)
            is Shortcut -> action(command)
        }
    }
}

internal fun choices(
    text: String,
    hits: PersistentList<Record>,
    labels: List<String> = QuickAction.entries.map { it.title },
): PersistentList<Choice> {
    val shortcuts =
        QuickAction.entries.mapNotNull { action ->
            val title = labels[action.ordinal]
            if (title.contains(text, true) ||
                action.title.contains(text, true)
            ) {
                Choice.Shortcut(action, title)
            } else {
                null
            }
        }
    return (shortcuts + hits.map { Choice.Hit(it) }).toPersistentList()
}

internal fun List<Choice>.move(
    current: String?,
    key: Key,
): String? {
    val index = indexOfFirst { it.key == current }
    return when {
        isEmpty() -> null
        key == Key.DirectionDown -> get((index + 1) % size).key
        index <= 0 -> last().key
        else -> get(index - 1).key
    }
}

@Composable
internal fun Results(
    rows: PersistentList<Choice>,
    selection: String?,
    modifier: Modifier,
    choose: (Choice) -> Unit,
) {
    val state = rememberLazyListState()
    val index = rows.indexOfFirst { it.key == selection }
    LaunchedEffect(index) {
        if (index >= 0) {
            val info = state.layoutInfo
            val item = info.visibleItemsInfo.find { it.index == index }
            if (item == null || item.offset < info.viewportStartOffset ||
                item.offset + item.size > info.viewportEndOffset
            ) {
                state.scrollToItem(index)
            }
        }
    }
    LazyColumn(modifier, state = state) {
        items(rows, key = { it.key }) { entry ->
            val highlight = entry.key == selection
            val color = LocalHulyColors.current
            val background = if (highlight) Modifier.background(color.accentSubtle) else Modifier
            Column(
                background
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { selected = highlight }
                    .clickable(role = Role.Button) { choose(entry) }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                when (entry) {
                    is Choice.Shortcut -> Text(entry.title, color = color.accentPrimary)
                    is Choice.Hit -> {
                        Text(
                            entry.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            kindLabel(entry.record.type),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

private val typeLabels =
    mapOf(
        "Issue" to R.string.palette_issue,
        "Document" to R.string.palette_document,
        "Channel" to R.string.palette_channel,
        "Message" to R.string.palette_message,
        "File" to R.string.palette_file,
        "Project" to R.string.palette_project,
        "Person" to R.string.palette_person,
        "Employee" to R.string.palette_employee,
        "Folder" to R.string.palette_folder,
        "Event" to R.string.palette_event,
        "Team" to R.string.palette_team,
        "Contact" to R.string.palette_contact,
        "ChatMessage" to R.string.palette_message,
    )

@Composable
private fun kindLabel(type: String): String {
    val name = type.substringAfterLast(':')
    return typeLabels[name]?.let { stringResource(it) } ?: name
}

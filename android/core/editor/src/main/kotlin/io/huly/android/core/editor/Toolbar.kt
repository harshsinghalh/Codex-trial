// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import io.huly.android.core.designsystem.LocalHulyColors
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

@Composable
internal fun menuLabels(): MenuLabels {
    val basic = stringArrayResource(R.array.editor_blocks_labels)
    val resources = stringArrayResource(R.array.editor_resources_labels)
    return remember(basic.contentHashCode(), resources.contentHashCode()) {
        MenuLabels(basic.toList().toPersistentList(), resources.toList().toPersistentList())
    }
}

@androidx.compose.runtime.Immutable
internal class MenuLabels(
    private val basic: PersistentList<String>,
    private val resources: PersistentList<String>,
) {
    fun title(entry: MenuEntry): String =
        when (entry) {
            is Command -> basic[entry.ordinal]
            is Resource -> resources[entry.ordinal]
        }
}

@Stable
internal class CommandMenu(
    query: String,
    workspace: Boolean,
    val labels: MenuLabels,
) {
    val choices =
        buildList<MenuEntry> {
            addAll(Command.entries)
            if (workspace) addAll(Resource.entries)
        }.filter { it.matches(query) || it.matches(query, labels.title(it)) }.toPersistentList()
    var index by mutableIntStateOf(0)
        private set
    var open by mutableStateOf(choices.isNotEmpty())
        private set

    fun dismiss() {
        open = false
    }

    fun handle(
        event: KeyEvent,
        choose: (MenuEntry) -> Unit,
    ): Boolean {
        if (!open || event.type != KeyEventType.KeyDown) return false
        return when (event.key) {
            Key.DirectionDown -> true.also { index = (index + 1) % choices.size }
            Key.DirectionUp -> true.also { index = (index + choices.size - 1) % choices.size }
            Key.Enter, Key.NumPadEnter, Key.Tab -> {
                dismiss()
                choose(choices[index])
                true
            }
            Key.Escape -> true.also { dismiss() }
            else -> false
        }
    }
}

@Composable
internal fun EditorBar(editor: Controls) {
    val labels = menuLabels()
    var menu by remember(labels) { mutableStateOf<CommandMenu?>(null) }
    val range = editor.selection
    val colors = LocalHulyColors.current
    Surface(
        modifier = Modifier.imePadding().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.5.dp, colors.borderStrong),
        color = colors.surfaceGlass,
    ) {
        val add: @Composable () -> Unit = {
            Box {
                TextButton(onClick = {
                    menu = CommandMenu("", editor.watch != null, labels)
                }) { Text(stringResource(R.string.editor_add_block)) }
                menu?.let { state ->
                    SlashMenu(state, focusable = true) { editor.choose(it, editor.active) }
                }
            }
        }
        if (range != null && range.anchor != range.head) {
            Row(Modifier.heightIn(min = 48.dp).horizontalScroll(rememberScrollState())) {
                add()
                val formats = stringArrayResource(R.array.editor_formats_labels)
                listOf("bold", "italic", "underline", "strike", "code").forEachIndexed { i, name ->
                    TextButton(onClick = { editor.toggle(name) }) { Text(formats[i]) }
                }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.Center) {
                add()
                if (editor.watch != null) {
                    TextButton(onClick = { editor.choose(Resource.Person, editor.active) }) {
                        Text(stringResource(R.string.editor_mention))
                    }
                    TextButton(onClick = { editor.choose(Resource.Issue, editor.active) }) {
                        Text(stringResource(R.string.editor_link))
                    }
                }
            }
        }
    }
}

@Composable
internal fun SlashMenu(
    menu: CommandMenu,
    focusable: Boolean,
    choose: (MenuEntry) -> Unit,
) {
    if (!menu.open) return
    val colors = LocalHulyColors.current
    DropdownMenu(
        expanded = true,
        onDismissRequest = menu::dismiss,
        properties = PopupProperties(focusable = focusable),
        modifier =
            Modifier
                .width(280.dp)
                .heightIn(max = 320.dp)
                .background(colors.surfaceGlass)
                .onPreviewKeyEvent { menu.handle(it, choose) },
    ) {
        menu.choices.forEachIndexed { i, entry ->
            if (entry.group != menu.choices.getOrNull(i - 1)?.group) {
                Text(
                    stringResource(entry.group),
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            CommandRow(menu.labels.title(entry), i == menu.index) {
                menu.dismiss()
                choose(entry)
            }
        }
    }
}

@Composable
private fun CommandRow(
    entry: String,
    active: Boolean,
    choose: () -> Unit,
) {
    val requester = remember(entry) { BringIntoViewRequester() }
    LaunchedEffect(active, entry) {
        if (active) requester.bringIntoView()
    }
    val highlight = if (active) Modifier.background(LocalHulyColors.current.accentSubtle) else Modifier
    DropdownMenuItem(
        text = { Text(entry) },
        onClick = choose,
        modifier = highlight.bringIntoViewRequester(requester).semantics { selected = active },
    )
}

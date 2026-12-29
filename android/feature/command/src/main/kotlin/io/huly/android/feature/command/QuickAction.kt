// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.command

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.PersistentList

enum class QuickAction(
    val title: String,
    internal val label: Int,
) {
    Issue("Create issue in a project", R.string.palette_create),
    Timer("Start timer", R.string.palette_timer),
    Channels("Jump to channel", R.string.palette_channels),
    Inbox("Open inbox", R.string.palette_inbox),
    Switch("Switch workspace", R.string.palette_switch),
    Offline("Toggle offline mode", R.string.palette_toggle),
}

@Composable
fun Palette(
    collaboration: Collaboration,
    dismiss: () -> Unit,
    open: (Record) -> Unit,
    action: (QuickAction) -> Unit,
    offline: Boolean,
) {
    // An account or workspace change invalidates even an identical query string.
    key(collaboration) {
        val local = remember { Search(collaboration::local) }
        val remote = remember { Search(collaboration::remote) }
        val posture = currentWindowAdaptiveInfo().windowPosture
        val hinge = posture.hingeList.firstOrNull { it.isSeparating || it.isOccluding }?.bounds
        Dialog(
            onDismissRequest = dismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            PalettePanel(hinge, dismiss) {
                PaletteContent(offline, local, remote, dismiss) {
                    it.invoke(open, action)
                }
            }
        }
    }
}

@Composable
internal fun PaletteContent(
    offline: Boolean,
    local: Search,
    remote: Search,
    dismiss: () -> Unit,
    choose: (Choice) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val text = input.trim()
    val results = searchResults(text, offline, local, remote)
    val labels = QuickAction.entries.map { stringResource(it.label) }
    val rows = remember(text, results, labels) { choices(text, results.hits, labels) }
    val message = if (text.isEmpty()) null else results.message(rows.firstOrNull() is Choice.Shortcut)
    var selection by remember(text, offline) { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        OutlinedTextField(
            input,
            { input = it },
            Modifier
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    event.navigate(rows, selection, { selection = it }, choose, dismiss)
                }.fillMaxWidth(),
            label = { Text(stringResource(R.string.palette_search)) },
            singleLine = true,
        )
        LaunchedEffect(focus) { focus.requestFocus() }
        if (message != null) {
            Text(
                stringResource(message),
                Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp).semantics {
                    liveRegion =
                        LiveRegionMode.Polite
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        key(text) { Results(rows, selection, Modifier.weight(1f, fill = false), choose) }
        TextButton(onClick = dismiss, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.palette_close))
        }
    }
}

private fun KeyEvent.navigate(
    rows: PersistentList<Choice>,
    selection: String?,
    select: (String?) -> Unit,
    choose: (Choice) -> Unit,
    dismiss: () -> Unit,
): Boolean {
    val modified = isShiftPressed || isCtrlPressed || isAltPressed || isMetaPressed
    if (type != KeyEventType.KeyDown || modified) return false
    return when (key) {
        Key.DirectionDown, Key.DirectionUp -> {
            select(rows.move(selection, key))
            rows.isNotEmpty()
        }
        Key.Enter, Key.NumPadEnter -> {
            val current = rows.firstOrNull { it.key == selection }
            current?.let(choose)
            current != null
        }
        Key.Escape -> {
            dismiss()
            true
        }
        else -> false
    }
}

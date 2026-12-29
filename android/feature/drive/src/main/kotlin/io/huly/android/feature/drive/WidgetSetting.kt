// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.drive

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Space
import io.huly.android.core.security.scope

@Composable
fun WidgetSetting(
    profile: Profile,
    space: Space,
    locked: Boolean,
) {
    val context = LocalContext.current.applicationContext
    val id = remember(profile, space) { scope(profile.id, space.id) }
    var selected by remember(id, locked) { mutableStateOf(context.widgetScope() == id) }
    Text("Home screen widgets")
    if (locked) {
        Text("Workspace content stays hidden while app lock is enabled.")
    } else {
        Text("Show issue, inbox and event titles from one workspace on your home screen.")
        TextButton(onClick = {
            context.setWidgets(if (selected) null else id)
            selected = !selected
        }) { Text(if (selected) "Hide widget content" else "Use " + space.title + " for widgets") }
        if (selected) TextButton(onClick = { context.scheduleWidgets() }) { Text("Refresh widgets") }
    }
}

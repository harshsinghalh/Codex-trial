// SPDX-License-Identifier: EPL-2.0
package io.huly.android

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.huly.android.core.designsystem.LocalHulyColors
import io.huly.android.core.designsystem.Theme
import io.huly.android.core.designsystem.hulyFocusRing
import io.huly.android.core.designsystem.monoId
import io.huly.android.core.enginebridge.Collaboration
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.navigation.Width
import io.huly.android.feature.command.paletteSwipe
import io.huly.android.feature.crmhr.ContactDetails
import io.huly.android.feature.crmhr.Inspector
import io.huly.android.feature.crmhr.RecruitingDetails
import io.huly.android.feature.crmhr.TimeOffDetails
import io.huly.android.feature.crmhr.displayName
import org.json.JSONObject

@Composable
internal fun Sidebar(
    target: Target,
    options: Options,
    change: (Options) -> Unit,
    notice: String?,
    page: Page,
    send: (String) -> Unit,
    leave: () -> Unit,
    choose: (Domain) -> Unit,
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(target.space.title, style = MaterialTheme.typography.titleLarge)
        Text(target.profile.label, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = leave) { Text("Switch workspace or account") }
        HorizontalDivider()
        Domain.entries.forEach { domain ->
            TextButton(onClick = { choose(domain) }, modifier = Modifier.fillMaxWidth().hulyFocusRing()) {
                Text(domain.label, Modifier.fillMaxWidth())
            }
        }
        HorizontalDivider()
        Text("Invite a member", style = MaterialTheme.typography.titleMedium)
        var email by remember { mutableStateOf("") }
        OutlinedTextField(email, { email = it }, label = { Text("Email address") }, singleLine = true)
        Button(
            enabled = page.status == "Active" && email.contains('@'),
            onClick = {
                send(email.trim())
                email = ""
            },
        ) { Text("Send invitation") }
        (page.notice ?: page.error)?.let { Text(it) }
        HorizontalDivider()
        Settings(options, change)
        InboxSettings(target, page.status == "Active")
        io.huly.android.feature.drive
            .WidgetSetting(target.profile, target.space, options.lock)
        notice?.let { Text(it) }
    }
}

@Composable
private fun Settings(
    options: Options,
    change: (Options) -> Unit,
) {
    Text("Appearance and privacy", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Theme.entries.forEach { theme ->
            FilterChip(
                selected = options.theme == theme,
                onClick = { change(options.copy(theme = theme)) },
                label = { Text(theme.name) },
            )
        }
    }
    Toggle("Compact rows", options.compact) { change(options.copy(compact = it)) }
    Toggle("Block screenshots", options.protect) { change(options.copy(protect = it)) }
    Toggle("Lock when leaving Huly", options.lock) { change(options.copy(lock = it)) }
}

@Composable
private fun Toggle(
    label: String,
    active: Boolean,
    set: (Boolean) -> Unit,
) {
    Surface(onClick = { set(!active) }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Switch(active, onCheckedChange = null)
        }
    }
}

@Composable
internal fun Destinations(
    active: Domain,
    width: Width,
    select: (Domain) -> Unit,
    search: () -> Unit,
    more: () -> Unit,
) {
    val phone = width == Width.Phone
    val tabs = @Composable {
        Domain.entries.take(4).forEach { tab ->
            val picked = tab == active
            val colors = LocalHulyColors.current
            Surface(
                onClick = { select(tab) },
                modifier = Modifier.hulyFocusRing(),
                color = if (picked) colors.accentSubtle else colors.surface2,
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    tab.label,
                    Modifier.padding(horizontal = 6.dp, vertical = 15.dp),
                    style = MaterialTheme.typography.labelLarge,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TextButton(onClick = more) { Text("More") }
    }
    if (phone) {
        Row(
            Modifier
                .fillMaxWidth()
                .paletteSwipe(search)
                .horizontalScroll(rememberScrollState())
                .padding(4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) { tabs() }
    } else {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { tabs() }
    }
}

@Composable
internal fun Detail(
    item: Record?,
    section: Domain,
    client: Collaboration,
    openRelated: (Query) -> Unit,
    close: () -> Unit,
) {
    if (item == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Select an item from ${section.label}")
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            TextButton(onClick = close) { Text("Back to ${section.label}") }
            SelectionContainer { Text(item.displayName(), style = MaterialTheme.typography.headlineLarge) }
            Inspector(item, client, content = { current, writable ->
                ContactDetails(current, client, writable, openRelated)
                RecruitingDetails(current, client, writable, openRelated)
                TimeOffDetails(current, openRelated)
            }) { PropertiesBody(item) }
        }
    }
}

@Composable
internal fun Properties(item: Record?) {
    Column(Modifier.padding(14.dp).verticalScroll(rememberScrollState())) {
        Text("Inspector", style = MaterialTheme.typography.titleLarge)
        if (item != null) {
            Text(item.type, style = monoId)
            Text(item.id, style = monoId)
            val attributes = remember(item) { JSONObject(item.json) }
            listOf("space", "createdBy", "createdOn", "modifiedBy", "modifiedOn", "attachedTo").forEach {
                if (attributes.has(it)) Property(it, attributes.get(it).toString())
            }
        }
    }
}

@Composable
private fun PropertiesBody(item: Record) {
    val fields = remember(item) { JSONObject(item.json) }
    SelectionContainer {
        Column {
            fields.keys().asSequence().sorted().forEach { key ->
                val raw = fields.get(key)
                Property(key, if (raw is JSONObject) raw.toString(2) else raw.toString())
            }
        }
    }
}

@Composable
private fun Property(
    key: String,
    value: String,
) {
    HorizontalDivider(Modifier.padding(vertical = 10.dp))
    Text(key, style = MaterialTheme.typography.titleMedium)
    Text(value, style = MaterialTheme.typography.bodyLarge)
}

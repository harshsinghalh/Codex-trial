package io.openworkspace.android.ui

import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import io.openworkspace.android.*
import io.openworkspace.android.data.Area
import kotlin.math.roundToInt

@Composable private fun <T> Options(values: List<T>, current: T, label: (T) -> String = { it.toString() }, choose: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().selectableGroup()) {
        values.forEach { item ->
            FilterChip(
                item == current, { choose(item) },
                { Text(label(item), style = MaterialTheme.typography.labelMedium) },
                Modifier.heightIn(min = 48.dp)
            )
        }
    }
}

@Composable private fun Dial(label: String, value: Int, range: IntRange, suffix: String, set: (Int) -> Unit) {
    var draft by remember(value) { mutableIntStateOf(value) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text("$draft$suffix", fontFamily = if (LocalLook.current.system) null else Mono, style = MaterialTheme.typography.labelMedium)
    }
    Slider(draft.toFloat(), { draft = it.roundToInt() }, Modifier.semantics { contentDescription = label },
        valueRange = range.first.toFloat()..range.last.toFloat(), steps = range.last - range.first - 1,
        onValueChangeFinished = { set(draft) })
}

@Composable private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Panel(Modifier.fillMaxWidth(), pad = 16) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable private fun Sample(tabs: List<Area>) {
    val style = LocalLook.current
    var active by rememberSaveable { mutableStateOf(Area.Home) }
    val shape = RoundedCornerShape(style.corners.dp)
    Box(Modifier.fillMaxWidth().height((style.height.heightDp + 64).dp).clip(shape)) {
        DockHost(true, tabs, active.takeIf { it in tabs } ?: Area.Home, { active = it }) {
            Box(Modifier.fillMaxSize().drawBehind {
                val dark = style.sky != Sky.Light
                drawRect(Brush.linearGradient(if (dark) listOf(Color(0xff132045),Color(0xff57416b),Color(0xff291f4d))
                    else listOf(Color(0xff9fcbfa),Color(0xffffd6ec),Color(0xffb8acfc))))
                drawCircle(Color(0xfffe8a9e).copy(.72f),size.height*.47f,Offset(size.width*.73f,size.height*.83f))
                drawCircle(Color(0xff247ec0).copy(.56f),size.height*.92f,Offset(size.width*.21f,size.height*1.4f))
                drawCircle(style.color.copy(.76f),size.height*.4f,Offset(size.width*.6f,size.height*.95f))
            }) {
                SeasonLayer(Modifier.matchParentSize())
                Text("Try the bar", Modifier.padding(start = 20.dp, top = 10.dp), style = MaterialTheme.typography.titleMedium,
                    color = if (style.sky == Sky.Light) Ink else Color.White)
            }
        }
    }
}

@Composable internal fun StyleStudio(m: WorkspaceModel, fixed: List<Area>? = null, back: () -> Unit) {
    val look = m.look
    val visible = LocalLook.current
    val choices = if (fixed != null) emptyList() else m.profile?.let { p -> pinnable.filter { it in p.apps } } ?: pinnable
    val tabs = fixed ?: look.destinations(choices)
    var section by rememberSaveable { mutableStateOf("Style") }
    var reset by rememberSaveable { mutableStateOf(false) }
    val scale = LocalDensity.current.fontScale
    if (reset) AlertDialog(
        onDismissRequest = { reset = false }, title = { Text("Reset appearance?") },
        text = { Text("Restore the original colors, tabs and effects on this device.") },
        confirmButton = { TextButton({ m.appearance(Look()); reset = false }) { Text("Restore defaults") } },
        dismissButton = { TextButton({ reset = false }) { Text("Cancel") } }
    )
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val pinned = maxHeight >= 550.dp && scale <= 1.3f
        Column(Modifier.widthIn(max = 610.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tool("Back","Close studio", back)
                Text("Style studio", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton({ reset = true }) { Text("Reset") }
            }
            if (pinned) Box(Modifier.padding(horizontal = 14.dp)) { Sample(tabs) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(25.dp)).background(MaterialTheme.colorScheme.surface.copy(if (visible.solid) 1f else .68f))
                .padding(3.dp).selectableGroup()) {
                listOf("Style","Bar","Effects").forEach { item ->
                    val picked = section == item
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(23.dp))
                        .background(if (picked) visible.color else Color.Transparent)
                        .selectable(picked, role = Role.Tab) { section = item }, contentAlignment = Alignment.Center) {
                        Text(item, style = MaterialTheme.typography.labelLarge, color = if (picked) visible.color.readable else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            key(section) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!pinned) Sample(tabs)
                    if (look.lite || visible.season != look.season || visible.dock != look.dock || visible.motion != look.motion) {
                        Text(when {
                            look.lite -> "Lite mode is on. Glass and motion are paused."
                            look.contrast -> "Higher contrast is on. Glass and effects are paused."
                            look.solid -> "Reduce transparency is on. Glass is paused."
                            else -> "Device power or motion settings limit some effects."
                        }, style = MaterialTheme.typography.bodyMedium)
                    }
                    when (section) {
                        "Style" -> StyleOptions(look, m::appearance)
                        "Bar" -> BarOptions(look, choices, m::appearance)
                        "Effects" -> EffectsOptions(look, m::appearance)
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable private fun StyleOptions(look: Look, save: (Look) -> Unit) {
    Group("Accent color") {
        val title = Accent.entries.find { it.rgb == look.accent }?.name ?: "Custom"
        val hex = "#%06X".format(look.accent)
        Text("$title   $hex", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.selectableGroup()) {
            Accent.entries.forEach { a ->
                val picked = look.accent == a.rgb
                val color = Color(a.rgb or 0xff000000.toInt())
                Box(Modifier.size(48.dp).clip(CircleShape)
                    .selectable(picked, role = Role.RadioButton) { save(look.copy(accent = a.rgb)) }
                    .semantics { contentDescription = a.name + " accent" }.padding(3.dp)
                    .border(if (picked) 2.dp else 1.dp, MaterialTheme.colorScheme.onSurface.copy(if (picked) 1f else .18f), CircleShape)
                    .padding(4.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                    if (picked) Box(Modifier.size(9.dp).background(color.readable, CircleShape))
                }
            }
        }
        var entry by rememberSaveable(hex) { mutableStateOf(hex) }
        val parsed = parseAccent(entry)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(entry, { if (it.length <= 7) entry = it }, Modifier.weight(1f),
                singleLine = true, label = { Text("Hex color") }, isError = parsed == null,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false))
            TextButton({ if (parsed != null) save(look.copy(accent = parsed)) }, enabled = parsed != null && parsed != look.accent) { Text("Apply") }
        }
        if (parsed == null) Text("Enter six digits, such as #80CBFF.", color = MaterialTheme.colorScheme.error)
    }
    Group("Theme") {
        Options(Sky.entries, look.sky, { it.title }) { save(look.copy(sky = it, follow = false)) }
        SwitchRow("Use device theme", look.follow) { save(look.copy(follow = it)) }
        SwitchRow("System font", look.system) { save(look.copy(system = it)) }
    }
    Group("Cards") {
        Options(Finish.entries, look.finish) { save(look.copy(finish = it)) }
        Dial("Corner radius", look.corners, 8..32, " dp") { save(look.copy(corners = it)) }
        SwitchRow("Reduce transparency", look.solid) { save(look.copy(solid = it)) }
        SwitchRow("Higher contrast", look.contrast) { save(look.copy(contrast = it)) }
    }
}

@Composable private fun BarOptions(look: Look, choices: List<Area>, save: (Look) -> Unit) {
    Group("Navigation bar") {
        Options(Dock.entries, look.dock, { if (it == Dock.Liquid) "Liquid glass" else it.name }) { save(look.copy(dock = it)) }
        Options(NavHeight.entries, look.height) { save(look.copy(height = it)) }
        Dial("Side margins", look.inset, 0..32, " dp") { save(look.copy(inset = it)) }
        SwitchRow("Show tab names", look.labels) { save(look.copy(labels = it)) }
        SwitchRow("Slide to select", look.drag) { save(look.copy(drag = it)) }
        SwitchRow("Haptic feedback", look.haptic) { save(look.copy(haptic = it)) }
    }
    if (look.dock != Dock.Solid) Group("Glass") {
        if (Build.VERSION.SDK_INT >= 31) {
            Dial("Blur", look.blur, 0..24, " dp") { save(look.copy(blur = it)) }
            if (look.dock == Dock.Liquid && look.blur > 0) Dial("Lens strength", look.lens, 0..24, "") { save(look.copy(lens = it)) }
        } else Text("This device uses tinted glass. Background blur and magnification need Android 12 or newer.", style = MaterialTheme.typography.bodySmall)
        SwitchRow("Edge glow", look.glow) { save(look.copy(glow = it)) }
    }
    if (choices.isNotEmpty()) Group("Pinned tabs") {
        Text("Home and Apps stay in place. Choose a slot and an app. Unavailable apps stay hidden.", style = MaterialTheme.typography.bodySmall)
        var slot by rememberSaveable { mutableIntStateOf(0) }
        Options(listOf(0,1,2), slot, { (it+1).toString()+" · "+look.pins[it].title }) { slot = it }
        Options(choices, look.pins[slot], { it.title }) { save(look.pin(slot, it)) }
    }
}

@Composable private fun EffectsOptions(look: Look, save: (Look) -> Unit) {
    Group("Seasonal effects") {
        Options(Season.entries, look.season) { save(look.copy(season = it)) }
        if (look.season != Season.Off) {
            Dial("Amount", look.density, 6..36, "") { save(look.copy(density = it)) }
            Options(Tempo.entries, look.tempo) { save(look.copy(tempo = it)) }
            SwitchRow("Only on Home and sign-in", look.homeOnly) { save(look.copy(homeOnly = it)) }
        }
    }
    Group("Motion") {
        Options(Motion.entries, look.motion) { save(look.copy(motion = it)) }
        Text("Calm keeps seasonal decorations still. The editor stays clear in every mode.", style = MaterialTheme.typography.bodyMedium)
    }
    Group("Battery") {
        SwitchRow("Lite mode", look.lite) { save(look.copy(lite = it)) }
        Text("Turn off moving decorations, glass and bounce. Android Battery Saver also does this automatically.", style = MaterialTheme.typography.bodySmall)
    }
}

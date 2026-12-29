// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.calendartime

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateFormat = DateTimeFormatter.ofPattern("EEE, d MMM")

private fun Long.localTime(zone: ZoneId) = Instant.ofEpochMilli(this).atZone(zone)

internal enum class PlanView(
    val label: String,
    val days: Int,
) {
    Day("Day", 1),
    Three("3 days", 3),
    Week("Week", 7),
    Month("Month", 42),
    Agenda("Agenda", 14),
    ;

    fun first(day: LocalDate): LocalDate {
        val monday = TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)
        return when (this) {
            Week -> day.with(monday)
            Month -> day.withDayOfMonth(1).with(monday)
            else -> day
        }
    }

    fun move(
        date: LocalDate,
        step: Long,
    ) = if (this == Month) date.plusMonths(step) else date.plusDays(step * days)
}

@Composable
fun CalendarScreen(
    snapshot: CalendarSnapshot,
    person: String?,
    plan: (@Composable (Long) -> Unit)? = null,
    submit: (Write) -> Unit,
) {
    val today = LocalDate.now(snapshot.zone)
    var anchor by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    val day = LocalDate.ofEpochDay(anchor)
    var view by rememberSaveable { mutableStateOf(PlanView.Day) }
    var editing by remember(snapshot) { mutableStateOf<Meeting?>(null) }
    var creating by remember(snapshot) { mutableStateOf(false) }
    var timeline by rememberSaveable { mutableStateOf(false) }
    val first = view.first(day)
    val agenda by produceState<Agenda?>(null, snapshot, first, view) {
        value = null
        value = withContext(Dispatchers.Default) { snapshot.agenda(first, view.days) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (snapshot.choices.isNotEmpty()) Button(onClick = { creating = true }) { Text("New") }
            plan?.invoke(anchor)
            TextButton(onClick = { anchor = today.toEpochDay() }) { Text("Today") }
            if (view != PlanView.Month && view != PlanView.Agenda) {
                FilterChip(timeline, { timeline = !timeline }, { Text("Timeline") })
            }
            Text(snapshot.zone.id, style = MaterialTheme.typography.labelMedium)
        }
        Options(PlanView.entries.toPersistentList(), view, { it.label }) { view = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ anchor = view.move(day, -1).toEpochDay() }) { Text("Prev") }
            DateButton(anchor) { anchor = it }
            TextButton({ anchor = view.move(day, 1).toEpochDay() }) { Text("Next") }
        }
        val page = agenda
        if (page == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            if (page.invalidRecords > 0) {
                Text("Some calendar records could not be displayed.", color = MaterialTheme.colorScheme.error)
            }
            val period = Period(first.toEpochDay(), view.days, snapshot.zone.id)
            when {
                view == PlanView.Month ->
                    Month(period, page) {
                        anchor = it
                        view = PlanView.Day
                    }
                timeline && view != PlanView.Agenda -> Timeline(period, page) { editing = it }
                else -> AgendaList(period, page) { editing = it }
            }
        }
    }
    if (creating || editing != null) {
        val close: () -> Unit = {
            creating = false
            editing = null
        }
        EventEditor(snapshot, anchor, editing, person, close) {
            submit(it)
            close()
        }
    }
}

internal data class Period(
    val first: Long,
    val days: Int,
    val zoneId: String,
) {
    fun date(index: Int) = LocalDate.ofEpochDay(first + index)

    fun bound(index: Int) = date(index).start(ZoneId.of(zoneId))

    fun entries(
        page: Agenda,
        index: Int,
    ) = page.entries.filter { it.end > bound(index) && it.start < bound(index + 1) }
}

@Composable
private fun AgendaList(
    period: Period,
    page: Agenda,
    edit: (Meeting) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
        repeat(period.days) { index ->
            val entries = period.entries(page, index)
            val conflicts = layout(entries).filter { it.columns > 1 }.map { it.item }.toSet()
            if (period.days > 1) {
                item {
                    Text(
                        period.date(index).format(dateFormat),
                        Modifier.padding(vertical = 10.dp),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (entries.isEmpty()) {
                item {
                    Text(
                        "No events scheduled",
                        Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(entries) { meeting ->
                MeetingCard(period, index, meeting, meeting in conflicts) { edit(meeting) }
            }
        }
    }
}

@Composable
private fun MeetingCard(
    period: Period,
    index: Int,
    m: Meeting,
    overlaps: Boolean,
    edit: () -> Unit,
) {
    val zone = ZoneId.of(period.zoneId)
    val left = if (m.start < period.bound(index)) "Earlier" else timeFormat.format(m.start.localTime(zone))
    val right = if (m.end >= period.bound(index + 1)) "24:00" else timeFormat.format(m.end.localTime(zone))
    val time = if (m.allDay) "All day" else "$left – $right"
    val marker = if (overlaps) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .clickable(enabled = m.editable, onClick = edit)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(4.dp).height(44.dp).background(marker, RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f)) {
            Text(time, style = MaterialTheme.typography.labelMedium)
            Text(m.title, style = MaterialTheme.typography.titleMedium)
            MeetingLocation(m.location)
            val tags =
                listOfNotNull(
                    if (overlaps) "Overlaps" else null,
                    if (m.recurring && !m.busyOnly) "Repeats" else null,
                    if (!m.editable && !m.busyOnly) "Read only" else null,
                )
            if (tags.isNotEmpty()) Text(tags.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun MeetingLocation(location: String) {
    val links = androidx.compose.ui.platform.LocalUriHandler.current
    val uri = android.net.Uri.parse(location.trim())
    val safe = uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null
    if (safe) {
        var missing by remember(location) { mutableStateOf(false) }
        TextButton(onClick = {
            try {
                links.openUri(uri.toString())
            } catch (_: IllegalArgumentException) {
                missing = true
            }
        }) { Text(if (missing) "No browser available" else "Join · " + uri.host) }
    } else if (location.isNotBlank()) {
        Text(location)
    }
}

@Composable
internal fun DateButton(
    day: Long,
    change: (Long) -> Unit,
) {
    val value = LocalDate.ofEpochDay(day)
    val context = LocalContext.current
    TextButton({
        DatePickerDialog(
            context,
            { _, y, m, d -> change(LocalDate.of(y, m + 1, d).toEpochDay()) },
            value.year,
            value.monthValue - 1,
            value.dayOfMonth,
        ).show()
    }) { Text(value.format(DateTimeFormatter.ofPattern("d MMM yyyy"))) }
}

@Composable
private fun Moment(
    label: String,
    stamp: Long,
    zone: String,
    allDay: Boolean,
    change: (ZonedDateTime) -> Unit,
) {
    val value = stamp.localTime(ZoneId.of(zone))
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.width(48.dp))
        DateButton(value.toLocalDate().toEpochDay()) {
            change(ZonedDateTime.of(LocalDate.ofEpochDay(it), value.toLocalTime(), value.zone))
        }
        if (!allDay) {
            TextButton({
                TimePickerDialog(
                    context,
                    { _, h, m -> change(value.with(LocalTime.of(h, m))) },
                    value.hour,
                    value.minute,
                    true,
                ).show()
            }) { Text(value.format(timeFormat)) }
        }
    }
}

@Composable
internal fun <T> Options(
    items: kotlinx.collections.immutable.PersistentList<T>,
    selected: T,
    label: (T) -> String,
    choose: (T) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { v -> FilterChip(v == selected, { choose(v) }, { Text(label(v)) }) }
    }
}

private const val MINUTE = 60000L

@androidx.compose.runtime.Stable
private class EventForm(
    val calendar: CalendarSnapshot,
    day: Long,
    val item: Meeting?,
) {
    val zone get() = calendar.zone
    var title by mutableStateOf(item?.title.orEmpty())
    var location by mutableStateOf(item?.location.orEmpty())
    var guests by mutableStateOf(item?.guests?.joinToString(", ").orEmpty())
    var source by mutableStateOf(item?.slot?.calendar ?: calendar.choices.first().id)
    var allDay by mutableStateOf(item?.allDay ?: false)
    var start by mutableStateOf(item?.start?.localTime(zone) ?: LocalDate.ofEpochDay(day).atTime(9, 0).atZone(zone))
    var end by mutableStateOf(
        item?.end?.localTime(zone)?.let { if (allDay) it.minusDays(1) else it } ?: start.plusHours(1),
    )
    var repeat by mutableStateOf<Frequency?>(null)
    var count by mutableStateOf("")
    var reminders by mutableStateOf(item?.reminders?.toList() ?: listOf(1800000L))
    var series by mutableStateOf(false)
    var cancel by mutableStateOf(false)
    var invalid by mutableStateOf(false)
    val from get() = (if (allDay) start.toLocalDate().atStartOfDay(zone) else start).toInstant().toEpochMilli()
    val to get() = (if (allDay) end.toLocalDate().plusDays(1).atStartOfDay(zone) else end).toInstant().toEpochMilli()

    fun selectSeries(value: Boolean) {
        val m = requireNotNull(item)
        series = value
        start = m.start.localTime(zone)
        end = m.end.localTime(zone).let { if (allDay) it.minusDays(1) else it }
    }

    fun write(person: String?): Write {
        val limit = count.takeIf { repeat != null && it.isNotBlank() }?.toInt()
        val people = if (guests == item?.guests?.joinToString(", ")) null else guests.split(',')
        val draft = EventDraft(title, from, to, allDay, location, reminders, repeat, limit, people)
        return if (item == null) calendar.create(source, draft, person) else calendar.revise(item, draft, series)
    }
}

@Composable
private fun EventFields(form: EventForm) {
    val m = form.item
    if (m == null) {
        Text("Private event", style = MaterialTheme.typography.labelMedium)
        val choices = form.calendar.choices
        Options(
            choices
                .map {
                    it.id
                }.toPersistentList(),
            form.source,
            { id -> choices.first { it.id == id }.label },
        ) { form.source = it }
    }
    OutlinedTextField(form.title, { form.title = it }, label = { Text("Title") }, singleLine = true)
    OutlinedTextField(form.location, { form.location = it }, label = { Text("Location") }, singleLine = true)
    OutlinedTextField(form.guests, { form.guests = it }, label = { Text("Guest emails, separated by commas") })
    if (m?.recurring == true && !m.override) {
        Options(
            listOf(false, true).toPersistentList(),
            form.series,
            { if (it) "Series" else "This event" },
            form::selectSeries,
        )
    }
    if (form.series) {
        Text("Shared details only. Previously edited occurrences keep their own details.")
    } else {
        ScheduleFields(form)
    }
    Text("Reminder", style = MaterialTheme.typography.labelLarge)
    val times =
        listOf(emptyList(), listOf(300000L), listOf(900000L), listOf(1800000L), listOf(3600000L), form.reminders)
    Options(times.distinct().toPersistentList(), form.reminders, { values ->
        if (values.isEmpty()) "None" else values.joinToString { "${it / MINUTE} min" }
    }) { form.reminders = it }
    if (m?.recurring == true && !form.series) TextButton({ form.cancel = true }) { Text("Cancel this occurrence") }
    if (form.invalid) Text("No applicable changes. Check your entries.", color = MaterialTheme.colorScheme.error)
}

@Composable
private fun ScheduleFields(form: EventForm) {
    if (form.item == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(form.allDay, { form.allDay = it })
            Text("All day")
        }
    }
    Moment("Start", form.from, form.zone.id, form.allDay) {
        val delta = Duration.between(form.start, it)
        form.start = it
        form.end = form.end.plus(delta)
    }
    Moment("End", form.end.toInstant().toEpochMilli(), form.zone.id, form.allDay) { form.end = it }
    if (form.to <= form.from) Text("End must follow start", color = MaterialTheme.colorScheme.error)
    if (form.item == null) {
        Text("Repeat", style = MaterialTheme.typography.labelLarge)
        val options = (listOf(null) + Frequency.entries).toPersistentList()
        Options(options, form.repeat, { it?.name?.lowercase()?.replaceFirstChar(Char::uppercase) ?: "Never" }) {
            form.repeat =
                it
        }
        if (form.repeat != null) {
            OutlinedTextField(
                form.count,
                { form.count = it },
                label = { Text("Number of events (optional)") },
                singleLine = true,
            )
        }
    }
}

@Composable
private fun EventEditor(
    calendar: CalendarSnapshot,
    day: Long,
    m: Meeting?,
    person: String?,
    close: () -> Unit,
    save: (Write) -> Unit,
) {
    val form = remember(calendar, m) { EventForm(calendar, day, m) }
    AlertDialog(onDismissRequest = close, title = { Text(if (m == null) "New event" else "Edit event") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            EventFields(form)
        }
    }, dismissButton = { TextButton(close) { Text("Close") } }, confirmButton = {
        Button(onClick = {
            try {
                save(form.write(person))
            } catch (_: IllegalArgumentException) {
                form.invalid = true
            }
        }, enabled = form.title.isNotBlank() && form.to > form.from) { Text("Save") }
    })
    if (form.cancel && m != null) {
        AlertDialog(
            onDismissRequest = { form.cancel = false },
            title = { Text("Cancel this occurrence?") },
            text = { Text("Other meetings in the series will stay on the calendar.") },
            confirmButton = {
                TextButton({
                    try {
                        save(calendar.revise(m, null))
                    } catch (
                        _: IllegalArgumentException,
                    ) {
                        form.invalid = true
                        form.cancel = false
                    }
                }) { Text("Confirm cancellation") }
            },
            dismissButton = { TextButton({ form.cancel = false }) { Text("Keep event") } },
        )
    }
}

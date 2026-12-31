package io.openworkspace.android.data

import org.json.JSONObject

enum class TaskView(val label: String) {
    All("All"), Open("Open"), Today("Today"), Starred("Starred"), Overdue("Overdue"),
    Upcoming("Upcoming"), Pending("Pending"), Assigned("Assigned"), Shared("Shared"),
    Undated("No due date"), Done("Completed");
    val wire get() = name.lowercase()
}

data class TaskInfo(
    val list: String,
    val parent: String?,
    val starred: Boolean,
    val due: String?,
    val manage: Boolean,
    val steps: Int
)

fun JSONObject.asTask(): Item {
    val state = string("state")
    val date = optJSONObject("due")
    val steps = optJSONObject("steps")
    val info = TaskInfo(string("list"), text("parent"), optBoolean("starred"), date?.text("date"),
        text("access") == "manage", steps?.optInt("total") ?: 0)
    val bits = buildList {
        add(state.replaceFirstChar { it.titlecase() })
        if (info.starred) add("Starred")
        if (info.parent != null) add("Subtask")
        if (info.steps > 0) add("${steps?.optInt("done")} of ${info.steps} steps")
        if (optBoolean("overdue")) add("Overdue")
        if (info.due != null) add(listOfNotNull(info.due, date?.text("time"), date?.text("timeZone")).joinToString(" "))
        optJSONObject("assignedTo")?.text("name")?.let { add(it) }
    }
    return Item(string("id"), string("title"), bits.joinToString(" · "), state,
        editable = text("access") in setOf("edit", "manage"), body = text("notes"),
        version = getLong("version"), task = info)
}

// Keep text within server limits without splitting a supplementary Unicode character.
fun String.limitForInput(max: Int): String {
    if (length <= max) return this
    val end = if (max > 0 && this[max - 1].isHighSurrogate() && this[max].isLowSurrogate()) max - 1 else max
    return substring(0, end)
}

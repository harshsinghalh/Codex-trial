package io.openworkspace.android.data

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

enum class FileFilter(val label: String, val location: String? = null) {
    All("My Drive"),
    Shared("Shared with me", "shared-with-me"),
    Starred("Starred"),
    Trash("Trash")
}

fun messageRow(data: JSONObject): Item {
    val gone = data.optJSONObject("removed") != null || data.optBoolean("removed")
    val files = data.optJSONArray("files")?.objects().orEmpty().map {
        if (it.text("state") == "ok") it.text("name") ?: "Attachment" else "Attachment unavailable"
    }
    val reactions = data.optJSONArray("reactions")?.objects().orEmpty()
    val display = if (gone) {
        "Message removed"
    } else {
        buildList {
            data.text("text")?.let { add(it) }
            addAll(files)
            if (reactions.isNotEmpty())add(reactions.joinToString("  ") { it.string("emoji") + " " + it.getInt("count") })
        }.joinToString("\n").ifEmpty { "View this message on the web" }
    }
    return Item(
        data.string("id"),
        data.getJSONObject("sender").text("name") ?: "Workspace member",
        java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM, java.time.format.FormatStyle.SHORT)
            .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(data.getLong("sentAt"))),
        type = if (gone)"removed" else "message",
        body = display,
        thread = data.text("thread"),
        mine = reactions.filter { it.optBoolean("mine") }.map { it.string("emoji") }.toSet()
    )
}

fun Change.payload(): JSONObject = when (op) {
    Op.UpdateFile -> when (extra) {
        "star", "unstar" -> json("id" to id, "starred" to (extra == "star"))
        "move" -> json("id" to id, "folder" to (value ?: JSONObject.NULL))
        else -> json("id" to id, "name" to value)
    }
    Op.Trash, Op.Restore -> json("id" to id)
    Op.Copy -> json("id" to id, "name" to value)
    Op.Revoke -> json("id" to id, "subject" to json("kind" to extra, "id" to value))
    Op.CreateList -> json("title" to value)
    Op.RenameList -> json("list" to id, "title" to value, "expectedVersion" to version)
    Op.DeleteTask, Op.DeclineTask -> json("item" to id)
    Op.AcceptTask -> json("item" to id, "expectedVersion" to version)
    Op.UpdateTask -> json("item" to id, "expectedVersion" to version).also { body ->
        when (extra) {
            "star", "unstar" -> body.put("starred", extra == "star")
            "due" -> body.put("due", LocalDate.parse(requireNotNull(value)).toString())
            "clearDue" -> body.put("due", JSONObject.NULL)
            "edit" -> body.put("title", value).put("notes", secondary)
            else -> body.put("title", value)
        }
    }
    Op.Reaction, Op.RemoveReaction -> json("conversation" to id, "message" to extra, "emoji" to value)
    Op.Seen -> json("conversation" to id, "message" to value, "thread" to extra)
    Op.CreateEvent -> {
        val day = LocalDate.parse(secondary)
        json("title" to value, "time" to json("kind" to "allDay", "start" to day.toString(), "end" to day.plusDays(1).toString()))
    }
    Op.CreateContact -> json("contact" to json("name" to json("full" to value), "emails" to if (secondary.isBlank()) null else JSONArray().put(secondary)))
    Op.CreateMeeting, Op.CreateProject, Op.CreateForm -> json("title" to value)
    Op.CreateSite -> json("name" to value)
    Op.MarkMail -> json("mailbox" to id, "messages" to JSONArray().put(value), "seen" to (extra == "seen"))
    Op.DraftMail -> json("mailbox" to id, "subject" to value, "text" to secondary)
    else -> throw InvalidReply()
}

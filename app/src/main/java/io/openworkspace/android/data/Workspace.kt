package io.openworkspace.android.data

import io.openworkspace.android.auth.Session
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

enum class Area(val title: String, val needs: Op? = null) {
    Home("Home"),
    Drive("Drive", Op.Files),
    Tasks("Tasks", Op.Tasks),
    Chat("Chat", Op.Chats),
    Inbox("Notifications", Op.Notices),
    Calendar("Calendar", Op.Calendar),
    Projects("Projects", Op.Projects),
    People("Contacts", Op.People),
    Mail("Mail", Op.Mail),
    Search("Knowledge search", Op.Search),
    Meetings("Meetings", Op.Meetings),
    Approvals("Approvals", Op.Approvals),
    Forms("Forms", Op.Forms),
    Sites("Sites", Op.Sites),
    Flows("Flows", Op.Flows),
    Apps("Apps"),
    Settings("Settings"),
    Messages("Conversation", Op.Messages),
    Letters("Mailbox", Op.Letters),
    Thread("Mail thread", Op.Thread),
    Access("File access", Op.Access),
    Linked("Shared file", Op.ById),
    Drives("Shared drives", Op.Drives),
    Versions("Version history", Op.Versions),
    Progress("Progress updates", Op.Progress),
    TaskLists("Task lists", Op.TaskLists),
    Directory("Share with", Op.Directory)
}
data class Page(
    val area: Area = Area.Home,
    val id: String? = null,
    val name: String = area.title,
    val query: String = "",
    val writable: Boolean = false,
    val extra: String? = null,
    val filter: FileFilter = FileFilter.All,
    val taskView: TaskView = TaskView.All
)
data class Item(
    val id: String,
    val title: String,
    val detail: String = "",
    val type: String = "",
    val role: String? = null,
    val editable: Boolean = false,
    val body: String? = null,
    val version: Long? = null,
    val thread: String? = null,
    val mine: Set<String> = emptySet(),
    val task: TaskInfo? = null
)
data class Results(val items: List<Item> = emptyList(), val cursor: String? = null, val note: String? = null)
data class Profile(val org: String, val name: String, val role: String?, val ops: Set<Op>) {
    val apps = Area.entries.filter {
        it.ordinal in Area.Drive.ordinal..Area.Flows.ordinal &&
            it.needs in ops && (it != Area.Chat || Op.Messages in ops)
    }
}
data class Change(
    val op: Op,
    val id: String? = null,
    val value: String? = null,
    val extra: String? = null,
    val nonce: String = UUID.randomUUID().toString(),
    val secondary: String = "",
    val version: Long? = null
)
private fun date(instant: Instant) = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    .withZone(ZoneId.systemDefault()).format(instant)
private fun JSONObject.date(name: String) = date(Instant.ofEpochMilli(getLong(name)))
private fun JSONObject.details(vararg keys: String) = keys.mapNotNull { text(it) }.joinToString(" · ")

class Workspace(val session: Session) {
    fun bootstrap(): Profile {
        val ops = session.discover()
        val org = query(Op.Organization)
        return Profile(org.string("id"), org.string("name"), org.text("role"), ops)
    }
    private fun query(op: Op, vararg args: Pair<String, Any?>) = session.call(op, json(*args), true) as? JSONObject ?: throw InvalidReply()
    private fun list(op: Op, vararg args: Pair<String, Any?>) = (session.call(op, json(*args), true) as? JSONArray)?.objects() ?: throw InvalidReply()
    fun taskDetail(id: String): Item {
        val task = query(Op.TaskDetails, "item" to id).asTask()
        if (task.id != id) throw InvalidReply()
        return task
    }
    fun linkedFile(id: String): Item? {
        val file = list(Op.ById, "ids" to JSONArray().put(id)).singleOrNull() ?: return null
        if (file.string("id") != id)throw InvalidReply()
        val role = file.string("role")
        return Item(id, file.string("name"), role + " · " + file.date("modifiedAt"), file.string("kind"), role, role in setOf("manager", "editor"))
    }

    fun load(p: Page, cursor: String? = null): Results {
        val id = p.id
        val q = p.query.takeIf { it.isNotBlank() }
        val offset = cursor?.toIntOrNull() ?: 0
        return when (p.area) {
            Area.Apps, Area.Settings -> Results()
            Area.Linked -> {
                val linked=linkedFile(requireNotNull(id))
                Results(listOfNotNull(linked), note=if(linked==null)"The file is unavailable or access was removed." else null)
            }
            Area.Home, Area.Drive -> {
                if (Op.Files !in session.allowed)return Results()
                val recent = p.area == Area.Home
                val folder = if (recent || q != null || p.filter != FileFilter.All)null else id ?: JSONObject.NULL
                val r = query(
                    Op.Files,
                    "folder" to folder,
                    "location" to p.filter.location,
                    "starred" to if (p.filter == FileFilter.Starred) true else null,
                    "trashed" to if (p.filter == FileFilter.Trash) true else null,
                    "q" to q,
                    "sort" to if (recent)"modifiedAt" else "name",
                    "cursor" to cursor,
                    "limit" to if (recent)5 else 40
                )
                Results(
                    r.rows("files").map {
                        val role = it.string("role")
                        Item(
                            it.string("id"),
                            it.string("name"),
                            role + " · " + it.date("modifiedAt"),
                            it.string("kind"),
                            role,
                            role in listOf("manager", "editor")
                        )
                    },
                    if (recent)null else r.text("nextCursor")
                )
            }
            Area.TaskLists -> Results(list(Op.TaskLists).map {
                val access = it.string("access")
                Item(it.string("id"), it.string("title"), if (it.optBoolean("primary")) "My tasks" else access,
                    type = "list", editable = access in setOf("manage", "write"), version = it.getLong("version"),
                    role = access)
            })
            Area.Tasks -> {
                val rows = query(Op.Tasks, "view" to p.taskView.wire, "list" to p.id).rows("items")
                Results(rows.map { it.asTask() })
            }
            Area.Inbox -> {
                val r = query(Op.Notices, "before" to cursor, "limit" to 30)
                Results(
                    r.rows("notifications").map {
                        Item(
                            it.string("id"),
                            it.string("title"),
                            it.string("app") + " · " + it.date("at"),
                            if (it.isNull("readAt"))"unread" else "read",
                            body = it.text("body")
                        )
                    },
                    r.text("next"),
                    "${r.getInt("unread")} unread"
                )
            }
            Area.Calendar -> {
                val zone = ZoneId.systemDefault()
                val start = LocalDate.now(zone).atStartOfDay(zone)
                val r = query(Op.Calendar, "from" to start.toInstant().toString(), "to" to start.plusDays(14).toInstant().toString(), "timeZone" to zone.id)
                Results(
                    r.rows("occurrences").map {
                        Item(
                            it.string("id"),
                            it.text("title") ?: "Busy",
                            date(Instant.parse(it.string("start"))) + " – " +
                                date(Instant.parse(it.string("end"))),
                            body = it.text("location")
                        )
                    },
                    note = "Next 14 days · ${zone.id}"
                )
            }
            Area.Chat -> Results(
                list(Op.Chats, "limit" to 100).map {
                    val open = it.optJSONObject("may")?.optJSONObject("post")?.optBoolean("allowed") == true
                    val guarded = it.optBoolean("encrypted") || it.text("kind") == "ephemeral"
                    Item(
                        it.string("id"),
                        it.text("name") ?: "Conversation",
                        "${it.string("kind")} · ${it.getInt("unread")} unread",
                        if (guarded)"protected" else "chat",
                        editable = open && !guarded && !it.optBoolean("blockedByMe") && !it.optBoolean("peerDeparted")
                    )
                }
            )
            Area.Messages -> {
                val r = if (q == null) {
                    query(Op.Messages, "conversation" to id, "thread" to p.extra, "before" to cursor?.toLongOrNull(), "limit" to 40)
                } else {
                    query(Op.FindMessages, "conversation" to id, "query" to q, "cursor" to cursor, "limit" to 40)
                }
                val messages = r.rows(if (q == null)"messages" else "results")
                val next = if (q != null) {
                    r.text("cursor")
                } else if (r.optBoolean("older")) {
                    messages.firstOrNull()?.getLong("position")?.toString()
                } else {
                    null
                }
                Results(messages.map { messageRow(it) }, next, r.optJSONObject("root")?.let { "Replying to " + (messageRow(it).body ?: "a message") })
            }
            Area.Drives -> Results(list(Op.Drives).map { Item(it.string("id"), it.string("name"), it.string("role"), editable = it.text("role") in listOf("manager", "contentManager", "contributor")) })
            Area.Progress -> Results(
                query(Op.Progress, "projectId" to id).rows("updates").map {
                    Item(it.string("id"), it.string("text"), it.details("health", "at"), body = it.details("help", "next"))
                }
            )
            Area.Versions -> Results(
                query(Op.Versions, "id" to id).rows("versions").map {
                    Item(it.string("id"), "Version " + it.getLong("versionNumber"), it.date("createdAt"), body = it.text("createdByName") ?: it.text("createdBy"))
                }
            )
            Area.Projects -> Results(
                query(Op.Projects).rows("goals").map {
                    Item(it.string("id"), it.string("title"), it.string("state"), body = it.text("summary"))
                }
            )
            Area.People -> {
                val r = query(Op.People, "query" to q, "after" to cursor, "limit" to 40)
                Results(
                    r.rows("contacts").map {
                        val n = it.getJSONObject("name")
                        val emails = it.optJSONArray("emails") ?: JSONArray()
                        Item(
                            it.string("id"),
                            n.text("full") ?: n.details("given", "family").ifBlank { "Contact" },
                            it.details("company", "jobTitle"),
                            body = (0 until emails.length()).joinToString("\n") { i -> emails.getString(i) }
                        )
                    },
                    r.text("next")
                )
            }
            Area.Search -> {
                if (q == null)return Results()
                val r = query(Op.Search, "query" to q, "limit" to 20, "cursor" to cursor)
                Results(
                    r.rows("passages").map {
                        Item(it.string("id"), it.getJSONObject("resource").string("type"), it.date("updatedAt"), body = it.string("text"))
                    },
                    r.text("nextCursor")
                )
            }
            Area.Approvals -> {
                val r = query(Op.Approvals, "view" to "awaiting_me", "offset" to offset, "limit" to 30)
                val items = r.rows("items").map { Item(it.string("id"), it.string("title"), it.details("kind", "status", "currentStepLabel"), body = it.text("summary")) }
                Results(
                    items,
                    if (r.optBoolean("hasMore") && items.isNotEmpty())(offset + items.size).toString() else null,
                    "Awaiting your review · Decide in the web app"
                )
            }
            Area.Mail -> Results(
                query(Op.Mail).rows("mailboxes").map {
                    Item(it.string("address"), it.text("name") ?: it.string("address"), it.string("address"))
                }
            )
            Area.Letters -> {
                val r = query(Op.Letters, "mailbox" to id, "text" to q, "position" to offset, "limit" to 25)
                val rows = r.rows("messages").map { Item(it.string("id"), it.text("subject") ?: "(No subject)", it.text("preview").orEmpty()) }
                val next = offset + rows.size
                Results(rows, if (rows.isEmpty() || next >= r.getInt("total"))null else next.toString())
            }
            Area.Thread -> Results(
                query(Op.Thread, "mailbox" to p.extra, "message" to id).rows("messages").map {
                    Item(it.string("id"), it.text("subject") ?: "(No subject)", body = it.text("text") ?: it.text("preview"))
                }
            )
            Area.Meetings -> Results(
                query(Op.Meetings, "limit" to 50).rows("meetings").map {
                    Item(it.string("id"), it.text("title") ?: "Meeting", it.details("code", "timeZone"))
                },
                note = "Meeting details · Up to 50 entries"
            )
            Area.Forms -> Results(
                query(Op.Forms).rows("forms").map {
                    Item(it.string("id"), it.string("title"), it.details("status", "role"), body = it.text("description"))
                }
            )
            Area.Sites -> Results(list(Op.Sites).map { Item(it.string("id"), it.string("name"), it.text("address").orEmpty()) })
            Area.Flows -> Results(list(Op.Flows).map { Item(it.string("id"), it.string("name"), if (it.getBoolean("enabled"))"Enabled" else "Off") })
            Area.Access -> {
                val r = query(Op.Access, "id" to id)
                Results(
                    r.rows("grants").map { row ->
                        val subject = row.getJSONObject("subject")
                        Item(subject.details("kind", "id"), subject.details("kind", "id"), row.string("role"), subject.string("kind"), body = subject.string("id"))
                    },
                    note = "Owner · ${r.string("owner")}"
                )
            }
            Area.Directory -> {
                if (q == null)return Results()
                val r = query(Op.Directory, "query" to q, "kinds" to JSONArray().put("person"), "offset" to offset, "limit" to 30)
                val rows = r.rows("results").filter { it.optBoolean("active", true) }.map {
                    Item(it.string("id"), it.string("name"), it.text("email") ?: it.string("id"))
                }
                Results(rows, if (rows.isNotEmpty() && r.optBoolean("more"))(offset + rows.size).toString() else null)
            }
        }
    }
    enum class Mutation { Applied, CompletedEarlier }

    fun change(action: Change): Mutation {
        val data = when (action.op) {
            Op.Folder -> json("name" to action.value, "folder" to action.id)
            Op.CreateDoc -> json("name" to action.value, "kind" to action.extra, "folder" to action.id)
            Op.Grant -> json("id" to action.id, "subject" to json("kind" to "user", "id" to action.value), "role" to "viewer")
            Op.AddTask -> json("title" to action.value, "list" to action.id, "parent" to action.extra,
                "notes" to action.secondary.takeIf { it.isNotBlank() })
            Op.Complete -> json("item" to action.id, "steps" to "leave")
            Op.Reopen -> json("item" to action.id)
            Op.MarkRead -> json("ids" to JSONArray().put(action.id), "read" to (action.extra != "unread"))
            Op.Send -> json("conversation" to action.id, "id" to action.nonce, "thread" to action.extra, "text" to action.value)
            else -> action.payload()
        }
        val result = try {
            session.call(action.op, data, key = action.nonce) as? JSONObject ?: throw InvalidReply()
        } catch (_: AlreadyCompleted) {
            return Mutation.CompletedEarlier
        }
        when (action.op) {
            Op.MarkRead -> result.getJSONArray("changed")
            Op.Grant -> result.getJSONArray("grants")
            Op.Complete -> check(result.getJSONObject("item").string("id") == action.id)
            Op.DeleteTask -> check(result.string("item") == action.id && result.getBoolean("deleted"))
            Op.RenameList, Op.AcceptTask, Op.DeclineTask, Op.Reopen -> check(result.string("id") == action.id)
            Op.Revoke -> result.getJSONArray("grants")
            Op.Seen -> check(result.string("conversation") == action.id)
            Op.MarkMail -> check(result.getBoolean("seen") == (action.extra == "seen"))
            Op.DraftMail -> check(result.has("draft"))
            Op.CreateMeeting -> result.getJSONObject("meeting").string("id")
            Op.Reaction, Op.RemoveReaction -> check(result.string("id") == action.extra)
            Op.UpdateTask, Op.UpdateFile, Op.Trash, Op.Restore -> check(result.string("id") == action.id)
            else -> result.string("id")
        }
        return Mutation.Applied
    }
}

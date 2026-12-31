package io.openworkspace.android

import io.openworkspace.android.auth.*
import io.openworkspace.android.data.*
import io.openworkspace.android.data.FileFilter
import io.openworkspace.android.editor.*
import io.openworkspace.android.live.*
import io.openworkspace.android.transfer.Tus
import java.io.*
import java.util.UUID
import java.util.concurrent.*
import kotlinx.coroutines.*
import org.json.JSONObject

/** A real loopback deployment, isolated from any personal workspace. */
object Integration {
    @JvmStatic fun main(args: Array<String>) {
        var passed = 0
        var errors = 0
        fun test(label: String, block: () -> Unit) {
            try {
                block()
                passed++
                println("PASS $label")
            } catch (e: Exception) {
                errors++
                val detail = if (e is Failure)"${e.status} ${e.code}" else e.javaClass.simpleName
                println("FAIL $label $detail ${e.stackTrace.firstOrNull{it.className.startsWith("io.openworkspace")}?.lineNumber}")
            }
        }
        val dir = File(args.single())
        fun command(line: String, response: String? = null): String {
            val inbox = dir.resolve("fixture.in")
            check(!inbox.exists())
            val temp = dir.resolve("input.new")
            temp.writeText(line)
            check(temp.renameTo(inbox))
            if (response == null)return ""
            val f = dir.resolve("$response.tmp")
            repeat(300) {
                if (f.exists())return f.readText().also { check(f.delete()) }
                Thread.sleep(100)
            }
            error("Fixture timeout")
        }
        val store = MemoryStore()
        val client = httpClient()
        val login = Login(store, client, CALLBACK, true)
        val origin = login.probe("http://127.0.0.1:4999")
        val attempt = login.begin(origin)
        val raw = command(attempt.authorization().toString(), "callback")
        val first = login.finish(raw)
        test("OAuth authorization, S256 exchange and replay denial") {
            check(first.active)
            check(runCatching { login.finish(raw) }.exceptionOrNull() is InvalidReturn)
        }
        val s = checkNotNull(login.restore())
        val repo = Workspace(s)
        val before = store.read("grant")!!.string("refresh")
        val profile = repo.bootstrap()
        test("Process restoration and refresh rotation") { check(before != store.read("grant")!!.string("refresh")) }
        test("Caller catalog") { check(profile.ops.size == Op.entries.size) }
        val suffix = UUID.randomUUID().toString().take(8)
        fun load(area: Area, id: String? = null, q: String = "") = repo.load(Page(area, id, query = q)).items
        for (area in listOf(Area.Home) + profile.apps) {
            test("Read $area") {
                val results = load(area, q = if (area == Area.Search)"Launch" else "")
                if (area in setOf(Area.Home, Area.Drive, Area.Tasks, Area.Chat, Area.Calendar, Area.People, Area.Projects, Area.Meetings, Area.Forms, Area.Sites, Area.Flows))check(results.isNotEmpty())
            }
        }
        val files = load(Area.Drive)
        val doc = files.single { it.title == "Launch notes" }
        val reader = files.single { it.title == "Reading list" }
        val folder = files.single { it.title == "Design reviews" }
        test("Nested file list") { check(load(Area.Drive, folder.id).any { it.title == "Field report" }) }
        test("File search") { check(load(Area.Drive, q = "Launch notes").any { it.id == doc.id }) }
        test("File access policy") { check(repo.load(Page(Area.Access, doc.id)).note != null) }
        test("Person directory") { check(load(Area.Directory, q = "Robin").isNotEmpty()) }
        test("Editor grant") {
            check(doc.editable)
            check(Document(s, profile.org, doc, false).grant().access == "edit")
        }
        test("Viewer cannot elevate") { check(!reader.editable && Document(s, profile.org, reader, true).grant().access == "read") }
        test("Prompted read restriction") { check(Document(s, profile.org, doc, true).grant().access == "read") }
        test("Folder creation and readback") {
            repo.change(Change(Op.Folder, value = "Notes $suffix"))
            check(load(Area.Drive, q = "Notes $suffix").any { it.type == "folder" })
        }
        test("Create and share document") {
            repo.change(Change(Op.CreateDoc, folder.id, "Review $suffix", "doc"))
            val created = load(Area.Drive, folder.id).single { it.title == "Review $suffix" }
            repo.change(Change(Op.Grant, created.id, "Robin"))
            check(repo.load(Page(Area.Access, created.id)).items.any { it.detail == "viewer" })
        }
        test("Revoke viewer access") {
            val file = load(Area.Drive, folder.id).single { it.title == "Review $suffix" }
            repo.change(Change(Op.Revoke, file.id, "Robin", "user"))
            check(repo.load(Page(Area.Access, file.id)).items.none { it.body == "Robin" })
        }
        test("Viewer rename denied") {
            val failure = runCatching { repo.change(Change(Op.UpdateFile, reader.id, "Not permitted")) }.exceptionOrNull()
            if (failure is DecisionNeeded) {
                check(command("decline-rename ${failure.id}", "decision") == failure.id)
            } else {
                check(failure is Failure && failure.status in listOf(403, 404))
            }
            check(load(Area.Drive).any { it.id == reader.id && it.title == "Reading list" })
        }
        test("Shared drives and shared-with-me filter") {
            load(Area.Drives)
            check(repo.load(Page(Area.Drive, filter = FileFilter.Shared)).items.any { it.id == reader.id })
        }
        test("Resolve file link with server access check") {
            check(repo.linkedFile(reader.id)?.editable == false)
            check(repo.linkedFile("missing-$suffix") == null)
        }
        test("Version history") {
            load(Area.Versions, doc.id)
        }
        test("Copy, rename, star, move, trash and restore") {
            repo.change(Change(Op.Copy, doc.id, "Duplicate $suffix"))
            val id = load(Area.Drive, q = "Duplicate $suffix").single().id
            repo.change(Change(Op.UpdateFile, id, "Renamed $suffix"))
            check(load(Area.Drive, q = "Renamed $suffix").single().id == id)
            repo.change(Change(Op.UpdateFile, id, extra = "star"))
            check(repo.load(Page(Area.Drive, filter = FileFilter.Starred)).items.any { it.id == id })
            repo.change(Change(Op.UpdateFile, id, extra = "unstar"))
            check(repo.load(Page(Area.Drive, filter = FileFilter.Starred)).items.none { it.id == id })
            repo.change(Change(Op.UpdateFile, id, folder.id, "move"))
            check(load(Area.Drive, folder.id).any { it.id == id })
            repo.change(Change(Op.Trash, id))
            check(repo.load(Page(Area.Drive, filter = FileFilter.Trash)).items.any { it.id == id })
            repo.change(Change(Op.Restore, id))
            check(load(Area.Drive, folder.id).any { it.id == id })
        }
        for ((op, area) in listOf(Op.CreateContact to Area.People, Op.CreateEvent to Area.Calendar, Op.CreateProject to Area.Projects, Op.CreateForm to Area.Forms, Op.CreateSite to Area.Sites, Op.CreateMeeting to Area.Meetings)) {
            test("Create and read $area") {
                val title = "Review $area $suffix"
                val extra = when (area) {
                    Area.Calendar -> java.time.LocalDate.now().plusDays(2).toString()
                    Area.People -> "test-$suffix@example.invalid"
                    else -> ""
                }
                val action = Change(op, value = title, secondary = extra)
                try {
                    repo.change(action)
                } catch (e: DecisionNeeded) {
                    check(op == Op.CreateEvent)
                    check(command("review-calendar ${e.id}", "decision") == e.id)
                    repo.change(action)
                }
                val row = load(area).single { it.title == title }
                if (area == Area.Projects) load(Area.Progress, row.id)
            }
        }
        test("Voice policy lookup") {
            val policy = s.call(Op.Voice, json("use" to "chat.voice", "recognizers" to org.json.JSONArray().put("device")), true) as JSONObject
            check(policy.string("state") in listOf("ready", "unavailable"))
        }
        test("Named task list, rename, expected version and list isolation") {
            repo.change(Change(Op.CreateList, value = "Design $suffix"))
            val list = load(Area.TaskLists).single { it.title == "Design $suffix" }
            check(list.editable && list.version != null)
            val rename = Change(Op.RenameList, list.id, "Delivery $suffix", version = list.version)
            repo.change(rename)
            check(load(Area.TaskLists).single { it.id == list.id }.title == rename.value)
            val stale = runCatching { repo.change(rename.copy(value = "Stale",nonce = UUID.randomUUID().toString())) }.exceptionOrNull()
            check(stale is Failure && stale.status == 409)
            repo.change(Change(Op.AddTask, list.id, "Design follow-up", secondary = "Read the brief"))
            val item = load(Area.Tasks, list.id).single()
            check(item.task?.list == list.id && item.body == "Read the brief")
        }
        test("Nested task, notes and subtask completion") {
            val title = "Task with steps $suffix"
            repo.change(Change(Op.AddTask, value = title, secondary = "Ready to review"))
            val parent = load(Area.Tasks).single { it.title == title }
            repo.change(Change(Op.AddTask, parent.task!!.list, "Step $suffix", parent.id))
            val child = load(Area.Tasks).single { it.title == "Step $suffix" }
            check(child.task?.parent == parent.id && repo.taskDetail(parent.id).task?.steps == 1)
            repo.change(Change(Op.Complete, child.id))
            check(repo.taskDetail(child.id).type == "done")
            val current = repo.taskDetail(parent.id)
            repo.change(Change(Op.UpdateTask, current.id, title, "edit", secondary = "हिंदी · 日本語 · 🌱", version = current.version))
            check(repo.taskDetail(current.id).body == "हिंदी · 日本語 · 🌱")
        }
        test("Task filters, star and due date removal") {
            val item = load(Area.Tasks).first { it.title == "Task with steps $suffix" }
            repo.change(Change(Op.UpdateTask, item.id, extra = "star", version = item.version))
            check(repo.load(Page(Area.Tasks, taskView = TaskView.Starred)).items.any { it.id == item.id })
            val due = java.time.LocalDate.now().plusDays(3).toString()
            repo.change(Change(Op.UpdateTask, item.id, due, "due", version = repo.taskDetail(item.id).version))
            val updated = repo.taskDetail(item.id)
            check(updated.task?.due == due)
            repo.change(Change(Op.UpdateTask,item.id,extra = "clearDue",version = updated.version))
            check(repo.taskDetail(item.id).task?.due == null)
            for (v in TaskView.entries) repo.load(Page(Area.Tasks,taskView = v))
        }
        test("Confirm and decline separately proposed private tasks") {
            for (accept in listOf(true,false)) {
                val row = s.call(Op.AddTask, json("title" to "Proposal $accept $suffix", "proposed" to true),
                    key = UUID.randomUUID().toString()) as JSONObject
                val id = row.string("id")
                check(row.string("state") == "pending")
                val op = if (accept) Op.AcceptTask else Op.DeclineTask
                repo.change(Change(op,id,version=row.getLong("version")))
                check(repo.load(Page(Area.Tasks, taskView=TaskView.Pending)).items.none { it.id==id })
                check(load(Area.Tasks).any { it.id == id && it.type == "open" } == accept)
            }
        }
        test("Repeated create uses one idempotency key and private delete has readback") {
            val create = Change(Op.AddTask,value = "Repeated $suffix")
            check(repo.change(create) == Workspace.Mutation.Applied)
            repeat(5) { check(repo.change(create) == Workspace.Mutation.CompletedEarlier) }
            val row = load(Area.Tasks).single { it.title == create.value }
            val remove = Change(Op.DeleteTask,row.id)
            val pending = runCatching { repo.change(remove) }.exceptionOrNull()
            check(pending is DecisionNeeded)
            check(load(Area.Tasks).any { it.id == row.id })
            check(command("review-delete ${pending.id}", "decision") == pending.id)
            check(repo.change(remove) == Workspace.Mutation.Applied)
            check(load(Area.Tasks).none { it.id == row.id })
        }
        test("Task lifecycle") {
            val title = "Verify $suffix"
            repo.change(Change(Op.AddTask, value = title))
            val task = load(Area.Tasks).single { it.title == title }
            check(task.editable)
            val edit = Change(Op.UpdateTask, task.id, "Edited $suffix", version = checkNotNull(task.version))
            repo.change(edit)
            check(load(Area.Tasks).single { it.id == task.id }.title == edit.value)
            val stale = runCatching { repo.change(edit.copy(value = "Stale", nonce = UUID.randomUUID().toString())) }.exceptionOrNull()
            check(stale is Failure && stale.status == 409)
            repo.change(Change(Op.Complete, task.id))
            check(load(Area.Tasks).any { it.id == task.id && it.type == "done" })
            repo.change(Change(Op.Reopen, task.id))
            check(load(Area.Tasks).any { it.id == task.id && it.type != "done" })
        }
        test("Chat with policy review") {
            val room = load(Area.Chat).first { it.title == "Design studio" }
            check(room.editable)
            check(load(Area.Messages, room.id).isNotEmpty())
            val change = Change(Op.Send, room.id, "Review ready $suffix")
            try {
                repo.change(change)
            } catch (e: DecisionNeeded) {
                check(command("review-chat ${e.id}", "decision") == e.id)
                repo.change(change)
            }
            check(load(Area.Messages, room.id).count { it.body == change.value } == 1)
        }
        test("Threaded chat and search") {
            val room = load(Area.Chat).first { it.title == "Design studio" }.id
            val root = load(Area.Messages, room).single { it.body == "Review ready $suffix" }
            val reply = Change(Op.Send, room, "Reply $suffix", root.id)
            try {
                repo.change(reply)
            } catch (e: DecisionNeeded) {
                check(command("review-chat ${e.id}", "decision") == e.id)
                repo.change(reply)
            }
            check(repo.load(Page(Area.Messages, room, extra = root.id)).items.any { it.body == reply.value })
            check(load(Area.Messages, room, "Review").any { it.id == root.id })
        }
        test("Reaction and read cursor") {
            val room = load(Area.Chat).first { it.title == "Design studio" }.id
            val root = load(Area.Messages, room).last()
            repo.change(Change(Op.Reaction, room, "👍", root.id))
            check("👍" in load(Area.Messages, room).single { it.id == root.id }.mine)
            repo.change(Change(Op.RemoveReaction, room, "👍", root.id))
            check("👍" !in load(Area.Messages, room).single { it.id == root.id }.mine)
            repo.change(Change(Op.Seen, room, root.id))
        }
        test("Notification read state") {
            val id = command("seed-notice", "notice")
            check(load(Area.Inbox).any { it.id == id && it.type == "unread" })
            repo.change(Change(Op.MarkRead, id))
            check(load(Area.Inbox).any { it.id == id && it.type == "read" })
            repo.change(Change(Op.MarkRead, id, extra = "unread"))
            check(load(Area.Inbox).any { it.id == id && it.type == "unread" })
        }
        test("Empty Unicode file transfer") {
            val name = "रिपोर्ट-$suffix.txt"
            val bytes = ByteArray(0)
            val info = s.call(Op.Upload, json("size" to 0, "sha256" to Tus.digest(bytes.inputStream()).second, "name" to name, "mediaType" to "text/plain"), key = UUID.randomUUID().toString()) as JSONObject
            Tus.send(s, info, 0, { bytes.inputStream() })
            val out = ByteArrayOutputStream()
            Tus.download(s, info.string("fileId"), out)
            check(out.size() == 0 && load(Area.Drive).any { it.title == name })
        }
        test("Cancel upload") {
            val info = s.call(Op.Upload, json("size" to 3, "sha256" to Tus.digest("abc".byteInputStream()).second, "name" to "cancel-$suffix.txt", "mediaType" to "text/plain"), key = UUID.randomUUID().toString()) as JSONObject
            val reply = s.call(Op.CancelUpload, json("upload" to info.string("id"))) as JSONObject
            check(reply.getBoolean("cancelled"))
            check(load(Area.Drive).none { it.title == "cancel-$suffix.txt" })
        }
        test("TUS transfer and byte comparison") {
            val bytes = ByteArray(20 * 1024 * 1024 + 3) { (it % 251).toByte() }
            val (size, hash) = Tus.digest(bytes.inputStream())
            val info = s.call(
                Op.Upload,
                json(
                    "size" to size,
                    "sha256" to hash,
                    "name" to "Capture-$suffix.bin",
                    "mediaType" to "application/octet-stream"
                ),
                key = UUID.randomUUID().toString()
            ) as JSONObject
            val upload = info.string("id")
            var previous = 0L
            repeat(3) {
                val beforePart = s.call(Op.UploadStatus, json("upload" to upload), true) as JSONObject
                val prior = previous
                try {
                    Tus.send(s, beforePart, size, { bytes.inputStream() }) { offset ->
                        if (offset > prior) {
                            previous = offset
                            throw InterruptedIOException()
                        }
                    }
                } catch (_: InterruptedIOException) {
                    println("FAULT interrupted after $previous acknowledged bytes")
                }
                check(previous > prior)
            }
            val resume = s.call(Op.UploadStatus, json("upload" to upload), true) as JSONObject
            Tus.send(s, resume, size, { bytes.inputStream() })
            val out = ByteArrayOutputStream()
            Tus.download(s, info.string("fileId"), out)
            check(bytes.contentEquals(out.toByteArray()))
        }
        test("WebSocket event and persisted cursor") {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val connected = CountDownLatch(1)
            val event = CountDownLatch(1)
            val live = Live(s, store, { if (it == "Live")connected.countDown() }, { if (store.read("cursor") != null)event.countDown() }, {})
            try {
                live.start(scope)
                check(connected.await(15, TimeUnit.SECONDS))
                Thread.sleep(300)
                command("update")
                check(event.await(20, TimeUnit.SECONDS))
                check(store.read("cursor")!!.string("key") == s.key)
                check(load(Area.Drive, q = "Incoming review").isNotEmpty())
            } finally {
                live.stop()
                scope.cancel()
            }
        }
        test("Reconnect with persisted cursor after an independent change while disconnected") {
            val prior = store.read("cursor")!!.string("id")
            val folders = load(Area.Drive, q = "Incoming review").map { it.id }.toSet()
            command("update")
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
            while (load(Area.Drive,q = "Incoming review").none { it.id !in folders }) {
                check(System.nanoTime() < deadline)
                Thread.sleep(200)
            }
            check(store.read("cursor")!!.string("id") == prior)
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val replay = CountDownLatch(1)
            val live = Live(s, store, {}, {
                store.read("cursor")?.let {
                    if (it.string("key") == s.key && it.string("id") != prior) replay.countDown()
                }
            }, {})
            try {
                live.start(scope)
                check(replay.await(20, TimeUnit.SECONDS))
                check(load(Area.Drive, q = "Incoming review").any { it.id !in folders })
            } finally {
                live.stop()
                scope.cancel()
            }
        }
        test("Concurrent duplicate task creation and 192 parallel reads") {
            val pool = Executors.newFixedThreadPool(8)
            val change = Change(Op.AddTask, value = "Concurrent $suffix")
            try {
                val start = CountDownLatch(1)
                val requests = List(16) {
                    pool.submit<String> {
                        start.await()
                        try {
                            repo.change(change).name
                        } catch (e: Failure) {
                            // A conflict while the first write is in flight is never counted as success.
                            check(e.status == 409 && e.code == "conflict")
                            "Conflict"
                        }
                    }
                }
                start.countDown()
                val results = requests.map { it.get(60,TimeUnit.SECONDS) }
                val distribution = results.groupingBy { it }.eachCount()
                println("DUPLICATES $distribution")
                check(distribution[Workspace.Mutation.Applied.name] == 1)
                val id = load(Area.Tasks).single { it.title == change.value }.id
                val began = System.nanoTime()
                val times = List(192) { n ->
                    pool.submit<Long> {
                        val mark = System.nanoTime()
                        when (n % 4) {
                            0 -> check(load(Area.Drive, q = "Launch notes").any { it.id == doc.id })
                            1 -> check(load(Area.Tasks).single { it.id == id }.title == change.value)
                            2 -> check(load(Area.Drive, folder.id).any { it.title == "Field report" })
                            else -> check(load(Area.Directory, q = "Robin").isNotEmpty())
                        }
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-mark)
                    }
                }.map { it.get(70,TimeUnit.SECONDS) }.sorted()
                val wall = TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-began)
                println("READS count=${times.size} workers=8 elapsedMs=$wall p50Ms=${times[95]} p95Ms=${times[182]} maxMs=${times.last()}")
                check(load(Area.Tasks).single { it.title == change.value }.id == id)
            } finally {
                pool.shutdownNow()
            }
        }
        test("Register and remove a synthetic device without dispatch") {
            val id = DeviceRegistration.register(s, "android-contract-test-" + suffix, "io.openworkspace.android.debug")
            DeviceRegistration.remove(s, id)
        }
        test("Revoke and forget") {
            check(s.logout())
            check(login.restore() == null && store.data.isEmpty())
        }
        client.dispatcher.executorService.shutdownNow()
        client.connectionPool.evictAll()
        println("RESULT passed=$passed failed=$errors")
        check(errors == 0)
    }
}

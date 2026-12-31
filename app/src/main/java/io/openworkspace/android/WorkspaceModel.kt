package io.openworkspace.android

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.core.content.edit
import androidx.lifecycle.*
import io.openworkspace.android.auth.*
import io.openworkspace.android.data.*
import io.openworkspace.android.editor.Document
import io.openworkspace.android.live.*
import kotlinx.coroutines.*

data class Prompt(
    val op: Op,
    val title: String,
    val id: String? = null,
    val extra: String? = null,
    val confirm: String? = null,
    val value: String = "",
    val change: Change? = null,
    val secondary: String = "",
    val version: Long? = null
)

class WorkspaceModel(application: Application) : AndroidViewModel(application) {
    val app = application as WorkspaceApp
    private val prefs = app.getSharedPreferences("display", 0)
    var look by mutableStateOf(Look.load(prefs.all))
        private set
    fun appearance(style: Look) {
        if (look == style) return
        look = style
        prefs.edit {
            for ((key, value) in style.values()) {
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is String -> putString(key, value)
                }
            }
        }
    }
    var address by mutableStateOf("")
    var checked by mutableStateOf<Origin?>(null)
    var browser by mutableStateOf<String?>(null)
    var waiting by mutableStateOf(false)
    var broken by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var warning by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    var profile by mutableStateOf<Profile?>(null)
    var repo by mutableStateOf<Workspace?>(null)
    var page by mutableStateOf(Page())
    var data by mutableStateOf(Results())
    var selected by mutableStateOf<Item?>(null)
    var prompt by mutableStateOf<Prompt?>(null)
    var editor by mutableStateOf<Document?>(null)
    var moving by mutableStateOf<Item?>(null)
    var download by mutableStateOf<Item?>(null)
    var confirmLogout by mutableStateOf(false)
    var status by mutableStateOf("Connecting")
    var pushEnabled by mutableStateOf(false)
    private var pendingFile: String? = null
    private var pendingAlert: String? = null
    private var live: Live? = null
    private val stack = mutableStateListOf<Page>()
    val canGoBack get() = stack.isNotEmpty()
    var foreground by mutableStateOf(false)
        private set
    private var started = false
    private var queued = false
    private var callback: String? = null
    private var lockout = false
    val ops get() = profile?.ops.orEmpty()
    private fun reset() {
        live?.stop()
        live = null
        pendingAlert = null
        pendingFile = null
        pushEnabled = false
        repo = null
        profile = null
        page = Page()
        data = Results()
        stack.clear()
        prompt = null
        selected = null
        notice = null
        checked = null
        waiting = false
        confirmLogout = false
        moving = null
        download = null
        queued = false
        status = "Connecting"
        app.transfers.ready.value = false
        app.transfers.label.value = ""
    }
    private fun work(silent: Boolean = false, block: suspend () -> Unit) {
        if (busy)return
        busy = true
        if (!silent) {
            warning = null
            notice = null
        }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is SessionLost || repo?.session?.active == false) {
                    if (editor == null)reset() else lockout = true
                } else if (e is Failure && e.status in listOf(403, 404) && prompt == null) {
                    data = Results()
                    selected = null
                }
                warning = message(e)
            } finally {
                busy = false
                val pending = callback
                callback = null
                if (pending != null && repo == null) {
                    start(pending)
                } else if (!routeAlert() && queued && foreground && editor == null && profile != null && prompt == null && selected == null && warning == null) {
                    queued = false
                    refresh(true)
                }
            }
        }
    }
    private suspend fun attach(session: Session) {
        val workspace = Workspace(session)
        repo = workspace
        checked = session.wire.origin
        address = session.wire.origin.url
        val org = withContext(Dispatchers.IO) {
            app.transfers.restore(session)
            workspace.bootstrap()
        }
        pushEnabled = withContext(Dispatchers.IO) { Push.enabled(app, session) }
        profile = org
        live = Live(
            session,
            app.vault,
            { value -> viewModelScope.launch { if (repo?.session === session)status = value } },
            { viewModelScope.launch { if (repo?.session === session && foreground)refresh(true) } },
            {
                viewModelScope.launch {
                    if (repo?.session === session) {
                        if (editor == null)reset()else lockout = true
                        warning = message(SessionLost())
                    }
                }
            }
        )
        if (foreground)live?.start(viewModelScope)
        read()
    }
    fun togglePush(enable: Boolean) = work {
        val session = repo?.session ?: return@work
        withContext(Dispatchers.IO) { Push.set(app, session, profile?.org, enable) }
        pushEnabled = enable
    }
    fun alert(raw: String?) {
        if (raw == null || raw.length > 8192)return
        pendingAlert = raw
        routeAlert()
    }
    fun fileLink(raw:String) {
        if (raw.length>1024 || (started && profile==null && !busy))return
        pendingFile=raw
        routeAlert()
    }
    private fun routeAlert(): Boolean {
        if(busy || selected!=null || prompt!=null || editor!=null || confirmLogout)return false
        if(profile==null){
            if(started && repo==null){pendingFile=null;pendingAlert=null}
            return false
        }
        val rawFile=pendingFile
        pendingFile=null
        if(rawFile!=null && Op.ById in ops){
            val id=fileFromLink(rawFile,repo?.session?.wire?.origin?.url.orEmpty())?:return false
            go(Page(Area.Linked,id))
            return true
        }
        val raw = pendingAlert ?: return false
        pendingAlert = null
        if (!pushEnabled || Op.Notices !in ops)return false
        val id = DeviceRegistration.notification(raw, profile?.org.orEmpty()) ?: return false
        go(Page(Area.Inbox, extra = id))
        return true
    }
    fun visible(value: Boolean) {
        foreground = value
        if (value)live?.start(viewModelScope) else live?.stop()
    }
    fun start(raw: String?) {
        if (started && (raw == null || repo != null))return
        if (busy) {
            callback = raw
            return
        }
        started = true
        work {
            broken = false
            val existing = try {
                withContext(Dispatchers.IO) { app.session() }
            } catch (e: Exception) {
                broken = true
                throw e
            }
            if (existing != null) {
                attach(existing)
                return@work
            }
            if (raw != null) {
                waiting = false
                val s = withContext(Dispatchers.IO) { app.finish(raw) }
                attach(s)
            } else {
                waiting = try {
                    withContext(Dispatchers.IO) {
                        val attempt = app.vault.read("attempt")
                        if (attempt != null && System.currentTimeMillis() - attempt.optLong("started") !in 0L..600000L) {
                            app.login.cancel()
                            false
                        } else {
                            attempt != null
                        }
                    }
                } catch (e: Exception) {
                    broken = true
                    throw e
                }
            }
        }
    }
    fun connect() = work {
        val origin = checked
        val current = repo
        if (current != null) {
            attach(current.session)
            return@work
        }
        if (origin == null) {
            val raw = address
            checked = withContext(Dispatchers.IO) { app.login.probe(raw) }
            address = requireNotNull(checked).url
        } else {
            browser = withContext(Dispatchers.IO) { app.login.begin(origin).authorization().toString() }
            waiting = true
        }
    }
    fun cancelAuth() = work {
        withContext(Dispatchers.IO) { app.login.cancel() }
        waiting = false
        browser = null
    }
    fun logout() = work {
        val s = repo?.session
        live?.stop()
        reset()
        address = ""
        broken = false
        val revoked = withContext(Dispatchers.IO) {
            try {
                if (s == null) {
                    true
                } else {
                    runCatching { app.transfers.cancel(s) }
                    val removed = runCatching { Push.set(app, s, null, false) }.isSuccess
                    s.logout() && removed
                }
            } finally {
                app.forget()
            }
        }
        notice = if (revoked)"Workspace removed from this device." else "Local access removed. Check connected apps on the server to finish revoking access."
    }
    private suspend fun read(more: Boolean = false) {
        val current = repo ?: return
        val target = page
        val cursor = if (more)data.cursor else null
        val rows = withContext(Dispatchers.IO) { current.load(target, cursor) }
        if (repo !== current || page != target || !current.session.active)return
        val combined = if (!more) {
            rows.items
        } else if (target.area == Area.Messages) {
            rows.items + data.items
        } else {
            data.items + rows.items
        }
        data = rows.copy(items = combined.distinctBy { it.id })
        if (target.area == Area.Inbox && target.extra != null) {
            page = target.copy(extra = null)
            selected = data.items.firstOrNull { it.id == target.extra }
            if (selected == null)notice = "This notification is no longer in your latest activity."
        }
    }
    fun go(p: Page, root: Boolean = false) {
        if (busy || p.area.needs?.let { it !in ops } == true)return
        if (p.area == Area.Tasks && page.area == Area.Tasks && p.id == page.id && !root) {
            page = p
            data = Results()
            warning = null
            notice = null
            work { read() }
            return
        }
        if (root) {
            stack.clear()
            moving = null
        }
        if (p.area != Area.Drive)moving = null
        if (p != page && !root)stack.add(page)
        if (root && p.area != Area.Home)stack.add(Page())
        page = p
        data = Results()
        selected = null
        prompt = null
        warning = null
        notice = null
        queued = false
        if (profile != null && p.area !in setOf(Area.Settings, Area.Apps)) work { read() }
    }
    fun back() {
        if (busy)return
        if (stack.isNotEmpty()) {
            val prev = stack.removeAt(stack.lastIndex)
            if (prev.area != Area.Drive)moving = null
            page = prev
            data = Results()
            selected = null
            prompt = null
            warning = null
            notice = null
            if (profile != null)work { read() }
        }
    }
    fun refresh(silent: Boolean = false) {
        if (profile == null || !foreground || page.area in listOf(Area.Settings, Area.Apps))return
        if (silent && (busy || editor != null || prompt != null || selected != null || download != null)) {
            queued = true
            return
        }
        if (!silent && status == "Refresh manually")live?.start(viewModelScope)
        if (silent && data.items.size > 40) {
            notice = "New activity. Refresh to see changes."
            return
        }
        work(silent) { read() }
    }
    fun more() = work { read(true) }
    fun select(item: Item) {
        if (busy)return
        val p = page
        when (p.area) {
            Area.Tasks -> if (Op.TaskDetails in ops) work {
                val current = repo ?: return@work
                val detail = withContext(Dispatchers.IO) { current.taskDetail(item.id) }
                if (repo === current && page == p && current.session.active) selected = detail
            } else selected = item
            Area.TaskLists -> go(Page(Area.Tasks, item.id, item.title, writable = item.editable))
            Area.Drives -> go(Page(Area.Drive, item.id, item.title, writable = item.editable))
            Area.Linked, Area.Drive, Area.Home -> if (p.filter != FileFilter.Trash && item.id != moving?.id && item.type in listOf("folder", "project"))go(Page(Area.Drive, item.id, item.title, writable = item.editable))else selected = item
            Area.Chat -> if (item.type == "protected")selected = item else go(Page(Area.Messages, item.id, item.title, writable = item.editable))
            Area.Mail -> if (Op.Letters in ops)go(Page(Area.Letters, item.id, item.title))else selected = item
            Area.Letters -> if (Op.Thread in ops)go(Page(Area.Thread, item.id, item.title, extra = p.id))else selected = item
            Area.Directory -> prompt = Prompt(Op.Grant, "Share with ${item.title}?", p.id, confirm = "Give this person viewer access to ${p.extra}.", value = item.id)
            else -> selected = item
        }
    }
    fun dismissPanel() {
        if (busy) return
        prompt = null
        selected = null
        warning = null
        confirmLogout = false
        if (!routeAlert() && queued) {
            queued = false
            refresh(true)
        }
    }
    fun action(p: Prompt) {
        if (busy)return
        selected = null
        warning = null
        if (p.op == Op.Send) {
            val session = repo?.session ?: return
            work {
                val text = withContext(Dispatchers.IO) { Drafts(app.vault).get(session.key, requireNotNull(p.id), p.extra) }
                if (session.active)prompt = p.copy(value = text.orEmpty())
            }
        } else {
            prompt = p
        }
    }
    fun draft(keep: Boolean) = work {
        val p = prompt ?: return@work
        if (p.op != Op.Send)return@work
        val session = repo?.session ?: return@work
        withContext(Dispatchers.IO) { Drafts(app.vault).update(session.key, requireNotNull(p.id), p.extra, p.value.takeIf { keep }) }
        prompt = null
        notice = if (keep)"Draft saved on this device." else "Draft discarded."
    }
    fun submit() = work {
        val p = prompt ?: return@work
        val action = p.change ?: Change(p.op, p.id, p.value.trim().takeIf { it.isNotBlank() }, p.extra, secondary = p.secondary.trim(), version = p.version)
        prompt = p.copy(change = action)
        val workspace = repo ?: return@work
        val (mutation, clean) = withContext(Dispatchers.IO) {
            val result = workspace.change(action)
            val cleaned = action.op != Op.Send || runCatching { Drafts(app.vault).update(workspace.session.key, requireNotNull(action.id), action.extra, null) }.isSuccess
            result to cleaned
        }
        if (action.op == Op.UpdateFile && action.extra == "move")moving = null
        if (!workspace.session.active)return@work
        prompt = null
        notice = if (mutation == Workspace.Mutation.CompletedEarlier && clean) {
            "The workspace already completed this change. Check the refreshed list."
        } else when (action.op) {
            Op.AddTask -> if (page.taskView == TaskView.All) "Task created." else "Task created. Select All to see every task."
            Op.DeleteTask -> "Task deleted."
            Op.Grant -> "Viewer access granted."
            Op.Send -> if (clean)"Message sent." else "Message sent. Remove the old draft before writing again."
            Op.DraftMail -> "Draft saved to your mailbox."
            else -> "Changes saved."
        }
        read()
    }
    fun open(file: Item, readOnly: Boolean) {
        val s = repo?.session ?: return
        selected = null
        editor = Document(s, profile?.org ?: return, file, readOnly || !file.editable)
    }
    fun close() {
        editor = null
        if (lockout) {
            lockout = false
            reset()
            warning = message(SessionLost())
        } else {
            refresh()
        }
    }
    fun upload(uri: Uri) = work {
        val s = repo?.session ?: return@work
        val folder = page.id
        withContext(Dispatchers.IO) { app.transfers.start(s, uri, folder) }
    }
    fun transfer(cancel: Boolean) = work {
        val s = repo?.session ?: return@work
        withContext(Dispatchers.IO) { if (cancel)app.transfers.cancel(s) else app.transfers.resume(s) }
    }
    fun save(uri: Uri?) {
        val file = download ?: return
        download = null
        val s = repo?.session ?: return
        if (uri != null) {
            work {
                withContext(Dispatchers.IO) { app.transfers.download(s, file, uri) }
                notice = "File saved."
            }
        }
    }
}

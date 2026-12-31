package io.openworkspace.android.personal

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.openworkspace.android.WorkspaceApp
import io.openworkspace.android.data.Area
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import org.json.JSONObject

class PersonalModel(application: Application, private val http: OkHttpClient) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, (application as WorkspaceApp).client)
    private val app = application as WorkspaceApp
    private val store = app.vault
    private val resolver = app.contentResolver
    private var project by mutableStateOf<Project?>(null)
    val address get() = project?.url
    private val api get() = PersonalApi(requireNotNull(project), store, http)
    var open by mutableStateOf(false)
        private set
    var signedIn by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var info by mutableStateOf<String?>(null)
    var section by mutableStateOf(Area.Home)
        private set
    var page by mutableIntStateOf(0)
        private set
    var notes by mutableStateOf(false)
        private set
    var starred by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var entries by mutableStateOf<List<Entry>>(emptyList())
        private set
    var files by mutableStateOf<List<CloudFile>>(emptyList())
        private set
    var draft by mutableStateOf<Entry?>(null)
    var download: CloudFile? = null
    var loaded by mutableStateOf(false)
        private set
    private var activeUser: String? = null

    private fun work(job: suspend () -> Unit) {
        if (busy) return
        busy = true
        info = null
        viewModelScope.launch {
            try {
                job()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Problem) {
                if (e.code == 401 && signedIn) {
                    signedIn = false
                    clearList()
                    download = null
                }
                info = e.reason
            } catch (_: java.io.IOException) {
                info = "Check your connection and file access, then refresh."
            } catch (_: Exception) {
                info = "Couldn’t open this data. Check your project and device settings."
            } finally {
                busy = false
            }
        }
    }
    private suspend fun <T> io(block: () -> T) = withContext(Dispatchers.IO) { block() }
    private fun clearList() {
        entries = emptyList()
        files = emptyList()
        loaded = false
    }
    private fun reset() {
        clearList()
        section = Area.Home
        page = 0
        notes = false
        starred = false
        query = ""
        draft = null
        download = null
        activeUser = null
    }
    init {
        work {
            try {
                project = io { store.read(PROFILE)?.let(::Project) }
                if (project != null && io { store.read(SESSION) } != null) {
                    open = true
                    enter()
                }
            } catch (e: Exception) {
                open = true
                throw e
            }
        }
    }
    fun show() { open = true }
    fun close() {
        if (busy || signedIn) return
        reset()
        open = false
        info = null
    }
    private fun checkUri(uri: Uri) = require(uri.scheme == "content" && !uri.authority.isNullOrBlank())
    fun connect(uri: Uri) = work {
        check(!signedIn)
        val selected = io {
            checkUri(uri)
            val data = try {
                val raw = requireNotNull(resolver.openInputStream(uri)).bounded(4096)
                JSONObject(String(raw, Charsets.UTF_8)).also { Project(it) }
            } catch (_: Exception) {
                throw Problem("Choose an Open Workspace project JSON with a Supabase publishable key.")
            }
            store.write(SESSION, null)
            store.write(PROFILE, data)
            Project(data)
        }
        reset()
        project = selected
    }
    fun forget() = work {
        check(!signedIn)
        io {
            store.write(SESSION, null)
            store.write(PROFILE, null)
        }
        project = null
        reset()
    }
    private suspend fun enter() {
        val record = io { requireNotNull(store.read(SESSION)) }
        require(record.getString("url") == address)
        val uid = record.getString("id")
        if (uid != activeUser) reset()
        activeUser = uid
        signedIn = true
        load()
    }
    fun requestCode(email: String) = work {
        io { api.requestCode(email) }
        info = "Check your inbox. Use the newest email. If it has a button, hold it and choose Copy link."
    }
    fun login(email: String, password: String, byCode: Boolean) = work {
        io { if (byCode) api.verifyCode(email, password) else api.signIn(email, password) }
        enter()
    }
    fun logout() = work {
        try {
            io { api.signOut() }
        } catch (_: Exception) {
            io { store.write(SESSION, null) }
            info = "Signed out on this device. The server couldn’t confirm revocation."
        }
        signedIn = false
        reset()
    }
    private suspend fun load() {
        clearList()
        if (section == Area.Drive) files = io { api.files(page) }
        else entries = io { api.entries(section, query, page, notes, starred) }
        loaded = true
    }
    fun refresh(index: Int = page) = work {
        page = index.coerceAtLeast(0)
        load()
    }
    fun navigate(area: Area) = work {
        section = area
        notes = false
        starred = false
        page = 0
        query = ""
        load()
    }
    fun filter(search: String = query, onlyNotes: Boolean = notes, onlyStars: Boolean = starred) = work {
        query = search.trim().take(90)
        notes = onlyNotes
        starred = onlyStars
        page = 0
        load()
    }
    fun update(entry: Entry, remove: Boolean = false) = work {
        io { api.change(entry, remove) }
        draft = null
        info = if (remove) "Deleted." else "Saved."
        page = 0
        load()
    }
    fun upload(uri: Uri) = work {
        io {
            checkUri(uri)
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "Document"
            api.upload(name, requireNotNull(resolver.openInputStream(uri)).bounded(MAX_FILE))
        }
        page = 0
        info = "File uploaded."
        load()
    }
    fun save(uri: Uri?) {
        val file = download ?: return
        download = null
        if (uri == null) return
        work {
            io {
                checkUri(uri)
                val bytes = api.read(file)
                if (bytes.size.toLong() != file.bytes) throw Problem("File size changed. Refresh and try again.")
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            }
            info = "Saved to your device."
        }
    }
    fun delete(file: CloudFile) = work {
        io { api.delete(file) }
        info = "File deleted."
        page = 0
        load()
    }
}

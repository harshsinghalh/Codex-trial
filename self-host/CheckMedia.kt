// SPDX-License-Identifier: EPL-2.0
import io.huly.android.core.enginebridge.EditorAction
import io.huly.android.core.enginebridge.LiveEditor
import io.huly.android.core.enginebridge.Profile
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.Resources
import io.huly.android.core.enginebridge.markup
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Server
import io.huly.android.nativebridge.TextEdit
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.util.UUID

private suspend fun commit(engine: Engine, profile: Profile, key: String) = coroutineScope {
    engine.editText("page%content", 0, "content", TextEdit(emptyList(), 0u, 0u, "/image"))
    val editor = LiveEditor(profile)
    val job = launch { editor.local(engine) }
    try {
        val page = Record("page", "document:class:Document", "Page", "{}")
        editor.select(page.copy(id = "previous"))
        editor.select(page)
        val frame = editor.state.first { it.document == page.id && it.root != null }
        val node = requireNotNull(frame.root).children.first().children.first()
        val command = JSONObject().put("op", "insert").put("type", "image")
            .put("file-id", key).put("text", "Diagram")
        val clear = EditorAction.Replace(node.id, "/image", "")
        val stale = EditorAction.Structure(command.toString(), node.id, clear, "previous")
        editor.submit(stale.copy(command = command.put("text", "Stale").toString()))
        editor.submit(stale.copy(document = page.id))
        val saved = editor.state.first { it.head > frame.head || it.problem != null }
        check(saved.problem == null && saved.head == 2L && saved.consumed?.input == "/image")
        val children = requireNotNull(saved.root).children[1].children
        check(children.size == 2 && children[0].kind == "image" && children[1].text.isEmpty())
        check(children[0].attr("file-id") == key && children[0].attr("alt") == "Diagram")
    } finally {
        job.cancelAndJoin()
    }
}

fun main(args: Array<String>) = runBlocking {
    val root = File(args[0])
    val front = args[1]
    val profile = Profile(front, "user", "Fixture", front + "account")
    val data = Resources(profile) {}
    val file = File(root, UUID.randomUUID().toString())
    file.writeBytes(File(root, "input.png").readBytes())
    val secret = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
    fun db(name: String) = Engine.open(File(root, name).path, front, profile.account, name, secret)
    val pem = File(root, "ca.crt").readText()
    val pin = File(root, "Huly-Connect.txt").readLines()[2]
    Server.discover(front, "{}", pem, pin).use { server ->
        server.select("fixture-account", "chosen").use { session ->
            data.connected(session) {
                db("foreign").use { other ->
                    data.local(other) {
                        val error = runCatching { data.uploadImage(file, "image/png") }.exceptionOrNull()
                        check(error is BridgeException.Credential)
                    }
                }
                db("chosen").use { engine ->
                    data.local(engine) {
                        val error = runCatching { data.uploadImage(file, "image/png") }.exceptionOrNull()
                        check(error is BridgeException.Network)
                        data.uploadImage(file, "image/png")
                        check(data.image(file.name).contentEquals(file.readBytes()))
                        check(engine.draft("system:upload:${file.name}") == null)
                        withTimeout(10000) { commit(engine, profile, file.name) }
                    }
                }
            }
        }
    }
    db("chosen").use {
        val saved = it.editorSnapshot("page%content", "content")
        check(saved.head == 2L && !saved.tree.contains("/image") && !saved.tree.contains("Stale"))
        check(markup(saved.tree).children[1].children.first().attr("file-id") == file.name)
    }
    println("Workspace isolation, retry, download, image insertion and encrypted reopen passed")
}

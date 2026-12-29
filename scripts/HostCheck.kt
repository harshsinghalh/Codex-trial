// SPDX-License-Identifier: EPL-2.0
import io.huly.android.nativebridge.BridgeException
import io.huly.android.nativebridge.Engine
import io.huly.android.nativebridge.Observer
import io.huly.android.nativebridge.TextEdit
import io.huly.android.nativebridge.between
import java.nio.file.Files

fun main() {
    val dir = Files.createTempDirectory("huly-integration").toFile()
    val key = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
    val callbacks = mutableListOf<String>()
    val watcher = object : Observer {
        override fun changed(id: ULong, patches: String) {
            check(id == 1uL)
            callbacks += patches
        }
    }
    val path = dir.resolve("workspace").absolutePath
    val tx = """{"_id":"tx1","_class":"core:class:TxCreateDoc","objectId":"x",
        "objectSpace":"docs","objectClass":"document:class:Document","modifiedBy":"test",
        "modifiedOn":5,"attributes":{"title":"Verification"}}"""
    val text = "नमस्ते 👋"
    fun open() = Engine.open(path, "https://front.invalid/", "test", "team", key)
    try {
        open().use { db ->
            check(db.follow(1u, "document:class:Document", "{}", "{}", watcher) == "[]")
            check(db.apply(tx, true) == listOf("x"))
            check(db.apply(tx, true).isEmpty())
            check(callbacks.single().contains("Added"))
            check(db.hasPending() && db.blockedTransaction() == null)
            check(db.pending()?.contains("tx1") == true)
            db.finish("tx1", true)
            db.saveDraft("personal", text)
            val edit = TextEdit(emptyList(), 0u, 0u, text)
            val receipt = db.editText("x%content", 0, "content", edit)
            check(receipt.delta.isNotEmpty() && receipt.head == 1L)
            check(runCatching { db.editText("x%content", 0, "content", edit) }.exceptionOrNull() is BridgeException.Conflict)
            val range = TextEdit(listOf(0u, 0u), 0u, text.length.toUInt(), "bold")
            val styled = db.formatText("x%content", receipt.head, "content", range, true)
            val task = """{"op":"insert","type":"taskList","text":"Sync this task"}"""
            val inserted = db.editStructure("x%content", styled.head, "content", task)
            val toggle = """{"op":"check","path":[1,0],"checked":true}"""
            check(db.editStructure("x%content", inserted.head, "content", toggle).head == 4L)
            db.unfollow(1u)
        }
        open().use { db ->
            check(db.draft("personal") == text)
            val saved = db.editorSnapshot("x%content", "content")
            check(saved.tree.contains(text) && saved.tree.contains("bold"))
            check(saved.head == 4L && saved.acknowledged == 0L)
            check(saved.tree.contains("Sync this task") && saved.tree.contains("\"checked\":true"))
            check(!db.hasPending() && db.pending() == null)
            check(db.search("verific", 5u).contains("Verification"))
        }
        checkEditorCommand(::open)
        checkFilteredIssues(::open)
        checkLookupQueries(::open)
        check(between(null, null) == "0|hzzzzz:")
        println("Host JNI/JNA, SQLCipher, observer, duplicate, outbox, editor, search, joined queries and rank checks passed")
    } finally {
        key.fill(0)
        dir.deleteRecursively()
    }
}

private fun checkFilteredIssues(open: () -> Engine) {
    val type = "tracker:class:Issue"
    val filter = """{"space":"p","component":"mobile","milestone":null}"""
    val options = """{"sort":{"rank":1},"limit":501}"""
    val key = """user.tracker.views.["test","p"]"""
    val saved = """{"format":1,"account":"test","project":"p","views":[{"name":"Mobile","group":"Status","order":"Rank","component":"mobile","milestone":""}]}"""
    val batches = mutableListOf<String>()
    val observer = object : Observer {
        override fun changed(id: ULong, patches: String) {
            check(id == 2uL)
            batches += patches
        }
    }
    fun issue(id: String, space: String) =
        """{"_id":"$id","_class":"$type","space":"$space","status":"open","component":"mobile","rank":"$id","modifiedOn":1}"""
    fun group(id: String): String {
        val edits = listOf("a", "b").joinToString(",") { row ->
            """{"_class":"core:class:TxUpdateDoc","_id":"$id-$row","objectClass":"$type","objectSpace":"p","objectId":"$row","modifiedBy":"test","modifiedOn":7,"operations":{"milestone":"winter"}}"""
        }
        return """{"_id":"$id","_class":"core:class:TxApplyIf","match":[],"notMatch":[],"notify":true,"txes":[$edits]}"""
    }
    fun expect(operation: String) {
        val updates = batches.single()
        check(Regex(operation).findAll(updates).count() == 2) { updates }
        batches.clear()
    }
    open().use { db ->
        db.mergePage(listOf(issue("b","p"),issue("a","p"),issue("outside","other")).joinToString(",", "[", "]"))
        db.saveDraft(key, saved)
        val initial = db.follow(2u, type, filter, options, observer)
        val first = initial.indexOf(""""_id":"a"""")
        check(first >= 0 && initial.indexOf(""""_id":"b"""") > first && "outside" !in initial)
        check(db.apply(group("first"), true) == listOf("a", "b"))
        expect("Removed")
        check(db.query(type, filter, options) == "[]")
        db.unfollow(2u)
    }
    open().use { db ->
        check(db.draft(key) == saved && db.pending()?.contains("first") == true)
        check(db.follow(2u, type, filter, options, observer) == "[]")
        db.finish("first", false)
        expect("Added")
        check(db.query(type, filter, options).contains("mobile"))
        check(db.apply(group("second"), true) == listOf("a", "b"))
        expect("Removed")
        db.finish("second", true)
        db.unfollow(2u)
    }
    open().use { db ->
        check(!db.hasPending() && db.query(type, filter, options) == "[]")
        db.saveDraft(key, null)
        check(db.draft(key) == null)
    }
    println("Filtered issue observers, encrypted views, group rejection, replay and acceptance passed")
}

private fun checkLookupQueries(open: () -> Engine) {
    val task = "local:class:Task"
    val query = """{"${'$'}lookup.notes.body":{"${'$'}in":["review"]},"title":{"${'$'}regex":"^FIX","${'$'}options":"i"}}"""
    val options = """{
        "lookup":{"owner":["local:class:Person",{"team":"local:class:Team"}],"_id":{"notes":"local:class:Note"}},
        "projection":{"${'$'}lookup.owner.${'$'}lookup.team.name":1,"${'$'}lookup.notes.body":1}
    }"""
    open().use { db ->
        db.mergePage(
            """[
                {"_id":"q1","_class":"$task","space":"s","modifiedOn":1,"owner":"q2","title":"Fix","extra":"private"},
                {"_id":"q2","_class":"local:class:Person","space":"s","modifiedOn":1,"team":"q3","extra":"private"},
                {"_id":"q3","_class":"local:class:Team","space":"s","modifiedOn":1,"name":"Design","extra":"private"},
                {"_id":"q4","_class":"local:class:Note","space":"s","modifiedOn":1,"attachedTo":"q1","body":"review","extra":"private"}
            ]""",
        )
    }
    open().use { db ->
        val result = db.query(task, query, options)
        check(result.contains("Design") && result.contains("review") && result.contains("q1"))
        check(!result.contains("private") && !result.contains("Fix"))
        val bad = """{"${'$'}or":[{},{"title":{"${'$'}regex":"["}}]}"""
        check(runCatching { db.query("local:class:Empty", bad, "{}") }.exceptionOrNull() is BridgeException.Input)
    }
}

private fun checkEditorCommand(open: () -> Engine) {
    val key = "atomic%content"
    val command = """{"op":"insert","index":1,"type":"reference","id":"i1","objectclass":"tracker:class:Issue",
        "label":"APP-17","path":[0,0],"consume":"/issue"}"""
    open().use { db ->
        val input = db.editText(key, 0, "content", TextEdit(emptyList(), 0u, 0u, "/issue"))
        val stale = runCatching { db.editStructure(key, input.head, "content", command.replace("/issue", "/iss")) }
        check(stale.exceptionOrNull() is BridgeException)
        val unchanged = db.editorSnapshot(key, "content")
        check(unchanged.head == 1L && unchanged.tree.contains("/issue"))
        val applied = db.editStructure(key, input.head, "content", command)
        check(applied.head == 2L && applied.delta.isNotEmpty())
    }
    open().use { db ->
        val saved = db.editorSnapshot(key, "content")
        check(saved.head == 2L && !saved.tree.contains("/issue") && saved.tree.contains("APP-17"))
    }
    println("Single journal entry for slash insertion, conflict and encrypted reopen passed")
}

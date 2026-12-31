package io.openworkspace.android.auth

import io.openworkspace.android.data.*
import org.json.JSONObject

class Drafts(private val store: Store) {
    private fun slot(room: String, thread: String?) = org.json.JSONArray().put(room).put(thread ?: "").toString()
    private fun read(key: String): JSONObject {
        val saved = store.read("drafts")
        return if (saved?.text("key") == key) saved else json("key" to key)
    }
    fun get(key: String, room: String, thread: String?): String? = synchronized(store) {
        read(key).text(slot(room, thread))
    }
    fun update(key: String, room: String, thread: String?, body: String?) = synchronized(store) {
        check(store.read("grant")?.text("key") == key)
        val all = read(key)
        val id = slot(room, thread)
        if (body.isNullOrBlank()) all.remove(id) else all.put(id, body)
        require(all.toString().toByteArray().size < 245760) { "Draft storage is full" }
        store.write("drafts", all.takeIf { it.length() > 1 })
    }
}

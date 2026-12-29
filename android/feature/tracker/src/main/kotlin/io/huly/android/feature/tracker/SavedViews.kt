// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONArray
import org.json.JSONObject

internal const val MAX_VIEW_NAME = 64
internal const val MAX_VIEWS = 64
private const val FORMAT = 1

internal data class NamedView(
    val name: String,
    val view: IssueView,
)

internal data class SavedViews(
    val account: String,
    val project: String,
    val entries: PersistentList<NamedView> = persistentListOf(),
) {
    init {
        require(account.isNotBlank() && project.isNotBlank())
    }

    val key get() = "tracker.views." + JSONArray().put(account).put(project)

    fun find(name: String) = entries.find { it.name.equals(name.trim(), true) }

    fun save(
        name: String,
        view: IssueView,
        replace: NamedView? = null,
    ): SavedViews {
        val label = name.trim()
        require(label.length in 1..MAX_VIEW_NAME && label.none(Char::isISOControl))
        require(find(label) == replace)
        val entry = NamedView(label, view)
        if (replace != null) return copy(entries = entries.set(entries.indexOf(replace), entry))
        require(entries.size < MAX_VIEWS)
        return copy(entries = entries.add(entry))
    }

    fun delete(entry: NamedView): SavedViews {
        require(entry in entries)
        return copy(entries = entries.remove(entry))
    }

    fun encode(): String? {
        if (entries.isEmpty()) return null
        val views = JSONArray()
        entries.forEach { views.put(it.view.encode().put("name", it.name)) }
        return JSONObject()
            .put("format", FORMAT)
            .put("account", account)
            .put("project", project)
            .put("views", views)
            .toString()
    }

    fun load(raw: String?): SavedViews {
        val empty = SavedViews(account, project)
        if (raw == null) return empty
        val obj = JSONObject(raw)
        require(obj.getInt("format") == FORMAT)
        require(obj.getString("account") == account && obj.getString("project") == project)
        val views = obj.getJSONArray("views")
        require(views.length() <= MAX_VIEWS)
        return (0 until views.length()).fold(empty) { saved, i ->
            val item = views.getJSONObject(i)
            saved.save(item.getString("name"), item.readView())
        }
    }
}

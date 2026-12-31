package io.openworkspace.android

import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import io.openworkspace.android.personal.*
import io.openworkspace.android.ui.Root
import java.time.LocalDate
import java.util.UUID
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.*

/** Test APK only. The real UI and client receive synthetic replies. No request can leave this interceptor. */
class PersonalFixture(private val app: WorkspaceApp) {
    private val origin = "https://" + "a".repeat(20) + ".supabase.co"
    private val today = LocalDate.now()
    private val examples = listOf(
        Entry(title = "The reading corner", body = "Oak shelves, a paper lamp and enough space for the Sunday pile.", starred = true),
        Entry(title = "Return library books", task = true, due = today.toString()),
        Entry(title = "A morning in the city", body = "Meet at the flower market. Walk to the bakery by the bridge."),
        Entry(title = "Pick up a roll of film", task = true, due = today.plusDays(2).toString()),
        Entry(title = "Print the trail map", task = true, due = today.plusDays(4).toString())
    )
    private val fake = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val url = request.url
        check(request.header("Authorization") == "Bearer example")
        val result = JSONArray()
        when (url.encodedPath) {
            "/rest/v1/personal_items" -> {
                check(request.method == "GET")
                val kind = url.queryParameter("kind")
                for (e in examples) {
                    if (kind == "eq.note" && e.task || kind == "eq.task" && !e.task) continue
                    if (url.queryParameter("starred") != null && !e.starred) continue
                    result.put(e.json().put("revision", 1))
                }
            }
            "/storage/v1/object/list/personal-files" -> {
                listOf("Reading list.pdf", "Study plan.md", "Garden sketch.png").forEachIndexed { i, name ->
                    val f = CloudFile.create(name, listOf(184000L, 4200L, 712000L)[i])
                    result.put(JSONObject().put("name", f.key).put("metadata", JSONObject().put("size", f.bytes)))
                }
            }
            else -> error("Unexpected request")
        }
        Response.Builder().protocol(Protocol.HTTP_1_1).request(request).code(200).message("OK")
            .body(result.toString().toResponseBody()).build()
    }.build()
    fun prepare() {
        check(app.packageName.endsWith(".debug") && app.session() == null)
        check(app.vault.read(PROFILE) == null && app.vault.read(SESSION) == null)
        app.vault.write(PROFILE, JSONObject().put("format","openworkspace-personal-v1")
            .put("url",origin).put("key","sb_publishable_" + "X".repeat(32)))
        app.vault.write(SESSION, JSONObject().put("url",origin).put("token","example")
            .put("id",UUID.randomUUID().toString()).put("expires",System.currentTimeMillis()/1000 + 3600))
    }
    fun attach(activity: MainActivity) {
        val model = PersonalModel(app, fake)
        val team = ViewModelProvider(activity)[WorkspaceModel::class.java]
        activity.setContent { Root(team, model) }
    }
    fun close() {
        if (app.vault.read(PROFILE)?.optString("url") == origin) {
            app.vault.write(SESSION, null)
            app.vault.write(PROFILE, null)
        }
    }
}

// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.editor

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.EditorFrame
import io.huly.android.core.enginebridge.Query
import io.huly.android.core.enginebridge.Record
import io.huly.android.core.enginebridge.markup
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-mdpi")
class ReferenceUiTest {
    @get:Rule val ui = createComposeRule()

    private val requests = mutableListOf<Query>()
    private val opened = mutableListOf<Query>()
    private val type = Resource.Issue.type
    private val status = "tracker:class:IssueStatus"
    private val issues = MutableStateFlow(persistentListOf(issue("First title")))
    private val doc = mutableStateOf(EditorFrame("doc", markup("""{"type":"doc"}""")))

    private fun issue(title: String) = Record("42", type, title, """{"status":"s1","identifier":"APP-42"}""")

    private fun link(
        key: String,
        target: String = type,
    ) = """{"type":"reference","key":"$key","attrs":{"objectclass":"$target","id":"42","label":"Saved label"}}"""

    private fun show(vararg links: String) {
        val tree = markup("""{"type":"doc","content":[${links.joinToString()}]}""")
        doc.value = EditorFrame("doc", tree)
    }

    private fun mount() {
        val watch: EditorWatch = { query ->
            requests.add(query)
            when (query.type) {
                status ->
                    flowOf(
                        persistentListOf(
                            Record("s1", status, "In progress", """{"category":"task:statusCategory:Active"}"""),
                        ),
                    )
                type -> issues
                else -> error("Unexpected class")
            }
        }
        ui.setContent {
            HulyTheme {
                DocumentEditor(
                    "Spec",
                    doc.value,
                    { error("Unexpected change") },
                    { opened.add(it) },
                    { _, _ -> error("Unexpected image") },
                    watch,
                ) {}
            }
        }
    }

    private fun settle() {
        ui.mainClock.advanceTimeBy(400)
        ui.waitForIdle()
    }

    @Test
    fun duplicateLinksShareAStreamAndOpenTheRightRecordAfterUpdates() {
        show(link("first"), link("second"))
        mount()
        settle()
        assertEquals(2, ui.onAllNodesWithText("First title").fetchSemanticsNodes().size)
        ui.runOnIdle { issues.value = persistentListOf(issue("Renamed")) }
        settle()
        assertEquals(2, ui.onAllNodesWithText("Renamed").fetchSemanticsNodes().size)
        assertEquals(listOf(type, status), requests.map { it.type })
        val ids = JSONObject(requests.first().filter).getJSONObject("_id").getJSONArray("\$in")
        assertEquals(1, ids.length())
        assertEquals("42", ids.getString(0))
        ui.onAllNodesWithText("Renamed").onFirst().performClick()
        ui.onNodeWithText("In progress").assertExists()
        ui.onNodeWithText("Open item").performClick()
        assertEquals(type, opened.single().type)
        assertEquals("42", JSONObject(opened.single().filter).getString("_id"))
    }

    @Test
    fun unsupportedMarkupDoesNotTriggerQueriesAndRemovedRecordsFallBackToSavedLabels() {
        show(link("custom", "extension:class:Private"), link("main"))
        mount()
        settle()
        ui.onNodeWithText("Saved label").performClick()
        ui.onNodeWithText("Open item").assertDoesNotExist()
        ui.onNodeWithText("Close").performClick()
        ui.runOnIdle { issues.value = persistentListOf() }
        settle()
        assertEquals(2, ui.onAllNodesWithText("Saved label").fetchSemanticsNodes().size)
        assertEquals(listOf(type, status), requests.map { it.type })
        ui.runOnIdle { show() }
        settle()
        assertEquals(0, issues.subscriptionCount.value)
    }
}

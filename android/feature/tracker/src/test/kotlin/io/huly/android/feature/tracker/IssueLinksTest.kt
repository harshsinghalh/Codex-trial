// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IssueLinksTest {
    @get:Rule val compose = createComposeRule()
    private val origin =
        issueRow.copy(
            json = """{"attachedTo":"parent",
        "relations":[{"_id":"sibling"},{"_id":"sibling"},{"_id":"external","_class":"other"},null],
        "blockedBy":[{"_id":"blocker","_class":"tracker:class:Issue"},{"_id":"a"}]}""",
        )

    @Test fun separateTargetsForParentRelatedAndBlockedBy() {
        val links = origin.directLinks()
        assertEquals(listOf("Parent", "Related", "Related", "Blocked by"), links.map { it.label })
        val request = requireNotNull(links.targetQuery())
        val set = JSONObject(request.filter).getJSONObject("_id").getJSONArray("\$in")
        assertEquals(listOf("parent", "sibling", "blocker"), (0 until set.length()).map { set.getString(it) })
        assertEquals(3, JSONObject(request.options).getInt("limit"))
        assertNull(issueRow.copy(json = """{"attachedTo":"$ROOT"}""").directLinks().targetQuery())
        assertNull(listOf(IssueLink("Related", "doc", "other")).targetQuery())
        assertThrows(IllegalArgumentException::class.java) {
            (0..50).map { IssueLink("Related", it.toString(), ISSUE) }.targetQuery()
        }
    }

    @Test fun reverseAndChildLookupsAreIndependentOfTheBoardPage() {
        val sub = IssueRelation.Children.query("a", 50)
        val reverse = IssueRelation.Blocks.query("a", 100)
        assertEquals("a", JSONObject(sub.filter).getString("attachedTo"))
        assertEquals(1, JSONObject(sub.options).getJSONObject("sort").getInt("rank"))
        assertEquals(51, JSONObject(sub.options).getInt("limit"))
        val blocker = JSONObject(reverse.filter).getJSONObject("blockedBy")
        assertEquals(ISSUE, blocker.getString("_class"))
        assertEquals("a", blocker.getString("_id"))
        assertEquals(101, JSONObject(reverse.options).getInt("limit"))
    }

    @Test fun linkedTargetsOpenByIdAndUnresolvedReferencesStayVisible() {
        val parent = Record("parent", ISSUE, "Parent issue", "{}")
        val chosen = mutableListOf<String>()
        compose.setContent {
            HulyTheme {
                androidx.compose.foundation.layout.Column {
                    LinkRows(
                        origin.directLinks(),
                        persistentListOf(parent, parent.copy(id = "external")),
                    ) { chosen.add(it) }
                }
            }
        }
        compose.onNodeWithText("Parent · Parent issue").performClick()
        compose.onNodeWithText("Blocked by · blocker").assertHasNoClickAction()
        compose.onNodeWithText("Related · external").assertHasNoClickAction()
        compose.runOnIdle { assertEquals(listOf("parent"), chosen) }
    }
}

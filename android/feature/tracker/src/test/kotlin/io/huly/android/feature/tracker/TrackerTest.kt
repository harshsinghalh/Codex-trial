// SPDX-License-Identifier: EPL-2.0
package io.huly.android.feature.tracker

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.huly.android.core.designsystem.HulyTheme
import io.huly.android.core.enginebridge.Record
import kotlinx.collections.immutable.persistentListOf
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrackerTest {
    @get:Rule val compose = createComposeRule()
    private val project = Record("p", PROJECT, "Project", """{"type":"t","identifier":"PRO"}""")
    private val kind = Record("k", KIND, "Issue", """{"parent":"t","statuses":["open","closed"]}""")
    private val a = ticket("a", "0|0ctxv0:")
    private val b = ticket("b", "0|0j8wsi:")
    private val moving = ticket("c", "0|06eyxi:").copy(status = "closed")
    private val lane = Lane("open", "Open", persistentListOf(a, b))

    private fun ticket(
        id: String,
        rank: String,
    ): Ticket {
        val row =
            Record(id, ISSUE, "Issue $id", """{"space":"p","status":"open","rank":"$rank","identifier":"P-$id"}""")
        return row.ticket()
    }

    @Test fun issuesAreScopedBeforeLimitingAndCanLoadMore() {
        val window = IssueWindow("older\" project")
        val request = window.query()
        assertEquals(ISSUE, request.type)
        assertEquals(window.project, JSONObject(request.filter).getString("space"))
        assertEquals(1, JSONObject(request.options).getJSONObject("sort").getInt("rank"))
        assertEquals(window.count + 1, JSONObject(request.options).getInt("limit"))
        val next = window.next()
        assertEquals(request.filter, next.query().filter)
        assertTrue(next.count > window.count)
        assertEquals(1, JSONObject(IssueWindow().query().options).getInt("limit"))
    }

    @Test fun rankGapFromGoldenFixture() {
        val changes =
            moveCards(moving, lane, "b") { lo, hi ->
                assertEquals(a.rank, lo)
                assertEquals(b.rank, hi)
                "0|0g1fbr:"
            }
        val value = JSONObject(changes.single().body)
        assertEquals("open", value.getString("status"))
        assertEquals("0|0g1fbr:", value.getString("rank"))
    }

    @Test fun duplicateAndMissingRanksAreRepaired() {
        val target = lane.copy(cards = persistentListOf(a.copy(rank = b.rank), b))
        val ranks = listOf("0|0ctxv0:", "0|0g1fbr:").iterator()
        val moved = moveCards(moving, target, "b") { _, _ -> ranks.next() }
        assertEquals(listOf("a", "c"), moved.map { it.id })
        val unranked = lane.copy(cards = persistentListOf(a.copy(rank = "")))
        val changed = moveCards(moving, unranked, null) { prev, _ -> if (prev == null)a.rank else b.rank }
        assertEquals(2, changed.size)
    }

    @Test fun staleDropCannotApplyOrCrossProjects() {
        assertThrows(IllegalArgumentException::class.java) { moveCards(moving, lane, "stale") }
        assertThrows(IllegalArgumentException::class.java) { moveCards(moving.copy(project = "other"), lane, null) }
        assertThrows(IllegalArgumentException::class.java) { moveCards(moving, lane, "b") { _, _ -> a.rank } }
        assertTrue(edge(7f, 500, 60f) < 0)
        assertTrue(edge(499f, 500, 60f) > 0)
        assertEquals(0f, edge(200f, 500, 60f))
    }

    @Test fun issueUsesServerSequenceAndParent() {
        val draft = NewIssue(project, kind, "Follow up", "open", a.source)
        val result = draft.create(392, a.rank)
        assertEquals("PRO-392", JSONObject(result.body).getString("identifier"))
        assertEquals("a", result.link?.id)
        assertEquals("subIssues", result.link?.name)
        assertThrows(IllegalArgumentException::class.java) { draft.copy(status = "absent").create(1, b.rank) }
    }

    @Test fun cardTapOpensIssue() {
        var id = ""
        compose.setContent {
            HulyTheme {
                Kanban(
                    persistentListOf(lane),
                    { id = it },
                    { _, _ -> error("Unexpected drag") },
                )
            }
        }
        compose.onNodeWithText("Issue b").performClick()
        compose.runOnIdle { assertEquals("b", id) }
    }

    @Test fun longPressAndMoveReorders() {
        var drop: Drop? = null
        compose.setContent {
            HulyTheme { Kanban(persistentListOf(lane), { error("Unexpected click") }, { _, dest -> drop = dest }) }
        }
        compose.onNodeWithText("Issue b").performTouchInput {
            down(center)
        }
        compose.mainClock.advanceTimeBy(750)
        compose.onNodeWithText("Issue b").performTouchInput {
            advanceEventTime(750)
            moveTo(center.copy(y = center.y - 2f), 16L)
            moveTo(center.copy(y = -height.toFloat()), 200L)
            up()
        }
        compose.runOnIdle { assertEquals(Drop("open", "a"), drop) }
    }

    @Test fun invalidStatusAndWrongProjectCannotConsumeIssueNumbers() {
        var requested = 0
        val draft = NewIssue(project, kind, "Plan", "open", priority = Priority.High)

        fun reserve(value: NewIssue) =
            kotlinx.coroutines.runBlocking {
                value.reserve("0|hzzzzz:") { id ->
                    assertEquals(project.id, id)
                    requested++
                    123L
                }
            }
        assertThrows(IllegalArgumentException::class.java) { reserve(draft.copy(status = "absent")) }
        val other = project.copy(json = """{"type":"different","identifier":"OTHER"}""")
        assertThrows(IllegalArgumentException::class.java) { reserve(draft.copy(project = other)) }
        assertEquals(0, requested)
        val fields = JSONObject(reserve(draft).body)
        assertEquals(1, requested)
        assertEquals(Priority.High.ordinal, fields.getInt("priority"))
        assertEquals("PRO-123", fields.getString("identifier"))
    }
}
